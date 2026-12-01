package com.lumina.tv.data

import android.content.SharedPreferences
import com.lumina.tv.diag.PageLog

internal const val CREDENTIAL_FALLBACK_FLAG = "credential_fallback_v1"
internal const val SAVED_SERVERS_FALLBACK = "fallback_plain_saved_servers"
internal const val KEYSTORE_UNRELIABLE = "keystore_unreliable_v1"
internal const val CIPHERTEXT_ORPHANED = "ciphertext_orphaned_v1"
internal const val SECRET_PENDING_PREFIX = "secret_pending_v1_"

internal fun hasCredentialCiphertext(sp: SharedPreferences): Boolean =
    (listOf("saved_servers", "session") + SessionStore.LEGACY_KEYS).any { sp.contains(SecureStore.PREFIX + it) } ||
        sp.getString(SessionStore.KEY, null)?.startsWith("enc:") == true

/** Probe before any operation can create a replacement alias and hide a lost key. */
internal fun isKeystoreUntrustworthy(
    sp: SharedPreferences,
    keyAliasExists: () -> Boolean = SecureStore::keyAliasExists,
): Boolean = hasCredentialCiphertext(sp) && !runCatching(keyAliasExists).getOrDefault(false)

/** A null result means encryption failed twice, never that a disk commit failed. */
internal fun encryptCredential(
    key: String,
    value: String,
    encrypt: (String) -> String?,
    log: (String) -> Unit = PageLog::add,
): String? {
    repeat(2) { attempt ->
        val result = runCatching { encrypt(value)?.takeIf(String::isNotBlank) }
        val ciphertext = result.getOrNull()
        log("secret stage=encrypt key=$key attempt=${attempt + 1} result=${ciphertext != null}" +
            " type=${result.exceptionOrNull()?.javaClass?.simpleName ?: "none"}")
        if (ciphertext != null) return ciphertext
    }
    return null
}

internal fun hasPlainSession(sp: SharedPreferences): Boolean {
    val stored = sp.getString(SessionStore.KEY, null).orEmpty()
    return stored.startsWith("plain:") || stored.startsWith("{")
}
