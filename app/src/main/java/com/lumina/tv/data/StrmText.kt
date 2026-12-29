package com.lumina.tv.data

import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer

internal const val STRM_BYTES = 64 * 1024
internal const val STRM_LINE_BYTES = 16 * 1024

/** readCancellable closes the response on all exits. Options may follow the URL. */
internal fun Response.readStrmText(): String {
    if (!isSuccessful) throw EmbyException("STRM HTTP $code", code)
    val content = body ?: throw EmbyException("STRM 响应为空")
    val source = content.source()
    val bytes = Buffer()
    val chunk = ByteArray(4096)
    var column = 0
    while (true) {
        val remaining = minOf(STRM_BYTES - bytes.size.toInt(), STRM_LINE_BYTES - column)
        val count = source.read(chunk, 0, minOf(chunk.size, remaining + 1))
        if (count < 0) break
        if (bytes.size + count > STRM_BYTES) throw EmbyException("STRM 文件超过 64 KiB")
        for (index in 0 until count) {
            when (chunk[index].toInt()) {
                10, 13 -> column = 0
                else -> if (++column > STRM_LINE_BYTES) throw EmbyException("STRM 单行超过 16 KiB")
            }
        }
        bytes.write(chunk, 0, count)
    }
    return bytes.asResponseBody(content.contentType(), bytes.size).string()
}
