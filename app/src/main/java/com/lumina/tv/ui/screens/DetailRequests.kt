package com.lumina.tv.ui.screens

import com.lumina.tv.AppRuntime
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.MediaSource
import com.lumina.tv.data.catchingRequest
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Each request owns its joined values; UI recompositions are never the cache's data source. */
internal data class DetailRequestParts(
    val directory: SeasonDirectoryLoadState<MediaItem>,
    val sourceRefresh: DetailSourceRefresh,
) {
    val sources: List<MediaSource> get() = sourceRefresh.items

    fun cacheData(item: MediaItem, at: Long = System.currentTimeMillis()): LibraryCache.DetailData? {
        if (item.type == "Series" && directory.status != SeasonDirectoryStatus.SUCCESS) return null
        // Episodes have a separate, season-keyed cache and must not be borrowed from another selection.
        return LibraryCache.DetailData(item, directory.seasons, emptyList(), sources, at, sourceRefresh.fetchedAt)
    }
}

internal data class DetailSourceRefresh(
    val items: List<MediaSource>,
    val fetchedAt: Long,
    val failed: Boolean = false,
)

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
        val seasonResult = if (main.type == "Series") catchingRequest { fetchSeasons() }
            else Result.success(emptyList())
        val directory = if (main.type == "Series" && seasonResult.getOrNull()?.isEmpty() == true) {
            SeasonDirectoryLoadState<MediaItem>(error = IllegalStateException("empty-season-directory"))
        } else completeSeasonDirectoryLoad(seasonResult)
        onSeasons(directory)
        directory
    }
    val sourceJob = async {
        val result = catchingRequest { fetchSources().getOrThrow() }
        currentCoroutineContext().ensureActive()
        result.fold(
            onSuccess = { DetailSourceRefresh(it, System.currentTimeMillis()) },
            onFailure = { DetailSourceRefresh(fallbackSources, fallbackSourcesAt, failed = true) },
        ).also(onSources)
    }
    DetailRequestParts(seasonJob.await(), sourceJob.await())
}

