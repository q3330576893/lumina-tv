package com.lumina.tv.ui.screens

import com.lumina.tv.data.ImageSizes
import com.lumina.tv.ui.components.TvFocusBoundary
import com.lumina.tv.data.PlaybackStartIntent
import com.lumina.tv.player.HiddenPlaybackKey
import com.lumina.tv.player.HiddenPlaybackEvent
import com.lumina.tv.player.hiddenTouchEnabled
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed as rowItemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.lumina.tv.ui.components.mediaImagePlaceholder
import com.lumina.tv.ui.components.rememberSizedMediaImage
import com.lumina.tv.ui.components.rememberMediaImageSize
import com.lumina.tv.ui.components.MediaPlaceholderColor
import coil.compose.AsyncImage
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.ui.PlayerView
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.WideImageCandidate
import com.lumina.tv.data.wideImageCandidates
import com.lumina.tv.data.chooseSimilar
import com.lumina.tv.data.toSourceOption
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.GlassPanel
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.TypeScale
import com.lumina.tv.ui.components.DiagExportDialog
import com.lumina.tv.player.TrackMemoryType
import com.lumina.tv.player.TrackMemoryIdentity
import com.lumina.tv.player.Media3TrackKey
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale
import com.lumina.tv.ui.screens.player.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

