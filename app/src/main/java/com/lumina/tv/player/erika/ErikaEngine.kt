package com.lumina.tv.player.erika

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.view.Choreographer
import android.view.Surface
import com.sun.jna.JNIEnv
import com.sun.jna.Pointer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask

/**
 * Owns one presenter on a dedicated Looper. Native operations, error retrieval and rendering
 * are serialized there. Commands are synchronous: call open/release off the UI thread because
 * the native HTTP open and presenter destruction can block. open does not implicitly play.
 * The caller owns its Surface and must detach it before releasing it.
 */
class ErikaEngine(context: Context) {
    private val nativeDirectory = context.applicationContext.applicationInfo.nativeLibraryDir
    private val contentScale = context.applicationContext.resources.displayMetrics.density.toDouble()
        .takeIf { it.isFinite() && it > 0 } ?: 1.0
    private val mutableState = MutableStateFlow<ErikaState>(ErikaState.Idle)
    val state: StateFlow<ErikaState> = mutableState.asStateFlow()

    @Volatile private var errorMessage: String? = null
    val lastError: String? get() = errorMessage

    @Volatile private var cachedDurationMs = -1L
    @Volatile private var cachedPositionMs = 0L

    private val submissionLock = Any()
    private var acceptingCommands = true
    private var releaseTask: FutureTask<Unit>? = null
    private val worker = HandlerThread("ErikaEngine").apply { start() }
    private val handler = Handler(worker.looper)

