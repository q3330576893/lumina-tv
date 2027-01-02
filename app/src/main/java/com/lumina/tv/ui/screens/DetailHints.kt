package com.lumina.tv.ui.screens

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.MediaSource
import com.lumina.tv.data.mediaResolutionLabel
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

private val hintResolution = Regex("""(?i)(?:\d{1,2}K|\d{3,4}p|\d{2,5}×\d{2,5}|\d{2,5}px 宽)""")
private val hintContainers = setOf("MKV", "MP4", "M4V", "WEBM", "AVI", "MOV", "TS", "M2TS")

/** Technical metadata only: never fall back to a source name, filename or URL. */
internal fun detailVersionHintSummary(source: MediaSource?): String? {
    source ?: return null
    val video = source.streams.firstOrNull { it.type.equals("Video", true) }
    val raster = mediaResolutionLabel(video?.width, video?.height)
    val resolution = (if (raster != null) raster.substringBefore(" · ") else source.resolution)
        ?.trim()?.takeIf(hintResolution::matches)?.replace('P', 'p')
    val range = video?.let(::detailVideoRange)
    val bitrate = formatVersionBitrate(video?.bitRate?.takeIf { it > 0 } ?: source.bitrate)
    return listOfNotNull(resolution, range, bitrate).joinToString(" · ").ifBlank {
        source.container?.trim()?.uppercase(Locale.ROOT)?.takeIf { it in hintContainers }.orEmpty()
    }.ifBlank { null }
}

internal fun formatVersionBitrate(bitsPerSecond: Long?): String? {
    if (bitsPerSecond == null || bitsPerSecond <= 0) return null
    val value = BigDecimal.valueOf(bitsPerSecond)
    return when {
        bitsPerSecond >= 1_000_000L -> String.format(Locale.ROOT, "%s Mbps",
            value.divide(BigDecimal.valueOf(1_000_000L), 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString())
        bitsPerSecond >= 1_000L -> String.format(Locale.ROOT, "%s kbps",
            value.divide(BigDecimal.valueOf(1_000L), 0, RoundingMode.HALF_UP).toPlainString())
        else -> "$bitsPerSecond bps"
    }
}

/** Both inputs are 100 ns ticks; validate before subtracting to avoid Long overflow. */
internal fun detailRemainingTime(runtimeTicks: Long?, positionTicks: Long): String? {
    if (runtimeTicks == null || runtimeTicks <= 0 || positionTicks <= 0 || positionTicks >= runtimeTicks) return null
    val minutes = (runtimeTicks - positionTicks) / 600_000_000L
    return when {
        minutes == 0L -> "不足 1 分钟"
        minutes < 60 -> "还剩 ${minutes}min"
        minutes % 60 == 0L -> "还剩 ${minutes / 60}h"
        else -> "还剩 ${minutes / 60}h ${minutes % 60}min"
    }
}

internal fun detailResumeHint(item: MediaItem?): String? = item
    ?.takeIf { it.type in setOf("Movie", "Episode") && !it.isMissing }
    ?.let { detailRemainingTime(it.runtimeTicks, it.positionTicks) }

internal fun detailPlayLabel(item: MediaItem?, resolving: Boolean): String = when {
    resolving -> "解析单集…"
    item != null && item.type in setOf("Movie", "Episode") && !item.isMissing && item.positionTicks > 0 -> "继续播放"
    else -> "播放"
}

internal fun detailPlayState(item: MediaItem?, resolving: Boolean): String = when {
    resolving -> "正在解析单集"
    item == null || item.isMissing || item.type !in setOf("Movie", "Episode", "Series") -> "暂不可播放"
    else -> listOfNotNull("可播放", detailResumeHint(item)).joinToString(" · ")
}

internal fun detailVersionState(manual: Boolean, summary: String?, staleNotice: String?): String =
    listOfNotNull(if (manual) "手选" else "自动", summary, staleNotice).joinToString(" · ")

internal fun detailHintVisible(
    focused: Boolean, summary: String?, resolving: Boolean, active: Boolean,
    modalOpen: Boolean, loading: Boolean, anchorValid: Boolean,
): Boolean = focused && !summary.isNullOrBlank() && !resolving && active && !modalOpen && !loading && anchorValid

internal enum class DetailAction { Play, FromStart, Source, Favorite, Played, Settings }

internal fun detailActionOrder(fromStart: Boolean, source: Boolean): List<DetailAction> = buildList {
    add(DetailAction.Play)
    if (fromStart) add(DetailAction.FromStart)
    if (source) add(DetailAction.Source)
    add(DetailAction.Favorite)
    add(DetailAction.Played)
    add(DetailAction.Settings)
}

/** Bounds are in the overlay's coordinates, in pixels. Keep clear of the focus scale envelope. */
internal fun detailHintOffset(
    anchor: Rect, screenWidth: Int, screenHeight: Int, width: Int, height: Int,
    safeX: Int, safeY: Int, gap: Int,
): IntOffset? {
    if (!listOf(anchor.left, anchor.top, anchor.right, anchor.bottom).all { it.isFinite() } ||
        anchor.width <= 0 || anchor.height <= 0 || width <= 0 || height <= 0 || safeX < 0 || safeY < 0 || gap < 0) return null
    val right = screenWidth.toFloat() - safeX
    val bottom = screenHeight.toFloat() - safeY
    if (width > right - safeX || height > bottom - safeY ||
        anchor.left < 0 || anchor.top < 0 || anchor.right > screenWidth || anchor.bottom > screenHeight) return null
    val envelope = anchor.inflate(maxOf(anchor.width, anchor.height) * 0.04f)
    val above = floor(envelope.top - gap - height).toInt()
    val below = ceil(envelope.bottom + gap).toInt()
    val y = when {
        above >= safeY && above + height <= bottom -> above
        below >= safeY && below + height <= bottom -> below
        else -> return null
    }
    return IntOffset((anchor.center.x - width / 2f).roundToInt().coerceIn(safeX, (right - width).toInt()), y)
}

/** A side hint must clear the entire settings panel, including its focus scale envelope. */
internal fun versionSummarySideOffset(
    row: Rect, panel: Rect, screenWidth: Int, screenHeight: Int, width: Int, height: Int,
    safeX: Int, safeY: Int, gap: Int,
): IntOffset? {
    if (!listOf(row.left, row.top, row.right, row.bottom, panel.left, panel.top, panel.right, panel.bottom).all { it.isFinite() } ||
        row.width <= 0 || row.height <= 0 || panel.width <= 0 || panel.height <= 0 ||
        width <= 0 || height <= 0 || safeX < 0 || safeY < 0 || gap < 0 ||
        width > screenWidth.toLong() - safeX * 2L || height > screenHeight.toLong() - safeY * 2L) return null
    val occupied = panel.inflate(maxOf(row.width, row.height) * 0.04f)
    val sideAnchor = Rect(row.left, row.top, ceil(maxOf(row.right, occupied.right)), row.bottom)
    val preferred = versionSummaryOffset(sideAnchor, screenWidth, screenHeight, width, height, safeX, safeY, gap)
    if (preferred.x >= occupied.right + gap) return preferred
    val left = floor(occupied.left - gap - width).toInt()
    return if (left >= safeX && left.toLong() + width <= screenWidth.toLong() - safeX) IntOffset(left, preferred.y) else null
}
