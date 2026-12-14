package com.lumina.tv

import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.lumina.tv.ui.components.FocusScale
import com.lumina.tv.ui.screens.mediaGridCardWidth
import com.lumina.tv.ui.screens.posterContentPadding
import com.lumina.tv.ui.theme.PosterFocusSpec
import com.lumina.tv.ui.theme.TvSafeArea
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import java.io.File
import kotlin.math.abs

internal object M24GridChecks {
    private val root = if (File("src/main").isDirectory) File(".") else File("app")
    private fun source(name: String) = root.resolve("src/main/java/com/lumina/tv/ui/screens/$name.kt")
        .readText().replace("\r\n", "\n")
    private fun close(actual: Float, expected: Float) = check(abs(actual - expected) < 0.001f) { "$actual != $expected" }

    fun run() {
        // At this baseline the library uses 5 columns; the active favorites page uses 6 with 20dp gaps.
        val library = mediaGridCardWidth(960.dp, 5, TvSafeArea.horizontal(32.dp), 12.dp)
        val libraryWithoutSafeArea = mediaGridCardWidth(960.dp, 5, 32.dp, 12.dp)
        close(library.value, 163.2f)
        close(libraryWithoutSafeArea.value, 169.6f)
        close(mediaGridCardWidth(960.dp, 6, TvSafeArea.horizontal(32.dp), 12.dp).value, 134f)
        close(mediaGridCardWidth(960.dp, 6, 32.dp, 12.dp).value, 139.33333f)
        val favorites = mediaGridCardWidth(960.dp, 6, TvSafeArea.horizontal(40.dp), 20.dp)
        close(favorites.value, 127.33333f)
        close(mediaGridCardWidth(960.dp, 6, 40.dp, 20.dp).value, 130f)
        close(TvSafeArea.horizontal(64.dp).value, 64f)
        close(mediaGridCardWidth(960.dp, 5, TvSafeArea.horizontal(64.dp), 12.dp).value, 156.8f)

        // The complete row must fit exactly without changing the original gaps or column tiers.
        for ((width, columns) in listOf(960 to 5, 1400 to 7, 2400 to 9)) {
            val card = mediaGridCardWidth(width.dp, columns, TvSafeArea.horizontal(32.dp), 12.dp)
            close((card * columns + 12.dp * (columns - 1) + 48.dp * 2).value, width.toFloat())
        }
        for ((width, columns) in listOf(960 to 6, 1400 to 9, 2400 to 11)) {
            val card = mediaGridCardWidth(width.dp, columns, TvSafeArea.horizontal(40.dp), 20.dp)
            close((card * columns + 20.dp * (columns - 1) + 48.dp * 2).value, width.toFloat())
        }
        println("M24-1 PASS 960dp library columns=5 safe=${library.value} original=${libraryWithoutSafeArea.value}; columns=6 gap=12 safe=134.0 original=139.33333; favorites columns=6 gap=20 safe=${favorites.value} original=130.0")

        // Check both sides of the max merge, including the title below the cover.
        val height = library * 1.5f + 36.dp
        val scale = FocusScale.DENSE_GRID
        for (inset in listOf(0.dp, TvSafeArea.horizontal(32.dp))) {
            val padding = posterContentPadding(library, scale, inset, top = inset, bottom = inset)
            val side = maxOf(inset, PosterFocusSpec.gutter(library, scale))
            check(padding.calculateLeftPadding(LayoutDirection.Ltr) == side)
            check(padding.calculateRightPadding(LayoutDirection.Ltr) == side)
            check(padding.calculateTopPadding() == maxOf(inset, PosterFocusSpec.gutter(height, scale, lifted = true)))
            check(padding.calculateBottomPadding() == maxOf(inset, PosterFocusSpec.gutter(height, scale)))
        }

        val home = source("HomeScreen")
        val favoritesSource = source("FavoritesScreen").replace(Regex("\\s+"), " ")
        check(home.split("LazyVerticalGrid(").size - 1 == 3 && favoritesSource.split("LazyVerticalGrid(").size - 1 == 1)
        check(home.split("val horizontalInset = TvSafeArea.horizontal(LuminaSpacing.Xxxl)").size - 1 == 2 && LuminaSpacing.Xxxl == 32.dp)
        for (columns in listOf("libraryGridColumns", "gridColumns")) {
            val grid = home.substringAfter("val $columns = when {").substringBefore("itemsIndexed(").replace(Regex("\\s+"), " ")
            check("maxWidth < 1400.dp -> 5" in grid && "maxWidth < 2400.dp -> 7" in grid && "else -> 9" in grid)
            check("val cardWidth = mediaGridCardWidth(maxWidth, $columns, horizontalInset, LuminaSpacing.Md)" in grid && LuminaSpacing.Md == 12.dp)
            check("columns = GridCells.Fixed($columns)" in grid)
            check("contentPadding = posterContentPadding( cardWidth, FocusScale.DENSE_GRID, horizontalInset," in grid)
            check("horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Md)" in grid && LuminaSpacing.Md == 12.dp)
            check("verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Panel)" in grid && LuminaSpacing.Panel == 18.dp)
            val card = home.substringAfter("val $columns = when {").substringAfter("PosterCard(").substringBefore("onClick =")
            check("width = cardWidth" in card && "focusScale = FocusScale.DENSE_GRID" in card)
        }
        check("val horizontalInset = TvSafeArea.horizontal(40.dp)" in favoritesSource)
        check("val cardWidth = mediaGridCardWidth(maxWidth, gridColumns, horizontalInset, 20.dp)" in favoritesSource)
        check("columns = GridCells.Fixed(gridColumns)" in favoritesSource)
        check("contentPadding = posterContentPadding( cardWidth, FocusScale.POSTER_LARGE, horizontalInset, top = 12.dp, bottom = 160.dp," in favoritesSource)
        check("maxWidth < 1400.dp -> 6" in favoritesSource && "maxWidth < 2400.dp -> 9" in favoritesSource && "else -> 11" in favoritesSource)
        check("horizontalArrangement = Arrangement.spacedBy(20.dp)" in favoritesSource)
        check("verticalArrangement = Arrangement.spacedBy(32.dp)" in favoritesSource)
        val adaptive = home.substringAfter("private fun MediaLibrary(").substringBefore("\nprivate fun ").replace(Regex("\\s+"), " ")
        check("GridCells.Adaptive(LuminaSize.LibraryCardWidth)" in adaptive && LuminaSize.LibraryCardWidth == 300.dp)
        check(LuminaSpacing.HomePageInset == 34.dp && LuminaSize.LibraryCardHeight == 132.dp)
        check("val libraryScale = 1.04f" in adaptive && "scaleTo = libraryScale" in adaptive)
        check(adaptive.split("PosterFocusSpec.gutter(").size - 1 == 2)
        check("horizontal = maxOf(TvSafeArea.horizontal(LuminaSpacing.HomePageInset), PosterFocusSpec.gutter(LuminaSize.LibraryCardWidth, libraryScale))" in adaptive)
        check("vertical = maxOf(LuminaSpacing.Lg, PosterFocusSpec.gutter(LuminaSize.LibraryCardHeight, libraryScale, lifted = true))" in adaptive)
        check("verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Lg)" in adaptive && LuminaSpacing.Lg == 16.dp)
        check("horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Lg)" in adaptive && LuminaSpacing.Lg == 16.dp)
        check("32.dp * 2" !in home && "40.dp * 2" !in favoritesSource)
        val addedSafeArea = Regex("(?:\\d+\\.dp\\s*(?:\\*\\s*2\\s*)?\\+\\s*TvSafeArea|TvSafeArea\\.(?:Horizontal|horizontal\\([^)]*\\))\\s*\\+\\s*\\d+\\.dp)")
        check(!addedSafeArea.containsMatchIn(home + favoritesSource))
        println("M24-1 WIRING PASS grids=4 (Home fixed=2, Favorites fixed=1, MediaLibrary adaptive=1); max merge; original columns/gaps/focus gutter retained")
    }
}
