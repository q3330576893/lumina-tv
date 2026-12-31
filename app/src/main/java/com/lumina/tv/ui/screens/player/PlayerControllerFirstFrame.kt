package com.lumina.tv.ui.screens.player

import com.lumina.tv.R
import android.os.Build
import android.view.Surface
import android.view.SurfaceView
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.key.type
import androidx.media3.common.C
import androidx.media3.common.Player
import com.lumina.tv.AppRuntime
import com.lumina.tv.player.PlaybackDelivery
import com.lumina.tv.player.PlaybackFailureReason
import com.lumina.tv.player.FirstFrameAction
import com.lumina.tv.player.serverTranscodingAvailable
import com.lumina.tv.diag.PageLog
import org.json.JSONObject
import com.lumina.tv.ui.screens.*

internal fun PlayerController.matchDisplayFrameRate(surface: Surface?, fps: Float?) {
    if (AppRuntime.prefs?.matchDisplayFrameRate != true || Build.VERSION.SDK_INT < 30 || surface == null || fps == null || fps <= 0f) return
    runCatching {
        if (Build.VERSION.SDK_INT >= 31) {
            surface.setFrameRate(
                fps,
                Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS,
            )
        } else {
            @Suppress("DEPRECATION")
            surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
        }
    }.onFailure { failure ->
        PageLog.add("setFrameRate failed fps=$fps err=${failure.message ?: failure.javaClass.simpleName}")
    }
}


// 片名优先用透明 Logo：电影取自身，剧集取详情页缓存的剧集信息（通常已命中）

internal fun PlayerController.updateStalled(stalled: Boolean) {
    val now = android.os.SystemClock.elapsedRealtime()
    playbackDiagnostics.identity?.takeIf { it.generation == sessionGeneration }?.let { load ->
        playbackDiagnostics.stalled(load, stalled, now,
            firstFrameRendered && seekHint == null && !seekHoldActive && !previewActive,
            bufferingObserved = false)
    }
    if (isActuallyStalled == stalled) return
    isActuallyStalled = stalled
    showStallOverlay = false
    PageLog.add("playbackStall session=${playbackDiagnostics.sessionId} load=${playbackDiagnostics.identity} active=$stalled engine=$activeEngine playing=$isPlaying loading=$isLoading")
    if (stalled) {
        bufferingStartedAt = now
        bufferingCount++
    } else {
        if (bufferingStartedAt > 0L) bufferingDurationMs += now - bufferingStartedAt
        bufferingStartedAt = 0L
    }
}


internal fun PlayerController.updateLoading(loading: Boolean) {
    if (isLoading == loading) return
    isLoading = loading
    watchdog.onLoadingChanged(loading)
    val now = android.os.SystemClock.elapsedRealtime()
    if (loading) {
        loadingCount++
        loadingStartedAt = now
    } else if (loadingStartedAt > 0L) {
        loadingDurationMs += now - loadingStartedAt
        loadingStartedAt = 0L
    }
    phaseTimes.put("downloadLoadingCount", loadingCount).put("downloadLoadingDurationMs", loadingDurationMs)
}


internal fun PlayerController.completeMedia3AudioReady() {
    val exo = media3Player
    if (exo == null || !isCurrentMedia3() || exo.playbackState != Player.STATE_READY) return
    val groups = exo?.currentTracks?.groups.orEmpty()
    if (!media3AudioOnlyReady(groups.any { it.type == C.TRACK_TYPE_VIDEO },
            groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected })) return
    val target = currentTarget ?: return
    val now = android.os.SystemClock.elapsedRealtime()
    firstFrameRecovery.audioOnlyReady(sessionGeneration)
    media3PositionAvailable = true
    if (!firstFrameRendered) {
        // Common output-ready gate: audio-only playback has no video frame to await.
        firstFrameRendered = true
        if (readyAt == 0L) readyAt = now
        firstFrameAt = now
        phaseTimes.put("readyKind", "audio-only").put("loadToReadyMs", (readyAt - loadStartedAt).coerceAtLeast(0L))
        playbackDiagnostics.identity?.takeIf { it.generation == sessionGeneration }?.let {
            playbackDiagnostics.firstFrame(it, now, "Media3.audio-only READY")
        }
    }
    onTimelineFirstFrame(target, now)
    observeTimelinePosition(target, exo.currentPosition.takeIf { it >= 0L }, exo.duration, now)
    if (strmRestartNoticePending) {
        strmRestartNoticePending = false
        strmRestartNoticeShown = true
        showTimelineNotice("此片源未能续播，已从头播放")
    }
}


internal fun PlayerController.finishFirstFrameRecovery(reason: String) {
    firstFrameRecovery.terminate()
    recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, reason)
    audioRecoveryJob?.cancel()
    audioRecoveryJob = null
    loadJob?.cancel()
    media3Player?.pause()
    erikaBackend?.release("first-frame-terminal")
    erikaBackend = null
    updateStalled(false)
    playbackStatusNotice = null
    failurePhase = "首帧"
    PageLog.add("firstFrameGuard action=terminal reason=$reason attempts=${recoveryBudget.attempts}")
    reportError(context.getString(R.string.player_no_frame))
}


