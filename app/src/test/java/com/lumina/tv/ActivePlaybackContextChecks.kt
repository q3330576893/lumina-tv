package com.lumina.tv

import java.io.File

internal object ActivePlaybackContextChecks {
    fun run() {
        val context = ActivePlaybackContext()
        val first = Any(); val next = Any()
        context.begin(first, "episode-A", "private-A")
        context.update(first, "erika", "HDR10")
        val history = context.snapshot
        context.begin(next, "episode-B", "private-B")
        context.update(next, "media3", "DV")
        context.end(first)
        context.update(first, "erika", "SDR")
        check(context.snapshot.itemId == "episode-B" && context.snapshot.range == "DV")
        context.end(next)
        check(context.snapshot == ActivePlaybackContext.Snapshot())
        check(history.itemId == "episode-A" && history.engine == "erika")
        val root = File("src/main/java/com/lumina/tv")
        check("AppRuntime.screenLabel = when (currentEntry.destination)" in root.resolve("MainActivity.kt").readText())
        check("Screen.Settings ->" in root.resolve("MainActivity.kt").readText())
        check("playbackContext.end(runtimeContextToken)" in root.resolve("ui/screens/player/PlayerSourceEffects.kt").readText())
        check(".put(\"videoRange\", diagnosticVideoRange)" in root.resolve("ui/screens/player/PlayerMedia3AnalyticsEffects.kt").readText())
    }
}
