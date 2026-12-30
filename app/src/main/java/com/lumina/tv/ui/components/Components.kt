package com.lumina.tv.ui.components

import com.lumina.tv.data.ImageSizes

import com.lumina.tv.ui.theme.TvTypeFloor

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.zIndex

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusDirection
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.Accent2
import com.lumina.tv.ui.theme.Glass
import com.lumina.tv.ui.theme.GlassLine
import com.lumina.tv.ui.theme.Ink
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.ThemeRuntime
import com.lumina.tv.ui.theme.LocalPosterFocusEnvironment
import com.lumina.tv.ui.theme.LocalPosterDisplayPreferences
import com.lumina.tv.ui.theme.PosterFocusSpec
import com.lumina.tv.ui.theme.PosterFocusVisual
import com.lumina.tv.ui.theme.Radius
import com.lumina.tv.ui.theme.ShapeScale
import com.lumina.tv.ui.theme.TypeScale
import dev.chrisbanes.haze.HazeState
import com.lumina.tv.ui.theme.enterSpring
import com.lumina.tv.ui.theme.exitTween
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay

/** 极光背景：深空底 + 两团缓慢漂移的光晕，营造 iOS 玻璃质感的空间感。 */
@Composable
fun AuroraBackground(
    modifier: Modifier = Modifier,
    active: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val drift = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            drift.animateTo(1f, tween(18000))
            drift.animateTo(0f, tween(18000))
        }
    }
    Box(modifier.fillMaxSize().background(Ink)) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF0B1020), Ink, Color(0xFF0A0D18)),
                    start = Offset(0f, 0f),
                    end = Offset(w, h),
                )
            )
            val x1 = w * (0.12f + 0.10f * drift.value)
            val y1 = h * (0.10f + 0.06f * drift.value)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Accent.copy(alpha = 0.30f), Color.Transparent),
                    center = Offset(x1, y1),
                    radius = w * 0.55f,
                ),
                radius = w * 0.55f,
                center = Offset(x1, y1),
            )
            val x2 = w * (0.86f - 0.08f * drift.value)
            val y2 = h * (0.16f + 0.10f * drift.value)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Accent2.copy(alpha = 0.26f), Color.Transparent),
                    center = Offset(x2, y2),
                    radius = w * 0.45f,
                ),
                radius = w * 0.45f,
                center = Offset(x2, y2),
            )
            val x3 = w * (0.55f + 0.12f * drift.value)
            val y3 = h * (0.95f - 0.05f * drift.value)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF35E0D0).copy(alpha = 0.14f), Color.Transparent),
                    center = Offset(x3, y3),
                    radius = w * 0.38f,
                ),
                radius = w * 0.38f,
                center = Offset(x3, y3),
            )
        }
        content()
    }
}

