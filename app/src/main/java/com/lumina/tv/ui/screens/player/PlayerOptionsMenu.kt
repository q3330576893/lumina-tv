package com.lumina.tv.ui.screens.player

import com.lumina.tv.R
import androidx.compose.ui.res.stringResource
import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaStroke
import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.glass.GlassRuntime
import com.lumina.tv.ui.theme.glass.liquidGlass

import com.lumina.tv.ui.screens.*
import com.lumina.tv.ui.components.TvFocusBoundary
import com.lumina.tv.ui.components.requestTvFocus

import com.lumina.tv.ui.theme.TvTypeFloor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.MediaStream
import com.lumina.tv.data.MediaSource
import com.lumina.tv.player.AudioSupport
import com.lumina.tv.player.AudioTrackCandidate
import com.lumina.tv.player.TrackMapping
import com.lumina.tv.player.Media3TrackKey
import com.lumina.tv.player.sourceHint
import com.lumina.tv.diag.PageLog
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.GlassPanel
import com.lumina.tv.ui.components.TvHintBar
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import kotlinx.coroutines.delay

internal enum class PlayerMenuTab(val label: Int) {
    Subtitles(R.string.tab_subtitles), Audio(R.string.tab_audio), More(R.string.tab_more)
}

internal class PlayerMenuState(
    val exo: ExoPlayer?,
    val item: MediaItem,
    val resizeMode: Int,
    val currentSourceId: String?,
    val subScale: Float,
    val audioDecodeMode: String,
    val audioSupport: AudioSupport,
    val seekStepSeconds: Int,
    val subtitleOffsetMs: Long,
    val activeEngine: String,
    val audioCaps: com.lumina.tv.player.AudioCaps,
    val subtitleStreams: List<MediaStream>,
    val subtitlePreference: String?,
    val currentErikaSubtitleIndex: Int?,
    val currentErikaSubtitleDisabled: Boolean,
    val audioStreams: List<MediaStream>,
    val selectedAudioStreamIndex: Int?,
    val audioMapping: TrackMapping<Media3TrackKey>,
    val subtitleMapping: TrackMapping<Media3TrackKey>,
    val erikaUncertainAudio: List<Pair<Int, String>>,
    val currentErikaAudioId: Int?,
    val onPlayerAudioSelected: (Media3TrackKey?, Int?) -> Unit,
    val onServerSubtitleSelected: (Int) -> Unit,
    val onAudioStreamSelected: (Int, TrackSelectionOverride?, Boolean) -> Unit,
    val onlyMedia3Available: Boolean,
    val onSubtitleSelected: (String?) -> Unit,
    val onSubtitleOffset: (Long) -> Unit,
    val onSubScale: (Float) -> Unit,
    val onAudioDecodeMode: (String) -> Unit,
    val onSeekStepChanged: (Int) -> Unit,
    val onSwitchEngine: () -> Unit,
    val onResizeMode: (Int) -> Unit,
    val onSwitchSource: (String) -> Unit,
    val onRememberIntro: () -> Unit,
    val onClose: () -> Unit,
)

