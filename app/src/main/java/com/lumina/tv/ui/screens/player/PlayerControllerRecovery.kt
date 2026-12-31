package com.lumina.tv.ui.screens.player

import com.lumina.tv.R
import com.lumina.tv.data.PlaybackStartIntent
import com.lumina.tv.data.playbackReloadIntent
import com.lumina.tv.player.CERTIFICATE_ERROR_MESSAGE
import com.lumina.tv.player.ServerCertificateErrors
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.key
import androidx.compose.ui.input.key.key
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.chooseSimilar
import com.lumina.tv.data.toSourceOption
import com.lumina.tv.player.PlaybackPathFailure
import com.lumina.tv.player.playbackPathJson
import com.lumina.tv.player.retryAvailablePath
import com.lumina.tv.player.PlaybackDelivery
import com.lumina.tv.player.PlaybackFailureReason
import com.lumina.tv.player.FirstFrameRecovery
import com.lumina.tv.player.FirstFrameStage
import com.lumina.tv.player.serverTranscodingAvailable
import com.lumina.tv.player.WatchdogReason
import com.lumina.tv.player.AudioCapabilities
import com.lumina.tv.player.audioRouteNeedsRecovery
import com.lumina.tv.player.AudioCodecMatrix
import com.lumina.tv.player.AudioSupport
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import com.lumina.tv.ui.screens.*

internal fun PlayerController.requestPlaybackReload(generation: Int, explicitIntent: PlaybackStartIntent? = null) {
    if (!isCurrentLoad(generation)) {
        PageLog.add("stale callback dropped gen=$generation/cur=$sessionGeneration")
        return
    }
    if (reloadPending) return
    detachPlaybackAnalytics(media3Player)
    val sample = (observedPlayerPositionMs() ?: lastPlayerPositionMs)?.let(this@requestPlaybackReload::timelinePosition)
    val retryIntent = explicitIntent ?: playbackReloadIntent(recoveryStartIntent, sample)
    reportStopInAppScope()
    reloadPending = true
    erikaBackend?.cancelOpen()
    reloadUsesRecoveryAttempt = recovering
    media3LoadGeneration = -1
    pendingStartIntent = retryIntent
    recoveryStartIntent = retryIntent
    reloadKey++
}


internal fun PlayerController.recordPathFailure(reason: PlaybackFailureReason, detail: String) {
    val path = currentPath ?: return
    val now = android.os.SystemClock.elapsedRealtime()
    val load = playbackDiagnostics.identity
    val failure = PlaybackPathFailure(path, reason, sessionGeneration, detail,
        attemptId = load?.physicalId?.toString() ?: sessionGeneration.toString(), timeMs = now)
    val prior = pathFailures.snapshot().size
    pathFailures.record(failure)
    if (pathFailures.snapshot().size != prior && load != null) {
        playbackDiagnostics.failure(load, now, reason.name, JSONObject()
            .put("path", playbackPathJson(path)).put("detail", detail)
            .put("rendererFailure", phaseTimes.optJSONObject("rendererFailure") ?: JSONObject.NULL)
            .put("excluded", pathFailures.excludes(path)))
    }
    PageLog.add("pathFailed source=${path.sourceId} engine=${path.engine} path=${path.delivery} audio=${path.audioTrack} reason=$reason")
}


internal fun PlayerController.beginManualAttempt() {
    audioRecoveryJob?.cancel()
    audioRecoveryJob = null
    firstFrameRecovery = FirstFrameRecovery().also { it.beginLoad(sessionGeneration, android.os.SystemClock.elapsedRealtime()) }
    frameObservation = firstFrameRecovery.observation
    pathFailures.clearForManualRetry()
    audioAlternativeAttempts.clear()
    networkRetryCount = 0
    triedSources = emptySet()
    recovering = false
}


internal fun PlayerController.reportError(msg: String) {
    recordRecoveryResult("failed", msg)
    cancelSeekPreview("terminal-error")
    error = msg
}


