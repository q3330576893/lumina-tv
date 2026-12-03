package com.lumina.tv

import java.io.File

/** Source wiring assertions cover the production units extracted from PlayerScreen. */
internal fun playerScreenSource(): String {
    val root = if (File("src/main").isDirectory) File("src/main/java/com/lumina/tv/ui/screens")
        else File("app/src/main/java/com/lumina/tv/ui/screens")
    val units = listOf(
        "player/PlayerController.kt",
        "player/RememberPlayerController.kt",
        "player/PlayerPreparationEffects.kt",
        "player/PlayerSourceEffects.kt",
        "player/PlayerMedia3ListenerEffect.kt",
        "player/PlayerMedia3AnalyticsEffects.kt",
        "player/PlayerPlaybackEffects.kt",
        "player/PlayerOverlayEffects.kt",
        "PlayerScreen.kt",
        "PlayerSupport.kt",
        "PlayerOsdSupport.kt",
    )
    return units.joinToString("\n") { root.resolve(it).readText().replace("\r\n", "\n") }
}
