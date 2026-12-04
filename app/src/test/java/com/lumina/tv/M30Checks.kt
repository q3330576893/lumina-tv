package com.lumina.tv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.glass.*
import java.io.File

/** Tests the production policy, not Android stubs or a duplicate decision table. */
object M30Checks {
    @JvmStatic fun main(args: Array<String>) = run()
    private val app = if (File("src/main").isDirectory) File(".") else File("app")
    private val root = app.resolve("src/main/java/com/lumina/tv")
    private fun source(path: String) = root.resolve(path).readText()

    fun run() {
        check(GlassLevel.entries.map { it.name }.toSet() == setOf("Extreme", "Standard", "Basic", "Off"))
        check(automaticGlassLevel(33, false, true) == GlassLevel.Extreme)
        check(automaticGlassLevel(31, false, true) == GlassLevel.Standard)
        check(automaticGlassLevel(26, false, true) == GlassLevel.Basic)
        check(automaticGlassLevel(33, true, true) == GlassLevel.Standard)
        for (sdk in listOf(26, 30, 31, 32, 33, 36)) {
            check(automaticGlassLevel(sdk, false, false) == GlassLevel.Off)
            for (pref in listOf("auto", "extreme", "standard", "basic", "off")) {
                val policy = GlassPolicy()
                check(policy.resolve(sdk, false, false, pref, false) == GlassLevel.Off)
                check(policy.resolve(sdk, false, true, pref, true) <= GlassLevel.Standard)
            }
        }
        check(!glassLowMemory(false, 192))
        check(glassLowMemory(false, 191))
        check(glassLowMemory(true, 512))
        val policy = GlassPolicy()
        check(policy.resolve(33, false, true, "auto", true) == GlassLevel.Standard)
        check(policy.resolve(33, false, true, "auto", false) == GlassLevel.Extreme)
        check(policy.resolve(33, false, true, "basic", true) == GlassLevel.Basic)
        check(policy.resolve(26, false, true, "extreme", false) == GlassLevel.Basic)
        check(policy.resolve(33, true, true, "extreme", false) == GlassLevel.Standard)
        check(policy.resolve(33, false, true, "off", false) == GlassLevel.Off)
        framesAndSession()
        layers()
        contrast()
        callSites()
        println("M30 PASS levels=4 auto=33/31/26 playback<=standard rollingWindow=60 slowThreshold=10@>32ms sessionCeiling=sticky maxLayers=3 contrast>=4.5")
    }

    private fun framesAndSession() {
        val policy = GlassPolicy()
        repeat(50) { check(policy.frame(16_000_000, GlassLevel.Extreme) == null) }
        repeat(9) { check(policy.frame(33_000_000, GlassLevel.Extreme) == null) }
        check(policy.frame(33_000_000, GlassLevel.Extreme) == GlassLevel.Standard)
        repeat(300) { check(policy.frame(16_000_000, GlassLevel.Standard) == null) }
        for (pref in listOf("off", "basic", "auto", "extreme")) {
            check(policy.resolve(36, false, true, pref, false) <= GlassLevel.Standard)
        }
        policy.resetFrames() // Preference, route and window changes must not lift the ceiling.
        check(policy.resolve(33, false, true, "extreme", false) == GlassLevel.Standard)
        repeat(59) { check(policy.frame(33_000_000, GlassLevel.Standard) == null) }
        check(policy.frame(33_000_000, GlassLevel.Standard) == GlassLevel.Basic)
        repeat(59) { check(policy.frame(33_000_000, GlassLevel.Basic) == null) }
        check(policy.frame(33_000_000, GlassLevel.Basic) == GlassLevel.Off)
        check(policy.resolve(36, false, true, "extreme", false) == GlassLevel.Off)
        repeat(120) { check(policy.frame(100_000_000, GlassLevel.Off) == null) }

        val exactThreshold = GlassPolicy()
        repeat(120) { check(exactThreshold.frame(32_000_000, GlassLevel.Extreme) == null) }
        repeat(9) { check(exactThreshold.frame(33_000_000, GlassLevel.Extreme) == null) }
        repeat(60) { check(exactThreshold.frame(16_000_000, GlassLevel.Extreme) == null) }
        // Rolling window trips after sample 61, not only at fixed 60-frame boundaries.
        val rolling = GlassPolicy()
        repeat(51) { rolling.frame(16_000_000, GlassLevel.Extreme) }
        repeat(9) { check(rolling.frame(33_000_000, GlassLevel.Extreme) == null) }
        check(rolling.frame(33_000_000, GlassLevel.Extreme) == GlassLevel.Standard)
        val changedLevel = GlassPolicy()
        repeat(59) { changedLevel.frame(33_000_000, GlassLevel.Extreme) }
        check(changedLevel.frame(33_000_000, GlassLevel.Standard) == null)
        check(changedLevel.sessionCeiling == GlassLevel.Extreme)

        // Independent rollback switches cannot accidentally re-enable a disabled path.
        for (extreme in listOf(true, false)) for (standard in listOf(true, false)) for (basic in listOf(true, false)) {
            val rollout = GlassPolicy(GlassRollout(extreme, standard, basic))
            val level = rollout.resolve(33, false, true, "auto", false)
            check(level == when { extreme -> GlassLevel.Extreme; standard -> GlassLevel.Standard; basic -> GlassLevel.Basic; else -> GlassLevel.Off })
        }
    }

