package com.lumina.tv.ui.screens.player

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
import com.lumina.tv.player.MpvPlayerController
import com.lumina.tv.player.PlaybackPath
import com.lumina.tv.player.PlaybackPathFailure
import com.lumina.tv.player.playbackPathJson
import com.lumina.tv.player.retryAvailablePath
import com.lumina.tv.player.PlaybackDelivery
import com.lumina.tv.player.PlaybackFailureReason
import com.lumina.tv.player.mpvWasExplicitlyRequested
import com.lumina.tv.player.selectPlaybackEngine
import com.lumina.tv.player.shouldAutomaticallyTryMpvAudioFallback
import com.lumina.tv.player.FirstFrameRecovery
import com.lumina.tv.player.FirstFrameStage
import com.lumina.tv.player.ContainerRecovery
import com.lumina.tv.player.containerRecovery
import com.lumina.tv.player.containerMpvFallbackAllowed
import com.lumina.tv.player.serverTranscodingAvailable
import com.lumina.tv.player.WatchdogReason
import com.lumina.tv.player.AudioCapabilities
import com.lumina.tv.player.selectedAudioForRouteChange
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
    activeAudioPassthrough = false
    passthroughVolumeAdjustments = 0
    reloadPending = true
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
    if (path.engine == "mpv" && reason in setOf(
            PlaybackFailureReason.INITIALIZATION, PlaybackFailureReason.DECODING)) {
        pathFailures.recordEngineFailure(failure)
    } else {
        pathFailures.record(failure)
    }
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
    audioMpvAttempts.clear()
    audioMpvFailures.clear()
    audioAlternativeAttempts.clear()
    networkRetryCount = 0
    triedSources = emptySet()
    recovering = false
}


