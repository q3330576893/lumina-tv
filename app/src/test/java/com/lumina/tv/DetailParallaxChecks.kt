package com.lumina.tv

import com.lumina.tv.ui.components.detailHeroParallaxEnabled
import java.io.File

internal object DetailParallaxChecks {
    fun run() {
        for (mask in 0..15) {
            check(detailHeroParallaxEnabled(mask and 1 != 0, mask and 2 != 0, mask and 4 != 0, mask and 8 != 0) == (mask == 15))
        }
        val detail = File("src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt").readText()
        check("if (heroParallaxEnabled && ev.type == KeyEventType.KeyDown)" in detail)
        check("parallaxEnabled = heroParallaxEnabled" in detail)
        val drift = File("src/main/java/com/lumina/tv/ui/components/DetailHeroParallax.kt").readText()
        check("if (!enabled) return" in drift)
        check("onDispose { drift.setEnabled(false) }" in drift)
        check("horizontal?.cancel()" in drift && "vertical?.cancel()" in drift)
    }
}
