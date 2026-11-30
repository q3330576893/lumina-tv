package com.lumina.tv.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** M17-2: elevations are evaluated in graphicsLayer, without a layout/state read in composition. */
internal object PosterShadowSpec {
    val CONTACT_ELEVATION = 4.dp
    val AMBIENT_ELEVATION = 22.dp

    fun contactElevation(progress: Float): Dp = CONTACT_ELEVATION * progress.coerceIn(0f, 1f)
    fun ambientElevation(progress: Float): Dp = AMBIENT_ELEVATION * progress.coerceIn(0f, 1f)
}

/** M17-3: only poster covers and Hero thumbnails use this directional border. */
internal object TopLightBorderSpec {
    val WIDTH = 1.2.dp
    const val TOP_ALPHA = 0.34f
    const val MIDDLE_ALPHA = 0.20f
    const val BOTTOM_ALPHA = 0.08f
    val colors = listOf(
        Color.White.copy(alpha = TOP_ALPHA),
        Color.White.copy(alpha = MIDDLE_ALPHA),
        Color.White.copy(alpha = BOTTOM_ALPHA),
    )
}

/** The caller remembers the brush; half-stroke inset keeps the outer bounds and corner unchanged. */
internal fun Modifier.topLightBorder(brush: Brush, corner: Dp): Modifier = drawWithContent {
    drawContent()
    val width = TopLightBorderSpec.WIDTH.toPx()
    val inset = width / 2f
    drawRoundRect(
        brush = brush,
        topLeft = Offset(inset, inset),
        size = Size((size.width - width).coerceAtLeast(0f), (size.height - width).coerceAtLeast(0f)),
        cornerRadius = CornerRadius((corner.toPx() - inset).coerceAtLeast(0f)),
        style = Stroke(width),
    )
}
