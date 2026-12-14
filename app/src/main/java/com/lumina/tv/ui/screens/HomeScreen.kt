@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.lumina.tv.ui.screens

import com.lumina.tv.data.ImageSizes

import com.lumina.tv.ui.components.TvFocusBoundary

import com.lumina.tv.ui.components.requestTvFocus

import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaStroke
import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.PosterFocusSpec
import com.lumina.tv.ui.theme.TvSafeArea

import com.lumina.tv.data.catchingRequest

import android.util.Log
import android.app.Activity
import android.app.ActivityManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MutableIntState
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import com.lumina.tv.ui.components.TvFocusDropdownMenu as DropdownMenu
import com.lumina.tv.ui.components.TvFocusAlertDialog as AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.zIndex
import com.lumina.tv.ui.components.mediaImagePlaceholder
import com.lumina.tv.ui.components.rememberMediaImageSize
import com.lumina.tv.ui.components.rememberSizedMediaImage
import com.lumina.tv.ui.components.MediaPlaceholderColor
import coil.compose.AsyncImage
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.CachePolicy
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.LibraryView
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.ItemsPage
import com.lumina.tv.diag.PageLog
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.FocusScale
import com.lumina.tv.ui.components.TopLightBorderSpec
import com.lumina.tv.ui.components.topLightBorder
import com.lumina.tv.ui.components.GlassTone
import com.lumina.tv.ui.components.glassSurface
import com.lumina.tv.ui.components.LoadingView
import com.lumina.tv.ui.components.PosterCard
import com.lumina.tv.ui.components.ResumeRemovalPill
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.enterSpring
import com.lumina.tv.ui.theme.exitTween
import com.lumina.tv.ui.theme.Ink
import com.lumina.tv.ui.theme.InkSoft
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.ThemeRuntime
import com.lumina.tv.ui.theme.Space
import com.lumina.tv.ui.theme.ShapeScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.lumina.tv.ui.theme.glass.LocalGlassBackdrop
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.sync.withPermit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.repeatOnLifecycle

/** Sentinel for "restore focus to the first card of the grid/row", used by [restoreTargetId]. */
private const val RESTORE_FIRST = "\u0000restore-first"

private fun isGridNavKey(key: Key): Boolean = when (key) {
    Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight,
    Key.DirectionCenter, Key.Enter -> true
    else -> false
}

private enum class HomeTab(val label: String) {
    Recommend("推荐"),
    Media("媒体库"),
    Movies("电影"),
    Series("剧集"),
    Favorites("收藏"),
}

internal fun collectionTypeToItemTypes(type: String?): String = when (type?.lowercase(java.util.Locale.ROOT)) {
    "movies" -> "Movie"
    "tvshows" -> "Series"
    "music" -> "Audio,MusicAlbum"
    "boxsets" -> "BoxSet"
    else -> "Movie,Series,Video"
}

internal enum class HomeRowKind { Empty, Resume, Libraries, Favorites, View }

internal data class HomeRowUi(
    val key: String,
    /** 行标题元数据；当前 UI 仍使用 RowSection 的字面标题（受 M12Checks 源码断言约束），此字段待后续统一。 */
    val title: String,
    val kind: HomeRowKind,
    val loading: Boolean,
    val ids: List<String>,
)

