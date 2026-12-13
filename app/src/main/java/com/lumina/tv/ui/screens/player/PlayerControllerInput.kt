package com.lumina.tv.ui.screens.player

import com.lumina.tv.ui.components.requestTvFocus
import com.lumina.tv.data.PlaybackStartIntent
import com.lumina.tv.player.PendingSeekConfirmation
import com.lumina.tv.player.SeekConfirmation
import com.lumina.tv.player.HiddenPlaybackEvent
import com.lumina.tv.player.HiddenPlaybackAction
import com.lumina.tv.player.reduceHiddenPlaybackInput
import com.lumina.tv.player.hiddenTouchEnabled
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.key
import com.lumina.tv.AppRuntime
import com.lumina.tv.player.creditsWindowStartMs
import com.lumina.tv.player.shouldCancelCreditsForSeek
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.lumina.tv.ui.screens.*

internal fun PlayerController.cancelSeekPreview(reason: String) {
    seekPreviewJob?.cancel()
    seekPreviewJob = null
    seekPreviewTargetMs?.let {
        PageLog.add("seekPreview cancelled reason=$reason targetMs=$it")
        seekHint = null
    }
    seekPreviewTargetMs = null
    seekPreviewDir = 0
    seekPreviewTierSec = 0
    seekPreviewChapter = null
    seekHoldActive = false
    previewActive = false
    previewFrame = null
    previewTargetMs = null
}


internal fun PlayerController.maybeRefreshTrickplay(targetMs: Long) {
    val now = android.os.SystemClock.elapsedRealtime()
    // previewTargetMs is a LaunchedEffect key, so only advance it when the 700ms gate opens.
    if (!previewRequestInFlight && now - lastHoldPreviewAt >= 700L) {
        previewTargetMs = targetMs
        previewFrame = null
        lastHoldPreviewAt = now
    }
}


internal fun PlayerController.seekPlayerTo(targetMs: Long, chapter: Boolean = false) {
    val exo = media3Player
    if (reloadPending) return
    val target = currentTarget ?: return
    val displayTarget = targetMs.coerceAtLeast(0L)
    val creditsWindow = creditsWindowStartMs(duration, currentCreditsStartMs, AppRuntime.prefs?.endCreditsSkipSeconds ?: 30)
    if (shouldCancelCreditsForSeek(position, displayTarget, creditsWindow, chapter)) {
        cancelCreditsCountdown(if (chapter) "chapter-before-credits" else "seek-before-credits")
    }
    if (activeEngine == "mpv" && (mpvState.ended || mpvState.endKind == com.lumina.tv.player.MpvEndKind.EOF)) {
        // END_FILE retires the native load permanently. Restore creates a fresh physical load.
        cancelCreditsCountdown("eof-seek")
        seekConfirmationJob?.cancel()
        seekConfirmation = null
        seekTimeoutJob?.cancel()
        pendingSeekTarget = null
        seekInFlight = false
        seekHint = null
        if (!seekHoldActive) {
            previewFrame = null
            previewTargetMs = null
        }
        requestPlaybackReload(sessionGeneration, PlaybackStartIntent.Restore(displayTarget))
        return
    }
    val playerPosition = target.contentToPlayerPositionMs(displayTarget) ?: displayTarget
    val now = android.os.SystemClock.elapsedRealtime()
    val beforeSeek = observedPlayerPositionMs() ?: lastPlayerPositionMs
    target.timeline.beforeSeek()
    firstFrameRecovery.beforeSeek(now)
    frameObservation = firstFrameRecovery.observation
    seekConfirmationJob?.cancel()
    seekConfirmation = PendingSeekConfirmation(displayTarget, playerPosition, beforeSeek, now,
        playbackSpeed = if (activeEngine == "erika" || activeEngine == "mpv") speedState.effectiveSpeed else exo?.playbackParameters?.speed ?: 1f,
        paused = if (activeEngine == "erika") !erikaState.playing || erikaState.buffering else if (activeEngine == "mpv") !mpvState.playing || mpvState.buffering else exo?.isPlaying != true)
    phaseTimes.put("seekConfirmation", JSONObject().put("state", SeekConfirmation.PENDING.name)
        .put("targetMs", displayTarget).put("playerTargetMs", playerPosition)
        .put("timelineUnverified", target?.timeline?.calibration?.offsetMs == null))
    val attempted = runCatching {
        when (activeEngine) {
            "erika" -> checkNotNull(erikaBackend).seekTo(playerPosition)
            "mpv" -> checkNotNull(mpvBackend).seekTo(playerPosition)
            else -> {
                media3PositionAvailable = false
                exo?.seekTo(playerPosition)
            }
        }
    }
    if (attempted.isFailure) {
        confirmSeek(null, now, commandFailed = true)
    } else {
        val generation = sessionGeneration
        seekConfirmationJob = launchLoadWork launch@ {
            delay(PendingSeekConfirmation.TIMEOUT_MS)
            if (isCurrentLoad(generation)) {
                val observed = observedPlayerPositionMs()
                target?.let { observeTimelinePosition(it, observed, null, android.os.SystemClock.elapsedRealtime()) }
                confirmSeek(observed, android.os.SystemClock.elapsedRealtime())
            }
        }
    }
    if (!seekHoldActive) {
        previewFrame = null
        previewTargetMs = null
    }
}


