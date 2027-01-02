package com.lumina.tv

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntOffset
import com.lumina.tv.data.*
import com.lumina.tv.ui.screens.*
import java.io.File
import java.util.Locale

object DetailVersionHintChecks {
    fun run() {
        summaries()
        bitrates()
        remaining()
        geometry()
        visibilityAndSemantics()
        wiring()
        println("S-3 PASS: safe technical summaries, decimal bitrate, floor remaining time, safe overlays, focus order and passive focus wiring")
    }

    private val video = MediaStream(0, "Video", "hevc", null, null, true, false, null)
    private fun source(stream: MediaStream? = video) = MediaSource("id", "secret movie.mkv?token=secret", null,
        true, true, listOfNotNull(stream))

    private fun summaries() {
        val rasters = listOf(
            Triple(3840, 2160, "4K"), Triple(3840, 1600, "4K"), Triple(4096, 2160, "4K"),
            Triple(1920, 1080, "1080p"), Triple(1280, 720, "720p"), Triple(1920, 800, "1920×800"),
            Triple(7680, 4320, "7680×4320"), Triple(3840, null, "3840px 宽"), Triple(null, 2160, "2160p"),
        )
        for ((w, h, label) in rasters) check(detailVersionHintSummary(source(video.copy(width = w, height = h))) == label)
        check(detailVersionHintSummary(source(video.copy(width = 0, height = -1))) == null)
        check(detailVersionHintSummary(source().copy(resolution = "1080P")) == "1080p")
        for (bad in listOf("hidden title 2GB", "1080p · signed-url", "https://secret", "4K movie", "2160P.mkv")) {
            check(detailVersionHintSummary(source().copy(resolution = bad)) == null)
        }
        check(detailVersionHintSummary(source(video.copy(width = 1920, height = 1080)).copy(resolution = "bad")) == "1080p")
        check(detailVersionHintSummary(source(null).copy(resolution = "4K")) == "4K")
        val hdr = source(video.copy(width = 3840, height = 1600, bitRate = 68_000_000))
        check(detailVersionHintSummary(hdr) == "4K · 68 Mbps")
        for ((range, expected) in listOf("DV" to "Dolby Vision", "DoViWithHDR10Plus" to "Dolby Vision",
            "HDR10+" to "HDR10+", "HDR10Plus" to "HDR10+", "HDR10" to "HDR10", "SDR" to null, "HLG" to null)) {
            check(detailVersionHintSummary(hdr.copy(streams = listOf(hdr.streams.single().copy(videoRangeType = range)))) ==
                listOfNotNull("4K", expected, "68 Mbps").joinToString(" · "))
        }
        check(detailVersionHintSummary(source(video.copy(videoRangeType = "HDR10+", dvProfile = 8))) == "Dolby Vision")
        check(detailVersionHintSummary(source(video.copy(displayTitle = "Dolby Vision HDR10+"))) == "Dolby Vision")
        check(detailVersionHintSummary(source(video.copy(videoRangeType = "HDR10"))) == "HDR10")
        check(detailVersionHintSummary(source(video.copy(bitRate = 800_000)).copy(bitrate = 68_000_000)) == "800 kbps")
        check(detailVersionHintSummary(source(video.copy(width = 1920, height = 1080, bitRate = 1_200_000))) == "1080p · 1.2 Mbps")
        for (rate in listOf(null, 0L, -1L)) check(detailVersionHintSummary(source(video.copy(bitRate = rate)).copy(bitrate = 68_000_000)) == "68 Mbps")
        check(detailVersionHintSummary(source(null).copy(bitrate = 1_200_000, container = "mkv")) == "1.2 Mbps")
        check(detailVersionHintSummary(source(null).copy(container = " mkv ")) == "MKV")
        check(detailVersionHintSummary(source(null).copy(container = "mp4")) == "MP4")
        for (bad in listOf("https://host/movie", "movie.mkv", "MKV · name", "arbitrary", "")) {
            check(detailVersionHintSummary(source(null).copy(container = bad)) == null)
        }
        check(detailVersionHintSummary(source()) == null && detailVersionHintSummary(null) == null)
        val hd = source(video.copy(width = 1920, height = 1080)).copy(id = "hd")
        val dv = hdr.copy(id = "dv", streams = listOf(hdr.streams.single().copy(videoRangeType = "DV")))
        val strategy = SourceStrategy(dynamicRange = DynamicRangePref.DOLBY_VISION)
        check(detailVersionHintSummary(detailTrackSource(listOf(hd, dv), null, strategy)) == "4K · Dolby Vision · 68 Mbps")
        check(detailVersionHintSummary(detailTrackSource(listOf(hd, dv), hd.id, strategy)) == "1080p")
    }

