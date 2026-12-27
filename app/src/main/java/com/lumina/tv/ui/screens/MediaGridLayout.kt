package com.lumina.tv.ui.screens

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Fit 113dp library posters with gaps only between cards, keeping at least four columns. */
internal fun libraryGridColumnCount(maxWidth: Dp, horizontalInset: Dp, spacing: Dp): Int =
    ((maxWidth - horizontalInset * 2 + spacing) / (113.dp + spacing)).toInt().coerceAtLeast(4)

/** The inset already includes the safe area; keep the grid's column count and spacing. */
internal fun mediaGridCardWidth(maxWidth: Dp, columns: Int, horizontalInset: Dp, spacing: Dp): Dp =
    (maxWidth - horizontalInset * 2 - spacing * (columns - 1)) / columns
