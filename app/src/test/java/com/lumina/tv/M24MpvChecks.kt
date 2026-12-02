package com.lumina.tv

import com.lumina.tv.player.MpvSubtitleMargins
import com.lumina.tv.player.mpvSubtitleMarginOptions
import java.io.File

internal object M24MpvChecks {
    fun run() {
        for ((density, expected) in listOf(
            0.75f to (36 to 20), 1f to (48 to 27), 1.5f to (72 to 41),
            2f to (96 to 54), 2.625f to (126 to 71), 3f to (144 to 81),
        )) {
            check(mpvSubtitleMarginOptions(density) == mapOf(
                "sub-margin-x" to expected.first.toString(), "sub-margin-y" to expected.second.toString(),
            ))
        }
        val state = linkedMapOf("sub-margin-x" to "25", "sub-margin-y" to "22", "sub-pos" to "83")
        val writes = mutableListOf<Pair<String, String>>()
        val policy = MpvSubtitleMargins()
        val setter: (String, String) -> Int = { key, value -> writes += key to value; state[key] = value; 0 }
        check(policy.apply(mpvSubtitleMarginOptions(1f), state::get, setter) { error("Supported options") })
        check(writes == listOf("sub-margin-x" to "48", "sub-margin-y" to "27", "sub-pos" to "83"))
        // Reusing a controller must resample density and retain a changed subtitle position on next start.
        state["sub-pos"] = "91"
        check(policy.apply(mpvSubtitleMarginOptions(2f), state::get, setter) { error("Supported options") })
        check(state == mapOf("sub-margin-x" to "96", "sub-margin-y" to "54", "sub-pos" to "91"))
        println("M24-2 PASS density px: 0.75=36/20, 1=48/27, 1.5=72/41, 2=96/54, 2.625=126/71, 3=144/81; reload updates density and preserves sub-pos=83/91")

        // Native option APIs may reject with a code, throw, or be absent from the binding.
        for (failedName in listOf("sub-margin-x", "sub-margin-y", "sub-pos")) {
            for (failure in listOf("return-code", "exception", "linkage")) {
                val original = mapOf("sub-margin-x" to "25", "sub-margin-y" to "22", "sub-pos" to "83")
                val native = original.toMutableMap()
                var logs = 0
                var playbackContinued = 0
                val fallback = MpvSubtitleMargins()
                repeat(2) {
                    var rejected = false
                    check(!fallback.apply(mpvSubtitleMarginOptions(2f), native::get, { key, value ->
                        if (key == failedName && !rejected) {
                            rejected = true
                            when (failure) {
                                "exception" -> throw IllegalStateException("unsupported option")
                                "linkage" -> throw UnsatisfiedLinkError("missing binding")
                                else -> -8
                            }
                        } else { native[key] = value; 0 }
                    }) { logs++ })
                    playbackContinued++
                    check(native == original) { "Partial subtitle margins remained after $failedName/$failure" }
                }
                check(logs == 1 && playbackContinued == 2)
            }
        }
        for (missing in listOf("sub-margin-x", "sub-margin-y", "sub-pos")) {
            val fallback = MpvSubtitleMargins()
            var writesAttempted = 0
            var logs = 0
            repeat(2) {
                check(!fallback.apply(mpvSubtitleMarginOptions(1f), { if (it == missing) null else "20" },
                    { _, _ -> writesAttempted++; 0 }) { logs++ })
            }
            check(writesAttempted == 0 && logs == 1)
        }
        // Read failures, rollback failures, and even an unavailable logger remain optional.
        check(!MpvSubtitleMargins().apply(mpvSubtitleMarginOptions(1f), { error("read unavailable") },
            { _, _ -> error("must not write") }) { error("log unavailable") })
        var writesAttempted = 0
        var logs = 0
        check(!MpvSubtitleMargins().apply(mpvSubtitleMarginOptions(1f), { "20" },
            { _, _ -> writesAttempted++; error("native unavailable") }) { logs++ })
        check(writesAttempted == 2 && logs == 1)
        println("M24-2 FALLBACK PASS rejected/throwing/missing native options; partial writes restored; one log per controller; no exception escapes")

        val root = if (File("src/main").isDirectory) File(".") else File("app")
        val source = root.resolve("src/main/java/com/lumina/tv/player/MpvPlayerController.kt")
            .readText().replace("\r\n", "\n")
        check("\"sub-margin-x\" to (TvSafeArea.Horizontal.value * density).roundToInt().toString()" in source)
        check("\"sub-margin-y\" to (TvSafeArea.Vertical.value * density).roundToInt().toString()" in source)
        check("engine.init()\n            applySubtitleSafeArea(load)" in source)
        check("mpvSubtitleMarginOptions(appContext.resources.displayMetrics.density)" in source)
        check("PageLog.add(\"mpv subtitle margin unsupported\")" in source)
        val start = source.substringAfter("private fun startPhysicalLoad(load: NativeLoad)").substringBefore("private fun scheduleLoadTimeout")
        check(start.indexOf("applySubtitleSafeArea(load)") > start.indexOf("subtitleOptions.forEach"))
        check(start.indexOf("applySubtitleSafeArea(load)") < start.indexOf("load.engine.command("))
        check("\"sub-pos\" to ((1f - position.coerceIn(0f, 0.25f)) * 100f).toInt().toString()" in source)
        println("M24-2 WIRING PASS TvSafeArea -> current display density -> native options after init and before each load; existing sub-pos formula retained")
    }
}
