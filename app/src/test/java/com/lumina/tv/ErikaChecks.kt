package com.lumina.tv

import com.lumina.tv.player.PlaybackDelivery
import com.lumina.tv.player.PlaybackFailureReason
import com.lumina.tv.player.PlaybackPath
import com.lumina.tv.player.PlaybackPathFailure
import com.lumina.tv.player.PlaybackPathFailures
import com.lumina.tv.player.erika.DIAGNOSTICS_INTERVAL_MS
import com.lumina.tv.player.erika.ERIKA_FIRST_FRAME_TIMEOUT_MS
import com.lumina.tv.player.erika.ErikaFailure
import com.lumina.tv.player.erika.ErikaFailureKind
import com.lumina.tv.player.erika.ErikaFallback
import com.lumina.tv.player.erika.ErikaFallbackMemory
import com.lumina.tv.player.erika.ErikaFirstFrameClock
import com.lumina.tv.player.erika.ErikaLifecycle
import com.lumina.tv.player.erika.ErikaPump
import com.lumina.tv.player.erika.ErikaStage
import com.lumina.tv.player.erika.ErikaState
import com.lumina.tv.player.erika.STATS_INTERVAL_MS
import com.lumina.tv.player.erika.SurfaceAction
import com.lumina.tv.player.erika.classifyErikaFailure
import com.lumina.tv.player.erika.erikaPump
import com.lumina.tv.player.erika.surfaceAction

internal object ErikaChecks {
    fun run() {
        lifecycle()
        pumps()
        failures()
        firstFrameClock()
        fallbackMemory()
    }

    private fun pumps() {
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
        check(surfaceAction(valid = false, sameSurface = true) == SurfaceAction.INVALID)
        check(surfaceAction(valid = false, sameSurface = false) == SurfaceAction.INVALID)
        check(surfaceAction(valid = true, sameSurface = true) == SurfaceAction.REUSE)
        check(surfaceAction(valid = true, sameSurface = false) == SurfaceAction.ATTACH)
    }

    private fun failures() {
        fun open(text: String) = classifyErikaFailure(ErikaStage.OPEN, text)
        check(open("HTTP error 503").kind == ErikaFailureKind.NETWORK)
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

    private fun fallbackMemory() {
        val page = ErikaFallbackMemory()
        val a = ErikaFallback("Erika FIRST_FRAME_TIMEOUT 5000ms", """{"generation":1,"renderedFrames":0}""")
        val b = ErikaFallback("Erika NETWORK", """{"generation":3}""")
        check(page["a"] == null && page.record("a", a))
        check(page["b"] == null && page.record("b", b))
        check(!page.record("a", b) && page["a"] == a && page["b"] == b)
        check(ErikaFallbackMemory()["a"] == null)
    }
}
