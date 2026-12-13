package com.lumina.tv.player.net

/** A single byte range. A missing start denotes a suffix length. */
internal class StreamRange private constructor(private val start: Long?, private val end: Long?) {
    fun resolve(total: Long): LongRange? {
        if (total <= 0) return null
        if (start == null) {
            val count = requireNotNull(end)
            return (total - count.coerceAtMost(total)) until total
        }
        if (start >= total) return null
        if (end == null) return start until total
        return start..end.coerceAtMost(total - 1)
    }

    companion object {
        private val syntax = Regex("bytes=([0-9]*)-([0-9]*)", RegexOption.IGNORE_CASE)

        fun parse(value: String): StreamRange? {
            val (left, right) = syntax.matchEntire(value)?.destructured ?: return null
            if (left.isEmpty()) {
                val count = right.toLongOrNull() ?: return null
                return if (count > 0) StreamRange(null, count) else null
            }
            val start = left.toLongOrNull() ?: return null
            if (right.isEmpty()) return StreamRange(start, null)
            val end = right.toLongOrNull() ?: return null
            return if (start <= end) StreamRange(start, end) else null
        }
    }
}
