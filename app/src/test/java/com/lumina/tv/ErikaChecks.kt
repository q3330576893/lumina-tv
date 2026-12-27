package com.lumina.tv

import com.lumina.tv.player.erika.DIAGNOSTICS_INTERVAL_MS
import com.lumina.tv.player.erika.ErikaLifecycle
import com.lumina.tv.player.erika.ErikaPump
import com.lumina.tv.player.erika.ErikaState
import com.lumina.tv.player.erika.STATS_INTERVAL_MS
import com.lumina.tv.player.erika.SurfaceAction
import com.lumina.tv.player.erika.erikaPump
import com.lumina.tv.player.erika.surfaceAction

internal object ErikaChecks {
    fun run() {
        lifecycle()
        pumps()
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
}