internal val SPEEDS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f, 3.0f)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun OptionMenu(state: PlayerMenuState) = with(state) {
    BackHandler { onClose() }

    val client = AppRuntime.client
    var sources by remember { mutableStateOf<List<MediaSource>>(emptyList()) }
    LaunchedEffect(item.id) {
        sources = runCatching { client?.getMediaSources(item.id) }.getOrDefault(emptyList()).orEmpty()
    }

    // 轨道状态化：切换后 UI 立刻刷新
    var tracks by remember(exo) { mutableStateOf(exo?.currentTracks ?: Tracks.EMPTY) }
    var textDisabled by remember(exo, activeEngine) {
        mutableStateOf(exo?.trackSelectionParameters?.disabledTrackTypes?.contains(C.TRACK_TYPE_TEXT) == true)
    }
    DisposableEffect(exo) {
        if (exo == null) return@DisposableEffect onDispose { }
        val l = object : Player.Listener {
            override fun onTracksChanged(t: Tracks) {
                tracks = t
                textDisabled = exo.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
            }
        }
        exo.addListener(l)
        onDispose { exo.removeListener(l) }
    }

    val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }
    val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
    val playerAudioTracks = if (activeEngine == "media3") audioGroups.flatMap { group ->
        (0 until group.length).map { group to it }
    }.filter { (group, index) ->
        audioMapping.embyFor(Media3TrackKey(group.mediaTrackGroup, index)) == null
    } else emptyList()
    val hasAudioControls = audioStreams.isNotEmpty() || playerAudioTracks.isNotEmpty() ||
        (activeEngine != "media3" && erikaUncertainAudio.isNotEmpty())

    var selectedText: Pair<String, Int>? = null
    var selectedAudio: Pair<String, Int>? = null
    for (g in tracks.groups) {
        for (i in 0 until g.length) {
            if (g.isTrackSelected(i)) {
                when (g.type) {
                    C.TRACK_TYPE_TEXT -> selectedText = g.mediaTrackGroup.id to i
                    C.TRACK_TYPE_AUDIO -> selectedAudio = g.mediaTrackGroup.id to i
                }
            }
        }
    }

    val tabs = PlayerMenuTab.entries
    var selectedTab by remember(item.id) { mutableStateOf(PlayerMenuTab.Subtitles) }
    val tabFocuses = remember { tabs.map { FocusRequester() } }
    val contentFocus = remember { FocusRequester() }
    val hasContentFocusTarget = selectedTab != PlayerMenuTab.Audio || hasAudioControls
    var contentHasFocus by remember { mutableStateOf(false) }
    var contentFocusRequest by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        delay(100)
        tabFocuses.first().requestTvFocus()
    }
    LaunchedEffect(selectedTab, contentFocusRequest, hasContentFocusTarget) {
        if (contentFocusRequest == 0 || !hasContentFocusTarget) return@LaunchedEffect
        contentHasFocus = false
        repeat(15) {
            delay(50)
            contentFocus.requestTvFocus()
            if (contentHasFocus) return@LaunchedEffect
        }
        tabFocuses[tabs.indexOf(selectedTab).coerceAtLeast(0)].requestTvFocus()
    }

    TvFocusBoundary(entry = tabFocuses.first(), inheritNavigation = false,
        modifier = Modifier.fillMaxSize().background(LuminaColors.BackgroundScrimSubtle).playerOverlayPadding(),
        contentAlignment = Alignment.Center,
    ) {
        // M33C 保留 22.dp：保留 M30 调用参数，包括其中的圆角字面量。
        GlassPanel(Modifier.width(LuminaSize.PlayerMenuWidth).liquidGlass(level = GlassRuntime.playbackLevel, shape = RoundedCornerShape(22.dp)), corner = LuminaRadius.Dialog, fillColor = Color.Transparent) {
            Column(Modifier.padding(LuminaSpacing.PanelLarge)) {
                TvHintBar(stringResource(R.string.player_option_hint))
                Text(stringResource(R.string.player_options), color = TextMain, fontSize = LuminaType.Title.fontSize, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(LuminaSpacing.Content))

                Row(
                    Modifier.fillMaxWidth().height(LuminaSize.ControlRowHeight),
                    horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Md),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    tabs.forEachIndexed { index, tab ->
                        val selected = selectedTab == tab
                        FocusSurface(
                            modifier = Modifier.width(LuminaSize.ButtonWidth).height(LuminaSize.MenuRowHeight)
                                .focusRequester(tabFocuses[index])
                                .focusProperties {
                                    left = tabFocuses[(index - 1).coerceAtLeast(0)]
                                    right = tabFocuses[(index + 1).coerceAtMost(tabs.lastIndex)]
                                    up = tabFocuses[index]
                                    down = if (hasContentFocusTarget) contentFocus else FocusRequester.Cancel
                                },
                            corner = LuminaRadius.Sm,
                            scaleTo = 1.06f,
                            onClick = {
                                selectedTab = tab
                                contentFocusRequest++
                            },
                        ) { focused ->
                            Column(
                                Modifier.fillMaxSize().background(
                                    when {
                                        focused -> LuminaColors.SurfacePlayerControlFocusedFill
                                        selected -> Accent.copy(alpha = 0.22f)
                                        else -> Color.Transparent
                                    },
                                    RoundedCornerShape(LuminaRadius.Sm),
                                ),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Text(
                                    stringResource(tab.label),
                                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    color = when {
                                        focused -> LuminaColors.TextPlayerOptionFocused
                                        selected -> Accent
                                        else -> TextSub
                                    },
                                    fontSize = LuminaType.Body.fontSize,
                                    fontWeight = if (selected || focused) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                Spacer(Modifier.height(LuminaSpacing.InlineTight))
                                Box(
                                    Modifier.width(LuminaSize.PlayerTabIndicatorWidth).height(LuminaSize.PlayerTabIndicatorHeight).background(
                                        if (selected) Accent else Color.Transparent,
                                    ),
                                )
                            }
                        }
                    }
                }

                Column(
                    // M33C 保留 430.dp：播放设置面板的一次性内容高度上限。
                    Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())
                        .padding(horizontal = LuminaSpacing.Xs, vertical = LuminaSpacing.Sm)
                        .onFocusChanged { if (it.hasFocus) contentHasFocus = true },
                ) {
                if (selectedTab == PlayerMenuTab.Subtitles) {
                MenuLabel("字幕")
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
                    MenuChip(
                        // M33C 保留 142.dp：自动字幕选项的专用文案宽度。
                        label = "自动（跟随片源）", width = 142.dp,
                        active = subtitlePreference == null || subtitlePreference == "auto",
                        activeColor = Accent,
                        focusRequester = contentFocus,
                        onFocusChanged = { contentHasFocus = it },
                        onClick = {
                            textDisabled = false
                            onSubtitleSelected("auto")
                        },
                    )
                    MenuChip(
                        // M33C 保留 104.dp：关闭字幕选项的专用文案宽度。
                        label = "关闭字幕", width = 104.dp,
                        active = subtitlePreference == "off" || (subtitlePreference == null &&
                            if (activeEngine != "media3") currentErikaSubtitleDisabled else textDisabled),
                        activeColor = Accent,
                        onClick = {
                            textDisabled = true
                            onSubtitleSelected(null)
                        },
                    )
                    subtitleStreams.forEach { stream ->
                        val key = "emby:${stream.index}"
                        val label = listOfNotNull(stream.displayTitle ?: stream.title ?: "字幕 ${stream.index}", stream.language, stream.codec?.uppercase()).distinct().joinToString(" · ")
                        MenuChip(
                            label = label, width = LuminaSize.TrackChipWidth,
                            active = subtitlePreference == "track:$key" ||
                                (subtitlePreference != "off" && if (activeEngine != "media3") currentErikaSubtitleIndex == stream.index
                                 else subtitleMapping.playerFor(stream.index)?.let { selectedText == (it.group.id to it.index) } == true),
                            activeColor = Accent,
                            onClick = { onServerSubtitleSelected(stream.index) },
                        )
                    }
                    if (activeEngine == "media3") textGroups.forEach { g ->
                      for (trackIndex in 0 until g.length) {
                        if (subtitleMapping.embyFor(Media3TrackKey(g.mediaTrackGroup, trackIndex)) != null) continue
                        val key = g.mediaTrackGroup.id
                        val f0 = g.getTrackFormat(trackIndex)
                        val label = buildString {
                            append(f0.label ?: f0.language ?: "字幕")
                            if (f0.language != null) append(" (${f0.language})")
                        }
                        MenuChip(
                            label = label, width = LuminaSize.TrackChipWidth,
                            active = subtitlePreference == "track:$key:$trackIndex" ||
                                (subtitlePreference == null && !textDisabled && selectedText == (key to trackIndex)),
                            activeColor = Accent,
                            onClick = {
                                textDisabled = false
                                onSubtitleSelected(key + ":" + trackIndex)
                            },
                        )
                      }
                    }
                }
                if (textGroups.isEmpty() && (activeEngine == "media3" || subtitleStreams.isEmpty())) {
                    Spacer(Modifier.height(LuminaSpacing.Inline))
                    Text("没有检测到内嵌字幕轨道（外挂字幕会自动加载）", color = TextSub.copy(alpha = 0.7f), fontSize = TvTypeFloor.Secondary)
                }

                Spacer(Modifier.height(LuminaSpacing.Compact))
                MenuLabel("字幕字号")
                Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
                    listOf(0.85f to "小", 1.0f to "标准", 1.25f to "大", 1.5f to "特大").forEach { (s, label) ->
                        MenuChip(
                            // M33C 保留 84.dp：字幕样式预设标签的专用文案宽度。
                            label = label, width = 84.dp,
                            active = kotlin.math.abs(subScale - s) < 0.01f,
                            activeColor = Accent,
                            onClick = { onSubScale(s) },
                        )
                    }
                }

                }
                if (selectedTab == PlayerMenuTab.Audio) {
                Spacer(Modifier.height(LuminaSpacing.Lg))
                MenuLabel("音轨")
                val audioStatus = when (audioSupport) {
                    AudioSupport.PASSTHROUGH -> "设备报告：可直通"
                    AudioSupport.DECODE_ONLY -> "本机解码路径"
                    AudioSupport.UNSUPPORTED -> "可能无法解码"
                }
                Text("音频输出：$audioStatus", color = TextSub, fontSize = TvTypeFloor.Secondary)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
                    audioStreams.forEachIndexed { index, stream ->
                        val label = listOfNotNull(stream.displayTitle ?: stream.title, stream.language, stream.codec?.uppercase()).distinct().joinToString(" · ").ifBlank { "音轨 ${stream.index}" }
                        val decodedTrack = audioMapping.playerFor(stream.index)
                        MenuChip(
                            label = label, width = LuminaSize.TrackChipWidth,
                            active = selectedAudioStreamIndex == stream.index,
                            activeColor = Accent,
                            focusRequester = if (index == 0) contentFocus else null,
                            onFocusChanged = if (index == 0) ({ contentHasFocus = it }) else null,
                            onClick = {
                                val supported = decodedTrack?.let { candidate ->
                                    audioGroups.any { group -> group.mediaTrackGroup == candidate.group &&
                                        candidate.index in 0 until group.length && group.isTrackSupported(candidate.index) }
                                } == true
                                val override = decodedTrack?.takeIf { supported }?.let {
                                    TrackSelectionOverride(it.group, it.index)
                                }
                                onAudioStreamSelected(stream.index, override, decodedTrack != null && !supported)
                            },
                        )
                    }
                    playerAudioTracks.forEachIndexed { position, (group, index) ->
                        val key = Media3TrackKey(group.mediaTrackGroup, index)
                        val format = group.getTrackFormat(index)
                        val firstControl = audioStreams.isEmpty() && position == 0
                        MenuChip(label = "播放器音轨 ${format.label ?: format.language ?: (index + 1)}（对应不确定）", width = LuminaSize.FallbackTrackChipWidth,
                            active = group.isTrackSelected(index), activeColor = Accent,
                            focusRequester = if (firstControl) contentFocus else null,
                            onFocusChanged = if (firstControl) ({ contentHasFocus = it }) else null,
                            onClick = { onPlayerAudioSelected(key, null) })
                    }
                    if (activeEngine != "media3") erikaUncertainAudio.forEachIndexed { index, (id, label) ->
                        val firstControl = audioStreams.isEmpty() && index == 0
                        MenuChip(label = "播放器音轨 $label（对应不确定）", width = LuminaSize.FallbackTrackChipWidth, active = currentErikaAudioId == id, activeColor = Accent,
                            focusRequester = if (firstControl) contentFocus else null,
                            onFocusChanged = if (firstControl) ({ contentHasFocus = it }) else null,
                            onClick = { onPlayerAudioSelected(null, id) })
                    }
                    if (!hasAudioControls) {
                        Box(Modifier.height(LuminaSize.MenuChipHeight), contentAlignment = Alignment.Center) {
                            Text("单音轨", color = TextSub.copy(alpha = 0.7f), fontSize = TvTypeFloor.Secondary)
                        }
                    }
                }

                }
                if (selectedTab == PlayerMenuTab.More) {
                Spacer(Modifier.height(LuminaSpacing.Lg))

                MenuLabel("常用")
                MenuLabel("音频解码")
                Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Inline)) {
                    listOf("auto" to "自动", "soft" to "避免直通", "passthrough" to "优先直通").forEachIndexed { index, (mode, label) ->
                        MenuChip(
                            label = label,
                            // M33C 保留 112.dp：字幕字号标签的专用文案宽度。
                            width = 112.dp,
                            active = audioDecodeMode == mode,
                            activeColor = Accent,
                            focusRequester = if (index == 0) contentFocus else null,
                            onFocusChanged = if (index == 0) ({ contentHasFocus = it }) else null,
                            onClick = { onAudioDecodeMode(mode) },
                        )
                    }
                }
                Spacer(Modifier.height(LuminaSpacing.Sm))
                MenuLabel("字幕同步 ${if (subtitleOffsetMs >= 0) "+" else ""}${subtitleOffsetMs}ms")
                Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
                    listOf(-100L, 0L, 100L).forEach { step ->
                        MenuChip(
                            label = if (step == 0L) "重置" else if (step > 0) "+${step}ms" else "${step}ms",
                            width = LuminaSize.SubtitleTimingChipWidth,
                            active = step == 0L && subtitleOffsetMs == 0L,
                            activeColor = Accent,
                            onClick = { onSubtitleOffset(if (step == 0L) 0L else subtitleOffsetMs + step) },
                        )
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
                    MenuChip(label = "-0.5s", width = LuminaSize.SubtitleTimingChipWidth, active = false, activeColor = Accent,
                        onClick = { onSubtitleOffset(subtitleOffsetMs - 500L) })
                    MenuChip(label = "+0.5s", width = LuminaSize.SubtitleTimingChipWidth, active = false, activeColor = Accent,
                        onClick = { onSubtitleOffset(subtitleOffsetMs + 500L) })
                }

                Spacer(Modifier.height(LuminaSpacing.Lg))
                MenuLabel("播放")
                if (onlyMedia3Available) Box(
                    Modifier.fillMaxWidth().height(LuminaSize.MenuChipHeight).background(LuminaColors.SurfaceControlBackgroundSubtle, RoundedCornerShape(LuminaRadius.Control)),
                ) {
                    Row(Modifier.fillMaxSize().padding(horizontal = LuminaSpacing.Md), verticalAlignment = Alignment.CenterVertically) {
                        Text("播放内核", color = TextSub, fontSize = LuminaType.Label.fontSize)
                        Spacer(Modifier.weight(1f))
                        Text("Media3（Erika 不可用）", color = TextSub, fontSize = TvTypeFloor.Secondary)
                    }
                } else FocusSurface(
                    modifier = Modifier.fillMaxWidth().height(LuminaSize.MenuChipHeight)
                        .onFocusChanged { if (it.isFocused) contentHasFocus = true },
                    corner = LuminaRadius.Control, scaleTo = 1.08f,
                    onClick = onSwitchEngine,
                ) { focused ->
                    Row(
                        Modifier.fillMaxSize().background(
                            if (focused) LuminaColors.SurfacePlayerControlFocused else LuminaColors.SurfaceControlBackgroundSubtle,
                            RoundedCornerShape(LuminaRadius.Control),
                        ).padding(horizontal = LuminaSpacing.Md),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("播放内核", color = if (focused) Accent else TextMain, fontSize = LuminaType.Label.fontSize)
                        Spacer(Modifier.weight(1f))
                        Text(if (activeEngine != "media3") "Erika" else "Media3", color = TextSub, fontSize = LuminaType.Label.fontSize)
                    }
                }
                Spacer(Modifier.height(LuminaSpacing.Compact))
                val appliedMode = appliedResizeMode(activeEngine, exo != null, resizeMode)
                if (appliedMode == null) {
                    MenuLabel(if (activeEngine == "erika") "画面比例（Erika 暂不支持调整）" else "画面比例（等待播放）")
                } else {
                    MenuLabel("画面比例")
                }
                if (appliedMode != null) Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
                    listOf(
                        AspectRatioFrameLayout.RESIZE_MODE_FIT to "适应",
                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "裁剪填充",
                        AspectRatioFrameLayout.RESIZE_MODE_FILL to "拉伸",
                    ).forEach { (mode, label) ->
                        MenuChip(
                            // M33C 保留 108.dp：播放模式标签的专用文案宽度。
                            label = label, width = 108.dp,
                            active = appliedMode == mode, activeColor = Accent,
                            onClick = { onResizeMode(mode) },
                        )
                    }
                }

                Spacer(Modifier.height(LuminaSpacing.Lg))

                MenuLabel("其它")
                if (sources.size > 1) {
                    MenuLabel(androidx.compose.ui.res.pluralStringResource(R.plurals.player_sources, sources.size, sources.size))
                    Column(verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Inline)) {
                        sources.withIndex().sortedWith(compareBy<IndexedValue<MediaSource>> { sourceHint(it.value, activeEngine, audioCaps).priority }.thenBy { it.index }).forEach { (_, s) ->
                            val active = s.id == currentSourceId
                            val hint = sourceHint(s, activeEngine, audioCaps)
                            FocusSurface(
                                modifier = Modifier.fillMaxWidth().height(LuminaSize.ButtonHeight),
                                corner = LuminaRadius.Md, scaleTo = 1.08f,
                                onClick = { onSwitchSource(s.id) },
                            ) { focused ->
                                Row(
                                    Modifier.fillMaxSize().background(
                                        when {
                                            active -> Accent.copy(alpha = 0.9f)
                                            focused -> LuminaColors.SurfacePlayerControlFocused
                                            else -> LuminaColors.SurfaceControlBackgroundSubtle
                                        }, RoundedCornerShape(LuminaRadius.Md)
                                    ).then(if (focused) Modifier.border(LuminaStroke.Thick, Color.White, RoundedCornerShape(LuminaRadius.Md)) else Modifier)
                                        .padding(horizontal = LuminaSpacing.Md),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        s.displayLabel + (hint.label?.let { "  ·  $it" } ?: "") + if (active) "  ✓" else "",
                                        color = if (active) LuminaColors.TextOnAccent else TextMain,
                                        fontSize = LuminaType.Label.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(LuminaSpacing.Lg))
                }

                MenuLabel("片头")
                Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm), verticalAlignment = Alignment.CenterVertically) {
                    MenuChip(
                        // M33C 保留 176.dp：记住片头操作的专用长文案宽度。
                        label = "记住片头到此为止", width = 176.dp, active = false,
                        activeColor = Accent,
                        onClick = onRememberIntro,
                    )
                    Text("之后播放本集自动出现跳过按钮", color = TextSub.copy(alpha = 0.7f), fontSize = TvTypeFloor.Secondary)
                }

                Spacer(Modifier.height(LuminaSpacing.Lg))
                MenuLabel("快进步长")
                Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Inline)) {
                    listOf(5, 10, 15, 30).forEach { seconds ->
                        MenuChip(
                            label = "${seconds}s",
                            width = LuminaSize.PlayerOptionMinWidth,
                            active = seekStepSeconds == seconds,
                            activeColor = Accent,
                            onClick = { onSeekStepChanged(seconds) },
                        )
                    }
                }

                Spacer(Modifier.height(LuminaSpacing.Lg))
                MenuChip(
                    label = "关闭", width = LuminaSize.WideButtonWidth, active = false,
                    activeColor = Accent, height = LuminaSize.DialogButtonHeight,
                    onClick = onClose,
                )
                }
                }
            }
        }
    }
}

