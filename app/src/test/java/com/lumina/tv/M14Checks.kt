package com.lumina.tv

import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.screens.*
import java.io.File
import kotlinx.coroutines.*

/** Exercises the production routing/viewport/retry policies without an Android device. */
object M14Checks {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        initialAndReturn()
        retryAndFallback()
        verticalRoutes()
        focusAndViewport()
        recommendationPool()
        sourceContracts()
        println("M14 PASS items=7: focus map; initial/return; local focus/viewport; Hero membership; vertical fallback; asynchronous categories; 24 recommendations")
    }

    private val heroIds = (0 until 24).map { "hero-$it" }
    private val rows = listOf(
        HomeFocusRow("resume", listOf("r0", "r1", "r2"), 1),
        HomeFocusRow("view-a", listOf("a0", "a1"), 2),
        HomeFocusRow("view-loading", emptyList(), 3),
        HomeFocusRow("view-b", (0..8).map { "b$it" }, 4),
    )

    private fun initialAndReturn() {
        val memory = HomeFocusMemory()
        val first = homeInitialTargets(memory, heroIds, rows)
        check(first == listOf(HomeFocusTarget("hero", "hero-0"), HomeNavTarget))
        check(memory.hasRequestedInitialFocus)
        val savedMemory = with(HomeFocusMemory.Saver) {
            with(object : androidx.compose.runtime.saveable.SaverScope {
                override fun canBeSaved(value: Any) = true
            }) { save(memory) }
        }
        check(HomeFocusMemory.Saver.restore(checkNotNull(savedMemory))!!.hasRequestedInitialFocus)
        for (saved in listOf(HomeFocusTarget("hero", "hero-17"), HomeFocusTarget("resume", "r2"),
            HomeFocusTarget("nav", "search"), HomeFocusTarget("nav", "settings"))) {
            memory.lastTarget = saved
            repeat(10) { check(homeInitialTargets(memory, heroIds, rows).first() == saved) }
        }
        val savedView = HomeFocusTarget("view-b", "b5")
        memory.lastTarget = savedView
        memory.lastTarget = HomeFocusTarget("nav", "favorites")
        memory.restoreHomeContent()
        check(homeInitialTargets(memory, emptyList(), rows).first() == savedView)
        check(homeInitialTargets(memory, heroIds, rows).first() == savedView)
        memory.lastTarget = HomeFocusTarget("resume", "removed")
        val empty = listOf(HomeFocusRow("empty", listOf("browse"), 0)) + rows.drop(1)
        check(homeInitialTargets(memory, emptyList(), empty).first() == HomeFocusTarget("empty", "browse"))
        check(homeUpTargets(empty, "view-a", 1, HomeNavTarget).first().section == "empty")
        check(homeUpTargets(empty, "empty", 0, HomeNavTarget) == listOf(HomeNavTarget))
        check(homeInitialTargets(memory, heroIds, rows).first() == first.first())
        check(homeInitialTargets(HomeFocusMemory(), emptyList(), emptyList()).last() == HomeNavTarget)
        println("M14 initial PASS: first thumbnail once; 40 returns restore hero/content/search/settings; removed anchor falls back")
    }

    private suspend fun retryAndFallback() {
        val attempts = mutableListOf<String>()
        val failures = mutableListOf<String>()
        var frames = 0
        val result = requestHomeFocus(listOf("thumbnail-0", "nav"), prepare = {},
            request = { target -> attempts += target; if (target.startsWith("thumbnail")) error("not attached") else true },
            nextFrame = { frames++ }, failed = { target, attempt, reason -> failures += "$target:$attempt:$reason" })
        check(result == "nav" && attempts == listOf("thumbnail-0", "thumbnail-0", "nav") && frames == 3)
        check(failures.size == 2 && failures.all { "not attached" in it })
        var readyAttempts = 0
        check(requestHomeFocus(listOf("thumbnail-0", "nav"), prepare = {},
            request = { ++readyAttempts == 2 }, nextFrame = {}, failed = { _, _, _ -> }) == "thumbnail-0")
        check(readyAttempts == 2)
        val declined = mutableListOf<String>()
        check(requestHomeFocus(listOf("resume", "library", "nav"), prepare = {},
            request = { declined += it; it == "library" }, nextFrame = {}, failed = { _, _, _ -> }) == "library")
        check(declined == listOf("resume", "resume", "library"))
        check(requestHomeFocus(listOf("nav"), prepare = {}, request = { false }, nextFrame = {}, failed = { _, _, _ -> }) == null)
        try {
            requestHomeFocus(listOf("old", "nav"), prepare = { throw CancellationException("new input") },
                request = { error("stale focus request") }, nextFrame = {}, failed = { _, _, _ -> error("cancel swallowed") })
            error("cancellation swallowed")
        } catch (_: CancellationException) { }
        println("M14 retry PASS: unattached/rejected focus retries once, logs, advances; cancellation stops stale request")
    }

    private fun verticalRoutes() {
        val selected = HomeFocusTarget("hero", "hero-17")
        check(homeDownTargets(rows).first() == HomeFocusTarget("resume", "r0"))
        check(homeDownTargets(rows.drop(1)).first() == HomeFocusTarget("view-a", "a0"))
        check(homeDownTargets(emptyList()) == listOf(HomeNavTarget))
        check(homeDownTargets(listOf(HomeFocusRow("empty", listOf("browse"), 1))).first().section == "empty")
        check(homeUpTargets(rows, "resume", 2, selected).first() == selected)
        for (column in 0..8) {
            check(homeUpTargets(rows, "view-a", column, selected).first() == HomeFocusTarget("resume", "r${column.coerceAtMost(2)}"))
        }
        check(homeDownTargets(rows, "view-a", 1).first() == HomeFocusTarget("view-b", "b1"))
        check(homeUpTargets(rows, "view-b", 8, selected).first() == HomeFocusTarget("view-a", "a1"))
        println("M14 vertical PASS: adjacent rows, skip skeletons, empty fallback, selected thumbnail, clamped columns")
    }

    private fun focusAndViewport() {
        val focus = HomeHeroFocusState()
        check(focus.update(true) && focus.fullOverview)
        var overviewTransitions = 0
        var scrollEffects = 0
        for (index in List(100) { it % 3 }) {
            check(homeHeroSelectedIndex(index, 24) == index)
            val before = focus.fullOverview
            check(!focus.update(true))
            if (focus.fullOverview != before) overviewTransitions++
            if (homeItemOutsideViewport(index * 168, 152, 0, 920)) scrollEffects++
        }
        check(overviewTransitions == 0 && scrollEffects == 0 && focus.fullOverview)
        val before = focus.fullOverview
        focus.update(false)
        if (focus.fullOverview != before) overviewTransitions++
        focus.update(false)
        check(!focus.fullOverview && overviewTransitions == 1)
        check(homeItemOutsideViewport(null, 152, 0, 920))
        check(homeItemOutsideViewport(840, 152, 0, 920))
        check(homeItemOutsideViewport(-1, 152, 0, 920))
        check(!homeItemOutsideViewport(0, 152, 0, 920))
        println("M14 focus PASS: 100 visible index 0/1/2 transitions -> 0 scrolls, full overview retained; exit transitions once")
    }

    private fun recommendationPool() {
        for (size in listOf(0, 3, 24, 30)) {
            val latest = (0 until size).map { MediaItem("id-$it", "Movie $it", backdropTag = "wide-$it") }
            check(homeHeroLists(latest, emptyList()).recommendations.size == minOf(size, 24))
            check(pickHeroItems(latest, emptySet(), seed = 1L).size == minOf(size, 24))
        }
        var position = 0
        repeat(23) { position = homeHeroSelectedIndex(position + 1, 24); check(position == it + 1) }
        check(position == 23 && homeHeroNextIndex(position, 24) == 0)
        check(HomeHeroSpec.COUNT == 24 && HomeHeroSpec.VISIBLE_COUNT == 5.5f)
        check(HomeHeroSpec.THUMB_WIDTH == 152f && HomeHeroSpec.GAP == 16f && HomeHeroSpec.AUTO_MS == 8_000L)
        check(HomeHeroTiming(8_000L).afterManual(10_000L).nextAtMs == 40_000L)
        println("M14 pool PASS: sizes 0/3/24/30 -> 0/3/24/24; 23 right moves reach item 24; wrap/geometry/timing unchanged")
    }

    private fun sourceContracts() {
        val root = if (File("src/main").isDirectory) File(".") else File("app")
        fun source(path: String) = root.resolve("src/main/java/com/lumina/tv/$path").readText()
        val home = source("ui/screens/HomeScreen.kt")
        val focus = source("ui/screens/HomeFocus.kt")
        val hero = home.substringAfter("private fun Hero(").substringBefore("private fun HeroThumbnail(")
        val card = home.substringAfter("private fun HeroThumbnail(").substringBefore("private fun HeroDescription(")
        val posters = source("ui/components/Components.kt").substringAfter("fun PosterCard(")
        val category = home.substringAfter("private fun MediaLibrary(").substringBefore("internal fun libraryCategoryCountLabel")
        val heroHeightLine = home.lineSequence().first { "val heroHeight =" in it }.trim()
        check(heroHeightLine == "val heroHeight = maxHeight" && "currentIndex" !in heroHeightLine)
        check("hasRequestedInitialFocus" in focus && "homeInitialTargets(focusMemory, heroIds, homeRows)" in home)
        val rowsUi = home.substringAfter("val homeRowsUi:").substringBefore("val heroIds =")
        check("if (resume.isEmpty())" in rowsUi && "favorites" !in rowsUi && "HomeRowKind.Libraries" !in home)
        check("index + (if (showHomeHero) 1 else 0)" in rowsUi && "HomeRowKind.View, loading = true" in rowsUi)
        check("if (showHomeHero) resetToHero() else homeFocus.navigate(listOf(HomeFocusTarget(\"empty\", \"browse\")" in home)
        check("HomeNoAutomaticFocusScroll" in home && "heroFocus.update(it)" in home)
        check(home.split("LocalBringIntoViewSpec provides menuFocusScroll").size == 3)
        check("Key.DirectionRight -> listOfNotNull(row?.at(column + 1)) + HomeNavTarget" in home)
        // M30 shares the stable source with dialog windows through the theme provider.
        val theme = source("ui/theme/Theme.kt")
        check("val hazeState = LocalGlassBackdrop.current" in home &&
            "val backdrop = remember { HazeState() }" in theme &&
            "LocalGlassBackdrop provides backdrop" in theme && ".hazeSource(hazeState)" in hero)
        check("animateScrollToItem" !in home && "animateContentSize" !in home && "Modifier.scale(" !in home)
        check("var isFocused by remember(media.id)" in card && "Animatable(1f)" in card && ".graphicsLayer" in card)
        check("currentIndex" !in card && "focusedIndex" !in card && "selected:" !in card)
        val thumbnailItems = hero.substringAfter("itemsIndexed(enrichedItems")
        check("currentIndex" !in thumbnailItems && "selected =" !in thumbnailItems)
        val event = card.substringAfter(".onFocusChanged {").substringBefore(".onPreviewKeyEvent")
        check("selectThumbnail" !in event && "scrollToItem" !in event)
        check("down = downFocus" in card && "section == \"resume\"" in home && "selectedThumbnail()" in home)
        check("var focused by remember(item.id)" in posters && ".graphicsLayer" in posters && "delay(120)" !in posters)
        check("focusedLibraryId:" !in category && "focusedIndex" !in category && "onFocused = {" in category)
        check("client.get" !in category && "getItemsPage(" !in category)
        check("LaunchedEffect(tab, selectedLibrary, gridStateKey, userDataRevision, client)" in home)
        check("HomeRowSkeleton(selectedLibrary?.name.orEmpty())" in home)
        check("HomeHeroSpec.COUNT" in source("ui/screens/HomeHeroSelection.kt"))
        val map = root.resolve("../docs/M14-focusmap.md")
        check(map.isFile && listOf("首页", "搜索页", "收藏页", "详情页", "设置页", "recListState").all { it in map.readText() })
        println("M14 wiring PASS: pre-edit focus map, first thumbnail, observed retries, explicit up/down, local graphicsLayer, async categories")
    }
}
