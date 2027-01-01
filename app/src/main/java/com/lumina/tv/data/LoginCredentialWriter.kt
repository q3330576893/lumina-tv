package com.lumina.tv.data

import android.content.SharedPreferences

internal enum class LoginStorageMode { ENCRYPTED, COMPATIBLE, SESSION_ONLY }

internal class PreparedLogin internal constructor(
    val session: Session,
    val mode: LoginStorageMode,
    internal val json: String,
    internal val servers: String,
    internal val sessionCipher: String?,
    internal val serversCipher: String?,
    internal val previous: Map<String, Any?>,
) {
    internal val encrypted: Boolean get() = sessionCipher != null && serversCipher != null
}

/** New identities only. Migration/re-encryption keep their existing last-readable-copy protocol. */
internal class LoginCredentialWriter(
    private val sp: SharedPreferences,
    private val sessions: SessionStore,
    private val encrypt: (String) -> String?,
    private val decrypt: (String) -> String?,
    private val reliable: () -> Boolean,
    private val log: (String) -> Unit,
) {
    /** Null means consent is needed. Preparation performs no preference writes. */
    fun prepare(session: Session, servers: String, mode: LoginStorageMode): PreparedLogin? {
        require(SessionStore.complete(session))
        if (mode == LoginStorageMode.SESSION_ONLY) {
            return PreparedLogin(session, mode, "", "", null, null, snapshot())
        }
        val json = sessions.encode(session)
        fun verified(key: String, value: String): String? {
            if (!reliable()) return null
            val cipher = encryptCredential(key, value, encrypt, log) ?: return null
            return cipher.takeIf { runCatching { decrypt(it) == value }.getOrDefault(false) }
        }
        val sessionCipher = verified(SessionStore.KEY, json)
        val serversCipher = verified("saved_servers", servers)
        val encrypted = sessionCipher != null && serversCipher != null
        if (!encrypted && mode != LoginStorageMode.COMPATIBLE) return null
        return PreparedLogin(session, mode, json, servers, sessionCipher, serversCipher, snapshot())
    }

    fun commit(prepared: PreparedLogin): Boolean {
        // A queued account edit cannot be overwritten by an earlier preparation.
        if (snapshot() != prepared.previous) return false
        if (prepared.mode == LoginStorageMode.SESSION_ONLY) {
            // The tombstone must be durable before a memory-only identity may become active.
            val cleared = sessions.clear()
            if (!cleared) restore(prepared.previous)
            return cleared
        }
        val json = prepared.json
        val servers = prepared.servers
        val sessionCipher = prepared.sessionCipher
        val serversCipher = prepared.serversCipher
        val encrypted = prepared.encrypted
        var attempted = false
        return try {
            val edit = sp.edit()
            fields.forEach(edit::remove)
            edit.putString(SessionStore.KEY, if (encrypted) "enc:$sessionCipher" else "plain:$json")
                .putString(SessionStore.CHECKSUM, SessionStore.checksum(json))
                .putBoolean(CREDENTIAL_FALLBACK_FLAG, !encrypted)
            if (encrypted) edit.putString(SecureStore.PREFIX + "saved_servers", serversCipher)
                .putBoolean("secret_migrated_v1_saved_servers", true)
            else edit.putString(SAVED_SERVERS_FALLBACK, servers)
            // Both credential records replace the previous identity in one atomic preference commit.
            // Preverified new ciphertext needs no temporary plaintext copy, even on a crash here.
            attempted = true
            check(edit.commit())
            val valid = if (encrypted) runCatching {
                sp.getString(SessionStore.KEY, null) == "enc:$sessionCipher" &&
                    sp.getString(SecureStore.PREFIX + "saved_servers", null) == serversCipher &&
                    decrypt(checkNotNull(sessionCipher)) == json && decrypt(checkNotNull(serversCipher)) == servers
            }.getOrDefault(false) else sp.getString(SessionStore.KEY, null) == "plain:$json" &&
                sp.getString(SAVED_SERVERS_FALLBACK, null) == servers
            check(valid)
            log("credential newLogin stage=commit encrypted=$encrypted result=true")
            true
        } catch (_: Exception) {
            // Android may publish a failed commit to memory. Restore it before any unrelated write.
            if (attempted) restore(prepared.previous)
            log("credential newLogin stage=commit result=false")
            false
        }
    }

    private fun snapshot(): Map<String, Any?> = sp.all.filterKeys {
        it in fields || it == KEYSTORE_UNRELIABLE || it == CIPHERTEXT_ORPHANED
    }

    private fun restore(previous: Map<String, Any?>) {
        runCatching {
            val restore = sp.edit()
            fields.forEach { key ->
                when (val value = previous[key]) {
                    is String -> restore.putString(key, value)
                    is Boolean -> restore.putBoolean(key, value)
                    null -> restore.remove(key)
                }
            }
            check(restore.commit())
        }
    }

    private companion object {
        val fields = (SessionStore.LEGACY_KEYS + SessionStore.LEGACY_KEYS.map { SecureStore.PREFIX + it } + listOf(
            SessionStore.KEY, SessionStore.CHECKSUM, SessionStore.FALLBACK,
            SessionStore.DRAFT_URL, SessionStore.DRAFT_USER, SessionStore.DRAFT_NAME,
            "saved_servers", SecureStore.PREFIX + "saved_servers", SAVED_SERVERS_FALLBACK,
            SECRET_PENDING_PREFIX + "saved_servers", "secret_migrated_v1_saved_servers", CREDENTIAL_FALLBACK_FLAG,
        )).toSet()
    }
}