@Composable
fun HomeScreen(
    onOpenDetail: (String) -> Unit,
    onPlay: (MediaItem) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onSwitchServer: () -> Unit,
    onLogout: () -> Unit,
    active: Boolean = true,
) {
    val client = AppRuntime.client
    val showHomeHero = AppRuntime.prefs?.showHomeHero ?: true
    val userDataRevision = LibraryCache.userDataRevision
    val context = LocalContext.current
    val homeIdentity = client?.let { com.lumina.tv.data.identityScope(it.baseUrl, it.userId) }
    val focusMemory = rememberSaveable(homeIdentity, saver = HomeFocusMemory.Saver) { HomeFocusMemory() }
    val homeFocus = remember(homeIdentity) { HomeFocusRegistry() }
    val prefetchSemaphore = remember { kotlinx.coroutines.sync.Semaphore(3) }
    val hazeState = LocalGlassBackdrop.current
    LaunchedEffect(context) {
        ThemeRuntime.updateDeviceBlurSupported(
            context.getSystemService(ActivityManager::class.java)?.isLowRamDevice != true,
        )
    }

    var loading by remember { mutableStateOf(LibraryCache.home == null) }
    var error by remember { mutableStateOf<String?>(null) }
    var offline by remember { mutableStateOf(false) }
    var resumeItems by remember(homeIdentity) { mutableStateOf(LibraryCache.home?.resume ?: emptyList()) }
    var resumeFilterVersion by remember { mutableIntStateOf(0) }
    // SharedPreferences filtering runs only when these remember keys change.
    val resume = remember(resumeItems, resumeFilterVersion, client?.let { com.lumina.tv.data.identityScope(it.baseUrl, it.userId) }) {
        AppRuntime.prefs?.visibleResumeItems(resumeItems) ?: resumeItems
    }
    var pendingResumeRemoval by remember { mutableStateOf<MediaItem?>(null) }
    val removeFocus = remember { FocusRequester() }
    var latest by remember(homeIdentity) { mutableStateOf(LibraryCache.home?.latest ?: emptyList()) }
    var movies by remember(homeIdentity) { mutableStateOf(LibraryCache.home?.movies ?: emptyList()) }
    var series by remember(homeIdentity) { mutableStateOf(LibraryCache.home?.series ?: emptyList()) }
    var favorites by remember(homeIdentity) { mutableStateOf(LibraryCache.home?.favorites ?: emptyList()) }
    val favoritesPager = remember(client) {
        client?.let { c -> com.lumina.tv.data.FavoritesPager(
            com.lumina.tv.data.favoritesQueryKey(c.baseUrl, c.userId),
            currentRevision = { LibraryCache.userDataRevision }, fetch = c::getFavorites,
        ) }
    }
    val favoritesGridState = remember(favoritesPager) { LazyGridState() }
    val mediaLibraryGridState = rememberSaveable(client, saver = LazyGridState.Saver) { LazyGridState() }
    var views by remember(homeIdentity) { mutableStateOf(LibraryCache.home?.views ?: emptyList()) }
    var libraryCounts by remember(client, homeIdentity, userDataRevision, views) { mutableStateOf<Map<String, Int?>>(emptyMap()) }

    var tab by rememberSaveable { mutableStateOf(HomeTab.Recommend) }
    var selectedLibraryId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedLibrary = views.firstOrNull { it.id == selectedLibraryId }
    var libraryError by remember { mutableStateOf<String?>(null) }
    var librarySort by rememberSaveable { mutableStateOf(AppRuntime.prefs?.librarySort ?: "date") }
    var librarySortOrder by rememberSaveable { mutableStateOf(AppRuntime.prefs?.librarySortOrder ?: "Descending") }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var restoreSortFocus by remember { mutableStateOf(false) }
    val sortItemRequesters = remember { SORT_LABELS.keys.associateWith { FocusRequester() } }
    var libraryServerMenuOpen by remember { mutableStateOf(false) }
    var reloadToken by remember { mutableStateOf(0) }
    val recListState = rememberLazyListState()
    val gridStates = remember { mutableMapOf<String, LazyGridState>() }
    val gridStateKey = when {
        tab == HomeTab.Media -> libraryBrowseKey(selectedLibraryId ?: "list", librarySort, librarySortOrder)
        else -> "tab:${tab.name}"
    }
    var gridItems by remember(gridStateKey, userDataRevision) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var libraryTotalCount by remember(gridStateKey, userDataRevision) { mutableStateOf<Int?>(null) }
    var gridLoading by remember(gridStateKey, userDataRevision) { mutableStateOf(true) }
    var gridRefreshing by remember(gridStateKey, userDataRevision) { mutableStateOf(false) }
    var gridAppending by remember(gridStateKey, userDataRevision) { mutableStateOf(false) }
    var gridNextIndex by remember(gridStateKey, userDataRevision) { mutableStateOf(0) }
    var gridHasMore by remember(gridStateKey, userDataRevision) { mutableStateOf(false) }
    var gridAppendFailed by remember(gridStateKey, userDataRevision) { mutableStateOf(false) }
    var gridRetryRequested by remember(gridStateKey, userDataRevision) { mutableIntStateOf(0) }
    var gridRetryHandled by remember(gridStateKey, userDataRevision) { mutableIntStateOf(0) }
    val gridState = remember(gridStateKey) {
        gridStates.getOrPut(gridStateKey) { LazyGridState() }
    }
    // 待恢复的滚动位置：null 表示没有待恢复目标（此时才允许把位置写回缓存）
    var pendingGridRestore by remember(gridStateKey, userDataRevision) { mutableStateOf(LibraryCache.gridPosition(gridStateKey)) }
    val homeExceptionHandler = remember {
        CoroutineExceptionHandler { _, throwable ->
            Log.e("HomeScreen", "Unhandled home coroutine failure", throwable)
        }
    }
    val scope = rememberCoroutineScope { homeExceptionHandler }
    val heroTopLogTimes = remember { mutableMapOf<String, Long>() }
    fun heroIsAtTop() = recListState.firstVisibleItemIndex == 0 && recListState.firstVisibleItemScrollOffset == 0
    suspend fun ensureHeroAtTop(source: String) {
        // scrollToItem already owns the list's scroll mutation.
        if (!heroIsAtTop()) recListState.scrollToItem(0)
        val now = android.os.SystemClock.elapsedRealtime()
        val lastLoggedAt = heroTopLogTimes[source]
        if (lastLoggedAt == null || now - lastLoggedAt >= 300L) {
            heroTopLogTimes[source] = now
            PageLog.add("heroTop source=$source index=${recListState.firstVisibleItemIndex} offset=${recListState.firstVisibleItemScrollOffset}")
        }
    }
    fun closeSortMenu() {
        sortMenuOpen = false
        restoreSortFocus = true
    }
    // 保存位置：只有"恢复完成"之后才写回，避免刚进页面时的 (0,0) 把记忆冲掉
    LaunchedEffect(gridStateKey, gridState, pendingGridRestore, userDataRevision) {
        if (tab == HomeTab.Favorites) return@LaunchedEffect
        if (pendingGridRestore != null) return@LaunchedEffect
        snapshotFlow {
            Triple(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset, gridItems.size)
        }.collect { (index, offset, loaded) ->
            if (gridItems.isNotEmpty()) LibraryCache.putGridPosition(gridStateKey, index, offset, loaded)
        }
    }

    // 恢复位置：条目覆盖目标索引后立即滚动，剩余分页后台补齐。
    LaunchedEffect(gridStateKey, gridState, pendingGridRestore, userDataRevision, selectedLibrary) {
        if (tab == HomeTab.Favorites) return@LaunchedEffect
        val target = pendingGridRestore ?: return@LaunchedEffect
        val (wantIndex, wantOffset, wantLoaded) = target
        snapshotFlow { gridLoading }.first { !it }
        if (gridItems.isEmpty()) {
            pendingGridRestore = null
            return@LaunchedEffect
        }
        // 收藏由 FavoritesPager 独立恢复；电影/剧集直接进入滚动恢复。
        while (selectedLibrary != null && librarySort != "random" && gridItems.size <= wantIndex && gridHasMore) {
            val lib = selectedLibrary
            if (client != null) {
                val (sb, so) = sortParams(librarySort, librarySortOrder)
                gridAppending = true
                try {
                    PageLog.add("libraryQuery path=restore SortBy=$sb SortOrder=$so start=$gridNextIndex limit=$LIBRARY_PAGE_SIZE")
                    val page = client.getItems(
                        parentId = lib.id, types = collectionTypeToItemTypes(lib.type),
                        sortBy = sb, sortOrder = so, limit = LIBRARY_PAGE_SIZE, startIndex = gridNextIndex,
                    )
                    currentCoroutineContext().ensureActive()
                    if (page.isNotEmpty()) {
                        gridItems = (gridItems + page).distinctBy { it.id }
                        val progress = libraryAppendProgress(gridNextIndex, gridHasMore, page.size)
                        gridNextIndex = progress.nextIndex
                        gridHasMore = progress.hasMore
                    } else {
                        gridHasMore = false
                        gridAppendFailed = false
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    val progress = libraryAppendProgress(gridNextIndex, gridHasMore, pageSize = null)
                    gridNextIndex = progress.nextIndex
                    gridHasMore = progress.hasMore
                    gridAppendFailed = progress.failed
                    break
                } finally {
                    gridAppending = false
                }
            } else break
        }
        // 列表布局完成后再滚，必要时重试几帧（数据刚到的那一帧 LazyGrid 还没测量）
        PageLog.add("gridRestore phase=scroll index=$wantIndex")
        var attempt = 0
        while (attempt < 3) {
            runCatching { gridState.scrollToItem(wantIndex.coerceAtLeast(0), wantOffset.coerceAtLeast(0)) }
            withFrameNanos { }
            if (gridState.firstVisibleItemIndex == wantIndex) break
            attempt++
        }
        pendingGridRestore = null
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            var backfillPages = 0
            while (selectedLibrary != null && librarySort != "random" && gridItems.size < wantLoaded && gridHasMore && backfillPages < 3) {
                val lib = selectedLibrary
                if (client != null) {
                    val (sb, so) = sortParams(librarySort, librarySortOrder)
                    backfillPages++
                    gridAppending = true
                    try {
                        PageLog.add("gridRestore phase=backfill loaded=${gridItems.size} want=$wantLoaded")
                        val page = client.getItems(
                            parentId = lib.id, types = collectionTypeToItemTypes(lib.type),
                            sortBy = sb, sortOrder = so, limit = LIBRARY_PAGE_SIZE, startIndex = gridNextIndex,
                        )
                        currentCoroutineContext().ensureActive()
                        if (page.isNotEmpty()) {
                            gridItems = (gridItems + page).distinctBy { it.id }
                            val progress = libraryAppendProgress(gridNextIndex, gridHasMore, page.size)
                            gridNextIndex = progress.nextIndex
                            gridHasMore = progress.hasMore
                        } else {
                            gridHasMore = false
                            gridAppendFailed = false
                        }
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        val progress = libraryAppendProgress(gridNextIndex, gridHasMore, pageSize = null)
                        gridNextIndex = progress.nextIndex
                        gridHasMore = progress.hasMore
                        gridAppendFailed = progress.failed
                        break
                    } finally {
                        gridAppending = false
                    }
                } else break
            }
        }
    }
    // 各媒体库视图的横向内容（id → items）
    var viewContents by remember(userDataRevision) { mutableStateOf<Map<String, List<MediaItem>>>(emptyMap()) }
    // One-shot focus restore target. Set only on entry / return-from-detail / library or sort switch,
    // cleared once a card takes focus. Cards never read focusMemory.mediaId, so moving focus no longer
    // invalidates every visible card and no longer re-requests focus in a loop.
    var restoreTargetId by rememberSaveable { mutableStateOf<String?>(null) }
    var lastGridKeyAt by remember { mutableLongStateOf(0L) }
    val gridLogCounter = remember { intArrayOf(0) }
    var resumeRowFocused by remember { mutableStateOf(false) }
    val heroSelection = rememberSaveable(homeIdentity) { mutableIntStateOf(0) }
    var heroResetPending by remember { mutableStateOf(false) }
    var lastExitBackAt by remember { mutableStateOf(0L) }
    val inputModeManager = LocalInputModeManager.current

    LaunchedEffect(resume.isEmpty()) {
        if (resume.isEmpty()) resumeRowFocused = false
    }

    fun resetToHero() {
        focusMemory.mediaId = null
        focusMemory.mediaSection = null
        restoreTargetId = null
        heroResetPending = true
        lastExitBackAt = 0L
    }

    // A genre is an in-page route: Android/TV Back returns to the genre list, then home.
    BackHandler(enabled = active) {
        when {
            sortMenuOpen -> closeSortMenu()
            libraryServerMenuOpen -> libraryServerMenuOpen = false
            tab == HomeTab.Media && selectedLibraryId != null -> {
                selectedLibraryId = null
                gridItems = emptyList()
                restoreTargetId = null
            }
            tab != HomeTab.Recommend -> {
                tab = HomeTab.Recommend
                selectedLibraryId = null
                gridItems = emptyList()
                restoreTargetId = null
                if (showHomeHero && !loading && error == null) resetToHero()
            }
            showHomeHero && !loading && error == null && homeNeedsHeroReset(
                recListState.firstVisibleItemIndex,
                recListState.firstVisibleItemScrollOffset,
                inputModeManager.inputMode == InputMode.Keyboard,
                focusMemory.heroHasFocus,
                heroResetPending,
            ) -> resetToHero()
            else -> {
                val now = android.os.SystemClock.elapsedRealtime()
                if (lastExitBackAt != 0L && now - lastExitBackAt <= 2_000L) {
                    (context as? Activity)?.finish()
                } else {
                    lastExitBackAt = now
                    android.widget.Toast.makeText(context, "\u518D\u6309\u4E00\u6B21\u9000\u51FA", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(reloadToken, client, userDataRevision) {
        loading = true
        AppRuntime.screenLabel = "首页"
        val c = client
        if (c == null) {
            error = "尚未登录"
            loading = false
            return@LaunchedEffect
        }
        val session = AppRuntime.session
        val diskCached = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            session?.let { LibraryCache.readHome(context, it.baseUrl, it.userId) }
        }
        val cached = diskCached ?: LibraryCache.home
        if (cached != null) {
            resumeItems = cached.resume
            latest = cached.latest
            movies = cached.movies
            series = cached.series
            favorites = cached.favorites
            views = cached.views
            loading = false
        }
        error = null
        offline = false
        suspend fun <T> loadRow(request: suspend () -> T, publish: (T) -> Unit): Result<T> {
            val result = catchingRequest { request() }
            currentCoroutineContext().ensureActive()
            if (userDataRevision == LibraryCache.userDataRevision) result.onSuccess(publish)
            return result
        }
        try {
            coroutineScope {
                val rA = async { loadRow({ c.getResume(20) }) { resumeItems = it } }
                val mA = async { loadRow({ c.getItems(types = "Movie", sortBy = "DateCreated", sortOrder = "Descending", limit = 24) }) { movies = it; loading = false } }
                val sA = async { loadRow({ c.getItems(types = "Series", sortBy = "DateCreated", sortOrder = "Descending", limit = 24) }) { series = it; loading = false } }
                val fA = async { loadRow({ c.getFavorites(24, startIndex = 0).items }) { favorites = it } }
                val vA = async { loadRow({ c.getViews() }) { views = it } }
                val lA = async { loadRow({
                    c.getLatest(null, 24).distinctBy { it.id }
                        .ifEmpty { cached?.latest.orEmpty() }
                }) { latest = it; loading = false } }

                val results = listOf(rA.await(), mA.await(), sA.await(), fA.await(), vA.await(), lA.await())
                currentCoroutineContext().ensureActive()
                if (userDataRevision != LibraryCache.userDataRevision) return@coroutineScope
                val failed = results.count { it.isFailure }
                offline = failed > 0
                if (failed == results.size && cached == null) {
                    error = c.lastApiFailure ?: results.firstNotNullOfOrNull { it.exceptionOrNull()?.message }
                } else if (failed < results.size) {
                    val r = rA.await().getOrElse { cached?.resume.orEmpty() }
                    val m = mA.await().getOrElse { cached?.movies.orEmpty() }
                    val s = sA.await().getOrElse { cached?.series.orEmpty() }
                    val f = fA.await().getOrElse { cached?.favorites.orEmpty() }
                    val v = vA.await().getOrElse { cached?.views.orEmpty() }
                    val l = lA.await().getOrElse { cached?.latest.orEmpty() }
                    resumeItems = r; latest = l; movies = m; series = s; favorites = f; views = v
                    val updated = LibraryCache.HomeData(
                        resume = r, latest = l, movies = m, series = s,
                        favorites = f, genres = emptyList(), views = v, at = System.currentTimeMillis(),
                    )
                    LibraryCache.putHome(updated, userDataRevision)
                    session?.let { LibraryCache.writeHome(context, it.baseUrl, it.userId, updated, userDataRevision) }
                }
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (cached == null) error = e.message else offline = true
        } finally {
            loading = false
            c.requestProgressFlush()
        }
    }

    LaunchedEffect(views, client, reloadToken, userDataRevision) {
        val c = client ?: return@LaunchedEffect
        val visibleViews = views.filterNot { AppRuntime.prefs?.isViewHidden(it.id) ?: false }
        if (visibleViews.isEmpty()) return@LaunchedEffect
        val startedAt = android.os.SystemClock.elapsedRealtime()
        val prefetchedViews = supervisorScope {
            visibleViews.map { view ->
                async {
                    val cacheKey = libraryBrowseKey(view.id, "date", "Descending")
                    val viewItems = try {
                        LibraryCache.browseOf(cacheKey) ?: prefetchSemaphore.withPermit {
                            c.getItems(
                                parentId = view.id,
                                types = collectionTypeToItemTypes(view.type),
                                sortBy = "DateCreated",
                                sortOrder = "Descending",
                                limit = 50,
                            ).also { LibraryCache.putBrowse(cacheKey, it, userDataRevision) }
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.w("LuminaTV", "Library row load failed: ${view.id}", e)
                        LibraryCache.browseOf(cacheKey).orEmpty()
                    }
                    viewContents = viewContents + (view.id to viewItems)
                    view to viewItems
                }
            }.awaitAll()
        }
        val elapsed = android.os.SystemClock.elapsedRealtime() - startedAt
        val loadedCount = prefetchedViews.count { it.second.isNotEmpty() }
        PageLog.add("prefetch views=${views.size} limit=3 ms=${elapsed} loaded=${loadedCount}/${views.size}")
        viewContents = viewContents + prefetchedViews.associate { it.first.id to it.second }
    }

    LaunchedEffect(views, client, reloadToken, userDataRevision) {
        libraryCounts = emptyMap()
        val c = client ?: return@LaunchedEffect
        val counts = com.lumina.tv.ui.screens.settings.loadLibraryCounts(c, views)
        currentCoroutineContext().ensureActive()
        if (AppRuntime.client !== c || userDataRevision != LibraryCache.userDataRevision) return@LaunchedEffect
        libraryCounts = counts
    }

    // 切换标签：Movies/Series 直接复用首页已加载的数据，不再额外请求
    LaunchedEffect(tab, selectedLibrary, gridStateKey, userDataRevision) {
        if (tab == HomeTab.Favorites) return@LaunchedEffect
        val requestTab = tab
        val requestLibrary = selectedLibrary
        val requestSort = librarySort
        val requestOrder = librarySortOrder
        gridLoading = true
        libraryError = null
        if (requestTab == HomeTab.Media && requestLibrary != null) {
            gridNextIndex = 0
            gridHasMore = false
            gridAppendFailed = false
        }
        if (requestTab == HomeTab.Recommend || (requestTab == HomeTab.Media && selectedLibraryId == null)) {
            gridLoading = false
            return@LaunchedEffect
        }
        // A saved library id can precede the views response. Keep restoration waiting for its first page.
        if (requestTab == HomeTab.Media && requestLibrary == null) return@LaunchedEffect
        val c = client ?: run { gridLoading = false; return@LaunchedEffect }
        if (requestTab == HomeTab.Movies && movies.isNotEmpty()) {
            gridItems = movies
            gridLoading = false
            gridRefreshing = false
            return@LaunchedEffect
        }
        if (requestTab == HomeTab.Series && series.isNotEmpty()) {
            gridItems = series
            gridLoading = false
            gridRefreshing = false
            return@LaunchedEffect
        }
        val key = when (requestTab) {
            HomeTab.Movies -> "movies"
            HomeTab.Series -> "series"
            HomeTab.Media -> libraryBrowseKey(requestLibrary?.id.orEmpty(), requestSort, requestOrder)
            else -> return@LaunchedEffect
        }
        LibraryCache.browseOf(key)?.let {
            gridItems = it
            if (requestTab == HomeTab.Media) {
                libraryTotalCount = requestLibrary?.let { libraryCounts[it.id] }
                gridNextIndex = it.size
                gridHasMore = requestSort != "random" && it.size == LIBRARY_PAGE_SIZE
                gridAppendFailed = false
            }
            gridLoading = false
            gridRefreshing = false
            return@LaunchedEffect
        }
        gridLoading = requestTab == HomeTab.Media || gridItems.isEmpty()
        if (requestTab == HomeTab.Media && gridItems.isNotEmpty()) gridRefreshing = true
        withFrameNanos { }
        try {
            val result = catchingRequest {
                when (requestTab) {
                    HomeTab.Movies -> c.getItemsPage(types = "Movie", sortBy = "DateCreated", sortOrder = "Descending", limit = 120)
                    HomeTab.Series -> c.getItemsPage(types = "Series", sortBy = "DateCreated", sortOrder = "Descending", limit = 120)
                    HomeTab.Media -> {
                        val library = checkNotNull(requestLibrary)
                        val (sb, so) = sortParams(requestSort, requestOrder)
                        PageLog.add("libraryQuery path=initial SortBy=$sb SortOrder=$so start=0 limit=$LIBRARY_PAGE_SIZE")
                        c.getItemsPage(parentId = library.id, types = collectionTypeToItemTypes(library.type),
                            sortBy = sb, sortOrder = so, limit = LIBRARY_PAGE_SIZE, startIndex = 0)
                    }
                    else -> ItemsPage(emptyList(), null)
                }
            }
            currentCoroutineContext().ensureActive()
            if (userDataRevision != LibraryCache.userDataRevision) return@LaunchedEffect
            if (tab != requestTab || selectedLibrary != requestLibrary || librarySort != requestSort || librarySortOrder != requestOrder) return@LaunchedEffect
            result.onSuccess { (list, totalCount) ->
                LibraryCache.putBrowse(key, list, userDataRevision, fixedSample = requestTab == HomeTab.Media && requestSort == "random")
                if (requestTab == HomeTab.Media) {
                    gridItems = list
                    libraryTotalCount = totalCount
                    gridNextIndex = list.size
                    gridHasMore = requestSort != "random" && list.size == LIBRARY_PAGE_SIZE
                    gridAppendFailed = false
                } else {
                    gridItems = list
                }
            }.onFailure { failure ->
                libraryError = failure.message ?: "媒体库读取失败"
                gridItems = emptyList()
            }
        } finally {
            if (tab == requestTab && selectedLibrary == requestLibrary && librarySort == requestSort && librarySortOrder == requestOrder) {
                gridLoading = false
                gridRefreshing = false
            }
        }
    }

    LaunchedEffect(selectedLibrary, gridStateKey, userDataRevision, gridRetryRequested) {
        if (tab == HomeTab.Favorites) return@LaunchedEffect
        if (selectedLibrary == null || librarySort == "random") return@LaunchedEffect
        val activeSort = librarySort
        val activeOrder = librarySortOrder
        snapshotFlow {
            val info = gridState.layoutInfo
            Triple(info.visibleItemsInfo.lastOrNull()?.index ?: -1, gridItems.size, gridLoading || pendingGridRestore != null)
        }.collect { (lastVisible, _, waiting) ->
            if (!waiting && lastVisible >= gridItems.lastIndex - 8 && gridHasMore && !gridLoading && !gridAppending &&
                (!gridAppendFailed || shouldRetryLibraryAppend(gridAppendFailed, gridRetryRequested, gridRetryHandled))
            ) {
                val c = client ?: return@collect
                val library = selectedLibrary ?: return@collect
                val (sortBy, sortOrder) = sortParams(activeSort, activeOrder)
                gridAppending = true
                gridRetryHandled = gridRetryRequested
                try {
                    PageLog.add("libraryQuery path=append SortBy=$sortBy SortOrder=$sortOrder start=$gridNextIndex limit=$LIBRARY_PAGE_SIZE")
                    val page = c.getItems(parentId = library.id, types = collectionTypeToItemTypes(library.type),
                        sortBy = sortBy, sortOrder = sortOrder,
                        limit = LIBRARY_PAGE_SIZE, startIndex = gridNextIndex)
                    currentCoroutineContext().ensureActive()
                    if (selectedLibrary == library && librarySort == activeSort && librarySortOrder == activeOrder) {
                        gridItems = (gridItems + page).distinctBy { it.id }
                        val progress = libraryAppendProgress(gridNextIndex, gridHasMore, page.size)
                        gridNextIndex = progress.nextIndex
                        gridHasMore = progress.hasMore
                        gridAppendFailed = false
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    val progress = libraryAppendProgress(gridNextIndex, gridHasMore, pageSize = null)
                    gridNextIndex = progress.nextIndex
                    gridHasMore = progress.hasMore
                    gridAppendFailed = progress.failed
                } finally {
                    gridAppending = false
                }
            }
        }
    }

    // 媒体库视图内容：启动后即在后台预热拉取各视图最近内容，无需等切换Tab
    LaunchedEffect(views, reloadToken, userDataRevision) {
        val missing = views.filter { v ->
            !(AppRuntime.prefs?.isViewHidden(v.id) ?: false) && viewContents[v.id] == null
        }
        val cached = missing.mapNotNull { view ->
            LibraryCache.browseOf(libraryBrowseKey(view.id, "date", "Descending"))?.let { view.id to it }
        }.toMap()
        if (cached.isNotEmpty()) viewContents = viewContents + cached
    }

    val heroLifecycle = LocalLifecycleOwner.current.lifecycle
    var heroHour by remember(homeIdentity) { mutableLongStateOf(heroHourContext(System.currentTimeMillis())) }
    LaunchedEffect(active, heroLifecycle, homeIdentity) {
        if (!active) return@LaunchedEffect
        heroLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = System.currentTimeMillis()
                heroHour = heroHourContext(now)
                delay(3_600_000L - Math.floorMod(now, 3_600_000L))
            }
        }
    }
    val homeLists = remember(latest, movies, series, resume) {
        homeHeroLists(latest.ifEmpty { movies + series }, resume)
    }
    val heroItems = rememberScopedHomeHeroItems(homeIdentity, heroHour,
        homeLists.recommendations, emptyList(), emptyList(), emptyList(), emptySet(), heroExposureHistory)
    LaunchedEffect(heroItems.size) {
        if (heroItems.isEmpty()) heroSelection.intValue = 0
        else if (heroSelection.intValue > heroItems.lastIndex) heroSelection.intValue = heroItems.lastIndex
    }
    val hiddenHomeViewIds = AppRuntime.prefs?.hiddenViewIds.orEmpty()
    val homeLibraries = remember(views, hiddenHomeViewIds) {
        views.filterNot { it.id in hiddenHomeViewIds }
    }
    // Single source of truth for row visibility, order, and loading state.
    val homeRowsUi: List<HomeRowUi> = remember(resume, favorites, homeLibraries, viewContents) {
        buildList {
            if (resume.isEmpty() && favorites.isEmpty()) {
                add(HomeRowUi("empty", "", HomeRowKind.Empty, loading = false, ids = listOf("browse")))
            }
            if (resume.isNotEmpty()) {
                add(HomeRowUi("resume", "继续观看", HomeRowKind.Resume, loading = false, ids = resume.map { it.id }))
            }
            if (homeLibraries.isNotEmpty()) {
                add(HomeRowUi("libraries", "", HomeRowKind.Libraries, loading = false, ids = homeLibraries.map { it.id }))
            }
            if (favorites.isNotEmpty()) {
                add(HomeRowUi("favorites", "我的收藏", HomeRowKind.Favorites, loading = false, ids = favorites.map { it.id }))
            }
            homeLibraries.forEach { view ->
                val content = viewContents[view.id]
                when {
                    content == null -> add(HomeRowUi("view-${view.id}", view.name, HomeRowKind.View, loading = true, ids = emptyList()))
                    content.isNotEmpty() -> add(HomeRowUi("view-${view.id}", view.name, HomeRowKind.View, loading = false, ids = content.map { it.id }))
                }
            }
        }
    }
    // A visible hero occupies item 0; every UI row, including a skeleton, occupies one item.
    val homeRows: List<HomeFocusRow> = remember(homeRowsUi, showHomeHero) {
        homeRowsUi.mapIndexed { index, row -> HomeFocusRow(row.key, row.ids, index + (if (showHomeHero) 1 else 0)) }
    }
    val heroIds = remember(heroItems) { heroItems.map { it.id } }
    val thumbnailFocus = remember(heroIds, homeFocus) { heroIds.map { homeFocus.requester(HomeFocusTarget("hero", it)) } }
    val thumbnailRowState = homeFocus.rowState("hero")
    val navKey = when (tab) {
        HomeTab.Favorites -> "favorites"
        HomeTab.Media -> "media"
        else -> "home"
    }
    val navFocus = homeFocus.requester(HomeFocusTarget("nav", navKey))
    val libraryBackFocus = remember { FocusRequester() }
    val librarySortFocus = remember { FocusRequester() }
    LaunchedEffect(sortMenuOpen, librarySort, restoreSortFocus) {
        if (sortMenuOpen || restoreSortFocus) {
            val target = if (sortMenuOpen) sortItemRequesters.getValue(librarySort) else librarySortFocus
            requestHomeFocus(listOf(target, librarySortFocus, libraryBackFocus), prepare = {},
                request = { homeFocus.request(it) }, nextFrame = { withFrameNanos { } },
                failed = { _, attempt, reason -> PageLog.add("homeFocus sort attempt=$attempt reason=$reason") })
            restoreSortFocus = false
        }
    }
    val favoritesContentFocus = remember { FocusRequester() }
    val mediaLibraryContentFocus = remember { FocusRequester() }
    val heroArtworkFocus = homeFocus.requester(HomeFocusTarget("hero", ""))
    fun selectedHeroTarget() = if (showHomeHero)
        HomeFocusTarget("hero", heroIds.getOrNull(homeHeroSelectedIndex(heroSelection.intValue, heroIds.size)).orEmpty())
    else HomeNavTarget
    fun selectedThumbnailFocus() = if (showHomeHero)
        thumbnailFocus.getOrNull(homeHeroSelectedIndex(heroSelection.intValue, heroIds.size)) ?: heroArtworkFocus
    else homeFocus.requester(HomeNavTarget)
    val firstContentFocus = homeFocus.requester(homeDownTargets(homeRows).first())
    val contentTopInset = with(LocalDensity.current) { LuminaSpacing.HomeContentTop.roundToPx() }
    val latestRows by rememberUpdatedState(homeRows)
    val latestHeroIds by rememberUpdatedState(heroIds)
    LaunchedEffect(active, tab, homeFocus) {
        if (!active || tab != HomeTab.Recommend) return@LaunchedEffect
        homeFocus.requests.receiveAsFlow().collectLatest { targets ->
            val result = requestHomeFocus(
                targets = targets,
                prepare = { target ->
                    when (target.section) {
                        "nav" -> Unit
                        "hero" -> {
                            ensureHeroAtTop("focus-route")
                            val index = latestHeroIds.indexOf(target.id)
                            check(index >= 0 || latestHeroIds.isEmpty()) { "Hero destination removed" }
                            if (index >= 0 && thumbnailRowState.needsFocusScroll(index)) thumbnailRowState.scrollToItem(index)
                        }
                        else -> {
                            val row = checkNotNull(latestRows.firstOrNull { it.section == target.section && target.id in it.ids }) { "Content destination removed" }
                            if (!homeFocus.hasFocusInSection(target.section) && recListState.needsFocusScroll(row.listIndex))
                                recListState.scrollToItem(row.listIndex, -contentTopInset)
                            if (row.section != "empty") {
                                val state = homeFocus.rowState(row.section)
                                val index = row.ids.indexOf(target.id)
                                if (state.needsFocusScroll(index)) state.scrollToItem(index)
                            }
                        }
                    }
                },
                request = { homeFocus.request(homeFocus.requester(it)) },
                nextFrame = { withFrameNanos { } },
                failed = { target, attempt, reason -> PageLog.add("homeFocus section=${target.section} attempt=$attempt fallback=true reason=$reason") },
            )
            if (result?.section == "hero") {
                val index = latestHeroIds.indexOf(result.id)
                if (index >= 0) heroSelection.intValue = index
            }
            if (result == null) PageLog.add("homeFocus exhausted including navigation")
            heroResetPending = false
        }
    }
    val hasContentTarget = when (tab) {
        HomeTab.Recommend -> homeRows.isNotEmpty()
        HomeTab.Favorites -> favoritesPager?.state?.items?.isNotEmpty() == true
        HomeTab.Media -> selectedLibraryId == null && homeLibraries.isNotEmpty()
        else -> false
    }
    fun navigateToFirstContent(): Boolean {
        if (tab == HomeTab.Recommend) {
            homeFocus.navigate(homeDownTargets(homeRows))
            return true
        }
        if (!hasContentTarget) return false
        scope.launch {
            val state = if (tab == HomeTab.Favorites) favoritesGridState else mediaLibraryGridState
            val target = if (tab == HomeTab.Favorites) favoritesContentFocus else mediaLibraryContentFocus
            requestHomeFocus(listOf(target, navFocus),
                prepare = { if (it === target && state.layoutInfo.visibleItemsInfo.none { card -> card.index == 0 }) state.scrollToItem(0) },
                request = { homeFocus.request(it) }, nextFrame = { withFrameNanos { } },
                failed = { _, attempt, reason -> PageLog.add("homeFocus grid attempt=$attempt reason=$reason") })
        }
        return true
    }
    val navContentFocus = when (tab) {
        HomeTab.Recommend -> if (showHomeHero) heroArtworkFocus else firstContentFocus
        HomeTab.Favorites -> if (hasContentTarget) favoritesContentFocus else navFocus
        HomeTab.Media -> if (hasContentTarget) mediaLibraryContentFocus else navFocus
        else -> navFocus
    }
    LaunchedEffect(active, loading, error, tab, heroIds) {
        if (!active || tab != HomeTab.Recommend) {
            homeFocus.entryRestored = false
        } else if (!loading && error == null && !homeFocus.entryRestored) {
            homeFocus.entryRestored = true
            // With the hero visible, first entry targets thumbnailFocus[0]; later entries restore the saved region/item.
            if (!heroResetPending) {
                val initialTargets = homeInitialTargets(focusMemory, heroIds, homeRows)
                val firstContent = homeRowsUi.firstOrNull { it.ids.isNotEmpty() }
                    ?.let { HomeFocusTarget(it.key, it.ids.first()) }
                homeFocus.navigate(if (showHomeHero) initialTargets else listOfNotNull(firstContent, HomeNavTarget))
            }
        }
    }
    LaunchedEffect(heroResetPending, active, tab) {
        if (showHomeHero && heroResetPending && active && tab == HomeTab.Recommend) {
            homeFocus.navigate(listOf(selectedHeroTarget(), HomeNavTarget))
        }
    }

    // 导航在顶部，右键不再劫持（原来的右键跳竖栏逻辑会让影片行无法继续右移）
    val menuFocusScroll = LocalBringIntoViewSpec.current
    CompositionLocalProvider(LocalBringIntoViewSpec provides HomeNoAutomaticFocusScroll) {
    TvFocusBoundary(entry = navFocus, navigation = navFocus, modifier = Modifier.fillMaxSize().background(Ink).onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && isGridNavKey(event.key) &&
            tab == HomeTab.Media && selectedLibraryId != null
        ) {
            val at = android.os.SystemClock.elapsedRealtime()
            lastGridKeyAt = at
            if (com.lumina.tv.BuildConfig.DEBUG && ++gridLogCounter[0] % 20 == 0) {
                PageLog.add("gridKey sample key=${event.key} at=$at")
            }
        }
        if (event.type == KeyEventType.KeyDown && event.key == Key.Menu) {
            val inResume = resumeRowFocused || (focusMemory.mediaId != null && resume.any { it.id == focusMemory.mediaId })
            if (inResume) false else {
                navFocus.requestTvFocus()
                true
            }
        } else false
    }) {
        when {
            tab == HomeTab.Favorites && client != null && favoritesPager != null -> FavoritesScreen(
                client, favoritesPager, favoritesGridState, favorites, userDataRevision,
                favoritesContentFocus, onOpenDetail, focusRegistry = homeFocus,
            )
            loading -> com.lumina.tv.ui.components.HomeLoadingSkeleton()
                error != null -> Column(
                    Modifier.fillMaxSize().clickable { reloadToken++ },
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("点击任意位置重试", color = Accent, fontSize = LuminaType.BodySmall.fontSize)
                    Spacer(Modifier.height(LuminaSpacing.Inline))
                    Text("加载失败：$error", color = TextSub, fontSize = LuminaType.BodySmall.fontSize,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    Spacer(Modifier.height(LuminaSpacing.Inline))
                    Text("服务器：${AppRuntime.session?.baseUrl}", color = TextSub.copy(alpha = 0.6f), fontSize = LuminaType.Label.fontSize)
                    AppRuntime.client?.lastApiFailure?.let { failure ->
                        Text("诊断：$failure", color = TextSub.copy(alpha = 0.6f), fontSize = LuminaType.Label.fontSize, maxLines = 2)
                    }
                }
                tab == HomeTab.Recommend -> BoxWithConstraints(Modifier.fillMaxSize().background(Ink)) {
                    val heroWidth = maxWidth
                    // M33C 保留 80.dp：主图高度公式中的视口预留量；公式原样保留。
                    // M33C 保留 400.dp：主图高度公式的下限；公式原样保留。
                    val heroHeight = minOf(maxHeight * 0.86f, maxHeight - 80.dp).coerceAtLeast(400.dp)
                    LazyColumn(
                        state = recListState,
                        contentPadding = PaddingValues(bottom = TvSafeArea.Vertical),
                        modifier = Modifier.fillMaxSize().background(Ink),
                    ) {
                    if (showHomeHero) item(key = "home-hero") {
                        Hero(
                            items = heroItems,
                            active = active,
                            heroWidth = heroWidth,
                            heroHeight = heroHeight,
                            selection = heroSelection,
                            onOpenDetail = { id ->
                                focusMemory.lastTarget = selectedHeroTarget()
                                onOpenDetail(id)
                            },
                            thumbnailFocus = thumbnailFocus,
                            rowState = thumbnailRowState,
                            downFocus = firstContentFocus,
                            onThumbnailFocused = { index -> focusMemory.lastTarget = HomeFocusTarget("hero", heroIds[index]) },
                            artworkFocus = heroArtworkFocus,
                            homeFocus = homeFocus,
                            navFocus = navFocus,
                            onNavigateDown = ::navigateToFirstContent,
                            onHeroFocusChanged = {
                                val entering = focusMemory.heroFocus.update(it)
                                if (entering && !heroIsAtTop() && !heroResetPending) {
                                    scope.launch { ensureHeroAtTop("focus") }
                                }
                            },
                            onItemVisible = { account, itemId ->
                                if (AppRuntime.client === client && account == homeIdentity) heroExposureHistory.record(account, itemId)
                            },
                            hazeState = hazeState,
                        )
                    }
                    homeRowsUi.forEach { row ->
                        item(key = "home-row-${row.key}") {
                            when (row.kind) {
                                HomeRowKind.Empty -> {
                                    FocusSurface(
                                        modifier = Modifier.padding(horizontal = TvSafeArea.horizontal(LuminaSpacing.HomePageInset), vertical = LuminaSpacing.Md)
                                            .fillMaxWidth().height(LuminaSize.LargeMenuRowHeight)
                                            .observeHomeFocus(homeFocus.requester(HomeFocusTarget("empty", "browse")), homeFocus)
                                            .focusProperties { up = selectedThumbnailFocus() }
                                            .onPreviewKeyEvent { event ->
                                                if (event.type != KeyEventType.KeyDown) false
                                                else when (event.key) {
                                                    Key.DirectionUp -> { homeFocus.navigate(listOf(selectedHeroTarget(), HomeNavTarget)); true }
                                                    Key.DirectionDown -> { homeFocus.navigate(homeDownTargets(homeRows, "empty")); true }
                                                    else -> false
                                                }
                                            },
                                        focusRequester = homeFocus.requester(HomeFocusTarget("empty", "browse")),
                                        onFocused = { focusMemory.lastTarget = HomeFocusTarget("empty", "browse") },
                                        corner = LuminaRadius.PanelLarge,
                                        scaleTo = 1.02f,
                                        onClick = { tab = HomeTab.Media; selectedLibraryId = null },
                                    ) { focused ->
                                        Box(
                                            Modifier.fillMaxSize()
                                                .background(if (focused) LuminaColors.SurfaceControlFocusedSoft else LuminaColors.SurfaceControlBackgroundSubtle, RoundedCornerShape(LuminaRadius.PanelLarge)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("还没有观看记录 · 去媒体库逛逛", color = TextMain, fontSize = LuminaType.BodySmall.fontSize)
                                        }
                                    }
                                }
                                HomeRowKind.Resume -> {
                                    RowSection("继续观看", homeLists.continueWatching, baseWidth = LuminaSize.PosterRowWidth, topPadding = LuminaSpacing.Md,
                                        sectionKey = "resume", registry = homeFocus, rows = homeRows,
                                        selectedHero = ::selectedHeroTarget, selectedThumbnail = ::selectedThumbnailFocus,
                                        onItemFocused = { focusMemory.lastTarget = HomeFocusTarget("resume", it); focusMemory.mediaId = it; focusMemory.mediaSection = "resume" },
                                        onRowFocusChanged = { resumeRowFocused = it }, onItemMenu = { pendingResumeRemoval = it },
                                    ) { onOpenDetail(it.seriesId ?: it.id) }
                                }
                                HomeRowKind.Libraries -> {
                                    HomeLibraryRow(
                                        views = homeLibraries, contents = viewContents, counts = libraryCounts,
                                        registry = homeFocus, rows = homeRows, selectedHero = ::selectedHeroTarget,
                                        onFocused = { focusMemory.lastTarget = HomeFocusTarget("libraries", it) },
                                        onOpenLibrary = { tab = HomeTab.Media; selectedLibraryId = it.id; focusMemory.libraryId = it.id; focusMemory.mediaId = null; restoreTargetId = RESTORE_FIRST; LibraryCache.clearGridPosition(libraryBrowseKey(it.id, librarySort, librarySortOrder)) },
                                    )
                                }
                                HomeRowKind.Favorites -> {
                                    RowSection("我的收藏", favorites, baseWidth = LuminaSize.FavoritePosterWidth, sectionKey = "favorites",
                                        registry = homeFocus, rows = homeRows, selectedHero = ::selectedHeroTarget, selectedThumbnail = ::selectedThumbnailFocus,
                                        onItemFocused = { focusMemory.lastTarget = HomeFocusTarget("favorites", it); focusMemory.mediaId = it; focusMemory.mediaSection = "favorites" },
                                    ) { onOpenDetail(it.id) }
                                }
                                HomeRowKind.View -> {
                                    val v = homeLibraries.first { view -> "view-${view.id}" == row.key }
                                    val items = viewContents[v.id].orEmpty()
                                    if (row.loading) {
                                        HomeRowSkeleton(v.name)
                                    } else {
                                        RowSection(v.name, items, sectionKey = "view-${v.id}",
                                            registry = homeFocus, rows = homeRows, selectedHero = ::selectedHeroTarget, selectedThumbnail = ::selectedThumbnailFocus,
                                            onItemFocused = { focusMemory.lastTarget = HomeFocusTarget("view-${v.id}", it); focusMemory.mediaId = it; focusMemory.mediaSection = "view-${v.id}" },
                                        ) { onOpenDetail(it.id) }
                                    }
                                }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(LuminaSpacing.HomeScrollBottom)) }
                    }
                }
                tab == HomeTab.Media && selectedLibrary == null -> MediaLibrary(
                    views = views.filter { v -> !(AppRuntime.prefs?.isViewHidden(v.id) ?: false) },
                    contents = viewContents,
                    counts = libraryCounts,
                    gridState = mediaLibraryGridState,
                    active = active,
                    focusMemory = focusMemory,
                    homeFocus = homeFocus,
                    onLibraryFocused = { focusMemory.libraryId = it },
                    onOpenLibrary = { selectedLibraryId = it.id; focusMemory.libraryId = it.id; focusMemory.mediaId = null; restoreTargetId = RESTORE_FIRST; LibraryCache.clearGridPosition(libraryBrowseKey(it.id, librarySort, librarySortOrder)) },
                    firstItemFocus = mediaLibraryContentFocus,
                )
                tab == HomeTab.Media && selectedLibrary != null -> Column(Modifier.fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().height(LuminaSize.LibraryHeaderHeight).padding(start = TvSafeArea.horizontal(LuminaSpacing.PageInset), end = TvSafeArea.horizontal(LuminaSpacing.PageInset), top = TvSafeArea.vertical(LuminaSpacing.Xxl)),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        FocusSurface(modifier = Modifier.size(LuminaSize.IconButtonMd).focusRequester(libraryBackFocus).observeHomeFocus(libraryBackFocus, homeFocus).focusProperties { right = librarySortFocus }, corner = LuminaRadius.Xl, onClick = { selectedLibraryId = null; gridItems = emptyList() }) { focused ->
                            Box(
                                Modifier.fillMaxSize().then(if (focused) Modifier.border(LuminaStroke.Thin, Accent, CircleShape) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text("‹", color = if (focused) Accent else TextMain, fontSize = LuminaType.Heading.fontSize, fontWeight = FontWeight.Medium)
                            }
                        }
                        Spacer(Modifier.width(LuminaSpacing.Lg))
                        Column(Modifier.widthIn(max = LuminaSize.LibraryTitleMaxWidth)) {
                            Text(
                                selectedLibrary?.name.orEmpty(),
                                color = TextMain, fontSize = LuminaType.PageTitle.fontSize, fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(if (librarySort == "random") "随机固定样本 · ${gridItems.size}/最多 50 部（非全库）"
                                else libraryTotalCount?.let { "共 $it 部" } ?: "已加载 ${gridItems.size} 部", color = TextMain.copy(alpha = 0.6f), fontSize = LuminaType.Label.fontSize)
                        }
                        Spacer(Modifier.weight(1f))
                        Box {
                            FocusSurface(
                                modifier = Modifier.heightIn(min = LuminaSize.ButtonHeight, max = LuminaSize.ButtonHeight).width(LuminaSize.LibrarySortButtonWidth).focusRequester(librarySortFocus).observeHomeFocus(librarySortFocus, homeFocus).focusProperties { left = libraryBackFocus },
                                corner = LuminaRadius.Xl, scaleTo = 1.03f,
                                onClick = { sortMenuOpen = true },
                            ) { focused ->
                                Box(
                                    Modifier.fillMaxSize()
                                        .background(
                                            if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceControlBackgroundSubtle,
                                            RoundedCornerShape(LuminaRadius.Xl),
                                        )
                                        .then(
                                            if (focused) Modifier.border(LuminaStroke.Thin, Accent.copy(alpha = 0.7f), RoundedCornerShape(LuminaRadius.Xl))
                                            else Modifier.border(LuminaStroke.Thin, LuminaColors.BorderSubtle, RoundedCornerShape(LuminaRadius.Xl))
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "排序 · ${SORT_LABELS[librarySort] ?: "默认"}" + if (gridRefreshing) " · 刷新中" else "",
                                        fontSize = LuminaType.BodySmall.fontSize,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (focused) Accent else TextMain,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = LuminaSpacing.Sm),
                                    )
                                }
                            }
                            CompositionLocalProvider(LocalBringIntoViewSpec provides menuFocusScroll) {
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { closeSortMenu() },
                                // M33C 保留 0.dp：一次性定位或自绘图形坐标；不并入布局间距。
                                // M33C 保留 6.dp：一次性定位或自绘图形坐标；不并入布局间距。
                                offset = DpOffset(0.dp, 6.dp),
                            ) {
                                    Column(
                                        modifier = Modifier
                                            .width(LuminaSize.SortMenuWidth)
                                            .clip(RoundedCornerShape(LuminaRadius.Dialog))
                                            .padding(vertical = LuminaSpacing.Sm),
                                    ) {
                                        SORT_LABELS.forEach { (key, label) ->
                                            val selected = librarySort == key
                                            var itemFocused by remember(key) { mutableStateOf(false) }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(LuminaSize.MenuRowHeight)
                                                    .focusRequester(sortItemRequesters.getValue(key))
                                                    .observeHomeFocus(sortItemRequesters.getValue(key), homeFocus)
                                                    .onFocusChanged { itemFocused = it.isFocused }
                                                    .clickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null,
                                                    ) {
                                                        if (librarySort == key) { closeSortMenu(); return@clickable }
                                                        if (librarySort == "random") LibraryCache.removeBrowse(gridStateKey)
                                                        val nextKey = libraryBrowseKey(selectedLibraryId.orEmpty(), key, librarySortOrder)
                                                        LibraryCache.clearGridPosition(nextKey)
                                                        gridStates.remove(nextKey)
                                                        librarySort = key
                                                        AppRuntime.prefs?.librarySort = key
                                                        restoreTargetId = RESTORE_FIRST
                                                        closeSortMenu()
                                                    }
                                                    .background(if (itemFocused) LuminaColors.SurfaceControlFocusedMedium else if (selected) Accent.copy(alpha = 0.20f) else Color.Transparent, RoundedCornerShape(LuminaRadius.Control))
                                                    // M33C 保留 0.dp：无描边/无位移或计算下限的零值；不建立装饰性零令牌。
                                                    .border(if (selected) LuminaStroke.Medium else 0.dp, if (selected) Accent else Color.Transparent, RoundedCornerShape(LuminaRadius.Control))
                                                    .padding(horizontal = LuminaSpacing.Panel),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(if (selected) "✓" else "", color = Accent, fontSize = LuminaType.Body.fontSize, modifier = Modifier.width(LuminaSize.MenuCheckWidth))
                                                Text(label, color = if (itemFocused || selected) TextMain else TextSub, fontSize = LuminaType.Body.fontSize)
                                            }
                                        }
                                        Box(Modifier.fillMaxWidth().padding(horizontal = LuminaSpacing.Md, vertical = LuminaSpacing.Xs).height(LuminaStroke.Thin).background(LuminaColors.Divider))
                                        if (librarySort != "random") listOf("Descending" to "降序 ↓", "Ascending" to "升序 ↑").forEach { (order, label) ->
                                            val selected = librarySortOrder == order
                                            var orderFocused by remember(order) { mutableStateOf(false) }
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(LuminaSize.MenuRowHeight)
                                                    .onFocusChanged { orderFocused = it.isFocused }
                                                    .clickable(
                                                        interactionSource = remember { MutableInteractionSource() },
                                                        indication = null,
                                                    ) {
                                                        if (librarySortOrder == order) { closeSortMenu(); return@clickable }
                                                        val nextKey = libraryBrowseKey(selectedLibraryId.orEmpty(), librarySort, order)
                                                        LibraryCache.clearGridPosition(nextKey)
                                                        gridStates.remove(nextKey)
                                                        librarySortOrder = order
                                                        AppRuntime.prefs?.librarySortOrder = order
                                                        restoreTargetId = RESTORE_FIRST
                                                        closeSortMenu()
                                                    }
                                                    .background(if (orderFocused) LuminaColors.SurfaceControlFocusedMedium else if (selected) Accent.copy(alpha = 0.20f) else Color.Transparent, RoundedCornerShape(LuminaRadius.Control))
                                                    .padding(horizontal = LuminaSpacing.Panel),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(if (selected) "✓" else "", color = Accent, fontSize = LuminaType.Body.fontSize, modifier = Modifier.width(LuminaSize.MenuCheckWidth))
                                                Text(label, color = if (orderFocused || selected) TextMain else TextSub, fontSize = LuminaType.Body.fontSize)
                                            }
                                        }
                                    }
                            }
                        }
                    }
                    }
                    if (gridLoading && gridItems.isEmpty()) HomeRowSkeleton(selectedLibrary?.name.orEmpty())
                    else if (libraryError != null) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("读取失败：${libraryError}", color = TextSub, fontSize = LuminaType.BodySmall.fontSize)
                    }
                    else if (gridItems.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("此媒体库暂无内容", color = TextSub, fontSize = LuminaType.BodySmall.fontSize)
                    }
                    else BoxWithConstraints {
                        val libraryGridColumns = when {
                            // M33C 保留 1400.dp：媒体网格列数响应式断点。
                            maxWidth < 1400.dp -> 5
                            // M33C 保留 2400.dp：媒体网格列数响应式断点。
                            maxWidth < 2400.dp -> 7
                            else -> 9
                        }
                        val horizontalInset = TvSafeArea.horizontal(LuminaSpacing.Xxxl)
                        val cardWidth = mediaGridCardWidth(maxWidth, libraryGridColumns, horizontalInset, LuminaSpacing.Md)
                        LazyVerticalGrid(
                            state = gridState,
                            columns = GridCells.Fixed(libraryGridColumns),
                            contentPadding = posterContentPadding(
                                cardWidth, FocusScale.DENSE_GRID, horizontalInset,
                                top = LuminaSpacing.Md, bottom = LuminaSpacing.HomeGridBottom,
                            ),
                            horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Md),
                            verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Panel),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            itemsIndexed(
                                gridItems,
                                key = { _, item -> item.id },
                                contentType = { _, item -> item.type },
                            ) { index, media ->
                                val requestFocus = active && restoreTargetId != null &&
                                    (restoreTargetId == media.id || (restoreTargetId == RESTORE_FIRST && index == 0))
                                PosterCard(
                                    item = media,
                                    imageUrl = client?.imageUrl(media, maxHeight = ImageSizes.POSTER_HEIGHT, maxWidth = ImageSizes.widthForHeight(ImageSizes.POSTER_HEIGHT, 2f / 3f)),
                                    width = cardWidth,
                                    focusScale = FocusScale.DENSE_GRID,
                                    titleAlwaysVisible = true,
                                    requestInitialFocus = requestFocus,
                                    upFocus = if (index < libraryGridColumns) librarySortFocus else null,
                                    onFocused = {
                                        if (restoreTargetId != null) restoreTargetId = null
                                        focusMemory.mediaId = media.id
                                        scope.launch { if (gridState.needsFocusScroll(index)) gridState.scrollToItem(index) }
                                        if (com.lumina.tv.BuildConfig.DEBUG && ++gridLogCounter[0] % 20 == 0) {
                                            PageLog.add("gridFocus sample id=${media.id} costMs=${android.os.SystemClock.elapsedRealtime() - lastGridKeyAt}")
                                        }
                                    },
                                    onClick = {
                                        restoreTargetId = media.id
                                        focusMemory.mediaId = media.id
                                        onOpenDetail(media.id)
                                    },
                                )
                            }
                            if (gridAppending) item(span = { GridItemSpan(maxLineSpan) }) {
                                androidx.compose.material3.CircularProgressIndicator(Modifier.padding(LuminaSpacing.Xl).size(LuminaSize.SpinnerLg), color = Accent, strokeWidth = LuminaStroke.Thick)
                            }
                            if (gridAppendFailed && gridHasMore && !gridAppending) item(span = { GridItemSpan(maxLineSpan) }) {
                                FocusSurface(
                                    modifier = Modifier.fillMaxWidth().height(LuminaSize.ControlRowHeight),
                                    onClick = { gridRetryRequested++ },
                                ) { focused ->
                                    Box(Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlBackgroundRaised else Color.Transparent), contentAlignment = Alignment.Center) {
                                        Text("加载失败，按 OK 重试", color = TextMain, fontSize = LuminaType.BodySmall.fontSize)
                                    }
                                }
                            }
                        }
                    }
                }
                gridLoading -> LoadingView(text = "正在加载…")
                gridItems.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("这里还没有内容", color = TextSub, fontSize = LuminaType.BodySmall.fontSize)
                }
                else -> BoxWithConstraints {
                    val gridColumns = when {
                        // M33C 保留 1400.dp：媒体网格列数响应式断点。
                        maxWidth < 1400.dp -> 5
                        // M33C 保留 2400.dp：媒体网格列数响应式断点。
                        maxWidth < 2400.dp -> 7
                        else -> 9
                    }
                    val horizontalInset = TvSafeArea.horizontal(LuminaSpacing.Xxxl)
                    val cardWidth = mediaGridCardWidth(maxWidth, gridColumns, horizontalInset, LuminaSpacing.Md)
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Fixed(gridColumns),
                        contentPadding = posterContentPadding(
                            cardWidth, FocusScale.DENSE_GRID, horizontalInset,
                            top = LuminaSpacing.HomeContentTop, bottom = LuminaSpacing.HomeGridBottom,
                        ),
                        horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Md),
                        verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Panel),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(
                            gridItems,
                            key = { _, item -> item.id },
                            contentType = { _, item -> item.type },
                        ) { index, it ->
                            val requestFocus = active && restoreTargetId != null &&
                                (restoreTargetId == it.id || (restoreTargetId == RESTORE_FIRST && index == 0))
                            PosterCard(
                                item = it,
                                imageUrl = client?.imageUrl(it, maxHeight = ImageSizes.POSTER_HEIGHT, maxWidth = ImageSizes.widthForHeight(ImageSizes.POSTER_HEIGHT, 2f / 3f)),
                                width = cardWidth,
                                focusScale = FocusScale.DENSE_GRID,
                                titleAlwaysVisible = tab != HomeTab.Favorites,
                                requestInitialFocus = requestFocus,
                                focusRequester = if (tab == HomeTab.Favorites && index == 0) favoritesContentFocus else null,
                                onFocused = {
                                    if (restoreTargetId != null) restoreTargetId = null
                                    focusMemory.mediaId = it.id
                                    scope.launch { if (gridState.needsFocusScroll(index)) gridState.scrollToItem(index) }
                                    if (com.lumina.tv.BuildConfig.DEBUG && ++gridLogCounter[0] % 20 == 0) {
                                        PageLog.add("gridFocus sample id=${it.id} costMs=${android.os.SystemClock.elapsedRealtime() - lastGridKeyAt}")
                                    }
                                },
                                onClick = {
                                    restoreTargetId = it.id
                                    focusMemory.mediaId = it.id
                                    onOpenDetail(it.id)
                                },
                            )
                        }
                    }
                }
            }

        if (offline && !loading && error == null) {
            Text(
                "离线，显示上次内容",
                color = LuminaColors.TextOfflineNotice,
                fontSize = LuminaType.Label.fontSize,
                modifier = Modifier.align(Alignment.TopEnd).zIndex(3f).padding(top = TvSafeArea.vertical(LuminaSpacing.Panel), end = TvSafeArea.horizontal(LuminaSpacing.HomePageInset)),
            )
        }
        CompositionLocalProvider(LocalBringIntoViewSpec provides menuFocusScroll) {
        if (!(tab == HomeTab.Media && selectedLibraryId != null)) NavBar(
            modifier = Modifier.fillMaxWidth().wrapContentHeight().zIndex(2f),
                tab = tab,
                onSelect = { t, _ -> tab = t; selectedLibraryId = null; restoreTargetId = null },
                onSearch = onSearch,
                onSettings = onSettings,
                onSwitchServer = onSwitchServer,
                onLogout = onLogout,
                onServerSwitched = {
                    LibraryCache.clear()
                    loading = true
                    error = null
                    offline = false
                    resumeItems = emptyList()
                    latest = emptyList()
                    movies = emptyList()
                    series = emptyList()
                    favorites = emptyList()
                    views = emptyList()
                    viewContents = emptyMap()
                    libraryCounts = emptyMap()
                    selectedLibraryId = null
                    gridItems = emptyList()
                    focusMemory.mediaId = null
                    restoreTargetId = null
                    reloadToken++
                },
                navFocus = navFocus,
                homeFocus = homeFocus,
                onNavFocused = { focusMemory.lastTarget = HomeFocusTarget("nav", it) },
                contentFocus = navContentFocus,
                onNavigateDown = {
                    if (showHomeHero && tab == HomeTab.Recommend && !loading && error == null) {
                        resetToHero()
                        true
                    } else navigateToFirstContent()
                },
                hazeState = hazeState,
            )
        }
        LaunchedEffect(pendingResumeRemoval?.id) {
            if (pendingResumeRemoval != null) {
                withFrameNanos { }
                removeFocus.requestTvFocus()
            }
        }
        pendingResumeRemoval?.let { item ->
            AlertDialog(
                onDismissRequest = { pendingResumeRemoval = null },
                title = { Text("从继续观看中移除") },
                text = {
                    Column {
                        Text("《${item.name}》")
                        Text("只从这一行移除，不影响播放记录", color = TextSub, fontSize = LuminaType.Label.fontSize)
                    }
                },
                confirmButton = {
                    ResumeRemovalPill(
                        focusRequester = removeFocus,
                        onClick = {
                            val oldIndex = resume.indexOfFirst { it.id == item.id }
                            AppRuntime.prefs?.hideResumeItem(item)
                            val nextFocus = resume.getOrNull(oldIndex + 1) ?: resume.getOrNull(oldIndex - 1)
                            focusMemory.mediaId = nextFocus?.id
                            focusMemory.mediaSection = nextFocus?.let { "resume" }
                            restoreTargetId = nextFocus?.id
                            pendingResumeRemoval = null
                            resumeFilterVersion++
                            scope.launch {
                                withFrameNanos { }
                                if (nextFocus == null) {
                                    if (showHomeHero) resetToHero() else homeFocus.navigate(listOf(HomeNavTarget))
                                } else homeFocus.navigate(listOf(HomeFocusTarget("resume", nextFocus.id), selectedHeroTarget(), HomeNavTarget))
                            }
                        }
                    )
                },
                dismissButton = { TextButton(onClick = { pendingResumeRemoval = null }) { Text("取消") } },
            )
        }
    }
    }
}

