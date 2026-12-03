package com.lumina.tv.ui.screens.player

import com.lumina.tv.ui.components.requestTvFocus
import com.lumina.tv.data.PlaybackStartIntent
import com.lumina.tv.data.playbackReloadIntent
import com.lumina.tv.data.PlaybackProgressSession
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.LuminaUserAgent
import com.lumina.tv.data.logSourceUserAgent
import com.lumina.tv.data.sourceUserAgent
import com.lumina.tv.data.TimelinePosition
import com.lumina.tv.player.PendingSeekConfirmation
import com.lumina.tv.player.SeekConfirmation
import com.lumina.tv.player.CERTIFICATE_ERROR_MESSAGE
import com.lumina.tv.player.MpvTlsPolicy
import com.lumina.tv.player.MpvRetirementFence
import com.lumina.tv.player.RetirementBlockedException
import com.lumina.tv.player.Media3DecoderRetirements
import com.lumina.tv.player.ServerCertificateErrors
import com.lumina.tv.player.isCertificateFailure
import com.lumina.tv.player.HiddenPlaybackInputState
import com.lumina.tv.player.HiddenPlaybackEvent
import com.lumina.tv.player.HiddenPlaybackAction
import com.lumina.tv.player.reduceHiddenPlaybackInput
import com.lumina.tv.player.hiddenTouchEnabled
import com.lumina.tv.player.playbackControlsOverlayVisible
import com.lumina.tv.player.trickplayCanPresent
import android.os.Build
import android.content.Context
import android.view.Surface
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.lifecycle.Lifecycle
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.analytics.AnalyticsListener
import com.lumina.tv.player.PlaybackAnalytics
import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.player.PlaybackFailureInput
import com.lumina.tv.diag.PlaybackFailureStore
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.PlaybackCache
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.NextEpisodeResult
import com.lumina.tv.data.DeviceCodecCapabilities
import com.lumina.tv.data.MediaChapter
import com.lumina.tv.data.PlaybackMarkers
import com.lumina.tv.data.MediaSource
import com.lumina.tv.data.chooseSimilar
import com.lumina.tv.data.toSourceOption
import com.lumina.tv.player.AudioOutputRenderersFactory
import com.lumina.tv.player.Anime4kConfig
import com.lumina.tv.player.MpvPlayerController
import com.lumina.tv.player.MpvAvailabilityProbe
import com.lumina.tv.player.mpvLibrariesInstalled
import com.lumina.tv.player.PlaybackLoadDetails
import com.lumina.tv.player.PlaybackLoadKey
import com.lumina.tv.player.shouldSyncMpvAudioTrack
import com.lumina.tv.diag.DiagPayload
import com.lumina.tv.player.PlaybackRangeProbe
import com.lumina.tv.player.PlaybackHttpTrace
import com.lumina.tv.player.OptionalVttDataSourceFactory
import com.lumina.tv.player.PlaybackPath
import com.lumina.tv.player.PlaybackPathFailure
import com.lumina.tv.player.PlaybackPathFailures
import com.lumina.tv.player.renewSoftwareRetryPermit
import com.lumina.tv.player.playbackPathJson
import com.lumina.tv.player.retryAvailablePath
import com.lumina.tv.player.readDisplayHdrTypes
import com.lumina.tv.player.supportsContentHdr
import com.lumina.tv.player.displayHdrDiagnostic
import com.lumina.tv.player.PlaybackDelivery
import com.lumina.tv.player.PlaybackFailureReason
import com.lumina.tv.player.mpvWasExplicitlyRequested
import com.lumina.tv.player.selectPlaybackEngine
import com.lumina.tv.player.shouldAutomaticallyTryMpvAudioFallback
import com.lumina.tv.player.FirstFrameRecovery
import com.lumina.tv.player.FirstFrameStage
import com.lumina.tv.player.FirstFrameAction
import com.lumina.tv.player.NextEpisodePrewarm
import com.lumina.tv.player.Media3ResourcePlan
import com.lumina.tv.player.Media3SourceWiring
import com.lumina.tv.player.PlaybackRecoveryBudget
import com.lumina.tv.player.PlayerLifecycle
import com.lumina.tv.player.PlaybackSpeedState
import com.lumina.tv.player.CreditsCountdown
import com.lumina.tv.player.creditsWindowStartMs
import com.lumina.tv.player.shouldCancelCreditsForSeek
import com.lumina.tv.player.ContainerRecovery
import com.lumina.tv.player.containerRecovery
import com.lumina.tv.player.containerMpvFallbackAllowed
import com.lumina.tv.player.playbackSourceJson
import com.lumina.tv.player.serverTranscodingAvailable
import com.lumina.tv.player.withStopPositionSample
import com.lumina.tv.player.PlaybackWatchdog
import com.lumina.tv.player.PlaybackLoadPermit
import com.lumina.tv.player.WatchdogReason
import com.lumina.tv.player.AudioCapabilities
import com.lumina.tv.player.selectedAudioForRouteChange
import com.lumina.tv.player.audioRouteNeedsRecovery
import com.lumina.tv.player.AudioCodecMatrix
import com.lumina.tv.player.AudioSupport
import com.lumina.tv.player.AudioOutputBinding
import com.lumina.tv.player.AudioOutputConfidence
import com.lumina.tv.player.AudioOutputSnapshot
import com.lumina.tv.player.AudioOutputSnapshotLedger
import com.lumina.tv.player.AudioTrackCandidate
import com.lumina.tv.player.ManualTrackSelection
import com.lumina.tv.player.TrackMemoryType
import com.lumina.tv.player.sameTrackMemoryIdentity
import com.lumina.tv.player.trackMemoryIdentity
import com.lumina.tv.player.TrackMapping
import com.lumina.tv.player.TrackMappingContext
import com.lumina.tv.player.Media3TrackKey
import com.lumina.tv.player.preferredAudioStream
import com.lumina.tv.player.resolveSubtitlePreference
import com.lumina.tv.player.detect
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import com.lumina.tv.ui.screens.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * State and commands for one playback screen instance. No CompositionLocal access.
 * The UI supplies host dependencies and owns effect registration/disposal.
 */
