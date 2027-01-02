package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.LuminaUserAgent
import com.lumina.tv.data.logSourceUserAgent
import com.lumina.tv.data.sourceUserAgent
import com.lumina.tv.player.PlaybackRetirementFence
import com.lumina.tv.player.erika.erikaUnavailableReason
import com.lumina.tv.player.erika.ErikaStartup
import com.lumina.tv.player.erika.StartupMainMonitor
import android.os.SystemClock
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
import com.lumina.tv.data.cacheFactoryForPlayback
import com.lumina.tv.data.PlaybackMode
import com.lumina.tv.data.PlaybackRequestKey
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.DeviceCodecCapabilities
import com.lumina.tv.player.PlaybackLoadDetails
import com.lumina.tv.player.PlaybackLoadKey
import com.lumina.tv.player.PlaybackRangeProbe
import com.lumina.tv.player.OptionalVttDataSourceFactory
import com.lumina.tv.player.PlaybackPath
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import com.lumina.tv.ui.screens.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

private data class PlaybackCapabilities(
    val audio: AudioSupport,
    val displayHdr: IntArray?,
    val dolbyVision: Boolean,
    val erikaUnavailable: String?,
)

internal fun PlayerController.startRangeProbe(target: EmbyClient.PlaybackTarget, generation: Int) {
    val c = client ?: return
    if (!isCurrentLoad(generation) || reloadPending || currentTarget !== target) return
    val details = loadDetails
    if (rangeProbeJob != null) return
    if (activeEngine == "media3" && (target.url.contains(".m3u8", true) ||
            !PlaybackRangeProbe.needsProbe(details.rangeProbeDiagnostics))) return
    rangeProbeJob = launchLoadWork {
        val probeResult = try {
            withContext(Dispatchers.IO) {
                PlaybackRangeProbe.probe(target.url, target.headers, c.playbackHttpClient)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            JSONObject().put("error", failure.javaClass.simpleName)
        }
        if (isCurrentLoad(generation) && !reloadPending && currentTarget === target) {
            val observed = details.rangeProbeDiagnostics
            if (observed.optString("state") == "dataSource") {
                if (!PlaybackRangeProbe.needsProbe(observed)) return@launchLoadWork
                probeResult.put("dataSource", observed)
                for (field in listOf("contentType", "finalUrlHost")) {
                    if (!(observed.opt(field) as? String).isNullOrBlank()) probeResult.put(field, observed.opt(field))
                }
            }
            details.rangeProbeDiagnostics = probeResult
            phaseTimes.put("rangeProbe", probeResult)
            PageLog.add("rangeProbe gen=$generation engine=$activeEngine status=${probeResult.optInt("status", -1)}")
        }
    }
}

internal fun PlayerController.loadSource(
    forceTranscode: Boolean,
    sourceId: String? = currentSourceId,
    audioStreamIndex: Int? = playbackSource?.takeIf { it.id == sourceId }?.let { source ->
        pendingManualAudio?.takeIf { matchesCurrentManual(it, source) &&
            sameTrackMemoryIdentity(it.identity, trackMemoryIdentity(source, "Audio")) }?.index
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
    rangeProbeJob = null
    loadWorkJob.cancel()
    loadWorkJob = SupervisorJob(instanceJob)
    val generation = loadCoordinator.beginLoad(sourceId)
    transferProgress.begin(generation)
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
    // Keep decoder callbacks attached until stop/clear has drained the old physical load.
    val retiringPlayer = media3Player
    detachPlaybackAnalytics(retiringPlayer)
    retiringPlayer?.let { exo ->
        val exoRetirement = Media3DecoderRetirements.begin(exo)
        PlaybackRetirementFence.track(exoRetirement)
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
    // Preserve session evidence across engine reloads. Only observations and gates tied to
    // the previous physical load must expire before a new callback can use them.
    startupMonitor?.close()
    val startup = ErikaStartup(playStartAt, com.lumina.tv.player.erika.ErikaFailureRecorder(android.os.SystemClock::elapsedRealtime).apply {
        onFirst = { event ->
            PageLog.add("Erika first failure class=${event.exception.exceptionClass} operation=${event.operation} " +
                "source=${event.source} stage=${event.stage} atMs=${event.observedAtMs}")
        }
    })
    startupMonitor = null
    for (key in listOf("erikaStartup", "seekConfirmation", "seekOffsetMs", "readyPositionMs", "rendererFailure",
        "timeline", "progress", "engineDecision", "compatMappingMs", "requestedStartMs", "playMethod", "direct", "hlsRemuxTried",
        "firstFrameRecovery", "readyKind", "firstFramePositionMs", "decoderInitMs", "stableOutputMs", "rangeProbe")) {
        phaseTimes.remove(key)
    }
    erikaFallbacks.restore(phaseTimes, sourceId)
    phaseTimes.put("identity", playbackDiagnostics.identityJson())
        .put("erikaStartup", startup.json)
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
            suspend fun waitForRetirement(stage: String) = PlaybackRetirementFence.awaitLoadPermit { status ->
                PageLog.add("retirement $status stage=$stage gen=$generation pendingDecoders=${Media3DecoderRetirements.pendingDecoders()}")
            }
            waitForRetirement("stop")
            if (!isCurrentLoad(generation) || reloadPending) return@launch
            retireMedia3Player(retiringPlayer, "load-replaced")
            media3Player = null
            activeTrackSelector = null
            // release is also fenced; never reuse the authority from before that retirement.
            val retirementPermit = waitForRetirement("release")
            val loadPermit = loadCoordinator.grantPermit(generation, retirementPermit) ?: return@launch
            if (!isCurrentLoad(generation) || reloadPending) return@launch
            playbackLoadPermit = loadPermit
            val maxStreamingBitrate = AppRuntime.prefs?.maxStreamingBitrate ?: 120_000_000L
            val strategy = AppRuntime.prefs?.sourceStrategy ?: com.lumina.tv.data.SourceStrategy()
            val prepStart = SystemClock.elapsedRealtime()
            val initialVariant = loadCoordinator.requestVariant
            val request = PlaybackRequestKey(item.id, forceTranscode, sourceId, audioStreamIndex,
                forceDirectNext, maxStreamingBitrate, strategy, loadIntent, resumePosition, manualAudioStreamSelection,
                initialVariant.removeSubtitleParams, initialVariant.preferDirectStreamUrl, c.playbackCapabilities())
            val preparation = c.preparePlaybackStart(request, audioForPreparation, subtitleForPreparation,
                initialLoad = previousGeneration == 0)
            val preparedTracks = preparation.tracks
            val prepMs = SystemClock.elapsedRealtime() - prepStart
            if (!isCurrentLoad(generation) || reloadPending || !loadCoordinator.resolveSource(generation, preparedTracks.source.id)) return@launch
            if (previousGeneration == 0) subtitlePreference = preparedTracks.intent.subtitlePreference
            details.bindSource(preparedTracks.source.id)
            erikaFallbacks.restore(phaseTimes, preparedTracks.source.id)
            if (client === c && AppRuntime.client === c && preparedTracks.availableSources.isNotEmpty()) {
                mediaSources = preparedTracks.availableSources
            }
            val requestVariant = loadCoordinator.requestVariant
            val cachedTarget = if (requestVariant.stage == 0) withContext(Dispatchers.IO) {
                c.cachedPlaybackTarget(request.itemId, forceTranscode, sourceId, preparedTracks.intent.audioIndex,
                    request.forceDirect, maxStreamingBitrate, strategy, loadIntent, resumePosition,
                    request.manualAudioSelection, trackIntent = preparedTracks.intent, capabilities = request.capabilities)
            } else null
            if (!isCurrentLoad(generation) || reloadPending) return@launch
            if (requestVariant.stage != 0) PageLog.add("prewarm miss nextId=${item.id} reason=fallback_request")
            startup.preparation(prepMs, cachedTarget != null)
            val resolveStart = SystemClock.elapsedRealtime()
            val joined = if (cachedTarget == null && requestVariant == initialVariant &&
                request.forceDirect == forceDirectNext && request.manualAudioSelection == manualAudioStreamSelection)
                preparation.awaitTarget() else null
            if (!isCurrentLoad(generation) || reloadPending) return@launch
            val resolvedTarget = cachedTarget ?: joined ?: c.resolvePlayback(
                    item, forceTranscode, sourceId, loadIntent, preparedTracks.intent.audioIndex,
                    forceDirect = forceDirectNext,
                    removeSubtitleParams = requestVariant.removeSubtitleParams,
                    preferDirectStreamUrl = requestVariant.preferDirectStreamUrl,
                    manualAudioStreamSelection = manualAudioStreamSelection,
                    maxStreamingBitrate = maxStreamingBitrate,
                    strategy = strategy,
                    preparedTracks = preparedTracks,
                    playbackInfoCapture = details.playbackInfoCapture,
                    capabilities = request.capabilities,
                )
            startup.resolved(SystemClock.elapsedRealtime() - resolveStart)
            startup.json.put("probeReused", preparedTracks.reusedProbe).put("negotiationJoined", joined != null)
            logSourceUserAgent(resolvedTarget.headers)
            if (!isCurrentLoad(generation)) { PageLog.add("stale callback dropped gen=$generation/cur=$sessionGeneration"); return@launch }
            if (reloadPending || !loadCoordinator.resolveSource(generation, resolvedTarget.source.id)) return@launch
            val targetIsHls = resolvedTarget.url.contains(".m3u8", ignoreCase = true)
            // Keep the original URL. Measurements must not mutate the cached negotiation.
            val copyStart = SystemClock.elapsedRealtime()
            val target = withContext(Dispatchers.IO) {
                resolvedTarget.copy(negotiationDiagnostics = runCatching {
                    JSONObject(resolvedTarget.negotiationDiagnostics.toString())
                }.getOrDefault(JSONObject()))
            }
            if (!isCurrentLoad(generation) || reloadPending) return@launch
            startup.json.put("diagnosticCopyMs", SystemClock.elapsedRealtime() - copyStart)
            phaseTimes.put("compatMappingMs", android.os.SystemClock.elapsedRealtime() - playStartAt)
            details.acceptTarget(target)
            currentTarget = target
            recordTimelineDiagnostics(target.timeline.position(null))
            lastRequestedStartMs = target.startPositionMs
            PageLog.add("timeline requestStartMs=$resumePosition playMethod=${target.playMethod} direct=${target.direct} sourceId=${target.source?.id} scheme=${target.url.substringBefore(':', "unknown").take(12)}")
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
            diagnosticVideoRange = when {
                sourceVideoRange.contains("DOVI") || sourceVideoRange.contains("DOLBY") || sourceVideoRange == "DV" -> "DV"
                sourceVideoRange.contains("HLG") -> "HLG"
                sourceVideoRange.contains("HDR10") || sourceVideoRange.contains("HDR") -> "HDR10"
                else -> "SDR"
            }
            AppRuntime.playbackContext.update(runtimeContextToken, range = diagnosticVideoRange)
            val hlsRemuxTried = targetIsHls && target.mode != PlaybackMode.Transcode
            phaseTimes.put("hlsRemuxTried", hlsRemuxTried)
            if (target.mode == PlaybackMode.Transcode) transcodeFallbackTried = true
            if (!isCurrentLoad(generation)) return@launch
            val defaultAudio = target.source.audioStreams.firstOrNull { it.index == target.audioStreamIndex }
                ?: target.source?.audioStreams?.firstOrNull()
            val audioCodec = listOfNotNull(defaultAudio?.codec, defaultAudio?.profile).joinToString(" ").lowercase()
            val codecMime = audioMime(audioCodec)
            val audioEncoding = AudioCodecMatrix.encoding(codecMime, audioCodec)
            val capabilityStart = SystemClock.elapsedRealtime()
            val caps = audioCaps
            val (support, displayHdrTypes, dvCapability, unavailable) = withContext(Dispatchers.IO) {
                PlaybackCapabilities(AudioCodecMatrix.support(context, audioEncoding, defaultAudio?.channels ?: 2,
                    defaultAudio?.sampleRate ?: 0, caps, codecMime),
                    readDisplayHdrTypes(context), DeviceCodecCapabilities.supportsDolbyVision,
                    erikaUnavailableReason(context, target.source))
            }
            if (!isCurrentLoad(generation) || reloadPending) return@launch
            startup.json.put("capabilityMs", SystemClock.elapsedRealtime() - capabilityStart)
            audioSupport = support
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
            val contentHdr = rangeType.takeUnless { isDolbyVision }
            val isHdr = rangeType.contains("HDR") || rangeType.contains("HLG")
            val hdrCapability = isHdr && supportsContentHdr(displayHdrTypes, rangeType) == true
            val preference = AppRuntime.prefs?.playerEngine ?: "auto"
            val fallback = erikaFallbacks[sourceKey]
            erikaFallbacks.restore(phaseTimes, sourceKey)
            val erikaUnavailable = fallback?.reason ?: unavailable
            val explicitErika = (enginePinned ?: preference) == "erika" && erikaUnavailable == null
            val selectedEngine = selectPlaybackEngine(preference, enginePinned, path, pathFailures, erikaUnavailable == null)
            if ((enginePinned ?: preference) == "erika" && erikaUnavailable != null && fallback == null) {
                audioDecodeNotice = "$erikaUnavailable，已切回 Media3"
            }
            if (selectedEngine == null) {
                throw EmbyException("当前片源的播放路径均已失败，请重试或更换片源、音轨")
            }
            val alreadyTraced = fallback != null && previousSource?.id == sourceKey && activeEngine == "erika"
            if (!alreadyTraced && (selectedEngine != activeEngine ||
                    (enginePinned ?: preference) == "erika" && erikaUnavailable != null && fallback == null)) {
                val reason = when {
                    fallback != null -> "fallbackReason=${fallback.reason}"
                    erikaUnavailable != null && (enginePinned ?: preference) == "erika" -> "unavailable=$erikaUnavailable"
                    selectedEngine == "erika" && !explicitErika -> "media3 path excluded"
                    enginePinned != null -> "pinned=$enginePinned"
                    else -> "preference=$preference"
                }
                traceEngineSwitch(activeEngine, selectedEngine, sourceKey, reason)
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
            PageLog.add("engineDecision codec=${video?.codec} res=$videoResolution dvProfile=${video?.dvProfile} dvRange=${video?.videoRangeType} hwDv=$dvCapability engine=$selectedEngine")
            phaseTimes.put("engineDecision", JSONObject()
                .put("codec", video?.codec ?: JSONObject.NULL)
                .put("resolution", videoResolution ?: JSONObject.NULL)
                .put("dvProfile", video?.dvProfile ?: JSONObject.NULL)
                .put("videoRange", video?.videoRangeType ?: JSONObject.NULL)
                .put("hwDv", dvCapability)
                .put("displayHdr", displayHdrDiagnostic(displayHdrTypes)?.let(::JSONArray) ?: JSONObject.NULL)
                .put("dvProfile7", isDvP7)
                .put("displaySupportsContentHdr", contentHdr?.let { supportsContentHdr(displayHdrTypes, it) } ?: JSONObject.NULL)
                .put("engine", selectedEngine))
            if (isDolbyVision && !isDvP7 && !dvCapability) {
                dvDecoderPath = "hevc-fallback"
            }
            if (fallback == null && audioCodec.isNotBlank() && audioSupport == AudioSupport.UNSUPPORTED && !softDecodeNoticeShown) {
                audioDecodeNotice = "当前音轨（${audioCodec.trim().ifBlank { "未知 codec" }}）本机可能无法解码，可切换其他音轨或避免直通"
                softDecodeNoticeShown = true
            }
            activeEngine = selectedEngine
            startup.selected(selectedEngine)
            bindAudioOutput(target.source?.id ?: sourceId, null, selectedEngine, generation)
            currentResolution = target.source?.resolution
                ?: if (target.direct) null else "转码"
            if (activeEngine == "erika") {
                startupMonitor = StartupMainMonitor(startup).also { monitor ->
                    monitor.start(context, traceLooper = AppRuntime.prefs?.startupLooperTracing == true)
                }
                phaseTimes.put("rangeProbe", JSONObject().put("state", "deferred"))
                PageLog.add("rangeProbe gen=$generation engine=erika deferred=firstFrame")
                openErika(target, generation, startup)
            } else {
                phaseTimes.put("rangeProbe", JSONObject().put("state", "deferred"))
                val cacheLimit = AppRuntime.prefs?.playbackCacheBytes ?: 512L * 1024L * 1024L
                val (upstreamFactory, cacheFactory, customKey) = withContext(Dispatchers.IO) {
                    val observedClient = c.playbackHttpClient.newBuilder().eventListenerFactory(playbackHttpTrace)
                        .addInterceptor { chain ->
                            val response = chain.proceed(chain.request())
                            if (!targetIsHls) {
                                val evidence = PlaybackRangeProbe.evidence(response, "dataSource")
                                scope.launch {
                                    if (isCurrentLoad(generation) && !reloadPending && currentTarget === target &&
                                        (details.rangeProbeDiagnostics.optString("state") == "pending" ||
                                            !PlaybackRangeProbe.needsProbe(evidence))) {
                                        details.rangeProbeDiagnostics = evidence
                                        phaseTimes.put("rangeProbe", evidence)
                                        if (!PlaybackRangeProbe.needsProbe(evidence)) rangeProbeJob?.cancel()
                                    }
                                }
                            }
                            response
                        }.build()
                    val upstreamFactory = OkHttpDataSource.Factory(observedClient)
                        .setUserAgent(LuminaUserAgent.VALUE.takeIf { target.headers.sourceUserAgent() == null })
                        .setDefaultRequestProperties(target.headers)
                    val (cache, key) = cacheFactoryForPlayback(cacheLimit, targetIsHls, mediaKey = {
                        PlaybackCache.mediaKey(c.baseUrl, c.userId, request.itemId, target.source, resolvedTarget)
                    }) {
                        PlaybackCache.setLimit(cacheLimit)
                        PlaybackCache.dataSourceFactory(context, upstreamFactory)
                    }
                    Triple(upstreamFactory, cache, key)
                }
                if (!isCurrentLoad(generation) || reloadPending || !loadCoordinator.accepts(loadPermit)) return@launch
                val targetCacheFactory = cacheFactory.takeIf { customKey != null }
                val subs = target.source.subtitleStreams.filter { it.isExternal }
                val srcId = target.source.id
                val configs = subs.map { st ->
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
                    com.lumina.tv.player.observeMediaTransfers(targetCacheFactory ?: upstreamFactory, transferProgress, generation),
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
                val memory = runCatching { context.getSystemService(android.app.ActivityManager::class.java) }.getOrNull()
                val isLowRamDevice = runCatching { memory?.isLowRamDevice == true }.getOrDefault(false)
                val totalMemMb = runCatching {
                    val info = android.app.ActivityManager.MemoryInfo()
                    memory?.getMemoryInfo(info)
                    (info.totalMem / (1024L * 1024L)).toInt()
                }.getOrDefault(0)
                if (!isCurrentLoad(generation) || !loadCoordinator.accepts(loadPermit)) return@launch
                val resourcePlan = Media3ResourcePlan.resolve(target.source, totalMemMb, fastStart, retirementPermit, isLowRamDevice)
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
            if (isCurrentLoad(generation)) startupMonitor?.close()
            val handled = finishPlaybackLoadFailure(e,
                text = context::getString,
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
