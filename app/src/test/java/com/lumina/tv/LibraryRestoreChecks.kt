package com.lumina.tv

import com.lumina.tv.ui.screens.libraryPageProgress
import com.lumina.tv.ui.screens.loadLibraryRestorePages
import kotlinx.coroutines.runBlocking

internal object LibraryRestoreChecks {
    fun run() = runBlocking {
        suspend fun restore(page: (Int) -> List<String>, limit: Int = 200): Triple<List<Int>, Int, Int> {
            val ids = (0 until 50).mapTo(mutableSetOf()) { it.toString() }
            val requests = mutableListOf(0)
            var offset = 50
            var hasMore = true
            var failed = false
            val finished = loadLibraryRestorePages({ ids.size <= 90 && hasMore && !failed }, {
                requests += offset
                val rows = page(offset)
                val progress = libraryPageProgress(offset, hasMore, ids, rows)
                if (!progress.failed) ids += rows
                failed = progress.failed
                offset = progress.nextIndex
                hasMore = progress.hasMore
            }, limit)
            if (!finished) check(ids.size <= 90 && hasMore && !failed)
            return Triple(requests, ids.size, offset)
        }
        fun rows(start: Int) = (start until start + 50).map(Int::toString)
        check(restore({ rows(0) }) == Triple(listOf(0, 50), 50, 50))
        check(restore({ rows(it / 2) }) == Triple(listOf(0, 50, 100), 100, 150))
        check(restore({ emptyList() }) == Triple(listOf(0, 50), 50, 50))
        check(restore(::rows) == Triple(listOf(0, 50), 100, 100))
        check(restore({ rows(it / 2) }, limit = 1) == Triple(listOf(0, 50), 75, 100))
    }
}
