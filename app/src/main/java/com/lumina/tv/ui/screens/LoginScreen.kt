package com.lumina.tv.ui.screens

import com.lumina.tv.data.ImageSizes

import com.lumina.tv.ui.components.tvFocusTarget
import com.lumina.tv.ui.components.TvFocusBoundary
import com.lumina.tv.ui.components.requestTvFocus

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import com.lumina.tv.ui.components.TvFocusAlertDialog as AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.lumina.tv.ui.components.TvFocusDialog as Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import com.lumina.tv.ui.components.tvFocusRequester as focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.lumina.tv.ui.components.rememberSizedMediaImage
import com.lumina.tv.ui.components.mediaImagePlaceholder
import coil.compose.AsyncImage
import com.google.zxing.integration.android.IntentIntegrator
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.SavedServer
import com.lumina.tv.data.ServerAddress
import com.lumina.tv.data.parseServerAddress
import com.lumina.tv.data.remainingBudgetMillis
import com.lumina.tv.pair.PairConfig
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.QrCode
import com.lumina.tv.ui.theme.LuminaColors
import com.lumina.tv.ui.theme.TypeScale
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.Job

private val Ink = LuminaColors.TextLoginPrimary
private val InkSub = LuminaColors.TextLoginSecondary
private val Violet = LuminaColors.AccentLogin
private val VioletBright = LuminaColors.AccentLoginBright
private val Glass = LuminaColors.SurfaceLoginGlass
private val GlassLine = LuminaColors.BorderLoginGlass

internal fun loginProbeCandidates(address: ServerAddress, onlyPrimary: Boolean): List<String> = buildList {
    add(address.baseUrl)
    if (!onlyPrimary) {
        // Probe ports within the explicitly chosen protocol; crossing protocols needs confirmation.
        add(address.withEndpoint(address.scheme, if (address.scheme == "https") 8920 else 8096).baseUrl)
        add(address.withEndpoint(address.scheme, if (address.scheme == "https") 443 else 80).baseUrl)
    }
}.distinct()

/** Reserve synchronously, before launching work, and invalidate every completion on screen exit. */
internal class LoginAttemptGuard {
    private var generation = 0L
    private var busy = false
    private var active = true

    @Synchronized fun acceptPair(): Long? {
        if (!active || busy) return null
        return ++generation
    }

    @Synchronized fun begin(): Long? {
        if (!active || busy) return null
        busy = true
        return generation
    }

    @Synchronized fun isCurrent(expected: Long): Boolean = active && generation == expected

    @Synchronized fun finish(expected: Long) {
        if (active && generation == expected) busy = false
    }

    @Synchronized fun close() {
        active = false
        busy = false
        generation++
    }
}

private data class PendingLoginPair(val config: PairConfig, val generation: Long)
private data class LoginPairSnapshot(val generation: Long, val paired: Boolean, val alias: String?, val note: String?)

enum class LoginRequiredField { Host, User }

fun loginRequiredField(host: String, user: String): LoginRequiredField? = when {
    host.isBlank() -> LoginRequiredField.Host
    user.isBlank() -> LoginRequiredField.User
    else -> null
}

