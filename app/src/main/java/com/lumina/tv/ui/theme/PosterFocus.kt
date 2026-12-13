package com.lumina.tv.ui.theme

import android.animation.ValueAnimator
import android.app.ActivityManager
import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

enum class PosterFocusVisual(val key: String) {
    Halo("halo"), Legacy("legacy");

    companion object {
        // Change this single key to roll back the default for a release.
        const val DEFAULT_KEY = "halo"
        fun fromKey(key: String): PosterFocusVisual = entries.firstOrNull { it.key == key } ?: Legacy
    }
}

/** All poster focus tuning lives here; legacy values also describe existing caller presets. */
internal object PosterFocusSpec {
    const val SCALE = 1.10f
    val LIFT = 6.dp
    // 接触阴影贴边且小，环境阴影扩散且大（与旧 4/22 的关系一致）。
    val AMBIENT_ELEVATION = 28.dp
    val CONTACT_ELEVATION = 6.dp
    val OUTER_RING_WIDTH = 2.dp
    const val OUTER_RING_ALPHA = 0.85f
    val INNER_RING_WIDTH = 1.dp
    // Total outward reach from the cover edge, including the white ring.
    val GLOW_EXTENT = 10.dp
    const val GLOW_STEPS = 10
    const val GLOW_ALPHA = 0.12f
    const val LOW_MEMORY_CLASS_MB = 192
    val GUTTER_SAFETY = 2.dp

    const val LEGACY_SCALE_LARGE = 1.08f
    const val LEGACY_SCALE_MEDIUM = 1.07f
    const val LEGACY_SCALE_DENSE = 1.05f
    val LEGACY_LIFT = 4.dp
    val LEGACY_AMBIENT_ELEVATION = 22.dp
    val LEGACY_CONTACT_ELEVATION = 4.dp

    fun scale(requested: Float, visual: PosterFocusVisual): Float = when (visual) {
        PosterFocusVisual.Halo -> when (requested) {
            SCALE, LEGACY_SCALE_LARGE, LEGACY_SCALE_MEDIUM, LEGACY_SCALE_DENSE -> SCALE
            else -> requested
        }
        PosterFocusVisual.Legacy -> if (requested == SCALE) LEGACY_SCALE_LARGE else requested
    }

    fun lift(visual: PosterFocusVisual): Dp = if (visual == PosterFocusVisual.Halo) LIFT else LEGACY_LIFT

    /** List owners reserve this space; never apply it as padding to a PosterCard. */
    fun gutter(cardExtent: Dp, requestedScale: Float, lifted: Boolean = false): Dp {
        val maxScale = maxOf(1f, scale(requestedScale, PosterFocusVisual.Halo))
        return cardExtent * ((maxScale - 1f) / 2f) + GLOW_EXTENT * maxScale +
            GUTTER_SAFETY + if (lifted) LIFT else 0.dp
    }
}

internal data class PosterFocusEnvironment(val lowEnd: Boolean, val animationsEnabled: Boolean) {
    fun resolve(requested: PosterFocusVisual): PosterFocusVisual =
        if (lowEnd || !animationsEnabled) PosterFocusVisual.Legacy else requested
}

internal fun posterFocusLowEnd(isLowRamDevice: Boolean, memoryClassMb: Int): Boolean =
    isLowRamDevice || memoryClassMb < PosterFocusSpec.LOW_MEMORY_CLASS_MB

// Outside LuminaTheme, fail safely until a host supplies actual device capabilities.
internal val LocalPosterFocusEnvironment = staticCompositionLocalOf {
    PosterFocusEnvironment(lowEnd = true, animationsEnabled = false)
}

/** One observer per theme host, never one observer or settings read per card/frame. */
@Composable
internal fun rememberPosterFocusEnvironment(): PosterFocusEnvironment {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lowEnd = remember(context) {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        posterFocusLowEnd(manager?.isLowRamDevice ?: true, manager?.memoryClass ?: 0)
    }
    val resolver = context.contentResolver
    fun animationsEnabled(): Boolean = runCatching {
        Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f &&
            ValueAnimator.areAnimatorsEnabled()
    }.getOrDefault(false)
    var animationsEnabled by remember(context) { mutableStateOf(animationsEnabled()) }
    DisposableEffect(resolver, lifecycle) {
        fun refresh() { animationsEnabled = animationsEnabled() }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { refresh() }
        }
        val registered = runCatching {
            resolver.registerContentObserver(
                Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer,
            )
        }.isSuccess
        if (!registered) animationsEnabled = false
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (registered) refresh() else animationsEnabled = false
            }
        }
        lifecycle.addObserver(lifecycleObserver)
        if (registered) refresh()
        onDispose {
            if (registered) resolver.unregisterContentObserver(observer)
            lifecycle.removeObserver(lifecycleObserver)
        }
    }
    return PosterFocusEnvironment(lowEnd, animationsEnabled)
}
