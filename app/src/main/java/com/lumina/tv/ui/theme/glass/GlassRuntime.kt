package com.lumina.tv.ui.theme.glass

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.FrameMetrics
import android.view.Window
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import com.lumina.tv.diag.PageLog
import com.lumina.tv.ui.theme.ThemeRuntime
import dev.chrisbanes.haze.HazeState

internal val LocalGlassBackdrop = staticCompositionLocalOf { HazeState() }

internal object GlassRuntime {
    private val policy = GlassPolicy()
    private val budget = GlassLayerBudget()
    private var revision by mutableIntStateOf(0)
    private var budgetRevision by mutableIntStateOf(0)
    private var lowMemory by mutableStateOf(true)
    private var visiblePlayers by mutableIntStateOf(0)
    var preference by mutableStateOf("auto")
        private set

    fun initialize(context: Context) {
        val manager = context.getSystemService(ActivityManager::class.java)
        lowMemory = glassLowMemory(manager?.isLowRamDevice == true, manager?.memoryClass ?: 128)
    }

    fun select(key: String) {
        preference = key.takeIf { it == "auto" || GlassLevel.entries.any { level -> level.key == it } } ?: "auto"
        policy.resetFrames() // Changing preferences never resets the session ceiling.
    }

    val effectiveLevel: GlassLevel
        get() {
            revision // Observe only downgrades, never individual frames.
            return policy.resolve(Build.VERSION.SDK_INT, lowMemory, ThemeRuntime.trueBlurEnabled,
                preference, visiblePlayers > 0)
        }
    val playbackLevel: GlassLevel get() = minOf(effectiveLevel, GlassLevel.Standard)

    fun playerEntered() {
        val before = effectiveLevel
        visiblePlayers++
        policy.resetFrames()
        if (before > effectiveLevel) PageLog.add("glass downgrade from=${before.key} to=${effectiveLevel.key} reason=playback")
    }
    fun playerLeft() {
        visiblePlayers = (visiblePlayers - 1).coerceAtLeast(0)
        policy.resetFrames()
    }
    fun acquire(owner: Any) { budget.acquire(owner); budgetRevision++ }
    fun release(owner: Any) { budget.release(owner); budgetRevision++; policy.resetFrames() }
    fun permits(owner: Any): Boolean { budgetRevision; return budget.permits(owner) }

    fun frame(durationNanos: Long, droppedReports: Int) {
        if (budget.activeCount == 0) return
        if (droppedReports > 0) policy.resetFrames()
        val from = effectiveLevel
        val to = policy.frame(durationNanos, from) ?: return
        revision++
        PageLog.add("glass downgrade from=${from.key} to=${to.key} reason=jank")
    }

    fun rendererFailed() {
        // Same session ceiling applies to an unsupported vendor shader implementation.
        val from = effectiveLevel
        if (from != GlassLevel.Extreme) return
        policy.limitTo(GlassLevel.Standard)
        revision++
        PageLog.add("glass downgrade from=extreme to=${effectiveLevel.key} reason=shader")
    }
}

@Composable
internal fun PlayerGlassVisibility() {
    DisposableEffect(Unit) {
        GlassRuntime.playerEntered()
        onDispose { GlassRuntime.playerLeft() }
    }
}

private fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

/** Reference counted per window, including Dialog/Popup windows. No polling or timer. */
private object GlassFrameMonitors {
    private data class Monitor(val listener: Window.OnFrameMetricsAvailableListener, var users: Int)
    private val windows = mutableMapOf<Window, Monitor>()
    fun attach(window: Window) {
        windows[window]?.let { it.users++; return }
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
            if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 0L) {
                GlassRuntime.frame(metrics.getMetric(FrameMetrics.TOTAL_DURATION), dropped)
            }
        }
        window.addOnFrameMetricsAvailableListener(listener, Handler(Looper.getMainLooper()))
        windows[window] = Monitor(listener, 1)
    }
    fun detach(window: Window) {
        val monitor = windows[window] ?: return
        if (--monitor.users == 0) {
            window.removeOnFrameMetricsAvailableListener(monitor.listener)
            windows.remove(window)
        }
    }
}

@Composable
internal fun rememberBudgetedGlassLevel(requested: GlassLevel): GlassLevel {
    val owner = remember { Any() }
    val desired = minOf(requested, GlassRuntime.effectiveLevel)
    val enabled = desired != GlassLevel.Off
    DisposableEffect(owner, enabled) {
        if (enabled) GlassRuntime.acquire(owner)
        onDispose { if (enabled) GlassRuntime.release(owner) }
    }
    val actual = if (GlassRuntime.permits(owner)) desired else GlassLevel.Off
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: view.context.activity()?.window
    DisposableEffect(window, actual != GlassLevel.Off) {
        if (window != null && actual != GlassLevel.Off) GlassFrameMonitors.attach(window)
        onDispose {
            if (window != null && actual != GlassLevel.Off) GlassFrameMonitors.detach(window)
        }
    }
    return actual
}
