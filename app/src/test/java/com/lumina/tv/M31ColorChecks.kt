package com.lumina.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.lumina.tv.ui.theme.LuminaColors

/** Original ARGB integers from the ten M31 audit sample sites, including exact alpha bytes. */
object M31ColorChecks {
    private data class Sample(val site: String, val actual: Color, val expectedArgb: Int)

    fun run() {
        val samples = listOf(
            Sample("DetailScreen.kt:1127", LuminaColors.BackgroundScrimLight, 0x33000000),
            Sample("DetailScreen.kt:1466", LuminaColors.SurfaceSeasonFocused, 0x2AFFFFFF),
            Sample("DetailScreen.kt:2034", LuminaColors.BorderMediaCard, 0x29FFFFFF),
            Sample("PlayerErrorState.kt:43", LuminaColors.StateWarning, 0xFFFFD28A.toInt()),
            Sample("PlayerProgressBar.kt:66", LuminaColors.SurfacePlayerTimeLabel, 0xAA070A12.toInt()),
            Sample("PlayerOptionsMenu.kt:238", LuminaColors.TextPlayerOptionFocused, 0xFF101722.toInt()),
            Sample("LoginScreen.kt:822", LuminaColors.SurfaceLoginDialog, 0xF20C0E16.toInt()),
            Sample("LoginScreen.kt:892", LuminaColors.StateLoginButtonFocusedEnd, 0xFF5F4BE0.toInt()),
            Sample("HomeScreen.kt:1648", LuminaColors.DividerMenu, 0x30FFFFFF),
            Sample("HomeScreen.kt:2677", LuminaColors.SurfaceSkeleton, 0xFF18202D.toInt()),
        )
        for ((site, actual, expectedArgb) in samples) {
            val actualArgb = actual.toArgb()
            check(actualArgb == expectedArgb) {
                "$site ARGB changed: expected=${expectedArgb.toUInt().toString(16)} actual=${actualArgb.toUInt().toString(16)}"
            }
            println("M31B ARGB PASS $site value=0x${actualArgb.toUInt().toString(16).uppercase().padStart(8, '0')}")
        }
        println("M31B COLOR PASS samples=${samples.size} ARGB integers unchanged")
    }
}
