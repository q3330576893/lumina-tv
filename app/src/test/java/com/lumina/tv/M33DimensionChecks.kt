package com.lumina.tv

import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaStroke

/** The 15 audited samples retain their original values across all five targets. */
internal object M33DimensionChecks {
    fun run() {
        // DetailScreen: spacing, radius, stroke.
        check(LuminaSpacing.Content == 14.dp)
        check(LuminaRadius.Md == 12.dp)
        check(LuminaStroke.Thick == 2.dp)

        // HomeScreen: spacing, size, stroke.
        check(LuminaSpacing.HomeContentTop == 76.dp)
        check(LuminaSize.LargeMenuRowHeight == 56.dp)
        check(LuminaStroke.Thin == 1.dp)

        // Player controls, episode prompt and loading indicator: size, radius, stroke.
        check(LuminaSize.PlayerLogoWidth == 320.dp)
        check(LuminaRadius.Xl == 20.dp)
        check(LuminaStroke.Loading == 2.5.dp)

        // LoginScreen: spacing, size, radius.
        check(LuminaSpacing.LoginSection == 26.dp)
        check(LuminaSize.DialogMaxWidth == 560.dp)
        check(LuminaRadius.Panel == 26.dp)

        // PlayerOptionsMenu: size, radius, stroke.
        check(LuminaSize.PlayerMenuWidth == 680.dp)
        check(LuminaRadius.Dialog == 22.dp)
        check(LuminaStroke.Thick == 2.dp)
        println("M33C PASS 15 audited dimension values unchanged; targets=5 categories=4")
    }
}