    // Everything below is confined to worker, including JNIEnv.CURRENT and the error slot.
    private var api: ErikaNative.Api? = null
    private var androidApi: ErikaNative.AndroidApi? = null
    private var presenter: Pointer? = null
    private var opened = false
    private var surface: Surface? = null
    private var window: Pointer? = null
    private var attached = false
    private var drawable = false
    private var surfaceWidth = 0
    private var surfaceHeight = 0
    private var event: ErikaNative.Event? = null
    private var pumping = false
    private var choreographer: Choreographer? = null
    private var framePosted = false

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            framePosted = false
            if (!canPump()) return
            guarded(Unit) {
                if (!refreshSurface()) return@guarded
                if (drawable) {
                    val handle = presenter ?: return@guarded
                    if (!checkStatus(native().erika_presenter_render_tick(
                            handle, frameTimeNanos / 1_000_000_000.0, null,
                        ), "render")) return@guarded
                }
                drainEvents()
            }
            if (canPump()) postFrame()
        }
    }

    private val pollTask = object : Runnable {
        override fun run() {
            if (!canPump()) return
            guarded(Unit) {
                val handle = presenter ?: return@guarded
                if (!drawable) {
                    if (!checkStatus(native().erika_presenter_audio_only_tick(handle, null), "audio tick")) return@guarded
                }
                drainEvents()
            }
            if (canPump()) handler.postDelayed(this, POLL_INTERVAL_MS)
        }
    }

    /** True means the native open succeeded; subsequent playback failures arrive via state. */
    fun open(url: String, headers: Map<String, String>, startPositionMs: Long): Boolean = onWorker(false) {
        require(url.isNotBlank() && '\u0000' !in url) { "Media URL is empty or contains NUL" }
        val startMicros = micros(startPositionMs)
        val requestHeaders = headers.toMap()
        requestHeaders.forEach { (name, value) ->
            require(HEADER_NAME.matches(name)) { "Invalid HTTP header name" }
            require(value.none { it == '\u0000' || it == '\r' || it == '\n' }) { "Invalid HTTP header value" }
        }

        // A new handle also isolates asynchronous events from the previous media.
        if (!destroyPresenter()) return@onWorker false
        errorMessage = null
        cachedDurationMs = -1L
        cachedPositionMs = 0L
        mutableState.value = ErikaState.Opening
        var success = false
        try {
            val handle = ensurePresenter() ?: return@onWorker false
            if (!refreshSurface()) return@onWorker false
            val accepted = ErikaNative.OpenRequest(requestHeaders, startMicros).use { request ->
                checkStatus(native().erika_presenter_open_with_options(handle, url, request.options), "open")
            }
            if (!accepted) return@onWorker false
            opened = true
            drainEvents()
            if (mutableState.value is ErikaState.Error) return@onWorker false
            startPumps()
            success = true
            true
        } finally {
            if (!success) destroyPresenter()
        }
    }

    fun play() {
        onWorker(Unit) {
            val handle = mediaHandle() ?: return@onWorker
            if (checkStatus(native().erika_presenter_play(handle), "play")) drainEvents()
        }
    }

    fun pause() {
        onWorker(Unit) {
            val handle = mediaHandle() ?: return@onWorker
            if (checkStatus(native().erika_presenter_pause(handle), "pause")) drainEvents()
        }
    }

    fun seekTo(positionMs: Long) {
        onWorker(Unit) {
            val positionMicros = micros(positionMs)
            val handle = mediaHandle() ?: return@onWorker
            if (checkStatus(native().erika_presenter_seek(handle, positionMicros), "seek")) drainEvents()
        }
    }

    /** Returning from setSurface(null) completes the native detach before the host releases it. */
    fun setSurface(surface: Surface?) {
        onWorker(Unit) {
            require(surface == null || surface.isValid) { "Surface is not valid" }
            if (surface !== this.surface) {
                detachSurface()
                this.surface = surface
            }
            if (surface != null && mutableState.value !is ErikaState.Error) {
                if (ensurePresenter() == null || !refreshSurface()) return@onWorker
                if (canPump()) postFrame()
            }
        }
    }

    /** -1 until a known duration has been reported; no synchronous native read is necessary. */
    fun durationMs(): Long = cachedDurationMs

    /** Last observed native position, in milliseconds (0 before the first position event). */
    fun positionMs(): Long = cachedPositionMs

    /** Idempotent. Concurrent callers wait for the same destroy operation. */
    fun release() {
        val task = synchronized(submissionLock) {
            releaseTask ?: FutureTask(Callable {
                try {
                    guarded(Unit) {
                        val clean = destroyPresenter()
                        surface = null
                        cachedDurationMs = -1L
                        cachedPositionMs = 0L
                        if (clean) mutableState.value = ErikaState.Idle
                    }
                } finally {
                    worker.quitSafely()
                }
            }).also {
                acceptingCommands = false
                releaseTask = it
                if (Thread.currentThread() === worker) it.run()
                else check(handler.post(it)) { "Erika worker has stopped before release" }
            }
        }
        await(task)
    }

    private fun native(): ErikaNative.Api = api ?: ErikaNative.load(nativeDirectory).also { api = it }

    private fun android(): ErikaNative.AndroidApi = androidApi ?: ErikaNative.loadAndroid().also { androidApi = it }

    private fun ensurePresenter(): Pointer? {
        presenter?.let { return it }
        val library = native()
        return library.erika_presenter_create()?.also { presenter = it } ?: run {
            fail(ErikaNative.takeError(library, "Erika presenter creation failed"))
            null
        }
    }

    private fun mediaHandle(): Pointer? {
        if (mutableState.value is ErikaState.Error) return null
        if (!opened || presenter == null) {
            fail("No media is open")
            return null
        }
        return presenter
    }

    private fun refreshSurface(): Boolean {
        val target = surface ?: return true
        if (!target.isValid) {
            fail("Surface became invalid; detach it before releasing it")
            return false
        }
        val handle = presenter ?: return false
        val platform = android()
        val nativeWindow = window ?: platform.ANativeWindow_fromSurface(JNIEnv.CURRENT, target)?.also { window = it }
        if (nativeWindow == null) {
            fail("ANativeWindow_fromSurface returned NULL")
            return false
        }
        val width = platform.ANativeWindow_getWidth(nativeWindow)
        val height = platform.ANativeWindow_getHeight(nativeWindow)
        drawable = false
        // A newly created Surface can temporarily have no extent; retry at the next display frame.
        if (width <= 0 || height <= 0) return true
        if (!attached) {
            val rawWindow = if (com.sun.jna.Native.POINTER_SIZE == 4) {
                Pointer.nativeValue(nativeWindow) and 0xffff_ffffL
            } else {
                Pointer.nativeValue(nativeWindow)
            }
            if (!checkStatus(native().erika_presenter_attach_wgpu_surface(
                    handle, ErikaNative.ANDROID_NATIVE_WINDOW, rawWindow, 0L, width, height, contentScale,
                ), "attach surface")) {
                // Destroy before returning the acquired window even if attach partially failed.
                destroyPresenter()
                return false
            }
            attached = true
        } else if (width != surfaceWidth || height != surfaceHeight) {
            if (!checkStatus(native().erika_presenter_resize_surface(handle, width, height, contentScale), "resize surface")) {
                return false
            }
        }
        surfaceWidth = width
        surfaceHeight = height
        drawable = true
        return true
    }

    private fun detachSurface() {
        val handle = presenter
        if (attached && handle != null) {
            if (!checkStatus(native().erika_presenter_detach_surface(handle), "detach surface")) {
                // Complete destruction before the host is allowed to release the old Surface.
                destroyPresenter()
                return
            }
        }
        releaseWindow()
    }

    private fun releaseWindow() {
        window?.let { android().ANativeWindow_release(it) }
        window = null
        attached = false
        drawable = false
        surfaceWidth = 0
        surfaceHeight = 0
    }

    private fun destroyPresenter(): Boolean {
        stopPumps()
        val handle = presenter
        var clean = true
        var safeToReleaseWindow = !attached
        try {
            if (handle != null && attached) {
                clean = checkStatus(native().erika_presenter_detach_surface(handle), "detach surface")
                safeToReleaseWindow = clean
            }
        } finally {
            try {
                if (handle != null) native().erika_presenter_destroy(handle)
                presenter = null
                opened = false
                safeToReleaseWindow = true
            } finally {
                // If both detach and destroy throw, retaining the reference is safer than UAF.
                if (safeToReleaseWindow) releaseWindow()
            }
        }
        return clean
    }

    private fun startPumps() {
        pumping = true
        handler.post(pollTask)
        postFrame()
    }

    private fun stopPumps() {
        pumping = false
        handler.removeCallbacks(pollTask)
        choreographer?.removeFrameCallback(frameCallback)
        framePosted = false
    }

    private fun canPump(): Boolean = pumping && opened && presenter != null && mutableState.value !is ErikaState.Error

    private fun postFrame() {
        if (!canPump() || surface == null || framePosted) return
        val clock = choreographer ?: Choreographer.getInstance().also { choreographer = it }
        framePosted = true
        clock.postFrameCallback(frameCallback)
    }

    private fun drainEvents() {
        if (mutableState.value is ErikaState.Error) return
        val handle = presenter ?: return
        val library = native()
        val output = event ?: ErikaNative.Event().also { event = it }
        repeat(MAX_EVENTS_PER_POLL) {
            val status = library.erika_presenter_poll_event(handle, output)
            if (status == ErikaNative.NO_EVENT) return
            if (!checkStatus(status, "poll event")) return
            if (mutableState.value is ErikaState.Error) return
            when (output.kind) {
                ErikaNative.EVENT_DURATION -> cachedDurationMs = if (output.duration_micros < 0) -1L else output.duration_micros / 1_000
                ErikaNative.EVENT_POSITION -> cachedPositionMs = java.lang.Long.divideUnsigned(output.position_micros, 1_000L)
                ErikaNative.EVENT_ENDED -> mutableState.value = ErikaState.Ended
                ErikaNative.EVENT_ERROR -> {
                    fail(ErikaNative.takeError(library, "Erika error event (status=${output.status})"))
                    return
                }
                ErikaNative.EVENT_STATE -> when (output.state) {
                    ErikaNative.STATE_IDLE, ErikaNative.STATE_CLOSED -> mutableState.value = ErikaState.Idle
                    ErikaNative.STATE_OPENING -> mutableState.value = ErikaState.Opening
                    ErikaNative.STATE_READY, ErikaNative.STATE_PAUSED -> mutableState.value = ErikaState.Paused
                    ErikaNative.STATE_PLAYING -> mutableState.value = ErikaState.Playing
                    ErikaNative.STATE_STOPPED -> if (mutableState.value != ErikaState.Ended) mutableState.value = ErikaState.Idle
                    ErikaNative.STATE_ERROR -> {
                        fail(ErikaNative.takeError(library, "Erika entered the error state (status=${output.status})"))
                        return
                    }
                }
            }
        }
    }

    private fun checkStatus(status: Int, operation: String): Boolean {
        if (status == ErikaNative.OK) return true
        fail(ErikaNative.takeError(native(), "Erika $operation failed (status=$status)"))
        return false
    }

    private fun fail(message: String) {
        errorMessage = message
        mutableState.value = ErikaState.Error(message)
    }

    private inline fun <T> guarded(fallback: T, action: () -> T): T = try {
        action()
    } catch (failure: Exception) {
        fail("${failure.javaClass.simpleName}: ${failure.message ?: "Erika operation failed"}")
        fallback
    } catch (failure: LinkageError) {
        fail("${failure.javaClass.simpleName}: ${failure.message ?: "Erika native library unavailable"}")
        fallback
    }

    private fun <T> onWorker(fallback: T, action: () -> T): T {
        val task = synchronized(submissionLock) {
            if (!acceptingCommands) return fallback
            FutureTask(Callable { guarded(fallback, action) }).also {
                if (Thread.currentThread() === worker) it.run()
                else check(handler.post(it)) { "Erika worker has stopped" }
            }
        }
        return await(task)
    }

    private fun <T> await(task: FutureTask<T>): T {
        var interrupted = false
        try {
            while (true) {
                try {
                    return task.get()
                } catch (_: InterruptedException) {
                    // Do not report completion while native code still borrows a Surface or header.
                    interrupted = true
                } catch (failure: ExecutionException) {
                    throw IllegalStateException("Erika worker failed", failure.cause)
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun micros(milliseconds: Long): Long {
        require(milliseconds in 0..Long.MAX_VALUE / 1_000) { "Position is outside the supported millisecond range" }
        return milliseconds * 1_000
    }

    private companion object {
        const val POLL_INTERVAL_MS = 50L
        const val MAX_EVENTS_PER_POLL = 64
        val HEADER_NAME = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
    }
}
