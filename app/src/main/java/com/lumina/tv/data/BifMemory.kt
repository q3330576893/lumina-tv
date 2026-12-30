package com.lumina.tv.data

import java.io.EOFException
import java.io.IOException
import java.io.InputStream

data class BifMemoryBudget internal constructor(val fileBytes: Int, val cacheBytes: Long) {
    companion object {
        private const val MIB = 1024 * 1024
        internal fun forDevice(heapBytes: Long, lowMemory: Boolean): BifMemoryBudget {
            val budget = when {
                lowMemory || heapBytes < 192L * MIB -> 8L * MIB
                heapBytes < 384L * MIB -> 24L * MIB
                else -> 48L * MIB
            }.coerceAtMost((heapBytes / 8).coerceAtLeast(2))
            return BifMemoryBudget(minOf(budget / 2, 16L * MIB).toInt(), budget)
        }
    }
}

internal fun InputStream.readBifBytes(length: Long, limit: Int): ByteArray {
    if (length > limit) throw IOException("BIF too large")
    fun fill(bytes: ByteArray): Int {
        var count = 0
        while (count < bytes.size) {
            val n = read(bytes, count, bytes.size - count)
            if (n < 0) break
            if (n == 0) throw IOException("BIF read made no progress")
            count += n
        }
        return count
    }
    if (length >= 0) {
        val bytes = ByteArray(length.toInt())
        if (fill(bytes) != bytes.size) throw EOFException("Truncated BIF")
        if (read() != -1) throw IOException("Invalid BIF length")
        return bytes
    }
    val chunks = ArrayList<ByteArray>()
    var size = 0
    while (size < limit) {
        val chunk = ByteArray(minOf(8192, limit - size))
        val count = fill(chunk)
        if (count != 0) chunks.add(chunk)
        size += count
        if (count < chunk.size) break
    }
    if (size == limit && read() != -1) throw IOException("BIF too large")
    return ByteArray(size).also { bytes ->
        var offset = 0
        for (chunk in chunks) {
            val count = minOf(chunk.size, size - offset)
            chunk.copyInto(bytes, offset, endIndex = count)
            offset += count
        }
    }
}

/** One budget for retained BIF buffers (including their in-place indices) and JPEG copies. */
internal class BifMemoryCache(private val budget: Long) {
    private val files = LinkedHashMap<String, BifIndex>(16, 0.75f, true)
    private val frames = LinkedHashMap<Pair<String, Int>, ByteArray>(24, 0.75f, true)
    private var bytes = 0L
    private var generation = 0L
    private var closed = false

    @Synchronized fun generation(): Long? = generation.takeUnless { closed }
    @Synchronized fun file(id: String): BifIndex? = files[id]
    @Synchronized fun file(id: String, file: BifIndex, expectedGeneration: Long) {
        if (closed || generation != expectedGeneration || file.size > budget) return
        removeFile(id)
        while (bytes + file.size > budget) {
            if (frames.isNotEmpty()) removeFrame(frames.keys.first())
            else removeFile(files.keys.first())
        }
        files[id] = file
        bytes += file.size
    }

    @Synchronized fun frame(id: String, file: BifIndex, index: Int): ByteArray? =
        frames[id to index].takeIf { files[id] === file }

    @Synchronized fun frame(id: String, file: BifIndex, index: Int, jpeg: ByteArray) {
        if (files[id] !== file || file.size + jpeg.size.toLong() > budget) return
        val key = id to index
        removeFrame(key)
        while (frames.isNotEmpty() && (frames.size >= 24 || bytes + jpeg.size > budget)) {
            removeFrame(frames.keys.first())
        }
        if (bytes + jpeg.size <= budget) {
            frames[key] = jpeg
            bytes += jpeg.size
        }
    }

    private fun removeFrame(key: Pair<String, Int>) {
        bytes -= frames.remove(key)?.size ?: 0
    }

    private fun removeFile(id: String) {
        bytes -= files.remove(id)?.size ?: 0
        frames.keys.filter { it.first == id }.forEach(::removeFrame)
    }

    @Synchronized fun clear(close: Boolean = false) {
        generation++
        closed = closed || close
        files.clear()
        frames.clear()
        bytes = 0
    }

    @Synchronized fun retainedBytes(): Long = bytes
}