@Composable
private fun NavBar(
    modifier: Modifier = Modifier,
    tab: HomeTab,
    onSelect: (HomeTab, String?) -> Unit,
    onSearch: () -> Unit,
    onSettings: () -> Unit,
    onSwitchServer: () -> Unit,
    onLogout: () -> Unit,
    onServerSwitched: () -> Unit,
    navFocus: FocusRequester,
    homeFocus: HomeFocusRegistry,
    onNavFocused: (String) -> Unit,
    contentFocus: FocusRequester,
    onNavigateDown: () -> Boolean,
    hazeState: HazeState,
) {
    Box(modifier) {
        ServerCapsule(
            modifier = Modifier.align(Alignment.TopStart).padding(start = TvSafeArea.horizontal(Space.l + Space.xs), top = TvSafeArea.vertical(LuminaSpacing.Lg)),
            onSwitchServer = onSwitchServer,
            onLogout = onLogout,
            onServerSwitched = onServerSwitched,
            navFocus = navFocus,
            homeFocus = homeFocus,
            contentFocus = contentFocus,
            serverFocus = homeFocus.requester(HomeFocusTarget("nav", "server")),
            onFocused = { onNavFocused("server") },
            onNavigateDown = onNavigateDown,
        )
        TopNavBar(
            modifier = Modifier.align(Alignment.TopEnd).padding(top = TvSafeArea.vertical(LuminaSpacing.Lg), end = TvSafeArea.horizontal(Space.l)),
            tab = tab,
            onSelect = onSelect,
            onSettings = onSettings,
            onSearch = onSearch,
            navFocus = navFocus,
            homeFocus = homeFocus,
            onNavFocused = onNavFocused,
            contentFocus = contentFocus,
            onNavigateDown = onNavigateDown,
        )
    }
}

