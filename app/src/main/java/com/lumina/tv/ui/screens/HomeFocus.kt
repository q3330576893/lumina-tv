package com.lumina.tv.ui.screens

import com.lumina.tv.ui.components.recoverFocus
import androidx.compose.ui.focus.FocusDirection

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel

internal data class HomeFocusTarget(val section: String, val id: String)
internal data class HomeFocusRow(val section: String, val ids: List<String>, val listIndex: Int) {
    fun at(column: Int): HomeFocusTarget? = ids.getOrNull(column.coerceIn(0, ids.lastIndex.coerceAtLeast(0)))
        ?.let { HomeFocusTarget(section, it) }
}

internal val HomeNavTarget = HomeFocusTarget("nav", "home")

/** Membership of the Hero focus group is independent of its selected movie. */
internal class HomeHeroFocusState {
    var fullOverview = false
        private set
    fun update(hasFocus: Boolean): Boolean {
        val entering = hasFocus && !fullOverview
        fullOverview = hasFocus
        return entering
    }
}

/** Focus history is saved, but is not observable UI state shared by every card. */
@Stable
internal class HomeFocusMemory {
    var hasRequestedInitialFocus = false
    private var lastContent: HomeFocusTarget? = null
    var lastTarget: HomeFocusTarget? = null
        set(value) {
            field = value
            if (value?.section != "nav") lastContent = value
        }

    fun restoreHomeContent() { lastTarget = lastContent }

    var mediaId: String? = null
    var mediaSection: String? = null
    var libraryId: String? = null
    val heroFocus = HomeHeroFocusState()
    val heroHasFocus get() = heroFocus.fullOverview

    companion object {
        val Saver = listSaver<HomeFocusMemory, Any>(
            save = { listOf(it.hasRequestedInitialFocus, it.lastTarget?.section.orEmpty(),
                it.lastTarget?.id.orEmpty(), it.mediaId.orEmpty(), it.mediaSection.orEmpty(), it.libraryId.orEmpty()) },
            restore = { values -> HomeFocusMemory().apply {
                hasRequestedInitialFocus = values[0] as Boolean
                val section = values[1] as String
                if (section.isNotEmpty()) lastTarget = HomeFocusTarget(section, values[2] as String)
                mediaId = (values[3] as String).ifEmpty { null }
                mediaSection = (values[4] as String).ifEmpty { null }
                libraryId = (values[5] as String).ifEmpty { null }
            } },
        )
    }
}

/** One request stream owns entry, return and directional movement. New input cancels stale work. */
@Stable
internal class HomeFocusRegistry {
    private val requesters = mutableMapOf<HomeFocusTarget, FocusRequester>()
    private val rows = mutableMapOf<String, LazyListState>()
    private val focused = mutableSetOf<FocusRequester>()
    val requests = Channel<List<HomeFocusTarget>>(Channel.CONFLATED)
    var entryRestored = false
    fun hasFocusInSection(section: String): Boolean = requesters.any { (target, requester) ->
        target.section == section && requester in focused
    }
    fun requester(target: HomeFocusTarget) = requesters.getOrPut(target) { FocusRequester() }
    fun rowState(section: String) = rows.getOrPut(section) { LazyListState() }
    fun navigate(targets: List<HomeFocusTarget>) { requests.trySend(targets.distinct()) }
    fun observe(requester: FocusRequester, hasFocus: Boolean) {
        if (hasFocus) focused.add(requester) else focused.remove(requester)
    }
    fun request(requester: FocusRequester, direction: FocusDirection = FocusDirection.Next): Boolean {
        return recoverFocus(direction, listOf(requester)) && requester in focused
    }
}

internal fun Modifier.observeHomeFocus(requester: FocusRequester, registry: HomeFocusRegistry): Modifier =
    onFocusChanged { registry.observe(requester, it.isFocused) }

internal fun homeInitialTargets(
    memory: HomeFocusMemory, heroIds: List<String>, rows: List<HomeFocusRow>,
): List<HomeFocusTarget> {
    val first = heroIds.firstOrNull()?.let { HomeFocusTarget("hero", it) } ?: homeDownTargets(rows).first()
    if (!memory.hasRequestedInitialFocus) {
        memory.hasRequestedInitialFocus = true
        return listOf(first, HomeNavTarget).distinct()
    }
    val saved = memory.lastTarget
    val valid = saved?.takeIf { target ->
        when (target.section) {
            "hero" -> target.id in heroIds
            "nav" -> target.id in listOf("home", "favorites", "media", "search", "settings", "server")
            else -> rows.any { it.section == target.section && target.id in it.ids }
        }
    }
    return listOfNotNull(valid, first, HomeNavTarget).distinct()
}

internal fun homeDownTargets(rows: List<HomeFocusRow>, section: String = "hero", column: Int = 0): List<HomeFocusTarget> {
    val start = if (section == "hero") 0 else rows.indexOfFirst { it.section == section } + 1
    return rows.drop(start.coerceAtLeast(0)).mapNotNull { it.at(column) } + HomeNavTarget
}

internal fun homeUpTargets(
    rows: List<HomeFocusRow>, section: String, column: Int, selectedHero: HomeFocusTarget,
): List<HomeFocusTarget> {
    val previous = rows.takeWhile { it.section != section }.asReversed()
    return (previous.mapNotNull { it.at(column) } + selectedHero + HomeNavTarget).distinct()
}

/** A transformed focus ring must not move a list when the untransformed item is visible. */
internal fun homeItemOutsideViewport(offset: Int?, size: Int, start: Int, end: Int): Boolean =
    offset == null || offset < start || offset + size > end

internal fun LazyListState.needsFocusScroll(index: Int): Boolean {
    val layout = layoutInfo
    val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
    return homeItemOutsideViewport(item?.offset, item?.size ?: 0, layout.viewportStartOffset, layout.viewportEndOffset)
}

internal fun LazyGridState.needsFocusScroll(index: Int): Boolean {
    val layout = layoutInfo
    val item = layout.visibleItemsInfo.firstOrNull { it.index == index }
    return homeItemOutsideViewport(item?.offset?.y, item?.size?.height ?: 0, layout.viewportStartOffset, layout.viewportEndOffset)
}

/** Check observed focus, not merely absence of an exception. Retry once after attachment, then advance. */
internal suspend fun <T> requestHomeFocus(
    targets: List<T>,
    prepare: suspend (T) -> Unit,
    request: (T) -> Boolean,
    nextFrame: suspend () -> Unit,
    failed: (T, Int, String) -> Unit,
): T? {
    for (target in targets.distinct()) {
        repeat(2) { attempt ->
            try {
                prepare(target)
                nextFrame()
                if (request(target)) return target
                failed(target, attempt + 1, "requestFocus returned false")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: IllegalStateException) {
                failed(target, attempt + 1, failure.message ?: "requester not attached")
            }
        }
    }
    return null
}

/** Home explicitly scrolls only when a destination is outside its viewport. */
@OptIn(ExperimentalFoundationApi::class)
internal object HomeNoAutomaticFocusScroll : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float) = 0f
}
