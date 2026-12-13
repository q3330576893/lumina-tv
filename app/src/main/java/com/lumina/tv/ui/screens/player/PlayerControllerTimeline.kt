package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.PlaybackStartIntent
import com.lumina.tv.data.playbackReloadIntent
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.TimelinePosition
import com.lumina.tv.player.SeekConfirmation
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.input.key.type
import androidx.media3.common.Player
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.NextEpisodeResult
import com.lumina.tv.data.MediaSource
import com.lumina.tv.player.withStopPositionSample
import com.lumina.tv.player.ManualTrackSelection
import com.lumina.tv.player.TrackMemoryType
import com.lumina.tv.player.trackMemoryIdentity
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.lumina.tv.ui.screens.*

internal fun PlayerController.manualSelection(source: MediaSource, type: TrackMemoryType, index: Int) = ManualTrackSelection(
    item.id, source.id, type, index, manualTrackInstance, sessionGeneration,
    trackMemoryIdentity(source, type.name), source)


internal fun PlayerController.matchesCurrentManual(selection: ManualTrackSelection, source: MediaSource?) = selection.matchesCurrent(
    item.id, source, selection.type, manualTrackInstance, sessionGeneration, trackMemoryIdentity(source, selection.type.name))


internal fun PlayerController.rememberConfirmedAudio(index: Int?) {
    val source = playbackSource ?: return
    val pending = pendingManualAudio ?: return
    if (matchesCurrentManual(pending, source) && pending.index == index) {
        AppRuntime.prefs?.rememberAudioTrack(item.id, pending.index, source)
        pendingManualAudio = null
    }
}


internal fun PlayerController.rememberConfirmedSubtitle(index: Int?) {
    val source = playbackSource ?: return
    val pending = pendingManualSubtitle ?: return
    if (matchesCurrentManual(pending, source) && pending.index == index) {
        AppRuntime.prefs?.rememberSubtitleTrack(item.id, "track:emby:${pending.index}", source)
        pendingManualSubtitle = null
    }
}


internal fun PlayerController.showTimelineNotice(message: String) {
    playbackStatusNotice = message
    scope.launch {
        delay(4_000L)
        if (timelineNoticeMayClear(playbackStatusNotice, message)) playbackStatusNotice = null
    }
}


internal fun PlayerController.observedPlayerPositionMs(): Long? = runCatching { val exo = media3Player; when (activeEngine) {
    "erika" -> erikaBackend?.observedPositionMs()
    "mpv" -> mpvBackend?.observedPositionMs()
    // Media3 masks its position with the requested seek until a frame is rendered.
    else -> if (media3PositionAvailable && !reloadPending && exo != null && exo.playbackState != Player.STATE_IDLE &&
        exo.currentMediaItem?.mediaId == "${item.id}:$media3LoadGeneration") {
        exo.currentPosition.takeIf { it >= 0L }
    } else null
} }.getOrNull()


internal fun PlayerController.timelinePosition(playerMs: Long?): TimelinePosition = currentTarget?.timeline?.position(playerMs)
    ?: TimelinePosition(playerMs, null)


internal fun PlayerController.reportStopInAppScope() {
    val stopClient = client ?: return
    val session = progressSession?.takeUnless { it.isClosed } ?: return
    withStopPositionSample(observedPlayerPositionMs(), lastPlayerPositionMs,
        onMissing = { PageLog.add("progress: skip Stop reason=no-position-sample") }) { playerMs ->
        val sample = timelinePosition(playerMs)
        recordTimelineDiagnostics(sample)
        // Snapshot the actual player before release; a request/seek target is never a Stop fallback.
        stopClient.reportStop(session, sample.reportPositionMs, paused = !isPlaying,
            timelineUnverified = sample.timelineUnverified, playerPositionMs = sample.playerPositionMs)
        phaseTimes.put("lastStop", stopClient.lastProgressDiagnostics)
        PageLog.add("progress: event=Stop contentPos=${sample.contentPositionMs} playerPos=${sample.playerPositionMs} unverified=${sample.timelineUnverified}")
    }
}


internal fun PlayerController.confirmSeek(playerMs: Long?, now: Long, commandFailed: Boolean = false) {
    val exo = media3Player
    val pending = seekConfirmation ?: return
    val result = if (commandFailed) SeekConfirmation.ROLLED_BACK else pending.evaluate(playerMs, now,
        playbackSpeed = if (activeEngine == "erika" || activeEngine == "mpv") speedState.effectiveSpeed else exo?.playbackParameters?.speed ?: 1f,
        paused = if (activeEngine == "erika") !erikaState.playing || erikaState.buffering else if (activeEngine == "mpv") !mpvState.playing || mpvState.buffering else exo?.isPlaying != true)
    if (result == SeekConfirmation.PENDING) return
    seekConfirmation = null
    seekConfirmationJob?.cancel()
    phaseTimes.put("seekConfirmation", JSONObject().put("state", result.name)
        .put("targetMs", pending.displayTargetMs).put("playerTargetMs", pending.playerTargetMs)
        .put("fromPlayerMs", pending.fromPlayerMs ?: JSONObject.NULL)
        .put("commandFailed", commandFailed)
        .put("playerPos", playerMs ?: JSONObject.NULL).put("elapsedMs", now - pending.requestedAtMs))
    if (result == SeekConfirmation.ROLLED_BACK) {
        seekHint = null
        showTimelineNotice("跳转未生效，已恢复实际播放位置")
    }
}