internal fun PlayerController.canStartAutomaticRecovery(generation: Int, reason: String): Boolean {
    val cause = when {
        firstFrameRecovery.stage == FirstFrameStage.Terminal -> "first-frame-terminal"
        !isCurrentLoad(generation) -> "stale"
        reloadPending -> "reloading"
        audioRecoveryJob?.isActive == true -> "audio-job"
        else -> null
    }
    if (cause != null) PageLog.add("automaticRecovery rejected reason=$reason cause=$cause")
    return cause == null
}


// Audio, watchdog, HTTP retries and engine fallback all enter the same budget once.

internal fun PlayerController.recoverAutomatically(
    reason: String,
    generation: Int = sessionGeneration,
    minimumDelayMs: Long = 0L,
    stillNeeded: () -> Boolean = { true },
    action: () -> Unit,
) {
    if (!canStartAutomaticRecovery(generation, reason)) return
    if (recoveryBudget.exhausted) {
        erikaBackend?.release("recovery-budget-exhausted")
        erikaBackend = null
        media3LoadGeneration = -1
        exo?.pause()
        updateStalled(false)
        playbackStatusNotice = null
        reportError(context.getString(R.string.player_no_attempts))
        return
    }
    audioRecoveryJob = launchLoadWork launch@ {
        val waitMs = maxOf(minimumDelayMs, recoveryBudget.cooldownRemainingMs(android.os.SystemClock.elapsedRealtime()))
        if (waitMs > 0L) {
            playbackStatusNotice = "播放恢复需要稍候，将自动继续尝试"
            delay(waitMs)
        }
        if (!isCurrentLoad(generation)) {
            audioRecoveryJob = null
            playbackStatusNotice = null
            PageLog.add("automaticRecovery rejected reason=$reason cause=stale")
            return@launch
        }
        if (!stillNeeded()) {
            audioRecoveryJob = null
            playbackStatusNotice = null
            return@launch
        }
        if (!recoveryBudget.tryAcquire(android.os.SystemClock.elapsedRealtime())) {
            audioRecoveryJob = null
            playbackStatusNotice = null
            if (error == null) {
                reportError(context.getString(R.string.player_denied))
            } else {
                PageLog.add("automaticRecovery rejected reason=$reason cause=budget")
            }
            return@launch
        }
        audioRecoveryJob = null
        recovering = true
        error = null
        playbackStatusNotice = null
        capturePlaybackFailure("automatic_recovery:$reason", reason.takeIf { it.startsWith("watchdog:") }?.substringAfter(':'))
        watchdog.reset()
        PageLog.add("automaticRecovery reason=$reason attempts=${recoveryBudget.attempts} gen=$generation")
        playbackDiagnostics.identity?.let { playbackDiagnostics.recovery(it, android.os.SystemClock.elapsedRealtime(), reason) }
        try {
            action()
        } finally {
            recovering = false
            audioRecoveryJob = null
        }
    }
}


internal fun PlayerController.requestAutomaticReload(generation: Int, reason: String): Boolean {
    if (!canStartAutomaticRecovery(generation, reason)) return false
    // The exhausted-budget branch reports a terminal error synchronously and never launches.
    if (recoveryBudget.exhausted) {
        recoverAutomatically(reason, generation) { requestPlaybackReload(generation) }
        return false
    }
    recoverAutomatically(reason, generation) { requestPlaybackReload(generation) }
    return true
}


internal fun PlayerController.showCertificateError(engine: String) {
    val exo = media3Player
    // A queued cooldown/fallback must not later overwrite a terminal certificate decision.
    audioRecoveryJob?.cancel()
    audioRecoveryJob = null
    recovering = false
    client?.baseUrl?.let(ServerCertificateErrors::record)
    loadDetails.lastPlaybackErrorJson = JSONObject().put("engine", engine).put("category", "CERT_INVALID").put("action", "check_certificate").toString()
    PageLog.add("playbackError category=CERT_INVALID engine=$engine action=check_certificate")
    updateStalled(false)
    playbackStatusNotice = null
    failurePhase = "证书验证"
    exo?.pause()
    reportError(CERTIFICATE_ERROR_MESSAGE)
}


