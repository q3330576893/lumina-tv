package com.lumina.tv.ui.screens.player

import android.content.Context
import android.os.SystemClock
import com.lumina.tv.diag.AppLog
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


internal fun PlayerController.capturePlaybackFailure(event: String, watchdogReason: String? = null) {
    runCatching {
        val observation = failureObservation(event, watchdogReason)
        val now = android.os.SystemClock.elapsedRealtime()
        val input = PlaybackFailureInput(
            failure = loadDetails.failureThrowable, playbackException = loadDetails.media3Failure,
            http = playbackHttpTrace.snapshot(playbackDiagnostics.identityJson()),
            sessionId = playbackDiagnostics.sessionId, generation = sessionGeneration,
            loadIdentity = playbackDiagnostics.identityJson(), engine = activeEngine,
            decoderName = activeVideoDecoder,
            decoderMime = runCatching { media3Player?.videoFormat?.sampleMimeType }.getOrNull(),
            hardwareAccelerated = activeVideoDecoder?.let(::decoderHardwareAcceleration),
            initResult = when {
                activeVideoDecoder != null -> "initialized"
                loadDetails.media3Failure?.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "init_failed"
                else -> null
            },
            fallbackHistory = JSONArray(), audioProbe = JSONObject(), audioSelection = JSONObject(),
            phaseTimeline = JSONObject().put("loadStartedMs", if (loadStartedAt > 0) 0L else JSONObject.NULL)
                .put("failureElapsedMs", if (loadStartedAt > 0) now - loadStartedAt else JSONObject.NULL)
                .put("mediaPeriodId", loadDetails.mediaPeriodId ?: JSONObject.NULL),
            nativeVersions = JSONObject(),
            abi = JSONArray(android.os.Build.SUPPORTED_ABIS), hdr = null,
            engineSelectionReason = engineSwitchTrace.lastOrNull() ?: "preference=${AppRuntime.prefs?.playerEngine}",
        )
        PlaybackFailureStore.record(context, playbackDiagnostics.sessionId, observedPlaybackFailure(input, observation))
    }.onFailure { PageLog.add("playbackFailure snapshotFailed=${it.javaClass.name}") }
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
    return JSONObject().put("engine", "erika").put("generation", generation)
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
    PageLog.add(erikaFailureLogLine(failure))
    return ErikaFallback(reason, stats, snapshot)
}

internal fun PlayerController.buildDiagPayload(outcome: String): PlaybackDiagBundle {
    val exo = media3Player
    check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
    if (exo != null) check(exo.applicationLooper == android.os.Looper.getMainLooper())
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
        duration, playbackDiagnostics, playbackHttpTrace.snapshot(playbackDiagnostics.identityJson()),
        selectedAudioStreamIndex, audioOutputLedger.current().takeIf { load.current },
    )
    val failure = PlaybackFailureStore.snapshot(playbackDiagnostics.sessionId)
    val stats = when {
        !load.current -> null
        erika != null && erikaBackend?.generation == load.key.generation ->
            erikaStatsSnapshot(load.key.generation, load.key.sourceId)
        else -> erikaFallbacks[load.key.sourceId]?.statsJson
    }
    return PlaybackDiagBundle(payload.copy(playbackFailureJson = failure,
        diagnosticsGapJson = DiagExporter.failureGap(JSONObject(failure)).toString()), stats)
}

// The shared DiagPayload has a fixed archive entry list. Keep the extra entry local to Erika.
internal suspend fun exportDiagnosticBundle(context: Context, bundle: PlaybackDiagBundle, kind: String): File {
    val logs = bundle.payload
    val stats = bundle.erikaStatsJson ?: return exportDiagnosticBundle(context, logs, kind)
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
            "diagnostics-gap.json" to logs.diagnosticsGapJson,
            "app.log" to (AppLog.snapshot() + "\n" + DiagExporter.appLogTail()), "ui.txt" to logs.uiText,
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
        DiagExporter.writeArchive(out, files)
        DiagExporter.publishToDownloads(context, out)
    }
}
