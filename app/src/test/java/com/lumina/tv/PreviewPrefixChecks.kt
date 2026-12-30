package com.lumina.tv

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.MediaSource
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import java.util.concurrent.atomic.AtomicInteger

internal object PreviewPrefixChecks {
    fun run() = runBlocking {
        val calls = AtomicInteger()
        val server = object : NanoHTTPD(0) {
            override fun serve(session: IHTTPSession): Response {
                calls.incrementAndGet()
                check(session.headers["range"] == "bytes=0-511")
                return when {
                    session.uri.contains("/valid/") -> newFixedLengthResponse(Response.Status.OK,
                        "application/vnd.apple.mpegurl", "\uFEFF#EXTM3U\n")
                    session.uri.endsWith(".m3u8") -> newFixedLengthResponse(Response.Status.OK,
                        "text/html", "<html>#EXTM3U</html>")
                    session.uri == "/direct" -> newFixedLengthResponse(Response.Status.PARTIAL_CONTENT,
                        "video/mp4", "video").apply {
                        addHeader("ETag", "version-1")
                        addHeader("Content-Range", "bytes 0-4/900")
                    }
                    else -> error("Unexpected preview request")
                }
            }
        }.apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
        val client = EmbyClient("http://127.0.0.1:${server.listeningPort}", userId = "user")
        try {
            val hls = client.resolveDetailPreviewUrl("valid", "s", "720p")
            check(hls.stage == "hls" && calls.get() == 1)
            val hlsUrl = checkNotNull(hls.url)
            check(hls.prefixObservation?.matching(hlsUrl, client.previewHeaders(hlsUrl), client.previewHttpClient) == null)

            val source = MediaSource("s", "s", "mp4", true, true, emptyList(), directStreamUrl = "/direct")
            val direct = client.resolveDetailPreviewUrl("invalid", "s", resolvedSource = source)
            check(direct.stage == "direct" && direct.failures == listOf("hls:not-m3u8") && calls.get() == 3)
            val url = checkNotNull(direct.url)
            val headers = client.previewHeaders(url, direct.requiredHttpHeaders)
            val obs = checkNotNull(direct.prefixObservation)
            val shared = checkNotNull(obs.matching(url, headers, client.previewHttpClient))
            check(shared.valid == true && shared.etag == "version-1" && shared.length == "900" && !shared.isManifest)
            check(obs.matching(url, headers + ("Range" to "bytes=0-99"), client.previewHttpClient) == null)
            check(obs.matching(url, emptyMap(), client.previewHttpClient) == null)
            check(obs.matching("$url?version=2", headers, client.previewHttpClient) == null)
            check(obs.matching(url, headers, OkHttpClient()) == null)
            check(calls.get() == 3)
        } finally {
            client.close()
            server.stop()
        }
    }
}
