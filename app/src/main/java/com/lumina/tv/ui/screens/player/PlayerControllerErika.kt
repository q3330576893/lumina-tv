package com.lumina.tv.ui.screens.player

import android.os.SystemClock
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.LuminaUserAgent
import com.lumina.tv.data.nativePlaybackHeaders
import com.lumina.tv.data.sourceUserAgent
import com.lumina.tv.player.erika.ERIKA_FIRST_FRAME_TIMEOUT_MS
import com.lumina.tv.player.erika.ERIKA_SURFACE_WAIT_MS
import com.lumina.tv.player.erika.ErikaFailure
import com.lumina.tv.player.erika.ErikaFailureKind
import com.lumina.tv.player.erika.ErikaPlayerController
import com.lumina.tv.player.erika.ErikaStage
import com.lumina.tv.player.erika.ErikaStartup
import com.lumina.tv.player.erika.classifyErikaFailure
import kotlinx.coroutines.delay
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Freeze the exact headers used for both the native open and its diagnostic header names. */
internal fun erikaPlaybackHeaders(url: String, headers: Map<String, String>): Map<String, String> = buildMap {
    putAll(nativePlaybackHeaders(headers))
    if (sourceUserAgent() == null) put("User-Agent", LuminaUserAgent.VALUE)
    if (keys.none { it.equals("Referer", ignoreCase = true) }) {
        // Never copy userinfo, path or query. The C ABI cannot control reqwest's later redirect hops.
        url.toHttpUrlOrNull()?.let { origin ->
            put("Referer", HttpUrl.Builder().scheme(origin.scheme).host(origin.host).port(origin.port).build().toString())
        }
    }
}

private suspend fun PlayerController.awaitErikaFirstFrame(owner: ErikaPlayerController, onTimeout: () -> Unit) {
    fun waiting() = erikaBackend === owner && !firstFrameRendered && !reloadPending &&
        activeEngine == "erika" && isCurrentLoad(owner.generation)
    if (waiting() && owner.firstFrame.awaitTimeout() && waiting()) {
        // A worker update may already be visible while its main-thread post is still queued.
        owner.publish()
        if (waiting()) onTimeout()
    }
}

