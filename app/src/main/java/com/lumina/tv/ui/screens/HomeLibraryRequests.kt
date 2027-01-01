package com.lumina.tv.ui.screens

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.LibraryView
import com.lumina.tv.data.LibraryPageRequest
import com.lumina.tv.data.librarySortParams

internal fun collectionTypeToItemTypes(type: String?): String = when (type?.lowercase(java.util.Locale.ROOT)) {
    "movies" -> "Movie"
    "tvshows" -> "Series"
    "music" -> "Audio,MusicAlbum"
    "boxsets" -> "BoxSet"
    else -> "Movie,Series,Video"
}

internal fun EmbyClient.libraryRequest(
    view: LibraryView, revision: Long, sort: String = "date", order: String = "Descending", start: Int = 0,
): LibraryPageRequest {
    val (sortBy, sortOrder) = sortParams(sort, order)
    return LibraryPageRequest(view.id, collectionTypeToItemTypes(view.type), sortBy, sortOrder,
        LIBRARY_PAGE_SIZE, start, revision, userId, imageRequestAuthRevision)
}

internal fun sortParams(sort: String, order: String): Pair<String, String> = librarySortParams(sort, order)

internal fun libraryBrowseKey(libraryId: String, sort: String, order: String): String {
    val (sortBy, sortOrder) = sortParams(sort, order)
    return "library:$libraryId:$sortBy:$sortOrder"
}

