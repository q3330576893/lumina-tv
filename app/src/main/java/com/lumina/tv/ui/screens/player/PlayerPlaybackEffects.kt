package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.TimelineOrigin
import com.lumina.tv.player.SeekConfirmation
import com.lumina.tv.player.HiddenPlaybackKey
import com.lumina.tv.player.HiddenPlaybackInputState
import com.lumina.tv.player.HiddenPlaybackEvent
import com.lumina.tv.player.HIDDEN_OK_HOLD_MS
import android.content.Intent
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.input.key.key
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.Player
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.NextEpisodeResult
import com.lumina.tv.player.runPrewarmLookup
import com.lumina.tv.player.PlayerHostLifecycleEvent
import com.lumina.tv.player.reducePlayerHostLifecycle
import com.lumina.tv.player.creditsWindowStartMs
import com.lumina.tv.player.WatchdogLoadIdentity
import com.lumina.tv.player.sampleWatchdogTimeline
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.lumina.tv.ui.screens.*

@Composable
internal fun PlayerPlaybackEffects(c: PlayerController) = with(c) {
    val exo = media3Player
    val item = this.item

    LaunchedEffect(seekHint) {
        if (seekHint != null) {
            delay(2000)
            seekHint = null
        }
    }

    LaunchedEffect(seekConfirmation, seekCommitHintTargetMs) {
        if (seekConfirmation != null) return@LaunchedEffect
        val preview = seekPreviewTargetMs
        if (preview != null) {
            seekHint = buildSeekPreviewHint(seekPreviewDir, seekPreviewTierSec, preview, seekPreviewChapter)
        }
        val committedTarget = seekCommitHintTargetMs ?: return@LaunchedEffect
        seekCommitHintTargetMs = null
        val confirmation = phaseTimes.optJSONObject("seekConfirmation")
        if (preview == null && confirmation?.optLong("targetMs", -1L) == committedTarget &&
            confirmation.optString("state") == SeekConfirmation.CONFIRMED.name) {
            seekHint = "已跳转 ${formatTime(committedTarget)}"
        }
    }

    LaunchedEffect(item.id, sessionGeneration, seekHoldActive) {
        if (seekHoldActive) {
            delay(30_000L)
            seekPreviewTimedOut = true
            cancelSeekPreview("hold-timeout")
        }
    }

    LaunchedEffect(hiddenInputState.key, hiddenInputState.downAtMs) {
        if (hiddenInputState.key == HiddenPlaybackKey.OK) {
            delay(HIDDEN_OK_HOLD_MS)
            dispatchHiddenInput(HiddenPlaybackEvent.HoldTimeout)
        }
    }

    LaunchedEffect(optionMenu, quickPanel, error, sessionGeneration) {
        // A new load, menu or terminal error cancels the previous capture; KeyUp cannot fire short.
        if (optionMenu || quickPanel != QuickPanel.NONE || error != null || seekPreviewTargetMs != null) {
            cancelSeekPreview("input-context-change")
        }
        dispatchHiddenInput(HiddenPlaybackEvent.Cancel)
    }

    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) cancelSeekPreview("controls-hidden")
    }

    DisposableEffect(inputLifecycleOwner, exo, item.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                autoNextForeground = false
                prewarm.invalidate()
                prewarmJob?.cancel()
                prewarmJob = null
                if (creditsCountdown.active) cancelCreditsCountdown("host-${event.name}")
                cancelSeekPreview("host-${event.name}")
                dispatchHiddenInput(HiddenPlaybackEvent.Cancel)
            }
            if (event == Lifecycle.Event.ON_RESUME) {
                prewarm.resume()
                autoNextForeground = true
            }
            if (event == Lifecycle.Event.ON_STOP) {
                // Intent also covers negotiation, Surface waits and temporary audio-focus holds.
                val playbackRequested = loadCoordinator.desiredPlaying
                val transition = reducePlayerHostLifecycle(
                    hostResumedByBackground,
                    PlayerHostLifecycleEvent.ON_STOP,
                    playbackRequested,
                )
                resumedByBackground = transition.resumedByBackground
                if (transition.pausePlayback) {
                    desiredPlaying = false
                    cancelCreditsCountdown("host-stop")
                    if (hostActiveEngine == "erika") erikaBackend?.pause() else if (hostActiveEngine == "mpv") hostMpvBackend?.pause() else exo?.pause()
                    isPlaying = false
                    PageLog.add("playbackLifecycle event=ON_STOP action=pause engine=$hostActiveEngine generation=$hostSessionGeneration")
                }
            } else if (event == Lifecycle.Event.ON_START) {
                val transition = reducePlayerHostLifecycle(
                    hostResumedByBackground,
                    PlayerHostLifecycleEvent.ON_START,
                    playbackRequested = false,
                )
                resumedByBackground = transition.resumedByBackground
                if (transition.restoreControls) {
                    controlsVisible = true
                    lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                    showTimelineNotice("已从后台返回，播放保持暂停")
                    PageLog.add("playbackLifecycle event=ON_START action=show-controls-paused generation=$hostSessionGeneration")
                }
            }
        }
        inputLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            inputLifecycleOwner.lifecycle.removeObserver(observer)
            cancelSeekPreview("lifecycle-disposed")
            hiddenInputState = HiddenPlaybackInputState()
            speedState = speedState.boost(false)
        }
    }

    LaunchedEffect(autoNextForeground, desiredPlaying, sessionGeneration, playbackLoadPermit) {
        prewarm.invalidate()
        prewarmJob?.cancel()
        prewarmJob = null
        if (autoNextForeground && desiredPlaying) prewarm.resume()
    }

    LaunchedEffect(exo, item.id) {
        var sinceReport = 0
        var bufferingSince = 0L
        while (true) {
            delay(500)
            if (!instanceJob.isActive) return@LaunchedEffect
            val target = currentTarget
            val now = android.os.SystemClock.elapsedRealtime()
            playbackAnalytics?.observeBuffering(exo?.playbackState == Player.STATE_BUFFERING, now)
            failureObservation("sample")
            val bandwidthNotice = startupBandwidth.sample(sessionGeneration, now,
                playbackAnalytics?.bandwidthBps ?: 0L, requestedBitrateBps ?: 0L,
                eligible = isCurrentMedia3(exo) && !firstFrameRendered && desiredPlaying && autoNextForeground &&
                    error == null && !reloadPending && (media3BufferedAheadMs() ?: 0L) < 30_000L)
            if (bandwidthNotice != startupBandwidthNotice) {
                if (playbackStatusNotice == startupBandwidthNotice) playbackStatusNotice = null
                startupBandwidthNotice = bandwidthNotice
                if (bandwidthNotice != null) {
                    playbackStatusNotice = bandwidthNotice
                    failurePhase = "带宽"
                    capturePlaybackFailure("low_bandwidth")
                }
            }
            tickFirstFrameRecovery(now)
            val watchdogEngine = activeEngine
            val watchdogBackend = mpvBackend
            val watchdogMpvLoad = if (watchdogEngine == "mpv") watchdogBackend?.diagnosticLoadIdentity() else null
            val nativeTimeline = sampleWatchdogTimeline(
                sessionGeneration = sessionGeneration,
                loadIdentity = {
                    if (reloadPending || activeEngine != watchdogEngine || !loadCoordinator.accepts(playbackLoadPermit)) null
                    else if (watchdogEngine == "media3") {
                        if (isCurrentMedia3(exo)) WatchdogLoadIdentity(media3LoadGeneration) else null
                    } else if (mpvBackend === watchdogBackend) {
                        watchdogBackend?.diagnosticLoadIdentity()?.let { WatchdogLoadIdentity(it.generation, it.physicalId) }
                    } else null
                },
                position = { observedPlayerPositionMs() },
                duration = { if (watchdogEngine == "mpv") watchdogBackend?.durationMs() else exo?.duration },
            )
            val playerPosition = nativeTimeline?.positionMs
            val playerDuration = nativeTimeline?.durationMs
            target?.let { observeTimelinePosition(it, playerPosition, playerDuration, now) }
            target?.let { checkStrmResume(it, now) }
            val mpvBufferedPosition = mpvState.bufferedPositionMs.takeIf { watchdogMpvLoad != null }
            val previousMpvBuffer = mpvBufferProgress
            val mpvBufferGrowthAtMs = when {
                mpvBufferedPosition == null -> {
                    mpvBufferProgress = null
                    0L
                }
                previousMpvBuffer == null || mpvBufferedPosition < previousMpvBuffer.first -> {
                    mpvBufferProgress = mpvBufferedPosition to 0L
                    0L
                }
                mpvBufferedPosition > previousMpvBuffer.first -> {
                    mpvBufferProgress = mpvBufferedPosition to now
                    now
                }
                else -> previousMpvBuffer.second.also {
                    mpvBufferProgress = mpvBufferedPosition to it
                }
            }
            // cacheSpeed also drives isLoading, so it cannot independently prove buffered media is advancing.
            val mpvDownloadInProgress = watchdogMpvLoad != null && mpvBufferedPosition != null &&
                mpvBufferGrowthAtMs > 0L && now - mpvBufferGrowthAtMs <= 3_000L
            if (activeEngine == "mpv" && strmRestartNoticePending && mpvState.ready && !reloadPending && target?.startPositionMs == 0L) {
                strmRestartNoticePending = false
                strmRestartNoticeShown = true
                showTimelineNotice("此片源未能续播，已从头播放")
            }
            val contentTimelineKnown = !reloadPending && lastPlayerPositionMs != null &&
                target?.timelineOrigin == TimelineOrigin.CONTENT &&
                (if (activeEngine == "media3") isCurrentMedia3(exo)
                else mpvBackend?.diagnosticLoadIdentity()?.generation == sessionGeneration)
            val ownsEngine = if (activeEngine == "media3") isCurrentMedia3(exo) else watchdogMpvLoad != null && !reloadPending &&
                com.lumina.tv.player.mpvEndAllowsRecovery(mpvState.endKind)
            val reason = if (ownsEngine) watchdog.onTick(
                timeline = nativeTimeline,
                expectedLoad = WatchdogLoadIdentity(sessionGeneration, watchdogMpvLoad?.physicalId),
                bufferedMs = if (activeEngine == "media3") runCatching { exo?.bufferedPosition?.takeIf { it >= 0L } }.getOrNull() else mpvState.bufferedPositionMs,
                state = if (activeEngine == "media3") exo?.playbackState ?: Player.STATE_IDLE else if (isActuallyStalled) Player.STATE_BUFFERING else if (mpvState.ready) Player.STATE_READY else Player.STATE_IDLE,
                playWhenReady = if (activeEngine == "media3") exo?.playWhenReady == true else mpvState.playing,
                isSeeking = seekConfirmation != null || seekInFlight || seekHint != null || seekHoldActive || previewActive,
                bytesLoaded = bytesLoaded,
                isLoading = isLoading,
                downloadInProgress = mpvDownloadInProgress,
                nowMs = now,
            ) else null
            if (reason != null) {
                capturePlaybackFailure("watchdog", reason.name)
                playbackDiagnostics.identity?.takeIf { it.generation == sessionGeneration }?.let {
                    playbackDiagnostics.watchdog(it, android.os.SystemClock.elapsedRealtime(), reason.name,
                        JSONObject().put("positionMs", position).put("buffering", isActuallyStalled)
                            .put("loading", isLoading).put("firstFrameRendered", firstFrameRendered))
                }
                requestWatchdogRecovery(reason)
            }
            val creditsSkipSeconds = AppRuntime.prefs?.endCreditsSkipSeconds ?: 30
            val creditsWindow = creditsWindowStartMs(duration, currentCreditsStartMs, creditsSkipSeconds)
            if (playbackPaused() && creditsCountdown.active) cancelCreditsCountdown("pause-observed")
            if (contentTimelineKnown && creditsWindow != null && item.seriesId != null && !creditsCountdown.triggered &&
                !playbackPaused() && seekConfirmation == null && !seekInFlight && !seekHoldActive && !previewActive &&
                position >= creditsWindow
            ) {
                startAutoNext(reportStop = false)
            }
            val prewarmEligible = contentTimelineKnown && autoNextForeground && !playbackPaused() &&
                duration > 0 && item.seriesId != null && position >= duration - 30_000L &&
                loadCoordinator.accepts(playbackLoadPermit)
            if (!prewarmEligible) {
                prewarm.invalidate()
                prewarmJob?.cancel()
                prewarmJob = null
            }
            if (prewarmEligible && prewarmJob?.isActive != true) {
                val token = prewarm.begin(now, sessionGeneration, playbackLoadPermit, loadCoordinator::accepts)
                if (token != null) prewarmJob = launchLoadWork launch@ {
                    val prewarmGeneration = token.generation
                    val prewarmPermit = token.permit
                    runPrewarmLookup(prewarm, token, android.os.SystemClock::elapsedRealtime,
                        valid = { isCurrentLoad(prewarmGeneration) && loadCoordinator.accepts(prewarmPermit) &&
                            !reloadPending && autoNextForeground && !playbackPaused() },
                        lookup = { client?.getNextEpisode(item) ?: NextEpisodeResult.NonRetryableFailure(IllegalStateException("No client")) },
                        id = { it.id },
                        warm = { next ->
                            val skipReason = prewarmNextSkipReason(context, next)
                            if (skipReason != null) {
                                PageLog.add("prewarm skipped reason=$skipReason")
                                false
                            } else {
                                val startedAt = android.os.SystemClock.elapsedRealtime()
                                var ok = false
                                PageLog.add("prewarm start nextId=${next.id} engine=$activeEngine")
                                try {
                                    val c = client
                                    if (c != null) c.prewarmPlayback(next,
                                        strategy = AppRuntime.prefs?.sourceStrategy ?: com.lumina.tv.data.SourceStrategy(),
                                        isCurrent = { prewarm.owns(token) && isCurrentLoad(prewarmGeneration) &&
                                            loadCoordinator.accepts(prewarmPermit) && !reloadPending &&
                                            autoNextForeground && !playbackPaused() })
                                    ok = c != null
                                    ok
                                } finally {
                                    PageLog.add("prewarm done nextId=${next.id} ok=$ok ms=${android.os.SystemClock.elapsedRealtime() - startedAt}")
                                }
                            }
                        })
                }.also { job -> prewarm.bind(token, job) }
            }
            if (activeEngine == "media3" && exo?.playbackState == Player.STATE_BUFFERING) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (bufferingSince == 0L) {
                    bufferingSince = now
                } else if (!bufferingTimedOut && !firstFrameRendered && now - bufferingSince >= 15_000L) {
                    bufferingTimedOut = true
                    val attribution = bufferingTimeoutAttribution(media3BufferedAheadMs(), startupBandwidthNotice)
                    playbackStatusNotice = attribution.first
                    failurePhase = attribution.second
                    capturePlaybackFailure("buffering_timeout")
                } else if (bufferingTimedOut && !firstFrameRendered && (media3BufferedAheadMs() ?: 0L) >= 30_000L) {
                    // A later arrival of data invalidates an earlier connection/bandwidth attribution.
                    val attribution = bufferingTimeoutAttribution(media3BufferedAheadMs())
                    playbackStatusNotice = attribution.first
                    failurePhase = attribution.second
                }
            } else {
                bufferingSince = 0L
            }
            sinceReport++
            val reportSession = progressSession
            if (error == null && !reloadPending && reportSession != null && !reportSession.isClosed &&
                sinceReport >= 10 && lastPlayerPositionMs != null) {
                sinceReport = 0
                val paused = if (activeEngine == "mpv") !mpvState.playing else exo?.isPlaying != true
                val sample = timelinePosition(lastPlayerPositionMs)
                client?.reportProgress(reportSession, sample.reportPositionMs, paused,
                    timelineUnverified = sample.timelineUnverified, playerPositionMs = sample.playerPositionMs)
                phaseTimes.put("lastProgress", client?.lastProgressDiagnostics ?: JSONObject.NULL)
                PageLog.add("progress: event=Progress contentPos=${sample.contentPositionMs} playerPos=${sample.playerPositionMs} unverified=${sample.timelineUnverified}")
            }
        }
    }
}
