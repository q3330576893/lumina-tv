package com.lumina.tv.ui.screens.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.components.mediaImagePlaceholder
import com.lumina.tv.ui.components.rememberSizedMediaImage
import coil.compose.AsyncImage
import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import java.util.Locale
import com.lumina.tv.ui.screens.*
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.RoundedCornerShape
import com.lumina.tv.ui.theme.glass.GlassRuntime
import com.lumina.tv.ui.theme.glass.liquidGlass

@Composable
internal fun BoxScope.PlayerControlsOverlay(c: PlayerController) = with(c) {
    val item = this.item
    val onPlayNext = this.onPlayNext
    val exo = media3Player
    AnimatedVisibility(
        visible = controlsOverlayVisible,
        enter = fadeIn(animationSpec = tween(200)),
        exit = if (isBufferingForDisplay) ExitTransition.None else fadeOut(animationSpec = tween(200)),
    ) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    // M33C 保留 16.dp：保留 M30 调用参数，包括其中的圆角字面量。
                    .liquidGlass(level = GlassRuntime.playbackLevel, shape = RoundedCornerShape(16.dp))
                    .playerControlsPadding(horizontal = LuminaSpacing.PlayerEdge, vertical = LuminaSpacing.Panel),
            ) {
                PlayerProgressBar(c)
            }

            val centerFocusProps: Modifier = if (duration > 0L) {
                Modifier.focusProperties {
                    right = speedFocus
                    down = seekBarFocus
                }
            } else {
                Modifier.focusProperties {
                    right = speedFocus
                    down = speedFocus
                }
            }
            Box(
                Modifier.align(Alignment.Center)
                    .onFocusChanged { controlHasFocus = it.isFocused }
                    .then(centerFocusProps),
            ) {
                CtrlButton(
                    if (desiredPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (desiredPlaying) "暂停" else "播放",
                    primary = true,
                    focusRequester = playFocus,
                ) { dismissSpeedPanel(); togglePlayback() }
            }

            val logoWidth = LuminaSize.PlayerLogoWidth
            val logoHeight = LuminaSize.PlayerLogoHeight
            Box(Modifier.align(Alignment.TopStart).playerOverlayPadding(start = LuminaSpacing.Xxxl, top = LuminaSpacing.Xxl).widthIn(max = logoWidth)) {
                if (!titleLogo.isNullOrBlank() && !titleLogoFailed) {
                    AsyncImage(
                        model = rememberSizedMediaImage(titleLogo, logoWidth, logoHeight),
                        placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                        contentDescription = displayTitle,
                        contentScale = ContentScale.Fit,
                        alignment = Alignment.CenterStart,
                        onError = { titleLogoFailed = true },
                        modifier = Modifier.widthIn(max = logoWidth).heightIn(max = logoHeight),
                    )
                } else {
                    Text(
                        displayTitle,
                        color = Color.White,
                        fontSize = LuminaType.PanelTitle.fontSize,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Column(
                Modifier.align(Alignment.TopEnd).playerOverlayPadding(top = LuminaSpacing.Xxl, end = LuminaSpacing.Xxxl),
                horizontalAlignment = Alignment.End,
            ) {
                Text(
                    if (speedState.userSpeed == 1f) clockText else "$clockText  ${"%.1f".format(Locale.US, speedState.userSpeed)}x",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = LuminaType.SectionTitle.fontSize,
                )
                val networkBytesPerSecond = if (activeEngine == "mpv") {
                    mpvState.cacheSpeedBytesPerSecond
                } else {
                    estimatedBitrate / 8L
                }
                if (networkBytesPerSecond > 0L) {
                    val networkSpeed = if (networkBytesPerSecond >= 1_000_000L) {
                        "%.1f MB/s".format(Locale.US, networkBytesPerSecond / 1_000_000.0)
                    } else {
                        "${(networkBytesPerSecond / 1_000L).coerceAtLeast(1L)} KB/s"
                    }
                    Text(networkSpeed, color = Color.White.copy(alpha = 0.68f), fontSize = LuminaType.BodyLarge.fontSize)
                }
            }

            Row(
                Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = LuminaSpacing.PlayerEdge, bottom = LuminaSpacing.PlayerActionsBottom),
                horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val hasEpisodeButton = item.seriesId != null && onPlayNext != null
                OsdIconButton(Icons.Rounded.FastForward, "倍速播放", speedFocus, playFocus, if (hasEpisodeButton) episodeFocus else menuFocus, playFocus, { controlHasFocus = it }) {
                    if (quickPanel == QuickPanel.SPEED) closeQuickPanel(speedFocus)
                    else {
                        quickContentHasFocus = false
                        quickPanel = QuickPanel.SPEED
                    }
                    optionMenu = false
                }
                if (hasEpisodeButton) {
                    OsdIconButton(Icons.AutoMirrored.Rounded.PlaylistPlay, "选集", episodeFocus, speedFocus, menuFocus, playFocus, { controlHasFocus = it }) {
                        if (quickPanel == QuickPanel.EPISODES) closeQuickPanel(episodeFocus)
                        else {
                            quickContentHasFocus = false
                            quickPanel = QuickPanel.EPISODES
                        }
                        optionMenu = false
                    }
                }
                OsdIconButton(Icons.Rounded.MoreVert, "更多播放选项", menuFocus, if (hasEpisodeButton) episodeFocus else speedFocus, playFocus, playFocus, { controlHasFocus = it }) {
                    quickPanel = QuickPanel.NONE
                    optionMenu = true
                }
            }
        }
    }

}
