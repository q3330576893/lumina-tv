package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.TimelinePosition
import android.os.Build
import androidx.compose.runtime.key
import androidx.compose.ui.input.key.key
import androidx.media3.common.Player
import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.player.PlaybackFailureInput
import com.lumina.tv.diag.PlaybackFailureStore
import com.lumina.tv.AppRuntime
import com.lumina.tv.player.MpvPlayerController
import com.lumina.tv.player.MpvAvailabilityProbe
import com.lumina.tv.player.PlaybackLoadKey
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
            mpvBackend == null -> null
            mpvState.buffering -> Player.STATE_BUFFERING
            mpvState.ready -> Player.STATE_READY
            else -> Player.STATE_IDLE
        }
    }.getOrNull()
    val ages = failureObservationClock.sample(sessionGeneration, now, state, bytesLoaded.takeIf { player != null })
    return PlaybackFailureObservation(event, activeEngine, state,
        runCatching { if (activeEngine == "media3") player?.currentPosition?.takeIf { it >= 0 }
            else mpvBackend?.observedPositionMs() }.getOrNull(),
        runCatching { if (activeEngine == "media3") player?.bufferedPosition?.takeIf { it >= 0 }
            else mpvState.bufferedPositionMs }.getOrNull(),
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
            nativeVersions = JSONObject(mpvBackend?.diagnosticNativeVersions().orEmpty()),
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


internal fun PlayerController.buildDiagPayload(outcome: String): DiagPayload {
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
    val payload = buildPlayerDiagPayload(
        context, outcome, activeEngine, MpvAvailabilityProbe.process.snapshot(context),
        mpvBackend.takeIf { load.current }, item, source, load,
        audioDecodeMode, audioSupport.name, audioCaps, degraded, engineSwitchTrace, exo,
        if (load.current) failurePhase else "stale", mpvState.takeIf { load.current } ?: MpvPlayerController.State(),
        controlsVisible, isActuallyStalled, error.takeIf { load.current }, position,
        activeVideoDecoder.takeIf { load.current }, dvDecoderPath.takeIf { load.current }, playbackStatusNotice.takeIf { load.current },
        phaseTimes.takeIf { load.current } ?: JSONObject(), droppedFrames, renderedFrames, bufferingCount, bufferingDurationMs,
        duration, playbackDiagnostics, playbackHttpTrace.snapshot(playbackDiagnostics.identityJson()),
        selectedAudioStreamIndex, audioOutputLedger.current().takeIf { load.current },
    )
    val failure = PlaybackFailureStore.snapshot(playbackDiagnostics.sessionId)
    return payload.copy(playbackFailureJson = failure,
        diagnosticsGapJson = DiagExporter.failureGap(JSONObject(failure)).toString())
}
