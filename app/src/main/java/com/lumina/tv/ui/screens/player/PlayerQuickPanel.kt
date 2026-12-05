package com.lumina.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.ui.components.FocusSurface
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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import com.lumina.tv.ui.theme.glass.GlassRuntime
import com.lumina.tv.ui.theme.glass.liquidGlass

@Composable
internal fun BoxScope.PlayerQuickPanel(c: PlayerController) = with(c) {
    val item = this.item
    val onPlayNext = this.onPlayNext
    val episodePages = this.episodePages
    if (quickPanel != QuickPanel.NONE && controlsVisible && !optionMenu) {
        val triggerFocus = if (quickPanel == QuickPanel.SPEED) speedFocus else episodeFocus
        val speedItemFocuses = remember { SPEEDS.indices.map { if (it == 0) speedFirstFocus else FocusRequester() } }
        val panelWidth = if (quickPanel == QuickPanel.SPEED) LuminaSize.SpeedPanelWidth else LuminaSize.EpisodePanelWidth
        Column(
            Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = LuminaSpacing.PlayerEdge, bottom = LuminaSpacing.PlayerQuickPanelBottom)
                .width(panelWidth).heightIn(max = LuminaSize.QuickPanelMaxHeight)
                // M33C 保留 16.dp：保留 M30 调用参数，包括其中的圆角字面量。
                .liquidGlass(level = GlassRuntime.playbackLevel, shape = RoundedCornerShape(16.dp))
                .padding(LuminaSpacing.Content),
        ) {
            Text(
                if (quickPanel == QuickPanel.SPEED) "倍速播放" else "选集",
                color = TextSub,
                fontSize = LuminaType.Label.fontSize,
                modifier = Modifier.padding(bottom = LuminaSpacing.Compact),
            )
            if (quickPanel == QuickPanel.SPEED) {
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
                if (seasons.isNotEmpty()) {
                    LazyRow(
                        Modifier.fillMaxWidth().height(LuminaSize.ControlRowHeight),
                        horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rowItemsIndexed(seasons, key = { _, season -> season.id }) { index, season ->
                            val seasonFocus = seasonFocuses.getOrPut(season.id) { FocusRequester() }
                            val active = season.id == selectedSeasonId
                            var seasonFocused by remember(season.id) { mutableStateOf(false) }
                            Box(
                                Modifier.height(LuminaSize.ButtonHeight)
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
                                    .focusProperties {
                                        left = FocusRequester.Default
                                        right = FocusRequester.Default
                                        up = triggerFocus
                                        down = if (!episodesLoading && quickEpisodes.isNotEmpty() && season.id == selectedSeasonId) {
                                            episodeItemFocuses.getOrPut(quickEpisodes.first().id) { FocusRequester() }
                                        } else FocusRequester.Default
                                    }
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
                                    season.name,
                                    color = if (active) LuminaColors.TextOnAccent else TextMain,
                                    fontSize = LuminaType.Label.fontSize,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = LuminaSpacing.Lg),
                                )
                            }
                        }
                    }
                }
                if (episodesLoadFailed) {
                    FocusSurface(
                        modifier = Modifier.height(LuminaSize.RetryStripHeight).fillMaxWidth(),
                        focusRequester = episodeRetryFocus,
                        onClick = {
                            seasonChangePendingFocus = true
                            episodeRetry++
                        },
                    ) {
                        Text("剧集读取失败 · 点此重试", Modifier.padding(horizontal = LuminaSpacing.Compact, vertical = LuminaSpacing.Inline), color = TextMain, fontSize = LuminaType.Label.fontSize)
                    }
                }
                Box(Modifier.weight(1f, fill = false)) {
                    if (quickEpisodes.isEmpty() && (seasonsLoading || episodesLoading)) {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center).size(LuminaSize.SpinnerMd),
                            color = Accent,
                            strokeWidth = LuminaStroke.Thick,
                        )
                    } else if (quickEpisodes.isEmpty() && !episodesLoadFailed) {
                        Text(
                            "本季暂无集数",
                            color = TextSub,
                            fontSize = LuminaType.Label.fontSize,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else if (quickEpisodes.isNotEmpty()) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(5),
                            // M33C 保留 205.dp：显示季选择行时剧集网格的一次性高度补偿。
                            modifier = Modifier.heightIn(max = if (seasons.isEmpty()) LuminaSize.QuickListMaxHeight else 205.dp),
                            horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm),
                            verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm),
                        ) {
                            gridItemsIndexed(quickEpisodes, key = { _, ep -> ep.id }) { index, ep ->
                                val episodeFocus = episodeItemFocuses.getOrPut(ep.id) { FocusRequester() }
                                val active = ep.id == item.id
                                val episodeEnabled = active || onPlayNext != null
                                FocusSurface(
                                    modifier = Modifier.size(width = LuminaSize.PlayerOptionMinWidth, height = LuminaSize.ButtonHeight)
                                        .alpha(if (episodeEnabled) 1f else 0.4f)
                                        .focusRequester(episodeFocus)
                                        .focusProperties {
                                            canFocus = episodeEnabled
                                            left = FocusRequester.Default
                                            right = FocusRequester.Default
                                            up = if (index < 5) {
                                                seasonFocuses[selectedSeasonId] ?: FocusRequester.Default
                                            } else FocusRequester.Default
                                            down = if (index / 5 == quickEpisodes.lastIndex / 5) triggerFocus else FocusRequester.Default
                                        },
                                    corner = LuminaRadius.Badge,
                                    scaleTo = 1.08f,
                                    onFocusChanged = { if (it) quickContentHasFocus = true },
                                    onClick = {
                                        if (active) {
                                            closeQuickPanel(triggerFocus)
                                        } else if (episodeEnabled) {
                                            quickPanel = QuickPanel.NONE
                                            switchEpisode(ep)
                                        }
                                    },
                                ) { focused ->
                                    Box(
                                        Modifier.fillMaxSize().background(
                                            if (active) Accent else if (focused) LuminaColors.SurfacePlayerControlFocused else LuminaColors.SurfacePlayerControl,
                                            RoundedCornerShape(LuminaRadius.Badge),
                                        ).then(if (focused) Modifier.border(LuminaStroke.Thick, Color.White, RoundedCornerShape(LuminaRadius.Badge)) else Modifier),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            ep.indexNumber?.toString() ?: "-",
                                            color = if (active) LuminaColors.TextOnAccent else TextMain,
                                            fontSize = LuminaType.Label.fontSize,
                                            maxLines = 1,
                                            textAlign = TextAlign.Center,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

}
