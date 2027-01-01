package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.PlaybackStartIntent
import com.lumina.tv.data.PlaybackProgressSession
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.player.PendingSeekConfirmation
import com.lumina.tv.player.HiddenPlaybackInputState
import com.lumina.tv.player.playbackControlsOverlayVisible
import com.lumina.tv.player.trickplayCanPresent
import android.content.Context
import android.view.Surface
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.media3.exoplayer.ExoPlayer
import com.lumina.tv.player.PlaybackAnalytics
import com.lumina.tv.diag.PlaybackFailureStore
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.MediaChapter
import com.lumina.tv.data.PlaybackMarkers
import com.lumina.tv.data.MediaSource
import com.lumina.tv.player.AudioOutputRenderersFactory
import com.lumina.tv.player.PlaybackLoadDetails
import com.lumina.tv.player.PlaybackLoadKey
import com.lumina.tv.player.PlaybackHttpTrace
import com.lumina.tv.player.PlaybackPath
import com.lumina.tv.player.PlaybackPathFailures
import com.lumina.tv.player.erika.ErikaFallbackMemory
import com.lumina.tv.player.erika.erikaUnavailableReason
import com.lumina.tv.player.FirstFrameRecovery
import com.lumina.tv.player.NextEpisodePrewarm
import com.lumina.tv.player.PlaybackRecoveryBudget
import com.lumina.tv.player.PlaybackSpeedState
import com.lumina.tv.player.CreditsCountdown
import com.lumina.tv.player.PlaybackWatchdog
import com.lumina.tv.player.PlaybackLoadPermit
import com.lumina.tv.player.AudioCapabilities
import com.lumina.tv.player.AudioSupport
import com.lumina.tv.player.AudioOutputSnapshotLedger
import com.lumina.tv.player.AudioTrackCandidate
import com.lumina.tv.player.ManualTrackSelection
import com.lumina.tv.player.TrackMapping
import com.lumina.tv.player.Media3TrackKey
import com.lumina.tv.player.detect
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import org.json.JSONObject
import com.lumina.tv.ui.screens.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import java.lang.ref.WeakReference

