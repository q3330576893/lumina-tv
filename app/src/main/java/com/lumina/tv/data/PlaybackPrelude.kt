package com.lumina.tv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal fun PlaybackRequestKey.probeKey() =
    PlaybackProbeKey(itemId, sourceId, audioStreamIndex, forceTranscode, maxStreamingBitrate, strategy, capabilities)

internal fun PlaybackRequestKey.forTracks(intent: PlaybackTrackIntent) =
    TrackAwarePlaybackKey(copy(sourceId = intent.sourceId, audioStreamIndex = intent.audioIndex), intent)

internal fun playbackTargetFresh(storedAt: Long, now: Long) = now - storedAt in 0 until 120_000L

/** Raw inventory has no start position or negotiated URL. Scope it to a single client and consume once. */
internal data class PlaybackProbeKey(
    val itemId: String,
    val sourceId: String?,
    val audioIndex: Int?,
    val forceTranscode: Boolean,
    val maxStreamingBitrate: Long,
    val strategy: SourceStrategy,
    val capabilities: PlaybackCapabilities = PlaybackCapabilities(),
) {
    fun accepts(sources: List<MediaSource>): Boolean {
        if (sources.isEmpty() || sources.any { it.id.isBlank() } || sources.distinctBy { it.id }.size != sources.size) return false
        val selected = sources.singleOrNull { it.id == sourceId }
        if (sourceId != null && selected == null) return false
        if (audioIndex != null && selected?.audioStreams?.count { it.index == audioIndex } != 1) return false
        return sources.all { source ->
            source.streams.any { it.type == "Video" } &&
                source.streams.none { it.index < 0 } &&
                source.streams.distinctBy { it.type to it.index }.size == source.streams.size &&
                (source.defaultAudioStreamIndex == null || source.audioStreams.any { it.index == source.defaultAudioStreamIndex }) &&
                (source.defaultSubtitleStreamIndex == null || source.defaultSubtitleStreamIndex == -1 ||
                    source.subtitleStreams.any { it.index == source.defaultSubtitleStreamIndex })
        }
    }
}

internal class PlaybackProbes(
    private val scope: CoroutineScope,
    private val graceMs: Long = 350L,
    private val now: () -> Long = { System.nanoTime() / 1_000_000 },
) {
    private class Entry(val started: Long, val result: Deferred<Result<List<MediaSource>>>) {
        var pages = 0
        var player = false
        var cleanup: Job? = null
        val unused get() = pages == 0 && !player
        fun retain() {
            cleanup?.cancel()
            cleanup = null
        }
    }

    // A probe can still have readers after its one-shot playback offer was consumed or displaced.
    private val running = mutableMapOf<PlaybackProbeKey, Entry>()
    private val offers = LinkedHashMap<PlaybackProbeKey, Entry>()

    suspend fun detail(key: PlaybackProbeKey, load: suspend () -> Result<List<MediaSource>>): Result<List<MediaSource>> {
        currentCoroutineContext().ensureActive()
        val entry = synchronized(this) {
            val shared = running[key]?.takeUnless { it.result.isCompleted || it.result.isCancelled }
            val probe = shared ?: Entry(now(), scope.async(start = CoroutineStart.LAZY) { load() }).also {
                running[key] = it
                publish(key, it)
            }
            probe.retain()
            probe.pages++
            probe
        }
        return try {
            entry.result.await()
        } finally {
            synchronized(this) {
                entry.pages--
                release(key, entry)
            }
        }
    }

    @Synchronized fun offer(key: PlaybackProbeKey, sources: List<MediaSource>) {
        publish(key, Entry(now(), CompletableDeferred(Result.success(sources))))
    }

    private fun publish(key: PlaybackProbeKey, entry: Entry) {
        val previous = offers.keys.firstOrNull { it.itemId == key.itemId }
        val displaced = previous ?: offers.keys.firstOrNull()?.takeIf { offers.size >= 4 }
        if (displaced != null) {
            val old = checkNotNull(offers.remove(displaced))
            if (old.unused) discard(displaced, old)
        }
        offers[key] = entry
    }

    suspend fun take(key: PlaybackProbeKey): List<MediaSource>? {
        currentCoroutineContext().ensureActive()
        val entry = synchronized(this) {
            val probe = offers.remove(key) ?: return null
            probe.retain()
            probe.player = true
            probe
        }
        return try {
            if (now() - entry.started !in 0 until 30_000L) return null
            entry.result.awaitForPlayback()?.getOrNull()?.takeIf {
                now() - entry.started in 0 until 30_000L && key.accepts(it)
            }
        } finally {
            synchronized(this) {
                entry.player = false
                release(key, entry)
            }
        }
    }

    private fun release(key: PlaybackProbeKey, entry: Entry) {
        if (!entry.unused) return
        if (entry.result.isCompleted) {
            running.remove(key, entry)
        } else if (offers[key] !== entry) {
            // No possible handoff after eviction or a cancelled player.
            discard(key, entry)
        } else {
            // Detail may leave composition just before the player claims the inventory.
            entry.cleanup = scope.launch {
                delay(graceMs)
                val timer = currentCoroutineContext()[Job]
                synchronized(this@PlaybackProbes) {
                    if (entry.cleanup !== timer || !entry.unused) return@synchronized
                    entry.cleanup = null
                    if (entry.result.isCompleted) running.remove(key, entry) else discard(key, entry)
                }
            }
        }
    }

    private fun discard(key: PlaybackProbeKey, entry: Entry) {
        running.remove(key, entry)
        offers.remove(key, entry)
        entry.cleanup?.cancel()
        entry.result.cancel()
    }
}

