package com.lumina.tv.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.theme.PosterFocusSpec
import com.lumina.tv.ui.theme.PosterFocusVisual
import kotlin.math.ceil

/** M17-2: elevations are evaluated in graphicsLayer, without a layout/state read in composition. */
internal object PosterShadowSpec {
    val CONTACT_ELEVATION = PosterFocusSpec.CONTACT_ELEVATION
    val AMBIENT_ELEVATION = PosterFocusSpec.AMBIENT_ELEVATION

    fun contactElevation(progress: Float, visual: PosterFocusVisual = PosterFocusVisual.Halo): Dp =
        (if (visual == PosterFocusVisual.Halo) CONTACT_ELEVATION else PosterFocusSpec.LEGACY_CONTACT_ELEVATION) * progress.coerceIn(0f, 1f)
    fun ambientElevation(progress: Float, visual: PosterFocusVisual = PosterFocusVisual.Halo): Dp =
        (if (visual == PosterFocusVisual.Halo) AMBIENT_ELEVATION else PosterFocusSpec.LEGACY_AMBIENT_ELEVATION) * progress.coerceIn(0f, 1f)
}

/** Rasterize only when size/density/theme changes. Active frames add exactly one image draw. */
internal fun Modifier.posterFocusHalo(strength: () -> Float, corner: Dp, accent: Color): Modifier = drawWithCache {
    // Pixel-aligned transparent guard avoids cutting off antialiasing at the texture edge.
    val outset = ceil(PosterFocusSpec.GLOW_EXTENT.toPx()) + 1f
    val halo = ImageBitmap(ceil(size.width + outset * 2f).toInt().coerceAtLeast(1),
        ceil(size.height + outset * 2f).toInt().coerceAtLeast(1))
    CanvasDrawScope().draw(this, layoutDirection, Canvas(halo), size) {
        translate(outset, outset) { drawPosterHalo(corner, accent) }
    }
    onDrawWithContent {
        drawContent()
        val progress = strength().coerceIn(0f, 1f)
        if (progress > 0f) drawImage(halo, topLeft = Offset(-outset, -outset), alpha = progress)
    }
}

/** Called once per cache build. Both rings are DrawScope strokes, never layout children. */
internal fun DrawScope.drawPosterHalo(corner: Dp, accent: Color) {
    val cornerPx = corner.toPx()
    val outerWidth = PosterFocusSpec.OUTER_RING_WIDTH.toPx()
    val glowExtent = PosterFocusSpec.GLOW_EXTENT.toPx()
    // Nested faint strokes form a monotonic white falloff, reaching exactly GLOW_EXTENT.
    for (step in PosterFocusSpec.GLOW_STEPS downTo 1) {
        val reach = outerWidth + (glowExtent - outerWidth) * step / PosterFocusSpec.GLOW_STEPS
        val inset = -reach / 2f
        drawRoundRect(
            color = Color.White.copy(alpha = PosterFocusSpec.GLOW_ALPHA * (1f - step.toFloat() / (PosterFocusSpec.GLOW_STEPS + 1))),
            topLeft = Offset(inset, inset),
            size = Size(size.width + reach, size.height + reach),
            cornerRadius = CornerRadius(cornerPx - inset),
            style = Stroke(reach),
        )
    }
    val outerInset = -outerWidth / 2f
    drawRoundRect(
        color = Color.White.copy(alpha = PosterFocusSpec.OUTER_RING_ALPHA),
        topLeft = Offset(outerInset, outerInset),
        size = Size(size.width + outerWidth, size.height + outerWidth),
        cornerRadius = CornerRadius(cornerPx - outerInset),
        style = Stroke(outerWidth),
    )
    val innerWidth = PosterFocusSpec.INNER_RING_WIDTH.toPx()
    val innerInset = innerWidth / 2f
    drawRoundRect(
        color = accent,
        topLeft = Offset(innerInset, innerInset),
        size = Size((size.width - innerWidth).coerceAtLeast(0f), (size.height - innerWidth).coerceAtLeast(0f)),
        cornerRadius = CornerRadius((cornerPx - innerInset).coerceAtLeast(0f)),
        style = Stroke(innerWidth),
    )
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