@Composable
private fun ServerCapsule(
    modifier: Modifier,
    onSwitchServer: () -> Unit,
    onLogout: () -> Unit,
    onServerSwitched: () -> Unit,
    navFocus: FocusRequester,
    homeFocus: HomeFocusRegistry,
    contentFocus: FocusRequester,
    serverFocus: FocusRequester,
    onFocused: () -> Unit,
    onNavigateDown: () -> Boolean,
) {
    val context = LocalContext.current
    var serverMenuOpen by remember { mutableStateOf(false) }
    val capsuleInteraction = remember { MutableInteractionSource() }
    val capsuleFocused by capsuleInteraction.collectIsFocusedAsState()
    val glassShape = RoundedCornerShape(LuminaRadius.Control)
    val menuShape = ShapeScale.panel
    Box(modifier.wrapContentSize()) {
        Box(
            Modifier
                .height(LuminaSize.ChipHeight)
                .widthIn(min = LuminaSize.ServerCapsuleMinWidth, max = LuminaSize.ServerCapsuleMaxWidth)
                .clip(glassShape)
                .glassSurface(glassShape, tone = if (capsuleFocused) GlassTone.Accent else GlassTone.Normal)
                .focusRequester(serverFocus).observeHomeFocus(serverFocus, homeFocus)
                .onFocusChanged { if (it.isFocused) onFocused() }
                .focusProperties { down = contentFocus }
                .clickable(
                    interactionSource = capsuleInteraction,
                    indication = null,
                    onClick = { serverMenuOpen = true },
                )
                .focusProperties { down = contentFocus }
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) false
                    else when (event.key) {
                        Key.DirectionDown -> onNavigateDown()
                        Key.DirectionRight -> {
                            navFocus.requestTvFocus()
                            true
                        }
                        else -> false
                    }
                },
        ) {
            Box(Modifier.fillMaxSize().padding(horizontal = LuminaSpacing.Md)) {
                Text(
                    AppRuntime.serverDisplayName?.takeIf { it.isNotBlank() }
                        ?: AppRuntime.prefs?.serverName?.takeIf { it.isNotBlank() }
                        ?: AppRuntime.session?.serverName ?: "Emby",
                    modifier = Modifier.fillMaxWidth().padding(horizontal = LuminaSpacing.Panel).align(Alignment.Center),
                    color = Color.White.copy(alpha = 0.94f),
                    fontSize = LuminaType.NavLabel.fontSize,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.2.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Canvas(Modifier.size(LuminaSize.ServerChevronSize).align(Alignment.CenterEnd)) {
                    val chevron = Path().apply {
                        // M33C 保留 1.4.dp：一次性定位或自绘图形坐标；不并入布局间距。
                        // M33C 保留 2.9.dp：一次性定位或自绘图形坐标；不并入布局间距。
                        moveTo(1.4.dp.toPx(), 2.9.dp.toPx())
                        // M33C 保留 4.dp：一次性定位或自绘图形坐标；不并入布局间距。
                        // M33C 保留 5.2.dp：一次性定位或自绘图形坐标；不并入布局间距。
                        lineTo(4.dp.toPx(), 5.2.dp.toPx())
                        // M33C 保留 6.6.dp：一次性定位或自绘图形坐标；不并入布局间距。
                        // M33C 保留 2.9.dp：一次性定位或自绘图形坐标；不并入布局间距。
                        lineTo(6.6.dp.toPx(), 2.9.dp.toPx())
                    }
                    drawPath(
                        path = chevron,
                        color = Color.White.copy(alpha = if (capsuleFocused) 0.80f else 0.45f),
                        style = Stroke(width = LuminaStroke.Fine.toPx(), cap = StrokeCap.Round),
                    )
                }
            }
        }
        DropdownMenu(
                    expanded = serverMenuOpen,
                    onDismissRequest = { serverMenuOpen = false },
                    modifier = Modifier.width(LuminaSize.ServerMenuWidth),
                ) {
                    Column(
                        Modifier
                            .clip(menuShape)
                            .padding(LuminaSpacing.Compact),
                    ) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = LuminaSpacing.Compact, vertical = LuminaSpacing.Sm), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(LuminaSize.ServerAvatarSize).clip(RoundedCornerShape(LuminaRadius.CompactCapsule)).background(LuminaColors.SurfaceServerBadge), contentAlignment = Alignment.Center) {
                                Text("L", color = Accent, fontSize = LuminaType.ActionTitle.fontSize, fontWeight = FontWeight.Black)
                            }
                            Spacer(Modifier.width(LuminaSpacing.Compact))
                            Column {
                                Text("当前服务器", color = TextSub, fontSize = LuminaType.Label.fontSize)
                                Text(
                                    AppRuntime.session?.userName ?: "未登录",
                                    color = TextMain, fontSize = LuminaType.BodySmall.fontSize, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(LuminaSpacing.Xs))
                        val savedServers = AppRuntime.prefs?.savedServerList().orEmpty()
                        Column(
                            if (savedServers.size > 5) {
                                Modifier.heightIn(max = LuminaSize.ServerListMaxHeight).verticalScroll(rememberScrollState())
                            } else Modifier,
                        ) {
                            savedServers.forEach { server ->
                                val current = server.url.trimEnd('/').equals(
                                    AppRuntime.session?.baseUrl?.trimEnd('/'),
                                    ignoreCase = true,
                                )
                                Box(Modifier.fillMaxWidth().height(LuminaSize.ControlRowHeight), contentAlignment = Alignment.CenterStart) {
                                    FocusSurface(
                                        modifier = Modifier.fillMaxWidth().height(LuminaSize.ActionHeight),
                                        corner = LuminaRadius.Md,
                                        scaleTo = 1f,
                                        onClick = {
                                            if (AppRuntime.switchToServer(server.url)) {
                                                serverMenuOpen = false
                                                onServerSwitched()
                                            } else {
                                                if (AppRuntime.prefs?.prepareServerLogin(server.url, server.userName) == true) {
                                                    serverMenuOpen = false
                                                    android.widget.Toast.makeText(
                                                        context,
                                                        "该服务器登录已过期，请重新登录",
                                                        android.widget.Toast.LENGTH_SHORT,
                                                    ).show()
                                                    onSwitchServer()
                                                }
                                            }
                                        },
                                    ) { focused ->
                                        Row(
                                            Modifier.fillMaxSize()
                                                .clip(RoundedCornerShape(LuminaRadius.Md))
                                                .background(if (focused) LuminaColors.SurfaceControlFocusedMedium else Color.Transparent)
                                                .padding(horizontal = LuminaSpacing.Compact),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                if (current) "✓ ${server.name}" else server.name,
                                                modifier = Modifier.weight(1f),
                                                color = if (current) Accent else TextMain,
                                                fontSize = LuminaType.BodySmall.fontSize,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Spacer(Modifier.width(LuminaSpacing.Sm))
                                            Text(
                                                runCatching { android.net.Uri.parse(server.url).host }.getOrNull().orEmpty(),
                                                color = TextSub,
                                                fontSize = LuminaType.Label.fontSize,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (savedServers.isNotEmpty()) {
                            Spacer(Modifier.fillMaxWidth().height(LuminaStroke.Thin).background(LuminaColors.DividerMenu))
                            Spacer(Modifier.height(LuminaSpacing.Xs))
                        }
                        MenuRowGlass("切换服务器 / 账号", "重新扫码或输入地址登录") { serverMenuOpen = false; onSwitchServer() }
                        MenuRowGlass("退出当前服务器", "清除登录状态并返回登录页", danger = true) { serverMenuOpen = false; onLogout() }
                    }
                }
    }
}

@Composable
private fun MenuRowGlass(title: String, sub: String, danger: Boolean = false, onClick: () -> Unit) {
    FocusSurface(
        modifier = Modifier.fillMaxWidth().height(LuminaSize.LargeMenuRowHeight),
        corner = LuminaRadius.Lg, scaleTo = 1.0f, onClick = onClick,
    ) { focused ->
        Row(
            Modifier.fillMaxSize()
                .background(
                    when {
                        focused -> if (danger) LuminaColors.StateDangerFocused else LuminaColors.SurfaceControlFocused
                        else -> LuminaColors.SurfaceControlBackgroundFaint
                    },
                    RoundedCornerShape(LuminaRadius.Lg),
                )
                .padding(horizontal = LuminaSpacing.Md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, color = if (danger) LuminaColors.StateError else TextMain, fontSize = LuminaType.BodySmall.fontSize, fontWeight = FontWeight.SemiBold)
                Text(sub, color = TextSub, fontSize = LuminaType.Label.fontSize)
            }
            Text("›", color = TextSub, fontSize = LuminaType.BodyLarge.fontSize)
        }
    }
}
@Composable
private fun TopNavBar(
    modifier: Modifier,
    tab: HomeTab,
    onSelect: (HomeTab, String?) -> Unit,
    onSettings: () -> Unit,
    onSearch: () -> Unit,
    navFocus: FocusRequester,
    homeFocus: HomeFocusRegistry,
    onNavFocused: (String) -> Unit,
    contentFocus: FocusRequester,
    onNavigateDown: () -> Boolean,
) {
    val entries = listOf(
        Triple("首页", Icons.Rounded.Home, tab == HomeTab.Recommend),
        Triple("收藏", Icons.Rounded.Favorite, tab == HomeTab.Favorites),
        Triple("媒体库", Icons.Rounded.Movie, tab == HomeTab.Media),
        Triple("搜索", Icons.Rounded.Search, false),
        Triple("设置", Icons.Rounded.Settings, false),
    )
    Row(
        modifier
            .height(LuminaSize.NavigationHeight)
            .padding(horizontal = LuminaSpacing.Compact),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        entries.forEachIndexed { index, (label, icon, active) ->
            val navKeys = listOf("home", "favorites", "media", "search", "settings")
            val navTarget = HomeFocusTarget("nav", navKeys[index])
            Box(Modifier.width(LuminaSize.NavigationItemWidth).height(LuminaSize.ControlRowHeight)) {
            var focusedState by remember { mutableStateOf(false) }
            var labelVisible by remember { mutableStateOf(false) }
            LaunchedEffect(focusedState) {
                if (focusedState) {
                    delay(220)
                    labelVisible = true
                } else labelVisible = false
            }
            FocusSurface(
                modifier = Modifier.fillMaxSize()
                    .focusRequester(homeFocus.requester(navTarget))
                    .observeHomeFocus(homeFocus.requester(navTarget), homeFocus)
                    .focusProperties {
                        down = contentFocus
                        left = homeFocus.requester(HomeFocusTarget("nav", navKeys.getOrNull(index - 1) ?: "server"))
                        right = navKeys.getOrNull(index + 1)?.let { homeFocus.requester(HomeFocusTarget("nav", it)) } ?: FocusRequester.Cancel
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                            onNavigateDown()
                        } else false
                    },
                corner = LuminaRadius.Navigation,
                scaleTo = 1.08f,
                onFocused = { onNavFocused(navTarget.id) },
                onFocusChanged = { focusedState = it },
                onClick = {
                    when (index) {
                        0 -> onSelect(HomeTab.Recommend, null)
                        1 -> onSelect(HomeTab.Favorites, null)
                        2 -> onSelect(HomeTab.Media, null)
                        3 -> onSearch()
                        4 -> onSettings()
                    }
                },
            ) { focused ->
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(if (focused) LuminaColors.SurfaceControlBackgroundEmphasis else Color.Transparent, RoundedCornerShape(LuminaRadius.Navigation))
                        .then(if (focused) Modifier.border(LuminaStroke.Thin, LuminaColors.BorderNavigationFocused, RoundedCornerShape(LuminaRadius.Navigation)) else Modifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        Icon(icon, contentDescription = label, tint = if (active || focused) Accent else LuminaColors.TextNavigationIcon, modifier = Modifier.size(LuminaSize.IconNavigation))
                        Spacer(Modifier.height(LuminaSpacing.Sm))
                        Box(Modifier.width(LuminaSize.NavigationIndicatorWidth).height(LuminaSize.NavigationIndicatorHeight).background(if (active) Accent.copy(alpha = 0.9f) else Color.Transparent, RoundedCornerShape(LuminaRadius.Indicator)))
                    }
                }
            }
            if (labelVisible) {
                Popup(
                    alignment = Alignment.TopCenter,
                    // M33C 保留 84.dp：一次性定位或自绘图形坐标；不并入布局间距。
                    offset = IntOffset(0, with(LocalDensity.current) { 84.dp.roundToPx() }),
                    properties = PopupProperties(focusable = false, dismissOnBackPress = false, dismissOnClickOutside = false),
                ) {
                    Text(
                        label,
                        // M33C 保留 8.dp：阴影/模糊效果参数不属于本单四类；原样保留。
                        modifier = Modifier.shadow(8.dp, RoundedCornerShape(LuminaRadius.Sm))
                            .background(LuminaColors.SurfaceNavigationTooltip, RoundedCornerShape(LuminaRadius.Sm))
                            .padding(horizontal = LuminaSpacing.Sm, vertical = LuminaSpacing.Xs),
                        color = Color.White,
                        fontSize = LuminaType.Body.fontSize,
                        maxLines = 1,
                    )
                }
            }
            }
            if (index == 2) {
                Spacer(Modifier.width(LuminaSpacing.Inline))
                Spacer(Modifier.width(LuminaStroke.Thin).height(LuminaSize.NavigationDividerHeight).background(LuminaColors.Divider))
                Spacer(Modifier.width(LuminaSpacing.Inline))
            } else if (index < entries.lastIndex) Spacer(Modifier.width(LuminaSpacing.Sm))
        }
    }
}