@Composable
fun LoginScreen(onLoggedIn: () -> Unit, onCancel: () -> Unit = {}, onNavigate: (String) -> Unit = {}) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val prefs = AppRuntime.prefs
    val attempts = remember { LoginAttemptGuard() }
    var loginJob by remember { mutableStateOf<Job?>(null) }
    val initialAddress = remember { prefs?.baseUrl?.let { parseServerAddress(it) } }
    var scheme by remember { mutableStateOf(initialAddress?.scheme ?: "http") }
    var host by remember { mutableStateOf(initialAddress?.hostWithPath.orEmpty()) }
    var port by remember { mutableStateOf(initialAddress?.port?.toString() ?: "8096") }
    var user by remember { mutableStateOf(prefs?.userName.orEmpty()) }
    var pass by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loginErrorDialog by remember { mutableStateOf<String?>(null) }
    var pendingLoginBase by remember { mutableStateOf<String?>(null) }
    var scanLoginRequested by remember { mutableStateOf(false) }
    var paired by remember { mutableStateOf(false) }
    var pairingAlias by remember { mutableStateOf<String?>(null) }
    var pairingNote by remember { mutableStateOf<String?>(null) }
    var helpOpen by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var unsupportedScan by remember { mutableStateOf(false) }
    var successDialogServer by remember { mutableStateOf<String?>(null) }
    var pendingPairConfig by remember { mutableStateOf<PendingLoginPair?>(null) }
    var pairArrivalTick by remember { mutableStateOf(0) }
    var pairNotice by remember { mutableStateOf<String?>(null) }
    val loginFocusRequester = remember { FocusRequester() }
    val passFocusRequester = remember { FocusRequester() }

    fun leaveLogin() {
        attempts.close()
        loginJob?.cancel()
        onCancel()
    }

    fun fillAddress(address: ServerAddress) {
        scheme = address.scheme
        host = address.hostWithPath
        port = address.port.toString()
    }

    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (loading || probing || pendingPairConfig != null) return@rememberLauncherForActivityResult
        val parsed = IntentIntegrator.parseActivityResult(result.resultCode, result.data)
        val raw = parsed?.contents
        if (raw.isNullOrBlank()) {
            unsupportedScan = true
            return@rememberLauncherForActivityResult
        }
        val uri = runCatching { Uri.parse(raw).takeIf { it.isHierarchical } }.getOrNull()
        val json = runCatching { org.json.JSONObject(raw) }.getOrNull()
        val server = uri?.getQueryParameter("server") ?: uri?.getQueryParameter("url") ?: json?.optString("server")?.ifBlank { json.optString("url") }?.takeIf { it.isNotBlank() }
        val scanUser = uri?.getQueryParameter("user") ?: uri?.getQueryParameter("username") ?: json?.optString("username")?.ifBlank { json.optString("user") }
        val scanPass = uri?.getQueryParameter("pass") ?: uri?.getQueryParameter("password") ?: json?.optString("password")?.ifBlank { json.optString("pass") }
        val address = (server ?: raw.takeIf { json == null })?.let { parseServerAddress(it) }
        if (address == null) {
            scanError = "二维码中缺少有效的服务器地址。"
        } else if (!scanUser.isNullOrBlank()) {
            fillAddress(address)
            user = scanUser
            pass = scanPass.orEmpty()
            scanError = null
            pendingLoginBase = address.baseUrl
            scanLoginRequested = true
        } else {
            fillAddress(address)
            scanError = "二维码缺少完整的服务器地址或用户名。"
        }

    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && activity != null) scanLauncher.launch(IntentIntegrator(activity)
            .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
            .setPrompt("扫描 Lumina 登录配置二维码")
            .setBeepEnabled(false)
            .setOrientationLocked(false)
            .createScanIntent())
        else scanError = if (granted) "无法启动相机扫描，请重试。" else "需要相机权限才能扫描二维码。"
    }

    fun launchScan() {
        if (loading || probing || pendingPairConfig != null) return
        if (activity == null) {
            scanError = "当前设备无法启动扫码界面。"
        } else if (Build.VERSION.SDK_INT >= 23 && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {

            cameraPermission.launch(Manifest.permission.CAMERA)
        } else {
            scanLauncher.launch(IntentIntegrator(activity)
                .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                .setPrompt("扫描 Lumina 登录配置二维码")
                .setBeepEnabled(false)
                .setOrientationLocked(false)
                .createScanIntent())
        }
    }

    suspend fun loginAt(base: String, name: String, password: String, pair: LoginPairSnapshot) {
        val client = EmbyClient(baseUrl = base, deviceId = prefs?.deviceId ?: "lumina-tv")
        val newSession = try { client.login(base, name, password) } finally { client.close() }
        currentCoroutineContext().ensureActive()
        if (!attempts.isCurrent(pair.generation)) return
        val sessionToSave = newSession.copy(
            serverName = if (pair.paired) pair.alias?.ifBlank { newSession.serverName } ?: newSession.serverName else newSession.serverName,
        )
        // applySession commits encrypted credentials before publishing the runtime session.
        AppRuntime.applySession(sessionToSave)
        if (AppRuntime.prefs?.saveCurrentServer() == false) {
            android.widget.Toast.makeText(context, "已登录，但保存服务器凭据失败，请在设置中重试。", android.widget.Toast.LENGTH_LONG).show()
        }
        if (pair.paired && attempts.isCurrent(pair.generation)) {
            prefs?.serverNote = pair.note?.ifBlank { null }
            AppRuntime.updatePairingStatus("登录成功，电视已连接")
            AppRuntime.resolvePairRequest("confirmed")
            successDialogServer = sessionToSave.serverName
            delay(1200)
        }
        currentCoroutineContext().ensureActive()
        if (attempts.isCurrent(pair.generation)) onLoggedIn()
    }

    fun submit(name: String = user, password: String = pass) {
        if (loading || probing || pendingPairConfig != null) return
        if (host.isBlank() || name.isBlank()) { error = "请填写服务器地址和用户名"; return }
        val selectedPort = port.trim().ifBlank { if (scheme == "https") "8920" else "8096" }
        val address = pendingLoginBase?.let { parseServerAddress(it) }
            ?: parseServerAddress(host, scheme, selectedPort)
            ?: run { error = "服务器地址或端口无效"; return }
        val primary = address.baseUrl
        val onlyPrimary = pendingLoginBase != null || host.contains("://") || paired
        val generation = attempts.begin() ?: return
        val pair = LoginPairSnapshot(generation, paired, pairingAlias, pairingNote)
        pendingLoginBase = null
        probing = true; error = null
        loginJob = scope.launch {
            try {
                val candidates = loginProbeCandidates(address, onlyPrimary)
                val deadlineNanos = System.nanoTime() + 26_000_000_000L
                var found: String? = null
                for (candidate in candidates) {
                    val remainingMs = remainingBudgetMillis(deadlineNanos)
                    if (remainingMs <= 0L) break
                    try {
                        val probe = EmbyClient(candidate, deviceId = prefs?.deviceId ?: "lumina-tv")
                        try { probe.testConnection(candidate, timeoutMs = remainingMs) } finally { probe.close() }
                        if (remainingBudgetMillis(deadlineNanos) <= 0L) break
                        found = candidate
                        break
                    } catch (_: CancellationException) {
                        currentCoroutineContext().ensureActive()
                    } catch (_: Exception) { }
                }
                currentCoroutineContext().ensureActive()
                if (!attempts.isCurrent(generation)) return@launch
                if (found == null) {
                    probing = false
                    val message = if (remainingBudgetMillis(deadlineNanos) == 0L) "连接超时：请检查服务器响应和网络。" else "服务器连接失败：未找到可用的 Emby 服务，请检查地址、端口和网络。"
                    error = message
                    loginErrorDialog = message
                } else {
                    if (found != primary) error = "已自动切换至 $found"
                    probing = false; loading = true
                    loginAt(found, name, password, pair)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                if (!attempts.isCurrent(generation)) return@launch
                val message = e.message.orEmpty()
                loginErrorDialog = when {
                    message.contains("401") || message.contains("账号或密码") || message.contains("Unauthorized", ignoreCase = true) -> "账号或密码错误，请核对后重试。"
                    message.contains("timeout", ignoreCase = true) || message.contains("timed out", ignoreCase = true) -> "连接超时，请检查服务器地址、端口和网络。"
                    message.contains("Unable to resolve", ignoreCase = true) || message.contains("Failed to connect", ignoreCase = true) || message.contains("Connection refused", ignoreCase = true) || message.contains("CLEARTEXT", ignoreCase = true) -> "服务器连接失败，请检查服务器地址、端口及 HTTP/HTTPS 设置。"
                    message.startsWith("HTTP ") -> "服务器接口报错：$message"
                    else -> "登录失败：${message.ifBlank { "服务器返回异常，请检查网络和账号信息。" }}"
                }
                error = loginErrorDialog
                if (pair.paired) AppRuntime.updatePairingStatus(loginErrorDialog.orEmpty())
                if (AppRuntime.session != null) {
                    android.widget.Toast.makeText(context, loginErrorDialog, android.widget.Toast.LENGTH_LONG).show()
                    delay(1200)
                    leaveLogin()
                }
            } finally {
                if (attempts.isCurrent(generation)) {
                    loading = false; probing = false
                    attempts.finish(generation)
                }
            }
        }
    }

    LaunchedEffect(scanLoginRequested) {
        if (scanLoginRequested) {
            scanLoginRequested = false
            submit()
        }
    }

    DisposableEffect(Unit) {
        AppRuntime.onPairConfig = config@{ server, pairedUser, pairedPass ->
            if (loading || probing || pendingPairConfig != null || scanLoginRequested || pairedUser.isBlank()) return@config false
            val address = parseServerAddress(server) ?: return@config false
            attempts.acceptPair() ?: return@config false
            fillAddress(address)
            user = pairedUser; pass = pairedPass; paired = true
            pairingAlias = null; pairingNote = null
            pairArrivalTick++
            pendingLoginBase = address.baseUrl
            AppRuntime.updatePairingStatus("电视正在连接服务器…")
            submit(pairedUser, pairedPass)

            true
        }
        AppRuntime.onPairRequest = request@{ config ->
            if (loading || probing || pendingPairConfig != null || scanLoginRequested) return@request false
            val generation = attempts.acceptPair() ?: return@request false
            pendingPairConfig = PendingLoginPair(config, generation)
            true
        }
        onDispose {
            attempts.close()
            loginJob?.cancel()
            if (paired || pendingPairConfig != null) AppRuntime.resolvePairRequest("cancelled")
            AppRuntime.onPairConfig = null
            AppRuntime.onPairRequest = null
        }
    }

    LaunchedEffect(pendingPairConfig) {
        val pending = pendingPairConfig ?: return@LaunchedEffect
        if (!attempts.isCurrent(pending.generation)) return@LaunchedEffect
        val config = pending.config
        val address = parseServerAddress(config.host, config.scheme, config.port, config.path) ?: run {
            error = "配对地址或端口无效"
            AppRuntime.resolvePairRequest("cancelled")
            pendingPairConfig = null
            return@LaunchedEffect
        }
        fillAddress(address)
        user = config.user
        pass = config.pass
        paired = true
        pairingAlias = config.alias.ifBlank { config.host }
        pairingNote = config.note
        pendingLoginBase = null
        pairNotice = "已接收手机推送的配置（${config.alias.ifBlank { config.host }}），确认后点『连接并登录』"
        pairArrivalTick++
        // Keep pending until login succeeds (confirmed), or this screen closes (cancelled).
        pendingPairConfig = null
        loginFocusRequester.requestTvFocus()
    }

    // 从主页切服务器进来时，遥控器返回应该回到主页；首次登录（无 session）才允许系统退出
    BackHandler(enabled = AppRuntime.session != null) { leaveLogin() }

    LaunchedEffect(Unit) {
        AppRuntime.screenLabel = "登录"
        prefs?.credentialStorageError?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    TvFocusBoundary(entry = loginFocusRequester, modifier = Modifier.fillMaxSize()) {
    if (!loginErrorDialog.isNullOrBlank()) AlertDialog(
        onDismissRequest = { loginErrorDialog = null },
        title = { Text("登录失败") },
        text = { Text(loginErrorDialog.orEmpty()) },
        confirmButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { loginErrorDialog = null }) { Text("确定") } },
    )
    if (helpOpen) AlertDialog(
        onDismissRequest = { helpOpen = false },
        title = { Text("连接与同步") },
        text = { Text("手机相机或浏览器扫描电视二维码后，在网页表单中填写服务器和账号并同步即可。也可以展开手动输入，或扫描另一台 Lumina 生成的配置码。") },
        confirmButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { helpOpen = false }) { Text("知道了") } },
    )
    if (!scanError.isNullOrBlank()) AlertDialog(
        onDismissRequest = { scanError = null },
        title = { Text("二维码扫描") },
        text = { Text(scanError.orEmpty()) },
        confirmButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { scanError = null }) { Text("关闭") } },
    )

    BoxWithConstraints(Modifier.fillMaxSize().background(LuminaColors.BackgroundLogin)) {
        val wide = maxWidth >= 720.dp
        PosterBackdrop()

        val savedServers = remember { AppRuntime.prefs?.savedServerList().orEmpty() }
        fun fillFromSaved(server: SavedServer) {
            if (loading || probing || pendingPairConfig != null) return
            val address = parseServerAddress(server.url) ?: return
            fillAddress(address)
            user = server.userName
            pass = ""
            pairNotice = "已填入 ${server.name}，可直接登录或补充密码"
            error = null
            passFocusRequester.requestTvFocus()
        }
        val maxCardHeight = maxHeight - 40.dp
        val goHome: (() -> Unit)? = if (AppRuntime.session != null) ({ leaveLogin() }) else null

        if (wide) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = 26.dp, vertical = 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LoginRail(onHome = goHome, onHelp = { helpOpen = true })
                Spacer(Modifier.width(30.dp))
                BrandHero(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    savedServers = savedServers,
                    onPickServer = { fillFromSaved(it) },
                )
                Spacer(Modifier.width(30.dp))
                Box(Modifier.weight(0.92f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    LoginCard(
                        modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth()
                            .heightIn(max = maxCardHeight).verticalScroll(rememberScrollState()),
                        host = host, onHost = { host = it },
                        port = port, onPort = { port = it.filter(Char::isDigit).take(5) },
                        user = user, onUser = { user = it },
                        pass = pass, onPass = { pass = it },
                        scheme = scheme, onScheme = { scheme = it },
                        busy = loading || probing, probing = probing, error = error,
                        pairingUrl = AppRuntime.pairingUrl,
                        pairArrivalTick = pairArrivalTick,
                        onLogin = { submit() }, onScan = { launchScan() }, onHelp = { helpOpen = true },
                        pairNotice = pairNotice, onNoticeDismiss = { pairNotice = null },
                        loginFocusRequester = loginFocusRequester,
                        onRefreshQr = { scope.launch { AppRuntime.refreshPairingUrl(context, force = true) } },
                        passFocus = passFocusRequester,
                    )
                }
            }
        } else {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 18.dp)) {
                LoginCard(
                    modifier = Modifier.fillMaxWidth(),
                    host = host, onHost = { host = it },
                    port = port, onPort = { port = it.filter(Char::isDigit).take(5) },
                    user = user, onUser = { user = it },
                    pass = pass, onPass = { pass = it },
                    scheme = scheme, onScheme = { scheme = it },
                    busy = loading || probing, probing = probing, error = error,
                    pairingUrl = AppRuntime.pairingUrl,
                    pairArrivalTick = pairArrivalTick,
                    onLogin = { submit() }, onScan = { launchScan() }, onHelp = { helpOpen = true },
                    pairNotice = pairNotice, onNoticeDismiss = { pairNotice = null },
                    loginFocusRequester = loginFocusRequester,
                    onRefreshQr = { scope.launch { AppRuntime.refreshPairingUrl(context, force = true) } },
                    passFocus = passFocusRequester,
                )
                Spacer(Modifier.height(24.dp))
                BrandHero(
                    modifier = Modifier.fillMaxWidth(),
                    savedServers = savedServers,
                    onPickServer = { fillFromSaved(it) },
                )
            }
        }
    }
    if (unsupportedScan) AlertDialog(
        onDismissRequest = { unsupportedScan = false },
        title = { Text("无法读取此二维码") },
        text = { Text("请使用 Lumina 登录配置码。其他设备同步请点击卡片下方的“扫描配置二维码”。") },
        confirmButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { unsupportedScan = false }) { Text("关闭") } },
    )
    if (successDialogServer != null) AlertDialog(
        onDismissRequest = {},
        title = { Text("已连接 ${successDialogServer}") },
        text = { Text("正在进入…") },
        confirmButton = {},
    )
    }
}

