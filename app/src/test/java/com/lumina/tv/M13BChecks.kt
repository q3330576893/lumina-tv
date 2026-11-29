package com.lumina.tv

import android.view.Display
import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.player.MpvRenderDiagnostics
import com.lumina.tv.player.applyMpvRenderOption
import com.lumina.tv.player.mpvRenderDiagnostic
import com.lumina.tv.player.mpvStartupOptions
import org.json.JSONObject
import java.io.File
import java.util.Collections
import java.util.zip.ZipFile
import kotlin.concurrent.thread

/** Exercises the production rendering policy without requiring an Android device or libmpv. */
object M13BChecks {
    @JvmStatic fun main(args: Array<String>) {
        startupOptions()
        hdrPolicy()
        rejectedSettings()
        fallbackDiagnostics()
        missingReadback()
        exportedMeta()
        productionWiring()
        println("M13B PASS: bt.2390 / 100 / gpu; HDR10+HLG matching; rejected settings contained; warning fallback once; actual readback; root meta.json archive round-trip")
    }

    private fun startupOptions() {
        val expectedKeys = listOf("config", "load-scripts", "ytdl", "load-auto-profiles", "terminal", "msg-level",
            "vo", "gpu-context", "tone-mapping", "hdr-compute-peak", "target-peak", "hwdec", "hwdec-codecs",
            "cache", "keep-open", "sub-scale", "audio-spdif", "demuxer-max-bytes", "demuxer-max-back-bytes", "dither-depth")
        for (software in listOf(false, true)) {
            val pairs = mpvStartupOptions(software, "dts,truehd")
            val options = pairs.toMap()
            check(pairs.map { it.first } == expectedKeys)
            check(options["tone-mapping"] == "bt.2390")
            check(options["target-peak"] == "100")
            check(options["vo"] == "gpu" && options["gpu-context"] == "android")
            check(options["hdr-compute-peak"] == "yes" && options["dither-depth"] == "auto")
            check(options["hwdec"] == if (software) "no" else "mediacodec")
            check(options["cache"] == "yes" && options["sub-scale"] == "1.0")
            check(options["audio-spdif"] == "dts,truehd")
            check(options["demuxer-max-bytes"] == "64MiB" && options["demuxer-max-back-bytes"] == "32MiB")
        }
    }

    private fun hdrPolicy() {
        val hdr10 = Display.HdrCapabilities.HDR_TYPE_HDR10
        val hlg = Display.HdrCapabilities.HDR_TYPE_HLG
        data class Case(val display: IntArray?, val gamma: String?, val hint: String)
        for (case in listOf(
            Case(intArrayOf(hdr10), "pq", "yes"),
            Case(intArrayOf(hdr10), "smpte2084", "yes"),
            Case(intArrayOf(hlg), "hlg", "yes"),
            Case(intArrayOf(hlg), "arib-std-b67", "yes"),
            Case(intArrayOf(hdr10), "hlg", "no"),
            Case(intArrayOf(hlg), "pq", "no"),
            Case(intArrayOf(), "pq", "no"),
            Case(null, "pq", "no"),
            Case(intArrayOf(hdr10, hlg), "bt.1886", "no"),
            Case(intArrayOf(hdr10, hlg), null, "no"),
        )) {
            val state = MpvRenderDiagnostics()
            val calls = mutableListOf<Pair<String, String>>()
            state.refresh({ key -> if (key == "video-params/gamma") case.gamma else null }, {})
            val setter: (String, String) -> Int = { key, value -> calls += key to value; 0 }
            check(state.applyHdrHint(case.display, setter, {}))
            check(calls == listOf("target-colorspace-hint" to case.hint))
            check(!state.applyHdrHint(case.display, setter, {}))
            check(calls.size == 1)
        }
        val state = MpvRenderDiagnostics()
        val calls = mutableListOf<String>()
        val setter: (String, String) -> Int = { _, value -> calls += value; 0 }
        state.refresh({ if (it == "video-params/gamma") "pq" else null }, {})
        state.applyHdrHint(intArrayOf(hdr10), setter, {})
        state.refresh({ if (it == "video-params/gamma") "bt.1886" else null }, {})
        state.applyHdrHint(intArrayOf(hdr10), setter, {})
        check(calls == listOf("yes", "no")) { "A subsequent SDR format must clear the HDR hint" }
    }

