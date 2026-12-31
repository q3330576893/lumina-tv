package com.lumina.tv.ui.screens

import com.lumina.tv.R
import androidx.compose.ui.res.stringResource
import com.lumina.tv.data.ImageSizes
import com.lumina.tv.data.AccountContentState
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.identityScope

import androidx.compose.ui.text.style.TextOverflow

import com.lumina.tv.ui.components.TvFocusBoundary

import com.lumina.tv.ui.components.requestTvFocus

import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.TvSafeArea

import com.lumina.tv.ui.theme.TvTypeFloor

import com.lumina.tv.data.catchingRequest

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalConfiguration
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.components.EmptyView
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.FocusScale
import com.lumina.tv.ui.components.LoadingView
import com.lumina.tv.ui.components.PosterCard
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.GlassLine
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

internal const val SEARCH_REQUEST_TIMEOUT_SECONDS = 8

internal data class LatestItemsState(
    val items: List<MediaItem> = emptyList(),
    val loading: Boolean = true,
    val error: Int? = null,
)

internal class LatestItemsLoader {
    private var requestSequence = 0L
    var state by mutableStateOf(LatestItemsState())
        private set

    suspend fun load(request: suspend () -> List<MediaItem>) {
        val sequence = ++requestSequence
        state = state.copy(loading = true, error = null)
        val result = catchingRequest { request() }
        currentCoroutineContext().ensureActive()
        // A late success or failure cannot replace a newer retry's state.
        if (sequence != requestSequence) return
        state = result.fold(
            onSuccess = { LatestItemsState(items = it, loading = false) },
            onFailure = { state.copy(loading = false, error = R.string.search_latest_failed) },
        )
    }

    fun cancel() { requestSequence++ }
}

@Composable
fun SearchScreen(
    initialKeyword: String = "",
    onOpenDetail: (String) -> Unit,
    onBack: () -> Unit,
) {
    val client = AppRuntime.client
    val prefs = AppRuntime.prefs
    val scope = remember(client?.baseUrl, client?.userId) { client?.let { identityScope(it.baseUrl, it.userId) } }
    key(scope) {
        val account = remember(prefs, scope) { scope?.let { prefs?.searchAccount(it) } }
        AccountSearchScreen(client, account, initialKeyword, onOpenDetail, onBack)
    }
}

