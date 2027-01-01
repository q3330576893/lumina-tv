package com.lumina.tv.ui.screens.player

import android.content.Context
import android.os.SystemClock
import com.lumina.tv.diag.NetLog
import com.lumina.tv.diag.readDiagnosticTail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.File
import com.lumina.tv.data.TimelinePosition
import android.os.Build
import androidx.compose.runtime.key
import androidx.compose.ui.input.key.key
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import com.lumina.tv.player.AudioSupport
import com.lumina.tv.player.RendererFailure
import com.lumina.tv.player.RendererFailureRoute
import com.lumina.tv.player.classifyRendererFailure
import com.lumina.tv.player.failureTimeline
import com.lumina.tv.player.readDisplayHdrTypes
import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.player.PlaybackFailureInput
import com.lumina.tv.diag.PlaybackFailureStore
import com.lumina.tv.AppRuntime
import com.lumina.tv.player.PlaybackLoadKey
import com.lumina.tv.player.erika.ErikaFallback
import com.lumina.tv.player.erika.ErikaFailure
import com.lumina.tv.player.erika.ErikaStage
import com.lumina.tv.player.erika.freezeErikaFailure
import com.lumina.tv.player.erika.sanitizeErikaError
import com.lumina.tv.diag.DiagPayload
import com.lumina.tv.player.playbackPathJson
import com.lumina.tv.player.playbackSourceJson
import com.lumina.tv.player.AudioOutputBinding
import com.lumina.tv.diag.PageLog
import org.json.JSONArray
import org.json.JSONObject
import com.lumina.tv.ui.screens.*

internal fun PlayerController.failureObservation(event: String, reason: String? = null): PlaybackFailureObservation {
    val now = android.os.SystemClock.elapsedRealtime()
    val player = media3Player?.takeIf { isCurrentMedia3() }
    val state = runCatching {
        if (activeEngine == "media3") player?.playbackState else when {
            erikaBackend == null -> null
            erikaState.ended -> Player.STATE_ENDED
            erikaState.buffering -> Player.STATE_BUFFERING
            erikaState.ready -> Player.STATE_READY
            else -> Player.STATE_IDLE
        }
    }.getOrNull()
    val ages = failureObservationClock.sample(sessionGeneration, now, state, bytesLoaded.takeIf { player != null })
    return PlaybackFailureObservation(event, activeEngine, state,
        runCatching { if (activeEngine == "media3") player?.currentPosition?.takeIf { it >= 0 }
            else erikaBackend?.observedPositionMs() }.getOrNull(),
        runCatching { player?.bufferedPosition?.takeIf { it >= 0 } }.getOrNull(),
        reason, ages.first, ages.second,
        playbackAnalytics?.bandwidthBps?.takeIf { it > 0 }?.div(1_000_000.0), requestedBitrateBps)
}


private fun PlayerController.updateDiagnosticPaths() {
    val now = SystemClock.elapsedRealtime()
    phaseTimes.put("networkProgress", transferProgress.snapshot(sessionGeneration, now)
        .put("completedLoadBytes", playbackAnalytics?.totalBytes ?: JSONObject.NULL)
        .put("completedLoadThroughputBps", playbackAnalytics?.bandwidthBps ?: JSONObject.NULL)
        .put("completedLoadSampleAgeMs", playbackAnalytics?.lastCompletedAtMs?.let { now - it } ?: JSONObject.NULL)
        .put("completedEstimateSource", "completed media bytes / summed load duration; not live throughput"))
    phaseTimes.put("failedPaths", failureDiagnostics()).put("recoveryAttempts", recoveryBudget.attempts)
        .put("pathExclusions", JSONArray(pathFailures.exclusionHistory().map { exclusion ->
            JSONObject().put("path", playbackPathJson(exclusion.observation.path))
                .put("reason", exclusion.observation.reason.name)
                .put("elapsedRealtimeMs", exclusion.observation.timeMs)
                .put("attemptId", exclusion.observation.attemptId)
                .put("remainingAvailablePaths", exclusion.remainingAvailablePaths)
                .put("candidateScope", "known_negotiated_paths")
                .put("manualAttempt", exclusion.manualAttempt)
        }))
}

