package com.lumina.tv.ui.screens.player

import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.glass.GlassRuntime
import com.lumina.tv.ui.theme.glass.liquidGlass

import com.lumina.tv.player.HiddenPlaybackEvent
import com.lumina.tv.player.hiddenTouchEnabled
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumina.tv.AppRuntime
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.GlassPanel
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.screens.*
import androidx.compose.foundation.layout.BoxScope

@Composable
internal fun BoxScope.PlayerChapterMenu(c: PlayerController) = with(c) {
    if (chapterPanel && chapters.isNotEmpty()) {
        Box(Modifier.fillMaxSize().background(LuminaColors.BackgroundScrimSubtle), contentAlignment = Alignment.Center) {
            // M33C 保留 20.dp：保留 M30 调用参数，包括其中的圆角字面量。
            GlassPanel(Modifier.width(LuminaSize.PlayerDialogWidth).heightIn(max = LuminaSize.ChapterDialogMaxHeight).liquidGlass(level = GlassRuntime.playbackLevel, shape = RoundedCornerShape(20.dp)), corner = LuminaRadius.Xl, fillColor = Color.Transparent) {
                Column(Modifier.padding(LuminaSpacing.Panel)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("章节与片段", color = TextMain, fontSize = LuminaType.Title.fontSize, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        CtrlButton(Icons.Rounded.Pause, "关闭章节列表") { chapterPanel = false }
                    }
                    // M33C 保留 470.dp：章节列表的一次性滚动高度上限。
                    LazyColumn(Modifier.heightIn(max = 470.dp), verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Inline)) {
                        items(chapters) { chapter ->
                            FocusSurface(Modifier.fillMaxWidth().height(LuminaSize.DialogButtonHeight), corner = LuminaRadius.Sm, scaleTo = 1f, onClick = {
                                seekPlayerTo(chapter.startMs, chapter = true)
                                chapterPanel = false
                                controlsVisible = true
                            }) { focused ->
                                Row(Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceSubtle, RoundedCornerShape(LuminaRadius.Sm)).padding(horizontal = LuminaSpacing.Md), verticalAlignment = Alignment.CenterVertically) {
                                    Text(formatTime(chapter.startMs), color = Accent, fontSize = LuminaType.Label.fontSize)
                                    Spacer(Modifier.width(LuminaSpacing.Md))
                                    Text(chapter.name, color = TextMain, fontSize = LuminaType.Label.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.weight(1f))
                                    if (chapter.name.contains(Regex("intro|opening|片头", RegexOption.IGNORE_CASE))) Text("片头", color = TextSub, fontSize = LuminaType.Label.fontSize)
                                    if (chapter.name.contains(Regex("credit|ending|片尾|字幕", RegexOption.IGNORE_CASE))) Text("片尾", color = TextSub, fontSize = LuminaType.Label.fontSize)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

}

@Composable
internal fun BoxScope.PlayerNextEpisodePrompt(c: PlayerController) = with(c) {
    creditsCountdown.nextItem?.let { ne ->
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .playerOverlayPadding(end = LuminaSpacing.PlayerEdge, bottom = LuminaSpacing.PlayerNoticeBottom)
                .background(LuminaColors.SurfacePlayerOverlay, RoundedCornerShape(LuminaRadius.Lg))
                .padding(horizontal = LuminaSpacing.Panel, vertical = LuminaSpacing.Content),
        ) {
            Column {
                Text(
                    "${creditsCountdown.remainingSeconds} 秒后播放下一集",
                    color = TextMain, fontSize = LuminaType.BodySmall.fontSize, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(LuminaSpacing.Xs))
                Text(
                    "第${ne.indexNumber ?: 0}集 · ${ne.name}",
                    color = TextSub, fontSize = LuminaType.Label.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(LuminaSpacing.Compact))
                Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
                    FocusSurface(
                        modifier = Modifier.height(LuminaSize.ChipHeight).width(LuminaSize.ButtonWidth),
                        corner = LuminaRadius.CompactCapsule, scaleTo = 1.04f,
                        onClick = {
                            switchEpisode(ne)
                        },
                    ) { focused ->
                        Box(
                            Modifier.fillMaxSize().background(
                                Accent.copy(alpha = if (focused) 1f else 0.9f), RoundedCornerShape(LuminaRadius.CompactCapsule)
                            ),
                            contentAlignment = Alignment.Center,
                        ) { Text("立即播放", color = LuminaColors.TextOnAccent, fontSize = LuminaType.Label.fontSize, fontWeight = FontWeight.Bold) }
                    }
                    FocusSurface(
                        modifier = Modifier.height(LuminaSize.ChipHeight).width(LuminaSize.DismissButtonWidth),
                        corner = LuminaRadius.CompactCapsule, scaleTo = 1.04f,
                        onClick = { cancelCreditsCountdown("cancel-button", allowRestart = false) },
                    ) { focused ->
                        Box(
                            Modifier.fillMaxSize().background(
                                if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceRaised, RoundedCornerShape(LuminaRadius.CompactCapsule)
                            ),
                            contentAlignment = Alignment.Center,
                        ) { Text("取消", color = TextMain, fontSize = LuminaType.Label.fontSize) }
                    }
                }
            }
        }
    }

    // Stable focus receiver. Root preview owns OK/Left/Right until KeyUp; visibility never unmounts it.
    run {
        Box(
            Modifier
                .fillMaxSize()
                .focusRequester(hideFocus)
                .focusProperties {
                    canFocus = hiddenTouchEnabled(controlsVisible, optionMenu, quickPanel != QuickPanel.NONE, error != null) || hiddenInputState.active
                }
                .onFocusChanged { if (!it.isFocused) dispatchHiddenInput(HiddenPlaybackEvent.Cancel) }
                .focusable()
                .onKeyEvent { ev ->
                    if (ev.key.isSystemVolumeKey()) return@onKeyEvent false
                    if (controlsVisible || optionMenu || quickPanel != QuickPanel.NONE || error != null) return@onKeyEvent false
                    if (ev.type == KeyEventType.KeyDown && creditsCountdown.nextItem != null) {
                        cancelCreditsCountdown("remote-key", allowRestart = false)
                    }
                    when (ev.key) {
                        Key.DirectionUp, Key.DirectionDown -> {
                            if (ev.type == KeyEventType.KeyDown) controlsVisible = true
                            true
                        }
                        Key.MediaPlayPause -> {
                            if (ev.type == KeyEventType.KeyDown) togglePlayback()
                            true
                        }
                        Key.MediaRewind -> {
                            if (ev.type == KeyEventType.KeyDown) seekBy(-30_000)
                            true
                        }
                        Key.MediaFastForward -> {
                            if (ev.type == KeyEventType.KeyDown) seekBy(30_000)
                            true
                        }
                        else -> {
                            val nativeCode = ev.nativeKeyEvent.keyCode
                            when {
                                ev.type == KeyEventType.KeyDown && nativeCode in android.view.KeyEvent.KEYCODE_1..android.view.KeyEvent.KEYCODE_9 && duration > 0 -> {
                                    val percent = nativeCode - android.view.KeyEvent.KEYCODE_0
                                    seekPlayerTo(duration * percent / 10)
                                    seekHint = "跳到 ${percent * 10}%"
                                    true
                                }
                                ev.type == KeyEventType.KeyDown && nativeCode == android.view.KeyEvent.KEYCODE_PAGE_UP -> {
                                    subtitleOffsetMs = (subtitleOffsetMs - 250L).coerceIn(-10_000L, 10_000L)
                                    AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
                                    seekHint = "字幕偏移 ${subtitleOffsetMs}ms"
                                    true
                                }
                                ev.type == KeyEventType.KeyDown && nativeCode == android.view.KeyEvent.KEYCODE_PAGE_DOWN -> {
                                    subtitleOffsetMs = (subtitleOffsetMs + 250L).coerceIn(-10_000L, 10_000L)
                                    AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
                                    seekHint = "字幕偏移 ${subtitleOffsetMs}ms"
                                    true
                                }
                                else -> false
                            }
                        }
                    }
                }
        )
    }

    // 跳过片头
}

@Composable
internal fun BoxScope.PlayerIntroPrompt(c: PlayerController) = with(c) {
    if (introSeconds > 0 && position > 0 && position < introSeconds * 1000L && error == null && !controlsVisible) {
        FocusSurface(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .playerOverlayPadding(end = LuminaSpacing.PlayerEdge, bottom = LuminaSpacing.PlayerIntroBottom)
                .height(LuminaSize.ButtonHeight).width(LuminaSize.PlayerConfirmationWidth),
            corner = LuminaRadius.Xl,
            onClick = { seekPlayerTo(maxOf(position, introSeconds * 1000L)) },
        ) { focused ->
            Box(
                Modifier.fillMaxSize().background(
                    if (focused) LuminaColors.SurfaceSkipPromptFocused else LuminaColors.SurfaceSkipPrompt, RoundedCornerShape(LuminaRadius.Xl)
                ),
                contentAlignment = Alignment.Center,
            ) { Text("跳过片头 »", color = TextMain, fontSize = LuminaType.BodySmall.fontSize) }
        }
    }

}
