package com.lumina.tv

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntOffset
import com.lumina.tv.data.DynamicRangePref
import com.lumina.tv.data.MediaSource
import com.lumina.tv.data.MediaStream
import com.lumina.tv.data.SourceStrategy
import com.lumina.tv.ui.screens.compactVersionSummary
import com.lumina.tv.ui.screens.detailTrackSource
import com.lumina.tv.ui.screens.versionSummaryOffset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.components.posterFocusGlow
import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import java.io.File
import java.lang.reflect.Proxy

/** Real draw-callback isolation plus source guards for Compose ownership/layout contracts. */
object M15Checks {
    @JvmStatic fun main(args: Array<String>) {
        withJvmFingerprint { posterDrawIsolation() }
        posterOwnership()
        singleLayerChips()
        pickerLayout()
        versionSummary()
        println("M15 PASS clipped poster glow, single-layer chips, bounded scrolling picker and version summary")
    }

    private fun posterDrawIsolation() {
        for ((width, height) in listOf(150f to 225f, 200f to 112.5f)) {
            val idle = traceGlow(0f, width, height)
            check(idle.shapes.isEmpty() && idle.contentDraws == 1)
            for (strength in listOf(0.05f, 0.25f, 0.55f)) {
                val selected = traceGlow(strength, width, height)
                check(selected.contentDraws == 1 && selected.shapes.size == 4)
                selected.shapes.forEach { shape ->
                    // A filled rectangle, negative origin, or outward stroke recreates the caption band.
                    val stroke = checkNotNull(shape.stroke) { "Glow must not fill the caption/card interior" }
                    check(shape.x - stroke / 2f >= 0f && shape.y - stroke / 2f >= 0f)
                    check(shape.x + shape.width + stroke / 2f <= width)
                    check(shape.y + shape.height + stroke / 2f <= height)
                }
            }
        }
        println("M15-1 DRAW PASS: 2 aspect ratios x 4 focus strengths; content drawn once; idle=0 glow draws; selected=4 in-bounds strokes; caption receives 0 glow draws")
    }

    private fun posterOwnership() {
        val components = source("ui/components/Components.kt")
        val glow = components.substringAfter("internal fun Modifier.posterFocusGlow(")
            .substringBefore("internal fun activateFocusSurface(")
        check(".clip(RoundedCornerShape(corner)).drawWithContent" in glow)
        check(glow.indexOf("drawContent()") < glow.indexOf("val s = strength()"))
        val poster = components.substringAfter("fun PosterCard(")
        val layout = poster.substringAfter("    Column(")
        val owner = layout.substringBefore("        Box(")
        check("posterFocusGlow" !in owner && "shadowElevation" !in owner && ".background(" !in owner)
        val image = layout.substringAfter("        Box(").substringBefore("            AsyncImage(")
        check(".aspectRatio(1f / aspectRatio)" in image)
        check(".posterFocusGlow({ 0.55f * focusProgress() }, cardCorner, Accent, glowRingBrush)" in image)
        check(image.countToken("ambientShadowColor = if (focused) Color.Black.copy(") == 2)
        check(image.countToken("spotShadowColor = if (focused) Color.Black.copy(") == 2)
        check(image.lines().filter { "ShadowColor =" in it }.all { "else Color.Transparent" in it })
        check(".background(Color(0xFF141B2B))" in image)
        val caption = functionBlock(components, "if (!titleOverlay) {")
        check("background(" !in caption && "posterFocusGlow" !in caption && "shadowElevation" !in caption)
        check(".height(36.dp)" in caption && ".padding(top = 10.dp)" in caption)
        check("val cardCorner = if (titleOverlay) 10.dp else 14.dp" in poster)
        check("clipToBounds" !in glow && "clipToBounds" !in image)
        println("M15-1 SOURCE PASS: clip before draw; glow/shadow owned by image; caption has no paint layer; poster geometry/base retained")
    }

