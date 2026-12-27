package com.lumina.tv.data

import kotlin.math.roundToInt

/** Server raster limits in pixels. The home Hero uses the viewport up to its memory cap. */
object ImageSizes {
    const val THUMB_HEIGHT = 200
    const val POSTER_HEIGHT = 480
    const val HERO_MAX_WIDTH = 2560
    const val HERO_MAX_HEIGHT = 1440
    const val LIBRARY_HEIGHT = 360
    const val BACKDROP_HEIGHT = 720

    fun widthForHeight(height: Int, widthToHeight: Float): Int =
        (height * widthToHeight).roundToInt().coerceAtLeast(1)
}
