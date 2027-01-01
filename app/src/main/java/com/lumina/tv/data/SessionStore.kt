package com.lumina.tv.data

import android.content.SharedPreferences
import com.lumina.tv.diag.PageLog
import org.json.JSONObject
import java.security.MessageDigest
import java.util.UUID

internal enum class SessionCommitResult {
    NOT_COMMITTED, COMMITTED_PENDING_CLEANUP, COMMITTED;

    val committed: Boolean get() = this != NOT_COMMITTED
}

/** A session is one record. Legacy fields are migration inputs, never independent new writes. */
internal class SessionStore(
    private val sp: SharedPreferences,
    private val encrypt: (String) -> String? = SecureStore::encrypt,
    private val decrypt: (String) -> String? = SecureStore::decrypt,
    private val legacy: (String) -> String? = { SecureStore.get(it) ?: sp.getString(it, null) },
    private val log: (String) -> Unit = PageLog::add,
    private val keystoreReliable: () -> Boolean = { !sp.getBoolean(KEYSTORE_UNRELIABLE, false) },
) {
    @Volatile var lastError: String? = null
        private set

    private var cleanupPending = false

    /** A separately verified atomic login transaction has replaced the complete record. */
    internal fun recordReplaced() {
        cleanupPending = false
        lastError = null
    }

    fun hasRecord(): Boolean = sp.contains(KEY) || sp.contains(CHECKSUM)

    @Synchronized
    fun read(migrate: Boolean = true): Session? = runCatching {
        if (hasRecord()) {
            val stored = sp.getString(KEY, null) ?: return null
            val json = when {
                stored.startsWith("enc:") -> sp.getString(FALLBACK, null)
                    ?: runCatching { decrypt(stored.removePrefix("enc:")) }.getOrNull()
                stored.startsWith("plain:") -> stored.removePrefix("plain:")
                else -> stored.takeUnless { it == "none" } // Raw legacy JSON; keep the logout tombstone final.
            } ?: return null
            if (checksum(json) != sp.getString(CHECKSUM, null)) return null
            val item = JSONObject(json)
            if (item.getInt("version") != 2 || item.getString("generation").isBlank()) return null
            val session = Session(item.getString("baseUrl"), item.getString("token"), item.getString("userId"),
                item.getString("userName"), item.getString("serverName"))
            if (!complete(session)) return null
            if (migrate && keystoreReliable()) {
                if (!stored.startsWith("enc:")) {
                    write(session)
                } else if (cleanupPending || hasLegacyFields() || sp.contains(FALLBACK)) {
                    // A backup left by the first commit is the durable retry marker.
                    val verified = runCatching { decrypt(stored.removePrefix("enc:")) == json }.getOrDefault(false)
                    if (verified) finishCleanup() else write(session)
                }
            }
            return session
        }
        val session = Session(legacy("base_url").orEmpty(), legacy("token").orEmpty(),
            legacy("user_id").orEmpty(), legacy("user_name").orEmpty(), legacy("server_name") ?: "Emby")
        if (!complete(session)) return null
        // An encryption/commit failure keeps the legacy record readable and leaves it for retry.
        if (migrate) write(session)
        session
    }.onFailure { failed("read", it) }.getOrNull()

    @Synchronized
    fun save(session: Session, retainFallback: Boolean = false): Boolean =
        saveResult(session, retainFallback).committed

    @Synchronized
    fun saveResult(session: Session, retainFallback: Boolean = false): SessionCommitResult {
        require(complete(session)) { "Incomplete session" }
        return write(session, retainFallback)
    }

    private fun write(session: Session, retainFallback: Boolean = false): SessionCommitResult {
        var result = SessionCommitResult.NOT_COMMITTED
        return try {
            val json = encode(session)
            val ciphertext = if (keystoreReliable()) encryptCredential(KEY, json, encrypt, log) else null
            // Both modes commit the complete identity and checksum together. Disk failures never trigger fallback.
            val stored = if (ciphertext != null) "enc:$ciphertext" else "plain:$json"
            val edit = sp.edit().putString(KEY, stored).putString(CHECKSUM, checksum(json))
            if (!keystoreReliable()) edit.putBoolean(KEYSTORE_UNRELIABLE, true)
            edit.remove(DRAFT_URL).remove(DRAFT_USER).remove(DRAFT_NAME)
            if (ciphertext != null) edit.putString(FALLBACK, json) else edit.remove(FALLBACK)
            if (ciphertext == null || sp.contains(CREDENTIAL_FALLBACK_FLAG)) {
                edit.putBoolean(CREDENTIAL_FALLBACK_FLAG, ciphertext == null || sp.contains(SAVED_SERVERS_FALLBACK))
            }
            if (ciphertext == null && hasLegacyFields()) removeLegacy(edit)
            val previous = sessionFields()
            val committed = edit.commit()
            if (committed) result = SessionCommitResult.COMMITTED_PENDING_CLEANUP
            log("secret stage=${if (ciphertext != null) "encryptedCommit" else "fallbackCommit"} key=$KEY result=$committed")
            if (!committed) {
                restoreFailedPublication(previous)
                failed("write", IllegalStateException("Session commit failed"))
                return SessionCommitResult.NOT_COMMITTED
            }
            if (ciphertext != null) {
                val roundTrip = runCatching {
                    sp.getString(KEY, null)?.takeIf { it.startsWith("enc:") }?.removePrefix("enc:")?.let(decrypt)
                }.getOrNull()
                log("secret stage=verify key=$KEY result=${roundTrip == json}")
                if (roundTrip != json) {
                    val fallback = sp.edit().putString(KEY, "plain:$json").putString(CHECKSUM, checksum(json))
                        .putBoolean(CREDENTIAL_FALLBACK_FLAG, true).remove(FALLBACK)
                    removeLegacy(fallback)
                    val saved = fallback.commit()
                    log("secret stage=fallbackCommit key=$KEY result=$saved")
                    if (!saved) {
                        // The first commit already saved this identity with a same-generation backup.
                        return pendingCleanup()
                    }
                    cleanupPending = false
                    lastError = null
                    return SessionCommitResult.COMMITTED
                }
                if (retainFallback) {
                    lastError = null
                    return SessionCommitResult.COMMITTED_PENDING_CLEANUP
                }
                return finishCleanup()
            }
            cleanupPending = false
            lastError = null
            SessionCommitResult.COMMITTED
        } catch (e: Exception) {
            if (result.committed) pendingCleanup() else {
                failed("write", e)
                result
            }
        }
    }

    private fun finishCleanup(): SessionCommitResult = try {
        val cleanup = sp.edit()
        removeVerifiedBackup(cleanup)
        cleanup.putBoolean(CREDENTIAL_FALLBACK_FLAG, sp.contains(SAVED_SERVERS_FALLBACK))
        val removed = cleanup.commit()
        log("secret stage=removeLegacy key=$KEY result=$removed")
        if (!removed) pendingCleanup() else {
            cleanupPending = false
            lastError = null
            SessionCommitResult.COMMITTED
        }
    } catch (_: Exception) {
        pendingCleanup()
    }

    private fun pendingCleanup(): SessionCommitResult {
        cleanupPending = true
        lastError = "登录会话已保存，旧凭据清理待重试。"
        return SessionCommitResult.COMMITTED_PENDING_CLEANUP
    }

    private fun sessionFields(): Map<String, Any?> = buildMap {
        val strings = listOf(KEY, CHECKSUM, FALLBACK, DRAFT_URL, DRAFT_USER, DRAFT_NAME) +
            LEGACY_KEYS + LEGACY_KEYS.map { SecureStore.PREFIX + it }
        for (key in strings) put(key, sp.getString(key, null))
        for (key in listOf(CREDENTIAL_FALLBACK_FLAG, KEYSTORE_UNRELIABLE)) {
            put(key, if (sp.contains(key)) sp.getBoolean(key, false) else null)
        }
    }

    private fun restoreFailedPublication(previous: Map<String, Any?>) {
        // A later unrelated preferences write must not persist a failed in-memory publication.
        val current = sessionFields()
        val changed = previous.keys.filter { current[it] != previous[it] }
        if (changed.isEmpty()) return
        val restore = sp.edit()
        for (key in changed) when (val value = previous[key]) {
            is String -> restore.putString(key, value)
            is Boolean -> restore.putBoolean(key, value)
            null -> restore.remove(key)
        }
        restore.commit()
    }

    @Synchronized
    fun clear(): Boolean = runCatching {
        val edit = sp.edit().putString(KEY, "none").remove(CHECKSUM).remove(FALLBACK)
        removeLegacy(edit)
        if (sp.contains(CREDENTIAL_FALLBACK_FLAG)) {
            edit.putBoolean(CREDENTIAL_FALLBACK_FLAG, sp.contains(SAVED_SERVERS_FALLBACK))
        }
        edit.remove(DRAFT_URL).remove(DRAFT_USER).remove(DRAFT_NAME)
        val cleared = edit.commit()
        log("secret stage=clear key=$KEY result=$cleared")
        if (!cleared) {
            failed("clear", IllegalStateException("Session clear failed"))
            return false
        }
        cleanupPending = false
        lastError = null
        true
    }.onFailure { failed("clear", it) }.getOrDefault(false)

    private fun removeLegacy(edit: SharedPreferences.Editor) {
        LEGACY_KEYS.forEach { edit.remove(it).remove(SecureStore.PREFIX + it) }
    }

    internal fun removeVerifiedBackup(edit: SharedPreferences.Editor) {
        removeLegacy(edit)
        edit.remove(FALLBACK)
    }

    /** Used by a failed manual retry to restore both credential records in one durable commit. */
    internal fun stageFallback(edit: SharedPreferences.Editor, session: Session) {
        val json = encode(session)
        edit.putString(KEY, "plain:$json").putString(CHECKSUM, checksum(json)).remove(FALLBACK)
        removeLegacy(edit)
    }

    internal fun encode(session: Session): String = JSONObject().put("version", 2).put("generation", UUID.randomUUID().toString())
        .put("baseUrl", session.baseUrl).put("token", session.token).put("userId", session.userId)
        .put("userName", session.userName).put("serverName", session.serverName).toString()

    private fun hasLegacyFields(): Boolean = LEGACY_KEYS.any { sp.contains(it) || sp.contains(SecureStore.PREFIX + it) }

    private fun failed(operation: String, error: Throwable) {
        lastError = "无法保存登录凭据，请检查设备存储后重试。"
        runCatching { log("sessionStore op=$operation failed=${error.javaClass.simpleName}") }
    }

    companion object {
        internal const val KEY = "session_v2"
        internal const val CHECKSUM = "session_v2_checksum"
        internal const val FALLBACK = "fallback_plain_session_v2"
        internal const val DRAFT_URL = "login_base_url"
        internal const val DRAFT_USER = "login_user_name"
        internal const val DRAFT_NAME = "login_server_name"
        internal val LEGACY_KEYS = listOf("base_url", "token", "user_id", "user_name", "server_name")

        fun complete(session: Session): Boolean = canonicalServerKey(session.baseUrl) != null &&
            session.token.isNotBlank() && session.userId.isNotBlank()

        internal fun checksum(json: String): String = MessageDigest.getInstance("SHA-256")
            .digest(json.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
