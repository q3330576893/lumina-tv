package com.lumina.tv

import com.lumina.tv.ui.theme.LuminaType
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.components.TopLightBorderSpec
import com.lumina.tv.ui.screens.HomeHeroSpec
import com.lumina.tv.ui.screens.settings.SettingsTokens
import java.io.File
import kotlin.math.abs

/** Production dimensions and source guards for layer-only opacity and scoped home typography. */
object M25Checks {
    private val root = if (File("src/main").isDirectory) File(".") else File("app")
    private val ui = root.resolve("src/main/java/com/lumina/tv/ui")
    private fun source(path: String) = ui.resolve(path).readText().replace("\r\n", "\n")
    private val components by lazy { source("components/Components.kt") }
    private val home by lazy { source("screens/HomeScreen.kt") }
    private val poster by lazy { function(components, "fun PosterCard(") }
    private val thumb by lazy { function(home, "private fun HeroThumbnail(") }

    fun run() {
        widths()
        alpha()
        border()
        titles()
        println("M25 PASS fixed middle-tier cards, layer-only focus alpha, thin border, home row typography")
    }

    private fun widths() {
        check(HomeHeroSpec.THUMB_WIDTH == 152f && HomeHeroSpec.VISIBLE_COUNT == 5.5f && HomeHeroSpec.GAP == 16f)
        for (width in listOf(840, 864, 960, 1119)) {
            val layout = HomeHeroSpec.forWidth(width.dp)
            check(layout.visibleCount == 5.5f && layout.scale == 1f)
            check(layout.cardWidth.value == 152f && layout.rowWidth.value == 916f)
            check(layout.cardHeight.value == 85.5f)
            check((layout.rowWidth > width.dp) == (width < 916))
            for (base in listOf(130.dp, 150.dp, 170.dp, 280.dp)) check(layout.rowCardWidth(base) == base)
            println("M25 WIDTH available=$width card=${layout.cardWidth.value} height=${layout.cardHeight.value} row=${layout.rowWidth.value} overflow=${layout.rowWidth > width.dp}")
        }
        // Golden dimensions from 6b35490: protect both scaled tiers without reimplementing forWidth.
        for ((width, visible, card, row) in listOf(
            listOf(640f, 4.5f, 126.22222f, 632f),
            listOf(1280f, 6.5f, 180.92308f, 1272f),
        )) {
            val layout = HomeHeroSpec.forWidth(width.dp)
            check(layout.visibleCount == visible)
            close(layout.cardWidth.value, card)
            close(layout.rowWidth.value, row)
            close(layout.cardHeight.value, card * 9f / 16f)
            close(layout.scale, card / 152f)
            for (base in listOf(130.dp, 150.dp, 170.dp, 280.dp)) {
                close(layout.rowCardWidth(base).value, base.value * card / 152f)
            }
            println("M25 TIER PASS available=$width visible=$visible card=${layout.cardWidth.value} row=${layout.rowWidth.value} baseline=6b35490 unchanged")
        }
    }

    private fun alpha() {
        for ((owner, focus, label) in listOf(
            Triple(poster, "focused", "posterFocusAlpha"),
            Triple(thumb, "isFocused", "heroThumbFocusAlpha"),
        )) {
            check(Regex("""val cardAlpha by animateFloatAsState\(\s*targetValue = if \($focus\) 1f else 0\.75f,\s*animationSpec = enterSpring\(\),\s*label = "$label",\s*\)""").containsMatchIn(owner))
            check(".alpha(" !in owner)
            val layer = block(owner, ".graphicsLayer")
            check("alpha = cardAlpha" in layer && "scaleX = scale.value" in layer)
            check(owner.indexOf(layer) < owner.indexOf(".clickable(")) // Outermost card container.
            // Only the declaration remains outside graphicsLayer callbacks: no frame-by-frame
            // alpha state read in composition, measurement, or modifier construction.
            val withoutLayers = Regex("""\.graphicsLayer\s*\{[^{}]*}""").replace(owner, "")
            check(Regex("""\bcardAlpha\b""").findAll(withoutLayers).count() == 1)
            check(Regex("""\bcardAlpha\b""").findAll(owner).count() == 2)
        }
        val newAnimation = Regex("""animateFloatAsState\([\s\S]*?\n\s*\)""")
        for (file in ui.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            val otherOwners = file.readText().replace("\r\n", "\n").replace(poster, "").replace(thumb, "")
            check(newAnimation.findAll(otherOwners).none { "0.75f" in it.value }) { "Card alpha leaked to ${file.path}" }
            check("posterFocusAlpha" !in otherOwners && "heroThumbFocusAlpha" !in otherOwners)
        }
        println("M25 ALPHA PASS poster+thumb only: unfocused=0.75 focused=1.0 enterSpring; graphicsLayer reads only; buttons/chips/settings/navigation excluded")
        println("M25 PERFORMANCE SOURCE PASS cardAlpha has no composition reads; device recomposition counters NOT_VERIFIED")
    }

