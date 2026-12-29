package com.lumina.tv

import com.lumina.tv.data.normalizeLibrarySort
import com.lumina.tv.data.normalizeLibrarySortOrder
import com.lumina.tv.ui.screens.sortParams

internal object LibrarySortChecks {
    fun run() {
        for (staleSort in listOf(null, "", "legacy")) check(normalizeLibrarySort(staleSort) == "date")
        for (staleOrder in listOf(null, "", "asc")) check(normalizeLibrarySortOrder(staleOrder) == "Descending")
        check(sortParams("legacy", "asc") == ("DateCreated" to "Descending"))
        check(sortParams("name", "Ascending") == ("SortName" to "Ascending"))
        check(sortParams("random", "Descending") == ("Random" to "Ascending"))
        for (sort in listOf("date", "name", "rating", "year", "plays", "runtime", "random")) {
            check(normalizeLibrarySort(sort) == sort)
        }
    }
}
