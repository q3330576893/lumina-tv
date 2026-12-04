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
import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.TypeScale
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
        val panelWidth = if (quickPanel == QuickPanel.SPEED) 260.dp else 420.dp
        Column(
            Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = 36.dp, bottom = 164.dp)
                .width(panelWidth).heightIn(max = 300.dp)
                .liquidGlass(level = GlassRuntime.playbackLevel, shape = RoundedCornerShape(16.dp))
                .padding(14.dp),
        ) {
            Text(
                if (quickPanel == QuickPanel.SPEED) "倍速播放" else "选集",
                color = TextSub,
                fontSize = TypeScale.sp12,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            if (quickPanel == QuickPanel.SPEED) {
                LazyColumn(
                    Modifier.heightIn(max = 250.dp)
                        .onFocusChanged {
                            if (it.hasFocus) quickContentHasFocus = true
                            else if (quickContentHasFocus) dismissSpeedPanel()
                        }
                        .focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(SPEEDS.size) { index ->
                        val s = SPEEDS[index]
                        val active = kotlin.math.abs(speedState.userSpeed - s) < 0.01f
                        FocusSurface(
                            modifier = Modifier.fillMaxWidth().height(36.dp)
                                .focusRequester(speedItemFocuses[index])
                                .focusProperties {
                                    up = if (index == 0) triggerFocus else FocusRequester.Default
                                    down = if (index == SPEEDS.lastIndex) triggerFocus else FocusRequester.Default
                                    left = playFocus
                                    right = if (item.seriesId != null) episodeFocus else menuFocus
                                },
                            corner = 8.dp,
                            scaleTo = 1.08f,
                            onClick = {
                                selectUserSpeed(s)
                                closeQuickPanel(speedFocus)
                            },
                        ) { focused ->
                            Box(
                                Modifier.fillMaxSize().background(
                                    if (active) Accent else if (focused) LuminaColors.SurfacePlayerControlFocused else LuminaColors.SurfacePlayerControl,
                                    RoundedCornerShape(8.dp),
                                ).then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (s == 1f) "1.0x" else "${s}x",
                                    color = if (active) LuminaColors.TextOnAccent else TextMain,
                                    fontSize = TypeScale.sp13,
                                )
                            }
                        }
                    }
                }
            } else {
                if (seasons.isNotEmpty()) {
                    LazyRow(
                        Modifier.fillMaxWidth().height(48.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        rowItemsIndexed(seasons, key = { _, season -> season.id }) { index, season ->
                            val seasonFocus = seasonFocuses.getOrPut(season.id) { FocusRequester() }
                            val active = season.id == selectedSeasonId
                            var seasonFocused by remember(season.id) { mutableStateOf(false) }
                            Box(
                                Modifier.height(40.dp)
                                    .widthIn(min = 64.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(
                                        when {
                                            active -> Accent
                                            seasonFocused -> LuminaColors.SurfaceControlFocusedStrong
                                            else -> LuminaColors.SurfaceControlBackgroundSubtle
                                        }
                                    )
                                    .border(
                                        if (seasonFocused) 2.dp else 1.dp,
                                        if (seasonFocused) Color.White else LuminaColors.BorderControl,
                                        RoundedCornerShape(8.dp),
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
                                    fontSize = TypeScale.sp12,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 16.dp),
                                )
                            }
                        }
                    }
                }
                if (episodesLoadFailed) {
                    FocusSurface(
                        modifier = Modifier.height(32.dp).fillMaxWidth(),
                        focusRequester = episodeRetryFocus,
                        onClick = {
                            seasonChangePendingFocus = true
                            episodeRetry++
                        },
                    ) {
                        Text("剧集读取失败 · 点此重试", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = TextMain, fontSize = TypeScale.sp12)
                    }
                }
                Box(Modifier.weight(1f, fill = false)) {
                    if (quickEpisodes.isEmpty() && (seasonsLoading || episodesLoading)) {
                        CircularProgressIndicator(
                            modifier = Modifier.align(Alignment.Center).size(20.dp),
                            color = Accent,
                            strokeWidth = 2.dp,
                        )
                    } else if (quickEpisodes.isEmpty() && !episodesLoadFailed) {
                        Text(
                            "本季暂无集数",
                            color = TextSub,
                            fontSize = TypeScale.sp12,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    } else if (quickEpisodes.isNotEmpty()) {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(5),
                            modifier = Modifier.heightIn(max = if (seasons.isEmpty()) 250.dp else 205.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            gridItemsIndexed(quickEpisodes, key = { _, ep -> ep.id }) { index, ep ->
                                val episodeFocus = episodeItemFocuses.getOrPut(ep.id) { FocusRequester() }
                                val active = ep.id == item.id
                                val episodeEnabled = active || onPlayNext != null
                                FocusSurface(
                                    modifier = Modifier.size(width = 64.dp, height = 40.dp)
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
                                    corner = 6.dp,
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
                                            RoundedCornerShape(6.dp),
                                        ).then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            ep.indexNumber?.toString() ?: "-",
                                            color = if (active) LuminaColors.TextOnAccent else TextMain,
                                            fontSize = TypeScale.sp12,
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