/**
 * State for one playback screen instance. Commands are PlayerController extensions
 * in adjacent files, each carrying this one receiver instead of captured state parameters.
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
    private var playNextCallback by mutableStateOf(onPlayNext)
    private val playNextInSession: (MediaItem) -> Unit = { next ->
        descendingNextItem = if (episodeSortDescending && this.item.seriesId != null && next.seriesId == this.item.seriesId) {
            WeakReference(next)
        } else null
        playNextCallback?.invoke(next)
    }
    val onPlayNext get() = playNextInSession.takeIf { playNextCallback != null }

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

    var episodeSortDescending by mutableStateOf(false)

    // Switching episodes replaces the player. Only the exact item passed to the
    // next screen can inherit this order, never a later visit to the same show.
    private companion object {
        var descendingNextItem: WeakReference<MediaItem>? = null
    }

    init {
        episodeSortDescending = descendingNextItem?.get() === item
        descendingNextItem = null
    }

    var exitPromptAt by mutableLongStateOf(0L)

    var showExitPrompt by mutableStateOf(false)

    var seasons by mutableStateOf<List<MediaItem>>(emptyList())

    var quickEpisodes by mutableStateOf<List<MediaItem>>(emptyList())

    val orderedEpisodes get() = if (episodeSortDescending) quickEpisodes.asReversed() else quickEpisodes

    val episodeListState = LazyListState()

    fun episodeFocusIndex(preferCurrent: Boolean): Int {
        val ordered = orderedEpisodes
        if (preferCurrent || onPlayNext == null) {
            val current = ordered.indexOfFirst { it.id == item.id }
            if (current >= 0 || onPlayNext == null) return current
        }
        return if (ordered.isEmpty()) -1 else 0
    }

    var selectedSeasonId by mutableStateOf(item.seasonId)

    var seasonsLoading by mutableStateOf(false)

    var episodesLoading by mutableStateOf(false)

    var episodesLoadFailed by mutableStateOf(false)

    var episodeRetry by mutableIntStateOf(0)

    var episodePages by mutableStateOf(EpisodePickerPages<MediaItem>())

    var degraded by mutableStateOf(false)

    var audioDecodeMode by mutableStateOf(AppRuntime.prefs?.audioDecodeMode ?: "auto")

    var audioDecodeNotice by mutableStateOf<String?>(null)

    val inputSilenceUntil = android.os.SystemClock.elapsedRealtime() + 600L

    var lastMediaPlayPauseAt by mutableLongStateOf(-800L)

    var softDecodeNoticeShown by mutableStateOf(false)

    var rebuildRetry by mutableStateOf(false)

    var firstFrameRecovery by mutableStateOf(FirstFrameRecovery())

    var frameObservation by mutableStateOf(firstFrameRecovery.observation)

    // 保留用户本次播放明确选择的内核，后续重载不覆盖该选择。
    var enginePinned by mutableStateOf<String?>(null)

    // The resolved path selects the engine before loading; this is only the initial view.
    var activeEngine by mutableStateOf("media3")

    var erikaBackend by mutableStateOf<com.lumina.tv.player.erika.ErikaPlayerController?>(null)
    var erikaState by mutableStateOf(com.lumina.tv.player.erika.ErikaPlayerController.State())
    var erikaMenuTrackRevision by mutableIntStateOf(0)
    val erikaFallbacks = ErikaFallbackMemory(mutableStateMapOf())
    val erikaAvailable get() = erikaFallbacks[currentSourceId ?: playbackSource?.id] == null &&
        erikaUnavailableReason(context, playbackSource) == null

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

    var playStartAt by mutableLongStateOf(android.os.SystemClock.elapsedRealtime())

    var engineSwitchTrace by mutableStateOf(mutableListOf<String>())

    var loadDetails by mutableStateOf(PlaybackLoadDetails(PlaybackLoadKey(0, item.id, initialSourceId)))

    var rangeProbeJob by mutableStateOf<Job?>(null)

    var networkRetryCount by mutableIntStateOf(0)

    var sessionGeneration by loadCoordinator::generation

    val playbackDiagnostics = com.lumina.tv.player.PlaybackDiagnostics { PageLog.add(it) }

    val transferProgress = com.lumina.tv.player.MediaTransferProgress()

    val playbackHttpTrace = PlaybackHttpTrace { playbackDiagnostics.identityJson() }

    val watchdog = PlaybackWatchdog()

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

    val phaseTimes = JSONObject()
    var startupMonitor: com.lumina.tv.player.erika.StartupMainMonitor? = null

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

    // Track preferences can migrate legacy records synchronously. Resolve them with the
    // source inventory on IO before assigning the negotiated preference for either engine.
    var subtitlePreference by mutableStateOf<String?>(null)

    private val subtitleOffset = PlaybackSubtitleOffset(AppRuntime.prefs?.subtitleOffsetMs ?: 0L)
    val subtitleOffsetMs: Long get() = subtitleOffset.milliseconds

    fun updateSubtitleOffset(value: Long) = subtitleOffset.update(value) { offset ->
        subtitleRenderersFactory.subtitleOffsetMs = offset
        erikaBackend?.setSubtitleOffset(offset)
        AppRuntime.prefs?.let { if (it.subtitleOffsetMs != offset) it.subtitleOffsetMs = offset }
    }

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

    val episodeSortFocus = FocusRequester()

    val seasonRowFocus = FocusRequester()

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

    var media3Player by mutableStateOf<ExoPlayer?>(null)

    var playbackAnalytics by mutableStateOf<PlaybackAnalytics?>(null)

    var analyticsOwner by mutableStateOf<ExoPlayer?>(null)

    val media3Owner = java.util.concurrent.atomic.AtomicReference<ExoPlayer?>(null)

    val exo get() = media3Player

    var media3ListenersReady by mutableStateOf(kotlinx.coroutines.CompletableDeferred<Unit>())

    val currentExo get() = exo

    val attachedPlayerView = java.util.concurrent.atomic.AtomicReference<PlayerView?>(null)

    val instanceJob = SupervisorJob(scope.coroutineContext[Job])

    val instanceScope = CoroutineScope(scope.coroutineContext + instanceJob)

    var loadWorkJob by mutableStateOf<Job>(SupervisorJob(instanceJob))

    val creditsCountdown = CreditsCountdown<MediaItem>(instanceScope, { PageLog.add(it) })

    var autoNextForeground by mutableStateOf(inputLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))

    val manualTrackInstance = java.util.UUID.randomUUID().toString()

    var pendingManualAudio by mutableStateOf<ManualTrackSelection?>(null)

    var pendingManualSubtitle by mutableStateOf<ManualTrackSelection?>(null)

    var playbackLoadPermit by mutableStateOf<PlaybackLoadPermit?>(null)

    var media3LoadGeneration by mutableIntStateOf(-1)

    val disposeMedia3 = this::retireMedia3Player

    val isBufferingForDisplay get() = ((isActuallyStalled && showStallOverlay) || initialLoadPending) &&
        error == null && playbackStatusNotice == null

    val controlsOverlayVisible get() = playbackControlsOverlayVisible(controlsVisible, seekHoldActive, optionMenu, isBufferingForDisplay)

    val canShowTrickplay get() = trickplayCanPresent(controlsOverlayVisible, previewActive, duration,
        previewDisabled || quickPanel != QuickPanel.NONE || error != null)

    val latestAudioRouteHandler: (AudioCapabilities) -> Unit = this::handleAudioRoute

    val runtimeContextToken = Any()
    var diagnosticVideoRange = "unknown"

    val diagnosticSessionId = ExitSessionDiagnostics.newSession()

    val hostActiveEngine get() = activeEngine

    val hostResumedByBackground get() = resumedByBackground

    val hostSessionGeneration get() = sessionGeneration

    var seasonChangePendingFocus by mutableStateOf(false)

    private var episodePagesRevision = LibraryCache.userDataRevision
    fun updateInputs(item: MediaItem, initialSourceId: String?, onBack: () -> Unit, onPlayNext: ((MediaItem) -> Unit)?) {
        this.item = item
        this.initialSourceId = initialSourceId
        this.onBack = onBack
        playNextCallback = onPlayNext
        if (episodePagesRevision != LibraryCache.userDataRevision) {
            episodePagesRevision = LibraryCache.userDataRevision
            episodePages = EpisodePickerPages()
        }
    }
}

internal enum class QuickPanel { NONE, SPEED, EPISODES }