/** 通用玻璃面板：半透明填色 + 1px 高光描边 + 大圆角，质感跟随设置页档位。 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    corner: Dp? = null,
    focused: Boolean = false,
    fillColor: Color? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier
            .clip(corner?.let { RoundedCornerShape(it) } ?: ShapeScale.panel)
            .background(fillColor ?: ThemeRuntime.glassFill(focused))
            .then(if (fillColor == Color.Transparent) Modifier else Modifier.border(
                width = if (focused) 1.5.dp else 1.dp,
                color = if (focused) ThemeRuntime.glassEdgeStrong else ThemeRuntime.glassEdge,
                shape = corner?.let { RoundedCornerShape(it) } ?: ShapeScale.panel,
            ))
    ) {
        content()
        if (fillColor != Color.Transparent) Box(
            Modifier
                .fillMaxWidth()
                .height(60.dp)
                .align(Alignment.TopCenter)
                .background(
                    Brush.verticalGradient(
                    listOf(ThemeRuntime.glassHighlight, Color.Transparent)
                    )
                )
        )
    }
}

@Composable
fun FrostPanel(
    modifier: Modifier = Modifier,
    hazeState: HazeState,
    corner: Dp = Radius.l,
    strong: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    // Legacy detail/list panels stay flat. Only M30's explicit navigation/control/modal
    // surfaces allocate effects, so they cannot bypass the global three-layer budget.
    val shape = RoundedCornerShape(corner)
    Box(modifier.clip(shape).background(
        if (strong) ThemeRuntime.frostStrongFallback else ThemeRuntime.frostFallback,
    ).border(1.dp, if (strong) ThemeRuntime.glassEdgeStrong else ThemeRuntime.glassEdgeNeutral, shape)) {
        content()
    }
}

enum class FocusFamily { Poster, DenseGrid, Button, DetailPanel }

object FocusScale {
    const val POSTER_LARGE = 1.08f
    const val POSTER_MEDIUM = 1.07f
    const val DENSE_GRID = 1.05f
    const val ULTRA_DENSE = 1.05f
}

private const val FOCUS_ANIMATION_DURATION_MS = 160

/** 放大后需要的额外内边距，避免四角卡被 Lazy 容器裁切。 */
internal fun focusGutter(cardWidth: Dp, maxScale: Float): Dp =
    (((maxScale - 1f) / 2f) * cardWidth.value).dp + 8.dp

private data class FocusSpec(
    val scale: Float,
    // Retained for call-site compatibility; focus animation now uses MotionSpec.
    val duration: Int,
)
private fun FocusFamily.spec(): FocusSpec = when (this) {
    FocusFamily.Poster -> FocusSpec(FocusScale.POSTER_LARGE, FOCUS_ANIMATION_DURATION_MS)
    FocusFamily.DenseGrid -> FocusSpec(FocusScale.DENSE_GRID, FOCUS_ANIMATION_DURATION_MS)
    FocusFamily.Button -> FocusSpec(1.04f, FOCUS_ANIMATION_DURATION_MS)
    FocusFamily.DetailPanel -> FocusSpec(1.02f, FOCUS_ANIMATION_DURATION_MS)
}

/**
 * 海报选中态：光晕只属于封面，圆角内的三层柔光与 1dp 内环不覆盖片名区。
 * 先绘制封面，再叠加向内渐淡的光晕；浮起阴影由封面自己的 graphicsLayer 提供。
 */
internal fun Modifier.posterFocusGlow(strength: () -> Float, corner: Dp, accent: Color, ringBrush: Brush): Modifier {
    return this.clip(RoundedCornerShape(corner)).drawWithContent {
        drawContent()
        val s = strength()
        if (s <= 0.001f) return@drawWithContent
        val cornerPx = corner.toPx()
        val layers = arrayOf(
            3.dp.toPx() to 0.10f,
            6.dp.toPx() to 0.06f,
            9.dp.toPx() to 0.03f,
        )
        layers.forEach { (width, alpha) ->
            val inset = width / 2f
            drawRoundRect(
                color = accent.copy(alpha = alpha * s),
                topLeft = Offset(inset, inset),
                size = Size(size.width - width, size.height - width),
                cornerRadius = CornerRadius((cornerPx - inset).coerceAtLeast(0f)),
                style = Stroke(width = width),
            )
        }
        val ringWidth = 1.dp.toPx()
        val inset = ringWidth / 2f
        drawRoundRect(
            brush = ringBrush,
            alpha = s,
            topLeft = Offset(inset, inset),
            size = Size(size.width - ringWidth, size.height - ringWidth),
            cornerRadius = CornerRadius(cornerPx),
            style = Stroke(width = ringWidth),
        )
    }
}

internal fun activateFocusSurface(enabled: Boolean = true, onClick: () -> Unit) {
    if (enabled) onClick()
}

internal suspend fun requestSurfaceInitialFocus(
    requested: Boolean,
    enabled: () -> Boolean,
    awaitReady: suspend () -> Unit = { kotlinx.coroutines.yield() },
    request: () -> Unit,
) {
    if (!requested || !enabled()) return
    awaitReady()
    if (enabled()) request()
}

