package com.lumina.tv.player.erika

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import com.lumina.tv.player.LoadIdentity
import com.lumina.tv.player.LoadScopedIo
import com.lumina.tv.player.PlaybackAudioFocusController
import com.lumina.tv.player.PlaybackRetirementFence
import com.lumina.tv.player.PlayerLifecycle
import java.util.concurrent.atomic.AtomicBoolean

/** One physical load. Commands and retirement share a serial queue; UI reads only snapshots. */
internal class ErikaPlayerController(
    private val context: Context,
    val generation: Int,
    private val desiredPlaying: () -> Boolean,
    private val onVideoFrameRate: (Surface, Float) -> Unit,
    private val onOpened: (ErikaPlayerController) -> Unit,
    private val onState: (ErikaPlayerController, State) -> Unit,
) {
    data class State(
        val ready: Boolean = false,
        val playing: Boolean = false,
        val buffering: Boolean = true,
        val ended: Boolean = false,
        val positionMs: Long = 0,
        val durationMs: Long = -1,
        val error: String? = null,
        val renderedFrames: Long = 0,
        val backpressureDrops: Long? = null,
        val bufferStats: ErikaEngine.BufferStats = ErikaEngine.BufferStats(),
        val firstFrameAt: Long? = null,
        val tracks: List<ErikaEngine.Track> = emptyList(),
        val subtitleNotice: String? = null,
    )
    private val engine = ErikaEngine(context)
    private val handler = Handler(Looper.getMainLooper())
    private val closed = AtomicBoolean()
    private val io = LoadScopedIo(generation, { !closed.get() }, { handler.post(it) })
    private var opened = false
    private var source: com.lumina.tv.data.MediaSource? = null
    private var mappingContext = com.lumina.tv.player.TrackMappingContext()
    private var audioMapping = com.lumina.tv.player.TrackMapping<Long>(emptyList())
    private var subtitleMapping = com.lumina.tv.player.TrackMapping<Long>(emptyList())
    private val externalIds = mutableMapOf<Long, Int>()
    private val subtitleFiles = java.util.concurrent.ConcurrentHashMap.newKeySet<java.io.File>()
    private var subtitleNotice: String? = null
    private var requestedAudio: Int? = null
    private var requestedSubtitle: Int? = null
    private var subtitlesOff = false
    private var volume = 100
    private var speed = 1f
    private var scale = 1f
    private var offset = 0L
    private var subtitleStyle = SubtitleStyle()
    private var externalSubtitles = emptyList<Pair<Int, String>>()
    private var http: okhttp3.OkHttpClient? = null
    private val audioFocus = PlaybackAudioFocusController(context)
    private var ducked = false
    private val focusTarget = PlaybackAudioFocusController.PlaybackTarget(
        isCurrent = { !closed.get() && opened }, isPlaying = { state.playing }, userWantsPlayback = desiredPlaying,
        pause = { command(engine::pause) }, resume = { command(engine::play) },
        duck = { ducked = it; command { engine.setVolume(if (it) volume / 5 else volume) }; true },
    )
    private data class SubtitleStyle(val color: Int = android.graphics.Color.WHITE, val outline: Boolean = true,
        val position: Float = 0.08f, val background: Boolean = false)

    fun configure(source: com.lumina.tv.data.MediaSource, originalFile: Boolean, singleOutput: Boolean,
        audioIndex: Int?, subtitleIndex: Int?, subtitleOff: Boolean, external: List<Pair<Int, String>>,
        http: okhttp3.OkHttpClient) {
        this.source = source
        mappingContext = com.lumina.tv.player.TrackMappingContext(originalFile = originalFile,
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
    private fun updateMappings(tracks: List<ErikaEngine.Track>) {
        fun players(kind: Int) = tracks.filter { it.kind == kind }.map {
            com.lumina.tv.player.PlayerTrack(it.id, language = it.language, codec = it.codec, title = it.title,
                channels = it.channels, external = it.external, externalSourceIndex = externalIds[it.id])
        }
        audioMapping = com.lumina.tv.player.buildTrackMapping(source?.audioStreams.orEmpty(), players(1), mappingContext)
        subtitleMapping = com.lumina.tv.player.buildTrackMapping(source?.subtitleStreams.orEmpty(), players(2),
            mappingContext.copy(negotiatedIndex = requestedSubtitle))
    }
    private fun initializeControls() {
        setVolumePercent(volume)
        setSpeed(speed)
        setSubtitleScale(scale)
        setSubtitleOffset(offset)
        subtitleStyle.let { setSubtitleStyle(it.color, it.outline, it.position, it.background) }
        requestedAudio?.let(::setAudioTrack)
        if (subtitlesOff) disableSubtitle() else requestedSubtitle?.let(::setSubtitleTrack)
        val client = http ?: return
        externalSubtitles.forEach { (index, url) ->
            io.submit({
                val file = java.io.File.createTempFile("erika-sub-", ".vtt", context.cacheDir)
                subtitleFiles += file
                com.lumina.tv.player.ExternalSubtitleDownload(client).fetch(url, emptyMap(), file, io)
                engine.addExternalSubtitle(file.absolutePath)
            }) { result ->
                result.getOrNull()?.let { externalIds[it] = index }
                if (result.isFailure) subtitleNotice = "外挂字幕加载失败，可在字幕菜单换轨或关闭字幕"
                publish()
                if (requestedSubtitle == index && !subtitlesOff) setSubtitleTrack(index)
                else if (subtitlesOff) disableSubtitle()
            }
        }
    }
    private var attachedSurface: Surface? = null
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
    init { PlayerLifecycle.registry.created(this, "erika", "playback:$generation") }

    fun open(url: String, headers: Map<String, String>, startPositionMs: Long) {
        openStartedAt = SystemClock.elapsedRealtime()
        handler.post(poll)
        io.submit({ engine.open(url, headers, startPositionMs) }) { result ->
            opened = result.getOrDefault(false)
            if (!opened) {
                state = state.copy(buffering = false, error = engine.lastError ?: result.exceptionOrNull()?.message ?: "Erika 打开失败")
                onState(this, state)
            } else {
                publish()
                if (closed.get()) return@submit
                initializeControls()
                onOpened(this)
                if (desiredPlaying()) play() else pause()
                publish()
            }
        }
    }
    fun publish() {
        if (closed.get()) return
        val native = engine.state.value
        val tracks = engine.tracks
        val video = engine.diagnostics.value
        val buffers = engine.bufferStats
        updateMappings(tracks)
        state = State(
            ready = native == ErikaState.Playing || native == ErikaState.Paused || native == ErikaState.Ended,
            playing = native == ErikaState.Playing,
            buffering = buffers.startedAt != null || native == ErikaState.Opening || (!opened && native == ErikaState.Idle),
            ended = native == ErikaState.Ended,
            positionMs = engine.positionMs(), durationMs = engine.durationMs(),
            error = (native as? ErikaState.Error)?.message,
            renderedFrames = video.frames ?: 0L, backpressureDrops = video.backpressureDrops,
            firstFrameAt = video.firstFrameAt, bufferStats = buffers, tracks = tracks, subtitleNotice = subtitleNotice,
        )
        onState(this, state)
        if (closed.get() || state.renderedFrames == 0L || state.ended || state.error != null) return
        val surface = attachedSurface?.takeIf { it.isValid } ?: return
        val track = tracks.firstOrNull { it.kind == 0 && it.selected } ?: tracks.singleOrNull { it.kind == 0 }
        val fps = track?.videoFps ?: return
        if (matchedFps != fps) {
            onVideoFrameRate(surface, fps)
            matchedFps = fps
        }
    }
    private fun command(action: () -> Unit) {
        if (!opened || closed.get()) return
        io.submit(action) { result ->
            if (result.isFailure) {
                state = state.copy(error = result.exceptionOrNull()?.message ?: "Erika 操作失败")
                onState(this, state)
            } else publish()
        }
    }
    fun play() { if (opened && !closed.get()) audioFocus.play(focusTarget) }
    fun pause() { audioFocus.pauseByUser(); command(engine::pause) }
    fun setVolumePercent(value: Int) { volume = value.coerceIn(0, 100); command { engine.setVolume(if (ducked) volume / 5 else volume) } }
    fun setSpeed(value: Float) { speed = value; command { engine.setPlaybackRate(value) } }
    fun setSubtitleScale(value: Float) { scale = value; command { engine.setSubtitleScale(value) } }
    fun setSubtitleOffset(value: Long) { offset = value; command { engine.setSubtitleDelay(value) } }
    fun setSubtitleStyle(color: Int, outline: Boolean, position: Float, background: Boolean) {
        subtitleStyle = SubtitleStyle(color, outline, position, background)
        command { engine.setSubtitleStyle(color, outline, position, background) }
    }
    fun setAudioTrack(index: Int) { requestedAudio = index; audioMapping.playerFor(index)?.let { id -> command { engine.selectAudioTrack(id) } } }
    fun selectPlayerAudioTrack(id: Int) { requestedAudio = null; command { engine.selectAudioTrack(id.toLong()) } }
    fun setSubtitleTrack(index: Int) {
        requestedSubtitle = index; subtitlesOff = false
        subtitleMapping.playerFor(index)?.let { id -> command { engine.selectSubtitleTrack(id) } }
    }
    fun disableSubtitle() { subtitlesOff = true; command { engine.selectSubtitleTrack(-1) } }
    fun enableSubtitleAuto() { subtitlesOff = false; requestedSubtitle?.let(::setSubtitleTrack) }
    fun diagnosticLoadIdentity() = LoadIdentity(generation, generation.toLong(), false)

    fun seekTo(positionMs: Long) = command { engine.seekTo(positionMs) }
    fun durationMs(): Long = engine.durationMs()
    fun observedPositionMs(): Long? = engine.positionMs().takeIf { opened && engine.positionObserved }
    fun attachSurface(surface: Surface, width: Int = 0, height: Int = 0): Boolean {
        if (closed.get() || !engine.acceptingCommands) return false
        val action = surfaceAction(surface.isValid, attachedSurface === surface)
        if (action == SurfaceAction.REUSE) return true
        matchedFps = null
        if (action == SurfaceAction.ATTACH && engine.setSurface(surface)) {
            attachedSurface = surface
            return true
        }
        detachSurface()
        state = state.copy(buffering = false, renderedFrames = engine.renderedVideoFrames,
            error = engine.lastError ?: "Erika surface unavailable")
        onState(this, state)
        return false
    }
    fun detachSurface() {
        if (attachedSurface == null) return
        attachedSurface = null
        matchedFps = null
        if (engine.acceptingCommands) engine.setSurface(null)
    }
    fun release(reason: String) {
        if (!closed.compareAndSet(false, true)) return
        handler.removeCallbacks(poll)
        audioFocus.release()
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
