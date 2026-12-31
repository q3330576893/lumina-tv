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
    private val diagnostics = GlassDiagnostics(Build.VERSION.SDK_INT)
    private var lowMemory by mutableStateOf(true)
    private var visiblePlayers by mutableIntStateOf(0)
    var preference by mutableStateOf("auto")
        private set

    fun initialize(context: Context) {
        val manager = context.getSystemService(ActivityManager::class.java)
        lowMemory = glassLowMemory(manager?.isLowRamDevice == true, manager?.memoryClass ?: 128)
        // 用户要求恒定磨砂极致外观；旧的 glassStyle/hide 偏好不再参与判定。
        ThemeRuntime.applyGlass("frosted")
    }

    fun select(key: String) {
        // 启动入口在初始化后恢复旧外观偏好；此处重申固定磨砂外观。
        if (ThemeRuntime.glassStyle != "frosted") ThemeRuntime.applyGlass("frosted")
        preference = key.takeIf { it == "auto" || GlassLevel.entries.any { level -> level.key == it } } ?: "auto"
        diagnostics.resetFrames() // Changing preferences never resets the session ceiling.
    }

    /** 用户要求恒定极致；帧监控与层预算保留供 M30Checks 与后续诊断使用，但不再影响渲染。 */
    val effectiveLevel: GlassLevel
        get() = GlassLevel.Extreme
    val playbackLevel: GlassLevel
        get() = GlassLevel.Extreme

    fun playerEntered() {
        visiblePlayers++
        diagnostics.resetFrames()
        if (diagnostics.mountedCount > 0) log("reason=playback")
    }
    fun playerLeft() {
        visiblePlayers = (visiblePlayers - 1).coerceAtLeast(0)
        diagnostics.resetFrames()
        if (diagnostics.mountedCount > 0) log("reason=playback")
    }

    private fun log(reason: String) {
        val report = diagnostics.report(lowMemory, ThemeRuntime.trueBlurEnabled, preference, visiblePlayers > 0)
        PageLog.add("glass $reason $report")
    }

    fun acquire(owner: Any, requested: GlassLevel, actual: GlassLevel) {
        diagnostics.acquire(owner, requested, actual)
        log("reason=mount")
    }

    fun release(owner: Any) {
        diagnostics.release(owner)
        log("reason=unmount")
    }

    fun frame(durationNanos: Long, droppedReports: Int) {
        if (diagnostics.frame(durationNanos, droppedReports)) log("reason=jank")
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
internal fun ObserveGlassDiagnostics(requested: GlassLevel, actual: GlassLevel) {
    val owner = remember { Any() }
    DisposableEffect(owner, requested, actual) {
        GlassRuntime.acquire(owner, requested, actual)
        onDispose { GlassRuntime.release(owner) }
    }
    val view = LocalView.current
    val window = (view.parent as? DialogWindowProvider)?.window ?: view.context.activity()?.window
    DisposableEffect(window) {
        if (window != null) GlassFrameMonitors.attach(window)
        onDispose {
            if (window != null) GlassFrameMonitors.detach(window)
        }
    }
}
