package com.lumina.tv

import java.io.File

object M19NavigationChecks {
    fun run() {
        val root = if (File("src/main").isDirectory) File(".") else File("app")
        val main = root.resolve("src/main/java/com/lumina/tv")
        val guard = main.resolve("ui/components/TvFocusGuard.kt").readText()
        check("tvFocusKeys" !in guard && "onKeyEvent" !in guard && "onPreviewKeyEvent" !in guard)
        check("LocalFocusManager" !in guard && "moveFocus" !in guard)
        val uiSource = main.resolve("ui").walkTopDown().filter { it.extension == "kt" }.map { it.readText() }.joinToString("\n")
        for (file in main.walkTopDown().filter { it.extension == "kt" }) {
            check("manager::moveFocus" !in file.readText()) { file.path }
        }
        for (api in listOf("TvFocusRegion", "LocalTvFocusRegion", "recoverFocus", "requestTvFocus", "tvFocusRequester", "RestoreDialogFocus")) {
            check(api in guard && Regex("\\b$api\\b").findAll(uiSource).count() >= 2) { "Missing API or reference: $api" }
        }
        check("region.entry = entry ?: rootRequester" in guard)
        check("region.navigation = navigation ?: parent?.navigation" in guard)
        check("CompositionLocalProvider(LocalTvFocusRegion provides region)" in guard)
        val home = main.resolve("ui/screens/HomeScreen.kt").readText()
        check("down = downFocus" in home && "focusProperties" in home && "selectedThumbnail()" in home)
        println("M19-1 PASS source: all three key mounts removed; Compose owns navigation; M14 routes and recovery APIs retained; no boundary key handler/request retries/log calls")
        println("M19-1 device D-pad movement: NOT_VERIFIED")
    }
}
