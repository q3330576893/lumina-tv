@file:OptIn(dev.chrisbanes.haze.ExperimentalHazeApi::class)

package com.lumina.tv.ui.theme.glass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.TextMain
import dev.chrisbanes.haze.*
import kotlin.math.pow

internal const val GLASS_CENTRE_LIGHT = 0.018f
internal const val GLASS_MIN_CONTRAST = 4.5f

internal fun glassContrast(foreground: Color, background: Color): Float {
    fun luminance(color: Color): Float {
        fun channel(v: Float) = if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)
        return channel(color.red) * 0.2126f + channel(color.green) * 0.7152f + channel(color.blue) * 0.0722f
    }
    val a = luminance(foreground.compositeOver(background))
    val b = luminance(background)
    return (maxOf(a, b) + 0.05f) / (minOf(a, b) + 0.05f)
}

/** Bound the composed result even over a white/HDR-clamped backdrop and centre highlight. */
internal fun readableGlassTint(requested: Color): Color {
    fun worst(tint: Color) = Color.White.copy(alpha = GLASS_CENTRE_LIGHT)
        .compositeOver(tint.compositeOver(Color.White))
    fun minimum(tint: Color) = minOf(glassContrast(TextSub, worst(tint)),
        glassContrast(TextMain.copy(alpha = 0.6f), worst(tint)))
    val opaque = requested.copy(alpha = 1f)
    val base = if (minimum(opaque) >= GLASS_MIN_CONTRAST + 0.15f) opaque else Color(0xFF0A0A0C)
    for (opacity in 80..100) {
        val candidate = base.copy(alpha = opacity / 100f)
        if (minimum(candidate) >= GLASS_MIN_CONTRAST + 0.15f) return candidate
    }
    return base
}

/** Only navigation, controls and modal containers may call this modifier. */
@Composable
internal fun Modifier.liquidGlass(
    level: GlassLevel = GlassRuntime.effectiveLevel,
    shape: Shape = RoundedCornerShape(16.dp),
    tint: Color = MaterialTheme.colorScheme.surface,
    hazeState: HazeState? = null,
): Modifier = composed {
    val target = minOf(level, GlassRuntime.effectiveLevel)
    val source = hazeState ?: LocalGlassBackdrop.current
    val readableTint = remember(tint) { readableGlassTint(tint) }
    val surface = Modifier.clip(shape)
    this.then(when (target) {
        GlassLevel.Extreme -> if (Build.VERSION.SDK_INT >= 33) {
            surface.extremeGlass(source, shape, readableTint)
        } else {
            ObserveGlassDiagnostics(level, GlassLevel.Standard)
            surface.standardGlass(source, shape, readableTint)
        }
        GlassLevel.Standard -> {
            ObserveGlassDiagnostics(level, GlassLevel.Standard)
            surface.standardGlass(source, shape, readableTint)
        }
        GlassLevel.Basic -> {
            ObserveGlassDiagnostics(level, GlassLevel.Basic)
            surface.basicGlass(source, shape, readableTint)
        }
        GlassLevel.Off -> surface.background(readableTint, shape)
    })
}

private fun Modifier.frostedBackdrop(source: HazeState, radius: Float): Modifier = hazeEffect(source) {
    // Haze 1.5 defaults to SDK 32; RenderEffect itself is supported on SDK 31.
    blurEnabled = Build.VERSION.SDK_INT >= 31
    backgroundColor = Color.Transparent
    tints = emptyList()
    fallbackTint = HazeTint(Color.Transparent)
    blurRadius = radius.dp
    noiseFactor = 0f
    inputScale = HazeInputScale.Fixed(if (radius == 0f) 1f else 0.5f)
}

private fun Modifier.standardGlass(source: HazeState, shape: Shape, tint: Color): Modifier =
    frostedBackdrop(source, 20f).glassFinish(shape, tint, thickness = true)

private fun Modifier.basicGlass(source: HazeState, shape: Shape, tint: Color): Modifier =
    // API 26–30 use Haze's scrim fallback; no synchronous CPU blur/readback on the UI thread.
    frostedBackdrop(source, 8f).glassFinish(shape, tint, thickness = false)

@RequiresApi(33)
@Composable
private fun Modifier.extremeGlass(source: HazeState, shape: Shape, tint: Color): Modifier {
    val shader = remember { runCatching { RuntimeShader(LIQUID_GLASS_AGSL) }.getOrNull() }
    if (shader == null) {
        ObserveGlassDiagnostics(GlassLevel.Extreme, GlassLevel.Standard)
        return standardGlass(source, shape, tint)
    }
    ObserveGlassDiagnostics(GlassLevel.Extreme, GlassLevel.Extreme)
    val backdrop = rememberGraphicsLayer()
    val foreground = rememberGraphicsLayer()
    // Record Haze's backdrop separately. Applying graphicsLayer.renderEffect to the whole
    // container would refract the labels/buttons instead of only the sampled background.
    return drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val radius = (outline as? Outline.Rounded)?.roundRect?.topLeftCornerRadius?.x ?: 16.dp.toPx()
        shader.setFloatUniform("center", size.width / 2f, size.height / 2f)
        shader.setFloatUniform("size", size.width.coerceAtLeast(1f), size.height.coerceAtLeast(1f))
        shader.setFloatUniform("cornerRadius", radius.coerceAtLeast(1f))
        shader.setFloatUniform("refractStrength", 8f)
        shader.setFloatUniform("tintColor", tint.red, tint.green, tint.blue)
        shader.setFloatUniform("tintAlpha", 0f) // Readability tint is composited after physical lighting.
        // Android snapshots the shader uniforms when creating the effect. Rebuild only
        // when the draw cache (size/shape/tint) changes, after all uniforms are set.
        backdrop.renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        onDrawWithContent {
            backdrop.record { this@onDrawWithContent.drawContent() }
            drawLayer(backdrop)
            drawLayer(foreground)
        }
    }.frostedBackdrop(source, 0f).drawWithContent {
        // Do not draw the foreground into the backdrop recording.
        foreground.record { this@drawWithContent.drawContent() }
    }.glassFinish(shape, tint, thickness = true)
}

private fun Modifier.glassFinish(shape: Shape, tint: Color, thickness: Boolean): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val edge = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.32f),
        Color.White.copy(alpha = 0.04f), Color.White.copy(alpha = 0.18f)),
        start = Offset.Zero, end = Offset(size.width, size.height))
    val centre = Brush.radialGradient(listOf(Color.White.copy(alpha = GLASS_CENTRE_LIGHT),
        Color.Black.copy(alpha = 0.12f)), center = Offset(size.width * 0.45f, size.height * 0.4f),
        radius = maxOf(size.width, size.height).coerceAtLeast(1f) * 0.7f)
    onDrawBehind {
        drawOutline(outline, tint)
        if (thickness) {
            drawOutline(outline, centre)
            drawOutline(outline, Color.Black.copy(alpha = 0.14f), style = Stroke(6.dp.toPx()))
        }
        drawOutline(outline, edge, style = Stroke(1.dp.toPx()))
    }
}
