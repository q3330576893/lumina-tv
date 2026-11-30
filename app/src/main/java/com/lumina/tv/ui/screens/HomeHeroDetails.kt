package com.lumina.tv.ui.screens

import com.lumina.tv.data.MediaItem
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Current recommendation plus two successors; wrapping never duplicates a short pool. */
internal fun homeHeroDetailWindow(ids: List<String>, index: Int): List<String> =
    if (ids.isEmpty()) emptyList() else List(minOf(3, ids.size)) {
        ids[(homeHeroSelectedIndex(index, ids.size) + it) % ids.size]
    }

internal suspend fun loadHomeHeroDetails(
    items: List<MediaItem>,
    windowIds: List<String>,
    details: Map<String, MediaItem>,
    resolvedIds: Set<String>,
    fetch: suspend (List<String>) -> List<MediaItem>,
    publish: (Map<String, MediaItem>, Set<String>) -> Unit,
) {
    val pending = windowIds.filterNot { it in resolvedIds }.distinct()
    if (pending.isEmpty()) return
    val batch = fetch(pending).associateBy { it.id }
    currentCoroutineContext().ensureActive()
    val merged = details.toMutableMap()
    items.filter { it.id in pending }.forEach { media ->
        merged[media.id] = homeHeroMetadata(media, batch[media.id])
    }
    publish(merged, resolvedIds + pending)
}
