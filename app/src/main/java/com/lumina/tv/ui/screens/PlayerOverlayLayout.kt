package com.lumina.tv.ui.screens

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.ui.SubtitleView
import com.lumina.tv.ui.theme.TvSafeArea
import kotlin.math.roundToInt

/** Applied only to overlay roots. Neither video surface is inset. */
internal fun Modifier.playerOverlayPadding(
    start: Dp = 0.dp, top: Dp = 0.dp, end: Dp = 0.dp, bottom: Dp = 0.dp,
): Modifier = padding(
    start = TvSafeArea.horizontal(start), end = TvSafeArea.horizontal(end),
    top = TvSafeArea.vertical(top), bottom = TvSafeArea.vertical(bottom),
)

internal fun Modifier.playerControlsPadding(horizontal: Dp, vertical: Dp): Modifier =
    playerOverlayPadding(horizontal, vertical, horizontal, vertical)

/** SubtitleView renders independently of Compose and of PlayerView's full-screen video. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun SubtitleView.applyTvSubtitleInsets(bottomFraction: Float) {
    val density = resources.displayMetrics.density
    val horizontal = (TvSafeArea.Horizontal.value * density).roundToInt()
    val vertical = (TvSafeArea.Vertical.value * density).roundToInt()
    setPadding(horizontal, vertical, horizontal, 0)
    val viewportHeight = height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
    setBottomPaddingFraction(maxOf(bottomFraction.coerceIn(0f, 0.25f), vertical.toFloat() / viewportHeight.coerceAtLeast(1)))
}
