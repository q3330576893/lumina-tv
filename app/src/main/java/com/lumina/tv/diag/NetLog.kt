package com.lumina.tv.diag

import com.lumina.tv.AppRuntime
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.util.ArrayDeque

data class NetRecord(val at: Long, val method: String, val path: String, val ms: Long, val code: Int?, val error: String?)
data class PageRecord(val at: Long, val name: String)

object NetLog {
    private val records = ArrayDeque<NetRecord>()
    @Synchronized fun add(at: Long, method: String, url: String, ms: Long, code: Int?, error: String?) {
        val path = runCatching { URI(url).rawPath }.getOrNull().orEmpty().ifBlank { "/" }
        records.addLast(NetRecord(at, LogRedactor.redact(method), LogRedactor.redact(path), ms, code,
            error?.let(LogRedactor::redact)?.take(120)))
        while (records.size > 30) records.removeFirst()
        val record = records.last
        AppLog.add("net at=${record.at} ${record.method} ${record.path} ms=${record.ms} code=${record.code} error=${record.error}")
    }
    @Synchronized private fun recentRequests() = JSONArray().apply {
        records.forEach { put(JSONObject().put("at", it.at).put("method", it.method).put("path", it.path).put("ms", it.ms).put("code", it.code).put("error", it.error)) }
    }

    fun tail(): String = recentRequests().toString(2)

    fun exportJson(): String {
        val stats = AppRuntime.streamCacheStats()
        return JSONObject()
            .put("proxyEnabled", AppRuntime.prefs?.streamProxyEnabled == true)
            .put("bytesFromCache", stats?.bytesFromCache ?: 0L)
            .put("bytesFromUpstream", stats?.bytesFromUpstream ?: 0L)
            .put("hitCount", stats?.hitCount ?: 0L)
            .put("missCount", stats?.missCount ?: 0L)
            .put("records", recentRequests())
            .toString(2)
    }
}

object PageLog {
    private val records = ArrayDeque<PageRecord>()
    @Synchronized fun add(name: String) {
        records.addLast(PageRecord(System.currentTimeMillis(), LogRedactor.redact(name).take(300)))
        while (records.size > 20) records.removeFirst()
        AppLog.add("page ${records.last.name}")
    }
    @Synchronized fun tail(): String = records.joinToString("\n") { "${it.at}\t${it.name}" }
}