internal fun relocateDisabledSurfaceFocus(
    enabled: Boolean,
    wasFocused: Boolean,
    next: () -> Boolean,
    previous: () -> Boolean,
    clear: () -> Unit,
): Boolean {
    if (enabled || !wasFocused) return false
    if (!next() && !previous()) clear()
    return true
}

/** 可聚焦容器：缩放 + 高光描边的统一交互语言。 */
@Composable
fun FocusSurface(
    modifier: Modifier = Modifier,
    corner: Dp = Radius.l,
    scaleTo: Float? = null,
    focusFamily: FocusFamily = FocusFamily.Button,
    requestFocus: Boolean = false,
    focusRequester: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onFocusChanged: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
    activeBorder: Color? = null,
    onClick: () -> Unit,
    content: @Composable (focused: Boolean) -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    var interactionFocused by remember { mutableStateOf(false) }
    val focused = enabled && interactionFocused
    var wasFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val recoverRegionFocus = rememberTvFocusRecovery()
    val currentEnabled by rememberUpdatedState(enabled)
    val focusSpec = focusFamily.spec()
    val scale = remember { Animatable(1f) }
    LaunchedEffect(focused, scaleTo, focusSpec) {
        scale.animateTo(
            targetValue = if (focused) (scaleTo ?: focusSpec.scale) else 1f,
            animationSpec = if (focused) enterSpring() else exitTween(),
        )
    }
    val requestFocusRequester = remember { FocusRequester() }
    LaunchedEffect(requestFocus, enabled) {
        requestSurfaceInitialFocus(requestFocus, { currentEnabled }, awaitReady = { androidx.compose.runtime.withFrameNanos { } }) {
            requestFocusRequester.requestTvFocus()
        }
    }
    LaunchedEffect(enabled) {
        if (relocateDisabledSurfaceFocus(enabled, wasFocused,
                next = { focusManager.moveFocus(FocusDirection.Next) },
                previous = { focusManager.moveFocus(FocusDirection.Previous) },
                clear = { recoverRegionFocus(FocusDirection.Next) })) wasFocused = false
    }
    Box(
        modifier
            .focusRequester(requestFocusRequester)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties { canFocus = enabled }
            .onFocusChanged {
                interactionFocused = it.isFocused
                // Keep ownership until the disable effect can choose a legal successor.
                if (enabled || it.isFocused) wasFocused = it.isFocused
                onFocusChanged?.invoke(enabled && it.isFocused)
                if (enabled && it.isFocused) onFocused?.invoke()
            }
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                shadowElevation = 0f
                shape = RoundedCornerShape(corner)
                clip = false
            }
            .clip(RoundedCornerShape(corner))
            .background(ThemeRuntime.glassFill(focused))
            .border(
                1.dp,
                activeBorder ?: if (focused) Color.White.copy(alpha = 0.28f) else Color(0x24FFFFFF),
                RoundedCornerShape(corner),
            )
            .clickable(enabled = enabled, interactionSource = interaction, indication = null,
                onClick = { activateFocusSurface(enabled, onClick) })
    ) { content(focused) }
}

