package com.lumina.tv.ui.screens
import com.lumina.tv.diag.PageLog

import com.lumina.tv.R
import androidx.compose.ui.res.stringResource
import com.lumina.tv.data.LoginStorageMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.lumina.tv.data.HttpTransportConsent
import kotlinx.coroutines.CompletableDeferred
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
import com.lumina.tv.pair.PairRequestState
import com.lumina.tv.pair.PairRequestTicket
import android.os.SystemClock
import com.lumina.tv.ui.components.FocusSurface
import com.lumina.tv.ui.components.QrCode
import com.lumina.tv.ui.theme.LuminaType
import com.lumina.tv.ui.theme.LuminaRadius
import com.lumina.tv.ui.theme.LuminaSize
import com.lumina.tv.ui.theme.LuminaSpacing
import com.lumina.tv.ui.theme.LuminaStroke
import com.lumina.tv.ui.theme.LuminaColors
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

private data class LoginPairSnapshot(
    val generation: Long, val paired: Boolean, val alias: String?, val note: String?, val ticket: PairRequestTicket?,
)

enum class LoginRequiredField { Host, User }

fun loginRequiredField(host: String, user: String): LoginRequiredField? = when {
    host.isBlank() -> LoginRequiredField.Host
    user.isBlank() -> LoginRequiredField.User
    else -> null
}