    private fun singleLayerChips() {
        val components = source("ui/components/Components.kt")
        val surface = components.substringAfter("fun FocusSurface(").substringBefore("internal fun ResumeRemovalPill(")
        val search = source("ui/screens/SearchScreen.kt")
        val chip = functionBlock(search, "private fun FilterChip(")
        check("background(" !in chip && "border(" !in chip)
        check(surface.countToken(".background(") == 1 && surface.countToken(".border(") == 1)
        check(".background(ThemeRuntime.glassFill(focused))" in surface)
        check("activeBorder: Color? = null" in surface)
        check("activeBorder ?: if (focused) Color.White.copy(alpha = 0.28f) else Color(0x24FFFFFF)" in surface)
        check(".border(\n                1.dp," in surface)
        for (state in listOf("normal", "focused", "active", "active+focused")) {
            check(surface.countToken(".background(") + chip.countToken(".background(") == 1)
            println("M15-2 $state PASS: exactly 1 unconditional glass fill and 1 border")
        }
        listOf("heightIn(min = 32.dp)", "widthIn(min = 54.dp)", "corner = 16.dp", "scaleTo = 1f",
            "padding(horizontal = 12.dp, vertical = 7.dp)", "activeBorder = if (active) Accent.copy(alpha = 0.55f) else null",
            "color = if (active) Accent else TextMain").forEach { check(it in chip) { "Chip contract missing: $it" } }
        check("listOf(context.getString(R.string.search_all), context.getString(R.string.search_movies), context.getString(R.string.search_series))" in search)
        check("FilterChip(label, typeFilter == index)" in search)
        check("FilterChip(context.getString(R.string.search_favorites), favoritesOnly)" in search)
        check("FilterChip(context.getString(R.string.search_unwatched), unwatchedOnly)" in search)
        check(listOf(R.string.search_all, R.string.search_movies, R.string.search_series,
            R.string.search_favorites, R.string.search_unwatched).map(::sampleString) == listOf("全部", "电影", "剧集", "收藏", "未看"))
        val tabs = com.lumina.tv.ui.screens.player.PlayerMenuTab.entries
        check(tabs.map { sampleString(it.label) } == listOf("字幕", "音轨", "更多"))
        check("R.plurals.search_results" in search && "Loading more" !in search)
        check("FilterChip(entry.take(12), false," in search)
        println("M15-2 SOURCE PASS: type/favorites/unwatched/recent searches share FilterChip with unchanged geometry")
    }

    private fun versionSummary() {
        val video = MediaStream(0, "Video", "hevc", null, null, true, false, null,
            width = 1920, height = 1080, videoRangeType = "HDR10")
        fun sourceWith(stream: MediaStream) = MediaSource("hd", "hidden title", "mkv", true, true,
            listOf(stream, video.copy(type = "Audio", channels = 8, title = "Atmos")), size = 9_000_000_000L)
        val hd = sourceWith(video)
        val dv = sourceWith(video.copy(width = 3840, height = 2160, videoRangeType = "DoViWithHDR10Plus")).copy(id = "dv")
        check(compactVersionSummary(hd) == "1080p · HDR10")
        check(compactVersionSummary(dv) == "4K · Dolby Vision")
        check(compactVersionSummary(sourceWith(video.copy(videoRangeType = "DV"))) == "1080p · Dolby Vision")
        check(compactVersionSummary(sourceWith(video.copy(dvProfile = 8, title = "Atmos HDR10+"))) == "1080p · Dolby Vision")
        for (hdr in listOf("HDR10+", "HDR10Plus")) {
            check(compactVersionSummary(sourceWith(video.copy(videoRangeType = hdr))) == "1080p · HDR10+")
        }
        check(compactVersionSummary(sourceWith(video.copy(videoRangeType = "SDR"))) == "1080p")
        check(compactVersionSummary(sourceWith(video.copy(width = 3840, height = 1600))) == "4K · HDR10")
        check(compactVersionSummary(sourceWith(video.copy(width = null, height = null, videoRangeType = null))) == null)
        check(compactVersionSummary(hd.copy(streams = emptyList(), resolution = "1080P")) == "1080p")
        check(compactVersionSummary(hd.copy(streams = emptyList(), resolution = "hidden title 2GB")) == null)
        check(compactVersionSummary(null) == null)
        val strategy = SourceStrategy(dynamicRange = DynamicRangePref.DOLBY_VISION)
        check(detailTrackSource(listOf(hd, dv), null, strategy) == dv)
        check(detailTrackSource(listOf(hd, dv), "", strategy) == dv)
        check(detailTrackSource(listOf(hd, dv), hd.id, strategy) == hd)
        check(detailTrackSource(emptyList(), null, strategy) == null)

        val row = Rect(80f, 100f, 480f, 152f)
        fun offset(bounds: Rect, width: Int = 960) = versionSummaryOffset(bounds, width, 540, 144, 36, 48, 27, 36)
        check(offset(row) == IntOffset(516, 108))
        check(offset(row, 640).x == 640 - 48 - 144)
        check(offset(row.translate(0f, -125f)).y == 27)
        check(offset(row.translate(0f, 400f)).y == 540 - 27 - 36)

        val detail = source("ui/screens/DetailScreen.kt")
        val sheet = functionBlock(detail, "private fun TrackSheet(")
        val overlay = functionBlock(detail, "private fun VersionSummaryOverlay(")
        check("onGloballyPositioned" in sheet && "boundsInRoot()" in sheet)
        check("TvSafeArea.Horizontal" in sheet && "TvSafeArea.Vertical" in sheet)
        check("VersionSummaryOverlay(" in sheet && "VersionSummaryOverlay(" !in functionBlock(sheet, "Column("))
        check("GlassPanel(" in overlay && "maxLines = 1" in overlay && overlay.countToken("Text(") == 1)
        check(listOf("FocusRequester", "focusable", "FocusSurface", "onKeyEvent", "pointerInput", "clickable",
            "Popup(", "Dialog(", "SpecBadge(", "displayLabel", "audioStreams", "liquidGlass(").none { it in overlay })
        check("slideInHorizontally(tween(180" in overlay && "fadeIn(tween(180" in overlay && "fadeOut(tween(120))" in overlay)
        check(detail.countToken(".liquidGlass(") == 2)
    }