@Composable
internal fun ResumeRemovalPill(focusRequester: FocusRequester, onClick: () -> Unit) {
    val shape = RoundedCornerShape(17.dp)
    FocusSurface(
        modifier = Modifier.size(width = 84.dp, height = 34.dp),
        corner = 17.dp,
        scaleTo = 1.07f,
        focusRequester = focusRequester,
        onClick = onClick,
    ) { focused ->
        val tint = if (focused) Color(0xFFFFC5BD) else TextMain
        Row(
            Modifier.fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0x38FFFFFF), Color(0x0DFFFFFF))), shape)
                .border(if (focused) 1.5.dp else 0.5.dp, tint.copy(alpha = if (focused) 0.9f else 0.36f), shape),
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
            Text("移除", color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

/** 海报卡片：竖版封面 + 进度条 + 标题。 */
@Composable
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun PosterCard(
    item: MediaItem,
    imageUrl: String?,
    width: Dp? = null,
    aspectRatio: Float = 1.5f,
    titleOverlay: Boolean = false,
    titleAlwaysVisible: Boolean = false,
    titleOverride: String? = null,
    focusScale: Float = FocusScale.POSTER_LARGE,
    neighborFocusStrength: Float = 0f,
    requestInitialFocus: Boolean = false,
    focusRequester: FocusRequester? = null,
    upFocus: FocusRequester? = null,
    onFocused: (() -> Unit)? = null,
    onMenuKey: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val cardTitle = titleOverride ?: item.name
    val displayPreferences = LocalPosterDisplayPreferences.current
    val initialFocusRequester = remember { FocusRequester() }
    var focused by remember(item.id) { mutableStateOf(false) }
    val cardShape = if (titleOverlay) RoundedCornerShape(10.dp) else ShapeScale.card
    // ShapeScale.card 为 RoundedCornerShape(14.dp)，这里用等价 Dp 供光晕圆角使用。
    val cardCorner = if (titleOverlay) 10.dp else 14.dp
    val focusBorderBrush = remember { Brush.verticalGradient(TopLightBorderSpec.colors) }
    val glowRingBrush = remember(Accent) {
        Brush.verticalGradient(listOf(
            Color.White.copy(alpha = 0.85f),
            Accent.copy(alpha = 0.45f),
            Color.White.copy(alpha = 0.20f),
        ))
    }
    // Row owners provide distance-based depth; the focused card retains its own lift.
    // M17 shares focus motion while retaining lift, image zoom, opacity and clipped glow.
    val scale = remember { Animatable(1f) }
    // 视觉模式：halo 用白色外环，legacy 保持原强调色柔光；低端机/关闭动画时自动降级。
    val focusVisual = LocalPosterFocusEnvironment.current.resolve(ThemeRuntime.posterFocusVisual)
    val resolvedScale = PosterFocusSpec.scale(focusScale, focusVisual)
    fun focusProgress(): Float =
        ((scale.value - 1f) / (resolvedScale - 1f).coerceAtLeast(0.0001f)).coerceIn(0f, 1f)
    val cardAlpha by animateFloatAsState(
        targetValue = if (focused) 1f else 0.75f,
        animationSpec = enterSpring(),
        label = "posterFocusAlpha",
    )
    val neighborSink by animateFloatAsState(
        targetValue = if (focused) 0f else neighborFocusStrength.coerceIn(0f, 1f),
        animationSpec = enterSpring(),
        label = "posterNeighborSink",
    )
    LaunchedEffect(focused, resolvedScale) {
        scale.animateTo(
            targetValue = if (focused) resolvedScale else 1f,
            animationSpec = if (focused) enterSpring() else exitTween(),
        )
    }
    LaunchedEffect(requestInitialFocus) {
        if (requestInitialFocus) {
            androidx.compose.runtime.withFrameNanos { }
            val restored = initialFocusRequester.requestTvFocus()
            if (!restored) {
                androidx.compose.runtime.withFrameNanos { }
                if (!initialFocusRequester.requestTvFocus())
                    com.lumina.tv.diag.PageLog.add("posterFocus restore failed")
            }
        }
    }
    Column(
        modifier
            .zIndex(if (focused) 6f else 0f)
            .then(if (width != null) Modifier.width(width) else Modifier.fillMaxWidth())
            .then(if (titleOverlay) Modifier.aspectRatio(1f / aspectRatio) else Modifier)
            .focusRequester(initialFocusRequester)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties { if (upFocus != null) up = upFocus }
            .onFocusChanged { focused = it.isFocused; if (it.isFocused) onFocused?.invoke() }
            .graphicsLayer {
                scaleX = scale.value * (1f - 0.04f * neighborSink)
                scaleY = scale.value * (1f - 0.04f * neighborSink)
                val progress = focusProgress()
                translationY = (-PosterFocusSpec.lift(focusVisual).value * progress + 6f * neighborSink).dp.toPx()
                alpha = cardAlpha
            }
            .onPreviewKeyEvent { event ->
                if (onMenuKey != null && event.type == KeyEventType.KeyDown && event.key == Key.Menu &&
                    event.nativeKeyEvent.repeatCount == 0
                ) {
                    onMenuKey()
                    true
                } else false
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f / aspectRatio)
                // Two shadow layers, as used by Modifier.shadow, with deferred animation reads.
                // Outer environment shadow and inner contact shadow never change measurement.
                .graphicsLayer {
                    shape = cardShape
                    clip = false
                    shadowElevation = PosterShadowSpec.ambientElevation(focusProgress(), focusVisual).toPx()
                    ambientShadowColor = if (focused) Color.Black.copy(alpha = 0.12f) else Color.Transparent
                    spotShadowColor = if (focused) Color.Black.copy(alpha = 0.18f) else Color.Transparent
                }
                .graphicsLayer {
                    shape = cardShape
                    clip = false
                    shadowElevation = PosterShadowSpec.contactElevation(focusProgress(), focusVisual).toPx()
                    ambientShadowColor = if (focused) Color.Black.copy(alpha = 0.50f) else Color.Transparent
                    spotShadowColor = if (focused) Color.Black.copy(alpha = 0.65f) else Color.Transparent
                }
                .then(if (focused && focusVisual == PosterFocusVisual.Legacy) Modifier.border(1.dp, Accent.copy(alpha = 0.45f), cardShape) else Modifier)
                .then(if (focused && focusVisual == PosterFocusVisual.Legacy) Modifier.topLightBorder(focusBorderBrush, cardCorner) else Modifier)
                .then(
                    if (focusVisual == PosterFocusVisual.Halo) {
                        Modifier.posterFocusHalo({ focusProgress() }, cardCorner, Accent).clip(cardShape)
                    } else {
                        Modifier.posterFocusGlow({ 0.55f * focusProgress() }, cardCorner, Accent, glowRingBrush)
                    },
                )
                .background(Color(0xFF141B2B))
        ) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                AsyncImage(
                    model = rememberSizedMediaImage(imageUrl, maxWidth, maxHeight,
                        requestHeight = if (aspectRatio < 1f) ImageSizes.THUMB_HEIGHT else ImageSizes.POSTER_HEIGHT),
                    placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                    contentDescription = cardTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().graphicsLayer {
                        val imageScale = 1f + 0.04f * focusProgress()
                        scaleX = imageScale
                        scaleY = imageScale
                    },
                )
            }
            if (displayPreferences.watchState) {
                if (item.played) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(6.dp)
                            .size(20.dp)
                            .background(Color(0xCC000000), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("✓", color = Accent, fontSize = TvTypeFloor.Secondary, fontWeight = FontWeight.Bold)
                    }
                } else if (item.playedPercentage >= 90.0) {
                    Box(
                        Modifier.align(Alignment.TopStart).padding(6.dp)
                            .size(20.dp)
                            .background(Color(0xCC000000), CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("✓", color = Color(0x99FFFFFF), fontSize = TvTypeFloor.Secondary)
                    }
                }
            }
            if (displayPreferences.rating) {
                val rating = item.communityRating ?: item.rating
                if (rating != null && rating > 0) {
                    Text(
                        "%.1f".format(rating),
                        color = Color.White,
                        fontSize = TvTypeFloor.Secondary,
                        fontWeight = FontWeight.SemiBold,
                        style = TextStyle(shadow = Shadow(color = Color.Black, offset = Offset(0f, 1f), blurRadius = 3f)),
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    )
                }
            }
            if (titleOverlay) {
                Box(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth().height(40.dp)
                        .background(Color.Black.copy(alpha = 0.55f))
                )
                Text(
                    cardTitle,
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 8.dp, bottom = 9.dp),
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(shadow = Shadow(color = Color.Black, offset = Offset(0f, 1f), blurRadius = 3f)),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (item.positionTicks > 0 && !item.played) {
                val total = item.runtimeTicks ?: 0L
                val ratio = if (total > 0) (item.positionTicks.toFloat() / total).coerceIn(0f, 1f) else 0f
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Color(0x66000000))
                ) {
                    Box(
                        Modifier
                            .fillMaxWidth(ratio)
                            .height(4.dp)
                            .background(Accent)
                    )
                }
            }
            Box(
                Modifier.matchParentSize().drawBehind {
                    // Focused border is painted outside posterFocusGlow, above its clipped strokes.
                    if (focused) return@drawBehind
                    val edgeWidth = 1.dp.toPx()
                    inset(edgeWidth / 2f) {
                        drawOutline(
                            cardShape.createOutline(size, layoutDirection, this),
                            color = GlassLine,
                            style = Stroke(width = edgeWidth),
                        )
                    }
                }
            )
        }
        if (!titleOverlay) {
            val titleAlpha by animateFloatAsState(
                targetValue = when {
                    focused -> 1f
                    titleAlwaysVisible -> 0.72f
                    else -> 0f
                },
                animationSpec = if (titleAlwaysVisible) {
                    tween(durationMillis = 120)
                } else {
                    tween(durationMillis = 160, delayMillis = 40)
                },
                label = "posterTitleAlpha",
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(36.dp)
                    .graphicsLayer { this.alpha = titleAlpha }
                    .padding(top = 10.dp)
            ) {
                Text(
                    cardTitle,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.2.sp,
                    lineHeight = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
        }
    }
}

