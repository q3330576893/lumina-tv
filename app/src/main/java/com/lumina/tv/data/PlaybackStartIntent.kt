package com.lumina.tv.data

import org.json.JSONObject

sealed interface PlaybackStartIntent {
    data object FromStart : PlaybackStartIntent
    data object Resume : PlaybackStartIntent
    data class Restore(val position: Long) : PlaybackStartIntent {
        init { require(position >= 0L) }
    }

    fun positionMs(cachedPositionMs: Long, serverPositionMs: Long? = null): Long = when (this) {
        FromStart -> 0L
        Resume -> (serverPositionMs ?: cachedPositionMs).coerceAtLeast(0L)
        is Restore -> position
    }
}

/** UI/requested positions are deliberately not accepted. A real observed zero remains meaningful. */
internal fun playbackReloadIntent(previous: PlaybackStartIntent, sample: TimelinePosition?): PlaybackStartIntent =
    if (sample?.playerPositionMs != null && sample.contentPositionMs != null)
        PlaybackStartIntent.Restore(sample.contentPositionMs) else previous


// Preserve zero and ignore an absent or invalid observation at each scope independently.
internal fun playbackInfoPositionTicks(info: JSONObject, source: JSONObject?): Long? {
    fun JSONObject?.userPosition() = this?.optJSONObject("UserData")
        ?.optLong("PlaybackPositionTicks", -1L)?.takeIf { it >= 0L }
    return info.userPosition() ?: info.optJSONObject("Item").userPosition() ?: source.userPosition()
}