    private fun rejectedSettings() {
        for (failure in listOf<(String, String) -> Int>(
            { _, _ -> -8 },
            { _, _ -> throw IllegalArgumentException("unsupported render option") },
            { _, _ -> throw UnsatisfiedLinkError("injected native option failure") },
        )) {
            val logs = mutableListOf<String>()
            check(!applyMpvRenderOption("target-colorspace-hint", "yes", failure, logs::add))
            check(logs.single().contains("rejected="))
            val state = MpvRenderDiagnostics()
            state.refresh({ if (it == "video-params/gamma") "pq" else null }, {})
            val calls = mutableListOf<String>()
            state.applyHdrHint(intArrayOf(Display.HdrCapabilities.HDR_TYPE_HDR10), { key, value ->
                calls += value
                if (value == "yes") failure(key, value) else 0
            }, logs::add)
            check(calls == listOf("yes", "no"))
        }
    }

    private fun fallbackDiagnostics() {
        val state = MpvRenderDiagnostics()
        val properties = mapOf("options/tone-mapping" to "bt.2446a", "current-vo" to "gpu",
            "video-params/primaries" to "bt.2020", "video-params/gamma" to "pq",
            "video-params/colormatrix" to "bt.2020-ncl", "video-params/sig-peak" to "10.0")
        val propertyLogs = mutableListOf<String>()
        state.refresh(properties::get, propertyLogs::add)
        for (key in properties.keys) check("property $key=${properties[key]}" in propertyLogs)
        val logs = Collections.synchronizedList(mutableListOf<String>())
        check(!state.recordLog("unrelated warning", logs::add))
        val warning = "vo/gpu/30 Tone mapping curve unsupported by vo_gpu, falling back."
        val workers = List(8) { thread { repeat(32) { state.recordLog(warning, logs::add) } } }
        workers.forEach(Thread::join)
        check(logs.single() == "mpv toneMapping=fallback curve=bt.2446a")
        val json = mpvRenderDiagnostic(state.snapshot())
        check(json.getBoolean("toneMappingFallback"))
        check(json.getString("toneMapping") == "bt.2446a") { "Diagnostics must report readback, not the requested bt.2390" }
        check(json.getString("vo") == "gpu")
        check(json.getJSONObject("videoParams").getString("sigPeak") == "10.0")
        state.refresh({ null }, {})
        check(mpvRenderDiagnostic(state.snapshot()).getBoolean("toneMappingFallback")) {
            "A missing readback must not erase a fallback already observed on this load"
        }
        check(!mpvRenderDiagnostic(MpvRenderDiagnostics().snapshot()).getBoolean("toneMappingFallback"))
        val next = MpvRenderDiagnostics()
        next.refresh(properties::get, {})
        check(next.recordLog(warning.lowercase(), {})) { "A subsequent load must record its own fallback" }
    }

    private fun missingReadback() {
        val state = MpvRenderDiagnostics()
        state.refresh({ "old-value" }, {})
        state.refresh({ if (it == "current-vo") throw IllegalStateException("injected read failure") else null }, {})
        val json = mpvRenderDiagnostic(state.snapshot())
        check(json.isNull("toneMapping") && json.isNull("vo") && json.isNull("targetPeak"))
        val video = json.getJSONObject("videoParams")
        listOf("primaries", "gamma", "colormatrix", "sigPeak").forEach { check(video.has(it) && video.isNull(it)) }
        val missing = mpvRenderDiagnostic(emptyMap())
        check(missing.has("toneMappingFallback") && missing.isNull("toneMappingFallback"))
    }