// Either callback can arrive first. Compute the renderer evidence before freezing either one.
internal fun PlayerController.captureMedia3Failure(err: PlaybackException, period: String?): RendererFailure {
    loadDetails.recordMedia3Failure(err, period)
    val rendererFailure = classifyRendererFailure(err, source = currentSourceId,
        audioSupportUnsupported = audioSupport == AudioSupport.UNSUPPORTED)
    val decoderReadback = playbackDiagnostics.actualDecoder("media3")
        .optJSONObject(if (rendererFailure.route == RendererFailureRoute.AUDIO) "audio" else "video")
        ?.optString("value")?.takeUnless { it == "unknown" }
    phaseTimes.put("rendererFailure", rendererFailure.json().apply {
        if (rendererFailure.route in setOf(RendererFailureRoute.AUDIO, RendererFailureRoute.VIDEO) &&
            rendererFailure.evidence.decoderName == null) put("decoderName", decoderReadback ?: JSONObject.NULL)
    })
    capturePlaybackFailure("Player.ERROR")
    return rendererFailure
}

internal fun PlayerController.completeFailurePeriod(error: PlaybackException, period: String?) {
    runCatching {
        PlaybackFailureStore.update(context) { history ->
            history.completePeriod(playbackDiagnostics.sessionId, sessionGeneration, error, period)
        }
    }.onFailure { PageLog.add("playbackFailure periodFailed=${it.javaClass.name}") }
}

internal fun PlayerController.capturePlaybackFailure(event: String, watchdogReason: String? = null) {
    val key = loadDetails.key
    if (key.generation != sessionGeneration || playbackDiagnostics.identity?.generation != key.generation) return
    runCatching {
        PlaybackFailureStore.update(context) { history ->
            history.record(playbackDiagnostics.sessionId, key.generation, event,
                loadDetails.media3Failure, loadDetails.mediaPeriodId) {
                freezePlaybackFailure(key, event, watchdogReason)
            }
        }
        if (event.startsWith("automatic_recovery:")) recordRecoveryResult("attempt", event)
    }.onFailure { PageLog.add("playbackFailure snapshotFailed=${it.javaClass.name}") }
}

