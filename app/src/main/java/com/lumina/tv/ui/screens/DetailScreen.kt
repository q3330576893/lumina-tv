package com.lumina.tv.ui.screens

import com.lumina.tv.diag.collectThrowableCauses
import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaStroke
import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.glass.liquidGlass
import com.lumina.tv.ui.theme.glass.LocalGlassBackdrop

import com.lumina.tv.data.ImageSizes

import com.lumina.tv.ui.components.tvFocusTarget
import com.lumina.tv.ui.components.TvFocusBoundary

import com.lumina.tv.ui.components.requestTvFocus

import com.lumina.tv.ui.theme.TvSafeArea

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloatAsState
import com.lumina.tv.ui.theme.enterSpring
import com.lumina.tv.ui.theme.exitTween
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusProperties
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.tv.ui.components.rememberSizedMediaImage
import com.lumina.tv.ui.components.mediaImagePlaceholder
import coil.compose.AsyncImage
import com.lumina.tv.AppRuntime
import com.lumina.tv.R
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.MdblistClient
import com.lumina.tv.data.MediaPerson
import com.lumina.tv.data.MediaSource
import com.lumina.tv.data.MediaStream
import com.lumina.tv.data.SourceStrategy
import com.lumina.tv.data.chooseSource
import com.lumina.tv.data.mediaResolutionLabel
import com.lumina.tv.data.toSourceOption
import com.lumina.tv.data.PlayableItemRequestGate
import com.lumina.tv.data.bucketOf
import com.lumina.tv.data.sameRegionBonus
import com.lumina.tv.player.AudioCapabilities
import com.lumina.tv.player.AudioRouteMonitor
import com.lumina.tv.player.detect
import com.lumina.tv.player.sourceHint
import com.lumina.tv.data.TmdbClient
import com.lumina.tv.diag.PageLog
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.FocusScale
import com.lumina.tv.ui.components.LoadingView
import com.lumina.tv.ui.components.PosterCard
import com.lumina.tv.ui.components.DetailHeroParallax
import com.lumina.tv.ui.components.DetailVideoBackground
import com.lumina.tv.ui.components.rememberDetailHeroDrift
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.Accent2
import com.lumina.tv.ui.theme.Glass
import com.lumina.tv.ui.theme.GlassLine
import com.lumina.tv.ui.theme.GlassStrong
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.ThemeRuntime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import com.lumina.tv.data.catchingRequest
import com.lumina.tv.data.withRequestBudget
import com.lumina.tv.data.awaitRequestRetry
import com.lumina.tv.data.RequestTimeoutException
import com.lumina.tv.ui.components.TvFocusDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import com.lumina.tv.ui.components.GlassPanel
import com.lumina.tv.ui.components.FrostPanel
import dev.chrisbanes.haze.HazeState
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import java.net.URLEncoder
import androidx.compose.runtime.collectAsState
import com.lumina.tv.data.identityScope
import com.lumina.tv.data.DetailRecommendationCache
import com.lumina.tv.data.RelatedCacheKey
import com.lumina.tv.data.previewCacheKey
import com.lumina.tv.data.previewSourceVersion
import com.lumina.tv.data.resolveTmdbMetadataItem
import com.lumina.tv.data.tmdbMediaPath

private val failedDetailBackgroundKeys = java.util.Collections.synchronizedMap(mutableMapOf<String, Long>())
@OptIn(ExperimentalFoundationApi::class)
private object DetailNoBringIntoViewSpec : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        if (offset >= 0f && offset + size <= containerSize) return 0f
        return when {
            size > containerSize || offset < 0f -> offset
            else -> offset + size - containerSize
        }
    }
}
private const val DETAIL_PREVIEW_FAILURE_TTL_MS = 10 * 60 * 1000L
private const val DETAIL_HLS_FAILURE_LIMIT = 128

internal class DetailHlsFailureCache(private val nowMs: () -> Long = { android.os.SystemClock.elapsedRealtime() }) {
    private val failures = LinkedHashMap<String, Long>()

    @Synchronized
    operator fun contains(key: String): Boolean {
        prune(nowMs())
        return key in failures
    }

    @Synchronized
    fun add(key: String) {
        if (key.isBlank()) return
        val now = nowMs()
        prune(now)
        failures.remove(key)
        failures[key] = now
        while (failures.size > DETAIL_HLS_FAILURE_LIMIT) {
            val oldest = failures.entries.iterator()
            oldest.next()
            oldest.remove()
        }
    }

    private fun prune(now: Long) {
        val entries = failures.entries.iterator()
        while (entries.hasNext()) {
            if (now - entries.next().value >= DETAIL_PREVIEW_FAILURE_TTL_MS) entries.remove()
        }
    }
}

internal fun detailPersonKey(person: MediaPerson): String = listOf(
    if (person.id.isNullOrBlank()) "name" else "id",
    person.id?.takeIf(String::isNotBlank) ?: person.name,
    person.type.orEmpty(),
    person.role.orEmpty(),
).joinToString("|") { "${it.length}:$it" }

internal fun detailCastEntries(people: List<MediaPerson>): List<MediaPerson> = people
    .filter { it.name.isNotBlank() }
    .distinctBy(::detailPersonKey)
    .take(16)