@Composable
private fun AccountSearchScreen(
    client: EmbyClient?,
    account: AccountContentState?,
    initialKeyword: String,
    onOpenDetail: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    fun searchFailureMessage(error: Throwable) = com.lumina.tv.ui.screens.searchFailureMessage(error, context::getString)
    val keyboard = LocalSoftwareKeyboardController.current
    val density = LocalDensity.current
    val inputFocus = remember { FocusRequester() }
    var keyword by rememberSaveable { mutableStateOf(initialKeyword) }
    var results by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val latestLoader = remember(client) { LatestItemsLoader() }
    val latestState = latestLoader.state
    val latest = remember(latestState.items) { latestState.items.withUniqueDisplayIds(MediaItem::id) }
    var latestRetry by remember(client) { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var loadingMore by remember { mutableStateOf(false) }
    var hasMore by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var appendError by remember { mutableStateOf<String?>(null) }
    var pageStart by remember { mutableIntStateOf(0) }
    var autoLoadedEmptyPages by remember { mutableIntStateOf(0) }
    var emptyPageContinuation by remember { mutableIntStateOf(0) }
    var searchNow by remember { mutableIntStateOf(0) }
    var handledSearchNow by remember { mutableIntStateOf(0) }
    var recording by remember(account) { mutableStateOf(account?.recordSearches == true) }
    var history by remember(account) { mutableStateOf(account?.searchHistory().orEmpty()) }
    val historyRequesters = remember { mutableMapOf<String, FocusRequester>() }
    history.forEach { historyRequesters.getOrPut(it) { FocusRequester() } }
    var pendingHistoryFocus by remember { mutableStateOf<String?>(null) }
    var focusedHistoryEntry by remember { mutableStateOf<String?>(null) }
    var inputHasFocus by remember { mutableStateOf(false) }
    var focusedItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var resultRestoreId by remember { mutableStateOf(focusedItemId) }
    var resultFocusPending by remember { mutableStateOf(true) }
    var focusedLatestId by remember { mutableStateOf<String?>(null) }
    var typeFilter by rememberSaveable { mutableIntStateOf(0) }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var unwatchedOnly by rememberSaveable { mutableStateOf(false) }
    val gridState = rememberLazyGridState()
    val latestGridState = rememberLazyGridState()
    val imeVisible = WindowInsets.ime.getBottom(density) > 0
    val searchGeneration = remember { SearchRequestGeneration() }
    val language = LocalConfiguration.current.locales.toLanguageTags()
    val pinyinIndex = remember(language) { SearchPinyinIndex() }
    var visibleResults by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val searchTicket = searchGeneration.update(listOf(client, keyword, typeFilter, favoritesOnly, unwatchedOnly, searchNow, language))

    suspend fun publishSearchPage(page: List<MediaItem>, query: String, append: Boolean) {
        searchGeneration.ensureCurrent(searchTicket)
        val input = if (append) results + page else page
        val (unique, ranked) = withContext(Dispatchers.Default) {
            val unique = input.withUniqueDisplayIds(MediaItem::id)
            val folded = unique.groupBy { if (it.type.equals("Episode", true)) it.seriesId ?: it.id else it.id }
                .values.map { group -> group.firstOrNull { it.type.equals("Series", true) } ?: group.first() }
            val work = currentCoroutineContext()
            unique to rankSearchItems(folded, query) { name, needle ->
                work.ensureActive()
                pinyinIndex.rank(name, needle)
            }
        }
        searchGeneration.ensureCurrent(searchTicket)
        results = unique
        visibleResults = ranked
    }

    fun invalidateSearchFocus() {
        searchGeneration.invalidate()
        focusedItemId = null
        resultRestoreId = null
        resultFocusPending = true
        focusedLatestId = null
    }

    fun submitSearch(query: String = keyword) {
        invalidateSearchFocus()
        keyword = query
        searchNow++
    }

    LaunchedEffect(pendingHistoryFocus, history, keyword) {
        val entry = pendingHistoryFocus ?: return@LaunchedEffect
        if (keyword.isBlank()) {
            val index = history.indexOf(entry)
            latestGridState.scrollToItem(if (index >= 0) index + 1 else 0)
            val requester = if (index >= 0) historyRequesters.getValue(entry) else inputFocus
            var restored = false
            for (attempt in 0 until 3) {
                withFrameNanos { }
                if (!searchGeneration.accepts(searchTicket)) break
                requester.requestTvFocus()
                withFrameNanos { }
                restored = if (index >= 0) focusedHistoryEntry == entry else inputHasFocus
                if (restored) break
            }
            if (!restored && searchGeneration.accepts(searchTicket)) inputFocus.requestTvFocus()
        }
        pendingHistoryFocus = null
    }

    BackHandler {
        if (imeVisible) keyboard?.hide() else onBack()
    }

    LaunchedEffect(Unit) {
        AppRuntime.screenLabel = "搜索"
        inputFocus.requestTvFocus()
    }
    DisposableEffect(latestLoader) {
        onDispose { latestLoader.cancel() }
    }
    LaunchedEffect(latestLoader, latestRetry) {
        latestLoader.load {
            val currentClient = client ?: throw EmbyException(context.getString(R.string.search_client))
            currentClient.getLatestResult(null, 12).getOrThrow()
        }
    }

    LaunchedEffect(client, keyword, typeFilter, favoritesOnly, unwatchedOnly, searchNow, language) {
        if (!searchGeneration.accepts(searchTicket)) return@LaunchedEffect
        val query = keyword.trim()
        if (query.isBlank()) {
            results = emptyList()
            visibleResults = emptyList()
            pageStart = 0
            autoLoadedEmptyPages = 0
            hasMore = false
            loading = false
            loadingMore = false
            searched = false
            searchError = null
            appendError = null
            gridState.requestScrollToItem(0)
            return@LaunchedEffect
        }
        loading = true
        loadingMore = false
        results = emptyList()
        visibleResults = emptyList()
        pageStart = 0
        autoLoadedEmptyPages = 0
        hasMore = false
        searched = true
        searchError = null
        appendError = null
        gridState.requestScrollToItem(0)
        if (searchNow != handledSearchNow) handledSearchNow = searchNow else delay(400)
        searchGeneration.ensureCurrent(searchTicket)
        val currentClient = client ?: run {
            searched = true
            loading = false
            searchError = context.getString(R.string.search_offline)
            return@LaunchedEffect
        }
        val filters = listOfNotNull(
            "IsFavorite".takeIf { favoritesOnly },
            "IsUnplayed".takeIf { unwatchedOnly },
        ).joinToString(",").ifBlank { null }
        val types = when (typeFilter) {
            1 -> "Movie"
            2 -> "Series"
            else -> null
        }
        runSearchPageRequest(isCurrent = { searchGeneration.accepts(searchTicket) }, onFailure = { e ->
            searchError = searchFailureMessage(e)
            hasMore = false
        }, onFinished = { loading = false }) {
            val page = currentClient.getItems(
                types = types, sortBy = "SortName", sortOrder = "Ascending",
                limit = 40, startIndex = 0, searchTerm = query, filters = filters,
                fields = "PrimaryImageAspectRatio,UserData,Genres,ProductionYear",
                requestTimeoutSeconds = SEARCH_REQUEST_TIMEOUT_SECONDS,
            )
            currentCoroutineContext().ensureActive()
            searchGeneration.ensureCurrent(searchTicket)
            publishSearchPage(page, query, append = false)
            pageStart = page.size
            hasMore = page.size == 40 && pageStart < 300
            account?.rememberSearch(query)
            history = account?.searchHistory().orEmpty()
        }
    }

    LaunchedEffect(gridState, results.size, hasMore, loading, keyword, typeFilter, favoritesOnly, unwatchedOnly, searchNow, client, language) {
        snapshotFlow { gridState.layoutInfo.visibleItemsInfo.any { it.key == "search-load-more" } }
            .distinctUntilChanged()
            .collect { loadMoreVisible ->
                if (!searchGeneration.accepts(searchTicket)) return@collect
                if (!shouldAppendSearchPage(
                        reachedVisibleEnd = loadMoreVisible,
                        loadedItemCount = pageStart,
                        hasMore = hasMore,
                        loading = loading,
                        loadingMore = loadingMore,
                        keywordIsBlank = keyword.isBlank(),
                    )
                ) return@collect
                val currentClient = client ?: return@collect
                loadingMore = true
                val filters = listOfNotNull(
                    "IsFavorite".takeIf { favoritesOnly },
                    "IsUnplayed".takeIf { unwatchedOnly },
                ).joinToString(",").ifBlank { null }
                val types = when (typeFilter) { 1 -> "Movie"; 2 -> "Series"; else -> null }
                runSearchPageRequest(isCurrent = { searchGeneration.accepts(searchTicket) }, onFailure = { e ->
                    appendError = searchFailureMessage(e)
                    hasMore = false
                }, onFinished = { loadingMore = false }) {
                    val page = currentClient.getItems(
                        types = types, sortBy = "SortName", sortOrder = "Ascending",
                        limit = 40, startIndex = pageStart, searchTerm = keyword.trim(), filters = filters,
                        fields = "PrimaryImageAspectRatio,UserData,Genres,ProductionYear",
                        requestTimeoutSeconds = SEARCH_REQUEST_TIMEOUT_SECONDS,
                    )
                    currentCoroutineContext().ensureActive()
                    searchGeneration.ensureCurrent(searchTicket)
                    publishSearchPage(page, keyword.trim(), append = true)
                    appendError = null
                    pageStart += page.size
                    hasMore = page.size == 40 && pageStart < 300
                }
            }
    }

    val errorPresentation = searchErrorPresentation(visibleResults.size, searchError, appendError)
    EmptySearchPageEffect(
        searchKey = listOf(keyword, typeFilter, favoritesOnly, unwatchedOnly, searchNow, language) + listOfNotNull(client),
        loadedItemCount = pageStart,
        visibleCount = visibleResults.size,
        hasMore = { hasMore },
        loading = { loading || loadingMore },
        automaticallyLoadedPages = { autoLoadedEmptyPages },
        continuationRequest = { emptyPageContinuation },
    ) {
        if (!searchGeneration.accepts(searchTicket)) return@EmptySearchPageEffect
        val currentClient = client ?: return@EmptySearchPageEffect
        val filters = listOfNotNull(
            "IsFavorite".takeIf { favoritesOnly },
            "IsUnplayed".takeIf { unwatchedOnly },
        ).joinToString(",").ifBlank { null }
        val types = when (typeFilter) { 1 -> "Movie"; 2 -> "Series"; else -> null }
        autoLoadedEmptyPages++
        loadingMore = true
        runSearchPageRequest(isCurrent = { searchGeneration.accepts(searchTicket) }, onFailure = { e ->
            appendError = searchFailureMessage(e)
            hasMore = false
        }, onFinished = { loadingMore = false }) {
            val page = currentClient.getItems(
                types = types, sortBy = "SortName", sortOrder = "Ascending",
                limit = 40, startIndex = pageStart, searchTerm = keyword.trim(), filters = filters,
                fields = "PrimaryImageAspectRatio,UserData,Genres,ProductionYear",
                requestTimeoutSeconds = SEARCH_REQUEST_TIMEOUT_SECONDS,
            )
            currentCoroutineContext().ensureActive()
            searchGeneration.ensureCurrent(searchTicket)
            publishSearchPage(page, keyword.trim(), append = true)
            appendError = null
            pageStart += page.size
            hasMore = page.size == 40 && pageStart < 300
        }
    }

    fun retryAppend() {
        appendError = null
        autoLoadedEmptyPages = 0
        emptyPageContinuation++
        hasMore = true
    }

    val filterDescription = buildList {
        add(when (typeFilter) { 1 -> context.getString(R.string.search_movies); 2 -> context.getString(R.string.search_series); else -> context.getString(R.string.search_all_types) })
        if (favoritesOnly) add(context.getString(R.string.search_favorites))
        if (unwatchedOnly) add(context.getString(R.string.search_unwatched))
    }.joinToString(" · ")

    val gridPadding = posterContentPadding(LuminaSize.SearchCardWidth, FocusScale.POSTER_LARGE, titleOverlay = true)
    TvFocusBoundary(entry = inputFocus, modifier = Modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = TvSafeArea.vertical(28.dp)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = keyword,
                onValueChange = { if (keyword != it) { invalidateSearchFocus(); keyword = it } },
                placeholder = { Text(context.getString(R.string.search_hint), color = TextSub.copy(alpha = 0.7f), fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                trailingIcon = {
                    if (keyword.isNotEmpty()) FocusSurface(Modifier.width(42.dp).height(42.dp), corner = 21.dp,
                        onClick = { invalidateSearchFocus(); keyword = "" }) { focused ->
                        Box(Modifier.fillMaxSize().background(if (focused) Color(0x33FFFFFF) else Color.Transparent), contentAlignment = Alignment.Center) {
                            Text(context.getString(R.string.search_clear), color = TextSub, fontSize = TvTypeFloor.Body)
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = TextMain, unfocusedTextColor = TextMain,
                    focusedBorderColor = Accent.copy(alpha = 0.62f), unfocusedBorderColor = GlassLine, cursorColor = Accent,
                ),
                modifier = Modifier.weight(1f).widthIn(min = 0.dp).focusRequester(inputFocus)
                    .onFocusChanged { inputHasFocus = it.isFocused; if (it.isFocused) focusedHistoryEntry = null }
                    .onPreviewKeyEvent { event ->
                        if (keyword.isBlank() && history.isNotEmpty() && event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                            pendingHistoryFocus = history.first()
                            true
                        } else false
                    },
            )
            Spacer(Modifier.width(12.dp))
            FocusSurface(Modifier.height(52.dp).width(96.dp), corner = 16.dp,
                onClick = { submitSearch() }) { focused ->
                Box(Modifier.fillMaxSize().background(if (focused) Color(0x33FFFFFF) else Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
                    Text(context.getString(R.string.search), color = TextMain, fontSize = TvTypeFloor.Body)
                }
            }
            Spacer(Modifier.width(10.dp))
            FocusSurface(Modifier.height(52.dp).width(96.dp), corner = 16.dp, onClick = onBack) { focused ->
                Box(Modifier.fillMaxSize().background(if (focused) Color(0x33FFFFFF) else Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
                    Text(context.getString(R.string.back), color = TextMain, fontSize = TvTypeFloor.Body)
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(context.getString(R.string.search_all), context.getString(R.string.search_movies), context.getString(R.string.search_series)).forEachIndexed { index, label ->
                FilterChip(label, typeFilter == index) {
                    if (typeFilter != index) { invalidateSearchFocus(); typeFilter = index }
                }
            }
            FilterChip(context.getString(R.string.search_favorites), favoritesOnly) { invalidateSearchFocus(); favoritesOnly = !favoritesOnly }
            FilterChip(context.getString(R.string.search_unwatched), unwatchedOnly) { invalidateSearchFocus(); unwatchedOnly = !unwatchedOnly }
        }

        Spacer(Modifier.height(10.dp))
        when {
            loading && results.isEmpty() -> LoadingView(text = context.getString(R.string.search_loading))
            keyword.isNotBlank() && searched && errorPresentation.primary != null -> {
                Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    // Safe: the branch checked primary on the immutable presentation value.
                    Text(errorPresentation.primary!!, color = TextSub, fontSize = 14.sp)
                    FocusSurface(Modifier.padding(top = 8.dp).height(42.dp).width(112.dp), corner = 12.dp,
                        onClick = { if (appendError != null) retryAppend() else submitSearch() }) { focused ->
                        Box(Modifier.fillMaxSize().background(if (focused) Color(0x33FFFFFF) else Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
                            Text(context.getString(R.string.retry), color = TextMain, fontSize = TvTypeFloor.Body)
                        }
                    }
                }
            }
            keyword.isNotBlank() && searched -> {
                Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(androidx.compose.ui.res.pluralStringResource(R.plurals.search_results, visibleResults.size, visibleResults.size), color = TextMain, fontSize = 14.sp)
                    Spacer(Modifier.width(12.dp))
                    Text(filterDescription, color = TextSub, fontSize = TvTypeFloor.Secondary)
                }
                if (visibleResults.isEmpty()) {
                    when {
                        loadingMore || hasMore && autoLoadedEmptyPages < SEARCH_EMPTY_AUTO_PAGE_LIMIT -> LoadingView(text = context.getString(R.string.search_more))
                        incompleteEmptySearch(visibleResults.size, hasMore, loading || loadingMore, autoLoadedEmptyPages) ->
                            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(context.getString(R.string.search_incomplete), color = TextSub, fontSize = 14.sp)
                                FocusSurface(Modifier.padding(top = 12.dp).heightIn(min = 44.dp).widthIn(min = 136.dp),
                                    corner = 12.dp, onClick = { retryAppend() }) { focused ->
                                    Box(Modifier.background(if (focused) Color(0x33FFFFFF) else Color(0x1AFFFFFF))
                                        .padding(horizontal = 18.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
                                        Text(context.getString(R.string.search_continue), color = TextMain, fontSize = TvTypeFloor.Body)
                                    }
                                }
                            }
                        else -> EmptyView(context.getString(R.string.search_empty))
                    }
                } else {
                    LazyVerticalGrid(
                        state = gridState,
                        columns = GridCells.Adaptive(LuminaSize.SearchCardWidth),
                        contentPadding = gridPadding,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        itemsIndexed(visibleResults, key = { _, item -> "result:${item.id}" }) { index, item ->
                            val targetId = resultRestoreId?.takeIf { id -> visibleResults.any { it.id == id } }
                                ?: visibleResults.firstOrNull()?.id
                            val requestFocus = resultFocusPending && item.id == targetId
                            PosterCard(item = item, imageUrl = client?.imageUrl(item, maxHeight = ImageSizes.POSTER_HEIGHT, maxWidth = ImageSizes.widthForHeight(ImageSizes.POSTER_HEIGHT, 2f / 3f)), width = LuminaSize.SearchCardWidth,
                                titleOverlay = true,
                                titleAlwaysVisible = true,
                                requestInitialFocus = requestFocus,
                                onFocused = {
                                    searchGeneration.accept(searchTicket) { focusedItemId = item.id }
                                    searchGeneration.accept(searchTicket) { resultFocusPending = false }
                                }) {
                                searchGeneration.accept(searchTicket) { onOpenDetail(item.seriesId ?: item.id) }
                            }
                        }
                        if (hasMore || loadingMore || errorPresentation.append != null) item(key = "search-load-more") {
                            when {
                                loadingMore -> LoadingView(text = stringResource(R.string.search_more))
                                errorPresentation.append != null -> Column(
                                    Modifier.width(LuminaSize.SearchCardWidth),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(errorPresentation.append.orEmpty(), color = TextSub, fontSize = TvTypeFloor.Secondary)
                                    FocusSurface(Modifier.padding(top = 6.dp).height(38.dp).width(112.dp), corner = 12.dp,
                                        onClick = { retryAppend() }) { focused ->
                                        Box(Modifier.fillMaxSize().background(if (focused) Color(0x33FFFFFF) else Color(0x1AFFFFFF)), contentAlignment = Alignment.Center) {
                                            Text(context.getString(R.string.retry), color = TextMain, fontSize = TvTypeFloor.Body)
                                        }
                                    }
                                }
                                else -> Spacer(Modifier.height(1.dp))
                            }
                        }
                    }
                }
            }
            else -> {
                LazyVerticalGrid(
                    state = latestGridState,
                    columns = GridCells.Adaptive(LuminaSize.SearchCardWidth),
                    contentPadding = gridPadding,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    if (account != null) {
                        item(key = "search-history-heading", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(context.getString(R.string.search_recent), color = TextSub, fontSize = 16.sp)
                                FilterChip(if (recording) context.getString(R.string.search_record_on) else context.getString(R.string.search_record_off), recording) {
                                    account.recordSearches = !recording
                                    recording = account.recordSearches
                                }
                                if (history.isNotEmpty()) FilterChip(context.getString(R.string.search_clear_history), false) {
                                    account.clearSearchHistory()
                                    history = emptyList()
                                    pendingHistoryFocus = ""
                                }
                            }
                        }
                        items(history, key = { searchHistoryItemKey(it) }) { entry ->
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                FilterChip(entry.take(12), false,
                                    maxLines = 3,
                                    modifier = Modifier.weight(1f).heightIn(min = 40.dp)
                                        .focusRequester(historyRequesters.getValue(entry))
                                        .semantics { contentDescription = context.getString(R.string.search_entry, entry) },
                                    onFocused = { searchGeneration.accept(searchTicket) { focusedLatestId = null; focusedHistoryEntry = entry } },
                                ) { searchGeneration.accept(searchTicket) { submitSearch(entry) } }
                                FocusSurface(Modifier.width(40.dp).heightIn(min = 40.dp)
                                    .semantics { contentDescription = context.getString(R.string.search_delete, entry) }, corner = 15.dp,
                                    onFocused = { searchGeneration.accept(searchTicket) { focusedLatestId = null; focusedHistoryEntry = null } },
                                    onClick = {
                                        account.removeSearch(entry)
                                        val updated = account.searchHistory()
                                        pendingHistoryFocus = focusNeighborAfterRemoval(history, entry, updated) ?: ""
                                        history = updated
                                    }) { focused ->
                                    Box(Modifier.fillMaxWidth().heightIn(min = 40.dp)
                                        .background(if (focused) Color(0x33FFFFFF) else Color.Transparent), contentAlignment = Alignment.Center) {
                                        Text("×", color = TextSub, fontSize = 16.sp)
                                    }
                                }
                            }
                        }
                    }
                    item(key = "search-latest-heading", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Text(context.getString(R.string.search_latest), color = TextMain, fontSize = 16.sp, modifier = Modifier.padding(bottom = 2.dp))
                    }
                    itemsIndexed(latest, key = { _, it -> "latest:${it.id}" }) { index, item ->
                        PosterCard(item = item, imageUrl = client?.imageUrl(item, maxHeight = ImageSizes.POSTER_HEIGHT, maxWidth = ImageSizes.widthForHeight(ImageSizes.POSTER_HEIGHT, 2f / 3f)), width = LuminaSize.SearchCardWidth,
                            titleOverlay = true,
                            titleAlwaysVisible = true,
                            requestInitialFocus = false,
                            onFocused = { searchGeneration.accept(searchTicket) { focusedLatestId = item.id; focusedHistoryEntry = null } }) {
                            searchGeneration.accept(searchTicket) { onOpenDetail(item.seriesId ?: item.id) }
                        }
                    }
                    if (latest.isEmpty() || latestState.error != null) item(key = "search-latest-empty", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        when {
                            latestState.loading -> Text(context.getString(R.string.search_latest_loading), color = TextSub, fontSize = 13.sp)
                            latestState.error != null -> Column {
                                Text(stringResource(latestState.error), color = TextSub, fontSize = 13.sp)
                                FocusSurface(
                                    Modifier.padding(top = 8.dp).height(42.dp).width(112.dp), corner = 12.dp,
                                    onClick = { latestRetry++ },
                                ) { focused ->
                                    Box(
                                        Modifier.fillMaxSize().background(if (focused) Color(0x33FFFFFF) else Color(0x14FFFFFF)),
                                        contentAlignment = Alignment.Center,
                                    ) { Text(context.getString(R.string.retry), color = TextMain, fontSize = TvTypeFloor.Body) }
                                }
                            }
                            else -> EmptyView(context.getString(R.string.search_latest_empty))
                        }
                    }
                }
            }
        }
    }
    }
}

/** Page progress restarts observation even when every appended page is filtered out. */
@Composable
internal fun EmptySearchPageEffect(
    searchKey: List<Any>,
    loadedItemCount: Int,
    visibleCount: Int,
    hasMore: () -> Boolean,
    loading: () -> Boolean,
    automaticallyLoadedPages: () -> Int,
    continuationRequest: () -> Int = { 0 },
    loadPage: suspend () -> Unit,
) {
    val currentLoadPage by rememberUpdatedState(loadPage)
    val continuation = continuationRequest()
    key(continuation) {
        LaunchedEffect(searchKey, loadedItemCount, visibleCount) {
            var requestedPage = false
            snapshotFlow { Triple(visibleCount, hasMore(), loading()) }
                .distinctUntilChanged()
                .collect { (visibleCount, more, isLoading) ->
                    val autoLoadedEmptyPages = automaticallyLoadedPages()
                    if (continuationRequest() != continuation) return@collect
                    if (requestedPage) return@collect
                    if (!shouldAutoLoadEmptySearchPage(visibleCount, more, isLoading, false, autoLoadedEmptyPages)) return@collect
                    requestedPage = true
                    currentLoadPage()
                }
        }
    }
}

internal suspend inline fun runSearchPageRequest(
    isCurrent: () -> Boolean = { true },
    onFailure: (Exception) -> Unit,
    onFinished: () -> Unit,
    request: () -> Unit,
) {
    try {
        request()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        currentCoroutineContext().ensureActive()
        if (isCurrent()) onFailure(failure)
    } finally {
        if (isCurrent()) onFinished()
    }
}

internal fun searchFailureMessage(error: Throwable, text: (Int) -> String): String {
    val message = error.message.orEmpty().trim()
    return when (error) {
        is SocketTimeoutException -> text(R.string.search_timeout)
        is UnknownHostException -> text(R.string.search_dns)
        is ConnectException -> text(R.string.search_connect)
        is IOException -> if (message.contains("timeout", true) || message.contains("timed out", true)) {
            text(R.string.search_timeout)
        } else {
            text(R.string.search_network).format(message.ifBlank { text(R.string.search_network_tip) })
        }
        is EmbyException -> text(R.string.search_server).format(message)
        else -> text(R.string.search_failed).format(message.ifBlank { error.javaClass.simpleName })
    }
}

@Composable
private fun FilterChip(label: String, active: Boolean, modifier: Modifier = Modifier, maxLines: Int = 1, onFocused: (() -> Unit)? = null, onClick: () -> Unit) {
    FocusSurface(
        modifier.heightIn(min = 32.dp).widthIn(min = 54.dp).padding(horizontal = 0.dp),
        corner = 16.dp, scaleTo = 1f,
        activeBorder = if (active) Accent.copy(alpha = 0.55f) else null,
        onFocused = onFocused, onClick = onClick,
    ) {
        Box(Modifier.padding(horizontal = 12.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
            Text(label, color = if (active) Accent else TextMain, fontSize = TvTypeFloor.Body, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        }
    }
}
