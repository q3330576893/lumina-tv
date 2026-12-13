package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.catchingRequest
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.key.type
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.PlaybackCache
import com.lumina.tv.data.TmdbClient
import com.lumina.tv.data.resolveTmdbMetadataItem
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.lumina.tv.ui.screens.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
internal fun PlayerPreparationEffects(c: PlayerController) = with(c) {
    val exo = media3Player
    val item = this.item

    LaunchedEffect(item, client) {
        tmdbBackdrop = null
        val metadata = resolveTmdbMetadataItem(item) { seriesId ->
            LibraryCache.detail(seriesId)?.item ?: client?.getItem(seriesId)
        } ?: return@LaunchedEffect
        tmdbBackdrop = catchingRequest {
            TmdbClient.lookup(metadata.type, metadata.name, metadata.year)?.backdropUrl
        }.getOrNull()
    }

    LaunchedEffect(Unit) { PlaybackCache.autoTrim(context) }

    LaunchedEffect(controlsVisible) {
        if (controlsVisible) {
            val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
            val formatter = SimpleDateFormat(pattern, Locale.getDefault())
            while (true) {
                clockText = formatter.format(Date())
                delay(1000)
            }
        }
    }

    DisposableEffect(exo, activeEngine) {
        if (exo == null) return@DisposableEffect onDispose { }
        exo.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            activeEngine == "media3",
        )
        onDispose { }
    }


    // Apply immediate audio-mode changes as well as the settings used by a newly created player.
    LaunchedEffect(exo, audioDecodeMode) {
        if (exo == null) return@LaunchedEffect
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setAudioOffloadPreferences(media3AudioOffloadPreferences(audioDecodeMode)).build()
    }

    LaunchedEffect(error, progressSession) {
        if (error != null) reportStopInAppScope()
    }

    DisposableEffect(exo, item.id, media3LoadGeneration, frameObservation) {
        if (exo == null) return@DisposableEffect onDispose { }
        val frameGeneration = media3LoadGeneration
        val frameToken = frameObservation
        // Also reopen the observation gate if a seek is ignored and ordinary frames keep arriving.
        // We use the callback as frame evidence, not its container-dependent presentation timestamp.
        val listener = androidx.media3.exoplayer.video.VideoFrameMetadataListener { _, _, _, _ ->
            val frameAt = android.os.SystemClock.elapsedRealtime()
            if (!media3PositionAvailable) launchLoadWork launch@ {
                if (currentExo !== exo || frameToken != firstFrameRecovery.observation || frameAt < frameToken.sinceMs) return@launch
                if (isCurrentLoad(frameGeneration) && media3LoadGeneration == frameGeneration &&
                    isCurrentMedia3(exo) && exo.playbackState == Player.STATE_READY && !media3PositionAvailable) {
                    media3PositionAvailable = true
                    currentTarget?.let { target ->
                        observeTimelinePosition(target, exo.currentPosition.takeIf { it >= 0L }, exo.duration,
                            android.os.SystemClock.elapsedRealtime())
                    }
                }
            }
        }
        exo.setVideoFrameMetadataListener(listener)
        onDispose { exo.clearVideoFrameMetadataListener(listener) }
    }

    DisposableEffect(item.id) {
        onDispose {
            reportStopInAppScope()
            instanceJob.cancel()
            disposeMedia3(media3Owner.get(), "playback-disposed")
        }
    }

    LaunchedEffect(item.id) {
        chapters = catchingRequest { client?.getChapters(item.id) }.getOrNull().orEmpty()
        playbackMarkers = catchingRequest { client?.getPlaybackMarkers(item.id) }.getOrNull()
    }

    LaunchedEffect(item.id, sessionGeneration) {
        cancelSeekPreview("load-changed")
        initialLoadPending = false
        delay(400)
        if (!firstFrameRendered && error == null) initialLoadPending = true
    }

    LaunchedEffect(firstFrameRendered, error) {
        if (firstFrameRendered || error != null) initialLoadPending = false
    }

    LaunchedEffect(item.id, sessionGeneration, previewTargetMs, canShowTrickplay, client) {
        previewFrame = null
        val target = previewTargetMs ?: return@LaunchedEffect
        if (!canShowTrickplay || client == null) return@LaunchedEffect
        previewRequestInFlight = true
        try {
            val generation = sessionGeneration
            delay(160)
            val frame = catchingRequest { client.getTrickplayFrame(item.id, target) }.getOrNull()
            if (isCurrentLoad(generation)) previewFrame = frame
        } finally {
            previewRequestInFlight = false
        }
    }

    LaunchedEffect(isActuallyStalled, firstFrameRendered, seekHint, seekHoldActive, previewActive, seekInFlight) {
        showStallOverlay = false
        if (isActuallyStalled && seekHint == null && !seekHoldActive && !previewActive && !seekInFlight) {
            // Keep the last frame visible across brief seeks and short buffer transitions.
            if (firstFrameRendered) delay(4_000)
            showStallOverlay = true
        }
    }
}
