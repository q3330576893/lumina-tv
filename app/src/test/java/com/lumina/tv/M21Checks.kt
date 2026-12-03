package com.lumina.tv

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.LuminaUserAgent
import com.lumina.tv.data.logSourceUserAgent
import com.lumina.tv.data.luminaUserAgentInterceptor
import com.lumina.tv.data.nativePlaybackHeaders
import com.lumina.tv.data.sourceUserAgent
import com.lumina.tv.diag.PageLog
import com.lumina.tv.player.B17HeaderBinding
import com.lumina.tv.player.applyMpvUserAgent
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File

object M21Checks {
    fun run() {
        // Keep the full production literal in exactly one file, while pinning its exact value here.
        check(LuminaUserAgent.VALUE == "LuminaTV" + "/AndroidTV")
        check(!Regex("""\d+\.\d+""").containsMatchIn(LuminaUserAgent.VALUE))
        println("M21 PASS exact fixed UA; no numeric version")

        val client = OkHttpClient.Builder().addInterceptor(luminaUserAgentInterceptor()).build()
        try {
            val default = capturedRequest(client, request().build())
            assertHeaders(default, LuminaUserAgent.VALUE)
            for (name in listOf("User-Agent", "user-agent", "uSeR-aGeNt")) {
                val explicit = capturedRequest(client, request().header(name, "Proxy-required-UA")
                    .header(LuminaUserAgent.VERSION_HEADER, "outdated-version").build())
                assertHeaders(explicit, "Proxy-required-UA")
            }
            println("M21 PASS OkHttp default UA/version; explicit UA preserved case-insensitively; version always current")
            sourceOverrides(client)
        } finally {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdownNow()
        }
        embyClients()
        mpvUserAgent()
        wiring()
        println("M21 PASS: fixed UA, version header, caller/source overrides and all request paths")
    }

    private fun request() = Request.Builder().url("https://m21.example.invalid/media")