/** 内部排序键 → Emby SortBy/SortOrder，多处复用避免各写一份。 */
internal fun sortParams(sort: String, order: String): Pair<String, String> = when (sort) {
    "name" -> "SortName" to order
    "rating" -> "CommunityRating" to order
    "year" -> "ProductionYear" to order
    "plays" -> "PlayCount" to order
    "runtime" -> "Runtime" to order
    "random" -> "Random" to "Ascending"
    else -> "DateCreated" to order
}

internal fun libraryBrowseKey(libraryId: String, sort: String, order: String): String {
    val (sortBy, sortOrder) = sortParams(sort, order)
    return "library:$libraryId:$sortBy:$sortOrder"
}

private val SORT_LABELS = linkedMapOf(
    "date" to "最新添加",
    "name" to "名称",
    "rating" to "评分",
    "year" to "年份",
    "plays" to "播放次数",
    "runtime" to "时长",
    "random" to "随机样本（最多50部）",
)

@Composable
private fun TopAction(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    FocusSurface(
        modifier = Modifier.height(LuminaSize.CompactActionHeight),
        corner = LuminaRadius.SmallCapsule,
        scaleTo = 1.05f,
        onClick = onClick,
    ) { focused ->
        Row(
            Modifier.fillMaxSize().background(
                if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceControlBackgroundSubtle,
                RoundedCornerShape(LuminaRadius.SmallCapsule),
            ).padding(horizontal = LuminaSpacing.Compact),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = label, tint = if (focused) Accent else TextMain, modifier = Modifier.size(LuminaSize.IconCompact))
            Spacer(Modifier.width(LuminaSpacing.InlineTight))
            Text(label, color = if (focused) Accent else TextMain, fontSize = LuminaType.Body.fontSize)
        }
    }
}

