package com.lumina.tv

import androidx.compose.ui.unit.dp
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.ImageSizes
import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.components.MediaImageSize
import com.lumina.tv.ui.components.mediaImageSize
import com.lumina.tv.ui.components.sizedMediaImageUrl
import com.lumina.tv.ui.screens.HomeHeroSpec
import com.lumina.tv.ui.screens.homeHeroImageCandidates
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File

/** Exercise production URL construction and the final M23 request sizing path. */
object M27Checks {
    private val root = if (File("src/main").isDirectory) File(".") else File("app")
    private val sourceRoot = root.resolve("src/main/java/com/lumina/tv")
    private fun source(path: String) = sourceRoot.resolve(path).readText()

    fun run() {
        check(ImageSizes.THUMB_HEIGHT == 200)
        check(ImageSizes.POSTER_HEIGHT == 480)
        check(ImageSizes.HERO_HEIGHT == 720)
        check(ImageSizes.LIBRARY_HEIGHT == 360)
        check(ImageSizes.BACKDROP_HEIGHT == 720)

        val client = EmbyClient("https://example.invalid/emby")
        try {
            val item = MediaItem("image-item", "Image", imageTag = "primary-tag", backdropTag = "backdrop-tag")
            val thumb = mediaImageSize(HomeHeroSpec.THUMB_WIDTH.dp, HomeHeroSpec.THUMB_HEIGHT.dp, 2f,
                requestHeight = ImageSizes.THUMB_HEIGHT)
            check(thumb == MediaImageSize(356, 200))
            val thumbnailUrl = checkNotNull(client.imageUrl(item, maxHeight = ImageSizes.THUMB_HEIGHT, maxWidth = thumb.width))
            assertSize(thumbnailUrl, 356, 200)
            check(thumbnailUrl.toHttpUrl().queryParameter("tag") == "primary-tag")

            // The final URL must retain the scenario height on low/high density TVs alike.
            for (density in listOf(0.75f, 1f, 1.5f, 2f, 3f)) {
                val size = mediaImageSize(152.dp, 85.5.dp, density, requestHeight = ImageSizes.THUMB_HEIGHT)
                assertSize(checkNotNull(sizedMediaImageUrl(thumbnailUrl, size)), 356, 200)
            }
            val thumbnails = homeHeroImageCandidates(client, item, maxWidth = thumb.width, maxHeight = ImageSizes.THUMB_HEIGHT)
            check(thumbnails.map { it.source } == listOf("emby", "poster"))
            thumbnails.forEach { assertSize(it.url, 356, 200) }
            val missingTags = homeHeroImageCandidates(client, MediaItem("untagged", "Untagged"),
                maxWidth = thumb.width, maxHeight = ImageSizes.THUMB_HEIGHT)
            check(missingTags.single().source == "poster")
            assertSize(missingTags.single().url, 356, 200)

            val hero = mediaImageSize(960.dp, 540.dp, 2f, requestHeight = ImageSizes.HERO_HEIGHT)
            homeHeroImageCandidates(client, item, maxWidth = hero.width, maxHeight = ImageSizes.HERO_HEIGHT)
                .forEach { assertSize(it.url, 1280, 720) }

            val poster = mediaImageSize(150.dp, 225.dp, 2f, requestHeight = ImageSizes.POSTER_HEIGHT)
            val posterUrl = checkNotNull(client.imageUrl(item, maxHeight = ImageSizes.POSTER_HEIGHT, maxWidth = poster.width))
            assertSize(posterUrl, 320, 480)
            assertSize(checkNotNull(sizedMediaImageUrl(posterUrl, poster)), 320, 480)

            val library = mediaImageSize(280.dp, 150.dp, 2f, requestHeight = ImageSizes.LIBRARY_HEIGHT)
            val libraryUrl = client.libraryPrimaryImageUrl("library", maxHeight = ImageSizes.LIBRARY_HEIGHT, maxWidth = library.width)
            assertSize(libraryUrl, 672, 360)
            assertSize(checkNotNull(sizedMediaImageUrl(libraryUrl, library)), 672, 360)
            check(ImageSizes.widthForHeight(ImageSizes.LIBRARY_HEIGHT, 2f) == 720)

            val backdrop = mediaImageSize(1920.dp, 1080.dp, 1f, requestHeight = ImageSizes.BACKDROP_HEIGHT)
            assertSize(checkNotNull(sizedMediaImageUrl(client.backdropUrl(item), backdrop)), 1280, 720)

            // Defaults, tag handling and paths remain compatible with callers outside this ticket.
            for (url in listOf(client.imageUrl(item), client.imageUrl(item.id, item.imageTag))) {
                val parsed = checkNotNull(url).toHttpUrl()
                check(parsed.queryParameter("maxHeight") == "480" && parsed.queryParameter("maxWidth") == null)
                check(parsed.encodedPath == "/emby/Items/image-item/Images/Primary")
            }
            assertSize(checkNotNull(client.imageUrl(item.id, item.imageTag,
                maxHeight = ImageSizes.THUMB_HEIGHT, maxWidth = thumb.width)), 356, 200)
            check(client.imageUrl(item.copy(imageTag = null)) == null)
            check(client.imageUrl(item.id, null) == null)
            check(mediaImageSize(152.dp, 85.5.dp, 2f) == MediaImageSize(304, 171))
            check(sizedMediaImageUrl("https://example.invalid/poster.jpg", thumb) == "https://example.invalid/poster.jpg")
            check(sizedMediaImageUrl(null, thumb) == null)
        } finally {
            client.close()
        }

        cacheAndCallSites()
        println("M27 PASS mem=0.15 thumb=356x200 poster=320x480 hero=1280x720 library=672x360 backdrop=1280x720; final URLs and defaults verified")
    }