@Composable
fun PlayerScreen(
    item: MediaItem,
    initialSourceId: String? = null,
    startIntent: PlaybackStartIntent = PlaybackStartIntent.Resume,
    onBack: () -> Unit,
    onPlayNext: ((MediaItem) -> Unit)? = null,
) {
    val c = rememberPlayerController(item, initialSourceId, startIntent, onBack, onPlayNext)
    with(c) {
    val exo = media3Player
    val pauseIndicatorAlpha by animateFloatAsState(
        targetValue = if (pauseIndicatorUntil > android.os.SystemClock.elapsedRealtime() && !optionMenu && error == null) 1f else 0f,
        animationSpec = tween(120),
        label = "pauseIndicatorAlpha",
    )
    TvFocusBoundary(entry = playFocus, navigation = menuFocus, modifier = Modifier.fillMaxSize()) {
    Box(
        Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { event ->
            val now = android.os.SystemClock.elapsedRealtime()
            if (now < inputSilenceUntil) return@onPreviewKeyEvent true
            if (passthroughPromptVisible) {
                if ((event.key == Key.DirectionCenter || event.key == Key.Enter) &&
                    event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
                ) {
                    switchToSoftAudio()
                } else if (event.key == Key.Back && event.type == KeyEventType.KeyDown) {
                    passthroughPromptVisible = false
                }
                return@onPreviewKeyEvent true
            }
            if (event.key == Key.VolumeUp || event.key == Key.VolumeDown || event.key == Key.VolumeMute) {
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
                    lastInteractionAt = now
                    when (event.key) {
                        Key.VolumeUp -> setPlayerVolume(currentVolumePercent() + 5)
                        Key.VolumeDown -> setPlayerVolume(currentVolumePercent() - 5)
                        Key.VolumeMute -> setPlayerVolume(
                            if (currentVolumePercent() == 0) lastAudibleVolumePercent else 0,
                        )
                    }
                }
                return@onPreviewKeyEvent true
            }
            if (event.key == Key.MediaPlayPause) {
                if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0 &&
                    now - lastMediaPlayPauseAt >= 800L
                ) {
                    lastMediaPlayPauseAt = now
                    lastInteractionAt = now
                    if (creditsCountdown.nextItem != null) cancelCreditsCountdown("remote-key", allowRestart = false)
                    togglePlayback("media-play-pause")
                }
                return@onPreviewKeyEvent true
            }
            val capturedKey = when (event.key) {
                Key.DirectionCenter, Key.Enter -> HiddenPlaybackKey.OK
                Key.DirectionLeft -> HiddenPlaybackKey.LEFT
                Key.DirectionRight -> HiddenPlaybackKey.RIGHT
                else -> null
            }
            if (capturedKey != null && (!controlsVisible || hiddenInputState.active) &&
                !optionMenu && quickPanel == QuickPanel.NONE && error == null) {
                val input = if (event.nativeKeyEvent.isCanceled) HiddenPlaybackEvent.Cancel else when (event.type) {
                    KeyEventType.KeyDown -> HiddenPlaybackEvent.Down(capturedKey, event.nativeKeyEvent.repeatCount, event.nativeKeyEvent.keyCode)
                    KeyEventType.KeyUp -> HiddenPlaybackEvent.Up(capturedKey, event.nativeKeyEvent.keyCode)
                    else -> null
                }
                if (input != null) {
                    lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                    if (input is HiddenPlaybackEvent.Down && creditsCountdown.nextItem != null) cancelCreditsCountdown("remote-key", allowRestart = false)
                    if (dispatchHiddenInput(input) || !controlsVisible) return@onPreviewKeyEvent true
                }
            }
            if (event.type == KeyEventType.KeyDown && event.key != Key.Back) {
                lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                if (event.key == Key.DirectionUp || event.key == Key.DirectionDown ||
                    event.key == Key.DirectionLeft || event.key == Key.DirectionRight
                ) {
                    showExitPrompt = false
                    exitPromptAt = 0L
                }
                if ((event.key == Key.DirectionUp || event.key == Key.DirectionDown || event.key == Key.Menu) &&
                    event.nativeKeyEvent.repeatCount == 0
                ) {
                    controlsVisible = true
                    PageLog.add("ctlShow key=${event.key} rep=${event.nativeKeyEvent.repeatCount}")
                }
            }
            false
        },
    ) {
        if (activeEngine == "media3") AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    attachedPlayerView.set(this)
                    useController = false
                    player = exo
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    keepScreenOn = true
                }
            },
            update = { pv ->
                attachedPlayerView.set(pv)
                if (pv.player !== exo) pv.player = exo
                pv.resizeMode = resizeMode
                pv.subtitleView?.apply {
                    visibility = android.view.View.VISIBLE
                    setApplyEmbeddedStyles(false)
                    setApplyEmbeddedFontSizes(false)
                    setFractionalTextSize(0.0533f * subScale.coerceIn(0.5f, 3f))
                    setBackgroundColor(if (subtitleBg) android.graphics.Color.argb(128, 0, 0, 0) else android.graphics.Color.TRANSPARENT)
                    setStyle(androidx.media3.ui.CaptionStyleCompat(
                        subtitleColor,
                        android.graphics.Color.TRANSPARENT,
                        android.graphics.Color.TRANSPARENT,
                        if (subtitleOutline) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE,
                        if (subtitleOutline) android.graphics.Color.BLACK else android.graphics.Color.TRANSPARENT,
                        null,
                    ))
                    applyTvSubtitleInsets(subtitlePosition)
                }
            },
            onRelease = { pv ->
                pv.player = null
                attachedPlayerView.compareAndSet(pv, null)
            },
            modifier = Modifier.fillMaxSize(),
        )
        if (activeEngine != "media3") key(item.id) { AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    keepScreenOn = true
                    currentSurface = holder.surface.takeIf { it.isValid }
                    val callback = object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            currentSurface = holder.surface
                            mpvBackend?.attachSurface(holder.surface, holder.surfaceFrame.width(), holder.surfaceFrame.height())
                        }
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            currentSurface = holder.surface
                            currentSurfaceSize = width to height
                            mpvBackend?.attachSurface(holder.surface, width, height)
                        }
                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            if (currentSurface === holder.surface) {
                                currentSurface = null
                                currentSurfaceSize = null
                                mpvBackend?.detachSurface()
                            }
                        }
                    }
                    tag = callback
                    holder.addCallback(callback)
                }
            },
            update = { view -> if (view.holder.surface.isValid) {
                currentSurface = view.holder.surface
                currentSurfaceSize = view.width to view.height
                mpvBackend?.attachSurface(view.holder.surface, view.width, view.height)
            } },
            onRelease = { view ->
                (view.tag as? SurfaceHolder.Callback)?.let { view.holder.removeCallback(it) }
                if (currentSurface === view.holder.surface) {
                    currentSurface = null
                    currentSurfaceSize = null
                    mpvBackend?.detachSurface()
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) }

        // Above both native surfaces, below buttons/menus/countdown: only blank hidden taps hit it.
        if (hiddenTouchEnabled(controlsVisible, optionMenu, quickPanel != QuickPanel.NONE, error != null)) {
            Box(Modifier.fillMaxSize().pointerInput(item.id) {
                detectTapGestures(onTap = {
                    lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                    dispatchHiddenInput(HiddenPlaybackEvent.Tap)
                })
            })
        }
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
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF263142), Color(0xFF10141D)))))
                    Text(item.seriesName ?: item.name, color = TextMain, fontSize = TypeScale.sp24, maxLines = 2,
                        modifier = Modifier.align(Alignment.Center).padding(horizontal = 40.dp))
                    Text("暂无横版剧照", color = TextSub, fontSize = TypeScale.sp13,
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 40.dp))
                }
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(36.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("正在缓冲…", color = TextSub, fontSize = TypeScale.sp12)
                }
            }
        }

        if (pauseIndicatorAlpha > 0f) {
            Icon(
                imageVector = if (desiredPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (desiredPlaying) "暂停" else "播放",
                tint = Color(0xE6FFFFFF),
                modifier = Modifier.align(Alignment.Center).size(64.dp).alpha(pauseIndicatorAlpha),
            )
        }

        playbackStatusNotice?.let { notice ->
            Text(
                notice,
                color = Color(0xFFFFD28A),
                fontSize = TypeScale.sp12,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp)
                    .background(Color(0xAA10141D), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        mpvState.audioSilentCodec?.let { codec ->
            Text(
                "当前音轨无音频输出（$codec），按菜单可切换其他音轨",
                color = Color(0xFFFFD28A),
                fontSize = TypeScale.sp12,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 132.dp)
                    .background(Color(0xAA10141D), RoundedCornerShape(6.dp))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        error?.let {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(it, color = Color(0xFFFF8A9A), fontSize = TypeScale.sp14, modifier = Modifier.padding(horizontal = 40.dp))
                if (bufferingTimedOut || error != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FocusSurface(Modifier.width(132.dp).height(40.dp), corner = 20.dp, onClick = {
                        error = null
                        playbackStatusNotice = null
                        beginManualAttempt()
                        requestPlaybackReload(sessionGeneration)
                    }) { focused ->
                        Box(Modifier.fillMaxSize().background(if (focused) Accent.copy(alpha = .9f) else Color(0x22FFFFFF), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                            Text("重试", color = if (focused) Color(0xFF06101F) else TextMain, fontSize = TypeScale.sp12)
                        }
                    }
                    if (mediaSources.size > 1) {
                        FocusSurface(Modifier.width(132.dp).height(40.dp), corner = 20.dp, onClick = {
                            val current = mediaSources.firstOrNull { it.id == currentSourceId } ?: playbackSource
                            val candidates = mediaSources.mapIndexed { index, source -> source.toSourceOption(index) }
                                .filter { it.id != currentSourceId }
                            val currentOption = current?.toSourceOption(mediaSources.indexOfFirst { it.id == current.id }.coerceAtLeast(0))
                            val nextId = currentOption?.let { chooseSimilar(candidates, it).id }
                            val next = mediaSources.firstOrNull { it.id == nextId }
                            if (next != null) {
                                currentSourceId = next.id
                                enginePinned = null
                                audioRecoveryTrack = null
                                audioRecoverySourceId = null
                                AppRuntime.prefs?.rememberSource(item.id, next.id)
                                playbackSource = next
                                forceDirectNext = false
                                directFallbackTried = false
                                transcodeFallbackTried = false
                                triedSources = emptySet()
                                reloadForceTranscode = false
                                error = null
                                requestPlaybackReload(sessionGeneration)
                            }
                        }) { focused ->
                            Box(Modifier.fillMaxSize().background(if (focused) Accent.copy(alpha = .9f) else Color(0x22FFFFFF), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                                Text("换源", color = if (focused) Color(0xFF06101F) else TextMain, fontSize = TypeScale.sp12)
                            }
                        }
                    }
                    if (bufferingTimedOut) {
                    Spacer(Modifier.height(12.dp))
                    FocusSurface(Modifier.width(190.dp).height(40.dp), corner = 20.dp, onClick = {
                        bufferingTimedOut = false
                        reloadForceTranscode = true
                        requestPlaybackReload(sessionGeneration)
                    }) { focused ->
                        Box(Modifier.fillMaxSize().background(if (focused) Accent.copy(alpha = .9f) else Color(0x22FFFFFF), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                            Text("立即切换转码", color = if (focused) Color(0xFF06101F) else TextMain, fontSize = TypeScale.sp12)
                        }
                    }
                    }
                    FocusSurface(Modifier.width(164.dp).height(40.dp), corner = 20.dp, onClick = { showDiagExport = true }) { focused ->
                        Box(Modifier.fillMaxSize().background(if (focused) Color(0x2EFFFFFF) else Color(0x22FFFFFF), RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
                            Text("导出诊断包", color = if (focused) Accent else TextMain, fontSize = TypeScale.sp12)
                        }
                    }
                    }
                }
            }
        }

        if (chapterPanel && chapters.isNotEmpty()) {
            Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                GlassPanel(Modifier.width(520.dp).heightIn(max = 560.dp), corner = 20.dp, fillColor = Color(0xD910141D)) {
                    Column(Modifier.padding(18.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("章节与片段", color = TextMain, fontSize = TypeScale.sp16, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.weight(1f))
                            CtrlButton(Icons.Rounded.Pause, "关闭章节列表") { chapterPanel = false }
                        }
                        LazyColumn(Modifier.heightIn(max = 470.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(chapters) { chapter ->
                                FocusSurface(Modifier.fillMaxWidth().height(42.dp), corner = 8.dp, scaleTo = 1f, onClick = {
                                    seekPlayerTo(chapter.startMs, chapter = true)
                                    chapterPanel = false
                                    controlsVisible = true
                                }) { focused ->
                                    Row(Modifier.fillMaxSize().background(if (focused) Color(0x33FFFFFF) else Color(0x12FFFFFF), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(formatTime(chapter.startMs), color = Accent, fontSize = TypeScale.sp12)
                                        Spacer(Modifier.width(12.dp))
                                        Text(chapter.name, color = TextMain, fontSize = TypeScale.sp12, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Spacer(Modifier.weight(1f))
                                        if (chapter.name.contains(Regex("intro|opening|片头", RegexOption.IGNORE_CASE))) Text("片头", color = TextSub, fontSize = TypeScale.sp10)
                                        if (chapter.name.contains(Regex("credit|ending|片尾|字幕", RegexOption.IGNORE_CASE))) Text("片尾", color = TextSub, fontSize = TypeScale.sp10)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (seekHint != null && !optionMenu) {
            Text(
                seekHint.orEmpty(),
                color = Color.White,
                fontSize = TypeScale.sp16,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 132.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 14.dp, vertical = 7.dp),
            )
        }

        AnimatedVisibility(
            visible = speedState.boostActive,
            enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter),
        ) {
            Text(
                if (speedState.boostActive) "3x 快进中 »»" else seekHint.orEmpty(),
                color = TextMain, fontSize = TypeScale.sp13, fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .padding(top = 24.dp)
                    .background(Color(0x99000000), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        // 下一集倒计时卡片
        creditsCountdown.nextItem?.let { ne ->
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .playerOverlayPadding(end = 36.dp, bottom = 96.dp)
                    .background(Color(0xE6070A12), RoundedCornerShape(16.dp))
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Column {
                    Text(
                        "${creditsCountdown.remainingSeconds} 秒后播放下一集",
                        color = TextMain, fontSize = TypeScale.sp13, fontWeight = FontWeight.SemiBold,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "第${ne.indexNumber ?: 0}集 · ${ne.name}",
                        color = TextSub, fontSize = TypeScale.sp11, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FocusSurface(
                            modifier = Modifier.height(34.dp).width(96.dp),
                            corner = 17.dp, scaleTo = 1.04f,
                            onClick = {
                                switchEpisode(ne)
                            },
                        ) { focused ->
                            Box(
                                Modifier.fillMaxSize().background(
                                    Accent.copy(alpha = if (focused) 1f else 0.9f), RoundedCornerShape(17.dp)
                                ),
                                contentAlignment = Alignment.Center,
                            ) { Text("立即播放", color = Color(0xFF06101F), fontSize = TypeScale.sp12, fontWeight = FontWeight.Bold) }
                        }
                        FocusSurface(
                            modifier = Modifier.height(34.dp).width(80.dp),
                            corner = 17.dp, scaleTo = 1.04f,
                            onClick = { cancelCreditsCountdown("cancel-button", allowRestart = false) },
                        ) { focused ->
                            Box(
                                Modifier.fillMaxSize().background(
                                    if (focused) Color(0x33FFFFFF) else Color(0x1AFFFFFF), RoundedCornerShape(17.dp)
                                ),
                                contentAlignment = Alignment.Center,
                            ) { Text("取消", color = TextMain, fontSize = TypeScale.sp12) }
                        }
                    }
                }
            }
        }

        // Stable focus receiver. Root preview owns OK/Left/Right until KeyUp; visibility never unmounts it.
        run {
            Box(
                Modifier
                    .fillMaxSize()
                    .focusRequester(hideFocus)
                    .focusProperties {
                        canFocus = hiddenTouchEnabled(controlsVisible, optionMenu, quickPanel != QuickPanel.NONE, error != null) || hiddenInputState.active
                    }
                    .onFocusChanged { if (!it.isFocused) dispatchHiddenInput(HiddenPlaybackEvent.Cancel) }
                    .focusable()
                    .onKeyEvent { ev ->
                        if (controlsVisible || optionMenu || quickPanel != QuickPanel.NONE || error != null) return@onKeyEvent false
                        if (ev.type == KeyEventType.KeyDown && creditsCountdown.nextItem != null) {
                            cancelCreditsCountdown("remote-key", allowRestart = false)
                        }
                        when (ev.key) {
                            Key.DirectionUp, Key.DirectionDown -> {
                                if (ev.type == KeyEventType.KeyDown) controlsVisible = true
                                true
                            }
                            Key.MediaPlayPause -> {
                                if (ev.type == KeyEventType.KeyDown) togglePlayback()
                                true
                            }
                            Key.MediaRewind -> {
                                if (ev.type == KeyEventType.KeyDown) seekBy(-30_000)
                                true
                            }
                            Key.MediaFastForward -> {
                                if (ev.type == KeyEventType.KeyDown) seekBy(30_000)
                                true
                            }
                            else -> {
                                val nativeCode = ev.nativeKeyEvent.keyCode
                                when {
                                    ev.type == KeyEventType.KeyDown && nativeCode in android.view.KeyEvent.KEYCODE_1..android.view.KeyEvent.KEYCODE_9 && duration > 0 -> {
                                        val percent = nativeCode - android.view.KeyEvent.KEYCODE_0
                                        seekPlayerTo(duration * percent / 10)
                                        seekHint = "跳到 ${percent * 10}%"
                                        true
                                    }
                                    ev.type == KeyEventType.KeyDown && nativeCode == android.view.KeyEvent.KEYCODE_PAGE_UP -> {
                                        subtitleOffsetMs = (subtitleOffsetMs - 250L).coerceIn(-10_000L, 10_000L)
                                        AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
                                        seekHint = "字幕偏移 ${subtitleOffsetMs}ms"
                                        true
                                    }
                                    ev.type == KeyEventType.KeyDown && nativeCode == android.view.KeyEvent.KEYCODE_PAGE_DOWN -> {
                                        subtitleOffsetMs = (subtitleOffsetMs + 250L).coerceIn(-10_000L, 10_000L)
                                        AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
                                        seekHint = "字幕偏移 ${subtitleOffsetMs}ms"
                                        true
                                    }
                                    else -> false
                                }
                            }
                        }
                    }
            )
        }

        // 跳过片头
        if (introSeconds > 0 && position > 0 && position < introSeconds * 1000L && error == null && !controlsVisible) {
            FocusSurface(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .playerOverlayPadding(end = 36.dp, bottom = 120.dp)
                    .height(40.dp).width(130.dp),
                corner = 20.dp,
                onClick = { seekPlayerTo(maxOf(position, introSeconds * 1000L)) },
            ) { focused ->
                Box(
                    Modifier.fillMaxSize().background(
                        if (focused) Color(0xCC070A12) else Color(0x99070A12), RoundedCornerShape(20.dp)
                    ),
                    contentAlignment = Alignment.Center,
                ) { Text("跳过片头 »", color = TextMain, fontSize = TypeScale.sp13) }
            }
        }

        AnimatedVisibility(
            visible = controlsOverlayVisible,
            enter = fadeIn(animationSpec = tween(200)),
            exit = if (isBufferingForDisplay) ExitTransition.None else fadeOut(animationSpec = tween(200)),
        ) {
            Box(Modifier.fillMaxSize()) {
                Column(
                    Modifier.align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0x00070A12), Color(0xE6070A12))))
                        .playerControlsPadding(horizontal = 36.dp, vertical = 18.dp),
                ) {
                    val frame = previewFrame
                    val target = previewTargetMs
                    if (canShowTrickplay && frame != null && target != null) {
                        BoxWithConstraints(Modifier.fillMaxWidth().height(100.dp)) {
                            val previewWidth = 160.dp
                            val x = (maxWidth * (target.toFloat() / duration).coerceIn(0f, 1f) - previewWidth / 2)
                                .coerceIn(0.dp, (maxWidth - previewWidth).coerceAtLeast(0.dp))
                            Box(
                                Modifier.offset(x = x).width(previewWidth).height(90.dp)
                                    .background(Color(0xE6070A12), RoundedCornerShape(6.dp)),
                            ) {
                                AsyncImage(
                                    model = frame,
                                    placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    onError = {
                                        previewDisabled = true
                                        previewFrame = null
                                    },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Text(
                                    formatTime(target),
                                    color = TextMain,
                                    fontSize = TypeScale.sp11,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                                        .background(Color(0xAA070A12)).padding(vertical = 3.dp),
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                )
                            }
                        }
                    }
                    if (item.seriesId != null && item.indexNumber != null) {
                        Text(
                            "第 ${item.indexNumber} 集",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = TypeScale.sp18,
                            maxLines = 1,
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    val bufferedPlayerMsForBar = if (activeEngine == "media3") {
                        exo?.bufferedPosition?.takeIf { it >= 0L } ?: -1L
                    } else {
                        mpvState.bufferedPositionMs?.takeIf { it > 0L } ?: -1L
                    }
                    val bufferedMsForBar = bufferedPlayerMsForBar.takeIf { it >= 0L }?.let {
                        currentTarget?.playerToContentPositionMs(it)
                    } ?: -1L
                    SeekBar(
                        position = position,
                        duration = duration,
                        focusRequester = seekBarFocus,
                        upFocus = playFocus,
                        stepMs = seekStepMs,
                        onFocusedChange = {
                            if (!it) endSeekHold(seekPreviewDir)
                            controlHasFocus = it
                        },
                        onSeekHold = { dir, repeat -> beginSeekHold(dir, repeat) },
                        onSeekRelease = { dir -> endSeekHold(dir) },
                        bufferedMs = bufferedMsForBar,
                        chapters = chapters,
                        previewTargetMs = seekPreviewTargetMs,
                    )
                    Spacer(Modifier.height(4.dp))
                    if (duration > 0L) {
                        Row {
                            Text(formatTime(position), color = TextSub, fontSize = TypeScale.sp14)
                            Spacer(Modifier.weight(1f))
                            Text(
                                "-" + formatTime((duration - position).coerceAtLeast(0L)),
                                color = TextSub,
                                fontSize = TypeScale.sp14,
                            )
                        }
                    } else {
                        Text("直播", color = TextSub, fontSize = TypeScale.sp14)
                    }
                }

                val centerFocusProps: Modifier = if (duration > 0L) {
                    Modifier.focusProperties {
                        right = speedFocus
                        down = seekBarFocus
                    }
                } else {
                    Modifier.focusProperties {
                        right = speedFocus
                        down = speedFocus
                    }
                }
                Box(
                    Modifier.align(Alignment.Center)
                        .onFocusChanged { controlHasFocus = it.isFocused }
                        .then(centerFocusProps),
                ) {
                    CtrlButton(
                        if (desiredPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (desiredPlaying) "暂停" else "播放",
                        primary = true,
                        focusRequester = playFocus,
                    ) { dismissSpeedPanel(); togglePlayback() }
                }

                val logoWidth = 320.dp
                val logoHeight = 52.dp
                Box(Modifier.align(Alignment.TopStart).playerOverlayPadding(start = 32.dp, top = 24.dp).widthIn(max = logoWidth)) {
                    if (!titleLogo.isNullOrBlank() && !titleLogoFailed) {
                        AsyncImage(
                            model = rememberSizedMediaImage(titleLogo, logoWidth, logoHeight),
                            placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                            contentDescription = displayTitle,
                            contentScale = ContentScale.Fit,
                            alignment = Alignment.CenterStart,
                            onError = { titleLogoFailed = true },
                            modifier = Modifier.widthIn(max = logoWidth).heightIn(max = logoHeight),
                        )
                    } else {
                        Text(
                            displayTitle,
                            color = Color.White,
                            fontSize = TypeScale.sp22,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Column(
                    Modifier.align(Alignment.TopEnd).playerOverlayPadding(top = 24.dp, end = 32.dp),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        if (speedState.userSpeed == 1f) clockText else "$clockText  ${"%.1f".format(Locale.US, speedState.userSpeed)}x",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = TypeScale.sp18,
                    )
                    val networkBytesPerSecond = if (activeEngine == "mpv") {
                        mpvState.cacheSpeedBytesPerSecond
                    } else {
                        estimatedBitrate / 8L
                    }
                    if (networkBytesPerSecond > 0L) {
                        val networkSpeed = if (networkBytesPerSecond >= 1_000_000L) {
                            "%.1f MB/s".format(Locale.US, networkBytesPerSecond / 1_000_000.0)
                        } else {
                            "${(networkBytesPerSecond / 1_000L).coerceAtLeast(1L)} KB/s"
                        }
                        Text(networkSpeed, color = Color.White.copy(alpha = 0.68f), fontSize = TypeScale.sp15)
                    }
                }

                Row(
                    Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = 36.dp, bottom = 112.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val hasEpisodeButton = item.seriesId != null && onPlayNext != null
                    OsdIconButton(Icons.Rounded.FastForward, "倍速播放", speedFocus, playFocus, if (hasEpisodeButton) episodeFocus else menuFocus, playFocus, { controlHasFocus = it }) {
                        if (quickPanel == QuickPanel.SPEED) closeQuickPanel(speedFocus)
                        else {
                            quickContentHasFocus = false
                            quickPanel = QuickPanel.SPEED
                        }
                        optionMenu = false
                    }
                    if (hasEpisodeButton) {
                        OsdIconButton(Icons.AutoMirrored.Rounded.PlaylistPlay, "选集", episodeFocus, speedFocus, menuFocus, playFocus, { controlHasFocus = it }) {
                            if (quickPanel == QuickPanel.EPISODES) closeQuickPanel(episodeFocus)
                            else {
                                quickContentHasFocus = false
                                quickPanel = QuickPanel.EPISODES
                            }
                            optionMenu = false
                        }
                    }
                    OsdIconButton(Icons.Rounded.MoreVert, "更多播放选项", menuFocus, if (hasEpisodeButton) episodeFocus else speedFocus, playFocus, playFocus, { controlHasFocus = it }) {
                        quickPanel = QuickPanel.NONE
                        optionMenu = true
                    }
                }
            }
        }

        if (quickPanel != QuickPanel.NONE && controlsVisible && !optionMenu) {
            val triggerFocus = if (quickPanel == QuickPanel.SPEED) speedFocus else episodeFocus
            val speedItemFocuses = remember { SPEEDS.indices.map { if (it == 0) speedFirstFocus else FocusRequester() } }
            val panelWidth = if (quickPanel == QuickPanel.SPEED) 260.dp else 420.dp
            Column(
                Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = 36.dp, bottom = 164.dp)
                    .width(panelWidth).heightIn(max = 300.dp)
                    .background(Color(0xF20B1018), RoundedCornerShape(16.dp))
                    .border(1.dp, Color(0x553B4655), RoundedCornerShape(16.dp))
                    .padding(14.dp),
            ) {
                Text(
                    if (quickPanel == QuickPanel.SPEED) "倍速播放" else "选集",
                    color = TextSub,
                    fontSize = TypeScale.sp12,
                    modifier = Modifier.padding(bottom = 10.dp),
                )
                if (quickPanel == QuickPanel.SPEED) {
                    LazyColumn(
                        Modifier.heightIn(max = 250.dp)
                            .onFocusChanged {
                                if (it.hasFocus) quickContentHasFocus = true
                                else if (quickContentHasFocus) dismissSpeedPanel()
                            }
                            .focusGroup(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(SPEEDS.size) { index ->
                            val s = SPEEDS[index]
                            val active = kotlin.math.abs(speedState.userSpeed - s) < 0.01f
                            FocusSurface(
                                modifier = Modifier.fillMaxWidth().height(36.dp)
                                    .focusRequester(speedItemFocuses[index])
                                    .focusProperties {
                                        up = if (index == 0) triggerFocus else FocusRequester.Default
                                        down = if (index == SPEEDS.lastIndex) triggerFocus else FocusRequester.Default
                                        left = playFocus
                                        right = if (item.seriesId != null) episodeFocus else menuFocus
                                    },
                                corner = 8.dp,
                                scaleTo = 1.08f,
                                onClick = {
                                    selectUserSpeed(s)
                                    closeQuickPanel(speedFocus)
                                },
                            ) { focused ->
                                Box(
                                    Modifier.fillMaxSize().background(
                                        if (active) Accent else if (focused) Color(0x55FFFFFF) else Color(0x18FFFFFF),
                                        RoundedCornerShape(8.dp),
                                    ).then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        if (s == 1f) "1.0x" else "${s}x",
                                        color = if (active) Color(0xFF06101F) else TextMain,
                                        fontSize = TypeScale.sp13,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    if (seasons.isNotEmpty()) {
                        LazyRow(
                            Modifier.fillMaxWidth().height(48.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            rowItemsIndexed(seasons, key = { _, season -> season.id }) { index, season ->
                                val seasonFocus = seasonFocuses.getOrPut(season.id) { FocusRequester() }
                                val active = season.id == selectedSeasonId
                                var seasonFocused by remember(season.id) { mutableStateOf(false) }
                                Box(
                                    Modifier.height(40.dp)
                                        .widthIn(min = 64.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            when {
                                                active -> Accent
                                                seasonFocused -> Color(0x33FFFFFF)
                                                else -> Color(0x14FFFFFF)
                                            }
                                        )
                                        .border(
                                            if (seasonFocused) 2.dp else 1.dp,
                                            if (seasonFocused) Color.White else Color(0x22FFFFFF),
                                            RoundedCornerShape(8.dp),
                                        )
                                        .focusRequester(seasonFocus)
                                        .focusProperties {
                                            left = FocusRequester.Default
                                            right = FocusRequester.Default
                                            up = triggerFocus
                                            down = if (!episodesLoading && quickEpisodes.isNotEmpty() && season.id == selectedSeasonId) {
                                                episodeItemFocuses.getOrPut(quickEpisodes.first().id) { FocusRequester() }
                                            } else FocusRequester.Default
                                        }
                                        .onFocusChanged {
                                            seasonFocused = it.isFocused
                                            if (it.isFocused) quickContentHasFocus = true
                                        }
                                        .clickable {
                                            if (selectedSeasonId != season.id) {
                                                seasonChangePendingFocus = true
                                                val sid = item.seriesId
                                                val cached = if (sid == null) null else episodePages.cached(season.id) {
                                                    LibraryCache.episodesOf(sid, season.id)
                                                }
                                                quickEpisodes = cached ?: sid?.let { LibraryCache.episodesStaleOf(it, season.id) }.orEmpty()
                                                episodesLoading = cached == null && quickEpisodes.isEmpty()
                                                episodesLoadFailed = false
                                                selectedSeasonId = season.id
                                            }
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        season.name,
                                        color = if (active) Color(0xFF06101F) else TextMain,
                                        fontSize = TypeScale.sp12,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 16.dp),
                                    )
                                }
                            }
                        }
                    }
                    if (episodesLoadFailed) {
                        FocusSurface(
                            modifier = Modifier.height(32.dp).fillMaxWidth(),
                            focusRequester = episodeRetryFocus,
                            onClick = {
                                seasonChangePendingFocus = true
                                episodeRetry++
                            },
                        ) {
                            Text("剧集读取失败 · 点此重试", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = TextMain, fontSize = TypeScale.sp12)
                        }
                    }
                    Box(Modifier.weight(1f, fill = false)) {
                        if (quickEpisodes.isEmpty() && (seasonsLoading || episodesLoading)) {
                            CircularProgressIndicator(
                                modifier = Modifier.align(Alignment.Center).size(20.dp),
                                color = Accent,
                                strokeWidth = 2.dp,
                            )
                        } else if (quickEpisodes.isEmpty() && !episodesLoadFailed) {
                            Text(
                                "本季暂无集数",
                                color = TextSub,
                                fontSize = TypeScale.sp12,
                                modifier = Modifier.align(Alignment.Center),
                            )
                        } else if (quickEpisodes.isNotEmpty()) {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(5),
                                modifier = Modifier.heightIn(max = if (seasons.isEmpty()) 250.dp else 205.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                gridItemsIndexed(quickEpisodes, key = { _, ep -> ep.id }) { index, ep ->
                                    val episodeFocus = episodeItemFocuses.getOrPut(ep.id) { FocusRequester() }
                                    val active = ep.id == item.id
                                    val episodeEnabled = active || onPlayNext != null
                                    FocusSurface(
                                        modifier = Modifier.size(width = 64.dp, height = 40.dp)
                                            .alpha(if (episodeEnabled) 1f else 0.4f)
                                            .focusRequester(episodeFocus)
                                            .focusProperties {
                                                canFocus = episodeEnabled
                                                left = FocusRequester.Default
                                                right = FocusRequester.Default
                                                up = if (index < 5) {
                                                    seasonFocuses[selectedSeasonId] ?: FocusRequester.Default
                                                } else FocusRequester.Default
                                                down = if (index / 5 == quickEpisodes.lastIndex / 5) triggerFocus else FocusRequester.Default
                                            },
                                        corner = 6.dp,
                                        scaleTo = 1.08f,
                                        onFocusChanged = { if (it) quickContentHasFocus = true },
                                        onClick = {
                                            if (active) {
                                                closeQuickPanel(triggerFocus)
                                            } else if (episodeEnabled) {
                                                quickPanel = QuickPanel.NONE
                                                switchEpisode(ep)
                                            }
                                        },
                                    ) { focused ->
                                        Box(
                                            Modifier.fillMaxSize().background(
                                                if (active) Accent else if (focused) Color(0x55FFFFFF) else Color(0x18FFFFFF),
                                                RoundedCornerShape(6.dp),
                                            ).then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(6.dp)) else Modifier),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                ep.indexNumber?.toString() ?: "-",
                                                color = if (active) Color(0xFF06101F) else TextMain,
                                                fontSize = TypeScale.sp12,
                                                maxLines = 1,
                                                textAlign = TextAlign.Center,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showExitPrompt) {
            Text(
                "再按一次返回退出播放",
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 32.dp)
                    .background(Color(0xCC0B1018), RoundedCornerShape(18.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                color = TextMain,
                fontSize = TypeScale.sp12,
                maxLines = 1,
            )
        }

        AnimatedVisibility(
            visible = optionMenu,
            enter = fadeIn() + scaleIn(initialScale = 0.96f),
            exit = fadeOut() + scaleOut(targetScale = 0.98f),
        ) {
            val menuMpv = mpvBackend.takeIf { activeEngine == "mpv" }
            val mpvTracks = remember(menuMpv, mpvMenuTrackRevision, subtitlePreference) { menuMpv?.menuTracks() }
            OptionMenu(
                exo = exo,
                item = item,
                resizeMode = resizeMode,
                currentSourceId = currentSourceId,
                subScale = subScale,
                audioDecodeMode = audioDecodeMode,
                audioSupport = audioSupport,
                seekStepSeconds = seekStepSeconds,
                subtitleOffsetMs = subtitleOffsetMs,
                activeEngine = activeEngine,
                audioCaps = audioCaps,
                subtitleStreams = playbackSource?.subtitleStreams
                    ?: mediaSources.firstOrNull { it.id == currentSourceId }?.subtitleStreams
                    ?: mediaSources.firstOrNull()?.subtitleStreams.orEmpty(),
                subtitlePreference = subtitlePreference,
                currentMpvSubtitleIndex = mpvTracks?.subtitleIndex,
                currentMpvSubtitleDisabled = mpvTracks?.subtitleDisabled == true,
                audioStreams = playbackSource?.audioStreams
                    ?: mediaSources.firstOrNull { it.id == currentSourceId }?.audioStreams
                    ?: mediaSources.firstOrNull()?.audioStreams.orEmpty(),
                selectedAudioStreamIndex = if (activeEngine == "mpv") mpvTracks?.audioIndex else selectedAudioStreamIndex,
                audioMapping = audioMapping,
                subtitleMapping = subtitleMapping,
                mpvUncertainAudio = mpvTracks?.uncertainAudio.orEmpty(),
                currentMpvAudioId = mpvTracks?.playerAudioId,
                onPlayerAudioSelected = { key, mpvId ->
                    // A real player track is selectable even without an Emby identity; never persist it.
                    pendingManualAudio = null
                    AppRuntime.prefs?.rememberAudioTrack(item.id, -1, playbackSource)
                    audioSelectionApplied = true
                    if (activeEngine == "mpv" && mpvId != null) {
                        mpvBackend?.selectPlayerAudioTrack(mpvId)
                        mpvMenuTrackRevision++
                    }
                    if (activeEngine == "media3" && key != null && exo != null) {
                        val supported = exo?.currentTracks?.groups.orEmpty().any { it.mediaTrackGroup == key.group &&
                            key.index in 0 until it.length && it.isTrackSupported(key.index) }
                        if (supported) exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).addOverride(TrackSelectionOverride(key.group, key.index)).build()
                        else playbackStatusNotice = "本机不支持这条音轨"
                    }
                },
                onAudioStreamSelected = { streamIndex, override, unsupported ->
                    val source = playbackSource
                    if (source != null && source.audioStreams.any { it.index == streamIndex }) {
                        audioSelectionApplied = true
                        audioRecoveryJob?.cancel()
                        audioRecoveryJob = null
                        audioRecoveryTrack = null
                        audioRecoverySourceId = null
                        val requiresNegotiation = currentTarget?.direct == false
                        val mapped = if (activeEngine == "mpv")
                            mpvBackend?.hasAudioMapping(streamIndex) == true else audioMapping.playerFor(streamIndex) != null
                        if (mapped || requiresNegotiation) currentPath = currentPath?.copy(audioTrack = streamIndex.toString())
                        pendingManualAudio = manualSelection(source, TrackMemoryType.Audio, streamIndex)
                        if (pendingManualAudio?.identity is TrackMemoryIdentity.Unavailable) {
                            AppRuntime.prefs?.rememberAudioTrack(item.id, streamIndex, source)
                        }
                        manualAudioStreamSelection = true
                        if (mapped && playbackStatusNotice == AUDIO_TRACK_UNRESOLVED_NOTICE) playbackStatusNotice = null
                        if (requiresNegotiation) {
                            loadSource(forceTranscode = currentTarget?.playMethod == "Transcode", audioStreamIndex = streamIndex)
                        } else if (!mapped) {
                            pendingManualAudio = null
                            showTimelineNotice(AUDIO_TRACK_UNRESOLVED_NOTICE)
                            PageLog.add("trackSelection action=unresolved embyIndex=$streamIndex")
                        } else if (activeEngine == "mpv") {
                            mpvBackend?.setAudioTrack(streamIndex)
                            mpvMenuTrackRevision++
                            rememberConfirmedAudio(mpvBackend?.currentAudioEmbyIndex())
                        } else if (unsupported) {
                            audioDecodeNotice = "本机不支持所选音轨，正在尝试兼容播放路径"
                            PageLog.add("audioCapability action=manual-unsupported index=$streamIndex")
                            requestAudioRecovery("manual-unsupported")
                        } else if (exo != null && override != null && exo?.currentTracks?.groups.orEmpty().any { group ->
                                group.mediaTrackGroup == override.mediaTrackGroup && override.trackIndices.all { group.isTrackSupported(it) }
                            }) {
                            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .clearOverridesOfType(C.TRACK_TYPE_AUDIO).addOverride(override).build()
                        }
                    }
                },
                onServerSubtitleSelected = { index ->
                    playbackSource?.let { source ->
                        pendingManualSubtitle = manualSelection(source, TrackMemoryType.Subtitle, index)
                        if (pendingManualSubtitle?.identity is TrackMemoryIdentity.Unavailable) {
                            AppRuntime.prefs?.rememberSubtitleTrack(item.id, "track:emby:$index", source)
                        }
                        subtitlePreference = "track:emby:$index"
                        subtitleSelectionApplied = true
                        val mapped = subtitleMapping.playerFor(index)
                        if (currentTarget?.direct == false) {
                            loadSource(forceTranscode = currentTarget?.playMethod == "Transcode")
                        } else if (activeEngine == "mpv") {
                            mpvBackend?.setSubtitleTrack(index)
                            rememberConfirmedSubtitle(mpvBackend?.currentSubtitleEmbyIndex())
                        } else if (exo != null && mapped != null && exo?.currentTracks?.groups.orEmpty().any {
                                it.mediaTrackGroup == mapped.group && it.isTrackSupported(mapped.index)
                            }) {
                            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                .addOverride(TrackSelectionOverride(mapped.group, mapped.index)).build()
                        } else {
                            playbackStatusNotice = "字幕对应关系不确定，可在菜单选择播放器字幕"
                        }
                    }
                },
                onSubtitleSelected = { key ->
                    subtitleSelectionApplied = true
                    val stored = when {
                        key == null -> "off"
                        key == "auto" -> "auto"
                        else -> "track:$key"
                    }
                    val localKey = key?.takeUnless { it == "auto" }?.let {
                        val groupId = it.substringBeforeLast(':', "")
                        val trackIndex = it.substringAfterLast(':').toIntOrNull()
                        exo?.currentTracks?.groups.orEmpty().firstOrNull { group -> group.type == C.TRACK_TYPE_TEXT && group.mediaTrackGroup.id == groupId }
                            ?.let { group -> trackIndex?.let { index -> subtitleMapping.embyFor(Media3TrackKey(group.mediaTrackGroup, index)) } }
                    }
                    val serverPreference = when {
                        key == null || key == "auto" -> stored
                        key.startsWith("emby:") -> stored
                        localKey != null -> "track:emby:$localKey"
                        else -> null
                    }
                    pendingManualSubtitle = null
                    val source = playbackSource
                    val serverIndex = serverPreference?.removePrefix("track:emby:")?.toIntOrNull()
                    if (source != null && serverIndex != null && source.subtitleStreams.count { it.index == serverIndex } == 1) {
                        pendingManualSubtitle = manualSelection(source, TrackMemoryType.Subtitle, serverIndex)
                        if (pendingManualSubtitle?.identity is TrackMemoryIdentity.Unavailable) {
                            AppRuntime.prefs?.rememberSubtitleTrack(item.id, serverPreference, source)
                        }
                    } else {
                        // OFF/AUTO are durable modes. Unmapped local choices retire an earlier TRACK.
                        AppRuntime.prefs?.rememberSubtitleTrack(item.id, serverPreference?.takeIf { it == "off" || it == "auto" }, source)
                    }
                    subtitlePreference = stored
                    if (currentTarget?.direct == false && serverPreference != null) {
                        loadSource(forceTranscode = currentTarget?.playMethod == "Transcode")
                    } else if (key == "auto") {
                        loadSource(forceTranscode = false)
                    } else if (activeEngine == "mpv") {
                        if (key == null) mpvBackend?.disableSubtitle()
                        else if (key == "auto") mpvBackend?.enableSubtitleAuto()
                        else key.removePrefix("emby:").toIntOrNull()?.let { mpvBackend?.setSubtitleTrack(it) }
                        rememberConfirmedSubtitle(mpvBackend?.currentSubtitleEmbyIndex())
                    } else if (exo != null) {
                        when {
                            key == null -> exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
                            key == "auto" -> exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
                            else -> {
                                val id = key.substringBeforeLast(':', "")
                                val index = key.substringAfterLast(':').toIntOrNull()
                                val group = exo?.currentTracks?.groups.orEmpty().firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.mediaTrackGroup.id == id }
                                if (group != null && index != null && index in 0 until group.length) {
                                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                        .addOverride(TrackSelectionOverride(group.mediaTrackGroup, index)).build()
                                }
                            }
                        }
                    }
                },
                onSubtitleOffset = {
                    subtitleOffsetMs = it.coerceIn(-10_000L, 10_000L)
                    mpvBackend?.setSubtitleOffset(subtitleOffsetMs)
                    AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
                },
                onSubScale = {
                    subScale = it
                    AppRuntime.prefs?.subtitleScale = it
                    val subtitleSp = when { it >= 2.3f -> 38.4f; it >= 1.9f -> 32f; it >= 1.5f -> 25.6f; it >= 1.2f -> 20.8f; else -> 16f }
                    mpvBackend?.setSubtitleFontSize((subtitleSp * context.resources.displayMetrics.density).toInt())
                },
                onAudioDecodeMode = { mode ->
                    audioDecodeMode = mode
                    AppRuntime.prefs?.audioDecodeMode = mode
                    audioDecodeNotice = when (mode) {
                        "soft" -> "已请求避免编码直通，实际解码路径以运行快照为准"
                        "passthrough" -> "已请求优先编码直通，实际输出以运行快照为准"
                        else -> "已切换到自动音频解码"
                    }
                    if (mode == "passthrough") enginePinned = "media3"
                    engineSwitchTrace.add("audio-decode-mode=$mode")
                    reloadForceTranscode = false
                    requestPlaybackReload(sessionGeneration)
                },
                onSeekStepChanged = {
                    seekStepSeconds = it
                    AppRuntime.prefs?.seekStepSeconds = it
                },
                onSwitchEngine = {
                    val next = if (activeEngine == "mpv") "media3" else "mpv"
                    if (next == "media3" || mpvAvailable) {
                        beginManualAttempt()
                        closeOptionMenu()
                        enginePinned = next
                        reloadForceTranscode = false
                        reportError("正在切换播放内核…")
                        requestPlaybackReload(sessionGeneration)
                    }
                },
                onlyMedia3Available = !mpvAvailable,
                onResizeMode = { resizeMode = it },
                onSwitchSource = { sid ->
                    closeOptionMenu()
                    pendingManualAudio = null
                    pendingManualSubtitle = null
                    AppRuntime.prefs?.rememberSource(item.id, sid)
                    directFallbackTried = false
                    transcodeFallbackTried = false
                    forceDirectNext = false
                    degraded = false
                    currentSourceId = sid
                    enginePinned = null
                    audioRecoveryTrack = null
                    audioRecoverySourceId = null
                    reloadForceTranscode = AppRuntime.prefs?.forceTranscode ?: false
                    requestPlaybackReload(sessionGeneration)
                },
                onRememberIntro = {
                    AppRuntime.prefs?.setIntroSeconds(item.id, (position / 1000L).toInt())
                    closeOptionMenu()
                },
                onClose = { closeOptionMenu() },
            )
        }
        AnimatedVisibility(
            visible = volumeOsdVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomEnd).playerOverlayPadding(end = 32.dp, bottom = 156.dp),
        ) {
            Column(
                Modifier.background(Color(0xE6070A12), RoundedCornerShape(6.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(
                        if (playerVolumePercent == 0) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                        contentDescription = "音量",
                        tint = TextMain,
                        modifier = Modifier.size(20.dp),
                    )
                    Text("$playerVolumePercent%", color = TextMain, fontSize = TypeScale.sp14, fontWeight = FontWeight.SemiBold)
                }
                Box(Modifier.width(150.dp).height(4.dp).background(Color(0x44FFFFFF), RoundedCornerShape(2.dp))) {
                    Box(
                        Modifier.fillMaxWidth(playerVolumePercent / 100f).fillMaxHeight()
                            .background(Accent, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
        if (passthroughPromptVisible) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                GlassPanel(Modifier.width(520.dp), corner = 8.dp, fillColor = Color(0xF018202B)) {
                    Text(
                        "当前观测到编码直通路径，音量可能由电视/功放控制；按 OK 尝试其他输出策略",
                        Modifier.padding(horizontal = 24.dp, vertical = 22.dp),
                        color = TextMain,
                        fontSize = TypeScale.sp16,
                    )
                }
            }
        }
        audioDecodeNotice?.let { notice ->
            Text(notice, Modifier.align(Alignment.BottomEnd).playerOverlayPadding(bottom = 24.dp).background(Color(0xAA10141D), RoundedCornerShape(8.dp)).padding(horizontal = 12.dp, vertical = 8.dp), color = TextMain, fontSize = TypeScale.sp11)
            LaunchedEffect(notice) { delay(3_000); audioDecodeNotice = null }
        }
    }
    if (showMpvConfirm) {
        Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
            GlassPanel(Modifier.width(480.dp), corner = 18.dp, fillColor = Color(0xF018202B)) {
                Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("Media3 无法播放该片，是否尝试 mpv 内核？", color = TextMain, fontSize = TypeScale.sp17)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        FocusSurface(Modifier.width(130.dp).height(42.dp), corner = 10.dp, onClick = {
                            engineSwitchTrace.add("user-confirmed-mpv")
                            showMpvConfirm = false
                            beginManualAttempt()
                            enginePinned = "mpv"
                            reloadForceTranscode = false
                            requestPlaybackReload(sessionGeneration)
                        }) { focused ->
                            Box(Modifier.fillMaxSize().background(if (focused) Accent else Color(0x22FFFFFF), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                Text("尝试", color = if (focused) Color(0xFF06101F) else TextMain)
                            }
                        }
                        FocusSurface(Modifier.width(130.dp).height(42.dp), corner = 10.dp, onClick = {
                            engineSwitchTrace.add("user-declined-mpv")
                            showMpvConfirm = false
                            reportError("Media3 播放失败。可导出诊断包或手动切换播放内核。")
                        }) { focused ->
                            Box(Modifier.fillMaxSize().background(if (focused) Color(0x33FFFFFF) else Color(0x12FFFFFF), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                Text("取消", color = TextMain)
                            }
                        }
                    }
                }
            }
        }
    }
    DiagExportDialog(visible = showDiagExport, onDismiss = { showDiagExport = false }) { outcome ->
        val payload = withContext(Dispatchers.Main.immediate) { buildDiagPayload(outcome) }
        exportDiagnosticBundle(context, payload, "playback")
    }
    }
}
}
