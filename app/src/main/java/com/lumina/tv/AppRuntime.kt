package com.lumina.tv

import android.content.Context
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.BifMemoryBudget
import com.lumina.tv.data.isLowMemoryDevice
import com.lumina.tv.data.PreparedLogin
import com.lumina.tv.data.Prefs
import com.lumina.tv.data.ProgressQueue
import com.lumina.tv.data.SecureStore
import com.lumina.tv.data.Session
import com.lumina.tv.data.canonicalServerKey
import com.lumina.tv.data.identityScope
import com.lumina.tv.pair.PairConfig
import com.lumina.tv.pair.PairingAdvertisement
import com.lumina.tv.pair.PairingEndpoint
import com.lumina.tv.pair.PairingServer
import com.lumina.tv.pair.PairRequestState
import com.lumina.tv.pair.PairRequestTicket
import com.lumina.tv.pair.refreshPairingAdvertisement
import com.lumina.tv.diag.PageLog
import com.lumina.tv.player.erika.ErikaRuntime
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64

/** 全局运行时：给 UI 与内置配对服务共享的薄状态层。 */
object AppRuntime {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var applicationContext: Context? = null
    @Volatile var prefs: Prefs? = null
    var client by mutableStateOf<EmbyClient?>(null)
    @Volatile var session: Session? = null
        set(value) {
            field = value
            activeSessionSummary = value?.let { SessionSummary(it.serverName, identityScope(it.baseUrl, it.userId)) }
        }

    // Display-only changes must not replace the authentication snapshot used by in-flight work.
    internal data class SessionSummary(val serverName: String, val accountScope: String?)
    private var activeSessionSummary by mutableStateOf<SessionSummary?>(null)
    internal val sessionSummary: SessionSummary? get() = activeSessionSummary
    val serverDisplayName: String? get() = sessionSummary?.serverName

    var pairing: PairingServer? = null

    /** 配对地址必须走 Compose 状态：配对服务是异步启动的，普通 var 不会触发重组，二维码会一直是空白。 */
    var pairingUrl by mutableStateOf("")
    var pairingError by mutableStateOf<String?>(null)
    var pairingRefreshNotice by mutableStateOf<String?>(null)
        private set
    var pairingStatus by mutableStateOf("")

    var screenLabel: String = "登录"
        set(value) {
            if (field != value) PageLog.add(value)
            field = value
        }
    internal val playbackContext = ActivePlaybackContext()
    val nowPlaying: String get() = playbackContext.snapshot.title
    val currentVideoRange: String get() = playbackContext.snapshot.range
    val playingItemId: String get() = playbackContext.snapshot.itemId
    val activePlayerEngine: String get() = playbackContext.snapshot.engine

    internal var phoneSeek: ((delta: Long, execute: Boolean) -> Boolean)? = null
    var onRemoteKey: ((String) -> Unit)? = null
    var onSearch: ((String) -> Unit)? = null
    var onPairConfig: ((String, String, String) -> Boolean)? = null
    internal var onPairRequest: ((PairRequestTicket, PairConfig) -> Boolean)? = null

    internal fun resolvePairRequest(ticket: PairRequestTicket, state: PairRequestState, commit: () -> Unit = {}): Boolean =
        pairing?.resolvePending(ticket, state, commit) == true

    internal fun pairRequestIsPending(ticket: PairRequestTicket): Boolean = pairing?.isPending(ticket) == true

    private val pairingSessions = com.lumina.tv.pair.PairingSessions { SystemClock.elapsedRealtime() }
    private var pairingExpiryJob: kotlinx.coroutines.Job? = null
    private val pairingMutex = Mutex()
    private val accountWrites = SerialAccountWrites()

    internal suspend fun <T : Any> writeAccount(
        accept: () -> Boolean = { true },
        persist: () -> T,
        publish: (T) -> Unit = {},
    ): T? = accountWrites.run(accept, persist, publish)

    internal data class LoginSave(val serverSaved: Boolean)