internal fun PlayerController.reportError(msg: String) {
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
    bypassRecoveryBudget: Boolean = false,
    stillNeeded: () -> Boolean = { true },
    action: () -> Unit,
) {
    if (!canStartAutomaticRecovery(generation, reason)) return
    if (recoveryBudget.exhausted && !bypassRecoveryBudget) {
        mpvBackend?.release("recovery-budget-exhausted")
        mpvBackend = null
        media3LoadGeneration = -1
        exo?.pause()
        updateStalled(false)
        playbackStatusNotice = null
        reportError("自动恢复次数已用完，请重试或更换片源、音轨")
        return
    }
    audioRecoveryJob = launchLoadWork launch@ {
        val waitMs = if (bypassRecoveryBudget) minimumDelayMs
        else maxOf(minimumDelayMs, recoveryBudget.cooldownRemainingMs(android.os.SystemClock.elapsedRealtime()))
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
        if (!bypassRecoveryBudget &&
            !recoveryBudget.tryAcquire(android.os.SystemClock.elapsedRealtime())
        ) {
            audioRecoveryJob = null
            playbackStatusNotice = null
            if (mpvBackend == null && error == null) {
                reportError("播放恢复未获准，请重试")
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


internal fun PlayerController.canTryMpvPath(path: PlaybackPath? = currentPath): Boolean = path?.let {
    com.lumina.tv.player.mpvWasExplicitlyRequested(AppRuntime.prefs?.playerEngine, enginePinned) &&
    selectPlaybackEngine(AppRuntime.prefs?.playerEngine, "mpv", it, pathFailures,
        mpvInstalled && !mpvInitializationFailed) == "mpv"
} == true


internal fun PlayerController.canFallbackToMpvPath(): Boolean {
    val pref = AppRuntime.prefs?.playerEngine ?: "auto"
    val path = currentPath ?: return false
    return containerMpvFallbackAllowed(pref, enginePinned, path, pathFailures,
        mpvInstalled && !mpvInitializationFailed)
}


internal fun PlayerController.audioMpvKey(): PlaybackPath? = currentPath?.copy(engine = "mpv")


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
    val recoveryMessage = if (audioMpvKey() in audioMpvAttempts || audioMpvKey() in audioMpvFailures)
        "本机解码路径未能恢复" else "自动恢复次数已用完"
    return "该片音轨（$codec）本机无法硬解，$recoveryMessage，$serverMessage。请换片源或音轨。"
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
    // Recheck mpv even after a transcode attempt, before declaring a terminal container failure.
    when (containerRecovery(canFallbackToMpvPath(), canTranscode, transcodeFallbackTried)) {
        ContainerRecovery.MPV -> {
            PageLog.add("containerRecovery action=mpv reason=$errorCodeName")
            enginePinned = "mpv"
            reloadForceTranscode = false
            forceDirectNext = false
            updateStalled(true)
            error = null
            failurePhase = "解封装"
            audioDecodeNotice = "直连容器无法解析，正在尝试 mpv"
            engineSwitchTrace.add("mpv-fallback:container:$errorCodeName")
            requestAutomaticReload(generation, "media3:$errorCodeName")
        }
        ContainerRecovery.TRANSCODE -> {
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
        ContainerRecovery.TERMINAL -> {
            if (retryAlternateSource(generation, errorCodeName, PlaybackFailureReason.PARSING)) {
                PageLog.add("containerRecovery action=source-fallback reason=$errorCodeName")
                return
            }
            PageLog.add("containerRecovery action=terminal reason=$errorCodeName")
            updateStalled(false)
            reportError(if (transcodeFallbackTried) "该片源容器不受支持，转码后仍失败"
                else "该片源容器不受支持，且无可用的 mpv 或服务器转码路径")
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
    val mpvKey = audioMpvKey() ?: return
    if (activeEngine == "mpv" && mpvKey !in audioMpvFailures) return
    recordPathFailure(PlaybackFailureReason.AUDIO_OUTPUT, reason)
    val audioUndecodable = audioSupport == AudioSupport.UNSUPPORTED
    val automaticMpvFallback = currentPath?.let { path ->
        shouldAutomaticallyTryMpvAudioFallback(PlaybackFailureReason.AUDIO_OUTPUT, path, pathFailures,
            mpvInstalled && !mpvInitializationFailed,
            mpvWasExplicitlyRequested(AppRuntime.prefs?.playerEngine, enginePinned),
            audioUndecodable)
    } == true
    val tryMpv = activeEngine != "mpv" && mpvKey !in audioMpvAttempts && mpvKey !in audioMpvFailures &&
        (canTryMpvPath() || automaticMpvFallback)
    if (tryMpv && reason != "manual-unsupported") {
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
    if ((recoveryBudget.exhausted && !tryMpv) || (!tryMpv && alternative == null && !canTranscode)) {
        finishAudioRecovery(if (recoveryBudget.exhausted) "budget-exhausted" else "no-playable-audio")
        return
    }
    val generation = sessionGeneration
    recoverAutomatically("audio:$reason", generation, bypassRecoveryBudget = tryMpv) {
        error = null
        playbackStatusNotice = null
        reloadForceTranscode = false
        updateStalled(true)
        if (tryMpv) {
            audioMpvAttempts += mpvKey
            audioDecodeNotice = "当前音轨本机解码能力未知，已切换至 mpv 播放路径"
            engineSwitchTrace.add("audio-recovery:mpv:$reason")
            PageLog.add("audioRecovery route=mpv-auto reason=$reason")
            enginePinned = "mpv"
            mpvState = MpvPlayerController.State()
            requestPlaybackReload(generation)
        } else {
            enginePinned = "media3"
            mpvBackend?.release("audio-recovery")
            mpvBackend = null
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
}


internal fun PlayerController.recordAudioMpvFailure(): Boolean {
    val key = audioMpvKey() ?: return false
    // Keep A1's supported-track/transcode chain after an mpv audio-path failure.
    if (key !in audioMpvAttempts) return false
    val firstFailure = audioMpvFailures.add(key)
    if (!firstFailure) return false
    if (!canStartAutomaticRecovery(sessionGeneration, "audio:mpv-failed")) return false
    PageLog.add("audioRecovery action=mpv-failed attempts=${recoveryBudget.attempts}")
    requestAudioRecovery("mpv-failed")
    return true
}


internal fun PlayerController.handleMpvFailure(kind: MpvPlayerController.FailureKind, detail: String, generation: Int) {
    if (!isCurrentLoad(generation) || reloadPending) return
    if (kind == MpvPlayerController.FailureKind.INITIALIZATION) {
        mpvInitializationFailed = true
        loadDetails.mpvInitializationError = detail
    }
    if (kind == MpvPlayerController.FailureKind.CERT_INVALID) {
        showCertificateError("mpv")
        mpvBackend?.release("certificate-invalid")
        mpvBackend = null
        return
    }
    val reason = when (kind) {
        MpvPlayerController.FailureKind.INITIALIZATION -> PlaybackFailureReason.INITIALIZATION
        MpvPlayerController.FailureKind.SURFACE -> PlaybackFailureReason.SURFACE
        MpvPlayerController.FailureKind.HTTP -> PlaybackFailureReason.HTTP
        MpvPlayerController.FailureKind.DECODING -> PlaybackFailureReason.DECODING
        MpvPlayerController.FailureKind.FIRST_FRAME_TIMEOUT -> PlaybackFailureReason.FIRST_FRAME_TIMEOUT
        MpvPlayerController.FailureKind.LOAD -> PlaybackFailureReason.LOAD
        MpvPlayerController.FailureKind.CERT_INVALID -> error("Certificate errors are terminal")
    }
    recordPathFailure(reason, detail)
    if (firstFrameRecovery.stage == FirstFrameStage.AlternatePath && !firstFrameRendered) {
        finishFirstFrameRecovery("alternate-mpv:$reason")
        return
    }
    if (recordAudioMpvFailure()) return
    enginePinned = "media3"
    updateStalled(false)
    failurePhase = when (kind) {
        MpvPlayerController.FailureKind.HTTP -> "连接"
        MpvPlayerController.FailureKind.SURFACE -> "显示层"
        MpvPlayerController.FailureKind.INITIALIZATION -> "内核初始化"
        MpvPlayerController.FailureKind.FIRST_FRAME_TIMEOUT -> "首帧"
        else -> "解码"
    }
    audioDecodeNotice = "mpv 播放失败（$reason），已切回内置内核 Media3"
    reloadForceTranscode = currentPath?.delivery == PlaybackDelivery.TRANSCODE
    val accepted = requestAutomaticReload(generation, "mpv:$reason")
    if (!accepted) {
        mpvBackend?.release("mpv-failed:$reason")
        mpvBackend = null
        reportError("mpv 播放失败（$reason），请重试或换片源")
    }
}


internal fun PlayerController.handleAudioRoute(changedCaps: AudioCapabilities) {
        audioOutputLedger.routeChanged()
        audioCaps = changedCaps
        val source = playbackSource ?: mediaSources.firstOrNull { it.id == currentSourceId }
        val mpvSelected = if (activeEngine == "mpv") mpvBackend?.currentAudioEmbyIndex() else null
        val currentAudio = selectedAudioForRouteChange(
            source?.audioStreams.orEmpty(),
            activeEngine,
            selectedAudioStreamIndex,
            mpvSelected,
        )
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
            if (activeEngine == "mpv") {
                audioDecodeNotice = "当前音频输出不支持已选轨道，请选择其他音轨"
                if (currentTarget != null && !reloadPending) requestPlaybackReload(sessionGeneration)
            } else {
                requestAudioRecovery("audio-route-unsupported")
            }
        } else if (currentTarget != null && !reloadPending) {
            // Re-negotiate under the existing load permit so Media3/mpv observes the new route.
            requestPlaybackReload(sessionGeneration)
        }
}


internal fun PlayerController.requestWatchdogRecovery(reason: WatchdogReason) {
    if (startupBandwidthNotice != null && reason in setOf(
            WatchdogReason.BUFFERING_NO_LOAD, WatchdogReason.BUFFERING_NO_PROGRESS)) return
    if (firstFrameRecovery.ownsRecovery || recovering || audioRecoveryJob?.isActive == true || optionMenu || error != null || reloadPending) return
    val generation = sessionGeneration
    val recoveryPosition = position
    val mpvLoad = mpvBackend?.diagnosticLoadIdentity().takeIf { activeEngine == "mpv" }
    val bufferedAtHit = mpvState.bufferedPositionMs
    recordPathFailure(PlaybackFailureReason.WATCHDOG, reason.name)
    recoverAutomatically("watchdog:${reason.name}", generation,
        stillNeeded = {
            val waitingForMpvCache = mpvLoad != null &&
                (reason == WatchdogReason.BUFFERING_NO_LOAD || reason == WatchdogReason.BUFFERING_NO_PROGRESS)
            !playbackPaused() && seekConfirmation == null && !seekInFlight && !seekHoldActive &&
                (mpvLoad == null || (mpvBackend?.diagnosticLoadIdentity() == mpvLoad &&
                    com.lumina.tv.player.mpvEndAllowsRecovery(mpvState.endKind))) &&
                if (waitingForMpvCache) {
                    isActuallyStalled && mpvState.cacheSpeedBytesPerSecond == 0L && mpvState.bufferedPositionMs == bufferedAtHit
                } else position == recoveryPosition || isActuallyStalled || !firstFrameRendered
        }) {
        val retryPath = currentPath ?: return@recoverAutomatically
        if (retryAvailablePath(retryPath, pathFailures) {
                enginePinned = retryPath.engine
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
                reportError("当前播放路径恢复失败，请重试或更换内核、片源")
                return@recoverAutomatically
            }
        }
        reloadForceTranscode = currentPath?.delivery == PlaybackDelivery.TRANSCODE
        requestPlaybackReload(generation)
    }
}
