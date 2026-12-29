package com.lumina.tv

import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.screens.asDisplayMediaPage
import com.lumina.tv.ui.screens.libraryPageProgress
import com.lumina.tv.ui.screens.withUniqueDisplayIds

internal object DisplayMediaIdChecks {
    fun run() {
        val first = listOf(MediaItem("1", "first"), MediaItem("1", "duplicate"), MediaItem("", "missing"))
            .asDisplayMediaPage()
        val next = listOf(MediaItem("1", "cross-page"), MediaItem("2", "second"), MediaItem(" ", "blank"))
            .asDisplayMediaPage()
        val progress = libraryPageProgress(first.rawRowCount, true, setOf("1"), next.items.map { it.id }, next.rawRowCount)
        val cards = (first.items + next.items).withUniqueDisplayIds(MediaItem::id)
        check(first.rawRowCount == 3 && progress.nextIndex == 6)
        check(cards.map { it.id } == listOf("1", "2"))
        check(cards.map { it.name } == listOf("first", "second"))
        val invalidPage = libraryPageProgress(50, true, emptySet(), emptyList(), rawRowCount = 50)
        check(invalidPage.nextIndex == 100 && invalidPage.hasMore && invalidPage.failed)
    }
}