    private fun bitrates() {
        val cases = listOf(null to null, 0L to null, -1L to null, Long.MIN_VALUE to null,
            999L to "999 bps", 1_000L to "1 kbps", 1_499L to "1 kbps", 1_500L to "2 kbps",
            800_000L to "800 kbps", 999_999L to "1000 kbps", 1_000_000L to "1 Mbps",
            1_200_000L to "1.2 Mbps", 1_250_000L to "1.3 Mbps", 68_000_000L to "68 Mbps",
            Long.MAX_VALUE to "9223372036854.8 Mbps")
        val original = Locale.getDefault()
        try {
            for (locale in listOf(Locale.ROOT, Locale.GERMANY, Locale.FRANCE, Locale.forLanguageTag("tr-TR"), Locale.forLanguageTag("ar-EG"))) {
                Locale.setDefault(locale)
                for ((input, expected) in cases) check(formatVersionBitrate(input) == expected) { "bitrate $input $locale" }
            }
        } finally { Locale.setDefault(original) }
    }

    private fun remaining() {
        val minute = 600_000_000L
        for ((duration, position) in listOf(null to 1L, 0L to 1L, -1L to 1L, 1L to 0L, 10L to -1L,
            10L to 10L, 10L to 11L, Long.MAX_VALUE to Long.MIN_VALUE)) {
            check(detailRemainingTime(duration, position) == null)
        }
        val cases = listOf(1L to "不足 1 分钟", 599_990_000L to "不足 1 分钟", minute to "还剩 1min",
            42 * minute to "还剩 42min", (60 * minute - 10_000_000) to "还剩 59min",
            (60 * minute - 1) to "还剩 59min", 60 * minute to "还剩 1h",
            120 * minute to "还剩 2h", 162 * minute to "还剩 2h 42min")
        for ((ticks, label) in cases) check(detailRemainingTime(ticks + 1, 1) == label)
        check(detailRemainingTime(Long.MAX_VALUE, Long.MAX_VALUE - 1) == "不足 1 分钟")
        check(detailRemainingTime(Long.MAX_VALUE, 1) == "还剩 256204778h 48min")
        val movie = MediaItem("id", "name", "Movie", runtimeTicks = 163 * minute, positionTicks = minute)
        for (type in listOf("Movie", "Episode")) {
            val item = movie.copy(type = type)
            check(detailResumeHint(item) == "还剩 2h 42min")
            check(detailPlayLabel(item, false) == "继续播放")
            check(detailPlayLabel(item.copy(runtimeTicks = null), false) == "继续播放")
            check(detailPlayLabel(item.copy(played = true), false) == "继续播放")
            check(detailPlayLabel(item.copy(positionTicks = 0), false) == "播放")
            check(detailPlayLabel(item, true) == "解析单集…")
            check(detailPlayState(item, false) == "可播放 · 还剩 2h 42min")
            check(detailPlayState(item, true) == "正在解析单集")
            check(detailResumeHint(item.copy(isMissing = true)) == null)
            check(detailPlayLabel(item.copy(isMissing = true), false) == "播放")
            check(detailPlayState(item.copy(isMissing = true), false) == "暂不可播放")
        }
        for (type in listOf("Series", "Season", "", "Folder")) {
            check(detailResumeHint(movie.copy(type = type)) == null)
            check(detailPlayLabel(movie.copy(type = type), false) == "播放")
        }
        check(detailResumeHint(null) == null)
    }

