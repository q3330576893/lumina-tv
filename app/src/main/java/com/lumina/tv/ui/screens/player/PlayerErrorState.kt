package com.lumina.tv.ui.screens.player

import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.glass.GlassRuntime
import com.lumina.tv.ui.theme.glass.liquidGlass

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.chooseSimilar
import com.lumina.tv.data.toSourceOption
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.GlassPanel
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.screens.*
import androidx.compose.foundation.layout.BoxScope

@Composable
internal fun BoxScope.PlayerErrorState(c: PlayerController) = with(c) {
    val item = this.item
    playbackStatusNotice?.let { notice ->
        Text(
            notice,
            color = LuminaColors.StateWarning,
            fontSize = LuminaType.Label.fontSize,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = LuminaSpacing.PlayerNoticeBottom)
                .background(LuminaColors.SurfacePlayerNotice, RoundedCornerShape(LuminaRadius.Badge))
                .padding(horizontal = LuminaSpacing.Md, vertical = LuminaSpacing.Notice),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }

    mpvState.audioSilentCodec?.let { codec ->
        Text(
            "当前音轨无音频输出（$codec），按菜单可切换其他音轨",
            color = LuminaColors.StateWarning,
            fontSize = LuminaType.Label.fontSize,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = LuminaSpacing.PlayerSeekBottom)
                .background(LuminaColors.SurfacePlayerNotice, RoundedCornerShape(LuminaRadius.Badge))
                .padding(horizontal = LuminaSpacing.Md, vertical = LuminaSpacing.Notice),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }

    error?.let {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(it, color = LuminaColors.StateError, fontSize = LuminaType.Body.fontSize, modifier = Modifier.padding(horizontal = LuminaSpacing.PageInset))
            if (bufferingTimedOut || error != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact)) {
                FocusSurface(Modifier.width(LuminaSize.PlayerRecoveryWidth).height(LuminaSize.ButtonHeight), corner = LuminaRadius.Xl, onClick = {
                    error = null
                    playbackStatusNotice = null
                    beginManualAttempt()
                    requestPlaybackReload(sessionGeneration)
                }) { focused ->
                    Box(Modifier.fillMaxSize().background(if (focused) Accent.copy(alpha = .9f) else LuminaColors.SurfaceControlBackgroundRaised, RoundedCornerShape(LuminaRadius.Xl)), contentAlignment = Alignment.Center) {
                        Text("重试", color = if (focused) LuminaColors.TextOnAccent else TextMain, fontSize = LuminaType.Label.fontSize)
                    }
                }
                if (mediaSources.size > 1) {
                    FocusSurface(Modifier.width(LuminaSize.PlayerRecoveryWidth).height(LuminaSize.ButtonHeight), corner = LuminaRadius.Xl, onClick = {
                        val current = mediaSources.firstOrNull { it.id == currentSourceId } ?: playbackSource
                        val candidates = mediaSources.mapIndexed { index, source -> source.toSourceOption(index) }
                            .filter { it.id != currentSourceId }
                        val currentOption = current?.toSourceOption(mediaSources.indexOfFirst { it.id == current.id }.coerceAtLeast(0))
                        val nextId = currentOption?.let { chooseSimilar(candidates, it).id }
                        val next = mediaSources.firstOrNull { it.id == nextId }
                        if (next != null) {
                            currentSourceId = next.id
                            enginePinned = null
                            audioRecoveryTrack = null
                            audioRecoverySourceId = null
                            AppRuntime.prefs?.rememberSource(item.id, next.id)
                            playbackSource = next
                            forceDirectNext = false
                            directFallbackTried = false
                            transcodeFallbackTried = false
                            triedSources = emptySet()
                            reloadForceTranscode = false
                            error = null
                            requestPlaybackReload(sessionGeneration)
                        }
                    }) { focused ->
                        Box(Modifier.fillMaxSize().background(if (focused) Accent.copy(alpha = .9f) else LuminaColors.SurfaceControlBackgroundRaised, RoundedCornerShape(LuminaRadius.Xl)), contentAlignment = Alignment.Center) {
                            Text("换源", color = if (focused) LuminaColors.TextOnAccent else TextMain, fontSize = LuminaType.Label.fontSize)
                        }
                    }
                }
                if (bufferingTimedOut) {
                Spacer(Modifier.height(LuminaSpacing.Md))
                FocusSurface(Modifier.width(LuminaSize.PlayerFallbackButtonWidth).height(LuminaSize.ButtonHeight), corner = LuminaRadius.Xl, onClick = {
                    bufferingTimedOut = false
                    reloadForceTranscode = true
                    requestPlaybackReload(sessionGeneration)
                }) { focused ->
                    Box(Modifier.fillMaxSize().background(if (focused) Accent.copy(alpha = .9f) else LuminaColors.SurfaceControlBackgroundRaised, RoundedCornerShape(LuminaRadius.Xl)), contentAlignment = Alignment.Center) {
                        Text("立即切换转码", color = if (focused) LuminaColors.TextOnAccent else TextMain, fontSize = LuminaType.Label.fontSize)
                    }
                }
                }
                FocusSurface(Modifier.width(LuminaSize.DiagnosticButtonWidth).height(LuminaSize.ButtonHeight), corner = LuminaRadius.Xl, onClick = { showDiagExport = true }) { focused ->
                    Box(Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceControlBackgroundRaised, RoundedCornerShape(LuminaRadius.Xl)), contentAlignment = Alignment.Center) {
                        Text("导出诊断包", color = if (focused) Accent else TextMain, fontSize = LuminaType.Label.fontSize)
                    }
                }
                }
            }
        }
    }

}