internal suspend fun loadDetailRecommendations(
    client: com.lumina.tv.data.EmbyClient,
    itemId: String,
    current: MediaItem,
): List<MediaItem> {
    val genres = current.genres.map { it.trim() }.filter(String::isNotBlank).distinctBy { it.lowercase() }
    val genreKey = genres.map { it.lowercase() }.sorted().joinToString("|")
    val calendar = java.util.Calendar.getInstance()
    val dayIndex = "%04d-%03d".format(
        calendar.get(java.util.Calendar.YEAR),
        calendar.get(java.util.Calendar.DAY_OF_YEAR),
    )
    val type = current.type.takeIf { it == "Movie" || it == "Series" } ?: return emptyList()
    val currentRegion = bucketOf(current)
    val currentBucket = currentRegion.first
    val account = identityScope(client.baseUrl, client.userId) ?: return emptyList()
    val revision = DetailRecommendationCache.revision(account)
    val cacheKey = RelatedCacheKey(account, itemId, type, currentBucket.toString(), genreKey)
    DetailRecommendationCache.get(cacheKey, dayIndex)?.let { cached ->
        PageLog.add("detailRelated id=$itemId top12=${cached.take(12).joinToString(",") { "${it.id}:${it.name}" }} cache=hit")
        return cached
    }
    var completedSimilar: List<MediaItem> = emptyList()
    var requestFailed = false
    val result = try {
        withTimeoutOrNull(5_000L) {
        withRequestBudget(5_000L) {
            val similar = async {
                catchingRequest { client.getSimilarItems(itemId, 20) }
                    .also { completedSimilar = it.getOrDefault(emptyList()) }
            }
            val genreCandidates = mutableListOf<MediaItem>()
            val mainGenre = genres.firstOrNull()
            if (mainGenre != null) {
                for (page in 0..2) {
                    val pageResult = catchingRequest {
                        client.getItems(
                            types = type, sortBy = "Random", limit = 60, startIndex = page * 60,
                            genre = mainGenre, requestTimeoutSeconds = 5,
                        )
                    }
                    if (pageResult.isFailure) {
                        requestFailed = true
                        break
                    }
                    val pageItems = pageResult.getOrThrow()
                    genreCandidates += pageItems
                    if (pageItems.size < 60) break
                }
            }
            val queryItems = genreCandidates.distinctBy { it.id }
            val queriedIds = queryItems.mapTo(mutableSetOf()) { it.id }
            val similarResult = similar.await()
            if (similarResult.isFailure) requestFailed = true
            val supplements = similarResult.getOrDefault(emptyList()).filterNot { it.id in queriedIds }
            val pool = (queryItems + supplements).asSequence()
                .filter { it.id != itemId && it.type == type }
                .filterNot { current.seriesId != null && it.seriesId == current.seriesId }
                .distinctBy { it.id }
                .toList()

            fun score(candidate: MediaItem): Double {
                val currentGenres = current.genres.map { it.trim() }
                val candidateGenres = candidate.genres.map { it.trim() }
                val sameMainGenre = currentGenres.firstOrNull()?.let { main ->
                    candidateGenres.any { it.equals(main, ignoreCase = true) }
                } == true
                val secondaryGenres = currentGenres.drop(1).take(2)
                val sameSecondaryGenre = secondaryGenres.any { genre ->
                    candidateGenres.any { it.equals(genre, ignoreCase = true) }
                }
                val rating = ((candidate.communityRating ?: candidate.rating ?: 0.0) / 10.0).coerceIn(0.0, 1.0)
                val watchedPenalty = if (candidate.positionTicks > 0 || candidate.played) 4.0 else 0.0
                return sameRegionBonus(currentRegion, bucketOf(candidate)) +
                    (if (sameMainGenre) 1.0 else 0.0) +
                    (if (sameSecondaryGenre) 0.5 else 0.0) + rating - watchedPenalty
            }
            val daySeed = dayIndex.hashCode()
            pool.sortedWith(
                compareByDescending<MediaItem> { score(it) }
                    .thenBy { it.id.hashCode() xor daySeed }
            ).take(12)
        }
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        requestFailed = true
        null
    }
    currentCoroutineContext().ensureActive()
    val results = if (result == null) {
        val fallback = completedSimilar
            .asSequence()
            .filterNot { it.id == itemId }
            .filterNot { current.seriesId != null && it.seriesId == current.seriesId }
            .sortedByDescending { it.communityRating ?: it.rating ?: 0.0 }
            .take(12)
            .toList()
        if (requestFailed) {
            PageLog.add("detailRelated id=$itemId failed=true fallback=similar count=${fallback.size}")
        } else {
            PageLog.add("detailRelated id=$itemId timeout=true fallback=similar count=${fallback.size}")
        }
        return fallback
    } else result
    // Partial data is useful now, but must not suppress a retry after recovery.
    if (!requestFailed) DetailRecommendationCache.put(cacheKey, results, dayIndex, revision)
    else PageLog.add("detailRelated id=$itemId failed=true fallback=partial count=${results.size} cache=skip")
    PageLog.add("detailRelated id=$itemId top12=${results.joinToString(",") { "${it.id}:${it.name}" }}")
    return results
}

@Composable
@OptIn(ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
fun DetailScreen(
    id: String,
    previewActive: Boolean = true,
    onPlay: (MediaItem) -> Unit,
    onPlayWithSource: (MediaItem, String) -> Unit,
    onPlayFromStart: (MediaItem, String?) -> Unit,
    onOpenDetail: (String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val client = AppRuntime.client
    val accountScope = client?.let { identityScope(it.baseUrl, it.userId) }
    val hlsUnsupportedItems = remember(id, client) { DetailHlsFailureCache() }
    val recommendationRevisions by DetailRecommendationCache.revisions.collectAsState()
    val recommendationRevision = recommendationRevisions[accountScope] ?: 0L
    val detailHazeState = LocalGlassBackdrop.current
    val scope = rememberCoroutineScope()
    val detailRevision = LibraryCache.userDataRevision
    var loading by remember(id, client) { mutableStateOf(true) }
    var loadFailed by remember(id, accountScope) { mutableStateOf(false) }
    var itemNotFound by remember(id, accountScope) { mutableStateOf(false) }
    var detailRetry by remember(id, accountScope) { mutableStateOf(0) }
    var item by remember(id, client) { mutableStateOf<MediaItem?>(null) }
    var seasonDirectory by remember(id, client) { mutableStateOf(beginSeasonDirectoryLoad<MediaItem>()) }
    val seasons = seasonDirectory.seasons
    var episodes by remember(id, client) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var episodeLoading by remember { mutableStateOf(false) }
    var episodeLoadError by remember { mutableStateOf<String?>(null) }
    var episodeReloadTick by remember { mutableIntStateOf(0) }
    var selectedSeason by remember(id, client) { mutableStateOf<MediaItem?>(null) }
    val episodePages = remember(id, client, LibraryCache.userDataRevision) { EpisodePickerPages<MediaItem>() }
    fun selectSeason(seriesId: String, season: MediaItem?) {
        val sid = season?.id
        val cached = season?.let { episodePages.cached(sid) { LibraryCache.episodesOf(seriesId, sid) } }
        episodes = cached ?: season?.let { LibraryCache.episodesStaleOf(seriesId, sid) }.orEmpty()
        episodeLoading = season != null && cached == null && episodes.isEmpty()
        episodeLoadError = null
        selectedSeason = season
    }
    var metadataItem by remember(id, client) { mutableStateOf<MediaItem?>(null) }
    var tmdb by remember(id, client) { mutableStateOf<TmdbClient.TmdbInfo?>(null) }
    var mdb by remember(id, accountScope) { mutableStateOf<MdblistClient.Ratings?>(null) }
    var resolvedExternalLinks by remember(id, accountScope) { mutableStateOf<TmdbClient.ExternalLinks?>(null) }
    var mediaInfoExpanded by rememberSaveable(id) { mutableStateOf(false) }
    val sourceRequests = remember(id, client, accountScope, detailRevision, detailRetry) { DetailSourceRequests() }
    sourceRequests.updateContext(listOf(id, client, accountScope, detailRevision, item?.type, item?.contentVersion))
    var sourceState by remember(id, client, accountScope, detailRevision) { mutableStateOf<SourceLoadState>(SourceLoadState.NotApplicable) }
    val sources = if (com.lumina.tv.data.detailSourceApplicable(item?.type)) sourceState.items else emptyList()
    val sourcesLoading = sourceState.loading
    val sourcesFailed = sourceState.failed
    var sourcesRetry by remember(id, client, accountScope, detailRevision) { mutableIntStateOf(0) }
    var sourceRetryFocusPending by remember(id, client, accountScope, detailRevision) { mutableStateOf(false) }
    var sourceErrorFocused by remember(id, client, accountScope, detailRevision) { mutableStateOf(false) }
    var detailMetadataReady by remember(id, client) { mutableStateOf(false) }
    var sourcesInitialized by remember(id, client, accountScope, detailRevision, detailRetry) { mutableStateOf(false) }
    // Keep the original first-preview join; subsequent source retries leave an active preview alone.
    val previewMetadataReady = detailMetadataReady && sourcesInitialized
    var detailPreviewFailureKey by remember(id, accountScope) { mutableStateOf("") }
    var detailPreviewHlsKey by remember(id, accountScope) { mutableStateOf("") }
    val previewStages = remember(id, accountScope) { mutableMapOf<String, String?>() }
    var detailPreviewUrl by remember(id, accountScope) { mutableStateOf<String?>(null) }
    var detailPreviewPrefix by remember(id, client) { mutableStateOf<com.lumina.tv.data.PreviewPrefixObservation?>(null) }
    var detailPreviewHeaders by remember(id, accountScope) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var detailPreviewKey by remember(id, accountScope) { mutableStateOf("") }
    var detailPreviewIsTrailer by remember(id, accountScope) { mutableStateOf(false) }
    var detailPreviewStartMs by remember(id, accountScope) { mutableStateOf<Long?>(null) }
    var detailVideoPlaying by remember(id, accountScope) { mutableStateOf(false) }
    var detailPreviewFailure by remember(id, accountScope) { mutableStateOf<String?>(null) }
    var detailPreviewFromStage by remember(id, accountScope) { mutableStateOf("hls") }
    var detailPreviewStage by remember(id, accountScope) { mutableStateOf<String?>(null) }
    var detailPreviewRequestKey by remember(id, accountScope) { mutableStateOf("") }
    var detailPreviewFailures by remember(id, accountScope) { mutableStateOf<List<String>>(emptyList()) }
    var detailPreviewRetry by remember(id, accountScope) { mutableIntStateOf(0) }
    val previewResults = remember(id, accountScope) { mutableMapOf<String, Triple<String?, String, Boolean>>() }
    val previewHeaderResults = remember(id, accountScope) { mutableMapOf<String, Map<String, String>>() }
    val previewStartTimes = remember(id, accountScope) { mutableMapOf<String, Long?>() }
    var similar by remember(id, accountScope) { mutableStateOf<List<MediaItem>>(emptyList()) }
    var similarLoading by remember(id, accountScope) { mutableStateOf(false) }
    var showSourceMenu by remember { mutableStateOf(false) }
    var sourceMenuWasOpen by remember { mutableStateOf(false) }
    var sourceMenuFromSettings by remember(id, client) { mutableStateOf(false) }
    var requestedSourceId by remember(id, client) { mutableStateOf(AppRuntime.prefs?.lastSourceFor(id)) }
    val selectedSourceId = requestedSourceId?.takeIf { selected -> sources.any { it.id == selected } }
    fun selectSource(sourceId: String?) {
        requestedSourceId = sourceId?.takeIf { selected -> sources.any { it.id == selected } }
        AppRuntime.prefs?.rememberSource(id, requestedSourceId)
    }
    LaunchedEffect(id, sources, sourcesLoading, sourcesFailed) {
        if ((sourceState is SourceLoadState.Ready || sourceState is SourceLoadState.Empty) &&
            com.lumina.tv.data.detailSourceApplicable(item?.type) && requestedSourceId != null && selectedSourceId == null) {
            selectSource(null)
        }
    }
    var showSettingsPicker by remember { mutableStateOf(false) }
    var showTrackSheet by remember { mutableStateOf(false) }
    var pickerTitle by remember { mutableStateOf("") }
    var pickerOptions by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var pickerCurrentKey by remember { mutableStateOf<String?>(null) }
    var pickerAction by remember { mutableStateOf<(String) -> Unit>({}) }
    val sourceStrategy = AppRuntime.prefs?.sourceStrategy ?: SourceStrategy()
    val trackSource = remember(sources, selectedSourceId, sourceStrategy) {
        detailTrackSource(sources, selectedSourceId, sourceStrategy)
    }
    val selectedSourceLabel = if (selectedSourceId == null) "自动选择" else trackSource?.displayLabel ?: "自动选择"
    val versionHint = detailVersionHintSummary(trackSource)
    var selectedAudioIndex by remember(id, trackSource) { mutableStateOf(AppRuntime.prefs?.audioTrackFor(id, trackSource)) }
    var selectedSubtitleKey by remember(id, trackSource) { mutableStateOf(
        AppRuntime.prefs?.subtitlePreferenceFor(id, trackSource)?.let {
            when (it) { "off" -> "-1"; "auto" -> "auto"; else -> it.removePrefix("track:emby:") }
        }) }
    // 单集的版本选择
    val episodeSourceGate = remember(id, client) {
        PlayableItemRequestGate().apply { updateContext(listOf(id, client)) }
    }
    var episodeSourceTicket by remember(episodeSourceGate) { mutableStateOf<Long?>(null) }
    var episodeSourceJob by remember(episodeSourceGate) { mutableStateOf<Job?>(null) }
    var episodeTarget by remember(episodeSourceGate) { mutableStateOf<MediaItem?>(null) }
    var episodeSources by remember(episodeSourceGate) { mutableStateOf<List<MediaSource>>(emptyList()) }
    var episodeSourcesLoading by remember(episodeSourceGate) { mutableStateOf(false) }
    var showEpisodeSourceMenu by remember(episodeSourceGate) { mutableStateOf(false) }
    fun closeEpisodeSourceMenu(ticket: Long) {
        if (!episodeSourceGate.accepts(ticket)) return
        episodeSourceGate.cancel()
        episodeSourceJob?.cancel()
        episodeSourceJob = null
        episodeSourceTicket = null
        episodeSourcesLoading = false
        showEpisodeSourceMenu = false
        episodeTarget = null
        episodeSources = emptyList()
    }
    LaunchedEffect(previewActive, episodeSourceGate) {
        if (!previewActive) episodeSourceTicket?.let(::closeEpisodeSourceMenu)
    }
    val favoriteAction = remember(id, client) { UserFlagMutation() }
    val playedAction = remember(id, client) { UserFlagMutation() }
    val isFav = favoriteAction.value
    val isPlayed = playedAction.value
    val pageActive = remember(id, client) { java.util.concurrent.atomic.AtomicBoolean(true) }
    androidx.compose.runtime.DisposableEffect(pageActive) {
        onDispose {
            pageActive.set(false)
            episodeSourceGate.updateContext(null)
            episodeSourceJob?.cancel()
        }
    }
    fun toggleUserFlag(action: UserFlagMutation, favorite: Boolean) {
        val c = client ?: return
        action.toggle(
            // Finish the accepted server write and invalidate caches even after leaving this page.
            scope = kotlinx.coroutines.CoroutineScope(AppRuntime.appScope.coroutineContext + Dispatchers.Main.immediate),
            request = { target -> if (favorite) c.setFavorite(id, target) else c.setPlayed(id, target) },
            onSuccess = { actual ->
                if (AppRuntime.client === c) {
                    LibraryCache.invalidateUserData(context.applicationContext, c.baseUrl, c.userId, id,
                        favorite = actual.takeIf { favorite }, played = actual.takeUnless { favorite })
                    if (pageActive.get()) item = item?.let {
                        if (favorite) it.copy(isFavorite = actual) else it.copy(played = actual)
                    }
                }
            },
            onFailure = { failure ->
                PageLog.add("userData update failed item=$id field=${if (favorite) "favorite" else "played"} error=${failure.javaClass.simpleName}")
                if (pageActive.get() && AppRuntime.client === c) {
                    android.widget.Toast.makeText(context, "${if (favorite) "收藏" else "已看状态"}更新失败，请重试", android.widget.Toast.LENGTH_SHORT).show()
                }
            },
        )
    }
    var focusedRelatedId by rememberSaveable(id) { mutableStateOf<String?>(null) }
    val castRowState = rememberLazyListState()
    val similarRowState = rememberLazyListState()
    val detailScrollState = rememberScrollState()
    val playFocus = remember { FocusRequester() }
    val overviewFocus = remember { FocusRequester() }
    var overviewExpanded by rememberSaveable(item?.id) { mutableStateOf(false) }
    var overviewFocused by remember { mutableStateOf(false) }
    val playFromStartFocus = remember { FocusRequester() }
    val sourceFocus = remember { FocusRequester() }
    val favoriteFocus = remember { FocusRequester() }
    val playedFocus = remember { FocusRequester() }
    val settingsFocus = remember { FocusRequester() }
    val actionFocuses = mapOf(DetailAction.Play to playFocus, DetailAction.FromStart to playFromStartFocus,
        DetailAction.Source to sourceFocus, DetailAction.Favorite to favoriteFocus,
        DetailAction.Played to playedFocus, DetailAction.Settings to settingsFocus)
    val actionOrder = detailActionOrder(item?.positionTicks?.let { it > 0 } == true, sources.isNotEmpty())
    fun Modifier.actionNeighbors(action: DetailAction): Modifier = focusProperties {
        val index = actionOrder.indexOf(action)
        left = actionOrder.getOrNull(index - 1)?.let(actionFocuses::getValue) ?: FocusRequester.Cancel
        right = actionOrder.getOrNull(index + 1)?.let(actionFocuses::getValue) ?: FocusRequester.Cancel
    }
    val versionRowFocus = remember { FocusRequester() }
    var playButtonFocused by remember { mutableStateOf(false) }
    var sourceFocused by remember(id, client) { mutableStateOf(false) }
    var playHintAnchor by remember(id, client) { mutableStateOf<Rect?>(null) }
    var sourceHintAnchor by remember(id, client) { mutableStateOf<Rect?>(null) }
    var topRegionFocused by remember { mutableStateOf(false) }

    LaunchedEffect(playButtonFocused, topRegionFocused) {
        if (playButtonFocused || topRegionFocused) detailScrollState.scrollTo(0)
    }

    LaunchedEffect(id, accountScope) {
        detailPreviewFromStage = "hls"
        detailPreviewFailures = emptyList()
        detailPreviewStage = null
        detailPreviewRetry = 0
        detailPreviewFailure = null
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner, id, accountScope) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && detailPreviewFromStage == "done") {
                detailPreviewFromStage = "hls"
                detailPreviewFailures = emptyList()
                detailPreviewStage = null
                detailPreviewFailure = null
                detailPreviewUrl = null
                detailVideoPlaying = false
                detailPreviewRetry++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(id, client, accountScope, detailRevision, detailRetry) {
        seasonDirectory = beginSeasonDirectoryLoad()
        detailMetadataReady = false
        val cacheRevision = LibraryCache.userDataRevision
        synchronized(failedDetailBackgroundKeys) {
            val now = System.currentTimeMillis()
            failedDetailBackgroundKeys.entries.removeAll { now - it.value >= DETAIL_PREVIEW_FAILURE_TTL_MS }
        }
        similar = emptyList()
        similarLoading = true
        showSourceMenu = false
        val c = client ?: run {
            loading = false
            loadFailed = true
            return@LaunchedEffect
        }

        if (!detailRequestIsCurrent(c, cacheRevision)) return@LaunchedEffect
        // 命中缓存：立即渲染，不再转圈
        val cached = LibraryCache.detail(id)?.takeIf { it.item != null }
        val stale = LibraryCache.detailStale(id)
        if (cached != null) {
            val cachedItem = checkNotNull(cached.item)
            item = cachedItem
            seasonDirectory = completeSeasonDirectoryLoad(Result.success(cached.seasons))
            val cachedSources = cachedDetailSourceState(cachedItem.type, cached.sources, cached.sourcesAt)
            sourceRequests.seed(cachedSources)
            sourceState = cachedSources
            favoriteAction.syncFromServer(cachedItem.isFavorite)
            playedAction.syncFromServer(cachedItem.played)
            selectSeason(id, cached.seasons.firstOrNull())
            loading = false
            loadFailed = false
            itemNotFound = false
            val startedAt = System.currentTimeMillis()
            PageLog.add("detailLoad id=$id stage=cache-main ms=0")
            val freshItemJob = async {
                val freshItem = catchingRequest { c.getItemForDetail(id) }.getOrNull()
                val fetchedAt = System.currentTimeMillis()
                if (freshItem != null && detailRequestIsCurrent(c, cacheRevision)) {
                    item = freshItem
                    favoriteAction.syncFromServer(freshItem.isFavorite)
                    playedAction.syncFromServer(freshItem.played)
                }
                PageLog.add("detailLoad id=$id stage=main-refresh ms=${fetchedAt - startedAt}")
                freshItem?.let { it to fetchedAt }
            }
            val directory = loadDetailDirectory(cachedItem) { c.getSeasons(id) }.also { directory ->
                if (detailRequestIsCurrent(c, cacheRevision) && directory.status == SeasonDirectoryStatus.SUCCESS) {
                    seasonDirectory = directory
                    if (directory.seasons.none { it.id == selectedSeason?.id }) selectSeason(id, directory.seasons.first())
                }
                PageLog.add("detailLoad id=$id stage=seasons-refresh ms=${System.currentTimeMillis() - startedAt}")
            }
            val fresh = freshItemJob.await()
            val refreshedItem = fresh?.first ?: cachedItem
            currentCoroutineContext().ensureActive()
            if (!detailRequestIsCurrent(c, cacheRevision)) return@LaunchedEffect
            detailMetadataReady = true
            val parts = DetailRequestParts(directory, sourceRequests.state)
            parts.cacheData(refreshedItem, at = fresh?.second ?: cached.at)?.let { LibraryCache.putDetail(id, it, cacheRevision) }
            PageLog.add("detailLoad id=$id stage=complete ms=${System.currentTimeMillis() - startedAt}")
            return@LaunchedEffect
        }

        loading = true
        loadFailed = false
        itemNotFound = false
        // 详情 / 分季 / 多源并行拉取，避免串行等待
        val loadStartedAt = System.currentTimeMillis()
        PageLog.add("detailLoad id=$id stage=start")
        val mainWaitNotice = launch {
            delay(5_000L)
            if (loading && item == null) {
                loading = false
                loadFailed = true
                PageLog.add("detailLoad id=$id stage=main-wait-limit ms=5000")
            }
        }
        var main: MediaItem? = null
        var loadError: Throwable? = null
        try {
            val finished = withTimeoutOrNull(5_000L) { withRequestBudget(5_000L) {
            for (attempt in 0..1) {
                try {
                    main = c.getItemForDetail(id)
                    loadError = null
                    break
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (e: Exception) {
                    loadError = e
                    if ((e as? EmbyException)?.httpStatus == 404) {
                        break
                    }
                    val networkFailure = collectThrowableCauses(e).frames.any { it is java.io.IOException }
                    if (attempt != 0 || !networkFailure || !awaitRequestRetry(250L, "Detail retry")) break
                }
            }
            true
            } }
            if (finished == null) loadError = EmbyException("Detail request deadline exceeded")
        } catch (timeout: RequestTimeoutException) {
            loadError = timeout
        } finally {
            mainWaitNotice.cancel()
        }
        currentCoroutineContext().ensureActive()
        if (!detailRequestIsCurrent(c, cacheRevision)) return@LaunchedEffect
        if (loadError != null) {
            loading = false
            itemNotFound = (loadError as? EmbyException)?.httpStatus == 404
            loadFailed = !itemNotFound
            return@LaunchedEffect
        }
        val it0 = main
        if (it0 != null) sourceRequests.seed(cachedDetailSourceState(it0.type, stale?.sources.orEmpty(), stale?.sourcesAt ?: 0L))
        item = it0
        if (it0 != null) {
            favoriteAction.syncFromServer(it0.isFavorite)
            playedAction.syncFromServer(it0.played)
        }
        loading = false
        loadFailed = false
        PageLog.add("detailLoad id=$id stage=main-ready ms=${System.currentTimeMillis() - loadStartedAt}")
        if (it0 != null) {
            val itemFetchedAt = System.currentTimeMillis()
            val directory = loadDetailDirectory(it0) { c.getSeasons(id) }.also { directory ->
                if (detailRequestIsCurrent(c, cacheRevision)) {
                    seasonDirectory = directory
                    selectSeason(id, directory.seasons.firstOrNull())
                }
                PageLog.add("detailLoad id=$id stage=seasons ms=${System.currentTimeMillis() - loadStartedAt}")
            }
            currentCoroutineContext().ensureActive()
            if (!detailRequestIsCurrent(c, cacheRevision)) return@LaunchedEffect
            detailMetadataReady = true
            val parts = DetailRequestParts(directory, sourceRequests.state)
            parts.cacheData(it0, at = itemFetchedAt)?.let { LibraryCache.putDetail(id, it, cacheRevision) }
            PageLog.add("detailLoad id=$id stage=complete ms=${System.currentTimeMillis() - loadStartedAt}")
        }
    }

    // Independent from main metadata, seasons, preview and modal state. Normal shared probes
    // issue a new request after failure and never invalidate a probe adopted by the player.
    LaunchedEffect(id, client, accountScope, detailRevision, detailRetry, item?.type, item?.contentVersion, sourcesRetry) {
        val c = client ?: return@LaunchedEffect
        val main = item ?: return@LaunchedEffect
        val cacheRevision = detailRevision
        if (!detailRequestIsCurrent(c, cacheRevision)) return@LaunchedEffect
        val cached = LibraryCache.detailStale(id)
        if (sourceRequests.state == SourceLoadState.NotApplicable) {
            sourceRequests.seed(cachedDetailSourceState(main.type, cached?.sources.orEmpty(), cached?.sourcesAt ?: 0L))
        }
        val ticket = sourceRequests.begin(main.type) ?: return@LaunchedEffect
        if (sourceErrorFocused) sourceRetryFocusPending = true
        sourceState = sourceRequests.state
        val startedAt = System.currentTimeMillis()
        PageLog.add("detailLoad id=$id " + detailSourceLog(main.type, ticket, sourceState, 0L))
        val loaded = loadDetailSources(main.type, { c.getDetailMediaSourcesResult(id, requestedSourceId) },
            sourceState.items, sourceState.fetchedAt)
        currentCoroutineContext().ensureActive()
        if (item?.id != main.id || item?.type != main.type || item?.contentVersion != main.contentVersion) return@LaunchedEffect
        if (!detailRequestIsCurrent(c, cacheRevision) || !sourceRequests.complete(ticket, loaded)) return@LaunchedEffect
        sourceState = loaded
        sourcesInitialized = true
        // Preserve the request-owned metadata/directory and their timestamp, even on manual retry.
        LibraryCache.detailStale(id)?.let { current ->
            LibraryCache.putDetail(id, current.copy(sources = loaded.items, sourcesAt = loaded.fetchedAt), cacheRevision)
        }
        PageLog.add("detailLoad id=$id " + detailSourceLog(main.type, ticket, loaded, System.currentTimeMillis() - startedAt))
        PageLog.add("detailLoad id=$id stage=sources ms=${System.currentTimeMillis() - startedAt}")
    }

    LaunchedEffect(sourceState, sourceRetryFocusPending, previewActive, showSourceMenu, showTrackSheet, showSettingsPicker, showEpisodeSourceMenu) {
        if (showSourceMenu || showTrackSheet || showSettingsPicker || showEpisodeSourceMenu) {
            sourceRetryFocusPending = false
            return@LaunchedEffect
        }
        if (!sourceRetryFocusPending || !previewActive || loading || item == null) return@LaunchedEffect
        withFrameNanos { }
        if (sources.isNotEmpty()) sourceFocus.requestTvFocus(playFocus) else playFocus.requestTvFocus()
        if (!sourcesLoading) sourceRetryFocusPending = false
    }

    LaunchedEffect(id, accountScope, item?.type, item?.genres, item?.productionLocations, item?.originalLanguage, recommendationRevision) {
        val c = client ?: return@LaunchedEffect
        val current = item ?: return@LaunchedEffect
        similar = emptyList()
        similarLoading = true
        val startedAt = System.currentTimeMillis()
        try {
            val result = c.detailExtras { loadDetailRecommendations(c, id, current) }
            if (accountScope != null && recommendationRevision == DetailRecommendationCache.revision(accountScope)) similar = result
            PageLog.add("detailLoad id=$id stage=similar ms=${System.currentTimeMillis() - startedAt}")
        } finally { similarLoading = false }
    }

    LaunchedEffect(previewActive, id, item?.id, selectedSeason?.id, episodeReloadTick, episodePages) {
        if (!previewActive) return@LaunchedEffect
        val cacheRevision = LibraryCache.userDataRevision
        val c = client ?: return@LaunchedEffect
        val it0 = item ?: return@LaunchedEffect
        if (it0.type == "Series" && selectedSeason != null) {
            val sid = selectedSeason?.id
            cachedSeasonEpisodeState(episodePages.cached(sid) { LibraryCache.episodesOf(it0.id, sid) })?.let { hit ->
                if (hit.episodes != episodes) episodes = hit.episodes
                episodeLoading = false
                episodeLoadError = null
                return@LaunchedEffect
            }
            val stale = LibraryCache.episodesStaleOf(it0.id, sid)
            episodes = stale ?: beginSeasonEpisodeLoad<MediaItem>().episodes
            episodeLoading = episodes.isEmpty()
            episodeLoadError = null
            val loaded = episodePages.fetch(sid, { c.getEpisodes(it0.id, sid) }) { list ->
                LibraryCache.putEpisodes(it0.id, sid, list, cacheRevision)
            }
            currentCoroutineContext().ensureActive()
            if (!detailRequestIsCurrent(c, cacheRevision)) return@LaunchedEffect
            episodeLoading = false
            if (loaded.error == null) episodes = loaded.episodes
            episodeLoadError = when (loaded.error) {
                null -> null
                is com.lumina.tv.data.JsonLimitExceeded -> "剧集数据超过读取上限，请缩小查询范围"
                else -> "剧集读取失败，请重试"
            }
            if (loaded.error != null) {
                android.widget.Toast.makeText(context, episodeLoadError, android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    LaunchedEffect(id, client, item) {
        metadataItem = null
        val current = item ?: return@LaunchedEffect
        metadataItem = resolveTmdbMetadataItem(current) { seriesId ->
            LibraryCache.detail(seriesId)?.item ?: client?.let { c -> c.detailExtras { c.getItem(seriesId) } }
        }
    }

    // Optional ratings never delay the main item's season/source jobs, on either cache path.
    LaunchedEffect(id, client, metadataItem, item?.rating, item?.communityRating) {
        tmdb = null
        val current = item ?: return@LaunchedEffect
        val metadata = metadataItem ?: return@LaunchedEffect
        if (current.rating == null && current.communityRating == null) {
            tmdb = catchingRequest { TmdbClient.lookup(metadata.type, metadata.name, metadata.year) }.getOrNull()
        }
    }

    LaunchedEffect(id, client, metadataItem) {
        resolvedExternalLinks = null
        val current = metadataItem ?: return@LaunchedEffect
        resolvedExternalLinks = catchingRequest {
            TmdbClient.externalLinksWithEvidence(
                accountScope = AppRuntime.sessionSummary?.accountScope,
                itemId = id,
                type = current.type,
                title = current.name,
                year = current.year,
                embyImdbId = current.providerIds["imdb"],
                embyTmdbId = current.providerIds["tmdb"],
                embyTvdbId = current.providerIds["tvdb"],
            ).links
        }.getOrNull()
    }

    LaunchedEffect(id, client, metadataItem, resolvedExternalLinks) {
        mdb = null
        val current = metadataItem ?: return@LaunchedEffect
        val imdbId = current.providerIds["imdb"]?.takeIf(String::isNotBlank)
            ?: resolvedExternalLinks?.imdbId?.takeIf(String::isNotBlank)
        val tmdbId = current.providerIds["tmdb"]?.takeIf(String::isNotBlank)
            ?: resolvedExternalLinks?.tmdbId?.takeIf(String::isNotBlank)
        if (imdbId == null && tmdbId == null) {
            mdb = null
            return@LaunchedEffect
        }
        mdb = catchingRequest { MdblistClient.ratings(current.type, imdbId, tmdbId) }.getOrNull()
    }

    val previewMovieSource = remember(item?.type, sources, selectedSourceId) {
        if (item?.type == "Series") null else {
            sources.firstOrNull { it.id == selectedSourceId && it.streams.any { stream -> stream.type == "Video" } }
                ?: sources.firstOrNull { source -> source.streams.any { it.type == "Video" } }
        }
    }
    val sourceKey = remember(previewMovieSource) { previewMovieSource?.let { it.id to previewSourceVersion(it) } }
    val firstPreviewEpisode = if (item?.type == "Series") episodes.firstOrNull() else null
    val episodeKey = firstPreviewEpisode?.let { Triple(it.id, it.contentVersion, it.runtimeTicks) }
    val seasonKey = selectedSeason?.id?.takeIf { item?.type == "Series" }
    val backgroundMode = AppRuntime.prefs?.detailBackgroundVideo ?: "auto"
    val heroLifecycle by androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val heroParallaxEnabled = com.lumina.tv.ui.components.detailHeroParallaxEnabled(
        visible = previewActive && heroLifecycle.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED),
        staticBackground = backgroundMode == "off",
        animations = com.lumina.tv.ui.theme.LocalPosterFocusEnvironment.current.animationsEnabled,
        hasBackdrop = item?.let { client?.backdropUrl(it, 1920) } != null,
    )
    val heroDrift = rememberDetailHeroDrift(heroParallaxEnabled)
    LaunchedEffect(previewActive, id, accountScope, item?.contentVersion, item?.runtimeTicks, previewMetadataReady, seasonKey, episodeKey, sourceKey, detailPreviewRetry, backgroundMode) {
        // Gate before cache reuse and every preview-only request (Episodes/trailers/sources/URL).
        if (backgroundMode == "off") {
            detailPreviewPrefix = null
            detailPreviewUrl = null
            detailPreviewHeaders = emptyMap()
            detailPreviewKey = ""
            detailPreviewIsTrailer = false
            detailPreviewStartMs = null
            detailVideoPlaying = false
            detailPreviewFailure = null
            detailPreviewFailures = emptyList()
            detailPreviewFromStage = "hls"
            detailPreviewStage = null
            detailPreviewRequestKey = ""
            detailPreviewFailureKey = ""
            detailPreviewHlsKey = ""
            detailPreviewRetry = 0
            previewResults.clear()
            previewHeaderResults.clear()
            previewStartTimes.clear()
            previewStages.clear()
            PageLog.add("detailPreview stage=skip reason=mode-off")
            return@LaunchedEffect
        }
        if (!previewActive) {
            detailPreviewPrefix = null
            detailVideoPlaying = false
            return@LaunchedEffect
        }
        if (!previewMetadataReady) return@LaunchedEffect
        val c = client ?: run { PageLog.add("detailPreview stage=skip reason=client-null"); return@LaunchedEffect }
        val current = item ?: run { PageLog.add("detailPreview stage=skip reason=item-null"); return@LaunchedEffect }
        val requestKey = "$accountScope|${current.id}|${current.contentVersion}|${current.runtimeTicks}|$sourceKey|$seasonKey|$episodeKey|$backgroundMode"
        if (detailPreviewRequestKey != requestKey) {
            detailPreviewRequestKey = requestKey
            detailPreviewFromStage = "hls"
            detailPreviewFailures = emptyList()
            detailPreviewStage = null
        }
        // Cached routes still revalidate the content on each activation.
        detailPreviewPrefix = null
        if (detailPreviewRetry == 0) previewResults[requestKey]?.takeIf { !it.first.isNullOrBlank() }?.let { cached ->
            detailPreviewUrl = cached.first
            detailPreviewHeaders = previewHeaderResults[requestKey].orEmpty()
            detailPreviewKey = cached.second
            detailPreviewIsTrailer = cached.third
            detailPreviewStartMs = previewStartTimes[requestKey]
            detailPreviewStage = previewStages[requestKey]
            detailVideoPlaying = false
            PageLog.add("detailPreview stage=skip reason=cache-hit")
            return@LaunchedEffect
        }
        detailPreviewUrl = null
        detailVideoPlaying = false
        if (detailPreviewRetry == 0) detailPreviewFailure = null
        val previewItem = when (current.type) {
            "Series" -> firstPreviewEpisode ?: if (seasonKey == null) {
                catchingRequest { c.detailExtras { c.getEpisodes(current.id, null).firstOrNull() } }.getOrNull()
            } else null
            else -> current
        } ?: run {
            detailPreviewKey = "$accountScope:${current.id}:unknown"
            detailVideoPlaying = false
            PageLog.add("detailPreview stage=skip reason=preview-item-null")
            return@LaunchedEffect
        }
        val trailer = catchingRequest { c.getLocalTrailers(previewItem.id).firstOrNull() }.getOrNull()
        val sourceItem = trailer ?: previewItem
        val previewSource = if (sourceItem.id == current.id) {
            if (sources.isEmpty() && sourcesLoading) {
                PageLog.add("detailPreview stage=skip reason=no-cache-source")
                return@LaunchedEffect
            }
            previewMovieSource
        } else {
            catchingRequest { c.detailExtras { c.getMediaSources(sourceItem.id) } }.getOrDefault(emptyList())
                .firstOrNull { source -> source.streams.any { it.type == "Video" } }
        }
        if (previewSource == null && sourceItem.id == current.id && sourcesLoading) {
            PageLog.add("detailPreview stage=skip reason=no-cache-source")
            return@LaunchedEffect
        }
        val resolvedPreviewSource = previewSource ?: run {
            detailPreviewKey = "$accountScope:${previewItem.id}:${sourceItem.id}:unknown"
            detailVideoPlaying = false
            PageLog.add("detailPreview stage=skip reason=preview-source-null")
            return@LaunchedEffect
        }
        val previewKind = if (trailer != null) "trailer" else "clip"
        val contentKey = previewCacheKey(c.baseUrl, c.userId, sourceItem, resolvedPreviewSource, previewKind) ?: return@LaunchedEffect
        val hlsKey = "$contentKey:hls"
        detailPreviewHlsKey = hlsKey
        if (backgroundMode != "720p" && hlsKey in hlsUnsupportedItems && detailPreviewFromStage == "hls") {
            detailPreviewFromStage = "direct"
            PageLog.add("detailPreview stage=skip reason=hls-known-broken")
        }
        detailPreviewIsTrailer = trailer != null
        detailPreviewStartMs = if (trailer != null) 0L else {
            AppRuntime.prefs?.introSecondsFor(previewItem.id)?.takeIf { it > 0 }?.times(1000L)
        }
        detailPreviewFailureKey = "$contentKey:$backgroundMode"
        val failedAt = failedDetailBackgroundKeys[detailPreviewFailureKey]
        if (failedAt != null && System.currentTimeMillis() - failedAt < DETAIL_PREVIEW_FAILURE_TTL_MS) {
            detailVideoPlaying = false
            PageLog.add("detailPreview stage=skip reason=blacklist")
            return@LaunchedEffect
        }
        if (failedAt != null) failedDetailBackgroundKeys.remove(detailPreviewFailureKey)
        val resolution = catchingRequest {
            c.detailExtras {
                c.resolveDetailPreviewUrl(
                    sourceItem.id,
                    resolvedPreviewSource.id,
                    backgroundMode,
                    fromStage = detailPreviewFromStage,
                    resolvedSource = resolvedPreviewSource,
                )
            }
        }.getOrNull()
        detailPreviewFailures = (detailPreviewFailures + resolution?.failures.orEmpty()).distinct()
        if (backgroundMode != "720p" && resolution?.failures.orEmpty().any { it == "hls:not-m3u8" }) {
            hlsUnsupportedItems.add(hlsKey)
        }
        detailPreviewUrl = resolution?.url
        detailPreviewHeaders = resolution?.requiredHttpHeaders.orEmpty()
        detailPreviewPrefix = resolution?.prefixObservation
        if (detailPreviewUrl.isNullOrBlank()) {
            detailVideoPlaying = false
            if (detailPreviewFailures.isEmpty()) {
                detailPreviewFailures = listOf("no-url:${AppRuntime.prefs?.detailBackgroundVideo ?: "auto"}")
            }
            detailPreviewFailure = detailPreviewFailures.joinToString(" / ")
            detailPreviewFromStage = "done"
            PageLog.add("detailPreview stage=done failures=${detailPreviewFailure}")
        } else {
            detailPreviewStage = resolution?.stage
            detailPreviewKey = "$contentKey:${resolution?.stage}:$backgroundMode"
            detailPreviewFailure = null
            previewResults[requestKey] = Triple(detailPreviewUrl, detailPreviewKey, detailPreviewIsTrailer)
            previewHeaderResults[requestKey] = detailPreviewHeaders
            previewStartTimes[requestKey] = detailPreviewStartMs
            previewStages[requestKey] = detailPreviewStage
        }
    }

    LaunchedEffect(item?.id) {
        if (item == null) return@LaunchedEffect
        var focused = false
        for (attempt in 0 until 3) {
            withFrameNanos { }
            playFocus.requestTvFocus()
            withFrameNanos { }
            focused = playButtonFocused
            if (focused) break
            if (attempt < 2) delay(120)
        }
        if (!focused) PageLog.add("focus=play-failed")
    }

    LaunchedEffect(showSourceMenu) {
        if (showSourceMenu) {
            sourceMenuWasOpen = true
        } else if (sourceMenuWasOpen) {
            delay(120)
            if (sourceMenuFromSettings && showTrackSheet) versionRowFocus.requestTvFocus()
            else sourceFocus.requestTvFocus(playFocus)
            sourceMenuFromSettings = false
            sourceMenuWasOpen = false
        }
    }

    val playAction = rememberPlayableItemAction(listOf(id, selectedSourceId, item?.id), active = previewActive) { target, fromStart ->
        val sourceId = selectedSourceId.takeIf { target.id == id }
        when {
            fromStart -> onPlayFromStart(target, sourceId)
            sourceId != null -> onPlayWithSource(target, sourceId)
            else -> onPlay(target)
        }
    }

    /** 单集有多个版本时先选版本，只有一个版本才直接播。 */
    fun pickEpisode(ep: MediaItem) {
        if (episodeSourcesLoading || playAction.resolving) return
        if (ep.isMissing || ep.sourceCount <= 1) {
            playAction.play(ep)
            return
        }
        val ticket = episodeSourceGate.begin() ?: return
        episodeSourceTicket = ticket
        episodeTarget = ep
        episodeSources = emptyList()
        episodeSourcesLoading = true
        showEpisodeSourceMenu = true
        episodeSourceJob = scope.launch {
            try {
                val loaded = catchingRequest { client?.getDetailMediaSources(ep.id, AppRuntime.prefs?.lastSourceFor(ep.id)) }.getOrDefault(emptyList()).orEmpty()
                currentCoroutineContext().ensureActive()
                if (!episodeSourceGate.accepts(ticket) || !pageActive.get() || AppRuntime.client !== client ||
                    episodeTarget?.id != ep.id || !showEpisodeSourceMenu) return@launch
                episodeSources = loaded
                if (loaded.isEmpty()) {
                    closeEpisodeSourceMenu(ticket)
                    playAction.play(ep)
                }
            } finally {
                // Closing the menu can already have admitted another load of the same episode.
                if (episodeSourceGate.accepts(ticket)) {
                    episodeSourcesLoading = false
                    episodeSourceJob = null
                }
            }
        }
    }

    // 部分服务器在剧集条目上不带 People：换列表接口再取一次，避免"主演"整块消失
    LaunchedEffect(id, item) {
        val current = item ?: return@LaunchedEffect
        if (current.people.isNotEmpty()) return@LaunchedEffect
        val extra = catchingRequest { client?.let { c -> c.detailExtras { c.getItemPeople(id) } } }.getOrNull().orEmpty()
        if (extra.isNotEmpty()) item = current.copy(people = extra)
    }

    TvFocusBoundary(entry = playFocus,
        modifier = Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { ev ->
                if (heroParallaxEnabled && ev.type == KeyEventType.KeyDown) {
                    when (ev.key) {
                        Key.DirectionLeft -> { heroDrift.nudge(-1, 0); false }
                        Key.DirectionRight -> { heroDrift.nudge(1, 0); false }
                        Key.DirectionUp -> { heroDrift.nudge(0, -1); false }
                        Key.DirectionDown -> { heroDrift.nudge(0, 1); false }
                        else -> false
                    }
                } else false
            }
    ) {
        val it0 = item
        if (it0 != null) {
            DetailHeroParallax(
                backdropUrl = client?.backdropUrl(it0, 1920),
                drift = heroDrift,
                hazeState = detailHazeState,
                parallaxEnabled = heroParallaxEnabled,
                modifier = Modifier.fillMaxSize(),
            )
            // Navigation animations keep this detail page composed; remove the preview immediately.
            if (previewActive && backgroundMode != "off") DetailVideoBackground(
                url = detailPreviewUrl,
                mediaKey = detailPreviewKey,
                previewStage = detailPreviewStage,
                requestHeaders = client?.previewHeaders(detailPreviewUrl, detailPreviewHeaders).orEmpty(),
                requestClient = client?.previewHttpClient,
                prefixObservation = detailPreviewPrefix,
                playing = !loading,
                onStatus = { status ->
                    detailVideoPlaying = status == "play"
                    if (status.startsWith("skip=") && status != "skip=no-preview-url" && detailPreviewStage != null && detailPreviewKey.isNotBlank()) {
                        val failedStage = detailPreviewStage ?: "unknown"
                        val reason = "$failedStage:playback-failed"
                        detailPreviewFailures = (detailPreviewFailures + reason).distinct()
                        PageLog.add("detailPreview stage=$failedStage verdict=playback-failed")
                        if (failedStage == "hls" && status.contains("#EXTM3U", ignoreCase = true) && AppRuntime.prefs?.detailBackgroundVideo != "720p") {
                            hlsUnsupportedItems.add(detailPreviewHlsKey)
                        }
                        detailPreviewUrl = null
                        if (failedStage == "static") {
                            detailPreviewFromStage = "done"
                            detailPreviewFailure = detailPreviewFailures.joinToString(" / ")
                        } else {
                            detailPreviewFromStage = when (failedStage) {
                                "hls" -> "direct"
                                "direct" -> "static"
                                else -> "done"
                            }
                            detailPreviewRetry++
                        }
                    }
                },
                startAtMs = detailPreviewStartMs,
                loopWholeItem = detailPreviewIsTrailer,
                modifier = Modifier.fillMaxSize(),
            )
            // 模糊海报 → 主色铺满：重模糊后叠深色渐层，页面颜色随封面走
            val videoPlaying = detailVideoPlaying
            val v0 by animateColorAsState(if (videoPlaying) LuminaColors.BackgroundScrimTransparent else LuminaColors.BackgroundScrimSoft, tween(500), label = "detailMaskTop")
            val v1 by animateColorAsState(if (videoPlaying) LuminaColors.BackgroundScrimLight else LuminaColors.BackgroundScrimMedium, tween(500), label = "detailMaskUpper")
            val v2 by animateColorAsState(LuminaColors.BackgroundScrimMedium, tween(500), label = "detailMaskLower")
            val v3 by animateColorAsState(if (videoPlaying) LuminaColors.BackgroundScrimStrong else LuminaColors.BackgroundDetailBackdropBottom, tween(500), label = "detailMaskBottom")
            val h0 by animateColorAsState(if (videoPlaying) LuminaColors.BackgroundScrimMedium else LuminaColors.BackgroundScrimStrong, tween(500), label = "detailMaskLeft")
            val h1 by animateColorAsState(if (videoPlaying) LuminaColors.BackgroundScrimLight else LuminaColors.BackgroundScrimSoft, tween(500), label = "detailMaskCenter")
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(v0, v1, v2, v3))))
            Box(Modifier.fillMaxWidth(if (videoPlaying) 0.7f else 1f).fillMaxSize().background(
                Brush.horizontalGradient(listOf(h0, h1, LuminaColors.BackgroundScrimTransparent))
            ))
        }

        if (loading) {
            LoadingView(text = "正在读取详情…")
        } else if (itemNotFound) {
            LoadingView(text = "\u672a\u627e\u5230\u8be5\u5185\u5bb9")
        } else if (loadFailed) {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("\u52a0\u8f7d\u5931\u8d25", color = TextMain, fontSize = LuminaType.Title.fontSize)
                Spacer(Modifier.height(LuminaSpacing.Content))
                // M33C 保留 156.dp：详情加载失败重试按钮的一次性文案宽度。
                FocusSurface(Modifier.width(156.dp).height(LuminaSize.DialogButtonHeight), corner = LuminaRadius.Md, requestFocus = true, onClick = {
                    loading = true
                    loadFailed = false
                    detailRetry++
                }) { focused ->
                    Box(Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceControlBackgroundSubtle, RoundedCornerShape(LuminaRadius.Md)), contentAlignment = Alignment.Center) {
                        Text("\u70b9\u51fb\u91cd\u8bd5", color = TextMain, fontSize = LuminaType.BodySmall.fontSize)
                    }
                }
            }
        } else if (it0 == null) {
            LoadingView(text = "未找到该内容")
        } else {
            Column(Modifier.fillMaxSize().padding(top = TvSafeArea.vertical(LuminaSpacing.PageInset))) {
                CompositionLocalProvider(LocalBringIntoViewSpec provides DetailNoBringIntoViewSpec) {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(detailScrollState)
                            .padding(start = TvSafeArea.horizontal(LuminaSpacing.DetailPageInset), end = TvSafeArea.horizontal(LuminaSpacing.DetailPageInset), bottom = TvSafeArea.vertical(LuminaSpacing.Xxl))
                    ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(LuminaColors.SurfaceControlBackgroundSubtle, RoundedCornerShape(LuminaRadius.Panel))
                            .padding(LuminaSpacing.Xl)
                            .focusGroup()
                            .onFocusChanged { topRegionFocused = it.hasFocus }
                    ) {
                    // The outer branch checks this immutable item snapshot for all detail content.
                    // M33C 保留 149.dp：详情主海报独立调校宽度；不与推荐海报 138 或首页卡宽合并。
                    Poster(it0, client?.imageUrl(it0, maxHeight = ImageSizes.POSTER_HEIGHT, maxWidth = ImageSizes.widthForHeight(ImageSizes.POSTER_HEIGHT, 2f / 3f)), width = 149.dp)
                    Spacer(Modifier.width(LuminaSpacing.HeroColumn))
                    Column(Modifier.weight(1f).padding(top = LuminaSpacing.HeroColumn)) {
                        Text(
                            if (it0.type == "Episode" && it0.name.isNotBlank()) it0.name else it0.seriesName ?: it0.name,
                            color = TextMain, fontSize = LuminaType.DetailTitle.fontSize, fontWeight = FontWeight.Bold,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = androidx.compose.ui.text.TextStyle(shadow = Shadow(LuminaColors.TextTitleShadow, Offset(2f, 3f), 8f)),
                        )
                        Spacer(Modifier.height(LuminaSpacing.Sm))
                        val ownRating = (it0.communityRating ?: it0.rating)?.takeIf { it > 0 }
                        val infoParts = when (it0.type) {
                            "Episode" -> listOfNotNull(
                                if (it0.parentIndexNumber != null && it0.indexNumber != null) "S%02dE%02d".format(it0.parentIndexNumber, it0.indexNumber) else null,
                                ownRating?.let { r -> "★ %.1f".format(r) },
                            )
                            "Series" -> listOfNotNull(
                                it0.year?.toString(),
                                it0.genres.take(3).joinToString(" / ").takeIf { it.isNotBlank() },
                                ownRating?.let { r -> "★ %.1f".format(r) },
                                seasons.size.takeIf { it > 0 }?.let { "共 $it 季" },
                            )
                            else -> listOfNotNull(
                                it0.year?.toString(),
                                it0.genres.take(3).joinToString(" / ").takeIf { it.isNotBlank() },
                                ownRating?.let { r -> "★ %.1f".format(r) },
                                if (ownRating == null) tmdb?.rating?.takeIf { it > 0 }?.let { r -> "TMDB ★ %.1f".format(r) } else null,
                            )
                        }
                        if (infoParts.isNotEmpty()) {
                            Text(infoParts.joinToString("   "), color = TextSub, fontSize = LuminaType.Label.fontSize)
                        }
                        mdb?.let { ratings ->
                            val ratingLine = listOfNotNull(
                                ratings.imdb?.takeIf { it > 0 }?.let { "IMDb %.1f".format(it) },
                                ratings.tomato?.takeIf { it > 0 }?.let { "番茄 $it%" },
                                ratings.metacritic?.takeIf { it > 0 }?.let { "MC $it" },
                                ratings.trakt?.takeIf { it > 0 }?.let { "Trakt $it" },
                            ).joinToString(" · ")
                            if (ratingLine.isNotBlank()) Text(ratingLine, color = TextSub, fontSize = LuminaType.Label.fontSize)
                        }
                        val badgeSource = trackSource
                        val topBadges = badgeSource?.let { source ->
                            val video = source.streams.firstOrNull { it.type.equals("Video", true) }
                            video?.let { videoBadges(it, source.audioStreams.firstOrNull()) }.orEmpty()
                        } ?: tagBadges(it0.tags)
                        if (topBadges.isNotEmpty()) {
                            Spacer(Modifier.height(LuminaSpacing.Sm))
                            Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Inline), verticalAlignment = Alignment.CenterVertically) {
                                // M33C 保留 13.dp：顶部品牌规格图专用的图片高度微调；不同于默认徽章 12。
                                topBadges.take(5).forEach { SpecBadge(it, containerHeight = LuminaSize.BadgeHeightLarge, imageHeight = 13.dp) }
                            }
                        }
                        if (it0.isDolbyVision) {
                            Text(
                                "DV 原片可能触发电视切换显示模式",
                                color = TextSub,
                                fontSize = LuminaType.Label.fontSize,
                                modifier = Modifier.padding(top = LuminaSpacing.InlineTight),
                            )
                        }
                        Spacer(Modifier.height(LuminaSpacing.Compact))
                        it0.overview?.let {
                            Box(
                                Modifier.fillMaxWidth()
                                    .animateContentSize(animationSpec = tween(260))
                                    .focusRequester(overviewFocus)
                                    .focusProperties {
                                        up = FocusRequester.Cancel
                                        down = playFocus
                                    }
                                    .onFocusChanged { overviewFocused = it.isFocused }
                                    .background(
                                        if (overviewFocused) LuminaColors.SurfaceControlBackgroundSubtle else Color.Transparent,
                                        RoundedCornerShape(LuminaRadius.Md),
                                    )
                                    .clickable { overviewExpanded = !overviewExpanded }
                                    .focusable(),
                            ) {
                                Text(
                                    it, color = LuminaColors.TextOverview, fontSize = LuminaType.OverviewSmall.fontSize, lineHeight = LuminaType.OverviewSmall.lineHeight,
                                    maxLines = if (overviewExpanded) Int.MAX_VALUE else 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth().padding(end = LuminaSpacing.PageInset),
                                    style = androidx.compose.ui.text.TextStyle(shadow = Shadow(LuminaColors.TextShadow, Offset(1f, 2f), 6f)),
                                )
                                if (overviewFocused) {
                                    Text(
                                        if (overviewExpanded) "收起" else "展开",
                                        color = LuminaColors.TextOverview,
                                        fontSize = LuminaType.Label.fontSize,
                                        modifier = Modifier.align(Alignment.CenterEnd).padding(end = LuminaSpacing.Sm),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(LuminaSpacing.Panel))
                        val actionMeasurer = rememberTextMeasurer()
                        val actionDensity = LocalDensity.current
                        val playTextWidth = listOf("播放", "继续播放", "解析单集…").maxOf {
                            actionMeasurer.measure(it, style = LuminaType.ActionTitle.copy(fontWeight = FontWeight.Bold), maxLines = 1).size.width
                        }
                        val playWidth = with(actionDensity) {
                            maxOf(176.dp, playTextWidth.toDp() + LuminaSize.IconAction + LuminaSpacing.Inline + LuminaSpacing.Section * 2)
                        }
                        val fromStartWidth = with(actionDensity) {
                            maxOf(108.dp, actionMeasurer.measure("从头播放", style = LuminaType.Body, maxLines = 1).size.width.toDp() + LuminaSpacing.Md * 2)
                        }
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(LuminaSpacing.Sm)
                                .focusGroup().focusProperties {
                                up = if (it0.overview != null) overviewFocus else FocusRequester.Cancel
                            },
                        ) {
                            FocusSurface(
                                // Reserve the longest title before focus; large fonts can scroll the action row.
                                modifier = Modifier.height(LuminaSize.LargeControlHeight).width(playWidth)
                                    .actionNeighbors(DetailAction.Play)
                                    .onGloballyPositioned { playHintAnchor = it.boundsInRoot() }
                                    .semantics {
                                        contentDescription = detailPlayLabel(it0, playAction.resolving)
                                        stateDescription = detailPlayState(it0, playAction.resolving)
                                        role = Role.Button
                                    },
                                corner = LuminaRadius.DetailAction,
                                focusRequester = playFocus,
                                onFocused = { playButtonFocused = true },
                                onFocusChanged = { playButtonFocused = it },
                                onClick = {
                                    playAction.play(it0)
                                },
                            ) { focused ->
                                Row(
                                    Modifier.fillMaxSize().background(
                                        Brush.horizontalGradient(
                                            listOf(
                                                Accent.copy(alpha = if (focused) 1f else 0.9f),
                                                Accent2.copy(alpha = if (focused) 1f else 0.9f),
                                            )
                                        )
                                    ).padding(horizontal = LuminaSpacing.Section),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, null, tint = LuminaColors.TextOnAccent, modifier = Modifier.size(LuminaSize.IconAction))
                                    Spacer(Modifier.width(LuminaSpacing.Inline))
                                    Text(detailPlayLabel(it0, playAction.resolving), color = LuminaColors.TextOnAccent, fontSize = LuminaType.ActionTitle.fontSize, fontWeight = FontWeight.Bold,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.clearAndSetSemantics { })
                                }
                            }
                            if (it0.positionTicks > 0L) {
                                Spacer(Modifier.width(LuminaSpacing.Compact))
                                FocusSurface(
                                    modifier = Modifier.height(LuminaSize.LargeControlHeight).width(fromStartWidth)
                                        .actionNeighbors(DetailAction.FromStart),
                                    corner = LuminaRadius.DetailAction,
                                    focusRequester = playFromStartFocus,
                                    onClick = {
                                        playAction.play(it0, fromStart = true)
                                    },
                                ) { focused ->
                                    Box(
                                        Modifier.fillMaxSize()
                                            .background(if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceControlBackgroundEmphasis)
                                            .border(
                                                // M33C 保留 0.dp：无描边/无位移或计算下限的零值；不建立装饰性零令牌。
                                                if (focused) LuminaStroke.Thick else 0.dp,
                                                Color.White,
                                                RoundedCornerShape(LuminaRadius.DetailAction),
                                            ),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("从头播放", color = Color.White, fontSize = LuminaType.Body.fontSize)
                                    }
                                }
                            }
                            if (sources.isNotEmpty()) {
                                androidx.compose.runtime.DisposableEffect(id, client) {
                                    onDispose {
                                        sourceFocused = false
                                        sourceHintAnchor = null
                                    }
                                }
                                Spacer(Modifier.width(LuminaSpacing.Md))
                                val sourceLabel = detailVersionState(selectedSourceId != null, versionHint,
                                    detailSourceNotice(it0.type, sourceState)?.text?.takeIf { sourcesFailed })
                                FocusSurface(
                                    modifier = Modifier
                                        .height(LuminaSize.DetailActionSize)
                                        .width(LuminaSize.DetailActionSize)
                                        .actionNeighbors(DetailAction.Source)
                                        .onGloballyPositioned { sourceHintAnchor = it.boundsInRoot() }
                                        .semantics {
                                            contentDescription = "选择版本"
                                            stateDescription = sourceLabel
                                        },
                                    corner = LuminaRadius.DetailAction,
                                    focusRequester = sourceFocus,
                                    onFocusChanged = { sourceFocused = it },
                                    onClick = { showSourceMenu = true },
                                ) { focused ->
                                    Row(
                                        Modifier.fillMaxSize().background(
                                            if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceRaised
                                        ).padding(horizontal = LuminaSpacing.Md),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(Icons.Rounded.Layers, null, tint = TextMain, modifier = Modifier.size(LuminaSize.IconIntermediate))
                                    }
                                }
                            }
                            Spacer(Modifier.width(LuminaSpacing.Md))
                            // 收藏
                            FocusSurface(
                                modifier = Modifier
                                    .size(LuminaSize.DetailActionSize)
                                    .actionNeighbors(DetailAction.Favorite)
                                    .semantics {
                                        contentDescription = "收藏"
                                        stateDescription = when {
                                            favoriteAction.pending -> "正在更新收藏"
                                            isFav -> "已收藏"
                                            else -> "未收藏"
                                        }
                                        role = Role.Button
                                    },
                                corner = LuminaRadius.DetailAction,
                                focusRequester = favoriteFocus,
                                onClick = { toggleUserFlag(favoriteAction, favorite = true) },
                            ) { focused ->
                                Box(
                                    Modifier.fillMaxSize().background(
                                        if (isFav) Accent.copy(alpha = 0.85f) else if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceRaised
                                    ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (favoriteAction.pending) CircularProgressIndicator(Modifier.size(LuminaSize.SpinnerMd), color = TextMain, strokeWidth = LuminaStroke.Thick)
                                    else Icon(
                                        if (isFav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                        contentDescription = null,
                                        tint = if (isFav) LuminaColors.TextOnAccent else TextMain,
                                        modifier = Modifier.size(LuminaSize.IconMd),
                                    )
                                }
                            }
                            Spacer(Modifier.width(LuminaSpacing.Sm))
                            // 标记已看
                            FocusSurface(
                                modifier = Modifier
                                    .size(LuminaSize.DetailActionSize)
                                    .actionNeighbors(DetailAction.Played)
                                    .semantics {
                                        contentDescription = "标记已看"
                                        stateDescription = when {
                                            playedAction.pending -> "正在更新观看状态"
                                            isPlayed -> "已看"
                                            else -> "未看"
                                        }
                                        role = Role.Button
                                    },
                                corner = LuminaRadius.DetailAction,
                                focusRequester = playedFocus,
                                onClick = { toggleUserFlag(playedAction, favorite = false) },
                            ) { focused ->
                                Box(
                                    Modifier.fillMaxSize().background(
                                        if (isPlayed) Accent.copy(alpha = 0.85f) else if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceRaised
                                    ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (playedAction.pending) CircularProgressIndicator(Modifier.size(LuminaSize.SpinnerMd), color = TextMain, strokeWidth = LuminaStroke.Thick)
                                    else Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = if (isPlayed) LuminaColors.TextOnAccent else TextMain,
                                        modifier = Modifier.size(LuminaSize.IconMd),
                                    )
                                }
                            }
                            Spacer(Modifier.width(LuminaSpacing.Md))
                            FocusSurface(
                                Modifier.size(LuminaSize.DetailActionSize)
                                    .actionNeighbors(DetailAction.Settings)
                                    .focusProperties { right = FocusRequester.Cancel },
                                corner = LuminaRadius.DetailAction,
                                focusRequester = settingsFocus,
                                onClick = { showTrackSheet = true },
                            ) { focused ->
                                Box(
                                    Modifier.fillMaxSize().background(
                                        if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceRaised,
                                        RoundedCornerShape(LuminaRadius.DetailAction),
                                    ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Tune, contentDescription = "播放设置", tint = TextMain, modifier = Modifier.size(LuminaSize.IconMd))
                                }
                            }
                        }
                    }
                }

                if (seasons.isNotEmpty()) {
                    Spacer(Modifier.height(LuminaSpacing.Panel))
                    Text("季数与剧集", color = TextMain, fontSize = LuminaType.SectionTitle.fontSize, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(LuminaSpacing.Md))
                    LazyRow(modifier = Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact)) {
                        items(seasons, key = { it.id }) { s ->
                            val active = s.id == selectedSeason?.id
                            FocusSurface(
                                modifier = Modifier.height(LuminaSize.ChipHeight),
                                corner = LuminaRadius.CompactCapsule,
                                scaleTo = 1.06f,
                                onClick = {
                                    if (selectedSeason?.id != s.id) {
                                        selectSeason(id, s)
                                    } else if (episodeLoadError != null) {
                                        episodeLoadError = null
                                        episodeLoading = episodes.isEmpty()
                                        episodeReloadTick++
                                    }
                                },
                            ) { focused ->
                                Box(
                                    Modifier.fillMaxSize().background(
                                        if (active) LuminaColors.SurfaceSeasonSelected else if (focused) LuminaColors.SurfaceSeasonFocused else LuminaColors.SurfaceControlBackgroundSubtle
                                    ).padding(horizontal = LuminaSpacing.Lg),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        s.name,
                                        color = if (active) Accent else TextMain,
                                        fontSize = LuminaType.Label.fontSize,
                                    )
                                }
                            }
                        }
                    }
                } else if (it0?.type == "Series") {
                    Spacer(Modifier.height(LuminaSpacing.Panel))
                    when (seasonDirectory.status) {
                        SeasonDirectoryStatus.LOADING -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm),
                        ) {
                            CircularProgressIndicator(Modifier.size(LuminaSize.SpinnerSm), color = Accent, strokeWidth = LuminaStroke.Thick)
                            Text("季目录加载中", color = TextSub, fontSize = LuminaType.Label.fontSize)
                        }
                        SeasonDirectoryStatus.FAILURE -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact),
                        ) {
                            Text("季目录读取失败，请重试", color = TextSub, fontSize = LuminaType.Label.fontSize)
                            FocusSurface(
                                Modifier.height(LuminaSize.CompactButtonHeight).width(LuminaSize.RetryButtonWidth), corner = LuminaRadius.Control, scaleTo = 1.04f,
                                onClick = {
                                    seasonDirectory = beginSeasonDirectoryLoad()
                                    detailRetry++
                                },
                            ) { focused ->
                                Box(
                                    Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceRaised),
                                    contentAlignment = Alignment.Center,
                                ) { Text("重试", color = TextMain, fontSize = LuminaType.Label.fontSize) }
                            }
                        }
                        SeasonDirectoryStatus.EMPTY -> Text("暂无季目录", color = TextSub, fontSize = LuminaType.Label.fontSize)
                        SeasonDirectoryStatus.SUCCESS -> Unit
                    }
                }

                val sourceNotice = detailSourceNotice(item?.type, sourceState)
                if (sourceNotice != null) {
                    Spacer(Modifier.height(LuminaSpacing.Md))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact),
                    ) {
                        Text(
                            sourceNotice.text,
                            color = TextSub, fontSize = LuminaType.Label.fontSize,
                        )
                        if (sourceNotice.retryable) FocusSurface(
                            Modifier.height(LuminaSize.CompactButtonHeight).width(LuminaSize.RetryButtonWidth),
                            onFocusChanged = { sourceErrorFocused = it },
                            corner = LuminaRadius.Control, onClick = {
                                if (!sourcesLoading) {
                                    sourceRetryFocusPending = true
                                    sourceState = SourceLoadState.Loading(sources, sourceState.fetchedAt)
                                    sourcesRetry++
                                }
                            },
                        ) { focused ->
                            Box(
                                Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceRaised),
                                contentAlignment = Alignment.Center,
                            ) { Text("重试", color = TextMain, fontSize = LuminaType.Label.fontSize) }
                        }
                    }
                }

                if (episodeLoading) {
                    Row(
                        Modifier.padding(top = LuminaSpacing.Content),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm),
                    ) {
                        CircularProgressIndicator(Modifier.size(LuminaSize.SpinnerSm), color = Accent, strokeWidth = LuminaStroke.Thick)
                        Text("剧集加载中", color = TextSub, fontSize = LuminaType.Label.fontSize)
                    }
                }
                if (episodes.isNotEmpty()) {
                    Spacer(Modifier.height(LuminaSpacing.Content))
                    LazyRow(state = castRowState, modifier = Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Md)) {
                        items(episodes, key = { it.id }) { ep ->
                            EpisodeCard(ep, client?.imageUrl(ep, maxHeight = ImageSizes.THUMB_HEIGHT, maxWidth = ImageSizes.widthForHeight(ImageSizes.THUMB_HEIGHT, 200f / 112f))) { pickEpisode(ep) }
                        }
                    }
                }
                if (episodeLoadError != null) {
                    Row(
                        Modifier.padding(top = LuminaSpacing.Md),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact),
                    ) {
                        Text(episodeLoadError.orEmpty(), color = TextSub, fontSize = LuminaType.Label.fontSize)
                        FocusSurface(
                            Modifier.height(LuminaSize.CompactButtonHeight).width(LuminaSize.RetryButtonWidth), corner = LuminaRadius.Control, scaleTo = 1.04f,
                            onClick = {
                                episodeLoadError = null
                                episodeLoading = episodes.isEmpty()
                                episodeReloadTick++
                            },
                        ) { focused ->
                            Box(
                                Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocusedStrong else LuminaColors.SurfaceRaised),
                                contentAlignment = Alignment.Center,
                            ) { Text("重试", color = TextMain, fontSize = LuminaType.Label.fontSize) }
                        }
                    }
                } else if (!episodeLoading && episodes.isEmpty() && selectedSeason != null) {
                    Text("本季暂无剧集", color = TextSub, fontSize = LuminaType.Label.fontSize, modifier = Modifier.padding(top = LuminaSpacing.Md))
                }
                // Uses the same non-null snapshot as the poster.
                val cast = detailCastEntries(it0.people)
                if (cast.isNotEmpty()) {
                    Spacer(Modifier.height(LuminaSpacing.PanelLarge))
                    Text("演职人员", color = TextMain, fontSize = LuminaType.SectionTitle.fontSize, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(LuminaSpacing.Md))
                    LazyRow(modifier = Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Md)) {
                        items(cast, key = ::detailPersonKey) { person ->
                            PersonCard(person = person, imageUrl = client?.personImageUrl(person))
                        }
                    }
                }

                Spacer(Modifier.height(LuminaSpacing.Xxl))
                Text("相关推荐", color = TextMain, fontSize = LuminaType.SectionTitle.fontSize, fontWeight = FontWeight.Medium)
                Spacer(Modifier.height(LuminaSpacing.Md))
                if (similarLoading) {
                    Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Content)) {
                        repeat(4) {
                            // M33C 保留 190.dp：推荐海报骨架的一次性固定高度；不重新用宽高比推导。
                            Box(Modifier.width(LuminaSize.PosterWidth).height(190.dp).clip(RoundedCornerShape(LuminaRadius.Badge)).background(LuminaColors.SurfaceRaised))
                        }
                    }
                } else if (similar.isEmpty()) {
                    Text(
                        "暂无相关推荐",
                        color = TextSub, fontSize = LuminaType.Label.fontSize,
                        modifier = Modifier.padding(vertical = LuminaSpacing.Inline),
                    )
                } else {
                    LazyRow(
                        state = similarRowState,
                        modifier = Modifier.focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Content),
                    ) {
                        itemsIndexed(similar, key = { _, it -> it.id }) { index, related ->
                            val requestFocus = related.id == focusedRelatedId
                            PosterCard(
                                item = related,
                                imageUrl = client?.imageUrl(related, maxHeight = ImageSizes.POSTER_HEIGHT, maxWidth = ImageSizes.widthForHeight(ImageSizes.POSTER_HEIGHT, 2f / 3f)),
                                width = LuminaSize.PosterWidth,
                                focusScale = FocusScale.DENSE_GRID,
                                requestInitialFocus = requestFocus,
                                onFocused = { focusedRelatedId = related.id },
                                onClick = { playAction.invalidate(); onOpenDetail(related.id) },
                            )
                        }
                    }
                }

                val activeSource = sources.firstOrNull { it.id == selectedSourceId } ?: sources.firstOrNull()
                if (activeSource != null && hasMediaInfo(activeSource)) {
                    Spacer(Modifier.height(LuminaSpacing.Xxl))
                    MediaInfoSection(
                        source = activeSource,
                        expanded = mediaInfoExpanded,
                        onToggle = { mediaInfoExpanded = !mediaInfoExpanded },
                        hazeState = detailHazeState,
                    )
                }

                val providerIds = metadataItem?.providerIds.orEmpty()
                val resolvedLinks = resolvedExternalLinks
                // Both title fallbacks use the item snapshot guarded by the outer branch.
                val searchTitle = (metadataItem?.name ?: it0.seriesName?.takeIf(String::isNotBlank) ?: it0.name)
                    .takeIf(String::isNotBlank)
                    ?: sources.firstOrNull()?.name.orEmpty()
                val encodedTitle = URLEncoder.encode(searchTitle.ifBlank { "文件名" }, "UTF-8")
                val tmdbId = (providerIds["tmdb"] ?: resolvedLinks?.tmdbId)?.takeIf(String::isNotBlank)
                val imdbId = (providerIds["imdb"] ?: resolvedLinks?.imdbId)?.takeIf(String::isNotBlank)
                val mediaType = metadataItem?.type?.let(::tmdbMediaPath)
                val providerLinks = listOf(
                    "TMDB" to (tmdbId?.takeIf { mediaType != null }?.let { "https://www.themoviedb.org/$mediaType/$it" }
                        ?: "https://www.themoviedb.org/search?query=$encodedTitle"),
                    "IMDB" to (imdbId?.let { "https://www.imdb.com/title/$it/" }
                        ?: "https://www.imdb.com/find/?q=$encodedTitle"),
                    "ROTTEN TOMATOES" to "https://www.rottentomatoes.com/search?search=$encodedTitle",
                    "DOUBAN" to "https://search.douban.com/movie/subject_search?search_text=$encodedTitle",
                )
                if (providerLinks.isNotEmpty()) {
                    Spacer(Modifier.height(LuminaSpacing.Xxl))
                    Text("外部链接", color = TextMain, fontSize = LuminaType.SectionTitle.fontSize, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(LuminaSpacing.Md))
                    val uriHandler = LocalUriHandler.current
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).focusGroup(),
                        horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm),
                    ) {
                        providerLinks.forEachIndexed { index, (label, uri) ->
                            val brandResource = when (index) {
                                0 -> R.drawable.link_brand_tmdb
                                1 -> R.drawable.link_brand_imdb
                                2 -> R.drawable.link_brand_rt
                                else -> R.drawable.link_brand_douban
                            }
                            // M33C 保留 8.dp：TMDB 品牌图专用高度；保留不同品牌比例校正。
                            // M33C 保留 12.dp：其他品牌图专用高度；保留不同品牌比例校正。
                            val brandHeight = if (index == 0) 8.dp else 12.dp
                            FocusGlassSurface(
                                Modifier.height(LuminaSize.ChipHeight).then(
                                    if (index == 3) Modifier.focusProperties { right = androidx.compose.ui.focus.FocusRequester.Cancel }
                                    else Modifier
                                ),
                                corner = LuminaRadius.Control,
                                normalFill = LuminaColors.SurfaceControlBackgroundSubtle,
                                onClick = { catchingRequest { uriHandler.openUri(uri) } },
                            ) { focused ->
                                Row(
                                    Modifier.padding(horizontal = LuminaSpacing.Md),
                                    horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val brandPainter = painterResource(brandResource)
                                    Image(
                                        painter = brandPainter,
                                        contentDescription = null,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.height(brandHeight)
                                            .then(if (index == 0) Modifier.aspectRatio(190.24f / 81.52f) else Modifier.aspectRatio(1f))
                                            .graphicsLayer { alpha = if (focused) 1f else 0.85f },
                                    )
                                    Text(label, color = if (focused) Color.White else LuminaColors.TextEmphasis, fontSize = LuminaType.Label.fontSize, fontWeight = FontWeight.Medium, letterSpacing = 0.96.sp)
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(LuminaSpacing.Section))
                    }
                }
            }
        }

        if (showTrackSheet && it0 != null) {
            // it0 is immutable and smart-cast by the sheet guard.
            val currentItem = it0
            val activeSource = trackSource
            var versionRowFocused by remember { mutableStateOf(false) }
            val summary = remember(activeSource, sourcesLoading) {
                if (sourcesLoading) null else detailVersionHintSummary(activeSource)
            }
            TrackSheet(
                onDismiss = { showTrackSheet = false },
                versionSummary = summary,
                versionFocused = versionRowFocused && !showSourceMenu && !sourceMenuFromSettings &&
                    !showSettingsPicker && !showEpisodeSourceMenu && previewActive,
            ) { versionAnchor ->
                GlassPanel(Modifier.fillMaxWidth(), corner = LuminaRadius.Md) {
                    Column(Modifier.padding(LuminaSpacing.Inline)) {
                        SettingRow("版本", selectedSourceLabel, enabled = sources.isNotEmpty(),
                            modifier = versionAnchor,
                            focusRequester = versionRowFocus,
                            onFocusChanged = { versionRowFocused = it },
                        ) {
                            sourceMenuFromSettings = true
                            showSourceMenu = true
                        }
                        val audioTracks = activeSource?.streams.orEmpty().filter { it.type == "Audio" }
                        SettingRow("音频", audioTracks.firstOrNull { it.index == selectedAudioIndex }?.let(::audioLabel)
                            ?: audioTracks.firstOrNull()?.let(::audioLabel) ?: "默认", enabled = audioTracks.size > 1) {
                            if (audioTracks.isNotEmpty()) {
                                pickerTitle = "选择音频"
                                pickerOptions = audioTracks.map { it.index.toString() to audioLabel(it) }
                                pickerCurrentKey = (selectedAudioIndex ?: audioTracks.firstOrNull()?.index)?.toString()
                                pickerAction = { key ->
                                    selectedAudioIndex = key.toIntOrNull()
                                    key.toIntOrNull()?.let { AppRuntime.prefs?.rememberAudioTrack(currentItem.id, it, activeSource) }
                                }
                                showSettingsPicker = true
                            }
                        }
                        val subtitleTracks = activeSource?.streams.orEmpty().filter { it.type == "Text" || it.type == "Subtitle" }
                        SettingRow("字幕", if (selectedSubtitleKey == "-1") "关闭" else subtitleTracks.firstOrNull { subtitleKey(it) == selectedSubtitleKey }?.language ?: subtitleTracks.firstOrNull()?.language ?: "默认", enabled = subtitleTracks.isNotEmpty()) {
                            pickerTitle = "选择字幕"
                            pickerOptions = listOf("auto" to "自动", "-1" to "关闭") + subtitleTracks.map { subtitleKey(it) to (it.language ?: "未知语言") }
                            pickerCurrentKey = selectedSubtitleKey
                            pickerAction = { key ->
                                selectedSubtitleKey = key
                                AppRuntime.prefs?.rememberSubtitleTrack(currentItem.id, when (key) {
                                    "-1" -> "off"; "auto" -> "auto"; else -> "track:emby:$key"
                                }, activeSource)
                            }
                            showSettingsPicker = true
                        }
                    }
                }
            }
        }

        if (showSettingsPicker) {
            PickerDialog(
                title = pickerTitle,
                options = pickerOptions,
                currentKey = pickerCurrentKey,
                onPick = { key ->
                    pickerAction(key)
                    showSettingsPicker = false
                },
                onClose = { showSettingsPicker = false },
            )
        }

        // 单集版本选择
        if (showEpisodeSourceMenu && episodeTarget != null && episodeSourceTicket != null) {
            // Safe: this synchronous composition reads one snapshot; the guard checked both values.
            val ep = episodeTarget!!
            // The same snapshot/guard also guarantees the ticket until it is captured here.
            val ticket = episodeSourceTicket!!
            SourceMenu(
                sources = episodeSources,
                sourcesLoading = episodeSourcesLoading,
                currentSourceId = AppRuntime.prefs?.lastSourceFor(ep.id)?.takeIf { selected -> episodeSources.any { it.id == selected } },
                engine = AppRuntime.prefs?.playerEngine ?: "media3",
                title = "选择版本 · ${ep.name}",
                onPick = { sid ->
                    if (episodeSourceGate.accepts(ticket) && pageActive.get() && AppRuntime.client === client && episodeTarget?.id == ep.id) {
                        playAction.invalidate()
                        closeEpisodeSourceMenu(ticket)
                        AppRuntime.prefs?.rememberSource(ep.id, sid.takeIf { it.isNotBlank() })
                        if (sid.isBlank()) onPlay(ep) else onPlayWithSource(ep, sid)
                    }
                },
                onClose = { closeEpisodeSourceMenu(ticket) },
            )
        }

        // 版本选择菜单
        if (showSourceMenu) {
            SourceMenu(
                sources = sources,
                sourcesLoading = sourcesLoading,
                currentSourceId = selectedSourceId,
                engine = AppRuntime.prefs?.playerEngine ?: "media3",
                onPick = { sid ->
                    selectSource(sid)
                    showSourceMenu = false
                },
                onClose = { showSourceMenu = false },
                onUpFromFirst = if (sourceMenuFromSettings) ({ showSourceMenu = false }) else null,
            )
        }
        val modalOpen = showSourceMenu || showTrackSheet || showSettingsPicker || showEpisodeSourceMenu
        val resumeHint = detailResumeHint(it0)
        DetailHintOverlay(versionHint, sourceHintAnchor,
            detailHintVisible(sourceFocused && sources.isNotEmpty(), versionHint, playAction.resolving,
                previewActive && pageActive.get(), modalOpen, loading || sourcesLoading, sourceHintAnchor != null))
        DetailHintOverlay(resumeHint, playHintAnchor,
            detailHintVisible(playButtonFocused, resumeHint, playAction.resolving,
                previewActive && pageActive.get(), modalOpen, loading || sourcesLoading, playHintAnchor != null))
    }
}