@Composable
private fun MenuLabel(text: String) {
    Text(text, color = TextSub, fontSize = TvTypeFloor.Secondary)
    Spacer(Modifier.height(LuminaSpacing.Sm))
}

@Composable
private fun MenuChip(
    label: String,
    width: Dp,
    active: Boolean,
    activeColor: Color,
    height: Dp = LuminaSize.MenuChipHeight,
    focusRequester: FocusRequester? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val chipFocus = focusRequester ?: remember { FocusRequester() }
    val m = Modifier.width(width).height(height)
        .focusRequester(chipFocus)
        .focusProperties {
            up = FocusRequester.Default
            down = FocusRequester.Default
            left = FocusRequester.Default
            right = FocusRequester.Default
        }
    val content: @Composable (Boolean) -> Unit = { focused ->
        Box(
            Modifier.fillMaxSize().background(
                when {
                    focused -> LuminaColors.SurfacePlayerControlFocusedFill
                    active -> activeColor.copy(alpha = 0.9f)
                    !enabled -> LuminaColors.SurfaceControlDisabled
                    else -> LuminaColors.SurfaceControlBackgroundSubtle
                }, RoundedCornerShape(LuminaRadius.Md)
            ).then(if (focused) Modifier.border(LuminaStroke.Thick, Color.White, RoundedCornerShape(LuminaRadius.Md)) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                color = if (focused || active) LuminaColors.TextOnAccent else if (enabled) TextMain else TextSub.copy(alpha = 0.55f),
                fontSize = LuminaType.Label.fontSize,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = LuminaSpacing.Sm),
            )
        }
    }
    if (enabled) FocusSurface(
        modifier = m,
        corner = LuminaRadius.Md, scaleTo = 1.08f,
        onFocusChanged = onFocusChanged,
        onClick = onClick,
    ) { focused -> content(focused) } else Box(m) { content(false) }
}


// Keep the Media3 selection across engine switches, but expose it only with its PlayerView.
internal fun appliedResizeMode(engine: String, hasExo: Boolean, selected: Int): Int? =
    selected.takeIf { engine == "media3" && hasExo }