    private fun layers() {
        val budget = GlassLayerBudget()
        val owners = List(20) { Any() }
        owners.forEach { owner ->
            budget.acquire(owner)
            budget.acquire(owner) // Recomposition must not consume another slot.
            check(owners.count(budget::permits) <= 3)
            check(budget.activeCount <= GlassLayerBudget.MAX_LAYERS)
        }
        check(owners.take(3).all(budget::permits))
        check(!budget.permits(owners[3]))
        owners.forEach { owner ->
            budget.release(owner)
            check(owners.count(budget::permits) <= 3)
        }
        check(budget.activeCount == 0)
        budget.acquire(owners.last())
        check(budget.permits(owners.last()))
    }

    private fun contrast() {
        var minimum = Float.MAX_VALUE
        for (requested in listOf(Color(0xFF0A0A0C), Color(0xFF151C2E), Color(0xFF1B2438), Color.White, Color.Transparent)) {
            val tint = readableGlassTint(requested)
            for (backdrop in listOf(Color.Black, Color.White, Color.Red, Color.Green, Color.Blue)) {
                val background = Color.White.copy(alpha = GLASS_CENTRE_LIGHT).compositeOver(tint.compositeOver(backdrop))
                for (text in listOf(TextMain, TextSub, TextMain.copy(alpha = 0.6f))) {
                    val ratio = glassContrast(text, background)
                    minimum = minOf(minimum, ratio)
                    check(ratio >= GLASS_MIN_CONTRAST) { "Glass text contrast=$ratio tint=$tint" }
                }
            }
        }
        println("M30 CONTRAST PASS min=$minimum primary+secondary+60%-alpha labels over black/white/RGB backdrops")
    }

    private fun callSites() {
        check("content.eval" in LIQUID_GLASS_AGSL && "refractStrength" in LIQUID_GLASS_AGSL)
        check("offset * 1.02" in LIQUID_GLASS_AGSL && "offset * 0.98" in LIQUID_GLASS_AGSL)
        val renderer = source("ui/theme/glass/LiquidGlass.kt")
        for (level in GlassLevel.entries) check("GlassLevel.${level.name} ->" in renderer)
        check("backdrop.renderEffect = RenderEffect.createRuntimeShaderEffect" in renderer && "foreground.record" in renderer)
        check(renderer.indexOf("shader.setFloatUniform(\"size\"") < renderer.indexOf("backdrop.renderEffect ="))
        check("Build.VERSION.SDK_INT >= 31" in renderer && "Build.VERSION.SDK_INT >= 33" in renderer)
        val runtime = source("ui/theme/glass/GlassRuntime.kt")
        check("FrameMetrics.TOTAL_DURATION" in runtime && "removeOnFrameMetricsAvailableListener" in runtime)
        check("reason=jank" in runtime && "reason=playback" in runtime && "PageLog.add" in runtime)
        val expected = mapOf(
            "ui/screens/HomeScreen.kt" to 2,
            "ui/screens/settings/SettingsScreen.kt" to 1,
            "ui/screens/settings/SettingsNavigation.kt" to 1,
            "ui/screens/player/PlayerControlsOverlay.kt" to 1,
            "ui/screens/player/PlayerQuickPanel.kt" to 1,
            "ui/screens/player/PlayerOptionsMenu.kt" to 1,
            "ui/screens/player/PlayerEpisodePrompts.kt" to 1,
            "ui/screens/player/PlayerErrorState.kt" to 1,
            "ui/screens/player/PlayerOsd.kt" to 1,
            "ui/components/TvFocusGuard.kt" to 2,
            "ui/screens/DetailScreen.kt" to 2,
        )
        val calls = Regex("""\.liquidGlass\(""")
        val actual = root.resolve("ui").walkTopDown().filter { it.extension == "kt" && "theme/glass" !in it.invariantSeparatorsPath }
            .mapNotNull { file -> calls.findAll(file.readText()).count().takeIf { it > 0 }?.let { file.relativeTo(root).invariantSeparatorsPath to it } }.toMap()
        check(actual == expected) { "Review glass application scope: $actual" }
        val home = source("ui/screens/HomeScreen.kt")
        check("liquidGlass" !in home.substringAfter("private fun HeroThumb("))
        check("liquidGlass" !in source("ui/components/Components.kt"))
        check(".hazeEffect(" !in source("ui/components/Components.kt")) // No unbudgeted legacy effects.
        check("PlayerGlassVisibility()" in source("ui/screens/player/PlayerScreen.kt"))
        check("GlassRuntime.effectiveLevel.label" in source("ui/screens/settings/SettingsAppearance.kt"))
        println("M30 SOURCE PASS applied=${actual.values.sum()} sites, allowlisted navigation/controls/modals only; poster/thumb/list/fullscreen effects=0; runtime layers<=3")
    }
}
