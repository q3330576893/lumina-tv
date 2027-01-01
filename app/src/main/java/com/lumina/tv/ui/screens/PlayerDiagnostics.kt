package com.lumina.tv.ui.screens

import android.content.Context
import android.os.Looper
import com.lumina.tv.diag.LatestDiagnosticWrite
import com.lumina.tv.diag.LogRedactor
import com.lumina.tv.diag.PageLog
import com.lumina.tv.diag.boundedDiagnosticJson
import com.lumina.tv.diag.readDiagnosticTail
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.MediaSource
import com.lumina.tv.data.TmdbClient
import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.diag.DiagPayload
import com.lumina.tv.diag.PlaybackFailureStore
import com.lumina.tv.diag.NetLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import com.lumina.tv.player.AudioCapabilities
import com.lumina.tv.player.AudioCodecMatrix
import com.lumina.tv.player.AudioSupport
import com.lumina.tv.player.AudioOutputSnapshot
import com.lumina.tv.player.PlaybackDiagnostics
import com.lumina.tv.player.PlaybackFailureInput
import com.lumina.tv.player.PlaybackLoadKey
import com.lumina.tv.player.PlaybackLoadDetailSnapshot
import com.lumina.tv.player.playbackFailureJson
import com.lumina.tv.player.PlayerLifecycle
import com.lumina.tv.player.displayHdrDiagnostic
import com.lumina.tv.player.readDisplayHdrTypes
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

internal data class PlaybackFailureObservation(
    val event: String,
    val engine: String?,
    val state: Int?,
    val positionMs: Long?,
    val bufferedPositionMs: Long?,
    val watchdogReason: String?,
    val stateAgeMs: Long?,
    val bytesUnchangedForMs: Long?,
    val bandwidthMbps: Double?,
    val requestedBitrateBps: Long?,
)

internal class PlaybackObservationClock {
    private var generation: Int? = null
    private var state: Int? = null
    private var stateAt: Long? = null
    private var bytes: Long? = null
    private var bytesAt: Long? = null

    fun sample(load: Int, now: Long, currentState: Int?, currentBytes: Long?): Pair<Long?, Long?> {
        if (generation != load) {
            generation = load
            state = null; stateAt = null; bytes = null; bytesAt = null
        }
        if (currentState == null) { state = null; stateAt = null }
        else if (state != currentState) { state = currentState; stateAt = now }
        if (currentBytes == null) { bytes = null; bytesAt = null }
        else if (bytes != currentBytes) { bytes = currentBytes; bytesAt = now }
        return stateAt?.let { (now - it).coerceAtLeast(0) } to bytesAt?.let { (now - it).coerceAtLeast(0) }
    }
}

internal fun observedPlaybackFailure(input: PlaybackFailureInput, observation: PlaybackFailureObservation): JSONObject =
    playbackFailureJson(input).apply {
        put("event", observation.event)
        put("engine", observation.engine ?: JSONObject.NULL)
        put("state", observation.state ?: JSONObject.NULL)
        put("positionMs", observation.positionMs ?: JSONObject.NULL)
        put("bufferedPositionMs", observation.bufferedPositionMs ?: JSONObject.NULL)
        put("watchdogReason", observation.watchdogReason ?: JSONObject.NULL)
        put("stateAgeMs", observation.stateAgeMs ?: JSONObject.NULL)
        put("bytesUnchangedForMs", observation.bytesUnchangedForMs ?: JSONObject.NULL)
        put("bandwidthMbps", observation.bandwidthMbps ?: JSONObject.NULL)
        put("requestedBitrateBps", observation.requestedBitrateBps ?: JSONObject.NULL)
    }