    /** Exercise the installed application interceptors, with an in-memory terminal response. */
    private fun capturedRequest(client: OkHttpClient, request: Request): Request =
        client.newBuilder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body("".toResponseBody()).build()
        }.build().newCall(request).execute().use { it.request }

    private fun assertHeaders(request: Request, expectedUa: String) {
        check(request.headers.values("User-Agent") == listOf(expectedUa)) { "Expected exactly one effective UA" }
        check(request.headers.values(LuminaUserAgent.VERSION_HEADER) == listOf(BuildConfig.VERSION_NAME))
    }

    private fun sourceOverrides(client: OkHttpClient) {
        val emby = EmbyClient("https://m21.example.invalid")
        try {
            val parse = EmbyClient::class.java.getDeclaredMethod("parseStrmOptions", String::class.java)
                .apply { isAccessible = true }
            val sourceUa = "Source-private-UA"
            for (strm in listOf(
                "#EXTVLCOPT:HTTP-USER-AGENT=$sourceUa\n#EXTVLCOPT:HTTP-REFERRER=https://source.example.invalid/\nhttps://media.example.invalid/video",
                "#EXTHTTP:{\"uSeR-aGeNt\":\"$sourceUa\",\"Referer\":\"https://source.example.invalid/\"}\nhttps://media.example.invalid/video",
            )) {
                @Suppress("UNCHECKED_CAST")
                val headers = parse.invoke(emby, strm) as Map<String, String>
                check(headers.sourceUserAgent() == sourceUa)

                // Media3 1.7.1 adds source headers first, then appends the factory UA.
                // Its default must therefore be null for a source override to remain the only UA.
                val builder = request().apply { headers.forEach { (key, value) -> header(key, value) } }
                LuminaUserAgent.VALUE.takeIf { headers.sourceUserAgent() == null }
                    ?.let { builder.addHeader("User-Agent", it) }
                val effective = capturedRequest(client, builder.build())
                assertHeaders(effective, sourceUa)
                check(effective.header("Referer") == headers["Referer"])

                val native = nativePlaybackHeaders(headers + ("X-Emby-Authorization" to "test-only"))
                check(native.sourceUserAgent() == sourceUa && "X-Emby-Authorization" !in native)
                val binding = B17HeaderBinding()
                check(binding.apply(native).complete)
                check(binding.elements.count { it.substringBefore(':').equals("User-Agent", true) } == 1)
                check(binding.elements.any { it.substringAfter(':').trim() == sourceUa })

                val before = PageLog.tail().lineSequence().count { "ua source=source-override" in it }
                logSourceUserAgent(headers)
                val after = PageLog.tail()
                check(after.lineSequence().count { "ua source=source-override" in it } == before + 1)
                check(after.lineSequence().last().endsWith("ua source=source-override value=<redacted>"))
                check(sourceUa !in after)
            }
            val before = PageLog.tail()
            logSourceUserAgent(emptyMap())
            check(PageLog.tail() == before)
            check(emptyMap<String, String>().sourceUserAgent() == null)
            println("M21 PASS STRM VLC/EXTHTTP source UA is the sole final UA; Referer retained; mpv headers retained; one redacted log per target")
        } finally { emby.close() }
    }

    private fun embyClients() {
        val emby = EmbyClient("https://m21.example.invalid")
        val api = EmbyClient::class.java.getDeclaredField("http").apply { isAccessible = true }.get(emby) as OkHttpClient
        val clients = listOf(api, emby.previewHttpClient, emby.playbackHttpClient)
        try {
            for (client in clients) {
                assertHeaders(capturedRequest(client, request().build()), LuminaUserAgent.VALUE)
                assertHeaders(capturedRequest(client, request().header("user-agent", "Source-UA").build()), "Source-UA")
            }
            println("M21 PASS actual Emby API/preview/playback clients install the UA/version interceptor")
        } finally {
            emby.close()
            clients.forEach { it.connectionPool.evictAll(); it.dispatcher.executorService.shutdownNow() }
        }
    }

    private fun wiring() {
        val root = if (File("src/main").isDirectory) File(".") else File("app")
        fun source(path: String) = root.resolve("src/main/java/com/lumina/tv/$path.kt").readText()
        val app = source("LuminaApp")
        check(".addInterceptor(luminaUserAgentInterceptor(LuminaUserAgent.VALUE))" in app)
        check("cacheDir.resolve(\"img_cache\")" in app && ".maxSizeBytes(512L * 1024 * 1024)" in app)
        val emby = source("data/EmbyClient")
        check(emby.indexOf(".addInterceptor(luminaUserAgentInterceptor(LuminaUserAgent.VALUE))") < emby.indexOf("NetLog.add("))
        val screen = com.lumina.tv.playerScreenSource()
        check(".setUserAgent(LuminaUserAgent.VALUE.takeIf { target.headers.sourceUserAgent() == null })" in screen)
        check(".setDefaultRequestProperties(target.headers)" in screen)
        check(screen.substringAfter("val subtitleHttpFactory =").substringBefore("val optionalFactory =")
            .contains(".setUserAgent(LuminaUserAgent.VALUE)"))
        check(screen.split("logSourceUserAgent(target.headers)").size - 1 == 1)
        val preview = source("ui/components/DetailVideoBackground")
        check(".setUserAgent(LuminaUserAgent.VALUE.takeIf { requestHeaders.sourceUserAgent() == null })" in preview)
        check(".setDefaultRequestProperties(requestHeaders)" in preview && "PREVIEW_USER_AGENT" !in preview)
        val mpv = source("player/MpvPlayerController")
        check(mpv.indexOf("engine.setOptionString(\"user-agent\", LuminaUserAgent.VALUE)") < mpv.indexOf("engine.init()"))
        check("applyMpvUserAgent(requestHeaders.sourceUserAgent() ?: LuminaUserAgent.VALUE" in mpv)
        check("check(uaApplied)" in mpv)
        check("LuminaUserAgent.VERSION_HEADER to BuildConfig.VERSION_NAME" in mpv)
        for (path in listOf("data/TmdbClient", "data/MdblistClient", "ui/screens/settings/SettingsAbout", "player/PlaybackNetworkDiagnostics")) {
            check(".header(\"User-Agent\", LuminaUserAgent.VALUE)" in source(path))
        }
        println("M21 PASS Coil cache unchanged; video/subtitle/preview/probe/TMDB/MDBList/update/mpv UA wiring")
    }

    private fun mpvUserAgent() {
        for (ua in listOf(LuminaUserAgent.VALUE, "Source-private-UA")) {
            var actual: String? = null
            check(applyMpvUserAgent(ua, { key, value -> check(key == "user-agent"); actual = value },
                { _, _ -> error("Property readback succeeded") }, { actual }))
            check(actual == ua)
            actual = null
            check(applyMpvUserAgent(ua, { _, _ -> },
                { key, value -> check(key == "user-agent"); actual = value; 0 }, { actual }))
            check(!applyMpvUserAgent(ua, { _, _ -> }, { _, _ -> -5 }, { null }))
            check(!applyMpvUserAgent(ua, { _, _ -> }, { _, _ -> 0 }, { "ignored" }))
            check(!applyMpvUserAgent(ua, { _, _ -> error("binding failed") }, { _, _ -> -5 }, { null }))
        }
        println("M21 PASS mpv property readback; --user-agent option recovery; rejected/ignored setters fail before load")
    }
}
