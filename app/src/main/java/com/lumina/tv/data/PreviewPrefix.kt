package com.lumina.tv.data

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer

data class VideoSourceProbeResult(
    val valid: Boolean?,
    val statusCode: Int? = null,
    val contentType: String? = null,
    val prefix: String = "",
    val reason: String = "unknown",
    val etag: String? = null,
    val lastModified: String? = null,
    val length: String? = null,
    val isManifest: Boolean = false,
)

internal fun previewPrefixRequest(url: String, headers: Map<String, String>, ranged: Boolean = !url.contains(".m3u8", true)): Request =
    Request.Builder().url(url).header("User-Agent", LuminaUserAgent.VALUE).apply {
        if (ranged) header("Range", "bytes=0-511")
        headers.forEach { (name, value) -> header(name, value) }
    }.build()

/** Scoped to the active preview resolution. The HTTP client also binds redirect and credential policy. */
class PreviewPrefixObservation internal constructor(
    private val request: Request,
    private val client: OkHttpClient,
    private val result: VideoSourceProbeResult,
) {
    internal fun matching(url: String, headers: Map<String, String>, client: OkHttpClient?): VideoSourceProbeResult? {
        if (this.client !== client) return null
        val next = previewPrefixRequest(url, headers)
        return result.takeIf { request.url == next.url && request.headers.toMultimap() == next.headers.toMultimap() }
    }
}

internal fun Response.readVideoPrefix(): VideoSourceProbeResult {
    val contentType = header("Content-Type").orEmpty()
    val source = body?.source()
    val buffer = Buffer()
    if (source != null) {
        while (buffer.size < 512L) {
            val count = source.read(buffer, 512L - buffer.size)
            if (count == -1L) break
        }
    }
    val bytes = buffer.readByteArray()
    val snippet = bytes.toString(Charsets.UTF_8).take(60)
    val prefix = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trimStart().lowercase()
    val htmlOrJsonType = contentType.contains("text/html", true) ||
        contentType.contains("application/json", true)
    val textInvalid = prefix.startsWith("<!doctype") || prefix.startsWith("<html") ||
        prefix.startsWith("<a href") || prefix.startsWith("{")
    val hls = prefix.startsWith("#extm3u")
    val mp4 = bytes.indices.any { i -> i + 4 <= bytes.size &&
        bytes[i] == 'f'.code.toByte() && bytes[i + 1] == 't'.code.toByte() &&
        bytes[i + 2] == 'y'.code.toByte() && bytes[i + 3] == 'p'.code.toByte() }
    val mkv = bytes.indices.any { i -> i + 4 <= bytes.size &&
        bytes[i] == 0x1A.toByte() && bytes[i + 1] == 0x45.toByte() &&
        bytes[i + 2] == 0xDF.toByte() && bytes[i + 3] == 0xA3.toByte() }
    val videoContentType = contentType.startsWith("video/", true) ||
        contentType.startsWith("application/octet-stream", true)
    val valid = isSuccessful && !htmlOrJsonType && !textInvalid && (hls || mp4 || mkv || videoContentType)
    return VideoSourceProbeResult(
        valid = valid,
        isManifest = hls,
        statusCode = code,
        contentType = contentType,
        prefix = snippet,
        etag = header("ETag"),
        lastModified = header("Last-Modified"),
        length = header("Content-Range")?.substringAfterLast('/') ?: header("Content-Length"),
        reason = when {
            !isSuccessful -> "http"
            htmlOrJsonType || textInvalid -> "html"
            valid -> "valid"
            else -> "format"
        },
    )
}
