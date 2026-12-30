package com.lumina.tv.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal data class LibraryPageRequest(
    val viewId: String,
    val types: String,
    val sort: String,
    val order: String,
    val limit: Int,
    val start: Int,
    val revision: Long,
    val userId: String,
    val authRevision: Long,
    val countOnly: Boolean = false,
)

/** Owned by one authenticated client. Cancelling one subscriber leaves the others attached. */
internal class LibraryRequests(private val scope: CoroutineScope) {
    private class Flight(val result: Deferred<ItemsPage>, var waiting: Int = 0)
    private val flights = mutableMapOf<LibraryPageRequest, Flight>()

    suspend fun fetch(key: LibraryPageRequest, request: suspend () -> ItemsPage): ItemsPage =
        checkNotNull(subscribe(key, request))

    suspend fun joinIfRunning(key: LibraryPageRequest): ItemsPage? = subscribe(key, null)

    private suspend fun subscribe(key: LibraryPageRequest, request: (suspend () -> ItemsPage)?): ItemsPage? {
        currentCoroutineContext().ensureActive()
        val flight = synchronized(flights) {
            flights.getOrPut(key) {
                if (request == null) return null
                Flight(scope.async(start = CoroutineStart.LAZY) { request() })
            }.also { it.waiting++ }
        }
        return try {
            flight.result.await()
        } finally {
            val last = synchronized(flights) {
                (--flight.waiting == 0) && flights.remove(key, flight)
            }
            if (last) flight.result.cancel()
        }
    }
}