/** 背景：有历史服务器时用它的海报拼一面墙，首登时退回深色渐层。 */
@Composable
private fun PosterBackdrop() {
    val urls = remember {
        val home = LibraryCache.home
        (home?.let { it.resume + it.movies + it.series + it.latest } ?: emptyList())
            .mapNotNull { AppRuntime.client?.imageUrl(it, maxHeight = ImageSizes.POSTER_HEIGHT, maxWidth = ImageSizes.widthForHeight(ImageSizes.POSTER_HEIGHT, 2f / 3f)) }
            .distinct()
            .take(9)
    }
    if (urls.isEmpty()) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.linearGradient(listOf(Color(0xFF0B0A16), Color(0xFF141024), LuminaColors.BackgroundLogin)) // 一次性空海报背景装饰，无复用价值，保留起点和中间色原值。
            )
        ) {
            Box(Modifier.align(Alignment.TopStart).offset(x = (-120).dp, y = (-160).dp).size(560.dp)
                .background(Brush.radialGradient(listOf(Color(0x243DB8B0), Color.Transparent)))) // 一次性青色光斑装饰，无复用价值，保留原值。
            Box(Modifier.align(Alignment.BottomEnd).offset(x = 150.dp, y = 170.dp).size(560.dp)
                .background(Brush.radialGradient(listOf(Color(0x2A657DE8), Color.Transparent)))) // 一次性蓝紫光斑装饰，无复用价值，保留原值。
        }
        return
    }
    Row(Modifier.fillMaxSize()) {
        urls.forEach { url ->
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                AsyncImage(
                    model = rememberSizedMediaImage(url, maxWidth, maxHeight, requestHeight = ImageSizes.POSTER_HEIGHT),
                    placeholder = mediaImagePlaceholder(), error = mediaImagePlaceholder(), fallback = mediaImagePlaceholder(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize().alpha(0.32f),
                )
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(LuminaColors.BackgroundLoginBackdropScrimTop, LuminaColors.BackgroundLoginBackdropScrimBottom))))
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(LuminaColors.BackgroundLoginBackdropScrimStart, LuminaColors.BackgroundLoginBackdropScrimEnd))))
}

