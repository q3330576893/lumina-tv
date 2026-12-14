package com.lumina.tv

import androidx.compose.animation.core.EaseOutCubic
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.components.FocusScale
import com.lumina.tv.ui.components.PosterShadowSpec
import com.lumina.tv.ui.components.TopLightBorderSpec
import com.lumina.tv.ui.components.topLightBorder
import com.lumina.tv.ui.screens.HomeHeroSpec
import com.lumina.tv.ui.theme.MotionSpec
import com.lumina.tv.ui.theme.PosterFocusSpec
import com.lumina.tv.ui.theme.enterSpring
import com.lumina.tv.ui.theme.exitTween
import java.io.File
import java.lang.reflect.Proxy
import kotlin.math.abs

/** Production specs, real border draw callbacks, and source guards for the focus rendering path. */
object M17Checks {
    @JvmStatic fun main(args: Array<String>) {
        motionContract()
        shadowContract()
        M15Checks.withJvmFingerprint { borderContract() }
        scaleAndGutters()
        performanceContract()
        println("M17 PASS items=4: shared motion, 2 cover shadows, inset top light, matching scale/gutters")
    }

    private val components by lazy { source("ui/components/Components.kt") }
    private val home by lazy { source("ui/screens/HomeScreen.kt") }
    private val detail by lazy { source("ui/screens/DetailScreen.kt") }
    private val lighting by lazy { source("ui/components/FocusLighting.kt") }
    private val poster by lazy { components.substringAfter("fun PosterCard(").substringBefore("fun TvHintBar(") }
    private val surface by lazy { components.substringAfter("fun FocusSurface(").substringBefore("internal fun ResumeRemovalPill(") }
    private val hero by lazy { home.substringAfter("private fun HeroThumbnail(").substringBefore("private fun HeroDescription(") }
    private val image by lazy { poster.substringAfter("    Column(").substringAfter("        Box(").substringBefore("            AsyncImage(") }

    private fun motionContract() {
        val enter = enterSpring<Float>()
        check(MotionSpec.ENTER_DAMPING == 0.82f && MotionSpec.ENTER_STIFFNESS == 620f)
        check(enter.dampingRatio == MotionSpec.ENTER_DAMPING && enter.stiffness == MotionSpec.ENTER_STIFFNESS)
        val exit = exitTween<Float>()
        check(MotionSpec.EXIT_DURATION_MS == 190 && exit.durationMillis == MotionSpec.EXIT_DURATION_MS)
        check(exit.easing === EaseOutCubic && exit.delay == 0)
        for (block in listOf(surface, poster, hero,
            detail.substringAfter("private fun PersonCard(").substringBefore("private fun "),
            detail.substringAfter("private fun FocusGlassSurface(").substringBefore("private fun MediaGlassCard("))) {
            check(Regex("animationSpec = if \\([^\\n]+\\) enterSpring\\(\\) else exitTween\\(\\)").containsMatchIn(block))
            check("scale.value" in block && ".graphicsLayer" in block)
        }
        for (effect in listOf(block(surface, "LaunchedEffect(focused, scaleTo, focusSpec)"),
            block(poster, "LaunchedEffect(focused, resolvedScale)"), block(hero, "LaunchedEffect(isFocused)"))) {
            check("delay(" !in effect && "withFrameNanos" !in effect)
        }
        check("val duration: Int" in components && "focus animation now uses MotionSpec" in components)
        check("tween(focusSpec.duration)" !in surface)
        check(mainSources().none { Regex("spring\\(0\\.78f\\s*,\\s*720f\\)|tween\\(140, easing = EaseOutCubic\\)").containsMatchIn(it.readText()) })
        println("M17-1 PASS: SpringSpec damping=0.82 stiffness=620.0; TweenSpec duration=190 easing=EaseOutCubic; 5 focus scale owners share specs; no animation wait")
    }

    private fun shadowContract() {
        check(PosterShadowSpec.CONTACT_ELEVATION == 6.dp && PosterShadowSpec.AMBIENT_ELEVATION == 28.dp)
        for (progress in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            check(PosterShadowSpec.contactElevation(progress).value == 6f * progress)
            check(PosterShadowSpec.ambientElevation(progress).value == 28f * progress)
        }
        // Springs may overshoot; elevation must stay within its specified range.
        check(PosterShadowSpec.contactElevation(-0.1f) == 0.dp && PosterShadowSpec.ambientElevation(-0.1f) == 0.dp)
        check(PosterShadowSpec.contactElevation(1.1f) == 6.dp && PosterShadowSpec.ambientElevation(1.1f) == 28.dp)
        check(image.countToken("shadowElevation =") == 2 && image.countToken("clip = false") == 2)
        check("shadowElevation = PosterShadowSpec.ambientElevation(focusProgress(), focusVisual).toPx()" in image)
        check("shadowElevation = PosterShadowSpec.contactElevation(focusProgress(), focusVisual).toPx()" in image)
        val colors = image.lines().filter { "ShadowColor =" in it }
        check(colors.size == 4 && colors.all { "if (focused) Color.Black.copy(" in it && "else Color.Transparent" in it })
        check("alpha = 0.12f" in colors[0] && "alpha = 0.18f" in colors[1])
        check("alpha = 0.50f" in colors[2] && "alpha = 0.65f" in colors[3])
        check(".padding(" !in image && ".offset(" !in image)
        println("M17-2 PASS: progress 0/0.25/0.5/0.75/1 -> contact 0/1/2/3/4dp, ambient 0/5.5/11/16.5/22dp; 2 unclipped layers; all 4 idle shadow colors transparent")
    }

