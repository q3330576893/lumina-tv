package com.lumina.tv

import java.io.File

/** Source wiring assertions cover the production units extracted from PlayerScreen. */
internal fun playerScreenSource(): String = cachedPlayerScreenSource

private val cachedPlayerScreenSource: String by lazy {
    val root = if (File("src/main").isDirectory) File("src/main/java/com/lumina/tv/ui/screens")
        else File("app/src/main/java/com/lumina/tv/ui/screens")
    val units = listOf(
        "player/PlayerController.kt",
        "player/PlayerControllerMedia3.kt",
        "player/PlayerControllerErika.kt",
        "player/PlayerControllerDiagnostics.kt",
        "player/PlayerControllerTimeline.kt",
        "player/PlayerControllerRecovery.kt",
        "player/PlayerControllerFirstFrame.kt",
        "player/PlayerControllerSource.kt",
        "player/PlayerControllerInput.kt",
        "player/RememberPlayerController.kt",
        "player/PlayerPreparationEffects.kt",
        "player/PlayerSourceEffects.kt",
        "player/PlayerMedia3ListenerEffect.kt",
        "player/PlayerMedia3AnalyticsEffects.kt",
        "player/PlayerPlaybackEffects.kt",
        "player/PlayerOverlayEffects.kt",
        "player/PlayerScreen.kt",
        "player/PlayerSurface.kt",
        "player/PlayerLoadingState.kt",
        "player/PlayerOsd.kt",
        "player/PlayerErrorState.kt",
        "player/PlayerEpisodePrompts.kt",
        "player/PlayerControlsOverlay.kt",
        "player/PlayerQuickPanel.kt",
        "player/PlayerTrackMenus.kt",
        "player/PlayerOptionsMenu.kt",
        "player/PlayerProgressBar.kt",
        "PlayerSupport.kt",
    )
    units.joinToString("\n") { root.resolve(it).readText().replace("\r\n", "\n") }
}
