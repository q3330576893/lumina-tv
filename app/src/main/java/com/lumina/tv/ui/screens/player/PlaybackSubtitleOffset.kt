package com.lumina.tv.ui.screens.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.setValue

internal class PlaybackSubtitleOffset(initialMs: Long) {
    var milliseconds by mutableLongStateOf(initialMs)
        private set

    fun update(requested: Long, apply: (Long) -> Unit) {
        val value = requested.coerceIn(-10_000L, 10_000L)
        if (value == milliseconds) return
        milliseconds = value
        apply(value)
    }
}