internal fun observedAudioOutput(
    audioOutputSnapshot: AudioOutputSnapshot?, sessionId: String, load: PlaybackLoadKey,
    activeEngine: String, actualAudioIndex: Int?,
): JSONObject {
    val actualOutputSnapshot = audioOutputSnapshot?.takeIf { snapshot ->
        val binding = snapshot.binding
        binding.scopeId == sessionId && binding.itemId == load.itemId &&
            binding.sourceId == (load.sourceId ?: "unknown") && binding.engine == activeEngine &&
            binding.generation == load.generation &&
            binding.trackId == (actualAudioIndex?.toString() ?: "unknown")
    }

    return actualOutputSnapshot?.json()
        ?: JSONObject().put("value", "unknown").put("confidence", "UNKNOWN")
}

internal fun AudioCapabilities.diagnosticProbe(): JSONObject = probe?.json() ?: JSONObject()
    .put("api", JSONObject.NULL).put("input", JSONObject.NULL).put("rawResult", JSONObject.NULL)
    .put("state", "not_collected")

internal fun buildPlayerDiagPayload(
    context: Context,
    outcome: String,
    activeEngine: String,
    item: MediaItem,
    playbackSource: MediaSource?,
    load: PlaybackLoadDetailSnapshot,
    audioDecodeMode: String,
    audioSupport: String,
    audioCaps: AudioCapabilities,
    degraded: Boolean,
    engineSwitchTrace: List<String>,
    exo: ExoPlayer?,
    failurePhase: String,
    showControls: Boolean,
    buffering: Boolean,
    error: String?,
    position: Long,
    activeVideoDecoder: String?,
    dvDecoderPath: String?,
    playbackStatusNotice: String?,
    phaseTimes: JSONObject,
    droppedFrames: Long,
    renderedFrames: Long,
    bufferingCount: Int,
    bufferingDurationMs: Long,
    duration: Long,
    playbackDiagnostics: PlaybackDiagnostics,
    playbackFailure: String,
    selectedAudioStreamIndex: Int?,
    audioOutputSnapshot: AudioOutputSnapshot?,
): DiagPayload {
    check(Looper.myLooper() == Looper.getMainLooper()) { "Player diagnostics require main" }
    if (exo != null) check(exo.applicationLooper == Looper.getMainLooper()) { "Player applicationLooper must be main" }
    val videoStream = playbackSource?.streams?.firstOrNull { it.type == "Video" }
    val isDolbyVision = videoStream?.let {
        val range = it.videoRangeType.orEmpty().uppercase().filter(Char::isLetterOrDigit)
        val profile = it.profile.orEmpty().uppercase().filter(Char::isLetterOrDigit)
        val display = (it.displayTitle.orEmpty() + " " + it.title.orEmpty()).uppercase().filter(Char::isLetterOrDigit)
        range.startsWith("DOVI") || range == "DOLBYVISION" || range == "DOVIINVALID" ||
            (it.dvProfile ?: 0) > 0 || profile.contains("DVHE") || profile.contains("DVH1") ||
            profile.contains("DVPROFILE") || profile.contains("DOLBYVISION") ||
            display.contains("DOVI") || display.contains("DOLBYVISION")
    } ?: false
    val phases = JSONObject(phaseTimes.toString())
    val loadIdentity = (if (load.current) playbackDiagnostics.identityJson() else JSONObject().put("state", "stale"))
        .put("generation", load.key.generation).put("itemId", load.key.itemId)
        .put("sourceId", load.key.sourceId ?: JSONObject.NULL)
    val timeline = phases.optJSONObject("timeline") ?: JSONObject()
    val progress = phases.optJSONObject("progress") ?: JSONObject().put("timelineUnverified", true)
    val actualDecoder = if (load.current) playbackDiagnostics.actualDecoder(activeEngine) else JSONObject.NULL
    val actualAudioIndex = selectedAudioStreamIndex
    val actualOutput = if (!load.current) JSONObject.NULL else observedAudioOutput(
        audioOutputSnapshot, playbackDiagnostics.sessionId, load.key, activeEngine, actualAudioIndex)
    val displayHdrTypes = readDisplayHdrTypes(context)
    val audioStream = playbackSource?.audioStreams?.firstOrNull { it.index == actualAudioIndex }
    val audioCapabilitySummary = AudioCodecMatrix.currentAudioSupport(audioCaps)
    val audioProbe = audioCaps.diagnosticProbe()
    val meta = DiagExporter.baseMeta(context, outcome)
        .put("load", loadIdentity)
        .put("display", JSONObject().put("hdr", displayHdrDiagnostic(displayHdrTypes)?.let(::JSONArray) ?: JSONObject.NULL))
        .put("engine", DiagExporter.engineMeta(activeEngine)
            .put("audioSupport", JSONObject()
                .put("maxChannels", audioCapabilitySummary.maxChannels)
                .put("passthrough", JSONArray(audioCapabilitySummary.codecs
                    .filterValues { it == AudioSupport.PASSTHROUGH }.keys.sorted()))
                .put("probe", audioProbe))
            .put("liveVideoDecoders", PlayerLifecycle.registry.liveVideoDecoders)
            .put("videoDecoderCountScope", "media3_callbacks"))
        .put("media", JSONObject()
            .put("id", item.id)
            .put("name", item.name)
            .put("seriesName", item.seriesName ?: JSONObject.NULL)
            .put("container", playbackSource?.container ?: JSONObject.NULL)
            .put("size", playbackSource?.size ?: 0L)
            .put("isStrm", playbackSource?.container?.contains("strm", true) == true)
            .put("video", JSONObject()
                .put("dolbyVision", isDolbyVision)
                .put("profile", videoStream?.profile ?: JSONObject.NULL)
                .put("videoRangeType", videoStream?.videoRangeType ?: JSONObject.NULL)
                .put("dvProfile", videoStream?.dvProfile ?: JSONObject.NULL)
                .put("displayTitle", videoStream?.displayTitle ?: JSONObject.NULL)
                .put("decoderName", activeVideoDecoder ?: JSONObject.NULL)
                .put("decoderPath", dvDecoderPath ?: JSONObject.NULL)))
        .put("playback", load.playbackJson()
            .put("phasesMs", phases)
            .put("timeline", timeline)
            .put("progress", progress)
            .put("frameStability", JSONObject().put("droppedFrames", droppedFrames)
                .put("framesWithProcessingOffset", renderedFrames).put("bufferingCount", bufferingCount)
                .put("bufferingDurationMs", bufferingDurationMs)
                .put("sourceFps", videoStream?.frameRate ?: JSONObject.NULL)
                .put("firstFrameLatencyMs", phases.opt("firstFrameMs"))))
        .put("audioDecode", JSONObject()
            .put("load", loadIdentity)
            .put("sourceFormat", JSONObject()
                .put("container", playbackSource?.container ?: "unknown")
                .put("selectedAudioStreamIndex", actualAudioIndex ?: "unknown")
                .put("codec", audioStream?.codec ?: "unknown")
                .put("channels", audioStream?.channels ?: "unknown")
                .put("audioStreams", JSONArray().apply {
                    playbackSource?.audioStreams.orEmpty().forEach { stream ->
                        put(JSONObject().put("index", stream.index).put("codec", stream.codec ?: "unknown")
                            .put("channels", stream.channels ?: "unknown").put("sampleRate", stream.sampleRate ?: "unknown"))
                    }
                }))
            .put("selectionPolicy", JSONObject()
                .put("requestedAudioMode", audioDecodeMode)
                .put("audioSupportAssessment", audioSupport)
                .put("declareDtsDirectPlay", AppRuntime.prefs?.declareDtsDirectPlay ?: false)
                .put("selectedEngine", activeEngine).put("negotiatedPlayMethod", load.playMethod))
            .put("actualDecoder", actualDecoder)
            .put("actualAudioOutput", actualOutput))
        .put("engineSwitchTrace", JSONArray(engineSwitchTrace))
    val streams = JSONArray().apply {
        playbackSource?.streams.orEmpty().forEach { stream ->
            put(JSONObject()
                .put("Index", stream.index).put("Type", stream.type).put("Codec", stream.codec ?: JSONObject.NULL)
                .put("Profile", stream.profile ?: JSONObject.NULL).put("Level", stream.level ?: JSONObject.NULL)
                .put("DvProfile", stream.dvProfile ?: JSONObject.NULL).put("VideoRangeType", stream.videoRangeType ?: JSONObject.NULL)
                .put("Width", stream.width ?: JSONObject.NULL).put("Height", stream.height ?: JSONObject.NULL)
                .put("BitRate", stream.bitRate ?: JSONObject.NULL).put("Channels", stream.channels ?: JSONObject.NULL)
                .put("SampleRate", stream.sampleRate ?: JSONObject.NULL).put("IsDefault", stream.isDefault)
                .put("DisplayTitle", stream.displayTitle ?: JSONObject.NULL).put("Language", stream.language ?: JSONObject.NULL))
        }
    }
    val tracks = JSONArray().apply {
        if (load.current) exo?.currentTracks?.groups.orEmpty().forEach { group ->
            val formats = JSONArray()
            for (i in 0 until group.length) {
                val f = group.getTrackFormat(i)
                formats.put(JSONObject()
                    .put("sampleMimeType", f.sampleMimeType ?: JSONObject.NULL)
                    .put("id", f.id ?: JSONObject.NULL).put("label", f.label ?: JSONObject.NULL)
                    .put("language", f.language ?: JSONObject.NULL)
                    .put("codecs", f.codecs ?: JSONObject.NULL).put("bitrate", f.bitrate)
                    .put("width", f.width).put("height", f.height).put("sampleRate", f.sampleRate)
                    .put("channelCount", f.channelCount).put("selected", group.isTrackSelected(i))
                    .put("supported", group.isTrackSupported(i)))
            }
            put(JSONObject().put("type", group.type).put("length", group.length).put("formats", formats))
        }
    }
    val errors = load.errorsJson(pageError = error)
        .put("engine", activeEngine)
        .put("failurePhase", failurePhase)
        .put("decoderName", activeVideoDecoder ?: JSONObject.NULL)
        .put("dolbyVision", isDolbyVision)
        .put("dvProfile", videoStream?.dvProfile ?: JSONObject.NULL)
        .put("videoRangeType", videoStream?.videoRangeType ?: JSONObject.NULL)
        .put("profile", videoStream?.profile ?: JSONObject.NULL)
        .put("displayTitle", videoStream?.displayTitle ?: JSONObject.NULL)
        .put("externalLinks", runCatching { JSONObject(TmdbClient.externalLinkDiagnosticSnapshot(AppRuntime.sessionSummary?.accountScope, item.id)) }.getOrNull() ?: JSONObject.NULL)
        .put("decoderPath", dvDecoderPath ?: JSONObject.NULL)
        .put("hasPlaybackError", error != null)
        .put("hasPlaybackNotice", playbackStatusNotice != null)
        .put("finalReason", error ?: playbackStatusNotice ?: JSONObject.NULL)
        .put("metrics", if (load.current) playbackDiagnostics.snapshot(android.os.SystemClock.elapsedRealtime())
            .put("droppedFrames", droppedFrames)
            .put("droppedFramesScope", "screen-session") else JSONObject().put("state", "stale"))
    return DiagPayload(
        metaJson = meta.toString(2),
        playbackInfoJson = load.playbackInfoJson,
        streamsJson = JSONObject().put("MediaStreams", streams).toString(2),
        tracksJson = JSONObject().put("groups", tracks).toString(2),
        errorsJson = errors.toString(2),
        appLog = "",
        playbackFailureJson = playbackFailure,
        uiText = buildString {
            appendLine("screen=${AppRuntime.screenLabel}")
            appendLine("media=${item.name} / ${item.seriesName ?: "no series"}")
            appendLine("source=${playbackSource?.name ?: load.key.sourceId ?: "unknown"}")
            appendLine("playMethod=${load.playMethod} urlType=${load.urlType}")
            appendLine("showControls=$showControls buffering=$buffering degraded=$degraded")
            appendLine("positionMs=$position durationMs=$duration activeEngine=$activeEngine videoRange=${AppRuntime.currentVideoRange}")
            appendLine("timeline: origin=${timeline.optString("origin", "UNKNOWN")} offset=${timeline.opt("offsetMs") ?: "null"} confidence=${timeline.optString("confidence", "UNMEASURED")} evidence=${timeline.optString("evidence", "no-sample")}")
            appendLine("timeline=${if (progress.optBoolean("timelineUnverified", true)) "unmeasured" else "measured"} locked=${timeline.optBoolean("locked")}")
            appendLine("progress: contentPos=${progress.opt("contentPos") ?: "null"} playerPos=${progress.opt("playerPos") ?: "null"} unverified=${progress.optBoolean("timelineUnverified", true)}")
            appendLine("decoder=${activeVideoDecoder ?: "unknown"} decoderPath=${dvDecoderPath ?: "unknown"}")
            appendLine("phase=$failurePhase phaseTimes=${phaseTimes}")
            appendLine("framesDropped=$droppedFrames framesRendered=$renderedFrames bufferingCount=$bufferingCount bufferingDurationMs=$bufferingDurationMs")
            appendLine("error=${error ?: "none"}")
            appendLine("status=${playbackStatusNotice ?: "none"}")
        },
    )
}

