package com.lumina.tv

import com.lumina.tv.player.erika.ErikaLifecycle
import com.lumina.tv.player.erika.SurfaceAction
import com.lumina.tv.player.erika.surfaceAction

internal object ErikaChecks {
    fun run() {
        lifecycle()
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
