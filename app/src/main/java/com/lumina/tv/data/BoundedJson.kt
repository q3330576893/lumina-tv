package com.lumina.tv.data

import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer

internal const val JSON_LIMIT = 8L * 1024 * 1024
internal const val ERROR_LIMIT = 4L * 1024
internal class JsonLimitExceeded : Exception("服务器返回的数据超过读取上限")

/** The caller owns the response. Count decoded bytes, including for chunked/gzip bodies. */
internal fun Response.readJsonText(): String {
    val limit = if (isSuccessful) JSON_LIMIT else ERROR_LIMIT
    val content = body ?: return ""
    val source = content.source()
    val bytes = Buffer()
    while (bytes.size <= limit) {
        if (source.read(bytes, minOf(8192L, limit + 1 - bytes.size)) == -1L) {
            // Preserve OkHttp charset and BOM handling on the bounded, complete body.
            return bytes.asResponseBody(content.contentType(), bytes.size).string()
        }
    }
    if (isSuccessful) throw JsonLimitExceeded()
    // Never echo a cut credential or part of an HTML error page.
    return "错误响应过长，已省略"
}
