package com.lumina.tv.ui.screens.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import com.lumina.tv.AppRuntime
import com.lumina.tv.player.StabilityMetrics
import com.lumina.tv.player.PreviewReleaseOutcome
import kotlinx.coroutines.withTimeoutOrNull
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

    LaunchedEffect(exo, erikaBackend, subtitleOffsetMs) {
        subtitleRenderersFactory.subtitleOffsetMs = subtitleOffsetMs
        erikaBackend?.setSubtitleOffset(subtitleOffsetMs)
        AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
    }

    // One entry point for initial load, rebuild, engine switch and explicit reload.
    LaunchedEffect(item.id, reloadKey) {
        val previewRelease = withTimeoutOrNull(5_000L) {
            com.lumina.tv.ui.components.DetailPreviewPlayer.awaitRelease()
        }
        if (previewRelease == null || previewRelease is PreviewReleaseOutcome.Failed) {
            updateStalled(false)
            reportError(if (previewRelease == null) "正在等待预览释放，请重试"
                else "预览资源未能确认释放，请退出播放并重启应用")
            return@LaunchedEffect
        }
        loadSource(forceTranscode = reloadForceTranscode)
    }
}
