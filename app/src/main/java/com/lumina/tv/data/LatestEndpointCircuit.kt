package com.lumina.tv.data

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Session-owned endpoint state only. Never queue network work or share parameter-specific results. */
internal class LatestEndpointCircuit(
    private val cooldownMs: Long = 30_000L,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private var serverFailures = 0
    private var inFlight = 0
    private var openedAt: Long? = null

    suspend fun <T> request(block: suspend () -> T): T? {
        currentCoroutineContext().ensureActive()
        val probing = synchronized(this) {
            val opened = openedAt
            if (opened != null) {
                if (inFlight != 0 || nowMs() - opened < cooldownMs) return null
            } else if (serverFailures + inFlight > RETRY_LIMIT) {
                // Reserve failure slots before leaving the lock to bound concurrent 5xx bursts.
                return null
            }
            inFlight++
            opened != null
        }
        var success = false
        var serverError = false
        try {
            val result = block()
            currentCoroutineContext().ensureActive()
            success = true
            return result
        } catch (failure: EmbyException) {
            if (failure.httpStatus !in 500..599) throw failure
            serverError = true
            return null
        } finally {
            synchronized(this) {
                inFlight--
                if (success) {
                    serverFailures = 0
                    openedAt = null
                } else if (probing) {
                    // Even a cancelled probe must release its slot without inviting a retry burst.
                    openedAt = nowMs()
                } else if (serverError) {
                    serverFailures++
                    if (serverFailures > RETRY_LIMIT) openedAt = nowMs()
                }
            }
        }
    }

    companion object {
        const val RETRY_LIMIT = 1
    }
}
