package com.lumina.tv.ui.screens.player

import com.lumina.tv.player.Media3DecoderRetirements
import android.view.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.input.key.type
import androidx.media3.common.Player
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.lumina.tv.AppRuntime
import com.lumina.tv.diag.releaseWithDiagnosticSnapshot
import com.lumina.tv.player.PlayerLifecycle
import com.lumina.tv.player.AudioOutputConfidence
import com.lumina.tv.player.AudioOutputSnapshot
import com.lumina.tv.player.media3AudioPath
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.lumina.tv.ui.screens.*

@Composable
internal fun PlayerMedia3AnalyticsEffects(c: PlayerController) = with(c) {
    val exo = media3Player
    val item = this.item


    // Decoder lifetime observation must survive seek/load observation epoch changes.
    DisposableEffect(exo) {
        if (exo == null) return@DisposableEffect onDispose { }
        val lifetime = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                initializedTimestampMs: Long, initializationDurationMs: Long) {
                if (media3Owner.get() !== exo) return
                PlayerLifecycle.registry.decoderInitialized(exo, decoderName)
                Media3DecoderRetirements.decoderInitialized(exo, decoderName)
            }
            override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                if (media3Owner.get() !== exo) return
                PlayerLifecycle.registry.decoderReleased(exo, decoderName)
                Media3DecoderRetirements.decoderReleased(exo, decoderName)
            }
        }
        exo.addAnalyticsListener(lifetime)
        onDispose { exo.removeAnalyticsListener(lifetime) }
    }

    DisposableEffect(exo, frameObservation) {
        if (exo == null) return@DisposableEffect onDispose { }
        val analyticsFrame = frameObservation
        val analytics = object : AnalyticsListener {
            override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: androidx.media3.common.PlaybackException) {
                if (currentExo !== exo) return
                if (isCurrentMedia3Event(eventTime, exo)) {
                    captureMedia3Failure(error, eventTime.mediaPeriodId?.toString())
                } else if (reloadPending && loadDetails.media3Failure === error &&
                    isCurrentLoad(loadDetails.key.generation) && matchesMedia3Window(eventTime, sessionGeneration)) {
                    // The listener may already have invalidated the player. Never sample it again.
                    completeFailurePeriod(error, eventTime.mediaPeriodId?.toString())
                }
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime, decoderName: String,
                initializedTimestampMs: Long, initializationDurationMs: Long,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime, exo)) return
                playbackDiagnostics.identity?.let { playbackDiagnostics.decoder(it, true, decoderName) }
            }

            override fun onAudioDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime, exo)) return
                playbackDiagnostics.identity?.let { playbackDiagnostics.decoder(it, true, null) }
            }

            override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime, exo)) return
                playbackDiagnostics.identity?.let { playbackDiagnostics.decoder(it, false, null) }
            }

            override fun onAudioTrackInitialized(
                eventTime: AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime, exo)) return
                val encoding = audioTrackConfig.encoding
                val offload = audioTrackConfig.offload
                val outputPath = media3AudioPath(encoding)
                PageLog.add("audioSink path=${outputPath.name} encoding=$encoding offload=$offload")
                audioOutputLedger.current()?.binding?.takeIf { it.engine == "media3" }?.let { binding ->
                    audioOutputLedger.record(AudioOutputSnapshot(
                        binding = binding,
                        sampledAtElapsedRealtimeMs = android.os.SystemClock.elapsedRealtime(),
                        confidence = AudioOutputConfidence.OBSERVED,
                        values = mapOf(
                            "driver" to "AudioTrack",
                            "encoding" to encoding.toString(),
                            "sampleRate" to audioTrackConfig.sampleRate.toString(),
                            "channelConfig" to audioTrackConfig.channelConfig.toString(),
                            "outputPath" to outputPath.name,
                            "offload" to offload.toString(),
                            "deviceWireFormat" to "unknown",
                        ),
                    ))
                }
                playbackDiagnostics.identity?.let { load ->
                    playbackDiagnostics.audioTrack(load, audioTrackConfig.encoding, audioTrackConfig.sampleRate,
                        audioTrackConfig.channelConfig, audioTrackConfig.offload)
                }
            }

            override fun onAudioTrackReleased(
                eventTime: AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime, exo)) return
                audioOutputLedger.invalidateSample()
                playbackDiagnostics.identity?.let { playbackDiagnostics.releaseAudioTrack(it) }
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime, exo)) return
                activeVideoDecoder = decoderName
                playbackDiagnostics.identity?.let { playbackDiagnostics.decoder(it, false, decoderName) }
                phaseTimes.put("decoderInitMs", android.os.SystemClock.elapsedRealtime() - playStartAt)
            }

            override fun onRenderedFirstFrame(
                eventTime: AnalyticsListener.EventTime,
                output: Any,
                renderTimeMs: Long,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime, exo)) return
                if (eventTime.realtimeMs < analyticsFrame.sinceMs || !firstFrameRecovery.frame(analyticsFrame, renderTimeMs)) return
                media3PositionAvailable = true
                val now = android.os.SystemClock.elapsedRealtime()
                currentTarget?.let { target ->
                    onTimelineFirstFrame(target, now)
                    startRangeProbe(target, sessionGeneration)
                    observeTimelinePosition(target, exo.currentPosition.takeIf { it >= 0L }, exo.duration, now)
                }
                firstFrameRendered = true
                updateStalled(exo.playbackState == Player.STATE_BUFFERING && exo.playWhenReady)
                phaseTimes.put("firstFramePositionMs", exo.currentPosition)
                if (firstFrameAt == 0L) firstFrameAt = now
                val effectiveReadyAt = readyAt.takeIf { it > 0L } ?: firstFrameAt
                if (readyAt == 0L) readyAt = effectiveReadyAt
                val loadToReadyMs = (effectiveReadyAt - loadStartedAt).coerceAtLeast(0L)
                val loadToFirstFrameMs = (firstFrameAt - loadStartedAt).coerceAtLeast(0L)
                val readyToFirstFrameMs = (firstFrameAt - effectiveReadyAt).coerceAtLeast(0L)
                phaseTimes.put("loadToReadyMs", loadToReadyMs)
                    .put("loadToFirstFrameMs", loadToFirstFrameMs)
                    .put("readyToFirstFrameMs", readyToFirstFrameMs)
                    .put("firstFrameMs", loadToFirstFrameMs)
                playbackDiagnostics.identity?.let { playbackDiagnostics.firstFrame(it, firstFrameAt, "Media3.onRenderedFirstFrame") }
                if (strmRestartNoticePending) {
                    strmRestartNoticePending = false
                    strmRestartNoticeShown = true
                    showTimelineNotice("此片源未能续播，已从头播放")
                } else if (seekConfirmation == null && phaseTimes.optJSONObject("seekConfirmation")?.optString("state") != "ROLLED_BACK") {
                    playbackStatusNotice = null
                }
                matchDisplayFrameRate(output as? Surface, exo.videoFormat?.frameRate)
                val generation = sessionGeneration
                launchLoadWork launch@ {
                    delay(2_000)
                    if (isCurrentLoad(generation) && firstFrameRendered) {
                        phaseTimes.put("stableOutputMs", android.os.SystemClock.elapsedRealtime() - playStartAt)
                    }
                }
            }

            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFramesCount: Int, elapsedMs: Long) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime, exo)) return
                droppedFrames += droppedFramesCount
            }

            override fun onVideoFrameProcessingOffset(eventTime: AnalyticsListener.EventTime, totalProcessingOffsetUs: Long, frameCount: Int) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime, exo)) return
                renderedFrames += frameCount
            }

            override fun onBandwidthEstimate(
                eventTime: AnalyticsListener.EventTime,
                totalLoadTimeMs: Int,
                totalBytesLoaded: Long,
                bitrateEstimate: Long,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime, exo)) return
                estimatedBitrate = bitrateEstimate.coerceAtLeast(0L)
                bytesLoaded = totalBytesLoaded.toLong()
                transferProgress.bandwidthSample(sessionGeneration, totalBytesLoaded, bitrateEstimate, eventTime.realtimeMs)
            }
        }
        exo.addAnalyticsListener(analytics)
        media3ListenersReady.complete(Unit)
        onDispose { exo.removeAnalyticsListener(analytics) }
    }

    DisposableEffect(item.id) {
        onDispose {
            startupMonitor?.close()
            cancelSeekPreview("page-exit")
            detachPlaybackAnalytics(media3Player)
            reportStopInAppScope()
            prewarm.invalidate()
            prewarmJob?.cancel()
            cancelCreditsCountdown("player-disposed")
            watchdog.reset()
            releaseWithDiagnosticSnapshot(snapshot = {
                JSONObject()
                    .put("itemId", item.id).put("itemName", item.name).put("engine", activeEngine)
                    .put("positionMs", position).put("durationMs", duration)
                    .put("codec", playbackSource?.streams?.firstOrNull { it.type == "Video" }?.codec ?: JSONObject.NULL)
                    .put("videoRange", diagnosticVideoRange)
                    .put("decoderName", activeVideoDecoder ?: JSONObject.NULL)
                    .put("surfaceSize", currentSurfaceSize?.let { "${it.first}x${it.second}" } ?: JSONObject.NULL)
                    .put("phaseTimes", phaseTimes)
                    .put("startedAt", playStartAt).put("endedAt", android.os.SystemClock.elapsedRealtime())
                    .put("endReason", error ?: playbackStatusNotice ?: "player-exit")
                    // Freeze nested phaseTimes on main before release can change any shared state.
                    .toString()
            }, release = {
                erikaBackend?.release("player-disposed")
                erikaBackend = null
            }, submit = { frozenSession ->
                ExitSessionDiagnostics.enqueue(context, diagnosticSessionId, frozenSession)
            })
        }
    }

    DisposableEffect(item.id) {
        onDispose {
            sessionGeneration++
            audioRecoveryJob?.cancel()
            loadJob?.cancel()
        }
    }
}
