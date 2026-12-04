package com.lumina.tv.ui.screens.player

import com.lumina.tv.ui.components.TvFocusBoundary
import com.lumina.tv.data.PlaybackStartIntent
import com.lumina.tv.player.HiddenPlaybackKey
import com.lumina.tv.player.HiddenPlaybackEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.components.DiagExportDialog
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.lumina.tv.ui.screens.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
fun PlayerScreen(
    item: MediaItem,
    initialSourceId: String? = null,
    startIntent: PlaybackStartIntent = PlaybackStartIntent.Resume,
    onBack: () -> Unit,
    onPlayNext: ((MediaItem) -> Unit)? = null,
) {
    val c = rememberPlayerController(item, initialSourceId, startIntent, onBack, onPlayNext)
    com.lumina.tv.ui.theme.glass.PlayerGlassVisibility()
    with(c) {
    val exo = media3Player
    val pauseIndicatorAlpha by animateFloatAsState(
        targetValue = if (pauseIndicatorUntil > android.os.SystemClock.elapsedRealtime() && !optionMenu && error == null) 1f else 0f,
        animationSpec = tween(120),
        label = "pauseIndicatorAlpha",
    )
    TvFocusBoundary(entry = playFocus, navigation = menuFocus, modifier = Modifier.fillMaxSize()) {
    Box(
        Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { event ->
            val now = android.os.SystemClock.elapsedRealtime()
            if (now < inputSilenceUntil) return@onPreviewKeyEvent true
            if (passthroughPromptVisible) {
                if ((event.key == Key.DirectionCenter || event.key == Key.Enter) &&
                    event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
                ) {
                    switchToSoftAudio()
                } else if (event.key == Key.Back && event.type == KeyEventType.KeyDown) {
                    passthroughPromptVisible = false
                }
                return@onPreviewKeyEvent true
            }
            if (event.key == Key.VolumeUp || event.key == Key.VolumeDown || event.key == Key.VolumeMute) {
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                    lastInteractionAt = now
                    when (event.key) {
                        Key.VolumeUp -> setPlayerVolume(currentVolumePercent() + 5)
                        Key.VolumeDown -> setPlayerVolume(currentVolumePercent() - 5)
                        Key.VolumeMute -> setPlayerVolume(
                            if (currentVolumePercent() == 0) lastAudibleVolumePercent else 0,
                        )
                    }
                }
                return@onPreviewKeyEvent true
            }
            if (event.key == Key.MediaPlayPause) {
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0 &&
                    now - lastMediaPlayPauseAt >= 800L
                ) {
                    lastMediaPlayPauseAt = now
                    lastInteractionAt = now
                    if (creditsCountdown.nextItem != null) cancelCreditsCountdown("remote-key", allowRestart = false)
                    togglePlayback("media-play-pause")
                }
                return@onPreviewKeyEvent true
            }
            val capturedKey = when (event.key) {
                Key.DirectionCenter, Key.Enter -> HiddenPlaybackKey.OK
                Key.DirectionLeft -> HiddenPlaybackKey.LEFT
                Key.DirectionRight -> HiddenPlaybackKey.RIGHT
                else -> null
            }
            if (capturedKey != null && (!controlsVisible || hiddenInputState.active) &&
                !optionMenu && quickPanel == QuickPanel.NONE && error == null) {
                val input = if (event.nativeKeyEvent.isCanceled) HiddenPlaybackEvent.Cancel else when (event.type) {
                    KeyEventType.KeyDown -> HiddenPlaybackEvent.Down(capturedKey, event.nativeKeyEvent.repeatCount, event.nativeKeyEvent.keyCode)
                    KeyEventType.KeyUp -> HiddenPlaybackEvent.Up(capturedKey, event.nativeKeyEvent.keyCode)
                    else -> null
                }
                if (input != null) {
                    lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                    if (input is HiddenPlaybackEvent.Down && creditsCountdown.nextItem != null) cancelCreditsCountdown("remote-key", allowRestart = false)
                    if (dispatchHiddenInput(input) || !controlsVisible) return@onPreviewKeyEvent true
                }
            }
            if (event.type == KeyEventType.KeyDown && event.key != Key.Back) {
                lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                if (event.key == Key.DirectionUp || event.key == Key.DirectionDown ||
                    event.key == Key.DirectionLeft || event.key == Key.DirectionRight
                ) {
                    showExitPrompt = false
                    exitPromptAt = 0L
                }
                if ((event.key == Key.DirectionUp || event.key == Key.DirectionDown || event.key == Key.Menu) &&
                    event.nativeKeyEvent.repeatCount == 0
                ) {
                    controlsVisible = true
                    PageLog.add("ctlShow key=${event.key} rep=${event.nativeKeyEvent.repeatCount}")
                }
            }
            false
        },
    ) {
        PlayerSurface(c)
        PlayerLoadingState(c)
        PlayerPauseIndicator(c)
        PlayerErrorState(c)
        PlayerChapterMenu(c)
        PlayerSeekOsd(c)
        PlayerNextEpisodePrompt(c)
        PlayerIntroPrompt(c)
        PlayerControlsOverlay(c)
        PlayerQuickPanel(c)
        PlayerExitPrompt(c)
        PlayerTrackMenus(c)
        PlayerVolumeOsd(c)
    }
        PlayerMpvConfirmation(c)
    DiagExportDialog(visible = showDiagExport, onDismiss = { showDiagExport = false }) { outcome ->
        val payload = withContext(Dispatchers.Main.immediate) { buildDiagPayload(outcome) }
        exportDiagnosticBundle(context, payload, "playback")
    }
    }
}
}