internal fun PlayerController.togglePlayback(src: String = "player") {
    val exo = media3Player
    if (exitPending) return
    desiredPlaying = !desiredPlaying
    if (!desiredPlaying) cancelCreditsCountdown("pause")
    when (activeEngine) {
        "erika" -> if (desiredPlaying) erikaBackend?.play() else erikaBackend?.pause()
        "mpv" -> if (desiredPlaying) mpvBackend?.play() else mpvBackend?.pause()
        else -> if (desiredPlaying) exo?.play() else exo?.pause()
    }
    pauseIndicatorUntil = android.os.SystemClock.elapsedRealtime() + 1200L
    PageLog.add("togglePlay src=$src state=${if (desiredPlaying) "playing" else "paused"}")
}


internal fun PlayerController.setPlayerVolume(percent: Int) {
    val exo = media3Player
    val value = percent.coerceIn(0, 100)
    playerVolumePercent = value
    if (value > 0) lastAudibleVolumePercent = value
    AppRuntime.prefs?.playerVolume = value
    if (activeEngine == "erika") erikaBackend?.setVolumePercent(value) else if (activeEngine == "mpv") mpvBackend?.setVolumePercent(value) else exo?.volume = value / 100f
    volumeOsdUntil = android.os.SystemClock.elapsedRealtime() + 1_500L
    volumeOsdVisible = true
    if (activeAudioPassthrough) {
        passthroughVolumeAdjustments++
        if (passthroughVolumeAdjustments >= 2 && !passthroughPromptShown) {
            passthroughPromptShown = true
            passthroughPromptVisible = true
            PageLog.add("audioSink volume-unchanged adjustments=$passthroughVolumeAdjustments action=offer-soft")
        }
    } else {
        passthroughVolumeAdjustments = 0
    }
}


internal fun PlayerController.switchToSoftAudio() {
    if (!passthroughPromptVisible) return
    passthroughPromptVisible = false
    audioDecodeMode = "soft"
    AppRuntime.prefs?.audioDecodeMode = "soft"
    enginePinned = "mpv"
    reloadForceTranscode = false
    PageLog.add("audioSink action=soft-decode engine=$enginePinned")
    requestPlaybackReload(sessionGeneration)
}


internal fun PlayerController.currentVolumePercent(): Int = if (activeEngine == "erika") {
    erikaBackend?.volumePercent() ?: playerVolumePercent
} else if (activeEngine == "mpv") {
    mpvBackend?.volumePercent() ?: playerVolumePercent
} else {
    ((exo?.volume ?: playerVolumePercent / 100f) * 100f + 0.5f).toInt().coerceIn(0, 100)
}


