package com.lumina.tv.ui.screens

import com.lumina.tv.data.ImageSizes

import com.lumina.tv.ui.components.TvFocusBoundary
import com.lumina.tv.ui.components.requestTvFocus

import com.lumina.tv.data.catchingRequest
import com.lumina.tv.data.PlaybackStartIntent
import com.lumina.tv.data.playbackReloadIntent
import com.lumina.tv.data.PlaybackProgressSession
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.LuminaUserAgent
import com.lumina.tv.data.logSourceUserAgent
import com.lumina.tv.data.sourceUserAgent
import com.lumina.tv.data.RequestTimeoutException
import com.lumina.tv.data.TimelineOrigin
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
import com.lumina.tv.player.HiddenPlaybackKey
import com.lumina.tv.player.HiddenPlaybackInputState
import com.lumina.tv.player.HiddenPlaybackEvent
import com.lumina.tv.player.HiddenPlaybackAction
import com.lumina.tv.player.HIDDEN_OK_HOLD_MS
import com.lumina.tv.player.reduceHiddenPlaybackInput
import com.lumina.tv.player.hiddenTouchEnabled
import com.lumina.tv.player.playbackControlsOverlayVisible
import com.lumina.tv.player.trickplayCanPresent

import android.os.Build
import android.os.BatteryManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.text.format.DateFormat
import android.view.SurfaceHolder
import android.view.Surface
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items as rowItems
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.lumina.tv.ui.components.mediaImagePlaceholder
import com.lumina.tv.ui.components.rememberSizedMediaImage
import com.lumina.tv.ui.components.rememberMediaImageSize
import com.lumina.tv.ui.components.MediaPlaceholderColor
import coil.compose.AsyncImage
import androidx.media3.common.C
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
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
import com.lumina.tv.data.MediaStream
import com.lumina.tv.data.MediaSource
import com.lumina.tv.data.TmdbClient
import com.lumina.tv.data.resolveTmdbMetadataItem
import com.lumina.tv.data.WideImageCandidate
import com.lumina.tv.data.wideImageCandidates
import com.lumina.tv.data.chooseSimilar
import com.lumina.tv.data.toSourceOption
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.GlassPanel
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.Accent2
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.TypeScale
import com.lumina.tv.player.AudioOutputRenderersFactory
import com.lumina.tv.player.Anime4kConfig
import com.lumina.tv.player.MpvPlayerController
import com.lumina.tv.player.MpvAvailabilityProbe
import com.lumina.tv.player.mpvLibrariesInstalled
import com.lumina.tv.player.PlaybackLoadDetails
import com.lumina.tv.player.PlaybackLoadKey
import com.lumina.tv.player.shouldSyncMpvAudioTrack
import com.lumina.tv.player.audioMimeForSourceHint
import com.lumina.tv.player.MpvAudioDiagnostics
import com.lumina.tv.diag.DiagPayload
import com.lumina.tv.diag.releaseWithDiagnosticSnapshot
import com.lumina.tv.ui.components.DiagExportDialog
import com.lumina.tv.player.PlaybackErrorCategory
import com.lumina.tv.player.PlaybackErrorRoute
import com.lumina.tv.player.playbackErrorRoute
import com.lumina.tv.player.shouldRetryNetworkPlayback
import com.lumina.tv.player.playbackNetworkRetryDelayMs
import com.lumina.tv.player.shouldRecoverAudioWithoutSelection
import com.lumina.tv.player.PlaybackRangeProbe
import com.lumina.tv.player.PlaybackHttpTrace
import com.lumina.tv.player.classifyPlaybackError
import com.lumina.tv.player.OptionalVttDataSourceFactory
import com.lumina.tv.player.PlaybackPath
import com.lumina.tv.player.PlaybackPathFailure
import com.lumina.tv.player.PlaybackPathFailures
import com.lumina.tv.player.classifyRendererFailure
import com.lumina.tv.player.RendererFailureRoute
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
import com.lumina.tv.player.runPrewarmLookup
import com.lumina.tv.player.Media3ResourcePlan
import com.lumina.tv.player.Media3SourceWiring
import com.lumina.tv.player.PlaybackRecoveryBudget
import com.lumina.tv.player.PlayerLifecycle
import com.lumina.tv.player.PlayerHostLifecycleEvent
import com.lumina.tv.player.reducePlayerHostLifecycle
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
import com.lumina.tv.player.WatchdogLoadIdentity
import com.lumina.tv.player.sampleWatchdogTimeline
import com.lumina.tv.player.WatchdogReason
import com.lumina.tv.player.StabilityMetrics
import com.lumina.tv.player.AudioFocusGuard
import com.lumina.tv.player.AudioCapabilities
import com.lumina.tv.player.selectedAudioForRouteChange
import com.lumina.tv.player.audioRouteNeedsRecovery
import com.lumina.tv.player.AudioCodecMatrix
import com.lumina.tv.player.AudioRouteMonitor
import com.lumina.tv.player.AudioSupport
import com.lumina.tv.player.AudioOutputBinding
import com.lumina.tv.player.AudioOutputConfidence
import com.lumina.tv.player.AudioOutputSnapshot
import com.lumina.tv.player.AudioOutputSnapshotLedger
import com.lumina.tv.player.Media3AudioPath
import com.lumina.tv.player.media3AudioPath
import com.lumina.tv.player.AudioTrackCandidate
import com.lumina.tv.player.ManualTrackSelection
import com.lumina.tv.player.TrackMemoryType
import com.lumina.tv.player.TrackMemoryIdentity
import com.lumina.tv.player.sameTrackMemoryIdentity
import com.lumina.tv.player.trackMemoryIdentity
import com.lumina.tv.player.TrackMapping
import com.lumina.tv.player.TrackMappingContext
import com.lumina.tv.player.Media3TrackKey
import com.lumina.tv.player.media3TrackMapping
import com.lumina.tv.player.media3OrderEvidence
import com.lumina.tv.player.candidateFor
import com.lumina.tv.player.preferredAudioStream
import com.lumina.tv.player.resolveSubtitlePreference
import com.lumina.tv.player.sourceHint
import com.lumina.tv.player.detect
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

const val AUDIO_TRACK_UNRESOLVED_NOTICE = "这条音轨的对应关系不确定，请选择下方播放器音轨"

fun timelineNoticeMayClear(current: String?, expected: String): Boolean = current == expected

internal fun formatTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

private fun buildSeekPreviewHint(dir: Int, tierSec: Int, targetMs: Long, chapter: String?): String {
    val arrow = if (dir > 0) "»" else "«"
    val sign = if (dir > 0) "+" else "-"
    val body = "$sign${tierSec}s  $arrow  ${formatTime(targetMs)}"
    return if (chapter.isNullOrBlank()) body else "$body · $chapter"
}

private inline fun CoroutineScope.safeLaunch(crossinline block: suspend () -> Unit) =
    launch {
        try { block() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { android.util.Log.e("LuminaTV", "Async player operation failed", e) }
    }

private fun playbackNetworkMessage(error: Throwable): String {
    if (error is RetirementBlockedException) return "旧播放资源未能确认释放，已停止新播放"
    val causeChain = generateSequence(error) { it.cause }.toList()
    val message = causeChain.joinToString(" ") { it.message.orEmpty() }
    val status = causeChain.filterIsInstance<com.lumina.tv.data.EmbyException>().firstNotNullOfOrNull { it.httpStatus }
    return when {
        isCertificateFailure(error) -> CERTIFICATE_ERROR_MESSAGE
        causeChain.any { it is RequestTimeoutException } -> "播放请求超时，请重试"
        status == 401 || status == 403 || message.contains("HTTP 401") || message.contains("HTTP 403") -> "登录已失效，请重新登录"
        status != null && status >= 500 -> "服务器错误（$status）"
        causeChain.any { it is java.net.SocketException || it is java.net.SocketTimeoutException || it is java.io.InterruptedIOException } ||
            message.contains("connection reset", true) || message.contains("timeout", true) || message.contains("timed out", true) -> "网络中断，请检查连接后重试"
        else -> error.message?.takeIf { it.isNotBlank() } ?: "播放请求失败，请重试"
    }
}

/** Complete a failed preparation only while its load still owns the screen. */
internal suspend fun finishPlaybackLoadFailure(
    failure: Exception,
    ownsLoad: () -> Boolean,
    updateStalled: (Boolean) -> Unit,
    clearTarget: () -> Unit,
    publishError: (String) -> Unit,
): Boolean {
    if (failure is CancellationException) throw failure
    currentCoroutineContext().ensureActive()
    if (!ownsLoad()) return false
    clearTarget()
    updateStalled(false)
    publishError(playbackNetworkMessage(failure))
    return true
}

private fun audioMime(codec: String?): String? = audioMimeForSourceHint(codec.orEmpty())

/** Returns a skip reason for next-episode prewarming; any available network is allowed. */
private fun prewarmNextSkipReason(context: Context, next: MediaItem): String? {
    val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return "no_network"
    val network = connectivity.activeNetwork ?: return "no_network"
    connectivity.getNetworkCapabilities(network) ?: return "no_network"

    val batteryPercent = runCatching {
        context.getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
    }.getOrNull() ?: runCatching {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) (level * 100) / scale else null
    }.getOrNull()
    if (batteryPercent != null && batteryPercent <= 20) return "battery_low"

    val resolution = next.resolution.orEmpty()
    val width = Regex("(\\d{3,5})\\s*[x×]\\s*\\d{3,5}", RegexOption.IGNORE_CASE)
        .find(resolution)?.groupValues?.getOrNull(1)?.toIntOrNull()
    if ((width != null && width >= 3840) || resolution.contains("4K", ignoreCase = true) ||
        resolution.contains("2160", ignoreCase = true)
    ) return "high_bitrate"
    return null
}

private suspend fun ensureAnime4kShaders(context: Context, names: List<String>): List<String>? =
    withContext(Dispatchers.IO) {
        runCatching {
            val shaderDirectory = java.io.File(context.cacheDir, "anime4k")
            if (!shaderDirectory.isDirectory && !shaderDirectory.mkdirs()) {
                error("anime4k cache directory unavailable")
            }
            names.map { name ->
                val target = java.io.File(shaderDirectory, name)
                val assetLength = runCatching {
                    context.assets.openFd("anime4k/$name").use { it.length }
                }.getOrNull()?.takeIf { it >= 0L }
                val targetIsFile = target.isFile
                val sameLength = targetIsFile && assetLength != null && target.length() == assetLength
                if (!sameLength) {
                    val contents = context.assets.open("anime4k/$name").use { it.readBytes() }
                    val sameCompressedContents = assetLength == null && targetIsFile &&
                        target.readBytes().contentEquals(contents)
                    if (!sameCompressedContents) target.writeBytes(contents)
                }
                target.absolutePath
            }
        }.getOrNull()
    }


private fun media3AudioTracks(tracks: Tracks): List<MediaStream> = tracks.groups
    .filter { it.type == C.TRACK_TYPE_AUDIO }
    .flatMap { group ->
        (0 until group.length).map { index ->
            val format = group.getTrackFormat(index)
            MediaStream(
                index = format.id?.toIntOrNull() ?: index,
                type = "Audio",
                codec = format.sampleMimeType?.substringAfter('/') ?: format.codecs,
                language = format.language,
                title = format.label,
                isDefault = group.isTrackSelected(index),
                isExternal = false,
                displayTitle = format.label,
                channels = format.channelCount.takeIf { it > 0 },
                sampleRate = format.sampleRate.takeIf { it > 0 },
            )
        }
    }