    internal suspend fun commitLogin(
        value: Session,
        note: String?,
        paired: Boolean,
        ticket: PairRequestTicket?,
        prepared: PreparedLogin,
        current: () -> Boolean,
    ): LoginSave? {
        val owner = session
        var pairCompletion: ((PairRequestState) -> Unit)? = null
        try {
            return writeAccount(
                accept = {
                    current() && session === owner &&
                        (ticket == null || pairing?.reservePendingCommit(ticket)?.also { pairCompletion = it } != null)
                },
                persist = {
                    check(prepared.session == value && prefs?.commitPreparedLogin(prepared) == true) {
                        applicationContext?.getString(com.lumina.tv.R.string.login_storage_failed).orEmpty()
                    }
                    if (paired && prepared.mode != com.lumina.tv.data.LoginStorageMode.SESSION_ONLY) {
                        runCatching { prefs?.serverNote = note?.ifBlank { null } }
                    }
                    removePreviousHomeDisk(value)
                    LoginSave(serverSaved = true)
                },
                publish = {
                    activateSession(value, diskAlreadyHandled = true)
                    pairCompletion?.invoke(PairRequestState.Confirmed)
                    pairCompletion = null
                    if (ticket == null && paired) updatePairingStatus("登录成功，电视已连接")
                },
            )
        } finally {
            pairCompletion?.invoke(PairRequestState.Failed)
        }
    }
    private var pairingListenerGeneration = 0L
    private val pairingRandom by lazy { SecureRandom() }

