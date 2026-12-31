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
import com.lumina.tv.ui.screens.homeHeroImageSize
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.io.File

/** Exercise production URL construction and the final M23 request sizing path. */
object M27Checks {
    private val root = if (File("src/main").isDirectory) File(".") else File("app")
    private val sourceRoot = root.resolve("src/main/java/com/lumina/tv")
    private fun source(path: String) = sourceRoot.resolve(path).readText()

    fun run() {
        val untagged = "https://example.invalid/Items/a/Images/Backdrop?api_key=private&maxWidth=640&v=1"
        fun key(url: String, time: Long = 0, account: String = "one") =
            checkNotNull(mediaImageCacheKey(url, account, time))
        val original = key(untagged)
        check("private" !in original && original == key(untagged, 299_999))
        check(original != key(untagged, 300_000) && original != key(untagged, account = "two"))
        for (changed in listOf("private", "640", "/a/", "v=1")) {
            check(original != key(untagged.replace(changed, if (changed == "/a/") "/b/" else "other")))
        }
        val tagged = "$untagged&tag=poster"
        check(key(tagged) == key(tagged, 600_000) && key(tagged) != key("$tagged-2"))
        check(mediaImageCacheKey("https://example.invalid/other", "one", 0) == null)
        check(ImageSizes.THUMB_HEIGHT == 200)
        check(ImageSizes.POSTER_HEIGHT == 480)
        check(ImageSizes.HERO_MAX_WIDTH == 2560 && ImageSizes.HERO_MAX_HEIGHT == 1440)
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
            check(thumbnails.map { it.source } == listOf("emby"))
            thumbnails.forEach { assertSize(it.url, 356, 200) }
            val missingTags = homeHeroImageCandidates(client, MediaItem("untagged", "Untagged"),
                maxWidth = thumb.width, maxHeight = ImageSizes.THUMB_HEIGHT)
            check(missingTags.isEmpty())
            check(homeHeroImageCandidates(client, item.copy(backdropTag = null), thumb.width, thumb.height).isEmpty())

            for ((display, expected) in listOf(
                mediaImageSize(1280.dp, 619.2.dp, 1f) to MediaImageSize(1280, 619),
                mediaImageSize(960.dp, 460.dp, 2f) to MediaImageSize(1920, 920),
                mediaImageSize(1280.dp, 619.2.dp, 1.5f) to MediaImageSize(1920, 929),
                mediaImageSize(960.dp, 540.dp, 2f) to MediaImageSize(1920, 1080),
                mediaImageSize(960.dp, 460.dp, 4f) to MediaImageSize(2560, 1227),
                MediaImageSize(3840, 2160) to MediaImageSize(2560, 1440),
                MediaImageSize(2400, 1800) to MediaImageSize(1920, 1440),
            )) {
                val hero = homeHeroImageSize(display)
                check(hero == expected) { "Hero $display -> $hero, expected $expected" }
                val candidates = homeHeroImageCandidates(client, item, maxWidth = hero.width, maxHeight = hero.height)
                val wide = candidates.single().url
                check("/Images/Backdrop/0?" in wide)
                assertSize(wide, expected.width, expected.height)
                check(wide.toHttpUrl().queryParameter("quality") == "90")
                check(wide.toHttpUrl().queryParameter("tag") == "backdrop-tag")
            }

            val poster = mediaImageSize(150.dp, 225.dp, 2f, requestHeight = ImageSizes.POSTER_HEIGHT)
            val posterUrl = checkNotNull(client.imageUrl(item, maxHeight = ImageSizes.POSTER_HEIGHT, maxWidth = poster.width))
            assertSize(posterUrl, 320, 480)
            assertSize(checkNotNull(sizedMediaImageUrl(posterUrl, poster)), 320, 480)

            // One quarter of a 300 x 132 MediaLibrary card.
            val library = mediaImageSize(150.dp, 66.dp, 2f, requestHeight = ImageSizes.THUMB_HEIGHT)
            val libraryUrl = checkNotNull(client.imageUrl(item, maxHeight = ImageSizes.THUMB_HEIGHT, maxWidth = library.width))
            assertSize(libraryUrl, 455, 200)
            assertSize(checkNotNull(sizedMediaImageUrl(libraryUrl, library)), 455, 200)
            check(ImageSizes.widthForHeight(ImageSizes.THUMB_HEIGHT, 2f) == 400)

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
        println("M27 PASS mem=0.15 thumb=356x200 poster=320x480 hero=viewport up to 2560x1440 quality=90 library tile=455x200 backdrop=1280x720; final URLs and defaults verified")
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
        // Hero no longer calls either Primary URL builder, even when all backdrops fail.
        check(calls == 13) { "Review new image call sites: $calls" }
        val heroCandidates = source("ui/screens/HomeHeroCarousel.kt").substringAfter("fun homeHeroImageCandidates(")
        check("client.backdropUrl(" in heroCandidates && "imageUrl(" !in heroCandidates && "libraryPrimaryImageUrl(" !in heroCandidates)

        val home = source("ui/screens/HomeScreen.kt")
        val thumb = home.substringAfter("private fun HeroThumb(").substringBefore("\n@Composable")
        check("requestHeight = ImageSizes.THUMB_HEIGHT" in thumb && "maxHeight = ImageSizes.THUMB_HEIGHT" in thumb)
        check("maxHeight = 480" !in thumb)
        check("homeHeroImageSize(rememberMediaImageSize(heroWidth, heroHeight))" in home)
        check("maxWidth = heroImageSize.width, maxHeight = heroImageSize.height" in home)
        check("val size = memory.requestSize()" in home && ".size(size.width, size.height)" in home)
        check("homeHeroImageCandidates(client, target.item, size.width, size.height)" in home)
        val library = home.substringAfter("private fun MediaLibrary(").substringBefore("internal fun libraryCategoryCountLabel")
        check("libraryItems.getOrNull(column * 2 + row)" in library)
        check("rememberMediaImageSize(maxWidth, maxHeight, requestHeight = ImageSizes.THUMB_HEIGHT)" in library)
        check("imageUrl(media, maxHeight = ImageSizes.THUMB_HEIGHT, maxWidth = imageSize.width)" in library)
        check("rememberSizedMediaImage(" in library && "maxWidth, maxHeight, requestHeight = ImageSizes.THUMB_HEIGHT" in library)
        check("requestHeight = if (aspectRatio < 1f) ImageSizes.THUMB_HEIGHT else ImageSizes.POSTER_HEIGHT" in source("ui/components/Components.kt"))
        val request = source("ui/components/MediaImage.kt")
        check("val size = rememberMediaImageSize(width, height, requestHeight)" in request)
        check(".data(sizedMediaImageUrl(url, size))" in request && ".size(size.width, size.height).crossfade(false)" in request)
        println("M27 SOURCE PASS explicit height+width at $calls primary URL call sites; disk=512MiB crossfade=false cacheHeaders=false")
    }
}