@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    onCancel: () -> Unit = {},
    onNavigate: (String) -> Unit = {},
    draft: SavedServer? = null,
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val scope = rememberCoroutineScope()
    val prefs = AppRuntime.prefs
    val attempts = remember { LoginAttemptGuard() }
    val httpConsent = remember(context) { HttpTransportConsent(context.getSharedPreferences("transport_consent", Context.MODE_PRIVATE)) }
    var httpConfirmation by remember { mutableStateOf<Pair<ServerAddress, CompletableDeferred<Boolean>>?>(null) }

    suspend fun confirmTransport(address: ServerAddress): Boolean {
        if (httpConsent.accepted(address)) return true
        val answer = CompletableDeferred<Boolean>()
        httpConfirmation = address to answer
        return try { answer.await() } finally { httpConfirmation = null }
    }
    var sessionOnly by remember { mutableStateOf(false) }
    var storageConfirmation by remember { mutableStateOf<CompletableDeferred<LoginStorageMode?>?>(null) }
    var loginJob by remember { mutableStateOf<Job?>(null) }
    val initialAddress = remember { (draft?.url ?: prefs?.baseUrl)?.let { parseServerAddress(it) } }
    var scheme by remember { mutableStateOf(initialAddress?.scheme ?: "http") }
    var host by remember { mutableStateOf(initialAddress?.hostWithPath.orEmpty()) }
    var port by remember { mutableStateOf(initialAddress?.port?.toString() ?: "8096") }
    var user by remember { mutableStateOf((draft?.userName ?: prefs?.userName).orEmpty()) }
    var pass by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var probing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var loginErrorDialog by remember { mutableStateOf<String?>(null) }
    var pendingLoginBase by remember { mutableStateOf<String?>(null) }
    var scanLoginRequested by remember { mutableStateOf(false) }
    var paired by remember { mutableStateOf(false) }
    var pairingAlias by remember { mutableStateOf(draft?.name) }
    var pairingNote by remember { mutableStateOf<String?>(null) }
    var helpOpen by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var unsupportedScan by remember { mutableStateOf(false) }
    var successDialogServer by remember { mutableStateOf<String?>(null) }
    var pairTicket by remember { mutableStateOf<PairRequestTicket?>(null) }
    var pairArrivalTick by remember { mutableStateOf(0) }
    var pairNotice by remember { mutableStateOf<String?>(null) }
    val loginFocusRequester = remember { FocusRequester() }
    val passFocusRequester = remember { FocusRequester() }

    fun leaveLogin() {
        attempts.close()
        loginJob?.cancel()
        onCancel()
    }

    fun detachPair() {
        pairTicket?.let { AppRuntime.resolvePairRequest(it, PairRequestState.Cancelled) }
        if (pairTicket != null) pass = ""
        pairTicket = null
        paired = false
        pairingAlias = null
        pairingNote = null
        pendingLoginBase = null
        pairNotice = null
    }

    fun fillAddress(address: ServerAddress) {
        scheme = address.scheme
        host = address.hostWithPath
        port = address.port.toString()
    }

    val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (loading || probing) return@rememberLauncherForActivityResult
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
            scanError = context.getString(R.string.login_scan_missing)
        } else if (!scanUser.isNullOrBlank()) {
            detachPair()
            fillAddress(address)
            user = scanUser
            pass = scanPass.orEmpty()
            scanError = null
            pendingLoginBase = address.baseUrl
            scanLoginRequested = true
        } else {
            detachPair()
            fillAddress(address)
            scanError = context.getString(R.string.login_scan_incomplete)
        }

    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted && activity != null) scanLauncher.launch(IntentIntegrator(activity)
            .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
            .setPrompt(context.getString(R.string.login_scan_prompt))
            .setBeepEnabled(false)
            .setOrientationLocked(false)
            .createScanIntent())
        else scanError = if (granted) context.getString(R.string.login_scan_failed) else context.getString(R.string.login_camera_required)
    }

    fun launchScan() {
        if (loading || probing) return
        if (activity == null) {
            scanError = context.getString(R.string.login_camera_failed)
        } else if (Build.VERSION.SDK_INT >= 23 && ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {

            cameraPermission.launch(Manifest.permission.CAMERA)
        } else {
            scanLauncher.launch(IntentIntegrator(activity)
                .setDesiredBarcodeFormats(IntentIntegrator.QR_CODE)
                .setPrompt(context.getString(R.string.login_scan_prompt))
                .setBeepEnabled(false)
                .setOrientationLocked(false)
                .createScanIntent())
        }
    }

    suspend fun loginAt(base: String, name: String, password: String, pair: LoginPairSnapshot) {
        val endpoint = parseServerAddress(base) ?: return
        if (!confirmTransport(endpoint)) return
        val client = EmbyClient(baseUrl = base, deviceId = prefs?.deviceId ?: "lumina-tv")
        val newSession = try { client.login(base, name, password) } finally { client.close() }
        currentCoroutineContext().ensureActive()
        if (!attempts.isCurrent(pair.generation)) return
        val sessionToSave = newSession.copy(
            serverName = if (pair.paired) pair.alias?.ifBlank { newSession.serverName } ?: newSession.serverName else newSession.serverName,
        )
        var mode = if (sessionOnly) LoginStorageMode.SESSION_ONLY else LoginStorageMode.ENCRYPTED
        var prepared = withContext(Dispatchers.IO) { prefs?.prepareLogin(sessionToSave, mode) }
        if (prepared == null) {
            val answer = CompletableDeferred<LoginStorageMode?>()
            storageConfirmation = answer
            mode = try { answer.await() } finally { storageConfirmation = null } ?: return
            prepared = withContext(Dispatchers.IO) { prefs?.prepareLogin(sessionToSave, mode) }
        }
        val ready = prepared ?: error(context.getString(R.string.login_storage_failed))
        val saved = AppRuntime.commitLogin(sessionToSave, pair.note, pair.paired, pair.ticket, ready) {
            attempts.isCurrent(pair.generation)
        } ?: return
        currentCoroutineContext().ensureActive()
        if (!attempts.isCurrent(pair.generation)) return
        pass = ""
        prefs?.credentialStorageError?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
        }
        if (!saved.serverSaved) {
            android.widget.Toast.makeText(context, context.getString(R.string.login_save_failed), android.widget.Toast.LENGTH_LONG).show()
        }
        if (pair.paired && attempts.isCurrent(pair.generation)) {
            successDialogServer = sessionToSave.serverName
            delay(1200)
        }
        currentCoroutineContext().ensureActive()
        if (attempts.isCurrent(pair.generation)) onLoggedIn()
    }

    fun submit(name: String = user, password: String = pass) {
        if (loading || probing) return
        if (pairTicket?.let { !AppRuntime.pairRequestIsPending(it) } == true) {
            detachPair()
            error = context.getString(R.string.login_pair_ended)
            return
        }
        if (host.isBlank() || name.isBlank()) { error = context.getString(R.string.login_required); return }
        val selectedPort = port.trim().ifBlank { if (scheme == "https") "8920" else "8096" }
        val address = pendingLoginBase?.let { parseServerAddress(it) }
            ?: parseServerAddress(host, scheme, selectedPort)
            ?: run { error = context.getString(R.string.login_invalid); return }
        val primary = address.baseUrl
        val onlyPrimary = pendingLoginBase != null || host.contains("://") || paired
        val generation = attempts.begin() ?: return
        val pair = LoginPairSnapshot(generation, paired, pairingAlias, pairingNote, pairTicket)
        pendingLoginBase = null
        probing = true; error = null
        loginJob = scope.launch {
            try {
                if (!confirmTransport(address)) return@launch
                val candidates = loginProbeCandidates(address, onlyPrimary)
                val deadlineNanos = System.nanoTime() + 26_000_000_000L
                var found: String? = null
                val probeFailures = mutableListOf<LoginProbeFailure>()
                for ((candidateIndex, candidate) in candidates.withIndex()) {
                    val remainingMs = remainingBudgetMillis(deadlineNanos)
                    if (remainingMs <= 0L) break
                    try {
                        val probe = EmbyClient(candidate, deviceId = prefs?.deviceId ?: "lumina-tv")
                        try { probe.testConnection(candidate, timeoutMs = remainingMs) } finally { probe.close() }
                        if (remainingBudgetMillis(deadlineNanos) <= 0L) break
                        found = candidate
                        break
                    } catch (cancelled: CancellationException) {
                        currentCoroutineContext().ensureActive()
                        val failure = LoginProbeFailure(candidateIndex, loginProbeFailureKind(cancelled))
                        probeFailures += failure
                        PageLog.add("loginProbe candidate=$candidateIndex kind=${failure.kind.name}")
                    } catch (failure: Exception) {
                        val result = LoginProbeFailure(candidateIndex, loginProbeFailureKind(failure))
                        probeFailures += result
                        PageLog.add("loginProbe candidate=$candidateIndex kind=${result.kind.name}")
                    }
                }
                currentCoroutineContext().ensureActive()
                if (!attempts.isCurrent(generation)) return@launch
                if (found == null) {
                    probing = false
                    val message = when (loginProbeFailureSummary(probeFailures, remainingBudgetMillis(deadlineNanos) == 0L)) {
                        LoginProbeFailureKind.CERTIFICATE -> com.lumina.tv.player.CERTIFICATE_ERROR_MESSAGE
                        LoginProbeFailureKind.TIMEOUT -> context.getString(R.string.login_timeout)
                        LoginProbeFailureKind.CONNECTION_REFUSED -> context.getString(R.string.login_connection_refused)
                        LoginProbeFailureKind.DNS -> context.getString(R.string.login_dns_failure)
                        LoginProbeFailureKind.OTHER -> context.getString(R.string.login_no_service)
                    }
                    error = message
                    loginErrorDialog = message
                    pair.ticket?.let { AppRuntime.resolvePairRequest(it, PairRequestState.Failed) }
                } else {
                    if (found != primary) error = context.getString(R.string.login_switched, found)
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
                    message.contains("401") || message.contains("账号或密码") || message.contains("Unauthorized", ignoreCase = true) -> context.getString(R.string.login_credentials)
                    message.contains("timeout", ignoreCase = true) || message.contains("timed out", ignoreCase = true) -> context.getString(R.string.login_timeout_address)
                    message.contains("Unable to resolve", ignoreCase = true) || message.contains("Failed to connect", ignoreCase = true) || message.contains("Connection refused", ignoreCase = true) || message.contains("CLEARTEXT", ignoreCase = true) -> context.getString(R.string.login_connection)
                    message.startsWith("HTTP ") -> context.getString(R.string.login_http, message)
                    else -> context.getString(R.string.login_error, message.ifBlank { context.getString(R.string.login_unknown) })
                }
                error = loginErrorDialog
                if (pair.ticket != null) AppRuntime.resolvePairRequest(pair.ticket, PairRequestState.Failed)
                else if (pair.paired) AppRuntime.updatePairingStatus(loginErrorDialog.orEmpty())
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
            if (loading || probing || scanLoginRequested || pairedUser.isBlank()) return@config false
            val address = parseServerAddress(server) ?: return@config false
            attempts.acceptPair() ?: return@config false
            detachPair()
            fillAddress(address)
            user = pairedUser; pass = pairedPass; paired = true
            pairingAlias = null; pairingNote = null
            pairArrivalTick++
            pendingLoginBase = address.baseUrl
            AppRuntime.updatePairingStatus("电视正在连接服务器…")
            submit(pairedUser, pairedPass)

            true
        }
        AppRuntime.onPairRequest = request@{ ticket, config ->
            if (loading || probing || scanLoginRequested || !AppRuntime.pairRequestIsPending(ticket)) return@request false
            val address = parseServerAddress(config.host, config.scheme, config.port, config.path) ?: return@request false
            attempts.acceptPair() ?: return@request false
            fillAddress(address)
            user = config.user
            pass = config.pass
            paired = true
            pairTicket = ticket
            pairingAlias = config.alias.ifBlank { config.host }
            pairingNote = config.note
            pendingLoginBase = null
            pairNotice = context.getString(R.string.login_paired, config.alias.ifBlank { config.host })
            pairArrivalTick++
            true
        }
        onDispose {
            attempts.close()
            loginJob?.cancel()
            pairTicket?.let { AppRuntime.resolvePairRequest(it, PairRequestState.Cancelled) }
            AppRuntime.onPairConfig = null
            AppRuntime.onPairRequest = null
        }
    }

    LaunchedEffect(pairTicket) {
        val ticket = pairTicket ?: return@LaunchedEffect
        val state = ticket.awaitEnd(SystemClock.elapsedRealtime())
        if (state == PairRequestState.Expired) AppRuntime.resolvePairRequest(ticket, PairRequestState.Expired)
        if (pairTicket !== ticket) return@LaunchedEffect
        if (state != PairRequestState.Confirmed) {
            if (state != PairRequestState.Failed) loginJob?.cancel()
            detachPair()
            if (state != PairRequestState.Failed) pairNotice = context.getString(R.string.login_pair_ended)
        }
    }

    // 从主页切服务器进来时，遥控器返回应该回到主页；首次登录（无 session）才允许系统退出
    BackHandler(enabled = AppRuntime.session != null) { leaveLogin() }

    LaunchedEffect(Unit) {
        prefs?.credentialStorageError?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
        }
    }

    TvFocusBoundary(entry = loginFocusRequester, modifier = Modifier.fillMaxSize()) {
    storageConfirmation?.let { answer ->
        AlertDialog(
            onDismissRequest = { answer.complete(null) },
            title = { Text(stringResource(R.string.login_storage_warning_title)) },
            text = { Text(stringResource(R.string.login_storage_warning)) },
            confirmButton = {
                TextButton(modifier = Modifier.tvFocusTarget(), onClick = { answer.complete(LoginStorageMode.SESSION_ONLY) }) {
                    Text(stringResource(R.string.login_session_only))
                }
            },
            dismissButton = {
                Column {
                    TextButton(modifier = Modifier.tvFocusTarget(), onClick = { answer.complete(LoginStorageMode.COMPATIBLE) }) {
                        Text(stringResource(R.string.login_compatible_confirm))
                    }
                    TextButton(modifier = Modifier.tvFocusTarget(), onClick = { answer.complete(null) }) {
                        Text(stringResource(R.string.login_transport_cancel))
                    }
                }
            },
        )
    }
    httpConfirmation?.let { (address, answer) ->
        AlertDialog(
            onDismissRequest = { answer.complete(false) },
            title = { Text(stringResource(R.string.login_http_warning_title)) },
            text = { Text(stringResource(R.string.login_http_warning)) },
            confirmButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = {
                // Even if the preference commit fails, consent covers this attempt only.
                httpConsent.accept(address)
                answer.complete(true)
            }) { Text(stringResource(R.string.login_http_continue)) } },
            dismissButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { answer.complete(false) }) { Text(stringResource(R.string.login_transport_cancel)) } },
        )
    }
    if (!loginErrorDialog.isNullOrBlank()) AlertDialog(
        onDismissRequest = { loginErrorDialog = null },
        title = { Text(stringResource(R.string.login_failed)) },
        text = { Text(loginErrorDialog.orEmpty()) },
        confirmButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { loginErrorDialog = null }) { Text(stringResource(R.string.ok)) } },
    )
    if (helpOpen) AlertDialog(
        onDismissRequest = { helpOpen = false },
        title = { Text(stringResource(R.string.login_help_title)) },
        text = { Text(stringResource(R.string.login_help_text)) },
        confirmButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { helpOpen = false }) { Text(stringResource(R.string.got_it)) } },
    )
    if (!scanError.isNullOrBlank()) AlertDialog(
        onDismissRequest = { scanError = null },
        title = { Text(stringResource(R.string.login_scan_title)) },
        text = { Text(scanError.orEmpty()) },
        confirmButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { scanError = null }) { Text(stringResource(R.string.close)) } },
    )

    BoxWithConstraints(Modifier.fillMaxSize().background(LuminaColors.BackgroundLogin)) {
        // M33C 保留 720.dp：登录单双栏响应式断点。
        val wide = maxWidth >= 720.dp
        PosterBackdrop()

        val savedServers = remember { AppRuntime.prefs?.savedServerList().orEmpty() }
        fun fillFromSaved(server: SavedServer) {
            if (loading || probing) return
            val address = parseServerAddress(server.url) ?: return
            detachPair()
            fillAddress(address)
            user = server.userName
            pass = ""
            pairNotice = context.getString(R.string.login_saved, server.name)
            error = null
            passFocusRequester.requestTvFocus()
        }
        // M33C 保留 40.dp：登录表单最大高度公式中的视口预留量。
        val maxCardHeight = maxHeight - 40.dp
        val goHome: (() -> Unit)? = if (AppRuntime.session != null) ({ leaveLogin() }) else null

        if (wide) {
            Row(
                Modifier.fillMaxSize().padding(horizontal = LuminaSpacing.LoginSection, vertical = LuminaSpacing.PanelLarge),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LoginRail(onHome = goHome, onHelp = { helpOpen = true })
                Spacer(Modifier.width(LuminaSpacing.HeroColumn))
                BrandHero(
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                    savedServers = savedServers,
                    onPickServer = { fillFromSaved(it) },
                )
                Spacer(Modifier.width(LuminaSpacing.HeroColumn))
                Box(Modifier.weight(0.92f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    LoginCard(
                        modifier = Modifier.widthIn(max = LuminaSize.DialogMaxWidth).fillMaxWidth()
                            .heightIn(max = maxCardHeight).verticalScroll(rememberScrollState()),
                        host = host, onHost = { if (pairTicket != null && host != it) detachPair(); host = it },
                        port = port, onPort = { if (pairTicket != null && port != it) detachPair(); port = it.filter(Char::isDigit).take(5) },
                        user = user, onUser = { if (pairTicket != null && user != it) detachPair(); user = it },
                        pass = pass, onPass = { pass = it },
                        sessionOnly = sessionOnly, onSessionOnly = { sessionOnly = it },
                        scheme = scheme, onScheme = { if (pairTicket != null && scheme != it) detachPair(); scheme = it },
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
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = LuminaSpacing.Xl, vertical = LuminaSpacing.Panel)) {
                LoginCard(
                    modifier = Modifier.fillMaxWidth(),
                    host = host, onHost = { if (pairTicket != null && host != it) detachPair(); host = it },
                    port = port, onPort = { if (pairTicket != null && port != it) detachPair(); port = it.filter(Char::isDigit).take(5) },
                    user = user, onUser = { if (pairTicket != null && user != it) detachPair(); user = it },
                    pass = pass, onPass = { pass = it },
                        sessionOnly = sessionOnly, onSessionOnly = { sessionOnly = it },
                    scheme = scheme, onScheme = { if (pairTicket != null && scheme != it) detachPair(); scheme = it },
                    busy = loading || probing, probing = probing, error = error,
                    pairingUrl = AppRuntime.pairingUrl,
                    pairArrivalTick = pairArrivalTick,
                    onLogin = { submit() }, onScan = { launchScan() }, onHelp = { helpOpen = true },
                    pairNotice = pairNotice, onNoticeDismiss = { pairNotice = null },
                    loginFocusRequester = loginFocusRequester,
                    onRefreshQr = { scope.launch { AppRuntime.refreshPairingUrl(context, force = true) } },
                    passFocus = passFocusRequester,
                )
                Spacer(Modifier.height(LuminaSpacing.Xxl))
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
        title = { Text(stringResource(R.string.login_unreadable)) },
        text = { Text(stringResource(R.string.login_scan_help)) },
        confirmButton = { TextButton(modifier = Modifier.tvFocusTarget(), onClick = { unsupportedScan = false }) { Text(stringResource(R.string.close)) } },
    )
    if (successDialogServer != null) AlertDialog(
        onDismissRequest = {},
        title = { Text(stringResource(R.string.login_connected, successDialogServer.orEmpty())) },
        text = { Text(stringResource(R.string.login_entering)) },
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
            // M33C 保留 (-120).dp：一次性定位或自绘图形坐标；不并入布局间距。
            // M33C 保留 (-160).dp：一次性定位或自绘图形坐标；不并入布局间距。
            // M33C 保留 560.dp：左上背景光斑的一次性绘制范围。
            Box(Modifier.align(Alignment.TopStart).offset(x = (-120).dp, y = (-160).dp).size(560.dp)
                .background(Brush.radialGradient(listOf(Color(0x243DB8B0), Color.Transparent)))) // 一次性青色光斑装饰，无复用价值，保留原值。
            // M33C 保留 150.dp：一次性定位或自绘图形坐标；不并入布局间距。
            // M33C 保留 170.dp：一次性定位或自绘图形坐标；不并入布局间距。
            // M33C 保留 560.dp：右下背景光斑的一次性绘制范围。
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
    val shape = RoundedCornerShape(LuminaRadius.Panel)
    Column(
        Modifier.width(LuminaSize.LoginRailWidth).fillMaxHeight()
            // M33C 保留 20.dp：阴影/模糊效果参数不属于本单四类；原样保留。
            .shadow(20.dp, shape, clip = false)
            .clip(shape)
            .background(LuminaColors.SurfaceLoginRail)
            .border(LuminaStroke.Thin, LuminaColors.BorderSubtle, shape)
            .padding(vertical = LuminaSpacing.Lg),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(LuminaSize.LoginLogoSize).clip(RoundedCornerShape(LuminaRadius.SmallCapsule))
                .background(Brush.linearGradient(listOf(Color(0xFF49C8B7), Color(0xFF657DE8)))), // 一次性 Logo 渐变装饰，无复用价值，保留两个端点原值。
            contentAlignment = Alignment.Center,
        ) { Text("L", color = Color.White, fontSize = LuminaType.BrandMonogram.fontSize, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.height(LuminaSpacing.Xl))
        if (onHome != null) RailItem(Icons.Filled.Home, stringResource(R.string.home), onHome)
        Spacer(Modifier.height(LuminaSpacing.Inline))
        RailItem(Icons.Filled.Info, stringResource(R.string.help), onHelp)
        Spacer(Modifier.weight(1f))
        Text("v${com.lumina.tv.BuildConfig.VERSION_NAME}", color = InkSub.copy(alpha = 0.45f), fontSize = LuminaType.Label.fontSize)
    }
}

@Composable
private fun RailItem(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    FocusSurface(
        modifier = Modifier.size(LuminaSize.LoginRailItemSize),
        corner = LuminaRadius.Poster,
        scaleTo = 1.06f,
        onClick = onClick,
    ) { focused ->
        Column(
            Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocusedSoft else Color.Transparent, RoundedCornerShape(LuminaRadius.Poster)),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, contentDescription = label, tint = if (focused) VioletBright else InkSub, modifier = Modifier.size(LuminaSize.IconAction))
            Spacer(Modifier.height(LuminaSpacing.Caption))
            Text(label, color = if (focused) VioletBright else InkSub, fontSize = LuminaType.Body.fontSize)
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
    Column(modifier.padding(horizontal = LuminaSpacing.Inline), verticalArrangement = Arrangement.Center) {
        Text("LUMINA · EMBY", color = VioletBright, fontSize = LuminaType.Label.fontSize, letterSpacing = 3.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(LuminaSpacing.Compact))
        Text("Lumina", color = Ink, fontSize = LuminaType.BrandDisplay.fontSize, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(LuminaSpacing.Inline))
        Text(stringResource(R.string.login_brand), color = InkSub, fontSize = LuminaType.BodyLarge.fontSize)
        Spacer(Modifier.height(LuminaSpacing.Panel))
        Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
            FeaturePill(stringResource(R.string.login_fast_scan))
            FeaturePill(stringResource(R.string.login_auto))
        }
        if (savedServers.isNotEmpty()) {
            Spacer(Modifier.height(LuminaSpacing.LoginSection))
            Text(stringResource(R.string.login_recent), color = InkSub.copy(alpha = 0.9f), fontSize = LuminaType.Title.fontSize)
            Spacer(Modifier.height(LuminaSpacing.Sm))
            Column(verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
                savedServers.sortedByDescending { it.lastUsed }.take(2).forEach { server ->
                    FocusSurface(
                        modifier = Modifier.widthIn(max = LuminaSize.SavedServerMaxWidth).fillMaxWidth().height(LuminaSize.LargeControlHeight),
                        corner = LuminaRadius.SmallCapsule,
                        scaleTo = 1.02f,
                        onClick = { onPickServer(server) },
                    ) { focused ->
                        Row(
                            Modifier.fillMaxSize()
                                .background(if (focused) LuminaColors.SurfaceControlFocusedSoft else LuminaColors.SurfaceControlBackgroundFaint, RoundedCornerShape(LuminaRadius.SmallCapsule))
                                .padding(horizontal = LuminaSpacing.Md),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(LuminaSize.SavedServerAvatarSize).clip(CircleShape)
                                    .background(if (focused) LuminaColors.StateServerBadgeFocused else LuminaColors.SurfaceControlBackgroundEmphasis),
                                contentAlignment = Alignment.Center,
                            ) { Text("L", color = if (focused) VioletBright else InkSub, fontSize = LuminaType.BodySmall.fontSize, fontWeight = FontWeight.Bold) }
                            Spacer(Modifier.width(LuminaSpacing.Compact))
                            Column(Modifier.weight(1f)) {
                                Text(server.name, color = Ink, fontSize = LuminaType.BodySmall.fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    server.url.substringAfter("://").trimEnd('/'),
                                    color = InkSub, fontSize = LuminaType.Label.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(stringResource(R.string.login_fill), color = if (focused) VioletBright else InkSub, fontSize = LuminaType.Body.fontSize)
                        }
                    }
                }
            }
        }
        if (expand) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(LuminaSpacing.Xl))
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
    sessionOnly: Boolean, onSessionOnly: (Boolean) -> Unit,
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
    val shape = RoundedCornerShape(LuminaRadius.PanelLarge)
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
            LoginRequiredField.Host -> context.getString(R.string.login_host_required)
            LoginRequiredField.User -> context.getString(R.string.login_user_required)
            else -> null
        }
        when (missing) {
            LoginRequiredField.Host -> hostFocusRequester.requestTvFocus()
            LoginRequiredField.User -> userFocusRequester.requestTvFocus()
            else -> onLogin()
        }
    }
    Column(
        // M33C 保留 20.dp：阴影/模糊效果参数不属于本单四类；原样保留。
        modifier.shadow(20.dp, shape, clip = false).clip(shape)
            .background(LuminaColors.SurfaceLoginCard)
            .border(LuminaStroke.Thin, if (cardFocused) LuminaColors.BorderLoginCardFocused else LuminaColors.Border, shape)
            .onFocusChanged { cardFocused = it.hasFocus }
            .padding(horizontal = LuminaSpacing.PanelLarge, vertical = LuminaSpacing.Panel)
            .drawWithContent {
                drawContent()
                drawRect(Brush.horizontalGradient(listOf(com.lumina.tv.ui.theme.Accent, com.lumina.tv.ui.theme.Accent2)), size = androidx.compose.ui.geometry.Size(size.width, LuminaStroke.Accent.toPx()))
            },
        verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact),
    ) {
        // 标题 + 扫码
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.login_title), color = Ink, fontSize = LuminaType.PanelTitle.fontSize, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(LuminaSpacing.Caption))
                Text(stringResource(R.string.login_direct_input), color = InkSub, fontSize = LuminaType.Label.fontSize)
            }
            FocusSurface(Modifier.height(LuminaSize.MenuChipHeight), corner = LuminaRadius.ScanAction, scaleTo = 1.04f, onClick = { qrOpen = true }) { focused ->
                Row(
                    Modifier.height(LuminaSize.MenuChipHeight)
                        .background(if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceControlBackgroundSubtle, RoundedCornerShape(LuminaRadius.ScanAction))
                        .padding(horizontal = LuminaSpacing.Content),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.QrCodeScanner, null, tint = if (focused) VioletBright else InkSub, modifier = Modifier.size(LuminaSize.IconSm))
                    Spacer(Modifier.width(LuminaSpacing.Inline))
                    Text(stringResource(R.string.login_qr), color = Ink, fontSize = LuminaType.Body.fontSize)
                }
            }
        }

        pairNotice?.let { notice ->
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(LuminaRadius.Md)).background(LuminaColors.StatePairNoticeBackground)
                    .padding(horizontal = LuminaSpacing.Md, vertical = LuminaSpacing.Sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(notice, color = Ink, fontSize = LuminaType.Label.fontSize, modifier = Modifier.weight(1f), maxLines = 2)
                TextButton(modifier = Modifier.tvFocusTarget(), onClick = onNoticeDismiss) { Text(stringResource(R.string.got_it), color = VioletBright, fontSize = LuminaType.Body.fontSize) }
            }
        }

        if (qrOpen) Dialog(onDismissRequest = { qrOpen = false }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            DisposableEffect(Unit) {
                AppRuntime.pairingEntryVisible(true)
                onDispose { AppRuntime.pairingEntryVisible(false) }
            }
            LaunchedEffect(lifecycle) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    while (true) {
                        AppRuntime.refreshPairingUrl(context)
                        delay(1_000L)
                    }
                }
            }
            BoxWithConstraints(Modifier.fillMaxSize().background(LuminaColors.BackgroundDialogScrim), contentAlignment = Alignment.Center) {
                val panelShape = RoundedCornerShape(LuminaRadius.Xl)
                // M33C 保留 88.dp：二维码可用宽度公式的局部总预留量。
                // M33C 保留 1.dp：二维码尺寸计算的非零下限。
                val qrSize = minOf(LuminaSize.QrCodeMaxSize, (maxWidth - 88.dp).coerceAtLeast(1.dp))
                Column(
                    Modifier.widthIn(max = LuminaSize.CompactDialogWidth).fillMaxWidth().padding(LuminaSpacing.Xl)
                        // M33C 保留 40.dp：扫码弹窗最大高度公式中的视口预留量。
                        // M33C 保留 1.dp：扫码弹窗尺寸计算的非零下限。
                        .heightIn(max = (maxHeight - 40.dp).coerceAtLeast(1.dp))
                        // M33C 保留 20.dp：阴影/模糊效果参数不属于本单四类；原样保留。
                        .shadow(20.dp, panelShape).clip(panelShape)
                        .background(LuminaColors.SurfaceLoginDialog).border(LuminaStroke.Thin, LuminaColors.BorderDialog, panelShape)
                        .verticalScroll(rememberScrollState()).padding(LuminaSpacing.Panel),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact),
                ) {
                    if (pairingUrl.isNotBlank()) {
                        QrCode(pairingUrl, size = qrSize)
                        Text(stringResource(R.string.login_lan), color = Ink, fontSize = LuminaType.Label.fontSize)
                        Text(pairingUrl, color = VioletBright, fontSize = LuminaType.Label.fontSize)
                        Text(stringResource(R.string.login_pair_transport), color = InkSub, fontSize = LuminaType.Label.fontSize)
                        AppRuntime.pairingRefreshNotice?.let { Text(it, color = VioletBright, fontSize = LuminaType.Label.fontSize) }
                        TextButton(modifier = Modifier.tvFocusTarget(), onClick = {
                            clipboard.setText(AnnotatedString(pairingUrl))
                            android.widget.Toast.makeText(context, context.getString(R.string.login_copied_trusted), android.widget.Toast.LENGTH_SHORT).show()
                        }) { Text(stringResource(R.string.login_copy), color = VioletBright) }
                    } else {
                        Text(AppRuntime.pairingError ?: stringResource(R.string.login_fetching), color = InkSub, fontSize = LuminaType.Label.fontSize)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Md)) {
                        TextButton(modifier = Modifier.tvFocusTarget(), onClick = onRefreshQr) {
                            Text(if (pairingUrl.isNotBlank()) stringResource(R.string.login_refresh) else stringResource(R.string.retry), color = VioletBright)
                        }
                        TextButton(modifier = Modifier.tvFocusTarget(), onClick = {
                            qrOpen = false
                            focusManualHost = true
                        }) { Text(stringResource(R.string.login_manual), color = Ink) }
                    }
                }
            }
        }

        Text(stringResource(R.string.login_transport_links), color = InkSub, fontSize = LuminaType.Label.fontSize)
        if (scheme == "http") Text(stringResource(R.string.login_http_label), color = VioletBright, fontSize = LuminaType.Label.fontSize)
        // 协议
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
            Text(stringResource(R.string.login_scheme), color = InkSub, fontSize = LuminaType.Label.fontSize)
            listOf("http", "https").forEach { candidate ->
                FocusSurface(Modifier.width(LuminaSize.SchemeChipWidth).height(LuminaSize.ChipHeight), corner = LuminaRadius.CompactCapsule, scaleTo = 1.03f, onClick = { onScheme(candidate) }) { focused ->
                    Box(
                        Modifier.fillMaxSize().background(
                            when {
                                scheme == candidate -> LuminaColors.StateLoginSchemeSelected
                                focused -> LuminaColors.SurfaceControlFocused
                                else -> LuminaColors.SurfaceControlBackgroundSubtle
                            },
                            RoundedCornerShape(LuminaRadius.CompactCapsule),
                        ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(candidate, color = if (scheme == candidate) Color.White else InkSub, fontSize = LuminaType.Label.fontSize, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Compact)) {
            GlassField(host, { localError = null; hostBad = false; onHost(it) }, stringResource(R.string.login_host), Modifier.weight(1f), ImeAction.Next, focusRequester = hostFocusRequester, isError = hostBad)
            GlassField(port, onPort, stringResource(R.string.login_port), Modifier.width(LuminaSize.PortFieldWidth), ImeAction.Next, keyboardType = KeyboardType.Number)
        }
        GlassField(user, { localError = null; userBad = false; onUser(it) }, stringResource(R.string.login_user), Modifier.fillMaxWidth(), ImeAction.Next, focusRequester = userFocusRequester, isError = userBad)
        GlassField(pass, { localError = null; passBad = false; onPass(it) }, stringResource(R.string.login_password), Modifier.fillMaxWidth(), ImeAction.Done, password = true, onDone = { validateAndSubmit() }, focusRequester = passFocus, isError = passBad)

        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.Checkbox(
                checked = sessionOnly, onCheckedChange = { if (!busy) onSessionOnly(it) },
                enabled = !busy, modifier = Modifier.tvFocusTarget(),
            )
            Text(stringResource(R.string.login_session_only), color = Ink, fontSize = LuminaType.Label.fontSize)
        }
        if (sessionOnly) Text(stringResource(R.string.login_session_only_detail), color = InkSub, fontSize = LuminaType.Label.fontSize)
        Spacer(Modifier.height(LuminaSpacing.Xxs))
        FocusSurface(
            Modifier.fillMaxWidth().height(LuminaSize.LoginButtonHeight).focusRequester(loginFocusRequester),
            corner = LuminaRadius.LoginAction,
            scaleTo = 1.02f,
            onClick = { validateAndSubmit() },
        ) { focused ->
            Box(
                // M33C 保留 18.dp：阴影/模糊效果参数不属于本单四类；原样保留。
                // M33C 保留 0.dp：阴影/模糊效果参数不属于本单四类；原样保留。
                Modifier.fillMaxSize().shadow(if (focused) 18.dp else 0.dp, RoundedCornerShape(LuminaRadius.LoginAction), ambientColor = com.lumina.tv.ui.theme.Accent.copy(alpha = 0.45f), spotColor = com.lumina.tv.ui.theme.Accent.copy(alpha = 0.45f)).background(
                    Brush.horizontalGradient(
                        if (focused) listOf(LuminaColors.StateLoginButtonFocusedStart, LuminaColors.StateLoginButtonFocusedEnd)
                        else listOf(LuminaColors.AccentLoginButtonStart, LuminaColors.AccentLoginButtonEnd)
                    ),
                    RoundedCornerShape(LuminaRadius.LoginAction),
                ),
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(LuminaSize.SpinnerSm), color = Color.White, strokeWidth = LuminaStroke.Thick)
                        Spacer(Modifier.width(LuminaSpacing.Compact))
                        Text(if (probing) stringResource(R.string.login_probing) else stringResource(R.string.login_progress), color = Color.White, fontSize = LuminaType.BodySmall.fontSize)
                    }
                } else {
                    Text(stringResource(R.string.login_submit), color = Color.White, fontSize = LuminaType.Body.fontSize, fontWeight = FontWeight.Bold)
                }
            }
        }

        Box(Modifier.fillMaxWidth().height(LuminaSize.LoginErrorHeight), contentAlignment = Alignment.CenterStart) {
            val shown = localError ?: error
            if (shown != null) {
                Text(shown, color = LuminaColors.TextLoginError, fontSize = LuminaType.Label.fontSize, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(LuminaSpacing.Sm)) {
            FocusSurface(Modifier.weight(1f).height(LuminaSize.ChipHeight), corner = LuminaRadius.CompactCapsule, onClick = onScan) { focused ->
                Row(
                    Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceSubtle, RoundedCornerShape(LuminaRadius.CompactCapsule)),
                    horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Filled.QrCodeScanner, null, tint = if (focused) VioletBright else InkSub, modifier = Modifier.size(LuminaSize.IconCompact))
                    Spacer(Modifier.width(LuminaSpacing.Inline))
                    Text(stringResource(R.string.login_scan), color = Ink, fontSize = LuminaType.Body.fontSize)
                }
            }
            FocusSurface(Modifier.width(LuminaSize.ButtonWidth).height(LuminaSize.ChipHeight), corner = LuminaRadius.CompactCapsule, onClick = onHelp) { focused ->
                Box(
                    Modifier.fillMaxSize().background(if (focused) LuminaColors.SurfaceControlFocused else LuminaColors.SurfaceSubtle, RoundedCornerShape(LuminaRadius.CompactCapsule)),
                    contentAlignment = Alignment.Center,
                ) { Text(stringResource(R.string.help), color = if (focused) VioletBright else InkSub, fontSize = LuminaType.Body.fontSize) }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = LuminaSpacing.Xxs), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.login_version, com.lumina.tv.BuildConfig.VERSION_NAME), color = InkSub.copy(alpha = 0.55f), fontSize = LuminaType.Label.fontSize)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(LuminaSize.StatusDotSize).background(if (pairingUrl.isNotBlank()) LuminaColors.StateSuccess else LuminaColors.StateInactive, CircleShape))
            Spacer(Modifier.width(LuminaSpacing.InlineTight))
            Text(
                if (pairingUrl.isNotBlank()) stringResource(R.string.login_ready) else stringResource(R.string.login_not_ready),
                color = InkSub.copy(alpha = 0.55f), fontSize = LuminaType.Label.fontSize,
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
        placeholder = { Text(label, color = InkSub.copy(alpha = 0.72f), fontSize = LuminaType.BodySmall.fontSize) },
        visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = action),
        keyboardActions = KeyboardActions(onDone = { onDone?.invoke() }),
        shape = RoundedCornerShape(LuminaRadius.Card),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ink, unfocusedTextColor = Ink,
            focusedBorderColor = if (isError) LuminaColors.StateFieldError else VioletBright,
            unfocusedBorderColor = if (isError) LuminaColors.StateFieldError.copy(alpha = 0.7f) else LuminaColors.BorderField,
            cursorColor = VioletBright,
            focusedContainerColor = LuminaColors.SurfaceControlBackgroundEmphasis, unfocusedContainerColor = LuminaColors.SurfaceControlBackgroundSubtle,
        ),
        modifier = modifier.height(LuminaSize.LargeControlHeight)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .onFocusChanged { focused = it.isFocused },
    )
}

@Composable
private fun FeaturePill(text: String) {
    Row(
        Modifier.clip(CircleShape).background(LuminaColors.SurfaceControlBackgroundSubtle).padding(horizontal = LuminaSpacing.Compact, vertical = LuminaSpacing.Inline),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(LuminaSize.StatusDotSize).background(Violet, CircleShape))
        Spacer(Modifier.width(LuminaSpacing.InlineTight))
        Text(text, color = InkSub, fontSize = LuminaType.Label.fontSize)
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
