package com.lumina.tv.data

import com.lumina.tv.BuildConfig
import com.lumina.tv.diag.PageLog
import okhttp3.Interceptor

/**
 * 唯一 UA 常量。永不包含版本号，服务器白名单只需匹配这一个串。
 * 版本信息走 X-LuminaTV-Version 请求头，不影响白名单。
 */
object LuminaUserAgent {
    const val VALUE = "LuminaTV/AndroidTV"
    const val VERSION_HEADER = "X-LuminaTV-Version"
}

internal fun luminaUserAgentInterceptor(defaultUserAgent: String = LuminaUserAgent.VALUE) = Interceptor { chain ->
    val request = chain.request()
    chain.proceed(request.newBuilder().apply {
        if (request.header("User-Agent") == null) header("User-Agent", defaultUserAgent)
        header(LuminaUserAgent.VERSION_HEADER, BuildConfig.VERSION_NAME)
    }.build())
}

/** Media3 appends its factory UA after source headers, so omit that default when overridden. */
internal fun Map<String, String>.sourceUserAgent(): String? =
    entries.firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }?.value

/** Call once when selecting a playback target, never for each segment/request. */
internal fun logSourceUserAgent(headers: Map<String, String>) {
    if (headers.sourceUserAgent() != null) PageLog.add("ua source=source-override value=<redacted>")
}