    private fun assertSize(url: String, width: Int, height: Int) {
        val parsed = url.toHttpUrl()
        check(parsed.queryParameterValues("maxWidth") == listOf(width.toString())) { "Unexpected width: $url" }
        check(parsed.queryParameterValues("maxHeight") == listOf(height.toString())) { "Unexpected height: $url" }
    }

    private fun cacheAndCallSites() {
        val app = source("LuminaApp.kt")
        check(".memoryCache { MemoryCache.Builder(this).maxSizePercent(0.15).build() }" in app)
        check(".directory(cacheDir.resolve(\"img_cache\"))" in app)
        check(".maxSizeBytes(512L * 1024 * 1024)" in app)
        check(".crossfade(false)" in app && ".respectCacheHeaders(false)" in app)

        var calls = 0
        sourceRoot.walkTopDown().filter { it.extension == "kt" && it.name != "EmbyClient.kt" }.forEach { file ->
            val text = file.readText()
            Regex("""\b(?:imageUrl|libraryPrimaryImageUrl)\(""").findAll(text).forEach { match ->
                var depth = 1
                var end = match.range.last + 1
                while (depth > 0) when (text[end++]) { '(' -> depth++; ')' -> depth-- }
                val call = text.substring(match.range.first, end)
                check("maxHeight = " in call && "maxWidth = " in call) { "Unbounded image call in $file: $call" }
                calls++
            }
        }
        check(calls == 16) { "Review new image call sites: $calls" }

        val home = source("ui/screens/HomeScreen.kt")
        val thumb = home.substringAfter("private fun HeroThumb(").substringBefore("\n@Composable")
        check("requestHeight = ImageSizes.THUMB_HEIGHT" in thumb && "maxHeight = ImageSizes.THUMB_HEIGHT" in thumb)
        check("maxHeight = 480" !in thumb)
        check("rememberMediaImageSize(heroWidth, heroHeight, requestHeight = ImageSizes.HERO_HEIGHT)" in home)
        check("maxWidth = heroImageSize.width, maxHeight = ImageSizes.HERO_HEIGHT" in home)
        check("rememberSizedMediaImage(imageUrl, imageWidth, imageHeight, requestHeight = ImageSizes.LIBRARY_HEIGHT)" in home)
        check("requestHeight = if (aspectRatio < 1f) ImageSizes.THUMB_HEIGHT else ImageSizes.POSTER_HEIGHT" in source("ui/components/Components.kt"))
        val request = source("ui/components/MediaImage.kt")
        check("val size = rememberMediaImageSize(width, height, requestHeight)" in request)
        check(".data(sizedMediaImageUrl(url, size))" in request && ".size(size.width, size.height).crossfade(false)" in request)
        println("M27 SOURCE PASS explicit height+width at $calls primary URL call sites; disk=512MiB crossfade=false cacheHeaders=false")
    }
}
