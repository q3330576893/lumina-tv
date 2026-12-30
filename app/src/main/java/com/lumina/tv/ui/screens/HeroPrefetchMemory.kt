package com.lumina.tv.ui.screens

import com.lumina.tv.ui.components.MediaImageSize
import java.util.IdentityHashMap
import kotlin.math.sqrt

internal data class HeroAllocation(val identity: Any, val bytes: Long)

internal class HeroPrefetchMemory<Frame : Any>(
    private val maxSize: MediaImageSize,
    private val lowMemory: Boolean,
    private val heapHeadroom: () -> Long,
    private val displayed: () -> Collection<Frame>,
    private val allocation: (Frame) -> HeroAllocation,
) {
    private val mib = 1024L * 1024
    private val limit = if (lowMemory) 8 * mib else 44 * mib
    private val fullFrame = 4L * maxSize.width * maxSize.height

    private fun liveBytes(ready: Collection<Frame>, extra: Frame? = null): Long {
        val seen = IdentityHashMap<Any, Long>()
        fun add(frame: Frame) {
            val (identity, bytes) = allocation(frame)
            seen[identity] = maxOf(seen[identity] ?: 0, bytes)
        }
        displayed().forEach(::add)
        ready.forEach(::add)
        extra?.let(::add)
        return seen.values.sum()
    }

    // Headroom already reflects live heap allocations, so only new work is charged to it.
    private fun freeBytes(retained: Long) = minOf(limit - retained, heapHeadroom() / 3).coerceAtLeast(0)

    fun canPrefetch(ready: Collection<Frame>, inFlight: Int): Boolean =
        !lowMemory && freeBytes(liveBytes(ready)) >= fullFrame * (inFlight + 1)

    fun canRetain(ready: Collection<Frame>, frame: Frame): Boolean = liveBytes(ready, frame) <= limit

    fun requestSize(): MediaImageSize {
        val bytes = freeBytes(liveBytes(emptyList())).coerceAtLeast(256 * 1024L)
        if (bytes >= fullFrame) return maxSize
        val scale = sqrt(bytes.toDouble() / fullFrame)
        return MediaImageSize((maxSize.width * scale).toInt().coerceAtLeast(1),
            (maxSize.height * scale).toInt().coerceAtLeast(1))
    }
}
