package com.lumina.tv.ui.screens

import com.lumina.tv.data.ImageSizes

import com.lumina.tv.ui.components.TvFocusBoundary

import com.lumina.tv.ui.theme.TvSafeArea

import com.lumina.tv.ui.theme.TvTypeFloor

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.tv.ui.components.rememberSizedMediaImage
import com.lumina.tv.ui.components.mediaImagePlaceholder
import coil.compose.AsyncImage
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.FavoritesAnchor
import com.lumina.tv.data.FavoritesPager
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.wideImageCandidates
import com.lumina.tv.ui.components.PosterCard
import com.lumina.tv.ui.components.FocusScale
import com.lumina.tv.ui.theme.Ink
import com.lumina.tv.ui.theme.TextSub
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun FavoritesScreen(
    client: EmbyClient,
    pager: FavoritesPager,
    gridState: LazyGridState,
    preview: List<MediaItem>,
    revision: Long,
    firstItemFocus: FocusRequester,
    onOpenDetail: (String) -> Unit,
    focusRegistry: HomeFocusRegistry? = null,
) {
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var restoring by remember { mutableStateOf(true) }
    var focusedId by remember { mutableStateOf(pager.anchor.focusedId) }
    var backdropUrl by remember(client) { mutableStateOf<String?>(null) }
    var restoreFocusId by remember { mutableStateOf<String?>(null) }
    val state = pager.state
    val focusedBackdropUrl = remember(focusedId, state.items, client) {
        val item = if (focusedId == null) state.items.firstOrNull()
            else state.items.firstOrNull { it.id == focusedId }
        item?.let {
            client.wideImageCandidates(it, maxWidth = 960, quality = 70)
                .firstOrNull { candidate -> candidate.source != "poster" }?.url
        }
    }
    LaunchedEffect(focusedBackdropUrl, client) {
        delay(160)
        backdropUrl = focusedBackdropUrl
    }

    fun savePosition() {
        if (restoring || pager.state.items.isEmpty()) return
        val items = pager.state.items
        val index = gridState.firstVisibleItemIndex.coerceAtMost(items.lastIndex)
        pager.saveAnchor(FavoritesAnchor(items.getOrNull(index)?.id, index,
            gridState.firstVisibleItemScrollOffset, focusedId,
            items.indexOfFirst { it.id == focusedId }.coerceAtLeast(0), items.size))
    }

    DisposableEffect(pager) {
        onDispose {
            savePosition()
            pager.cancel()
        }
    }
    LaunchedEffect(pager, revision, refresh) {
        savePosition()
        val target = pager.anchor
        restoring = true
        restoreFocusId = null
        try {
            pager.refresh(preview)
            if (!pager.state.refreshRequired && pager.state.items.isNotEmpty()) {
                withFrameNanos { }
                gridState.scrollToItem(target.indexIn(pager.state.items), target.offset)
                withFrameNanos { }
                focusedId = target.focusIn(pager.state.items)
                restoreFocusId = focusedId
            }
        } finally {
            restoring = false
        }
    }
    LaunchedEffect(pager, gridState) {
        snapshotFlow { listOf(gridState.firstVisibleItemIndex, gridState.firstVisibleItemScrollOffset,
            pager.state.items.size, focusedId, restoring) }.collect { savePosition() }
    }
    LaunchedEffect(pager, gridState) {
        snapshotFlow {
            val s = pager.state
            val ready = !restoring && s.canAutoAppend &&
                (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= s.items.lastIndex - 8
            ready to s.nextOffset
        }.collect { (ready, _) -> if (ready) pager.append(automatic = true) }
    }

    TvFocusBoundary(entry = firstItemFocus, modifier = Modifier.fillMaxSize()) {
        FavoritesBackdrop(url = backdropUrl, modifier = Modifier.matchParentSize())
        Column(Modifier.fillMaxSize().padding(top = TvSafeArea.vertical(70.dp))) {
            Row(Modifier.fillMaxWidth().padding(horizontal = TvSafeArea.horizontal(40.dp)), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(if (state.refreshRequired) "已显示 ${state.items.size} 部 · ${if (state.refreshing) "正在核对收藏" else "待刷新"}"
                        else "已加载 ${state.items.size} / 共 ${state.total?.toString() ?: "未知"} 部",
                        color = TextSub, fontSize = 12.sp)
                    Text(state.error ?: when {
                        state.refreshing -> "正在刷新收藏…"
                        state.appending -> "正在加载更多…"
                        state.items.isEmpty() -> "这里还没有收藏"
                        else -> ""
                    }, color = TextSub, fontSize = TvTypeFloor.Secondary)
                }
                TextButton(enabled = !state.refreshing && !state.appending, onClick = {
                    if (state.error != null && !state.refreshRequired) scope.launch { pager.append() }
                    else refresh++
                }) { Text(if (state.error != null) "重试" else "刷新") }
            }
            BoxWithConstraints {
                val gridColumns = when {
                    maxWidth < 1400.dp -> 6
                    maxWidth < 2400.dp -> 9
                    else -> 11
                }
                val horizontalInset = TvSafeArea.horizontal(40.dp)
                val cardWidth = mediaGridCardWidth(maxWidth, gridColumns, horizontalInset, 20.dp)
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(gridColumns),
                    contentPadding = posterContentPadding(
                        cardWidth, FocusScale.POSTER_LARGE, horizontalInset, top = 12.dp, bottom = 160.dp,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalArrangement = Arrangement.spacedBy(32.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    itemsIndexed(state.items, key = { _, item -> item.id }) { index, item ->
                        val requestFocus = !restoring && restoreFocusId == item.id
                        PosterCard(
                            item = item,
                            imageUrl = client.imageUrl(item, maxHeight = ImageSizes.POSTER_HEIGHT, maxWidth = ImageSizes.widthForHeight(ImageSizes.POSTER_HEIGHT, 2f / 3f)),
                            width = cardWidth,
                            requestInitialFocus = requestFocus,
                            modifier = if (index == 0 && focusRegistry != null) Modifier.observeHomeFocus(firstItemFocus, focusRegistry) else Modifier,
                            focusRequester = if (index == 0) firstItemFocus else null,
                            onFocused = {
                                focusedId = item.id; restoreFocusId = null; savePosition()
                                scope.launch { if (gridState.needsFocusScroll(index)) gridState.scrollToItem(index) }
                            },
                            onClick = { savePosition(); onOpenDetail(item.id) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoritesBackdrop(url: String?, modifier: Modifier) {
    BoxWithConstraints(modifier.fillMaxSize().background(Ink)) {
        if (!url.isNullOrBlank()) {
            AsyncImage(
                model = rememberSizedMediaImage(url, maxWidth, maxHeight, requestHeight = ImageSizes.BACKDROP_HEIGHT),
                placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(Modifier.fillMaxSize().background(Ink.copy(alpha = 0.55f)))
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0.55f to Ink.copy(alpha = 0f),
                        1.00f to Ink.copy(alpha = 0.92f),
                    )
                )
            )
        }
    }
}
