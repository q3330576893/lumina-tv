package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.LuminaUserAgent
import com.lumina.tv.data.logSourceUserAgent
import com.lumina.tv.data.sourceUserAgent
import com.lumina.tv.player.MpvTlsPolicy
import com.lumina.tv.player.MpvRetirementFence
import com.lumina.tv.player.RetirementBlockedException
import com.lumina.tv.player.Media3DecoderRetirements
import com.lumina.tv.player.ServerCertificateErrors
import com.lumina.tv.player.isCertificateFailure
import android.view.Surface
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.key.type
import androidx.media3.common.C
import androidx.media3.common.Player
import com.lumina.tv.player.PlaybackAnalytics
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.PlaybackCache
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.DeviceCodecCapabilities
import com.lumina.tv.player.Anime4kConfig
import com.lumina.tv.player.MpvPlayerController
import com.lumina.tv.player.PlaybackLoadDetails
import com.lumina.tv.player.PlaybackLoadKey
import com.lumina.tv.player.shouldSyncMpvAudioTrack
import com.lumina.tv.player.PlaybackRangeProbe
import com.lumina.tv.player.OptionalVttDataSourceFactory
import com.lumina.tv.player.PlaybackPath
import com.lumina.tv.player.renewSoftwareRetryPermit
import com.lumina.tv.player.readDisplayHdrTypes
import com.lumina.tv.player.supportsContentHdr
import com.lumina.tv.player.displayHdrDiagnostic
import com.lumina.tv.player.PlaybackDelivery
import com.lumina.tv.player.PlaybackFailureReason
import com.lumina.tv.player.selectPlaybackEngine
import com.lumina.tv.player.Media3ResourcePlan
import com.lumina.tv.player.Media3SourceWiring
import com.lumina.tv.player.AudioCodecMatrix
import com.lumina.tv.player.AudioSupport
import com.lumina.tv.player.AudioOutputConfidence
import com.lumina.tv.player.AudioOutputSnapshot
import com.lumina.tv.player.sameTrackMemoryIdentity
import com.lumina.tv.player.trackMemoryIdentity
import com.lumina.tv.player.TrackMapping
import com.lumina.tv.player.TrackMappingContext
import com.lumina.tv.player.preferredAudioStream
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import com.lumina.tv.ui.screens.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

