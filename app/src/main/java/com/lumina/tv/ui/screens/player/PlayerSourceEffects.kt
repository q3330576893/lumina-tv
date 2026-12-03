package com.lumina.tv.ui.screens.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.lumina.tv.AppRuntime
import com.lumina.tv.player.MpvAudioDiagnostics
import com.lumina.tv.player.StabilityMetrics
import com.lumina.tv.player.AudioRouteMonitor
import com.lumina.tv.ui.screens.*

@Composable
internal fun PlayerSourceEffects(c: PlayerController) = with(c) {
    val exo = media3Player
    val item = this.item

    LaunchedEffect(item.id, mediaSources, initialSourceId, currentSourceId) {
        if (initialSourceId == null && currentSourceId == null) {
            val remembered = AppRuntime.prefs?.lastSourceFor(item.id)
            if (remembered != null && mediaSources.any { it.id == remembered }) {
                currentSourceId = remembered
                if (sessionGeneration > 0 && playbackSource?.id != remembered) {
                    requestPlaybackReload(sessionGeneration)
                }
            }
        }
    }

    DisposableEffect(context, item.id) {
        val monitor = AudioRouteMonitor(context) { changedCaps ->
            latestAudioRouteHandler(changedCaps)
        }
        monitor.register()
        onDispose { monitor.unregister() }
    }

    LaunchedEffect(item.id) {
        StabilityMetrics.reset()
        MpvAudioDiagnostics.beginSession(context)
        degraded = false
        AppRuntime.screenLabel = "播放"
        AppRuntime.nowPlaying = item.seriesName?.let { "${it} · ${item.name}" } ?: item.name
        AppRuntime.currentVideoRange = "SDR"
        AppRuntime.playingItemId = item.id
        if (client == null) {
            reportError("未登录")
            return@LaunchedEffect
        }
    }

    LaunchedEffect(activeEngine) {
        AppRuntime.activePlayerEngine = activeEngine
        if (activeEngine != "media3") {
            playbackStatusNotice = null
        }
    }

    LaunchedEffect(exo, mpvBackend, subtitleOffsetMs) {
        subtitleRenderersFactory.subtitleOffsetMs = subtitleOffsetMs
        mpvBackend?.setSubtitleOffset(subtitleOffsetMs)
        AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
    }

    LaunchedEffect(activeEngine, mpvBackend, resizeMode) {
        if (activeEngine == "mpv") mpvBackend?.setAspectMode(resizeMode)
    }


    // One entry point for initial load, rebuild, engine switch and explicit reload.
    LaunchedEffect(item.id, reloadKey) {
        com.lumina.tv.ui.components.DetailPreviewPlayer.awaitRelease()
        loadSource(forceTranscode = reloadForceTranscode)
    }
}
