package com.lumina.tv

import androidx.media3.exoplayer.Renderer
import com.lumina.tv.player.OffsetTextRenderer
import com.lumina.tv.ui.screens.settings.SettingsCategory
import java.lang.reflect.Proxy

object SubtitleRendererChecks {
    fun run() {
        val frames = mutableListOf<Pair<Long, Long>>()
        var released = false
        val renderer = Proxy.newProxyInstance(Renderer::class.java.classLoader, arrayOf(Renderer::class.java)) { _, method, args ->
            when (method.name) {
                "render" -> { frames += (args!![0] as Long) to (args[1] as Long); null }
                "release" -> { released = true; null }
                else -> error("Unexpected renderer call ${method.name}")
            }
        } as Renderer
        var offset = 250L
        val wrapper = OffsetTextRenderer(renderer) { offset }
        repeat(7) { wrapper.render(1_000_000L + it, 10L + it) }
        check(frames == listOf(750_000L to 10L, 750_003L to 13L, 750_006L to 16L))
        offset = 0
        wrapper.render(2_000_000L, 20L)
        offset = -500
        wrapper.render(2_000_001L, 21L)
        check(frames.takeLast(2) == listOf(2_000_000L to 20L, 2_500_001L to 21L))
        wrapper.release()
        check(released)
        check(SettingsCategory.entries.map { it.key } == listOf("account", "appearance", "home", "playback", "subtitles", "compat", "about"))
    }
}
