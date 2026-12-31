package com.lumina.tv

import com.lumina.tv.data.*

internal object PlaybackCacheTrimChecks {
    fun run() {
        val readers = CacheReaders(Any())
        readers.acquire()
        readers.acquire()
        readers.release()
        check(!readers.idle())
        readers.release()
        check(readers.idle())
        var free = 0L
        trimRegenerable({ free }, { free += 512 * MIB }, { error("Recovered") })
        trimRegenerable({ free }, { error("Enough space") }, { error("Enough space") })
        var order = ""
        trimRegenerable({ 0L }, { order += "preview" }, { order += "image" })
        check(order == "previewimage")
        val reads = IntArray(10_000)
        val removed = mutableListOf<Int>()
        trimPlaybackSpans(reads.indices.reversed().asSequence(), now = 10_000, maxAge = 1_000, limit = 1_000,
            space = { reads.size.toLong() - removed.size },
            modified = { id -> reads[id]++; id.toLong() },
            remove = { removed.add(it) })
        check(reads.all { it == 1 })
        check(removed.take(9_001) == (9_000 downTo 0).toList())
        check(removed.drop(9_001) == (9_001..9_299).toList())
        check(removed.toSet().size == removed.size && reads.size - removed.size == 700)

        removed.clear()
        trimPlaybackSpans(sequenceOf(1, 9_999), 10_000, 1_000, 0, { error("No size limit") },
            modified = { it.toLong() }, remove = { removed.add(it) })
        check(removed == listOf(1))
    }
}