@Composable
private fun PersonCard(person: MediaPerson, imageUrl: String?) {
    val personImageSize = LuminaSize.CastAvatarSize
    var focused by remember { mutableStateOf(false) }
    val scale = animateFloatAsState(
        targetValue = if (focused) 1.08f else 1f,
        animationSpec = if (focused) enterSpring() else exitTween(),
        label = "personFocus",
    )
    Column(
        Modifier.width(LuminaSize.PersonCardWidth).tvFocusTarget()
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .onFocusChanged { focused = it.isFocused }
            .focusable(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      Box(Modifier.fillMaxWidth().background(if (focused) LuminaColors.SurfaceCastFocused else Color.Transparent, RoundedCornerShape(LuminaRadius.Sm)).padding(LuminaSpacing.Inline)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(personImageSize).clip(CircleShape)
                    .background(LuminaColors.SurfaceRaised).then(if (focused) Modifier.border(LuminaStroke.Thick, Accent, CircleShape) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                if (imageUrl != null) {
                    AsyncImage(rememberSizedMediaImage(imageUrl, personImageSize, personImageSize), placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                        contentDescription = person.name, contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(CircleShape))
                } else {
                    Text(person.name.take(1), color = Accent, fontSize = LuminaType.Display.fontSize, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(LuminaSpacing.Notice))
            Text(person.name, color = Color.White.copy(alpha = 0.9f), fontSize = LuminaType.Label.fontSize, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(person.role ?: person.type ?: "演职人员", color = Color.White.copy(alpha = 0.6f), fontSize = LuminaType.Body.fontSize, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
      }
    }
}

/** 多版本选择弹层。 */
@Composable
private fun SourceMenu(
    sources: List<MediaSource>,
    sourcesLoading: Boolean,
    currentSourceId: String?,
    engine: String,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
    title: String = "选择版本",
    onUpFromFirst: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var audioCaps by remember(context) {
        mutableStateOf(catchingRequest { detect(context) }.getOrDefault(AudioCapabilities(emptyMap())))
    }
    androidx.compose.runtime.DisposableEffect(context) {
        val monitor = AudioRouteMonitor(context) { audioCaps = it }
        monitor.register()
        onDispose { monitor.unregister() }
    }
    val options = sources.withIndex()
        .sortedWith(compareBy<IndexedValue<MediaSource>> { sourceHint(it.value, engine, audioCaps).priority }.thenBy { it.index })
        .map { (_, source) ->
            val hint = sourceHint(source, engine, audioCaps)
            source.id to (source.displayLabel + (hint.label?.let { "  ·  $it" } ?: ""))
        }
    PickerDialog(title, listOf("" to "自动选择") + options, currentSourceId.orEmpty(), onPick, onClose,
        loading = sourcesLoading, onUpFromFirst = onUpFromFirst)
}

@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
private fun PickerDialog(
    title: String,
    options: List<Pair<String, String>>,
    currentKey: String?,
    onPick: (String) -> Unit,
    onClose: () -> Unit,
    loading: Boolean = false,
    onUpFromFirst: (() -> Unit)? = null,
) {
    val entries = options.distinctBy { it.first }
    val requesters = remember { mutableMapOf<String, FocusRequester>() }
    val entryFocuses = entries.map { (id, _) -> requesters.getOrPut(id) { FocusRequester() } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val initialKey = entries.firstOrNull()?.first
        LaunchedEffect(initialKey) {
            withFrameNanos { }
            initialKey?.let { requesters.getValue(it).requestTvFocus() }
        }
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().background(LuminaColors.BackgroundDialogScrim)
                .pointerInput(onClose) { detectTapGestures { onClose() } })
            val panelVisible = remember { MutableTransitionState(false).apply { targetState = true } }
            AnimatedVisibility(
                visibleState = panelVisible,
                modifier = Modifier.widthIn(max = LuminaSize.DialogMaxWidth).fillMaxWidth(0.9f).heightIn(max = maxHeight * 0.8f),
                enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.96f),
                // The caller removes the Dialog immediately; preserve its existing focus-return timing.
                exit = ExitTransition.None,
            ) {
                // M33C 保留 22.dp：保留 M30 调用参数，包括其中的圆角字面量。
                GlassPanel(Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }.liquidGlass(shape = RoundedCornerShape(22.dp)), corner = LuminaRadius.Dialog, fillColor = Color.Transparent) {
                    Column(Modifier.padding(LuminaSpacing.PanelLarge)) {
                        Text(title, color = TextMain, fontSize = LuminaType.Title.fontSize, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(LuminaSpacing.Content))
                        if (loading) Text("正在读取列表…", color = TextSub, fontSize = LuminaType.Label.fontSize)
                        else if (options.isEmpty()) Text("没有可选项", color = TextSub, fontSize = LuminaType.Label.fontSize)
                        Column(
                            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).focusGroup(),
                            verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Inline),
                        ) {
                            entries.forEachIndexed { index, (id, label) ->
                                key(id) {
                                    FocusSurface(
                                        modifier = Modifier.fillMaxWidth().height(LuminaSize.ActionHeight)
                                            .focusRequester(entryFocuses[index])
                                            .onPreviewKeyEvent { event ->
                                                if (index == 0 && onUpFromFirst != null && event.key == Key.DirectionUp) {
                                                    if (event.type == KeyEventType.KeyDown) onUpFromFirst()
                                                    true
                                                } else false
                                            }
                                            .focusProperties {
                                                up = pickerNeighbor(index, -1, entries.size)?.let(entryFocuses::get) ?: FocusRequester.Cancel
                                                down = pickerNeighbor(index, 1, entries.size)?.let(entryFocuses::get) ?: FocusRequester.Cancel
                                                left = FocusRequester.Cancel
                                                right = FocusRequester.Cancel
                                            },
                                        corner = LuminaRadius.Md, scaleTo = 1f, onClick = { onPick(id) },
                                    ) { focused ->
                                        Row(Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceControlBackgroundSubtle, RoundedCornerShape(LuminaRadius.Md)).padding(horizontal = LuminaSpacing.Content), verticalAlignment = Alignment.CenterVertically) {
                                            Icon(if (id == currentKey) Icons.Rounded.CheckCircle else Icons.Rounded.Layers, null, tint = if (id == currentKey) Accent else TextSub, modifier = Modifier.size(LuminaSize.IconSm))
                                            Spacer(Modifier.width(LuminaSpacing.Compact))
                                            Text(label, color = TextMain, fontSize = LuminaType.BodySmall.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(
    label: String, value: String, enabled: Boolean = true,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    onClick: () -> Unit,
) {
    FocusSurface(modifier.fillMaxWidth().height(LuminaSize.LargeControlHeight), corner = LuminaRadius.Control, scaleTo = 1f, enabled = enabled, onClick = onClick,
        focusRequester = focusRequester, onFocusChanged = onFocusChanged) { focused ->
        Row(Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceControlBackgroundSubtle, RoundedCornerShape(LuminaRadius.Control)).padding(horizontal = LuminaSpacing.Content), verticalAlignment = Alignment.CenterVertically) {
            Text("$label：$value", color = if (enabled) TextMain else TextSub.copy(alpha = 0.65f), fontSize = LuminaType.BodySmall.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text("›", color = if (enabled) Accent else TextSub.copy(alpha = 0.5f), fontSize = LuminaType.Heading.fontSize)
        }
    }
}

private enum class MediaBadge { AtmosDolbyVision, DolbyVision, Hdr10Plus, Hdr10, Hdr, DolbyAtmos, DtsX, DtsHd, TrueHd, Imax, FourK, FullHd, Hd720, Surround71, Surround51 }

private fun hasMediaInfo(source: MediaSource): Boolean = source.name.isNotBlank() ||
    !source.container.isNullOrBlank() || source.size > 0 || (source.bitrate ?: 0) > 0 ||
    !source.resolution.isNullOrBlank() || source.streams.any {
        it.type.equals("Video", true)
    }

@Composable
private fun MediaInfoSection(source: MediaSource, expanded: Boolean, onToggle: () -> Unit, hazeState: HazeState) {
    val video = source.streams.firstOrNull { it.type.equals("Video", true) }
    val fileRows = listOfNotNull(
        source.name.takeIf(String::isNotBlank)?.let { "文件名" to it },
        source.container?.takeIf(String::isNotBlank)?.uppercase()?.let { "容器" to it },
        source.size.takeIf { it > 0 }?.let { "大小" to formatMediaSize(it) },
        source.bitrate?.takeIf { it > 0 }?.let { "总码率" to formatBitrate(it) },
    )
    val videoRows = listOfNotNull(
        videoResolution(source, video)?.let { "分辨率" to it },
        video?.frameRate?.takeIf { it > 0 }?.let { "帧率" to formatFrameRate(it) },
    )
    val videoBadges = video?.let { videoBadges(it, source.audioStreams.firstOrNull()) }.orEmpty()
    val summaryBadges = videoBadges.take(4)
    val technicalSummary = listOfNotNull(
        source.container?.takeIf(String::isNotBlank)?.uppercase(),
        source.size.takeIf { it > 0 }?.let(::formatMediaSize),
        videoResolution(source, video),
    ).joinToString(" · ")
    val hasCards = fileRows.isNotEmpty() || videoRows.isNotEmpty() || videoBadges.isNotEmpty()
    if (!hasCards) return

    BackHandler(enabled = expanded) { onToggle() }
    var hasFocus by remember { mutableStateOf(false) }

    FrostPanel(Modifier.fillMaxWidth().height(LuminaSize.LargeControlHeight), hazeState = hazeState, corner = LuminaRadius.Md, strong = false) {
      Box(
        Modifier.fillMaxSize()
            .clip(RoundedCornerShape(LuminaRadius.Md))
            .background(if (hasFocus) GlassStrong else Glass)
            .border(if (hasFocus) LuminaStroke.Thin else LuminaStroke.Hairline, if (hasFocus) Accent else GlassLine, RoundedCornerShape(LuminaRadius.Md))
            .onFocusChanged { hasFocus = it.hasFocus }
            .clickable(onClick = onToggle),
      ) {
        Row(
            Modifier.fillMaxSize().padding(horizontal = LuminaSpacing.Content),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("媒体信息", color = TextMain, fontSize = LuminaType.SectionTitle.fontSize, fontWeight = FontWeight.Bold, maxLines = 1)
            Spacer(Modifier.width(LuminaSpacing.Md))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Inline), verticalAlignment = Alignment.CenterVertically) {
                summaryBadges.forEach { SpecBadge(it) }
                if (summaryBadges.isEmpty()) {
                    if (technicalSummary.isNotBlank()) Text(technicalSummary, color = if (hasFocus) TextMain.copy(alpha = 0.92f) else TextSub, fontSize = LuminaType.Label.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(if (expanded) "收起" else "展开", color = TextSub, fontSize = LuminaType.Body.fontSize)
            Spacer(Modifier.width(LuminaSpacing.Inline))
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = if (hasFocus) Accent else TextSub, modifier = Modifier.size(LuminaSize.IconIntermediate))
        }
      }
    }

    AnimatedVisibility(
        visible = expanded,
        enter = expandVertically(tween(180)) + fadeIn(tween(180)),
        exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = LuminaSpacing.Compact)) {
            // M33C 保留 600.dp：媒体信息双栏响应式断点；不是间距或组件尺寸。
            val twoColumns = maxWidth >= 600.dp
            if (twoColumns) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact)) {
                    if (fileRows.isNotEmpty()) MediaGlassCard("文件", Icons.Rounded.InsertDriveFile, "" + fileRows.size + " 项", Modifier.weight(1f)) { DetailRows(fileRows) }
                    if (videoRows.isNotEmpty() || videoBadges.isNotEmpty()) MediaGlassCard("视频", Icons.Rounded.Movie, video?.let { "1 条" }, Modifier.weight(1f)) { VideoCardContent(videoBadges, videoRows) }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact)) {
                    if (fileRows.isNotEmpty()) MediaGlassCard("文件", Icons.Rounded.InsertDriveFile, "" + fileRows.size + " 项", Modifier.fillMaxWidth()) { DetailRows(fileRows) }
                    if (videoRows.isNotEmpty() || videoBadges.isNotEmpty()) MediaGlassCard("视频", Icons.Rounded.Movie, video?.let { "1 条" }, Modifier.fillMaxWidth()) { VideoCardContent(videoBadges, videoRows) }
                }
            }
        }
    }
}

@Composable
private fun FocusGlassSurface(
    modifier: Modifier,
    corner: androidx.compose.ui.unit.Dp,
    normalFill: Color = LuminaColors.SurfaceSubtle,
    onClick: () -> Unit,
    content: @Composable (Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val inputModeManager = LocalInputModeManager.current
    val showHighlight = focused && inputModeManager.inputMode == InputMode.Keyboard
    val scale = animateFloatAsState(
        targetValue = if (showHighlight) 1.01f else 1f,
        animationSpec = if (showHighlight) enterSpring() else exitTween(),
        label = "mediaInfoFocus",
    )
    Box(
        modifier.tvFocusTarget().graphicsLayer { scaleX = scale.value; scaleY = scale.value }
            .clip(RoundedCornerShape(corner))
            .background(if (showHighlight) LuminaColors.SurfaceControlHighlightSubtle else normalFill)
            .border(if (showHighlight) LuminaStroke.Medium else LuminaStroke.Thin, if (showHighlight) ThemeRuntime.glassEdgeStrong else ThemeRuntime.glassEdge, RoundedCornerShape(corner))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content(showHighlight) }
}

@Composable
private fun MediaGlassCard(title: String, icon: ImageVector, count: String?, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(LuminaRadius.Card)).background(LuminaColors.SurfaceSubtle).border(LuminaStroke.Thin, LuminaColors.BorderMediaCard, RoundedCornerShape(LuminaRadius.Card)).focusGroup()) {
        Box(Modifier.fillMaxWidth().height(LuminaStroke.Thin).background(LuminaColors.BorderEdgeHighlight))
        Column(Modifier.fillMaxWidth().padding(LuminaSpacing.Content)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(LuminaSize.MediaInfoIconBox).clip(RoundedCornerShape(LuminaRadius.Badge)).background(LuminaColors.SurfaceControlBackgroundSubtle), contentAlignment = Alignment.Center) {
                    // M33C 保留 13.dp：媒体信息卡内小图标的专用尺寸微调。
                    Icon(icon, null, tint = LuminaColors.TextEmphasis, modifier = Modifier.size(13.dp))
                }
                Spacer(Modifier.width(LuminaSpacing.Sm))
                Text(title, color = LuminaColors.TextPrimary, fontSize = LuminaType.BodySmall.fontSize, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                count?.let { Text(it, color = LuminaColors.TextMuted, fontSize = LuminaType.Label.fontSize) }
            }
            Spacer(Modifier.height(LuminaSpacing.Compact))
            content()
        }
    }
}

@Composable
private fun DetailRows(rows: List<Pair<String, String>>) {
    Column {
        rows.forEachIndexed { index, (label, value) ->
            Row(Modifier.fillMaxWidth().height(LuminaSize.MediaInfoRowHeight), verticalAlignment = Alignment.CenterVertically) {
                // M33C 保留 72.dp：媒体信息键名列的一次性对齐宽度。
                Text(label, color = LuminaColors.TextTertiary, fontSize = LuminaType.Body.fontSize, modifier = Modifier.width(72.dp))
                Text(value, color = LuminaColors.TextPrimary, fontSize = LuminaType.BodySmall.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            if (index < rows.lastIndex) {
                Box(Modifier.fillMaxWidth().padding(horizontal = LuminaSpacing.Md).height(LuminaStroke.Hairline).background(GlassLine))
            }
        }
    }
}

@Composable
private fun VideoCardContent(badges: List<MediaBadge>, rows: List<Pair<String, String>>) {
    if (badges.isNotEmpty()) {
        Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Inline), verticalAlignment = Alignment.CenterVertically) { badges.forEach { SpecBadge(it) } }
        if (rows.isNotEmpty()) Spacer(Modifier.height(LuminaSpacing.Sm))
    }
    DetailRows(rows)
}

@Composable
private fun SpecBadge(badge: MediaBadge, containerHeight: androidx.compose.ui.unit.Dp = LuminaSize.BadgeHeight, imageHeight: androidx.compose.ui.unit.Dp = LuminaSize.BadgeImageHeight) {
    val resource = when (badge) {
        MediaBadge.AtmosDolbyVision -> R.drawable.badge_wm_atmos_dv
        MediaBadge.DolbyVision -> R.drawable.badge_wm_dv
        MediaBadge.Hdr10Plus -> R.drawable.badge_wm_hdr10plus
        MediaBadge.Hdr10 -> R.drawable.badge_wm_hdr10
        MediaBadge.Hdr -> R.drawable.badge_wm_hdr
        MediaBadge.DolbyAtmos -> R.drawable.badge_wm_atmos
        MediaBadge.DtsX -> R.drawable.badge_wm_dtsx
        MediaBadge.DtsHd -> R.drawable.badge_wm_dtshdma
        MediaBadge.TrueHd -> R.drawable.badge_wm_truehd
        MediaBadge.Imax -> R.drawable.badge_wm_imax
        MediaBadge.FourK -> R.drawable.badge_wm_4k
        MediaBadge.FullHd -> R.drawable.badge_wm_1080p
        MediaBadge.Hd720 -> R.drawable.badge_wm_720p
        MediaBadge.Surround71 -> R.drawable.badge_wm_71
        MediaBadge.Surround51 -> R.drawable.badge_wm_51
    }
    val painter = painterResource(resource)
    Box(Modifier.height(containerHeight).clip(RoundedCornerShape(LuminaRadius.Xs)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = LuminaSpacing.InlineTight), contentAlignment = Alignment.Center) {
        Image(painter, contentDescription = badge.name, contentScale = ContentScale.Fit,
            modifier = Modifier.height(imageHeight).aspectRatio(painter.intrinsicSize.width / painter.intrinsicSize.height))
    }
}

private fun tagBadges(tags: List<String>): List<MediaBadge> = tags.mapNotNull { tag ->
    when (normalizeMediaTag(tag)) {
        "DOLBYVISIONATMOS", "ATMOSDOLBYVISION", "DVATMOS" -> MediaBadge.AtmosDolbyVision
        "DOLBYVISION", "DV", "DOVI" -> MediaBadge.DolbyVision
        "HDR10PLUS" -> MediaBadge.Hdr10Plus
        "HDR10" -> MediaBadge.Hdr10
        "HDR" -> MediaBadge.Hdr
        "DOLBYATMOS", "ATMOS" -> MediaBadge.DolbyAtmos
        "DTSX" -> MediaBadge.DtsX
        "DTSHD", "DTSHDMA" -> MediaBadge.DtsHd
        "TRUEHD" -> MediaBadge.TrueHd
        "IMAX" -> MediaBadge.Imax
        "4K", "UHD", "2160P" -> MediaBadge.FourK
        "1080P", "FULLHD", "FHD" -> MediaBadge.FullHd
        "720P", "HD720" -> MediaBadge.Hd720
        "71", "SURROUND71" -> MediaBadge.Surround71
        "51", "SURROUND51" -> MediaBadge.Surround51
        else -> null
    }
}.distinct()

internal fun detailTrackSource(
    sources: List<MediaSource>, selectedSourceId: String?, strategy: SourceStrategy,
): MediaSource? {
    if (sources.isEmpty()) return null
    sources.firstOrNull { !selectedSourceId.isNullOrBlank() && it.id == selectedSourceId }?.let { return it }
    val options = sources.mapIndexed { index, source -> source.toSourceOption(index) }
    return sources[chooseSource(options, strategy).index]
}

private val resolutionOnly = Regex("""(?i)(?:\d{1,2}K|\d{3,4}p|\d{2,5}×\d{2,5}|\d{2,5}px 宽)""")

internal fun compactVersionSummary(source: MediaSource?): String? {
    if (source == null) return null
    val video = source.streams.firstOrNull { it.type.equals("Video", true) }
    val resolution = (mediaResolutionLabel(video?.width, video?.height) ?: source.resolution)
        ?.substringBefore(" · ")?.trim()?.takeIf(resolutionOnly::matches)?.replace('P', 'p')
    val badges = video?.let { videoBadges(it, null) }.orEmpty()
    val range = when {
        MediaBadge.DolbyVision in badges || MediaBadge.AtmosDolbyVision in badges -> "Dolby Vision"
        MediaBadge.Hdr10Plus in badges -> "HDR10+"
        MediaBadge.Hdr10 in badges -> "HDR10"
        else -> null
    }
    return listOfNotNull(resolution, range).joinToString(" · ").ifBlank { null }
}

internal fun detailVideoRange(stream: MediaStream): String? {
    val badges = videoBadges(stream, null)
    return when {
        MediaBadge.DolbyVision in badges || MediaBadge.AtmosDolbyVision in badges -> "Dolby Vision"
        MediaBadge.Hdr10Plus in badges -> "HDR10+"
        MediaBadge.Hdr10 in badges -> "HDR10"
        else -> null
    }
}

private fun videoBadges(stream: MediaStream, audio: MediaStream?): List<MediaBadge> = buildList {
    val range = normalizeMediaTag(stream.videoRangeType)
    val profile = normalizeMediaTag(stream.profile)
    val display = normalizeMediaTag(stream.displayTitle)
    val title = normalizeMediaTag(stream.title)
    val rangeIsDolbyVision = range in setOf(
        "DV", "DOVI", "DOVIWITHHDR10", "DOVIWITHHDR10PLUS", "DOVIWITHHLG", "DOVIWITHSDR",
        "DOVIWITH", "DOVIWITHHDR10PLUS", "DOLBYVISION", "DOVIINVALID",
    ) || range.startsWith("DOVI")
    val profileIsDolbyVision = stream.dvProfile?.let { it > 0 } == true ||
        profile.contains("DVHE") || profile.contains("DVH1") || profile.contains("DVPROFILE") || profile.contains("DOLBYVISION")
    val displayIsDolbyVision = display.contains("DOLBYVISION") || display.contains("DOVI") ||
        title.contains("DOLBYVISION") || title.contains("DOVI")
    val isDolbyVision = rangeIsDolbyVision || profileIsDolbyVision || displayIsDolbyVision
    val audioTags = normalizeMediaTag(listOfNotNull(audio?.title, audio?.displayTitle, audio?.codec, audio?.profile).joinToString(" "))
    val videoTags = normalizeMediaTag(listOfNotNull(stream.title, stream.displayTitle, stream.codec).joinToString(" "))
    val hdrTags = listOf(range, profile, display, title).joinToString(" ")
    val isAtmos = audioTags.contains("ATMOS") || videoTags.contains("ATMOS")
    when {
        isAtmos && isDolbyVision -> add(MediaBadge.AtmosDolbyVision)
        isDolbyVision -> add(MediaBadge.DolbyVision)
        "HDR10PLUS" in hdrTags -> add(MediaBadge.Hdr10Plus)
        "HDR10" in hdrTags -> add(MediaBadge.Hdr10)
        "HDR" in hdrTags -> add(MediaBadge.Hdr)
    }
    when {
        isAtmos && isDolbyVision -> Unit
        isAtmos -> add(MediaBadge.DolbyAtmos)
        audioTags.contains("DTSX") -> add(MediaBadge.DtsX)
        audioTags.contains("DTSHDMA") -> add(MediaBadge.DtsHd)
        audioTags.contains("TRUEHD") -> add(MediaBadge.TrueHd)
    }
    if (videoTags.contains("IMAX")) add(MediaBadge.Imax)
    val rasterLabel = com.lumina.tv.data.mediaResolutionLabel(stream.width, stream.height)
    when {
        rasterLabel?.startsWith("4K") == true -> add(MediaBadge.FourK)
        rasterLabel == "1080P" -> add(MediaBadge.FullHd)
        rasterLabel == "720P" -> add(MediaBadge.Hd720)
    }
    when (audio?.channels) {
        8 -> add(MediaBadge.Surround71)
        6 -> add(MediaBadge.Surround51)
    }
}

private fun normalizeMediaTag(value: String?): String = value.orEmpty()
    .uppercase().replace("HDR10+", "HDR10PLUS")
    .filter(Char::isLetterOrDigit)

private fun videoResolution(source: MediaSource, stream: MediaStream?): String? = when {
    stream?.width != null && stream.height != null -> "${stream.width} × ${stream.height}"
    else -> source.resolution?.takeIf(String::isNotBlank)
}

private fun formatFrameRate(frameRate: Double): String {
    val number = if (frameRate % 1.0 == 0.0) frameRate.toInt().toString() else "%.3f".format(frameRate).trimEnd('0').trimEnd('.')
    return "$number fps"
}

private fun channelLabel(channels: Int?): String? = when (channels) { 6 -> "5.1"; 8 -> "7.1"; else -> null }

private fun audioLabel(stream: com.lumina.tv.data.MediaStream): String =
    listOfNotNull(stream.language ?: "未知语言", stream.codec, stream.channels?.let { "${it}ch" }).joinToString(" ")

private fun subtitleKey(stream: com.lumina.tv.data.MediaStream): String = "${stream.index}"

private fun formatBitrate(bitsPerSecond: Long): String = when {
    bitsPerSecond >= 1_000_000 -> "%.1f Mbps".format(bitsPerSecond / 1_000_000.0)
    bitsPerSecond >= 1_000 -> "%.0f kbps".format(bitsPerSecond / 1_000.0)
    else -> "$bitsPerSecond bps"
}

private fun formatMediaSize(bytes: Long): String = when {
    bytes >= 1_073_741_824 -> "%.1f GB".format(bytes / 1_073_741_824.0)
    bytes >= 1_048_576 -> "%.0f MB".format(bytes / 1_048_576.0)
    else -> "%.0f KB".format(bytes / 1_024.0)
}

@Composable
private fun TrackSheet(
    onDismiss: () -> Unit,
    versionSummary: String?,
    versionFocused: Boolean,
    content: @Composable (Modifier) -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(LuminaColors.BackgroundDialogScrim), contentAlignment = Alignment.Center) {
            var anchor by remember { mutableStateOf<Rect?>(null) }
            var panel by remember { mutableStateOf<Rect?>(null) }
            val density = LocalDensity.current
            val textMeasurer = rememberTextMeasurer()
            val textSize = versionSummary?.let { textMeasurer.measure(it, style = LuminaType.Body, maxLines = 1).size }
            val safeWidth = (maxWidth - TvSafeArea.Horizontal * 2).coerceAtLeast(0.dp)
            val safeHeight = (maxHeight - TvSafeArea.Vertical * 2).coerceAtLeast(0.dp)
            val summaryWidth = with(density) {
                val occupied = panel?.let { it.inflate((anchor?.width ?: it.width) * 0.04f) }
                val sideWidth = occupied?.let {
                    maxOf(it.left - TvSafeArea.Horizontal.toPx(), constraints.maxWidth - TvSafeArea.Horizontal.toPx() - it.right) - LuminaSpacing.Md.toPx()
                }?.coerceAtLeast(0f)?.toDp() ?: 0.dp
                minOf((textSize?.width ?: 0).toDp() + LuminaSpacing.Md * 2, safeWidth * 0.4f, sideWidth)
            }
            val summaryHeight = with(density) {
                (textSize?.height ?: 0).toDp() + LuminaSpacing.Sm * 2
            }
            // Panel measurement never depends on focus or summary length. Only use free side space.
            val sheetWidth = minOf(LuminaSize.DialogMaxWidth, safeWidth)
            Column(
                Modifier.width(sheetWidth).heightIn(max = safeHeight).padding(LuminaSpacing.Xxl)
                    .onGloballyPositioned { panel = it.boundsInRoot() }
                    // M33C 保留 20.dp：阴影/模糊效果参数不属于本单四类；原样保留。
                    .shadow(20.dp, RoundedCornerShape(LuminaRadius.Xl))
                    .clip(RoundedCornerShape(LuminaRadius.Xl))
                    // M33C 保留 20.dp：保留 M30 调用参数，包括其中的圆角字面量。
                    .liquidGlass(shape = RoundedCornerShape(20.dp))
                    .padding(LuminaSpacing.Panel).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact),
            ) {
                Text("播放设置", color = TextMain, fontSize = LuminaType.Title.fontSize, fontWeight = FontWeight.SemiBold)
                content(Modifier.onGloballyPositioned { anchor = it.boundsInRoot() })
                Spacer(Modifier.height(LuminaSpacing.Xxs))
                FocusSurface(Modifier.fillMaxWidth().height(LuminaSize.MenuRowHeight), corner = LuminaRadius.Dialog, requestFocus = true, onClick = onDismiss) { focused ->
                    Box(Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceControlBackgroundSubtle, RoundedCornerShape(LuminaRadius.Dialog)), contentAlignment = Alignment.Center) {
                        Text("完成", color = TextMain, fontSize = LuminaType.BodySmall.fontSize)
                    }
                }
            }
            val row = anchor
            val occupied = panel
            if (row != null && occupied != null && versionSummary != null && summaryWidth >= 48.dp && summaryHeight > 0.dp) {
                val position = with(density) {
                    versionSummarySideOffset(
                        row, occupied, constraints.maxWidth, constraints.maxHeight,
                        summaryWidth.roundToPx(), summaryHeight.roundToPx(),
                        TvSafeArea.Horizontal.roundToPx(), TvSafeArea.Vertical.roundToPx(),
                        LuminaSpacing.Md.roundToPx(),
                    )
                }
                if (position != null) key(versionSummary) { VersionSummaryOverlay(
                    versionSummary, versionFocused,
                    Modifier.align(AbsoluteAlignment.TopLeft).absoluteOffset { position }.size(summaryWidth, summaryHeight),
                ) }
            }
        }
    }
}

