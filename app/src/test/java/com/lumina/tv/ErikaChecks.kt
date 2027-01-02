package com.lumina.tv

import com.lumina.tv.ui.screens.player.appliedResizeMode
import com.lumina.tv.player.PlaybackDelivery
import com.lumina.tv.player.PlaybackFailureReason
import com.lumina.tv.player.PlaybackPath
import com.lumina.tv.player.PlaybackPathFailure
import com.lumina.tv.player.PlaybackPathFailures
import com.lumina.tv.player.erika.DiagnosticSlot
import com.lumina.tv.player.erika.parseDiagnostics
import com.lumina.tv.player.erika.DrainStep
import com.lumina.tv.player.erika.drainTrackRound
import com.lumina.tv.player.erika.DIAGNOSTICS_INTERVAL_MS
import com.lumina.tv.player.erika.ERIKA_FIRST_FRAME_TIMEOUT_MS
import com.lumina.tv.player.erika.ErikaFailure
import com.lumina.tv.player.erika.ErikaFailureKind
import com.lumina.tv.player.erika.ErikaFallback
import com.lumina.tv.player.erika.ErikaFallbackMemory
import com.lumina.tv.player.erika.ErikaFirstFrameClock
import com.lumina.tv.player.erika.ErikaEngine
import com.lumina.tv.player.erika.ErikaFirstFrameSignal
import com.lumina.tv.player.erika.startsVideo
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import com.lumina.tv.player.erika.ErikaLifecycle
import com.lumina.tv.player.erika.ErikaPump
import com.lumina.tv.player.erika.ErikaStage
import com.lumina.tv.player.erika.ErikaState
import com.lumina.tv.player.erika.ErikaStartup
import com.lumina.tv.player.erika.ErikaOpenProbe
import com.lumina.tv.player.erika.ErikaRuntimeCache
import com.lumina.tv.player.erika.ErikaInitialControls
import com.lumina.tv.player.erika.ErikaPlayerController
import com.lumina.tv.player.erika.ErikaOpenCancellation
import com.lumina.tv.player.erika.ErikaOpenOutcome
import com.lumina.tv.player.erika.erikaOpenOutcome
import com.lumina.tv.player.erika.readErikaStutter
import com.lumina.tv.player.erika.ErikaSubtitleSettings
import com.lumina.tv.player.erika.STATS_INTERVAL_MS
import com.lumina.tv.player.erika.SurfaceAction
import com.lumina.tv.player.erika.classifyErikaFailure
import com.lumina.tv.player.erika.erikaPump
import com.lumina.tv.player.erika.surfaceAction
import com.lumina.tv.player.erika.ErikaNative
import com.lumina.tv.player.erika.erikaReadAheadBytes
import com.lumina.tv.data.B2MemoryPrefs
import com.lumina.tv.data.Prefs
import com.lumina.tv.player.erika.erikaStatusOk
import com.lumina.tv.player.erika.erikaSubtitleFontSize
import com.lumina.tv.player.erika.erikaTimeoutMs
import com.lumina.tv.player.erika.sanitizeErikaError
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import org.json.JSONObject

internal object ErikaChecks {
    fun run() {
        for (mode in listOf(0, 3, 4)) {
            check(appliedResizeMode("erika", true, mode) == null)
            check(appliedResizeMode("media3", false, mode) == null)
            check(appliedResizeMode("media3", true, mode) == mode)
        }
        readAhead()
        runtimePrewarm()
        initialControls()
        stateDelivery()
        coldOpenCancellation()
        startup()
        ErikaStartupFailureChecks.run()
        lifecycle()
        pumps()
        failures()
        httpFailures()
        subtitleSizing()
        nativeBoundary()
        firstFrameClock()
        firstFrameDelivery()
        fallbackMemory()
    }

    private fun readAhead() {
        val memory = B2MemoryPrefs(mapOf("secrets_migrated_v1" to true))
        val prefs = Prefs(memory.sp)
        check(!prefs.erikaLowReadAhead && prefs.playerEngine == "auto")
        for ((low, bytes) in listOf(true to 524_288L, false to 0L)) {
            prefs.erikaLowReadAhead = low
            check(Prefs(memory.sp).erikaLowReadAhead == low && erikaReadAheadBytes(low) == bytes)
            val startup = ErikaStartup(100)
            startup.observe(ErikaOpenProbe(readAheadBytes = bytes), 100, null)
            check(startup.json.getLong("readAheadBytes") == bytes)
        }
        memory.values["erika_low_read_ahead"] = "bad"
        check(!prefs.erikaLowReadAhead)
        // The Android AAR has no desktop dispatch library. Also exercise native memory
        // when the host provides a desktop JNA jar.
        if (javaClass.getResource("/com/sun/jna/${com.sun.jna.Platform.RESOURCE_PREFIX}/" +
                System.mapLibraryName("jnidispatch")) != null) openRequestLayout()
    }

    @JvmStatic fun openRequestLayout() {
        ErikaNative.TrackInfo().checkLayout()
        ErikaNative.SubtitleStyle().checkLayout()
        ErikaNative.PresenterStats().checkLayout()
        for (low in listOf(false, true)) {
            ErikaNative.OpenRequest(emptyMap(), 123_000L, low).use { request ->
                val options = request.options
                options.checkLayout()
                val expected = if (low) 524_288L else 0L
                check(options.http_read_ahead_bytes == expected)
                val prefix = 2L * com.sun.jna.Native.POINTER_SIZE
                check(options.pointer.getLong(prefix) == expected)
                check(options.pointer.getLong(prefix + 8) == 0L)
                check(options.pointer.getLong(prefix + 16) == 123_000L)
                check(options.pointer.getLong(prefix + 24) == 0L)
            }
        }
        println("Erika OpenRequest PASS layout, read-ahead, back buffer, start position and reserved")
    }

