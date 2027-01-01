package com.lumina.tv

import java.io.File

internal object SettingsRailScrollChecks {
    fun run() {
        val source = File("src/main/java/com/lumina/tv/ui/screens/settings/SettingsScreen.kt").readText()
            .substringAfter("private fun SettingsCategoryRail(").substringBefore("internal val LocalSettingsRestore")
        check(".verticalScroll(scrollState)" in source)
        check("if (selected) bringIntoView.bringIntoView()" in source)
        check("if (it.isFocused) scope.launch { bringIntoView.bringIntoView() }" in source)
        check(".focusProperties { if (category == selectedCategory) right = contentRequester }" in source)
        check("SettingsCategory.entries.forEach" in source)
        // No fixed-height parent clips the final category; wide layouts keep the rail width.
        check("Modifier.width(railWidth).fillMaxHeight()" in source)
    }
}
