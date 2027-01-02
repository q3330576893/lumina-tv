package com.lumina.tv.ui.screens

import com.lumina.tv.AppRuntime
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.MediaSource
import com.lumina.tv.data.catchingRequest
import com.lumina.tv.data.detailSourceApplicable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope

/** Each request owns its joined values; UI recompositions are never the cache's data source. */
internal data class DetailRequestParts(
    val directory: SeasonDirectoryLoadState<MediaItem>,
    val sourceRefresh: DetailSourceRefresh,
) {
    val sources: List<MediaSource> get() = sourceRefresh.items

    fun cacheData(item: MediaItem, at: Long = System.currentTimeMillis()): LibraryCache.DetailData? {
        if (item.type == "Series" && directory.status != SeasonDirectoryStatus.SUCCESS) return null
        // Episodes have a separate, season-keyed cache and must not be borrowed from another selection.
        return LibraryCache.DetailData(item, directory.seasons, emptyList(),
            if (detailSourceApplicable(item.type)) sources else emptyList(), at,
            if (detailSourceApplicable(item.type)) sourceRefresh.fetchedAt else 0L)
    }
}

internal typealias DetailSourceRefresh = SourceLoadState

internal suspend fun loadDetailDirectory(main: MediaItem, fetchSeasons: suspend () -> List<MediaItem>): SeasonDirectoryLoadState<MediaItem> {
    val seasonResult = if (main.type == "Series") catchingRequest { fetchSeasons() }
        else Result.success(emptyList())
    return if (main.type == "Series" && seasonResult.getOrNull()?.isEmpty() == true) {
        SeasonDirectoryLoadState(error = IllegalStateException("empty-season-directory"))
    } else completeSeasonDirectoryLoad(seasonResult)
}

internal fun detailRequestIsCurrent(client: com.lumina.tv.data.EmbyClient, revision: Long): Boolean =
    AppRuntime.client === client && revision == LibraryCache.userDataRevision

internal suspend fun loadDetailParts(
    main: MediaItem,
    fetchSeasons: suspend () -> List<MediaItem>,
    fetchSources: suspend () -> Result<List<MediaSource>>,
    fallbackSources: List<MediaSource> = emptyList(),
    fallbackSourcesAt: Long = 0L,
    onSeasons: (SeasonDirectoryLoadState<MediaItem>) -> Unit = {},
    onSources: (DetailSourceRefresh) -> Unit = {},
): DetailRequestParts = coroutineScope {
    val seasonJob = async {
        val directory = loadDetailDirectory(main, fetchSeasons)
        onSeasons(directory)
        directory
    }
    val sourceJob = async {
        loadDetailSources(main.type, fetchSources, fallbackSources, fallbackSourcesAt).also(onSources)
    }
    DetailRequestParts(seasonJob.await(), sourceJob.await())
}

