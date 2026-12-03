package com.lumina.tv.ui.screens.player

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.exoplayer.ExoPlayer
import com.lumina.tv.player.PlaybackErrorCategory
import com.lumina.tv.player.PlaybackErrorRoute
import com.lumina.tv.player.playbackErrorRoute
import com.lumina.tv.player.shouldRetryNetworkPlayback
import com.lumina.tv.player.playbackNetworkRetryDelayMs
import com.lumina.tv.player.shouldRecoverAudioWithoutSelection
import com.lumina.tv.player.classifyPlaybackError
import com.lumina.tv.player.classifyRendererFailure
import com.lumina.tv.player.RendererFailureRoute
import com.lumina.tv.player.PlaybackFailureReason
import com.lumina.tv.player.AudioFocusGuard
import com.lumina.tv.player.AudioSupport
import com.lumina.tv.player.AudioTrackCandidate
import com.lumina.tv.player.TrackMappingContext
import com.lumina.tv.player.Media3TrackKey
import com.lumina.tv.player.media3TrackMapping
import com.lumina.tv.player.media3OrderEvidence
import com.lumina.tv.player.candidateFor
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import com.lumina.tv.ui.screens.*

@Composable
internal fun PlayerMedia3ListenerEffect(c: PlayerController) = with(c) {
    val exo = media3Player
    val item = this.item

    DisposableEffect(exo, item.id) {
        if (exo == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onPlayerError(err: androidx.media3.common.PlaybackException) {
                if (currentExo !== exo || !isCurrentMedia3(exo)) return
                loadDetails.recordMedia3Failure(err, null)
                capturePlaybackFailure("Player.ERROR")
                val errorClass = classifyPlaybackError(err, client?.baseUrl.orEmpty())
                val rendererFailure = classifyRendererFailure(err, source = currentSourceId,
                    audioSupportUnsupported = audioSupport == AudioSupport.UNSUPPORTED)
                val decoderReadback = playbackDiagnostics.actualDecoder("media3", emptyMap())
                    .optJSONObject(if (rendererFailure.route == RendererFailureRoute.AUDIO) "audio" else "video")
                    ?.optString("value")?.takeUnless { it == "unknown" }
                phaseTimes.put("rendererFailure", rendererFailure.json().apply {
                    if (rendererFailure.route in setOf(RendererFailureRoute.AUDIO, RendererFailureRoute.VIDEO) &&
                        rendererFailure.evidence.decoderName == null) put("decoderName", decoderReadback ?: JSONObject.NULL)
                })
                android.util.Log.e("LuminaTV", "Media3 playback failed code=${err.errorCode}", err)
                PageLog.add("playbackError category=${errorClass.category.name} code=${err.errorCode} action=${errorClass.action}")
                failurePhase = when {
                    errorClass.category == PlaybackErrorCategory.NETWORK_TRANSIENT || errorClass.category == PlaybackErrorCategory.HTTP_PERMISSION -> "连接"
                    errorClass.category == PlaybackErrorCategory.PARSING -> "解封装"
                    errorClass.category == PlaybackErrorCategory.DECODING -> "解码"
                    else -> "未知"
                }
                loadDetails.lastPlaybackErrorJson = JSONObject()
                    .put("engine", activeEngine)
                    .put("errorCodeName", err.errorCodeName)
                    .put("errorCode", err.errorCode)
                    .put("category", errorClass.category.name)
                    .put("action", errorClass.action)
                    .put("message", err.message)
                    .put("decoderName", activeVideoDecoder ?: JSONObject.NULL)
                    .put("dolbyVision", playbackSource?.streams?.firstOrNull { it.type == "Video" }?.let {
                        it.videoRangeType.orEmpty().contains("DOVI", true) || it.dvProfile != null
                    } ?: false)
                    .put("dvProfile", playbackSource?.streams?.firstOrNull { it.type == "Video" }?.dvProfile ?: JSONObject.NULL)
                    .put("videoRangeType", playbackSource?.streams?.firstOrNull { it.type == "Video" }?.videoRangeType ?: JSONObject.NULL)
                    .put("decoderPath", dvDecoderPath ?: JSONObject.NULL)
                    .put("causes", JSONArray().apply {
                        generateSequence(err as Throwable?) { it.cause }
                            .forEach { put(it.message ?: it::class.java.name) }
                    })
                    .put("exceptionChain", android.util.Log.getStackTraceString(err))
                    .toString(2)
                val networkRetryDelay = if (shouldRetryNetworkPlayback(errorClass.category, networkRetryCount))
                    playbackNetworkRetryDelayMs(err, networkRetryCount) else null
                val errorRoute = playbackErrorRoute(errorClass.category)
                if (errorRoute == PlaybackErrorRoute.CERTIFICATE && rendererFailure.route == RendererFailureRoute.TLS) {
                    showCertificateError("media3")
                    return
                }
                if (errorRoute == PlaybackErrorRoute.AUTHENTICATION && rendererFailure.route == RendererFailureRoute.AUTH) {
                    audioRecoveryJob?.cancel()
                    audioRecoveryJob = null
                    recovering = false
                    playbackStatusNotice = null
                    failurePhase = "认证"
                    updateStalled(false)
                    reportError("登录已失效，请重新登录")
                    exo?.pause()
                    PageLog.add("playbackRecovery route=authentication action=terminal no-transcode")
                    return
                }
                if (audioRecoveryJob?.isActive == true) return
                when (rendererFailure.route) {
                    RendererFailureRoute.AUDIO -> {
                        requestAudioRecovery("media3-audio:${err.errorCodeName}")
                        return
                    }
                    RendererFailureRoute.VIDEO -> {
                        if (!firstFrameRendered) {
                            firstFrameRecovery.videoFailure(sessionGeneration)
                            tickFirstFrameRecovery(android.os.SystemClock.elapsedRealtime())
                            return
                        }
                        recordPathFailure(PlaybackFailureReason.DECODING, err.errorCodeName)
                        if (canTryMpvPath()) {
                            enginePinned = "mpv"
                            reloadForceTranscode = false
                            requestAutomaticReload(sessionGeneration, "media3-video:${err.errorCodeName}")
                        } else if (!retryAlternateSource(sessionGeneration, err.errorCodeName, PlaybackFailureReason.DECODING)) {
                            updateStalled(false)
                            reportError("视频解码失败，请更换内核或片源")
                        }
                        return
                    }
                    RendererFailureRoute.TEXT -> {
                        playbackDiagnostics.identity?.let { playbackDiagnostics.failure(it,
                            android.os.SystemClock.elapsedRealtime(), "subtitle-renderer", rendererFailure.json()) }
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
                        recoverAutomatically("subtitle-renderer", sessionGeneration) {
                            if (isCurrentMedia3(exo)) exo.prepare()
                        }
                        return
                    }
                    RendererFailureRoute.UNKNOWN -> {
                        recordPathFailure(PlaybackFailureReason.UNKNOWN, err.errorCodeName)
                        if (currentPath?.let(pathFailures::excludes) != true) {
                            requestAutomaticReload(sessionGeneration, "media3-unknown:${err.errorCodeName}")
                        } else {
                            updateStalled(false)
                            reportError("播放失败原因未明，请导出诊断后重试或更换片源")
                        }
                        return
                    }
                    else -> Unit // The existing origin-aware HTTP/TLS/container policy owns these errors.
                }
                val containerUnsupported = errorClass.category == PlaybackErrorCategory.PARSING
                val decodingUnsupported = errorClass.category == PlaybackErrorCategory.DECODING
                if (decodingUnsupported || containerUnsupported) {
                    recordPathFailure(if (decodingUnsupported) PlaybackFailureReason.DECODING else PlaybackFailureReason.PARSING, err.errorCodeName)
                }
                if (errorClass.category == PlaybackErrorCategory.HTTP_PERMISSION ||
                    (errorClass.category == PlaybackErrorCategory.NETWORK_TRANSIENT && networkRetryCount >= 2)) {
                    recordPathFailure(PlaybackFailureReason.HTTP, err.errorCodeName)
                }
                val currentPlaybackUrl = loadDetails.currentPlaybackUrl
                val currentIsHls = currentPlaybackUrl?.let {
                    it.contains("master.m3u8", true) || it.contains(".m3u8", true)
                } == true
                val isBadHttpStatus = err.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS &&
                    generateSequence(err as Throwable?) { it.cause }
                        .any { (it as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode == 400 }
                val rangeProbeDiagnostics = loadDetails.rangeProbeDiagnostics
                val probeContentType = (rangeProbeDiagnostics.opt("contentType") as? String)
                    .orEmpty().substringBefore(';').trim().lowercase()
                val directProbePending = containerUnsupported &&
                    currentPlaybackUrl?.contains(".m3u8", true) != true &&
                    rangeProbeDiagnostics.optString("state") == "pending"
                val nonVideoResponse = containerUnsupported &&
                    currentPlaybackUrl?.contains(".m3u8", true) != true &&
                    isDefinitelyNonMediaResponse(probeContentType)
                if (directProbePending) {
                    val generation = sessionGeneration
                    updateStalled(true)
                    error = null
                    launchLoadWork launch@ {
                        rangeProbeJob?.join()
                        if (!isCurrentLoad(generation) || activeEngine != "media3") return@launch
                        val rangeProbeDiagnostics = loadDetails.rangeProbeDiagnostics
                        val contentType = (rangeProbeDiagnostics.opt("contentType") as? String)
                            .orEmpty().substringBefore(';').trim().lowercase()
                        if (isDefinitelyNonMediaResponse(contentType)) {
                            val typeLabel = when {
                                contentType.startsWith("image/") -> "图片"
                                contentType.startsWith("text/") -> "网页或文本"
                                else -> "非视频内容（$contentType）"
                            }
                            failurePhase = "直链校验"
                            reportError("片源直链失效：服务器返回了$typeLabel（网盘链接可能已过期）")
                            rangeProbeDiagnostics.put("nonVideoResponse", true)
                            loadDetails.lastPlaybackErrorJson = JSONObject(loadDetails.lastPlaybackErrorJson.orEmpty())
                                .put("contentType", contentType)
                                .put("statusCode", rangeProbeDiagnostics.opt("status") ?: JSONObject.NULL)
                                .put("finalUrlHost", (rangeProbeDiagnostics.opt("finalUrlHost") as? String) ?: JSONObject.NULL)
                                .toString(2)
                            engineSwitchTrace.add("non-video-response:$contentType")
                            updateStalled(false)
                        } else {
                            recoverUnsupportedContainer(err.errorCodeName, generation)
                        }
                    }
                } else if (nonVideoResponse) {
                    val typeLabel = when {
                        probeContentType.startsWith("image/") -> "图片"
                        probeContentType.startsWith("text/") -> "网页或文本"
                        else -> "非视频内容（$probeContentType）"
                    }
                    failurePhase = "直链校验"
                    reportError("片源直链失效：服务器返回了$typeLabel（网盘链接可能已过期）")
                    rangeProbeDiagnostics.put("nonVideoResponse", true)
                    loadDetails.lastPlaybackErrorJson = JSONObject(loadDetails.lastPlaybackErrorJson.orEmpty())
                        .put("contentType", probeContentType)
                        .put("statusCode", rangeProbeDiagnostics.opt("status") ?: JSONObject.NULL)
                        .put("finalUrlHost", (rangeProbeDiagnostics.opt("finalUrlHost") as? String) ?: JSONObject.NULL)
                        .toString(2)
                    engineSwitchTrace.add("non-video-response:$probeContentType")
                    updateStalled(false)
                } else if (errorRoute == PlaybackErrorRoute.SOURCE_GONE) {
                    if (!retryAlternateSource(sessionGeneration, err.errorCodeName)) {
                        updateStalled(false)
                        val status = generateSequence(err as Throwable?) { it.cause }
                            .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
                            .firstOrNull()?.responseCode
                        reportError("当前片源不可用${status?.let { "（HTTP $it）" }.orEmpty()}，请选择其他版本")
                        PageLog.add("playbackRecovery route=source-gone action=terminal sourceFallback=unavailable")
                    }
                } else if (errorRoute == PlaybackErrorRoute.AUDIO_OUTPUT) {
                    PageLog.add("playbackRecovery route=audio-output action=audio-recovery")
                    requestAudioRecovery("media3-audio-output")
                } else if (errorRoute == PlaybackErrorRoute.RESOURCE_RETRY) {
                    val generation = sessionGeneration
                    updateStalled(true)
                    error = null
                    playbackStatusNotice = "音频资源已释放，正在恢复播放"
                    recoverAutomatically("media3-resource-reclaimed", generation, 300L) {
                        playbackStatusNotice = null
                        if (isCurrentMedia3(exo)) exo.prepare()
                    }
                } else if (networkRetryDelay != null) {
                    val retryIndex = networkRetryCount++
                    val generation = sessionGeneration
                    updateStalled(true)
                    error = null
                    playbackStatusNotice = "网络波动，${(networkRetryDelay + 999L) / 1_000L} 秒后重试（${retryIndex + 1}/2）"
                    recoverAutomatically("network", generation, networkRetryDelay) {
                        if (isCurrentMedia3(exo)) {
                            playbackStatusNotice = null
                            updateStalled(true)
                            exo.prepare()
                        }
                    }
                } else if (errorRoute == PlaybackErrorRoute.NETWORK_RETRY) {
                    updateStalled(false)
                    playbackStatusNotice = null
                    failurePhase = "网络"
                    reportError("媒体服务器暂时不可用，请稍后重试")
                    PageLog.add("playbackRecovery route=network-retry action=terminal retryLimit=2 retryAfterWithinBudget=${networkRetryDelay != null}")
                } else if (errorRoute == PlaybackErrorRoute.PERMISSION_DENIED) {
                    updateStalled(false)
                    reportError(if (errorClass.action == "refresh_link_or_change_source")
                        "片源服务器拒绝了播放请求，链接可能已过期，请刷新链接或切换片源"
                    else "媒体服务器拒绝了播放请求（权限或认证失败）")
                } else if (isBadHttpStatus && loadCoordinator.advanceHttp400(sessionGeneration)) {
                    updateStalled(true)
                    error = null
                    audioDecodeNotice = if (badHttpFallbackStage == 1) "HTTP 400，正在尝试移除字幕转码参数" else "字幕参数回退失败，正在尝试服务器直连地址"
                    engineSwitchTrace.add("http-400-fallback:$badHttpFallbackStage")
                    requestAutomaticReload(sessionGeneration, "media3:${err.errorCodeName}")
                } else if (containerUnsupported && currentIsHls && !directFallbackTried) {
                    directFallbackTried = true
                    forceDirectNext = true
                    degraded = false
                    enginePinned = null
                    reloadForceTranscode = false
                    updateStalled(true)
                    error = null
                    audioDecodeNotice = "转码流不可用，已改用直连播放"
                    engineSwitchTrace.add("direct-fallback:${err.errorCodeName}")
                    requestAutomaticReload(sessionGeneration, "media3:${err.errorCodeName}")
                } else if (containerUnsupported && currentIsHls) {
                    updateStalled(false)
                    reportError("该片源无法播放（转码流与直连都失败）")
                    engineSwitchTrace.add("container-terminal:hls:${err.errorCodeName}")
                } else if (containerUnsupported) {
                    recoverUnsupportedContainer(err.errorCodeName, sessionGeneration)
                } else if (!degraded) {
                    degraded = true
                    reloadForceTranscode = true
                    reportError("直连失败，自动切换转码…")
                    requestAutomaticReload(sessionGeneration, "media3:${err.errorCodeName}")
                } else if (!rebuildRetry && !containerUnsupported) {
                    reportError("媒体服务器转码流失败，重试转码路径…")
                    reloadForceTranscode = true
                    engineSwitchTrace.add("server-transcode-retry:${err.errorCodeName}")
                    val generation = sessionGeneration
                    recoverAutomatically("media3-rebuild", generation) {
                        rebuildRetry = true
                        requestPlaybackReload(generation)
                    }
                } else if (retryAlternateSource(sessionGeneration, err.errorCodeName)) {
                    // The existing ordered source fallback has taken ownership of this failure.
                } else if (decodingUnsupported && canTryMpvPath()) {
                    enginePinned = "mpv"
                    updateStalled(true)
                    error = null
                    val dvPathMessage = if (playbackSource?.streams?.firstOrNull { it.type == "Video" }?.let {
                            it.videoRangeType.orEmpty().contains("DOVI", true) || it.dvProfile != null
                        } == true) "；DV 解码路径=${dvDecoderPath ?: "待确认"}" else ""
                    audioDecodeNotice = "Media3 无法播放该文件（${err.errorCodeName}$dvPathMessage），已自动切换 mpv"
                    engineSwitchTrace.add("mpv-auto-fallback:${err.errorCodeName}")
                    reloadForceTranscode = false
                    requestAutomaticReload(sessionGeneration, "media3-decoding")
                } else {
                    updateStalled(false)
                    val cause = generateSequence(err as Throwable?) { it.cause }
                        .take(4).mapNotNull { it.message?.takeIf(String::isNotBlank) }.joinToString(" · ")
                    val srcInfo = playbackSource
                    val vCodec = srcInfo?.streams?.firstOrNull { it.type == "Video" }?.codec
                    val playbackUrlPath = runCatching {
                        android.net.Uri.parse(currentPlaybackUrl).path.orEmpty().takeLast(40)
                    }.getOrDefault("")
                    reportError(buildString {
                        append("URL=").append(playbackUrlPath).append("\n")
                        append("${failurePhase}阶段失败：")
                        append("播放失败：${err.errorCodeName}")
                        if (playbackSource?.streams?.firstOrNull { it.type == "Video" }?.let {
                                it.videoRangeType.orEmpty().contains("DOVI", true) || it.dvProfile != null
                            } == true) {
                            append("\nDV 解码路径=").append(dvDecoderPath ?: "待确认")
                        }
                        if (cause.isNotBlank()) append("\n").append(cause.take(180))
                        // 把容器/编码/尝试次数带出来，截图就能定位问题
                        append("\n容器=").append(srcInfo?.container ?: "?")
                            .append(" 编码=").append(vCodec ?: "?")
                            .append(" 版本=")
                        if (currentPlaybackUrl?.contains(".strm", true) == true || playbackSource?.directStreamUrl?.startsWith("http") == true) {
                            append(" STRM")
                        }
                        append(mediaSources.firstOrNull { it.id == currentSourceId }?.displayLabel ?: "默认")
                    }.let { message ->
                        val urlLine = message.substringBefore('\n')
                        message.substringAfter('\n') + "\n" + urlLine
                    })
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (currentExo !== exo || !isCurrentMedia3(exo)) return
                playbackDiagnostics.identity?.let { playbackDiagnostics.buffering(it, state == Player.STATE_BUFFERING,
                    android.os.SystemClock.elapsedRealtime(), "Media3.onPlaybackStateChanged:$state") }
                updateStalled(state == Player.STATE_BUFFERING && exo.playWhenReady)
                watchdog.onPlaybackStateChanged(state)
                failureObservation("state")
                if (state == Player.STATE_READY) {
                    completeMedia3AudioReady()
                    if (!phaseTimes.has("seekOffsetMs")) {
                        val actual = exo.currentPosition
                        val requested = lastRequestedStartMs
                        val offset = requested - actual
                        phaseTimes.put("readyPositionMs", actual).put("seekOffsetMs", offset)
                        PageLog.add("timeline ready gen=$sessionGeneration request=$requested actual=$actual offset=$offset duration=${exo.duration}")
                    }
                    if (readyAt == 0L) readyAt = android.os.SystemClock.elapsedRealtime()
                    val loadToReadyMs = (readyAt - loadStartedAt).coerceAtLeast(0L)
                    phaseTimes.put("loadToReadyMs", loadToReadyMs)
                    if (degraded) error = null
                } else if (state == Player.STATE_BUFFERING) {
                    playbackStatusNotice = null
                }
                if (state == Player.STATE_ENDED) {
                    reportStopInAppScope()
                    startAutoNext()
                }
            }

            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (currentExo !== exo || !isCurrentMedia3(exo)) return
                completeMedia3AudioReady()
                val embyAudio = playbackSource?.audioStreams.orEmpty()
                val embySubs = playbackSource?.subtitleStreams.orEmpty()
                val mediaAudio = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.flatMap { group ->
                    (0 until group.length).map { index -> group to index }
                }
                val mediaSubs = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.flatMap { group ->
                    (0 until group.length).map { index -> group to index }
                }
                val audioCandidates = mediaAudio.map { (group, index) ->
                    AudioTrackCandidate(group.mediaTrackGroup, index, group.getTrackFormat(index), group.isTrackSupported(index))
                }
                media3AudioCandidates = audioCandidates
                media3AudioSourceId = audioSourceKey()
                val target = currentTarget
                val original = target?.originalFile == true
                val table = media3TrackMapping(embyAudio, audioCandidates, TrackMappingContext(
                    originalFile = original, orderEvidence = media3OrderEvidence(original, playbackSource?.container),
                    negotiatedIndex = target?.audioStreamIndex, singleOutput = target?.direct == false))
                if (table != audioMapping) PageLog.add("Media3 audio mapping load=$sessionGeneration ${table.summary()}")
                audioMapping = table
                val textTable = media3TrackMapping(embySubs, mediaSubs.map { (group, index) ->
                    AudioTrackCandidate(group.mediaTrackGroup, index, group.getTrackFormat(index), group.isTrackSupported(index))
                }, TrackMappingContext(originalFile = original, negotiatedIndex = target?.trackIntent?.subtitleIndex,
                    singleOutput = target?.direct == false))
                if (textTable != subtitleMapping) PageLog.add("Media3 subtitle mapping load=$sessionGeneration ${textTable.summary()}")
                subtitleMapping = textTable
                val selectedSubtitleIndex = mediaSubs.firstOrNull { (group, index) -> group.isTrackSelected(index) }
                    ?.let { (group, index) -> textTable.embyFor(Media3TrackKey(group.mediaTrackGroup, index)) }
                rememberConfirmedSubtitle(selectedSubtitleIndex)
                selectedAudioStreamIndex = mediaAudio.firstOrNull { (group, index) -> group.isTrackSelected(index) }
                    ?.let { (group, index) -> table.embyFor(Media3TrackKey(group.mediaTrackGroup, index)) }
                bindAudioOutput(currentTarget?.source?.id ?: currentSourceId,
                    selectedAudioStreamIndex?.toString(), "media3", sessionGeneration)
                rememberConfirmedAudio(selectedAudioStreamIndex)
                if (!audioSelectionApplied && audioCandidates.isNotEmpty()) {
                    val streamIndex = target?.audioStreamIndex
                    val supportedCandidates = audioCandidates.filter { it.supported }
                    val recovered = audioRecoveryTrack?.takeIf { audioRecoverySourceId == audioSourceKey() }?.let { recovery ->
                        supportedCandidates.firstOrNull { it.group == recovery.group && it.index == recovery.index }
                    }
                    val mapped = streamIndex?.let { table.candidateFor(it, audioCandidates) }
                    val forced = recovered ?: mapped?.takeIf { it.supported }
                    val selected = forced ?: supportedCandidates.firstOrNull()
                    if (selected != null) {
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                            .addOverride(TrackSelectionOverride(selected.group, selected.index)).build()
                        audioSelectionApplied = true
                        val decision = if (forced != null) "forced" else "fallback-first"
                        PageLog.add("audioSel decision=$decision embyIndex=$streamIndex picked=${selected.index} supported=${supportedCandidates.size} total=${audioCandidates.size}")
                    } else if (supportedCandidates.isEmpty()) {
                        audioSelectionApplied = true
                    }
                }
                if (audioCandidates.isNotEmpty() && audioCandidates.none { it.supported }) {
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_AUDIO).build()
                    // isTrackSupported() reflects the renderer's sink configuration at this instant and
                    // can report false for a track that then plays fine. Clearing overrides and letting
                    // ExoPlayer select is enough; real audio failures still arrive on onPlayerError and
                    // route to AUDIO_OUTPUT recovery. Declaring the path failed here costs a working
                    // engine switch (and used to cascade into a dead end when mpv was also unavailable).
                    PageLog.add("audioCapability action=no-override-deferred supported=0 total=${audioCandidates.size}")
                }
                val sourceHasAudio = playbackSource?.audioStreams?.isNotEmpty() == true
                val selectedMediaAudio = mediaAudio.any { (group, index) -> group.isTrackSelected(index) }
                if (shouldRecoverAudioWithoutSelection(sourceHasAudio, selectedMediaAudio, noAudioRetryTried)) {
                    val generation = sessionGeneration
                    PageLog.add("audioCapability action=deferred-selection-check candidates=${audioCandidates.size}")
                    launchLoadWork launch@ {
                        delay(3_000)
                        val selectedAudioAfterWait = exo?.currentTracks?.groups.orEmpty()
                            .filter { it.type == C.TRACK_TYPE_AUDIO }
                            .any { group -> (0 until group.length).any(group::isTrackSelected) }
                        if (isCurrentLoad(generation) && activeEngine == "media3" &&
                            exo.playbackState == Player.STATE_READY &&
                            shouldRecoverAudioWithoutSelection(
                                sourceHasAudio = playbackSource?.audioStreams?.isNotEmpty() == true,
                                selectedAudioTrack = selectedAudioAfterWait,
                                recoveryAlreadyTried = noAudioRetryTried,
                            )
                        ) {
                            noAudioRetryTried = true
                            val audioGroupsExist = exo?.currentTracks?.groups.orEmpty()
                                .any { it.type == C.TRACK_TYPE_AUDIO && it.length > 0 }
                            val reason = if (audioGroupsExist) "audio-track-not-selected" else "missing-audio-track"
                            PageLog.add("audioCapability action=recover-after-selection-wait reason=$reason")
                            requestAudioRecovery(reason)
                        }
                    }
                }
                if (subtitleSelectionApplied) return
                // Use the same source-bound intent that was sent to PlaybackInfo.
                val resolvedSubtitle = currentTarget?.trackIntent?.subtitlePreference ?: "auto"
                subtitlePreference = resolvedSubtitle
                val textGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_TEXT && it.length > 0 }
                if (resolvedSubtitle == "off" || currentTarget?.trackIntent?.requestedSubtitleIndex == -1) {
                    subtitleSelectionApplied = true
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .build()
                    return
                }
                if (textGroups.isEmpty()) return
                val all = textGroups.flatMap { group ->
                    (0 until group.length).map { index -> Triple(group, index, group.getTrackFormat(index)) }
                }
                fun findSubtitle(key: String): Triple<Tracks.Group, Int, androidx.media3.common.Format>? {
                    val streamIndex = key.removePrefix("emby:").toIntOrNull() ?: return null
                    val mapped = subtitleMapping.playerFor(streamIndex) ?: return null
                    return all.singleOrNull { (group, index, _) -> group.mediaTrackGroup == mapped.group && index == mapped.index }
                }
                val selected = currentTarget?.trackIntent?.subtitleIndex?.let { findSubtitle("emby:$it") }
                if (resolvedSubtitle.startsWith("track:") && selected == null && currentTarget?.direct == true) {
                    playbackStatusNotice = "字幕对应关系不确定，可在菜单选择播放器字幕"
                }
                subtitleSelectionApplied = true
                if (selected != null) {
                    val (group, index, _) = selected
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                        .addOverride(TrackSelectionOverride(group.mediaTrackGroup, index))
                        .build()
                } else {
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                        .clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
                }
            }

            override fun onIsPlayingChanged(p: Boolean) {
                if (currentExo !== exo || !isCurrentMedia3(exo)) return
                isPlaying = p
                if (p) updateStalled(false)
                if (p) AudioFocusGuard.record("playback-resumed")
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (currentExo !== exo || !isCurrentMedia3(exo)) return
                desiredPlaying = media3DesiredPlayingAfterChange(desiredPlaying, playWhenReady, reason)
                if (!desiredPlaying) cancelCreditsCountdown("media3-pause:$reason")
                updateStalled(playWhenReady && exo.playbackState == Player.STATE_BUFFERING)
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) {
                    AudioFocusGuard.record("loss paused=${!playWhenReady}")
                }
            }
            override fun onIsLoadingChanged(loading: Boolean) {
                if (currentExo !== exo || !isCurrentMedia3(exo)) return
                updateLoading(loading)
            }

        }
        exo.addListener(listener)
        onDispose { exo.removeListener(listener) }
    }
}
