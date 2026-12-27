package com.lumina.tv.ui.screens.player

import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaStroke
import com.lumina.tv.ui.theme.LuminaColors

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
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
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.theme.TextMain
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
            modifier = Modifier.align(Alignment.Center).size(LuminaSize.IconPlaybackOsd).alpha(pauseIndicatorAlpha),
        )
    }

}

@Composable
internal fun BoxScope.PlayerSeekOsd(c: PlayerController) = with(c) {
    if (seekHint != null && !optionMenu) {
        Text(
            seekHint.orEmpty(),
            color = Color.White,
            fontSize = LuminaType.Title.fontSize,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.align(Alignment.BottomCenter)
                .padding(bottom = LuminaSpacing.PlayerSeekBottom)
                .background(LuminaColors.BackgroundScrimStrong, RoundedCornerShape(LuminaRadius.Sm))
                .padding(horizontal = LuminaSpacing.Content, vertical = LuminaSpacing.Notice),
        )
    }

    AnimatedVisibility(
        visible = speedState.boostActive,
        enter = fadeIn(), exit = fadeOut(),
        modifier = Modifier.align(Alignment.TopCenter),
    ) {
        Text(
            if (speedState.boostActive) "3x 快进中 »»" else seekHint.orEmpty(),
            color = TextMain, fontSize = LuminaType.BodySmall.fontSize, fontWeight = FontWeight.Bold,
            modifier = Modifier
                .padding(top = LuminaSpacing.Xxl)
                .background(LuminaColors.BackgroundScrimMedium, RoundedCornerShape(LuminaRadius.Lg))
                .padding(horizontal = LuminaSpacing.Lg, vertical = LuminaSpacing.Sm),
        )
    }

    // 下一集倒计时卡片
}

@Composable
internal fun BoxScope.PlayerExitPrompt(c: PlayerController) = with(c) {
    if (showExitPrompt) {
        Text(
            "再按一次返回退出播放",
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = LuminaSpacing.Xxxl)
                .background(LuminaColors.SurfacePlayerResume, RoundedCornerShape(LuminaRadius.Poster))
                .padding(horizontal = LuminaSpacing.Content, vertical = LuminaSpacing.Sm),
            color = TextMain,
            fontSize = LuminaType.Label.fontSize,
            maxLines = 1,
        )
    }

}

@Composable
internal fun BoxScope.PlayerAudioDecodeNotice(c: PlayerController) = with(c) {
    audioDecodeNotice?.let { notice ->
        Text(notice, Modifier.align(Alignment.BottomEnd).playerOverlayPadding(bottom = LuminaSpacing.Xxl).background(LuminaColors.SurfacePlayerNotice, RoundedCornerShape(LuminaRadius.Sm)).padding(horizontal = LuminaSpacing.Md, vertical = LuminaSpacing.Sm), color = TextMain, fontSize = LuminaType.Label.fontSize)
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
        modifier = Modifier.size(LuminaSize.IconButtonSm).focusRequester(requester).focusProperties {
            this.left = left
            this.right = right
            up = play
            down = play
        },
        corner = LuminaRadius.Badge,
        scaleTo = 1.15f,
        onFocusChanged = onFocusChanged,
        onClick = onClick,
    ) { focused ->
        Box(
            Modifier.fillMaxSize()
                .background(if (focused) LuminaColors.SurfacePlayerFocusedFill else LuminaColors.SurfaceControlBackgroundRaised, RoundedCornerShape(LuminaRadius.Badge))
                .then(if (focused) Modifier.border(LuminaStroke.Thick, Color.White, RoundedCornerShape(LuminaRadius.Badge)) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = description,
                tint = if (focused) LuminaColors.TextPlayerOnFocused else TextMain,
                modifier = Modifier.size(LuminaSize.IconAction),
            )
        }
    }
}
