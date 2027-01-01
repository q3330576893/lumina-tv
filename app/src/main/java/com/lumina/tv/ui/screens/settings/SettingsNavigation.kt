package com.lumina.tv.ui.screens.settings

import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeState

enum class SettingsCategory(val key: String, val label: String) {
    Account("account", "账号与服务器"),
    Appearance("appearance", "外观"),
    Home("home", "首页"),
    Playback("playback", "播放"),
    Subtitles("subtitles", "字幕"),
    Compatibility("compat", "播放器与兼容性"),
    About("about", "关于与诊断"),
}

/** Compatibility entry point delegates to the active seven-category rail. */
@Composable
fun SideRail(
    selectedCategory: SettingsCategory,
    railWidth: Dp,
    hazeState: HazeState,
    selectedRequester: FocusRequester,
    contentRequester: FocusRequester,
    onCategorySelected: (SettingsCategory) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier) {
        SettingsCategoryRail(selectedCategory, railWidth, hazeState, selectedRequester,
            contentRequester, onCategorySelected, onRailFocusChanged = {})
    }
}
