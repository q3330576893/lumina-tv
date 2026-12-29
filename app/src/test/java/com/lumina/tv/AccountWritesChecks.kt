package com.lumina.tv

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

internal object AccountWritesChecks {
    fun run() {
        Executors.newSingleThreadExecutor { Thread(it, "account-test-main") }.asCoroutineDispatcher().use { main ->
            Executors.newSingleThreadExecutor { Thread(it, "account-test-io") }.asCoroutineDispatcher().use { io ->
                runBlocking {
                    val serial = SerialAccountWrites(main, io)
                    val entered = CountDownLatch(1)
                    val release = CountDownLatch(1)
                    var identity = "old"
                    val first = launch {
                        serial.run(
                            accept = { Thread.currentThread().name == "account-test-main" && identity == "old" },
                            persist = {
                                check(Thread.currentThread().name == "account-test-io")
                                entered.countDown()
                                check(release.await(5, TimeUnit.SECONDS))
                                "durable"
                            },
                            publish = {
                                check(Thread.currentThread().name == "account-test-main")
                                identity = it
                            },
                        )
                    }
                    withContext(kotlinx.coroutines.Dispatchers.IO) { check(entered.await(5, TimeUnit.SECONDS)) }
                    val stale = launch {
                        check(serial.run(
                            accept = { identity == "old" },
                            persist = { error("Stale queued action must not reach storage") },
                            publish = { error("Stale queued action must not publish") },
                        ) == null)
                    }
                    val cancelled = launch {
                        serial.run({ true }, { error("Cancelled queued action must not write") }, {})
                    }
                    cancelled.cancelAndJoin()
                    first.cancel()
                    release.countDown()
                    first.join()
                    stale.join()
                    check(identity == "durable")
                }
            }
        }
    }
}
