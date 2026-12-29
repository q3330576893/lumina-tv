package com.lumina.tv.ui.screens.player

import com.lumina.tv.player.PlaybackRetirementFence
import com.lumina.tv.player.Media3DecoderRetirements
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.lumina.tv.AppRuntime
import com.lumina.tv.player.Media3ResourcePlan
import com.lumina.tv.player.Media3SourceWiring
import com.lumina.tv.player.PlayerLifecycle
import com.lumina.tv.player.resolveSubtitlePreference
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import com.lumina.tv.ui.screens.*

internal fun PlayerController.setTunnelingEnabled(enabled: Boolean): Boolean = runCatching {
    activeTrackSelector?.let { selector ->
        selector.setParameters(selector.buildUponParameters().setTunnelingEnabled(enabled).build())
    }
    tunnelingEnabled = enabled
    true
}.getOrElse { failure ->
    tunnelingEnabled = false
    PageLog.add("media3Tunneling parameterUpdate failed enabled=$enabled err=${failure.javaClass.simpleName}")
    false
}


internal fun PlayerController.detachPlaybackAnalytics(player: ExoPlayer?) {
    if (player == null || analyticsOwner !== player) return
    playbackAnalytics?.let { listener ->
        player.removeAnalyticsListener(listener)
        listener.summary()
    }
    analyticsOwner = null
    playbackAnalytics = null
}


internal fun PlayerController.createMedia3Player(resourcePlan: Media3ResourcePlan, sourceWiring: Media3SourceWiring): ExoPlayer {
    val preference = AppRuntime.prefs?.decoderPreference ?: "auto"
    val codecSelector = MediaCodecSelector { mimeType, secure, tunneling ->
        val dvMime = mimeType.equals("video/dolby-vision", ignoreCase = true)
        val dvDecoders = if (dvMime) {
            MediaCodecSelector.DEFAULT.getDecoderInfos("video/dolby-vision", secure, tunneling)
        } else emptyList()
        val usedFallback = dvMime && dvDecoders.isEmpty()
        val decoders = when {
            dvMime && dvDecoders.isNotEmpty() -> dvDecoders
            dvMime -> MediaCodecSelector.DEFAULT.getDecoderInfos("video/hevc", secure, tunneling)
            else -> MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
        }
        if (dvMime) dvDecoderPath = if (usedFallback) "hevc-fallback" else "dolby-vision"
        when (preference) {
            "hardware" -> decoders.sortedByDescending { it.hardwareAccelerated }
            "software" -> decoders.sortedByDescending { it.softwareOnly }
            else -> decoders
        }
    }
    subtitleRenderersFactory.subtitleOffsetMs = subtitleOffsetMs
    val renderers = subtitleRenderersFactory
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        .setMediaCodecSelector(codecSelector)
        .setEnableDecoderFallback(true)
    val bufferPlan = resourcePlan.buffer
    val videoBitrateBps = resourcePlan.videoBitrateBps
    PageLog.add(
        "m3o buffer tier=${bufferPlan.tier} memMb=${resourcePlan.totalMemMb} source=${resourcePlan.sourceId} bitrateMbps=${videoBitrateBps / 1_000_000} " +
            "min=${bufferPlan.minMs} max=${bufferPlan.maxMs} bytes=${bufferPlan.targetBytes} backSec=${bufferPlan.backSec}",
    )
    val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(context).apply {
        setParameters(buildUponParameters().setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
            .setTunnelingEnabled(tunnelingEnabled).build())
    }
    activeTrackSelector = trackSelector
    val playerBuilder = ExoPlayer.Builder(context, renderers)
        .setTrackSelector(trackSelector)
        .setMediaSourceFactory(sourceWiring.factory)
        .setHandleAudioBecomingNoisy(true)
        .setSeekBackIncrementMs(10_000L)
        .setSeekForwardIncrementMs(30_000L)
        .setPauseAtEndOfMediaItems(false)
        .setLoadControl(
            DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    bufferPlan.minMs,
                    bufferPlan.maxMs,
                    bufferPlan.forPlaybackMs,
                    bufferPlan.afterRebufferMs,
                )
                .setTargetBufferBytes(bufferPlan.targetBytes)
                .setBackBuffer(bufferPlan.backSec * 1000, true)
                .setPrioritizeTimeOverSizeThresholds(false)
                .build(),
        )
    return playerBuilder
        .build()
        .apply {
            PlayerLifecycle.registry.created(this, "media3", "playback:${item.id}")
            volume = 1f
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                true)
            playWhenReady = false
            val selectionParams = trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, resolveSubtitlePreference(
                    AppRuntime.prefs?.subtitlePreferenceFor(item.id, playbackSource),
                    AppRuntime.prefs?.preferredSubtitleLanguage,
                    emptyList(),
                ) == "off")
            selectionParams.setAudioOffloadPreferences(media3AudioOffloadPreferences(audioDecodeMode))
            trackSelectionParameters = selectionParams.build()
        }
}


