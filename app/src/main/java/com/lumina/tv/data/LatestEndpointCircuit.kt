package com.lumina.tv.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Client/session-owned failure budget. No response or in-flight result is retained. */
internal class LatestEndpointCircuit {
    private val mutex = Mutex()
    private var serverFailures = 0

    suspend fun <T> request(block: suspend () -> T): T? = mutex.withLock {
        if (serverFailures > RETRY_LIMIT) return@withLock null
        try {
            block()
        } catch (failure: EmbyException) {
            if (failure.httpStatus !in 500..599) throw failure
            serverFailures++
            null
        }
    }

    companion object {
        const val RETRY_LIMIT = 1
    }
}
