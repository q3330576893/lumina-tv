package com.lumina.tv.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.EmptyCoroutineContext

/** Client-owned work lives only while at least one caller is awaiting it. */
internal class ItemsRequestDeduplicator<K, V>(
    private val windowMs: Long = 300L,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private class Entry<V>(val generation: Long) {
        lateinit var task: Deferred<V>
        var callers = 0
        var completedAt: Long? = null
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val entries = LinkedHashMap<K, Entry<V>>()
    private var generation = 0L
    private var closed = false

    suspend fun get(key: K, load: suspend () -> V): V {
        val context = currentCoroutineContext()
        context.ensureActive()
        val entry = synchronized(this) {
            if (closed) throw CancellationException("Items request cache is closed")
            val now = nowMs()
            entries.entries.removeAll { (_, value) ->
                value.callers == 0 && value.completedAt?.let { now - it >= windowMs } == true
            }
            val value = entries[key] ?: Entry<V>(generation).also { created ->
                created.task = scope.async(context[RequestDeadline] ?: EmptyCoroutineContext, start = CoroutineStart.LAZY) {
                    val result = load()
                    currentCoroutineContext().ensureActive()
                    synchronized(this@ItemsRequestDeduplicator) { created.completedAt = nowMs() }
                    result
                }
                entries[key] = created
            }
            value.callers++
            value
        }
        try {
            val result = entry.task.await()
            synchronized(this) {
                if (entry.generation != generation) throw CancellationException("Items requests invalidated")
            }
            return result
        } finally {
            synchronized(this) {
                entry.callers--
                if (entry.callers == 0 && (!entry.task.isCompleted || entry.task.isCancelled)) {
                    if (entries[key] === entry) entries.remove(key)
                    entry.task.cancel() // readCancellable propagates this to OkHttp Call.cancel().
                }
                if (entries.size > 64) {
                    val iterator = entries.entries.iterator()
                    while (entries.size > 64 && iterator.hasNext()) {
                        if (iterator.next().value.callers == 0) iterator.remove()
                    }
                }
            }
        }
    }

    /** Reusable invalidation: retire completed results and cancel every shared in-flight load. */
    @Synchronized fun clear() {
        generation++
        val retired = entries.values.toList()
        entries.clear()
        retired.forEach { it.task.cancel() }
    }

    @Synchronized fun close() {
        closed = true
        clear()
        scope.cancel()
    }
}