private fun PlayerController.freezePlaybackFailure(
    key: PlaybackLoadKey, event: String, watchdogReason: String?,
): JSONObject {
    val now = SystemClock.elapsedRealtime()
    val observation = failureObservation(event, watchdogReason)
    val identity = playbackDiagnostics.identityJson()
    val http = playbackHttpTrace.snapshot(identity)
    if (event == "erika_failure") {
        phaseTimes.optJSONObject("erikaFailure")?.optInt("httpStatus")?.takeIf { it in 400..599 }?.let {
            http.put("status", it).put("statusState", "received")
        }
    }
    val media3 = loadDetails.media3Failure.takeIf { event == "Player.ERROR" }
    val failure = if (event == "load_error") loadDetails.failureThrowable else media3
    val renderer = phaseTimes.optJSONObject("rendererFailure")
    val decoderMime = (renderer?.opt("sampleMime") as? String)?.takeIf { it.isNotBlank() }
        ?: runCatching { media3Player?.takeIf { isCurrentMedia3(it) }?.videoFormat?.sampleMimeType }.getOrNull()
    val actualOutput = observedAudioOutput(audioOutputLedger.current(), playbackDiagnostics.sessionId,
        key, activeEngine, selectedAudioStreamIndex)
    updateDiagnosticPaths()
    val input = PlaybackFailureInput(
        failure = failure, playbackException = media3, http = http,
        sessionId = playbackDiagnostics.sessionId, generation = key.generation,
        loadIdentity = identity.put("generation", key.generation).put("itemId", key.itemId)
            .put("sourceId", key.sourceId ?: JSONObject.NULL),
        engine = activeEngine, decoderName = activeVideoDecoder, decoderMime = decoderMime,
        hardwareAccelerated = activeVideoDecoder?.let(::decoderHardwareAcceleration),
        initResult = when {
            media3?.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "init_failed"
            activeVideoDecoder != null -> "initialized"
            failure != null -> "not_initialized_or_not_captured"
            else -> null
        },
        fallbackHistory = decoderFallbackHistory(failure), audioProbe = audioCaps.diagnosticProbe(),
        audioSelection = JSONObject().put("requestedMode", audioDecodeMode).put("engine", activeEngine)
            .put("support", audioSupport.name.takeIf { phaseTimes.has("engineDecision") } ?: JSONObject.NULL)
            .put("selectedAudioStreamIndex", selectedAudioStreamIndex ?: JSONObject.NULL)
            .put("selectedOutput", actualOutput),
        phaseTimeline = failureTimeline(loadStartedAt, now, phaseTimes, playbackDiagnostics.snapshot(now),
            loadDetails.mediaPeriodId.takeIf { media3 != null }),
        // Bundled release evidence: third_party/erika/MANIFEST.txt; not a runtime version API.
        nativeVersions = JSONObject().put("erikaBundledVersion", "0.3.9")
            .put("erikaBundledCommit", "ef9916e9b9e8c3cd1df00d83ec0dd5a796d9ec20")
            .put("runtimeVersion", JSONObject.NULL).put("versionEvidence", "bundled_manifest")
            .put("runtimeAbi", if (android.os.Process.is64Bit()) "arm64-v8a" else "armeabi-v7a"),
        abi = JSONArray().put(if (android.os.Process.is64Bit()) "arm64-v8a" else "armeabi-v7a"),
        hdr = readDisplayHdrTypes(context)?.let(::JSONArray),
        engineSelectionReason = engineSwitchTrace.lastOrNull() ?: "preference=${AppRuntime.prefs?.playerEngine ?: "unknown"}",
    )
    return observedPlaybackFailure(input, observation)
}

internal fun PlayerController.recordRecoveryResult(result: String, event: String) {
    if (playbackDiagnostics.identity?.generation != sessionGeneration || reloadPending) return
    runCatching {
        PlaybackFailureStore.update(context) { history ->
            history.recovery(playbackDiagnostics.sessionId, sessionGeneration, result) {
                JSONObject().put("event", event).put("elapsedRealtimeMs", SystemClock.elapsedRealtime())
                    .put("engine", activeEngine).put("loadIdentity", playbackDiagnostics.identityJson())
                    .put("sourceId", loadDetails.key.sourceId ?: JSONObject.NULL)
            }
        }
    }.onFailure { PageLog.add("playbackFailure recoveryFailed=${it.javaClass.name}") }
}

internal fun PlayerController.bindAudioOutput(
    sourceId: String?,
    trackId: String?,
    engine: String = activeEngine,
    generation: Int = sessionGeneration,
): AudioOutputBinding = audioOutputLedger.bind(
    scopeId = playbackDiagnostics.sessionId,
    itemId = item.id,
    sourceId = sourceId,
    trackId = trackId,
    engine = engine,
    generation = generation,
)


internal fun PlayerController.recordTimelineDiagnostics(sample: TimelinePosition) {
    val target = currentTarget
    val calibration = target?.timeline?.calibration
    phaseTimes.put("timeline", JSONObject()
        .put("origin", target?.timelineOrigin?.name ?: "UNKNOWN")
        .put("offsetMs", calibration?.offsetMs ?: JSONObject.NULL)
        .put("confidence", calibration?.confidence?.name ?: "UNMEASURED")
        .put("evidence", calibration?.evidence ?: "no-playback-target")
        .put("locked", target?.timeline?.locked ?: false))
    phaseTimes.put("progress", JSONObject()
        .put("contentPos", sample.contentPositionMs ?: JSONObject.NULL)
        .put("playerPos", sample.playerPositionMs ?: JSONObject.NULL)
        .put("timelineUnverified", sample.timelineUnverified))
}


