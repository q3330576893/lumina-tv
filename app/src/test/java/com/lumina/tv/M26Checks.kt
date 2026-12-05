package com.lumina.tv

import com.lumina.tv.ui.theme.LuminaType
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.Placeable
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.screens.HomeRowLiftSpec
import com.lumina.tv.ui.screens.homeRowLiftSpace
import com.lumina.tv.ui.theme.MotionSpec
import com.lumina.tv.ui.theme.Space
import com.lumina.tv.ui.theme.enterSpring
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import java.io.File

/** Execute the production layout modifier; pin 1.24.34 dimensions and home-only focus wiring. */
object M26Checks {
    private val root = if (File("src/main").isDirectory) File(".") else File("app")
    private val ui = root.resolve("src/main/java/com/lumina/tv/ui")
    private fun source(path: String) = ui.resolve(path).readText().replace("\r\n", "\n")
    private val home by lazy { source("screens/HomeScreen.kt") }
    private val lift by lazy { source("screens/HomeRowFocusLift.kt") }
    private val densities = listOf(0.75f, 1f, 1.25f, 1.33125f, 1.5f, 2f, 3f)

    fun run() {
        targetsAndMotion()
        unchangedLayout()
        focusAndScope()
        println("M26 PASS lift=12dp clip=contentPadding baseline=0dd7834 idle geometry unchanged; home sections only")
    }

    private fun targetsAndMotion() {
        check(HomeRowLiftSpec.Lift == 12.dp)
        for (value in densities) {
            val density = Density(value)
            check(HomeRowLiftSpec.rowLift(true, density) == with(density) { -12.dp.toPx() })
            check(HomeRowLiftSpec.rowLift(false, density) == 0f)
            println("M26 TARGET density=$value focused=${HomeRowLiftSpec.rowLift(true, density)} unfocused=0.0")
        }
        val spring = enterSpring<Float>()
        check(spring.dampingRatio == MotionSpec.ENTER_DAMPING && spring.stiffness == MotionSpec.ENTER_STIFFNESS)
        check(Regex("""val rowLift by animateFloatAsState\(\s*targetValue = HomeRowLiftSpec.rowLift\(rowHasFocus, LocalDensity.current\),\s*animationSpec = enterSpring\(\),\s*label = "rowFocusLift",\s*\)""").containsMatchIn(lift))
        check("if (hasFocus) -Lift.toPx() else 0f" in lift)
        check(!Regex("""\b(spring|tween|keyframes|snap)\s*\(""").containsMatchIn(lift))
        println("M26 MOTION PASS MotionSpec.enterSpring damping=${spring.dampingRatio} stiffness=${spring.stiffness}; no new spec")
    }

    private fun unchangedLayout() {
        // 0dd7834 / 1.24.34 middle-tier dimensions: header 24sp + 10dp gap;
        // 170x255 / 130x195 posters + 36dp captions; 280x150 library tiles.
        // Source guards below tie these constants to the actual section/card configuration.
        data class Baseline(val name: String, val top: Int, val cards: Int, val height: Int)
        val baseline = listOf(
            Baseline("resume", 12, 291, 337),
            Baseline("libraries", 28, 150, 212),
            Baseline("favorites", 28, 231, 293),
            Baseline("latest", 28, 291, 353),
        )
        check(Space.section == 28.dp)
        val row = block(home, "private fun RowSection(")
        val library = block(home, "private fun HomeLibraryRow(")
        check("baseWidth: Dp = LuminaSize.PosterRowWidth" in row && "aspectRatio: Float = 1.5f" in row && LuminaSize.PosterRowWidth == 170.dp)
        check("topPadding: Dp = Space.section" in row && "titleOverlay: Boolean = false" in row)
        check("baseWidth = LuminaSize.PosterRowWidth, topPadding = LuminaSpacing.Md" in home && "baseWidth = LuminaSize.FavoritePosterWidth" in home && LuminaSize.PosterRowWidth == 170.dp && LuminaSpacing.Md == 12.dp && LuminaSize.FavoritePosterWidth == 130.dp)
        check("rowLayout.rowCardWidth(LuminaSize.LibraryRowImageWidth)" in library && "rowLayout.rowCardWidth(LuminaSize.LibraryRowImageHeight)" in library && LuminaSize.LibraryRowImageWidth == 280.dp && LuminaSize.LibraryRowImageHeight == 150.dp)
        val poster = block(source("components/Components.kt"), "fun PosterCard(")
        check(".height(36.dp)" in poster && ".aspectRatio(1f / aspectRatio)" in poster)
        for (owner in listOf(row, library)) {
            check("fontSize = LuminaType.SectionTitle.fontSize" in owner && "lineHeight = LuminaType.SectionTitle.lineHeight" in owner && LuminaType.SectionTitle.fontSize.value == 18f && LuminaType.SectionTitle.lineHeight.value == 24f)
            check("bottom = LuminaSpacing.Compact" in owner && LuminaSpacing.Compact == 10.dp)
        }

        var cases = 0
        for (value in densities) {
            val density = Density(value)
            for (item in baseline) {
                val cards = with(density) { item.cards.dp.roundToPx() }
                // Exercise the real modifier with unbounded, bounded and exact parent heights,
                // plus RTL. No Android device or screenshot assumptions enter the measurement.
                for (constraints in listOf(
                    Constraints(maxWidth = 864),
                    Constraints(minWidth = 300, maxWidth = 864, minHeight = cards, maxHeight = cards + 40),
                    Constraints.fixed(864, cards),
                )) for (direction in listOf(LayoutDirection.Ltr, LayoutDirection.Rtl)) {
                    measureRow(density, direction, cards, constraints)
                    cases++
                }
                if (value == 1f) {
                    val actualHeight = item.top + 24 + 10 + measureRow(density, LayoutDirection.Ltr, cards, Constraints(maxWidth = 864))
                    check(actualHeight == item.height) { "${item.name}: $actualHeight != ${item.height}" }
                    println("M26 LAYOUT ${item.name} height=$actualHeight baseline=${item.height}dp titleY=${item.top} cardY=${item.top + 34} unchanged")
                }
            }
            // Empty, tiny and tall contents also retain exactly the original allocation.
            for (height in listOf(0, 1, 87, 400, 641)) {
                measureRow(density, LayoutDirection.Ltr, height, Constraints(maxWidth = 864))
                cases++
            }
        }
        println("M26 MEASURE PASS $cases cases: unchanged height/width/item origin; expanded clipping viewport; fractional densities and RTL")
    }