internal fun PlayerController.audioSourceKey(): String = currentSourceId ?: playbackSource?.id ?: item.id


internal fun PlayerController.canTryErika(): Boolean {
    val path = currentPath ?: return false
    return activeEngine == "media3" && (enginePinned ?: AppRuntime.prefs?.playerEngine ?: "auto") == "auto" &&
        erikaAvailable && !pathFailures.excludes(path.copy(engine = "erika"))
}

internal fun PlayerController.prepareErikaFallback(reason: String) {
    enginePinned = "erika"
    reloadForceTranscode = false
    forceDirectNext = false
    updateStalled(true)
    error = null
    audioDecodeNotice = "Media3 播放失败，正在尝试 Erika"
    engineSwitchTrace.add("erika-fallback:$reason")
}


internal fun PlayerController.audioFailureMessage(): String {
    val codec = playbackSource?.audioStreams?.let { streams ->
        streams.firstOrNull { it.index == selectedAudioStreamIndex } ?: streams.firstOrNull()
    }?.codec?.uppercase() ?: "未知编码"
    val sourceJson = currentPlaybackSourceJson()
    val serverMessage = when {
        sourceJson == null -> "未取得可用的服务器转码信息"
        !serverTranscodingAvailable(sourceJson) -> "服务器也未提供转码"
        else -> "服务器转码也未能恢复播放"
    }
    return "该片音轨（$codec）本机解码失败，$serverMessage。请换片源或音轨。"
}


internal fun PlayerController.retryAlternateSource(
    generation: Int,
    reason: String,
    failureReason: PlaybackFailureReason = PlaybackFailureReason.HTTP,
): Boolean {
    if (!isCurrentLoad(generation) || reloadPending || mediaSources.size <= 1) return false
    if (mediaSources.none { it.id != currentSourceId && it.id !in triedSources }) return false
    recordPathFailure(failureReason, "source-fallback:$reason")
    val tried = triedSources + setOfNotNull(currentSourceId)
    val candidates = mediaSources.mapIndexed { index, source -> source.toSourceOption(index) }
        .filter { it.id != currentSourceId && it.id !in tried }
    val currentOption = mediaSources.firstOrNull { it.id == currentSourceId }?.let { source ->
        source.toSourceOption(mediaSources.indexOf(source))
    } ?: playbackSource?.toSourceOption(mediaSources.indexOfFirst { it.id == playbackSource?.id }.coerceAtLeast(0))
    val nextOption = currentOption?.let { chooseSimilar(candidates, it) } ?: return false
    val next = mediaSources.firstOrNull { it.id == nextOption.id } ?: return false
    triedSources = tried + next.id
    currentSourceId = next.id
    directFallbackTried = false
    transcodeFallbackTried = false
    degraded = false
    forceDirectNext = false
    enginePinned = null
    reloadForceTranscode = false
    updateStalled(true)
    error = null
    playbackSource = next
    audioDecodeNotice = "当前版本播不了，换「${next.displayLabel}」再试"
    engineSwitchTrace.add("source-fallback:${next.id}:$reason")
    requestAutomaticReload(generation, "media3:$reason")
    return true
}


internal fun PlayerController.recoverUnsupportedContainer(errorCodeName: String, generation: Int) {
    val canTranscode = serverTranscodingAvailable(currentPlaybackSourceJson())
    when {
        canTranscode && !transcodeFallbackTried -> {
            PageLog.add("containerRecovery action=transcode reason=$errorCodeName")
            forceDirectNext = false
            degraded = true
            enginePinned = "media3"
            reloadForceTranscode = true
            updateStalled(true)
            error = null
            failurePhase = "解封装"
            audioDecodeNotice = "直连容器无法解析，正在尝试转码"
            engineSwitchTrace.add("transcode-fallback:$errorCodeName")
            requestAutomaticReload(generation, "media3:$errorCodeName")
        }
        else -> {
            if (retryAlternateSource(generation, errorCodeName, PlaybackFailureReason.PARSING)) {
                PageLog.add("containerRecovery action=source-fallback reason=$errorCodeName")
                return
            }
            PageLog.add("containerRecovery action=terminal reason=$errorCodeName")
            updateStalled(false)
            reportError(if (transcodeFallbackTried) "该片源容器不受支持，转码后仍失败"
                else "该片源容器不受支持，且服务器未提供转码")
            engineSwitchTrace.add("container-terminal:direct:$errorCodeName")
        }
    }
}


