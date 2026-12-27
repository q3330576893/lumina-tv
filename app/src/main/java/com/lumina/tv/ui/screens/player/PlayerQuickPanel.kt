package com.lumina.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.ImageSizes
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.mediaImagePlaceholder
import com.lumina.tv.ui.components.rememberSizedMediaImage
import com.lumina.tv.ui.components.requestTvFocus
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaStroke
import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.screens.*
import com.lumina.tv.ui.theme.glass.GlassRuntime
import com.lumina.tv.ui.theme.glass.liquidGlass
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun BoxScope.PlayerQuickPanel(c: PlayerController) = with(c) {
    if (quickPanel == QuickPanel.NONE || !controlsVisible || optionMenu) return@with
    val item = this.item
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val triggerFocus = if (quickPanel == QuickPanel.SPEED) speedFocus else episodeFocus
        // Fractions refer to the full video viewport, before the overlay insets.
        val panelWidth = if (quickPanel == QuickPanel.SPEED) LuminaSize.SpeedPanelWidth else maxWidth * 0.38f
        val panel = if (quickPanel == QuickPanel.SPEED) {
            Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = LuminaSpacing.PlayerEdge, bottom = LuminaSpacing.PlayerQuickPanelBottom)
                .width(panelWidth).heightIn(max = LuminaSize.QuickPanelMaxHeight)
        } else {
            Modifier.align(Alignment.CenterEnd).playerOverlayPadding(end = LuminaSpacing.PlayerEdge)
                .width(panelWidth).height(maxHeight * 0.90f)
        }
        val corner = if (quickPanel == QuickPanel.SPEED) 16.dp else 24.dp
        Column(
            panel.liquidGlass(level = GlassRuntime.playbackLevel, shape = RoundedCornerShape(corner))
                .padding(if (quickPanel == QuickPanel.SPEED) LuminaSpacing.Content else LuminaSpacing.Lg),
        ) {
            if (quickPanel == QuickPanel.SPEED) {
                val speedItemFocuses = remember { SPEEDS.indices.map { if (it == 0) speedFirstFocus else FocusRequester() } }
                Text(
                    "倍速播放",
                    color = TextSub,
                    fontSize = LuminaType.Label.fontSize,
                    modifier = Modifier.padding(bottom = LuminaSpacing.Compact),
                )
                LazyColumn(
                    Modifier.heightIn(max = LuminaSize.QuickListMaxHeight)
                        .onFocusChanged {
                            if (it.hasFocus) quickContentHasFocus = true
                            else if (quickContentHasFocus) dismissSpeedPanel()
                        }
                        .focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Inline),
                ) {
                    items(SPEEDS.size) { index ->
                        val s = SPEEDS[index]
                        val active = kotlin.math.abs(speedState.userSpeed - s) < 0.01f
                        FocusSurface(
                            modifier = Modifier.fillMaxWidth().height(LuminaSize.CompactButtonHeight)
                                .focusRequester(speedItemFocuses[index])
                                .focusProperties {
                                    up = if (index == 0) triggerFocus else FocusRequester.Default
                                    down = if (index == SPEEDS.lastIndex) triggerFocus else FocusRequester.Default
                                    left = playFocus
                                    right = if (item.seriesId != null) episodeFocus else menuFocus
                                },
                            corner = LuminaRadius.Sm,
                            scaleTo = 1.08f,
                            onClick = {
                                selectUserSpeed(s)
                                closeQuickPanel(speedFocus)
                            },
                        ) { focused ->
                            Box(
                                Modifier.fillMaxSize().background(
                                    if (active) Accent else if (focused) LuminaColors.SurfacePlayerControlFocused else LuminaColors.SurfacePlayerControl,
                                    RoundedCornerShape(LuminaRadius.Sm),
                                ).then(if (focused) Modifier.border(LuminaStroke.Thick, Color.White, RoundedCornerShape(LuminaRadius.Sm)) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (s == 1f) "1.0x" else "${s}x",
                                    color = if (active) LuminaColors.TextOnAccent else TextMain,
                                    fontSize = LuminaType.BodySmall.fontSize,
                                )
                            }
                        }
                    }
                }
            } else {
                EpisodePicker(c, triggerFocus)
            }
        }
    }
}