internal fun PlayerController.setPlaybackSpeed(value: Float) {
    val exo = media3Player
    when (activeEngine) {
        "erika" -> erikaBackend?.setSpeed(value)
        "mpv" -> mpvBackend?.setSpeed(value)
        else -> exo?.setPlaybackSpeed(value)
    }
}


internal fun PlayerController.selectUserSpeed(value: Float) {
    speedState = speedState.select(value)
    AppRuntime.prefs?.defaultSpeed = speedState.userSpeed
    setPlaybackSpeed(speedState.userSpeed)
}


internal fun PlayerController.setBoostActive(active: Boolean) {
    speedState = speedState.boost(active)
    setPlaybackSpeed(speedState.effectiveSpeed)
}


internal fun PlayerController.seekBy(delta: Long) {
    val max = if (duration > 0) duration else Long.MAX_VALUE
    val current = pendingSeekTarget ?: seekConfirmation?.displayTargetMs ?: position
    val to = (current + delta).coerceIn(0L, max)
    val step = kotlin.math.abs(delta) / 1000
    val targetSeconds = (to / 1000L).coerceAtLeast(0L)
    val targetTime = "%02d:%02d".format(targetSeconds / 60, targetSeconds % 60)
    seekHint = if (delta > 0) "+${step}s »  $targetTime" else "« ${step}s  $targetTime"
    if (seekInFlight) {
        pendingSeekTarget = to
        return
    }
    seekInFlight = true
    seekPlayerTo(to)
    seekTimeoutJob?.cancel()
    val generation = sessionGeneration
    seekTimeoutJob = launchLoadWork launch@ {
        delay(400)
        if (!isCurrentLoad(generation)) return@launch
        seekInFlight = false
        pendingSeekTarget?.also { pendingSeekTarget = null; seekPlayerTo(it) }
    }
    if (seekHoldActive && android.os.SystemClock.elapsedRealtime() - lastHoldPreviewAt >= 700L) {
        previewFrame = null
        previewTargetMs = to
        lastHoldPreviewAt = android.os.SystemClock.elapsedRealtime()
    }
}


internal fun PlayerController.dismissSpeedPanel() {
    if (quickPanel != QuickPanel.SPEED) return
    restoreMenuFocusUntil = android.os.SystemClock.elapsedRealtime() + 300L
    quickPanel = QuickPanel.NONE
}


internal fun PlayerController.beginSeekHold(direction: Int, repeatCount: Int) {
    if (duration <= 0L) return
    if (seekPreviewTimedOut) {
        if (repeatCount > 0) return
        seekPreviewTimedOut = false
    }
    if (seekPreviewTargetMs != null && seekPreviewDir == direction) return

    val base = seekPreviewTargetMs ?: position
    seekPreviewDir = direction
    seekPreviewTierSec = seekStepSeconds
    seekPreviewChapter = null
    val stepMs = seekStepSeconds * 1000L
    val target = (base + direction * stepMs).coerceIn(0L, duration)
    seekPreviewTargetMs = target
    seekHoldActive = true
    previewActive = true
    seekHint = buildSeekPreviewHint(direction, seekStepSeconds, target, null)
    maybeRefreshTrickplay(target)

    seekPreviewJob?.cancel()
    val generation = sessionGeneration
    val startedAt = android.os.SystemClock.elapsedRealtime()
    seekPreviewJob = launchLoadWork launch@ {
        delay(500L)
        while (isCurrentLoad(generation)) {
            val active = seekPreviewTargetMs
            if (active == null || seekPreviewDir != direction) break
            val elapsed = android.os.SystemClock.elapsedRealtime() - startedAt
            val incSec: Int
            val intervalMs: Long
            when {
                elapsed < 2_000L -> { incSec = seekStepSeconds; intervalMs = 200L }
                elapsed < 4_000L -> { incSec = seekStepSeconds * 3 / 2; intervalMs = 160L }
                elapsed < 7_000L -> { incSec = seekStepSeconds * 2; intervalMs = 130L }
                else -> { incSec = seekStepSeconds * 3; intervalMs = 120L }
            }
            delay(intervalMs)
            val cur = seekPreviewTargetMs ?: break
            if (seekPreviewDir != direction) break
            if (duration <= 0L) {
                cancelSeekPreview("duration-unknown")
                return@launch
            }
            val raw = (cur + direction * incSec * 1000L).coerceIn(0L, duration)
            if (raw == cur) continue
            var next = raw
            var chapterName: String? = null
            if (incSec <= 45) {
                val hit = chapters.asSequence()
                    .filter { it.startMs in 0L..duration }
                    .minByOrNull { kotlin.math.abs(it.startMs - raw) }
                    ?.takeIf { kotlin.math.abs(it.startMs - raw) <= 2_000L }
                if (hit != null) {
                    next = hit.startMs
                    chapterName = hit.name
                }
            }
            seekPreviewTargetMs = next
            seekPreviewTierSec = incSec
            seekPreviewChapter = chapterName
            seekHint = buildSeekPreviewHint(direction, incSec, next, chapterName)
            maybeRefreshTrickplay(next)
        }
        seekPreviewJob = null
    }
}