@Composable
private fun TabChip(
    label: String,
    active: Boolean,
    width: androidx.compose.ui.unit.Dp,
    height: androidx.compose.ui.unit.Dp = LuminaSize.ChipHeight,
    onClick: () -> Unit,
) {
    FocusSurface(
        modifier = Modifier.height(height).width(width),
        // M33C 保留 17.dp：TabChip 随高度计算的最小半径；保留完整计算式。
        corner = (height / 2).coerceAtLeast(17.dp),
        scaleTo = 1.06f,
        onClick = onClick,
    ) { focused ->
        Box(
            Modifier.fillMaxSize().background(
                when {
                    active -> Accent.copy(alpha = 0.9f)
                    focused -> LuminaColors.SurfaceControlFocusedStrong
                    else -> LuminaColors.SurfaceControlBackgroundSubtle
                },
                // M33C 保留 17.dp：TabChip 随高度计算的最小半径；保留完整计算式。
                RoundedCornerShape((height / 2).coerceAtLeast(17.dp)),
            ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                color = if (active) LuminaColors.TextOnAccent else TextMain,
                fontSize = LuminaType.Label.fontSize,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = LuminaSpacing.Compact),
            )
        }
    }
}

/** 媒体库：展示服务器自带的全部分类（按 setup 顺序），可一直往下滑；隐藏项由设置页控制。 */
@Composable
private fun HomeLibraryRow(
    views: List<LibraryView>,
    contents: Map<String, List<MediaItem>>,
    counts: Map<String, Int?>,
    registry: HomeFocusRegistry,
    rows: List<HomeFocusRow>,
    selectedHero: () -> HomeFocusTarget,
    onFocused: (String) -> Unit,
    onOpenLibrary: (LibraryView) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
    val rowLayout = HomeHeroSpec.forWidth(maxWidth - TvSafeArea.Horizontal * 2)
    Column(Modifier.padding(top = Space.section).homeRowFocusLift()) {
        Text(
            "媒体库",
            color = TextMain,
            fontSize = LuminaType.SectionTitle.fontSize,
            lineHeight = LuminaType.SectionTitle.lineHeight,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(start = TvSafeArea.horizontal(LuminaSpacing.PageInset), bottom = LuminaSpacing.Compact),
        )
        LazyRow(
            state = registry.rowState("libraries"),
            modifier = Modifier.fillMaxWidth().homeRowLiftSpace().focusGroup(),
            contentPadding = PaddingValues(
                start = TvSafeArea.horizontal(LuminaSpacing.PageInset), end = TvSafeArea.horizontal(LuminaSpacing.PageInset),
                top = HomeRowLiftSpec.Lift, bottom = HomeRowLiftSpec.Lift,
            ),
            horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Xl),
        ) {
            itemsIndexed(views, key = { _, view -> "libcard-${view.id}" }) { index, view ->
                val shape = RoundedCornerShape(LuminaRadius.Control)
                val imageWidth = rowLayout.rowCardWidth(LuminaSize.LibraryRowImageWidth)
                val imageHeight = rowLayout.rowCardWidth(LuminaSize.LibraryRowImageHeight)
                val imageSize = rememberMediaImageSize(imageWidth, imageHeight, requestHeight = ImageSizes.LIBRARY_HEIGHT)
                val ownImage = remember(view.id, view.imageTag, imageSize) {
                    view.imageTag?.let { AppRuntime.client?.libraryPrimaryImageUrl(view.id, maxHeight = ImageSizes.LIBRARY_HEIGHT, maxWidth = imageSize.width) }
                }
                val posterImage = contents[view.id]?.firstOrNull()?.let { AppRuntime.client?.imageUrl(it, maxHeight = ImageSizes.LIBRARY_HEIGHT, maxWidth = imageSize.width) }
                val imageUrl = ownImage ?: posterImage
                FocusSurface(
                    modifier = Modifier.width(imageWidth).height(imageHeight)
                        .homeRowNavigation(registry, rows, "libraries", index, selectedHero),
                    corner = LuminaRadius.Control,
                    scaleTo = 1.04f,
                    focusRequester = registry.requester(HomeFocusTarget("libraries", view.id)),
                    onFocused = { onFocused(view.id) },
                    onClick = { onOpenLibrary(view) },
                ) { focused ->
                    Box(Modifier.fillMaxSize().background(InkSoft, shape)) {
                        if (imageUrl != null) {
                            AsyncImage(
                                model = rememberSizedMediaImage(imageUrl, imageWidth, imageHeight, requestHeight = ImageSizes.LIBRARY_HEIGHT),
                                placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Box(
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.55f)
                                .background(
                                    Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.45f to Color.Black.copy(alpha = 0.72f),
                                        1f to Color.Black.copy(alpha = 0.88f),
                                    ),
                                ),
                        )
                        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(LuminaSpacing.Md)) {
                            Text(
                                view.name,
                                color = Color.White,
                                fontSize = LuminaType.Title.fontSize,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                libraryCategoryCountLabel(counts[view.id], contents[view.id].orEmpty().size),
                                color = Color.White.copy(alpha = 0.6f),
                                fontSize = LuminaType.Label.fontSize,
                            )
                        }
                        if (focused) Box(Modifier.fillMaxSize().border(LuminaStroke.Medium, Accent, shape))
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun MediaLibrary(
    views: List<LibraryView>,
    contents: Map<String, List<MediaItem>>,
    counts: Map<String, Int?>,
    gridState: LazyGridState,
    active: Boolean,
    focusMemory: HomeFocusMemory,
    homeFocus: HomeFocusRegistry,
    onLibraryFocused: (String) -> Unit,
    onOpenLibrary: (LibraryView) -> Unit,
    firstItemFocus: FocusRequester,
) {
    if (views.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("服务器暂无媒体库分类", color = TextSub, fontSize = LuminaType.BodySmall.fontSize)
        }
        return
    }
    val categoryScope = rememberCoroutineScope()
    var pendingRestoreId by remember(gridState) { mutableStateOf(focusMemory.libraryId) }
    val restoreIndex = pendingRestoreId?.let { id -> views.indexOfFirst { it.id == id }.coerceAtLeast(0) } ?: -1
    val restoreId = views.getOrNull(restoreIndex)?.id
    val restoreFocus = remember { FocusRequester() }
    LaunchedEffect(gridState, active, restoreIndex, restoreId) {
        if (!active || restoreId == null) return@LaunchedEffect
        val isTargetVisible = {
            gridState.layoutInfo.visibleItemsInfo.any { it.index == restoreIndex && it.key == restoreId }
        }
        withFrameNanos { }
        if (!isTargetVisible()) gridState.scrollToItem(restoreIndex)
        snapshotFlow(isTargetVisible).first { it }
        withFrameNanos { }
        val targetFocus = if (restoreIndex == 0) firstItemFocus else restoreFocus
        requestHomeFocus(listOf(targetFocus, firstItemFocus),
            prepare = { if (it === firstItemFocus && gridState.needsFocusScroll(0)) gridState.scrollToItem(0) },
            request = { homeFocus.request(it) }, nextFrame = { withFrameNanos { } },
            failed = { _, attempt, reason -> PageLog.add("homeFocus category attempt=$attempt reason=$reason") })
        pendingRestoreId = null
    }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = TvSafeArea.horizontal(LuminaSpacing.HomePageInset), end = TvSafeArea.horizontal(LuminaSpacing.HomePageInset), top = LuminaSpacing.HomeContentTop, bottom = TvSafeArea.vertical(LuminaSpacing.Inline))) {
            Text("媒体库", color = TextMain, fontSize = LuminaType.PanelTitle.fontSize, fontWeight = FontWeight.Bold)
        }
        val libraryScale = 1.04f
        LazyVerticalGrid(
            columns = GridCells.Adaptive(LuminaSize.LibraryCardWidth),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                horizontal = maxOf(TvSafeArea.horizontal(LuminaSpacing.HomePageInset),
                    PosterFocusSpec.gutter(LuminaSize.LibraryCardWidth, libraryScale)),
                vertical = maxOf(LuminaSpacing.Lg,
                    PosterFocusSpec.gutter(LuminaSize.LibraryCardHeight, libraryScale, lifted = true)),
            ),
            verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Lg),
            horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Lg),
        ) {
            itemsIndexed(views, key = { _, view -> view.id }) { index, v ->
                val libraryItems = contents[v.id].orEmpty()
                val cardRequester = when (v.id) {
                    views.first().id -> firstItemFocus
                    restoreId -> restoreFocus
                    else -> null
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    FocusSurface(
                        modifier = Modifier.width(LuminaSize.LibraryCardWidth).height(LuminaSize.LibraryCardHeight)
                            .then(cardRequester?.let { Modifier.observeHomeFocus(it, homeFocus) } ?: Modifier),
                        corner = LuminaRadius.Xl,
                        scaleTo = libraryScale,
                        focusRequester = cardRequester,
                        onFocused = {
                            onLibraryFocused(v.id)
                            categoryScope.launch { if (gridState.needsFocusScroll(index)) gridState.scrollToItem(index) }
                        },
                        onClick = { onOpenLibrary(v) },
                    ) { focused ->
                        val shape = RoundedCornerShape(LuminaRadius.Xl)
                        Box(
                            Modifier.fillMaxSize()
                                // M33C 保留 16.dp：阴影/模糊效果参数不属于本单四类；原样保留。
                                .then(if (focused) Modifier.shadow(16.dp, shape, clip = false) else Modifier)
                                .background(LuminaColors.SurfaceMediaCard, shape)
                                .then(if (focused) Modifier.border(LuminaStroke.Thick, Accent, shape) else Modifier)
                                .clip(shape)
                        ) {
                            if (libraryItems.isNotEmpty()) {
                                Row(Modifier.fillMaxSize()) {
                                    repeat(2) { column ->
                                        Column(Modifier.weight(1f).fillMaxHeight()) {
                                            repeat(2) { row ->
                                                val imageItem = libraryItems.getOrNull(column * 2 + row)
                                                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(MediaPlaceholderColor)) {
                                                    imageItem?.let { media ->
                                                        val imageSize = rememberMediaImageSize(maxWidth, maxHeight, requestHeight = ImageSizes.THUMB_HEIGHT)
                                                        AsyncImage(
                                                            model = rememberSizedMediaImage(
                                                                AppRuntime.client?.imageUrl(media, maxHeight = ImageSizes.THUMB_HEIGHT, maxWidth = imageSize.width),
                                                                maxWidth, maxHeight, requestHeight = ImageSizes.THUMB_HEIGHT,
                                                            ),
                                                            placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                                                            contentDescription = null,
                                                            contentScale = ContentScale.Crop,
                                                            modifier = Modifier.fillMaxSize(),
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                Box(Modifier.fillMaxSize().background(if (focused) LuminaColors.BackgroundLibraryFocusedScrim else LuminaColors.BackgroundScrimMedium))
                            }
                            Box(Modifier.fillMaxWidth().height(LuminaStroke.Thin).background(LuminaColors.BorderEdgeHighlightStrong).align(Alignment.TopCenter))
                            Column(Modifier.align(Alignment.BottomStart).padding(LuminaSpacing.Lg)) {
                                Text(v.name, color = Color.White, fontSize = LuminaType.Heading.fontSize, fontWeight = FontWeight.Bold)
                                Text(
                                    libraryCategoryCountLabel(counts[v.id], libraryItems.size),
                                    color = LuminaColors.TextSecondary,
                                    fontSize = LuminaType.Label.fontSize,
                                )
                            }
                            Text("›", color = LuminaColors.TextSecondary, fontSize = LuminaType.PageTitle.fontSize, modifier = Modifier.align(Alignment.BottomEnd).padding(LuminaSpacing.Lg))
                        }
                    }
                }
            }
        }
    }
}

internal fun libraryCategoryCountLabel(totalCount: Int?, sampleCount: Int): String =
    totalCount?.let { "共 $it 部" }
        ?: sampleCount.takeIf { it > 0 }?.let { "预览 $it 部" }
        ?: "数量未知"

@Composable
private fun TopButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    FocusSurface(
        modifier = Modifier.size(LuminaSize.IconButtonMd),
        corner = LuminaRadius.Xl,
        scaleTo = 1.12f,
        onClick = onClick,
    ) { focused ->
        Box(
            Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceRaised),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (focused) Accent else TextMain, modifier = Modifier.size(LuminaSize.IconToolbar))
        }
    }
}

/** Bounded account-local exposure history. Merely selecting or preloading a candidate never writes it. */
internal class HeroExposureHistory(private val maxAccounts: Int = 8, private val maxItems: Int = 12) {
    init { require(maxAccounts > 0 && maxItems > 0) }
    private val accounts = LinkedHashMap<String, MutableList<String>>()
    @Synchronized fun snapshot(account: String?): Set<String> = accounts[account]?.toSet().orEmpty()
    @Synchronized fun record(account: String, itemId: String) {
        if (account.isBlank() || itemId.isBlank()) return
        val recent = accounts.remove(account) ?: mutableListOf()
        recent.remove(itemId)
        recent.add(itemId)
        while (recent.size > maxItems) recent.removeAt(0)
        accounts[account] = recent
        while (accounts.size > maxAccounts) accounts.remove(accounts.keys.first())
    }
}

private val heroExposureHistory = HeroExposureHistory()

internal fun heroHourContext(nowMs: Long): Long = Math.floorDiv(nowMs, 3_600_000L)

@Composable
internal fun rememberScopedHomeHeroItems(
    account: String?, hour: Long,
    latest: List<MediaItem>, movies: List<MediaItem>, series: List<MediaItem>, favorites: List<MediaItem>,
    unavailableIds: Set<String>, history: HeroExposureHistory,
): List<MediaItem> = key(account, hour) {
    rememberHomeHeroItems(latest, movies, series, favorites, unavailableIds) { pool, recent, size ->
        pickHeroItems(pool, recent, size, seed = hour xor (account.orEmpty().hashCode().toLong() shl 32),
            shownIds = history.snapshot(account))
    }
}

/** All measurements are pixels; the area ratio is unchanged by display density. */
internal fun heroViewportVisible(width: Float, height: Float, visibleWidth: Float, visibleHeight: Float): Boolean =
    width > 0f && height > 0f && visibleWidth > 0f && visibleHeight > 0f &&
        visibleWidth.coerceAtMost(width) * visibleHeight.coerceAtMost(height) >= width * height * 0.5f

/** Invoked after drawContent, with the owning (possibly transitioning) bitmap, never from selection. */
internal class HeroExposureTracker {
    private var lastRecorded: Pair<String, String>? = null
    fun onDraw(account: String?, layer: HeroImageLayer?, active: Boolean, foreground: Boolean,
        viewportVisible: Boolean, imageReady: Boolean, onVisible: (String, String) -> Unit) {
        val current = if (!account.isNullOrBlank() && layer != null && active && foreground && viewportVisible && imageReady)
            account to layer.itemId else null
        if (current != null && current != lastRecorded) onVisible(current.first, current.second)
        lastRecorded = current
    }
}

internal data class HeroImageLayer(val itemId: String, val imageUrl: String)

internal fun heroDisplayLayer(
    bottom: HeroImageLayer?,
    top: HeroImageLayer?,
    topLoaded: Boolean,
    pastWipeMidpoint: Boolean,
): HeroImageLayer? = top?.takeIf { topLoaded && pastWipeMidpoint } ?: bottom

/** Weighted sampling without replacement, deterministic for a seed and independent of input order. */
internal fun pickHeroItems(pool: List<MediaItem>, recentIds: Set<String>, size: Int = HomeHeroSpec.COUNT,
    seed: Long = heroHourContext(System.currentTimeMillis()), shownIds: Set<String> = emptySet()): List<MediaItem> {
    if (pool.isEmpty() || size <= 0) return emptyList()
    fun score(item: MediaItem): Double {
        var s = 0.0
        if (item.backdropTags.isNotEmpty() || !item.backdropTag.isNullOrBlank()) s += 3.0
        if (!item.logoTag.isNullOrBlank()) s += 2.0
        if (item.positionTicks > 0 && !item.played) s += 3.0
        if (item.id in recentIds) s += 2.0
        if (item.id in shownIds) s -= 4.0
        if (item.played) s -= 2.0
        val minutes = (item.runtimeTicks ?: 0L) / 600_000_000L
        if (minutes in 1..59) s -= 3.0
        val rating = (item.communityRating ?: item.rating ?: 0.0).takeIf { it.isFinite() } ?: 0.0
        return s + (rating / 3.0).coerceIn(0.0, 3.0)
    }
    val candidates = pool.filter { it.id.isNotBlank() }.distinctBy { it.id }
        .sortedWith(compareByDescending<MediaItem> { score(it) }.thenBy { it.id }).take(40)
    val random = java.util.Random(seed)
    val remaining = candidates.toMutableList()
    val picked = mutableListOf<MediaItem>()
    while (picked.size < size && remaining.isNotEmpty()) {
        val previousGenre = picked.lastOrNull()?.genres?.firstOrNull()?.trim()?.lowercase(java.util.Locale.ROOT)
        val weights = remaining.map { candidate ->
            val genre = candidate.genres.firstOrNull()?.trim()?.lowercase(java.util.Locale.ROOT)
            val diversity = if (!previousGenre.isNullOrBlank() && genre == previousGenre) 0.35 else 1.0
            kotlin.math.exp(score(candidate) / 3.0) * diversity
        }
        val draw = random.nextDouble() * weights.sum()
        var cumulative = 0.0
        val next = weights.indexOfFirst { weight -> cumulative += weight; draw < cumulative }
            .takeIf { it >= 0 } ?: remaining.lastIndex
        picked += remaining.removeAt(next)
    }
    PageLog.add("heroPool candidates=${pool.size} ranked=${candidates.size} excluded=${(pool.size - picked.size).coerceAtLeast(0)} top3=${picked.take(3).joinToString(",") { it.id }}")
    return picked
}

private data class HomeHeroFrame(val itemId: String, val imageUrl: String, val drawable: android.graphics.drawable.Drawable)

@Composable
private fun rememberHomeHeroRemoveAnimations(): Boolean {
    val context = LocalContext.current
    var disabled by remember { mutableStateOf(!android.animation.ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(context) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                disabled = !android.animation.ValueAnimator.areAnimatorsEnabled()
            }
        }
        context.contentResolver.registerContentObserver(
            android.provider.Settings.Global.getUriFor(android.provider.Settings.Global.ANIMATOR_DURATION_SCALE),
            false, observer,
        )
        onDispose { context.contentResolver.unregisterContentObserver(observer) }
    }
    return disabled
}

