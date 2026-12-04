package com.lumina.tv.ui.screens.player

import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.glass.GlassRuntime
import com.lumina.tv.ui.theme.glass.liquidGlass

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.GlassPanel
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TypeScale
import kotlinx.coroutines.delay
import com.lumina.tv.ui.screens.*
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
internal fun BoxScope.PlayerPauseIndicator(c: PlayerController) = with(c) {
    val pauseIndicatorAlpha by animateFloatAsState(
        targetValue = if (pauseIndicatorUntil > android.os.SystemClock.elapsedRealtime() && !optionMenu && error == null) 1f else 0f,
        animationSpec = tween(120),
        label = "pauseIndicatorAlpha",
    )

    if (pauseIndicatorAlpha > 0f) {
        Icon(
            imageVector = if (desiredPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
            contentDescription = if (desiredPlaying) "暂停" else "播放",
            tint = LuminaColors.TextPlayerIconPrimary,
            modifier = Modifier.align(Alignment.Center).size(64.dp).alpha(pauseIndicatorAlpha),
        )
    }

}

@Composable
internal fun BoxScope.PlayerSeekOsd(c: PlayerController) = with(c) {
    if (seekHint != null && !optionMenu) {
        Text(
            seekHint.orEmpty(),
            color = Color.White,
            fontSize = TypeScale.sp16,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(bottom = 132.dp)
                .background(LuminaColors.BackgroundScrimStrong, RoundedCornerShape(8.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp),
        )
    }

    AnimatedVisibility(
        visible = speedState.boostActive,
        enter = fadeIn(), exit = fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter),
    ) {
        Text(
            if (speedState.boostActive) "3x 快进中 »»" else seekHint.orEmpty(),
            color = TextMain, fontSize = TypeScale.sp13, fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(top = 24.dp)
                .background(LuminaColors.BackgroundScrimMedium, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }

    // 下一集倒计时卡片
}

@Composable
internal fun BoxScope.PlayerExitPrompt(c: PlayerController) = with(c) {
    if (showExitPrompt) {
        Text(
            "再按一次返回退出播放",
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)
                .background(LuminaColors.SurfacePlayerResume, RoundedCornerShape(18.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            color = TextMain,
            fontSize = TypeScale.sp12,
            maxLines = 1,
        )
    }

}

@Composable
internal fun BoxScope.PlayerVolumeOsd(c: PlayerController) = with(c) {
    AnimatedVisibility(
        visible = volumeOsdVisible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = 32.dp, bottom = 156.dp),
    ) {
        Column(
            Modifier.background(LuminaColors.SurfacePlayerOverlay, RoundedCornerShape(6.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(
                    if (playerVolumePercent == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                    contentDescription = "音量",
                    tint = TextMain,
                    modifier = Modifier.size(20.dp),
                )
                Text("$playerVolumePercent%", color = TextMain, fontSize = TypeScale.sp14, fontWeight = FontWeight.SemiBold)
            }
            Box(Modifier.width(150.dp).height(4.dp).background(LuminaColors.SurfacePlayerProgressTrack, RoundedCornerShape(2.dp))) {
                Box(
                    Modifier.fillMaxWidth(playerVolumePercent / 100f).fillMaxHeight()
                        .background(Accent, RoundedCornerShape(2.dp)),
                )
            }
        }
    }
    if (passthroughPromptVisible) {
        Box(Modifier.fillMaxSize().background(LuminaColors.BackgroundScrimMedium), contentAlignment = Alignment.Center) {
            GlassPanel(Modifier.width(520.dp).liquidGlass(level = GlassRuntime.playbackLevel, shape = RoundedCornerShape(8.dp)), corner = 8.dp, fillColor = Color.Transparent) {
                Text(
                    "当前观测到编码直通路径，音量可能由电视/功放控制；按 OK 尝试其他输出策略",
                    Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                    color = TextMain,
                    fontSize = TypeScale.sp16,
                )
            }
        }
    }
    audioDecodeNotice?.let { notice ->
        Text(notice, Modifier.align(Alignment.BottomEnd).playerOverlayPadding(bottom = 24.dp).background(LuminaColors.SurfacePlayerNotice, RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp), color = TextMain, fontSize = TypeScale.sp11)
        LaunchedEffect(notice) { delay(3_000); audioDecodeNotice = null }
    }
}

@Composable
internal fun OsdIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    requester: FocusRequester,
    left: FocusRequester,
    right: FocusRequester,
    play: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    FocusSurface(
        modifier = Modifier.size(36.dp).focusRequester(requester).focusProperties {
            this.left = left
            this.right = right
            up = play
            down = play
        },
        corner = 6.dp,
        scaleTo = 1.15f,
        onFocusChanged = onFocusChanged,
        onClick = onClick,
    ) { focused ->
        Box(
            Modifier.fillMaxSize()
                .background(if (focused) LuminaColors.SurfacePlayerFocusedFill else LuminaColors.SurfaceControlBackgroundRaised, RoundedCornerShape(6.dp))
                .then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = description,
                tint = if (focused) LuminaColors.TextPlayerOnFocused else TextMain,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}