    private fun geometry() {
        fun checkSafe(anchor: Rect, sw: Int, sh: Int, width: Int, height: Int, sx: Int, sy: Int, gap: Int): IntOffset? {
            val pos = detailHintOffset(anchor, sw, sh, width, height, sx, sy, gap)
            if (pos != null) {
                val bounds = Rect(pos.x.toFloat(), pos.y.toFloat(), (pos.x + width).toFloat(), (pos.y + height).toFloat())
                check(bounds.left >= sx && bounds.top >= sy && bounds.right <= sw - sx && bounds.bottom <= sh - sy)
                check(!bounds.overlaps(anchor.inflate(maxOf(anchor.width, anchor.height) * 0.04f)))
            }
            return pos
        }
        for (scale in listOf(1, 2, 3)) {
            val sw = 960 * scale; val sh = 540 * scale
            for (x in listOf(0, 48, 450, 866, 914)) for (y in listOf(0, 27, 240, 467, 494)) {
                val anchor = Rect((x * scale).toFloat(), (y * scale).toFloat(), ((x + 46) * scale).toFloat(), ((y + 46) * scale).toFloat())
                check(checkSafe(anchor, sw, sh, 300 * scale, 40 * scale, 48 * scale, 27 * scale, 12 * scale) != null)
            }
        }
        val anchor = Rect(400f, 260f, 576f, 312f)
        check(checkSafe(anchor, 960, 540, 360, 64, 48, 27, 12)!!.y < anchor.top)
        check(checkSafe(Rect(100f, 28f, 146f, 74f), 640, 360, 544, 72, 48, 27, 12)!!.y > 74)
        check(checkSafe(anchor, 960, 540, 865, 40, 48, 27, 12) == null)
        check(checkSafe(Rect(100f, 30f, 146f, 76f), 640, 110, 200, 60, 48, 27, 12) == null)
        check(detailHintOffset(Rect.Zero, 960, 540, 100, 40, 48, 27, 12) == null)
        check(detailHintOffset(Rect(-20f, 10f, 26f, 56f), 960, 540, 100, 40, 48, 27, 12) == null)
        check(detailHintOffset(Rect(Float.NaN, 10f, 26f, 56f), 960, 540, 100, 40, 48, 27, 12) == null)
        check(detailHintOffset(anchor, 960, 540, 100, 500, 48, 27, 12) == null)
        val panel = Rect(200f, 80f, 700f, 460f)
        val row = Rect(230f, 130f, 670f, 182f)
        check(versionSummarySideOffset(row, panel, 960, 540, 150, 40, 48, 27, 12)!!.x >= 730)
        val rightPanel = panel.translate(180f, 0f)
        check(versionSummarySideOffset(row.translate(180f, 0f), rightPanel, 960, 540, 150, 40, 48, 27, 12)!!.x < rightPanel.left)
        check(versionSummarySideOffset(row, panel, 720, 540, 300, 40, 48, 27, 12) == null)
        check(versionSummarySideOffset(row, panel, 960, 80, 150, 40, 48, 27, 12) == null)
        check(versionSummarySideOffset(Rect.Zero, panel, 960, 540, 150, 40, 48, 27, 12) == null)
    }

    private fun visibilityAndSemantics() {
        // Exhaust the gate, including combinations encountered during loading or modal transitions.
        repeat(128) { mask ->
            val flags = (0..6).map { mask and (1 shl it) != 0 }
            val (focus, hasText, resolving, active, modal, loading, anchor) = Flags(flags)
            check(detailHintVisible(focus, if (hasText) "4K" else null, resolving, active, modal, loading, anchor) ==
                (focus && hasText && !resolving && active && !modal && !loading && anchor))
        }
        check(!detailHintVisible(true, " ", false, true, false, false, true))
        for (fromStart in listOf(false, true)) for (source in listOf(false, true)) {
            val order = detailActionOrder(fromStart, source)
            check(order.distinct() == order && order.first() == DetailAction.Play && order.last() == DetailAction.Settings)
            check((DetailAction.FromStart in order) == fromStart && (DetailAction.Source in order) == source)
            check(order == listOfNotNull(DetailAction.Play, DetailAction.FromStart.takeIf { fromStart },
                DetailAction.Source.takeIf { source }, DetailAction.Favorite, DetailAction.Played, DetailAction.Settings))
            for (index in order.indices) {
                check(order.getOrNull(index - 1) == order.take(index).lastOrNull())
                check(order.getOrNull(index + 1) == order.drop(index + 1).firstOrNull())
            }
        }
        check(detailVersionState(false, "4K · 68 Mbps", null) == "自动 · 4K · 68 Mbps")
        check(detailVersionState(true, null, "版本刷新失败，仍可选择上次的版本") == "手选 · 版本刷新失败，仍可选择上次的版本")
    }

