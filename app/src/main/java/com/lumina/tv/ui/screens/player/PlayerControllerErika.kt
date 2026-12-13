package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.player.erika.ErikaPlayerController
import kotlinx.coroutines.delay

internal suspend fun PlayerController.openErika(target: EmbyClient.PlaybackTarget, generation: Int) {
    val deadline = android.os.SystemClock.elapsedRealtime() + 1_500L
    while (currentSurface?.isValid != true && android.os.SystemClock.elapsedRealtime() < deadline) {
        delay(50)
        if (!isCurrentLoad(generation) || reloadPending) return
    }
    if (!isCurrentLoad(generation) || reloadPending || !loadCoordinator.accepts(playbackLoadPermit)) return
    val surface = currentSurface?.takeIf { it.isValid }
    if (surface == null) { reportError("播放画面未就绪"); return }
    val backend = ErikaPlayerController(context, generation, desiredPlaying = { desiredPlaying }, onOpened = { owner ->
        if (erikaBackend === owner && isCurrentLoad(generation) && !reloadPending) {
            pendingStartIntent = null
            progressSession = client?.reportStart(item.id, target.startPositionMs, target.source.id, target.playMethod,
                target.playSessionId, paused = !desiredPlaying)
        }
    }, onState = { owner, state ->
        if (erikaBackend === owner && isCurrentLoad(generation) && !reloadPending && activeEngine == "erika") {
            val wasEnded = erikaState.ended
            val now = android.os.SystemClock.elapsedRealtime()
            if (state.tracks != erikaState.tracks) erikaMenuTrackRevision++
            erikaState = state
            rememberConfirmedAudio(owner.currentAudioEmbyIndex())
            rememberConfirmedSubtitle(owner.currentSubtitleEmbyIndex())
            state.subtitleNotice?.let { playbackStatusNotice = it }
            if (state.ready && readyAt == 0L) {
                readyAt = now
                phaseTimes.put("loadToReadyMs", now - loadStartedAt)
            }
            val audioOnly = target.source.streams.none { it.type == "Video" }
            if (!firstFrameRendered && (state.renderedFrames > 0 || audioOnly && state.ready)) {
                firstFrameRendered = true
                initialLoadPending = false
                firstFrameAt = now
                firstFrameRecovery.frame(firstFrameRecovery.observation, now)
                onTimelineFirstFrame(target, now)
                phaseTimes.put("loadToFirstFrameMs", now - loadStartedAt).put("firstFrameMs", now - loadStartedAt)
                    .put("readyToFirstFrameMs", (now - readyAt).coerceAtLeast(0))
                playbackDiagnostics.identity?.let { playbackDiagnostics.firstFrame(it, now,
                    if (audioOnly) "Erika.audio-only READY" else "Erika.rendered_video_frames") }
            }
            playbackDiagnostics.identity?.let { playbackDiagnostics.buffering(it, state.buffering, now, "Erika.BufferingChanged") }
            observeTimelinePosition(target, owner.observedPositionMs(), state.durationMs, android.os.SystemClock.elapsedRealtime())
            isPlaying = state.playing && !state.buffering
            updateStalled(state.buffering && !state.ended && state.error == null)
            updateLoading(state.buffering)
            if (state.error != null) reportError(state.error)
            if (state.ended && !wasEnded) { reportStopInAppScope(); startAutoNext() }
        }
    })
    erikaBackend = backend
    val subtitle = target.trackIntent
    subtitlePreference = subtitle?.subtitlePreference ?: "auto"
    backend.configure(target.source, target.originalFile, !target.direct, target.audioStreamIndex,
        subtitle?.subtitleIndex, subtitlePreference == "off" || subtitle?.requestedSubtitleIndex == -1,
        target.source.subtitleStreams.filter { it.isExternal }.map { it.index to
            checkNotNull(client).subtitleUrl(item.id, target.source.id, it.index, "vtt") }, checkNotNull(client).playbackHttpClient)
    backend.setVolumePercent(playerVolumePercent)
    backend.setSpeed(speedState.effectiveSpeed)
    backend.setSubtitleScale(subScale)
    backend.setSubtitleOffset(subtitleOffsetMs)
    backend.setSubtitleStyle(subtitleColor, subtitleOutline, subtitlePosition, subtitleBg)
    backend.attachSurface(surface)
    backend.open(target.url, com.lumina.tv.data.nativePlaybackHeaders(target.headers), target.playerStartPositionMs ?: 0L)
}