@Composable
fun TvHintBar(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxWidth().height(24.dp).padding(start = 34.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(text, color = Color.White.copy(alpha = 0.45f), fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: String? = null) {
    Column(modifier) {
        Text(
            text = text,
            color = TextMain,
            style = TypeScale.section,
        )
        if (trailing != null) {
            Text(text = trailing, color = TextSub, fontSize = TvTypeFloor.Secondary)
        }
    }
}

@Composable
fun LoadingView(modifier: Modifier = Modifier, text: String = "正在加载…") {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = Accent, strokeWidth = 2.5.dp, modifier = Modifier.size(34.dp))
            Spacer(Modifier.height(12.dp))
            Text(text, color = TextSub, fontSize = 13.sp)
        }
    }
}

@Composable
fun EmptyView(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, color = TextSub, fontSize = 14.sp)
    }
}

@Composable
fun QrCode(content: String, size: Dp = 200.dp) {
    val pixels = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }
    val bitmap: ImageBitmap? = remember(content, pixels) {
        runCatching { generateQr(content, pixels).asImageBitmap() }.getOrNull()
    }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(Radius.m))
            .background(Color.White),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "扫码配对",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun generateQr(text: String, px: Int): Bitmap {
    val hints = mapOf(
        EncodeHintType.MARGIN to 4,
        EncodeHintType.ERROR_CORRECTION to com.google.zxing.qrcode.decoder.ErrorCorrectionLevel.M,
        EncodeHintType.CHARACTER_SET to "UTF-8",
    )
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, px, px, hints)
    val pixels = IntArray(px * px)
    for (y in 0 until px) {
        val off = y * px
        for (x in 0 until px) {
            pixels[off + x] = if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
        }
    }
    val bmp = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    bmp.setPixels(pixels, 0, px, 0, 0, px, px)
    return bmp
}

@Suppress("unused")
private val unusedArrangement = Arrangement.Start