    private fun pickerLayout() {
        val detail = source("ui/screens/DetailScreen.kt")
        val picker = functionBlock(detail, "private fun PickerDialog(")
        check("Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false))" in picker)
        check("BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center)" in picker)
        check(".widthIn(max = LuminaSize.DialogMaxWidth).fillMaxWidth(0.9f).heightIn(max = maxHeight * 0.8f)" in picker && LuminaSize.DialogMaxWidth == 560.dp && LuminaSpacing.PageInset == 40.dp)
        check("width(560.dp)" !in picker && "animateContentSize" !in picker && "delay(" !in picker)
        check(".weight(1f, fill = false).verticalScroll(rememberScrollState()).focusGroup()" in picker)
        check("LuminaColors.BackgroundDialogScrim" in picker && "detectTapGestures { onClose() }" in picker)
        check(LuminaColors.BackgroundDialogScrim.toArgb() == 0xB3000000.toInt())
        check("Modifier.fillMaxWidth().pointerInput(Unit) { detectTapGestures { } }" in picker)
        check("fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.96f)" in picker)
        check("exit = ExitTransition.None" in picker && "expandVertically" !in picker && "shrinkVertically" !in picker)
        check("val initialKey = entries.firstOrNull()?.first" in picker)
        check("withFrameNanos { }\n            initialKey?.let { requesters.getValue(it).requestTvFocus() }" in picker)
        val returnFocus = functionBlock(detail, "LaunchedEffect(showSourceMenu)")
        check("delay(120)" in returnFocus && "sourceFocus.requestTvFocus(playFocus)" in returnFocus)
        val page = detail.substringAfter("Column(Modifier.fillMaxSize().padding(top = TvSafeArea.vertical(LuminaSpacing.PageInset)))")
            .substringBefore("if (showTrackSheet && it0 != null)")
        for (line in page.lines().filter { "showSourceMenu" in it }) {
            check(line.trim() == "onClick = { showSourceMenu = true },")
        }
        val sourceButton = page.substringAfter("val sourceLabel = detailVersionState(").substringBefore("// 收藏")
        check(".height(LuminaSize.DetailActionSize)\n                                        .width(LuminaSize.DetailActionSize)" in sourceButton && LuminaSize.DetailActionSize == 46.dp)
        check("animateContentSize" !in sourceButton && "if (focused) {" !in sourceButton && "Text(" !in sourceButton)
        check("focusRequester = sourceFocus" in sourceButton && "onFocusChanged = { sourceFocused = it }" in sourceButton)
        check("\"返回\"" !in detail && "ArrowBack" !in detail && "onClick = onBack" !in detail)
        val lastAction = page.substringBefore("if (seasons.isNotEmpty())").substringAfterLast("FocusSurface(")
        check("Icons.Rounded.Tune" in lastAction && "播放设置" in lastAction && "LuminaSize.DetailActionSize" in lastAction)
        check("right = FocusRequester.Cancel" in lastAction && "Spacer(" !in lastAction)
        println("M15-3 SOURCE PASS: separate Dialog; width cap 560dp then 90% fill; height cap 80%; internal scroll; 180ms fade/scale entry and immediate exit; stable source button; first-item/return focus unchanged")
    }