    private fun exportedMeta() {
        val active = MpvRenderDiagnostics()
        active.refresh(mapOf("options/tone-mapping" to "bt.2390", "current-vo" to "gpu",
            "options/target-peak" to "100", "options/hdr-compute-peak" to "yes",
            "options/target-colorspace-hint" to "no", "options/dither-depth" to "auto",
            "video-params/primaries" to "bt.2020", "video-params/gamma" to "pq",
            "video-params/colormatrix" to "bt.2020-ncl", "video-params/sig-peak" to "10.0")::get, {})
        val normal = mpvRenderDiagnostic(active.snapshot())
        // Simulate a device that did not accept the requested startup curve.
        active.refresh({ key -> when (key) {
            "options/tone-mapping" -> "bt.2446a"
            "current-vo" -> "gpu"
            else -> null
        } }, {})
        active.recordLog("Tone mapping curve unsupported by vo_gpu, falling back.", {})
        val fallback = mpvRenderDiagnostic(active.snapshot())
        val cases = listOf(null, mpvRenderDiagnostic(emptyMap()), normal, fallback)
        for (rendering in cases) {
            val meta = DiagExporter.withMpvRendering(JSONObject()
                .put("outcome", "render-check")
                .put("engine", JSONObject().put("retained", true))
                .put("mpv", JSONObject().put("stale", true)), rendering)
            val archive = File.createTempFile("m13b-render-meta-", ".zip")
            try {
                DiagExporter.writeArchive(archive, mapOf("meta.json" to meta.toString())) { _, _ -> }
                ZipFile(archive).use { zip ->
                    val exported = JSONObject(zip.getInputStream(zip.getEntry("meta.json"))
                        .bufferedReader(Charsets.UTF_8).use { it.readText() })
                    check(exported.getString("outcome") == "render-check")
                    check(exported.getJSONObject("engine").getBoolean("retained"))
                    val mpv = exported.getJSONObject("mpv")
                    check(!mpv.has("stale"))
                    val expected = rendering ?: mpvRenderDiagnostic(emptyMap())
                    listOf("toneMapping", "vo", "toneMappingFallback", "targetPeak", "hdrComputePeak",
                        "targetColorspaceHint", "ditherDepth").forEach { check(mpv.get(it) == expected.get(it)) }
                    val video = mpv.getJSONObject("videoParams")
                    val expectedVideo = expected.getJSONObject("videoParams")
                    listOf("primaries", "gamma", "colormatrix", "sigPeak").forEach {
                        check(video.get(it) == expectedVideo.get(it))
                    }
                    if (rendering == null || rendering.isNull("toneMappingFallback")) {
                        listOf("toneMapping", "vo", "toneMappingFallback").forEach {
                            check(mpv.has(it) && mpv.isNull(it))
                        }
                    } else {
                        check(mpv.get("toneMappingFallback") is Boolean)
                        check(mpv.getString("vo") == "gpu")
                        check(mpv.getString("toneMapping") ==
                            if (mpv.getBoolean("toneMappingFallback")) "bt.2446a" else "bt.2390")
                    }
                }
            } finally { archive.delete() }
        }
        println("M13B.meta PASS: missing/stale=null, current=false, fallback=true; actual curve and color fields survive ZIP export")
    }

    private fun productionWiring() {
        val source = File("src/main/java/com/lumina/tv/player/MpvPlayerController.kt").readText()
        val callback = source.substringAfter("override fun logMessage(").substringBefore("private val appContext")
        check(callback.indexOf("renderDiagnostics.recordLog(text)") in 0 until callback.indexOf("if (!isMpvErrorLogLevel(level))"))
        check("PageLog.add(message)" in callback && "persistSessionState()" in callback)
        check("mpvStartupOptions(software, audioSpdifCodecs).forEach" in source)
        val events = source.substringAfter("private fun handleEvent(")
        check("refreshRenderDiagnostics(load, configureHdr = true)" in events)
        check("readDisplayHdrTypes(appContext)" in source && "supportsContentHdr(supportedHdrTypes" in source)
        val snapshot = source.substringAfter("fun diagnosticRendering(").substringBefore("fun diagnosticReadback(")
        check("isActive(it) && it.identity == identity" in snapshot)
        val payload = File("src/main/java/com/lumina/tv/ui/screens/PlayerDiagnostics.kt").readText()
        check("if (load.current && activeEngine == \"mpv\")" in payload)
        check("mpvBackend?.diagnosticRendering(playbackDiagnostics.identity)" in payload)
        check("DiagExporter.baseMeta(context, outcome, mpvRendering)" in payload)
        val exporter = File("src/main/java/com/lumina/tv/diag/DiagExporter.kt").readText()
        check("return withMpvRendering(JSONObject(), mpvRendering)" in exporter)
    }
}
