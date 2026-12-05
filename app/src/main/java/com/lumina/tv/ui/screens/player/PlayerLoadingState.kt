package com.lumina.tv.ui.screens.player

import com.lumina.tv.data.ImageSizes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import com.lumina.tv.ui.components.mediaImagePlaceholder
import com.lumina.tv.ui.components.rememberSizedMediaImage
import com.lumina.tv.ui.components.rememberMediaImageSize
import com.lumina.tv.ui.components.MediaPlaceholderColor
import coil.compose.AsyncImage
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.WideImageCandidate
import com.lumina.tv.data.wideImageCandidates
import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaStroke
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.diag.PageLog
import com.lumina.tv.ui.screens.*
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
internal fun BoxScope.PlayerLoadingState(c: PlayerController) = with(c) {
    val item = this.item
    if (isBufferingForDisplay) {
        BoxWithConstraints(Modifier.fillMaxSize().background(MediaPlaceholderColor), contentAlignment = Alignment.Center) {
            val imageSize = rememberMediaImageSize(maxWidth, maxHeight, requestHeight = ImageSizes.BACKDROP_HEIGHT)
            val seriesBackdrop = item.seriesId?.let { sid ->
                LibraryCache.detailStale(sid)?.item?.let { client?.backdropUrl(it, maxWidth = imageSize.width, quality = 80) }
            }
            val bufferingImages = remember(item, client, tmdbBackdrop, seriesBackdrop, imageSize) {
                client?.wideImageCandidates(item, maxWidth = imageSize.width, quality = 80, tmdbUrl = tmdbBackdrop)
                    .orEmpty().toMutableList().apply {
                        // Keep the cached series fallback ahead of TMDB and the final poster.
                        seriesBackdrop?.let { image ->
                            val fallbackIndex = indexOfFirst { it.source == "tmdb" || it.source == "poster" }
                                .takeIf { it >= 0 } ?: size
                            add(fallbackIndex, WideImageCandidate(image, "parent"))
                        }
                    }.distinctBy { it.url }
            }
            val bufferingImageIndex = bufferingImages.indexOfFirst { it.url !in failedBufferingImages }
            val bufferingImage = bufferingImages.getOrNull(bufferingImageIndex)
            var bufferingImageLoaded by remember(item.id, bufferingImage?.url) { mutableStateOf(false) }
            var bufferingRatio by remember(item.id, bufferingImage?.url) { mutableStateOf<Pair<Int, Int>?>(null) }
            val ratio = bufferingRatio
            val isPoster = bufferingImage?.source == "poster"
            val isWideScreen = ratio?.let { (width, height) ->
                height > 0 && kotlin.math.abs(width.toFloat() / height - 16f / 9f) / (16f / 9f) <= 0.08f
            } == true
            fun rejectBufferingImage() {
                val image = bufferingImage?.url ?: return
                if (image in failedBufferingImages) return
                PageLog.add("bufferingImg candidates=${bufferingImages.size} picked=$bufferingImageIndex source=${bufferingImage.source} ok=false")
                failedBufferingImages = failedBufferingImages + image
            }
            LaunchedEffect(bufferingImageIndex, bufferingImage, bufferingRatio) {
                if (bufferingImage == null) {
                    PageLog.add("bufferingImg candidates=${bufferingImages.size} picked=-1 ratio=0x0 scale=crop")
                } else if (bufferingImageLoaded) {
                    val (width, height) = bufferingRatio ?: (0 to 0)
                    PageLog.add("bufferingImg candidates=${bufferingImages.size} picked=$bufferingImageIndex source=${bufferingImage.source} ratio=${width}x$height scale=${if (isWideScreen && !isPoster) "fit" else "crop"}")
                }
            }
            if (bufferingImage != null) {
                AsyncImage(
                    model = rememberSizedMediaImage(bufferingImage.url, maxWidth, maxHeight, requestHeight = ImageSizes.BACKDROP_HEIGHT),
                    placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                    contentDescription = null,
                    contentScale = if (isWideScreen && !isPoster) ContentScale.Fit else ContentScale.Crop,
                    alignment = Alignment.Center,
                    onSuccess = {
                        val width = it.result.drawable.intrinsicWidth
                        val height = it.result.drawable.intrinsicHeight
                        if (width <= 0 || height <= 0 || (!isPoster && width <= height)) {
                            rejectBufferingImage()
                        } else {
                            bufferingImageLoaded = true
                            bufferingRatio = width to height
                        }
                    },
                    onError = { rejectBufferingImage() },
                    modifier = Modifier.fillMaxSize().then(if (ratio == null) Modifier.alpha(0f) else Modifier),
                )
            }
            if (bufferingImage == null) {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF263142), Color(0xFF10141D))))) // 一次性缺图背景装饰，无复用价值，保留两个渐变端点原值。
                Text(item.seriesName ?: item.name, color = TextMain, fontSize = LuminaType.PageTitle.fontSize, maxLines = 2,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = LuminaSpacing.PageInset))
                Text("暂无横版剧照", color = TextSub, fontSize = LuminaType.BodySmall.fontSize,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = LuminaSpacing.PageInset))
            }
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Accent, strokeWidth = LuminaStroke.Loading, modifier = Modifier.size(LuminaSize.SpinnerLoading))
                Spacer(Modifier.height(LuminaSpacing.Compact))
                Text("正在缓冲…", color = TextSub, fontSize = LuminaType.Label.fontSize)
            }
        }
    }

}