/** 左侧极简导航条：Logo + 主页 / 帮助 + 版本号，仿 Flux 的悬浮胶囊。 */
@Composable
private fun LoginRail(onHome: (() -> Unit)?, onHelp: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier.width(78.dp).fillMaxHeight()
            .shadow(20.dp, shape, clip = false)
            .clip(shape)
            .background(LuminaColors.SurfaceLoginRail)
            .border(1.dp, LuminaColors.BorderSubtle, shape)
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(15.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF49C8B7), Color(0xFF657DE8)))), // 一次性 Logo 渐变装饰，无复用价值，保留两个端点原值。
            contentAlignment = Alignment.Center,
        ) { Text("L", color = Color.White, fontSize = TypeScale.sp23, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(20.dp))
        if (onHome != null) RailItem(Icons.Filled.Home, "主页", onHome)
        Spacer(Modifier.height(6.dp))
        RailItem(Icons.Filled.Info, "帮助", onHelp)
        Spacer(Modifier.weight(1f))
        Text("v${com.lumina.tv.BuildConfig.VERSION_NAME}", color = InkSub.copy(alpha = 0.45f), fontSize = TypeScale.sp9)
    }
}

@Composable
private fun RailItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    FocusSurface(
        modifier = Modifier.size(58.dp),
        corner = 18.dp,
        scaleTo = 1.06f,
        onClick = onClick,
    ) { focused ->
        Column(
            Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocusedSoft else Color.Transparent, RoundedCornerShape(18.dp)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (focused) VioletBright else InkSub, modifier = Modifier.size(22.dp))
            Spacer(Modifier.height(3.dp))
            Text(label, color = if (focused) VioletBright else InkSub, fontSize = TypeScale.sp14)
        }
    }
}

