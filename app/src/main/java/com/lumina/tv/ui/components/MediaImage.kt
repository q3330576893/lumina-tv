package com.lumina.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.request.ImageRequest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import kotlin.math.roundToInt

internal val MediaPlaceholderColor = Color(0xFF35404E)

private object MediaPlaceholder : Painter() {
    override val intrinsicSize: Size = Size.Unspecified
    override fun DrawScope.onDraw() {
        drawRoundRect(MediaPlaceholderColor, cornerRadius = CornerRadius(12.dp.toPx()))
    }
}

internal fun mediaImagePlaceholder(): Painter = MediaPlaceholder

internal data class MediaImageSize(val width: Int, val height: Int)

internal fun mediaImageSize(width: Dp, height: Dp, density: Float): MediaImageSize = MediaImageSize(
    (width.value * density).roundToInt().coerceAtLeast(1),
    (height.value * density).roundToInt().coerceAtLeast(1),
)

@Composable
internal fun rememberMediaImageSize(width: Dp, height: Dp): MediaImageSize {
    val density = LocalDensity.current.density
    return remember(width, height, density) { mediaImageSize(width, height, density) }
}

/** Keep image identity/authentication parameters; only bound the requested raster to its layout. */
internal fun sizedMediaImageUrl(url: String?, size: MediaImageSize): String? {
    val parsed = url?.toHttpUrlOrNull() ?: return url
    if ("Images" !in parsed.pathSegments) return url
    return parsed.newBuilder()
        .setQueryParameter("maxWidth", size.width.toString())
        .setQueryParameter("maxHeight", size.height.toString())
        .build().toString()
}

@Composable
internal fun rememberSizedMediaImage(url: String?, width: Dp, height: Dp): ImageRequest {
    val context = LocalContext.current
    val size = rememberMediaImageSize(width, height)
    return remember(context, url, size) {
        ImageRequest.Builder(context).data(sizedMediaImageUrl(url, size))
            .size(size.width, size.height).crossfade(false).build()
    }
}
