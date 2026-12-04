package com.lumina.tv.ui.screens.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.components.mediaImagePlaceholder
import coil.compose.AsyncImage
import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.TypeScale
import com.lumina.tv.ui.screens.*
import androidx.compose.foundation.layout.ColumnScope

@Composable
internal fun ColumnScope.PlayerProgressBar(c: PlayerController) = with(c) {
    val item = this.item
    val exo = media3Player
    val frame = previewFrame
    val target = previewTargetMs
    if (canShowTrickplay && frame != null && target != null) {
        BoxWithConstraints(Modifier.fillMaxWidth().height(100.dp)) {
            val previewWidth = 160.dp
            val x = (maxWidth * (target.toFloat() / duration).coerceIn(0f, 1f) - previewWidth / 2)
                .coerceIn(0.dp, (maxWidth - previewWidth).coerceAtLeast(0.dp))
            Box(
                Modifier.offset(x = x).width(previewWidth).height(90.dp)
                    .background(LuminaColors.SurfacePlayerOverlay, RoundedCornerShape(6.dp)),
            ) {
                AsyncImage(
                    model = frame,
                    placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onError = {
                        previewDisabled = true
                        previewFrame = null
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                Text(
                    formatTime(target),
                    color = TextMain,
                    fontSize = TypeScale.sp11,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(LuminaColors.SurfacePlayerTimeLabel).padding(vertical = 3.dp),
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
    }
    if (item.seriesId != null && item.indexNumber != null) {
        Text(
            "第 ${item.indexNumber} 集",
            color = Color.White.copy(alpha = 0.85f),
            fontSize = TypeScale.sp18,
            maxLines = 1,
            modifier = Modifier.padding(bottom = 6.dp),
        )
    }
    val bufferedPlayerMsForBar = if (activeEngine == "media3") {
        exo?.bufferedPosition?.takeIf { it >= 0L } ?: -1L
    } else {
        mpvState.bufferedPositionMs?.takeIf { it > 0L } ?: -1L
    }
    val bufferedMsForBar = bufferedPlayerMsForBar.takeIf { it >= 0L }?.let {
        currentTarget?.playerToContentPositionMs(it)
    } ?: -1L
    SeekBar(
        position = position,
        duration = duration,
        focusRequester = seekBarFocus,
        upFocus = playFocus,
        stepMs = seekStepMs,
        onFocusedChange = {
            if (!it) endSeekHold(seekPreviewDir)
            controlHasFocus = it
        },
        onSeekHold = { dir, repeat -> beginSeekHold(dir, repeat) },
        onSeekRelease = { dir -> endSeekHold(dir) },
        bufferedMs = bufferedMsForBar,
        chapters = chapters,
        previewTargetMs = seekPreviewTargetMs,
    )
    Spacer(Modifier.height(4.dp))
    if (duration > 0L) {
        Row {
            Text(formatTime(position), color = TextSub, fontSize = TypeScale.sp14)
            Spacer(Modifier.weight(1f))
            Text(
                "-" + formatTime((duration - position).coerceAtLeast(0L)),
                color = TextSub,
                fontSize = TypeScale.sp14,
            )
        }
    } else {
        Text("直播", color = TextSub, fontSize = TypeScale.sp14)
    }
}
