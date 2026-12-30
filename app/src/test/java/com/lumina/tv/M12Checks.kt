package com.lumina.tv

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.screens.*
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.*

/** Offline tests use the same selection, deadlines and image loader policy as HomeScreen. */
object M12Checks {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        geometry()
        independentListsAndMetadata()
        selectionAndTiming()
        fallbackLoading()
        prefetchFrames()
        lowMemoryFrames()
        val episode = MediaItem("ep", "第 1 集", "Episode", seriesName = "繁花")
        check(resumeDisplayTitle(episode) == "繁花")
        listOf("", "  ", "第 1 集", "第十集", "S01E02", " s3e7 ", "EP04").forEach {
            check(resumeDisplayTitle(episode.copy(name = it, seriesName = " ")) == "未命名剧集")
        }
        check(resumeDisplayTitle(episode.copy(name = "第 1 集 初遇", seriesName = null)) == "第 1 集 初遇")
        check(resumeDisplayTitle(MediaItem("movie", "1917", "Movie")) == "1917")
        imageMemory()
        homeWiring()
        println("M12 PASS: up to 24 tagged backdrops; 152/85.5/16 and 5.5 visible; independent resume; selection; 8000ms/30000ms; indexed Backdrop fallback; local 120ms Crossfade")
    }

    private fun close(actual: Float, expected: Float) = check(abs(actual - expected) < 0.001f) { "$actual != $expected" }

    private fun geometry() {
        close(HomeHeroSpec.THUMB_WIDTH / HomeHeroSpec.THUMB_HEIGHT, 16f / 9f)
        close(homeHeroRowWidth(), 916f)
        check(homeHeroRowWidth() < 960f)
        val sixthStart = 5 * (HomeHeroSpec.THUMB_WIDTH + HomeHeroSpec.GAP)
        close((homeHeroRowWidth() - sixthStart) / HomeHeroSpec.THUMB_WIDTH, 0.5f)
        check(6 * HomeHeroSpec.THUMB_WIDTH + 5 * HomeHeroSpec.GAP > homeHeroRowWidth())
        // The conflicting acceptance numbers are checked explicitly, not used as the UI dimensions.
        close(168f / 94.5f, 16f / 9f)
        close(homeHeroRowWidth(168f, 16f, 5.3f), 970.4f)
        check(homeHeroRowWidth(168f, 16f, 5.3f) > 960f)
        check(HomeHeroSpec.CORNER == 12f && HomeHeroSpec.BORDER == 3f && HomeHeroSpec.SELECTED_SCALE == 1.04f)
        println("M12 geometry PASS: body=916dp viewport (5 full + half sixth); alternate 168/94.5/16 at 5.3 requires 970.4dp, exceeding 960dp")
    }

    private fun independentListsAndMetadata() {
        val latest = (0..29).map { MediaItem("new-$it", "New $it", "Movie", imageTag = "primary", backdropTag = "wide") }
        val resume = listOf(MediaItem("resume-only", "Continue", "Episode", positionTicks = 123_000L))
        val lists = homeHeroLists(listOf(latest[0], latest[0]) + latest.drop(1), resume)
        check(lists.recommendations.map { it.id } == latest.take(minOf(latest.size, 24)).map { it.id })
        check(lists.continueWatching === resume)
        check(lists.recommendations.none { it.id == "resume-only" })
        check(homeHeroLists(latest, resume.reversed()).recommendations == lists.recommendations)
        check(homeHeroLists(emptyList(), resume).recommendations.isEmpty())
        check(homeHeroLists(latest.take(2), resume).recommendations.size == 2)
        check(homeHeroLists(listOf(latest[0].copy(id = "")), resume).recommendations.isEmpty())
        val invalid = listOf(latest[0].copy(backdropTag = null), latest[1].copy(
            backdropTag = " ", backdropTags = mapOf(-1 to "invalid", 0 to " ")))
        check(homeHeroLists(invalid, resume).recommendations.isEmpty())
        check(homeHeroLists(invalid + latest, resume).recommendations == lists.recommendations)
        check(pickHeroItems(invalid, emptySet()).isEmpty())
        check(pickHeroItems(invalid + latest.take(2), emptySet()).toSet() == latest.take(2).toSet())
        val detail = latest[0].copy(overview = "Overview", year = 2026, genres = listOf("Drama"),
            communityRating = 8.5, backdropTags = mapOf(0 to "wide"), logoTag = "clearlogo")
        val enriched = homeHeroMetadata(latest[0], detail)
        check(enriched.overview == "Overview" && enriched.year == 2026 && enriched.genres == listOf("Drama"))
        check(enriched.communityRating == 8.5 && enriched.backdropTags == mapOf(0 to "wide") && enriched.logoTag == "clearlogo")
        check(enriched.imageTag == "primary")
        check(homeHeroMetadata(enriched, latest[0]) == enriched)
        check(homeHeroMetadata(enriched, detail.copy(id = "stale")) == enriched)
        check(homeHeroMetadata(enriched, null) == enriched)
    }

    private fun selectionAndTiming() {
        val recommendations = homeHeroLists((0..8).map { MediaItem("$it", "$it", backdropTag = "wide") }, emptyList()).recommendations
        var heroIndex = 0
        for (thumbnail in listOf(3, 5, 1, 0)) {
            heroIndex = homeHeroSelectedIndex(thumbnail, recommendations.size)
            check(recommendations[heroIndex].id == "$thumbnail")
        }
        check(homeHeroNextIndex(5, 6) == 0 && homeHeroNextIndex(0, 6) == 1)
        check(homeHeroSelectedIndex(5, 2) == 1 && homeHeroSelectedIndex(-1, 6) == 0)
        check(homeHeroNextIndex(5, 0) == 0 && homeHeroNextIndex(0, 1) == 0)
        var timing = HomeHeroTiming(8_000L)
        check(timing.remainingMs(7_999L) == 1L && timing.remainingMs(8_000L) == 0L)
        timing = timing.afterManual(4_000L)
        check(timing.remainingMs(8_000L) == 26_000L)
        check(timing.remainingMs(33_999L) == 1L && timing.remainingMs(34_000L) == 0L)
        timing = timing.afterManual(20_000L)
        check(timing.remainingMs(34_000L) == 16_000L)
        check(timing.onForeground(25_000L).nextAtMs == 50_000L)
        check(timing.onForeground(60_000L).nextAtMs == 68_000L)
        timing = timing.afterAutomatic(50_000L)
        check(timing.remainingMs(57_999L) == 1L && timing.remainingMs(58_000L) == 0L)
        check(homeHeroAutoAllowed(false, false, 6))
        check(!homeHeroAutoAllowed(true, false, 6) && !homeHeroAutoAllowed(false, true, 6))
        check(!homeHeroAutoAllowed(false, false, 1))
        // Manual selection stays available under either animation downgrade.
        check(homeHeroSelectedIndex(4, 6) == 4)
        check(HomeHeroSpec.CROSSFADE_MS == 120)
    }

    private suspend fun fallbackLoading() = coroutineScope {
        val client = EmbyClient("https://example.invalid")
        try {
            val posterOnly = MediaItem("film", "Film", imageTag = "primary")
            val primary = homeHeroImageCandidates(client, posterOnly, 1280, 620)
            check(primary.isEmpty())
            check(loadHomeHeroImage<String>(primary) { error("Poster must never be requested") } == null)
            check(homeHeroImageCandidates(client, posterOnly.copy(imageTag = null), 1280, 620).isEmpty())
            val wide = posterOnly.copy(backdropTag = "wide", backdropTags = mapOf(2 to "wide2", -1 to "bad", 0 to " "))
            check(homeHeroLists(listOf(wide.copy(backdropTag = null)), emptyList()).recommendations.size == 1)
            val candidates = homeHeroImageCandidates(client, wide, 1280, 620)
            check(candidates.size == 2 && candidates.all { it.source == "emby" && "/Images/Primary" !in it.url })
            check("/Images/Backdrop/0?" in candidates[0].url && "/Images/Backdrop/2?" in candidates[1].url)
            val tried = mutableListOf<String>()
            val loaded = loadHomeHeroImage(candidates) { candidate ->
                tried += candidate.url
                if (candidate == candidates.last()) "decoded-wide2" else null
            }
            check(tried == candidates.map { it.url })
            check(loaded == (candidates.last() to "decoded-wide2"))
            check(loadHomeHeroImage<String>(candidates) { null } == null)
            val ready = CompletableDeferred<Unit>()
            val loading = async {
                loadHomeHeroImage(candidates) { ready.await(); "ready-frame" }
            }
            yield()
            check(!loading.isCompleted) // A loading/failed image is never published as the replacement.
            ready.complete(Unit)
            check(loading.await()?.second == "ready-frame")
            val cancelled = async { loadHomeHeroImage<String>(candidates) { throw CancellationException("screen closed") } }
            try { cancelled.await(); error("Cancellation must propagate") } catch (_: CancellationException) { }
        } finally { client.close() }
    }

    private suspend fun prefetchFrames() = coroutineScope {
        val owner = Job(coroutineContext.job)
        val scope = CoroutineScope(owner + Dispatchers.Unconfined)
        val items = (0..8).toList()
        val gates = items.associateWith { CompletableDeferred<String?>() }
        val started = mutableListOf<Int>()
        val shown = mutableListOf<String>()
        val cancelled = mutableListOf<Int>()
        val prefetch = HomeHeroPrefetch<Int, String>(scope, lowMemory = false, distance = { a, b ->
            val delta = kotlin.math.abs(a - b)
            minOf(delta, items.size - delta)
        }, load = { id ->
            started += id
            try { gates.getValue(id).await() } catch (e: CancellationException) {
                cancelled += id
                throw e
            }
        }, publish = { shown += it })
        fun select(index: Int) = prefetch.select(prefetch.window(items, index) { it })
        try {
            check(prefetch.window(emptyList<Int>(), 0) { it }.isEmpty())
            check(prefetch.window(listOf(0), 1) { it } == listOf(0))
            check(prefetch.window(listOf(0, 1), 1) { it } == listOf(1, 0))
            check(prefetch.window(items, 8) { it } == listOf(8, 0, 1))
            select(0)
            check(started == listOf(0, 1, 2))
            select(1) // A running prefetch becomes the current request.
            check(started == listOf(0, 1, 2) && cancelled.isEmpty())
            gates.getValue(2).complete("two")
            check(shown.isEmpty() && started == listOf(0, 1, 2, 3))
            gates.getValue(1).complete("one")
            gates.getValue(0).complete("stale")
            check(shown == listOf("one"))
            select(2)
            select(1)
            check(shown == listOf("one", "two", "one") && started == listOf(0, 1, 2, 3, 4))
            select(6) // Disjoint with a free slot.
            check(started.last() == 6 && cancelled.isEmpty())
            select(7) // Overlapping windows preserve the current loads.
            check(started.last() == 6 && cancelled.isEmpty())
        } finally {
            owner.cancelAndJoin()
        }
        check(cancelled.sorted() == listOf(3, 4, 6))

        val jumpOwner = Job(coroutineContext.job)
        val jumpScope = CoroutineScope(jumpOwner + Dispatchers.Unconfined)
        val jumps = (0..11).toList()
        val slow = jumps.associateWith { CompletableDeferred<String?>() }
        started.clear()
        shown.clear()
        cancelled.clear()
        val fast = HomeHeroPrefetch<Int, String>(jumpScope, lowMemory = false, distance = { a, b ->
            val delta = kotlin.math.abs(a - b)
            minOf(delta, jumps.size - delta)
        }, load = { id ->
            started += id
            try { slow.getValue(id).await() } catch (e: CancellationException) {
                cancelled += id
                throw e
            }
        }, publish = { shown += it })
        fun jump(index: Int) = fast.select(fast.window(jumps, index) { it })
        try {
            jump(0)
            check(started == listOf(0, 1, 2))
            jump(6)
            check(cancelled == listOf(0) && started == listOf(0, 1, 2, 6)) {
                "Disjoint jump: started=$started cancelled=$cancelled"
            }
            slow.getValue(6).complete("seven")
            check(shown == listOf("seven"))
            jump(1)
            slow.getValue(1).complete("two")
            check(shown == listOf("seven", "two"))
            check(started.count { it == 1 } == 1 && started.count { it == 2 } == 1)
            check(cancelled == listOf(0))
        } finally {
            jumpOwner.cancelAndJoin()
        }
    }

    private suspend fun lowMemoryFrames() = coroutineScope {
        val loads = mutableListOf<Int>()
        val shown = mutableListOf<Int>()
        val prefetch = HomeHeroPrefetch<Int, Int>(this, lowMemory = true,
            load = { loads += it; it }, publish = { shown += it })
        for (index in listOf(2, 0, 2)) {
            val window = prefetch.window(listOf(0, 1, 2), index) { it }
            check(window == listOf(index))
            prefetch.select(window)
            yield()
            check(shown.last() == index)
        }
        check(loads == listOf(2, 0, 2) && shown == loads)

        // Even with a single slot, cancellation inside the loader cannot strand the latest frame.
        val first = CompletableDeferred<Int>()
        val retry = HomeHeroPrefetch<Int, Int>(CoroutineScope(coroutineContext + Dispatchers.Unconfined),
            lowMemory = true, load = { if (it == 0) first.await() else it }, publish = { shown += it })
        retry.select(listOf(0))
        retry.select(listOf(1))
        check(shown.last() == 2)
        first.cancel()
        check(shown == listOf(2, 0, 2, 1))
    }

    private fun imageMemory() {
        val size = com.lumina.tv.ui.components.MediaImageSize(2560, 1440)
        var heap = 150L * 1024 * 1024
        val bitmap = Any()
        val displayed = listOf(HeroAllocation(bitmap, 12L * 1024 * 1024))
        val memory = HeroPrefetchMemory(size, false, { heap }, { displayed }) { it }
        val alias = HeroAllocation(bitmap, displayed.single().bytes)
        check(memory.canPrefetch(listOf(alias), 1))
        check(!memory.canPrefetch(listOf(HeroAllocation(Any(), alias.bytes)), 1))
        check(memory.requestSize() == size)
        heap = 12L * 1024 * 1024
        check(!memory.canPrefetch(emptyList(), 0) && memory.requestSize().width < size.width)
    }

    private fun homeWiring() {
        val root = if (File("src/main").isDirectory) File(".") else File("app")
        val home = root.resolve("src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt").readText()
        val hero = home.substringAfter("private fun Hero(").substringBefore("private fun RowSection(")
        val resume = root.resolve("src/main/java/com/lumina/tv/data/EmbyClient.kt").readText()
            .substringAfter("suspend fun getResume(").substringBefore("parseItems(arr)")
        check("SeriesName" in resume && "LastPlayedDate" in resume)
        check("fun resumeDisplayTitle(" in home && "displayTitle = ::resumeDisplayTitle" in home)
        check("titleOverride = displayTitle?.invoke(media)" in home)
        check("c.getLatestResult(null, 24).getOrThrow()" in home)
        check("homeLists.recommendations, emptyList(), emptyList(), emptyList()" in home)
        check("&& homeLists.recommendations.isNotEmpty()" in home && "if (showHomeHero) item(" in home)
        check("RowSection(\"继续观看\", homeLists.continueWatching" in home)
        check("selectedThumbnail = ::selectedThumbnailFocus" in home && "selectedThumbnail()" in home)
        check("selection.intValue = homeHeroSelectedIndex(index, items.size)" in hero)
        check("onNavigate = { step -> navigateThumbnail(index + step) }" in hero)
        check("selectThumbnail" !in hero.substringAfter("private fun HeroThumbnail(").substringBefore("private fun HeroDescription("))
        check("save = { it.nextAtMs }, restore = { HomeHeroTiming(it) }" in hero)
        check("onOpenDetail(media.seriesId ?: media.id)" in hero)
        check("onPlay" !in hero && "rememberPlayableItemAction" !in hero && "FocusSurface(" !in hero)
        check("立即播放" !in hero && "查看详情" !in hero && "继续播放" !in hero)
        check("Arrangement.spacedBy(HomeHeroSpec.GAP.dp)" in hero && "itemsIndexed(enrichedItems" in hero)
        check("targetState = frame, animationSpec = tween(fadeMs)" in hero)
        val artwork = hero.substringAfter("val heroImageSize =").substringBefore("val accountScope =")
        check("HomeHeroPrefetch(this, lowMemory, ::loadFrame, distance =" in artwork && "collectLatest" !in artwork)
        check("lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED)" in artwork)
        check(".collect { prefetch.select(it) }" in artwork && ".crossfade(false)" in artwork)
        check("drawable.bitmap.asImageBitmap()" in hero && "if (removeAnimations || lowMemory) 0" in hero)
        check("ContentScale.Crop" in hero && "0.45f to Ink.copy(alpha = 0f)" in hero && "1.00f to Ink.copy(alpha = 0.92f)" in hero)
        check(".hazeSource(hazeState)" in hero && "LocalPosterFocusEnvironment.current.lowEnd" in hero)
        check("registerContentObserver(" in home && "unregisterContentObserver(observer)" in home)
        check("key(currentIndex)" !in hero && "positionTicks" !in hero)
    }
}
