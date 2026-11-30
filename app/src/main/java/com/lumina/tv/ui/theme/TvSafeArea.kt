package com.lumina.tv.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Page content insets; full-bleed artwork and video keep their original bounds. */
object TvSafeArea {
    val Horizontal = 48.dp
    val Vertical = 27.dp

    fun horizontal(existing: Dp = 0.dp): Dp = maxOf(existing, Horizontal)
    fun vertical(existing: Dp = 0.dp): Dp = maxOf(existing, Vertical)
}