// Session authority outlives construction; child work is cancelled at every generation boundary.

internal fun PlayerController.launchLoadWork(block: suspend CoroutineScope.() -> Unit): Job =
    CoroutineScope(scope.coroutineContext + loadWorkJob).launch(block = block)


internal fun PlayerController.isCurrentLoad(generation: Int): Boolean =
    instanceJob.isActive && loadCoordinator.accepts(generation)


internal fun PlayerController.isCurrentMedia3(exo: ExoPlayer? = media3Player): Boolean = exo != null && currentExo === exo && !reloadPending && activeEngine == "media3" &&
    isCurrentLoad(media3LoadGeneration) && exo.currentMediaItem?.mediaId == "${item.id}:$media3LoadGeneration"


internal fun PlayerController.isCurrentMedia3Event(eventTime: AnalyticsListener.EventTime?, exo: ExoPlayer? = media3Player): Boolean {
    return isCurrentMedia3(exo) && matchesMedia3Window(eventTime, media3LoadGeneration)
}

internal fun PlayerController.matchesMedia3Window(eventTime: AnalyticsListener.EventTime?, generation: Int): Boolean {
    val timeline = eventTime?.timeline ?: return false
    if (timeline.isEmpty) return false
    val window = androidx.media3.common.Timeline.Window()
    if (eventTime.windowIndex !in 0 until timeline.windowCount) return false
    return timeline.getWindow(eventTime.windowIndex, window).mediaItem.mediaId == "${item.id}:$generation"
}


internal fun PlayerController.media3BufferedAheadMs(): Long? = runCatching {
    val player = media3Player?.takeIf { isCurrentMedia3() } ?: return@runCatching null
    val buffered = player.bufferedPosition.takeIf { it >= 0L } ?: return@runCatching null
    val current = player.currentPosition.takeIf { it >= 0L } ?: return@runCatching null
    buffered - current
}.getOrNull()


internal fun PlayerController.retireMedia3Player(player: ExoPlayer?, reason: String) {
    val exo = player ?: return
    detachPlaybackAnalytics(exo)
    if (!media3Owner.compareAndSet(exo, null)) return
    val retirement = Media3DecoderRetirements.begin(exo)
    PlaybackRetirementFence.track(retirement)
    var cleanupFailure: Throwable? = null
    runCatching {
        attachedPlayerView.get()?.takeIf { it.player === exo }?.player = null
        exo.clearVideoSurface()
    }.onFailure { cleanupFailure = it }
    val released = runCatching { exo.release() }.fold(
        onSuccess = { true },
        onFailure = {
            if (cleanupFailure == null) cleanupFailure = it else cleanupFailure?.addSuppressed(it)
            false
        },
    )
    if (cleanupFailure == null) {
        Media3DecoderRetirements.released(exo)
        PlayerLifecycle.registry.released(exo, reason)
    } else {
        // Safe: synchronous cleanup has finished and this branch excludes null from the local failure.
        Media3DecoderRetirements.fail(exo, retirement, cleanupFailure!!)
        // No callback can reassign cleanupFailure between the branch check and this log.
        PageLog.add("media3 retirement failed gen=$sessionGeneration cause=${cleanupFailure!!::class.java.simpleName}")
        if (released) PlayerLifecycle.registry.released(exo, "playback-disposed-after-cleanup-error")
    }
}
