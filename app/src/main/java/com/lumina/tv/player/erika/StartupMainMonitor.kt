package com.lumina.tv.player.erika

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Printer
import android.view.Choreographer
import android.view.WindowManager
import kotlin.math.roundToLong

/** Confined to the UI looper. A frame gap can span several missed vsyncs. */
internal class StartupMainMonitor(private val startup: ErikaStartup) : Choreographer.FrameCallback {
    private var choreographer: Choreographer? = null
    private var previousFrame = 0L
    private var interval = 0.0
    private var gaps = 0
    private var skipped = 0L
    private var restore: (() -> Unit)? = null
    private var handler: Handler? = null
    private val timeout = Runnable { close() }

    @Suppress("DEPRECATION")
    fun start(context: Context, traceLooper: Boolean) {
        runCatching {
            val hz = context.getSystemService(WindowManager::class.java).defaultDisplay.refreshRate
            if (hz.isFinite() && hz > 0) {
                interval = 1e9 / hz
                previousFrame = System.nanoTime()
                startup.json.put("droppedFrameCallbacks", 0).put("skippedFrames", 0)
                choreographer = Choreographer.getInstance().also { it.postFrameCallback(this) }
            }
        }
        val main = Looper.getMainLooper()
        handler = Handler(main).also { it.postDelayed(timeout, 30_000L) }
        if (!traceLooper) return
        runCatching {
            // Looper exposes no public getter. If access is restricted, keep frame sampling
            // alone. Never replace a printer we cannot read and subsequently restore.
            val field = Looper::class.java.getDeclaredField("mLogging").apply { isAccessible = true }
            val previous = field.get(main) as Printer?
            val printer = Printer { line ->
                runCatching {
                    previous?.println(line)
                    startup.longTasks.line(line, SystemClock.uptimeMillis())
                }.onFailure { startup.failures.observeFailure(it, "println", "Looper.Printer") }
            }
            restore = {
                if (field.get(main) === printer) main.setMessageLogging(previous)
            }
            main.setMessageLogging(printer)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        val clock = choreographer ?: return
        runCatching {
            val missed = ((frameTimeNanos - previousFrame) / interval).roundToLong() - 1
            previousFrame = frameTimeNanos
            if (missed > 0) {
                skipped += missed
                startup.json.put("droppedFrameCallbacks", ++gaps).put("skippedFrames", skipped)
            }
            clock.postFrameCallback(this)
        }.onFailure { close() }
    }

    fun close() {
        try {
            runCatching { handler?.removeCallbacks(timeout) }
            runCatching { choreographer?.removeFrameCallback(this) }
            choreographer = null
        } finally {
            runCatching { restore?.invoke() }
            restore = null
        }
    }
}
