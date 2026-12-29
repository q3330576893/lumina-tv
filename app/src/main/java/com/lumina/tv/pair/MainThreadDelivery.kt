package com.lumina.tv.pair

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

internal enum class DeliveryOutcome { Accepted, Rejected, Unavailable, Processing }

/** Expiry and callback start are ordered by the same lock. The callback always runs outside it. */
internal class MainThreadDelivery(
    private val post: (Runnable) -> Boolean,
    private val nowNanos: () -> Long = System::nanoTime,
    private val timeoutNanos: Long = TimeUnit.SECONDS.toNanos(3),
) {
    fun deliver(callback: () -> Boolean): DeliveryOutcome {
        val delivery = Attempt(nowNanos() + timeoutNanos, nowNanos, callback)
        if (post(delivery)) delivery.await()
        return delivery.outcomeOrRevoke()
    }

    private class Attempt(
        private val deadline: Long,
        private val now: () -> Long,
        private var callback: (() -> Boolean)?,
    ) : Runnable {
        private val finished = CountDownLatch(1)
        private var outcome: DeliveryOutcome? = null

        override fun run() {
            val work = synchronized(this) {
                val work = callback ?: return
                if (deadline - now() <= 0L) {
                    outcomeOrRevoke()
                    return
                }
                callback = null
                outcome = DeliveryOutcome.Processing
                work
            }
            var accepted = false
            try {
                accepted = work()
            } catch (_: Exception) {
                // Report callback rejection to the HTTP caller.
            } finally {
                synchronized(this) { outcome = if (accepted) DeliveryOutcome.Accepted else DeliveryOutcome.Rejected }
                finished.countDown()
            }
        }

        fun await() {
            try {
                val remaining = deadline - now()
                if (remaining > 0) finished.await(remaining, TimeUnit.NANOSECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }

        @Synchronized fun outcomeOrRevoke(): DeliveryOutcome {
            outcome?.let { return it }
            callback = null
            finished.countDown()
            return DeliveryOutcome.Unavailable.also { outcome = it }
        }
    }
}
