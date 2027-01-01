package com.lumina.tv.diag

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URI

enum class DiagnosticShareMode { Minimal, Detailed }

private val diagnosticUrl = Regex("(?i)[a-z][a-z0-9+.-]*://[^\\s\"<>]+")
private val diagnosticRelativeQuery = Regex("(?i)(/[a-z0-9%._~:/-]+)(?:\\?|%3f|#|%23)[^\\s\"<>]*")
private fun withoutUrlQueries(text: String): String = diagnosticRelativeQuery.replace(diagnosticUrl.replace(text) {
    it.value.substringBefore('?').substringBefore('#').split(Regex("(?i)%3f|%23"), limit = 2).first()
}) { it.groupValues[1] }

/** One instance per archive: aliases correlate files, but cannot correlate separate exports. */
internal fun shareDiagnosticFiles(
    files: Map<String, String>,
    mode: DiagnosticShareMode = DiagnosticShareMode.Minimal,
    currentToken: String = "",
): Map<String, String> {
    val safe = files.mapValues { (name, text) ->
        withoutUrlQueries(if (name.endsWith(".json")) LogRedactor.redactJson(text, currentToken)
        else redactDiagnosticSecrets(text, currentToken))
    }
    if (mode == DiagnosticShareMode.Detailed) return safe + ("share-mode.json" to "{\"mode\":\"detailed\"}")
    val aliases = linkedMapOf<String, String>()
    fun alias(value: String): String = aliases.getOrPut(value) { "ref-${aliases.size + 1}" }
    val technical = setOf("media3", "erika", "unknown", "none", "auto", "off", "on", "success", "failed",
        "stored", "unavailable", "supported", "READY", "BUFFERING", "ENDED", "IDLE", "CERT_INVALID",
        "TLS", "TIMEOUT", "CONNECTION", "DNS", "IO", "CANCELLED", "STATE", "OTHER", "***",
        "elapsedRealtime", "ms", "boot", "load_start", "arm64-v8a", "armeabi-v7a", "bundled_manifest", "h264", "hevc", "av1", "aac", "ac3", "eac3", "dts", "flac", "mkv", "mp4", "strm")
    val sensitiveField = Regex("(?i).*(?:id|name|title|label|user|server|source|address|path|url)$")
    val routeParts = setOf("emby", "Users", "Items", "Videos", "Audio", "Images", "Primary", "Backdrop",
        "PlaybackInfo", "Subtitles", "stream", "stream.m3u8", "stream.mp4")
    fun pathTemplate(value: String): String {
        val path = runCatching { URI(value).rawPath }.getOrNull() ?: value.substringBefore('?').substringBefore('#')
        val parts = path.split('/', '\\').filter(String::isNotBlank)
        return "<path>/" + parts.joinToString("/") { if (it in routeParts) it else alias(it) }
    }
    fun scrub(value: Any?, key: String = ""): Any = when (value) {
        is JSONObject -> JSONObject().apply {
            value.keys().forEach { field -> put(field, scrub(value.opt(field), field)) }
        }
        is JSONArray -> JSONArray().apply { for (i in 0 until value.length()) put(scrub(value.opt(i), key)) }
        is String -> when {
            value.isEmpty() -> ""
            key in setOf("source", "estimateSource", "transferSource", "completedEstimateSource") && value in setOf(
                "current", "historical", "lastSession", "unknown", "Media3.BandwidthMeter",
                "DataSource.TransferListener; video boundary only",
                "completed media bytes / summed load duration; not live throughput") -> value
            key.contains("url", true) || key.contains("path", true) || "://" in value || value.startsWith('/') -> pathTemplate(value)
            !sensitiveField.matches(key) && value in technical -> value
            key == "versionName" && value.matches(Regex("[0-9]+(?:\\.[0-9]+){1,3}")) -> value
            else -> alias(value)
        }
        is Number -> if (sensitiveField.matches(key)) alias(value.toString()) else value
        null -> JSONObject.NULL
        else -> value
    }
    fun parse(text: String): Any? = runCatching {
        val tokener = JSONTokener(text)
        val value = tokener.nextValue()
        require(tokener.nextClean() == '\u0000' && (value is JSONObject || value is JSONArray))
        value
    }.getOrNull()
    val structured = safe.filterKeys { it.endsWith(".json") }.mapValues { (_, text) -> parse(text)?.let { scrub(it) } }
    val technicalFields = ("schemaVersion engine active prefs kernels state positionMs bufferedPositionMs durationMs " +
        "exception class message cause stackFrames http status url timings dns connect tls firstByte total attempts " +
        "attemptCount requestHeaders responseContentType redirectChain media3 errorCode errorCodeName rendererName mediaPeriodId " +
        "audio video codec mime channels sampleRate bitrate width height frameRate frames droppedFrames bufferingCount " +
        "environment native abi hdr selectionReason decoder name hardwareAccelerated initResult fallbackHistory audioDecode " +
        "timeline loadStartedMs failureElapsedMs sessionId generation loadIdentity load sourceFormat input rawResult probe " +
        "api finalSelection watchdogReason stateAgeMs bytesUnchangedForMs bandwidthMbps requestedBitrateBps " +
        "app device android display versionName versionCode sdk model manufacturer memory outcome credentialStorage " +
        "keystoreReliable ciphertextOrphaned media id seriesName container size isStrm playback tracks streams errors " +
        "index type language isExternal selected enabled reason missing truncated count startMs endMs fingerprint " +
        "clock timeUnit timeOrigin elapsedOrigin clockOrderValid loadStartedElapsedRealtimeMs failureElapsedRealtimeMs " +
        "networkProgress observationOnly networkBytes cacheOrLocalBytes lastNetworkReceiveElapsedRealtimeMs " +
        "networkBytesUnchangedForMs bandwidthSampleAgeMs bandwidthSampleBytes bandwidthEstimateBps estimateSource transferSource " +
        "legacyWatchdogBytes legacyBytesUnchangedForMs activeTransfers completedLoadBytes completedLoadThroughputBps " +
        "completedLoadSampleAgeMs completedEstimateSource source scenario applicable runtimeAbi runtimeVersion versionEvidence " +
        "erikaBundledVersion erikaBundledCommit queryIdentity cacheHit searchCacheHit externalIdsCacheHit " +
        "buildIdentity baseApkSha256 baseApkSha256DurationMs baseApkSha256Source r8MappingSha256").split(' ').toSet()
    // Unknown/dynamic keys can contain a user's title or ID too; only schema keys remain verbatim.
    fun scrubKeys(value: Any?): Any = when (value) {
        is JSONObject -> JSONObject().apply { value.keys().forEach { put(if (it in technicalFields) it else alias(it), scrubKeys(value.opt(it))) } }
        is JSONArray -> JSONArray().apply { for (i in 0 until value.length()) put(scrubKeys(value.opt(i))) }
        null -> JSONObject.NULL
        else -> value
    }
    val result = linkedMapOf<String, String>()
    safe.forEach { (name, text) ->
        result[name] = structured[name]?.let { scrubKeys(it).toString() } ?: run {
            val refs = aliases.filterKeys { it.length >= 3 && text.contains(it) }.values.distinct()
            val summary = JSONObject().put("omitted", "free text omitted in minimal share mode")
                .put("references", JSONArray(refs)).toString()
            summary
        }
    }
    val categories = listOf("CERT_INVALID", "SSLHandshakeException", "SocketTimeoutException", "ConnectException",
        "UnknownHostException", "OutOfMemoryError").filter { kind -> safe.values.any { kind in it } }
    result["share-mode.json"] = JSONObject().put("mode", "minimal").put("failureCategories", JSONArray(categories))
        .put("freeText", "omitted").put("identities", "archive-local aliases").put("paths", "templates; no queries").toString()
    return result
}