    private fun runtimePrewarm() {
        var attempts = 0
        var now = 10L
        val main = Thread.currentThread()
        val runtime = ErikaRuntimeCache({ Thread.currentThread() === main }, { now }) {
            attempts++
            now += 7
            "api"
        }
        check(!runtime.prewarm("auto", "") && runCatching { runtime.acquire("") }.isFailure && attempts == 0)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            check(!pool.submit<Boolean> { runtime.prewarm("media3", "") }.get() && attempts == 0)
            val start = java.util.concurrent.CountDownLatch(1)
            val tasks = List(8) { pool.submit<Boolean> { start.await(); runtime.prewarm("auto", "") } }
            start.countDown()
            check(tasks.count { it.get() } == 1 && attempts == 1)
            val warm = pool.submit<ErikaRuntimeCache.Loaded<String>> { runtime.acquire("") }.get()
            check(warm.api == "api" && warm.prewarmNativeHit && warm.nativeLoadMs == 7L && attempts == 1)
            val startup = ErikaStartup(0)
            startup.observe(ErikaOpenProbe(nativeLoadMs = warm.nativeLoadMs, prewarmNativeHit = warm.prewarmNativeHit), 0, null)
            check(startup.json.getLong("nativeLoadMs") == 7L && startup.json.getBoolean("prewarmNativeHit"))
        } finally {
            pool.shutdownNow()
        }
        var loads = 0
        val retry = ErikaRuntimeCache({ false }, { now }) {
            if (++loads == 1) throw UnsatisfiedLinkError()
            "retry"
        }
        check(!retry.prewarm("erika", "") && !retry.prewarm("erika", "") && loads == 1)
        check(!retry.acquire("").prewarmNativeHit && retry.acquire("").api == "retry" && loads == 2)
        val cold = ErikaRuntimeCache({ false }, { now }) { ++loads }
        check(!cold.acquire("").prewarmNativeHit && !cold.prewarm("erika", "") && loads == 3)
    }

    private fun initialControls() {
        for (audio in listOf(null, 7L)) for (subtitle in listOf(null, -1L, 3L)) {
            val calls = mutableListOf<String>()
            val controls = ErikaInitialControls(80, 1.25f, -130L, audio, subtitle)
            controls.applyTo({ calls.add("volume=$it") }, { calls.add("speed=$it") }, { calls.add("delay=$it") },
                { calls.add("audio=$it") }, { calls.add("subtitle=$it") }, { calls.add("refresh") })
            check(calls == listOfNotNull("volume=80", "speed=1.25", "delay=-130", audio?.let { "audio=$it" },
                subtitle?.let { "subtitle=$it" }, "refresh".takeIf { audio != null || subtitle != null }))
        }
        val startup = ErikaStartup(0)
        startup.observe(ErikaOpenProbe(initControlsMs = 8), 0, null)
        check(startup.json.getLong("initControlsMs") == 8L)
    }

    private fun stateDelivery() {
        val track = ErikaEngine.Track(7, 1, false, true, null, null, "aac", 2)
        val base = ErikaPlayerController.State(tracks = listOf(track))
        val equal = base.copy(tracks = listOf(track.copy()), bufferStats = base.bufferStats.copy(), probe = base.probe.copy())
        val delivered = mutableListOf<ErikaPlayerController.State>()
        var previous = base
        fun emit(next: ErikaPlayerController.State, force: Boolean = false) {
            next.publishIfChanged(previous, force) {
                previous = it
                delivered += it
            }
        }
        emit(equal)
        check(delivered.isEmpty())
        emit(equal, force = true)
        check(delivered == listOf(equal))
        val changes = listOf(base.copy(positionObserved = true), base.copy(positionMs = 250), base.copy(positionMs = 500),
            base.copy(renderedFrames = 1, firstFrameAt = 100), base.copy(tracks = listOf(track.copy(selected = false))),
            base.copy(bufferStats = ErikaEngine.BufferStats(count = 1)), base.copy(error = ErikaState.Error("failed")))
        for (state in changes) {
            emit(state)
            emit(state.copy())
        }
        check(delivered.drop(1) == changes)
    }

    private fun coldOpenCancellation() {
        val before = ErikaOpenCancellation<Int> { it() }
        before.cancel()
        check(!before.open({ error("cancelled before create") }, {}, {}) { true })
        val during = ErikaOpenCancellation<Int> { it() }
        var releases = 0
        check(!during.open({ during.cancel(); 1 }, {}, { releases++ }) { error("cancelled during create") })
        check(releases == 1)
        val queued = mutableListOf<() -> Unit>()
        val late = ErikaOpenCancellation<Int> { queued += it }
        var interrupts = 0
        check(late.open({ 2 }, { interrupts++ }, { releases++ }) {
            late.interrupt()
            true
        })
        late.interrupt()
        queued.single().invoke()
        check(interrupts == 0 && releases == 2)
        check(erikaOpenOutcome(true, late.cancelled) == ErikaOpenOutcome.OPENED)

        val pool = Executors.newFixedThreadPool(2)
        try {
            for (timeout in listOf(false, true)) {
                val events = java.util.concurrent.CopyOnWriteArrayList<String>()
                val entered = CountDownLatch(1)
                val interrupting = CountDownLatch(1)
                val returning = CountDownLatch(1)
                val resume = CountDownLatch(1)
                val cancellation = ErikaOpenCancellation<Int> { action -> pool.execute { action() } }
                val work = pool.submit<Boolean> {
                    cancellation.open({ events.add("create"); 7 }, {
                        events += "interrupt-$it"
                        interrupting.countDown()
                        resume.await(5, TimeUnit.SECONDS)
                        events += "interrupt-return"
                    }, { events += "release-$it" }) {
                        events += "open-$it"
                        entered.countDown()
                        check(interrupting.await(5, TimeUnit.SECONDS))
                        events += "open-return"
                        returning.countDown()
                        false
                    }
                }
                check(entered.await(5, TimeUnit.SECONDS))
                repeat(2) { if (timeout) cancellation.interrupt() else cancellation.cancel() }
                check(returning.await(5, TimeUnit.SECONDS))
                check(!work.isDone && events.none { it.startsWith("release") })
                resume.countDown()
                val accepted = work.get(5, TimeUnit.SECONDS)
                cancellation.interrupt()
                check(events == listOf("create", "open-7", "interrupt-7", "open-return", "interrupt-return", "release-7"))
                val outcome = erikaOpenOutcome(accepted, cancellation.cancelled)
                check(outcome == if (timeout) ErikaOpenOutcome.FAILED else ErikaOpenOutcome.CANCELLED)
                if (timeout) {
                    check(erikaTimeoutMs("open") == 12_000L)
                    check(classifyErikaFailure(ErikaStage.OPEN, "Erika native timeout operation=open timeoutMs=12000")
                        .kind == ErikaFailureKind.TIMEOUT)
                }
            }
        } finally {
            pool.shutdownNow()
        }
        val thrown = ErikaOpenCancellation<Int> { it() }
        check(runCatching { thrown.open({ 3 }, {}, { releases++ }) { error("failure") } }.isFailure)
        check(releases == 3)
    }

    private fun diagnosticParsing() {
        val json = """{"decoder":{"activeBackend":"media_codec"},"presenter":{"gpuAdapter":"OpenGL"},"lateDrops":9}"""
        val parsed = checkNotNull(parseDiagnostics(json.toByteArray()))
        check(parsed.decoder == "mediacodec" && parsed.renderer == "gles" && parsed.stutter.lateDrops == 9L)
        check(parseDiagnostics("{".toByteArray()) == null)
        check(parseDiagnostics((json + " ".repeat(65536)).toByteArray()) == null)
        val tasks = ArrayDeque<() -> Unit>()
        val observed = mutableListOf<String?>()
        val slot = DiagnosticSlot({ bytes, complete -> tasks.add { complete(parseDiagnostics(bytes)) } },
            { observed += it.decoder })
        slot.offer(json.toByteArray())
        repeat(10) { slot.offer(json.toByteArray()) }
        slot.offer(json.replace("media_codec", "software").toByteArray())
        check(tasks.size == 1)
        tasks.removeFirst()()
        check(tasks.size == 1 && observed.isEmpty())
        tasks.removeFirst()()
        check(observed == listOf("software"))
        slot.offer(json.toByteArray())
        slot.reset()
        tasks.removeFirst()()
        check(observed.size == 1)
    }

    private fun startup() {
        val startup = ErikaStartup(100)
        val json = startup.json
        for (key in listOf("openStartAt", "openMs", "decodeInitMs", "firstFrameSource", "jitter", "lateDrops")) {
            check(json.has(key) && json.isNull(key))
        }
        diagnosticParsing()
        val malformed = readErikaStutter(JSONObject("""{"jitter":"NaN","lateDrops":-3,"seekPrerollDroppedFrames":1.2}"""))
        check(malformed == readErikaStutter(null))
        startup.selected("https://secret/?token=secret")
        startup.preparation(-1, false)
        startup.resolved(-20)
        startup.observe(ErikaOpenProbe(openAtMs = 50, openReturnedAtMs = 40), 0, null)
        check(listOf("engine", "prepMs", "resolvePlaybackMs", "openStartAt", "openMs").all(json::isNull))
        startup.selected("erika")
        startup.preparation(32, true)
        startup.resolved(15)
        val metrics = readErikaStutter(JSONObject("""{"stats":{"seekPrerollDroppedFrames":7},
            "presenter":{"jitter":0.35,"lateDrops":12,"url":"https://secret/?token=secret"}}"""))
        val probe = ErikaOpenProbe(openAtMs = 200, openReturnedAtMs = 350, readyAtMs = 400,
            decoderAtMs = 370, firstFrameAtMs = 600, firstFrameSource = "render_tick", stutter = metrics)
        startup.observe(probe, 180, 410, 610)
        check(json.getString("engine") == "erika" && json.getBoolean("prewarmHit"))
        check(json.getString("firstFrameSource") == "render_tick" && json.getDouble("jitter") == 0.35)
        for ((key, value) in mapOf("prepMs" to 32, "resolvePlaybackMs" to 15, "openStartAt" to 100,
            "openReturnedAt" to 250, "openMs" to 150, "readyAt" to 300, "decodeInitMs" to 170,
            "firstFrameAt" to 500, "uiFirstFrameAt" to 510, "firstFrameToUiMs" to 10, "openToFirstFrameMs" to 400,
            "loadToReadyMs" to 220, "loadToFirstFrameMs" to 420, "readyToFirstFrameMs" to 200,
            "seekPrerollDroppedFrames" to 7, "lateDrops" to 12)) check(json.getInt(key) == value) { key }
        val audio = ErikaStartup(100)
        audio.observe(ErikaOpenProbe(), 150, 300, 300, true)
        check(audio.json.getString("firstFrameSource") == "audio-only" && audio.json.getInt("firstFrameAt") == 200)

        val tasks = startup.longTasks
        val entries = json.getJSONArray("mainThreadLongTasks")
        fun dispatch(callback: String, ms: Long) {
            tasks.line(">>>>> Dispatching to Handler (android.os.Handler) {1a2b} $callback: 0", 10)
            tasks.line("<<<<< Finished to Handler", 10 + ms)
        }
        tasks.line("<<<<< Finished to Handler", 12345)
        dispatch("x0.V@abc", 0)
        dispatch("x0.V@abc", 50)
        check(entries.length() == 0)
        dispatch("x0.V@abc", 754)
        dispatch("com.example." + "A".repeat(200), 263)
        dispatch("Authorization: Bearer secret https://secret/?token=secret", 100)
        repeat(10) { dispatch("android.view.Frame", 51) }
        check(entries.length() == 8 && entries.getJSONObject(0).getLong("ms") == 754L)
        check(entries.getJSONObject(0).getString("what") == "x0.V")
        check(entries.getJSONObject(1).getString("what").length == 96)
        check(entries.getJSONObject(2).getString("what") == "android.os.Handler")
        check("secret" !in json.toString() && "Authorization" !in json.toString())
    }

    private fun pumps() {
        fun rounds(vararg steps: DrainStep, force: Boolean = false, releaseAt: Int = -1): Int {
            var polls = 0
            var reads = 0
            drainTrackRound(64, force, { polls != releaseAt }, {
                steps.getOrNull(polls++) ?: DrainStep.EMPTY
            }) { reads++ }
            check(polls <= 64)
            return reads
        }
        check(rounds() == 0 && rounds(force = true) == 1)
        check(rounds(DrainStep.TRACK_CHANGE, DrainStep.EVENT, DrainStep.TRACK_CHANGE, force = true) == 1)
        check(rounds(*Array(64) { DrainStep.TRACK_CHANGE }) == 1)
        check(rounds(DrainStep.TRACK_CHANGE, DrainStep.STOP, DrainStep.EVENT, force = true) == 0)
        check(rounds(DrainStep.TRACK_CHANGE, releaseAt = 1) == 0)
        check(rounds(DrainStep.TRACK_CHANGE, DrainStep.EMPTY, releaseAt = 2) == 0)

        fun mode(
            state: ErikaState = ErikaState.Playing, foreground: Boolean = true, drawable: Boolean = true,
            audio: Boolean = false, first: Boolean = false, seek: Boolean = false, tracks: Boolean = false,
            buffering: Boolean = false, resume: Boolean = false,
        ) = erikaPump(state, foreground, drawable, audio, first, seek, tracks, buffering, resume)

        check(mode() == ErikaPump.VIDEO && mode().render && mode().pollMs == 250L)
        for (fast in listOf(mode(ErikaState.Opening), mode(first = true), mode(seek = true),
            mode(tracks = true), mode(buffering = true), mode(ErikaState.Paused, resume = true))) {
            check(fast == ErikaPump.FAST_VIDEO && fast.render && fast.pollMs == 50L)
        }
        for (idle in listOf(ErikaState.Paused, ErikaState.Ended, ErikaState.Idle, ErikaState.Error("failed"))) {
            val events = mode(idle, first = true)
            check(events == ErikaPump.EVENTS && !events.render && !events.sampleStats && events.pollMs == 500L)
        }
        check(mode(ErikaState.Paused, seek = true) == ErikaPump.FAST_VIDEO)
        check(mode(ErikaState.Paused, tracks = true) == ErikaPump.FAST_EVENTS)
        check(mode(ErikaState.Paused, audio = true, seek = true) == ErikaPump.AUDIO)
        check(mode(ErikaState.Error("failed"), seek = true, resume = true) == ErikaPump.EVENTS)
        check(mode(foreground = false, first = true, seek = true, resume = true) == ErikaPump.EVENTS)
        check(mode(foreground = false, audio = true) == ErikaPump.EVENTS)
        check(mode(drawable = false, first = true) == ErikaPump.AUDIO)
        check(mode(audio = true) == ErikaPump.AUDIO && !ErikaPump.AUDIO.render && ErikaPump.AUDIO.pollMs == 50L)
        check(STATS_INTERVAL_MS >= 250L && DIAGNOSTICS_INTERVAL_MS >= 1_000L)
    }

    private fun lifecycle() {
        val fresh = ErikaLifecycle.ACTIVE
        check(fresh.acceptsCommands && !fresh.canRetire)
        val releasing = fresh.beginRelease()
        check(!releasing.acceptsCommands && releasing.canCallPresenter && !releasing.canRetire)
        check(releasing.beginRelease() == releasing)
        val done = releasing.destroyed()
        check(done.canRetire && !done.canCallPresenter && !done.acceptsCommands)
        check(done.beginRelease() == done && done.timedOut() == done)
        for (timeout in listOf(fresh.timedOut(), releasing.timedOut())) {
            check(timeout == ErikaLifecycle.POISONED)
            check(!timeout.acceptsCommands && !timeout.canCallPresenter && timeout.canRetire)
            check(timeout.beginRelease().destroyed() == timeout && timeout.timedOut() == timeout)
        }
        check(ErikaLifecycle.entries.filter { it.acceptsCommands } == listOf(fresh))
        val generations = com.lumina.tv.player.erika.SurfaceGeneration()
        val create = generations.advance()
        val resize = generations.advance()
        check(!generations.current(create) && generations.current(resize))
        generations.advance() // synchronous detach invalidates even an unconfirmed attach
        check(!generations.current(resize))
        val timing = com.lumina.tv.player.erika.WorkerTiming(10)
        check(timing.describe(810) == "phase=queue queueMs=800 workerMs=0")
        timing.startedAt = 30
        check(timing.describe(810) == "phase=worker queueMs=20 workerMs=780")
        timing.endedAt = 850
        check(timing.describe(900).endsWith("workerMs=820"))
        check(surfaceAction(valid = false, sameSurface = true) == SurfaceAction.INVALID)
        check(surfaceAction(valid = false, sameSurface = false) == SurfaceAction.INVALID)
        check(surfaceAction(valid = true, sameSurface = true) == SurfaceAction.REUSE)
        check(surfaceAction(valid = true, sameSurface = false) == SurfaceAction.ATTACH)
    }

    private fun failures() {
        fun open(text: String) = classifyErikaFailure(ErikaStage.OPEN, text)
        check(open("HTTP error 503").run { kind == ErikaFailureKind.HTTP_STATUS && httpStatus == 503 })
        check(open("HTTP/1.1 403 Forbidden").run { kind == ErikaFailureKind.HTTP_STATUS && httpStatus == 403 })
        check(open("HTTPS protocol not supported").kind == ErikaFailureKind.PROTOCOL)
        check(open("too many redirects").kind == ErikaFailureKind.REDIRECT)
        check(open("range not supported").kind == ErikaFailureKind.RANGE)
        for (cause in listOf("SSL", "TLS", "certificate verify failed", "handshake failure"))
            check(open(cause).kind == ErikaFailureKind.TLS)
        check(open("input/output error").kind == ErikaFailureKind.NETWORK)
        check(open("Input output failure").kind == ErikaFailureKind.NETWORK)
        val fromRaw = classifyErikaFailure(ErikaStage.OPEN, ErikaState.Error("PlayerError", 3, "tracks",
            "TLS handshake failed https://host.invalid/private?token=secret"))
        check(fromRaw.kind == ErikaFailureKind.TLS && fromRaw.status == 3 && fromRaw.operation == "tracks")
        check("secret" !in fromRaw.rawMessage.orEmpty() && "host" !in fromRaw.fallbackReason)
        check("handshake" !in fromRaw.kind.notice && "handshake" !in fromRaw.fallbackReason)
        check(open("Connection refused").kind == ErikaFailureKind.NETWORK)
        check(open("unsupported container").kind == ErikaFailureKind.UNSUPPORTED_CONTAINER)
        check(open("Failed to initialize decoder").kind == ErikaFailureKind.DECODER_INITIALIZATION)
        check(open("Erika presenter creation failed").kind == ErikaFailureKind.ENGINE_INITIALIZATION)
        check(open("UnsatisfiedLinkError: dlopen failed").kind == ErikaFailureKind.ENGINE_INITIALIZATION)
        check(open("ANativeWindow_fromSurface returned NULL").kind == ErikaFailureKind.SURFACE_UNAVAILABLE)
        check(classifyErikaFailure(ErikaStage.SURFACE, "status=9").fallbackReason ==
            "Erika SURFACE_UNAVAILABLE surface unavailable")
        check(open("Erika open failed (status=9)").kind == ErikaFailureKind.UNKNOWN)
        val unknown = classifyErikaFailure(ErikaStage.PLAYBACK, "status=9 https://example.test/surface?token=timeout")
        check(unknown.fallbackReason == "Erika UNKNOWN")
        val native = open("Erika native timeout operation=open timeoutMs=800")
        check(native.kind.pathReason == PlaybackFailureReason.WATCHDOG)
        check(native.fallbackReason == "Erika TIMEOUT 800ms operation=open")
        check(open("network timed out after 3500ms").fallbackReason == "Erika TIMEOUT 3500ms")
        val frame = ErikaFailure(ErikaFailureKind.FIRST_FRAME_TIMEOUT, ERIKA_FIRST_FRAME_TIMEOUT_MS)
        check(frame.kind.pathReason == PlaybackFailureReason.FIRST_FRAME_TIMEOUT)
        check(frame.fallbackReason == "Erika FIRST_FRAME_TIMEOUT 5000ms")
        val path = PlaybackPath("a", "erika", PlaybackDelivery.DIRECT_PLAY, null, "auto")
        for (failure in listOf(native, frame)) {
            val paths = PlaybackPathFailures()
            val first = PlaybackPathFailure(path, failure.kind.pathReason, 1, failure.fallbackReason)
            paths.record(first)
            paths.record(first)
            check(!paths.excludes(path))
            paths.record(PlaybackPathFailure(path, failure.kind.pathReason, 2, failure.fallbackReason))
            check(paths.excludes(path) && !paths.excludes(path.copy(sourceId = "b")))
        }
    }

    private fun httpFailures() {
        val prefix = "playback error: ffmpeg error: source error: ffmpeg error in avformat_open_input(custom_io): " +
            "I/O error (-5); custom AVIO: http error: "
        fun fromNative(message: String, status: Int = ErikaNative.PLAYER_ERROR): ErikaFailure {
            val captured = ErikaNative.captureError(message)
            return classifyErikaFailure(ErikaStage.OPEN,
                ErikaState.Error("Erika open failed", status, "open", captured.message, captured.httpStatus))
        }
        for (code in listOf(400, 401, 403, 404, 405, 408, 416, 429, 500, 502, 503, 504, 599)) {
            val group = if (code < 500) "client" else "server"
            val reason = when (code) {
                408 -> "Request Timeout"
                416 -> "Range Not Satisfiable"
                504 -> "Gateway Timeout"
                else -> "network error"
            }
            val message = prefix + "HTTP status $group error ($code $reason)"
            val failure = fromNative("$message Bearer private token=private https://private.invalid/play?api_key=private")
            check(failure.kind == ErikaFailureKind.HTTP_STATUS && failure.httpStatus == code && failure.status == 3)
            check(failure.rawMessage.orEmpty().startsWith(message) && "http=$code" in failure.fallbackReason)
            check("$code" in failure.notice && (if (code < 500) "访问权限" else "服务器暂时不可用") in failure.notice)
            val visible = listOf(failure.rawMessage, failure.notice, failure.fallbackReason).joinToString()
            check(listOf("private", "://", "?", "Bearer", "api_key", "token=").none { it in visible })
        }
        val long = fromNative(prefix.repeat(4) + "hTtP  status CLIENT error ( 403 Forbidden)")
        check(long.rawMessage?.length == 320 && "403" !in long.rawMessage)
        check(long.httpStatus == 403 && long.kind == ErikaFailureKind.HTTP_STATUS)
        check(fromNative("TLS redirect range timed out: HTTP status: 503").run {
            kind == ErikaFailureKind.HTTP_STATUS && httpStatus == 503
        })
        val signed = fromNative("read https://private.invalid/video?status=401&token=private HTTP error 503")
        check(signed.httpStatus == 503 && signed.rawMessage == "read <url>")
        val timeout = "Erika native timeout operation=open timeoutMs=12000 HTTP/1.1 504 Gateway Timeout"
        check(fromNative(timeout).run { kind == ErikaFailureKind.TIMEOUT && timeoutMs == 12000L && httpStatus == 504 })
        val timedOut = ErikaState.Error("Erika native timeout operation=open timeoutMs=12000", rawMessage = "HTTP 408")
        check(classifyErikaFailure(ErikaStage.OPEN, timedOut).run {
            kind == ErikaFailureKind.TIMEOUT && operation == "open" && timeoutMs == 12000L && httpStatus == 408
        })
        check(fromNative(timeout, ErikaNative.PANIC).kind == ErikaFailureKind.PANIC)
        for (status in listOf(ErikaNative.NULL_POINTER, ErikaNative.INVALID_UTF8))
            check(fromNative(timeout, status).kind == ErikaFailureKind.INVALID_ARGUMENT)
        for (message in listOf("I/O error 403", "HTTP 200", "HTTP 600", "HTTP status client error (4030)",
            prefix + "HTTP status client error (4", "https://hidden.invalid/movie?status=401")) {
            check(fromNative(message).httpStatus == null)
        }
    }

    private fun subtitleSizing() {
        val settings = ErikaSubtitleSettings(color = 0x80112233.toInt(), bottomFraction = 0.1f)
        val expectedMask = (1 shl 2) or (1 shl 4) or (1 shl 6) or (1 shl 7) or (1 shl 8)
        for ((height, expected) in listOf(1080 to 57.564, 1440 to 76.752, 2160 to 115.128)) {
            val base = erikaSubtitleFontSize(height)
            check(abs(base - expected) < 1e-6 && base == 0.0533 * height)
            for (scale in listOf(0.85f, 1f, 1.25f, 1.5f)) {
                val selected = settings.copy(scale = scale)
                val style = checkNotNull(selected.forSurface(height))
                check(style.fontSize == base)
                val media3 = height * (0.0533f * scale.coerceIn(0.5f, 3f))
                check(abs(style.fontSize * selected.scale - media3) < 0.0001)
                check(abs(style.outlineWidth - height * 0.0022) < 1e-6)
                check(style.marginVertical == height / 10 && style.marginHorizontal == height / 30)
                check(style.primaryColorRgba == 0x11223380 && style.borderStyle == 1)
                check(style.overrideMask == expectedMask)
            }
        }
        for (height in listOf(0, -1)) {
            check(settings.forSurface(height) == null && erikaSubtitleFontSize(height) == 8.0)
        }
        check(erikaSubtitleFontSize(1) == 8.0 && erikaSubtitleFontSize(8192) == 400.0)
        val plain = settings.copy(outline = false, scale = 1.5f)
        check(checkNotNull(plain.forSurface(1440)).outlineWidth == 0.0)
        val boxed = checkNotNull(plain.copy(background = true).forSurface(1440))
        check(com.lumina.tv.player.erika.subtitleBackgroundArgb(false) == 0)
        check(com.lumina.tv.player.erika.subtitleBackgroundArgb(true) == 0x80000000.toInt())
        check(boxed.outlineColorRgba == 0x80 && checkNotNull(plain.forSurface(1440)).outlineColorRgba == 0xff)
        check(boxed.borderStyle == 3 && abs(boxed.outlineWidth - 3.168) < 1e-6)
        check(abs(boxed.fontSize - 76.752) < 1e-6 && boxed.marginVertical == 144)
        val small = checkNotNull(settings.copy(bottomFraction = -0.1f).forSurface(480))
        check(small.outlineWidth == 1.5 && small.marginHorizontal == 24 && small.marginVertical == 0)
        val large = checkNotNull(settings.copy(bottomFraction = 0.7f).forSurface(4320))
        check(large.outlineWidth == 5.0 && large.marginVertical == 2160)
    }

    private fun nativeBoundary() {
        for (value in listOf("https://private.invalid/media?token=bad", "rtsp://private.invalid/bad",
            "Authorization: Bearer bad", "Basic bad", "token=bad", "access_token: bad", "?signed=bad",
            "api_key=bad", "query=bad", """{"token":"bad bad"}""", "x-emby-token: bad", "X-MediaBrowser-Token: bad",
            """https:\/\/private.invalid\/media?api_key=bad trailing bad""", "https://private.invalid/?foo=bad bad")) {
            val sanitized = sanitizeErikaError("TLS error $value")
            check(sanitized.startsWith("TLS error") && listOf("private", "bad", "?", "://", "Bearer", "Basic").none { it in sanitized })
        }
        val limited = sanitizeErikaError("x".repeat(140) + " Bearer " + "private".repeat(100) + " later " + "a".repeat(200))
        check(limited.length == 320 && "private" !in limited && "later" in limited)
        check(sanitizeErikaError("a\r\nb") == "a b")
        val logcat = com.lumina.tv.diag.redactPlaybackLogcat("1.1 12 34 I Erika   : private\n1.2 12 34 I Lumina: Erika open failed")
        check("private" !in logcat && "Erika open failed" in logcat)
        val archive = kotlin.io.path.createTempFile("logs", ".zip").toFile()
        try {
            for (status in listOf("available", "timed_out", "reader_busy")) {
                val capture = com.lumina.tv.diag.DiagnosticReadResult(status,
                    "I/Erika( 42): private\n1 2 I Erika : private\n1 2 W Lumina: token=hidden".toByteArray(), true)
                val exporter = com.lumina.tv.diag.DiagExporter
                val app = exporter.formatArchiveLog("Erika: private\nErika open failed status=3", capture)
                exporter.writeArchive(archive, mapOf("app.log" to app)) { _, _ -> }
                java.util.zip.ZipFile(archive).use { zip ->
                    val saved = zip.getInputStream(zip.getEntry("app.log")).bufferedReader().use { it.readText() }
                    check("status=$status truncated=true timeoutMs=1500" in saved && "Erika open failed status=3" in saved)
                    check("private" !in saved && "hidden" !in saved)
                }
            }
        } finally { archive.delete() }
        check((1..5).map { ErikaNative.statusName(it) } ==
            listOf("NullPointer", "InvalidUtf8", "PlayerError", "Panic", "NoEvent"))
        for (status in 1..5) {
            check(!erikaStatusOk(status, "open"))
            check(erikaStatusOk(status, "drainEvents") == (status == 5))
            val next = ErikaLifecycle.ACTIVE.afterStatus(status)
            check(next.canCallPresenter == (status != 4))
            if (status == 4) check(next == ErikaLifecycle.POISONED && next.beginRelease().destroyed() == next)
        }
        check(ErikaLifecycle.RELEASING.afterStatus(4) == ErikaLifecycle.POISONED)
        check(classifyErikaFailure(ErikaStage.OPEN, ErikaState.Error("panic", 4, "open")).kind == ErikaFailureKind.PANIC)
        check(erikaTimeoutMs("open") in 8_000L..15_000L)
        for (op in listOf("attach", "drainEvents", "refreshTracks", "tracks", "seek", "play", "pause", "release"))
            check(erikaTimeoutMs(op) == 800L)
        val src = File(if (File("src").exists()) "src/main/java/com/lumina/tv" else "app/src/main/java/com/lumina/tv")
        val engine = src.resolve("player/erika/ErikaEngine.kt").readText()
        val native = src.resolve("player/erika/ErikaNative.kt").readText()
        val methods = Regex("fun (erika_\\w+)\\(").findAll(native.substringAfter("interface Api : Library {")
            .substringBefore("interface AndroidApi")).map { it.groupValues[1] }.toList()
        val script = File(if (File("src").exists()) "../scripts" else "scripts", "check_release_artifact.py").readText()
        check(methods.distinct().size == 32 && "len(set(methods)) == ${methods.size}" in script)
        check(methods.containsAll(listOf("erika_cold_open_cancellation_create", "erika_cold_open_cancellation_interrupt",
            "erika_cold_open_cancellation_release", "erika_presenter_open_with_options_cancellable")))
        val open = native.substringAfter("class OpenRequest(").substringBefore("options.write()")
        check("lowReadAhead: Boolean = false" in open && "options.http_read_ahead_bytes = erikaReadAheadBytes(lowReadAhead)" in open)
        check("options.http_back_buffer_bytes =" !in open && "OpenOptions().checkLayout()" in native)
        check("OpenRequest(requestHeaders, micros(startPositionMs), lowReadAhead)" in engine)
        check("readAheadBytes = request.options.http_read_ahead_bytes" in engine)
        val surface = src.resolve("ui/screens/player/PlayerSurface.kt").readText()
        check("setBackgroundColor(android.graphics.Color.TRANSPARENT)" in surface)
        check("subtitleBackgroundArgb(subtitleBg)" in surface.substringAfter("CaptionStyleCompat("))
        check("PlayerView(ctx)" in surface.substringAfter("if (activeEngine == \"media3\" && exo != null) AndroidView(", ""))
        val source = src.resolve("ui/screens/player/PlayerControllerSource.kt").readText()
        val erika = src.resolve("ui/screens/player/PlayerControllerErika.kt").readText()
        check("startRangeProbe(target, generation)" !in source.substringAfter("fun PlayerController.loadSource(")
            .substringBefore("openErika(target, generation, startup)"))
        check("startRangeProbe(target, generation)" in erika.substringAfter("owner.firstFrame.complete()", ""))
        val media3 = source.substringAfter("openErika(target, generation, startup)", "").substringAfter("} else {", "")
        val setup = listOf("val observedClient", "OkHttpDataSource.Factory(observedClient)",
            "cacheFactoryForPlayback(", "PlaybackCache.mediaKey(", "PlaybackCache.setLimit(cacheLimit)",
            "PlaybackCache.dataSourceFactory(", "val targetCacheFactory", "val subs =", "val subtitleHttpFactory", "createMedia3Player(")
        check(setup.all { it in media3 && it !in source.substringBefore(media3) })
        check(setup.map { media3.indexOf(it) }.zipWithNext().all { (a, b) -> a < b })
        check("setFractionalTextSize(0.0533f * subScale.coerceIn(0.5f, 3f))" in surface)
        check("font_size = 38.4" !in engine && "font_size = metrics.fontSize" in engine)
        check("subtitleSettings.forSurface(surfaceHeight)" in engine && "override_mask = metrics.overrideMask" in engine)
        val refresh = engine.substringAfter("private fun refreshSurface()").substringBefore("private fun detachSurface()")
        check("!drawable || height != surfaceHeight" in refresh)
        check("applySubtitleStyle(handle)" in refresh.substringAfter("erika_presenter_resize_surface", "")
            .substringAfter("surfaceHeight = height", ""))
        check("if (lastError != null) return" in engine && "lifecycle.afterStatus(status)" in engine)
        check("drainEvents.eventError" in engine && "drainEvents.stateError" in engine)
        check("erika_presenter_get_output_status" in native && "OutputStatus().checkLayout()" in native)
        check("if (headers.isNotEmpty())" in native && "var headers: Pointer? = null" in native)
        check("erika_last_error_message()" in native && "api.erika_string_free(pointer)" in native)
        val backend = src.resolve("player/erika/ErikaPlayerController.kt").readText()
        check("if (outcome == ErikaOpenOutcome.CANCELLED) return@submit" in backend.substringBefore("publishFailure(\"open\""))
        val release = backend.substringAfter("fun release(reason: String)")
        check("cancelOpen()" in release && release.indexOf("cancelOpen()") < release.indexOf("io.retire"))
        check("if (operation == \"open\") coldOpen.interrupt()" in engine)
        val opening = engine.substringAfter("fun open(").substringBefore("fun play()")
        check("drainEvents(refreshOnChange = false)" in opening && opening.split("refreshTracks()").size == 2)
        val init = backend.substringAfter("private fun initializeControls()").substringBefore("private fun downloadSubtitles()")
        check(init.split("io.submit(").size == 2 && init.split("publish(").size == 2)
        val steps = listOf("engine.initializeControls(controls)", "publish(", "onOpened(this)", "play()", "downloadSubtitles()")
        check(steps.all { it in init } && steps.map { init.indexOf(it) }.zipWithNext().all { (a, b) -> a < b })
        check(init.indexOf("if (closed.get() || state.error != null)") < init.indexOf("engine.playbackStarted()"))
        check(init.indexOf("engine.playbackStarted()") < init.indexOf("onOpened(this)"))
        check("stage = ErikaStage.INIT_CONTROLS" in engine.substringAfter("if (ok) {").substringBefore("if (!accepted"))
        check("state.probe.stage == ErikaStage.INIT_CONTROLS" in erika && "stage = ErikaStage.INIT_CONTROLS" in erika)
        check(erika.split("stage = ErikaStage.PLAYBACK").size == 2 &&
            "stage = ErikaStage.PLAYBACK" in erika.substringAfter("onOpened =").substringBefore("onState ="))
        check("error = native as? ErikaState.Error" in backend && "publishFailure(\"open\"" in backend)
        val screen = com.lumina.tv.playerScreenSource()
        check(screen.split("Erika open failed operation=").size == 2)
        check("action == SurfaceAction.REUSE && openStartedAt != 0L && opening" in backend)
        check("if (ownsEngine && !openingErika)" in screen)
        check("erikaState = owner.state" in screen && "erikaState = state" in screen)
        check("erikaFallbacks.restore(phaseTimes, sourceKey)" in screen && "erikaFallbacks.restore(phaseTimes, sourceId)" in screen)
    }

    private fun firstFrameClock() {
        val clock = ErikaFirstFrameClock()
        fun expired(now: Long, playing: Boolean = true, visible: Boolean = true, focus: Boolean = true) =
            clock.expired(now, playing, visible, focus)
        check(!expired(0, focus = false) && !expired(10_000))
        check(!expired(11_000) && !expired(11_000, playing = false))
        check(!expired(30_000) && !expired(31_000))
        check(!expired(31_000, visible = false) && !expired(60_000))
        check(!expired(61_000) && !expired(61_000, focus = false))
        check(!expired(90_000) && !expired(91_999) && expired(92_000))
    }

    private fun firstFrameDelivery() = runBlocking {
        var now = 0L
        val signal = ErikaFirstFrameSignal { now }
        var deliveries = 0
        var previous = ErikaEngine.VideoStats()
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { signal.awaitTimeout() }
        signal.update(true, true, true)
        for (frames in listOf(0L, 0L, 1L, 2L, 0L, 1L)) {
            if (previous.startsVideo(frames)) {
                deliveries++
                previous = previous.copy(firstFrameAt = now)
                signal.complete()
            }
            previous = previous.copy(frames = frames)
        }
        check(deliveries == 1 && !withTimeout(1_000) { waiter.await() })
        val early = ErikaFirstFrameSignal { now }
        early.complete()
        check(!early.awaitTimeout())
        val late = ErikaFirstFrameSignal { now }
        late.update(true, true, true)
        val timeout = async(start = CoroutineStart.UNDISPATCHED) { late.awaitTimeout() }
        now += 2_000
        late.update(false, true, true)
        now += 20_000
        late.update(true, true, true)
        now += 1_000
        late.update(true, false, true)
        now += 20_000
        late.update(true, true, true)
        now += 1_999
        late.update(true, true, false)
        now += 20_000
        check(!timeout.isCompleted)
        late.update(true, true, true)
        now++
        check(withTimeout(1_000) { timeout.await() })
        late.complete()
        check(!late.awaitTimeout()) // A late callback cannot start a second fallback.
        val repeatFrame = ErikaStartup(100L)
        val probe = ErikaOpenProbe(firstFrameAtMs = 300, firstFrameSource = "stats")
        repeatFrame.observe(probe, 100, 200, 302)
        repeatFrame.observe(probe, 100, 200, 600)
        check(repeatFrame.json.getLong("firstFrameToUiMs") == 2L)
        check(repeatFrame.json.getString("firstFrameSource") == "stats")
    }

    private fun fallbackMemory() {
        val page = ErikaFallbackMemory()
        val a = ErikaFallback("Erika FIRST_FRAME_TIMEOUT 5000ms", """{"generation":1,"renderedFrames":0}""", """{"generation":1,"sourceId":"a"}""")
        val b = ErikaFallback("Erika NETWORK", """{"generation":3}""", """{"generation":3,"sourceId":"b"}""")
        check(page["a"] == null && page.record("a", a))
        check(page["b"] == null && page.record("b", b))
        check(!page.record("a", b) && page["a"] == a && page["b"] == b)
        check(ErikaFallbackMemory()["a"] == null)
        val phases = JSONObject()
        page.restore(phases, "a")
        phases.getJSONObject("erikaFailure").put("generation", 99)
        page.restore(phases, "b")
        check(phases.getJSONObject("erikaFailure").getInt("generation") == 3)
        check(phases.getString("fallbackReason") == b.reason)
        page.restore(phases, "other")
        check(!phases.has("erikaFailure") && phases.isNull("fallbackReason"))
        page.restore(phases, "a")
        check(phases.getJSONObject("erikaFailure").getInt("generation") == 1)
    }
}
