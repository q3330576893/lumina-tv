package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.player.PlaybackFailureReason
import com.lumina.tv.player.PlaybackPathFailure
import com.lumina.tv.player.erika.ErikaPlayerController
import kotlinx.coroutines.delay

private const val ERIKA_FIRST_FRAME_TIMEOUT_MS = 5000L

// The source selector also checks this page-scoped flag for explicit Erika preferences.
private var PlayerController.erikaFallbackAttempted: Boolean
    get() = erikaInitializationFailed
    set(value) { erikaInitializationFailed = value }

internal suspend fun PlayerController.openErika(target: EmbyClient.PlaybackTarget, generation: Int) {
    val path = checkNotNull(currentPath).copy(engine = "erika")
    fun fallbackFromErika(detail: String, reason: PlaybackFailureReason = PlaybackFailureReason.INITIALIZATION) {
        if (erikaFallbackAttempted || firstFrameRendered || reloadPending || !isCurrentLoad(generation) ||
            activeEngine != "erika") return
        erikaFallbackAttempted = true
        if (!pathFailures.excludes(path)) {
            pathFailures.recordEngineFailure(PlaybackPathFailure(path, reason, generation, detail, unrecoverable = true))
        }
        enginePinned = "media3"
        audioDecodeNotice = "Erika 播放失败，已切换 Media3"
        // Snapshot progress before release. The reload effect awaits the retirement fence.
        requestPlaybackReload(generation)
        erikaBackend?.release("erika-startup-fallback")
        erikaBackend = null
    }

    if (erikaFallbackAttempted) return
    if (pathFailures.excludes(path)) {
        fallbackFromErika("Erika path already excluded")
        return
    }
    val deadline = android.os.SystemClock.elapsedRealtime() + 1_500L
    while (currentSurface?.isValid != true && android.os.SystemClock.elapsedRealtime() < deadline) {
        delay(50)
        if (!isCurrentLoad(generation) || reloadPending) return
    }
    if (!isCurrentLoad(generation) || reloadPending || !loadCoordinator.accepts(playbackLoadPermit)) return
    val surface = currentSurface?.takeIf { it.isValid }
    if (surface == null) {
        fallbackFromErika("播放画面未就绪", PlaybackFailureReason.SURFACE)
        return
    }
    val backend = ErikaPlayerController(context, generation, desiredPlaying = { desiredPlaying }, onOpened = { owner ->
        if (erikaBackend === owner && isCurrentLoad(generation) && !reloadPending) {
            if (!firstFrameRendered) launchLoadWork {
                delay(ERIKA_FIRST_FRAME_TIMEOUT_MS)
                if (erikaBackend !== owner || firstFrameRendered || !isCurrentLoad(generation) || reloadPending) return@launchLoadWork
                // Refresh the last poll interval before declaring startup failed. Generic timeouts allow a retry.
                owner.publish()
                if (!firstFrameRendered) fallbackFromErika("Erika FIRST_FRAME_TIMEOUT ${ERIKA_FIRST_FRAME_TIMEOUT_MS}ms")
            }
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
            if (state.error != null) {
                if (!firstFrameRendered) {
                    fallbackFromErika(state.error)
                    return@ErikaPlayerController
                }
                reportError(state.error)
            }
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
    if (!backend.attachSurface(surface)) return
    backend.open(target.url, com.lumina.tv.data.nativePlaybackHeaders(target.headers), target.playerStartPositionMs ?: 0L)
}