/** 品牌区：LUMINA·EMBY / Lumina / 三个特性 / 最近连接。 */
@Composable
private fun BrandHero(
    modifier: Modifier,
    savedServers: List<SavedServer>,
    onPickServer: (SavedServer) -> Unit,
    expand: Boolean = false,
) {
    Column(modifier.padding(horizontal = 6.dp), verticalArrangement = Arrangement.Center) {
        Text("LUMINA · EMBY", color = VioletBright, fontSize = TypeScale.sp11, letterSpacing = 3.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(10.dp))
        Text("Lumina", color = Ink, fontSize = TypeScale.sp44, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        Text("连接你的 Emby 服务器", color = InkSub, fontSize = TypeScale.sp15)
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FeaturePill("扫码 30 秒配好")
            FeaturePill("自动探测端口")
        }
        if (savedServers.isNotEmpty()) {
            Spacer(Modifier.height(26.dp))
            Text("最近连接", color = InkSub.copy(alpha = 0.9f), fontSize = TypeScale.sp16)
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                savedServers.sortedByDescending { it.lastUsed }.take(2).forEach { server ->
                    FocusSurface(
                        modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth().height(52.dp),
                        corner = 15.dp,
                        scaleTo = 1.02f,
                        onClick = { onPickServer(server) },
                    ) { focused ->
                        Row(
                            Modifier.fillMaxSize()
                                .background(if (focused) LuminaColors.SurfaceControlFocusedSoft else LuminaColors.SurfaceControlBackgroundFaint, RoundedCornerShape(15.dp))
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(28.dp).clip(CircleShape)
                                    .background(if (focused) LuminaColors.StateServerBadgeFocused else LuminaColors.SurfaceControlBackgroundEmphasis),
                                contentAlignment = Alignment.Center,
                            ) { Text("L", color = if (focused) VioletBright else InkSub, fontSize = TypeScale.sp13, fontWeight = FontWeight.Bold) }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(server.name, color = Ink, fontSize = TypeScale.sp13, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    server.url.substringAfter("://").trimEnd('/'),
                                    color = InkSub, fontSize = TypeScale.sp10, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text("填入", color = if (focused) VioletBright else InkSub, fontSize = TypeScale.sp14)
                        }
                    }
                }
            }
        }
        if (expand) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(20.dp))
    }
}

