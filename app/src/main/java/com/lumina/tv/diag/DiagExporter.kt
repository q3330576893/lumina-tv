package com.lumina.tv.diag

import android.content.Context
import android.content.ContentValues
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.os.Looper
import android.system.Os
import android.util.DisplayMetrics
import android.util.Log
import android.view.WindowManager
import com.lumina.tv.AppRuntime
import com.lumina.tv.BuildConfig
import com.lumina.tv.player.diagnosticsGap
import com.lumina.tv.player.erika.lastErikaDiagnostics
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.security.MessageDigest
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class DiagPayload(
    val metaJson: String,
    val playbackInfoJson: String,
    val streamsJson: String,
    val tracksJson: String,
    val errorsJson: String,
    val appLog: String,
    val uiText: String,
    val playbackFailureJson: String? = null,
)

/** Remove the known credential before field/URL masking and before callers impose a size limit. */
internal fun redactDiagnosticSecrets(text: String, currentToken: String = ""): String {
    val withoutToken = if (currentToken.isNotBlank()) text.replace(currentToken, "***") else text
    return LogRedactor.redact(withoutToken)
}

// Keep the structured PageLog failure. The native logcat tag can contain raw request URLs.
private val nativeErikaLine = Regex("""(?i)(?:^|\s|/)Erika(?:\s*\(\s*\d+\))?\s*:""")
internal fun redactPlaybackLogcat(text: String): String =
    LogRedactor.redact(text.lineSequence().filterNot { nativeErikaLine.containsMatchIn(it) }.joinToString("\n"))

object DiagExporter {
    private const val MAX_ARCHIVE_BYTES = 2 * 1024 * 1024

    fun environmentPayload(context: Context, outcome: String): DiagPayload {
        val prefs = AppRuntime.prefs
        val meta = baseMeta(context, outcome).put("engine", environmentEngineMeta())
        return DiagPayload(
            metaJson = meta.toString(2),
            playbackInfoJson = JSONObject().put("reason", "No playback in progress; playback-info unavailable").toString(2),
            streamsJson = JSONObject().put("reason", "No playback in progress").toString(2),
            tracksJson = JSONObject().put("reason", "No playback in progress").toString(2),
            errorsJson = JSONObject().put("reason", prefs?.lastPlaybackAudioFailure?.ifBlank { null } ?: "No playback error recorded").toString(2),
            appLog = "",
            uiText = "screen=${AppRuntime.screenLabel}\nplaying=${AppRuntime.nowPlaying}\nactiveEngine=${AppRuntime.activePlayerEngine}\nbuffering=unknown\ndegraded=unknown\n视频动态范围: ${AppRuntime.currentVideoRange} / 引擎: ${AppRuntime.activePlayerEngine}",
        )
    }

    private fun validEngine(value: String?): String? = value?.takeIf { it == "erika" || it == "media3" }

    private fun environmentEngineMeta(engine: JSONObject? = null): JSONObject {
        val active = validEngine(AppRuntime.activePlayerEngine)
        val stats = if (active == "erika") lastErikaDiagnostics?.value else null
        return (engine ?: engineMeta(active.orEmpty()))
            .put("active", active ?: JSONObject.NULL)
            .put("decoder", stats?.decoder ?: JSONObject.NULL)
            .put("renderer", stats?.renderer ?: JSONObject.NULL)
            .put("frames", stats?.frames ?: JSONObject.NULL)
    }

    internal fun engineMeta(active: String): JSONObject = JSONObject()
        .put("prefs", AppRuntime.prefs?.playerEngine ?: "unknown")
        .put("active", active)
        .put("kernels", JSONArray().put("media3").put("erika"))

    internal fun withCredentialStorage(meta: JSONObject): JSONObject =
        meta.put("credentialStorage", AppRuntime.prefs?.credentialStorage ?: "failed")
            .put("keystoreReliable", AppRuntime.prefs?.keystoreReliable ?: false)
            .put("ciphertextOrphaned", AppRuntime.prefs?.ciphertextOrphaned ?: false)