internal fun PlayerController.observeTimelinePosition(target: EmbyClient.PlaybackTarget, playerMs: Long?, playerDur: Long?, now: Long) {
    if (target !== currentTarget || reloadPending) return
    if (target.timeline.sample(playerMs, playerDur, now)) {
        val calibration = target.timeline.calibration
        target.streamStartOffsetMs = calibration.offsetMs
        loadDetails.negotiationDiagnostics.put("streamStartOffsetMs", calibration.offsetMs ?: JSONObject.NULL)
        PageLog.add("timeline: origin=${target.timelineOrigin} offset=${calibration.offsetMs} confidence=${calibration.confidence} evidence=${calibration.evidence}")
    }
    if (playerMs != null) {
        lastPlayerPositionMs = playerMs
        position = target.timeline.position(playerMs).reportPositionMs
        recoveryStartIntent = playbackReloadIntent(recoveryStartIntent, target.timeline.position(playerMs))
    }
    confirmSeek(playerMs, now)
    val sample = target.timeline.position(lastPlayerPositionMs)
    recordTimelineDiagnostics(sample)
    duration = target.durationMs ?: playerDur?.takeIf { it > 0L }?.let {
        target.playerToContentPositionMs(it) ?: it
    } ?: duration
}


internal fun PlayerController.cancelCreditsCountdown(reason: String, allowRestart: Boolean = true) {
    creditsCountdown.cancel(reason, allowRestart)
}


internal fun PlayerController.playbackPaused(): Boolean = playbackContinuationPaused(
    desiredPlaying,
    if (activeEngine == "erika") erikaState.playing else if (activeEngine == "mpv") mpvState.playing else exo?.playWhenReady == true,
    if (activeEngine == "erika") erikaState.ended else if (activeEngine == "mpv") mpvState.ended else exo?.playbackState == Player.STATE_ENDED,
)


internal fun PlayerController.switchEpisode(next: MediaItem, reportStop: Boolean = true) {
    val playNext = onPlayNext ?: return
    detachPlaybackAnalytics(media3Player)
    cancelCreditsCountdown("episode-switch")
    sessionGeneration++
    loadJob?.cancel()
    rangeProbeJob?.cancel()
    audioRecoveryJob?.cancel()
    watchdog.reset()
    if (reportStop) reportStopInAppScope()
    playNext(next)
    // The new item owns its load timing and generation; no countdown resets them.
}


internal fun PlayerController.startAutoNext(reportStop: Boolean = true) {
    if (AppRuntime.prefs?.autoNextEpisode != true || item.seriesId == null || onPlayNext == null || playbackPaused() || !autoNextForeground) return
    val generation = sessionGeneration
    val permit = playbackLoadPermit ?: return
    creditsCountdown.startForLoad(
        seconds = ((AppRuntime.prefs?.endCreditsSkipSeconds ?: 30) / 10).coerceIn(1, 6),
        next = { client?.getNextEpisode(item) ?: NextEpisodeResult.NonRetryableFailure(IllegalStateException("No client")) },
        loadCoordinator = loadCoordinator, generation = generation, permit = permit,
        canContinue = { isCurrentLoad(generation) && !reloadPending && error == null && autoNextForeground && !playbackPaused() },
        onComplete = { next -> switchEpisode(next, reportStop) },
    )
}


internal fun PlayerController.checkStrmResume(target: EmbyClient.PlaybackTarget, now: Long) {
    if (target !== currentTarget || reloadPending || !target.isStrmDirectLink) return
    if (activeEngine == "mpv" && !com.lumina.tv.player.mpvEndAllowsRecovery(mpvState.endKind)) return
    if (target.timeline.shouldRestartStrmFromZero(lastPlayerPositionMs, now)) {
        strmResumeFallback = JSONObject().put("action", "restart-from-zero")
            .put("requestedStartMs", target.startPositionMs)
            .put("lastPlayerPositionMs", lastPlayerPositionMs ?: JSONObject.NULL)
        phaseTimes.put("strmResumeFallback", strmResumeFallback)
        PageLog.add("timeline: STRM resume not reached in 8000ms; restarting from zero")
        strmRestartNoticePending = !strmRestartNoticeShown
        requestPlaybackReload(sessionGeneration, PlaybackStartIntent.FromStart)
    }
}


internal fun PlayerController.onTimelineFirstFrame(target: EmbyClient.PlaybackTarget, now: Long) {
    if (target !== currentTarget || reloadPending || !target.timeline.firstFrame(now)) return
    val generation = sessionGeneration
    val window = target.timeline
    launchLoadWork launch@ {
        delay(8_000L)
        if (!isCurrentLoad(generation) || currentTarget !== target || target.timeline !== window || reloadPending) return@launch
        observeTimelinePosition(target, observedPlayerPositionMs(), null, android.os.SystemClock.elapsedRealtime())
        checkStrmResume(target, android.os.SystemClock.elapsedRealtime())
    }
}
