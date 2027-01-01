package com.lumina.tv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A failed request can still supply usable partial data (e.g. a missing logo). */
internal data class MetadataResult<T>(val value: T?, val failed: Boolean = false, val cacheHit: Boolean = false)

/** Bounds successful values and misses separately; cache hits refresh recency, not the miss TTL. */
internal class NullableRequestCache<T : Any>(
    private val missTtlMs: Long,
    private val maxEntries: Int,
    private val successTtlMs: Long = 300_000L,
    private val failureTtlMs: Long = 5_000L,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    init {
        require(successTtlMs >= 0 && failureTtlMs >= 0)
        require(maxEntries > 0) { "maxEntries must be positive" }
        require(missTtlMs >= 0L) { "missTtlMs must not be negative" }
    }

    private data class Entry<T>(val at: Long, val result: MetadataResult<T>, val ttl: Long)
    private val values = LinkedHashMap<String, Entry<T>>(16, 0.75f, true)
    private val misses = LinkedHashMap<String, Entry<T>>(16, 0.75f, true)
    private val inFlight = HashMap<String, CompletableDeferred<Unit>>()

    suspend fun getOrLoad(key: String, load: suspend () -> T?): T? =
        getResult(key) { MetadataResult(load()) }.value

    suspend fun getResult(key: String, load: suspend () -> MetadataResult<T>): MetadataResult<T> {
        while (true) {
            currentCoroutineContext().ensureActive()
            var owner = false
            val pending = synchronized(this) {
                val entry = values[key] ?: misses[key]
                if (entry != null) {
                    if (tmdbExternalCacheIsFresh(entry.at, nowMs(), entry.ttl)) return entry.result.copy(cacheHit = true)
                    values.remove(key)
                    misses.remove(key)
                }
                inFlight.getOrPut(key) {
                    owner = true
                    CompletableDeferred()
                }
            }
            if (!owner) {
                pending.await()
                continue
            }
            try {
                val result = load()
                currentCoroutineContext().ensureActive()
                synchronized(this) {
                    val now = nowMs()
                    val ttl = when {
                        result.failed -> failureTtlMs
                        result.value == null -> missTtlMs
                        else -> successTtlMs
                    }
                    val entries = if (result.value == null) misses else values
                    if (entries.size >= maxEntries) {
                        entries.values.removeAll { !tmdbExternalCacheIsFresh(it.at, now, it.ttl) }
                    }
                    entries[key] = Entry(now, result, ttl)
                    trimToCapacity(entries)
                }
                return result
            } finally {
                synchronized(this) {
                    if (inFlight[key] === pending) inFlight.remove(key)
                }
                pending.complete(Unit)
            }
        }
    }

    private fun <V> trimToCapacity(entries: LinkedHashMap<String, V>) {
        val oldest = entries.entries.iterator()
        while (entries.size > maxEntries && oldest.hasNext()) {
            oldest.next()
            oldest.remove()
        }
    }
}
