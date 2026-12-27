package com.lumina.tv.player.erika

internal enum class ErikaPump(val pollMs: Long, val render: Boolean = false) {
    FAST_VIDEO(50, render = true),
    VIDEO(250, render = true),
    AUDIO(50),
    FAST_EVENTS(50),
    EVENTS(500);

    val sampleStats get() = render || this == AUDIO
}

internal const val STATS_INTERVAL_MS = 250L
internal const val DIAGNOSTICS_INTERVAL_MS = 1_000L

/** The display clock drives video only. Paused seeks get a bounded opportunity to paint. */
internal fun erikaPump(
    state: ErikaState,
    foreground: Boolean,
    drawable: Boolean,
    audioOnly: Boolean,
    awaitingFrame: Boolean,
    seeking: Boolean,
    selecting: Boolean,
    buffering: Boolean,
    resuming: Boolean,
): ErikaPump = when {
    !foreground || state is ErikaState.Error -> ErikaPump.EVENTS
    !seeking && !resuming && (state == ErikaState.Paused || state == ErikaState.Ended || state == ErikaState.Idle) ->
        if (selecting) ErikaPump.FAST_EVENTS else ErikaPump.EVENTS
    !drawable || audioOnly -> ErikaPump.AUDIO
    awaitingFrame || seeking || selecting || buffering || resuming || state == ErikaState.Opening -> ErikaPump.FAST_VIDEO
    else -> ErikaPump.VIDEO
}
