package com.lumina.tv.player.erika

import java.util.concurrent.atomic.AtomicBoolean

internal enum class ErikaOpenOutcome { OPENED, FAILED, CANCELLED }

internal fun erikaOpenOutcome(accepted: Boolean, cancelled: Boolean) = when {
    cancelled -> ErikaOpenOutcome.CANCELLED
    accepted -> ErikaOpenOutcome.OPENED
    else -> ErikaOpenOutcome.FAILED
}

/**
 * One physical load. Only the worker creates and releases a ticket. The dispatcher can
 * interrupt a blocked open, but cannot retain a live pointer after the worker releases it.
 */
internal class ErikaOpenCancellation<T : Any>(private val dispatch: (() -> Unit) -> Unit) {
    private class Ticket<T>(val pointer: T, val interrupt: (T) -> Unit) {
        val sent = AtomicBoolean()
    }

    private val lock = Any()
    private val retired = AtomicBoolean()
    @Volatile private var ticket: Ticket<T>? = null
    val cancelled get() = retired.get()

    fun cancel() {
        retired.set(true)
        interrupt()
    }

    /** The watchdog only interrupts. Its timeout remains a playback failure. */
    fun interrupt() {
        val active = ticket ?: return
        if (!active.sent.compareAndSet(false, true)) return
        dispatch {
            synchronized(lock) {
                if (ticket === active) runCatching { active.interrupt(active.pointer) }
            }
        }
    }

    fun open(create: () -> T?, interrupt: (T) -> Unit, release: (T) -> Unit, call: (T?) -> Boolean): Boolean {
        if (cancelled) return false
        val pointer = create() ?: return !cancelled && call(null)
        val active = Ticket(pointer, interrupt)
        try {
            synchronized(lock) { ticket = active }
            // Cancellation during create requires cleanup, but no network request.
            return !cancelled && call(pointer)
        } finally {
            // Never hold this lock around open. A queued interrupt checks identity again.
            synchronized(lock) {
                ticket = null
                release(pointer)
            }
        }
    }
}
