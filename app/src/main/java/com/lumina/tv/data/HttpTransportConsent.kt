package com.lumina.tv.data

import android.content.SharedPreferences

/** Only a digest of normalized host:port is retained; paths, credentials and queries are excluded. */
internal class HttpTransportConsent(private val sp: SharedPreferences) {
    private fun key(address: ServerAddress): String = stableCacheDigest(address.host, address.port.toString())

    fun accepted(address: ServerAddress): Boolean = address.scheme == "https" ||
        key(address) in sp.getStringSet(KEY, emptySet()).orEmpty()

    fun accept(address: ServerAddress): Boolean {
        if (address.scheme != "http") return true
        val entries = sp.getStringSet(KEY, emptySet()).orEmpty().toList().takeLast(63).toSet() + key(address)
        return sp.edit().putStringSet(KEY, entries).commit()
    }

    private companion object { const val KEY = "http_confirmed_endpoints_v1" }
}