internal fun PlayerController.endSeekHold(direction: Int) {
    val preview = seekPreviewTargetMs ?: return
    if (seekPreviewDir != direction) return
    if (duration <= 0L) {
        cancelSeekPreview("duration-unknown")
        return
    }
    seekPreviewJob?.cancel()
    seekPreviewJob = null
    val target = preview.coerceIn(0L, duration)
    seekPreviewTargetMs = null
    seekPreviewDir = 0
    seekPreviewTierSec = 0
    seekPreviewChapter = null
    seekHoldActive = false
    previewActive = false
    previewFrame = null
    previewTargetMs = null
    if (target == position) {
        seekHint = formatTime(target)
        return
    }
    dismissSpeedPanel()
    seekCommitHintTargetMs = target
    seekHint = "正在跳转 ${formatTime(target)}"
    seekPlayerTo(target)
}


internal fun PlayerController.dispatchHiddenInput(event: HiddenPlaybackEvent): Boolean {
    val transition = reduceHiddenPlaybackInput(hiddenInputState, event, android.os.SystemClock.elapsedRealtime(),
        hiddenTouchEnabled(controlsVisible, optionMenu, quickPanel != QuickPanel.NONE, error != null))
    hiddenInputState = transition.state
    transition.actions.forEach { action -> when (action) {
        HiddenPlaybackAction.ShowControls -> controlsVisible = true
        HiddenPlaybackAction.TogglePlay -> togglePlayback("hidden-input")
        is HiddenPlaybackAction.Boost -> setBoostActive(action.enabled)
        is HiddenPlaybackAction.BeginSeek -> beginSeekHold(action.direction, action.repeat)
        is HiddenPlaybackAction.EndSeek -> endSeekHold(action.direction)
    } }
    return transition.consumed
}


internal fun PlayerController.exitPlayback() {
    val exo = media3Player
    if (exitPending) return
    exitPending = true
    sessionGeneration++
    instanceJob.cancel()
    cancelCreditsCountdown("player-exit")
    showExitPrompt = false
    exitPromptAt = 0L
    reportStopInAppScope()
    if (activeEngine == "erika") erikaBackend?.pause() else if (activeEngine == "mpv") mpvBackend?.pause() else exo?.stop()
    scope.launch {
        // Graceful exit gives the Stop disk barrier at most 2s without blocking the UI.
        client?.awaitProgressPersistence()
        onBack()
    }
}


internal fun PlayerController.closeOptionMenu() {
    restoreMenuFocusUntil = android.os.SystemClock.elapsedRealtime() + 300L
    optionMenu = false
    scope.launch {
        delay(80)
        menuFocus.requestTvFocus()
    }
}


internal fun PlayerController.closeQuickPanel(triggerFocus: FocusRequester) {
    restoreMenuFocusUntil = android.os.SystemClock.elapsedRealtime() + 300L
    quickPanel = QuickPanel.NONE
    triggerFocus.requestTvFocus()
}