internal fun versionSummaryOffset(
    row: Rect, screenWidth: Int, screenHeight: Int, width: Int, height: Int,
    safeX: Int, safeY: Int, gap: Int,
): IntOffset = IntOffset(
    (row.right.roundToInt() + gap).coerceIn(safeX, (screenWidth - safeX - width).coerceAtLeast(safeX)),
    (row.center.y - height / 2f).roundToInt().coerceIn(safeY, (screenHeight - safeY - height).coerceAtLeast(safeY)),
)

@Composable
private fun VersionSummaryOverlay(summary: String, visible: Boolean, modifier: Modifier) {
    val distance = with(LocalDensity.current) { LuminaSpacing.Compact.roundToPx() }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier.clearAndSetSemantics { },
        enter = fadeIn(tween(180, easing = LinearOutSlowInEasing)) +
            slideInHorizontally(tween(180, easing = LinearOutSlowInEasing)) { -distance },
        exit = fadeOut(tween(120)),
    ) {
        GlassPanel(Modifier.fillMaxSize(), corner = LuminaRadius.Sm) {
            Text(
                if (visible) summary else "", modifier = Modifier.align(Alignment.Center).padding(horizontal = LuminaSpacing.Md),
                style = LuminaType.Body, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun Poster(item: MediaItem, url: String?, width: Dp) {
    Box(
        Modifier
            .width(width)
            .height(width * 1.5f)
            .clip(RoundedCornerShape(LuminaRadius.Poster))
            .background(LuminaColors.SurfaceRaised)
    ) {
        AsyncImage(
            model = rememberSizedMediaImage(url, width, width * 1.5f, requestHeight = ImageSizes.POSTER_HEIGHT), placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
            contentDescription = item.name,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun EpisodeCard(ep: MediaItem, url: String?, onClick: () -> Unit) {
    val imageWidth = LuminaSize.EpisodeImageWidth
    val imageHeight = LuminaSize.EpisodeImageHeight
    FocusSurface(modifier = Modifier.width(imageWidth), corner = LuminaRadius.Control, scaleTo = 1.05f, onClick = onClick) { focused ->
        Column {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(imageHeight)
                    .clip(RoundedCornerShape(LuminaRadius.Control))
                    .background(LuminaColors.SurfaceRaised)
            ) {
                AsyncImage(
                    model = rememberSizedMediaImage(url, imageWidth, imageHeight, requestHeight = ImageSizes.THUMB_HEIGHT), placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                    contentDescription = ep.name,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                )
                if (ep.positionTicks > 0) {
                    val progress = ep.runtimeTicks?.takeIf { it > 0L }
                        ?.let { (ep.positionTicks.toFloat() / it).coerceIn(0f, 1f) } ?: 0.45f
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress).height(LuminaSize.EpisodeProgressHeight).background(Accent))
                }
                val episodeNumber = ep.indexNumber
                if (episodeNumber != null) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(LuminaSpacing.Inline)
                            .clip(RoundedCornerShape(LuminaRadius.Badge)).background(Color.Black.copy(alpha = 0.55f))
                            .padding(horizontal = LuminaSpacing.Inline, vertical = LuminaSpacing.Xxs),
                    ) {
                        Text("第 ${episodeNumber} 集", color = Color.White.copy(alpha = 0.9f), fontSize = LuminaType.Label.fontSize, maxLines = 1)
                    }
                }
                ep.runtimeTicks?.takeIf { it > 0L }?.let { ticks ->
                    val totalMinutes = ticks / 600_000_000L
                    val duration = if (totalMinutes >= 60) "${totalMinutes / 60}:${(totalMinutes % 60).toString().padStart(2, '0')}" else "${totalMinutes} 分钟"
                    Text(
                        duration,
                        modifier = Modifier.align(Alignment.BottomEnd).padding(LuminaSpacing.Inline)
                            .clip(RoundedCornerShape(LuminaRadius.Xs)).background(Color.Black.copy(alpha = 0.55f)).padding(horizontal = LuminaSpacing.InlineTight, vertical = LuminaSpacing.Xxs),
                        color = Color.White.copy(alpha = 0.7f), fontSize = LuminaType.Label.fontSize, maxLines = 1,
                    )
                }
            }
            if (ep.indexNumber == null) {
                Spacer(Modifier.height(LuminaSpacing.Inline))
                Text(
                    ep.name, color = TextMain.copy(alpha = if (focused) 1f else 0.9f),
                    fontSize = LuminaType.Label.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
