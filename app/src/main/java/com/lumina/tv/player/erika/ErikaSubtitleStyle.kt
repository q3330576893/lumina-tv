package com.lumina.tv.player.erika

internal fun subtitleBackgroundArgb(enabled: Boolean): Int = if (enabled) 0x80000000.toInt() else 0

// Match PlayerSurface's base fraction within Erika v0.3.9's pixel limits.
internal fun erikaSubtitleFontSize(surfaceHeightPx: Int): Double =
    (surfaceHeightPx * 0.0533).coerceIn(8.0, 400.0)

internal data class ErikaSubtitleSettings(
    val color: Int = android.graphics.Color.WHITE,
    val outline: Boolean = true,
    val bottomFraction: Float = 0.08f,
    val background: Boolean = false,
    val scale: Float = 1f,
) {
    fun forSurface(height: Int): ErikaSubtitleStyle? =
        if (height > 0) ErikaSubtitleStyle(this, height) else null
}

// The presenter applies the user's scale separately via set_subtitle_scale.
internal class ErikaSubtitleStyle(settings: ErikaSubtitleSettings, height: Int) {
    // ASS border style 3 uses the outline color for the text box.
    val outlineColorRgba = if (settings.background) subtitleBackgroundArgb(true) ushr 24 else 0xff
    val primaryColorRgba = (settings.color shl 8) or (settings.color ushr 24)
    val fontSize = erikaSubtitleFontSize(height)
    val outlineWidth = if (settings.outline || settings.background) (height * 0.0022).coerceIn(1.5, 5.0) else 0.0
    val borderStyle = if (settings.background) 3 else 1
    val marginVertical = (height * settings.bottomFraction.coerceIn(0f, 0.5f)).toInt()
    val marginHorizontal = (height / 30).coerceAtLeast(24)
    // FONT_SIZE_FIELDS, COLORS, BORDER, ALIGNMENT, MARGINS
    val overrideMask = (1 shl 2) or (1 shl 4) or (1 shl 6) or (1 shl 7) or (1 shl 8)
}