internal fun PlayerController.finishAudioRecovery(reason: String) {
    updateStalled(false)
    playbackStatusNotice = null
    reportError(audioFailureMessage())
    audioDecodeNotice = error
    PageLog.add("audioRecovery action=terminal reason=$reason attempts=${recoveryBudget.attempts}")
}


internal fun PlayerController.requestAudioRecovery(reason: String) {
    val exo = media3Player
    if (audioRecoveryJob?.isActive == true) return
    val sourceKey = audioSourceKey()
    if (activeEngine != "media3" || currentPath == null) return
    recordPathFailure(PlaybackFailureReason.AUDIO_OUTPUT, reason)
    if (canTryErika()) {
        prepareErikaFallback("audio:$reason")
        requestAutomaticReload(sessionGeneration, "audio:$reason")
        return
    }
    if (reason != "manual-unsupported") {
        // Exclude the track that actually failed. A manual unsupported choice must
        // still be able to return to the previously playing, supported track.
        media3AudioCandidates.filter { candidate ->
            exo?.currentTracks?.groups.orEmpty().any { group ->
                group.mediaTrackGroup == candidate.group && group.isTrackSelected(candidate.index)
            }
        }.forEach { audioAlternativeAttempts += "$sourceKey:${it.group.id}:${it.index}" }
    }
    val alternative = media3AudioCandidates.takeIf { media3AudioSourceId == sourceKey }
        ?.firstOrNull { candidate ->
            candidate.supported && "$sourceKey:${candidate.group.id}:${candidate.index}" !in audioAlternativeAttempts &&
                exo?.currentTracks?.groups.orEmpty().any { group ->
                    group.mediaTrackGroup == candidate.group && group.isTrackSupported(candidate.index)
                }
        }
    val sourceJson = currentPlaybackSourceJson()
    val canTranscode = sourceJson?.optBoolean("SupportsTranscoding", false) == true &&
        !sourceJson.optString("TranscodingUrl").isNullOrBlank() && !transcodeFallbackTried
    if (recoveryBudget.exhausted || (alternative == null && !canTranscode)) {
        finishAudioRecovery(if (recoveryBudget.exhausted) "budget-exhausted" else "no-playable-audio")
        return
    }
    val generation = sessionGeneration
    recoverAutomatically("audio:$reason", generation) {
        error = null
        playbackStatusNotice = null
        reloadForceTranscode = false
        updateStalled(true)
        enginePinned = "media3"
        if (alternative != null) {
            audioAlternativeAttempts += "$sourceKey:${alternative.group.id}:${alternative.index}"
            audioRecoveryTrack = alternative
            audioRecoverySourceId = sourceKey
            audioDecodeNotice = "当前音轨未能播放，正在切换设备报告支持的音轨"
            PageLog.add("audioRecovery action=supported-track index=${alternative.index} attempts=${recoveryBudget.attempts}")
        } else {
            reloadForceTranscode = true
            audioDecodeNotice = "本机无法播放该音轨，正在尝试服务器转码"
            PageLog.add("audioRecovery action=transcode attempts=${recoveryBudget.attempts}")
        }
        requestPlaybackReload(generation)
    }
}