// A cancelled/failed producer permits a normal request. A cancelled player must never retry.
private suspend fun <T> Deferred<T>.awaitForPlayback(): T? = try {
    await()
} catch (failure: Exception) {
    currentCoroutineContext().ensureActive()
    null
}

/** A live prewarm can transfer its single preparation, including its nonce, to one waiting load.
 * Completed prewarms still require the full TrackAwarePlaybackKey and the normal expiry checks. */
internal class PlaybackPrewarm {
    val preparation = CompletableDeferred<PreparedPlaybackTracks>()
    val negotiation = CompletableDeferred<EmbyClient.PlaybackTarget>()

    fun finish() {
        preparation.cancel()
        negotiation.cancel()
    }

    suspend fun prepared() = preparation.awaitForPlayback()
}

internal data class PlaybackPreparation(
    val tracks: PreparedPlaybackTracks,
    val pending: PlaybackPrewarm? = null,
) {
    suspend fun awaitTarget(): EmbyClient.PlaybackTarget? =
        pending?.negotiation?.awaitForPlayback()?.takeIf { it.matches(tracks.intent) }
}

internal fun EmbyClient.PlaybackTarget.matches(intent: PlaybackTrackIntent): Boolean =
    url.isNotBlank() && source.id == intent.sourceId && trackIntent == intent && audioStreamIndex == intent.audioIndex &&
        (intent.audioIndex == null || source.audioStreams.count { it.index == intent.audioIndex } == 1) &&
        (intent.subtitleIndex == null || intent.subtitleIndex == -1 ||
            source.subtitleStreams.count { it.index == intent.subtitleIndex } == 1)

internal fun PreparedPlaybackTracks.accepts(response: MediaSource, reducedOutput: Boolean): Boolean {
    if (response.id != source.id || response.contentValidator != null && source.contentValidator != null &&
        response.contentValidator != source.contentValidator) return false
    if (!reducedOutput && (response.defaultAudioStreamIndex != source.defaultAudioStreamIndex ||
            response.defaultSubtitleStreamIndex != source.defaultSubtitleStreamIndex)) return false
    // Transcodes may expose a reduced output inventory. Reject conflicting original track
    // identities, including a server reusing the same numeric index for a different language.
    for (type in listOf("Audio", "Subtitle")) {
        val original = source.streams.filter { it.type == type }
        val reported = response.streams.filter { it.type == type }
        if (reducedOutput && reported.size < original.size) continue
        if (reported.size != original.size || original.any { stream ->
                val other = reported.singleOrNull { it.index == stream.index }
                other == null || other.language != stream.language || other.isExternal != stream.isExternal ||
                    other.codec != stream.codec || other.isDefault != stream.isDefault
            }) return false
    }
    return true
}
