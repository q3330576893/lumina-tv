package com.lumina.tv.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred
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

internal class PlaybackProbes(private val now: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private data class Entry(val started: Long, val sources: suspend () -> List<MediaSource>?)
    private val entries = LinkedHashMap<PlaybackProbeKey, Entry>()

    fun offer(key: PlaybackProbeKey, sources: Deferred<List<MediaSource>>) =
        offerLookup(key) { sources.awaitForPlayback() }

    fun offerResult(key: PlaybackProbeKey, sources: Deferred<Result<List<MediaSource>>>) =
        offerLookup(key) { sources.awaitForPlayback()?.getOrNull() }

    @Synchronized private fun offerLookup(key: PlaybackProbeKey, sources: suspend () -> List<MediaSource>?) {
        entries.keys.removeAll { it.itemId == key.itemId }
        if (entries.size >= 4) entries.remove(entries.keys.first())
        entries[key] = Entry(now(), sources)
    }

    suspend fun take(key: PlaybackProbeKey): List<MediaSource>? {
        val entry = synchronized(this) { entries.remove(key) } ?: return null
        if (now() - entry.started !in 0 until 30_000L) return null
        return entry.sources()?.takeIf { now() - entry.started in 0 until 30_000L && key.accepts(it) }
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
