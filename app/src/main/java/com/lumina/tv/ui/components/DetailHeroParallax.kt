package com.lumina.tv.ui.components

import com.lumina.tv.data.ImageSizes

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import kotlinx.coroutines.CoroutineStart

internal fun detailHeroParallaxEnabled(visible: Boolean, staticBackground: Boolean, animations: Boolean, hasBackdrop: Boolean) =
    visible && staticBackground && animations && hasBackdrop

/** 详情页 hero 的层间错位量，范围 -1..1，静止时为 0。 */
@Stable
internal class DetailHeroDrift internal constructor(private val scope: CoroutineScope) {
    internal val x = Animatable(0f)
    internal val y = Animatable(0f)
    private var enabled = false
    private var horizontal: Job? = null
    private var vertical: Job? = null

    fun setEnabled(value: Boolean) {
        enabled = value
        if (!value) reset()
    }

    fun nudge(dx: Int, dy: Int) {
        if (!enabled) return
        if (dx != 0) {
            horizontal?.cancel()
            horizontal = scope.launch {
            x.snapTo(dx.toFloat())
            x.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 500f))
        }
        }
        if (dy != 0) {
            vertical?.cancel()
            vertical = scope.launch {
            y.snapTo(dy.toFloat())
            y.animateTo(0f, spring(dampingRatio = 0.75f, stiffness = 500f))
        }
        }
    }

    fun reset() {
        horizontal?.cancel()
        vertical?.cancel()
        horizontal = null
        vertical = null
        if (x.value == 0f && y.value == 0f) return
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            x.snapTo(0f)
            y.snapTo(0f)
        }
    }
}

@Composable
internal fun rememberDetailHeroDrift(enabled: Boolean): DetailHeroDrift {
    val scope = rememberCoroutineScope()
    val drift = remember(scope) { DetailHeroDrift(scope) }
    DisposableEffect(drift, enabled) {
        drift.setEnabled(enabled)
        onDispose { drift.setEnabled(false) }
    }
    return drift
}

@Composable
internal fun DetailHeroParallax(
    backdropUrl: String?,
    drift: DetailHeroDrift,
    hazeState: HazeState,
    parallaxEnabled: Boolean,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val image = rememberSizedMediaImage(backdropUrl, maxWidth, maxHeight, requestHeight = ImageSizes.BACKDROP_HEIGHT)
        // 远景：模糊，不位移（模糊层动起来只会暴露边缘，且开销大）
        AsyncImage(
            model = image,
            placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().blur(42.dp).hazeSource(hazeState),
        )
        // 近景：清晰，位移
        AsyncImage(
            model = image,
            placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                if (parallaxEnabled && backdropUrl != null) {
                    translationX = drift.x.value * NEAR_DEPTH_PX
                    translationY = drift.y.value * NEAR_DEPTH_PX
                } else {
                    translationX = 0f
                    translationY = 0f
                }
            },
        )
    }
}

private const val NEAR_DEPTH_PX = 5f   // 1080p 下 5px ≈ 2.5dp
