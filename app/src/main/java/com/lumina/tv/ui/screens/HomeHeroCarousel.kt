package com.lumina.tv.ui.screens

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.ImageSizes
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.WideImageCandidate
import com.lumina.tv.ui.components.MediaImageSize
import com.lumina.tv.ui.components.sizedMediaImageUrl
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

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
    const val CROSSFADE_MS = 120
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
            // Keep the middle tier at 152dp; the viewport determines the visible fraction.
            else -> 1f
        }
        return HomeRowLayout(THUMB_WIDTH.dp * scale, visible, scale)
    }
}

internal data class HomeRowLayout(val cardWidth: Dp, val visibleCount: Float, val scale: Float) {
    val cardHeight: Dp get() = cardWidth * 9f / 16f
    val rowWidth: Dp get() = homeHeroRowWidth(cardWidth.value, visibleCount = visibleCount).dp
    // The middle tier keeps base widths for both Hero thumbnails and other horizontal rows.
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

private fun MediaItem.homeHeroBackdropTags(): Map<Int, String> =
    backdropTags.filterTo(sortedMapOf()) { (index, tag) -> index >= 0 && tag.isNotBlank() }.apply {
        backdropTag?.takeIf(String::isNotBlank)?.let { putIfAbsent(0, it) }
    }

internal fun eligibleHomeHeroItems(items: List<MediaItem>): List<MediaItem> =
    items.filter { it.id.isNotBlank() && it.homeHeroBackdropTags().isNotEmpty() }.distinctBy { it.id }

internal fun homeHeroLists(latest: List<MediaItem>, resume: List<MediaItem>): HomeHeroLists = HomeHeroLists(
    recommendations = eligibleHomeHeroItems(latest).take(HomeHeroSpec.COUNT),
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

/** Use the measured pixels at 1:1 on HD screens. Scale both axes together on larger TVs. */
internal fun homeHeroImageSize(display: MediaImageSize): MediaImageSize {
    val scale = minOf(
        ImageSizes.HERO_MAX_WIDTH.toFloat() / display.width,
        ImageSizes.HERO_MAX_HEIGHT.toFloat() / display.height,
    )
    if (scale >= 1f) return display
    return MediaImageSize(
        (display.width * scale).roundToInt().coerceAtLeast(1),
        (display.height * scale).roundToInt().coerceAtLeast(1),
    )
}

/** Only try tagged horizontal artwork, in server index order, for both Hero and its thumbnails. */
internal fun homeHeroImageCandidates(client: EmbyClient, item: MediaItem, maxWidth: Int, maxHeight: Int): List<WideImageCandidate> {
    val size = MediaImageSize(maxWidth, maxHeight)
    return item.homeHeroBackdropTags().mapNotNull { (index, tag) ->
        val url = client.backdropUrl(item.id, index, tag, maxWidth, quality = 90)
        sizedMediaImageUrl(url, size)?.let { WideImageCandidate(it, "emby") }
    }
}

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