internal suspend fun PlayerController.openErika(target: EmbyClient.PlaybackTarget, generation: Int, startup: ErikaStartup) {
    renderedFrames = 0L
    droppedFrames = 0L
    bufferingCount = 0
    bufferingDurationMs = 0L
    bufferingStartedAt = 0L
    val path = checkNotNull(currentPath).copy(engine = "erika")
    val headers = erikaPlaybackHeaders(target.url, target.headers)
    val startPositionMs = target.playerStartPositionMs ?: 0L
    var stage = ErikaStage.SURFACE
    fun freeze(failure: ErikaFailure, reason: String = failure.fallbackReason) =
        captureErikaFailure(path.sourceId, generation, stage, failure.copy(firstFailure = startup.failures.first),
            reason, target.url, headers.keys, startPositionMs)

    fun fallbackFromErika(failure: ErikaFailure) {
        if (erikaFallbacks[path.sourceId] != null || firstFrameRendered || reloadPending || !isCurrentLoad(generation) ||
            activeEngine != "erika") return
        val reason = if (failure.kind == ErikaFailureKind.PATH_EXCLUDED) {
            "${failure.fallbackReason} ${pathFailures.availability(path).reason}"
        } else {
            failure.fallbackReason
        }
        val snapshot = freeze(failure, reason) ?: return
        startupMonitor?.close()
        // Timeouts retain the two-attempt exclusion rule. The page separately remembers
        // this fallback, without pinning Media3 for other sources.
        if (!pathFailures.excludes(path)) recordPathFailure(failure.kind.pathReason, reason)
        // Snapshot progress before release. The reload effect awaits the retirement fence.
        requestPlaybackReload(generation)
        if (!reloadPending || !erikaFallbacks.record(path.sourceId, snapshot)) return
        phaseTimes.put("fallbackReason", reason)
        traceEngineSwitch("erika", "media3", path.sourceId, "fallbackReason=$reason")
        audioDecodeNotice = "Erika 播放失败，已切换 Media3（${failure.notice}）"
        erikaBackend?.release("erika-startup-fallback")
        erikaBackend = null
    }

    if (erikaFallbacks[path.sourceId] != null) return
    if (pathFailures.excludes(path)) {
        fallbackFromErika(ErikaFailure(ErikaFailureKind.PATH_EXCLUDED, operation = "select"))
        return
    }
    val deadline = SystemClock.elapsedRealtime() + ERIKA_SURFACE_WAIT_MS
    while (currentSurface?.isValid != true && SystemClock.elapsedRealtime() < deadline) {
        delay(50)
        if (!isCurrentLoad(generation) || reloadPending) return
    }
    if (!isCurrentLoad(generation) || reloadPending || !loadCoordinator.accepts(playbackLoadPermit)) return
    val surface = currentSurface?.takeIf { it.isValid }
    if (surface == null) {
        fallbackFromErika(ErikaFailure(ErikaFailureKind.SURFACE_UNAVAILABLE, ERIKA_SURFACE_WAIT_MS, "attach"))
        return
    }
    val backend = ErikaPlayerController(context, generation, desiredPlaying = { desiredPlaying }, onVideoFrameRate = { output, fps ->
        if (isCurrentLoad(generation) && !reloadPending && activeEngine == "erika" && currentSurface === output) {
            matchDisplayFrameRate(output, fps)
        }
    }, onOpened = { owner ->
        if (erikaBackend === owner && isCurrentLoad(generation) && !reloadPending) {
            erikaState = owner.state
            stage = ErikaStage.PLAYBACK
            if (!firstFrameRendered) launchLoadWork {
                awaitErikaFirstFrame(owner) {
                    fallbackFromErika(ErikaFailure(ErikaFailureKind.FIRST_FRAME_TIMEOUT, ERIKA_FIRST_FRAME_TIMEOUT_MS, "firstFrame"))
                }
            }
            pendingStartIntent = null
            progressSession = client?.reportStart(item.id, target.startPositionMs, target.source.id, target.playMethod,
                target.playSessionId, paused = !desiredPlaying)
        }
    }, onState = { owner, state ->
        if (erikaBackend === owner && isCurrentLoad(generation) && !reloadPending && activeEngine == "erika") {
            val wasEnded = erikaState.ended
            if (stage == ErikaStage.OPEN && state.probe.stage == ErikaStage.INIT_CONTROLS) stage = ErikaStage.INIT_CONTROLS
            val now = SystemClock.elapsedRealtime()
            if (state.tracks != erikaState.tracks) erikaMenuTrackRevision++
            erikaState = state
            rememberConfirmedAudio(owner.currentAudioEmbyIndex())
            rememberConfirmedSubtitle(owner.currentSubtitleEmbyIndex())
            state.subtitleNotice?.let { playbackStatusNotice = it }
            if (state.ready && readyAt == 0L) {
                readyAt = now
                phaseTimes.put("loadToReadyMs", (now - owner.openStartedAt).coerceAtLeast(0L))
            }
            val audioOnly = target.source.streams.none { it.type == "Video" } && state.tracks.none { it.kind == 0 }
            if (!firstFrameRendered && (state.renderedFrames > 0 || audioOnly && state.ready)) {
                firstFrameRendered = true
                owner.firstFrame.complete()
                startup.observe(state.probe, owner.openStartedAt, readyAt.takeIf { it > 0 }, now, audioOnly)
                startupMonitor?.close()
                initialLoadPending = false
                firstFrameAt = state.firstFrameAt ?: now
                firstFrameRecovery.frame(firstFrameRecovery.observation, now)
                onTimelineFirstFrame(target, now)
                val latency = (firstFrameAt - owner.openStartedAt).coerceAtLeast(0L)
                phaseTimes.put("loadToFirstFrameMs", latency).put("firstFrameMs", latency)
                    .put("readyToFirstFrameMs", (firstFrameAt - readyAt).coerceAtLeast(0L))
                playbackDiagnostics.identity?.let { playbackDiagnostics.firstFrame(it, now,
                    if (audioOnly) "Erika.audio-only READY" else "Erika.rendered_video_frames") }
                startRangeProbe(target, generation)
            } else {
                startup.observe(state.probe, owner.openStartedAt, readyAt.takeIf { it > 0 })
            }
            playbackDiagnostics.identity?.let { playbackDiagnostics.buffering(it, state.buffering, now, "Erika.BufferingChanged") }
            observeTimelinePosition(target, owner.observedPositionMs(), state.durationMs, SystemClock.elapsedRealtime())
            isPlaying = state.playing && !state.buffering
            updateStalled(state.buffering && !state.ended && state.error == null)
            // updateStalled also counts UI stalls (including opening). Use native per-load counters for Erika.
            renderedFrames = state.renderedFrames
            droppedFrames = state.backpressureDrops ?: 0L
            bufferingCount = state.bufferStats.count
            bufferingDurationMs = state.bufferStats.durationMs
            bufferingStartedAt = state.bufferStats.startedAt ?: 0L
            updateLoading(state.buffering)
            if (state.error != null) {
                val failure = classifyErikaFailure(stage, state.error)
                if (!firstFrameRendered) {
                    fallbackFromErika(failure)
                    return@ErikaPlayerController
                }
                if (freeze(failure) != null) reportError("Erika ${failure.notice}")
            }
            if (state.ended && !wasEnded) { reportStopInAppScope(); startAutoNext() }
        }
    }, failures = startup.failures)
    erikaBackend = backend
    val subtitle = target.trackIntent
    subtitlePreference = subtitle?.subtitlePreference ?: "auto"
    backend.configure(target.source, target.originalFile, !target.direct, target.audioStreamIndex,
        subtitle?.subtitleIndex, subtitlePreference == "off" || subtitle?.requestedSubtitleIndex == -1,
        target.source.subtitleStreams.filter { it.isExternal }.map { it.index to
            checkNotNull(client).subtitleUrl(item.id, target.source.id, it.index, "vtt") }, checkNotNull(client).playbackHttpClient)
    backend.setVolumePercent(100)
    backend.setSpeed(speedState.effectiveSpeed)
    backend.setSubtitleScale(subScale)
    backend.setSubtitleOffset(subtitleOffsetMs)
    backend.setSubtitleStyle(subtitleColor, subtitleOutline, subtitlePosition, subtitleBg)
    if (!backend.attachSurface(surface)) return
    stage = ErikaStage.OPEN
    backend.open(target.url, headers, startPositionMs)
}