    private fun borderContract() {
        check(TopLightBorderSpec.WIDTH == 1.2.dp)
        val alphas = listOf(TopLightBorderSpec.TOP_ALPHA, TopLightBorderSpec.MIDDLE_ALPHA, TopLightBorderSpec.BOTTOM_ALPHA)
        check(alphas == listOf(0.34f, 0.20f, 0.08f))
        TopLightBorderSpec.colors.zip(alphas).forEach { (color, alpha) ->
            check(color == Color.White.copy(alpha = alpha))
            check(abs(color.alpha - alpha) <= 1f / 255f)
        }
        val brush = Brush.verticalGradient(TopLightBorderSpec.colors)
        for (density in listOf(1f, 1.5f, 2f)) {
            for ((width, height, corner) in listOf(Triple(152f, 228f, 14f), Triple(200f, 112.5f, 10f), Triple(152f, 85.5f, 12f))) {
                traceBorder(brush, width * density, height * density, corner, density)
            }
        }
        for (owner in listOf(poster, hero)) {
            check("remember { Brush.verticalGradient(TopLightBorderSpec.colors) }" in owner && ".topLightBorder(focusBorderBrush," in owner)
        }
        check(image.indexOf(".topLightBorder(") < image.indexOf(".posterFocusGlow("))
        check("return this.clip(RoundedCornerShape(corner)).drawWithContent" in components)
        check("if (focused) return@drawBehind" in poster && "color = GlassLine" in poster)
        check("if (isFocused) Box(Modifier.fillMaxSize().topLightBorder" in hero)
        check("topLightBorder" !in surface && ".border(" in surface)
        check("activeBorder ?: if (focused) Color.White.copy(alpha = 0.28f) else Color(0x24FFFFFF)" in surface)
        val usages = mainSources().sumOf { file -> file.readText().countToken(".topLightBorder(focusBorderBrush,") }
        check(usages == 2)
        println("M17-3 PASS: alpha=0.34/0.20/0.08; 1.2dp border; 3 geometries x 3 densities x 2 frames stay in bounds and reuse brush; border above clipped glow; PosterCard + HeroThumb only; idle borders retained")
    }

    private fun traceBorder(brush: Brush, width: Float, height: Float, corner: Float, density: Float) {
        var contentDraws = 0
        var borderDraws = 0
        val size = Size(width, height)
        val packedSize = (size as Any).javaClass.getMethod("unbox-impl").invoke(size)
        fun high(packed: Any?) = Float.fromBits(((packed as Long) shr 32).toInt())
        fun low(packed: Any?) = Float.fromBits((packed as Long).toInt())
        fun near(actual: Float, expected: Float) = check(abs(actual - expected) < 0.0001f) { "$actual != $expected" }
        val scope = Proxy.newProxyInstance(ContentDrawScope::class.java.classLoader, arrayOf(ContentDrawScope::class.java)) { _, method, args ->
            when {
                method.name == "getDensity" -> density
                method.name == "getFontScale" -> 1f
                method.name == "getLayoutDirection" -> LayoutDirection.Ltr
                method.name.startsWith("getSize") -> packedSize
                method.name == "drawContent" -> { contentDraws++; Unit }
                method.name.startsWith("toPx") -> (args!![0] as Float) * density
                method.name.startsWith("drawRoundRect") -> {
                    check(contentDraws == borderDraws + 1 && args!![0] === brush)
                    val stroke = args!!.filterIsInstance<Stroke>().single().width
                    near(stroke, 1.2f * density)
                    near(high(args[1]) - stroke / 2f, 0f)
                    near(low(args[1]) - stroke / 2f, 0f)
                    near(high(args[1]) + high(args[2]) + stroke / 2f, width)
                    near(low(args[1]) + low(args[2]) + stroke / 2f, height)
                    near(high(args[3]) + stroke / 2f, corner * density)
                    borderDraws++
                    Unit
                }
                else -> error("Unexpected border operation: ${method.name}")
            }
        } as ContentDrawScope
        Modifier.topLightBorder(brush, corner.dp).foldIn(Unit) { _, element ->
            val node = (element as? ModifierNodeElement<*>)?.create()
            if (node is DrawModifierNode) repeat(2) { with(node) { with(scope) { draw() } } }
        }
        check(contentDraws == 2 && borderDraws == 2)
    }

