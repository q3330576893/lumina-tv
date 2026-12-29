package com.lumina.tv

import com.lumina.tv.data.*
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.GzipSink
import okio.GzipSource
import okio.buffer
import org.json.JSONArray
import org.json.JSONObject

internal object BoundedJsonChecks {
    private fun response(source: BufferedSource, status: Int = 200) = Response.Builder()
        .request(Request.Builder().url("http://localhost/").build()).protocol(Protocol.HTTP_1_1)
        .code(status).message("test").body(source.asResponseBody()).build()

    fun run() {
        val page = Buffer().writeUtf8("token=private" + "x".repeat(50000))
        val size = page.size
        response(page, 500).use { check("已省略" in it.readJsonText()) }
        check(size - page.size == ERROR_LIMIT + 1)
        val exact = Buffer().write(ByteArray(JSON_LIMIT.toInt() - 3) { 32 }).writeUtf8("集")
        response(exact).use { check(it.readJsonText().endsWith("集")) }
        val compressed = Buffer()
        GzipSink(compressed).buffer().use {
            it.writeUtf8("{}").write(ByteArray(JSON_LIMIT.toInt() - 4) { 32 }).writeUtf8("集")
        }
        check(runCatching {
            response(GzipSource(compressed).buffer()).use { it.readJsonText() }
        }.exceptionOrNull() is JsonLimitExceeded)
        val cancelled = object : okio.ForwardingSource(Buffer()) {
            override fun read(sink: Buffer, byteCount: Long): Long = throw CancellationException()
        }
        check(runCatching { response(cancelled.buffer()).use { it.readJsonText() } }
            .exceptionOrNull() is CancellationException)

        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                val start = session.parameters.getValue("StartIndex").single().toInt()
                val limit = session.parameters.getValue("Limit").single().toInt()
                val season = session.parameters.getValue("SeasonId").single()
                if (season == "huge" && limit > 50) {
                    return newChunkedResponse(Response.Status.OK, "application/json",
                        ByteArray(JSON_LIMIT.toInt() + 1).inputStream())
                }
                val rows = JSONArray()
                val offset = if (season == "stuck") 0 else start
                for (id in offset until minOf(257, offset + limit)) {
                    rows.put(JSONObject().put("Id", "e$id").put("Type", "Episode"))
                }
                return newFixedLengthResponse(Response.Status.OK, "application/json",
                    JSONObject().put("Items", rows).put("TotalRecordCount", 257).toString())
            }
        }
        server.start()
        try {
            val client = EmbyClient("http://127.0.0.1:${server.listeningPort}", userId = "fixture")
            runBlocking {
                check(client.getEpisodes("series", "huge").map { it.id } == (0..256).map { "e$it" })
                check(runCatching { client.getEpisodes("series", "stuck") }.exceptionOrNull() is EmbyException)
            }
        } finally {
            server.stop()
        }
    }
}
