package com.lumina.tv

import com.lumina.tv.ui.theme.LuminaType
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSize
import java.io.File

object M19SortChecks {
    fun run() {
        val root = if (File("src/main").isDirectory) File(".") else File("app")
        val home = root.resolve("src/main/java/com/lumina/tv/ui/screens/HomeScreen.kt").readText()
        val click = home.indexOf("onClick = { sortMenuOpen = true }")
        check(click >= 0)
        val start = home.lastIndexOf("FocusSurface(", click)
        val end = home.indexOf("CompositionLocalProvider(LocalBringIntoViewSpec provides menuFocusScroll)", click)
        val sort = home.substring(start, end)
        check(Regex("\\bText\\(").findAll(sort).count() == 1)
        check("\"排序 · \${SORT_LABELS[librarySort] ?: \"默认\"}\"" in sort)
        check("if (gridRefreshing) \" · 刷新中\" else \"\"" in sort)
        check("heightIn(min = LuminaSize.ButtonHeight, max = LuminaSize.ButtonHeight)" in sort && LuminaSize.ButtonHeight == 40.dp)
        check("fontSize = LuminaType.BodySmall.fontSize" in sort && LuminaType.BodySmall.fontSize.value == 13f && "maxLines = 1" in sort && "overflow = TextOverflow.Ellipsis" in sort)
        check("corner = LuminaRadius.Xl, scaleTo = 1.03f" in sort && "width(LuminaSize.LibrarySortButtonWidth)" in sort && LuminaRadius.Xl == 20.dp && LuminaSize.LibrarySortButtonWidth == 112.dp)
        println("M19-4 PASS source: one Text, refresh suffix, 13sp, 40dp min/max, 20dp corner; existing width and focus scale retained")
        println("M19-4 device screenshot/measured button bounds: NOT_VERIFIED")
    }
}
