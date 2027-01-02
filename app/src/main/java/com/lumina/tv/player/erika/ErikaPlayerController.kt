package com.lumina.tv.player.erika

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.lumina.tv.data.MediaSource
import com.lumina.tv.player.ExternalSubtitleDownload
import com.lumina.tv.player.LoadIdentity
import com.lumina.tv.player.LoadScopedIo
import com.lumina.tv.player.PlaybackAudioFocusController
import com.lumina.tv.player.PlaybackRetirementFence
import com.lumina.tv.player.PlayerLifecycle
import com.lumina.tv.player.TrackMappingContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/** One physical load. Commands and retirement share a serial queue; UI reads only snapshots. */
internal class ErikaPlayerController(
    private val context: Context,
    val generation: Int,
    private val desiredPlaying: () -> Boolean,
    private val onVideoFrameRate: (Surface, Float) -> Unit,
    private val onOpened: (ErikaPlayerController) -> Unit,
    private val onState: (ErikaPlayerController, State) -> Unit,
    private val failures: ErikaFailureRecorder = ErikaFailureRecorder(SystemClock::elapsedRealtime),
) {
    data class State(
        val ready: Boolean = false,
        val playing: Boolean = false,
        val buffering: Boolean = true,
        val ended: Boolean = false,
        val positionMs: Long = 0,
        val positionObserved: Boolean = false,
        val durationMs: Long = -1,
        val error: ErikaState.Error? = null,
        val probe: ErikaOpenProbe = ErikaOpenProbe(),
        val renderedFrames: Long = 0,
        val backpressureDrops: Long? = null,
        val bufferStats: ErikaEngine.BufferStats = ErikaEngine.BufferStats(),
        val firstFrameAt: Long? = null,
        val tracks: List<ErikaEngine.Track> = emptyList(),
        val subtitleNotice: String? = null,
    ) {
        inline fun publishIfChanged(previous: State, force: Boolean, deliver: (State) -> Unit) {
            if (force || this != previous) deliver(this)
        }
    }
    private val engine = ErikaEngine(context).also { it.failureRecorder = failures }
    private val handler = Handler(Looper.getMainLooper())
    private val closed = AtomicBoolean()
    private val io = LoadScopedIo(generation, { !closed.get() }, { handler.post(it) })
    private val downloads = LoadScopedIo(generation, { !closed.get() }, { handler.post(it) })
    private val lifecycle = (context as? LifecycleOwner)?.lifecycle
    val firstFrame = ErikaFirstFrameSignal(SystemClock::elapsedRealtime)
    private val visibilityObserver = LifecycleEventObserver { _, _ ->
        engine.setForeground(foreground)
        updateFirstFrameClock()
    }
    val foreground get() = lifecycle?.currentState?.isAtLeast(Lifecycle.State.STARTED) != false
    private var opened = false
    val opening get() = !opened && state.error == null
    private var source: MediaSource? = null
    private var mappingContext = TrackMappingContext()
    private var audioMapping = com.lumina.tv.player.TrackMapping<Long>(emptyList())
    private var subtitleMapping = com.lumina.tv.player.TrackMapping<Long>(emptyList())
    private var externalIds = emptyMap<Long, Int>()
    private val downloadingFiles = ConcurrentHashMap.newKeySet<File>()
    private val subtitleFiles = mutableSetOf<File>()
    private var subtitleNotice: String? = null
    private var requestedAudio: Int? = null
    private var requestedSubtitle: Int? = null
    private var subtitlesOff = false
    private var volume = 100
    private var speed = 1f
    private var offset = 0L
    private var externalSubtitles = emptyList<Pair<Int, String>>()
    private var http: okhttp3.OkHttpClient? = null
    private val audioFocus = PlaybackAudioFocusController(context, ::updateFirstFrameClock)
    val hasAudioFocus get() = audioFocus.ownsFocus
    private fun updateFirstFrameClock() {
        if (opened && !closed.get()) firstFrame.update(desiredPlaying(), foreground, hasAudioFocus)
    }
    private var ducked = false
    private val focusTarget = PlaybackAudioFocusController.PlaybackTarget(
        isCurrent = { !closed.get() && opened }, isPlaying = { state.playing }, userWantsPlayback = desiredPlaying,
        pause = { command(true, engine::pause) }, resume = { command(true, engine::play) },
        duck = { ducked = it; command { engine.setVolume(if (it) volume / 5 else volume) }; true },
    )

    fun configure(source: MediaSource, originalFile: Boolean, singleOutput: Boolean,
        audioIndex: Int?, subtitleIndex: Int?, subtitleOff: Boolean, external: List<Pair<Int, String>>,
        http: okhttp3.OkHttpClient) {
        this.source = source
        mappingContext = TrackMappingContext(originalFile = originalFile,
            negotiatedIndex = audioIndex, singleOutput = singleOutput)
        requestedAudio = audioIndex
        requestedSubtitle = subtitleIndex
        subtitlesOff = subtitleOff
        externalSubtitles = external
        this.http = http
    }

    data class MenuTracks(val audioIndex: Int?, val subtitleIndex: Int?, val subtitleDisabled: Boolean,
        val uncertainAudio: List<Pair<Int, String>>, val playerAudioId: Int?)
    fun menuTracks(): MenuTracks = MenuTracks(currentAudioEmbyIndex(), currentSubtitleEmbyIndex(),
        state.tracks.none { it.kind == 2 && it.selected },
        state.tracks.filter { it.kind == 1 && audioMapping.embyFor(it.id) == null && it.id in 0..Int.MAX_VALUE.toLong() }
            .map { it.id.toInt() to (it.title ?: it.language ?: it.id.toString()) },
        state.tracks.firstOrNull { it.kind == 1 && it.selected }?.id?.toInt())
    fun currentAudioEmbyIndex(): Int? = state.tracks.firstOrNull { it.kind == 1 && it.selected }?.let { audioMapping.embyFor(it.id) }
    fun currentSubtitleEmbyIndex(): Int? = state.tracks.firstOrNull { it.kind == 2 && it.selected }?.let { subtitleMapping.embyFor(it.id) }
    fun hasAudioMapping(index: Int): Boolean = audioMapping.playerFor(index) != null
    private data class MappingInputs(
        val tracks: List<ErikaEngine.Track>, val source: MediaSource?, val context: TrackMappingContext,
        val subtitleIndex: Int?, val externalIds: Map<Long, Int>,
    )
    private var lastMapping: MappingInputs? = null

    private fun updateMappings(tracks: List<ErikaEngine.Track>) {
        val inputs = MappingInputs(tracks, source, mappingContext, requestedSubtitle, externalIds)
        if (inputs == lastMapping) return
        fun players(kind: Int) = tracks.filter { it.kind == kind }.map {
            com.lumina.tv.player.PlayerTrack(it.id, language = it.language, codec = it.codec, title = it.title,
                channels = it.channels, external = it.external, externalSourceIndex = externalIds[it.id])
        }
        audioMapping = com.lumina.tv.player.buildTrackMapping(source?.audioStreams.orEmpty(), players(1), mappingContext)
        subtitleMapping = com.lumina.tv.player.buildTrackMapping(source?.subtitleStreams.orEmpty(), players(2),
            mappingContext.copy(negotiatedIndex = requestedSubtitle))
        lastMapping = inputs
    }
    private fun initializeControls() {
        val controls = ErikaInitialControls(if (ducked) volume / 5 else volume, speed, offset,
            requestedAudio?.let { audioMapping.playerFor(it) },
            if (subtitlesOff) -1L else requestedSubtitle?.let { subtitleMapping.playerFor(it) })
        io.submit({ engine.initializeControls(controls) }) { result ->
            if (result.isFailure) {
                publishFailure("initializeControls", "Erika 操作失败", result.exceptionOrNull())
                return@submit
            }
            publish(force = true)
            if (closed.get() || state.error != null) return@submit
            engine.playbackStarted()
            onOpened(this)
            if (desiredPlaying()) play() else pause()
            downloadSubtitles()
        }
    }

    private val demand = com.lumina.tv.player.SubtitleDemand()
    private val attachingSubtitles = mutableSetOf<Int>()

    private fun downloadSubtitles() {
        val client = http ?: return
        if (!opened || closed.get()) return
        val wanted = requestedSubtitle?.takeUnless {
            subtitlesOff || it in attachingSubtitles || it in externalIds.values
        }
        val request = demand.select(wanted, externalSubtitles) ?: return
        val index = request.index
        downloads.submit({
            if (!demand.current(request)) return@submit null
            val file = File.createTempFile("erika-sub-", ".vtt", context.cacheDir)
            downloadingFiles += file
            try {
                ExternalSubtitleDownload(client).fetch(request.url, emptyMap(), file, downloads) {
                    demand.register(request, it)
                }
            } catch (failure: Throwable) {
                if (file.delete() || !file.exists()) downloadingFiles.remove(file)
                throw failure
            }
        }) { download ->
            val file = download.getOrNull()
            if (!demand.finish(request)) {
                if (file != null) downloads.submit({ if (file.delete()) downloadingFiles.remove(file) }) {}
                return@submit
            }
            if (file == null) {
                subtitleFailed()
                return@submit
            }
            // This main-thread handoff transfers cleanup to the queue that owns the presenter.
            downloadingFiles.remove(file)
            subtitleFiles += file
            attachingSubtitles += index
            io.submit({ engine.addExternalSubtitle(file.absolutePath) }) { result ->
                attachingSubtitles -= index
                val id = result.getOrNull()
                if (id == null) {
                    if (requestedSubtitle == index && !subtitlesOff) subtitleFailed()
                } else {
                    externalIds = externalIds + (id to index)
                    publish(force = true)
                    if (requestedSubtitle == index && !subtitlesOff) setSubtitleTrack(index)
                    else if (subtitlesOff) disableSubtitle()
                }
            }
        }
    }

    private fun subtitleFailed() {
        subtitleNotice = "外挂字幕加载失败，可在字幕菜单换轨或关闭字幕"
        publish()
    }

    private var attachedSurface: Surface? = null
    private var attachedWidth = 0
    private var attachedHeight = 0
    private var matchedFps: Float? = null
    var openStartedAt = 0L
        private set
    var state = State()
        private set
    private val poll = object : Runnable {
        override fun run() {
            if (closed.get()) return
            publish()
            if (!closed.get()) handler.postDelayed(this, 250L)
        }
    }
    init {
        engine.onFirstFrame = {
            handler.post {
                // A poll or an open completion already on main may have won the race.
                if (!closed.get() && state.firstFrameAt == null) publish(force = true)
            }
        }
        engine.onError = {
            handler.post {
                if (!closed.get() && state.error == null) publish(force = true)
            }
        }
        PlayerLifecycle.registry.created(this, "erika", "playback:$generation")
        lifecycle?.addObserver(visibilityObserver)
        engine.setForeground(foreground)
    }

    fun open(url: String, headers: Map<String, String>, startPositionMs: Long) {
        val lowReadAhead = com.lumina.tv.AppRuntime.prefs?.erikaLowReadAhead ?: false
        openStartedAt = SystemClock.elapsedRealtime()
        handler.post(poll)
        io.submit({ engine.open(url, headers, startPositionMs, lowReadAhead) }) { result ->
            val outcome = erikaOpenOutcome(result.getOrDefault(false), engine.openCancelled)
            if (outcome == ErikaOpenOutcome.CANCELLED) return@submit
            opened = outcome == ErikaOpenOutcome.OPENED
            if (!opened) {
                publishFailure("open", "Erika 打开失败", result.exceptionOrNull())
            } else {
                publish(force = true)
                if (closed.get()) return@submit
                initializeControls()
            }
        }
    }
    private fun publishFailure(operation: String, message: String, failure: Throwable? = null) {
        if (closed.get() || engine.openCancelled) return
        val error = engine.lastError ?: if (failure != null) {
            val snapshot = failures.record(failure, operation, "controller.io")
            ErikaState.Error("Erika $operation failed", operation = operation,
                rawMessage = "${snapshot.exception.exceptionClass}: ${snapshot.exception.message}", exception = snapshot)
        } else ErikaNative.captureError(message).let {
            ErikaState.Error("Erika $operation failed", operation = operation, rawMessage = it.message, httpStatus = it.httpStatus)
        }
        state = state.copy(buffering = false, renderedFrames = engine.renderedVideoFrames,
            error = error, probe = engine.probe, bufferStats = engine.bufferStats)
        onState(this, state)
    }

    fun publish(force: Boolean = false) {
        if (closed.get() || engine.openCancelled) return
        val native = engine.state.value
        val tracks = engine.tracks
        val video = engine.diagnostics.value
        val buffers = engine.bufferStats
        val next = State(
            ready = native == ErikaState.Playing || native == ErikaState.Paused || native == ErikaState.Ended,
            playing = native == ErikaState.Playing,
            buffering = buffers.startedAt != null || native == ErikaState.Opening || (!opened && native == ErikaState.Idle),
            ended = native == ErikaState.Ended,
            positionMs = engine.positionMs(), positionObserved = opened && engine.positionObserved,
            durationMs = engine.durationMs(),
            error = native as? ErikaState.Error, probe = engine.probe,
            renderedFrames = video.frames ?: 0L, backpressureDrops = video.backpressureDrops,
            firstFrameAt = video.firstFrameAt, bufferStats = buffers, tracks = tracks, subtitleNotice = subtitleNotice,
        )
        next.publishIfChanged(state, force) {
            updateMappings(it.tracks)
            state = it
            onState(this, it)
        }
        // A replacement Surface still needs frame-rate matching with an unchanged snapshot.
        if (closed.get() || state.renderedFrames == 0L || state.ended || state.error != null) return
        val surface = attachedSurface?.takeIf { it.isValid } ?: return
        val track = tracks.firstOrNull { it.kind == 0 && it.selected } ?: tracks.singleOrNull { it.kind == 0 }
        val fps = track?.videoFps ?: return
        if (matchedFps != fps) {
            onVideoFrameRate(surface, fps)
            matchedFps = fps
        }
    }
    private fun command(force: Boolean = false, action: () -> Unit) {
        if (opened) submitCommand(force, action)
    }
    private fun submitCommand(force: Boolean = false, action: () -> Unit) {
        if (closed.get()) return
        io.submit(action) { result ->
            if (result.isFailure) {
                publishFailure("command", "Erika 操作失败", result.exceptionOrNull())
            } else if (opened) publish(force)
        }
    }
    fun play() {
        if (opened && !closed.get()) {
            audioFocus.play(focusTarget)
            updateFirstFrameClock()
        }
    }
    fun pause() { audioFocus.pauseByUser(); updateFirstFrameClock(); command(true, engine::pause) }
    fun setVolumePercent(value: Int) { volume = value.coerceIn(0, 100); command { engine.setVolume(if (ducked) volume / 5 else volume) } }
    fun setSpeed(value: Float) { speed = value; command { engine.setPlaybackRate(value) } }
    fun setSubtitleOffset(value: Long) { offset = value; command { engine.setSubtitleDelay(value) } }
    // Queue these on the same serial executor as open. The engine retains both until it can draw.
    fun setSubtitleScale(value: Float) = submitCommand { engine.setSubtitleScale(value) }
    fun setSubtitleStyle(color: Int, outline: Boolean, position: Float, background: Boolean) =
        submitCommand { engine.setSubtitleStyle(color, outline, position, background) }
    fun setAudioTrack(index: Int) { requestedAudio = index; audioMapping.playerFor(index)?.let { id -> command(force = true) { engine.selectAudioTrack(id) } } }
    fun selectPlayerAudioTrack(id: Int) { requestedAudio = null; command(force = true) { engine.selectAudioTrack(id.toLong()) } }
    fun setSubtitleTrack(index: Int) {
        requestedSubtitle = index; subtitlesOff = false
        subtitleNotice = null
        downloadSubtitles()
        subtitleMapping.playerFor(index)?.let { id -> command(force = true) { engine.selectSubtitleTrack(id) } }
    }
    fun disableSubtitle() {
        subtitlesOff = true
        subtitleNotice = null
        demand.select(null, externalSubtitles)
        command(force = true) { engine.selectSubtitleTrack(-1) }
    }
    fun enableSubtitleAuto() { subtitlesOff = false; requestedSubtitle?.let(::setSubtitleTrack) }
    fun diagnosticLoadIdentity() = LoadIdentity(generation, generation.toLong(), false)

    fun seekTo(positionMs: Long) = command(force = true) { engine.seekTo(positionMs) }
    fun durationMs(): Long = engine.durationMs()
    fun observedPositionMs(): Long? = engine.positionMs().takeIf { opened && engine.positionObserved }
    fun attachSurface(surface: Surface, width: Int = 0, height: Int = 0): Boolean {
        if (closed.get() || !engine.acceptingCommands) return false
        val action = surfaceAction(surface.isValid, attachedSurface === surface)
        val sizeChanged = width > 0 && height > 0 && (width != attachedWidth || height != attachedHeight)
        if (action == SurfaceAction.REUSE && !sizeChanged) return true
        // A same-window resize must not queue an 800ms control behind a synchronous HTTP open.
        // The worker re-reads the actual native extent just before starting the pumps.
        if (action == SurfaceAction.REUSE && openStartedAt != 0L && opening) {
            attachedWidth = width
            attachedHeight = height
            return true
        }
        if (action != SurfaceAction.REUSE) matchedFps = null
        if (action == SurfaceAction.INVALID) {
            detachSurface()
            publishFailure("attach", "Erika surface unavailable")
            return false
        }
        val ticket = engine.surfaceGeneration.advance()
        attachedSurface = surface
        attachedWidth = width
        attachedHeight = height
        // This serial queue also submits open. A stale resize cannot reattach after detach.
        return io.submit({
            engine.surfaceGeneration.current(ticket) && engine.setSurface(surface, ticket)
        }) { result ->
            if (engine.surfaceGeneration.current(ticket) && !result.getOrDefault(false)) {
                detachSurface()
                publishFailure("attach", "Erika surface unavailable")
            }
        }
    }
    fun detachSurface() {
        if (attachedSurface == null) return
        val ticket = engine.surfaceGeneration.advance()
        attachedSurface = null
        attachedWidth = 0
        attachedHeight = 0
        matchedFps = null
        // Interrupt only an active network ticket. Permanent cancellation belongs to retirement.
        if (opening) engine.interruptOpen()
        if (engine.acceptingCommands) engine.setSurface(null, ticket)
    }
    fun cancelOpen() {
        if (!opened) engine.cancelOpen()
    }
    fun release(reason: String) {
        if (!closed.compareAndSet(false, true)) return
        cancelOpen()
        engine.onFirstFrame = null
        engine.onError = null
        firstFrame.complete()
        handler.removeCallbacks(poll)
        lifecycle?.removeObserver(visibilityObserver)
        audioFocus.release()
        downloads.retire {
            downloadingFiles.forEach { it.delete() }
            downloadingFiles.clear()
        }
        detachSurface()
        val retirement = io.retire {
            engine.release()
            subtitleFiles.forEach { it.delete() }
            subtitleFiles.clear()
            PlayerLifecycle.registry.released(this, reason)
        }
        PlaybackRetirementFence.track(retirement)
    }
}
