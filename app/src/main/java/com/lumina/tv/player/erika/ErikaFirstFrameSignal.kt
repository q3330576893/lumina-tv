package com.lumina.tv.player.erika

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withTimeoutOrNull

internal fun ErikaEngine.VideoStats.startsVideo(nextFrames: Long?): Boolean =
    firstFrameAt == null && (frames ?: 0L) == 0L && (nextFrames ?: 0L) > 0L

/** One main-thread waiter per physical load. Edges update the clock synchronously so even a
 * pause/resume pair inside one dispatch cannot disappear when wakeups are coalesced. */
internal class ErikaFirstFrameSignal(private val now: () -> Long) {
    private val clock = ErikaFirstFrameClock()
    private val changes = Channel<Unit>(Channel.CONFLATED)
    private var active = false
    private var done = false

    fun update(desiredPlaying: Boolean, foreground: Boolean, ownsFocus: Boolean) {
        val next = desiredPlaying && foreground && ownsFocus
        if (done || active == next) return
        val at = now()
        // Account for the interval up to the pause edge, then stop charging time.
        if (active) clock.expired(at, true, true, true)
        clock.expired(at, desiredPlaying, foreground, ownsFocus)
        active = next
        changes.trySend(Unit)
    }

    fun complete() {
        if (done) return
        done = true
        changes.trySend(Unit)
    }

    suspend fun awaitTimeout(): Boolean {
        while (!done) {
            if (!active) {
                changes.receive()
            } else if (clock.expired(now(), true, true, true)) {
                complete()
                return true
            } else {
                withTimeoutOrNull(clock.remainingMs) { changes.receive() }
            }
        }
        return false
    }
}