@Composable
private fun ColumnScope.EpisodePicker(c: PlayerController, triggerFocus: FocusRequester) = with(c) {
    val seasons = c.seasons.takeIf { it.size > 1 }.orEmpty()
    val ordered = orderedEpisodes
    val firstIndex = episodeFocusIndex(preferCurrent = false)
    val first = ordered.getOrNull(firstIndex)
    val last = if (onPlayNext != null) ordered.lastOrNull() else first
    val firstFocus = first?.let { episodeItemFocuses.getOrPut(it.id) { FocusRequester() } }
    val seasonEntry = seasonRowFocus.takeIf { seasons.isNotEmpty() }
    val retry = episodeRetryFocus.takeIf { episodesLoadFailed }
    val panelScope = rememberCoroutineScope()

    // A lazy row outside the viewport has no attached focus target. Bring it
    // back before handing off from the fixed header, season chips or retry.
    fun downTo(target: FocusRequester) = Modifier.focusProperties { down = target }.onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionDown) return@onPreviewKeyEvent false
        when {
            target == triggerFocus -> {
                closeQuickPanel(triggerFocus)
                true
            }
            target == firstFocus && episodeListState.layoutInfo.visibleItemsInfo.none { it.index == firstIndex } -> {
                panelScope.launch {
                    episodeListState.scrollToItem(firstIndex)
                    withFrameNanos { }
                    target.requestTvFocus()
                }
                true
            }
            else -> false
        }
    }

    EpisodePickerHeader(c, downTo(firstFocus ?: retry ?: seasonEntry ?: triggerFocus))
    if (seasons.isNotEmpty()) {
        val seasonState = rememberLazyListState(
            initialFirstVisibleItemIndex = seasons.indexOfFirst { it.id == selectedSeasonId }.coerceAtLeast(0),
        )
        LazyRow(
            Modifier.fillMaxWidth().padding(bottom = LuminaSpacing.Sm).focusRequester(seasonRowFocus),
            state = seasonState,
            horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            rowItemsIndexed(seasons, key = { _, season -> season.id }) { _, season ->
                val seasonFocus = seasonFocuses.getOrPut(season.id) { FocusRequester() }
                val active = season.id == selectedSeasonId
                var seasonFocused by remember(season.id) { mutableStateOf(false) }
                Box(
                    Modifier.height(LuminaSize.CompactButtonHeight)
                        .widthIn(min = LuminaSize.PlayerOptionMinWidth)
                        .clip(RoundedCornerShape(LuminaRadius.Sm))
                        .background(
                            when {
                                active -> Accent
                                seasonFocused -> LuminaColors.SurfaceControlFocusedStrong
                                else -> LuminaColors.SurfaceControlBackgroundSubtle
                            }
                        )
                        .border(
                            if (seasonFocused) LuminaStroke.Thick else LuminaStroke.Thin,
                            if (seasonFocused) Color.White else LuminaColors.BorderControl,
                            RoundedCornerShape(LuminaRadius.Sm),
                        )
                        .focusRequester(seasonFocus)
                        .focusProperties { up = episodeSortFocus }
                        .then(downTo(retry ?: firstFocus ?: triggerFocus))
                        .onFocusChanged {
                            seasonFocused = it.isFocused
                            if (it.isFocused) quickContentHasFocus = true
                        }
                        .clickable {
                            if (selectedSeasonId != season.id) {
                                seasonChangePendingFocus = true
                                val sid = item.seriesId
                                val cached = if (sid == null) null else episodePages.cached(season.id) {
                                    LibraryCache.episodesOf(sid, season.id)
                                }
                                quickEpisodes = cached ?: sid?.let { LibraryCache.episodesStaleOf(it, season.id) }.orEmpty()
                                episodesLoading = cached == null && quickEpisodes.isEmpty()
                                episodesLoadFailed = false
                                selectedSeasonId = season.id
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        season.name, color = if (active) LuminaColors.TextOnAccent else TextMain,
                        style = LuminaType.BodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = LuminaSpacing.Md),
                    )
                }
            }
        }
    }
    if (episodesLoadFailed) {
        FocusSurface(
            modifier = Modifier.height(LuminaSize.RetryStripHeight).fillMaxWidth()
                .focusProperties { up = seasonEntry ?: episodeSortFocus }
                .then(downTo(firstFocus ?: triggerFocus)),
            focusRequester = episodeRetryFocus,
            onFocused = { quickContentHasFocus = true },
            onClick = {
                seasonChangePendingFocus = true
                episodeRetry++
            },
        ) {
            Text("剧集读取失败 · 点此重试", Modifier.padding(horizontal = LuminaSpacing.Compact, vertical = LuminaSpacing.Inline), color = TextMain, fontSize = LuminaType.Label.fontSize)
        }
    }
    if (ordered.isEmpty()) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            if (seasonsLoading || episodesLoading) {
                CircularProgressIndicator(
                    modifier = Modifier.size(LuminaSize.SpinnerMd),
                    color = Accent,
                    strokeWidth = LuminaStroke.Thick,
                )
            } else if (!episodesLoadFailed) {
                Text("本季暂无集数", color = TextSub, style = LuminaType.Label)
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxWidth().weight(1f),
            state = episodeListState,
            verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm),
        ) {
            items(ordered, key = { ep -> ep.id }) { ep ->
                val active = ep.id == item.id
                val episodeEnabled = active || onPlayNext != null
                val rowFocus = episodeItemFocuses.getOrPut(ep.id) { FocusRequester() }
                val isLast = ep.id == last?.id
                EpisodeRow(
                    ep = ep, active = active, enabled = episodeEnabled, client = client,
                    modifier = Modifier.focusRequester(rowFocus)
                        .focusProperties {
                            canFocus = episodeEnabled
                            if (ep.id == first?.id) up = retry ?: seasonEntry ?: episodeSortFocus
                        }
                        .then(if (isLast) downTo(triggerFocus) else Modifier)
                        .onFocusChanged { if (it.isFocused) quickContentHasFocus = true },
                    onClick = {
                        if (active) {
                            closeQuickPanel(triggerFocus)
                        } else if (episodeEnabled) {
                            quickPanel = QuickPanel.NONE
                            switchEpisode(ep)
                        }
                    },
                )
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun EpisodePickerHeader(c: PlayerController, navigation: Modifier) = with(c) {
    var focused by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(bottom = LuminaSpacing.Md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("选集", color = Color.White, style = LuminaType.Heading, fontWeight = FontWeight.Bold)
        Text(
            "(${quickEpisodes.size})", color = TextSub, style = LuminaType.Body,
            modifier = Modifier.weight(1f).padding(start = LuminaSpacing.Sm),
        )
        Row(
            Modifier.height(LuminaSize.CompactButtonHeight)
                .clip(CircleShape)
                .background(LuminaColors.BackgroundScrimSoft)
                .border(
                    if (focused) LuminaStroke.Thick else LuminaStroke.Thin,
                    if (focused) Color.White else LuminaColors.BorderControl,
                    CircleShape,
                )
                .focusRequester(episodeSortFocus)
                .focusProperties { up = FocusRequester.Cancel }
                .then(navigation)
                .onFocusChanged {
                    focused = it.isFocused
                    if (it.isFocused) quickContentHasFocus = true
                }
                .clickable {
                    episodeSortDescending = !episodeSortDescending
                    episodeListState.requestScrollToItem(0)
                }
                .padding(horizontal = LuminaSpacing.Content),
            horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Inline),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Rounded.SwapVert, contentDescription = null, tint = TextSub,
                modifier = Modifier.size(LuminaSize.IconIntermediate),
            )
            Text(if (episodeSortDescending) "倒序" else "正序", color = TextMain, style = LuminaType.Body)
        }
    }
}