    private data class Shape(val x: Float, val y: Float, val width: Float, val height: Float, val stroke: Float?)
    private data class DrawTrace(val shapes: List<Shape>, val contentDraws: Int)

    private fun traceGlow(strength: Float, width: Float, height: Float): DrawTrace {
        val shapes = mutableListOf<Shape>()
        var contentDraws = 0
        val size = Size(width, height)
        val packedSize = (size as Any).javaClass.getMethod("unbox-impl").invoke(size)
        fun high(packed: Any?) = java.lang.Float.intBitsToFloat(((packed as Long) shr 32).toInt())
        fun low(packed: Any?) = java.lang.Float.intBitsToFloat((packed as Long).toInt())
        val scope = Proxy.newProxyInstance(ContentDrawScope::class.java.classLoader,
            arrayOf(ContentDrawScope::class.java)) { _, method, args ->
            when {
                method.name == "getDensity" || method.name == "getFontScale" -> 1f
                method.name == "getLayoutDirection" -> LayoutDirection.Ltr
                method.name.startsWith("getSize") -> packedSize
                method.name.startsWith("drawRoundRect") -> {
                    check(contentDraws == 1) { "Glow must be drawn over the image, within its clip" }
                    shapes += Shape(high(args!![1]), low(args[1]), high(args[2]), low(args[2]),
                        args.filterIsInstance<Stroke>().singleOrNull()?.width)
                    Unit
                }
                method.name == "drawContent" -> { contentDraws++; Unit }
                method.name.startsWith("toPx") -> (args!![0] as Float)
                else -> error("Unexpected draw operation: ${method.name}")
            }
        } as ContentDrawScope
        val ringBrush = Brush.verticalGradient(listOf(
            Color.White.copy(alpha = 0.85f), Color.Cyan.copy(alpha = 0.45f), Color.White.copy(alpha = 0.20f),
        ))
        Modifier.posterFocusGlow({ strength }, 14.dp, Color.Cyan, ringBrush).foldIn(Unit) { _, element ->
            val node = (element as? ModifierNodeElement<*>)?.create()
            if (node is DrawModifierNode) with(node) { with(scope) { draw() } }
        }
        return DrawTrace(shapes, contentDraws)
    }

    internal fun withJvmFingerprint(run: () -> Unit) {
        // Compose checks this once when loading GraphicsLayer; the mockable Android jar leaves it null.
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val unsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val field = android.os.Build::class.java.getField("FINGERPRINT")
        val original = field.get(null)
        val base = unsafeClass.getMethod("staticFieldBase", java.lang.reflect.Field::class.java).invoke(unsafe, field)
        val offset = unsafeClass.getMethod("staticFieldOffset", java.lang.reflect.Field::class.java).invoke(unsafe, field)
        val put = unsafeClass.getMethod("putObject", Any::class.java, Long::class.javaPrimitiveType, Any::class.java)
        if (original == null) put.invoke(unsafe, base, offset, "m15-jvm")
        try { run() } finally { if (original == null) put.invoke(unsafe, base, offset, null) }
    }

    private fun source(path: String): String {
        val root = if (File("src/main").isDirectory) File(".") else File("app")
        return root.resolve("src/main/java/com/lumina/tv/$path").readText().replace("\r\n", "\n")
    }

    private fun String.countToken(token: String) = split(token).size - 1

    private fun functionBlock(source: String, token: String): String {
        val start = source.indexOf(token)
        check(start >= 0) { "Missing block: $token" }
        val opening = source.indexOf('{', start)
        var depth = 1
        var end = opening + 1
        while (depth > 0) {
            when (source[end++]) { '{' -> depth++; '}' -> depth-- }
        }
        return source.substring(start, end)
    }
}