internal fun PlayerController.failureDiagnostics(): JSONArray = JSONArray(pathFailures.snapshot().map { failure ->
        JSONObject().put("source", failure.path.sourceId).put("engine", failure.path.engine)
            .put("delivery", failure.path.delivery.name).put("audioTrack", failure.path.audioTrack)
            .put("audioMode", failure.path.audioMode).put("requestVariant", failure.path.requestVariant)
            .put("reason", failure.reason.name).put("generation", failure.generation).put("detail", failure.detail)
            .put("attemptId", failure.attemptId).put("elapsedRealtimeMs", failure.timeMs)
            .put("evidence", failure.evidence)
    })


internal fun PlayerController.currentLoadKey() = PlaybackLoadKey(sessionGeneration, item.id, currentSourceId ?: loadCoordinator.sourceId)


internal fun PlayerController.currentPlaybackSourceJson() =
    playbackSourceJson(loadDetails.playbackInfoJson(currentLoadKey()), currentSourceId)


internal data class PlaybackDiagBundle(val payload: DiagPayload, val erikaStatsJson: String?)

internal fun PlayerController.traceEngineSwitch(from: String, to: String, sourceId: String, reason: String) {
    engineSwitchTrace.add("$from->$to sourceId=$sourceId generation=$sessionGeneration $reason")
}

private fun PlayerController.erikaStatsSnapshot(generation: Int, sourceId: String?): String {
    val state = erikaState
    return JSONObject().put("source", "current").put("engine", "erika").put("generation", generation)
        .put("sourceId", sourceId ?: JSONObject.NULL)
        .put("renderedFrames", state.renderedFrames).put("droppedFrames", state.backpressureDrops ?: 0L)
        .put("droppedFramesSupported", state.backpressureDrops != null)
        .put("droppedFramesScope", "video_frame_backpressure_drops")
        .put("bufferingCount", state.bufferStats.count)
        .put("bufferingDurationMs", state.bufferStats.durationAt(SystemClock.elapsedRealtime()))
        .put("loadToFirstFrameMs", phaseTimes.opt("loadToFirstFrameMs") ?: JSONObject.NULL)
        .toString()
}

internal fun erikaFailureLogLine(failure: ErikaFailure): String {
    val message = failure.rawMessage?.let(::sanitizeErikaError) ?: failure.kind.name
    return "Erika open failed operation=${failure.operation} status=${failure.status} http=${failure.httpStatus} msg=$message".take(300)
}

internal fun PlayerController.captureErikaFailure(
    sourceId: String, generation: Int, stage: ErikaStage, failure: ErikaFailure, reason: String,
    url: String, headerNames: Set<String>, startPositionMs: Long,
): ErikaFallback? {
    if (!isCurrentLoad(generation) || currentPath?.sourceId != sourceId || reloadPending) return null
    val stats = erikaStatsSnapshot(generation, sourceId)
    val probe = erikaState.probe
    val snapshot = freezeErikaFailure(phaseTimes, sourceId, generation, stage, failure, url, headerNames,
        startPositionMs, probe.copy(
            surfaceWxH = probe.surfaceWxH ?: currentSurfaceSize?.let { "${it.first}x${it.second}" },
            surfaceScale = probe.surfaceScale ?: context.resources.displayMetrics.density.toDouble(),
        ), SystemClock.elapsedRealtime(), stats) ?: return null
    capturePlaybackFailure("erika_failure")
    PageLog.add(erikaFailureLogLine(failure))
    return ErikaFallback(reason, stats, snapshot)
}