@Composable
private fun EpisodeRow(
    ep: MediaItem,
    active: Boolean,
    enabled: Boolean,
    client: EmbyClient?,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(LuminaRadius.Md)
    Row(
        modifier.fillMaxWidth()
            .alpha(if (enabled) 1f else 0.4f)
            .clip(shape)
            .background(
                when {
                    active -> LuminaColors.SurfacePlayerControl
                    focused -> LuminaColors.SurfaceControlBackgroundFaint
                    else -> Color.Transparent
                }
            )
            .then(if (focused) Modifier.border(LuminaStroke.Thick, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(LuminaSpacing.Sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Md),
    ) {
        Box(contentAlignment = Alignment.Center) {
            val url = remember(client, ep.id, ep.imageTag) {
                client?.imageUrl(
                    ep, maxHeight = ImageSizes.THUMB_HEIGHT,
                    maxWidth = ImageSizes.widthForHeight(ImageSizes.THUMB_HEIGHT, 16f / 9f),
                )
            }
            AsyncImage(
                model = rememberSizedMediaImage(url, 128.dp, 72.dp, requestHeight = ImageSizes.THUMB_HEIGHT),
                contentDescription = null,
                placeholder = mediaImagePlaceholder(),
                error = mediaImagePlaceholder(),
                fallback = mediaImagePlaceholder(),
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(128.dp, 72.dp).clip(shape),
            )
            if (active) {
                Icon(
                    Icons.Rounded.PlayArrow, contentDescription = "正在播放", tint = Color.White,
                    modifier = Modifier.size(32.dp).background(LuminaColors.BackgroundScrimSubtle, CircleShape),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Xxs)) {
            val number = when {
                ep.indexNumber == null -> "-"
                ep.parentIndexNumber == null -> "第 ${ep.indexNumber} 集"
                else -> "S%02dE%02d".format(Locale.ROOT, ep.parentIndexNumber, ep.indexNumber)
            }
            Text(number, color = TextSub, style = LuminaType.BodySmall, maxLines = 1)
            Text(
                ep.name, color = TextMain, style = LuminaType.Title, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (!ep.overview.isNullOrBlank()) {
                Text(ep.overview, color = TextSub, style = LuminaType.Label, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