@Composable
internal fun PlayerMpvConfirmation(c: PlayerController) = with(c) {
    if (showMpvConfirm) {
        Box(Modifier.fillMaxSize().background(LuminaColors.BackgroundScrimStrong), contentAlignment = Alignment.Center) {
            // M33C 保留 18.dp：保留 M30 调用参数，包括其中的圆角字面量。
            GlassPanel(Modifier.width(LuminaSize.CompactDialogWidth).liquidGlass(level = GlassRuntime.playbackLevel, shape = RoundedCornerShape(18.dp)), corner = LuminaRadius.Poster, fillColor = Color.Transparent) {
                Column(Modifier.padding(LuminaSpacing.Xxl), verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Lg)) {
                    Text("Media3 无法播放该片，是否尝试 mpv 内核？", color = TextMain, fontSize = LuminaType.ActionTitle.fontSize)
                    Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Md)) {
                        FocusSurface(Modifier.width(LuminaSize.PlayerConfirmationWidth).height(LuminaSize.DialogButtonHeight), corner = LuminaRadius.Control, onClick = {
                            engineSwitchTrace.add("user-confirmed-mpv")
                            showMpvConfirm = false
                            beginManualAttempt()
                            enginePinned = "mpv"
                            reloadForceTranscode = false
                            requestPlaybackReload(sessionGeneration)
                        }) { focused ->
                            Box(Modifier.fillMaxSize().background(if (focused) Accent else LuminaColors.SurfaceControlBackgroundRaised, RoundedCornerShape(LuminaRadius.Control)), contentAlignment = Alignment.Center) {
                                Text("尝试", color = if (focused) LuminaColors.TextOnAccent else TextMain)
                            }
                        }
                        FocusSurface(Modifier.width(LuminaSize.PlayerConfirmationWidth).height(LuminaSize.DialogButtonHeight), corner = LuminaRadius.Control, onClick = {
                            engineSwitchTrace.add("user-declined-mpv")
                            showMpvConfirm = false
                            reportError("Media3 播放失败。可导出诊断包或手动切换播放内核。")
                        }) { focused ->
                            Box(Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceSubtle, RoundedCornerShape(LuminaRadius.Control)), contentAlignment = Alignment.Center) {
                                Text("取消", color = TextMain)
                            }
                        }
                    }
                }
            }
        }
    }
}
