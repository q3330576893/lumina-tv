package com.lumina.tv.ui.screens.settings

import com.lumina.tv.ui.components.requestTvFocus

import com.lumina.tv.ui.theme.TypeScale

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import com.lumina.tv.ui.components.TvFocusAlertDialog as AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.tv.AppRuntime
import com.lumina.tv.BootReceiver
import com.lumina.tv.data.DynamicRangePref
import com.lumina.tv.data.NumericPref
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.theme.Accent
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.ThemeRuntime

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsBackend(
    firstFocusRequester: FocusRequester,
    railRequester: FocusRequester,
    onFocused: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = AppRuntime.prefs
    val context = LocalContext.current
    val bootCapability = remember(context) { BootReceiver.capability(context) }
    var playerEngine by remember { mutableStateOf(prefs?.playerEngine ?: "auto") }
    var erikaLowReadAhead by remember { mutableStateOf(prefs?.erikaLowReadAhead ?: false) }
    var decoderPreference by remember { mutableStateOf(prefs?.decoderPreference ?: "auto") }
    var matchDisplayFrameRate by remember { mutableStateOf(prefs?.matchDisplayFrameRate ?: false) }
    var declareDtsDirectPlay by remember { mutableStateOf(prefs?.declareDtsDirectPlay ?: false) }
    var bootLaunch by remember { mutableStateOf(prefs?.bootLaunch ?: false) }
    var sourceDynamicRange by remember { mutableStateOf(prefs?.sourceDynamicRange ?: DynamicRangePref.UNSET) }
    var sourceBitrate by remember { mutableStateOf(prefs?.sourceBitratePreference ?: NumericPref.UNSET) }
    var sourceReleaseGroups by remember { mutableStateOf(prefs?.sourceReleaseGroups.orEmpty()) }
    var sourcePreferencesExpanded by rememberSaveable { mutableStateOf(false) }
    var releaseGroupsDialog by remember { mutableStateOf(false) }

    val rowKeys = buildList {
        add("compat:playerEngine")
        add("compat:erikaLowReadAhead")
        add("compat:decoderPreference")
        add("compat:matchDisplayFrameRate")
        add("compat:declareDtsDirectPlay")
        add("compat:bootLaunch")
        add("compat:sourcePreferences")
    }
    val requesters = remember(firstFocusRequester) {
        rowKeys.mapIndexed { index, key -> key to if (index == 0) firstFocusRequester else FocusRequester() }.toMap()
    }
    val groupShape = RoundedCornerShape(SettingsTokens.GroupCorner)

    LazyColumn(state = settingsListState(SettingsCategory.Compatibility), modifier = modifier, verticalArrangement = Arrangement.spacedBy(SettingsTokens.GroupGap)) {
        item(key = "compat:group-label") {
            Text("播放器与兼容性", color = TextSub, fontSize = SettingsTokens.GroupLabelSize, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        }
        item(key = "compat:group") {
            Column(Modifier.fillMaxWidth().background(ThemeRuntime.frostTint, groupShape).glassBorder(groupShape)) {
                val engineOptions = listOf(
                    SettingChoiceOption("auto", "自动（优先 Media3）"),
                    SettingChoiceOption("media3", "Media3"),
                    SettingChoiceOption("erika", "Erika（备用）"),
                )
                ChoiceRow("compat:playerEngine", "播放内核", "自动模式下，Media3 播放失败或不支持时尝试 Erika", engineOptions, playerEngine, { key ->
                    playerEngine = key
                    prefs?.playerEngine = key
                }, requesters.getValue("compat:playerEngine"), railRequester, onFocused,
                    downRequester = requesters.getValue("compat:erikaLowReadAhead"))
                ToggleRow("compat:erikaLowReadAhead", "Erika 低预读（实验）", "下次用 Erika 播放时将预读量从 2 MiB 降至 512 KiB", erikaLowReadAhead, {
                    erikaLowReadAhead = it
                    prefs?.erikaLowReadAhead = it
                }, requesters.getValue("compat:erikaLowReadAhead"), railRequester, onFocused,
                    upRequester = requesters.getValue("compat:playerEngine"), downRequester = requesters.getValue("compat:decoderPreference"))
                ChoiceRow("compat:decoderPreference", "解码器优先级", "选择硬件或软件解码优先级", listOf(
                    SettingChoiceOption("auto", "自动"), SettingChoiceOption("hardware", "硬解优先"), SettingChoiceOption("software", "软解优先"),
                ), decoderPreference, { key -> decoderPreference = key; prefs?.decoderPreference = key }, requesters.getValue("compat:decoderPreference"), railRequester, onFocused,
                    upRequester = requesters.getValue("compat:erikaLowReadAhead"), downRequester = requesters.getValue("compat:matchDisplayFrameRate"))
                ToggleRow("compat:matchDisplayFrameRate", "匹配显示帧率", "默认关闭；仅在 API 30 及以上尝试无缝切换", matchDisplayFrameRate, {
                    matchDisplayFrameRate = it; prefs?.matchDisplayFrameRate = it
                }, requesters.getValue("compat:matchDisplayFrameRate"), railRequester, onFocused,
                    upRequester = requesters.getValue("compat:decoderPreference"), downRequester = requesters.getValue("compat:declareDtsDirectPlay"))
                ToggleRow("compat:declareDtsDirectPlay", "声明 DTS/TrueHD 直放", "开启后服务器可能直接提供原音轨，设备不支持时可能无声", declareDtsDirectPlay, {
                    declareDtsDirectPlay = it; prefs?.declareDtsDirectPlay = it
                }, requesters.getValue("compat:declareDtsDirectPlay"), railRequester, onFocused,
                    upRequester = requesters.getValue("compat:matchDisplayFrameRate"), downRequester = requesters.getValue("compat:bootLaunch"))
                ToggleRow("compat:bootLaunch", "开机自启", bootCapability.description, bootLaunch, {
                    bootLaunch = it; prefs?.bootLaunch = it
                }, requesters.getValue("compat:bootLaunch"), railRequester, onFocused,
                    upRequester = requesters.getValue("compat:declareDtsDirectPlay"), downRequester = requesters.getValue("compat:sourcePreferences"))

                var disclosureFocused by remember { mutableStateOf(false) }
                val disclosureRequester = requesters.getValue("compat:sourcePreferences")
                val disclosureShape = RoundedCornerShape(12.dp)
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp)
                        .focusRequester(disclosureRequester)
                        .focusProperties {
                            left = railRequester
                            up = requesters.getValue("compat:bootLaunch")
                        }
                        .onFocusChanged { disclosureFocused = it.isFocused; if (it.isFocused) onFocused("compat:sourcePreferences") }
                        .background(if (disclosureFocused) ThemeRuntime.frostStrongTint else Color.Transparent, disclosureShape)
                        .clickable {
                            if (sourcePreferencesExpanded) disclosureRequester.requestTvFocus()
                            sourcePreferencesExpanded = !sourcePreferencesExpanded
                        },
                ) {
                    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("高级选项", color = TextMain, fontSize = TypeScale.sp14, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.width(12.dp))
                        val summary = buildList {
                            if (sourceReleaseGroups.isBlank()) add("未设置（不按发布组排序）")
                            if (sourceDynamicRange != DynamicRangePref.UNSET) add(when (sourceDynamicRange) {
                                DynamicRangePref.DOLBY_VISION -> "DV优先"
                                DynamicRangePref.HDR -> "HDR优先"
                                DynamicRangePref.SDR -> "SDR优先"
                                else -> ""
                            })
                            if (sourceBitrate != NumericPref.UNSET) add(if (sourceBitrate == NumericPref.HIGH) "码率高优先" else "码率低优先")
                        }.joinToString(" · ").ifBlank { "片源偏好：默认（取第一个源）" }
                        Text(summary, Modifier.weight(1f), color = TextSub, fontSize = TypeScale.sp10, maxLines = 1)
                        androidx.compose.material3.Icon(if (sourcePreferencesExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null, tint = if (disclosureFocused) Accent else TextSub)
                    }
                }
                AnimatedVisibility(
                    visible = sourcePreferencesExpanded,
                    modifier = Modifier.focusProperties { canFocus = sourcePreferencesExpanded },
                    enter = expandVertically(),
                    exit = shrinkVertically(),
                ) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp)) {
                        Text("动态范围", color = TextSub, fontSize = TypeScale.sp10)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(
                                DynamicRangePref.UNSET to "不设置", DynamicRangePref.DOLBY_VISION to "DV优先",
                                DynamicRangePref.HDR to "HDR优先", DynamicRangePref.SDR to "SDR优先",
                            ).forEach { (value, label) ->
                                val active = sourceDynamicRange == value
                                FocusSurface(Modifier.height(32.dp).widthIn(min = 72.dp), corner = 16.dp, onClick = {
                                    sourceDynamicRange = value; prefs?.sourceDynamicRange = value
                                }) { focused ->
                                    Box(Modifier.fillMaxWidth().height(32.dp).background(if (active) Accent.copy(alpha = .9f) else if (focused) Color(0x2EFFFFFF) else Color(0x14FFFFFF), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                                        Text(label, color = if (active) Color(0xFF06101F) else TextMain, fontSize = TypeScale.sp10, modifier = Modifier.padding(horizontal = 10.dp))
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("码率", color = TextSub, fontSize = TypeScale.sp10)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(NumericPref.UNSET to "不设置", NumericPref.HIGH to "高优先", NumericPref.LOW to "低优先").forEach { (value, label) ->
                                val active = sourceBitrate == value
                                FocusSurface(Modifier.height(32.dp).widthIn(min = 72.dp), corner = 16.dp, onClick = {
                                    sourceBitrate = value; prefs?.sourceBitratePreference = value
                                }) { focused ->
                                    Box(Modifier.fillMaxWidth().height(32.dp).background(if (active) Accent.copy(alpha = .9f) else if (focused) Color(0x2EFFFFFF) else Color(0x14FFFFFF), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                                        Text(label, color = if (active) Color(0xFF06101F) else TextMain, fontSize = TypeScale.sp10, modifier = Modifier.padding(horizontal = 10.dp))
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        FocusSurface(Modifier.fillMaxWidth().height(40.dp), corner = 10.dp, onClick = { releaseGroupsDialog = true }) { focused ->
                            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("发布组关键词", color = TextMain, modifier = Modifier.weight(1f), fontSize = TypeScale.sp12)
                                Text(sourceReleaseGroups.ifBlank { "SPARKS,FGT" }, color = if (focused) TextMain else TextSub, fontSize = TypeScale.sp11, maxLines = 1)
                            }
                        }
                    }
                }
            }
        }
    }

    if (releaseGroupsDialog) {
        AlertDialog(
            onDismissRequest = { releaseGroupsDialog = false },
            title = { Text("发布组关键词") },
            text = {
                OutlinedTextField(
                    value = sourceReleaseGroups,
                    onValueChange = { sourceReleaseGroups = it; prefs?.sourceReleaseGroups = it },
                    label = { Text("发布组关键词") },
                    placeholder = { Text("示例：SPARKS,FGT（留空则不按发布组排序）") },
                    singleLine = true,
                )
            },
            confirmButton = { TextButton(onClick = { releaseGroupsDialog = false }) { Text("完成") } },
            dismissButton = { TextButton(onClick = { releaseGroupsDialog = false }) { Text("关闭") } },
        )
    }
}
