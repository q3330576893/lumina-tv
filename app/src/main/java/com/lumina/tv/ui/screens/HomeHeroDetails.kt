package com.lumina.tv.ui.screens

import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.catchingRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal const val HOME_HERO_DETAIL_WINDOW = 3
internal const val HOME_HERO_DETAIL_FALLBACK_PARALLELISM = 6
internal const val HOME_HERO_DETAIL_FIELDS =
    "Overview,PrimaryImageAspectRatio,UserData,Genres,ProductionYear,ProviderIds,ProductionLocations,OriginalLanguage"

internal fun homeHeroDetailWindow(items: List<MediaItem>, selectedIndex: Int): List<MediaItem> {
    if (items.isEmpty()) return emptyList()
    val start = homeHeroSelectedIndex(selectedIndex, items.size)
    return List(minOf(HOME_HERO_DETAIL_WINDOW, items.size)) { items[(start + it) % items.size] }
}

/** Accumulate into a local map, then publish once. State belongs only to this mounted Hero. */
internal suspend fun loadHomeHeroDetails(
    items: List<MediaItem>,
    selectedIndex: Int,
    details: Map<String, MediaItem>,
    fetchBatch: suspend (List<String>) -> Result<List<MediaItem>>,
    fetchItem: suspend (MediaItem) -> MediaItem?,
    publish: (Map<String, MediaItem>) -> Unit,
) {
    val pending = homeHeroDetailWindow(items, selectedIndex).filterNot { it.id in details }
    if (pending.isEmpty()) return
    val batch = fetchBatch(pending.map { it.id })
    val status = (batch.exceptionOrNull() as? EmbyException)?.httpStatus
    val loaded = if (status == 404 || status in 500..599) {
        coroutineScope {
            val permits = Semaphore(HOME_HERO_DETAIL_FALLBACK_PARALLELISM)
            pending.map { item ->
                async { permits.withPermit { catchingRequest { fetchItem(item) }.getOrNull() } }
            }.awaitAll().filterNotNull()
        }
    } else batch.getOrDefault(emptyList())
    currentCoroutineContext().ensureActive()
    val byId = loaded.associateBy { it.id }
    val updated = details.toMutableMap()
    pending.forEach { item -> updated[item.id] = homeHeroMetadata(item, byId[item.id]) }
    publish(updated)
}
