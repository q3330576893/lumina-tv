package com.lumina.tv.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.lumina.tv.ui.components.GlassPanel
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.TvSafeArea

/** Root sibling of the scrolling content. No input or focus nodes; dialogs keep their own window. */
@Composable
internal fun DetailHintOverlay(summary: String?, anchorInRoot: Rect?, visible: Boolean) {
    var root by remember { mutableStateOf<Rect?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize().zIndex(1f).clearAndSetSemantics { }
        .onGloballyPositioned { root = it.boundsInRoot() }) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val textSize = summary?.let { measurer.measure(it, style = LuminaType.Body, maxLines = 1).size }
        val safeWidth = (maxWidth - TvSafeArea.Horizontal * 2).coerceAtLeast(0.dp)
        val width = with(density) { minOf((textSize?.width ?: 0).toDp() + LuminaSpacing.Md * 2, safeWidth) }
        val height = with(density) { (textSize?.height ?: 0).toDp() + LuminaSpacing.Sm * 2 }
        val origin = root
        val anchor = if (origin != null) anchorInRoot?.translate(-origin.topLeft) else null
        val position = with(density) {
            anchor?.let {
                detailHintOffset(it, constraints.maxWidth, constraints.maxHeight, width.roundToPx(), height.roundToPx(),
                    TvSafeArea.Horizontal.roundToPx(), TvSafeArea.Vertical.roundToPx(), LuminaSpacing.Md.roundToPx())
            }
        }
        if (position != null && summary != null) key(summary) {
            // New metadata gets a fresh entry transition; an outgoing hint never retains old text.
            val transition = remember { MutableTransitionState(false) }
            transition.targetState = visible
            AnimatedVisibility(
                visibleState = transition,
                modifier = Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset { position }.size(width, height),
                enter = fadeIn(tween(180)), exit = fadeOut(tween(120)),
            ) {
                GlassPanel(Modifier.fillMaxSize(), corner = LuminaRadius.Sm) {
                    Text(if (visible) summary else "", modifier = Modifier.align(Alignment.Center).padding(horizontal = LuminaSpacing.Md),
                        style = LuminaType.Body, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
