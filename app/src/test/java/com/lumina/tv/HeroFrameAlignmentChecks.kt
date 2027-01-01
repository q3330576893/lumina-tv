package com.lumina.tv

import com.lumina.tv.ui.screens.HomeHeroPrefetch
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield

internal object HeroFrameAlignmentChecks {
    fun run() = runBlocking {
        val b = CompletableDeferred<String?>()
        val c = CompletableDeferred<String?>()
        val shown = mutableListOf<String?>()
        val worker = launch {
            val loader = HomeHeroPrefetch<String, String>(this, false,
                load = { when (it) { "A" -> "A"; "B" -> b.await(); else -> c.await() } },
                unavailable = { shown.add(null) }, publish = { shown.add(it) })
            loader.select(listOf("A")); yield(); yield()
            check(shown == listOf("A"))
            loader.select(listOf("B")); yield()
            b.complete(null); yield(); yield()
            check(shown == listOf("A", null))
            loader.select(listOf("C")); yield()
            c.complete("C"); yield(); yield()
            check(shown == listOf("A", null, "C"))
        }
        worker.join()
        val source = File("src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt").readText()
        check("val displayedItem = frame?.item ?: item" in source)
        check("targetState = displayedItem" in source)
        check("delay(1_500L)" in source && "if (frame?.itemId != item?.id) frame = null" in source)
        check("onClick = { selectThumbnail(index); onOpenDetail(media.seriesId ?: media.id) }" in source)
        check("exposureTracker.onDraw(accountScope, displayLayer" in source)
    }
}