@Composable
private fun LoginCard(
    modifier: Modifier,
    host: String, onHost: (String) -> Unit,
    port: String, onPort: (String) -> Unit,
    user: String, onUser: (String) -> Unit,
    pass: String, onPass: (String) -> Unit,
    scheme: String, onScheme: (String) -> Unit,
    busy: Boolean, probing: Boolean, error: String?,
    pairingUrl: String,
    pairArrivalTick: Int,
    onLogin: () -> Unit, onScan: () -> Unit, onHelp: () -> Unit,
    pairNotice: String?, onNoticeDismiss: () -> Unit,
    loginFocusRequester: FocusRequester,
    onRefreshQr: () -> Unit,
    passFocus: FocusRequester,
) {
    var qrOpen by remember { mutableStateOf(false) }
    var focusManualHost by remember { mutableStateOf(false) }
    var cardFocused by remember { mutableStateOf(false) }
    var hostBad by remember { mutableStateOf(false) }
    var userBad by remember { mutableStateOf(false) }
    var passBad by remember { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }
    val userFocusRequester = remember { FocusRequester() }
    val hostFocusRequester = remember { FocusRequester() }
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val shape = RoundedCornerShape(28.dp)
    LaunchedEffect(pairArrivalTick) {
        if (pairArrivalTick > 0) qrOpen = false
        else { delay(150); hostFocusRequester.requestTvFocus() }
    }
    // Request focus after the Dialog has left composition, including its window focus restoration.
    LaunchedEffect(pairArrivalTick, qrOpen) {
        if (pairArrivalTick > 0 && !qrOpen) loginFocusRequester.requestTvFocus()
    }
    LaunchedEffect(focusManualHost, qrOpen) {
        if (focusManualHost && !qrOpen) {
            androidx.compose.runtime.withFrameNanos { }
            hostFocusRequester.requestTvFocus()
            focusManualHost = false
        }
    }
    fun validateAndSubmit() {
        val missing = loginRequiredField(host, user)
        hostBad = host.isBlank()
        userBad = user.isBlank()
        localError = when (missing) {
            LoginRequiredField.Host -> "请填写服务器地址"
            LoginRequiredField.User -> "请填写用户名"
            else -> null
        }
        when (missing) {
            LoginRequiredField.Host -> hostFocusRequester.requestTvFocus()
            LoginRequiredField.User -> userFocusRequester.requestTvFocus()
            else -> onLogin()
        }
    }
    Column(
        modifier.shadow(20.dp, shape, clip = false).clip(shape)
            .background(LuminaColors.SurfaceLoginCard)
            .border(1.dp, if (cardFocused) LuminaColors.BorderLoginCardFocused else LuminaColors.Border, shape)
            .onFocusChanged { cardFocused = it.hasFocus }
            .padding(horizontal = 22.dp, vertical = 18.dp)
            .drawWithContent {
                drawContent()
                drawRect(Brush.horizontalGradient(listOf(com.lumina.tv.ui.theme.Accent, com.lumina.tv.ui.theme.Accent2)), size = androidx.compose.ui.geometry.Size(size.width, 3.dp.toPx()))
            },
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 标题 + 扫码
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("连接服务器", color = Ink, fontSize = TypeScale.sp22, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(3.dp))
                Text("输入账号，或扫码从手机同步配置", color = InkSub, fontSize = TypeScale.sp11)
            }
            FocusSurface(Modifier.height(38.dp), corner = 19.dp, scaleTo = 1.04f, onClick = { qrOpen = true }) { focused ->
                Row(
                    Modifier.height(38.dp)
                        .background(if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceControlBackgroundSubtle, RoundedCornerShape(19.dp))
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.QrCodeScanner, null, tint = if (focused) VioletBright else InkSub, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("扫码登录", color = Ink, fontSize = TypeScale.sp14)
                }
            }
        }

        pairNotice?.let { notice ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(LuminaColors.StatePairNoticeBackground)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(notice, color = Ink, fontSize = TypeScale.sp11, modifier = Modifier.weight(1f), maxLines = 2)
                TextButton(modifier = Modifier.tvFocusTarget(), onClick = onNoticeDismiss) { Text("知道了", color = VioletBright, fontSize = TypeScale.sp14) }
            }
        }

        if (qrOpen) Dialog(onDismissRequest = { qrOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            LaunchedEffect(lifecycle) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    while (true) {
                        AppRuntime.refreshPairingUrl(context)
                        delay(1_000L)
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize().background(LuminaColors.BackgroundDialogScrim), contentAlignment = Alignment.Center) {
                val panelShape = RoundedCornerShape(20.dp)
                val qrSize = minOf(220.dp, (maxWidth - 88.dp).coerceAtLeast(1.dp))
                Column(
                    Modifier.widthIn(max = 480.dp).fillMaxWidth().padding(20.dp)
                        .heightIn(max = (maxHeight - 40.dp).coerceAtLeast(1.dp))
                        .shadow(20.dp, panelShape).clip(panelShape)
                        .background(LuminaColors.SurfaceLoginDialog).border(1.dp, LuminaColors.BorderDialog, panelShape)
                        .verticalScroll(rememberScrollState()).padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (pairingUrl.isNotBlank()) {
                        QrCode(pairingUrl, size = qrSize)
                        Text("手机与电视连接同一局域网，扫码后填写并同步。", color = Ink, fontSize = TypeScale.sp12)
                        Text(pairingUrl, color = VioletBright, fontSize = TypeScale.sp12)
                        Text("浏览器拦截 HTTP 时，可关闭此窗口，在电视上手动输入服务器地址。", color = InkSub, fontSize = TypeScale.sp11)
                        AppRuntime.pairingRefreshNotice?.let { Text(it, color = VioletBright, fontSize = TypeScale.sp12) }
                        TextButton(modifier = Modifier.tvFocusTarget(), onClick = {
                            clipboard.setText(AnnotatedString(pairingUrl))
                            android.widget.Toast.makeText(context, "配对地址已复制", android.widget.Toast.LENGTH_SHORT).show()
                        }) { Text("复制地址", color = VioletBright) }
                    } else {
                        Text(AppRuntime.pairingError ?: "正在获取局域网配对地址…", color = InkSub, fontSize = TypeScale.sp12)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TextButton(modifier = Modifier.tvFocusTarget(), onClick = onRefreshQr) {
                            Text(if (pairingUrl.isNotBlank()) "刷新二维码" else "重试", color = VioletBright)
                        }
                        TextButton(modifier = Modifier.tvFocusTarget(), onClick = {
                            qrOpen = false
                            focusManualHost = true
                        }) { Text("手动输入", color = Ink) }
                    }
                }
            }
        }

        // 协议
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("协议", color = InkSub, fontSize = TypeScale.sp11)
            listOf("http", "https").forEach { candidate ->
                FocusSurface(Modifier.width(74.dp).height(34.dp), corner = 17.dp, scaleTo = 1.03f, onClick = { onScheme(candidate) }) { focused ->
                    Box(
                        Modifier.fillMaxSize().background(
                            when {
                                scheme == candidate -> LuminaColors.StateLoginSchemeSelected
                                focused -> LuminaColors.SurfaceControlFocused
                                else -> LuminaColors.SurfaceControlBackgroundSubtle
                            },
                            RoundedCornerShape(17.dp),
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(candidate, color = if (scheme == candidate) Color.White else InkSub, fontSize = TypeScale.sp12, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassField(host, { localError = null; hostBad = false; onHost(it) }, "地址（可含 /emby）", Modifier.weight(1f), ImeAction.Next, focusRequester = hostFocusRequester, isError = hostBad)
            GlassField(port, onPort, "端口", Modifier.width(92.dp), ImeAction.Next, keyboardType = KeyboardType.Number)
        }
        GlassField(user, { localError = null; userBad = false; onUser(it) }, "Emby 用户名", Modifier.fillMaxWidth(), ImeAction.Next, focusRequester = userFocusRequester, isError = userBad)
        GlassField(pass, { localError = null; passBad = false; onPass(it) }, "密码", Modifier.fillMaxWidth(), ImeAction.Done, password = true, onDone = { validateAndSubmit() }, focusRequester = passFocus, isError = passBad)

        Spacer(Modifier.height(2.dp))
        FocusSurface(
            Modifier.fillMaxWidth().height(50.dp).focusRequester(loginFocusRequester),
            corner = 25.dp,
            scaleTo = 1.02f,
            onClick = { validateAndSubmit() },
        ) { focused ->
            Box(
                Modifier.fillMaxSize().shadow(if (focused) 18.dp else 0.dp, RoundedCornerShape(25.dp), ambientColor = com.lumina.tv.ui.theme.Accent.copy(alpha = 0.45f), spotColor = com.lumina.tv.ui.theme.Accent.copy(alpha = 0.45f)).background(
                    Brush.horizontalGradient(
                        if (focused) listOf(LuminaColors.StateLoginButtonFocusedStart, LuminaColors.StateLoginButtonFocusedEnd)
                        else listOf(LuminaColors.AccentLoginButtonStart, LuminaColors.AccentLoginButtonEnd)
                    ),
                    RoundedCornerShape(25.dp),
                ),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(if (probing) "正在探测服务器…" else "正在登录…", color = Color.White, fontSize = TypeScale.sp13)
                    }
                } else {
                    Text("连接并登录", color = Color.White, fontSize = TypeScale.sp14, fontWeight = FontWeight.Bold)
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(18.dp), contentAlignment = Alignment.CenterStart) {
            val shown = localError ?: error
            if (shown != null) {
                Text(shown, color = LuminaColors.TextLoginError, fontSize = TypeScale.sp11, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FocusSurface(Modifier.weight(1f).height(34.dp), corner = 17.dp, onClick = onScan) { focused ->
                Row(
                    Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceSubtle, RoundedCornerShape(17.dp)),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.QrCodeScanner, null, tint = if (focused) VioletBright else InkSub, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("扫描配置二维码", color = Ink, fontSize = TypeScale.sp14)
                }
            }
            FocusSurface(Modifier.width(96.dp).height(34.dp), corner = 17.dp, onClick = onHelp) { focused ->
                Box(
                    Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceSubtle, RoundedCornerShape(17.dp)),
                    contentAlignment = Alignment.Center,
                ) { Text("帮助", color = if (focused) VioletBright else InkSub, fontSize = TypeScale.sp14) }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("v${com.lumina.tv.BuildConfig.VERSION_NAME} · Lumina for Emby", color = InkSub.copy(alpha = 0.55f), fontSize = TypeScale.sp9)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(5.dp).background(if (pairingUrl.isNotBlank()) LuminaColors.StateSuccess else LuminaColors.StateInactive, CircleShape))
            Spacer(Modifier.width(5.dp))
            Text(
                if (pairingUrl.isNotBlank()) "局域网配对就绪" else "局域网未就绪",
                color = InkSub.copy(alpha = 0.55f), fontSize = TypeScale.sp9,
            )
        }
    }
}

@Composable
private fun GlassField(
    value: String, onValue: (String) -> Unit, label: String, modifier: Modifier, action: ImeAction,
    keyboardType: KeyboardType = KeyboardType.Text, password: Boolean = false,
    onDone: (() -> Unit)? = null, focusRequester: FocusRequester? = null,
    isError: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value, onValueChange = onValue, singleLine = true,
        placeholder = { Text(label, color = InkSub.copy(alpha = 0.72f), fontSize = TypeScale.sp13) },
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = action),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        shape = RoundedCornerShape(14.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ink, unfocusedTextColor = Ink,
            focusedBorderColor = if (isError) LuminaColors.StateFieldError else VioletBright,
            unfocusedBorderColor = if (isError) LuminaColors.StateFieldError.copy(alpha = 0.7f) else LuminaColors.BorderField,
            cursorColor = VioletBright,
            focusedContainerColor = LuminaColors.SurfaceControlBackgroundEmphasis, unfocusedContainerColor = LuminaColors.SurfaceControlBackgroundSubtle,
        ),
        modifier = modifier.height(52.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused },
    )
}

@Composable
private fun FeaturePill(text: String) {
    Row(
        Modifier.clip(CircleShape).background(LuminaColors.SurfaceControlBackgroundSubtle).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(5.dp).background(Violet, CircleShape))
        Spacer(Modifier.width(5.dp))
        Text(text, color = InkSub, fontSize = TypeScale.sp9)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
