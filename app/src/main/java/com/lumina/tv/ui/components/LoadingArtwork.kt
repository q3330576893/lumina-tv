package com.lumina.tv.ui.components

import android.animation.ValueAnimator
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import coil.compose.AsyncImage
import coil.request.ImageRequest

internal val ArtworkPlaceholderColor = Color(0xFF30343B)

/** Only the draw phase observes the shimmer clock; card layout and focus stay untouched. */
@Composable
internal fun LoadingSkeleton(modifier: Modifier = Modifier, corner: Dp = 12.dp) {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val animate = lifecycle.isAtLeast(Lifecycle.State.STARTED) && ValueAnimator.areAnimatorsEnabled()
    val phase = if (animate) rememberInfiniteTransition(label = "loading-shimmer").animateFloat(
        initialValue = -1f, targetValue = 2f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "loading-sweep",
    ) else null
    Box(modifier.clip(RoundedCornerShape(corner)).background(ArtworkPlaceholderColor).drawWithCache {
        val span = size.width * 0.65f
        val brush = Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.09f), Color.Transparent),
            start = Offset.Zero, end = Offset(span, size.height))
        onDrawBehind {
            phase?.let {
                val offset = it.value * size.width
                withTransform({ translate(offset, 0f) }) { drawRect(brush) }
            }
        }
    })
}

@Composable
internal fun LoadingArtwork(
    model: Any?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    corner: Dp = 12.dp,
) {
    val context = LocalContext.current
    val request = remember(context, model) { ImageRequest.Builder(context).data(model).crossfade(false).build() }
    val placeholder = remember { ColorPainter(ArtworkPlaceholderColor) }
    var loading by remember(model) { mutableStateOf(model != null) }
    Box(modifier.clip(RoundedCornerShape(corner))) {
        AsyncImage(
            model = request, contentDescription = contentDescription, contentScale = contentScale,
            placeholder = placeholder, error = placeholder, fallback = placeholder,
            onLoading = { loading = true }, onSuccess = { loading = false }, onError = { loading = false },
            modifier = Modifier.fillMaxSize(),
        )
        if (loading) LoadingSkeleton(Modifier.fillMaxSize(), corner)
    }
}
