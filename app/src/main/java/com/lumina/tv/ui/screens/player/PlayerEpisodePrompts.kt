package com.lumina.tv.ui.screens.player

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
import com.lumina.tv.ui.theme.TypeScale
import com.lumina.tv.ui.screens.*
import androidx.compose.foundation.layout.BoxScope

@Composable
internal fun BoxScope.PlayerChapterMenu(c: PlayerController) = with(c) {
    if (chapterPanel && chapters.isNotEmpty()) {
        Box(Modifier.fillMaxSize().background(LuminaColors.BackgroundScrimSubtle), contentAlignment = Alignment.Center) {
            GlassPanel(Modifier.width(520.dp).heightIn(max = 560.dp).liquidGlass(level = GlassRuntime.playbackLevel, shape = RoundedCornerShape(20.dp)), corner = 20.dp, fillColor = Color.Transparent) {
                Column(Modifier.padding(18.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("章节与片段", color = TextMain, fontSize = TypeScale.sp16, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.weight(1f))
                        CtrlButton(Icons.Rounded.Pause, "关闭章节列表") { chapterPanel = false }
                    }
                    LazyColumn(Modifier.heightIn(max = 470.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(chapters) { chapter ->
                            FocusSurface(Modifier.fillMaxWidth().height(42.dp), corner = 8.dp, scaleTo = 1f, onClick = {
                                seekPlayerTo(chapter.startMs, chapter = true)
                                chapterPanel = false
                                controlsVisible = true
                            }) { focused ->
                                Row(Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceSubtle, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(formatTime(chapter.startMs), color = Accent, fontSize = TypeScale.sp12)
                                    Spacer(Modifier.width(12.dp))
                                    Text(chapter.name, color = TextMain, fontSize = TypeScale.sp12, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.weight(1f))
                                    if (chapter.name.contains(Regex("intro|opening|片头", RegexOption.IGNORE_CASE))) Text("片头", color = TextSub, fontSize = TypeScale.sp10)
                                    if (chapter.name.contains(Regex("credit|ending|片尾|字幕", RegexOption.IGNORE_CASE))) Text("片尾", color = TextSub, fontSize = TypeScale.sp10)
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
                .playerOverlayPadding(end = 36.dp, bottom = 96.dp)
                .background(LuminaColors.SurfacePlayerOverlay, RoundedCornerShape(16.dp))
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Column {
                Text(
                    "${creditsCountdown.remainingSeconds} 秒后播放下一集",
                    color = TextMain, fontSize = TypeScale.sp13, fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "第${ne.indexNumber ?: 0}集 · ${ne.name}",
                    color = TextSub, fontSize = TypeScale.sp11, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FocusSurface(
                        modifier = Modifier.height(34.dp).width(96.dp),
                        corner = 17.dp, scaleTo = 1.04f,
                        onClick = {
                            switchEpisode(ne)
                        },
                    ) { focused ->
                        Box(
                            Modifier.fillMaxSize().background(
                                Accent.copy(alpha = if (focused) 1f else 0.9f), RoundedCornerShape(17.dp)
                            ),
                            contentAlignment = Alignment.Center,
                        ) { Text("立即播放", color = LuminaColors.TextOnAccent, fontSize = TypeScale.sp12, fontWeight = FontWeight.Bold) }
                    }
                    FocusSurface(
                        modifier = Modifier.height(34.dp).width(80.dp),
                        corner = 17.dp, scaleTo = 1.04f,
                        onClick = { cancelCreditsCountdown("cancel-button", allowRestart = false) },
                    ) { focused ->
                        Box(
                            Modifier.fillMaxSize().background(
                                if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceRaised, RoundedCornerShape(17.dp)
                            ),
                            contentAlignment = Alignment.Center,
                        ) { Text("取消", color = TextMain, fontSize = TypeScale.sp12) }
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
                .playerOverlayPadding(end = 36.dp, bottom = 120.dp)
                .height(40.dp).width(130.dp),
            corner = 20.dp,
            onClick = { seekPlayerTo(maxOf(position, introSeconds * 1000L)) },
        ) { focused ->
            Box(
                Modifier.fillMaxSize().background(
                    if (focused) LuminaColors.SurfaceSkipPromptFocused else LuminaColors.SurfaceSkipPrompt, RoundedCornerShape(20.dp)
                ),
                contentAlignment = Alignment.Center,
            ) { Text("跳过片头 »", color = TextMain, fontSize = TypeScale.sp13) }
        }
    }

}
