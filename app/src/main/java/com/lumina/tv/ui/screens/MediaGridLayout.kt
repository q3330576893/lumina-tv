package com.lumina.tv.ui.screens

import androidx.compose.ui.unit.Dp

/** The inset already includes the safe area; keep the grid's column count and spacing. */
internal fun mediaGridCardWidth(maxWidth: Dp, columns: Int, horizontalInset: Dp, spacing: Dp): Dp =
    (maxWidth - horizontalInset * 2 - spacing * (columns - 1)) / columns
