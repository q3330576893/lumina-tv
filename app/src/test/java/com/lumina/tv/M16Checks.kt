package com.lumina.tv

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.components.*
import com.lumina.tv.ui.screens.*
import com.lumina.tv.ui.theme.*
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.CancellationException

/** Runs production policies; source checks cover page wiring and guard bypasses. */
object M16Checks {
    private val root = if (File("src/main").isDirectory) File(".") else File("app")
    private val ui = root.resolve("src/main/java/com/lumina/tv/ui")
    private fun source(path: String) = ui.resolve(path).readText().replace("\r\n", "\n")
    private fun close(actual: Float, expected: Float) = check(abs(actual - expected) < 0.001f) { "$actual != $expected" }

    @JvmStatic fun main(args: Array<String>) {
        check(progressTarget(Float.NaN, 10) == null && progressTarget(1f, 0) == null)
        check(progressTarget(-1f, 10) == 0L && progressTarget(2f, 10) == 10L)
        check(progressTarget(0.5f, 120000) == 60000L)
        val row = source("screens/settings/SettingsRows.kt").substringAfter("fun ToggleRow(").substringBefore("ToggleControl(checked)")
        check("role = Role.Switch" in row && "toggleableState = ToggleableState(checked)" in row)
        check("setProgress {" in source("screens/PlayerOptions.kt"))
        safeArea()
        typeFloor()
        widths()
        recovery()
        wiring()
        println("M16 PASS items=4: inset max merge; semantic font floor; available-width policy; observed focus recovery")
        println("M16 device D-pad / 720p legibility / 1080p text bounds: NOT_VERIFIED")
    }

    private fun safeArea() {
        for (existing in listOf(0, 20, 32, 34, 40, 48, 64)) {
            close(TvSafeArea.horizontal(existing.dp).value, maxOf(existing, 48).toFloat())
            close(TvSafeArea.vertical(existing.dp).value, maxOf(existing, 27).toFloat())
        }
        val pages = listOf("HomeScreen.kt", "SearchScreen.kt", "FavoritesScreen.kt", "DetailScreen.kt", "settings/SettingsScreen.kt")
        for (page in pages) check("TvSafeArea." in source("screens/$page")) { "$page missing safe area" }
        val home = source("screens/HomeScreen.kt")
        for (section in listOf("Hero", "NavBar", "MediaLibrary", "RowSection")) {
            check("TvSafeArea." in home.substringAfter("private fun $section(").substringBefore("\nprivate fun ")) { "$section missing root inset" }
        }
        check("TvSafeArea" !in com.lumina.tv.playerScreenSource())
        check("applyTvSubtitleInsets(subtitlePosition)" in com.lumina.tv.playerScreenSource())
        check("playerControlsPadding(horizontal = LuminaSpacing.PlayerEdge, vertical = LuminaSpacing.Panel)" in com.lumina.tv.playerScreenSource() && LuminaSpacing.PlayerEdge == 36.dp && LuminaSpacing.Panel == 18.dp)
        val doubleInset = Regex("(?:\\d+\\.dp\\s*\\+\\s*TvSafeArea|TvSafeArea\\.(?:Horizontal|Vertical)\\s*\\+\\s*\\d+\\.dp)")
        for (file in ui.walkTopDown().filter { it.extension == "kt" }) check(!doubleInset.containsMatchIn(file.readText())) { file.path }
        println("M16-1 PASS pages=Home/Hero/Nav/Resume/Posters/MediaLibrary/Search/Favorites/Detail/Settings; H=48 V=27; max merge 7 cases; Player video excluded")
        check("val horizontalInset = TvSafeArea.horizontal(LuminaSpacing.Xxxl)" in home && LuminaSpacing.Xxxl == 32.dp)
        check("val horizontalInset = TvSafeArea.horizontal(40.dp)" in source("screens/FavoritesScreen.kt"))
        println("M16-1 PASS grid safe-area coverage extended by M24")
    }

