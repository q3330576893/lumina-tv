package com.lumina.tv.player.erika

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Choreographer
import android.view.Surface
import com.lumina.tv.data.isNativeTransportHeader
import com.lumina.tv.player.PendingSeekConfirmation
import com.sun.jna.JNIEnv
import com.sun.jna.Pointer
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

// Release leaves the final sample in the flow. Keep only the read-only flow, not the engine.
@Volatile internal var lastErikaDiagnostics: StateFlow<ErikaEngine.VideoStats>? = null
    private set

/** Main-thread selection snapshot. Null leaves the native default, -1 disables subtitles. */
internal data class ErikaInitialControls(
    val volume: Int, val speed: Float, val offset: Long, val audioId: Long?, val subtitleId: Long?,
) {
    inline fun applyTo(
        setVolume: (Int) -> Boolean, setRate: (Float) -> Boolean, setDelay: (Long) -> Boolean,
        selectAudio: (Long) -> Boolean, selectSubtitle: (Long) -> Boolean, tracksChanged: () -> Unit,
    ) {
        if (!setVolume(volume) || !setRate(speed) || !setDelay(offset)) return
        if (audioId != null && !selectAudio(audioId)) return
        if (subtitleId != null && !selectSubtitle(subtitleId)) return
        if (audioId != null || subtitleId != null) tracksChanged()
    }
}

/**
 * Owns one presenter on a dedicated Looper. Native operations, error retrieval and rendering
 * are serialized there. Commands are synchronous: call open/release off the UI thread because
 * the native HTTP open and presenter destruction can block. open does not implicitly play.
 * The caller owns its Surface and must detach it before releasing it.
 */
class ErikaEngine(context: Context) {
    internal var failureRecorder = ErikaFailureRecorder(SystemClock::elapsedRealtime)
    private val nativeDirectory = context.applicationContext.applicationInfo.nativeLibraryDir
    private val contentScale = context.applicationContext.resources.displayMetrics.density.toDouble()
        .takeIf { it.isFinite() && it > 0 } ?: 1.0
    private val mutableState = MutableStateFlow<ErikaState>(ErikaState.Idle)
    val state: StateFlow<ErikaState> = mutableState.asStateFlow()

    internal val lastError: ErikaState.Error? get() = mutableState.value as? ErikaState.Error
    @Volatile internal var probe = ErikaOpenProbe(surfaceScale = contentScale)
        private set
    @Volatile private var readingTracks = false

    @Volatile private var cachedDurationMs = -1L
    @Volatile private var cachedPositionMs = 0L

    data class Track(val id: Long, val kind: Int, val external: Boolean, val selected: Boolean,
        val title: String?, val language: String?, val codec: String?, val channels: Int?,
        val videoFps: Float? = null)
    @Volatile var tracks: List<Track> = emptyList()
        private set
    internal data class BufferStats(val count: Int = 0, val durationMs: Long = 0, val startedAt: Long? = null) {
        fun durationAt(now: Long): Long = durationMs + (startedAt?.let { (now - it).coerceAtLeast(0L) } ?: 0L)
    }
    @Volatile internal var bufferStats = BufferStats()
        private set
    val buffering: Boolean get() = bufferStats.startedAt != null
    internal data class VideoStats(
        val frames: Long? = null, val decoder: String? = null, val renderer: String? = null,
        val backpressureDrops: Long? = null, val firstFrameAt: Long? = null,
    )
    private val videoStats = MutableStateFlow(VideoStats())
    @Volatile internal var onFirstFrame: (() -> Unit)? = null
    @Volatile internal var onError: (() -> Unit)? = null
    internal val diagnostics = videoStats.asStateFlow()
    val renderedVideoFrames: Long get() = videoStats.value.frames ?: 0L
    @Volatile var positionObserved = false
        private set
    private val stats by lazy { ErikaNative.PresenterStats() }

    internal val surfaceGeneration = SurfaceGeneration()
    private var boundGeneration = 0L
    private val submissionLock = Any()
    private val coldOpen = ErikaOpenCancellation<Pointer> { interrupt ->
        // Neither the UI nor the serial command queue should wait inside the interrupt ABI.
        com.lumina.tv.AppRuntime.appScope.launch { interrupt() }
    }
    internal val openCancelled get() = coldOpen.cancelled
    internal fun interruptOpen() = coldOpen.interrupt()
    fun cancelOpen() = coldOpen.cancel()
    @Volatile private var lifecycle = ErikaLifecycle.ACTIVE
    internal val acceptingCommands get() = lifecycle.acceptsCommands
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
    private var subtitleSettings = ErikaSubtitleSettings()
    private var event: ErikaNative.Event? = null
    private var pumping = false
    private var choreographer: Choreographer? = null
    private var framePosted = false
    private var foreground = true
    private var audioOnly = false
    private var pausedByCommand = false
    private var resuming = false
    private var seekUntil = 0L
    private var selectionUntil = 0L
    private var nextStatsAt = 0L
    private var nextDiagnosticsAt = 0L

