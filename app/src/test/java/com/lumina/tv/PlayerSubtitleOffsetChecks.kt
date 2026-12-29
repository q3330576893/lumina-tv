package com.lumina.tv

import com.lumina.tv.ui.screens.player.PlaybackSubtitleOffset
import java.io.File

internal object PlayerSubtitleOffsetChecks {
    fun run() {
        val offset = PlaybackSubtitleOffset(100L)
        val writes = mutableListOf<Long>()
        val commands = mutableListOf<Long>()
        check(offset.milliseconds == 100L)
        repeat(10) {
            val value = offset.milliseconds + 250
            repeat(2) { offset.update(value) { writes += it; commands += it } }
        }
        check(writes == (1..10).map { 100L + 250L * it } && commands == writes)
        offset.update(Long.MAX_VALUE) { writes += it; commands += it }
        offset.update(Long.MAX_VALUE) { error("Clamped duplicate") }
        check(offset.milliseconds == 10_000L && commands.size == 11)

        fun source(name: String) = File("src/main/java/com/lumina/tv/ui/screens/player/$name.kt").readText()
        check("pauseIndicatorAlpha" !in source("PlayerScreen"))
        check("pauseIndicatorAlpha" in source("PlayerOsd"))
        check("+ 1200L" in source("PlayerControllerInput"))
        check("subtitleOffsetMs" !in source("PlayerSourceEffects"))
        check("backend.setSubtitleOffset(subtitleOffsetMs)" in source("PlayerControllerErika"))
        check("subtitleRenderersFactory.subtitleOffsetMs = subtitleOffsetMs" in source("PlayerControllerMedia3"))
    }
}
