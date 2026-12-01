package com.lumina.tv.data

import android.content.SharedPreferences
import com.lumina.tv.diag.PageLog

internal const val CREDENTIAL_FALLBACK_FLAG = "credential_fallback_v1"
internal const val SAVED_SERVERS_FALLBACK = "fallback_plain_saved_servers"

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