    fun baseMeta(context: Context, outcome: String): JSONObject {
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        val manager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        @Suppress("DEPRECATION")
        manager?.defaultDisplay?.getRealMetrics(metrics)
        val packageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
        return withCredentialStorage(JSONObject())
            .put("app", JSONObject()
                .put("versionName", BuildConfig.VERSION_NAME)
                .put("versionCode", if (Build.VERSION.SDK_INT >= 28) packageInfo.longVersionCode else packageInfo.versionCode)
                .put("packageName", context.packageName))
            .put("build", JSONObject()
                .put("brand", Build.BRAND).put("manufacturer", Build.MANUFACTURER)
                .put("model", Build.MODEL).put("device", Build.DEVICE).put("hardware", Build.HARDWARE)
                .put("sdkInt", Build.VERSION.SDK_INT).put("supportedAbis", JSONArray(Build.SUPPORTED_ABIS))
                .put("screen", "${metrics.widthPixels}x${metrics.heightPixels}").put("density", metrics.density))
            .put("outcome", outcome)
    }

    /** Hash the installed APK bytes; never substitute a signing certificate digest. IO worker only. */
    internal fun apkSha256(file: File): String = MessageDigest.getInstance("SHA-256").let { digest ->
        file.inputStream().use { input ->
            val buffer = ByteArray(128 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    internal fun withBuildIdentity(context: Context, metaJson: String): String {
        val digestStartedNs = System.nanoTime()
        val apkSha = runCatching { apkSha256(File(context.applicationInfo.sourceDir)) }.getOrNull()
        val digestDurationMs = (System.nanoTime() - digestStartedNs) / 1_000_000.0
        val mappingSha = runCatching {
            context.assets.open("diag/mapping-sha256.txt").bufferedReader(Charsets.US_ASCII).use { it.readText().trim() }
                .takeIf { it.matches(Regex("[0-9a-f]{64}")) }
        }.getOrNull()
        return runCatching {
            val meta = withCredentialStorage(JSONObject(metaJson))
            // Settings builds a separate environment payload with only the legacy engine fields.
            val engine = meta.optJSONObject("engine")
            if (!meta.has("load") && engine != null && !engine.has("frames") &&
                validEngine(engine.optString("active")) == null) {
                environmentEngineMeta(engine)
            }
            meta.put("buildIdentity", JSONObject()
                .put("baseApkSha256", apkSha ?: JSONObject.NULL)
                .put("baseApkSha256DurationMs", digestDurationMs)
                .put("baseApkSha256Source", "installed_base_apk_bytes")
                .put("r8MappingSha256", mappingSha ?: JSONObject.NULL)
                .put("state", if (apkSha != null && mappingSha != null) "bound" else "incomplete"))
                .toString(2)
        }.getOrElse { metaJson }
    }

    internal fun archiveLog(): String {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return "app.log unavailable: logcat capture requires a background thread"
        }
        val timeoutMs = 1500L
        val capture = LogcatCapture.read(120 * 1024, timeoutMs) { resources ->
            resources.process(ProcessBuilder("logcat", "-d", "-v", "epoch", "-t", "800", "--pid=${android.os.Process.myPid()}")
                .redirectErrorStream(true).start()).inputStream
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException("Diagnostic export cancelled")
        return formatArchiveLog(AppLog.snapshot(), capture)
    }

    internal fun formatArchiveLog(app: String, capture: DiagnosticReadResult, token: String = currentToken()): String =
        "[logcat] status=${capture.status} truncated=${capture.truncated} timeoutMs=1500\n" +
            boundedDiagnosticText(redactDiagnosticSecrets(redactPlaybackLogcat(app), token), 58 * 1024) + "\n[logcat]\n" +
            boundedDiagnosticText(redactDiagnosticSecrets(redactPlaybackLogcat(capture.bytes.toString(Charsets.UTF_8)), token), 58 * 1024)

    fun export(context: Context, payload: DiagPayload, kind: String = "playback", mode: DiagnosticShareMode = DiagnosticShareMode.Minimal): File {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        val dir = File(root, "diag").apply { mkdirs() }
        val out = File(dir, archiveName(kind))
        val files = linkedMapOf(
            "meta.json" to withBuildIdentity(context, payload.metaJson),
            "playback-info.json" to payload.playbackInfoJson,
            "streams.json" to payload.streamsJson,
            "tracks.json" to payload.tracksJson,
            "errors.json" to payload.errorsJson,
            "playback-failure.json" to PlaybackFailureStore.forExport(context, payload.playbackFailureJson),
            "app.log" to archiveLog(),
            "ui.txt" to (payload.uiText + "\n视频动态范围: ${AppRuntime.currentVideoRange} / 引擎: ${AppRuntime.activePlayerEngine}"),
            "net.json" to NetLog.exportJson(),
            "pages.txt" to PageLog.tail(),
            "crash-stats.json" to File(root, "crash-stats.json").takeIf(File::exists)?.let { readPrefix(it) }.orEmpty(),
            "lastSession.json" to File(root, "last-session.json").takeIf(File::exists)?.let { readPrefix(it) }.orEmpty(),
            "exitReason.json" to File(root, "exit-reason.json").takeIf(File::exists)?.let { readPrefix(it) }.orEmpty(),
            "anr-latest.txt" to File(root, "anr-latest.txt").takeIf(File::exists)?.let { readPrefix(it) }.orEmpty(),
            "native-latest.txt" to File(root, "native-latest.txt").takeIf(File::exists)?.let { readPrefix(it) }.orEmpty(),
        )
        File(context.filesDir, "app-prev.log").takeIf(File::exists)?.let {
            files["app-prev.log"] = readPrefix(it)
        }
        (1..5).forEach { n -> File(root, "crash-$n.txt").takeIf(File::exists)?.let { files["crash-$n.txt"] = readPrefix(it) } }
        File(root, "crash-latest.txt").takeIf(File::exists)?.let { files["crash-latest.txt"] = readPrefix(it) }
        return publishToDownloads(context, out, files, mode)
    }

    internal fun publishToDownloads(context: Context, out: File, files: Map<String, String>, mode: DiagnosticShareMode = DiagnosticShareMode.Minimal): File =
        publishArchive(out, {
            val audited = addAuditEntries(files)
            val shared = shareDiagnosticFiles(audited, mode, currentToken()).toMutableMap()
            // Generated schema-only audit facts must describe the original snapshots, before aliases.
            for (name in listOf("sources.json", "diagnostics-gap.json")) shared[name] = audited.getValue(name)
            writeArchive(out, shared)
        }) { copyToDownloads(context, out) }

    // Serialize creation through publication so rotation cannot unlink another export in progress.
    @Synchronized
    internal fun publishArchive(out: File, write: () -> Unit, publish: () -> File): File {
        val dir = requireNotNull(out.parentFile)
        check(out.createNewFile()) { "诊断文件已存在，请重试导出" }
        try {
            write()
            if (Thread.currentThread().isInterrupted) throw InterruptedException("Diagnostic export cancelled")
            val published = publish()
            check(published.absoluteFile != out.absoluteFile)
            runCatching { out.delete() }
            return published
        } finally {
            trimPrivateArchives(dir)
        }
    }

    @Synchronized
    internal fun trimPrivateArchives(dir: File, now: Long = System.currentTimeMillis()) {
        runCatching {
            val cutoff = now - 7L * 24 * 60 * 60 * 1000
            dir.listFiles { f -> f.isFile && f.name.startsWith("lumina-diag-") && f.extension == "zip" }
                ?.sortedByDescending { it.lastModified() }
                ?.forEachIndexed { index, file ->
                    if (index >= 3 || file.lastModified() < cutoff) file.delete()
                }
        }
    }

    internal fun archiveName(kind: String, now: Date = Date()): String {
        require(kind.matches(Regex("[a-z-]+")))
        return "lumina-diag-$kind-${SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(now)}.zip"
    }

    @Suppress("DEPRECATION")
    private fun copyToDownloads(context: Context, source: File): File {
        val directory = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "LuminaTV")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            check(context.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED) { "请允许存储权限后重试导出" }
            directory.mkdirs()
            val destination = File(directory, source.name)
            // Claim this filename before cleanup can run; never remove an earlier export on collision.
            check(destination.createNewFile()) { "诊断文件已存在，请重试导出" }
            try {
                source.copyTo(destination, overwrite = true)
                destination.inputStream().use { verifyCopy(source, it) }
            }
            catch (failure: Throwable) { destination.delete(); throw failure }
            return destination
        }
        val resolver = context.contentResolver
        val expectedFile = File(directory, source.name)
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, source.name)
            put(MediaStore.Downloads.MIME_TYPE, "application/zip")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/LuminaTV/")
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("无法创建诊断文件 ${expectedFile.absolutePath}")
        try {
            resolver.openOutputStream(uri, "w")?.use { destination ->
                source.inputStream().use { it.copyTo(destination) }
            } ?: error("无法写入诊断文件")
            return completePendingDownload(
                expectedFile = expectedFile,
                clearPending = {
                    resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
                },
                queryPath = {
                    // Query only after publication, including the provider's collision suffix.
                    resolver.query(uri, arrayOf(MediaStore.Downloads.DATA), null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0)?.takeIf(String::isNotBlank) else null
                    }
                },
                openInput = { resolver.openInputStream(uri) },
                source = source,
            )
        } catch (failure: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            if (failure is IOException && failure.message?.startsWith("无法读取诊断文件 ") == true) throw failure
            throw IOException("无法导出诊断文件 ${expectedFile.absolutePath} (${failure.javaClass.simpleName})", failure)
        }
    }

    private fun verifyCopy(source: File, input: InputStream) {
        source.inputStream().use { original ->
            val expected = ByteArray(8192)
            val actual = java.io.DataInputStream(input)
            val buffer = ByteArray(expected.size)
            check(source.length() > 0)
            while (true) {
                val count = original.read(expected)
                if (count < 0) break
                actual.readFully(buffer, 0, count)
                check((0 until count).all { expected[it] == buffer[it] }) { "诊断文件内容不一致" }
            }
            check(actual.read() == -1) { "诊断文件长度不一致" }
        }
    }

    /** Providers may publish successfully while returning zero or throwing from update(). */
    internal fun completePendingDownload(
        expectedFile: File,
        clearPending: () -> Int,
        queryPath: () -> String?,
        openInput: () -> InputStream?,
        log: (String) -> Unit = PageLog::add,
        source: File? = null,
    ): File {
        runCatching { clearPending() }.onFailure { failure ->
            log("diagExport pending update ${expectedFile.name}: ${failure.javaClass.simpleName}; verifying readable file")
        }
        var path = expectedFile.absolutePath
        try {
            val publishedPath = queryPath()?.takeIf(String::isNotBlank)
                ?: error("无法确认诊断文件的实际路径")
            // A still-pending row is not a confirmed final path and must never reach the UI.
            check(!File(publishedPath).name.startsWith(".pending-")) { "诊断文件尚未发布" }
            path = publishedPath
            checkNotNull(openInput()) { "诊断文件不可读" }.use {
                if (source != null) verifyCopy(source, it) else check(it.read() >= 0) { "诊断文件为空" }
            }
            return File(path)
        } catch (failure: Exception) {
            throw IOException("无法读取诊断文件 $path (${failure.javaClass.simpleName})", failure)
        }
    }

    private fun readPrefix(file: File, limit: Int = 120 * 1024): String {
        if (!file.extension.equals("json", ignoreCase = true)) return readDiagnosticTail(file, limit)
        val fileLength = file.length()
        val readLimit = if (file.extension.equals("json", ignoreCase = true) && fileLength <= limit.toLong() * 4L) {
            fileLength.toInt()
        } else {
            fileLength.coerceAtMost(limit.toLong()).toInt()
        }
        val buffer = ByteArray(readLimit)
        var bytesRead = 0
        try {
            file.inputStream().use { input ->
                while (bytesRead < readLimit) {
                    val count = input.read(buffer, bytesRead, readLimit - bytesRead)
                    if (count < 0) break
                    bytesRead += count
                }
            }
        } finally {
            Log.i("DiagExporter", "diagExport size=$bytesRead file=${file.name}")
        }
        return String(buffer, 0, bytesRead, Charsets.UTF_8)
    }

    internal fun writeArchive(out: File, files: Map<String, String>): File = writeArchive(out, files) { file, mode ->
        Os.chmod(file.absolutePath, mode)
    }

    internal fun writeArchive(out: File, files: Map<String, String>, setMode: (File, Int) -> Unit): File {
        var completed = false
        try {
            val auditedFiles = prepareArchiveFiles(addAuditEntries(files))
            val initialFiles = archivePermissionFiles(auditedFiles, "unknown")
            writeArchiveContents(out, initialFiles)
            val directoryOk = out.parentFile?.let { runCatching { setMode(it, 0x1F8) }.isSuccess } ?: true
            val fileOk = runCatching { setMode(out, 0x1B0) }.isSuccess
            if (directoryOk && fileOk) {
                val temporary = File.createTempFile("diag-permissions-", ".zip", out.parentFile)
                try {
                    writeArchiveContents(temporary, archivePermissionFiles(auditedFiles, "0660"))
                    setMode(temporary, 0x1B0)
                    replaceArchive(temporary, out)
                } catch (_: Exception) {
                    // The initial validated archive remains available and says permissions=unknown.
                } finally {
                    temporary.delete()
                }
            } else {
                runCatching { Log.w("DiagExporter", "permissions=unknown; archive retained") }
            }
            completed = true
            return out
        } finally {
            if (!completed) out.delete()
        }
    }

    internal fun addAuditEntries(files: Map<String, String>): Map<String, String> = LinkedHashMap(files).apply {
        val failure = this["playback-failure.json"]?.let { runCatching { JSONObject(it) }.getOrNull() }
            ?: JSONObject().also { this["playback-failure.json"] = "{}" }
        if (containsKey("sources.json") && containsKey("diagnostics-gap.json")) return@apply
        this["diagnostics-gap.json"] = failureGap(failure).toString()
        val sources = JSONObject().put("schemaVersion", 1).put("files", JSONObject())
        val fileSources = sources.getJSONObject("files")
        keys.toList().forEach { name ->
            val snapshot = this[name]?.let { runCatching { JSONObject(it) }.getOrNull() }
            val declared = snapshot?.optString("source")?.takeIf { it in setOf("current", "historical", "lastSession") }
                ?: snapshot?.optJSONObject("timeline")?.optString("source")?.takeIf { it in setOf("current", "historical", "lastSession") }
            val source = declared ?: when (name) {
                "playback-failure.json", "stats.json" -> "unknown"
                "errors.json", "meta.json", "playback-info.json", "streams.json", "tracks.json" -> "current"
                "lastSession.json" -> "lastSession"
                else -> "historical"
            }
            fileSources.put(name, JSONObject().put("source", source))
        }
        this["sources.json"] = sources.toString()
    }

    internal fun failureGap(failure: JSONObject): JSONObject = diagnosticsGap(failure)

    private fun archivePermissionFiles(files: Map<String, String>, permissions: String): Map<String, String> =
        LinkedHashMap(files).apply {
            put("archive-permissions.json", JSONObject().put("permissions", permissions).toString())
            this["meta.json"]?.let { original ->
                runCatching { boundedDiagnosticJson(JSONObject(original).put("archivePermissions", permissions).toString(), 120 * 1024) }
                    .getOrNull()?.let { this["meta.json"] = it }
            }
        }

    private fun replaceArchive(temporary: File, out: File) {
        try {
            Files.move(temporary.toPath(), out.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: AtomicMoveNotSupportedException) {
            Files.move(temporary.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
    }

    /** Sanitize once; both permission variants reuse the same bounded evidence. */
    internal fun prepareArchiveFiles(files: Map<String, String>): Map<String, String> {
        val prepared = files.mapValues { (name, original) ->
            val isJson = name.endsWith(".json", ignoreCase = true)
            val sanitized = if (isJson) LogRedactor.redactJson(original, currentToken()) else sanitize(original)
            if (isJson) boundedDiagnosticJson(sanitized, 120 * 1024)
            else boundedDiagnosticText(sanitized, 120 * 1024)
        }.toMutableMap()
        val omissions = JSONArray()
        // An uncompressed budget also bounds incompressible ZIPs, reserving headers and audit entries.
        val totalBudget = MAX_ARCHIVE_BYTES - 128 * 1024
        fun size() = prepared.values.sumOf { it.toByteArray(Charsets.UTF_8).size.toLong() }
        fun priority(name: String) = when {
            name.matches(Regex("crash-[1-5]\\.txt")) -> 0
            name in setOf("app-prev.log", "lastSession.json", "crash-stats.json") -> 1
            name in setOf("anr-latest.txt", "native-latest.txt", "crash-latest.txt") -> 2
            else -> 3
        }
        for (name in prepared.keys.sortedBy(::priority)) {
            if (size() <= totalBudget) break
            if (priority(name) == 3) continue
            prepared[name] = if (name.endsWith(".json")) "{\"omitted\":\"archive byte budget\"}"
                else "[omitted historical evidence: archive byte budget]"
            omissions.put(name)
        }
        // Core evidence keeps at least 32 KiB per entry; recent app.log receives its own full allowance.
        for (name in prepared.keys.toList()) {
            if (size() <= totalBudget) break
            if (name in setOf("app.log", "playback-failure.json", "errors.json", "sources.json", "diagnostics-gap.json")) continue
            val previous = prepared.getValue(name)
            val smaller = if (name.endsWith(".json")) boundedDiagnosticJson(previous, 32 * 1024)
                else boundedDiagnosticText(previous, 32 * 1024)
            if (smaller != previous) { prepared[name] = smaller; omissions.put(name) }
        }
        prepared["archive-omissions.json"] = JSONObject().put("entries", omissions)
            .put("reason", "historical then secondary evidence reduced; current log tail reserved").toString()
        return prepared
    }

    private fun writeArchiveContents(out: File, files: Map<String, String>): File {
        var completed = false
        try {
            ZipOutputStream(out.outputStream().buffered()).use { zip ->
                files.forEach { (name, bounded) ->
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(bounded.toByteArray(Charsets.UTF_8))
                    zip.closeEntry()
                }
            }
            if (out.length() > MAX_ARCHIVE_BYTES) throw IllegalStateException("诊断包超过 2MB")
            completed = true
            return out
        } finally {
            if (!completed) out.delete()
        }
    }

    fun sanitize(text: String): String {
        val sanitized = redactDiagnosticSecrets(text, currentToken())
        return if (sanitized.startsWith("[基础]") || sanitized.startsWith("[鍩虹]")) {
            sanitized.replace(Regex("(?m)^视频动态范围:.*(?:\\r?\\n)?"), "") +
                "\n视频动态范围: ${AppRuntime.currentVideoRange} / 引擎: ${AppRuntime.activePlayerEngine}\n"
        } else sanitized
    }

    private fun currentToken(): String = AppRuntime.session?.token ?: AppRuntime.client?.token
        ?: AppRuntime.prefs?.token.orEmpty()
}

/** One redaction policy for both log ingestion and diagnostic export. No Android dependencies. */
object LogRedactor {
    private const val SECRET_KEYS =
        "api_key|apikey|x-emby-token|x-emby-authorization|x-mediabrowser-token|access_token|accesstoken|access-token|authorization|password|passwd|pw|token|cookie|set-cookie|pass|pwd|secret|jsessionid"
    private const val BASE_URL_KEYS = "baseUrl|base_url"
    private val logKeys = "$SECRET_KEYS|$BASE_URL_KEYS".lowercase().split('|')

    /** Every rule needs a key and delimiter, except URL credentials and encoded keys.
     * Keep non-ASCII case folding on the original regex path across JVM and Android. */
    internal fun mayContainLogSecrets(text: String): Boolean {
        if ('%' in text || '@' in text) return true
        if (':' !in text && '=' !in text) return false
        if (text.any { it.code > 127 }) return true
        val lower = text.lowercase()
        return logKeys.any { it in lower }
    }

    private val encodedKeys = SECRET_KEYS.replace("-", "(?:-|%2d)").replace("_", "(?:_|%5f)")
    private const val QUOTED_VALUE = """"(?:\\.|[^"\\])*+"|'(?:\\.|[^'\\])*+'"""
    private val keyValue = Regex(
        """(?i)((?<![\w-])["']?(?:$SECRET_KEYS)["']?\s*[:=]\s*)($QUOTED_VALUE|(?:(?:Bearer|Basic)[ \t]+)?[^,}\s&"'<>]+)"""
    )
    private val query = Regex("""(?i)(?<![\w-])((?:$SECRET_KEYS)=)([^&\s#"'<>\\]+)""")
    private val encodedQuery = Regex(
        """(?i)(?<![\w-])((?:$encodedKeys)%3d)(%22[^\r\n]*?%22|%27[^\r\n]*?%27|[^&\s#"'<>\\]+?(?=%26|%23|%22|%27|%0[ad]|[&\s#"'<>\\]|$))"""
    )
    // Unquoted headers can contain schemes, spaces and commas. Quoted JSON keys use keyValue.
    private val header = Regex(
        """(?im)(?<![\w"'%-])((?:$SECRET_KEYS)\b[ \t]*:[ \t]*)[^\r\n]+"""
    )
    private val quotedHeader = Regex(
        """(?i)(["'])((?:$SECRET_KEYS)\b[ \t]*:[ \t]*)(?:\\[^\r\n]|(?!\1)[^\r\n])*+(\1)?"""
    )
    private val baseUrl = Regex(
        """(?i)((?<![\w-])["']?(?:$BASE_URL_KEYS)["']?\s*[:=]\s*)($QUOTED_VALUE|[^,}\s]+)"""
    )
    private val baseUrlField = Regex("""(?i)^(?:$BASE_URL_KEYS)$""")
    private val urlUserInfo = Regex("""(?i)(https?://)[^\s/?#<>"']*@""")
    private val secretField = Regex("""(?i)^(?:$SECRET_KEYS)$""")

    /** Redact JSON values structurally so punctuation in a string cannot damage the document. */
    fun redactJson(text: String, currentToken: String = ""): String = try {
        val withoutToken = if (currentToken.isNotBlank()) text.replace(currentToken, "***") else text
        val tokener = org.json.JSONTokener(withoutToken)
        val value = tokener.nextValue()
        require(tokener.nextClean() == '\u0000') { "Trailing data after JSON value" }
        redactJsonValue(value, currentToken).toString()
    } catch (_: Exception) {
        redactDiagnosticSecrets(text, currentToken)
    }

    private fun redactJsonValue(value: Any?, currentToken: String): Any = when (value) {
        is JSONObject -> JSONObject().apply {
            val keys = value.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val field = value.opt(key)
                put(key, when {
                    secretField.matches(key) -> "***"
                    baseUrlField.matches(key) -> when (field) {
                        is String -> baseUrlHost(field)
                        null, JSONObject.NULL -> JSONObject.NULL
                        else -> "***"
                    }
                    else -> redactJsonValue(field, currentToken)
                })
            }
        }
        is JSONArray -> JSONArray().apply {
            for (index in 0 until value.length()) put(redactJsonValue(value.opt(index), currentToken))
        }
        is String -> redactDiagnosticSecrets(value, currentToken)
        null -> JSONObject.NULL
        else -> value
    }

    fun redact(s: String): String {
        // Also applies to nested baseUrl fields in meta.json and last-session.json.
        val hostsOnly = s.replace(baseUrl) { match ->
            val value = match.groupValues[2]
            if (value == "null") return@replace match.value
            val quote = value.first().takeIf { it == '"' || it == '\'' }
            val raw = if (quote != null) value.substring(1, value.length - 1) else value
            val host = baseUrlHost(raw)
            match.groupValues[1] + if (quote != null) "$quote$host$quote" else host
        }
        return hostsOnly
            .replace(urlUserInfo, "$1***@")
            .replace(quotedHeader, "$1$2***$3")
            .replace(header, "$1***")
            .replace(keyValue) { it.groupValues[1] + mask(it.groupValues[2]) }
            .replace(query, "$1***")
            .replace(encodedQuery) { it.groupValues[1] + mask(it.groupValues[2]) }
    }

    private fun baseUrlHost(raw: String): String = runCatching {
        val url = raw.replace("\\/", "/")
        URI(if ("://" in url || url.startsWith("//")) url else "//$url").host
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "***"

    private fun mask(value: String): String = when {
        value.startsWith('"') -> "\"***\""
        value.startsWith('\'') -> "'***'"
        value.startsWith("%22", ignoreCase = true) -> "%22***%22"
        value.startsWith("%27", ignoreCase = true) -> "%27***%27"
        else -> "***"
    }
}