    private fun pump(now: Long = SystemClock.elapsedRealtime()): ErikaPump {
        val current = mutableState.value
        return erikaPump(
            state = if (pausedByCommand && current !is ErikaState.Error) ErikaState.Paused else current,
            foreground = foreground, drawable = drawable, audioOnly = audioOnly,
            awaitingFrame = renderedVideoFrames == 0L, seeking = now < seekUntil, selecting = now < selectionUntil,
            buffering = buffering, resuming = resuming,
        )
    }

    private val frameCallback = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            framePosted = false
            if (!canPump()) return
            val mode = pump()
            if (!mode.render || !surfaceGeneration.current(boundGeneration)) return
            guarded(Unit, "render") {
                val handle = presenter ?: return@guarded
                // The v0.3.9 tick can return PresenterStats. Observe frame one immediately,
                // without another get_stats call or parsing diagnostics on the frame path.
                val first = renderedVideoFrames == 0L
                val output = if (first) stats.pointer else null
                if (!checkStatus(native().erika_presenter_render_tick(
                        handle, frameTimeNanos / 1_000_000_000.0, output,
                    ), "render")) return@guarded
                if (first) {
                    stats.readField("rendered_video_frames")
                    if (stats.rendered_video_frames > 0L) {
                        publishVideoStats(videoStats.value.copy(frames = stats.rendered_video_frames),
                            SystemClock.elapsedRealtime(), "render_tick")
                    }
                }
                if (mode == ErikaPump.FAST_VIDEO) drainEvents()
            }
            postFrame()
        }
    }

    private val pollTask = object : Runnable {
        override fun run() {
            if (!canPump()) return
            guarded(Unit, "poll") {
                val handle = presenter ?: return@guarded
                if (foreground && !drawable && surface != null && mutableState.value !is ErikaState.Error) {
                    if (!refreshSurface()) return@guarded
                }
                if (pump() == ErikaPump.AUDIO) {
                    if (!checkStatus(native().erika_presenter_audio_only_tick(handle, null), "audio tick")) return@guarded
                }
                drainEvents()
                val now = SystemClock.elapsedRealtime()
                if (canPump() && pump(now).sampleStats && now >= nextStatsAt) {
                    nextStatsAt = now + STATS_INTERVAL_MS
                    if (checkStatus(native().erika_presenter_get_stats(handle, stats), "stats")) {
                        updateVideoStats(handle)
                    }
                }
            }
            if (canPump()) {
                postFrame()
                handler.postDelayed(this, pump().pollMs)
            }
        }
    }

    private fun publishVideoStats(sample: VideoStats, now: Long, source: String) {
        if (videoStats.value.startsVideo(sample.frames)) {
            probe = probe.copy(firstFrameAtMs = now, firstFrameSource = source)
            videoStats.value = sample.copy(firstFrameAt = now)
            // Post only after the immutable stats and the worker timestamp are visible.
            onFirstFrame?.invoke()
        } else {
            videoStats.value = sample
        }
    }

    private val diagnosticSlot = DiagnosticSlot(dispatch = { bytes, complete ->
        com.lumina.tv.AppRuntime.appScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val result = runCatching { parseDiagnostics(bytes, failureRecorder) }
                .onFailure { failureRecorder.observeFailure(it, "parseDiagnostics", "diagnostics.dispatch") }.getOrNull()
            handler.post { complete(result) }
        }
    }, publish = { result ->
        if (canPump()) {
            if (probe.stutter != result.stutter) probe = probe.copy(stutter = result.stutter)
            val current = videoStats.value
            videoStats.value = current.copy(decoder = result.decoder ?: current.decoder, renderer = result.renderer)
        }
    })

    private fun updateVideoStats(handle: Pointer) {
        val now = SystemClock.elapsedRealtime()
        // The stats path can win the first-frame race too. Notify before optional JSON capture.
        val sample = videoStats.value
        if (sample.startsVideo(stats.rendered_video_frames)) {
            publishVideoStats(sample.copy(frames = stats.rendered_video_frames), now, "stats")
        }
        val previous = videoStats.value
        var decoder = previous.decoder
        if (now >= nextDiagnosticsAt) {
            nextDiagnosticsAt = now + if (pump(now) == ErikaPump.VIDEO) 3 * DIAGNOSTICS_INTERVAL_MS else DIAGNOSTICS_INTERVAL_MS
            // Optional ABI. Capture panic on this thread before releasing the native string.
            val bytes = runCatching {
                ErikaNative.diagnostics(native(), handle) { status ->
                    if (status == ErikaNative.PANIC) checkStatus(status, "diagnostics")
                }
            }.getOrNull()
            if (!canPump()) return
            if (bytes != null) diagnosticSlot.offer(bytes)
        }
        // Cumulative counters only identify the decoder when the route is unambiguous.
        if (decoder == null) decoder = when {
            stats.hardware_video_frames > 0 && stats.software_video_frames == 0L -> "mediacodec"
            stats.software_video_frames > 0 && stats.hardware_video_frames == 0L -> "software"
            else -> null
        }
        publishVideoStats(VideoStats(
            stats.rendered_video_frames, decoder, previous.renderer,
            backpressureDrops = stats.video_frame_backpressure_drops,
            firstFrameAt = previous.firstFrameAt,
        ), now, "stats")
    }

    /** Only the synchronous native network probe gets the longer deadline. */
    fun open(url: String, headers: Map<String, String>, startPositionMs: Long, lowReadAhead: Boolean = false): Boolean {
        if (openCancelled) return false
        val requestHeaders = if (headers.keys.any(::isNativeTransportHeader)) {
            headers.filterKeys { !isNativeTransportHeader(it) }
        } else headers
        val attached = onWorker(false, "attach") {
            if (lastError != null || (opened && !destroyPresenter())) return@onWorker false
            probe = ErikaOpenProbe(surfaceScale = contentScale, nativeLoadMs = probe.nativeLoadMs,
                prewarmNativeHit = probe.prewarmNativeHit)
            cachedDurationMs = -1L
            cachedPositionMs = 0L
            positionObserved = false
            tracks = emptyList()
            bufferStats = BufferStats()
            diagnosticSlot.reset()
            nextDiagnosticsAt = 0L
            videoStats.value = VideoStats()
            lastErikaDiagnostics = diagnostics
            audioOnly = false
            pausedByCommand = false
            resuming = false
            seekUntil = 0L
            selectionUntil = 0L
            transition(ErikaState.Opening)
            val handle = ensurePresenter() ?: return@onWorker false
            if (!refreshSurface()) return@onWorker false
            captureOutputStatus(handle)
            acceptingCommands && lastError == null
        }
        if (!attached || openCancelled) return false
        val accepted = onWorker(false, "open") {
            require(url.isNotBlank() && '\u0000' !in url) { "Media URL is empty or contains NUL" }
            requestHeaders.forEach { (name, value) ->
                // Reject an unsafe direct call before passing any headers to the C ABI.
                require(HEADER_NAME.matches(name) && !name.equals("X-Emby-Authorization", true)) {
                    "Invalid native HTTP header name"
                }
                require(value.none { it == '\u0000' || it == '\r' || it == '\n' }) { "Invalid HTTP header value" }
            }
            val handle = checkNotNull(presenter)
            ErikaNative.OpenRequest(requestHeaders, micros(startPositionMs), lowReadAhead).use { request ->
                val library = native()
                coldOpen.open(create = {
                    if (url.startsWith("https://", true) || url.startsWith("http://", true)) {
                        runCatching { library.erika_cold_open_cancellation_create() }.getOrNull()
                    } else null
                }, interrupt = library::erika_cold_open_cancellation_interrupt,
                    release = library::erika_cold_open_cancellation_release) network@ { ticket ->
                    if (!acceptingCommands) return@network false
                    failureRecorder.stage = ErikaStage.OPEN
                    probe = probe.copy(openAtMs = SystemClock.elapsedRealtime(), stage = ErikaStage.OPEN,
                        readAheadBytes = request.options.http_read_ahead_bytes)
                    val status = if (ticket != null) {
                        library.erika_presenter_open_with_options_cancellable(handle, url, request.options, ticket)
                    } else library.erika_presenter_open_with_options(handle, url, request.options)
                    probe = probe.copy(openReturnedAtMs = SystemClock.elapsedRealtime())
                    // Read the thread-local error before releasing the ticket. Panic always quarantines.
                    val ok = if (openCancelled && status != ErikaNative.PANIC) false else checkStatus(status, "open")
                    if (ok) {
                        failureRecorder.stage = ErikaStage.INIT_CONTROLS
                        probe = probe.copy(stage = ErikaStage.INIT_CONTROLS)
                    }
                    ok
                }
            }
        }
        if (!accepted || openCancelled) return false
        val drained = onWorker(false, "drainEvents") {
            // The next command always enumerates tracks, even without a track event.
            drainEvents(refreshOnChange = false)
            acceptingCommands && lastError == null
        }
        if (!drained) return false
        return onWorker(false, "refreshTracks") {
            refreshTracks()
            if (!acceptingCommands || lastError != null || !refreshSurface()) return@onWorker false
            val handle = presenter ?: return@onWorker false
            captureOutputStatus(handle)
            if (!acceptingCommands || lastError != null) return@onWorker false
            // The surface can already be attached before native open accepts subtitle controls.
            if (!applySubtitleScaleAndStyle(handle)) return@onWorker false
            opened = true
            startPumps()
            true
        }
    }

    fun play() {
        onWorker(Unit, "play") {
            val handle = mediaHandle() ?: return@onWorker
            if (checkStatus(native().erika_presenter_play(handle), "play")) {
                pausedByCommand = false
                resuming = mutableState.value != ErikaState.Playing
                drainEvents()
                wakePumps()
            }
        }
    }

    fun pause() {
        onWorker(Unit, "pause") {
            val handle = mediaHandle() ?: return@onWorker
            if (checkStatus(native().erika_presenter_pause(handle), "pause")) {
                pausedByCommand = true
                resuming = false
                seekUntil = 0L
                drainEvents()
                wakePumps()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        onWorker(Unit, "seek") {
            val positionMicros = micros(positionMs)
            val handle = mediaHandle() ?: return@onWorker
            if (checkStatus(native().erika_presenter_seek(handle, positionMicros), "seek")) {
                seekUntil = SystemClock.elapsedRealtime() + PendingSeekConfirmation.TIMEOUT_MS
                drainEvents()
                wakePumps()
            }
        }
    }

    internal fun initializeControls(controls: ErikaInitialControls) = onWorker(Unit, "initializeControls") {
        measureErikaControls(SystemClock::elapsedRealtime, { probe = probe.copy(initControlsMs = it) }) {
            controls.applyTo(::applyVolume, ::applyRate, ::applyDelay, ::applyAudioTrack, ::applySubtitleTrack, ::trackChanged)
        }
    }
    internal fun playbackStarted() {
        failureRecorder.stage = ErikaStage.PLAYBACK
    }
    private fun applyRate(rate: Float) = mediaHandle()?.let {
        checkStatus(native().erika_presenter_set_playback_rate(it, rate.toDouble()), "rate")
    } == true
    private fun applyVolume(percent: Int) = mediaHandle()?.let {
        checkStatus(native().erika_presenter_set_volume(it, percent.coerceIn(0, 100) / 100.0), "volume")
    } == true
    private fun applyDelay(milliseconds: Long) = mediaHandle()?.let {
        checkStatus(native().erika_presenter_set_subtitle_delay(it, milliseconds.coerceIn(-600_000, 600_000) * 1000), "subtitle delay")
    } == true
    fun setPlaybackRate(rate: Float) = onWorker<Unit>(Unit, "rate") { applyRate(rate) }
    fun setVolume(percent: Int) = onWorker<Unit>(Unit, "volume") { applyVolume(percent) }
    fun setSubtitleScale(scale: Float) = onWorker(Unit, "subtitle scale") {
        subtitleSettings = subtitleSettings.copy(scale = scale)
        if (opened) mediaHandle()?.let(::applySubtitleScaleAndStyle)
    }
    fun setSubtitleDelay(milliseconds: Long) = onWorker<Unit>(Unit, "subtitle delay") { applyDelay(milliseconds) }
    fun setSubtitleStyle(color: Int, outline: Boolean, bottomFraction: Float, background: Boolean) = onWorker(Unit, "subtitle style") {
        subtitleSettings = subtitleSettings.copy(
            color = color, outline = outline, bottomFraction = bottomFraction, background = background,
        )
        if (opened) mediaHandle()?.let(::applySubtitleStyle)
    }

    private fun applySubtitleScaleAndStyle(handle: Pointer): Boolean {
        val scale = subtitleSettings.scale.toDouble()
        return checkStatus(native().erika_presenter_set_subtitle_scale(handle, scale), "subtitle scale") &&
            applySubtitleStyle(handle)
    }

    private fun applySubtitleStyle(handle: Pointer): Boolean {
        if (!drawable) return true
        val metrics = subtitleSettings.forSurface(surfaceHeight) ?: return true
        val style = ErikaNative.SubtitleStyle().apply {
            primary_color_rgba = metrics.primaryColorRgba
            outline_color_rgba = metrics.outlineColorRgba
            font_size = metrics.fontSize
            outline_width = metrics.outlineWidth
            scale_x_percent = 100.0
            scale_y_percent = 100.0
            border_style = metrics.borderStyle
            alignment = 2
            margin_vertical = metrics.marginVertical
            margin_left = metrics.marginHorizontal
            margin_right = metrics.marginHorizontal
            override_mask = metrics.overrideMask
        }
        return checkStatus(native().erika_presenter_set_subtitle_style(handle, style), "subtitle style")
    }

    private fun applyAudioTrack(id: Long) = mediaHandle()?.let {
        checkStatus(native().erika_presenter_select_audio_track(it, id), "audio track")
    } == true
    private fun applySubtitleTrack(id: Long) = mediaHandle()?.let {
        checkStatus(native().erika_presenter_select_subtitle_track(it, id), "subtitle track")
    } == true
    fun selectAudioTrack(id: Long) = onWorker<Unit>(Unit, "audio track") { if (applyAudioTrack(id)) trackChanged() }
    fun selectSubtitleTrack(id: Long) = onWorker<Unit>(Unit, "subtitle track") { if (applySubtitleTrack(id)) trackChanged() }
    fun addExternalSubtitle(path: String): Long? = onWorker(null, "external subtitle") {
        val handle = mediaHandle() ?: return@onWorker null
        val result = com.sun.jna.ptr.LongByReference()
        if (!checkStatus(native().erika_presenter_add_external_subtitle(handle, path, result), "external subtitle")) return@onWorker null
        trackChanged()
        result.value
    }

    private fun trackChanged() {
        selectionUntil = SystemClock.elapsedRealtime() + TRACK_CONFIRMATION_MS
        drainEvents(forceRefresh = true)
        wakePumps()
    }

    private fun refreshTracks() {
        if (!acceptingCommands || lastError != null) return
        val handle = presenter ?: return
        com.sun.jna.Memory(com.sun.jna.Native.POINTER_SIZE.toLong()).use { count ->
            if (!checkStatus(native().erika_presenter_tracks(handle, null, ErikaNative.UIntPtr(), count), "refreshTracks")) return
            val size = if (com.sun.jna.Native.POINTER_SIZE == 8) count.getLong(0) else count.getInt(0).toLong()
            if (size == 0L) { tracks = emptyList(); audioOnly = false; return }
            require(size in 1..1024) { "Invalid track count" }
            val array = ErikaNative.TrackInfo().toArray(size.toInt())
            if (!acceptingCommands || lastError != null) return
            val library = native()
            readingTracks = true
            val success = try {
                checkStatus(library.erika_presenter_tracks(handle, array[0].pointer, ErikaNative.UIntPtr(size), count), "tracks")
            } finally {
                readingTracks = false
            }
            if (!lifecycle.canCallPresenter) return
            val written = (if (com.sun.jna.Native.POINTER_SIZE == 8) count.getLong(0) else count.getInt(0).toLong()).coerceIn(0, size).toInt()
            val items = array.take(written).map { it as ErikaNative.TrackInfo }
            try {
                if (!success) return
                tracks = items.map { t ->
                    t.read()
                    val fps = if (t.kind == 0 && t.frame_rate_numerator > 0 && t.frame_rate_denominator > 0) {
                        t.frame_rate_numerator.toFloat() / t.frame_rate_denominator
                    } else null
                    Track(t.id, t.kind, t.source == 1, t.selected.toInt() != 0,
                        t.title?.getString(0, "UTF-8"), t.language?.getString(0, "UTF-8"),
                        t.codec?.getString(0, "UTF-8"), t.channels.takeIf { it > 0 }, fps)
                }
                audioOnly = tracks.any { it.kind == 1 } && tracks.none { it.kind == 0 }
            } finally {
                items.forEach { if (lifecycle.canCallPresenter) { it.read(); library.erika_track_info_free(it) } }
            }
        }
    }

    /** Never pass an invalid Surface to the platform, including after a queued attach. */
    internal fun setSurface(surface: Surface?, ticket: Long): Boolean =
        onWorker(false, if (surface == null) "detach" else "attach") {
            if (!surfaceGeneration.current(ticket)) return@onWorker false
            boundGeneration = ticket
            require(surface == null || surface.isValid) { "Surface is not valid" }
            if (surface !== this.surface) {
                detachSurface()
                this.surface = surface
            }
            if (mutableState.value is ErikaState.Error) return@onWorker false
            // Before open just retain the target. Only open creates the presenter and attaches it.
            if (surface != null && opened && !refreshSurface()) return@onWorker false
            wakePumps()
            true
        }

    internal fun setForeground(visible: Boolean) {
        handler.post {
            if (acceptingCommands && foreground != visible) {
                foreground = visible
                wakePumps()
            }
        }
    }

    /** -1 until a known duration has been reported; no synchronous native read is necessary. */
    fun durationMs(): Long = cachedDurationMs

    /** Last observed native position, in milliseconds (0 before the first position event). */
    fun positionMs(): Long = cachedPositionMs

    /** Never cancel this task: a slow native call may still own the presenter and window. */
    private fun enqueueRelease(): FutureTask<Unit> =
        synchronized(submissionLock) {
            releaseTask ?: FutureTask(Callable {
                try {
                    val clean = destroyPresenter()
                    surface = null
                    cachedDurationMs = -1L
                    cachedPositionMs = 0L
                    if (clean && lastError == null) mutableState.value = ErikaState.Idle
                    synchronized(submissionLock) {
                        lifecycle = lifecycle.destroyed()
                    }
                } finally {
                    worker.quitSafely()
                }
            }).also {
                lifecycle = lifecycle.beginRelease()
                releaseTask = it
                if (Thread.currentThread() === worker) it.run()
                else check(handler.post(it)) { "Erika worker has stopped before release" }
            }
        }

    fun release() {
        cancelOpen()
        await(enqueueRelease(), Unit, "release", cleanup = true)
        // LoadScopedIo treats a normal return as permission to start the next decoder.
        check(lifecycle.canRetire) { "Erika destruction is incomplete" }
    }

    // Check on the worker at each presenter call, including continuations of an in-flight command.
    private fun native(): ErikaNative.Api {
        check(lifecycle.canCallPresenter) { "Erika presenter is retired" }
        return api ?: ErikaRuntime.acquire(nativeDirectory).let { loaded ->
            probe = probe.copy(nativeLoadMs = loaded.nativeLoadMs, prewarmNativeHit = loaded.prewarmNativeHit)
            loaded.api.also { api = it }
        }
    }

    private fun android(): ErikaNative.AndroidApi = androidApi ?: ErikaRuntime.android().also { androidApi = it }

    private fun ensurePresenter(): Pointer? {
        presenter?.let { return it }
        val library = native()
        probe = probe.copy(createAtMs = SystemClock.elapsedRealtime())
        return library.erika_presenter_create()?.also { presenter = it } ?: run {
            nativeFailure(null, "create", "Erika presenter creation failed")
            null
        }
    }

    private fun mediaHandle(): Pointer? {
        if (mutableState.value is ErikaState.Error) return null
        if (!opened || presenter == null) {
            fail("No media is open", "mediaHandle")
            return null
        }
        return presenter
    }

    private fun refreshSurface(): Boolean {
        if (!surfaceGeneration.current(boundGeneration)) return true
        val target = surface ?: return true
        if (!target.isValid) {
            fail("Surface became invalid", "attach")
            return false
        }
        val handle = presenter ?: return false
        val platform = android()
        val nativeWindow = window ?: platform.ANativeWindow_fromSurface(JNIEnv.CURRENT, target)?.also { window = it }
        if (nativeWindow == null) {
            fail("ANativeWindow_fromSurface returned NULL", "attach")
            return false
        }
        val width = platform.ANativeWindow_getWidth(nativeWindow)
        val height = platform.ANativeWindow_getHeight(nativeWindow)
        probe = probe.copy(surfaceWxH = "${width}x$height")
        val refreshSubtitleStyle = !drawable || height != surfaceHeight
        drawable = false
        // The poll task retries a zero extent until surfaceChanged supplies a usable window.
        if (width <= 0 || height <= 0) return true
        if (!attached) {
            val rawWindow = if (com.sun.jna.Native.POINTER_SIZE == 4) {
                Pointer.nativeValue(nativeWindow) and 0xffff_ffffL
            } else {
                Pointer.nativeValue(nativeWindow)
            }
            if (!checkStatus(native().erika_presenter_attach_wgpu_surface(
                    handle, ErikaNative.ANDROID_NATIVE_WINDOW, rawWindow, 0L, width, height, contentScale,
                ), "attach")) {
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
        if (opened && refreshSubtitleStyle) return applySubtitleStyle(handle)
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
        diagnosticSlot.reset()
        // An outstanding native call can still own both resources. Quarantine them together.
        if (!lifecycle.canCallPresenter) return false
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
                presenter = null
                opened = false
                if (handle != null && lifecycle.canCallPresenter) {
                    native().erika_presenter_destroy(handle)
                    safeToReleaseWindow = true
                }
            } finally {
                // If both detach and destroy throw, retaining the reference is safer than UAF.
                if (safeToReleaseWindow) releaseWindow()
            }
        }
        return clean
    }

    private fun startPumps() {
        pumping = true
        wakePumps()
    }

    private fun wakePumps() {
        if (!canPump()) return
        handler.removeCallbacks(pollTask)
        handler.post(pollTask)
        postFrame()
    }

    private fun stopPumps() {
        pumping = false
        handler.removeCallbacks(pollTask)
        choreographer?.removeFrameCallback(frameCallback)
        framePosted = false
    }

    private fun canPump(): Boolean = acceptingCommands && lastError == null && pumping && opened && presenter != null

    private fun postFrame() {
        if (framePosted || !canPump() || !pump().render) return
        val clock = choreographer ?: Choreographer.getInstance().also { choreographer = it }
        framePosted = true
        clock.postFrameCallback(frameCallback)
    }

    // Count native edges here: both ends of a short stall can arrive in one UI poll.
    private fun recordBuffering(active: Boolean) {
        val previous = bufferStats
        if (active == (previous.startedAt != null)) return
        val now = SystemClock.elapsedRealtime()
        bufferStats = if (active) previous.copy(count = previous.count + 1, startedAt = now)
        else previous.copy(durationMs = previous.durationAt(now), startedAt = null)
    }

    private fun transition(next: ErikaState) {
        synchronized(submissionLock) {
            if (acceptingCommands && lastError == null) {
                if (probe.readyAtMs == null && (next == ErikaState.Paused || next == ErikaState.Playing)) {
                    probe = probe.copy(readyAtMs = SystemClock.elapsedRealtime())
                }
                mutableState.value = next
            }
        }
    }

    private fun drainEvents(refreshOnChange: Boolean = true, forceRefresh: Boolean = false) {
        val handle = presenter ?: return
        val output = event ?: ErikaNative.Event().also { event = it }
        drainTrackRound(MAX_EVENTS_PER_POLL, forceRefresh, { acceptingCommands && lastError == null }, poll = {
            val status = native().erika_presenter_poll_event(handle, output)
            // Terminal errors stay sticky. Never let a late event restart rendering.
            if (!checkStatus(status, "drainEvents") || !acceptingCommands || lastError != null) {
                return@drainTrackRound DrainStep.STOP
            }
            if (status == ErikaNative.NO_EVENT) return@drainTrackRound DrainStep.EMPTY
            when (output.kind) {
                ErikaNative.EVENT_VIDEO_DECODER -> if (probe.decoderAtMs == null) {
                    probe = probe.copy(decoderAtMs = SystemClock.elapsedRealtime())
                }
                ErikaNative.EVENT_DURATION -> cachedDurationMs = if (output.duration_micros < 0) -1L else output.duration_micros / 1_000
                ErikaNative.EVENT_POSITION -> {
                    cachedPositionMs = java.lang.Long.divideUnsigned(output.position_micros, 1_000L)
                    positionObserved = true
                }
                ErikaNative.EVENT_BUFFERING -> recordBuffering(output.buffering.toInt() != 0)
                ErikaNative.EVENT_TRACKS, ErikaNative.EVENT_SELECTION -> {
                    if (output.kind == ErikaNative.EVENT_SELECTION) selectionUntil = 0L
                    return@drainTrackRound DrainStep.TRACK_CHANGE
                }
                ErikaNative.EVENT_ENDED -> {
                    resuming = false
                    seekUntil = 0L
                    recordBuffering(false)
                    transition(ErikaState.Ended)
                }
                ErikaNative.EVENT_ERROR -> {
                    nativeFailure(output.status, "drainEvents.eventError", "Erika error event")
                    return
                }
                ErikaNative.EVENT_STATE -> when (output.state) {
                    ErikaNative.STATE_IDLE, ErikaNative.STATE_CLOSED -> transition(ErikaState.Idle)
                    ErikaNative.STATE_OPENING -> transition(ErikaState.Opening)
                    ErikaNative.STATE_READY, ErikaNative.STATE_PAUSED -> transition(ErikaState.Paused)
                    ErikaNative.STATE_PLAYING -> {
                        resuming = false
                        transition(ErikaState.Playing)
                    }
                    ErikaNative.STATE_STOPPED -> if (mutableState.value != ErikaState.Ended) transition(ErikaState.Idle)
                    ErikaNative.STATE_ERROR -> {
                        nativeFailure(output.status, "drainEvents.stateError", "Erika entered the error state")
                        return
                    }
                }
            }
            DrainStep.EVENT
        }) { if (refreshOnChange) refreshTracks() }
    }

    /** Optional telemetry. Never call a poisoned presenter, even when reporting its failure. */
    private fun captureOutputStatus(handle: Pointer) {
        if (!lifecycle.canCallPresenter) return
        try {
            val output = ErikaNative.OutputStatus()
            val status = native().erika_presenter_get_output_status(handle, output)
            if (status == ErikaNative.PANIC) {
                nativeFailure(status, "get_output_status", "Erika output status failed")
            } else if (status == ErikaNative.OK) {
                probe = probe.copy(activeEncoding = output.active_encoding, fallbackReason = output.fallback_reason)
            }
        } catch (_: UnsatisfiedLinkError) {
            // An absent optional symbol must not prevent playback.
        }
    }

    private fun checkStatus(status: Int, operation: String): Boolean {
        if (!lifecycle.canCallPresenter) return false
        if (!erikaStatusOk(status, operation)) {
            nativeFailure(status, operation, "Erika $operation failed (${ErikaNative.statusName(status)})")
            return false
        }
        if (!opened && operation in PROBE_OPERATIONS) probe = probe.record(operation, status)
        return true
    }

    private fun nativeFailure(status: Int?, operation: String, message: String) {
        // Only the thread-local error accessor and its matching free are allowed after Panic.
        if (status == ErikaNative.PANIC) synchronized(submissionLock) {
            lifecycle = lifecycle.afterStatus(status)
        }
        val error = runCatching { ErikaNative.takeError(checkNotNull(api)) }.getOrNull()
        fail(message, operation, status, error)
    }

    private fun fail(message: String, operation: String, status: Int? = null, error: ErikaNative.ErrorCapture? = null,
        exception: ErikaExceptionSnapshot? = null) {
        synchronized(submissionLock) {
            if (lastError != null) return
            recordBuffering(false)
            val httpStatus = error?.httpStatus ?: erikaHttpStatus(message)
            val safe = sanitizeErikaError(message)
            if (status != null) probe = probe.record(operation, status)
            if (httpStatus != null) probe = probe.copy(httpStatus = httpStatus)
            mutableState.value = ErikaState.Error(safe, status, operation,
                rawMessage = error?.message ?: safe.takeIf { status == null }, httpStatus = httpStatus, exception = exception)
            onError?.invoke()
        }
    }

    private inline fun <T> guarded(fallback: T, operation: String, action: () -> T): T = try {
        action()
    } catch (failure: Throwable) {
        val snapshot = failureRecorder.record(failure, operation, "worker.guarded")
        fail("${snapshot.exception.exceptionClass}: ${snapshot.exception.message}", operation, exception = snapshot)
        fallback
    }

    private fun <T> onWorker(fallback: T, operation: String, action: () -> T): T {
        val timing = WorkerTiming(SystemClock.elapsedRealtime())
        val task = synchronized(submissionLock) {
            if (!acceptingCommands) return fallback
            FutureTask(Callable {
                timing.startedAt = SystemClock.elapsedRealtime()
                try {
                    if (acceptingCommands) guarded(fallback, operation, action) else fallback
                } finally {
                    timing.endedAt = SystemClock.elapsedRealtime()
                }
            }).also {
                if (Thread.currentThread() === worker) it.run()
                else check(handler.post(it)) { "Erika worker has stopped" }
            }
        }
        return await(task, fallback, operation, timing = timing)
    }

    private fun <T> await(task: FutureTask<T>, fallback: T, operation: String, cleanup: Boolean = false,
                          timing: WorkerTiming? = null): T {
        val timeoutMs = erikaTimeoutMs(operation)
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
        var interrupted = false
        var expired = false
        try {
            while (true) {
                try {
                    return task.get(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
                } catch (_: InterruptedException) {
                    // An interrupt alone is never a release permit. Preserve the original deadline.
                    interrupted = true
                }
            }
        } catch (_: TimeoutException) {
            expired = true
            val timedOut = if (operation == "refreshTracks" && readingTracks) "tracks" else operation
            val message = "Erika native timeout operation=$timedOut timeoutMs=$timeoutMs"
            synchronized(submissionLock) {
                lifecycle = lifecycle.timedOut()
                fail(message, timedOut)
            }
            if (!cleanup) {
                if (operation == "open") coldOpen.interrupt()
                task.cancel(false)
                enqueueRelease()
            }
            return fallback
        } catch (failure: ExecutionException) {
            throw IllegalStateException("Erika worker failed", failure.cause)
        } finally {
            if (timing != null && (expired || operation == "attach" || operation == "detach" || operation == "open")) {
                com.lumina.tv.diag.AppLog.debug("Erika operation=$operation timeout=$expired " +
                    timing.describe(SystemClock.elapsedRealtime()))
            }
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun micros(milliseconds: Long): Long {
        require(milliseconds in 0..Long.MAX_VALUE / 1_000) { "Position is outside the supported millisecond range" }
        return milliseconds * 1_000
    }

    private companion object {
        val PROBE_OPERATIONS = setOf("attach", "open", "drainEvents", "refreshTracks", "tracks")
        const val TRACK_CONFIRMATION_MS = 1_500L
        const val MAX_EVENTS_PER_POLL = 64
        val HEADER_NAME = Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")
    }
}