internal class PlayerController(
    val context: Context,
    val client: EmbyClient?,
    item: MediaItem,
    val scope: CoroutineScope,
    initialSourceId: String?,
    startIntent: PlaybackStartIntent,
    onBack: () -> Unit,
    onPlayNext: ((MediaItem) -> Unit)?,
    val inputMode: androidx.compose.ui.input.InputModeManager,
    val inputLifecycleOwner: androidx.lifecycle.LifecycleOwner,
) {
    var item by mutableStateOf(item)
    var initialSourceId by mutableStateOf(initialSourceId)
    var onBack by mutableStateOf(onBack)
    var onPlayNext by mutableStateOf(onPlayNext)

    var audioCaps by mutableStateOf(runCatching { detect(context) }.getOrDefault(AudioCapabilities(emptyMap())))

    var audioSupport by mutableStateOf(AudioSupport.DECODE_ONLY)

    var failedBufferingImages by mutableStateOf<Set<String>>(emptySet())

    var tmdbBackdrop by mutableStateOf<String?>(null)

    var controlsVisible by mutableStateOf(true)

    var controlHasFocus by mutableStateOf(false)

    var lastInteractionAt by mutableLongStateOf(android.os.SystemClock.elapsedRealtime())

    var clockText by mutableStateOf("")

    var isPlaying by mutableStateOf(true)

    var pauseIndicatorUntil by mutableStateOf(0L)

    var isActuallyStalled by mutableStateOf(false)

    var isLoading by mutableStateOf(false)

    var showStallOverlay by mutableStateOf(false)

    var position by mutableLongStateOf(0L)

    var duration by mutableLongStateOf(0L)

    var estimatedBitrate by mutableLongStateOf(0L)

    var seekStepSeconds by mutableIntStateOf(AppRuntime.prefs?.seekStepSeconds ?: 10)

    var error by mutableStateOf<String?>(null)

    var speedState by mutableStateOf(PlaybackSpeedState(AppRuntime.prefs?.defaultSpeed ?: 1.0f))

    var optionMenu by mutableStateOf(false)

    var quickPanel by mutableStateOf(QuickPanel.NONE)

    var exitPromptAt by mutableLongStateOf(0L)

    var showExitPrompt by mutableStateOf(false)

    var seasons by mutableStateOf<List<MediaItem>>(emptyList())

    var quickEpisodes by mutableStateOf<List<MediaItem>>(emptyList())

    var selectedSeasonId by mutableStateOf(item.seasonId)

    var seasonsLoading by mutableStateOf(false)

    var episodesLoading by mutableStateOf(false)

    var episodesLoadFailed by mutableStateOf(false)

    var episodeRetry by mutableIntStateOf(0)

    var episodePages by mutableStateOf(EpisodePickerPages<MediaItem>())

    var degraded by mutableStateOf(false)

    var audioDecodeMode by mutableStateOf(AppRuntime.prefs?.audioDecodeMode ?: "auto")

    var audioDecodeNotice by mutableStateOf<String?>(null)

    var playerVolumePercent by mutableIntStateOf((AppRuntime.prefs?.playerVolume ?: 100).coerceIn(0, 100))

    var lastAudibleVolumePercent by mutableIntStateOf((AppRuntime.prefs?.playerVolume ?: 100).let { if (it > 0) it.coerceAtMost(100) else 100 })

    var volumeOsdVisible by mutableStateOf(false)

    var volumeOsdUntil by mutableLongStateOf(0L)

    var activeAudioPassthrough by mutableStateOf(false)

    var passthroughVolumeAdjustments by mutableIntStateOf(0)

    var passthroughPromptShown by mutableStateOf(false)

    var passthroughPromptVisible by mutableStateOf(false)

    val inputSilenceUntil = android.os.SystemClock.elapsedRealtime() + 600L

    var lastMediaPlayPauseAt by mutableLongStateOf(-800L)

    var softDecodeNoticeShown by mutableStateOf(false)

    var rebuildRetry by mutableStateOf(false)

    var firstFrameRecovery by mutableStateOf(FirstFrameRecovery())

    var frameObservation by mutableStateOf(firstFrameRecovery.observation)

    // 保留用户本次播放明确选择的内核，后续重载不覆盖该选择。
    var enginePinned by mutableStateOf<String?>(null)

    val mpvInstalled = mpvLibrariesInstalled(context)

    var mpvInitializationFailed by mutableStateOf(false)

    val mpvAvailable get() = mpvInstalled && !mpvInitializationFailed

    var mpvMenuTrackRevision by mutableIntStateOf(0)

    // The resolved path selects the engine before loading; this is only the initial view.
    var activeEngine by mutableStateOf("media3")

    var mpvBackend by mutableStateOf<MpvPlayerController?>(null)

    var mpvState by mutableStateOf(MpvPlayerController.State())

    var currentSurface by mutableStateOf<Surface?>(null)

    var currentSurfaceSize by mutableStateOf<Pair<Int, Int>?>(null)

    var reloadKey by mutableIntStateOf(0)

    // 转码流（HLS）解析失败时改拉原文件直连
    var forceDirectNext by mutableStateOf(false)

    var directFallbackTried by mutableStateOf(false)

    val loadCoordinator = com.lumina.tv.player.PlaybackLoadCoordinator(initialSourceId)

    val badHttpFallbackStage by loadCoordinator::badHttpFallbackStage

    var manualAudioStreamSelection by mutableStateOf(false)

    var transcodeFallbackTried by mutableStateOf(false)

    // 同一部片可能有多个版本（不同压制/大小），一个播不了就换下一个
    var mediaSources by mutableStateOf<List<MediaSource>>(emptyList())

    var triedSources by mutableStateOf<Set<String>>(emptySet())

    var reloadForceTranscode by mutableStateOf(AppRuntime.prefs?.forceTranscode ?: false)

    var playbackSource by mutableStateOf<MediaSource?>(null)

    var noAudioRetryTried by mutableStateOf(false)

    var bufferingTimedOut by mutableStateOf(false)

    var showDiagExport by mutableStateOf(false)

    var showMpvConfirm by mutableStateOf(false)

    var playStartAt by mutableLongStateOf(android.os.SystemClock.elapsedRealtime())

    var engineSwitchTrace by mutableStateOf(mutableListOf<String>())

    var loadDetails by mutableStateOf(PlaybackLoadDetails(PlaybackLoadKey(0, item.id, initialSourceId)))

    var rangeProbeJob by mutableStateOf<Job?>(null)

    var networkRetryCount by mutableIntStateOf(0)

    var sessionGeneration by loadCoordinator::generation

    val playbackDiagnostics = com.lumina.tv.player.PlaybackDiagnostics { PageLog.add(it) }

    val playbackHttpTrace = PlaybackHttpTrace { playbackDiagnostics.identityJson() }

    val watchdog = PlaybackWatchdog()

    var mpvBufferProgress by mutableStateOf<Pair<Long, Long>?>(null)

    val recoveryBudget = PlaybackRecoveryBudget().apply { resetForNewItem() }

    val failureObservationClock = PlaybackObservationClock()

    var requestedBitrateBps by mutableStateOf<Long?>(null)

    val startupBandwidth = StartupBandwidthMonitor()

    var startupBandwidthNotice by mutableStateOf<String?>(null)

    init { PlaybackFailureStore.begin(context, playbackDiagnostics.sessionId) }

    val pathFailures = PlaybackPathFailures()

    var currentPath by mutableStateOf<PlaybackPath?>(null)

    var reloadPending by mutableStateOf(false)

    var reloadUsesRecoveryAttempt by mutableStateOf(false)

    val audioMpvAttempts = mutableSetOf<PlaybackPath>()

    val audioMpvFailures = mutableSetOf<PlaybackPath>()

    val audioAlternativeAttempts = mutableSetOf<String>()

    var audioRecoveryJob by mutableStateOf<Job?>(null)

    var audioRecoveryTrack by mutableStateOf<AudioTrackCandidate?>(null)

    var audioRecoverySourceId by mutableStateOf<String?>(null)

    var media3AudioCandidates by mutableStateOf<List<AudioTrackCandidate>>(emptyList())

    var media3AudioSourceId by mutableStateOf<String?>(null)

    var recovering by mutableStateOf(false)

    var loadStartedAt by mutableLongStateOf(0L)

    var readyAt by mutableLongStateOf(0L)

    var firstFrameAt by mutableLongStateOf(0L)

    var bytesLoaded by mutableLongStateOf(0L)

    val initialStartIntent = startIntent

    var recoveryStartIntent by mutableStateOf(initialStartIntent)

    var pendingStartIntent by mutableStateOf<PlaybackStartIntent?>(initialStartIntent)

    var desiredPlaying by loadCoordinator::desiredPlaying

    var currentTarget by mutableStateOf<EmbyClient.PlaybackTarget?>(null)

    var lastPlayerPositionMs by mutableStateOf<Long?>(null)

    var media3PositionAvailable by mutableStateOf(false)

    var strmRestartNoticePending by mutableStateOf(false)

    var strmRestartNoticeShown by mutableStateOf(false)

    var strmResumeFallback by mutableStateOf<JSONObject?>(null)

    var lastRequestedStartMs by mutableLongStateOf(0L)

    var loadJob by mutableStateOf<Job?>(null)

    var phaseTimes by mutableStateOf(JSONObject())

    var droppedFrames by mutableLongStateOf(0L)

    var renderedFrames by mutableLongStateOf(0L)

    var bufferingCount by mutableIntStateOf(0)

    var bufferingDurationMs by mutableLongStateOf(0L)

    var bufferingStartedAt by mutableLongStateOf(0L)

    var loadingStartedAt by mutableLongStateOf(0L)

    var loadingCount by mutableIntStateOf(0)

    var loadingDurationMs by mutableLongStateOf(0L)

    var dvDecoderPath by mutableStateOf<String?>(null)

    var activeVideoDecoder by mutableStateOf<String?>(null)

    var firstFrameRendered by mutableStateOf(false)

    var initialLoadPending by mutableStateOf(false)

    var tunnelingEnabled by mutableStateOf(false)

    var tunnelingFallbackTried by mutableStateOf(false)

    var resumedByBackground by mutableStateOf(false)

    var playbackStatusNotice by mutableStateOf<String?>(null)

    var failurePhase by mutableStateOf("未知")

    var currentSourceId by mutableStateOf(initialSourceId)

    var resizeMode by mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT)

    val prewarm = NextEpisodePrewarm()

    var prewarmJob by mutableStateOf<Job?>(null)

    var seekHint by mutableStateOf<String?>(null)

    var currentResolution by mutableStateOf<String?>(null)

    val seekStepMs get() = seekStepSeconds * 1000L

    var subScale by mutableFloatStateOf(AppRuntime.prefs?.subtitleScale ?: 1.0f)

    var subtitleColor by mutableIntStateOf(AppRuntime.prefs?.subtitleColor ?: android.graphics.Color.WHITE)

    var subtitleOutline by mutableStateOf(AppRuntime.prefs?.subtitleOutline ?: true)

    var subtitlePosition by mutableFloatStateOf(AppRuntime.prefs?.subtitlePosition ?: 0.08f)

    var subtitleBg by mutableStateOf(AppRuntime.prefs?.subtitleBg ?: false)

    var subtitlePreference by mutableStateOf(AppRuntime.prefs?.subtitlePreferenceFor(item.id, playbackSource))

    var subtitleOffsetMs by mutableLongStateOf(AppRuntime.prefs?.subtitleOffsetMs ?: 0L)

    var seekHoldActive by mutableStateOf(false)

    var hiddenInputState by mutableStateOf(HiddenPlaybackInputState())

    var seekInFlight by mutableStateOf(false)

    var pendingSeekTarget by mutableStateOf<Long?>(null)

    var seekTimeoutJob by mutableStateOf<Job?>(null)

    var seekConfirmation by mutableStateOf<PendingSeekConfirmation?>(null)

    var seekConfirmationJob by mutableStateOf<Job?>(null)

    var chapters by mutableStateOf<List<MediaChapter>>(emptyList())

    var playbackMarkers by mutableStateOf<PlaybackMarkers?>(null)

    var chapterPanel by mutableStateOf(false)

    var previewTargetMs by mutableStateOf<Long?>(null)

    var previewFrame by mutableStateOf<ByteArray?>(null)

    var previewActive by mutableStateOf(false)

    var previewRequestInFlight by mutableStateOf(false)

    var previewDisabled by mutableStateOf(false)

    var lastHoldPreviewAt by mutableLongStateOf(0L)

    var seekPreviewTargetMs by mutableStateOf<Long?>(null)

    var seekPreviewDir by mutableIntStateOf(0)

    var seekPreviewTierSec by mutableIntStateOf(0)

    var seekPreviewChapter by mutableStateOf<String?>(null)

    var seekPreviewJob by mutableStateOf<Job?>(null)

    var seekPreviewTimedOut by mutableStateOf(false)

    var seekCommitHintTargetMs by mutableStateOf<Long?>(null)

    fun cancelSeekPreview(reason: String) {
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

    fun maybeRefreshTrickplay(targetMs: Long) {
        val now = android.os.SystemClock.elapsedRealtime()
        // previewTargetMs is a LaunchedEffect key, so only advance it when the 700ms gate opens.
        if (!previewRequestInFlight && now - lastHoldPreviewAt >= 700L) {
            previewTargetMs = targetMs
            previewFrame = null
            lastHoldPreviewAt = now
        }
    }

    var subtitleSelectionApplied by mutableStateOf(false)

    var audioMapping by mutableStateOf(TrackMapping<Media3TrackKey>(emptyList()))

    var subtitleMapping by mutableStateOf(TrackMapping<Media3TrackKey>(emptyList()))

    var audioSelectionApplied by mutableStateOf(false)

    var selectedAudioStreamIndex by mutableStateOf<Int?>(null)

    var progressSession by mutableStateOf<PlaybackProgressSession?>(null)

    var exitPending by mutableStateOf(false)

    val introSeconds get() = playbackMarkers?.introEndMs?.takeIf { it > 0L && (duration <= 0L || it < duration) }
        ?.div(1000L)?.toInt()
        ?: (AppRuntime.prefs?.introSecondsFor(item.id) ?: 0)

    val creditsStartMs get() = playbackMarkers?.creditsStartMs

    val currentCreditsStartMs get() = creditsStartMs

    fun matchDisplayFrameRate(surface: Surface?, fps: Float?) {
        if (AppRuntime.prefs?.matchDisplayFrameRate != true || Build.VERSION.SDK_INT < 30 || surface == null || fps == null || fps <= 0f) return
        runCatching {
            if (Build.VERSION.SDK_INT >= 31) {
                surface.setFrameRate(
                    fps,
                    Surface.FRAME_RATE_COMPATIBILITY_DEFAULT,
                    Surface.CHANGE_FRAME_RATE_ONLY_IF_SEAMLESS,
                )
            } else {
                @Suppress("DEPRECATION")
                surface.setFrameRate(fps, Surface.FRAME_RATE_COMPATIBILITY_DEFAULT)
            }
        }.onFailure { failure ->
            PageLog.add("setFrameRate failed fps=$fps err=${failure.message ?: failure.javaClass.simpleName}")
        }
    }


    // 片名优先用透明 Logo：电影取自身，剧集取详情页缓存的剧集信息（通常已命中）
    val titleLogo = run {
        val c = AppRuntime.client
        val own = c?.logoUrl(item)
        if (own != null) own
        else item.seriesId?.let { sid -> LibraryCache.detailStale(sid)?.item?.let { c?.logoUrl(it) } }
    }

    val displayTitle get() = buildString {
        append(item.seriesName ?: item.name)
        if (item.seriesId != null && item.indexNumber != null) {
            append(" · S")
            append((item.parentIndexNumber ?: 0).toString().padStart(2, '0'))
            append("E")
            append(item.indexNumber.toString().padStart(2, '0'))
        }
    }

    val hideFocus = FocusRequester()

    val playFocus = FocusRequester()

    val seekBarFocus = FocusRequester()

    val speedFocus = FocusRequester()

    val episodeFocus = FocusRequester()

    val episodeRetryFocus = FocusRequester()

    val menuFocus = FocusRequester()

    val speedFirstFocus = FocusRequester()

    val seasonFocuses = mutableMapOf<String, FocusRequester>()

    val episodeItemFocuses = mutableMapOf<String, FocusRequester>()

    var quickContentHasFocus by mutableStateOf(false)

    var restoreMenuFocusUntil by mutableLongStateOf(0L)

    var titleLogoFailed by mutableStateOf(false)

    val audioOutputLedger = AudioOutputSnapshotLedger()

    val currentAudioDecodeMode get() = audioDecodeMode

    val subtitleRenderersFactory = AudioOutputRenderersFactory(context) { currentAudioDecodeMode }

    val fastStart get() = AppRuntime.prefs?.fastStart != false

    var activeTrackSelector by mutableStateOf<androidx.media3.exoplayer.trackselection.DefaultTrackSelector?>(null)

    fun setTunnelingEnabled(enabled: Boolean): Boolean = runCatching {
        activeTrackSelector?.let { selector ->
            selector.setParameters(selector.buildUponParameters().setTunnelingEnabled(enabled).build())
        }
        tunnelingEnabled = enabled
        true
    }.getOrElse { failure ->
        tunnelingEnabled = false
        PageLog.add("media3Tunneling parameterUpdate failed enabled=$enabled err=${failure.javaClass.simpleName}")
        false
    }

    var media3Player by mutableStateOf<ExoPlayer?>(null)

    var playbackAnalytics by mutableStateOf<PlaybackAnalytics?>(null)

    var analyticsOwner by mutableStateOf<ExoPlayer?>(null)

    fun detachPlaybackAnalytics(player: ExoPlayer?) {
        if (player == null || analyticsOwner !== player) return
        playbackAnalytics?.let { listener ->
            player.removeAnalyticsListener(listener)
            listener.summary()
        }
        analyticsOwner = null
        playbackAnalytics = null
    }

    val media3Owner = java.util.concurrent.atomic.AtomicReference<ExoPlayer?>(null)

    val exo get() = media3Player

    var media3ListenersReady by mutableStateOf(kotlinx.coroutines.CompletableDeferred<Unit>())

    fun createMedia3Player(resourcePlan: Media3ResourcePlan, sourceWiring: Media3SourceWiring): ExoPlayer {
        val preference = AppRuntime.prefs?.decoderPreference ?: "auto"
        val codecSelector = MediaCodecSelector { mimeType, secure, tunneling ->
            val dvMime = mimeType.equals("video/dolby-vision", ignoreCase = true)
            val dvDecoders = if (dvMime) {
                MediaCodecSelector.DEFAULT.getDecoderInfos("video/dolby-vision", secure, tunneling)
            } else emptyList()
            val usedFallback = dvMime && dvDecoders.isEmpty()
            val decoders = when {
                dvMime && dvDecoders.isNotEmpty() -> dvDecoders
                dvMime -> MediaCodecSelector.DEFAULT.getDecoderInfos("video/hevc", secure, tunneling)
                else -> MediaCodecSelector.DEFAULT.getDecoderInfos(mimeType, secure, tunneling)
            }
            if (dvMime) dvDecoderPath = if (usedFallback) "hevc-fallback" else "dolby-vision"
            when (preference) {
                "hardware" -> decoders.sortedByDescending { it.hardwareAccelerated }
                "software" -> decoders.sortedByDescending { it.softwareOnly }
                else -> decoders
            }
        }
        subtitleRenderersFactory.subtitleOffsetMs = subtitleOffsetMs
        val renderers = subtitleRenderersFactory
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setMediaCodecSelector(codecSelector)
            .setEnableDecoderFallback(true)
        val bufferPlan = resourcePlan.buffer
        val videoBitrateBps = resourcePlan.videoBitrateBps
        PageLog.add(
            "m3o buffer tier=${bufferPlan.tier} memMb=${resourcePlan.totalMemMb} source=${resourcePlan.sourceId} bitrateMbps=${videoBitrateBps / 1_000_000} " +
                "min=${bufferPlan.minMs} max=${bufferPlan.maxMs} bytes=${bufferPlan.targetBytes} backSec=${bufferPlan.backSec}",
        )
        val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(context).apply {
            setParameters(buildUponParameters().setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
                .setTunnelingEnabled(tunnelingEnabled).build())
        }
        activeTrackSelector = trackSelector
        val playerBuilder = ExoPlayer.Builder(context, renderers)
            .setTrackSelector(trackSelector)
            .setMediaSourceFactory(sourceWiring.factory)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(30_000L)
            .setPauseAtEndOfMediaItems(false)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(
                        bufferPlan.minMs,
                        bufferPlan.maxMs,
                        bufferPlan.forPlaybackMs,
                        bufferPlan.afterRebufferMs,
                    )
                    .setTargetBufferBytes(bufferPlan.targetBytes)
                    .setBackBuffer(bufferPlan.backSec * 1000, true)
                    .setPrioritizeTimeOverSizeThresholds(false)
                    .build(),
            )
        return playerBuilder
            .build()
            .apply {
                PlayerLifecycle.registry.created(this, "media3", "playback:${item.id}")
                volume = playerVolumePercent / 100f
                setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                    activeEngine != "mpv")
                playWhenReady = false
                val selectionParams = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, resolveSubtitlePreference(
                        AppRuntime.prefs?.subtitlePreferenceFor(item.id, playbackSource),
                        AppRuntime.prefs?.preferredSubtitleLanguage,
                        emptyList(),
                    ) == "off")
                selectionParams.setAudioOffloadPreferences(media3AudioOffloadPreferences(audioDecodeMode))
                trackSelectionParameters = selectionParams.build()
            }
    }


    // Session authority outlives construction; child work is cancelled at every generation boundary.
    val currentExo get() = exo

    val attachedPlayerView = java.util.concurrent.atomic.AtomicReference<PlayerView?>(null)

    val instanceJob = SupervisorJob(scope.coroutineContext[Job])

    val instanceScope = CoroutineScope(scope.coroutineContext + instanceJob)

    var loadWorkJob by mutableStateOf<Job>(SupervisorJob(instanceJob))

    fun launchLoadWork(block: suspend CoroutineScope.() -> Unit): Job =
        CoroutineScope(scope.coroutineContext + loadWorkJob).launch(block = block)

    val creditsCountdown = CreditsCountdown<MediaItem>(instanceScope, { PageLog.add(it) })

    var autoNextForeground by mutableStateOf(inputLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))

    val manualTrackInstance = java.util.UUID.randomUUID().toString()

    var pendingManualAudio by mutableStateOf<ManualTrackSelection?>(null)

    var pendingManualSubtitle by mutableStateOf<ManualTrackSelection?>(null)

    fun manualSelection(source: MediaSource, type: TrackMemoryType, index: Int) = ManualTrackSelection(
        item.id, source.id, type, index, manualTrackInstance, sessionGeneration,
        trackMemoryIdentity(source, type.name), source)

    fun matchesCurrentManual(selection: ManualTrackSelection, source: MediaSource?) = selection.matchesCurrent(
        item.id, source, selection.type, manualTrackInstance, sessionGeneration, trackMemoryIdentity(source, selection.type.name))

    fun rememberConfirmedAudio(index: Int?) {
        val source = playbackSource ?: return
        val pending = pendingManualAudio ?: return
        if (matchesCurrentManual(pending, source) && pending.index == index) {
            AppRuntime.prefs?.rememberAudioTrack(item.id, pending.index, source)
            pendingManualAudio = null
        }
    }

    fun rememberConfirmedSubtitle(index: Int?) {
        val source = playbackSource ?: return
        val pending = pendingManualSubtitle ?: return
        if (matchesCurrentManual(pending, source) && pending.index == index) {
            AppRuntime.prefs?.rememberSubtitleTrack(item.id, "track:emby:${pending.index}", source)
            pendingManualSubtitle = null
        }
    }

    var playbackLoadPermit by mutableStateOf<PlaybackLoadPermit?>(null)

    var media3LoadGeneration by mutableIntStateOf(-1)

    fun isCurrentLoad(generation: Int): Boolean =
        instanceJob.isActive && loadCoordinator.accepts(generation)

    fun isCurrentMedia3(exo: ExoPlayer? = media3Player): Boolean = exo != null && currentExo === exo && !reloadPending && activeEngine == "media3" &&
        isCurrentLoad(media3LoadGeneration) && exo.currentMediaItem?.mediaId == "${item.id}:$media3LoadGeneration"

    fun isCurrentMedia3Event(eventTime: AnalyticsListener.EventTime?, exo: ExoPlayer? = media3Player): Boolean {
        val timeline = eventTime?.timeline ?: return false
        if (!isCurrentMedia3(exo) || timeline.isEmpty) return false
        val window = androidx.media3.common.Timeline.Window()
        if (eventTime.windowIndex !in 0 until timeline.windowCount) return false
        return timeline.getWindow(eventTime.windowIndex, window).mediaItem.mediaId == "${item.id}:$media3LoadGeneration"
    }

    fun media3BufferedAheadMs(): Long? = runCatching {
        val player = media3Player?.takeIf { isCurrentMedia3() } ?: return@runCatching null
        val buffered = player.bufferedPosition.takeIf { it >= 0L } ?: return@runCatching null
        val current = player.currentPosition.takeIf { it >= 0L } ?: return@runCatching null
        buffered - current
    }.getOrNull()

    fun failureObservation(event: String, reason: String? = null): PlaybackFailureObservation {
        val now = android.os.SystemClock.elapsedRealtime()
        val player = media3Player?.takeIf { isCurrentMedia3() }
        val state = runCatching {
            if (activeEngine == "media3") player?.playbackState else when {
                mpvBackend == null -> null
                mpvState.buffering -> Player.STATE_BUFFERING
                mpvState.ready -> Player.STATE_READY
                else -> Player.STATE_IDLE
            }
        }.getOrNull()
        val ages = failureObservationClock.sample(sessionGeneration, now, state, bytesLoaded.takeIf { player != null })
        return PlaybackFailureObservation(event, activeEngine, state,
            runCatching { if (activeEngine == "media3") player?.currentPosition?.takeIf { it >= 0 }
                else mpvBackend?.observedPositionMs() }.getOrNull(),
            runCatching { if (activeEngine == "media3") player?.bufferedPosition?.takeIf { it >= 0 }
                else mpvState.bufferedPositionMs }.getOrNull(),
            reason, ages.first, ages.second,
            playbackAnalytics?.bandwidthBps?.takeIf { it > 0 }?.div(1_000_000.0), requestedBitrateBps)
    }

    fun capturePlaybackFailure(event: String, watchdogReason: String? = null) {
        runCatching {
            val observation = failureObservation(event, watchdogReason)
            val now = android.os.SystemClock.elapsedRealtime()
            val input = PlaybackFailureInput(
                failure = loadDetails.failureThrowable, playbackException = loadDetails.media3Failure,
                http = playbackHttpTrace.snapshot(playbackDiagnostics.identityJson()),
                sessionId = playbackDiagnostics.sessionId, generation = sessionGeneration,
                loadIdentity = playbackDiagnostics.identityJson(), engine = activeEngine,
                decoderName = activeVideoDecoder,
                decoderMime = runCatching { media3Player?.videoFormat?.sampleMimeType }.getOrNull(),
                hardwareAccelerated = activeVideoDecoder?.let(::decoderHardwareAcceleration),
                initResult = when {
                    activeVideoDecoder != null -> "initialized"
                    loadDetails.media3Failure?.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_DECODER_INIT_FAILED -> "init_failed"
                    else -> null
                },
                fallbackHistory = JSONArray(), audioProbe = JSONObject(), audioSelection = JSONObject(),
                phaseTimeline = JSONObject().put("loadStartedMs", if (loadStartedAt > 0) 0L else JSONObject.NULL)
                    .put("failureElapsedMs", if (loadStartedAt > 0) now - loadStartedAt else JSONObject.NULL)
                    .put("mediaPeriodId", loadDetails.mediaPeriodId ?: JSONObject.NULL),
                nativeVersions = JSONObject(mpvBackend?.diagnosticNativeVersions().orEmpty()),
                abi = JSONArray(android.os.Build.SUPPORTED_ABIS), hdr = null,
                engineSelectionReason = engineSwitchTrace.lastOrNull() ?: "preference=${AppRuntime.prefs?.playerEngine}",
            )
            PlaybackFailureStore.record(context, playbackDiagnostics.sessionId, observedPlaybackFailure(input, observation))
        }.onFailure { PageLog.add("playbackFailure snapshotFailed=${it.javaClass.name}") }
    }

    fun bindAudioOutput(
        sourceId: String?,
        trackId: String?,
        engine: String = activeEngine,
        generation: Int = sessionGeneration,
    ): AudioOutputBinding = audioOutputLedger.bind(
        scopeId = playbackDiagnostics.sessionId,
        itemId = item.id,
        sourceId = sourceId,
        trackId = trackId,
        engine = engine,
        generation = generation,
    )

    fun showTimelineNotice(message: String) {
        playbackStatusNotice = message
        scope.launch {
            delay(4_000L)
            if (timelineNoticeMayClear(playbackStatusNotice, message)) playbackStatusNotice = null
        }
    }

    fun observedPlayerPositionMs(): Long? = runCatching { val exo = media3Player; when (activeEngine) {
        "mpv" -> mpvBackend?.observedPositionMs()
        // Media3 masks its position with the requested seek until a frame is rendered.
        else -> if (media3PositionAvailable && !reloadPending && exo != null && exo.playbackState != Player.STATE_IDLE &&
            exo.currentMediaItem?.mediaId == "${item.id}:$media3LoadGeneration") {
            exo.currentPosition.takeIf { it >= 0L }
        } else null
    } }.getOrNull()

    fun timelinePosition(playerMs: Long?): TimelinePosition = currentTarget?.timeline?.position(playerMs)
        ?: TimelinePosition(playerMs, null)

    fun recordTimelineDiagnostics(sample: TimelinePosition) {
        val target = currentTarget
        val calibration = target?.timeline?.calibration
        phaseTimes.put("timeline", JSONObject()
            .put("origin", target?.timelineOrigin?.name ?: "UNKNOWN")
            .put("offsetMs", calibration?.offsetMs ?: JSONObject.NULL)
            .put("confidence", calibration?.confidence?.name ?: "UNMEASURED")
            .put("evidence", calibration?.evidence ?: "no-playback-target")
            .put("locked", target?.timeline?.locked ?: false))
        phaseTimes.put("progress", JSONObject()
            .put("contentPos", sample.contentPositionMs ?: JSONObject.NULL)
            .put("playerPos", sample.playerPositionMs ?: JSONObject.NULL)
            .put("timelineUnverified", sample.timelineUnverified))
    }

    fun reportStopInAppScope() {
        val stopClient = client ?: return
        val session = progressSession?.takeUnless { it.isClosed } ?: return
        withStopPositionSample(observedPlayerPositionMs(), lastPlayerPositionMs,
            onMissing = { PageLog.add("progress: skip Stop reason=no-position-sample") }) { playerMs ->
            val sample = timelinePosition(playerMs)
            recordTimelineDiagnostics(sample)
            // Snapshot the actual player before release; a request/seek target is never a Stop fallback.
            stopClient.reportStop(session, sample.reportPositionMs, paused = !isPlaying,
                timelineUnverified = sample.timelineUnverified, playerPositionMs = sample.playerPositionMs)
            phaseTimes.put("lastStop", stopClient.lastProgressDiagnostics)
            PageLog.add("progress: event=Stop contentPos=${sample.contentPositionMs} playerPos=${sample.playerPositionMs} unverified=${sample.timelineUnverified}")
        }
    }

    fun confirmSeek(playerMs: Long?, now: Long, commandFailed: Boolean = false) {
        val exo = media3Player
        val pending = seekConfirmation ?: return
        val result = if (commandFailed) SeekConfirmation.ROLLED_BACK else pending.evaluate(playerMs, now,
            playbackSpeed = if (activeEngine == "mpv") speedState.effectiveSpeed else exo?.playbackParameters?.speed ?: 1f,
            paused = if (activeEngine == "mpv") !mpvState.playing || mpvState.buffering else exo?.isPlaying != true)
        if (result == SeekConfirmation.PENDING) return
        seekConfirmation = null
        seekConfirmationJob?.cancel()
        phaseTimes.put("seekConfirmation", JSONObject().put("state", result.name)
            .put("targetMs", pending.displayTargetMs).put("playerTargetMs", pending.playerTargetMs)
            .put("fromPlayerMs", pending.fromPlayerMs ?: JSONObject.NULL)
            .put("commandFailed", commandFailed)
            .put("playerPos", playerMs ?: JSONObject.NULL).put("elapsedMs", now - pending.requestedAtMs))
        if (result == SeekConfirmation.ROLLED_BACK) {
            seekHint = null
            showTimelineNotice("跳转未生效，已恢复实际播放位置")
        }
    }

    fun observeTimelinePosition(target: EmbyClient.PlaybackTarget, playerMs: Long?, playerDur: Long?, now: Long) {
        if (target !== currentTarget || reloadPending) return
        if (target.timeline.sample(playerMs, playerDur, now)) {
            val calibration = target.timeline.calibration
            target.streamStartOffsetMs = calibration.offsetMs
            loadDetails.negotiationDiagnostics.put("streamStartOffsetMs", calibration.offsetMs ?: JSONObject.NULL)
            PageLog.add("timeline: origin=${target.timelineOrigin} offset=${calibration.offsetMs} confidence=${calibration.confidence} evidence=${calibration.evidence}")
        }
        if (playerMs != null) {
            lastPlayerPositionMs = playerMs
            position = target.timeline.position(playerMs).reportPositionMs
            recoveryStartIntent = playbackReloadIntent(recoveryStartIntent, target.timeline.position(playerMs))
        }
        confirmSeek(playerMs, now)
        val sample = target.timeline.position(lastPlayerPositionMs)
        recordTimelineDiagnostics(sample)
        duration = target.durationMs ?: playerDur?.takeIf { it > 0L }?.let {
            target.playerToContentPositionMs(it) ?: it
        } ?: duration
    }

    fun retireMedia3Player(player: ExoPlayer?, reason: String) {
        val exo = player ?: return
        detachPlaybackAnalytics(exo)
        if (!media3Owner.compareAndSet(exo, null)) return
        val retirement = Media3DecoderRetirements.begin(exo)
        MpvRetirementFence.track(retirement)
        var cleanupFailure: Throwable? = null
        runCatching {
            attachedPlayerView.get()?.takeIf { it.player === exo }?.player = null
            exo.clearVideoSurface()
        }.onFailure { cleanupFailure = it }
        val released = runCatching { exo.release() }.fold(
            onSuccess = { true },
            onFailure = {
                if (cleanupFailure == null) cleanupFailure = it else cleanupFailure?.addSuppressed(it)
                false
            },
        )
        if (cleanupFailure == null) {
            Media3DecoderRetirements.released(exo)
            PlayerLifecycle.registry.released(exo, reason)
        } else {
            Media3DecoderRetirements.fail(exo, retirement, cleanupFailure!!)
            PageLog.add("media3 retirement failed gen=$sessionGeneration cause=${cleanupFailure!!::class.java.simpleName}")
            if (released) PlayerLifecycle.registry.released(exo, "playback-disposed-after-cleanup-error")
        }
    }

    val disposeMedia3 = ::retireMedia3Player

    val isBufferingForDisplay get() = ((isActuallyStalled && showStallOverlay) || initialLoadPending) &&
        error == null && playbackStatusNotice == null

    val controlsOverlayVisible get() = playbackControlsOverlayVisible(controlsVisible, seekHoldActive, optionMenu, isBufferingForDisplay)

    val canShowTrickplay get() = trickplayCanPresent(controlsOverlayVisible, previewActive, duration,
        previewDisabled || quickPanel != QuickPanel.NONE || error != null)

    fun cancelCreditsCountdown(reason: String, allowRestart: Boolean = true) {
        creditsCountdown.cancel(reason, allowRestart)
    }

    fun playbackPaused(): Boolean = playbackContinuationPaused(
        desiredPlaying,
        if (activeEngine == "mpv") mpvState.playing else exo?.playWhenReady == true,
        if (activeEngine == "mpv") mpvState.ended else exo?.playbackState == Player.STATE_ENDED,
    )

    fun switchEpisode(next: MediaItem, reportStop: Boolean = true) {
        val playNext = onPlayNext ?: return
        detachPlaybackAnalytics(media3Player)
        cancelCreditsCountdown("episode-switch")
        sessionGeneration++
        loadJob?.cancel()
        rangeProbeJob?.cancel()
        audioRecoveryJob?.cancel()
        watchdog.reset()
        if (reportStop) reportStopInAppScope()
        playNext(next)
        // The new item owns its load timing and generation; no countdown resets them.
    }

    fun startAutoNext(reportStop: Boolean = true) {
        if (AppRuntime.prefs?.autoNextEpisode != true || item.seriesId == null || onPlayNext == null || playbackPaused() || !autoNextForeground) return
        val generation = sessionGeneration
        val permit = playbackLoadPermit ?: return
        creditsCountdown.startForLoad(
            seconds = ((AppRuntime.prefs?.endCreditsSkipSeconds ?: 30) / 10).coerceIn(1, 6),
            next = { client?.getNextEpisode(item) ?: NextEpisodeResult.NonRetryableFailure(IllegalStateException("No client")) },
            loadCoordinator = loadCoordinator, generation = generation, permit = permit,
            canContinue = { isCurrentLoad(generation) && !reloadPending && error == null && autoNextForeground && !playbackPaused() },
            onComplete = { next -> switchEpisode(next, reportStop) },
        )
    }

    fun updateStalled(stalled: Boolean) {
        val now = android.os.SystemClock.elapsedRealtime()
        playbackDiagnostics.identity?.takeIf { it.generation == sessionGeneration }?.let { load ->
            playbackDiagnostics.stalled(load, stalled, now,
                firstFrameRendered && seekHint == null && !seekHoldActive && !previewActive,
                bufferingObserved = false)
        }
        if (isActuallyStalled == stalled) return
        isActuallyStalled = stalled
        showStallOverlay = false
        PageLog.add("playbackStall session=${playbackDiagnostics.sessionId} load=${playbackDiagnostics.identity} active=$stalled engine=$activeEngine playing=$isPlaying loading=$isLoading")
        if (stalled) {
            bufferingStartedAt = now
            bufferingCount++
        } else {
            if (bufferingStartedAt > 0L) bufferingDurationMs += now - bufferingStartedAt
            bufferingStartedAt = 0L
        }
    }

    fun updateLoading(loading: Boolean) {
        if (isLoading == loading) return
        isLoading = loading
        watchdog.onLoadingChanged(loading)
        val now = android.os.SystemClock.elapsedRealtime()
        if (loading) {
            loadingCount++
            loadingStartedAt = now
        } else if (loadingStartedAt > 0L) {
            loadingDurationMs += now - loadingStartedAt
            loadingStartedAt = 0L
        }
        phaseTimes.put("downloadLoadingCount", loadingCount).put("downloadLoadingDurationMs", loadingDurationMs)
    }

    fun requestPlaybackReload(generation: Int, explicitIntent: PlaybackStartIntent? = null) {
        if (!isCurrentLoad(generation)) {
            PageLog.add("stale callback dropped gen=$generation/cur=$sessionGeneration")
            return
        }
        if (reloadPending) return
        detachPlaybackAnalytics(media3Player)
        val sample = (observedPlayerPositionMs() ?: lastPlayerPositionMs)?.let(::timelinePosition)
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

    fun checkStrmResume(target: EmbyClient.PlaybackTarget, now: Long) {
        if (target !== currentTarget || reloadPending || !target.isStrmDirectLink) return
        if (activeEngine == "mpv" && !com.lumina.tv.player.mpvEndAllowsRecovery(mpvState.endKind)) return
        if (target.timeline.shouldRestartStrmFromZero(lastPlayerPositionMs, now)) {
            strmResumeFallback = JSONObject().put("action", "restart-from-zero")
                .put("requestedStartMs", target.startPositionMs)
                .put("lastPlayerPositionMs", lastPlayerPositionMs ?: JSONObject.NULL)
            phaseTimes.put("strmResumeFallback", strmResumeFallback)
            PageLog.add("timeline: STRM resume not reached in 8000ms; restarting from zero")
            strmRestartNoticePending = !strmRestartNoticeShown
            requestPlaybackReload(sessionGeneration, PlaybackStartIntent.FromStart)
        }
    }

    fun onTimelineFirstFrame(target: EmbyClient.PlaybackTarget, now: Long) {
        if (target !== currentTarget || reloadPending || !target.timeline.firstFrame(now)) return
        val generation = sessionGeneration
        val window = target.timeline
        launchLoadWork launch@ {
            delay(8_000L)
            if (!isCurrentLoad(generation) || currentTarget !== target || target.timeline !== window || reloadPending) return@launch
            observeTimelinePosition(target, observedPlayerPositionMs(), null, android.os.SystemClock.elapsedRealtime())
            checkStrmResume(target, android.os.SystemClock.elapsedRealtime())
        }
    }

    fun completeMedia3AudioReady() {
        val exo = media3Player
        if (exo == null || !isCurrentMedia3() || exo.playbackState != Player.STATE_READY) return
        val groups = exo?.currentTracks?.groups.orEmpty()
        if (!media3AudioOnlyReady(groups.any { it.type == C.TRACK_TYPE_VIDEO },
                groups.any { it.type == C.TRACK_TYPE_AUDIO && it.isSelected })) return
        val target = currentTarget ?: return
        val now = android.os.SystemClock.elapsedRealtime()
        firstFrameRecovery.audioOnlyReady(sessionGeneration)
        media3PositionAvailable = true
        if (!firstFrameRendered) {
            // Common output-ready gate: audio-only playback has no video frame to await.
            firstFrameRendered = true
            if (readyAt == 0L) readyAt = now
            firstFrameAt = now
            phaseTimes.put("readyKind", "audio-only").put("loadToReadyMs", (readyAt - loadStartedAt).coerceAtLeast(0L))
            playbackDiagnostics.identity?.takeIf { it.generation == sessionGeneration }?.let {
                playbackDiagnostics.firstFrame(it, now, "Media3.audio-only READY")
            }
        }
        onTimelineFirstFrame(target, now)
        observeTimelinePosition(target, exo.currentPosition.takeIf { it >= 0L }, exo.duration, now)
        if (strmRestartNoticePending) {
            strmRestartNoticePending = false
            strmRestartNoticeShown = true
            showTimelineNotice("此片源未能续播，已从头播放")
        }
    }

    fun recordPathFailure(reason: PlaybackFailureReason, detail: String) {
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

    fun failureDiagnostics(): JSONArray = JSONArray(pathFailures.snapshot().map { failure ->
            JSONObject().put("source", failure.path.sourceId).put("engine", failure.path.engine)
                .put("delivery", failure.path.delivery.name).put("audioTrack", failure.path.audioTrack)
                .put("audioMode", failure.path.audioMode).put("requestVariant", failure.path.requestVariant)
                .put("reason", failure.reason.name).put("generation", failure.generation).put("detail", failure.detail)
                .put("attemptId", failure.attemptId).put("elapsedRealtimeMs", failure.timeMs)
                .put("evidence", failure.evidence)
        })

    fun beginManualAttempt() {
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

    fun reportError(msg: String) {
        cancelSeekPreview("terminal-error")
        error = msg
    }

    fun finishFirstFrameRecovery(reason: String) {
        firstFrameRecovery.terminate()
        recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, reason)
        audioRecoveryJob?.cancel()
        audioRecoveryJob = null
        loadJob?.cancel()
        media3Player?.pause()
        mpvBackend?.release("first-frame-terminal")
        mpvBackend = null
        updateStalled(false)
        playbackStatusNotice = null
        failurePhase = "首帧"
        PageLog.add("firstFrameGuard action=terminal reason=$reason attempts=${recoveryBudget.attempts}")
        reportError("视频未能输出画面，请重试、更换片源或退出播放")
    }

    fun canStartAutomaticRecovery(generation: Int, reason: String): Boolean {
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
    fun recoverAutomatically(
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

    fun requestAutomaticReload(generation: Int, reason: String): Boolean {
        if (!canStartAutomaticRecovery(generation, reason)) return false
        // The exhausted-budget branch reports a terminal error synchronously and never launches.
        if (recoveryBudget.exhausted) {
            recoverAutomatically(reason, generation) { requestPlaybackReload(generation) }
            return false
        }
        recoverAutomatically(reason, generation) { requestPlaybackReload(generation) }
        return true
    }

    fun showCertificateError(engine: String) {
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

    fun audioSourceKey(): String = currentSourceId ?: playbackSource?.id ?: item.id

    fun currentLoadKey() = PlaybackLoadKey(sessionGeneration, item.id, currentSourceId ?: loadCoordinator.sourceId)

    fun currentPlaybackSourceJson() =
        playbackSourceJson(loadDetails.playbackInfoJson(currentLoadKey()), currentSourceId)

    fun canTryMpvPath(path: PlaybackPath? = currentPath): Boolean = path?.let {
        com.lumina.tv.player.mpvWasExplicitlyRequested(AppRuntime.prefs?.playerEngine, enginePinned) &&
        selectPlaybackEngine(AppRuntime.prefs?.playerEngine, "mpv", it, pathFailures,
            mpvInstalled && !mpvInitializationFailed) == "mpv"
    } == true

    fun canFallbackToMpvPath(): Boolean {
        val pref = AppRuntime.prefs?.playerEngine ?: "auto"
        val path = currentPath ?: return false
        return containerMpvFallbackAllowed(pref, enginePinned, path, pathFailures,
            mpvInstalled && !mpvInitializationFailed)
    }

    fun audioMpvKey(): PlaybackPath? = currentPath?.copy(engine = "mpv")

    fun audioFailureMessage(): String {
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

    fun retryAlternateSource(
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

    fun recoverUnsupportedContainer(errorCodeName: String, generation: Int) {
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

    fun finishAudioRecovery(reason: String) {
        updateStalled(false)
        playbackStatusNotice = null
        reportError(audioFailureMessage())
        audioDecodeNotice = error
        PageLog.add("audioRecovery action=terminal reason=$reason attempts=${recoveryBudget.attempts}")
    }

    fun requestAudioRecovery(reason: String) {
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

    fun recordAudioMpvFailure(): Boolean {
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

    fun handleMpvFailure(kind: MpvPlayerController.FailureKind, detail: String, generation: Int) {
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

    fun handleAudioRoute(changedCaps: AudioCapabilities) {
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

    val latestAudioRouteHandler: (AudioCapabilities) -> Unit = ::handleAudioRoute

    fun tickFirstFrameRecovery(now: Long) {
        if (error != null || reloadPending || !autoNextForeground) return
        val player = media3Player
        val video = player?.currentTracks?.groups.orEmpty().firstOrNull { it.type == C.TRACK_TYPE_VIDEO && it.isSelected }
        val surface = (attachedPlayerView.get()?.videoSurfaceView as? SurfaceView)?.holder?.surface
        val bufferingWithData = player?.playbackState == Player.STATE_BUFFERING &&
            (media3BufferedAheadMs()?.let { it >= 30_000L } == true)
        val action = firstFrameRecovery.tick(now, sessionGeneration,
            ready = activeEngine == "media3" && player?.playbackState == Player.STATE_READY,
            selectedVideo = video != null || (firstFrameRecovery.ownsRecovery || bufferingWithData) && !firstFrameRendered &&
                playbackSource?.streams.orEmpty().any { it.type == "Video" },
            surfaceValid = if (activeEngine == "media3") surface?.isValid == true else currentSurface?.isValid == true,
            playing = desiredPlaying, budget = recoveryBudget, bufferingWithData = bufferingWithData)
        if (action == null && !firstFrameRecovery.ownsRecovery) return
        val counters = player?.videoDecoderCounters
        counters?.ensureUpdated()
        val format = player?.videoFormat
        val evidence = JSONObject().put("stage", firstFrameRecovery.stage.name)
            .put("generation", sessionGeneration).put("observationEpoch", frameObservation.epoch)
            .put("surfaceValid", surface?.isValid == true)
            .put("selectedVideoTrack", video?.let { group ->
                (0 until group.length).firstOrNull(group::isTrackSelected)?.let { index ->
                    JSONObject().put("group", group.mediaTrackGroup.id).put("index", index)
                        .put("id", group.getTrackFormat(index).id ?: JSONObject.NULL)
                        .put("mime", group.getTrackFormat(index).sampleMimeType ?: JSONObject.NULL)
                }
            } ?: JSONObject.NULL)
            .put("decoder", activeVideoDecoder ?: JSONObject.NULL)
            .put("decoderInitCount", counters?.decoderInitCount ?: 0)
            .put("renderedOutputBufferCount", counters?.renderedOutputBufferCount ?: 0)
            .put("output", JSONObject().put("width", format?.width ?: JSONObject.NULL)
                .put("height", format?.height ?: JSONObject.NULL).put("mime", format?.sampleMimeType ?: JSONObject.NULL)
                .put("surfaceWidth", attachedPlayerView.get()?.videoSurfaceView?.width ?: JSONObject.NULL)
                .put("surfaceHeight", attachedPlayerView.get()?.videoSurfaceView?.height ?: JSONObject.NULL))
        val previous = phaseTimes.optJSONObject("firstFrameRecovery")
        phaseTimes.put("firstFrameRecovery", evidence)
        if (action == null) {
            if (previous?.optString("stage") != firstFrameRecovery.stage.name ||
                previous.optBoolean("surfaceValid") != (surface?.isValid == true)) {
                PageLog.add("firstFrameGuard action=observe evidence=$evidence")
            }
            return
        }
        playbackDiagnostics.identity?.let { playbackDiagnostics.recovery(it, now, "first-frame:$action") }
        capturePlaybackFailure("automatic_recovery:first-frame:$action")
        PageLog.add("firstFrameGuard action=$action evidence=$evidence attempts=${recoveryBudget.attempts}")
        when (action) {
            FirstFrameAction.REBIND -> runCatching {
                player?.clearVideoSurface()
                if (surface?.isValid == true) player?.setVideoSurface(surface)
            }.onFailure { PageLog.add("firstFrameGuard rebind failed=${it.javaClass.simpleName}") }
            FirstFrameAction.RECREATE, FirstFrameAction.ALTERNATE -> {
                if (action == FirstFrameAction.ALTERNATE) {
                    val next = mediaSources.firstOrNull { it.id != currentSourceId && it.id !in triedSources }
                    when {
                        tunnelingEnabled && !tunnelingFallbackTried -> {
                            tunnelingFallbackTried = true
                            setTunnelingEnabled(false)
                        }
                        canTryMpvPath() -> {
                            recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, "ready-no-frame")
                            enginePinned = "mpv"
                        }
                        next != null -> {
                            recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, "ready-no-frame")
                            triedSources = triedSources + listOfNotNull(currentSourceId)
                            currentSourceId = next.id
                            enginePinned = null
                            reloadForceTranscode = false
                        }
                        serverTranscodingAvailable(currentPlaybackSourceJson()) && !transcodeFallbackTried -> {
                            recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, "ready-no-frame")
                            transcodeFallbackTried = true
                            reloadForceTranscode = true
                        }
                        else -> { finishFirstFrameRecovery("no-alternate-path"); return }
                    }
                }
                if (action == FirstFrameAction.RECREATE) {
                    recordPathFailure(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, "ready-no-frame")
                    enginePinned = currentPath?.engine
                    reloadForceTranscode = currentPath?.delivery == PlaybackDelivery.TRANSCODE
                }
                // tick acquired exactly one shared-budget permit; reload must not charge again.
                recovering = true
                try { requestPlaybackReload(sessionGeneration) } finally { recovering = false }
            }
            FirstFrameAction.TERMINAL -> finishFirstFrameRecovery("deadline-or-budget")
        }
    }

    fun loadSource(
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
                val selectedEngine = selectPlaybackEngine(AppRuntime.prefs?.playerEngine, enginePinned,
                    path, pathFailures, mpvInstalled && !mpvInitializationFailed)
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
                if (activeEngine == "mpv") {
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
                    updateStalled = ::updateStalled,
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

    val diagnosticSessionId = ExitSessionDiagnostics.newSession()

    fun buildDiagPayload(outcome: String): DiagPayload {
        val exo = media3Player
        check(android.os.Looper.myLooper() == android.os.Looper.getMainLooper())
        if (exo != null) check(exo.applicationLooper == android.os.Looper.getMainLooper())
        phaseTimes.put("failedPaths", failureDiagnostics()).put("recoveryAttempts", recoveryBudget.attempts)
            .put("pathExclusions", JSONArray(pathFailures.exclusionHistory().map { exclusion ->
                JSONObject().put("path", playbackPathJson(exclusion.observation.path))
                    .put("reason", exclusion.observation.reason.name)
                    .put("elapsedRealtimeMs", exclusion.observation.timeMs)
                    .put("attemptId", exclusion.observation.attemptId)
                    .put("remainingAvailablePaths", exclusion.remainingAvailablePaths)
                    .put("candidateScope", "known_negotiated_paths")
                    .put("manualAttempt", exclusion.manualAttempt)
            }))
        val load = loadDetails.snapshot(currentLoadKey())
        val source = playbackSource?.takeIf { load.current && load.urlType in setOf("static", "hls") && it.id == load.key.sourceId }
        val payload = buildPlayerDiagPayload(
            context, outcome, activeEngine, MpvAvailabilityProbe.process.snapshot(context),
            mpvBackend.takeIf { load.current }, item, source, load,
            audioDecodeMode, audioSupport.name, audioCaps, degraded, engineSwitchTrace, exo,
            if (load.current) failurePhase else "stale", mpvState.takeIf { load.current } ?: MpvPlayerController.State(),
            controlsVisible, isActuallyStalled, error.takeIf { load.current }, position,
            activeVideoDecoder.takeIf { load.current }, dvDecoderPath.takeIf { load.current }, playbackStatusNotice.takeIf { load.current },
            phaseTimes.takeIf { load.current } ?: JSONObject(), droppedFrames, renderedFrames, bufferingCount, bufferingDurationMs,
            duration, playbackDiagnostics, playbackHttpTrace.snapshot(playbackDiagnostics.identityJson()),
            selectedAudioStreamIndex, audioOutputLedger.current().takeIf { load.current },
        )
        val failure = PlaybackFailureStore.snapshot(playbackDiagnostics.sessionId)
        return payload.copy(playbackFailureJson = failure,
            diagnosticsGapJson = DiagExporter.failureGap(JSONObject(failure)).toString())
    }

    fun seekPlayerTo(targetMs: Long, chapter: Boolean = false) {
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
            playbackSpeed = if (activeEngine == "mpv") speedState.effectiveSpeed else exo?.playbackParameters?.speed ?: 1f,
            paused = if (activeEngine == "mpv") !mpvState.playing || mpvState.buffering else exo?.isPlaying != true)
        phaseTimes.put("seekConfirmation", JSONObject().put("state", SeekConfirmation.PENDING.name)
            .put("targetMs", displayTarget).put("playerTargetMs", playerPosition)
            .put("timelineUnverified", target?.timeline?.calibration?.offsetMs == null))
        val attempted = runCatching {
            when (activeEngine) {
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

    fun togglePlayback(src: String = "player") {
        val exo = media3Player
        if (exitPending) return
        desiredPlaying = !desiredPlaying
        if (!desiredPlaying) cancelCreditsCountdown("pause")
        when (activeEngine) {
            "mpv" -> if (desiredPlaying) mpvBackend?.play() else mpvBackend?.pause()
            else -> if (desiredPlaying) exo?.play() else exo?.pause()
        }
        pauseIndicatorUntil = android.os.SystemClock.elapsedRealtime() + 1200L
        PageLog.add("togglePlay src=$src state=${if (desiredPlaying) "playing" else "paused"}")
    }

    fun setPlayerVolume(percent: Int) {
        val exo = media3Player
        val value = percent.coerceIn(0, 100)
        playerVolumePercent = value
        if (value > 0) lastAudibleVolumePercent = value
        AppRuntime.prefs?.playerVolume = value
        if (activeEngine == "mpv") mpvBackend?.setVolumePercent(value) else exo?.volume = value / 100f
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

    fun switchToSoftAudio() {
        if (!passthroughPromptVisible) return
        passthroughPromptVisible = false
        audioDecodeMode = "soft"
        AppRuntime.prefs?.audioDecodeMode = "soft"
        enginePinned = "mpv"
        reloadForceTranscode = false
        PageLog.add("audioSink action=soft-decode engine=$enginePinned")
        requestPlaybackReload(sessionGeneration)
    }

    fun currentVolumePercent(): Int = if (activeEngine == "mpv") {
        mpvBackend?.volumePercent() ?: playerVolumePercent
    } else {
        ((exo?.volume ?: playerVolumePercent / 100f) * 100f + 0.5f).toInt().coerceIn(0, 100)
    }

    fun setPlaybackSpeed(value: Float) {
        val exo = media3Player
        when (activeEngine) {
            "mpv" -> mpvBackend?.setSpeed(value)
            else -> exo?.setPlaybackSpeed(value)
        }
    }

    fun selectUserSpeed(value: Float) {
        speedState = speedState.select(value)
        AppRuntime.prefs?.defaultSpeed = speedState.userSpeed
        setPlaybackSpeed(speedState.userSpeed)
    }

    fun setBoostActive(active: Boolean) {
        speedState = speedState.boost(active)
        setPlaybackSpeed(speedState.effectiveSpeed)
    }

    fun seekBy(delta: Long) {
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

    fun dismissSpeedPanel() {
        if (quickPanel != QuickPanel.SPEED) return
        restoreMenuFocusUntil = android.os.SystemClock.elapsedRealtime() + 300L
        quickPanel = QuickPanel.NONE
    }

    fun beginSeekHold(direction: Int, repeatCount: Int) {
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

    fun endSeekHold(direction: Int) {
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

    fun dispatchHiddenInput(event: HiddenPlaybackEvent): Boolean {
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

    val hostActiveEngine get() = activeEngine

    val hostMpvBackend get() = mpvBackend

    val hostResumedByBackground get() = resumedByBackground

    val hostSessionGeneration get() = sessionGeneration

    fun requestWatchdogRecovery(reason: WatchdogReason) {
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

    var seasonChangePendingFocus by mutableStateOf(false)

    fun exitPlayback() {
        val exo = media3Player
        if (exitPending) return
        exitPending = true
        sessionGeneration++
        instanceJob.cancel()
        cancelCreditsCountdown("player-exit")
        showExitPrompt = false
        exitPromptAt = 0L
        reportStopInAppScope()
        if (activeEngine == "mpv") mpvBackend?.pause() else exo?.stop()
        scope.launch {
            // Graceful exit gives the Stop disk barrier at most 2s without blocking the UI.
            client?.awaitProgressPersistence()
            onBack()
        }
    }

    fun closeOptionMenu() {
        restoreMenuFocusUntil = android.os.SystemClock.elapsedRealtime() + 300L
        optionMenu = false
        scope.launch {
            delay(80)
            menuFocus.requestTvFocus()
        }
    }

    fun closeQuickPanel(triggerFocus: FocusRequester) {
        restoreMenuFocusUntil = android.os.SystemClock.elapsedRealtime() + 300L
        quickPanel = QuickPanel.NONE
        triggerFocus.requestTvFocus()
    }


    private var episodePagesRevision = LibraryCache.userDataRevision
    fun updateInputs(item: MediaItem, initialSourceId: String?, onBack: () -> Unit, onPlayNext: ((MediaItem) -> Unit)?) {
        this.item = item
        this.initialSourceId = initialSourceId
        this.onBack = onBack
        this.onPlayNext = onPlayNext
        if (episodePagesRevision != LibraryCache.userDataRevision) {
            episodePagesRevision = LibraryCache.userDataRevision
            episodePages = EpisodePickerPages()
        }
    }
}

internal enum class QuickPanel { NONE, SPEED, EPISODES }
