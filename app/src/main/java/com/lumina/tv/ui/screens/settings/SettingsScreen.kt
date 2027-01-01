package com.lumina.tv.ui.screens.settings

import com.lumina.tv.ui.components.tvFocusTarget
import com.lumina.tv.ui.components.TvFocusBoundary

import com.lumina.tv.ui.components.requestTvFocus

import com.lumina.tv.ui.theme.TvSafeArea

import com.lumina.tv.ui.theme.TypeScale

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.ThemeRuntime
import com.lumina.tv.ui.components.FrostPanel
import com.lumina.tv.ui.motion.Motion
import com.lumina.tv.AppRuntime
import androidx.compose.foundation.shape.RoundedCornerShape
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.lumina.tv.ui.theme.glass.LocalGlassBackdrop
import com.lumina.tv.ui.theme.glass.liquidGlass
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private object SettingsFocusMemory {
    var category: SettingsCategory = SettingsCategory.Appearance
    val rowKeys = mutableMapOf<SettingsCategory, String>()

}

@Suppress("UNUSED_PARAMETER")
@Composable
fun SettingsScreen(onBack: () -> Unit, onLogout: () -> Unit) {
    val hazeState = LocalGlassBackdrop.current
    val railRequester = remember { FocusRequester() }
    val contentFirstRequester = remember { FocusRequester() }
    var selectedCategory by remember { mutableStateOf(SettingsFocusMemory.category) }
    val focusedRowKeys = remember { mutableStateMapOf<SettingsCategory, String>().apply { putAll(SettingsFocusMemory.rowKeys) } }
    val focusRequesters = remember { mutableMapOf<String, FocusRequester>() }
    val listStates = remember { SettingsCategory.entries.associateWith { LazyListState() } }
    var focusEpoch by remember { mutableStateOf(0) }
    var previousCategory by remember { mutableStateOf(selectedCategory) }

    fun rememberRowFocus(category: SettingsCategory, key: String) {
        focusedRowKeys[category] = key
        SettingsFocusMemory.rowKeys[category] = key
        focusEpoch++
    }

    val restore = remember { SettingsRestore() }
    val input = Modifier.onPreviewKeyEvent {
        if (it.type == KeyEventType.KeyDown) restore.input++
        false
    }.pointerInput(restore) {
        awaitPointerEventScope {
            while (true) if (awaitPointerEvent().changes.any { it.pressed }) restore.input++
        }
    }
    TvFocusBoundary(entry = contentFirstRequester, navigation = railRequester, modifier = input.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .hazeSource(hazeState)
                .background(Color.Black),
        )
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val railWidth = if (maxWidth < 1100.dp) 192.dp else SettingsTokens.RailWidth
            Box(
                Modifier
                    .fillMaxSize()
                    .padding(
                        horizontal = TvSafeArea.horizontal(SettingsTokens.PagePaddingH),
                        vertical = TvSafeArea.vertical(SettingsTokens.PagePaddingV),
                    ),
                contentAlignment = Alignment.TopCenter,
            ) {
                Row(
                    Modifier
                        .widthIn(max = railWidth + SettingsTokens.RailContentGap + SettingsTokens.ContentMaxWidth)
                        .fillMaxSize(),
                ) {
                    SettingsCategoryRail(
                        selectedCategory = selectedCategory,
                        railWidth = railWidth,
                        hazeState = hazeState,
                        selectedRequester = railRequester,
                        contentRequester = contentFirstRequester,
                        onCategorySelected = {
                            if (selectedCategory != it) {
                                previousCategory = selectedCategory
                                selectedCategory = it
                                SettingsFocusMemory.category = it
                            }
                        },
                        onRailFocusChanged = { if (it) focusEpoch++ },
                    )
                    Spacer(Modifier.width(SettingsTokens.RailContentGap))
                    Column(
                        Modifier
                            .fillMaxHeight()
                            .weight(1f)
                            .focusGroup()
                            .padding(top = 12.dp),
                    ) {
                        val direction = if (selectedCategory.ordinal >= previousCategory.ordinal) 1f else -1f
                        CompositionLocalProvider(
                            LocalSettingsFocusKeys provides focusRequesters,
                            LocalSettingsRestore provides restore,
                            LocalSettingsListStates provides listStates,
                        ) {
                        AnimatedContent(
                            targetState = selectedCategory,
                            transitionSpec = {
                                (slideInHorizontally(
                                    animationSpec = tween(Motion.CATEGORY, easing = Motion.enterEasing),
                                    initialOffsetX = { (it * Motion.SHIFT_CATEGORY * direction).toInt() },
                                ) + fadeIn(tween(Motion.CATEGORY, easing = Motion.enterEasing))) togetherWith
                                    (slideOutHorizontally(
                                        animationSpec = tween(Motion.CATEGORY, easing = Motion.exitEasing),
                                        targetOffsetX = { (-it * Motion.SHIFT_CATEGORY * direction).toInt() },
                                    ) + fadeOut(tween(Motion.CATEGORY, easing = Motion.exitEasing))) using
                                    SizeTransform(clip = false)
                            },
                            contentKey = { it.key },
                            label = "settingsCategory",
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                        ) { category ->
                            when (category) {
                                SettingsCategory.Account -> SettingsAccount(
                                    firstFocusRequester = contentFirstRequester,
                                    railRequester = railRequester,
                                    onFocused = { key -> rememberRowFocus(category, key) },
                                    onLogout = onLogout,
                                    onServerSwitched = onBack,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                SettingsCategory.Appearance -> SettingsAppearance(
                                    firstFocusRequester = contentFirstRequester,
                                    railRequester = railRequester,
                                    onFocused = { key -> rememberRowFocus(category, key) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                SettingsCategory.Playback -> SettingsPlayback(
                                    firstFocusRequester = contentFirstRequester,
                                    railRequester = railRequester,
                                    onFocused = { key -> rememberRowFocus(category, key) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                SettingsCategory.Subtitles -> SettingsSubtitles(
                                    firstFocusRequester = contentFirstRequester,
                                    railRequester = railRequester,
                                    onFocused = { key -> rememberRowFocus(category, key) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                SettingsCategory.Compatibility -> SettingsBackend(
                                    firstFocusRequester = contentFirstRequester,
                                    railRequester = railRequester,
                                    onFocused = { key -> rememberRowFocus(category, key) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                SettingsCategory.About -> SettingsAbout(
                                    firstFocusRequester = contentFirstRequester,
                                    railRequester = railRequester,
                                    onFocused = { key -> rememberRowFocus(category, key) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                                SettingsCategory.Home -> SettingsHome(
                                    firstFocusRequester = contentFirstRequester,
                                    railRequester = railRequester,
                                    onFocused = { key -> rememberRowFocus(category, key) },
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                        }
                    }
                }
            }
        }
    }

    LaunchedEffect(selectedCategory) {
        val epochAtSwitch = focusEpoch
        val inputAtSwitch = restore.input
        fun current() = focusEpoch == epochAtSwitch && inputAtSwitch == restore.input
        delay(Motion.CATEGORY.toLong())
        if (!current()) return@LaunchedEffect
        val key = focusedRowKeys[selectedCategory]
        if (key == null) {
            railRequester.requestTvFocus()
            return@LaunchedEffect
        }
        val state = listStates.getValue(selectedCategory)
        val restored = withTimeoutOrNull(500L) {
            repeat(12) {
                withFrameNanos { }
                if (!current()) return@withTimeoutOrNull false
                val index = restore.index(selectedCategory, key, state.layoutInfo.totalItemsCount)
                    ?: return@repeat
                if (state.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                    state.scrollToItem(index)
                } else if (focusRequesters[key]?.requestTvFocus() == true) {
                    return@withTimeoutOrNull true
                }
            }
            false
        }
        if (restored != true && current()) {
            withTimeoutOrNull(250L) {
                if (state.layoutInfo.totalItemsCount > 0) state.scrollToItem(0)
                withFrameNanos { }
            }
            if (current()) contentFirstRequester.requestTvFocus(railRequester)
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun SettingsCategoryRail(
    selectedCategory: SettingsCategory,
    railWidth: androidx.compose.ui.unit.Dp,
    hazeState: HazeState,
    selectedRequester: FocusRequester,
    contentRequester: FocusRequester,
    onCategorySelected: (SettingsCategory) -> Unit,
    onRailFocusChanged: (Boolean) -> Unit,
) {
    val shape = RoundedCornerShape(SettingsTokens.GroupCorner)
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    Box(Modifier.width(railWidth).fillMaxHeight().liquidGlass(shape = shape, hazeState = hazeState)) {
        Column(Modifier.fillMaxSize().glassBorder(shape).focusGroup().verticalScroll(scrollState).padding(horizontal = 10.dp, vertical = 16.dp)) {
            Text("设置", color = TextMain, fontSize = TypeScale.sp18, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
            Spacer(Modifier.height(10.dp))
            SettingsCategory.entries.forEach { category ->
                val enabled = category in setOf(SettingsCategory.Account, SettingsCategory.Appearance, SettingsCategory.Home, SettingsCategory.Playback, SettingsCategory.Subtitles, SettingsCategory.Compatibility, SettingsCategory.About)
                val selected = category == selectedCategory
                var focused by remember(category.key) { mutableStateOf(false) }
                val bringIntoView = remember(category.key) { BringIntoViewRequester() }
                LaunchedEffect(selected) {
                    if (selected) bringIntoView.bringIntoView()
                }
                Row(
                    Modifier.fillMaxWidth().height(44.dp).bringIntoViewRequester(bringIntoView).tvFocusTarget()
                        .then(if (category == selectedCategory) Modifier.focusRequester(selectedRequester) else Modifier)
                        .focusProperties { if (category == selectedCategory) right = contentRequester }
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) scope.launch { bringIntoView.bringIntoView() }
                            onRailFocusChanged(it.isFocused)
                        }
                        .background(if (selected || focused) ThemeRuntime.frostStrongTint else Color.Transparent, RoundedCornerShape(12.dp))
                        .then(if (enabled) Modifier.clickable {
                            onCategorySelected(category)
                        } else Modifier),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selected || focused) Box(Modifier.width(SettingsTokens.FocusBarW).height(SettingsTokens.FocusBarH).background(Accent, RoundedCornerShape(2.dp)))
                    Box(Modifier.padding(start = 14.dp).size(14.dp).background(if (selected) Accent else TextSub.copy(alpha = .75f), RoundedCornerShape(4.dp)))
                    Text(category.label, Modifier.padding(start = 10.dp), color = if (selected || focused) TextMain else TextSub, fontSize = TypeScale.sp15, maxLines = 1)
                }
            }
        }
    }
}

internal val LocalSettingsRestore = staticCompositionLocalOf { SettingsRestore() }

internal class SettingsRestore {
    var input = 0L
    var homeViews = emptyList<String>()
    var servers = emptyList<String>()

    fun index(category: SettingsCategory, key: String, total: Int): Int? {
        val target = when (category) {
            SettingsCategory.Home -> when (key) {
                "home:hero" -> 1
                "home:show-all", "home:hide-all" -> 2 + homeViews.size.coerceAtLeast(1)
                else -> 2 + (homeViews.indexOf(key).takeIf { it >= 0 } ?: return null)
            }
            SettingsCategory.Account -> when {
                key == "account:current-edit" -> 1
                key.startsWith("account:switch:") || key.startsWith("account:edit:") || key.startsWith("account:delete:") -> {
                    val server = servers.indexOf(key.substringAfter(':').substringAfter(':'))
                    if (server < 0) return null
                    3 + server
                }
                else -> 3 + servers.size.coerceAtLeast(1)
            }
            SettingsCategory.Subtitles -> 2
            else -> 1
        }
        return target.takeIf { it in 0 until total }
    }
}