internal fun PlayerController.buildDiagPayload(outcome: String): PlaybackDiagBundle {
    val exo = media3Player
    check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
    if (exo != null) check(exo.applicationLooper == android.os.Looper.getMainLooper())
    updateDiagnosticPaths()
    val load = loadDetails.snapshot(currentLoadKey())
    val source = playbackSource?.takeIf { load.current && load.urlType in setOf("static", "hls") && it.id == load.key.sourceId }
    val erika = erikaState.takeIf { activeEngine == "erika" && load.current }
    // The load coordinator clears erikaState before source negotiation, ahead of openErika.
    val frames = erika?.renderedFrames ?: renderedFrames
    val drops = if (erika != null) erika.backpressureDrops ?: 0L else droppedFrames
    val buffers = erika?.bufferStats?.count ?: bufferingCount
    val bufferMs = erika?.bufferStats?.durationAt(SystemClock.elapsedRealtime()) ?: bufferingDurationMs
    val payload = buildPlayerDiagPayload(
        context, outcome, activeEngine, item, source, load,
        audioDecodeMode, audioSupport.name, audioCaps, degraded, engineSwitchTrace, exo,
        if (load.current) failurePhase else "stale",
        controlsVisible, isActuallyStalled, error.takeIf { load.current }, position,
        activeVideoDecoder.takeIf { load.current }, dvDecoderPath.takeIf { load.current }, playbackStatusNotice.takeIf { load.current },
        phaseTimes.takeIf { load.current } ?: JSONObject(), drops, frames, buffers, bufferMs,
        duration, playbackDiagnostics, PlaybackFailureStore.snapshot(playbackDiagnostics.sessionId),
        selectedAudioStreamIndex, audioOutputLedger.current().takeIf { load.current },
    )
    val stats = when {
        !load.current -> null
        erika != null && erikaBackend?.generation == load.key.generation ->
            erikaStatsSnapshot(load.key.generation, load.key.sourceId)
        else -> erikaFallbacks[load.key.sourceId]?.statsJson?.let {
            JSONObject(it).put("source", "historical").toString()
        }
    }
    return PlaybackDiagBundle(payload, stats)
}

// The shared DiagPayload has a fixed archive entry list. Keep the extra entry local to Erika.
internal suspend fun exportDiagnosticBundle(context: Context, bundle: PlaybackDiagBundle, kind: String, mode: com.lumina.tv.diag.DiagnosticShareMode = com.lumina.tv.diag.DiagnosticShareMode.Minimal): File {
    val logs = bundle.payload
    val stats = bundle.erikaStatsJson ?: return exportDiagnosticBundle(context, logs, kind, mode)
    return runInterruptible(Dispatchers.IO) {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        val directory = File(root, "diag").apply { mkdirs() }
        val out = File(directory, DiagExporter.archiveName(kind))
        val files = linkedMapOf(
            "meta.json" to DiagExporter.withBuildIdentity(context, logs.metaJson),
            "stats.json" to stats,
            "playback-info.json" to logs.playbackInfoJson, "streams.json" to logs.streamsJson,
            "tracks.json" to logs.tracksJson, "errors.json" to logs.errorsJson,
            "playback-failure.json" to PlaybackFailureStore.forExport(context, logs.playbackFailureJson),
            "app.log" to DiagExporter.archiveLog(), "ui.txt" to logs.uiText,
            "net.json" to NetLog.exportJson(), "pages.txt" to PageLog.tail(),
            "anr-latest.txt" to readDiagnosticTail(File(root, "anr-latest.txt")),
            "native-latest.txt" to readDiagnosticTail(File(root, "native-latest.txt")),
        )
        // Bound historical input before the shared archive writer redacts and validates JSON.
        for (name in listOf("crash-stats.json", "last-session.json", "exit-reason.json")) {
            val file = File(root, name)
            val entry = if (name == "last-session.json") "lastSession.json" else name
            files[entry] = if (!file.isFile) "{}" else file.inputStream().buffered().use { input ->
                val bytes = ByteArray(120 * 1024 + 1)
                var size = 0
                while (size < bytes.size) {
                    val count = input.read(bytes, size, bytes.size - size)
                    if (count <= 0) break
                    size += count
                }
                String(bytes, 0, size, Charsets.UTF_8)
            }
        }
        File(context.filesDir, "app-prev.log").takeIf(File::isFile)?.let { files[it.name] = readDiagnosticTail(it) }
        for (suffix in listOf("1", "2", "3", "4", "5", "latest")) {
            val file = File(root, "crash-$suffix.txt")
            if (file.isFile) files[file.name] = readDiagnosticTail(file)
        }
        if (Thread.currentThread().isInterrupted) throw InterruptedException("Diagnostic export cancelled")
        DiagExporter.publishToDownloads(context, out, files, mode)
    }
}