    private class Flags(val values: List<Boolean>) {
        operator fun component1() = values[0]; operator fun component2() = values[1]
        operator fun component3() = values[2]; operator fun component4() = values[3]
        operator fun component5() = values[4]; operator fun component6() = values[5]
        operator fun component7() = values[6]
    }

    private fun wiring() {
        val root = if (File("src/main").isDirectory) File(".") else File("app")
        fun source(name: String) = root.resolve("src/main/java/com/lumina/tv/ui/screens/$name.kt").readText().replace("\r\n", "\n")
        val screen = source("DetailScreen")
        val overlay = source("DetailHintOverlay")
        val helpers = source("DetailHints")
        // These independent UI functions have no request, mutation, input handler or menu capabilities.
        for (text in listOf(overlay, helpers)) for (forbidden in listOf("PlaybackInfo", "getDetailMediaSources", "AppRuntime", "prefs",
            "selectedSourceId =", "showSourceMenu =", "Dialog(", "Popup(", ".liquidGlass(", "clickable", "focusable", "FocusRequester", "pointerInput", "onKeyEvent")) {
            check(forbidden !in text) { "Passive hint introduced $forbidden" }
        }
        check("clearAndSetSemantics" in overlay && "fadeIn(tween(180))" in overlay && "fadeOut(tween(120))" in overlay)
        check("key(summary)" in overlay && "if (visible) summary else \"\"" in overlay)
        check("anchorInRoot?.translate(-origin.topLeft)" in overlay && "detailHintOffset(" in overlay)
        check("TvSafeArea.Horizontal" in overlay && "TvSafeArea.Vertical" in overlay && ".zIndex(1f)" in overlay)
        val sourceButton = screen.substringAfter("val sourceLabel = detailVersionState(").substringBefore("// 收藏")
        check("onFocusChanged = { sourceFocused = it }" in sourceButton && "onClick = { showSourceMenu = true }" in sourceButton)
        check("contentDescription = \"选择版本\"" in sourceButton && "stateDescription = sourceLabel" in sourceButton)
        check("onGloballyPositioned { sourceHintAnchor = it.boundsInRoot() }" in sourceButton)
        check("sources.first()" !in sourceButton && "selectSource(" !in sourceButton && "rememberSource(" !in sourceButton)
        val mainFocus = screen.substringAfter("focusRequester = playFocus,").substringBefore("if (it0.positionTicks > 0L)")
        check("onFocusChanged = { playButtonFocused = it }" in mainFocus && "playAction.play(it0)" in mainFocus)
        check("playAction.play(it0, fromStart = true)" in screen)
        for (line in screen.lines().filter { "onFocusChanged =" in it && ("sourceFocused" in it || "playButtonFocused" in it) }) {
            check("rememberSource" !in line && "playAction.play(" !in line && "showSourceMenu" !in line)
        }
        check("val versionHint = detailVersionHintSummary(trackSource)" in screen)
        check("onDispose {\n                                        sourceFocused = false\n                                        sourceHintAnchor = null" in screen)
        check("if (sourcesLoading) null else detailVersionHintSummary(activeSource)" in screen)
        check("val modalOpen = showSourceMenu || showTrackSheet || showSettingsPicker || showEpisodeSourceMenu" in screen)
        check(screen.split("previewActive && pageActive.get(), modalOpen, loading || sourcesLoading").size == 3)
        check(screen.split(".actionNeighbors(DetailAction.").size == 7)
        check("actionOrder.getOrNull(index + 1)?.let(actionFocuses::getValue) ?: FocusRequester.Cancel" in screen)
        check("listOf(\"播放\", \"继续播放\", \"解析单集…\")" in screen && "maxOf(176.dp, playTextWidth.toDp()" in screen)
        val sheet = screen.substringAfter("private fun TrackSheet(").substringBefore("internal fun versionSummaryOffset(")
        check("val sheetWidth = minOf(LuminaSize.DialogMaxWidth, safeWidth)" in sheet && "versionSummarySideOffset(" in sheet)
        check("if (position != null)" in sheet && "summaryWidth >= 48.dp" in sheet)
        check(".liquidGlass(".toRegex(RegexOption.LITERAL).findAll(screen).count() == 2)
    }
}