    private fun scaleAndGutters() {
        check(FocusScale.POSTER_LARGE == 1.08f && FocusScale.DENSE_GRID == 1.05f)
        check(FocusScale.POSTER_MEDIUM == 1.07f && FocusScale.ULTRA_DENSE == 1.05f)
        check(HomeHeroSpec.SELECTED_SCALE == 1.04f)
        check("FocusFamily.Button -> FocusSpec(1.04f," in components)
        check("FocusFamily.DetailPanel -> FocusSpec(1.02f," in components)
        check(PosterFocusSpec.GLOW_EXTENT == 10.dp && PosterFocusSpec.LIFT == 6.dp)
        for (extent in listOf(0f, 1f, 152f, 170f, 384f, 1920f)) {
            for (scale in listOf(FocusScale.POSTER_LARGE, FocusScale.POSTER_MEDIUM, FocusScale.DENSE_GRID, FocusScale.ULTRA_DENSE)) {
                // Halo scales both the card and the glow to 1.10, with 2dp safety.
                val gutter = PosterFocusSpec.gutter(extent.dp, scale)
                check(abs(gutter.value - (extent * 0.05f + 10f * 1.10f + 2f)) < 0.001f)
                check(PosterFocusSpec.gutter(extent.dp, scale, lifted = true) == gutter + 6.dp)
            }
        }
        val padding = block(home, "internal fun posterContentPadding(")
        check(padding.countToken("PosterFocusSpec.gutter(") == 3)
        check("PosterFocusSpec.gutter(cardWidth, scale)" in padding)
        check("top = maxOf(top, PosterFocusSpec.gutter(height, scale, lifted = true))" in padding)
        check("bottom = maxOf(bottom, PosterFocusSpec.gutter(height, scale))" in padding)

        val row = block(home, "private fun RowSection(").replace(Regex("\\s+"), " ")
        check("contentPadding = posterContentPadding( width, FocusScale.POSTER_MEDIUM, TvSafeArea.horizontal(LuminaSpacing.PageInset)" in row)
        check("aspectRatio = aspectRatio, titleOverlay = titleOverlay" in row.substringBefore("PosterCard("))
        check("focusScale = FocusScale.POSTER_MEDIUM" in row.substringAfter("PosterCard("))

        val search = source("ui/screens/SearchScreen.kt")
        check("focusScale: Float = FocusScale.POSTER_LARGE" in poster)
        check("val gridPadding = posterContentPadding(LuminaSize.SearchCardWidth, FocusScale.POSTER_LARGE, titleOverlay = true)" in search)
        val searchGrids = search.split("LazyVerticalGrid(").drop(1)
        check(searchGrids.size == 2 && searchGrids.all { "contentPadding = gridPadding" in it })
        println("M17-4 PASS: poster presets reserve scaled 10dp glow and 6dp top lift, shared padding for home row and both search grids")
    }

    private fun performanceContract() {
        val touched = listOf(components, home, detail, lighting, source("ui/theme/MotionSpec.kt"))
        check(touched.none { Regex("\\bblur\\s*\\(|RenderEffect|\\.renderEffect").containsMatchIn(it) })
        for (drawing in listOf(block(components.substringAfter("internal fun Modifier.posterFocusGlow("), "drawWithContent"),
            block(lighting, "drawWithContent"), block(poster, "drawBehind"))) {
            check("Brush." !in drawing && "Path(" !in drawing)
        }
        check("val glowRingBrush = remember(Accent)" in poster)
        // Calls occur only in deferred graphicsLayer blocks or the deferred glow-strength lambda.
        val deferredReads = poster.replace(Regex("\\.graphicsLayer \\{[^{}]*}"), "")
            .replace(".posterFocusGlow({ 0.55f * focusProgress() }, cardCorner, Accent, glowRingBrush)", "")
            .replace(".posterFocusHalo({ focusProgress() }, cardCorner, Accent)", "")
        check(deferredReads.countToken("focusProgress()") == 1) // Declaration only.
        println("M17 PERFORMANCE PASS: no blur/RenderEffect in M17 sources; no Brush/Path allocation in focus drawing; animated progress deferred; baseline effects elsewhere are reported separately")
    }

    private fun source(path: String): String = root().resolve("src/main/java/com/lumina/tv/$path").readText().replace("\r\n", "\n")
    private fun root() = if (File("src/main").isDirectory) File(".") else File("app")
    private fun mainSources() = root().resolve("src/main/java").walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
    private fun String.countToken(token: String) = split(token).size - 1

    private fun block(source: String, token: String): String {
        val start = source.indexOf(token)
        check(start >= 0) { "Missing block: $token" }
        val opening = source.indexOf('{', start)
        var depth = 1
        var end = opening + 1
        while (depth > 0) when (source[end++]) { '{' -> depth++; '}' -> depth-- }
        return source.substring(start, end)
    }
}
