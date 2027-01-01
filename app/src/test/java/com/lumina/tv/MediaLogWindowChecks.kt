package com.lumina.tv

import com.lumina.tv.player.MediaLogWindow

internal object MediaLogWindowChecks {
    fun run() {
        val window = MediaLogWindow(0)
        val summaries = mutableListOf<String>()
        for (index in 1..6_050) {
            val now = index * 10L
            if (window.record("loads", now)) summaries += window.drain(now)
        }
        check(summaries.size == 6)
        check(summaries.all { "loads=1000" in it && "events=1000" in it && "coalesced=999" in it })
        val exit = window.drain(60_500)
        check("loads=50" in exit && "events=50" in exit)
        check("events=" !in window.drain(60_500))
        // Existing M13 exercises real listener callbacks, null timelines, first frame and final summary.
    }
}
