package com.lumina.tv.data

import java.io.IOException
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONException
import org.json.JSONTokener

/** Rewrite only explicit Emby playback endpoints; every other URL is an opaque signed value. */
internal fun negotiatedPlaybackUrl(
    baseUrl: String,
    target: String,
    contentStartMs: Long,
    audioIndex: Int?,
    sessionId: String?,
    removeSubtitles: Boolean,
): String {
    if (!isSameOrigin(baseUrl, target)) return target
    val path = runCatching { java.net.URI(target).rawPath }.getOrNull() ?: return target
    val basePath = runCatching { java.net.URI(baseUrl).rawPath.orEmpty().trimEnd('/') }.getOrNull() ?: return target
    if (!path.startsWith("$basePath/")) return target
    val relativePath = path.removePrefix(basePath)
    if (!Regex("(?i)/(?:emby/)?videos/[a-z0-9_-]+/(?:master\\.m3u8|main\\.m3u8|stream(?:\\.[a-z0-9]+)?)")
            .matches(relativePath)) return target

    val replaced = setOf("starttimeticks", "audiostreamindex", "playsessionid") +
        if (removeSubtitles) setOf("subtitlestreamindex", "subtitlemethod") else emptySet()
    val fragment = target.indexOf('#').let { if (it < 0) target.length else it }
    val query = target.indexOf('?').takeIf { it in 0 until fragment }
    val prefix = target.substring(0, query ?: fragment)
    // Decode only names to identify our parameters. Keep every retained component byte-for-byte,
    // including interleaved duplicates, empty values, escape case and '+' versus '%20'.
    val parameters = if (query == null) mutableListOf() else
        target.substring(query + 1, fragment).split('&').filterNot { component ->
            val name = runCatching { java.net.URLDecoder.decode(component.substringBefore('='), "UTF-8") }.getOrNull()
            name?.lowercase(java.util.Locale.ROOT) in replaced
        }.toMutableList()
    parameters += "StartTimeTicks=" + Math.multiplyExact(contentStartMs.coerceAtLeast(0L), 10_000L)
    audioIndex?.let { parameters += "AudioStreamIndex=$it" }
    sessionId?.let { parameters += "PlaySessionId=" + URLEncoder.encode(it, "UTF-8").replace("+", "%20") }
    return prefix + "?" + parameters.joinToString("&") + target.substring(fragment)
}

/** Validated BIF v0 index. Keep the file only; index arrays would escape the byte-cache bound. */
internal class BifIndex private constructor(
    private val bytes: ByteArray,
    private val count: Int,
    private val multiplier: Long,
) {
    val size: Int get() = bytes.size

    fun frameIndex(positionMs: Long): Int {
        var low = 0
        var high = count
        while (low < high) {
            val middle = low + (high - low) / 2
            if (uint(bytes, 64 + middle * 8) * multiplier <= positionMs) low = middle + 1 else high = middle
        }
        return (low - 1).coerceAtLeast(0)
    }

    fun frame(index: Int): ByteArray? {
        if (index !in 0 until count) return null
        val start = uint(bytes, 68 + index * 8).toInt()
        // Even the final JPEG ends at the mandatory sentinel offset, not at arbitrary file EOF.
        val end = uint(bytes, 76 + index * 8).toInt()
        if (end - start < 4 || bytes[start] != 0xFF.toByte() || bytes[start + 1] != 0xD8.toByte()) return null
        return bytes.copyOfRange(start, end)
    }

    companion object {
        private val MAGIC = byteArrayOf(0x89.toByte(), 0x42, 0x49, 0x46, 0x0D, 0x0A, 0x1A, 0x0A)
        private const val UINT_MAX = 0xFFFFFFFFL

        private fun uint(bytes: ByteArray, offset: Int): Long {
            if (offset < 0 || offset > bytes.size - 4) throw IOException("Truncated BIF integer")
            return (bytes[offset].toLong() and 0xFF) or
                ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
                ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
                ((bytes[offset + 3].toLong() and 0xFF) shl 24)
        }

        fun parse(bytes: ByteArray): BifIndex {
            if (bytes.size < 64 || !MAGIC.indices.all { bytes[it] == MAGIC[it] } || uint(bytes, 8) != 0L)
                throw IOException("Invalid BIF header or version")
            val count = uint(bytes, 12)
            val multiplier = uint(bytes, 16).let { if (it == 0L) 1_000L else it }
            val indexEnd = 64L + (count + 1L) * 8L
            if (count !in 1L..1_000_000L || indexEnd > bytes.size)
                throw IOException("Invalid or truncated BIF index")
            var previousTimestamp = -1L
            var previousOffset = indexEnd - 1L
            for (i in 0..count.toInt()) {
                val timestamp = uint(bytes, 64 + i * 8)
                val offset = uint(bytes, 68 + i * 8)
                if (offset < indexEnd || offset <= previousOffset || offset > bytes.size)
                    throw IOException("Invalid BIF unsigned offset")
                if (i == count.toInt()) {
                    if (timestamp != UINT_MAX) throw IOException("Missing BIF sentinel")
                } else {
                    if (timestamp == UINT_MAX || timestamp < previousTimestamp || timestamp > Long.MAX_VALUE / multiplier)
                        throw IOException("Invalid or overflowing BIF timestamp")
                    previousTimestamp = timestamp
                }
                previousOffset = offset
            }
            return BifIndex(bytes, count.toInt(), multiplier)
        }
    }
}

/** Latest accepts either an Items envelope or a root array, without changing request/fallback policy. */
internal fun parseLatestItemsResponse(body: String, onFailure: (String) -> Unit): JSONArray? {
    val root = try {
        JSONTokener(body).nextValue()
    } catch (_: JSONException) {
        onFailure(if (body.trimStart().startsWith("["))
            "HTTP 200 invalid response: top-level array parse failed"
        else "HTTP 200 invalid response: malformed JSON (expected Items object or top-level array)")
        return null
    }
    val items = (root as? JSONObject)?.optJSONArray("Items") ?: root as? JSONArray
    if (items == null) onFailure("HTTP 200 invalid response: missing Items and no top-level array")
    return items
}