internal fun PlayerController.handleAudioRoute(changedCaps: AudioCapabilities) {
        audioOutputLedger.routeChanged()
        audioCaps = changedCaps
        val source = playbackSource ?: mediaSources.firstOrNull { it.id == currentSourceId }
    val selected = if (activeEngine == "erika") erikaBackend?.currentAudioEmbyIndex() else selectedAudioStreamIndex
    val currentAudio = selected?.let { index -> source?.audioStreams?.singleOrNull { it.index == index } }
        if (currentAudio == null) {
            PageLog.add("audioRoute selection=unknown action=preserve-user-preference")
            if (currentTarget != null && !reloadPending) requestPlaybackReload(sessionGeneration)
            return
        }
        val codec = listOfNotNull(currentAudio.codec, currentAudio.profile).joinToString(" ").lowercase()
        val mime = audioMime(codec)
        val enc = AudioCodecMatrix.encoding(mime, codec)
        audioSupport = AudioCodecMatrix.support(context, enc, currentAudio.channels ?: 2, currentAudio.sampleRate ?: 0, changedCaps, mime)
        audioDecodeNotice = when (audioSupport) {
            AudioSupport.PASSTHROUGH -> "音频输出已变化：当前音轨可直通"
            AudioSupport.DECODE_ONLY -> null
            AudioSupport.UNSUPPORTED -> "音频输出已变化：当前音轨可能无法播放"
        }
        if (audioRouteNeedsRecovery(selectionKnown = true, support = audioSupport)) {
            PageLog.add("audioRoute action=recover selectedIndex=${currentAudio.index} support=${audioSupport.name} mode=$audioDecodeMode")
        if (activeEngine == "erika") {
                audioDecodeNotice = "当前音频输出不支持已选轨道，请选择其他音轨"
                if (currentTarget != null && !reloadPending) requestPlaybackReload(sessionGeneration)
            } else {
                requestAudioRecovery("audio-route-unsupported")
            }
        } else if (currentTarget != null && !reloadPending) {
        // Re-negotiate the selected track on the new audio route.
            requestPlaybackReload(sessionGeneration)
        }
}


internal fun PlayerController.requestWatchdogRecovery(reason: WatchdogReason) {
    if (startupBandwidthNotice != null && reason in setOf(
            WatchdogReason.BUFFERING_NO_LOAD, WatchdogReason.BUFFERING_NO_PROGRESS)) return
    if (firstFrameRecovery.ownsRecovery || recovering || audioRecoveryJob?.isActive == true || optionMenu || error != null || reloadPending) return
    val generation = sessionGeneration
    val recoveryPosition = position
    val backend = erikaBackend
    recordPathFailure(PlaybackFailureReason.WATCHDOG, reason.name)
    recoverAutomatically("watchdog:${reason.name}", generation,
        stillNeeded = {
            !playbackPaused() && seekConfirmation == null && !seekInFlight && !seekHoldActive &&
                (activeEngine != "erika" || (backend != null && erikaBackend === backend && !erikaState.ended)) &&
                (position == recoveryPosition || isActuallyStalled || !firstFrameRendered)
        }) {
        val retryPath = currentPath ?: return@recoverAutomatically
        if (canTryErika()) {
            prepareErikaFallback("watchdog:$reason")
            requestPlaybackReload(generation)
            return@recoverAutomatically
        }
        if (retryAvailablePath(retryPath, pathFailures) {
                reloadForceTranscode = retryPath.delivery == PlaybackDelivery.TRANSCODE
                requestPlaybackReload(generation)
            }) return@recoverAutomatically
        if (pathFailures.excludes(retryPath)) {
            val next = mediaSources.firstOrNull { it.id != currentSourceId && it.id !in triedSources }
            if (next != null) {
                triedSources = triedSources + listOfNotNull(currentSourceId)
                currentSourceId = next.id
                enginePinned = null
                directFallbackTried = false
                transcodeFallbackTried = false
            } else {
                updateStalled(false)
                reportError(context.getString(R.string.player_path_failed))
                return@recoverAutomatically
            }
        }
        reloadForceTranscode = currentPath?.delivery == PlaybackDelivery.TRANSCODE
        requestPlaybackReload(generation)
    }
}
