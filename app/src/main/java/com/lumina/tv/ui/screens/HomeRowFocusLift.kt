package com.lumina.tv.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import com.lumina.tv.ui.theme.enterSpring

internal object HomeRowLiftSpec {
    val Lift = 12.dp

    fun rowLift(hasFocus: Boolean, density: Density): Float = with(density) {
        if (hasFocus) -Lift.toPx() else 0f
    }
}

/** One focus group owns the section title and every card, including off-center cards. */
@Composable
internal fun Modifier.homeRowFocusLift(onRowFocusChanged: ((Boolean) -> Unit)? = null): Modifier {
    var rowHasFocus by remember { mutableStateOf(false) }
    val rowLift by animateFloatAsState(
        targetValue = HomeRowLiftSpec.rowLift(rowHasFocus, LocalDensity.current),
        animationSpec = enterSpring(),
        label = "rowFocusLift",
    )
    return this
        .onFocusChanged {
            rowHasFocus = it.hasFocus
            onRowFocusChanged?.invoke(it.hasFocus)
        }
        .focusGroup()
        .graphicsLayer {
            // Drop the outgoing row immediately: two sections must never stay lifted together.
            translationY = if (rowHasFocus) rowLift else 0f
        }
}

/**
 * Pair with LazyRow contentPadding(top/bottom = Lift). Enlarge its clipping viewport, then
 * subtract the added space from measurement and placement so 1.24.34's idle geometry is exact.
 * The section layer moves the title, cards AND this padded viewport together; card scale/lift
 * therefore keeps its own clearance instead of consuming the row's 12dp translation twice.
 */
internal fun Modifier.homeRowLiftSpace(): Modifier = layout { measurable, constraints ->
    val padding = HomeRowLiftSpec.Lift.roundToPx()
    val placeable = measurable.measure(constraints.offset(vertical = padding * 2))
    layout(placeable.width, placeable.height - padding * 2) {
        placeable.placeRelative(0, -padding)
    }
}