@Composable
fun PlayerScreen(
    item: MediaItem,
    initialSourceId: String? = null,
    startIntent: PlaybackStartIntent = PlaybackStartIntent.Resume,
    onBack: () -> Unit,
    onPlayNext: ((MediaItem) -> Unit)? = null,
) {
    val context = LocalContext.current
    var audioCaps by remember(item.id) { mutableStateOf(runCatching { detect(context) }.getOrDefault(AudioCapabilities(emptyMap()))) }
    var audioSupport by remember(item.id) { mutableStateOf(AudioSupport.DECODE_ONLY) }
    val client = AppRuntime.client
    var failedBufferingImages by remember(item.id, client) { mutableStateOf<Set<String>>(emptySet()) }
    var tmdbBackdrop by remember(item.id, client) { mutableStateOf<String?>(null) }
    LaunchedEffect(item, client) {
        tmdbBackdrop = null
        val metadata = resolveTmdbMetadataItem(item) { seriesId ->
            LibraryCache.detail(seriesId)?.item ?: client?.getItem(seriesId)
        } ?: return@LaunchedEffect
        tmdbBackdrop = catchingRequest {
            TmdbClient.lookup(metadata.type, metadata.name, metadata.year)?.backdropUrl
        }.getOrNull()
    }
    val playerExceptionHandler = remember { CoroutineExceptionHandler { _, error -> android.util.Log.e("LuminaTV", "Player coroutine failed", error) } }
    val scope = rememberCoroutineScope { playerExceptionHandler }
    LaunchedEffect(Unit) { PlaybackCache.autoTrim(context) }

    var controlsVisible by remember { mutableStateOf(true) }
    var controlHasFocus by remember { mutableStateOf(false) }
    var lastInteractionAt by remember { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    var clockText by remember { mutableStateOf("") }
    var isPlaying by remember { mutableStateOf(true) }
    var pauseIndicatorUntil by remember { mutableStateOf(0L) }
    var isActuallyStalled by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(false) }
    var showStallOverlay by remember { mutableStateOf(false) }
    var position by remember(item.id) { mutableLongStateOf(0L) }
    var duration by remember(item.id) { mutableLongStateOf(0L) }
    var estimatedBitrate by remember { mutableLongStateOf(0L) }
    var seekStepSeconds by remember { mutableIntStateOf(AppRuntime.prefs?.seekStepSeconds ?: 10) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var speedState by remember { mutableStateOf(PlaybackSpeedState(AppRuntime.prefs?.defaultSpeed ?: 1.0f)) }
    var optionMenu by remember { mutableStateOf(false) }
    var quickPanel by remember { mutableStateOf(QuickPanel.NONE) }
    var exitPromptAt by remember { mutableLongStateOf(0L) }
    var showExitPrompt by remember { mutableStateOf(false) }
    var seasons by remember(item.seriesId) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var quickEpisodes by remember(item.seriesId) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var selectedSeasonId by remember(item.seriesId, item.seasonId) { mutableStateOf(item.seasonId) }
    var seasonsLoading by remember { mutableStateOf(false) }
    var episodesLoading by remember { mutableStateOf(false) }
    var episodesLoadFailed by remember { mutableStateOf(false) }
    var episodeRetry by remember { mutableIntStateOf(0) }
    val episodePages = remember(item.seriesId, client, LibraryCache.userDataRevision) { EpisodePickerPages<MediaItem>() }
    var degraded by remember { mutableStateOf(false) }
    var audioDecodeMode by remember { mutableStateOf(AppRuntime.prefs?.audioDecodeMode ?: "auto") }
    var audioDecodeNotice by remember { mutableStateOf<String?>(null) }
    var playerVolumePercent by remember(item.id) {
        mutableIntStateOf((AppRuntime.prefs?.playerVolume ?: 100).coerceIn(0, 100))
    }
    var lastAudibleVolumePercent by remember(item.id) {
        mutableIntStateOf((AppRuntime.prefs?.playerVolume ?: 100).let { if (it > 0) it.coerceAtMost(100) else 100 })
    }
    var volumeOsdVisible by remember(item.id) { mutableStateOf(false) }
    var volumeOsdUntil by remember(item.id) { mutableLongStateOf(0L) }
    var activeAudioPassthrough by remember(item.id) { mutableStateOf(false) }
    var passthroughVolumeAdjustments by remember(item.id) { mutableIntStateOf(0) }
    var passthroughPromptShown by remember(item.id) { mutableStateOf(false) }
    var passthroughPromptVisible by remember(item.id) { mutableStateOf(false) }
    val inputSilenceUntil = remember(item.id) { android.os.SystemClock.elapsedRealtime() + 600L }
    var lastMediaPlayPauseAt by remember(item.id) { mutableLongStateOf(-800L) }

    LaunchedEffect(controlsVisible) {
        if (controlsVisible) {
            val pattern = if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"
            val formatter = SimpleDateFormat(pattern, Locale.getDefault())
            while (true) {
                clockText = formatter.format(Date())
                delay(1000)
            }
        }
    }
    var softDecodeNoticeShown by remember(item.id) { mutableStateOf(false) }
    var rebuildRetry by remember(item.id) { mutableStateOf(false) }
    var firstFrameRecovery by remember(item.id) { mutableStateOf(FirstFrameRecovery()) }
    var frameObservation by remember(item.id) { mutableStateOf(firstFrameRecovery.observation) }
    // 保留用户本次播放明确选择的内核，后续重载不覆盖该选择。
    var enginePinned by remember(item.id) { mutableStateOf<String?>(null) }
    val mpvInstalled = remember(context) { mpvLibrariesInstalled(context) }
    var mpvInitializationFailed by remember { mutableStateOf(false) }
    val mpvAvailable = mpvInstalled && !mpvInitializationFailed
    var mpvMenuTrackRevision by remember { mutableIntStateOf(0) }
    // The resolved path selects the engine before loading; this is only the initial view.
    var activeEngine by remember(item.id) { mutableStateOf("media3") }
    var mpvBackend by remember(item.id) { mutableStateOf<MpvPlayerController?>(null) }
    var mpvState by remember(item.id) { mutableStateOf(MpvPlayerController.State()) }
    var currentSurface by remember(item.id) { mutableStateOf<Surface?>(null) }
    var currentSurfaceSize by remember(item.id) { mutableStateOf<Pair<Int, Int>?>(null) }
    var reloadKey by remember(item.id) { mutableIntStateOf(0) }
    // 转码流（HLS）解析失败时改拉原文件直连
    var forceDirectNext by remember(item.id) { mutableStateOf(false) }
    var directFallbackTried by remember(item.id) { mutableStateOf(false) }
    val loadCoordinator = remember(item.id) { com.lumina.tv.player.PlaybackLoadCoordinator(initialSourceId) }
    val badHttpFallbackStage by loadCoordinator::badHttpFallbackStage
    var manualAudioStreamSelection by remember(item.id) { mutableStateOf(false) }
    var transcodeFallbackTried by remember(item.id) { mutableStateOf(false) }
    // 同一部片可能有多个版本（不同压制/大小），一个播不了就换下一个
    var mediaSources by remember(item.id) { mutableStateOf<List<MediaSource>>(emptyList()) }
    var triedSources by remember(item.id) { mutableStateOf<Set<String>>(emptySet()) }
    var reloadForceTranscode by remember(item.id) { mutableStateOf(AppRuntime.prefs?.forceTranscode ?: false) }
    var playbackSource by remember(item.id) { mutableStateOf<MediaSource?>(null) }
    var noAudioRetryTried by remember(item.id) { mutableStateOf(false) }
    var bufferingTimedOut by remember(item.id) { mutableStateOf(false) }
    var showDiagExport by remember { mutableStateOf(false) }
    var showMpvConfirm by remember { mutableStateOf(false) }
    var playStartAt by remember(item.id) { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    var engineSwitchTrace by remember(item.id) { mutableStateOf(mutableListOf<String>()) }
    var loadDetails by remember(item.id) {
        mutableStateOf(PlaybackLoadDetails(PlaybackLoadKey(0, item.id, initialSourceId)))
    }
    var rangeProbeJob by remember(item.id) { mutableStateOf<Job?>(null) }
    var networkRetryCount by remember(item.id) { mutableIntStateOf(0) }
    var sessionGeneration by loadCoordinator::generation
    val playbackDiagnostics = remember(item.id) { com.lumina.tv.player.PlaybackDiagnostics { PageLog.add(it) } }
    val playbackHttpTrace = remember(item.id) { PlaybackHttpTrace { playbackDiagnostics.identityJson() } }
    val watchdog = remember(item.id) { PlaybackWatchdog() }
    var mpvBufferProgress by remember(item.id) { mutableStateOf<Pair<Long, Long>?>(null) }
    val recoveryBudget = remember(item.id) { PlaybackRecoveryBudget().apply { resetForNewItem() } }
    val failureObservationClock = remember(item.id) { PlaybackObservationClock() }
    var requestedBitrateBps by remember(item.id) { mutableStateOf<Long?>(null) }
    val startupBandwidth = remember(item.id) { StartupBandwidthMonitor() }
    var startupBandwidthNotice by remember(item.id) { mutableStateOf<String?>(null) }
    remember(item.id) { PlaybackFailureStore.begin(context, playbackDiagnostics.sessionId) }
    val pathFailures = remember(item.id) { PlaybackPathFailures() }
    var currentPath by remember(item.id) { mutableStateOf<PlaybackPath?>(null) }
    var reloadPending by remember(item.id) { mutableStateOf(false) }
    var reloadUsesRecoveryAttempt by remember(item.id) { mutableStateOf(false) }
    val audioMpvAttempts = remember(item.id) { mutableSetOf<PlaybackPath>() }
    val audioMpvFailures = remember(item.id) { mutableSetOf<PlaybackPath>() }
    val audioAlternativeAttempts = remember(item.id) { mutableSetOf<String>() }
    var audioRecoveryJob by remember(item.id) { mutableStateOf<Job?>(null) }
    var audioRecoveryTrack by remember(item.id) { mutableStateOf<AudioTrackCandidate?>(null) }
    var audioRecoverySourceId by remember(item.id) { mutableStateOf<String?>(null) }
    var media3AudioCandidates by remember(item.id) { mutableStateOf<List<AudioTrackCandidate>>(emptyList()) }
    var media3AudioSourceId by remember(item.id) { mutableStateOf<String?>(null) }
    var recovering by remember(item.id) { mutableStateOf(false) }
    var loadStartedAt by remember(item.id) { mutableLongStateOf(0L) }
    var readyAt by remember(item.id) { mutableLongStateOf(0L) }
    var firstFrameAt by remember(item.id) { mutableLongStateOf(0L) }
    var bytesLoaded by remember(item.id) { mutableLongStateOf(0L) }
    val initialStartIntent = remember(item.id) { startIntent }
    var recoveryStartIntent by remember(item.id) { mutableStateOf(initialStartIntent) }
    var pendingStartIntent by remember(item.id) { mutableStateOf<PlaybackStartIntent?>(initialStartIntent) }
    var desiredPlaying by loadCoordinator::desiredPlaying
    var currentTarget by remember(item.id) { mutableStateOf<EmbyClient.PlaybackTarget?>(null) }
    var lastPlayerPositionMs by remember(item.id) { mutableStateOf<Long?>(null) }
    var media3PositionAvailable by remember(item.id) { mutableStateOf(false) }
    var strmRestartNoticePending by remember(item.id) { mutableStateOf(false) }
    var strmRestartNoticeShown by remember(item.id) { mutableStateOf(false) }
    var strmResumeFallback by remember(item.id) { mutableStateOf<JSONObject?>(null) }
    var lastRequestedStartMs by remember(item.id) { mutableLongStateOf(0L) }
    var loadJob by remember(item.id) { mutableStateOf<Job?>(null) }
    var phaseTimes by remember(item.id) { mutableStateOf(JSONObject()) }
    var droppedFrames by remember(item.id) { mutableLongStateOf(0L) }
    var renderedFrames by remember(item.id) { mutableLongStateOf(0L) }
    var bufferingCount by remember(item.id) { mutableIntStateOf(0) }
    var bufferingDurationMs by remember(item.id) { mutableLongStateOf(0L) }
    var bufferingStartedAt by remember(item.id) { mutableLongStateOf(0L) }
    var loadingStartedAt by remember(item.id) { mutableLongStateOf(0L) }
    var loadingCount by remember(item.id) { mutableIntStateOf(0) }
    var loadingDurationMs by remember(item.id) { mutableLongStateOf(0L) }
    var dvDecoderPath by remember(item.id) { mutableStateOf<String?>(null) }
    var activeVideoDecoder by remember(item.id) { mutableStateOf<String?>(null) }
    var firstFrameRendered by remember(item.id) { mutableStateOf(false) }
    var initialLoadPending by remember(item.id) { mutableStateOf(false) }
    var tunnelingEnabled by remember(item.id) { mutableStateOf(false) }
    var tunnelingFallbackTried by remember(item.id) { mutableStateOf(false) }
    var resumedByBackground by remember(item.id) { mutableStateOf(false) }
    var playbackStatusNotice by remember(item.id) { mutableStateOf<String?>(null) }
    var failurePhase by remember(item.id) { mutableStateOf("未知") }
    var currentSourceId by remember(item.id) { mutableStateOf(initialSourceId) }
    var resizeMode by remember { mutableIntStateOf(AspectRatioFrameLayout.RESIZE_MODE_FIT) }
    val prewarm = remember(item.id) { NextEpisodePrewarm() }
    var prewarmJob by remember(item.id) { mutableStateOf<Job?>(null) }
    var seekHint by remember { mutableStateOf<String?>(null) }
    var currentResolution by remember { mutableStateOf<String?>(null) }
    val seekStepMs = seekStepSeconds * 1000L
    var subScale by remember { mutableFloatStateOf(AppRuntime.prefs?.subtitleScale ?: 1.0f) }
    var subtitleColor by remember { mutableIntStateOf(AppRuntime.prefs?.subtitleColor ?: android.graphics.Color.WHITE) }
    var subtitleOutline by remember { mutableStateOf(AppRuntime.prefs?.subtitleOutline ?: true) }
    var subtitlePosition by remember { mutableFloatStateOf(AppRuntime.prefs?.subtitlePosition ?: 0.08f) }
    var subtitleBg by remember { mutableStateOf(AppRuntime.prefs?.subtitleBg ?: false) }
    var subtitlePreference by remember(item.id) { mutableStateOf(AppRuntime.prefs?.subtitlePreferenceFor(item.id, playbackSource)) }
    var subtitleOffsetMs by remember { mutableLongStateOf(AppRuntime.prefs?.subtitleOffsetMs ?: 0L) }
    var seekHoldActive by remember { mutableStateOf(false) }
    var hiddenInputState by remember(item.id) { mutableStateOf(HiddenPlaybackInputState()) }
    var seekInFlight by remember { mutableStateOf(false) }
    var pendingSeekTarget by remember { mutableStateOf<Long?>(null) }
    var seekTimeoutJob by remember { mutableStateOf<Job?>(null) }
    var seekConfirmation by remember(item.id) { mutableStateOf<PendingSeekConfirmation?>(null) }
    var seekConfirmationJob by remember(item.id) { mutableStateOf<Job?>(null) }
    var chapters by remember { mutableStateOf<List<MediaChapter>>(emptyList()) }
    var playbackMarkers by remember(item.id) { mutableStateOf<PlaybackMarkers?>(null) }
    var chapterPanel by remember { mutableStateOf(false) }
    var previewTargetMs by remember(item.id) { mutableStateOf<Long?>(null) }
    var previewFrame by remember(item.id) { mutableStateOf<ByteArray?>(null) }
    var previewActive by remember(item.id) { mutableStateOf(false) }
    var previewRequestInFlight by remember(item.id) { mutableStateOf(false) }
    var previewDisabled by remember(item.id) { mutableStateOf(false) }
    var lastHoldPreviewAt by remember(item.id) { mutableLongStateOf(0L) }
    var seekPreviewTargetMs by remember(item.id) { mutableStateOf<Long?>(null) }
    var seekPreviewDir by remember(item.id) { mutableIntStateOf(0) }
    var seekPreviewTierSec by remember(item.id) { mutableIntStateOf(0) }
    var seekPreviewChapter by remember(item.id) { mutableStateOf<String?>(null) }
    var seekPreviewJob by remember(item.id) { mutableStateOf<Job?>(null) }
    var seekPreviewTimedOut by remember(item.id) { mutableStateOf(false) }
    var seekCommitHintTargetMs by remember(item.id) { mutableStateOf<Long?>(null) }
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
    var subtitleSelectionApplied by remember(item.id) { mutableStateOf(false) }
    var audioMapping by remember(item.id) { mutableStateOf(TrackMapping<Media3TrackKey>(emptyList())) }
    var subtitleMapping by remember(item.id) { mutableStateOf(TrackMapping<Media3TrackKey>(emptyList())) }
    var audioSelectionApplied by remember(item.id) { mutableStateOf(false) }
    var selectedAudioStreamIndex by remember(item.id) { mutableStateOf<Int?>(null) }
    var progressSession by remember(item.id, client) { mutableStateOf<PlaybackProgressSession?>(null) }
    var exitPending by remember(item.id) { mutableStateOf(false) }

    val introSeconds = playbackMarkers?.introEndMs?.takeIf { it > 0L && (duration <= 0L || it < duration) }
        ?.div(1000L)?.toInt()
        ?: (AppRuntime.prefs?.introSecondsFor(item.id) ?: 0)
    val creditsStartMs = playbackMarkers?.creditsStartMs
    val currentCreditsStartMs by rememberUpdatedState(creditsStartMs)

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
    val titleLogo = remember(item.id) {
        val c = AppRuntime.client
        val own = c?.logoUrl(item)
        if (own != null) own
        else item.seriesId?.let { sid -> LibraryCache.detailStale(sid)?.item?.let { c?.logoUrl(it) } }
    }
    val displayTitle = buildString {
        append(item.seriesName ?: item.name)
        if (item.seriesId != null && item.indexNumber != null) {
            append(" · S")
            append((item.parentIndexNumber ?: 0).toString().padStart(2, '0'))
            append("E")
            append(item.indexNumber.toString().padStart(2, '0'))
        }
    }

    val hideFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val seekBarFocus = remember { FocusRequester() }
    val speedFocus = remember { FocusRequester() }
    val episodeFocus = remember { FocusRequester() }
    val episodeRetryFocus = remember { FocusRequester() }
    val menuFocus = remember { FocusRequester() }
    val speedFirstFocus = remember { FocusRequester() }
    val seasonFocuses = remember(item.seriesId) { mutableMapOf<String, FocusRequester>() }
    val episodeItemFocuses = remember(item.seriesId) { mutableMapOf<String, FocusRequester>() }
    var quickContentHasFocus by remember { mutableStateOf(false) }
    val inputMode = LocalInputModeManager.current
    var restoreMenuFocusUntil by remember { mutableLongStateOf(0L) }
    var titleLogoFailed by remember(item.id) { mutableStateOf(false) }


    val audioOutputLedger = remember(item.id) { AudioOutputSnapshotLedger() }
    val currentAudioDecodeMode by rememberUpdatedState(audioDecodeMode)
    val subtitleRenderersFactory = remember(item.id) {
        AudioOutputRenderersFactory(context) { currentAudioDecodeMode }
    }
    val fastStart = AppRuntime.prefs?.fastStart != false
    var activeTrackSelector by remember(item.id) {
        mutableStateOf<androidx.media3.exoplayer.trackselection.DefaultTrackSelector?>(null)
    }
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

    var media3Player by remember(item.id) { mutableStateOf<ExoPlayer?>(null) }
    var playbackAnalytics by remember(item.id) { mutableStateOf<PlaybackAnalytics?>(null) }
    var analyticsOwner by remember(item.id) { mutableStateOf<ExoPlayer?>(null) }
    fun detachPlaybackAnalytics(player: ExoPlayer?) {
        if (player == null || analyticsOwner !== player) return
        playbackAnalytics?.let { listener ->
            player.removeAnalyticsListener(listener)
            listener.summary()
        }
        analyticsOwner = null
        playbackAnalytics = null
    }
    val media3Owner = remember(item.id) { java.util.concurrent.atomic.AtomicReference<ExoPlayer?>(null) }
    val exo = media3Player
    var media3ListenersReady by remember(item.id) { mutableStateOf(kotlinx.coroutines.CompletableDeferred<Unit>()) }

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

    DisposableEffect(exo, activeEngine) {
        if (exo == null) return@DisposableEffect onDispose { }
        exo.setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            activeEngine != "mpv",
        )
        onDispose { }
    }

    // Apply immediate audio-mode changes as well as the settings used by a newly created player.
    LaunchedEffect(exo, audioDecodeMode) {
        if (exo == null) return@LaunchedEffect
        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
            .setAudioOffloadPreferences(media3AudioOffloadPreferences(audioDecodeMode)).build()
    }

    // Session authority outlives construction; child work is cancelled at every generation boundary.
    val currentExo by rememberUpdatedState(exo)
    val attachedPlayerView = remember(item.id) { java.util.concurrent.atomic.AtomicReference<PlayerView?>(null) }
    val instanceJob = remember(item.id) { SupervisorJob(scope.coroutineContext[Job]) }
    val instanceScope = remember(instanceJob) { CoroutineScope(scope.coroutineContext + instanceJob) }
    var loadWorkJob by remember(item.id) { mutableStateOf<Job>(SupervisorJob(instanceJob)) }
    fun launchLoadWork(block: suspend CoroutineScope.() -> Unit): Job =
        CoroutineScope(scope.coroutineContext + loadWorkJob).launch(block = block)
    val creditsCountdown = remember(item.id) { CreditsCountdown<MediaItem>(instanceScope, { PageLog.add(it) }) }
    val inputLifecycleOwner = LocalLifecycleOwner.current
    var autoNextForeground by remember(inputLifecycleOwner) {
        mutableStateOf(inputLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    val manualTrackInstance = remember(item.id) { java.util.UUID.randomUUID().toString() }
    var pendingManualAudio by remember(item.id) { mutableStateOf<ManualTrackSelection?>(null) }
    var pendingManualSubtitle by remember(item.id) { mutableStateOf<ManualTrackSelection?>(null) }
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
    var playbackLoadPermit by remember(item.id) { mutableStateOf<PlaybackLoadPermit?>(null) }
    var media3LoadGeneration by remember(item.id) { mutableIntStateOf(-1) }
    fun isCurrentLoad(generation: Int): Boolean =
        instanceJob.isActive && loadCoordinator.accepts(generation)
    fun isCurrentMedia3(): Boolean = exo != null && currentExo === exo && !reloadPending && activeEngine == "media3" &&
        isCurrentLoad(media3LoadGeneration) && exo.currentMediaItem?.mediaId == "${item.id}:$media3LoadGeneration"
    fun isCurrentMedia3Event(eventTime: AnalyticsListener.EventTime?): Boolean {
        val timeline = eventTime?.timeline ?: return false
        if (!isCurrentMedia3() || timeline.isEmpty) return false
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

    fun observedPlayerPositionMs(): Long? = runCatching { when (activeEngine) {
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

    LaunchedEffect(error, progressSession) {
        if (error != null) reportStopInAppScope()
    }

    DisposableEffect(exo, item.id, media3LoadGeneration, frameObservation) {
        if (exo == null) return@DisposableEffect onDispose { }
        val frameGeneration = media3LoadGeneration
        val frameToken = frameObservation
        // Also reopen the observation gate if a seek is ignored and ordinary frames keep arriving.
        // We use the callback as frame evidence, not its container-dependent presentation timestamp.
        val listener = androidx.media3.exoplayer.video.VideoFrameMetadataListener { _, _, _, _ ->
            val frameAt = android.os.SystemClock.elapsedRealtime()
            if (!media3PositionAvailable) launchLoadWork launch@ {
                if (currentExo !== exo || frameToken != firstFrameRecovery.observation || frameAt < frameToken.sinceMs) return@launch
                if (isCurrentLoad(frameGeneration) && media3LoadGeneration == frameGeneration &&
                    isCurrentMedia3() && exo.playbackState == Player.STATE_READY && !media3PositionAvailable) {
                    media3PositionAvailable = true
                    currentTarget?.let { target ->
                        observeTimelinePosition(target, exo.currentPosition.takeIf { it >= 0L }, exo.duration,
                            android.os.SystemClock.elapsedRealtime())
                    }
                }
            }
        }
        exo.setVideoFrameMetadataListener(listener)
        onDispose { exo.clearVideoFrameMetadataListener(listener) }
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
    DisposableEffect(item.id) {
        onDispose {
            reportStopInAppScope()
            instanceJob.cancel()
            disposeMedia3(media3Owner.get(), "playback-disposed")
        }
    }


    LaunchedEffect(item.id) {
        chapters = catchingRequest { client?.getChapters(item.id) }.getOrNull().orEmpty()
        playbackMarkers = catchingRequest { client?.getPlaybackMarkers(item.id) }.getOrNull()
    }

    LaunchedEffect(item.id, sessionGeneration) {
        cancelSeekPreview("load-changed")
        initialLoadPending = false
        delay(400)
        if (!firstFrameRendered && error == null) initialLoadPending = true
    }
    LaunchedEffect(firstFrameRendered, error) {
        if (firstFrameRendered || error != null) initialLoadPending = false
    }

    val isBufferingForDisplay = ((isActuallyStalled && showStallOverlay) || initialLoadPending) &&
        error == null && playbackStatusNotice == null
    val controlsOverlayVisible = playbackControlsOverlayVisible(controlsVisible, seekHoldActive, optionMenu, isBufferingForDisplay)
    val canShowTrickplay = trickplayCanPresent(controlsOverlayVisible, previewActive, duration,
        previewDisabled || quickPanel != QuickPanel.NONE || error != null)
    LaunchedEffect(item.id, sessionGeneration, previewTargetMs, canShowTrickplay, client) {
        previewFrame = null
        val target = previewTargetMs ?: return@LaunchedEffect
        if (!canShowTrickplay || client == null) return@LaunchedEffect
        previewRequestInFlight = true
        try {
            val generation = sessionGeneration
            delay(160)
            val frame = catchingRequest { client.getTrickplayFrame(item.id, target) }.getOrNull()
            if (isCurrentLoad(generation)) previewFrame = frame
        } finally {
            previewRequestInFlight = false
        }
    }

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

    LaunchedEffect(isActuallyStalled, firstFrameRendered, seekHint, seekHoldActive, previewActive, seekInFlight) {
        showStallOverlay = false
        if (isActuallyStalled && seekHint == null && !seekHoldActive && !previewActive && !seekInFlight) {
            // Keep the last frame visible across brief seeks and short buffer transitions.
            if (firstFrameRendered) delay(4_000)
            showStallOverlay = true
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

    LaunchedEffect(item.id, mediaSources, initialSourceId, currentSourceId) {
        if (initialSourceId == null && currentSourceId == null) {
            val remembered = AppRuntime.prefs?.lastSourceFor(item.id)
            if (remembered != null && mediaSources.any { it.id == remembered }) {
                currentSourceId = remembered
                if (sessionGeneration > 0 && playbackSource?.id != remembered) {
                    requestPlaybackReload(sessionGeneration)
                }
            }
        }
    }

    val latestAudioRouteHandler by rememberUpdatedState<(AudioCapabilities) -> Unit> { changedCaps ->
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
                return@rememberUpdatedState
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
    DisposableEffect(context, item.id) {
        val monitor = AudioRouteMonitor(context) { changedCaps ->
            latestAudioRouteHandler(changedCaps)
        }
        monitor.register()
        onDispose { monitor.unregister() }
    }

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

    val diagnosticSessionId = remember(item.id) { ExitSessionDiagnostics.newSession() }

    fun buildDiagPayload(outcome: String): DiagPayload {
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

    LaunchedEffect(item.id) {
        StabilityMetrics.reset()
        MpvAudioDiagnostics.beginSession(context)
        degraded = false
        AppRuntime.screenLabel = "播放"
        AppRuntime.nowPlaying = item.seriesName?.let { "${it} · ${item.name}" } ?: item.name
        AppRuntime.currentVideoRange = "SDR"
        AppRuntime.playingItemId = item.id
        if (client == null) {
            reportError("未登录")
            return@LaunchedEffect
        }
    }
    LaunchedEffect(activeEngine) {
        AppRuntime.activePlayerEngine = activeEngine
        if (activeEngine != "media3") {
            playbackStatusNotice = null
        }
    }

    LaunchedEffect(exo, mpvBackend, subtitleOffsetMs) {
        subtitleRenderersFactory.subtitleOffsetMs = subtitleOffsetMs
        mpvBackend?.setSubtitleOffset(subtitleOffsetMs)
        AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
    }

    LaunchedEffect(activeEngine, mpvBackend, resizeMode) {
        if (activeEngine == "mpv") mpvBackend?.setAspectMode(resizeMode)
    }

    // One entry point for initial load, rebuild, engine switch and explicit reload.
    LaunchedEffect(item.id, reloadKey) {
        com.lumina.tv.ui.components.DetailPreviewPlayer.awaitRelease()
        loadSource(forceTranscode = reloadForceTranscode)
    }

    fun seekPlayerTo(targetMs: Long, chapter: Boolean = false) {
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

    DisposableEffect(exo, item.id) {
        if (exo == null) return@DisposableEffect onDispose { }
        val listener = object : Player.Listener {
            override fun onPlayerError(err: androidx.media3.common.PlaybackException) {
                if (currentExo !== exo || !isCurrentMedia3()) return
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
                            if (isCurrentMedia3()) exo.prepare()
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
                        if (isCurrentMedia3()) exo.prepare()
                    }
                } else if (networkRetryDelay != null) {
                    val retryIndex = networkRetryCount++
                    val generation = sessionGeneration
                    updateStalled(true)
                    error = null
                    playbackStatusNotice = "网络波动，${(networkRetryDelay + 999L) / 1_000L} 秒后重试（${retryIndex + 1}/2）"
                    recoverAutomatically("network", generation, networkRetryDelay) {
                        if (isCurrentMedia3()) {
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
                if (currentExo !== exo || !isCurrentMedia3()) return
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
                if (currentExo !== exo || !isCurrentMedia3()) return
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
                if (currentExo !== exo || !isCurrentMedia3()) return
                isPlaying = p
                if (p) updateStalled(false)
                if (p) AudioFocusGuard.record("playback-resumed")
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (currentExo !== exo || !isCurrentMedia3()) return
                desiredPlaying = media3DesiredPlayingAfterChange(desiredPlaying, playWhenReady, reason)
                if (!desiredPlaying) cancelCreditsCountdown("media3-pause:$reason")
                updateStalled(playWhenReady && exo.playbackState == Player.STATE_BUFFERING)
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS) {
                    AudioFocusGuard.record("loss paused=${!playWhenReady}")
                }
            }
            override fun onIsLoadingChanged(loading: Boolean) {
                if (currentExo !== exo || !isCurrentMedia3()) return
                updateLoading(loading)
            }

        }
        exo.addListener(listener)
        onDispose { exo.removeListener(listener) }
    }

    // Decoder lifetime observation must survive seek/load observation epoch changes.
    DisposableEffect(exo) {
        if (exo == null) return@DisposableEffect onDispose { }
        val lifetime = object : AnalyticsListener {
            override fun onVideoDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String,
                initializedTimestampMs: Long, initializationDurationMs: Long) {
                if (media3Owner.get() !== exo) return
                PlayerLifecycle.registry.decoderInitialized(exo, decoderName)
                Media3DecoderRetirements.decoderInitialized(exo, decoderName)
            }
            override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                if (media3Owner.get() !== exo) return
                PlayerLifecycle.registry.decoderReleased(exo, decoderName)
                Media3DecoderRetirements.decoderReleased(exo, decoderName)
            }
        }
        exo.addAnalyticsListener(lifetime)
        onDispose { exo.removeAnalyticsListener(lifetime) }
    }

    DisposableEffect(exo, frameObservation) {
        if (exo == null) return@DisposableEffect onDispose { }
        val analyticsFrame = frameObservation
        val analytics = object : AnalyticsListener {
            override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: androidx.media3.common.PlaybackException) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                loadDetails.recordMedia3Failure(error, eventTime.mediaPeriodId?.toString())
                capturePlaybackFailure("Player.ERROR")
            }

            override fun onAudioDecoderInitialized(
                eventTime: AnalyticsListener.EventTime, decoderName: String,
                initializedTimestampMs: Long, initializationDurationMs: Long,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                playbackDiagnostics.identity?.let { playbackDiagnostics.decoder(it, true, decoderName) }
            }

            override fun onAudioDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                playbackDiagnostics.identity?.let { playbackDiagnostics.decoder(it, true, null) }
            }

            override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                playbackDiagnostics.identity?.let { playbackDiagnostics.decoder(it, false, null) }
            }

            override fun onAudioTrackInitialized(
                eventTime: AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                val encoding = audioTrackConfig.encoding
                val offload = audioTrackConfig.offload
                val outputPath = media3AudioPath(encoding)
                val passthrough = outputPath == Media3AudioPath.ENCODED_PASSTHROUGH
                PageLog.add("audioSink path=${outputPath.name} encoding=$encoding offload=$offload")
                activeAudioPassthrough = passthrough
                passthroughVolumeAdjustments = 0
                audioOutputLedger.current()?.binding?.takeIf { it.engine == "media3" }?.let { binding ->
                    audioOutputLedger.record(AudioOutputSnapshot(
                        binding = binding,
                        sampledAtElapsedRealtimeMs = android.os.SystemClock.elapsedRealtime(),
                        confidence = AudioOutputConfidence.OBSERVED,
                        values = mapOf(
                            "driver" to "AudioTrack",
                            "encoding" to encoding.toString(),
                            "sampleRate" to audioTrackConfig.sampleRate.toString(),
                            "channelConfig" to audioTrackConfig.channelConfig.toString(),
                            "outputPath" to outputPath.name,
                            "offload" to offload.toString(),
                            "deviceWireFormat" to "unknown",
                        ),
                    ))
                }
                playbackDiagnostics.identity?.let { load ->
                    playbackDiagnostics.audioTrack(load, audioTrackConfig.encoding, audioTrackConfig.sampleRate,
                        audioTrackConfig.channelConfig, audioTrackConfig.offload)
                }
            }

            override fun onAudioTrackReleased(
                eventTime: AnalyticsListener.EventTime, audioTrackConfig: androidx.media3.exoplayer.audio.AudioSink.AudioTrackConfig,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                activeAudioPassthrough = false
                passthroughVolumeAdjustments = 0
                audioOutputLedger.invalidateSample()
                playbackDiagnostics.identity?.let { playbackDiagnostics.releaseAudioTrack(it) }
            }

            override fun onVideoDecoderInitialized(
                eventTime: AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                activeVideoDecoder = decoderName
                playbackDiagnostics.identity?.let { playbackDiagnostics.decoder(it, false, decoderName) }
                phaseTimes.put("decoderInitMs", android.os.SystemClock.elapsedRealtime() - playStartAt)
            }

            override fun onRenderedFirstFrame(
                eventTime: AnalyticsListener.EventTime,
                output: Any,
                renderTimeMs: Long,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                if (eventTime.realtimeMs < analyticsFrame.sinceMs || !firstFrameRecovery.frame(analyticsFrame, renderTimeMs)) return
                media3PositionAvailable = true
                val now = android.os.SystemClock.elapsedRealtime()
                currentTarget?.let { target ->
                    onTimelineFirstFrame(target, now)
                    observeTimelinePosition(target, exo.currentPosition.takeIf { it >= 0L }, exo.duration, now)
                }
                firstFrameRendered = true
                updateStalled(exo.playbackState == Player.STATE_BUFFERING && exo.playWhenReady)
                phaseTimes.put("firstFramePositionMs", exo.currentPosition)
                if (firstFrameAt == 0L) firstFrameAt = now
                val effectiveReadyAt = readyAt.takeIf { it > 0L } ?: firstFrameAt
                if (readyAt == 0L) readyAt = effectiveReadyAt
                val loadToReadyMs = (effectiveReadyAt - loadStartedAt).coerceAtLeast(0L)
                val loadToFirstFrameMs = (firstFrameAt - loadStartedAt).coerceAtLeast(0L)
                val readyToFirstFrameMs = (firstFrameAt - effectiveReadyAt).coerceAtLeast(0L)
                phaseTimes.put("loadToReadyMs", loadToReadyMs)
                    .put("loadToFirstFrameMs", loadToFirstFrameMs)
                    .put("readyToFirstFrameMs", readyToFirstFrameMs)
                    .put("firstFrameMs", loadToFirstFrameMs)
                playbackDiagnostics.identity?.let { playbackDiagnostics.firstFrame(it, firstFrameAt, "Media3.onRenderedFirstFrame") }
                if (strmRestartNoticePending) {
                    strmRestartNoticePending = false
                    strmRestartNoticeShown = true
                    showTimelineNotice("此片源未能续播，已从头播放")
                } else if (seekConfirmation == null && phaseTimes.optJSONObject("seekConfirmation")?.optString("state") != "ROLLED_BACK") {
                    playbackStatusNotice = null
                }
                matchDisplayFrameRate(output as? Surface, exo.videoFormat?.frameRate)
                val generation = sessionGeneration
                launchLoadWork launch@ {
                    delay(2_000)
                    if (isCurrentLoad(generation) && firstFrameRendered) {
                        phaseTimes.put("stableOutputMs", android.os.SystemClock.elapsedRealtime() - playStartAt)
                    }
                }
            }

            override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFramesCount: Int, elapsedMs: Long) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                droppedFrames += droppedFramesCount
            }

            override fun onVideoFrameProcessingOffset(eventTime: AnalyticsListener.EventTime, totalProcessingOffsetUs: Long, frameCount: Int) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                renderedFrames += frameCount
            }

            override fun onBandwidthEstimate(
                eventTime: AnalyticsListener.EventTime,
                totalLoadTimeMs: Int,
                totalBytesLoaded: Long,
                bitrateEstimate: Long,
            ) {
                if (currentExo !== exo || !isCurrentMedia3Event(eventTime)) return
                estimatedBitrate = bitrateEstimate.coerceAtLeast(0L)
                bytesLoaded = totalBytesLoaded.toLong()
            }
        }
        exo.addAnalyticsListener(analytics)
        media3ListenersReady.complete(Unit)
        onDispose { exo.removeAnalyticsListener(analytics) }
    }

    DisposableEffect(item.id) {
        onDispose {
            cancelSeekPreview("page-exit")
            detachPlaybackAnalytics(media3Player)
            reportStopInAppScope()
            prewarm.invalidate()
            prewarmJob?.cancel()
            cancelCreditsCountdown("player-disposed")
            watchdog.reset()
            val backend = mpvBackend
            releaseWithDiagnosticSnapshot(snapshot = {
                JSONObject()
                    .put("itemId", item.id).put("itemName", item.name).put("engine", activeEngine)
                    .put("positionMs", position).put("durationMs", duration)
                    .put("codec", playbackSource?.streams?.firstOrNull { it.type == "Video" }?.codec ?: JSONObject.NULL)
                    .put("videoRange", AppRuntime.currentVideoRange)
                    .put("decoderName", activeVideoDecoder ?: JSONObject.NULL)
                    .put("surfaceSize", currentSurfaceSize?.let { "${it.first}x${it.second}" } ?: JSONObject.NULL)
                    .put("phaseTimes", phaseTimes)
                    .put("startedAt", playStartAt).put("endedAt", android.os.SystemClock.elapsedRealtime())
                    .put("endReason", error ?: playbackStatusNotice ?: "player-exit")
                    // Freeze nested phaseTimes on main before release can change any shared state.
                    .toString()
            }, release = {
                backend?.release("player-disposed")
            }, submit = { frozenSession ->
                if (mpvBackend === backend) mpvBackend = null
                ExitSessionDiagnostics.enqueue(context, diagnosticSessionId, frozenSession)
            })
        }
    }

    DisposableEffect(item.id) {
        onDispose {
            sessionGeneration++
            audioRecoveryJob?.cancel()
            loadJob?.cancel()
        }
    }

    LaunchedEffect(seekHint) {
        if (seekHint != null) {
            delay(2000)
            seekHint = null
        }
    }

    LaunchedEffect(seekConfirmation, seekCommitHintTargetMs) {
        if (seekConfirmation != null) return@LaunchedEffect
        val preview = seekPreviewTargetMs
        if (preview != null) {
            seekHint = buildSeekPreviewHint(seekPreviewDir, seekPreviewTierSec, preview, seekPreviewChapter)
        }
        val committedTarget = seekCommitHintTargetMs ?: return@LaunchedEffect
        seekCommitHintTargetMs = null
        val confirmation = phaseTimes.optJSONObject("seekConfirmation")
        if (preview == null && confirmation?.optLong("targetMs", -1L) == committedTarget &&
            confirmation.optString("state") == SeekConfirmation.CONFIRMED.name) {
            seekHint = "已跳转 ${formatTime(committedTarget)}"
        }
    }

    LaunchedEffect(item.id, sessionGeneration, seekHoldActive) {
        if (seekHoldActive) {
            delay(30_000L)
            seekPreviewTimedOut = true
            cancelSeekPreview("hold-timeout")
        }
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

    LaunchedEffect(hiddenInputState.key, hiddenInputState.downAtMs) {
        if (hiddenInputState.key == HiddenPlaybackKey.OK) {
            delay(HIDDEN_OK_HOLD_MS)
            dispatchHiddenInput(HiddenPlaybackEvent.HoldTimeout)
        }
    }
    LaunchedEffect(optionMenu, quickPanel, error, sessionGeneration) {
        // A new load, menu or terminal error cancels the previous capture; KeyUp cannot fire short.
        if (optionMenu || quickPanel != QuickPanel.NONE || error != null || seekPreviewTargetMs != null) {
            cancelSeekPreview("input-context-change")
        }
        dispatchHiddenInput(HiddenPlaybackEvent.Cancel)
    }
    LaunchedEffect(controlsVisible) {
        if (!controlsVisible) cancelSeekPreview("controls-hidden")
    }
    val hostActiveEngine by rememberUpdatedState(activeEngine)
    val hostMpvBackend by rememberUpdatedState(mpvBackend)
    val hostResumedByBackground by rememberUpdatedState(resumedByBackground)
    val hostSessionGeneration by rememberUpdatedState(sessionGeneration)
    DisposableEffect(inputLifecycleOwner, exo, item.id) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                autoNextForeground = false
                prewarm.invalidate()
                prewarmJob?.cancel()
                prewarmJob = null
                if (creditsCountdown.active) cancelCreditsCountdown("host-${event.name}")
                cancelSeekPreview("host-${event.name}")
                dispatchHiddenInput(HiddenPlaybackEvent.Cancel)
            }
            if (event == Lifecycle.Event.ON_RESUME) {
                prewarm.resume()
                autoNextForeground = true
            }
            if (event == Lifecycle.Event.ON_STOP) {
                // Intent also covers negotiation, Surface waits and temporary audio-focus holds.
                val playbackRequested = loadCoordinator.desiredPlaying
                val transition = reducePlayerHostLifecycle(
                    hostResumedByBackground,
                    PlayerHostLifecycleEvent.ON_STOP,
                    playbackRequested,
                )
                resumedByBackground = transition.resumedByBackground
                if (transition.pausePlayback) {
                    desiredPlaying = false
                    cancelCreditsCountdown("host-stop")
                    if (hostActiveEngine == "mpv") hostMpvBackend?.pause() else exo?.pause()
                    isPlaying = false
                    PageLog.add("playbackLifecycle event=ON_STOP action=pause engine=$hostActiveEngine generation=$hostSessionGeneration")
                }
            } else if (event == Lifecycle.Event.ON_START) {
                val transition = reducePlayerHostLifecycle(
                    hostResumedByBackground,
                    PlayerHostLifecycleEvent.ON_START,
                    playbackRequested = false,
                )
                resumedByBackground = transition.resumedByBackground
                if (transition.restoreControls) {
                    controlsVisible = true
                    lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                    showTimelineNotice("已从后台返回，播放保持暂停")
                    PageLog.add("playbackLifecycle event=ON_START action=show-controls-paused generation=$hostSessionGeneration")
                }
            }
        }
        inputLifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            inputLifecycleOwner.lifecycle.removeObserver(observer)
            cancelSeekPreview("lifecycle-disposed")
            hiddenInputState = HiddenPlaybackInputState()
            speedState = speedState.boost(false)
        }
    }

    LaunchedEffect(autoNextForeground, desiredPlaying, sessionGeneration, playbackLoadPermit) {
        prewarm.invalidate()
        prewarmJob?.cancel()
        prewarmJob = null
        if (autoNextForeground && desiredPlaying) prewarm.resume()
    }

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

    LaunchedEffect(exo, item.id) {
        var sinceReport = 0
        var bufferingSince = 0L
        while (true) {
            delay(500)
            if (!instanceJob.isActive) return@LaunchedEffect
            val target = currentTarget
            val now = android.os.SystemClock.elapsedRealtime()
            playbackAnalytics?.observeBuffering(exo?.playbackState == Player.STATE_BUFFERING, now)
            failureObservation("sample")
            val bandwidthNotice = startupBandwidth.sample(sessionGeneration, now,
                playbackAnalytics?.bandwidthBps ?: 0L, requestedBitrateBps ?: 0L,
                eligible = isCurrentMedia3() && !firstFrameRendered && desiredPlaying && autoNextForeground &&
                    error == null && !reloadPending && (media3BufferedAheadMs() ?: 0L) < 30_000L)
            if (bandwidthNotice != startupBandwidthNotice) {
                if (playbackStatusNotice == startupBandwidthNotice) playbackStatusNotice = null
                startupBandwidthNotice = bandwidthNotice
                if (bandwidthNotice != null) {
                    playbackStatusNotice = bandwidthNotice
                    failurePhase = "带宽"
                    capturePlaybackFailure("low_bandwidth")
                }
            }
            tickFirstFrameRecovery(now)
            val watchdogEngine = activeEngine
            val watchdogBackend = mpvBackend
            val watchdogMpvLoad = if (watchdogEngine == "mpv") watchdogBackend?.diagnosticLoadIdentity() else null
            val nativeTimeline = sampleWatchdogTimeline(
                sessionGeneration = sessionGeneration,
                loadIdentity = {
                    if (reloadPending || activeEngine != watchdogEngine || !loadCoordinator.accepts(playbackLoadPermit)) null
                    else if (watchdogEngine == "media3") {
                        if (isCurrentMedia3()) WatchdogLoadIdentity(media3LoadGeneration) else null
                    } else if (mpvBackend === watchdogBackend) {
                        watchdogBackend?.diagnosticLoadIdentity()?.let { WatchdogLoadIdentity(it.generation, it.physicalId) }
                    } else null
                },
                position = { observedPlayerPositionMs() },
                duration = { if (watchdogEngine == "mpv") watchdogBackend?.durationMs() else exo?.duration },
            )
            val playerPosition = nativeTimeline?.positionMs
            val playerDuration = nativeTimeline?.durationMs
            target?.let { observeTimelinePosition(it, playerPosition, playerDuration, now) }
            target?.let { checkStrmResume(it, now) }
            val mpvBufferedPosition = mpvState.bufferedPositionMs.takeIf { watchdogMpvLoad != null }
            val previousMpvBuffer = mpvBufferProgress
            val mpvBufferGrowthAtMs = when {
                mpvBufferedPosition == null -> {
                    mpvBufferProgress = null
                    0L
                }
                previousMpvBuffer == null || mpvBufferedPosition < previousMpvBuffer.first -> {
                    mpvBufferProgress = mpvBufferedPosition to 0L
                    0L
                }
                mpvBufferedPosition > previousMpvBuffer.first -> {
                    mpvBufferProgress = mpvBufferedPosition to now
                    now
                }
                else -> previousMpvBuffer.second.also {
                    mpvBufferProgress = mpvBufferedPosition to it
                }
            }
            // cacheSpeed also drives isLoading, so it cannot independently prove buffered media is advancing.
            val mpvDownloadInProgress = watchdogMpvLoad != null && mpvBufferedPosition != null &&
                mpvBufferGrowthAtMs > 0L && now - mpvBufferGrowthAtMs <= 3_000L
            if (activeEngine == "mpv" && strmRestartNoticePending && mpvState.ready && !reloadPending && target?.startPositionMs == 0L) {
                strmRestartNoticePending = false
                strmRestartNoticeShown = true
                showTimelineNotice("此片源未能续播，已从头播放")
            }
            val contentTimelineKnown = !reloadPending && lastPlayerPositionMs != null &&
                target?.timelineOrigin == TimelineOrigin.CONTENT &&
                (if (activeEngine == "media3") isCurrentMedia3()
                else mpvBackend?.diagnosticLoadIdentity()?.generation == sessionGeneration)
            val ownsEngine = if (activeEngine == "media3") isCurrentMedia3() else watchdogMpvLoad != null && !reloadPending &&
                com.lumina.tv.player.mpvEndAllowsRecovery(mpvState.endKind)
            val reason = if (ownsEngine) watchdog.onTick(
                timeline = nativeTimeline,
                expectedLoad = WatchdogLoadIdentity(sessionGeneration, watchdogMpvLoad?.physicalId),
                bufferedMs = if (activeEngine == "media3") runCatching { exo?.bufferedPosition?.takeIf { it >= 0L } }.getOrNull() else mpvState.bufferedPositionMs,
                state = if (activeEngine == "media3") exo?.playbackState ?: Player.STATE_IDLE else if (isActuallyStalled) Player.STATE_BUFFERING else if (mpvState.ready) Player.STATE_READY else Player.STATE_IDLE,
                playWhenReady = if (activeEngine == "media3") exo?.playWhenReady == true else mpvState.playing,
                isSeeking = seekConfirmation != null || seekInFlight || seekHint != null || seekHoldActive || previewActive,
                bytesLoaded = bytesLoaded,
                isLoading = isLoading,
                downloadInProgress = mpvDownloadInProgress,
                nowMs = now,
            ) else null
            if (reason != null) {
                capturePlaybackFailure("watchdog", reason.name)
                playbackDiagnostics.identity?.takeIf { it.generation == sessionGeneration }?.let {
                    playbackDiagnostics.watchdog(it, android.os.SystemClock.elapsedRealtime(), reason.name,
                        JSONObject().put("positionMs", position).put("buffering", isActuallyStalled)
                            .put("loading", isLoading).put("firstFrameRendered", firstFrameRendered))
                }
                requestWatchdogRecovery(reason)
            }
            val creditsSkipSeconds = AppRuntime.prefs?.endCreditsSkipSeconds ?: 30
            val creditsWindow = creditsWindowStartMs(duration, currentCreditsStartMs, creditsSkipSeconds)
            if (playbackPaused() && creditsCountdown.active) cancelCreditsCountdown("pause-observed")
            if (contentTimelineKnown && creditsWindow != null && item.seriesId != null && !creditsCountdown.triggered &&
                !playbackPaused() && seekConfirmation == null && !seekInFlight && !seekHoldActive && !previewActive &&
                position >= creditsWindow
            ) {
                startAutoNext(reportStop = false)
            }
            val prewarmEligible = contentTimelineKnown && autoNextForeground && !playbackPaused() &&
                duration > 0 && item.seriesId != null && position >= duration - 30_000L &&
                loadCoordinator.accepts(playbackLoadPermit)
            if (!prewarmEligible) {
                prewarm.invalidate()
                prewarmJob?.cancel()
                prewarmJob = null
            }
            if (prewarmEligible && prewarmJob?.isActive != true) {
                val token = prewarm.begin(now, sessionGeneration, playbackLoadPermit, loadCoordinator::accepts)
                if (token != null) prewarmJob = launchLoadWork launch@ {
                    val prewarmGeneration = token.generation
                    val prewarmPermit = token.permit
                    runPrewarmLookup(prewarm, token, android.os.SystemClock::elapsedRealtime,
                        valid = { isCurrentLoad(prewarmGeneration) && loadCoordinator.accepts(prewarmPermit) &&
                            !reloadPending && autoNextForeground && !playbackPaused() },
                        lookup = { client?.getNextEpisode(item) ?: NextEpisodeResult.NonRetryableFailure(IllegalStateException("No client")) },
                        id = { it.id },
                        warm = { next ->
                            val skipReason = prewarmNextSkipReason(context, next)
                            if (skipReason != null) {
                                PageLog.add("prewarm skipped reason=$skipReason")
                                false
                            } else {
                                val startedAt = android.os.SystemClock.elapsedRealtime()
                                var ok = false
                                PageLog.add("prewarm start nextId=${next.id} engine=$activeEngine")
                                try {
                                    val c = client
                                    if (c != null) c.prewarmPlayback(next,
                                        strategy = AppRuntime.prefs?.sourceStrategy ?: com.lumina.tv.data.SourceStrategy(),
                                        isCurrent = { prewarm.owns(token) && isCurrentLoad(prewarmGeneration) &&
                                            loadCoordinator.accepts(prewarmPermit) && !reloadPending &&
                                            autoNextForeground && !playbackPaused() })
                                    ok = c != null
                                    ok
                                } finally {
                                    PageLog.add("prewarm done nextId=${next.id} ok=$ok ms=${android.os.SystemClock.elapsedRealtime() - startedAt}")
                                }
                            }
                        })
                }.also { job -> prewarm.bind(token, job) }
            }
            if (activeEngine == "media3" && exo?.playbackState == Player.STATE_BUFFERING) {
                val now = android.os.SystemClock.elapsedRealtime()
                if (bufferingSince == 0L) {
                    bufferingSince = now
                } else if (!bufferingTimedOut && !firstFrameRendered && now - bufferingSince >= 15_000L) {
                    bufferingTimedOut = true
                    val attribution = bufferingTimeoutAttribution(media3BufferedAheadMs(), startupBandwidthNotice)
                    playbackStatusNotice = attribution.first
                    failurePhase = attribution.second
                    capturePlaybackFailure("buffering_timeout")
                } else if (bufferingTimedOut && !firstFrameRendered && (media3BufferedAheadMs() ?: 0L) >= 30_000L) {
                    // A later arrival of data invalidates an earlier connection/bandwidth attribution.
                    val attribution = bufferingTimeoutAttribution(media3BufferedAheadMs())
                    playbackStatusNotice = attribution.first
                    failurePhase = attribution.second
                }
            } else {
                bufferingSince = 0L
            }
            sinceReport++
            val reportSession = progressSession
            if (error == null && !reloadPending && reportSession != null && !reportSession.isClosed &&
                sinceReport >= 10 && lastPlayerPositionMs != null) {
                sinceReport = 0
                val paused = if (activeEngine == "mpv") !mpvState.playing else exo?.isPlaying != true
                val sample = timelinePosition(lastPlayerPositionMs)
                client?.reportProgress(reportSession, sample.reportPositionMs, paused,
                    timelineUnverified = sample.timelineUnverified, playerPositionMs = sample.playerPositionMs)
                phaseTimes.put("lastProgress", client?.lastProgressDiagnostics ?: JSONObject.NULL)
                PageLog.add("progress: event=Progress contentPos=${sample.contentPositionMs} playerPos=${sample.playerPositionMs} unverified=${sample.timelineUnverified}")
            }
        }
    }

    LaunchedEffect(controlsVisible, lastInteractionAt, isPlaying, speedState.boostActive, optionMenu, quickPanel,
        hiddenInputState.active, seekHoldActive, previewActive, seekInFlight) {
        if (controlsVisible && isPlaying && !optionMenu && quickPanel == QuickPanel.NONE && !speedState.boostActive &&
            !hiddenInputState.active && !seekHoldActive && !previewActive && !seekInFlight) {
            val remaining = (lastInteractionAt + 5_000L - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            delay(remaining)
            if (android.os.SystemClock.elapsedRealtime() - lastInteractionAt >= 5_000L) {
                controlsVisible = false
                hideFocus.requestTvFocus()
            }
        }
    }

    // 焦点：控制栏隐藏时由捕获层拿焦点，显示时把焦点交给播放按钮
    LaunchedEffect(pauseIndicatorUntil) {
        if (pauseIndicatorUntil > 0L) {
            val remaining = pauseIndicatorUntil - android.os.SystemClock.elapsedRealtime()
            if (remaining > 0L) delay(remaining)
            if (pauseIndicatorUntil <= android.os.SystemClock.elapsedRealtime()) pauseIndicatorUntil = 0L
        }
    }
    val pauseIndicatorAlpha by animateFloatAsState(
        targetValue = if (pauseIndicatorUntil > android.os.SystemClock.elapsedRealtime() && !optionMenu && error == null) 1f else 0f,
        animationSpec = tween(120),
        label = "pauseIndicatorAlpha",
    )

    LaunchedEffect(volumeOsdUntil) {
        if (volumeOsdUntil <= 0L) return@LaunchedEffect
        delay((volumeOsdUntil - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        if (volumeOsdUntil <= android.os.SystemClock.elapsedRealtime()) volumeOsdVisible = false
    }
    LaunchedEffect(passthroughPromptVisible) {
        if (!passthroughPromptVisible) return@LaunchedEffect
        delay(8_000L)
        passthroughPromptVisible = false
    }

    LaunchedEffect(controlsVisible, optionMenu, quickPanel, hiddenInputState.active) {
        delay(80)
        if (!optionMenu && quickPanel == QuickPanel.NONE &&
            android.os.SystemClock.elapsedRealtime() >= restoreMenuFocusUntil
        ) {
            if (controlsVisible && !hiddenInputState.active) {
                if (!controlHasFocus) playFocus.requestTvFocus()
            } else {
                hideFocus.requestTvFocus()
            }
        }
    }

    LaunchedEffect(item.seriesId) {
        val sid = item.seriesId ?: return@LaunchedEffect
        seasonsLoading = true
        seasons = catchingRequest { client?.getSeasons(sid) }.getOrDefault(emptyList()).orEmpty()
        seasonsLoading = false
    }
    var seasonChangePendingFocus by remember { mutableStateOf(false) }
    LaunchedEffect(quickPanel, selectedSeasonId, item.seriesId, episodePages, episodeRetry) {
        if (quickPanel != QuickPanel.EPISODES) return@LaunchedEffect
        val sid = item.seriesId ?: return@LaunchedEffect
        val c = client ?: return@LaunchedEffect
        val seasonId = selectedSeasonId
        episodesLoadFailed = false
        val cached = episodePages.cached(seasonId) { LibraryCache.episodesOf(sid, seasonId) }
        if (cached != null) {
            quickEpisodes = cached
            episodesLoading = false
            return@LaunchedEffect
        }
        quickEpisodes = LibraryCache.episodesStaleOf(sid, seasonId).orEmpty()
        episodesLoading = quickEpisodes.isEmpty()
        val revision = LibraryCache.userDataRevision
        val result = episodePages.fetch(seasonId, { c.getEpisodes(sid, seasonId) }) {
            LibraryCache.putEpisodes(sid, seasonId, it, revision)
        }
        if (result.error == null) quickEpisodes = result.episodes
        episodesLoadFailed = result.error != null
        episodesLoading = false
    }
    LaunchedEffect(quickPanel, seasons.firstOrNull()?.id, quickEpisodes.firstOrNull()?.id, episodesLoadFailed) {
        if (quickPanel == QuickPanel.NONE || quickContentHasFocus || inputMode.inputMode != InputMode.Keyboard) return@LaunchedEffect
        val firstFocus = if (quickPanel == QuickPanel.SPEED) {
            speedFirstFocus
        } else {
            seasons.firstOrNull()?.let { seasonFocuses.getOrPut(it.id) { FocusRequester() } }
                ?: quickEpisodes.firstOrNull()?.let { episodeItemFocuses.getOrPut(it.id) { FocusRequester() } }
                ?: episodeRetryFocus.takeIf { episodesLoadFailed }
        }
        if (firstFocus == null) return@LaunchedEffect
        withFrameNanos { }
        if (!quickContentHasFocus) firstFocus.requestTvFocus()
    }
    LaunchedEffect(quickPanel, selectedSeasonId, quickEpisodes, episodesLoading, seasonChangePendingFocus) {
        if (quickPanel != QuickPanel.EPISODES) {
            seasonChangePendingFocus = false
            return@LaunchedEffect
        }
        if (!seasonChangePendingFocus || episodesLoading) return@LaunchedEffect
        if (inputMode.inputMode != InputMode.Keyboard) {
            seasonChangePendingFocus = false
            return@LaunchedEffect
        }
        val firstEpisode = quickEpisodes.firstOrNull() ?: run {
            seasonChangePendingFocus = false
            return@LaunchedEffect
        }
        val requester = episodeItemFocuses.getOrPut(firstEpisode.id) { FocusRequester() }
        withFrameNanos { }
        requester.requestTvFocus()
        seasonChangePendingFocus = false
    }

    LaunchedEffect(showExitPrompt, exitPromptAt) {
        if (showExitPrompt) {
            delay(2_000)
            if (android.os.SystemClock.elapsedRealtime() - exitPromptAt >= 2_000L) {
                showExitPrompt = false
                exitPromptAt = 0L
            }
        }
    }

    fun exitPlayback() {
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

    BackHandler {
        lastInteractionAt = android.os.SystemClock.elapsedRealtime()
        when {
            chapterPanel -> {
                chapterPanel = false
                scope.launch { delay(80); menuFocus.requestTvFocus() }
            }
            optionMenu -> closeOptionMenu()
            quickPanel != QuickPanel.NONE -> {
                val was = quickPanel
                closeQuickPanel(if (was == QuickPanel.SPEED) speedFocus else episodeFocus)
            }
            controlsVisible -> {
                controlsVisible = false
                showExitPrompt = true
                exitPromptAt = android.os.SystemClock.elapsedRealtime()
            }
            showExitPrompt && android.os.SystemClock.elapsedRealtime() - exitPromptAt < 2_000L -> exitPlayback()
            else -> {
                showExitPrompt = true
                exitPromptAt = android.os.SystemClock.elapsedRealtime()
                controlsVisible = false
            }
        }
    }

    TvFocusBoundary(entry = playFocus, navigation = menuFocus, modifier = Modifier.fillMaxSize()) {
    Box(
        Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { event ->
            val now = android.os.SystemClock.elapsedRealtime()
            if (now < inputSilenceUntil) return@onPreviewKeyEvent true
            if (passthroughPromptVisible) {
                if ((event.key == Key.DirectionCenter || event.key == Key.Enter) &&
                    event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
                ) {
                    switchToSoftAudio()
                } else if (event.key == Key.Back && event.type == KeyEventType.KeyDown) {
                    passthroughPromptVisible = false
                }
                return@onPreviewKeyEvent true
            }
            if (event.key == Key.VolumeUp || event.key == Key.VolumeDown || event.key == Key.VolumeMute) {
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                    lastInteractionAt = now
                    when (event.key) {
                        Key.VolumeUp -> setPlayerVolume(currentVolumePercent() + 5)
                        Key.VolumeDown -> setPlayerVolume(currentVolumePercent() - 5)
                        Key.VolumeMute -> setPlayerVolume(
                            if (currentVolumePercent() == 0) lastAudibleVolumePercent else 0,
                        )
                    }
                }
                return@onPreviewKeyEvent true
            }
            if (event.key == Key.MediaPlayPause) {
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0 &&
                    now - lastMediaPlayPauseAt >= 800L
                ) {
                    lastMediaPlayPauseAt = now
                    lastInteractionAt = now
                    if (creditsCountdown.nextItem != null) cancelCreditsCountdown("remote-key", allowRestart = false)
                    togglePlayback("media-play-pause")
                }
                return@onPreviewKeyEvent true
            }
            val capturedKey = when (event.key) {
                Key.DirectionCenter, Key.Enter -> HiddenPlaybackKey.OK
                Key.DirectionLeft -> HiddenPlaybackKey.LEFT
                Key.DirectionRight -> HiddenPlaybackKey.RIGHT
                else -> null
            }
            if (capturedKey != null && (!controlsVisible || hiddenInputState.active) &&
                !optionMenu && quickPanel == QuickPanel.NONE && error == null) {
                val input = if (event.nativeKeyEvent.isCanceled) HiddenPlaybackEvent.Cancel else when (event.type) {
                    KeyEventType.KeyDown -> HiddenPlaybackEvent.Down(capturedKey, event.nativeKeyEvent.repeatCount, event.nativeKeyEvent.keyCode)
                    KeyEventType.KeyUp -> HiddenPlaybackEvent.Up(capturedKey, event.nativeKeyEvent.keyCode)
                    else -> null
                }
                if (input != null) {
                    lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                    if (input is HiddenPlaybackEvent.Down && creditsCountdown.nextItem != null) cancelCreditsCountdown("remote-key", allowRestart = false)
                    if (dispatchHiddenInput(input) || !controlsVisible) return@onPreviewKeyEvent true
                }
            }
            if (event.type == KeyEventType.KeyDown && event.key != Key.Back) {
                lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                if (event.key == Key.DirectionUp || event.key == Key.DirectionDown ||
                    event.key == Key.DirectionLeft || event.key == Key.DirectionRight
                ) {
                    showExitPrompt = false
                    exitPromptAt = 0L
                }
                if ((event.key == Key.DirectionUp || event.key == Key.DirectionDown || event.key == Key.Menu) &&
                    event.nativeKeyEvent.repeatCount == 0
                ) {
                    controlsVisible = true
                    PageLog.add("ctlShow key=${event.key} rep=${event.nativeKeyEvent.repeatCount}")
                }
            }
            false
        },
    ) {
        if (activeEngine == "media3") AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    attachedPlayerView.set(this)
                    useController = false
                    player = exo
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    keepScreenOn = true
                }
            },
            update = { pv ->
                attachedPlayerView.set(pv)
                if (pv.player !== exo) pv.player = exo
                pv.resizeMode = resizeMode
                pv.subtitleView?.apply {
                    visibility = android.view.View.VISIBLE
                    setApplyEmbeddedStyles(false)
                    setApplyEmbeddedFontSizes(false)
                    setFractionalTextSize(0.0533f * subScale.coerceIn(0.5f, 3f))
                    setBackgroundColor(if (subtitleBg) android.graphics.Color.argb(128, 0, 0, 0) else android.graphics.Color.TRANSPARENT)
                    setStyle(androidx.media3.ui.CaptionStyleCompat(
                        subtitleColor,
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                        if (subtitleOutline) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE,
                        if (subtitleOutline) android.graphics.Color.BLACK else android.graphics.Color.TRANSPARENT,
                        null,
                    ))
                    applyTvSubtitleInsets(subtitlePosition)
                }
            },
            onRelease = { pv ->
                pv.player = null
                attachedPlayerView.compareAndSet(pv, null)
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (activeEngine != "media3") key(item.id) { AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    keepScreenOn = true
                    currentSurface = holder.surface.takeIf { it.isValid }
                    val callback = object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            currentSurface = holder.surface
                            mpvBackend?.attachSurface(holder.surface, holder.surfaceFrame.width(), holder.surfaceFrame.height())
                        }
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            currentSurface = holder.surface
                            currentSurfaceSize = width to height
                            mpvBackend?.attachSurface(holder.surface, width, height)
                        }
                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            if (currentSurface === holder.surface) {
                                currentSurface = null
                                currentSurfaceSize = null
                                mpvBackend?.detachSurface()
                            }
                        }
                    }
                    tag = callback
                    holder.addCallback(callback)
                }
            },
            update = { view -> if (view.holder.surface.isValid) {
                currentSurface = view.holder.surface
                currentSurfaceSize = view.width to view.height
                mpvBackend?.attachSurface(view.holder.surface, view.width, view.height)
            } },
            onRelease = { view ->
                (view.tag as? SurfaceHolder.Callback)?.let { view.holder.removeCallback(it) }
                if (currentSurface === view.holder.surface) {
                    currentSurface = null
                    currentSurfaceSize = null
                    mpvBackend?.detachSurface()
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) }

        // Above both native surfaces, below buttons/menus/countdown: only blank hidden taps hit it.
        if (hiddenTouchEnabled(controlsVisible, optionMenu, quickPanel != QuickPanel.NONE, error != null)) {
            Box(Modifier.fillMaxSize().pointerInput(item.id) {
                detectTapGestures(onTap = {
                    lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                    dispatchHiddenInput(HiddenPlaybackEvent.Tap)
                })
            })
        }
        if (isBufferingForDisplay) {
            BoxWithConstraints(Modifier.fillMaxSize().background(MediaPlaceholderColor), contentAlignment = Alignment.Center) {
                val imageSize = rememberMediaImageSize(maxWidth, maxHeight, requestHeight = ImageSizes.BACKDROP_HEIGHT)
                val seriesBackdrop = item.seriesId?.let { sid ->
                    LibraryCache.detailStale(sid)?.item?.let { client?.backdropUrl(it, maxWidth = imageSize.width, quality = 80) }
                }
                val bufferingImages = remember(item, client, tmdbBackdrop, seriesBackdrop, imageSize) {
                    client?.wideImageCandidates(item, maxWidth = imageSize.width, quality = 80, tmdbUrl = tmdbBackdrop)
                        .orEmpty().toMutableList().apply {
                            // Keep the cached series fallback ahead of TMDB and the final poster.
                            seriesBackdrop?.let { image ->
                                val fallbackIndex = indexOfFirst { it.source == "tmdb" || it.source == "poster" }
                                    .takeIf { it >= 0 } ?: size
                                add(fallbackIndex, WideImageCandidate(image, "parent"))
                            }
                        }.distinctBy { it.url }
                }
                val bufferingImageIndex = bufferingImages.indexOfFirst { it.url !in failedBufferingImages }
                val bufferingImage = bufferingImages.getOrNull(bufferingImageIndex)
                var bufferingImageLoaded by remember(item.id, bufferingImage?.url) { mutableStateOf(false) }
                var bufferingRatio by remember(item.id, bufferingImage?.url) { mutableStateOf<Pair<Int, Int>?>(null) }
                val ratio = bufferingRatio
                val isPoster = bufferingImage?.source == "poster"
                val isWideScreen = ratio?.let { (width, height) ->
                    height > 0 && kotlin.math.abs(width.toFloat() / height - 16f / 9f) / (16f / 9f) <= 0.08f
                } == true
                fun rejectBufferingImage() {
                    val image = bufferingImage?.url ?: return
                    if (image in failedBufferingImages) return
                    PageLog.add("bufferingImg candidates=${bufferingImages.size} picked=$bufferingImageIndex source=${bufferingImage.source} ok=false")
                    failedBufferingImages = failedBufferingImages + image
                }
                LaunchedEffect(bufferingImageIndex, bufferingImage, bufferingRatio) {
                    if (bufferingImage == null) {
                        PageLog.add("bufferingImg candidates=${bufferingImages.size} picked=-1 ratio=0x0 scale=crop")
                    } else if (bufferingImageLoaded) {
                        val (width, height) = bufferingRatio ?: (0 to 0)
                        PageLog.add("bufferingImg candidates=${bufferingImages.size} picked=$bufferingImageIndex source=${bufferingImage.source} ratio=${width}x$height scale=${if (isWideScreen && !isPoster) "fit" else "crop"}")
                    }
                }
                if (bufferingImage != null) {
                    AsyncImage(
                        model = rememberSizedMediaImage(bufferingImage.url, maxWidth, maxHeight, requestHeight = ImageSizes.BACKDROP_HEIGHT),
                        placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                        contentDescription = null,
                        contentScale = if (isWideScreen && !isPoster) ContentScale.Fit else ContentScale.Crop,
                        alignment = Alignment.Center,
                        onSuccess = {
                            val width = it.result.drawable.intrinsicWidth
                            val height = it.result.drawable.intrinsicHeight
                            if (width <= 0 || height <= 0 || (!isPoster && width <= height)) {
                                rejectBufferingImage()
                            } else {
                                bufferingImageLoaded = true
                                bufferingRatio = width to height
                            }
                        },
                        onError = { rejectBufferingImage() },
                        modifier = Modifier.fillMaxSize().then(if (ratio == null) Modifier.alpha(0f) else Modifier),
                    )
                }
                if (bufferingImage == null) {
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF263142), Color(0xFF10141D)))))
                    Text(item.seriesName ?: item.name, color = TextMain, fontSize = TypeScale.sp24, maxLines = 2,
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 40.dp))
                    Text("暂无横版剧照", color = TextSub, fontSize = TypeScale.sp13,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 40.dp))
                }
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("正在缓冲…", color = TextSub, fontSize = TypeScale.sp12)
                }
            }
        }

        if (pauseIndicatorAlpha > 0f) {
            Icon(
                imageVector = if (desiredPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (desiredPlaying) "暂停" else "播放",
                tint = Color(0xE6FFFFFF),
                modifier = Modifier.align(Alignment.Center).size(64.dp).alpha(pauseIndicatorAlpha),
            )
        }

        playbackStatusNotice?.let { notice ->
            Text(
                notice,
                color = Color(0xFFFFD28A),
                fontSize = TypeScale.sp12,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp)
                    .background(Color(0xAA10141D), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        mpvState.audioSilentCodec?.let { codec ->
            Text(
                "当前音轨无音频输出（$codec），按菜单可切换其他音轨",
                color = Color(0xFFFFD28A),
                fontSize = TypeScale.sp12,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 132.dp)
                    .background(Color(0xAA10141D), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        error?.let {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(it, color = Color(0xFFFF8A9A), fontSize = TypeScale.sp14, modifier = Modifier.padding(horizontal = 40.dp))
                if (bufferingTimedOut || error != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FocusSurface(Modifier.width(132.dp).height(40.dp), corner = 20.dp, onClick = {
                        error = null
                        playbackStatusNotice = null
                        beginManualAttempt()
                        requestPlaybackReload(sessionGeneration)
                    }) { focused ->
                        Box(Modifier.fillMaxSize().background(if (focused) Accent.copy(alpha = .9f) else Color(0x22FFFFFF), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                            Text("重试", color = if (focused) Color(0xFF06101F) else TextMain, fontSize = TypeScale.sp12)
                        }
                    }
                    if (mediaSources.size > 1) {
                        FocusSurface(Modifier.width(132.dp).height(40.dp), corner = 20.dp, onClick = {
                            val current = mediaSources.firstOrNull { it.id == currentSourceId } ?: playbackSource
                            val candidates = mediaSources.mapIndexed { index, source -> source.toSourceOption(index) }
                                .filter { it.id != currentSourceId }
                            val currentOption = current?.toSourceOption(mediaSources.indexOfFirst { it.id == current.id }.coerceAtLeast(0))
                            val nextId = currentOption?.let { chooseSimilar(candidates, it).id }
                            val next = mediaSources.firstOrNull { it.id == nextId }
                            if (next != null) {
                                currentSourceId = next.id
                                enginePinned = null
                                audioRecoveryTrack = null
                                audioRecoverySourceId = null
                                AppRuntime.prefs?.rememberSource(item.id, next.id)
                                playbackSource = next
                                forceDirectNext = false
                                directFallbackTried = false
                                transcodeFallbackTried = false
                                triedSources = emptySet()
                                reloadForceTranscode = false
                                error = null
                                requestPlaybackReload(sessionGeneration)
                            }
                        }) { focused ->
                            Box(Modifier.fillMaxSize().background(if (focused) Accent.copy(alpha = .9f) else Color(0x22FFFFFF), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                                Text("换源", color = if (focused) Color(0xFF06101F) else TextMain, fontSize = TypeScale.sp12)
                            }
                        }
                    }
                    if (bufferingTimedOut) {
                    Spacer(Modifier.height(12.dp))
                    FocusSurface(Modifier.width(190.dp).height(40.dp), corner = 20.dp, onClick = {
                        bufferingTimedOut = false
                        reloadForceTranscode = true
                        requestPlaybackReload(sessionGeneration)
                    }) { focused ->
                        Box(Modifier.fillMaxSize().background(if (focused) Accent.copy(alpha = .9f) else Color(0x22FFFFFF), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                            Text("立即切换转码", color = if (focused) Color(0xFF06101F) else TextMain, fontSize = TypeScale.sp12)
                        }
                    }
                    }
                    FocusSurface(Modifier.width(164.dp).height(40.dp), corner = 20.dp, onClick = { showDiagExport = true }) { focused ->
                        Box(Modifier.fillMaxSize().background(if (focused) Color(0x2EFFFFFF) else Color(0x22FFFFFF), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                            Text("导出诊断包", color = if (focused) Accent else TextMain, fontSize = TypeScale.sp12)
                        }
                    }
                    }
                }
            }
        }

        if (chapterPanel && chapters.isNotEmpty()) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                GlassPanel(Modifier.width(520.dp).heightIn(max = 560.dp), corner = 20.dp, fillColor = Color(0xD910141D)) {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("章节与片段", color = TextMain, fontSize = TypeScale.sp16, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.weight(1f))
                            CtrlButton(Icons.Rounded.Pause, "关闭章节列表") { chapterPanel = false }
                        }
                        LazyColumn(Modifier.heightIn(max = 470.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(chapters) { chapter ->
                                FocusSurface(Modifier.fillMaxWidth().height(42.dp), corner = 8.dp, scaleTo = 1f, onClick = {
                                    seekPlayerTo(chapter.startMs, chapter = true)
                                    chapterPanel = false
                                    controlsVisible = true
                                }) { focused ->
                                    Row(Modifier.fillMaxSize().background(if (focused) Color(0x33FFFFFF) else Color(0x12FFFFFF), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(formatTime(chapter.startMs), color = Accent, fontSize = TypeScale.sp12)
                                        Spacer(Modifier.width(12.dp))
                                        Text(chapter.name, color = TextMain, fontSize = TypeScale.sp12, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Spacer(Modifier.weight(1f))
                                        if (chapter.name.contains(Regex("intro|opening|片头", RegexOption.IGNORE_CASE))) Text("片头", color = TextSub, fontSize = TypeScale.sp10)
                                        if (chapter.name.contains(Regex("credit|ending|片尾|字幕", RegexOption.IGNORE_CASE))) Text("片尾", color = TextSub, fontSize = TypeScale.sp10)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (seekHint != null && !optionMenu) {
            Text(
                seekHint.orEmpty(),
                color = Color.White,
                fontSize = TypeScale.sp16,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 132.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }

        AnimatedVisibility(
            visible = speedState.boostActive,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Text(
                if (speedState.boostActive) "3x 快进中 »»" else seekHint.orEmpty(),
                color = TextMain, fontSize = TypeScale.sp13, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(top = 24.dp)
                    .background(Color(0x99000000), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        // 下一集倒计时卡片
        creditsCountdown.nextItem?.let { ne ->
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .playerOverlayPadding(end = 36.dp, bottom = 96.dp)
                    .background(Color(0xE6070A12), RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Column {
                    Text(
                        "${creditsCountdown.remainingSeconds} 秒后播放下一集",
                        color = TextMain, fontSize = TypeScale.sp13, fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "第${ne.indexNumber ?: 0}集 · ${ne.name}",
                        color = TextSub, fontSize = TypeScale.sp11, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FocusSurface(
                            modifier = Modifier.height(34.dp).width(96.dp),
                            corner = 17.dp, scaleTo = 1.04f,
                            onClick = {
                                switchEpisode(ne)
                            },
                        ) { focused ->
                            Box(
                                Modifier.fillMaxSize().background(
                                    Accent.copy(alpha = if (focused) 1f else 0.9f), RoundedCornerShape(17.dp)
                                ),
                                contentAlignment = Alignment.Center,
                            ) { Text("立即播放", color = Color(0xFF06101F), fontSize = TypeScale.sp12, fontWeight = FontWeight.Bold) }
                        }
                        FocusSurface(
                            modifier = Modifier.height(34.dp).width(80.dp),
                            corner = 17.dp, scaleTo = 1.04f,
                            onClick = { cancelCreditsCountdown("cancel-button", allowRestart = false) },
                        ) { focused ->
                            Box(
                                Modifier.fillMaxSize().background(
                                    if (focused) Color(0x33FFFFFF) else Color(0x1AFFFFFF), RoundedCornerShape(17.dp)
                                ),
                                contentAlignment = Alignment.Center,
                            ) { Text("取消", color = TextMain, fontSize = TypeScale.sp12) }
                        }
                    }
                }
            }
        }

        // Stable focus receiver. Root preview owns OK/Left/Right until KeyUp; visibility never unmounts it.
        run {
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(hideFocus)
                    .focusProperties {
                        canFocus = hiddenTouchEnabled(controlsVisible, optionMenu, quickPanel != QuickPanel.NONE, error != null) || hiddenInputState.active
                    }
                    .onFocusChanged { if (!it.isFocused) dispatchHiddenInput(HiddenPlaybackEvent.Cancel) }
                    .focusable()
                    .onKeyEvent { ev ->
                        if (controlsVisible || optionMenu || quickPanel != QuickPanel.NONE || error != null) return@onKeyEvent false
                        if (ev.type == KeyEventType.KeyDown && creditsCountdown.nextItem != null) {
                            cancelCreditsCountdown("remote-key", allowRestart = false)
                        }
                        when (ev.key) {
                            Key.DirectionUp, Key.DirectionDown -> {
                                if (ev.type == KeyEventType.KeyDown) controlsVisible = true
                                true
                            }
                            Key.MediaPlayPause -> {
                                if (ev.type == KeyEventType.KeyDown) togglePlayback()
                                true
                            }
                            Key.MediaRewind -> {
                                if (ev.type == KeyEventType.KeyDown) seekBy(-30_000)
                                true
                            }
                            Key.MediaFastForward -> {
                                if (ev.type == KeyEventType.KeyDown) seekBy(30_000)
                                true
                            }
                            else -> {
                                val nativeCode = ev.nativeKeyEvent.keyCode
                                when {
                                    ev.type == KeyEventType.KeyDown && nativeCode in android.view.KeyEvent.KEYCODE_1..android.view.KeyEvent.KEYCODE_9 && duration > 0 -> {
                                        val percent = nativeCode - android.view.KeyEvent.KEYCODE_0
                                        seekPlayerTo(duration * percent / 10)
                                        seekHint = "跳到 ${percent * 10}%"
                                        true
                                    }
                                    ev.type == KeyEventType.KeyDown && nativeCode == android.view.KeyEvent.KEYCODE_PAGE_UP -> {
                                        subtitleOffsetMs = (subtitleOffsetMs - 250L).coerceIn(-10_000L, 10_000L)
                                        AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
                                        seekHint = "字幕偏移 ${subtitleOffsetMs}ms"
                                        true
                                    }
                                    ev.type == KeyEventType.KeyDown && nativeCode == android.view.KeyEvent.KEYCODE_PAGE_DOWN -> {
                                        subtitleOffsetMs = (subtitleOffsetMs + 250L).coerceIn(-10_000L, 10_000L)
                                        AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
                                        seekHint = "字幕偏移 ${subtitleOffsetMs}ms"
                                        true
                                    }
                                    else -> false
                                }
                            }
                        }
                    }
            )
        }

        // 跳过片头
        if (introSeconds > 0 && position > 0 && position < introSeconds * 1000L && error == null && !controlsVisible) {
            FocusSurface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .playerOverlayPadding(end = 36.dp, bottom = 120.dp)
                    .height(40.dp).width(130.dp),
                corner = 20.dp,
                onClick = { seekPlayerTo(maxOf(position, introSeconds * 1000L)) },
            ) { focused ->
                Box(
                    Modifier.fillMaxSize().background(
                        if (focused) Color(0xCC070A12) else Color(0x99070A12), RoundedCornerShape(20.dp)
                    ),
                    contentAlignment = Alignment.Center,
                ) { Text("跳过片头 »", color = TextMain, fontSize = TypeScale.sp13) }
            }
        }

        AnimatedVisibility(
            visible = controlsOverlayVisible,
            enter = fadeIn(animationSpec = tween(200)),
            exit = if (isBufferingForDisplay) ExitTransition.None else fadeOut(animationSpec = tween(200)),
        ) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0x00070A12), Color(0xE6070A12))))
                        .playerControlsPadding(horizontal = 36.dp, vertical = 18.dp),
                ) {
                    val frame = previewFrame
                    val target = previewTargetMs
                    if (canShowTrickplay && frame != null && target != null) {
                        BoxWithConstraints(Modifier.fillMaxWidth().height(100.dp)) {
                            val previewWidth = 160.dp
                            val x = (maxWidth * (target.toFloat() / duration).coerceIn(0f, 1f) - previewWidth / 2)
                                .coerceIn(0.dp, (maxWidth - previewWidth).coerceAtLeast(0.dp))
                            Box(
                                Modifier.offset(x = x).width(previewWidth).height(90.dp)
                                    .background(Color(0xE6070A12), RoundedCornerShape(6.dp)),
                            ) {
                                AsyncImage(
                                    model = frame,
                                    placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    onError = {
                                        previewDisabled = true
                                        previewFrame = null
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Text(
                                    formatTime(target),
                                    color = TextMain,
                                    fontSize = TypeScale.sp11,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                        .background(Color(0xAA070A12)).padding(vertical = 3.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                    if (item.seriesId != null && item.indexNumber != null) {
                        Text(
                            "第 ${item.indexNumber} 集",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = TypeScale.sp18,
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    val bufferedPlayerMsForBar = if (activeEngine == "media3") {
                        exo?.bufferedPosition?.takeIf { it >= 0L } ?: -1L
                    } else {
                        mpvState.bufferedPositionMs?.takeIf { it > 0L } ?: -1L
                    }
                    val bufferedMsForBar = bufferedPlayerMsForBar.takeIf { it >= 0L }?.let {
                        currentTarget?.playerToContentPositionMs(it)
                    } ?: -1L
                    SeekBar(
                        position = position,
                        duration = duration,
                        focusRequester = seekBarFocus,
                        upFocus = playFocus,
                        stepMs = seekStepMs,
                        onFocusedChange = {
                            if (!it) endSeekHold(seekPreviewDir)
                            controlHasFocus = it
                        },
                        onSeekHold = { dir, repeat -> beginSeekHold(dir, repeat) },
                        onSeekRelease = { dir -> endSeekHold(dir) },
                        bufferedMs = bufferedMsForBar,
                        chapters = chapters,
                        previewTargetMs = seekPreviewTargetMs,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (duration > 0L) {
                        Row {
                            Text(formatTime(position), color = TextSub, fontSize = TypeScale.sp14)
                            Spacer(Modifier.weight(1f))
                            Text(
                                "-" + formatTime((duration - position).coerceAtLeast(0L)),
                                color = TextSub,
                                fontSize = TypeScale.sp14,
                            )
                        }
                    } else {
                        Text("直播", color = TextSub, fontSize = TypeScale.sp14)
                    }
                }

                val centerFocusProps: Modifier = if (duration > 0L) {
                    Modifier.focusProperties {
                        right = speedFocus
                        down = seekBarFocus
                    }
                } else {
                    Modifier.focusProperties {
                        right = speedFocus
                        down = speedFocus
                    }
                }
                Box(
                    Modifier.align(Alignment.Center)
                        .onFocusChanged { controlHasFocus = it.isFocused }
                        .then(centerFocusProps),
                ) {
                    CtrlButton(
                        if (desiredPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (desiredPlaying) "暂停" else "播放",
                        primary = true,
                        focusRequester = playFocus,
                    ) { dismissSpeedPanel(); togglePlayback() }
                }

                val logoWidth = 320.dp
                val logoHeight = 52.dp
                Box(Modifier.align(Alignment.TopStart).playerOverlayPadding(start = 32.dp, top = 24.dp).widthIn(max = logoWidth)) {
                    if (!titleLogo.isNullOrBlank() && !titleLogoFailed) {
                        AsyncImage(
                            model = rememberSizedMediaImage(titleLogo, logoWidth, logoHeight),
                            placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                            contentDescription = displayTitle,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.CenterStart,
                            onError = { titleLogoFailed = true },
                            modifier = Modifier.widthIn(max = logoWidth).heightIn(max = logoHeight),
                        )
                    } else {
                        Text(
                            displayTitle,
                            color = Color.White,
                            fontSize = TypeScale.sp22,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Column(
                    Modifier.align(Alignment.TopEnd).playerOverlayPadding(top = 24.dp, end = 32.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        if (speedState.userSpeed == 1f) clockText else "$clockText  ${"%.1f".format(Locale.US, speedState.userSpeed)}x",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = TypeScale.sp18,
                    )
                    val networkBytesPerSecond = if (activeEngine == "mpv") {
                        mpvState.cacheSpeedBytesPerSecond
                    } else {
                        estimatedBitrate / 8L
                    }
                    if (networkBytesPerSecond > 0L) {
                        val networkSpeed = if (networkBytesPerSecond >= 1_000_000L) {
                            "%.1f MB/s".format(Locale.US, networkBytesPerSecond / 1_000_000.0)
                        } else {
                            "${(networkBytesPerSecond / 1_000L).coerceAtLeast(1L)} KB/s"
                        }
                        Text(networkSpeed, color = Color.White.copy(alpha = 0.68f), fontSize = TypeScale.sp15)
                    }
                }

                Row(
                    Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = 36.dp, bottom = 112.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val hasEpisodeButton = item.seriesId != null && onPlayNext != null
                    OsdIconButton(Icons.Rounded.FastForward, "倍速播放", speedFocus, playFocus, if (hasEpisodeButton) episodeFocus else menuFocus, playFocus, { controlHasFocus = it }) {
                        if (quickPanel == QuickPanel.SPEED) closeQuickPanel(speedFocus)
                        else {
                            quickContentHasFocus = false
                            quickPanel = QuickPanel.SPEED
                        }
                        optionMenu = false
                    }
                    if (hasEpisodeButton) {
                        OsdIconButton(Icons.AutoMirrored.Rounded.PlaylistPlay, "选集", episodeFocus, speedFocus, menuFocus, playFocus, { controlHasFocus = it }) {
                            if (quickPanel == QuickPanel.EPISODES) closeQuickPanel(episodeFocus)
                            else {
                                quickContentHasFocus = false
                                quickPanel = QuickPanel.EPISODES
                            }
                            optionMenu = false
                        }
                    }
                    OsdIconButton(Icons.Rounded.MoreVert, "更多播放选项", menuFocus, if (hasEpisodeButton) episodeFocus else speedFocus, playFocus, playFocus, { controlHasFocus = it }) {
                        quickPanel = QuickPanel.NONE
                        optionMenu = true
                    }
                }
            }
        }

        if (quickPanel != QuickPanel.NONE && controlsVisible && !optionMenu) {
            val triggerFocus = if (quickPanel == QuickPanel.SPEED) speedFocus else episodeFocus
            val speedItemFocuses = remember { SPEEDS.indices.map { if (it == 0) speedFirstFocus else FocusRequester() } }
            val panelWidth = if (quickPanel == QuickPanel.SPEED) 260.dp else 420.dp
            Column(
                Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = 36.dp, bottom = 164.dp)
                    .width(panelWidth).heightIn(max = 300.dp)
                    .background(Color(0xF20B1018), RoundedCornerShape(16.dp))
                    .border(1.dp, Color(0x553B4655), RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                Text(
                    if (quickPanel == QuickPanel.SPEED) "倍速播放" else "选集",
                    color = TextSub,
                    fontSize = TypeScale.sp12,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                if (quickPanel == QuickPanel.SPEED) {
                    LazyColumn(
                        Modifier.heightIn(max = 250.dp)
                            .onFocusChanged {
                                if (it.hasFocus) quickContentHasFocus = true
                                else if (quickContentHasFocus) dismissSpeedPanel()
                            }
                            .focusGroup(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(SPEEDS.size) { index ->
                            val s = SPEEDS[index]
                            val active = kotlin.math.abs(speedState.userSpeed - s) < 0.01f
                            FocusSurface(
                                modifier = Modifier.fillMaxWidth().height(36.dp)
                                    .focusRequester(speedItemFocuses[index])
                                    .focusProperties {
                                        up = if (index == 0) triggerFocus else FocusRequester.Default
                                        down = if (index == SPEEDS.lastIndex) triggerFocus else FocusRequester.Default
                                        left = playFocus
                                        right = if (item.seriesId != null) episodeFocus else menuFocus
                                    },
                                corner = 8.dp,
                                scaleTo = 1.08f,
                                onClick = {
                                    selectUserSpeed(s)
                                    closeQuickPanel(speedFocus)
                                },
                            ) { focused ->
                                Box(
                                    Modifier.fillMaxSize().background(
                                        if (active) Accent else if (focused) Color(0x55FFFFFF) else Color(0x18FFFFFF),
                                        RoundedCornerShape(8.dp),
                                    ).then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        if (s == 1f) "1.0x" else "${s}x",
                                        color = if (active) Color(0xFF06101F) else TextMain,
                                        fontSize = TypeScale.sp13,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    if (seasons.isNotEmpty()) {
                        LazyRow(
                            Modifier.fillMaxWidth().height(48.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            rowItemsIndexed(seasons, key = { _, season -> season.id }) { index, season ->
                                val seasonFocus = seasonFocuses.getOrPut(season.id) { FocusRequester() }
                                val active = season.id == selectedSeasonId
                                var seasonFocused by remember(season.id) { mutableStateOf(false) }
                                Box(
                                    Modifier.height(40.dp)
                                        .widthIn(min = 64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            when {
                                                active -> Accent
                                                seasonFocused -> Color(0x33FFFFFF)
                                                else -> Color(0x14FFFFFF)
                                            }
                                        )
                                        .border(
                                            if (seasonFocused) 2.dp else 1.dp,
                                            if (seasonFocused) Color.White else Color(0x22FFFFFF),
                                            RoundedCornerShape(8.dp),
                                        )
                                        .focusRequester(seasonFocus)
                                        .focusProperties {
                                            left = FocusRequester.Default
                                            right = FocusRequester.Default
                                            up = triggerFocus
                                            down = if (!episodesLoading && quickEpisodes.isNotEmpty() && season.id == selectedSeasonId) {
                                                episodeItemFocuses.getOrPut(quickEpisodes.first().id) { FocusRequester() }
                                            } else FocusRequester.Default
                                        }
                                        .onFocusChanged {
                                            seasonFocused = it.isFocused
                                            if (it.isFocused) quickContentHasFocus = true
                                        }
                                        .clickable {
                                            if (selectedSeasonId != season.id) {
                                                seasonChangePendingFocus = true
                                                val sid = item.seriesId
                                                val cached = if (sid == null) null else episodePages.cached(season.id) {
                                                    LibraryCache.episodesOf(sid, season.id)
                                                }
                                                quickEpisodes = cached ?: sid?.let { LibraryCache.episodesStaleOf(it, season.id) }.orEmpty()
                                                episodesLoading = cached == null && quickEpisodes.isEmpty()
                                                episodesLoadFailed = false
                                                selectedSeasonId = season.id
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        season.name,
                                        color = if (active) Color(0xFF06101F) else TextMain,
                                        fontSize = TypeScale.sp12,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (episodesLoadFailed) {
                        FocusSurface(
                            modifier = Modifier.height(32.dp).fillMaxWidth(),
                            focusRequester = episodeRetryFocus,
                            onClick = {
                                seasonChangePendingFocus = true
                                episodeRetry++
                            },
                        ) {
                            Text("剧集读取失败 · 点此重试", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = TextMain, fontSize = TypeScale.sp12)
                        }
                    }
                    Box(Modifier.weight(1f, fill = false)) {
                        if (quickEpisodes.isEmpty() && (seasonsLoading || episodesLoading)) {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.Center).size(20.dp),
                                color = Accent,
                                strokeWidth = 2.dp,
                            )
                        } else if (quickEpisodes.isEmpty() && !episodesLoadFailed) {
                            Text(
                                "本季暂无集数",
                                color = TextSub,
                                fontSize = TypeScale.sp12,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        } else if (quickEpisodes.isNotEmpty()) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(5),
                                modifier = Modifier.heightIn(max = if (seasons.isEmpty()) 250.dp else 205.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                gridItemsIndexed(quickEpisodes, key = { _, ep -> ep.id }) { index, ep ->
                                    val episodeFocus = episodeItemFocuses.getOrPut(ep.id) { FocusRequester() }
                                    val active = ep.id == item.id
                                    val episodeEnabled = active || onPlayNext != null
                                    FocusSurface(
                                        modifier = Modifier.size(width = 64.dp, height = 40.dp)
                                            .alpha(if (episodeEnabled) 1f else 0.4f)
                                            .focusRequester(episodeFocus)
                                            .focusProperties {
                                                canFocus = episodeEnabled
                                                left = FocusRequester.Default
                                                right = FocusRequester.Default
                                                up = if (index < 5) {
                                                    seasonFocuses[selectedSeasonId] ?: FocusRequester.Default
                                                } else FocusRequester.Default
                                                down = if (index / 5 == quickEpisodes.lastIndex / 5) triggerFocus else FocusRequester.Default
                                            },
                                        corner = 6.dp,
                                        scaleTo = 1.08f,
                                        onFocusChanged = { if (it) quickContentHasFocus = true },
                                        onClick = {
                                            if (active) {
                                                closeQuickPanel(triggerFocus)
                                            } else if (episodeEnabled) {
                                                quickPanel = QuickPanel.NONE
                                                switchEpisode(ep)
                                            }
                                        },
                                    ) { focused ->
                                        Box(
                                            Modifier.fillMaxSize().background(
                                                if (active) Accent else if (focused) Color(0x55FFFFFF) else Color(0x18FFFFFF),
                                                RoundedCornerShape(6.dp),
                                            ).then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                ep.indexNumber?.toString() ?: "-",
                                                color = if (active) Color(0xFF06101F) else TextMain,
                                                fontSize = TypeScale.sp12,
                                                maxLines = 1,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showExitPrompt) {
            Text(
                "再按一次返回退出播放",
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)
                    .background(Color(0xCC0B1018), RoundedCornerShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                color = TextMain,
                fontSize = TypeScale.sp12,
                maxLines = 1,
            )
        }

        AnimatedVisibility(
            visible = optionMenu,
            enter = fadeIn() + scaleIn(initialScale = 0.96f),
            exit = fadeOut() + scaleOut(targetScale = 0.98f),
        ) {
            val menuMpv = mpvBackend.takeIf { activeEngine == "mpv" }
            val mpvTracks = remember(menuMpv, mpvMenuTrackRevision, subtitlePreference) { menuMpv?.menuTracks() }
            OptionMenu(
                exo = exo,
                item = item,
                resizeMode = resizeMode,
                currentSourceId = currentSourceId,
                subScale = subScale,
                audioDecodeMode = audioDecodeMode,
                audioSupport = audioSupport,
                seekStepSeconds = seekStepSeconds,
                subtitleOffsetMs = subtitleOffsetMs,
                activeEngine = activeEngine,
                audioCaps = audioCaps,
                subtitleStreams = playbackSource?.subtitleStreams
                    ?: mediaSources.firstOrNull { it.id == currentSourceId }?.subtitleStreams
                    ?: mediaSources.firstOrNull()?.subtitleStreams.orEmpty(),
                subtitlePreference = subtitlePreference,
                currentMpvSubtitleIndex = mpvTracks?.subtitleIndex,
                currentMpvSubtitleDisabled = mpvTracks?.subtitleDisabled == true,
                audioStreams = playbackSource?.audioStreams
                    ?: mediaSources.firstOrNull { it.id == currentSourceId }?.audioStreams
                    ?: mediaSources.firstOrNull()?.audioStreams.orEmpty(),
                selectedAudioStreamIndex = if (activeEngine == "mpv") mpvTracks?.audioIndex else selectedAudioStreamIndex,
                audioMapping = audioMapping,
                subtitleMapping = subtitleMapping,
                mpvUncertainAudio = mpvTracks?.uncertainAudio.orEmpty(),
                currentMpvAudioId = mpvTracks?.playerAudioId,
                onPlayerAudioSelected = { key, mpvId ->
                    // A real player track is selectable even without an Emby identity; never persist it.
                    pendingManualAudio = null
                    AppRuntime.prefs?.rememberAudioTrack(item.id, -1, playbackSource)
                    audioSelectionApplied = true
                    if (activeEngine == "mpv" && mpvId != null) {
                        mpvBackend?.selectPlayerAudioTrack(mpvId)
                        mpvMenuTrackRevision++
                    }
                    if (activeEngine == "media3" && key != null && exo != null) {
                        val supported = exo?.currentTracks?.groups.orEmpty().any { it.mediaTrackGroup == key.group &&
                            key.index in 0 until it.length && it.isTrackSupported(key.index) }
                        if (supported) exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).addOverride(TrackSelectionOverride(key.group, key.index)).build()
                        else playbackStatusNotice = "本机不支持这条音轨"
                    }
                },
                onAudioStreamSelected = { streamIndex, override, unsupported ->
                    val source = playbackSource
                    if (source != null && source.audioStreams.any { it.index == streamIndex }) {
                        audioSelectionApplied = true
                        audioRecoveryJob?.cancel()
                        audioRecoveryJob = null
                        audioRecoveryTrack = null
                        audioRecoverySourceId = null
                        val requiresNegotiation = currentTarget?.direct == false
                        val mapped = if (activeEngine == "mpv")
                            mpvBackend?.hasAudioMapping(streamIndex) == true else audioMapping.playerFor(streamIndex) != null
                        if (mapped || requiresNegotiation) currentPath = currentPath?.copy(audioTrack = streamIndex.toString())
                        pendingManualAudio = manualSelection(source, TrackMemoryType.Audio, streamIndex)
                        if (pendingManualAudio?.identity is TrackMemoryIdentity.Unavailable) {
                            AppRuntime.prefs?.rememberAudioTrack(item.id, streamIndex, source)
                        }
                        manualAudioStreamSelection = true
                        if (mapped && playbackStatusNotice == AUDIO_TRACK_UNRESOLVED_NOTICE) playbackStatusNotice = null
                        if (requiresNegotiation) {
                            loadSource(forceTranscode = currentTarget?.playMethod == "Transcode", audioStreamIndex = streamIndex)
                        } else if (!mapped) {
                            pendingManualAudio = null
                            showTimelineNotice(AUDIO_TRACK_UNRESOLVED_NOTICE)
                            PageLog.add("trackSelection action=unresolved embyIndex=$streamIndex")
                        } else if (activeEngine == "mpv") {
                            mpvBackend?.setAudioTrack(streamIndex)
                            mpvMenuTrackRevision++
                            rememberConfirmedAudio(mpvBackend?.currentAudioEmbyIndex())
                        } else if (unsupported) {
                            audioDecodeNotice = "本机不支持所选音轨，正在尝试兼容播放路径"
                            PageLog.add("audioCapability action=manual-unsupported index=$streamIndex")
                            requestAudioRecovery("manual-unsupported")
                        } else if (exo != null && override != null && exo?.currentTracks?.groups.orEmpty().any { group ->
                                group.mediaTrackGroup == override.mediaTrackGroup && override.trackIndices.all { group.isTrackSupported(it) }
                            }) {
                            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_AUDIO).addOverride(override).build()
                        }
                    }
                },
                onServerSubtitleSelected = { index ->
                    playbackSource?.let { source ->
                        pendingManualSubtitle = manualSelection(source, TrackMemoryType.Subtitle, index)
                        if (pendingManualSubtitle?.identity is TrackMemoryIdentity.Unavailable) {
                            AppRuntime.prefs?.rememberSubtitleTrack(item.id, "track:emby:$index", source)
                        }
                        subtitlePreference = "track:emby:$index"
                        subtitleSelectionApplied = true
                        val mapped = subtitleMapping.playerFor(index)
                        if (currentTarget?.direct == false) {
                            loadSource(forceTranscode = currentTarget?.playMethod == "Transcode")
                        } else if (activeEngine == "mpv") {
                            mpvBackend?.setSubtitleTrack(index)
                            rememberConfirmedSubtitle(mpvBackend?.currentSubtitleEmbyIndex())
                        } else if (exo != null && mapped != null && exo?.currentTracks?.groups.orEmpty().any {
                                it.mediaTrackGroup == mapped.group && it.isTrackSupported(mapped.index)
                            }) {
                            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .addOverride(TrackSelectionOverride(mapped.group, mapped.index)).build()
                        } else {
                            playbackStatusNotice = "字幕对应关系不确定，可在菜单选择播放器字幕"
                        }
                    }
                },
                onSubtitleSelected = { key ->
                    subtitleSelectionApplied = true
                    val stored = when {
                        key == null -> "off"
                        key == "auto" -> "auto"
                        else -> "track:$key"
                    }
                    val localKey = key?.takeUnless { it == "auto" }?.let {
                        val groupId = it.substringBeforeLast(':', "")
                        val trackIndex = it.substringAfterLast(':').toIntOrNull()
                        exo?.currentTracks?.groups.orEmpty().firstOrNull { group -> group.type == C.TRACK_TYPE_TEXT && group.mediaTrackGroup.id == groupId }
                            ?.let { group -> trackIndex?.let { index -> subtitleMapping.embyFor(Media3TrackKey(group.mediaTrackGroup, index)) } }
                    }
                    val serverPreference = when {
                        key == null || key == "auto" -> stored
                        key.startsWith("emby:") -> stored
                        localKey != null -> "track:emby:$localKey"
                        else -> null
                    }
                    pendingManualSubtitle = null
                    val source = playbackSource
                    val serverIndex = serverPreference?.removePrefix("track:emby:")?.toIntOrNull()
                    if (source != null && serverIndex != null && source.subtitleStreams.count { it.index == serverIndex } == 1) {
                        pendingManualSubtitle = manualSelection(source, TrackMemoryType.Subtitle, serverIndex)
                        if (pendingManualSubtitle?.identity is TrackMemoryIdentity.Unavailable) {
                            AppRuntime.prefs?.rememberSubtitleTrack(item.id, serverPreference, source)
                        }
                    } else {
                        // OFF/AUTO are durable modes. Unmapped local choices retire an earlier TRACK.
                        AppRuntime.prefs?.rememberSubtitleTrack(item.id, serverPreference?.takeIf { it == "off" || it == "auto" }, source)
                    }
                    subtitlePreference = stored
                    if (currentTarget?.direct == false && serverPreference != null) {
                        loadSource(forceTranscode = currentTarget?.playMethod == "Transcode")
                    } else if (key == "auto") {
                        loadSource(forceTranscode = false)
                    } else if (activeEngine == "mpv") {
                        if (key == null) mpvBackend?.disableSubtitle()
                        else if (key == "auto") mpvBackend?.enableSubtitleAuto()
                        else key.removePrefix("emby:").toIntOrNull()?.let { mpvBackend?.setSubtitleTrack(it) }
                        rememberConfirmedSubtitle(mpvBackend?.currentSubtitleEmbyIndex())
                    } else if (exo != null) {
                        when {
                            key == null -> exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
                            key == "auto" -> exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
                            else -> {
                                val id = key.substringBeforeLast(':', "")
                                val index = key.substringAfterLast(':').toIntOrNull()
                                val group = exo?.currentTracks?.groups.orEmpty().firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.mediaTrackGroup.id == id }
                                if (group != null && index != null && index in 0 until group.length) {
                                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                        .addOverride(TrackSelectionOverride(group.mediaTrackGroup, index)).build()
                                }
                            }
                        }
                    }
                },
                onSubtitleOffset = {
                    subtitleOffsetMs = it.coerceIn(-10_000L, 10_000L)
                    mpvBackend?.setSubtitleOffset(subtitleOffsetMs)
                    AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
                },
                onSubScale = {
                    subScale = it
                    AppRuntime.prefs?.subtitleScale = it
                    val subtitleSp = when { it >= 2.3f -> 38.4f; it >= 1.9f -> 32f; it >= 1.5f -> 25.6f; it >= 1.2f -> 20.8f; else -> 16f }
                    mpvBackend?.setSubtitleFontSize((subtitleSp * context.resources.displayMetrics.density).toInt())
                },
                onAudioDecodeMode = { mode ->
                    audioDecodeMode = mode
                    AppRuntime.prefs?.audioDecodeMode = mode
                    audioDecodeNotice = when (mode) {
                        "soft" -> "已请求避免编码直通，实际解码路径以运行快照为准"
                        "passthrough" -> "已请求优先编码直通，实际输出以运行快照为准"
                        else -> "已切换到自动音频解码"
                    }
                    if (mode == "passthrough") enginePinned = "media3"
                    engineSwitchTrace.add("audio-decode-mode=$mode")
                    reloadForceTranscode = false
                    requestPlaybackReload(sessionGeneration)
                },
                onSeekStepChanged = {
                    seekStepSeconds = it
                    AppRuntime.prefs?.seekStepSeconds = it
                },
                onSwitchEngine = {
                    val next = if (activeEngine == "mpv") "media3" else "mpv"
                    if (next == "media3" || mpvAvailable) {
                        beginManualAttempt()
                        closeOptionMenu()
                        enginePinned = next
                        reloadForceTranscode = false
                        reportError("正在切换播放内核…")
                        requestPlaybackReload(sessionGeneration)
                    }
                },
                onlyMedia3Available = !mpvAvailable,
                onResizeMode = { resizeMode = it },
                onSwitchSource = { sid ->
                    closeOptionMenu()
                    pendingManualAudio = null
                    pendingManualSubtitle = null
                    AppRuntime.prefs?.rememberSource(item.id, sid)
                    directFallbackTried = false
                    transcodeFallbackTried = false
                    forceDirectNext = false
                    degraded = false
                    currentSourceId = sid
                    enginePinned = null
                    audioRecoveryTrack = null
                    audioRecoverySourceId = null
                    reloadForceTranscode = AppRuntime.prefs?.forceTranscode ?: false
                    requestPlaybackReload(sessionGeneration)
                },
                onRememberIntro = {
                    AppRuntime.prefs?.setIntroSeconds(item.id, (position / 1000L).toInt())
                    closeOptionMenu()
                },
                onClose = { closeOptionMenu() },
            )
        }
        AnimatedVisibility(
            visible = volumeOsdVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = 32.dp, bottom = 156.dp),
        ) {
            Column(
                Modifier.background(Color(0xE6070A12), RoundedCornerShape(6.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        if (playerVolumePercent == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "音量",
                        tint = TextMain,
                        modifier = Modifier.size(20.dp),
                    )
                    Text("$playerVolumePercent%", color = TextMain, fontSize = TypeScale.sp14, fontWeight = FontWeight.SemiBold)
                }
                Box(Modifier.width(150.dp).height(4.dp).background(Color(0x44FFFFFF), RoundedCornerShape(2.dp))) {
                    Box(
                        Modifier.fillMaxWidth(playerVolumePercent / 100f).fillMaxHeight()
                            .background(Accent, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
        if (passthroughPromptVisible) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                GlassPanel(Modifier.width(520.dp), corner = 8.dp, fillColor = Color(0xF018202B)) {
                    Text(
                        "当前观测到编码直通路径，音量可能由电视/功放控制；按 OK 尝试其他输出策略",
                        Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                        color = TextMain,
                        fontSize = TypeScale.sp16,
                    )
                }
            }
        }
        audioDecodeNotice?.let { notice ->
            Text(notice, Modifier.align(Alignment.BottomEnd).playerOverlayPadding(bottom = 24.dp).background(Color(0xAA10141D), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp), color = TextMain, fontSize = TypeScale.sp11)
            LaunchedEffect(notice) { delay(3_000); audioDecodeNotice = null }
        }
    }
    if (showMpvConfirm) {
        Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
            GlassPanel(Modifier.width(480.dp), corner = 18.dp, fillColor = Color(0xF018202B)) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Media3 无法播放该片，是否尝试 mpv 内核？", color = TextMain, fontSize = TypeScale.sp17)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FocusSurface(Modifier.width(130.dp).height(42.dp), corner = 10.dp, onClick = {
                            engineSwitchTrace.add("user-confirmed-mpv")
                            showMpvConfirm = false
                            beginManualAttempt()
                            enginePinned = "mpv"
                            reloadForceTranscode = false
                            requestPlaybackReload(sessionGeneration)
                        }) { focused ->
                            Box(Modifier.fillMaxSize().background(if (focused) Accent else Color(0x22FFFFFF), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                Text("尝试", color = if (focused) Color(0xFF06101F) else TextMain)
                            }
                        }
                        FocusSurface(Modifier.width(130.dp).height(42.dp), corner = 10.dp, onClick = {
                            engineSwitchTrace.add("user-declined-mpv")
                            showMpvConfirm = false
                            reportError("Media3 播放失败。可导出诊断包或手动切换播放内核。")
                        }) { focused ->
                            Box(Modifier.fillMaxSize().background(if (focused) Color(0x33FFFFFF) else Color(0x12FFFFFF), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                Text("取消", color = TextMain)
                            }
                        }
                    }
                }
            }
        }
    }
    DiagExportDialog(visible = showDiagExport, onDismiss = { showDiagExport = false }) { outcome ->
        val payload = withContext(Dispatchers.Main.immediate) { buildDiagPayload(outcome) }
        exportDiagnosticBundle(context, payload, "playback")
    }
    }
}

private enum class QuickPanel { NONE, SPEED, EPISODES }

@Composable
private fun OsdIconButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    requester: FocusRequester,
    left: FocusRequester,
    right: FocusRequester,
    play: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    FocusSurface(
        modifier = Modifier.size(36.dp).focusRequester(requester).focusProperties {
            this.left = left
            this.right = right
            up = play
            down = play
        },
        corner = 6.dp,
        scaleTo = 1.15f,
        onFocusChanged = onFocusChanged,
        onClick = onClick,
    ) { focused ->
        Box(
            Modifier.fillMaxSize()
                .background(if (focused) Color(0xFFE8ECF2) else Color(0x22FFFFFF), RoundedCornerShape(6.dp))
                .then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                contentDescription = description,
                tint = if (focused) Color(0xFF0B1018) else TextMain,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

/** Unknown/generic types keep container recovery available, including application media manifests. */
internal fun isDefinitelyNonMediaResponse(contentType: String): Boolean {
    val type = contentType.substringBefore(';').trim().lowercase(java.util.Locale.ROOT)
    return type.startsWith("image/") || type in setOf(
        "text/html", "text/plain", "text/css", "text/javascript", "text/csv",
        "application/json", "application/problem+json", "application/xhtml+xml",
    )
}

internal fun media3AudioOffloadPreferences(mode: String): androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences =
    androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.DEFAULT.buildUpon()
        .setAudioOffloadMode(if (mode == "passthrough")
            androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        else androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
        .build()

internal fun media3AudioOnlyReady(hasVideo: Boolean, hasSelectedAudio: Boolean): Boolean =
    !hasVideo && hasSelectedAudio

internal fun playbackContinuationPaused(desiredPlaying: Boolean, enginePlaying: Boolean, naturallyEnded: Boolean): Boolean =
    !desiredPlaying || (!enginePlaying && !naturallyEnded)

/** User actions set the intent at their call site; engine pauses during reload/end must not replace it. */
internal fun media3DesiredPlayingAfterChange(desiredPlaying: Boolean, playWhenReady: Boolean, reason: Int): Boolean =
    when (reason) {
        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
        Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE,
        Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG -> playWhenReady
        else -> desiredPlaying
    }

/** M3O-1: time-based buffering with one allocator byte ceiling shared by forward and retained data.
 * Back-buffer seconds are converted to milliseconds at the LoadControl boundary. */
internal data class M3oBufferPlan(
    val tier: String,
    val minMs: Int,
    val maxMs: Int,
    val forPlaybackMs: Int,
    val afterRebufferMs: Int,
    val targetBytes: Int,
    val backSec: Int,
)

internal class StartupBandwidthMonitor {
    private var generation: Int? = null
    private var lowSinceMs: Long? = null

    fun sample(load: Int, nowMs: Long, bandwidthBps: Long, requiredBps: Long, eligible: Boolean): String? {
        if (generation != load) { generation = load; lowSinceMs = null }
        if (!eligible || bandwidthBps <= 0 || requiredBps <= 0 || bandwidthBps >= requiredBps * 1.2) {
            lowSinceMs = null
            return null
        }
        val since = lowSinceMs ?: nowMs.also { lowSinceMs = it }
        if (nowMs - since < 6_000L) return null
        return "当前网络 %.1f Mbps，片源需要 %.0f Mbps".format(java.util.Locale.US,
            bandwidthBps / 1_000_000.0, requiredBps / 1_000_000.0)
    }
}

internal fun bufferingTimeoutAttribution(bufferedAheadMs: Long?, bandwidthNotice: String? = null): Pair<String, String> =
    if (bufferedAheadMs != null && bufferedAheadMs >= 30_000L)
        "正在准备画面，请稍候" to "渲染"
    else if (bandwidthNotice != null) bandwidthNotice to "带宽"
    else "缓冲超时：服务端未返回数据" to "连接"

internal fun m3oBufferPlan(totalMemMb: Int, highBitrate: Boolean, fastStart: Boolean): M3oBufferPlan {
    val tier = when {
        totalMemMb in 1..2048 -> "low"
        totalMemMb in 2049..4096 -> "mid"
        totalMemMb > 4096 -> "high"
        else -> "mid"
    }
    val minMs: Int
    val maxMs: Int
    val bytes: Int
    val backSec: Int
    when (tier) {
        "low" -> {
            minMs = 15_000; maxMs = 30_000; bytes = 64 * 1024 * 1024; backSec = 10
        }
        "high" -> if (highBitrate) {
            minMs = 50_000; maxMs = 90_000; bytes = 256 * 1024 * 1024; backSec = 30
        } else {
            minMs = 30_000; maxMs = 60_000; bytes = 192 * 1024 * 1024; backSec = 30
        }
        else -> if (highBitrate) {
            minMs = 30_000; maxMs = 60_000; bytes = 160 * 1024 * 1024; backSec = 20
        } else {
            minMs = 30_000; maxMs = 50_000; bytes = 128 * 1024 * 1024; backSec = 20
        }
    }
    val forPlaybackMs = if (fastStart) {
        if (tier == "high" && highBitrate) 1_500 else 1_000
    } else 2_500
    val afterRebufferMs = if (fastStart) {
        if (highBitrate) 3_000 else 2_500
    } else 5_000
    return M3oBufferPlan(tier, minMs, maxMs, forPlaybackMs, afterRebufferMs, bytes, backSec)
}
