package com.lumina.tv.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import com.lumina.tv.data.MediaItem
import com.lumina.tv.diag.PageLog

/** Bounded account-local exposure history. Merely selecting or preloading a candidate never writes it. */
internal class HeroExposureHistory(private val maxAccounts: Int = 8, private val maxItems: Int = 12) {
    init { require(maxAccounts > 0 && maxItems > 0) }
    private val accounts = LinkedHashMap<String, MutableList<String>>()
    @Synchronized fun snapshot(account: String?): Set<String> = accounts[account]?.toSet().orEmpty()
    @Synchronized fun record(account: String, itemId: String) {
        if (account.isBlank() || itemId.isBlank()) return
        val recent = accounts.remove(account) ?: mutableListOf()
        recent.remove(itemId)
        recent.add(itemId)
        while (recent.size > maxItems) recent.removeAt(0)
        accounts[account] = recent
        while (accounts.size > maxAccounts) accounts.remove(accounts.keys.first())
    }
}

internal fun heroHourContext(nowMs: Long): Long = Math.floorDiv(nowMs, 3_600_000L)

@Composable
internal fun rememberScopedHomeHeroItems(
    account: String?, hour: Long,
    latest: List<MediaItem>, movies: List<MediaItem>, series: List<MediaItem>, favorites: List<MediaItem>,
    unavailableIds: Set<String>, history: HeroExposureHistory,
): List<MediaItem> = key(account, hour) {
    rememberHomeHeroItems(latest, movies, series, favorites, unavailableIds) { pool, recent, size ->
        pickHeroItems(pool, recent, size, seed = hour xor (account.orEmpty().hashCode().toLong() shl 32),
            shownIds = history.snapshot(account))
    }
}

/** All measurements are pixels; the area ratio is unchanged by display density. */
internal fun heroViewportVisible(width: Float, height: Float, visibleWidth: Float, visibleHeight: Float): Boolean =
    width > 0f && height > 0f && visibleWidth > 0f && visibleHeight > 0f &&
        visibleWidth.coerceAtMost(width) * visibleHeight.coerceAtMost(height) >= width * height * 0.5f

/** Invoked after drawContent, with the owning (possibly transitioning) bitmap, never from selection. */
internal class HeroExposureTracker {
    private var lastRecorded: Pair<String, String>? = null
    fun onDraw(account: String?, layer: HeroImageLayer?, active: Boolean, foreground: Boolean,
        viewportVisible: Boolean, imageReady: Boolean, onVisible: (String, String) -> Unit) {
        val current = if (!account.isNullOrBlank() && layer != null && active && foreground && viewportVisible && imageReady)
            account to layer.itemId else null
        if (current != null && current != lastRecorded) onVisible(current.first, current.second)
        lastRecorded = current
    }
}

internal data class HeroImageLayer(val itemId: String, val imageUrl: String)

internal fun heroDisplayLayer(
    bottom: HeroImageLayer?,
    top: HeroImageLayer?,
    topLoaded: Boolean,
    pastWipeMidpoint: Boolean,
): HeroImageLayer? = top?.takeIf { topLoaded && pastWipeMidpoint } ?: bottom

/** Weighted sampling without replacement, deterministic for a seed and independent of input order. */
internal fun pickHeroItems(pool: List<MediaItem>, recentIds: Set<String>, size: Int = HomeHeroSpec.COUNT,
    seed: Long = heroHourContext(System.currentTimeMillis()), shownIds: Set<String> = emptySet()): List<MediaItem> {
    if (pool.isEmpty() || size <= 0) return emptyList()
    fun score(item: MediaItem): Double {
        var s = 0.0
        if (!item.logoTag.isNullOrBlank()) s += 2.0
        if (item.positionTicks > 0 && !item.played) s += 3.0
        if (item.id in recentIds) s += 2.0
        if (item.id in shownIds) s -= 4.0
        if (item.played) s -= 2.0
        val minutes = (item.runtimeTicks ?: 0L) / 600_000_000L
        if (minutes in 1..59) s -= 3.0
        val rating = (item.communityRating ?: item.rating ?: 0.0).takeIf { it.isFinite() } ?: 0.0
        return s + (rating / 3.0).coerceIn(0.0, 3.0)
    }
    val candidates = eligibleHomeHeroItems(pool)
        .sortedWith(compareByDescending<MediaItem> { score(it) }.thenBy { it.id }).take(40)
    val random = java.util.Random(seed)
    val remaining = candidates.toMutableList()
    val picked = mutableListOf<MediaItem>()
    while (picked.size < size && remaining.isNotEmpty()) {
        val previousGenre = picked.lastOrNull()?.genres?.firstOrNull()?.trim()?.lowercase(java.util.Locale.ROOT)
        val weights = remaining.map { candidate ->
            val genre = candidate.genres.firstOrNull()?.trim()?.lowercase(java.util.Locale.ROOT)
            val diversity = if (!previousGenre.isNullOrBlank() && genre == previousGenre) 0.35 else 1.0
            kotlin.math.exp(score(candidate) / 3.0) * diversity
        }
        val draw = random.nextDouble() * weights.sum()
        var cumulative = 0.0
        val next = weights.indexOfFirst { weight -> cumulative += weight; draw < cumulative }
            .takeIf { it >= 0 } ?: remaining.lastIndex
        picked += remaining.removeAt(next)
    }
    PageLog.add("heroPool candidates=${pool.size} ranked=${candidates.size} excluded=${(pool.size - picked.size).coerceAtLeast(0)} top3=${picked.take(3).joinToString(",") { it.id }}")
    return picked
}