internal fun PlayerController.tickFirstFrameRecovery(now: Long) {
    if (error != null || reloadPending || !autoNextForeground) return
    val player = media3Player
    val video = player?.currentTracks?.groups.orEmpty().firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
    val surface = (attachedPlayerView.get()?.videoSurfaceView as? SurfaceView)?.holder?.surface
    val bufferingWithData = player?.playbackState == Player.STATE_BUFFERING &&
        (media3BufferedAheadMs()?.let { it >= 30_000L } == true)
    val action = firstFrameRecovery.tick(now, sessionGeneration,
        ready = activeEngine == "media3" && player?.playbackState == Player.STATE_READY,
        selectedVideo = video != null || (firstFrameRecovery.ownsRecovery || bufferingWithData) && !firstFrameRendered &&
            playbackSource?.streams.orEmpty().any { it.type == "Video" },
        surfaceValid = if (activeEngine == "media3") surface?.isValid == true else currentSurface?.isValid == true,
        playing = desiredPlaying, budget = recoveryBudget, bufferingWithData = bufferingWithData)
    if (action == null && !firstFrameRecovery.ownsRecovery) return
    val counters = player?.videoDecoderCounters
    counters?.ensureUpdated()
    val format = player?.videoFormat
    val evidence = JSONObject().put("stage", firstFrameRecovery.stage.name)
        .put("generation", sessionGeneration).put("observationEpoch", frameObservation.epoch)
        .put("surfaceValid", surface?.isValid == true)
        .put("selectedVideoTrack", video?.let { group ->
            (0 until group.length).firstOrNull(group::isTrackSelected)?.let { index ->
                JSONObject().put("group", group.mediaTrackGroup.id).put("index", index)
                    .put("id", group.getTrackFormat(index).id ?: JSONObject.NULL)
                    .put("mime", group.getTrackFormat(index).sampleMimeType ?: JSONObject.NULL)
            }
        } ?: JSONObject.NULL)
        .put("decoder", activeVideoDecoder ?: JSONObject.NULL)
        .put("decoderInitCount", counters?.decoderInitCount ?: 0)
        .put("renderedOutputBufferCount", counters?.renderedOutputBufferCount ?: 0)
        .put("output", JSONObject().put("width", format?.width ?: JSONObject.NULL)
            .put("height", format?.height ?: JSONObject.NULL).put("mime", format?.sampleMimeType ?: JSONObject.NULL)
            .put("surfaceWidth", attachedPlayerView.get()?.videoSurfaceView?.width ?: JSONObject.NULL)
            .put("surfaceHeight", attachedPlayerView.get()?.videoSurfaceView?.height ?: JSONObject.NULL))
    val previous = phaseTimes.optJSONObject("firstFrameRecovery")
    phaseTimes.put("firstFrameRecovery", evidence)
    if (action == null) {
        if (previous?.optString("stage") != firstFrameRecovery.stage.name ||
            previous.optBoolean("surfaceValid") != (surface?.isValid == true)) {
            PageLog.add("firstFrameGuard action=observe evidence=$evidence")
        }
        return
    }
    playbackDiagnostics.identity?.let { playbackDiagnostics.recovery(it, now, "first-frame:$action") }
    capturePlaybackFailure("automatic_recovery:first-frame:$action")
    PageLog.add("firstFrameGuard action=$action evidence=$evidence attempts=${recoveryBudget.attempts}")
    when (action) {
        FirstFrameAction.REBIND -> runCatching {
            player?.clearVideoSurface()
            if (surface?.isValid == true) player?.setVideoSurface(surface)
        }.onFailure { PageLog.add("firstFrameGuard rebind failed=${it.javaClass.simpleName}") }
        FirstFrameAction.RECREATE, FirstFrameAction.ALTERNATE -> {
            if (action == FirstFrameAction.ALTERNATE) {
                val next = mediaSources.firstOrNull { it.id != currentSourceId && it.id !in triedSources }
                when {
                    tunnelingEnabled && !tunnelingFallbackTried -> {
                        tunnelingFallbackTried = true
                        setTunnelingEnabled(false)
                    }
                    canTryErika() -> {
                        recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, "ready-no-frame")
                        prepareErikaFallback("first-frame")
                    }
                    next != null -> {
                        recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, "ready-no-frame")
                        triedSources = triedSources + listOfNotNull(currentSourceId)
                        currentSourceId = next.id
                        enginePinned = null
                        reloadForceTranscode = false
                    }
                    serverTranscodingAvailable(currentPlaybackSourceJson()) && !transcodeFallbackTried -> {
                        recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, "ready-no-frame")
                        transcodeFallbackTried = true
                        reloadForceTranscode = true
                    }
                    else -> { finishFirstFrameRecovery("no-alternate-path"); return }
                }
            }
            if (action == FirstFrameAction.RECREATE) {
                recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, "ready-no-frame")
                reloadForceTranscode = currentPath?.delivery == PlaybackDelivery.TRANSCODE
            }
            // tick acquired exactly one shared-budget permit; reload must not charge again.
            recovering = true
            try { requestPlaybackReload(sessionGeneration) } finally { recovering = false }
        }
        FirstFrameAction.TERMINAL -> finishFirstFrameRecovery("deadline-or-budget")
    }
}