/** Independent of a disposed composition. Snapshots are immutable strings and writes are serialized. */
internal object ExitSessionDiagnostics {
    private val sessions = AtomicLong()
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "lumina-exit-diagnostics").apply { isDaemon = true }
    }
    private data class Snapshot(val directory: () -> File, val json: String)
    private val writes = LatestDiagnosticWrite<Snapshot>({ worker.execute(it) }) { snapshot ->
        val root = snapshot.directory().apply { mkdirs() }
        val safe = boundedDiagnosticJson(LogRedactor.redactJson(snapshot.json), 120 * 1024)
        val temporary = Files.createTempFile(root.toPath(), "last-session-", ".tmp")
        try {
            Files.write(temporary, safe.toByteArray(Charsets.UTF_8))
            try { Files.move(temporary, File(root, "last-session.json").toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, File(root, "last-session.json").toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (error: Exception) {
            PageLog.add("exitDiagnostic writeFailed=${error.javaClass.simpleName}")
            throw error
        } finally { Files.deleteIfExists(temporary) }
    }

    fun newSession(): Long = sessions.incrementAndGet()
    fun enqueue(context: Context, session: Long, frozenJson: String) {
        val app = context.applicationContext
        if (!writes.submit(session, Snapshot({ app.getExternalFilesDir(null) ?: app.filesDir }, frozenJson))) {
            PageLog.add("exitDiagnostic staleSession=$session ignored")
        }
    }
}


/** Environment capture has no player access and leaves log IO to the common bounded export path. */
internal fun environmentDiagnosticPayload(context: Context, outcome: String): DiagPayload {
    val engine = DiagExporter.engineMeta("unknown")
    val unavailable = JSONObject().put("reason", "No playback in progress").toString()
    return DiagPayload(
        metaJson = DiagExporter.baseMeta(context, outcome).put("engine", engine).toString(),
        playbackInfoJson = unavailable, streamsJson = unavailable, tracksJson = unavailable,
        errorsJson = JSONObject().put("reason", AppRuntime.prefs?.lastPlaybackAudioFailure?.ifBlank { null }
            ?: "No playback error recorded").toString(),
        appLog = "",
        uiText = "screen=${AppRuntime.screenLabel}\nplaying=${AppRuntime.nowPlaying}\nactiveEngine=unknown\nbuffering=unknown\ndegraded=unknown",
    )
}

/** Both UI entry points use this IO boundary; the ZIP formatter itself remains shared. */
internal suspend fun exportDiagnosticBundle(context: Context, logs: DiagPayload, kind: String, mode: com.lumina.tv.diag.DiagnosticShareMode = com.lumina.tv.diag.DiagnosticShareMode.Minimal): File =
    runInterruptible(Dispatchers.IO) {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        val directory = File(root, "diag").apply { mkdirs() }
        val out = File(directory, DiagExporter.archiveName(kind))
        fun tail(directory: File, name: String, limit: Int = 120 * 1024): String =
            readDiagnosticTail(File(directory, name), limit)
        fun json(name: String): String {
            val file = File(root, name)
            if (!file.isFile) return "{}"
            // JSON is a structured record, not a line log. Read a bounded prefix, then validate it.
            val bytes = file.inputStream().use { input ->
                val buffer = ByteArray(120 * 1024 + 1)
                var size = 0
                while (size < buffer.size) {
                    val count = input.read(buffer, size, buffer.size - size)
                    if (count < 0) break
                    size += count
                }
                buffer.copyOf(size)
            }
            return boundedDiagnosticJson(LogRedactor.redactJson(bytes.toString(Charsets.UTF_8)), 120 * 1024)
        }
        try {
            val appLog = DiagExporter.archiveLog()
            val files = linkedMapOf(
                "meta.json" to DiagExporter.withBuildIdentity(context, logs.metaJson), "playback-info.json" to logs.playbackInfoJson,
                "streams.json" to logs.streamsJson, "tracks.json" to logs.tracksJson, "errors.json" to logs.errorsJson,
                "playback-failure.json" to PlaybackFailureStore.forExport(context, logs.playbackFailureJson),
                "app.log" to appLog,
                "ui.txt" to logs.uiText,
                "net.json" to NetLog.exportJson(), "pages.txt" to PageLog.tail(),
                "crash-stats.json" to json("crash-stats.json"), "lastSession.json" to json("last-session.json"),
                "exitReason.json" to json("exit-reason.json"),
                "anr-latest.txt" to tail(root, "anr-latest.txt"), "native-latest.txt" to tail(root, "native-latest.txt"),
            )
            File(context.filesDir, "app-prev.log").takeIf(File::isFile)?.let { files["app-prev.log"] = readDiagnosticTail(it) }
            (1..5).forEach { n -> File(root, "crash-$n.txt").takeIf(File::isFile)?.let { files["crash-$n.txt"] = readDiagnosticTail(it) } }
            File(root, "crash-latest.txt").takeIf(File::isFile)?.let { files["crash-latest.txt"] = readDiagnosticTail(it) }
            // Explicit allowlist above: private raw native protobufs never enter a diagnostic bundle.
            DiagExporter.publishToDownloads(context, out, files, mode)
        } catch (error: Throwable) {
            // A successfully written app copy remains available even if public export fails.
            throw error
        }
    }

internal fun decoderFallbackHistory(error: Throwable?): JSONArray {
    val output = JSONArray()
    val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Throwable, Boolean>())
    val queue = ArrayDeque<Throwable>()
    error?.let(queue::addLast)
    while (queue.isNotEmpty() && output.length() < 16 && seen.size < 32) {
        val current = queue.removeFirst()
        if (!seen.add(current)) continue
        current.cause?.let(queue::addLast)
        if (current is DecoderInitializationException) {
            val codecName = current.codecInfo?.name
            output.put(JSONObject()
                .put("name", codecName ?: JSONObject.NULL)
                .put("mime", current.mimeType ?: JSONObject.NULL)
                .put("hardwareAccelerated", codecName?.let(::decoderHardwareAcceleration) ?: JSONObject.NULL)
                .put("reason", current.message?.let { LogRedactor.redact(it) } ?: JSONObject.NULL))
            current.fallbackDecoderInitializationException?.let(queue::addLast)
        }
    }
    return output
}

internal fun decoderHardwareAcceleration(name: String): Boolean? {
    if (android.os.Build.VERSION.SDK_INT < 29) return null
    return runCatching {
        android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos
            .firstOrNull { it.name == name }?.isHardwareAccelerated
    }.getOrNull()
}
