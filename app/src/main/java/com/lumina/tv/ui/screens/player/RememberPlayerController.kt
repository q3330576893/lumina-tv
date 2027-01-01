package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.PlaybackStartIntent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.media3.common.Player
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.MediaItem
import kotlinx.coroutines.CoroutineExceptionHandler

@Composable
internal fun rememberPlayerController(
    item: MediaItem,
    initialSourceId: String?,
    startIntent: PlaybackStartIntent,
    onBack: () -> Unit,
    onPlayNext: ((MediaItem) -> Unit)?,
): PlayerController {
    val context = LocalContext.current
    val client = AppRuntime.client
    val inputMode = LocalInputModeManager.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val playerExceptionHandler = remember { CoroutineExceptionHandler { _, error -> com.lumina.tv.diag.SystemLog.error("PLAYER_COROUTINE_FAILURE", error) } }
    val scope = rememberCoroutineScope { playerExceptionHandler }
    val c = remember(item.id, client, context, scope, inputMode, lifecycleOwner) {
        PlayerController(context, client, item, scope, initialSourceId, startIntent, onBack, onPlayNext, inputMode, lifecycleOwner)
    }
    c.updateInputs(item, initialSourceId, onBack, onPlayNext)
    PlayerPreparationEffects(c)
    PlayerSourceEffects(c)
    PlayerMedia3ListenerEffect(c)
    PlayerMedia3AnalyticsEffects(c)
    PlayerPlaybackEffects(c)
    PlayerOverlayEffects(c)
    return c
}
