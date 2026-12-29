package com.lumina.tv

import com.lumina.tv.pair.DeliveryOutcome
import com.lumina.tv.pair.MainThreadDelivery
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

internal object MainThreadDeliveryChecks {
    fun run() {
        // Leave the posted task queued until the caller's 3-second deadline has elapsed.
        var queued: Runnable? = null
        var calls = 0
        val blocked = MainThreadDelivery({ queued = it; true })
        check(blocked.deliver { calls++; true } == DeliveryOutcome.Unavailable)
        checkNotNull(queued).run()
        check(calls == 0)

        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val callbackDone = CountDownLatch(1)
        var worker: Thread? = null
        val active = MainThreadDelivery({ task ->
            worker = Thread(task, "delivery-callback").apply { start() }
            check(started.await(2, TimeUnit.SECONDS))
            true
        }, timeoutNanos = TimeUnit.SECONDS.toNanos(1))
        val caller = FutureTask {
            active.deliver {
                started.countDown()
                try { release.await(); true } finally { callbackDone.countDown() }
            }
        }
        Thread(caller, "delivery-caller").start()
        try {
            check(caller.get(4, TimeUnit.SECONDS) == DeliveryOutcome.Processing)
        } finally {
            release.countDown()
            worker?.join(2_000)
        }
        check(callbackDone.count == 0L)

        var now = 0L
        val expiredBeforeRun = MainThreadDelivery({ task -> now = 10; task.run(); true }, { now }, 10)
        check(expiredBeforeRun.deliver { error("Expired callback ran") } == DeliveryOutcome.Unavailable)
        val inline = MainThreadDelivery({ it.run(); it.run(); true })
        check(inline.deliver { calls++; true } == DeliveryOutcome.Accepted && calls == 1)
        check(inline.deliver { false } == DeliveryOutcome.Rejected)
        check(MainThreadDelivery({ false }).deliver { error("Rejected callback ran") } == DeliveryOutcome.Unavailable)
    }
}
