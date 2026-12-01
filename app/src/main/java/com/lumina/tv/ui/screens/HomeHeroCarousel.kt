package com.lumina.tv.ui.screens

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.WideImageCandidate
import com.lumina.tv.ui.components.MediaImageSize
import com.lumina.tv.ui.components.sizedMediaImageUrl
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Home-only policy; no playback state or shared data/cache policy is changed here. */
internal object HomeHeroSpec {
    const val COUNT = 24
    const val THUMB_WIDTH = 152f
    const val THUMB_HEIGHT = 85.5f
    const val GAP = 16f
    const val VISIBLE_COUNT = 5.5f
    const val CORNER = 12f
    const val BORDER = 3f
    const val SELECTED_SCALE = 1.04f
    const val CROSSFADE_MS = 600
    const val AUTO_MS = 8_000L
    const val MANUAL_PAUSE_MS = 30_000L

    /** Width is the measured content viewport, after the page's safe insets. */
    fun forWidth(availableWidth: Dp): HomeRowLayout {
        val visible = when {
            availableWidth < 840.dp -> 4.5f
            availableWidth >= 1120.dp -> 6.5f
            else -> VISIBLE_COUNT
        }
        val gaps = (kotlin.math.ceil(visible).toInt() - 1) * GAP
        val fit = ((availableWidth.value - gaps - 8f) / visible).coerceAtLeast(1f)
        val scale = when (visible) {
            4.5f -> (fit / THUMB_WIDTH).coerceAtMost(1f)
            6.5f -> (fit / THUMB_WIDTH).coerceAtMost(1.25f)
            // B 方案：安全区压缩可用宽度时按比例收缩，保住 5.5 张的节奏；
            // 下限 0.90 防止极端窄屏把卡片压得过小。
            else -> (fit / THUMB_WIDTH).coerceIn(0.90f, 1f)
        }
        return HomeRowLayout(THUMB_WIDTH.dp * scale, visible, scale)
    }
}

internal data class HomeRowLayout(val cardWidth: Dp, val visibleCount: Float, val scale: Float) {
    val cardHeight: Dp get() = cardWidth * 9f / 16f
    val rowWidth: Dp get() = homeHeroRowWidth(cardWidth.value, visibleCount = visibleCount).dp
    // The 5.5-card scale belongs to Hero thumbnails; other horizontal rows keep their base width.
    fun rowCardWidth(base: Dp): Dp = when (visibleCount) {
        4.5f, 6.5f -> base * scale
        else -> base
    }
}

/** Five full cards, five gaps, then half of card six. Padding for focus overflow is separate. */
internal fun homeHeroRowWidth(
    cardWidth: Float = HomeHeroSpec.THUMB_WIDTH,
    gap: Float = HomeHeroSpec.GAP,
    visibleCount: Float = HomeHeroSpec.VISIBLE_COUNT,
): Float = cardWidth * visibleCount + gap * (kotlin.math.ceil(visibleCount).toInt() - 1)

internal data class HomeHeroLists(val recommendations: List<MediaItem>, val continueWatching: List<MediaItem>)

internal fun homeHeroLists(latest: List<MediaItem>, resume: List<MediaItem>): HomeHeroLists = HomeHeroLists(
    recommendations = latest.filter { it.id.isNotBlank() }.distinctBy { it.id }.take(HomeHeroSpec.COUNT),
    continueWatching = resume,
)

internal fun homeHeroSelectedIndex(index: Int, count: Int): Int = index.coerceIn(0, (count - 1).coerceAtLeast(0))

internal fun homeHeroNextIndex(index: Int, count: Int): Int =
    if (count <= 1) 0 else (homeHeroSelectedIndex(index, count) + 1) % count

internal fun homeHeroAutoAllowed(removeAnimations: Boolean, lowMemory: Boolean, count: Int): Boolean =
    !removeAnimations && !lowMemory && count > 1

internal data class HomeHeroTiming(val nextAtMs: Long) {
    fun remainingMs(nowMs: Long): Long = (nextAtMs - nowMs).coerceAtLeast(0L)
    fun afterManual(nowMs: Long) = HomeHeroTiming(nowMs + HomeHeroSpec.MANUAL_PAUSE_MS)
    fun afterAutomatic(nowMs: Long) = HomeHeroTiming(nowMs + HomeHeroSpec.AUTO_MS)
    fun onForeground(nowMs: Long) = HomeHeroTiming(maxOf(nextAtMs, nowMs + HomeHeroSpec.AUTO_MS))
}

/** Minimal Latest responses are enriched through the batched, read-only Items endpoint. */
internal fun homeHeroMetadata(item: MediaItem, detail: MediaItem?): MediaItem {
    if (detail == null || detail.id != item.id) return item
    return item.copy(
        overview = detail.overview?.takeIf(String::isNotBlank) ?: item.overview,
        year = detail.year ?: item.year,
        genres = detail.genres.ifEmpty { item.genres },
        communityRating = detail.communityRating ?: item.communityRating,
        imageTag = detail.imageTag?.takeIf(String::isNotBlank) ?: item.imageTag,
        backdropTag = detail.backdropTag?.takeIf(String::isNotBlank) ?: item.backdropTag,
        backdropTags = detail.backdropTags.ifEmpty { item.backdropTags },
        parentBackdropItemId = detail.parentBackdropItemId ?: item.parentBackdropItemId,
        parentBackdropTags = detail.parentBackdropTags.ifEmpty { item.parentBackdropTags },
        logoTag = detail.logoTag?.takeIf(String::isNotBlank) ?: item.logoTag,
    )
}

/** Missing Backdrop tags go straight to Primary, including servers that omit Primary tags. */
internal fun homeHeroImageCandidates(client: EmbyClient, item: MediaItem, maxWidth: Int, maxHeight: Int = maxWidth): List<WideImageCandidate> = buildList {
    val tags = item.backdropTags.toMutableMap()
    item.backdropTag?.takeIf(String::isNotBlank)?.let { tags.putIfAbsent(0, it) }
    tags.toSortedMap().forEach { (index, tag) ->
        if (index >= 0 && tag.isNotBlank()) {
            client.backdropUrl(item.id, index, tag, maxWidth, 80)?.let { url ->
                add(WideImageCandidate(requireNotNull(sizedMediaImageUrl(url, MediaImageSize(maxWidth, maxHeight))), "emby"))
            }
        }
    }
    val primary = client.imageUrl(item, maxHeight = maxHeight, maxWidth = maxWidth)
        ?: client.libraryPrimaryImageUrl(item.id, maxHeight = maxHeight, maxWidth = maxWidth)
    add(WideImageCandidate(primary, "poster"))
}.distinctBy { it.url }

/** Only publish a successfully decoded frame; a failed replacement cannot erase the old frame. */
internal suspend fun <T : Any> loadHomeHeroImage(
    candidates: List<WideImageCandidate>,
    load: suspend (WideImageCandidate) -> T?,
): Pair<WideImageCandidate, T>? {
    for (candidate in candidates) {
        load(candidate)?.let { return candidate to it }
    }
    return null
}