    private fun border() {
        check(".then(if (focused && focusVisual == PosterFocusVisual.Legacy) Modifier.border(1.dp, Accent.copy(alpha = 0.45f), cardShape) else Modifier)" in poster)
        check(".then(if (focused && focusVisual == PosterFocusVisual.Legacy) Modifier.topLightBorder(focusBorderBrush, cardCorner) else Modifier)" in poster)
        check("if (isFocused) Box(Modifier.fillMaxSize().topLightBorder(focusBorderBrush, HomeHeroSpec.CORNER.dp))" in thumb)
        check("val cardShape = if (titleOverlay) RoundedCornerShape(10.dp) else ShapeScale.card" in poster)
        check("val cardCorner = if (titleOverlay) 10.dp else 14.dp" in poster)
        for (owner in listOf(poster, thumb)) check("remember { Brush.verticalGradient(TopLightBorderSpec.colors) }" in owner)
        check(TopLightBorderSpec.WIDTH == 1.2.dp)
        check(listOf(TopLightBorderSpec.TOP_ALPHA, TopLightBorderSpec.MIDDLE_ALPHA, TopLightBorderSpec.BOTTOM_ALPHA) == listOf(0.34f, 0.20f, 0.08f))
        val oldBorder = Regex("""border\(\s*3\.dp\s*,\s*Accent""")
        check(root.resolve("src").walkTopDown().filter { it.isFile && it.extension == "kt" }.none { oldBorder.containsMatchIn(it.readText()) })
        println("M25 BORDER PASS focused=1dp/0.45; topLight=1.2dp/0.34/0.20/0.08; both calls and corners retained; old 3dp Accent border absent")
    }

    private fun titles() {
        for (name in listOf("HomeLibraryRow", "RowSection", "HomeRowSkeleton")) {
            val owner = function(home, "private fun $name(")
            val header = owner.substringBefore("LazyRow(").substringBefore("        Row(")
            val fontSource = Regex("""fontSize\s*=\s*([^,\n]+)""").findAll(header).single().groupValues[1].trim()
            val font = LuminaType.SectionTitle.fontSize.value
            val heightSource = Regex("""lineHeight\s*=\s*([^,\n]+)""").findAll(header).single().groupValues[1].trim()
            val height = LuminaType.SectionTitle.lineHeight.value
            check(fontSource == "LuminaType.SectionTitle.fontSize" && heightSource == "LuminaType.SectionTitle.lineHeight" &&
                font == 18f && height == 24f && height >= font * 1.3f)
            check(".height(" !in header && "SectionTitle(" !in header && "cardAlpha" !in header)
            println("M25 TITLE PASS $name font=$font lineHeight=$height >= ${font * 1.3f}; no fixed header height")
        }
        check(SettingsTokens.GroupLabelSize.value == 16f && SettingsTokens.RowTitleSize.value == 16f)
        val settings = source("screens/settings/SettingsTokens.kt")
        check("GroupLabelSize = TypeScale.sp16" in settings && "RowTitleSize = TypeScale.sp16" in settings)
        check("fontSize = 14.sp" in poster && "lineHeight = 20.sp" in poster)
        println("M25 TITLE SCOPE PASS settings groups/rows=16sp; poster caption=14sp/20sp")
    }

    private fun close(actual: Float, expected: Float) = check(abs(actual - expected) < 0.001f) { "$actual != $expected" }

    private fun function(source: String, signature: String): String = block(source, signature)

    private fun block(source: String, marker: String): String {
        val start = source.indexOf(marker)
        check(start >= 0) { "Missing $marker" }
        val opening = source.indexOf('{', start)
        check(opening >= 0)
        var depth = 1
        var end = opening + 1
        while (depth > 0) when (source[end++]) { '{' -> depth++; '}' -> depth-- }
        return source.substring(start, end)
    }
}