    private fun measureRow(metrics: Density, direction: LayoutDirection, cards: Int, parent: Constraints): Int {
        val padding = with(metrics) { HomeRowLiftSpec.Lift.roundToPx() }
        var measureCount = 0
        val child = object : Placeable() {
            var position: IntOffset? = null
            init { measuredSize = IntSize(864, cards + padding * 2) }
            override fun get(alignmentLine: AlignmentLine) = AlignmentLine.Unspecified
            override fun placeAt(position: IntOffset, zIndex: Float, layerBlock: (GraphicsLayerScope.() -> Unit)?) {
                this.position = position
            }
        }
        val measurable = object : Measurable {
            override val parentData: Any? = null
            override fun measure(constraints: Constraints): Placeable {
                measureCount++
                check(constraints.minWidth == parent.minWidth && constraints.maxWidth == parent.maxWidth)
                check(constraints.minHeight - padding * 2 == parent.minHeight)
                check(if (parent.hasBoundedHeight) constraints.maxHeight - padding * 2 == parent.maxHeight else !constraints.hasBoundedHeight)
                return child
            }
            override fun minIntrinsicWidth(height: Int) = 864
            override fun maxIntrinsicWidth(height: Int) = 864
            override fun minIntrinsicHeight(width: Int) = child.height
            override fun maxIntrinsicHeight(width: Int) = child.height
        }
        val scope = object : MeasureScope {
            override val density = metrics.density
            override val fontScale = metrics.fontScale
            override val layoutDirection = direction
        }
        val element = Modifier.homeRowLiftSpace().foldIn<Modifier.Element?>(null) { found, next ->
            check(found == null)
            next
        }
        val node = (element as ModifierNodeElement<*>).create() as LayoutModifierNode
        val result = with(node) { scope.measure(measurable, parent) }
        check(measureCount == 1 && result.width == 864 && result.height == cards)
        result.placeChildren()
        check(child.position == IntOffset(0, -padding))
        check(child.position!!.y + padding == 0) // contentPadding restores the exact idle card origin.
        check(child.position!!.y + child.height == cards + padding) // bottom clearance too.
        return result.height
    }

    private fun focusAndScope() {
        val observer = block(lift, ".onFocusChanged {")
        check("rowHasFocus = it.hasFocus" in observer && "onRowFocusChanged?.invoke(it.hasFocus)" in observer)
        check("isFocused" !in observer && lift.indexOf(observer) < lift.indexOf(".focusGroup()"))
        val layer = block(lift, ".graphicsLayer {")
        check("translationY = if (rowHasFocus) rowLift else 0f" in layer)
        check(Regex("""\browLift\b""").findAll(lift.replace(layer, "")).count() == 3) // target definition/call + animation declaration only
        check("clip = false" !in lift && "clipToBounds" !in lift)

        val owners = listOf("HomeLibraryRow", "RowSection").map { block(home, "private fun $it(") }
        for (owner in owners) {
            check(Regex("""Column\(Modifier.padding\(top = (Space.section|topPadding)\).homeRowFocusLift\(""").containsMatchIn(owner))
            val lazyRow = block(owner, "LazyRow(")
            check(".homeRowLiftSpace().focusGroup()" in lazyRow)
            check("top = HomeRowLiftSpec.Lift, bottom = HomeRowLiftSpec.Lift" in lazyRow)
            check("homeRowFocusLift" !in lazyRow) // entire section, never each card or just the list
        }
        check(".homeRowFocusLift(onRowFocusChanged)" in owners[1])
        val otherHome = owners.fold(home) { remaining, owner -> remaining.replace(owner, "") }
        val tokens = listOf("homeRowFocusLift", "homeRowLiftSpace", "HomeRowLiftSpec", "rowFocusLift")
        for (file in ui.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "HomeRowFocusLift.kt" }) {
            val other = if (file.name == "HomeScreen.kt") otherHome else file.readText()
            check(tokens.none { it in other }) { "Row lift leaked outside home sections: ${file.path}" }
        }
        // The only section call sites are inside the recommendation branch, never media/search/detail pages.
        val recommendation = home.substringAfter("tab == HomeTab.Recommend -> BoxWithConstraints")
            .substringBefore("tab == HomeTab.Media && selectedLibrary == null")
        check(Regex("""\bRowSection\(""").findAll(recommendation).count() == 3)
        check(Regex("""\bHomeLibraryRow\(""").findAll(recommendation).count() == 1)
        val outside = otherHome.replace(recommendation, "")
        check(!Regex("""\b(RowSection|HomeLibraryRow)\(""").containsMatchIn(outside))
        println("M26 FOCUS/SCOPE PASS descendant hasFocus; title+all cards lifted; blur=0 immediately, one focused sibling group; Hero/navigation/settings/search/detail/grid/skeleton excluded")
    }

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