    private fun typeFloor() {
        close(TvTypeFloor.Body.value, 14f)
        close(TvTypeFloor.Secondary.value, 12f)
        close(TvTypeFloor.NeverBelow.value, 12f)
        val styles = LuminaType::class.java.declaredMethods
            .filter { it.parameterCount == 0 && it.returnType == TextStyle::class.java }
            .associate { it.name.removePrefix("get") to (it.invoke(LuminaType) as TextStyle) }
        (listOf(TypeScale.sp9, TypeScale.sp10, TypeScale.sp11, TypeScale.caption.fontSize) +
            styles.filterKeys { it != "Caption" }.values.map { it.fontSize }).forEach { check(it.value >= 12f) }
        val violations = ui.walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            val text = file.readText()
            // Only the exact reserved Caption declaration may be below 12sp. Current
            // cards still use 12sp aliases; adopting Caption is a separate visual change.
            val floorText = if (file == ui.resolve("theme/LuminaType.kt")) {
                text.replace("val Caption = TextStyle(fontSize = 11.sp, lineHeight = 14.sp)", "")
            } else text
            val literals = Regex("""fontSize\s*=\s*([0-9.]+)\.sp""").findAll(floorText)
                .filter { it.groupValues[1].toFloat() < 12f }.map { file.path + ":" + it.value }
            val references = Regex("""\bLuminaType\.(\w+)""").findAll(text)
                .filter { styles.getValue(it.groupValues[1]).fontSize.value < 12f }
                .map { file.path + ":" + it.value }
            literals + references
        }.toList()
        check(violations.isEmpty() && LuminaType.Caption.fontSize.value == 11f &&
            LuminaType.Caption.lineHeight.value == 14f) { violations.joinToString() }
        val chip = source("screens/SearchScreen.kt").substringAfter("private fun FilterChip(")
        check("fontSize = TvTypeFloor.Body" in chip && "heightIn(min = 32.dp)" in chip && "widthIn(min = 54.dp)" in chip)
        check("maxLines = maxLines, overflow = TextOverflow.Ellipsis" in chip)
        check("maxLines = 3" in source("screens/SearchScreen.kt").substringAfter("FilterChip(entry.take(12), false,"))
        val poster = source("components/Components.kt").substringAfter("if (!titleOverlay) {")
        check(".height(36.dp)" in poster && "lineHeight = 20.sp" in poster && "fontSize = 14.sp" in poster)
        check("maxLines = 1" in poster && "overflow = TextOverflow.Ellipsis" in poster)
        val settings = source("screens/settings/SettingsTokens.kt")
        check("GroupLabelSize = TypeScale.sp16" in settings && "RowTitleSize = TypeScale.sp16" in settings)
        println("M16-2 PASS ui literal/token violations=0; reserved Caption=11sp/14sp without consumers; 9/10/11 aliases=12sp; chip=14sp natural min bounds; poster title=14sp/20sp in 26dp; settings titles=16sp")
    }

    private fun widths() {
        for ((width, visible) in listOf(640 to 4.5f, 864 to 5.5f, 960 to 5.5f, 1280 to 6.5f)) {
            val spec = HomeHeroSpec.forWidth(width.dp)
            close(spec.visibleCount, visible)
            close(spec.cardWidth.value / spec.cardHeight.value, 16f / 9f)
            close(spec.cardHeight.value, spec.cardWidth.value * 0.5625f)
            check(spec.scale <= 1.25f)
            if (visible == 5.5f) {
                check(spec.cardWidth == 152.dp && spec.rowWidth == 916.dp)
            } else check(spec.rowWidth.value + 8f <= width)
            if (width == 960) close(spec.cardWidth.value, 152f)
            val resume = spec.rowCardWidth(170.dp).value
            check((width + 16f) / (resume + 16f) >= 4f)
            if (width == 640) close(spec.cardWidth.value, 126.22222f)
            if (width == 1280) close(spec.cardWidth.value, 180.92308f)
            for (base in listOf(130.dp, 150.dp, 170.dp, 280.dp)) {
                check(spec.rowCardWidth(base) == if (visible == 5.5f) base else base * spec.scale)
            }
            // Hero uses 4dp padding around each edge of its LazyRow for the 1.04 focus scale.
            check(spec.cardWidth.value * (HomeHeroSpec.SELECTED_SCALE - 1f) / 2f <= 4f)
            check(spec.cardHeight.value * (HomeHeroSpec.SELECTED_SCALE - 1f) / 2f <= 4f)
            println("M16-3 PASS available=${width}dp card=${spec.cardWidth.value}x${spec.cardHeight.value} visible=${spec.visibleCount} row=${spec.rowWidth.value} resume=${resume}dp scale=${spec.scale}")
        }
        // M25: safe margins constrain the viewport, not the middle tier's fixed card width.
        val overscan = HomeHeroSpec.forWidth(864.dp)
        check(overscan.visibleCount == 5.5f && overscan.cardWidth.value == 152f)
        close(overscan.cardWidth.value, 152f)
        close(overscan.rowWidth.value, 916f)
        check(overscan.rowWidth > 864.dp)
        check(overscan.rowCardWidth(170.dp) == 170.dp)
        check(HomeHeroSpec.forWidth(960.dp).cardWidth == 152.dp)
        val compact = HomeHeroSpec.forWidth(640.dp)
        check(compact.rowCardWidth(170.dp) == 170.dp * compact.scale)
        check(HomeHeroSpec.CORNER == 12f && HomeHeroSpec.BORDER == 3f && HomeHeroSpec.SELECTED_SCALE == 1.04f && HomeHeroSpec.COUNT == 24)
        println("M18 CONTRACT PASS corner=${HomeHeroSpec.CORNER} border=${HomeHeroSpec.BORDER} selectedScale=${HomeHeroSpec.SELECTED_SCALE} count=${HomeHeroSpec.COUNT}; 16:9 and 4dp focus padding preserved; other horizontal row bases=130/150/170/280dp unchanged at 5.5")

        val minimum = HomeHeroSpec.forWidth(720.dp)
        check(minimum.visibleCount == 4.5f)
        close(minimum.scale, 0.94736844f)
        close(minimum.cardWidth.value, 144f)
        close(minimum.rowWidth.value, 712f)
        check(minimum.rowWidth <= 720.dp)
        println("M18 LIMIT RESOLVED available=720dp visible=${minimum.visibleCount} scale=${minimum.scale} card=${minimum.cardWidth.value} row=${minimum.rowWidth.value} overflow=${(minimum.rowWidth.value - 720f).coerceAtLeast(0f)}dp; 4.5-card tier eliminates overflow")

        val threshold = HomeHeroSpec.forWidth(840.dp)
        check(threshold.visibleCount == 5.5f && threshold.scale == 1f)
        close(threshold.cardWidth.value, 152f)
        close(threshold.rowWidth.value, 916f)
        check(threshold.rowWidth > 840.dp)
        val belowThreshold = HomeHeroSpec.forWidth(839.dp)
        check(belowThreshold.visibleCount == 4.5f)
        close(belowThreshold.cardWidth.value, 152f)
        close(belowThreshold.rowWidth.value, 748f)
        check(HomeHeroSpec.VISIBLE_COUNT == 5.5f)
        for (width in listOf(640, 720, 800, 839, 840, 864, 960, 1280)) {
            val spec = HomeHeroSpec.forWidth(width.dp)
            if (spec.visibleCount == 5.5f) {
                check(spec.cardWidth == 152.dp && spec.rowWidth == 916.dp)
                check((spec.rowWidth > width.dp) == (width < 916))
            } else check(spec.rowWidth <= width.dp) {
                "Scaled Hero tier overflows: available=${width}dp visible=${spec.visibleCount} card=${spec.cardWidth.value} row=${spec.rowWidth.value}"
            }
            println("M18B WIDTH available=$width visible=${spec.visibleCount} card=${spec.cardWidth.value} row=${spec.rowWidth.value} fits=${spec.rowWidth <= width.dp}")
        }
        val policy = source("screens/HomeHeroCarousel.kt")
        val home = source("screens/HomeScreen.kt")
        check("availableWidth < 840.dp" in policy && "availableWidth >= 1120.dp" in policy)
        check("720.dp" !in home && "840.dp" !in home && "1120.dp" !in home)
        check(home.split("HomeHeroSpec.forWidth(").size == 3) // Hero and RowSection only.
        check("Modifier.size(rowLayout.cardWidth, rowLayout.cardHeight)" in home)
        check("val width = HomeHeroSpec.forWidth(maxWidth - TvSafeArea.Horizontal * 2).rowCardWidth(baseWidth)" in home)
        val hero = home.substringAfter("private fun Hero(").substringBefore("private fun HeroThumbnail(")
        check("HomeHeroSpec.forWidth(heroWidth - TvSafeArea.Horizontal * 2)" in hero)
        check("val focusPadding = LuminaSpacing.Xs" in hero && "contentPadding = PaddingValues(focusPadding)" in hero && LuminaSpacing.Xs == 4.dp)
        check("focusGutter(" !in hero)
    }

    private fun recovery() {
        val nodes = listOf(TvFocusNode("current", 0f, 0f), TvFocusNode("near", 10f, 0f), TvFocusNode("far", 40f, 0f), TvFocusNode("left", -1f, 0f))
        val chain = focusRecoveryChain("current", FocusDirection.Right, nodes, "missing", "entry", "nav")
        check(chain == listOf("missing", "near", "far", "left", "entry", "nav"))
        check(focusRecoveryChain("current", FocusDirection.Left, nodes).first() == "left")
        check(focusRecoveryChain("removed", FocusDirection.Down, emptyList<TvFocusNode<String>>(), entry = "entry", navigation = "nav") == listOf("entry", "nav"))
        val calls = mutableListOf<String>()
        val logs = mutableListOf<String>()
        // A real unattached Compose requester, then an attached target represented by a checked adapter result.
        val missing = FocusRequester()
        check(attemptFocusRecovery(FocusDirection.Right, chain, request = {
            calls += it
            if (it == "missing") { missing.requestFocus(); false } else it == "near"
        }, log = logs::add))
        check(calls == listOf("missing", "near") && logs.any { "unattached" in it })
        logs.clear()
        check(!attemptFocusRecovery(FocusDirection.Down, listOf("a", "b"), { false }, logs::add))
        val rejected = mutableListOf<String>()
        check(!attemptFocusRecovery(FocusDirection.Down, listOf("a", "b"), { rejected += it; false }))
        check(rejected == listOf("a", "b"))
        try {
            attemptFocusRecovery(FocusDirection.Up, listOf("a"), { throw CancellationException("cancelled") }, logs::add)
            error("cancellation swallowed")
        } catch (_: CancellationException) { }
        val rows = listOf(HomeFocusRow("view-a", listOf("poster-0", "poster-1"), 1))
        check(homeDownTargets(rows).first() == HomeFocusTarget("view-a", "poster-0"))
        println("M16-4 PASS real unattached requester -> near=true; all rejected -> false+exhausted log; cancellation propagated; empty resume -> first poster")
    }

    private fun wiring() {
        for (file in ui.walkTopDown().filter { it.extension == "kt" && it.name != "TvFocusGuard.kt" }) {
            val code = file.readText()
            check(".requestFocus()" !in code) { "Unchecked focus API: $file" }
            check("import androidx.compose.ui.focus.focusRequester" !in code) { "Unobserved requester: $file" }
            check("import androidx.compose.material3.AlertDialog" !in code && "import androidx.compose.ui.window.Dialog\n" !in code) { "Unguarded dialog: $file" }
        }
        for (page in listOf("HomeScreen", "SearchScreen", "FavoritesScreen", "DetailScreen", "LoginScreen", "PlayerScreen", "settings/SettingsScreen"))
            check("TvFocusBoundary(" in (if (page == "PlayerScreen") com.lumina.tv.playerScreenSource() else source("screens/$page.kt"))) { "Missing page guard: $page" }
        val guard = source("components/TvFocusGuard.kt")
        check("requester.requestFocus()\n        observedFocus[requester] == true" in guard)
        check("listOfNotNull(trigger, parent.entry, parent.navigation)" in guard)
        check("TvFocusBoundary(inheritNavigation = false)" in guard && "clearFocus(" !in guard)
        check("if (lostCurrent && region != null)" in guard && "if (observedFocus[region.current] != true)" in guard)
        check("focusManager.clearFocus" !in source("components/Components.kt"))
        println("M16-4 WIRING PASS all UI requests observed; page/Dialog/AlertDialog/DropdownMenu regions; opener/entry/navigation restoration")
    }
}