@Composable
private fun Hero(
    items: List<MediaItem>,
    heroWidth: Dp,
    heroHeight: Dp,
    selection: MutableIntState,
    thumbnailFocus: List<FocusRequester>,
    rowState: LazyListState,
    downFocus: FocusRequester,
    onThumbnailFocused: (Int) -> Unit,
    onOpenDetail: (String) -> Unit,
    artworkFocus: FocusRequester,
    navFocus: FocusRequester,
    homeFocus: HomeFocusRegistry,
    onNavigateDown: () -> Boolean,
    onHeroFocusChanged: (Boolean) -> Unit,
    onItemVisible: (String, String) -> Unit,
    hazeState: HazeState,
    active: Boolean = true,
) {
    val currentIndex = selection.intValue
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val client = AppRuntime.client
    val itemIds = remember(items) { items.map { it.id } }
    var details by remember(client, itemIds) { mutableStateOf<Map<String, MediaItem>>(emptyMap()) }
    LaunchedEffect(itemIds, client, active, lifecycle) {
        if (!active || client == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { selection.intValue }.collectLatest { selectedIndex ->
                loadHomeHeroDetails(items, selectedIndex, details,
                    fetchBatch = { ids -> client.getItemsByIdsResult(ids, HOME_HERO_DETAIL_FIELDS) },
                    fetchItem = { media -> catchingRequest { client.getItem(media.id) }.getOrNull() },
                    publish = { updated -> details = updated },
                )
            }
        }
    }
    val enrichedItems = remember(items, details) { items.map { homeHeroMetadata(it, details[it.id]) } }
    val item = enrichedItems.getOrNull(homeHeroSelectedIndex(currentIndex, items.size))
    val rowLayout = HomeHeroSpec.forWidth(heroWidth - TvSafeArea.Horizontal * 2)
    val compact = rowLayout.visibleCount < HomeHeroSpec.VISIBLE_COUNT
    val horizontalInset = TvSafeArea.horizontal(if (compact) LuminaSpacing.Xl else LuminaSpacing.PageInset)
    val bottomInset = TvSafeArea.vertical(if (compact) LuminaSpacing.Xl else LuminaSpacing.Section)
    val titleWidth = if (compact) heroWidth - horizontalInset * 2 else heroWidth * 0.36f
    val removeAnimations = rememberHomeHeroRemoveAnimations()
    val lowMemory = !ThemeRuntime.deviceBlurSupported
    val autoAllowed = homeHeroAutoAllowed(removeAnimations, lowMemory, items.size)
    val fadeMs = if (removeAnimations || lowMemory) 0 else HomeHeroSpec.CROSSFADE_MS
    var timing by rememberSaveable(client?.baseUrl, client?.userId,
        stateSaver = androidx.compose.runtime.saveable.Saver<HomeHeroTiming, Long>(
            save = { it.nextAtMs }, restore = { HomeHeroTiming(it) },
        ),
    ) {
        mutableStateOf(HomeHeroTiming(android.os.SystemClock.elapsedRealtime() + HomeHeroSpec.AUTO_MS))
    }
    val advance by rememberUpdatedState { selection.intValue = homeHeroNextIndex(selection.intValue, items.size) }
    fun pauseAutomatic() {
        timing = timing.afterManual(android.os.SystemClock.elapsedRealtime())
    }
    fun selectThumbnail(index: Int) {
        pauseAutomatic()
        selection.intValue = homeHeroSelectedIndex(index, items.size)
    }
    LaunchedEffect(itemIds, active, autoAllowed, lifecycle) {
        if (!active || items.size < 2) return@LaunchedEffect
        if (!autoAllowed) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            timing = timing.onForeground(android.os.SystemClock.elapsedRealtime())
            while (true) {
                val remaining = timing.remainingMs(android.os.SystemClock.elapsedRealtime())
                if (remaining > 0L) delay(remaining)
                else {
                    advance()
                    timing = timing.afterAutomatic(android.os.SystemClock.elapsedRealtime())
                }
            }
        }
    }

    var frame by remember(client) { mutableStateOf<HomeHeroFrame?>(null) }
    var loadedHeroImages by remember(client) { mutableStateOf<Set<String>>(emptySet()) }
    val heroImageSize = rememberMediaImageSize(heroWidth, heroHeight, requestHeight = ImageSizes.HERO_HEIGHT)
    val latestHeroItem by rememberUpdatedState(item)
    val latestEnrichedItems by rememberUpdatedState(enrichedItems)
    fun imageTarget(media: MediaItem): Pair<String, List<com.lumina.tv.data.WideImageCandidate>>? =
        client?.let { media.id to homeHeroImageCandidates(it, media, maxWidth = heroImageSize.width, maxHeight = ImageSizes.HERO_HEIGHT) }
    suspend fun loadFrame(target: Pair<String, List<com.lumina.tv.data.WideImageCandidate>>): HomeHeroFrame? {
        val loaded = loadHomeHeroImage(target.second) { candidate ->
            val result = context.imageLoader.execute(
                ImageRequest.Builder(context).data(candidate.url).size(heroImageSize.width, heroImageSize.height).crossfade(false).build(),
            ) as? coil.request.SuccessResult
            result?.drawable
        } ?: return null
        return HomeHeroFrame(target.first, loaded.first.url, loaded.second)
    }
    LaunchedEffect(client, active, lifecycle, heroImageSize) {
        if (!active || client == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Metadata-only recomposition must not restart an identical image load.
            snapshotFlow { latestHeroItem?.let(::imageTarget) }.collectLatest { target ->
                val loaded = target?.let { loadFrame(it) } ?: return@collectLatest
                currentCoroutineContext().ensureActive()
                val image = loaded.imageUrl
                loadedHeroImages = loadedHeroImages + image
                // Retain the decoded previous frame until its replacement is ready, including Primary fallback.
                frame = loaded
            }
        }
    }
    LaunchedEffect(client, active, lifecycle, lowMemory, heroImageSize) {
        if (!active || client == null) return@LaunchedEffect
        if (lowMemory) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Warm only the next image. Coil owns the bounded cache; no six-bitmap UI cache.
            snapshotFlow {
                latestEnrichedItems.takeIf { it.size > 1 }
                    ?.getOrNull(homeHeroNextIndex(selection.intValue, latestEnrichedItems.size))?.let(::imageTarget)
            }.collectLatest { target ->
                target?.let { loadFrame(it) }
            }
        }
    }
    val accountScope = client?.let { com.lumina.tv.data.identityScope(it.baseUrl, it.userId) }
    val lifecycleState by lifecycle.currentStateAsState()
    val exposureTracker = remember(client) { HeroExposureTracker() }
    var viewportVisible by remember(client) { mutableStateOf(false) }
    val displayLayer = frame?.let { HeroImageLayer(it.itemId, it.imageUrl) }
    var rowHasFocus by remember { mutableStateOf(false) }
    // Automatic selection may scroll the thumbnail row, but never moves the user's focus.
    LaunchedEffect(currentIndex) {
        if (!rowHasFocus && items.isNotEmpty() && rowState.needsFocusScroll(currentIndex)) rowState.scrollToItem(currentIndex)
    }
    val thumbnailNavigation = remember { arrayOfNulls<kotlinx.coroutines.Job>(1) }
    fun navigateThumbnail(index: Int) {
        pauseAutomatic()
        val target = homeHeroSelectedIndex(index, items.size)
        thumbnailNavigation[0]?.cancel()
        thumbnailNavigation[0] = scope.launch {
            requestHomeFocus(listOf(thumbnailFocus[target], navFocus),
                prepare = { if (it === thumbnailFocus[target] && rowState.needsFocusScroll(target)) rowState.scrollToItem(target) },
                request = { homeFocus.request(it) }, nextFrame = { withFrameNanos { } },
                failed = { _, attempt, reason -> PageLog.add("homeFocus thumbnail=$target attempt=$attempt reason=$reason") },
            )?.let { if (it === thumbnailFocus[target]) selectThumbnail(target) }
        }
    }

    Box(
        Modifier.fillMaxWidth().height(heroHeight).hazeSource(hazeState).clipToBounds()
            .onGloballyPositioned { coordinates ->
                val bounds = coordinates.boundsInWindow()
                viewportVisible = heroViewportVisible(coordinates.size.width.toFloat(), coordinates.size.height.toFloat(), bounds.width, bounds.height)
            }
            .drawWithContent {
                drawContent()
                exposureTracker.onDraw(accountScope, displayLayer, active, lifecycleState.isAtLeast(Lifecycle.State.STARTED),
                    viewportVisible, displayLayer?.imageUrl in loadedHeroImages, onItemVisible)
            }
            .focusRequester(artworkFocus)
            .onFocusChanged {
                if (!it.hasFocus) thumbnailNavigation[0]?.cancel()
                homeFocus.observe(artworkFocus, it.hasFocus)
                onHeroFocusChanged(it.hasFocus)
            }
            .focusGroup(),
    ) {
        Box(Modifier.fillMaxSize().background(MediaPlaceholderColor))
        androidx.compose.animation.Crossfade(
            targetState = frame, animationSpec = tween(fadeMs), label = "home-hero-backdrop",
        ) { loaded ->
            loaded?.let { HeroBackdropImage(it.drawable) }
        }
        // Keep the v1.24.20 bottom fade and its haze source; the directional tint stays translucent.
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to Ink.copy(alpha = 0.64f), 0.52f to Ink.copy(alpha = 0.20f), 1f to Color.Transparent,
        )))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0.45f to Ink.copy(alpha = 0f),
            1.00f to Ink.copy(alpha = 0.92f),
        )))
        if (item == null) {
            Box(Modifier.fillMaxSize().focusProperties { up = navFocus; down = downFocus }
                .onPreviewKeyEvent { it.type == KeyEventType.KeyDown && it.key == Key.DirectionDown && onNavigateDown() }
                .focusable()) {
                Text("暂无推荐影片", Modifier.align(Alignment.Center), color = TextSub, fontSize = LuminaType.BodySmall.fontSize)
            }
        } else Column(
            Modifier.align(Alignment.BottomStart).padding(start = horizontalInset, bottom = bottomInset),
        ) {
            androidx.compose.animation.Crossfade(
                targetState = item, animationSpec = tween(fadeMs), label = "home-hero-description",
                modifier = Modifier.width(titleWidth),
            ) { media -> HeroDescription(media, client) }
            Spacer(Modifier.height(LuminaSpacing.Content))
            val focusPadding = LuminaSpacing.Xs
            LazyRow(
                state = rowState,
                modifier = Modifier.width(minOf(rowLayout.rowWidth + focusPadding * 2, heroWidth - horizontalInset * 2 + focusPadding * 2))
                    .offset(x = -focusPadding)
                    .focusProperties { enter = { thumbnailFocus[homeHeroSelectedIndex(currentIndex, items.size)] } }
                    .onFocusChanged { rowHasFocus = it.hasFocus }
                    .focusGroup(),
                contentPadding = PaddingValues(focusPadding),
                horizontalArrangement = Arrangement.spacedBy(HomeHeroSpec.GAP.dp),
            ) {
                itemsIndexed(enrichedItems, key = { _, media -> media.id }) { index, media ->
                    HeroThumbnail(
                        media = media, client = client,
                        rowLayout = rowLayout,
                        requester = thumbnailFocus[index], navFocus = navFocus, downFocus = downFocus,
                        homeFocus = homeFocus,
                        onFocused = { onThumbnailFocused(index) },
                        onNavigate = { step -> navigateThumbnail(index + step) },
                        onDown = { thumbnailNavigation[0]?.cancel(); pauseAutomatic(); onNavigateDown() },
                        onClick = { selectThumbnail(index); onOpenDetail(media.seriesId ?: media.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroThumbnail(
    media: MediaItem, client: EmbyClient?, requester: FocusRequester,
    rowLayout: HomeRowLayout,
    homeFocus: HomeFocusRegistry,
    navFocus: FocusRequester, downFocus: FocusRequester,
    onFocused: () -> Unit, onNavigate: (Int) -> Unit, onDown: () -> Boolean, onClick: () -> Unit,
) {
    var isFocused by remember(media.id) { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val scale = remember { Animatable(1f) }
    val cardAlpha by animateFloatAsState(
        targetValue = if (isFocused) 1f else 0.75f,
        animationSpec = enterSpring(),
        label = "heroThumbFocusAlpha",
    )
    val focusBorderBrush = remember { Brush.verticalGradient(TopLightBorderSpec.colors) }
    LaunchedEffect(isFocused) {
        scale.animateTo(
            targetValue = if (isFocused) HomeHeroSpec.SELECTED_SCALE else 1f,
            animationSpec = if (isFocused) enterSpring() else exitTween(),
        )
    }
    Box(
        Modifier.size(rowLayout.cardWidth, rowLayout.cardHeight)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                alpha = cardAlpha
            }
            .focusRequester(requester).observeHomeFocus(requester, homeFocus)
            .focusProperties { up = navFocus; down = downFocus }
            .onFocusChanged { isFocused = it.isFocused; if (it.isFocused) onFocused() }
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) false else when (event.key) {
                    Key.DirectionDown -> onDown()
                    Key.DirectionLeft -> { onNavigate(-1); true }
                    Key.DirectionRight -> { onNavigate(1); true }
                    else -> false
                }
            }
            .clip(RoundedCornerShape(HomeHeroSpec.CORNER.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        HeroThumb(media, client, rowLayout)
        if (isFocused) Box(Modifier.fillMaxSize().topLightBorder(focusBorderBrush, HomeHeroSpec.CORNER.dp))
    }
}

@Composable
private fun HeroDescription(item: MediaItem, client: EmbyClient?) {
    val logoWidth = LuminaSize.HeroLogoWidth
    val logoHeight = LuminaSize.HeroLogoHeight
    val logoSize = rememberMediaImageSize(logoWidth, logoHeight)
    val titleLogo = client?.logoUrl(item, maxWidth = logoSize.width, maxHeight = logoSize.height)
    var logoReady by remember(item.id, titleLogo) { mutableStateOf(false) }
    var logoFailed by remember(item.id, titleLogo) { mutableStateOf(false) }
    Column {
        Box(Modifier.fillMaxWidth().height(logoHeight), contentAlignment = Alignment.BottomStart) {
            if (!logoReady || logoFailed) Text(
                item.seriesName ?: item.name,
                color = TextMain, style = TextStyle(fontSize = LuminaType.HeroTitle.fontSize, lineHeight = LuminaType.HeroTitle.lineHeight, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (titleLogo != null && !logoFailed) AsyncImage(
                model = titleLogo, placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                contentDescription = item.seriesName ?: item.name,
                contentScale = ContentScale.Fit, alignment = Alignment.BottomStart,
                onSuccess = { logoReady = true }, onError = { logoFailed = true },
                modifier = Modifier.heightIn(max = logoHeight).widthIn(max = logoWidth)
                    .graphicsLayer { alpha = if (logoReady && !logoFailed) 1f else 0f },
            )
        }
        Spacer(Modifier.height(LuminaSpacing.Inline))
        val metadata = listOfNotNull(
            item.year?.toString(),
            item.genres.take(2).joinToString(" / ").takeIf(String::isNotBlank),
            (item.communityRating ?: item.rating)?.let { "★ %.1f".format(it) },
        ).joinToString("   ")
        Text(metadata, color = TextSub, style = TextStyle(fontSize = LuminaType.BodyLarge.fontSize, lineHeight = LuminaType.BodyLarge.lineHeight),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.height(LuminaSize.HeroMetadataHeight))
        Spacer(Modifier.height(LuminaSpacing.Sm))
        Text(item.overview.orEmpty(), color = LuminaColors.TextOverview, fontSize = LuminaType.Overview.fontSize, lineHeight = LuminaType.Overview.lineHeight,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().height(LuminaSize.HeroOverviewHeight))
    }
}

@Composable
private fun HeroThumb(item: MediaItem, client: EmbyClient?, rowLayout: HomeRowLayout) {
    val context = LocalContext.current
    val imageSize = rememberMediaImageSize(rowLayout.cardWidth, rowLayout.cardHeight, requestHeight = ImageSizes.THUMB_HEIGHT)
    var drawable by remember(item.id, client) { mutableStateOf<android.graphics.drawable.Drawable?>(null) }
    val candidates = client?.let { homeHeroImageCandidates(it, item, maxWidth = imageSize.width, maxHeight = ImageSizes.THUMB_HEIGHT) }.orEmpty()
    LaunchedEffect(client, item.id, candidates, imageSize) {
        val loaded = loadHomeHeroImage(candidates) { candidate ->
            (context.imageLoader.execute(ImageRequest.Builder(context).data(candidate.url).size(imageSize.width, imageSize.height)
                .crossfade(false).build()) as? coil.request.SuccessResult)?.drawable
        }
        if (loaded != null) drawable = loaded.second
    }
    Box(Modifier.fillMaxSize().background(MediaPlaceholderColor)) {
        AsyncImage(drawable, placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
            contentDescription = item.seriesName ?: item.name,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun HeroBackdropImage(drawable: android.graphics.drawable.Drawable) {
    AsyncImage(drawable, placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
        contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
}

// The safe inset already contributes to clearance. Adding it twice would shrink fixed grid cells.
internal fun posterContentPadding(
    cardWidth: Dp, scale: Float, horizontalInset: Dp = 0.dp,
    top: Dp = 0.dp, bottom: Dp = 0.dp, aspectRatio: Float = 1.5f, titleOverlay: Boolean = false,
): PaddingValues {
    // PosterCard scales the whole column, including its 36dp title when outside the cover.
    val height = cardWidth * aspectRatio + if (titleOverlay) 0.dp else 36.dp
    val side = maxOf(horizontalInset, PosterFocusSpec.gutter(cardWidth, scale))
    return PaddingValues(
        start = side, end = side,
        top = maxOf(top, PosterFocusSpec.gutter(height, scale, lifted = true)),
        bottom = maxOf(bottom, PosterFocusSpec.gutter(height, scale)),
    )
}

@Composable
private fun RowSection(
    title: String,
    items: List<MediaItem>,
    baseWidth: Dp = LuminaSize.PosterRowWidth,
    aspectRatio: Float = 1.5f,
    topPadding: Dp = Space.section,
    titleOverlay: Boolean = false,
    sectionKey: String = title,
    registry: HomeFocusRegistry,
    rows: List<HomeFocusRow>,
    selectedHero: () -> HomeFocusTarget,
    selectedThumbnail: () -> FocusRequester,
    onItemFocused: ((String) -> Unit)? = null,
    onRowFocusChanged: ((Boolean) -> Unit)? = null,
    onItemMenu: ((MediaItem) -> Unit)? = null,
    onClick: (MediaItem) -> Unit,
) {
    val client = AppRuntime.client
    val listState = registry.rowState(sectionKey)
    var rowHasFocus by remember(sectionKey) { mutableStateOf(false) }
    var rowFocusedIndex by remember(sectionKey, items) { mutableIntStateOf(-1) }
    BoxWithConstraints(Modifier.fillMaxWidth().onFocusChanged { rowHasFocus = it.hasFocus }) {
    val width = HomeHeroSpec.forWidth(maxWidth - TvSafeArea.Horizontal * 2).rowCardWidth(baseWidth)
    val requestHeight = if (aspectRatio < 1f) ImageSizes.THUMB_HEIGHT else ImageSizes.POSTER_HEIGHT
    Column(Modifier.padding(top = topPadding).homeRowFocusLift(onRowFocusChanged)) {
        Text(
            title,
            Modifier.padding(start = TvSafeArea.horizontal(LuminaSpacing.PageInset), bottom = LuminaSpacing.Compact),
            color = TextMain,
            fontSize = LuminaType.SectionTitle.fontSize,
            lineHeight = LuminaType.SectionTitle.lineHeight,
            fontWeight = if (titleOverlay) FontWeight.Medium else FontWeight.SemiBold,
        )
        LazyRow(
            state = listState,
            modifier = Modifier.homeRowLiftSpace().focusGroup(),
            contentPadding = posterContentPadding(
                width, FocusScale.POSTER_MEDIUM, TvSafeArea.horizontal(LuminaSpacing.PageInset),
                top = HomeRowLiftSpec.Lift, bottom = HomeRowLiftSpec.Lift,
                aspectRatio = aspectRatio, titleOverlay = titleOverlay,
            ),
            horizontalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            itemsIndexed(items, key = { _, it -> it.id }) { index, media ->
                PosterCard(
                    item = media, imageUrl = client?.imageUrl(media, maxHeight = requestHeight, maxWidth = ImageSizes.widthForHeight(requestHeight, 1f / aspectRatio)), width = width,
                    aspectRatio = aspectRatio, titleOverlay = titleOverlay, titleAlwaysVisible = true,
                    focusScale = FocusScale.POSTER_MEDIUM,
                    neighborFocusStrength = if (rowHasFocus && rowFocusedIndex >= 0) {
                        when (kotlin.math.abs(index - rowFocusedIndex)) {
                            1 -> 1f
                            2 -> 0.5f
                            else -> 0f
                        }
                    } else 0f,
                    modifier = Modifier.homeRowNavigation(registry, rows, sectionKey, index, selectedHero, selectedThumbnail),
                    focusRequester = registry.requester(HomeFocusTarget(sectionKey, media.id)),
                    onFocused = { rowFocusedIndex = index; onItemFocused?.invoke(media.id) },
                    onMenuKey = onItemMenu?.let { callback -> { callback(media) } },
                    onClick = { onClick(media) },
                )
            }
        }
    }
}
}

private fun Modifier.homeRowNavigation(
    registry: HomeFocusRegistry, rows: List<HomeFocusRow>, section: String, column: Int,
    selectedHero: () -> HomeFocusTarget, selectedThumbnail: (() -> FocusRequester)? = null,
): Modifier = onFocusChanged { state ->
    rows.firstOrNull { it.section == section }?.at(column)?.let {
        registry.observe(registry.requester(it), state.isFocused)
    }
}.focusProperties {
    up = if (section == "resume" && selectedThumbnail != null) selectedThumbnail()
        else registry.requester(homeUpTargets(rows, section, column, selectedHero()).first())
    down = registry.requester(homeDownTargets(rows, section, column).first())
}.onPreviewKeyEvent { event ->
    if (event.type != KeyEventType.KeyDown) false
    else {
        val row = rows.firstOrNull { it.section == section }
        val targets = when (event.key) {
            Key.DirectionUp -> homeUpTargets(rows, section, column, selectedHero())
            Key.DirectionDown -> homeDownTargets(rows, section, column)
            Key.DirectionLeft -> listOfNotNull(row?.at((column - 1).coerceAtLeast(0))) + HomeNavTarget
            Key.DirectionRight -> listOfNotNull(row?.at(column + 1)) + HomeNavTarget
            else -> null
        }
        if (targets == null) false else { registry.navigate(targets); true }
    }
}

@Composable
private fun HomeRowSkeleton(title: String) {
    Column(Modifier.padding(top = Space.section)) {
        Text(
            title,
            Modifier.padding(start = TvSafeArea.horizontal(LuminaSpacing.PageInset), bottom = LuminaSpacing.Compact),
            color = TextMain.copy(alpha = 0.38f),
            fontSize = LuminaType.SectionTitle.fontSize,
            lineHeight = LuminaType.SectionTitle.lineHeight,
            fontWeight = FontWeight.Medium,
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = TvSafeArea.horizontal(LuminaSpacing.PageInset)),
            horizontalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            repeat(5) {
                Box(
                    Modifier.width(LuminaSize.PosterRowWidth).aspectRatio(1f / 1.5f)
                        .clip(ShapeScale.card)
                        .background(LuminaColors.SurfaceSkeleton)
                )
            }
        }
    }
}
