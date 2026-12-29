package com.lumina.tv.data

private val librarySortFields = mapOf(
    "date" to "DateCreated",
    "name" to "SortName",
    "rating" to "CommunityRating",
    "year" to "ProductionYear",
    "plays" to "PlayCount",
    "runtime" to "Runtime",
    "random" to "Random",
)

internal fun normalizeLibrarySort(sort: String?): String = sort?.takeIf(librarySortFields::containsKey) ?: "date"

internal fun normalizeLibrarySortOrder(order: String?): String =
    if (order == "Ascending") "Ascending" else "Descending"

internal fun librarySortParams(sort: String, order: String): Pair<String, String> =
    librarySortFields.getValue(normalizeLibrarySort(sort)) to
        if (sort == "random") "Ascending" else normalizeLibrarySortOrder(order)
