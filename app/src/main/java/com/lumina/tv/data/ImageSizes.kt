package com.lumina.tv.data

import kotlin.math.roundToInt

/** Server raster heights in pixels, independent of layout dp and device density. */
object ImageSizes {
    const val THUMB_HEIGHT = 200
    const val POSTER_HEIGHT = 480
    const val HERO_HEIGHT = 720
    const val LIBRARY_HEIGHT = 360
    const val BACKDROP_HEIGHT = 720

    fun widthForHeight(height: Int, widthToHeight: Float): Int =
        (height * widthToHeight).roundToInt().coerceAtLeast(1)
}
