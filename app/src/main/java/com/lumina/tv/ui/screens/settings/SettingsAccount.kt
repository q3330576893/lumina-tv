package com.lumina.tv.ui.screens.settings

import com.lumina.tv.ui.components.tvFocusTarget
import com.lumina.tv.R
import androidx.compose.ui.res.stringResource
import com.lumina.tv.ui.components.requestTvFocus

import com.lumina.tv.ui.theme.TypeScale

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import com.lumina.tv.ui.components.TvFocusAlertDialog as AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.lumina.tv.data.WatchHistoryClearResult
import com.lumina.tv.data.WatchHistoryClearStop
import kotlinx.coroutines.Job
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.Session
import com.lumina.tv.ui.screens.accountFocusAfterRemoval
import com.lumina.tv.ui.screens.accountFocusTargets
import com.lumina.tv.ui.screens.accountRequesterKeys
import com.lumina.tv.ui.theme.TextMain
import com.lumina.tv.ui.theme.TextSub
import com.lumina.tv.ui.theme.ThemeRuntime
import kotlinx.coroutines.launch

@Composable
fun SettingsAccount(
    firstFocusRequester: FocusRequester,
    railRequester: FocusRequester,
    onFocused: (String) -> Unit,
    onLogout: () -> Unit,
    onServerSwitched: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs = AppRuntime.prefs
    val sessionOnlySaveHint = stringResource(R.string.account_session_only_save)
    var savedServers by remember { mutableStateOf(prefs?.savedServers().orEmpty()) }
    var renameServerUrl by remember { mutableStateOf<String?>(null) }
    var renameSession by remember { mutableStateOf<Session?>(null, referentialEqualityPolicy()) }
    var renameServerText by remember { mutableStateOf("") }
    var showLogoutConfirmation by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf(prefs?.credentialStorageError) }
    var credentialStorage by remember(prefs) { mutableStateOf(prefs?.credentialStorage ?: "failed") }
    var editingAccount by remember { mutableStateOf(false) }
    var switchingServer by remember { mutableStateOf(false) }
    var retryingEncryption by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    DisposableEffect(prefs) {
        val unsubscribe = listOf("credential_fallback_v1", "keystore_unreliable_v1", "enc_saved_servers", "session_v2").mapNotNull { key ->
            prefs?.observePreference(key) { credentialStorage = prefs.credentialStorage }
        }
        onDispose { unsubscribe.forEach { it() } }
    }
    val client = AppRuntime.client
    var showHistory by remember(client) { mutableStateOf(false) }
    var historyJob by remember(client) { mutableStateOf<Job?>(null) }
    var historyResult by remember(client) { mutableStateOf<WatchHistoryClearResult?>(null) }
    var confirmed by remember(client) { mutableStateOf(0) }
    DisposableEffect(client) { onDispose { historyJob?.cancel() } }
    var canRecoverProgress by remember(client) { mutableStateOf(false) }
    var showProgressRecovery by remember(client) { mutableStateOf(false) }
    var recoveringProgress by remember(client) { mutableStateOf(false) }
    var progressRecovered by remember(client) { mutableStateOf(false) }
    LaunchedEffect(client) { canRecoverProgress = client?.canRecoverProgressQueue() == true }
    val session = AppRuntime.session
    val displayServerName = AppRuntime.serverDisplayName ?: prefs?.serverName
    val savedServerUrls = savedServers.map { it.second }
    val restore = LocalSettingsRestore.current
    androidx.compose.runtime.SideEffect { restore.servers = savedServerUrls }
    val focusTargets = accountFocusTargets(savedServerUrls, canRecoverProgress)
    val rowKeys = accountRequesterKeys(savedServerUrls, canRecoverProgress)
    val requesterCache = remember(firstFocusRequester) {
        mutableMapOf("account:current-edit" to firstFocusRequester)
    }
    val requesters = rowKeys.associateWith { key -> requesterCache.getOrPut(key) { FocusRequester() } }
    val listState = settingsListState(SettingsCategory.Account)
    var pendingFocusKey by remember { mutableStateOf<String?>(null) }
    val accountOnFocused = onFocused
    val groupShape = RoundedCornerShape(SettingsTokens.GroupCorner)

    fun editAccount(owner: Session?, persist: () -> Boolean, finished: (Boolean, List<Pair<String, String>>) -> Unit) {
        if (editingAccount || switchingServer) return
        editingAccount = true
        scope.launch {
            try {
                val result = AppRuntime.writeAccount(
                    accept = { AppRuntime.session === owner },
                    persist = { persist() to prefs?.savedServers().orEmpty() },
                )
                if (result != null) {
                    credentialStorage = prefs?.credentialStorage ?: "failed"
                    finished(result.first, result.second)
                }
            } finally {
                editingAccount = false
            }
        }
    }

    LaunchedEffect(pendingFocusKey, savedServerUrls) {
        val target = pendingFocusKey ?: return@LaunchedEffect
        val input = restore.input
        val restored = kotlinx.coroutines.withTimeoutOrNull(500L) {
            repeat(12) {
                withFrameNanos { }
                if (input != restore.input) return@withTimeoutOrNull false
                val itemIndex = restore.index(SettingsCategory.Account, target, listState.layoutInfo.totalItemsCount)
                    ?: return@repeat
                if (listState.layoutInfo.visibleItemsInfo.none { it.index == itemIndex }) {
                    listState.scrollToItem(itemIndex)
                } else if (requesters[target]?.requestTvFocus() == true) {
                    return@withTimeoutOrNull true
                }
            }
            false
        }
        if (restored != true && input == restore.input) firstFocusRequester.requestTvFocus(railRequester)
        pendingFocusKey = null
    }

    renameServerUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { renameServerUrl = null },
            title = { Text("编辑服务器名称") },
            text = {
                OutlinedTextField(
                    value = renameServerText,
                    onValueChange = { renameServerText = it.take(32) },
                    singleLine = true,
                    placeholder = { Text("例如：客厅 NAS") },
                )
            },
            confirmButton = {
                TextButton(modifier = Modifier.tvFocusTarget(), onClick = {
                    val owner = renameSession
                    val name = renameServerText
                    editAccount(owner, { AppRuntime.renameSavedServer(url, name, owner) }) { saved, updated ->
                        savedServers = updated
                        if (saved) renameServerUrl = null
                        else accountError = prefs?.credentialStorageError ?: "保存服务器名称失败，请重试。"
                    }
                }) { Text("保存") }
            },
            dismissButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { renameServerUrl = null }) { Text("取消") } },
        )
    }
    if (showHistory && client != null) {
        fun dismissHistory() {
            historyJob?.cancel()
            showHistory = false
        }
        val previous = historyResult
        val complete = previous?.stop == WatchHistoryClearStop.COMPLETE
        AlertDialog(
            onDismissRequest = ::dismissHistory,
            title = { Text("清除服务器观看历史") },
            text = {
                Text(when {
                    historyJob != null -> "正在清除，已确认 $confirmed 项。取消将停止后续请求。"
                    previous == null -> "将分批清除当前账号的已播放标记，影响所有设备，无法撤销。"
                    else -> "已确认 $confirmed 项，待确认 ${previous.unconfirmedIds.size} 项。" + when (previous.stop) {
                        WatchHistoryClearStop.COMPLETE -> "已结束"
                        WatchHistoryClearStop.BUDGET_EXHAUSTED -> "继续将先复核待确认项。"
                        else -> "部分操作未成功，可继续复核或重试。"
                    }
                })
            },
            confirmButton = {
                if (!complete && historyJob == null) TextButton(modifier = Modifier.tvFocusTarget(), onClick = {
                    if (historyJob == null && AppRuntime.client === client) historyJob = scope.launch {
                        try {
                            val result = client.clearWatchHistoryResult(unconfirmed = previous?.unconfirmedIds.orEmpty())
                            confirmed += result.cleared
                            historyResult = result
                        } finally {
                            historyJob = null
                        }
                    }
                }) { Text(if (previous == null) "确认清除" else "继续") }
            },
            dismissButton = {
                TextButton(modifier = Modifier.tvFocusTarget(), onClick = ::dismissHistory) {
                    Text(if (complete) "关闭" else "取消")
                }
            },
        )
    }
    if (showLogoutConfirmation) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirmation = false },
            title = { Text("退出 / 更换账号") },
            text = { Text("确定退出当前账号并返回登录页面吗？") },
            confirmButton = {
                TextButton(modifier = Modifier.tvFocusTarget(), onClick = {
                    showLogoutConfirmation = false
                    onLogout()
                }) { Text("退出") }
            },
            dismissButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { showLogoutConfirmation = false }) { Text("取消") } },
        )
    }

    if (showProgressRecovery) AlertDialog(
        onDismissRequest = { showProgressRecovery = false },
        title = { Text("恢复观看进度同步") },
        text = { Text("损坏的文件会保留备份。恢复后将继续同步本次仍在队列里的进度。") },
        confirmButton = {
            TextButton(modifier = Modifier.tvFocusTarget(), onClick = {
                showProgressRecovery = false
                recoveringProgress = true
                scope.launch {
                    try {
                        progressRecovered = AppRuntime.client === client && client?.recoverProgressQueue() == true
                        if (!progressRecovered && AppRuntime.client === client) {
                            accountError = "无法恢复进度同步，损坏文件仍保留，请检查设备存储后重试。"
                        }
                    } finally { recoveringProgress = false }
                }
            }) { Text("恢复") }
        },
        dismissButton = {
            TextButton(modifier = Modifier.tvFocusTarget(), onClick = { showProgressRecovery = false }) { Text("取消") }
        },
    )

    if (accountError != null) AlertDialog(
        onDismissRequest = { accountError = null },
        title = { Text("操作未完成") },
        text = { Text(accountError.orEmpty()) },
        confirmButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { accountError = null }) { Text("确定") } },
    )

    LazyColumn(state = listState, modifier = modifier) {
        item(key = "account:current-label") {
            Text("当前服务器", color = TextSub, fontSize = SettingsTokens.GroupLabelSize, modifier = Modifier.padding(start = 4.dp, bottom = 10.dp))
        }
        item(key = "account:current") {
            Column(Modifier.fillMaxWidth().background(ThemeRuntime.frostTint, groupShape).glassBorder(groupShape).padding(SettingsTokens.RowPaddingH)) {
                Text(displayServerName ?: "-", color = TextMain, fontSize = TypeScale.sp18)
                Spacer(Modifier.height(4.dp))
                Text(session?.baseUrl ?: prefs?.baseUrl ?: "-", color = TextSub, fontSize = TypeScale.sp12)
                Spacer(Modifier.height(8.dp))
                Text(when (credentialStorage) {
                    "encrypted" -> "凭据已加密保存"
                    "fallback" -> "凭据以兼容模式保存（本机安全存储不可用）"
                    else -> "凭据尚未成功保存，请重试"
                }, color = TextSub, fontSize = TypeScale.sp14,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                Spacer(Modifier.height(10.dp))
                ActionRow(
                    focusKey = "account:current-edit",
                    title = "编辑当前服务器名称",
                    description = "修改当前服务器的显示名称",
                    actionLabel = "编辑",
                    onClick = {
                        renameSession = session
                        renameServerUrl = session?.baseUrl ?: prefs?.baseUrl
                        renameServerText = displayServerName.orEmpty()
                    },
                    focusRequester = requireNotNull(requesters["account:current-edit"]),
                    leftRequester = railRequester,
                    upRequester = focusTargets.getValue("account:current-edit").up?.let(requesters::getValue),
                    onFocused = accountOnFocused,
                    showDivider = false,
                )
            }
        }
        item(key = "account:saved-label") {
            Text("已保存服务器", color = TextSub, fontSize = SettingsTokens.GroupLabelSize, modifier = Modifier.padding(start = 4.dp, top = SettingsTokens.GroupGap, bottom = 10.dp))
        }
        if (savedServers.isEmpty()) {
            item(key = "account:empty") {
                Text("暂无已保存服务器", color = TextSub, fontSize = TypeScale.sp14, modifier = Modifier.fillMaxWidth().background(ThemeRuntime.frostTint, groupShape).padding(SettingsTokens.RowPaddingH))
            }
        } else {
            items(savedServers.size, key = { "account:server:${savedServers[it].second}" }) { index ->
                val (name, url) = savedServers[index]
                Column(Modifier.fillMaxWidth().background(ThemeRuntime.frostTint, groupShape).padding(horizontal = 10.dp, vertical = 4.dp)) {
                    Text(name, color = TextMain, fontSize = TypeScale.sp14, modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp))
                    Text(url, color = TextSub, fontSize = TypeScale.sp11, modifier = Modifier.padding(horizontal = 8.dp))
                    NavigationRow(
                        focusKey = "account:switch:$url",
                        title = "切换服务器",
                        description = "使用此服务器的已保存账号",
                        currentValue = "切换",
                        onClick = {
                            if (!switchingServer && !editingAccount) {
                                switchingServer = true
                                scope.launch {
                                    try {
                                        when (AppRuntime.switchServerOnIo(url, session)) {
                                            AppRuntime.ServerSwitchResult.SWITCHED -> onServerSwitched()
                                            null -> Unit
                                            else -> accountError = prefs?.credentialStorageError ?: "切换服务器失败，请重新登录后重试。"
                                        }
                                    } finally {
                                        switchingServer = false
                                    }
                                }
                            }
                        },
                        focusRequester = requireNotNull(requesters["account:switch:$url"]),
                        leftRequester = railRequester,
                        upRequester = focusTargets.getValue("account:switch:$url").up?.let(requesters::getValue),
                        downRequester = focusTargets.getValue("account:switch:$url").down?.let(requesters::getValue),
                        onFocused = accountOnFocused,
                    )
                    ActionRow(
                        focusKey = "account:edit:$url",
                        title = "编辑服务器名称",
                        description = "$name · $url",
                        actionLabel = "编辑",
                        onClick = { renameSession = session; renameServerUrl = url; renameServerText = name },
                        focusRequester = requireNotNull(requesters["account:edit:$url"]),
                        leftRequester = railRequester,
                        upRequester = focusTargets.getValue("account:edit:$url").up?.let(requesters::getValue),
                        downRequester = focusTargets.getValue("account:edit:$url").down?.let(requesters::getValue),
                        onFocused = accountOnFocused,
                    )
                    ActionRow(
                        focusKey = "account:delete:$url",
                        title = "删除已保存服务器",
                        description = "$name · $url",
                        actionLabel = "删除",
                        onClick = {
                            editAccount(session, { prefs?.removeSavedServer(url) == true }) { saved, updated ->
                                if (!saved) accountError = prefs?.credentialStorageError ?: "删除已保存服务器失败，请重试。"
                                else {
                                    pendingFocusKey = accountFocusAfterRemoval(savedServerUrls, url, updated.map { it.second })
                                    savedServers = updated
                                }
                            }
                        },
                        focusRequester = requireNotNull(requesters["account:delete:$url"]),
                        leftRequester = railRequester,
                        upRequester = focusTargets.getValue("account:delete:$url").up?.let(requesters::getValue),
                        downRequester = focusTargets.getValue("account:delete:$url").down?.let(requesters::getValue),
                        onFocused = accountOnFocused,
                        danger = true,
                        showDivider = false,
                    )
                }
            }
        }
        item(key = "account:save") {
            Column(Modifier.fillMaxWidth().padding(top = SettingsTokens.GroupGap)) {
                ActionRow(
                    focusKey = "account:save-current",
                    title = "保存当前服务器",
                    description = if (prefs?.sessionOnly == true) sessionOnlySaveHint else "将当前服务器和账号加入已保存列表",
                    actionLabel = "保存",
                    onClick = {
                        if (prefs?.sessionOnly == true) {
                            accountError = sessionOnlySaveHint
                            return@ActionRow
                        }
                        editAccount(session, { prefs?.saveCurrentServer() == true }) { saved, updated ->
                            if (!saved) accountError = prefs?.credentialStorageError ?: "保存服务器凭据失败，请重试。"
                            savedServers = updated
                        }
                    },
                    focusRequester = requireNotNull(requesters["account:save-current"]),
                    leftRequester = railRequester,
                    upRequester = focusTargets.getValue("account:save-current").up?.let(requesters::getValue),
                    downRequester = focusTargets.getValue("account:save-current").down?.let(requesters::getValue),
                    onFocused = accountOnFocused,
                )
                ActionRow(
                    focusKey = "account:clear-history", title = "清除观看历史",
                    description = "分批移除当前服务器账号的已播放标记", actionLabel = "清除",
                    onClick = {
                        if (client != null && historyJob == null) {
                            if (historyResult?.stop == WatchHistoryClearStop.COMPLETE) {
                                confirmed = 0
                                historyResult = null
                            }
                            showHistory = true
                        }
                    },
                    focusRequester = requesters.getValue("account:clear-history"),
                    leftRequester = railRequester,
                    upRequester = requesters.getValue("account:save-current"),
                    downRequester = requesters.getValue("account:retry-encryption"),
                    onFocused = accountOnFocused, danger = true,
                )
                ActionRow(
                    focusKey = "account:retry-encryption",
                    title = "重新尝试加密存储",
                    description = "系统更新或安全存储修复后，可重新启用加密保存",
                    actionLabel = if (retryingEncryption) "重试中" else "重试",
                    onClick = {
                        if (!retryingEncryption && !switchingServer && !editingAccount) {
                            retryingEncryption = true
                            scope.launch {
                                try {
                                    val restored = AppRuntime.writeAccount(
                                        accept = { AppRuntime.session === session },
                                        persist = { prefs?.retryEncryptedStorage() == true },
                                    ) ?: return@launch
                                    credentialStorage = prefs?.credentialStorage ?: "failed"
                                    if (!restored) accountError = prefs?.credentialStorageError
                                        ?: "加密存储仍不可用，已保留兼容模式。"
                                } finally { retryingEncryption = false }
                            }
                        }
                    },
                    focusRequester = requesters.getValue("account:retry-encryption"),
                    leftRequester = railRequester,
                    upRequester = focusTargets.getValue("account:retry-encryption").up?.let(requesters::getValue),
                    downRequester = focusTargets.getValue("account:retry-encryption").down?.let(requesters::getValue),
                    onFocused = accountOnFocused,
                    modifier = Modifier.semantics { if (retryingEncryption) disabled() },
                )
                if (canRecoverProgress) ActionRow(
                    focusKey = "account:recover-progress",
                    title = "恢复观看进度同步",
                    description = if (progressRecovered) "已恢复同步，损坏文件已留存" else "进度文件已损坏，可保留副本并恢复同步",
                    actionLabel = if (progressRecovered) "已恢复" else if (recoveringProgress) "恢复中" else "恢复",
                    onClick = { if (!recoveringProgress && !progressRecovered) showProgressRecovery = true },
                    focusRequester = requesters.getValue("account:recover-progress"),
                    leftRequester = railRequester,
                    upRequester = requesters.getValue("account:retry-encryption"),
                    downRequester = requesters.getValue("account:logout"),
                    onFocused = accountOnFocused,
                )
                ActionRow(
                    focusKey = "account:logout",
                    title = "退出 / 更换账号",
                    description = "退出当前账号并返回登录页面",
                    actionLabel = "退出",
                    onClick = { showLogoutConfirmation = true },
                    focusRequester = requireNotNull(requesters["account:logout"]),
                    leftRequester = railRequester,
                    upRequester = focusTargets.getValue("account:logout").up?.let(requesters::getValue),
                    onFocused = accountOnFocused,
                    danger = true,
                    showDivider = false,
                )
            }
        }
        item(key = "account:bottom-space") { Spacer(Modifier.height(SettingsTokens.GroupGap)) }
    }
}