internal fun PlayerController.loadSource(
    forceTranscode: Boolean,
    sourceId: String? = currentSourceId,
    audioStreamIndex: Int? = playbackSource?.takeIf { it.id == sourceId }?.let { source ->
        pendingManualAudio?.takeIf { matchesCurrentManual(it, source) &&
            sameTrackMemoryIdentity(it.identity, trackMemoryIdentity(source, "Audio")) }?.index
            ?: AppRuntime.prefs?.audioTrackFor(item.id, source)
    },
) {
    val exo = media3Player
    if (!instanceJob.isActive) return
    val c = client ?: return
    val previousGeneration = sessionGeneration
    val previousSource = playbackSource
    val audioForPreparation = pendingManualAudio?.takeIf { matchesCurrentManual(it, previousSource) &&
        sameTrackMemoryIdentity(it.identity, trackMemoryIdentity(previousSource, "Audio")) }
    val subtitleForPreparation = pendingManualSubtitle?.takeIf { matchesCurrentManual(it, previousSource) &&
        sameTrackMemoryIdentity(it.identity, trackMemoryIdentity(previousSource, "Subtitle")) }
    val droppedManualSelection = pendingManualAudio != null && audioForPreparation == null ||
        pendingManualSubtitle != null && subtitleForPreparation == null
    pendingManualAudio = null
    pendingManualSubtitle = null
    audioMapping = TrackMapping(emptyList())
    subtitleMapping = TrackMapping(emptyList())
    selectedAudioStreamIndex = null
    reportStopInAppScope()
    // A native hw->sw retry is part of this same automatic path attempt.
    val recoveryAlreadyAcquired = reloadUsesRecoveryAttempt
    reloadUsesRecoveryAttempt = false
    reloadPending = false
    media3LoadGeneration = -1
    loadStartedAt = android.os.SystemClock.elapsedRealtime()
    requestedBitrateBps = null
    startupBandwidthNotice = null
    bytesLoaded = 0L
    estimatedBitrate = 0L
    readyAt = 0L
    firstFrameAt = 0L
    firstFrameRendered = false
    setTunnelingEnabled(false)
    watchdog.reset()
    // Snapshot before releasing either engine. Zero is a valid restoration point.
    val loadIntent = pendingStartIntent ?: recoveryStartIntent
    val resumePosition = loadIntent.positionMs(item.positionTicks / 10_000L)
    lastRequestedStartMs = resumePosition
    audioRecoveryJob?.cancel()
    audioRecoveryJob = null
    cancelCreditsCountdown("load")
    speedState = speedState.forNewLoad()
    loadJob?.cancel()
    rangeProbeJob?.cancel()
    loadWorkJob.cancel()
    loadWorkJob = SupervisorJob(instanceJob)
    val generation = loadCoordinator.beginLoad(sourceId)
    firstFrameRecovery.beginLoad(generation, android.os.SystemClock.elapsedRealtime())
    frameObservation = firstFrameRecovery.observation
    prewarm.invalidate()
    prewarmJob?.cancel()
    prewarmJob = null
    playbackLoadPermit = null
    seekConfirmationJob?.cancel()
    seekConfirmation = null
    pendingSeekTarget = null
    seekTimeoutJob?.cancel()
    seekInFlight = false
    lastPlayerPositionMs = null
    position = 0L
    duration = 0L
    media3PositionAvailable = false
    currentTarget = null
    val details = PlaybackLoadDetails(PlaybackLoadKey(generation, item.id, sourceId))
    loadDetails = details
    error = null
    playbackStatusNotice = null
    activeVideoDecoder = null
    dvDecoderPath = null
    failurePhase = "解析"
    playbackDiagnostics.begin(generation, loadStartedAt)
    bindAudioOutput(sourceId, null, activeEngine, generation)
    erikaBackend?.release("external-load-replaced")
    erikaBackend = null
    erikaState = com.lumina.tv.player.erika.ErikaPlayerController.State()
    mpvBackend?.release("external-load-replaced")
    mpvBackend = null
    mpvState = MpvPlayerController.State()
    // Keep decoder callbacks attached until stop/clear has drained the old physical load.
    val retiringPlayer = media3Player
    detachPlaybackAnalytics(retiringPlayer)
    retiringPlayer?.let { exo ->
        val exoRetirement = Media3DecoderRetirements.begin(exo)
        MpvRetirementFence.track(exoRetirement)
        runCatching {
            exo.pause()
            exo.stop()
            exo.clearMediaItems()
        }.fold(
            onSuccess = { Media3DecoderRetirements.finish(exo, exoRetirement) },
            onFailure = { Media3DecoderRetirements.fail(exo, exoRetirement, it) },
        )
    }
    PageLog.add("playback reload session=${playbackDiagnostics.sessionId} load=${playbackDiagnostics.identity} gen=$generation fromGen=${generation - 1} positionMs=$resumePosition engine=$activeEngine")
    playStartAt = android.os.SystemClock.elapsedRealtime()
    phaseTimes = JSONObject().put("identity", playbackDiagnostics.identityJson())
        .put("strmResumeFallback", strmResumeFallback ?: JSONObject.NULL)
        .put("loadToReadyMs", JSONObject.NULL)
        .put("loadToFirstFrameMs", JSONObject.NULL)
        .put("readyToFirstFrameMs", JSONObject.NULL)
        .put("firstFrameMs", JSONObject.NULL)
    loadJob = instanceScope.launch {
        updateStalled(false)
        firstFrameRendered = false
        updateLoading(false)
        updateStalled(true)
        bufferingTimedOut = false
        try {
            MpvRetirementFence.awaitPermit()
            if (!isCurrentLoad(generation) || reloadPending) return@launch
            retireMedia3Player(retiringPlayer, "load-replaced")
            media3Player = null
            activeTrackSelector = null
            // release is also fenced; never reuse the authority from before that retirement.
            val retirementPermit = MpvRetirementFence.awaitPermit()
            val loadPermit = loadCoordinator.grantPermit(generation, retirementPermit) ?: return@launch
            if (!isCurrentLoad(generation) || reloadPending) return@launch
            playbackLoadPermit = loadPermit
            val maxStreamingBitrate = AppRuntime.prefs?.maxStreamingBitrate ?: 120_000_000L
            val strategy = AppRuntime.prefs?.sourceStrategy ?: com.lumina.tv.data.SourceStrategy()
            val preparedTracks = c.preparePlaybackTracks(item.id, sourceId, audioStreamIndex, strategy,
                audioForPreparation, subtitleForPreparation)
            if (!isCurrentLoad(generation) || reloadPending || !loadCoordinator.resolveSource(generation, preparedTracks.source.id)) return@launch
            details.bindSource(preparedTracks.source.id)
            if (client === c && AppRuntime.client === c && preparedTracks.availableSources.isNotEmpty()) {
                mediaSources = preparedTracks.availableSources
            }
            val requestVariant = loadCoordinator.requestVariant
            val cachedTarget = if (requestVariant.stage == 0) c.cachedPlaybackTarget(item.id, forceTranscode, sourceId, preparedTracks.intent.audioIndex, forceDirectNext, maxStreamingBitrate, strategy,
                loadIntent, resumePosition, manualAudioStreamSelection, trackIntent = preparedTracks.intent)
                else null
            if (requestVariant.stage != 0) PageLog.add("prewarm miss nextId=${item.id} reason=fallback_request")
            val resolvedTarget = cachedTarget ?: c.resolvePlayback(
                    item, forceTranscode, sourceId, loadIntent, preparedTracks.intent.audioIndex,
                    forceDirect = forceDirectNext,
                    removeSubtitleParams = requestVariant.removeSubtitleParams,
                    preferDirectStreamUrl = requestVariant.preferDirectStreamUrl,
                    manualAudioStreamSelection = manualAudioStreamSelection,
                    maxStreamingBitrate = maxStreamingBitrate,
                    strategy = strategy,
                    preparedTracks = preparedTracks,
                    playbackInfoCapture = details.playbackInfoCapture,
                )
            // Cached negotiation is reusable; runtime measurements belong to this load only.
            val target = resolvedTarget.copy(negotiationDiagnostics = JSONObject(resolvedTarget.negotiationDiagnostics.toString()))
            logSourceUserAgent(target.headers)
            if (!isCurrentLoad(generation)) { PageLog.add("stale callback dropped gen=$generation/cur=$sessionGeneration"); return@launch }
            if (reloadPending || !loadCoordinator.resolveSource(generation, target.source.id)) return@launch
            phaseTimes.put("compatMappingMs", android.os.SystemClock.elapsedRealtime() - playStartAt)
            details.acceptTarget(target)
            currentTarget = target
            recordTimelineDiagnostics(target.timeline.position(null))
            lastRequestedStartMs = target.startPositionMs
            PageLog.add("timeline requestStartMs=$resumePosition playMethod=${target.playMethod} direct=${target.direct} sourceId=${target.source?.id} url=${target.url.substringBefore('?').take(120)}")
            phaseTimes.put("requestedStartMs", resumePosition)
                .put("playMethod", target.playMethod)
                .put("direct", target.direct)
            failurePhase = "连接"
            currentSourceId = target.source?.id ?: sourceId
            playbackSource = target.source
            pendingManualAudio = audioForPreparation?.forLoad(item.id, target.source, manualTrackInstance,
                previousGeneration, generation, trackMemoryIdentity(target.source, "Audio"))
            pendingManualSubtitle = subtitleForPreparation?.forLoad(item.id, target.source, manualTrackInstance,
                previousGeneration, generation, trackMemoryIdentity(target.source, "Subtitle"))
            if (droppedManualSelection || audioForPreparation != null && pendingManualAudio == null ||
                subtitleForPreparation != null && pendingManualSubtitle == null) {
                playbackStatusNotice = "片源版本无法验证或轨道已变化，已按默认规则播放，请重新选择音轨/字幕"
            }
            val sourceVideoRange = target.source?.streams?.firstOrNull { it.type == "Video" }?.videoRangeType.orEmpty().uppercase()
            AppRuntime.currentVideoRange = when {
                sourceVideoRange.contains("DOVI") || sourceVideoRange.contains("DOLBY") || sourceVideoRange == "DV" -> "DV"
                sourceVideoRange.contains("HLG") -> "HLG"
                sourceVideoRange.contains("HDR10") || sourceVideoRange.contains("HDR") -> "HDR10"
                else -> "SDR"
            }
            val targetIsHls = target.url.contains("master.m3u8", true) || target.url.contains(".m3u8", true)
            val hlsRemuxTried = targetIsHls && target.mode != com.lumina.tv.data.PlaybackMode.Transcode
            phaseTimes.put("hlsRemuxTried", hlsRemuxTried)
            if (target.mode == com.lumina.tv.data.PlaybackMode.Transcode) transcodeFallbackTried = true
            rangeProbeJob = launchLoadWork launch@ {
                val probeResult = runCatching { PlaybackRangeProbe.probe(target.url, target.headers, c.playbackHttpClient) }
                    .getOrElse { JSONObject().put("error", it.javaClass.simpleName) }
                if (isCurrentLoad(generation) && currentTarget === target) {
                    details.rangeProbeDiagnostics = probeResult
                    phaseTimes.put("rangeProbe", probeResult)
                }
            }
            if (!isCurrentLoad(generation)) return@launch
            val defaultAudio = target.source.audioStreams.firstOrNull { it.index == target.audioStreamIndex }
                ?: target.source?.audioStreams?.firstOrNull()
            val audioCodec = listOfNotNull(defaultAudio?.codec, defaultAudio?.profile).joinToString(" ").lowercase()
            val codecMime = audioMime(audioCodec)
            val audioEncoding = AudioCodecMatrix.encoding(codecMime, audioCodec)
            audioSupport = AudioCodecMatrix.support(
                context, audioEncoding, defaultAudio?.channels ?: 2, defaultAudio?.sampleRate ?: 0, audioCaps,
                codecMime,
            )
            // Keep format and display capability in diagnostics; mpv requires an explicit engine choice.
            val videoStreamForDv = target.source?.streams?.firstOrNull { it.type == "Video" }
            val rangeType = videoStreamForDv?.videoRangeType.orEmpty().uppercase()
            val isDolbyVision = rangeType.contains("DOVI") || videoStreamForDv?.dvProfile != null
            val isDvP7 = isDolbyVision &&
                (videoStreamForDv?.dvProfile == 7 || rangeType.contains("WITHEL") || rangeType.contains("WITH EL"))
            val sourceKey = target.source?.id ?: sourceId ?: item.id
            val plannedAudio = audioRecoveryTrack?.takeIf { audioRecoverySourceId == sourceKey }
                ?.let { "media3:${it.group.id}:${it.index}" }
                ?: preferredAudioStream(target.audioStreamIndex, AppRuntime.prefs?.preferredAudioLanguage,
                    target.source?.audioStreams.orEmpty())?.index?.toString()
                ?: target.audioStreamIndex?.toString()
            val path = PlaybackPath(sourceKey, activeEngine, when {
                target.playMethod.equals("Transcode", true) -> PlaybackDelivery.TRANSCODE
                target.playMethod.equals("DirectStream", true) -> PlaybackDelivery.DIRECT_STREAM
                else -> PlaybackDelivery.DIRECT_PLAY
            }, plannedAudio, audioDecodeMode, badHttpFallbackStage)
            val displayHdrTypes = readDisplayHdrTypes(context)
            val contentHdr = rangeType.takeUnless { isDolbyVision }
            val isHdr = rangeType.contains("HDR") || rangeType.contains("HLG")
            val dvCapability = DeviceCodecCapabilities.supportsDolbyVision
            val hdrCapability = isHdr && supportsContentHdr(displayHdrTypes, rangeType) == true
            val erikaRequested = (enginePinned ?: AppRuntime.prefs?.playerEngine) == "erika"
            val erikaUnavailable = com.lumina.tv.player.erika.erikaUnavailableReason(context, target.source, erikaInitializationFailed)
            val selectedEngine = if (erikaRequested && erikaUnavailable == null && !pathFailures.excludes(path.copy(engine = "erika"))) "erika"
                else selectPlaybackEngine(AppRuntime.prefs?.playerEngine, enginePinned,
                    path, pathFailures, mpvInstalled && !mpvInitializationFailed)
            if (erikaRequested && erikaUnavailable != null) audioDecodeNotice = "$erikaUnavailable，已切回 Media3"
            if (selectedEngine == null) {
                throw EmbyException("当前片源的播放路径均已失败，请重试或更换片源、音轨")
            }
            val tunnelingEligible = if (isDolbyVision) dvCapability else isHdr && hdrCapability
            val enableTunnelingForLoad = selectedEngine == "media3" && tunnelingEligible && !tunnelingFallbackTried
            val tunnelingActuallyEnabled = enableTunnelingForLoad && setTunnelingEnabled(true)
            PageLog.add(
                "media3Tunneling decision gen=$generation range=$rangeType dv=$isDolbyVision " +
                    "dvCap=$dvCapability hdrCap=$hdrCapability engine=$selectedEngine " +
                    "eligible=$tunnelingEligible enabled=$tunnelingActuallyEnabled fallbackTried=$tunnelingFallbackTried",
            )
            currentPath = path.copy(engine = selectedEngine)
            val video = target.source?.streams?.firstOrNull { it.type == "Video" }
            val videoResolution = video?.let { stream ->
                if (stream.width != null && stream.height != null) "${stream.width}x${stream.height}" else null
            } ?: target.source?.resolution
            PageLog.add("engineDecision codec=${video?.codec} res=$videoResolution dvProfile=${video?.dvProfile} dvRange=${video?.videoRangeType} hwDv=${DeviceCodecCapabilities.supportsDolbyVision} engine=$selectedEngine")
            phaseTimes.put("engineDecision", JSONObject()
                .put("codec", video?.codec ?: JSONObject.NULL)
                .put("resolution", videoResolution ?: JSONObject.NULL)
                .put("dvProfile", video?.dvProfile ?: JSONObject.NULL)
                .put("videoRange", video?.videoRangeType ?: JSONObject.NULL)
                .put("hwDv", DeviceCodecCapabilities.supportsDolbyVision)
                .put("displayHdr", displayHdrDiagnostic(displayHdrTypes)?.let(::JSONArray) ?: JSONObject.NULL)
                .put("dvProfile7", isDvP7)
                .put("displaySupportsContentHdr", contentHdr?.let { supportsContentHdr(displayHdrTypes, it) } ?: JSONObject.NULL)
                .put("engine", selectedEngine))
            if (isDvP7 && !softDecodeNoticeShown) {
                audioDecodeNotice = if (selectedEngine == "mpv") "Dolby Vision Profile 7，已按你的选择使用 mpv"
                    else "Dolby Vision Profile 7，先尝试 Media3；如无法播放可手动切换 mpv"
                softDecodeNoticeShown = true
            }
            if (isDolbyVision && !isDvP7 && !DeviceCodecCapabilities.supportsDolbyVision) {
                dvDecoderPath = "hevc-fallback"
            }
            if (audioCodec.isNotBlank() && audioSupport == AudioSupport.UNSUPPORTED && !softDecodeNoticeShown) {
                audioDecodeNotice = "当前音轨（${audioCodec.trim().ifBlank { "未知 codec" }}）本机可能无法解码，可切换其他音轨或避免直通"
                softDecodeNoticeShown = true
            }
            activeEngine = selectedEngine
            bindAudioOutput(target.source?.id ?: sourceId, null, selectedEngine, generation)
            currentResolution = target.source?.resolution
                ?: if (target.direct) null else "转码"
            val cacheLimit = AppRuntime.prefs?.playbackCacheBytes ?: 512L * 1024L * 1024L
            PlaybackCache.setLimit(cacheLimit)
            val observedClient = c.playbackHttpClient.newBuilder().eventListenerFactory(playbackHttpTrace).build()
            val upstreamFactory = OkHttpDataSource.Factory(observedClient)
                .setUserAgent(LuminaUserAgent.VALUE.takeIf { target.headers.sourceUserAgent() == null })
                .setDefaultRequestProperties(target.headers)
            val cacheFactory = if (cacheLimit > 0L) PlaybackCache.dataSourceFactory(context, upstreamFactory) else null
            val customKey = if (targetIsHls) null else target.source?.let { source -> PlaybackCache.mediaKey(
                AppRuntime.session?.baseUrl ?: AppRuntime.prefs?.baseUrl.orEmpty(),
                AppRuntime.session?.userId ?: AppRuntime.prefs?.userId.orEmpty(),
                item.id,
                source,
                target,
            ) }
            val targetCacheFactory = cacheFactory.takeIf { customKey != null }
            val subs = target.source?.streams
                ?.filter { it.type == "Subtitle" && it.isExternal }
                .orEmpty()
            val srcId = target.source?.id
            if (activeEngine == "erika") {
                openErika(target, generation)
            } else if (activeEngine == "mpv") {
                val anime4kMode = AppRuntime.prefs?.anime4kMode ?: "off"
                val rangeForAnime4k = videoStreamForDv?.videoRangeType.orEmpty().uppercase()
                val metadataForAnime4k = listOfNotNull(
                    videoStreamForDv?.profile,
                    videoStreamForDv?.displayTitle,
                    videoStreamForDv?.title,
                ).joinToString(" ").uppercase().filter(Char::isLetterOrDigit)
                val transferForAnime4k = videoStreamForDv?.colorTransfer.orEmpty().uppercase().filter(Char::isLetterOrDigit)
                val anime4kIsDolbyVision = isDolbyVision || metadataForAnime4k.contains("DOVI") ||
                    metadataForAnime4k.contains("DOLBYVISION") || metadataForAnime4k.contains("DVHE") ||
                    metadataForAnime4k.contains("DVH1")
                val anime4kIsHdr = isHdr || rangeForAnime4k.contains("PQ") ||
                    metadataForAnime4k.contains("HDR") || transferForAnime4k == "PQ" ||
                    transferForAnime4k.contains("2084") || transferForAnime4k.contains("HLG") ||
                    transferForAnime4k.contains("ARIBSTDB67")
                val anime4kVideoHeight = video?.height
                    ?: Regex("\\d{3,4}x(\\d{3,4})", RegexOption.IGNORE_CASE).find(videoResolution.orEmpty())
                        ?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?: Regex("\\b(\\d{3,4})p\\b", RegexOption.IGNORE_CASE).find(videoResolution.orEmpty())
                        ?.groupValues?.getOrNull(1)?.toIntOrNull()
                val anime4kShaderNames = when (anime4kMode) {
                    "efficiency" -> listOf(
                        "Anime4K_Clamp_Highlights.glsl",
                        "Anime4K_Restore_CNN_S.glsl",
                        "Anime4K_Upscale_CNN_x2_S.glsl",
                    )
                    "quality" -> listOf(
                        "Anime4K_Clamp_Highlights.glsl",
                        "Anime4K_Restore_CNN_M.glsl",
                        "Anime4K_Upscale_CNN_x2_M.glsl",
                    )
                    else -> emptyList()
                }
                val anime4kConfig = when {
                    anime4kMode == "off" -> Anime4kConfig.Off
                    anime4kIsDolbyVision -> {
                        PageLog.add("anime4k skip reason=dv")
                        Anime4kConfig.Off
                    }
                    anime4kIsHdr -> {
                        PageLog.add("anime4k skip reason=hdr")
                        Anime4kConfig.Off
                    }
                    anime4kVideoHeight == null || anime4kVideoHeight > 1080 -> {
                        PageLog.add("anime4k skip reason=resolution")
                        Anime4kConfig.Off
                    }
                    else -> {
                        val shaderPaths = ensureAnime4kShaders(context, anime4kShaderNames)
                        if (shaderPaths.isNullOrEmpty()) {
                            PageLog.add("anime4k shader copy failed")
                            Anime4kConfig.Off
                        } else Anime4kConfig(shaderPaths)
                    }
                }
                mpvBackend?.release("new-external-load")
                mpvState = MpvPlayerController.State()
                val caBundle = MpvTlsPolicy.platformCaBundle(context.cacheDir)
                if (!isCurrentLoad(generation)) { caBundle.delete(); return@launch }
                val backend = MpvPlayerController(context, generation, caBundle, c.playbackHttpClient, onSoftwareRetry = { owner, load, needed, retry ->
                    if (mpvBackend === owner && isCurrentLoad(load.generation)) {
                        recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, "mpv-native-first-frame-timeout")
                        val retryWithProgressSession = {
                            if (needed()) {
                                playbackDiagnostics.retry(load, android.os.SystemClock.elapsedRealtime())
                                playbackDiagnostics.recovery(load, android.os.SystemClock.elapsedRealtime(), "mpv-software-retry-retire")
                                reportStopInAppScope()
                                speedState = speedState.forNewLoad()
                                owner.setSpeed(speedState.userSpeed)
                                retry()
                            }
                        }
                        if (recoveryAlreadyAcquired) {
                            if (needed()) {
                                PageLog.add("automaticRecovery reuse=mpv-software-retry gen=$generation attempts=${recoveryBudget.attempts}")
                                retryWithProgressSession()
                            }
                        } else {
                            recoverAutomatically("mpv-software-retry", generation, stillNeeded = needed, action = retryWithProgressSession)
                        }
                    }
                }, onSoftwareRetryRetired = { owner, load, retirement, needed, start ->
                    loadJob = instanceScope.launch {
                        try {
                            val resumed = renewSoftwareRetryPermit(retirement, MpvRetirementFence, loadCoordinator, load.generation,
                                isCurrent = { mpvBackend === owner && isCurrentLoad(load.generation) &&
                                    !reloadPending && loadCoordinator.sourceId == srcId && needed() },
                                install = { freshPermit -> playbackLoadPermit = freshPermit },
                                start = start)
                            if (!resumed && mpvBackend === owner && isCurrentLoad(load.generation) && !reloadPending) {
                                phaseTimes.put("softwareRetry", "cancelled_before_permit")
                                updateStalled(false)
                                reportError("播放恢复已取消，请重试或更换内核、片源")
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: com.lumina.tv.player.RetirementBlockedException) {
                            if (mpvBackend === owner && isCurrentLoad(load.generation) && !reloadPending) {
                                details.recordFailure(failure)
                                recordPathFailure(PlaybackFailureReason.INITIALIZATION, "native-retirement-failed")
                                updateStalled(false)
                                reportError("播放资源释放失败，请重启应用后重试")
                            }
                        }
                    }
                }, hasLoadPermit = {
                    isCurrentLoad(generation) && !reloadPending && loadCoordinator.accepts(playbackLoadPermit)
                }, autoSoftwareRetry = AppRuntime.prefs?.autoSoftwareRetry ?: true, desiredPlaying = {
                    loadCoordinator.playingFor(generation)?.takeIf { isCurrentLoad(generation) && !reloadPending }
                }, onPhysicalLoad = { owner, load, paused ->
                    if (mpvBackend === owner && isCurrentLoad(load.generation) && !reloadPending) {
                        progressSession = c.reportStart(item.id, target.startPositionMs, srcId, target.playMethod,
                            target.playSessionId, paused = paused)
                    }
                }, onState = { owner, load, state ->
                    if (!isCurrentLoad(load.generation) || reloadPending || mpvBackend !== owner || activeEngine != "mpv") {
                        PageLog.add("stale callback dropped gen=$generation/cur=$sessionGeneration")
                        return@MpvPlayerController
                    }
                    if (playbackDiagnostics.identity != load && (playbackDiagnostics.identity?.physicalId ?: 0L) > 0L) {
                        target.resetTimeline()
                        lastPlayerPositionMs = null
                        position = 0L
                        duration = 0L
                        firstFrameRendered = false
                        firstFrameAt = 0L
                        seekConfirmationJob?.cancel()
                        seekConfirmation = null
                    }
                    playbackDiagnostics.activate(load, android.os.SystemClock.elapsedRealtime())
                    playbackDiagnostics.buffering(load, state.buffering, android.os.SystemClock.elapsedRealtime(), "mpv.buffering")
                    phaseTimes.put("identity", playbackDiagnostics.identityJson())
                    audioOutputLedger.bindTrack(owner.currentAudioEmbyIndex()?.toString())
                    val outputBinding = audioOutputLedger.current()?.binding
                    if (outputBinding != null) {
                        val outputReadback = owner.diagnosticReadback(load)
                        val outputParams = listOf("audio-out-params/format", "audio-out-params/channels", "audio-out-params/samplerate")
                            .filter { !outputReadback[it].isNullOrBlank() && outputReadback[it] !in setOf("null", "unknown", "unavailable") }
                        val ao = outputReadback["current-ao"]?.takeIf { it.isNotBlank() && it !in setOf("null", "unknown", "unavailable") }
                        val confidence = when {
                            ao != null && outputParams.isNotEmpty() -> AudioOutputConfidence.OBSERVED
                            ao != null || outputParams.isNotEmpty() -> AudioOutputConfidence.SUSPICIOUS
                            else -> AudioOutputConfidence.UNKNOWN
                        }
                        audioOutputLedger.record(AudioOutputSnapshot(
                            binding = outputBinding,
                            sampledAtElapsedRealtimeMs = android.os.SystemClock.elapsedRealtime(),
                            confidence = confidence,
                            values = outputReadback,
                        ))
                    }
                    val becameReady = state.ready && !mpvState.ready
                    if (becameReady || state.trackListChanged) mpvMenuTrackRevision++
                    val pendingAudio = pendingManualAudio
                    val mappedSource = playbackSource
                    val hasPendingManualAudio = pendingAudio != null && mappedSource != null &&
                        matchesCurrentManual(pendingAudio, mappedSource)
                    mpvState = state
                    if (shouldSyncMpvAudioTrack(
                            state.ready,
                            becameReady,
                            state.trackListChanged,
                            hasPendingManualAudio,
                        )) {
                        rememberConfirmedAudio(owner.currentAudioEmbyIndex())
                    }
                    if (state.ready && (becameReady || state.trackListChanged || pendingManualSubtitle != null)) {
                        rememberConfirmedSubtitle(owner.currentSubtitleEmbyIndex())
                    }
                    if (state.subtitleNotice != null) {
                        playbackStatusNotice = state.subtitleNotice
                        if (state.subtitleNotice.contains("CERT_INVALID")) ServerCertificateErrors.record(c.baseUrl)
                        if (state.subtitleFallbackToAuto) subtitlePreference = "auto"
                    }
                    state.httpHeadersNotice?.let { playbackStatusNotice = it }
                    if (state.endKind == com.lumina.tv.player.MpvEndKind.UNKNOWN) {
                        playbackStatusNotice = "播放已停止（结束原因未知），可重试或更换片源"
                    }
                    if (state.ready && !state.buffering) {
                        onTimelineFirstFrame(target, android.os.SystemClock.elapsedRealtime())
                        playbackDiagnostics.firstFrame(load, android.os.SystemClock.elapsedRealtime(), "mpv.ready (no rendered-frame callback)")
                    }
                    if (state.ready && !state.buffering && !firstFrameRendered) {
                        firstFrameRecovery.frame(firstFrameRecovery.observation, android.os.SystemClock.elapsedRealtime())
                        firstFrameRendered = true
                        matchDisplayFrameRate(currentSurface, mpvBackend?.containerFps())
                        firstFrameAt = android.os.SystemClock.elapsedRealtime()
                        if (readyAt == 0L) readyAt = firstFrameAt
                        val loadToReadyMs = (readyAt - loadStartedAt).coerceAtLeast(0L)
                        val loadToFirstFrameMs = (firstFrameAt - loadStartedAt).coerceAtLeast(0L)
                        val readyToFirstFrameMs = (firstFrameAt - readyAt).coerceAtLeast(0L)
                        phaseTimes.put("loadToReadyMs", loadToReadyMs)
                            .put("loadToFirstFrameMs", loadToFirstFrameMs)
                            .put("readyToFirstFrameMs", readyToFirstFrameMs)
                            .put("firstFrameMs", loadToFirstFrameMs)
                    }
                    observeTimelinePosition(target, owner.observedPositionMs(), state.durationMs,
                        android.os.SystemClock.elapsedRealtime())
                    isPlaying = state.playing && !state.buffering
                    // mpv buffering means paused-for-cache/startup, not background cache fill.
                    updateStalled(state.buffering && (state.playing || !state.ready) && !state.ended && state.error == null)
                    updateLoading(state.cacheSpeedBytesPerSecond > 0L)
                    watchdog.onPlaybackStateChanged(if (isActuallyStalled) Player.STATE_BUFFERING else if (state.ready) Player.STATE_READY else Player.STATE_IDLE)
                    if (state.audioSilentCodec != null && audioMpvKey() in audioMpvAttempts) {
                        recordPathFailure(PlaybackFailureReason.AUDIO_OUTPUT, "audio-output-unavailable")
                        if (!recordAudioMpvFailure()) {
                            handleMpvFailure(MpvPlayerController.FailureKind.DECODING,
                                "mpv audio path failed (${state.audioSilentCodec})", generation)
                        }
                        return@MpvPlayerController
                    }
                    if (state.ended) {
                        reportStopInAppScope()
                        startAutoNext()
                    }
                    if (state.error != null) {
                        handleMpvFailure(state.failureKind ?: MpvPlayerController.FailureKind.LOAD, state.error, generation)
                    }
                }, anime4k = anime4kConfig, audioDecodeMode = audioDecodeMode, audioCaps = audioCaps).also { mpvBackend = it }
                if (!loadCoordinator.accepts(loadPermit)) return@launch
                val initialization = backend.initialize()
                if (initialization is MpvPlayerController.InitializationResult.Failed) {
                    handleMpvFailure(MpvPlayerController.FailureKind.INITIALIZATION, initialization.reason, generation)
                    return@launch
                }
                backend.setVolumePercent(playerVolumePercent)
                backend.diagnosticLoadIdentity()?.let { load ->
                    playbackDiagnostics.activate(load, android.os.SystemClock.elapsedRealtime())
                    phaseTimes.put("identity", playbackDiagnostics.identityJson())
                }
                val mpvAudioStreams = playbackSource?.audioStreams
                    ?: mediaSources.firstOrNull { it.id == currentSourceId }?.audioStreams
                    ?: mediaSources.firstOrNull()?.audioStreams.orEmpty()
                backend.setTrackMappingContext(TrackMappingContext(originalFile = target.originalFile,
                    negotiatedIndex = target.audioStreamIndex, singleOutput = !target.direct), target.trackIntent?.subtitleIndex)
                backend.setAudioStreams(mpvAudioStreams)
                val mpvSubtitleStreams = playbackSource?.subtitleStreams
                    ?: mediaSources.firstOrNull { it.id == currentSourceId }?.subtitleStreams
                    ?: mediaSources.firstOrNull()?.subtitleStreams.orEmpty()
                backend.setSubtitleStreams(mpvSubtitleStreams)
                val subtitleSp = when { subScale >= 2.3f -> 38.4f; subScale >= 1.9f -> 32f; subScale >= 1.5f -> 25.6f; subScale >= 1.2f -> 20.8f; else -> 16f }
                backend.setSubtitleFontSize((subtitleSp * context.resources.displayMetrics.density).toInt())
                backend.setSubtitleStyle(subtitleColor, subtitleOutline, subtitlePosition, subtitleBg)
                backend.setAudioTrack(target.audioStreamIndex ?: -1)
                val resolvedSubtitle = target.trackIntent?.subtitlePreference ?: "auto"
                subtitlePreference = resolvedSubtitle
                when {
                    resolvedSubtitle == "off" || target.trackIntent?.requestedSubtitleIndex == -1 -> backend.disableSubtitle()
                    resolvedSubtitle.startsWith("track:") -> {
                        val index = resolvedSubtitle.removePrefix("track:").removePrefix("emby:").toIntOrNull()
                        if (index != null && mpvSubtitleStreams.any { it.index == index }) backend.setSubtitleTrack(index)
                        else backend.enableSubtitleAuto()
                    }
                    target.trackIntent?.subtitleIndex != null -> backend.setSubtitleTrack(target.trackIntent.subtitleIndex)
                    else -> backend.enableSubtitleAuto()
                }
                pendingStartIntent = null
                val surfaceDeadline = android.os.SystemClock.elapsedRealtime() + 1_500L
                while (currentSurface?.isValid != true && android.os.SystemClock.elapsedRealtime() < surfaceDeadline) {
                    delay(50)
                    if (!isCurrentLoad(generation)) return@launch
                }
                val surface = currentSurface?.takeIf { it.isValid }
                if (surface == null) {
                    handleMpvFailure(MpvPlayerController.FailureKind.SURFACE, "播放画面未就绪（Surface 未创建）", generation)
                    return@launch
                }
                if (!isCurrentLoad(generation) || !loadCoordinator.accepts(loadPermit)) { PageLog.add("stale callback dropped gen=$generation/cur=$sessionGeneration"); return@launch }
                backend.attachSurface(surface)
                if (!isCurrentLoad(generation) || reloadPending || mpvBackend !== backend) return@launch
                val externalSubtitles = subs.mapNotNull { stream ->
                    srcId?.let { c.subtitleUrl(item.id, it, stream.index, "vtt") }
                }
                backend.setExternalSubtitleIdentities(externalSubtitles.zip(subs.map { it.index }).toMap())
                backend.setSpeed(speedState.effectiveSpeed)
                backend.setAspectMode(resizeMode)
                if (!isCurrentLoad(generation) || !loadCoordinator.accepts(loadPermit)) { PageLog.add("stale callback dropped gen=$generation/cur=$sessionGeneration"); return@launch }
                backend.load(target.url, target.playerStartPositionMs, externalSubtitles, target.headers, paused = !desiredPlaying)
                pendingStartIntent = null
            } else {
                val configs = if (srcId == null) emptyList() else subs.map { st ->
                    androidx.media3.common.MediaItem.SubtitleConfiguration.Builder(
                        android.net.Uri.parse(c.subtitleUrl(item.id, srcId, st.index, "vtt"))
                    )
                        .setMimeType(androidx.media3.common.MimeTypes.TEXT_VTT)
                        .setId(com.lumina.tv.player.EXTERNAL_SUBTITLE_ID_PREFIX + st.index)
                        .setLabel(st.displayTitle ?: st.language ?: "字幕${st.index}")
                        .setLanguage(st.language)
                        .setSelectionFlags(if (st.isDefault) C.SELECTION_FLAG_DEFAULT else 0)
                        .build()
                }
                val subtitleHttpFactory = OkHttpDataSource.Factory(c.playbackHttpClient.newBuilder()
                    .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
                    .readTimeout(5, java.util.concurrent.TimeUnit.SECONDS).build())
                    .setUserAgent(LuminaUserAgent.VALUE)
                val optionalFactory = OptionalVttDataSourceFactory(
                    targetCacheFactory ?: upstreamFactory,
                    subtitleHttpFactory,
                    configs.associate { it.uri to it.id.orEmpty() },
                ) { id, reason ->
                    launchLoadWork launch@ {
                        if (isCurrentLoad(generation) && activeEngine == "media3") {
                            phaseTimes.put("rendererFailure", JSONObject().put("route", "TEXT")
                                .put("rendererType", "external-subtitle").put("sampleMime", "text/vtt")
                                .put("decoderName", JSONObject.NULL).put("trackIdentity", id).put("source", srcId)
                                .put("evidence", reason))
                            audioDecodeNotice = "外挂字幕加载失败，视频继续播放；可在字幕菜单换轨或关闭字幕"
                            PageLog.add("externalSubtitle action=empty-fallback id=$id reason=$reason")
                        }
                    }
                }
                val videoItem = androidx.media3.common.MediaItem.Builder().setUri(target.url)
                    .setMediaId("${item.id}:$generation")
                    .setSubtitleConfigurations(configs)
                    .apply { if (customKey != null) setCustomCacheKey(customKey) }
                    .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle(item.name).build())
                    .build()
                // Metadata is final and no old decoder exists before choosing resources or building.
                val totalMemMb = runCatching {
                    val info = android.app.ActivityManager.MemoryInfo()
                    context.getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(info)
                    (info.totalMem / (1024L * 1024L)).toInt()
                }.getOrDefault(0)
                if (!isCurrentLoad(generation) || !loadCoordinator.accepts(loadPermit)) return@launch
                val resourcePlan = Media3ResourcePlan.resolve(target.source, totalMemMb, fastStart, retirementPermit)
                requestedBitrateBps = resourcePlan.videoBitrateBps.takeIf { it > 0 }
                val sourceWiring = Media3SourceWiring(optionalFactory)
                val exo = createMedia3Player(resourcePlan, sourceWiring)
                val listenersReady = kotlinx.coroutines.CompletableDeferred<Unit>()
                media3ListenersReady = listenersReady
                media3Owner.set(exo)
                media3Player = exo
                media3LoadGeneration = generation
                val loadAnalytics = PlaybackAnalytics(loadStartedAt, accepts = { event ->
                    media3Owner.get() === exo && isCurrentLoad(generation) && !reloadPending &&
                        event.windowIndex in 0 until event.timeline.windowCount &&
                        event.timeline.getWindow(event.windowIndex, androidx.media3.common.Timeline.Window())
                            .mediaItem.mediaId == "${item.id}:$generation"
                })
                playbackAnalytics = loadAnalytics
                analyticsOwner = exo
                exo.addAnalyticsListener(loadAnalytics)
                // Listener effects must be installed before prepare can emit decoder/frame events.
                listenersReady.await()
                if (!isCurrentLoad(generation) || media3Player !== exo || !loadCoordinator.accepts(loadPermit)) return@launch
                val videoSource = sourceWiring.factory.createMediaSource(videoItem)
                subtitleSelectionApplied = false
                audioSelectionApplied = false
                selectedAudioStreamIndex = target.audioStreamIndex
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, target.trackIntent?.subtitlePreference == "off")
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .build()
                if (!isCurrentLoad(generation) || !loadCoordinator.accepts(loadPermit)) return@launch
                media3LoadGeneration = generation
                if (!loadCoordinator.commit(loadPermit) { playing ->
                    exo.playWhenReady = playing
                    progressSession = c.reportStart(item.id, target.startPositionMs, srcId, target.playMethod,
                        target.playSessionId, paused = !playing)
                }) return@launch
                exo.setMediaSource(videoSource)
                if (!isCurrentLoad(generation) || !loadCoordinator.accepts(loadPermit)) return@launch
                exo.prepare()
                pendingStartIntent = null
                target.playerStartPositionMs?.let(exo::seekTo)
                exo.setPlaybackSpeed(speedState.effectiveSpeed)
            }
        } catch (e: Exception) {
            val handled = finishPlaybackLoadFailure(e,
                ownsLoad = { isCurrentLoad(generation) && !reloadPending },
                updateStalled = this@loadSource::updateStalled,
                clearTarget = {
                    currentTarget = null
                    media3LoadGeneration = -1
                    rangeProbeJob?.cancel()
                },
            ) { message ->
                details.recordFailure(e)
                capturePlaybackFailure("load_error")
                if (failurePhase == "未知") failurePhase = "解析"
                // PlaybackInfo/HTTP negotiation is shared by both engines.
                if (isCertificateFailure(e)) showCertificateError(activeEngine)
                reportError(message)
            }
            if (!handled) PageLog.add("stale callback dropped gen=$generation/cur=$sessionGeneration")
        }
    }
}