    private fun issuePairingToken(): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(24).also(pairingRandom::nextBytes))

    fun updatePairingStatus(message: String) {
        pairingStatus = message.take(240)
    }

    @Synchronized
    fun consumePairingToken(token: String): Boolean {
        if (!validatePairingAccess(token)) return false
        pairingSessions.offer(null)
        return true
    }

    fun validatePairingAccess(token: String): Boolean =
        pairingSessions.pairingExpiry(token) != null

    @Synchronized
    fun init(context: Context) {
        applicationContext = context.applicationContext
        if (prefs == null) {
            SecureStore.init(context.applicationContext)
            prefs = Prefs(context.applicationContext)
            val app = context.applicationContext
            appScope.launch {
                runCatching {
                    val engine = prefs?.playerEngine ?: return@launch
                    ErikaRuntime.prewarm(engine, app.applicationInfo.nativeLibraryDir)
                }
            }
        }
    }

    @Synchronized
    fun restore(): Session? {
        val p = prefs ?: return null
        val s = p.readSession() ?: run {
            activeSessionSummary = SessionSummary(p.serverNameWithoutSession(), null)
            return null
        }
        activateSession(s)
        return s
    }

    @Synchronized
    fun applySession(s: Session) {
        persistSession(s)
        activateSession(s)
    }

    private fun persistSession(s: Session) {
        require(com.lumina.tv.data.SessionStore.complete(s)) { "Incomplete session" }
        check(prefs?.saveSessionResult(s)?.committed != false) { "无法保存登录会话，请检查设备存储后重试" }
    }

    private fun removePreviousHomeDisk(s: Session?) {
        val previous = session ?: return
        if (s == null || sessionSummary?.accountScope != identityScope(s.baseUrl, s.userId)) {
            applicationContext?.let { com.lumina.tv.data.LibraryCache.removeHomeDisk(it, previous.baseUrl, previous.userId) }
        }
    }

    private fun activateSession(s: Session, diskAlreadyHandled: Boolean = false) {
        val previous = session
        val accountScope = identityScope(s.baseUrl, s.userId)
        pairingSessions.account(accountScope)
        schedulePairingExpiry()
        val identityChanged = previous != null && sessionSummary?.accountScope != accountScope
        if (identityChanged) {
            if (!diskAlreadyHandled) removePreviousHomeDisk(s)
            com.lumina.tv.data.LibraryCache.clear()
        }
        // Switching identities seals the old outbox; only explicit logout discards its pending reports.
        client?.close()
        client = EmbyClient(
            baseUrl = s.baseUrl,
            token = s.token,
            userId = s.userId,
            deviceId = prefs?.deviceId ?: "lumina-tv",
            userName = s.userName,
            serverName = s.serverName,
            progressQueue = applicationContext?.let { ProgressQueue(it, s.baseUrl, s.userId) },
            bifBudget = BifMemoryBudget.forDevice(Runtime.getRuntime().maxMemory(), applicationContext?.isLowMemoryDevice() ?: true),
        )
        session = s
    }

    /** Persist first, then publish only metadata belonging to the exact session that opened the editor. */
    @Synchronized
    fun renameSavedServer(url: String, name: String, expectedSession: Session? = session): Boolean {
        if (session !== expectedSession) return false
        val p = prefs ?: return false
        val expectedClient = client
        val persistedBefore = p.readSession()
        if (expectedSession != null && (persistedBefore == null ||
                persistedBefore.copy(serverName = expectedSession.serverName) != expectedSession)) return false
        if (!p.renameSavedServer(url, name, expectedSession = persistedBefore)) return false
        val persistedAfter = p.readSession()
        if (session !== expectedSession || client !== expectedClient) return false
        if (expectedSession != null && persistedBefore != null && persistedAfter != null &&
            canonicalServerKey(url) == canonicalServerKey(expectedSession.baseUrl) &&
            persistedAfter.copy(serverName = persistedBefore.serverName) == persistedBefore) {
            activeSessionSummary = sessionSummary?.copy(serverName = persistedAfter.serverName)
        }
        return true
    }

    enum class ServerSwitchResult { SWITCHED, MISSING_CREDENTIALS, STORAGE_FAILED }

    fun switchToServer(url: String): Boolean = switchToServerResult(url) == ServerSwitchResult.SWITCHED

    @Synchronized
    fun switchToServerResult(url: String): ServerSwitchResult =
        persistSwitch(url).also { it.session?.let { value -> activateSession(value) } }.result

    internal suspend fun switchServerOnIo(url: String, owner: Session?, current: () -> Boolean = { true }): ServerSwitchResult? =
        writeAccount(
            accept = { session === owner && current() },
            persist = { persistSwitch(url).also { it.session?.let(::removePreviousHomeDisk) } },
            publish = { it.session?.let { value -> activateSession(value, diskAlreadyHandled = true) } },
        )?.result

    private data class PersistedSwitch(val result: ServerSwitchResult, val session: Session? = null)

    private fun persistSwitch(url: String): PersistedSwitch {
        val p = prefs ?: return PersistedSwitch(ServerSwitchResult.STORAGE_FAILED)
        val serverKey = canonicalServerKey(url) ?: return PersistedSwitch(ServerSwitchResult.MISSING_CREDENTIALS)
        val saved = p.savedServerList().firstOrNull {
            canonicalServerKey(it.url) == serverKey
        } ?: return PersistedSwitch(ServerSwitchResult.MISSING_CREDENTIALS)
        val switched = Session(
            baseUrl = saved.url,
            token = saved.token,
            userId = saved.userId,
            userName = saved.userName,
            serverName = saved.name,
        )
        if (!com.lumina.tv.data.SessionStore.complete(switched)) return PersistedSwitch(ServerSwitchResult.MISSING_CREDENTIALS)
        if (!p.saveSessionResult(switched).committed) return PersistedSwitch(ServerSwitchResult.STORAGE_FAILED)
        runCatching { p.upsertServer(saved) }
        return PersistedSwitch(ServerSwitchResult.SWITCHED, switched)
    }

    @Synchronized
    fun logout(): Boolean {
        if (prefs?.clearSession() == false) return false
        removePreviousHomeDisk(null)
        publishLogout()
        return true
    }

    internal suspend fun logoutOnIo(owner: Session?, current: () -> Boolean): Boolean =
        writeAccount(
            accept = { session === owner && current() },
            persist = { (prefs?.clearSession() != false).also { if (it) removePreviousHomeDisk(null) } },
            publish = { if (it) publishLogout() },
        ) == true

    private fun publishLogout() {
        pairingSessions.revoke()
        pairingSessions.account(null)
        pairingUrl = ""
        schedulePairingExpiry()
        client?.clearPendingProgress()
        client?.close()
        com.lumina.tv.data.LibraryCache.clear()
        client = null
        session = null
    }

    suspend fun startPairing(context: Context) = refreshPairingUrl(context)

    fun pairingForeground(value: Boolean) {
        pairingSessions.foreground(value)
        if (!value) pairingUrl = ""
        schedulePairingExpiry()
    }

    fun pairingEntryVisible(value: Boolean) {
        pairingSessions.entry(value)
        if (!value) pairingUrl = ""
        schedulePairingExpiry()
    }

    private fun schedulePairingExpiry() {
        if (pairing == null && pairingSessions.nextExpiry() == null) return
        appScope.launch(Dispatchers.Main.immediate) {
            pairingExpiryJob?.cancel()
            pairingExpiryJob = appScope.launch(Dispatchers.Main.immediate) {
                val expiresAt = pairingSessions.nextExpiry()
                if (expiresAt != null) kotlinx.coroutines.delay((expiresAt - SystemClock.elapsedRealtime()).coerceAtLeast(1L))
                pairingMutex.withLock {
                    if (pairingSessions.nextExpiry() == null) {
                        pairingUrl = ""
                        val server = pairing
                        pairing = null
                        withContext(NonCancellable + Dispatchers.IO) { runCatching { server?.stop() } }
                    } else schedulePairingExpiry()
                }
            }
        }
    }

    private fun bindPairingServer() = PairingServer.start(
            stateProvider = { stateJson() },
            onConfig = { token, server, user, pass ->
                if (consumePairingToken(token)) onPairConfig?.invoke(server, user, pass) == true else false
            },
            onPairRequest = { ticket, config -> onPairRequest?.invoke(ticket, config) == true },
            pairingExpiresAt = { token ->
                pairingSessions.pairingExpiry(token)
            },
            authorize = { token -> validatePairingAccess(token) },
            remoteExpiresAt = { token -> pairingSessions.remoteExpiry(token) },
            remotePermit = { token -> pairingSessions.remotePermit(token) },
            phoneSeek = { delta, execute -> phoneSeek?.invoke(delta, execute) == true },
            onRemote = { action -> onRemoteKey?.invoke(action) },
            onSearch = { keyword -> onSearch?.invoke(keyword) },
    )

    suspend fun refreshPairingUrl(context: Context, force: Boolean = false) = withContext(Dispatchers.Main.immediate) {
        pairingMutex.withLock {
            if (!pairingSessions.canAdvertise()) return@withLock
            val ip = withContext(Dispatchers.IO) { PairingServer.localIp(context.applicationContext) }
            if (!pairingSessions.canAdvertise()) return@withLock
            val existing = pairing
            if (existing?.isAlive != true && (ip != null || force)) {
                // If the dialog closes during bind, retain ownership of the listener we opened.
                withContext(NonCancellable) {
                    pairing = withContext(Dispatchers.IO) {
                        runCatching { existing?.stop() }
                        bindPairingServer()
                    }
                    pairingListenerGeneration++
                }
            }
            val server = pairing?.takeIf { it.isAlive }
            val endpoint = if (ip != null && server != null) PairingEndpoint(ip, server.listeningPort, pairingListenerGeneration) else null
            val previous = pairingSessions.advertisement()
            val now = SystemClock.elapsedRealtime()
            val next = refreshPairingAdvertisement(previous, endpoint, now, force, ::issuePairingToken)
            if (previous !== next) {
                pairingSessions.offer(next)
                pairingUrl = next?.url.orEmpty()
                pairingRefreshNotice = when {
                    next == null -> null
                    force -> "配对码已刷新"
                    previous != null && previous.endpoint != next.endpoint -> "局域网地址已变化，配对码已换新"
                    previous != null && now >= previous.expiresAt -> "配对码已到期，已自动换新"
                    else -> null
                }
            }
            pairingError = when {
                ip == null -> "未连接到局域网"
                server == null -> "无法启动配对服务（端口被占用）"
                else -> null
            }
            schedulePairingExpiry()
        }
    }

    suspend fun stopPairing() = withContext(Dispatchers.Main.immediate) {
        pairingMutex.withLock {
            val server = pairing
            pairing = null
            pairingSessions.revoke()
            pairingUrl = ""
            pairingRefreshNotice = null
            pairingError = "配对服务未启动"
            withContext(NonCancellable + Dispatchers.IO) { runCatching { server?.stop() } }
        }
        Unit
    }

    fun stateJson(): String = JSONObject()
        .put("screen", screenLabel)
        .put("playing", nowPlaying.isNotBlank())
        .toString()
}

/** An outgoing composition cannot mutate or clear the next episode's active context. No history here. */
internal class ActivePlaybackContext {
    data class Snapshot(val itemId: String = "", val title: String = "", val engine: String = "unknown", val range: String = "unknown")
    @Volatile var snapshot = Snapshot()
        private set
    private var owner: Any? = null
    @Synchronized fun begin(token: Any, itemId: String, title: String) {
        owner = token
        snapshot = Snapshot(itemId, title)
    }
    @Synchronized fun update(token: Any, engine: String? = null, range: String? = null) {
        if (owner !== token) return
        snapshot = snapshot.copy(engine = engine ?: snapshot.engine, range = range ?: snapshot.range)
    }
    @Synchronized fun end(token: Any) {
        if (owner !== token) return
        owner = null
        snapshot = Snapshot()
    }
}
