package com.lumina.tv

import com.lumina.tv.player.MediaTransferProgress
import java.io.File

internal object MediaTransferProgressChecks {
    fun run() {
        val progress = MediaTransferProgress()
        val first = Any(); val second = Any(); val cached = Any()
        progress.begin(1)
        progress.started(1, first, true); progress.started(1, second, true); progress.started(1, cached, false)
        progress.observeLegacy(1, 100, 0)
        // Equal segments, concurrent reads, and a long request with no completed load.
        repeat(10) { index ->
            progress.bytes(1, first, true, 100, index * 100L)
            progress.bytes(1, second, true, 100, index * 100L)
            progress.bytes(1, cached, false, 100, index * 100L)
            progress.bandwidthSample(1, 100, 8_000, index * 100L)
            progress.observeLegacy(1, 100, index * 100L)
        }
        val active = progress.snapshot(1, 1_000)
        check(active.getLong("networkBytes") == 2_000L && active.getLong("cacheOrLocalBytes") == 1_000L)
        check(active.getLong("networkBytesUnchangedForMs") == 100L && active.getLong("legacyBytesUnchangedForMs") == 1_000L)
        check(active.getLong("bandwidthSampleAgeMs") == 100L && active.getLong("bandwidthSampleBytes") == 100L)
        progress.ended(1, first); progress.ended(1, second)
        progress.bytes(1, first, true, 999, 1_100) // Late callback after end.
        check(progress.snapshot(1, 5_000).getLong("networkBytesUnchangedForMs") == 4_100L)
        progress.begin(2)
        progress.bytes(1, cached, false, 999, 6_000)
        progress.bandwidthSample(1, 999, 999, 6_000)
        progress.started(2, cached, false); progress.bytes(2, cached, false, 500, 6_000)
        val offline = progress.snapshot(2, 6_000)
        check(offline.getLong("networkBytes") == 0L && offline.getLong("cacheOrLocalBytes") == 500L)
        check(offline.isNull("lastNetworkReceiveElapsedRealtimeMs") && offline.isNull("bandwidthSampleAgeMs"))
        check(offline.getBoolean("observationOnly"))
        val source = File("src/main/java/com/lumina/tv/ui/screens/player/PlayerControllerSource.kt").readText()
        check(source.split("observeMediaTransfers(").size == 2)
        check("observeMediaTransfers(targetCacheFactory ?: upstreamFactory, transferProgress, generation)" in source)
        val effects = File("src/main/java/com/lumina/tv/ui/screens/player/PlayerPlaybackEffects.kt").readText()
        check("bytesLoaded = bytesLoaded," in effects && "observeLegacy(sessionGeneration, bytesLoaded, now)" in effects)
    }
}
