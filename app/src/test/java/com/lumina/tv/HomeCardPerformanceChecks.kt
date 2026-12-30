package com.lumina.tv

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import com.lumina.tv.data.B2MemoryPrefs
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.Prefs
import com.lumina.tv.ui.screens.homeRowNeighborStrength
import java.io.File

internal object HomeCardPerformanceChecks {
    fun run() {
        var changed = 0
        for (focus in 0 until 99) {
            val before = List(100) { homeRowNeighborStrength(it, focus, true) }
            val after = List(100) { homeRowNeighborStrength(it, focus + 1, true) }
            changed += before.indices.count { before[it] != after[it] }
            check(after.count { it == 1f } == if (focus == 98) 1 else 2)
            check(before[focus] == 0f && after[focus + 1] == 0f)
        }
        check(changed == 588)
        check(homeRowNeighborStrength(1, 0, false) == 0f)

        val client = EmbyClient("https://server", "old")
        try {
            val generation = client.imageRequestAuthRevision
            val url = client.imageUrl("item", "tag", 480, 320)
            client.token = "old"
            check(client.imageRequestAuthRevision == generation)
            client.token = "new"
            check(client.imageRequestAuthRevision == generation + 1)
            check(url?.contains("api_key=old") == true)
            check(client.imageUrl("item", "tag", 480, 320)?.contains("api_key=new") == true)
            client.baseUrl = "https://other"
            check(client.imageRequestAuthRevision == generation + 2)
        } finally {
            client.close()
        }

        val p = Prefs(B2MemoryPrefs().sp, secretLog = {})
        var notifications = 0
        val observer = SnapshotStateObserver { it() }
        observer.start()
        try {
            val onChange: (String) -> Unit = { notifications++ }
            fun observe() = observer.observeReads("display", onChange) {
                p.showPosterRating
                p.showPosterWatchState
            }
            observe()
            check(p.showPosterRating && p.showPosterWatchState)
            Snapshot.withMutableSnapshot { p.showPosterRating = false }
            check(notifications == 1 && !p.showPosterRating && p.showPosterWatchState)
            observe()
            Snapshot.withMutableSnapshot { p.showPosterWatchState = false }
            check(notifications == 2 && !p.showPosterWatchState)
        } finally {
            observer.stop()
        }

        val src = File("src/main/java/com/lumina/tv/ui")
        check("derivedStateOf(structuralEqualityPolicy())" in src.resolve("screens/HomeScreen.kt").readText()
            .substringAfter("private fun RowSection("))
        val poster = src.resolve("components/Components.kt").readText().substringAfter("fun PosterCard(")
            .substringBefore("\n@Composable")
        check("LocalPosterDisplayPreferences.current" in poster && "AppRuntime.prefs" !in poster)
    }
}
