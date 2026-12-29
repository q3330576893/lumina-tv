package com.lumina.tv.data

import com.lumina.tv.diag.collectThrowableCauses
import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.util.Base64
import com.lumina.tv.diag.PageLog
import com.lumina.tv.diag.redactDiagnosticSecrets
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Device-bound secrets; callers retain a plaintext fallback when the Keystore is unavailable. */
object SecureStore {
    internal const val PREFIX = "enc_"
    internal const val ALIAS = "lumina_secure_v1"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128
    private var preferences: SharedPreferences? = null
    private var keyStore: KeyStore? = null

    @Synchronized
    fun init(context: Context) {
        if (preferences != null) return
        try {
            preferences = context.applicationContext.getSharedPreferences("lumina_prefs", Context.MODE_PRIVATE)
            // Prefs must inspect the existing alias before an encrypt can create a new one.
        } catch (e: Exception) {
            failed("init", e)
        }
    }

    @Synchronized
    fun put(key: String, value: String): Boolean = try {
        val sp = checkNotNull(preferences)
        val encoded = checkNotNull(encryptCredential(key, value, ::encrypt))
        // Confirm persistence before Prefs removes the only legacy plaintext copy.
        check(sp.edit().putString(PREFIX + key, encoded).commit())
        true
    } catch (e: Exception) {
        failed("put", e)
        false
    }

    /** Prepare ciphertext without committing; a caller may atomically commit an entire record. */
    @Synchronized
    internal fun encrypt(value: String): String? = try {
        check(!checkNotNull(preferences).getBoolean(KEYSTORE_UNRELIABLE, false))
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // AndroidKeyStore generates a fresh random IV; explicitly supplying one is forbidden.
        cipher.init(Cipher.ENCRYPT_MODE, secretKey(create = true))
        val iv = cipher.iv
        check(iv.size == IV_BYTES)
        val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        Base64.encodeToString(iv + ciphertext, Base64.NO_WRAP)
    } catch (e: Exception) {
        failed("encrypt", e, value)
        // Only discard a provably invalid key. Transient failures must not destroy other records.
        if (collectThrowableCauses(e, limit = 8).frames
                .any { it is KeyPermanentlyInvalidatedException }) {
            try {
                checkNotNull(keyStore).deleteEntry(ALIAS)
                PageLog.add("secureStore op=deleteInvalidatedAlias result=true")
            } catch (resetError: Exception) {
                failed("deleteInvalidatedAlias", resetError)
            }
        }
        // encryptCredential retries once, recreating an invalidated alias on the next attempt.
        null
    }

    @Synchronized
    fun get(key: String): String? {
        return try {
            val encoded = checkNotNull(preferences).getString(PREFIX + key, null) ?: return null
            decrypt(encoded)
        } catch (e: Exception) {
            failed("get", e)
            null
        }
    }

    @Synchronized
    internal fun decrypt(encoded: String): String? {
        return try {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            require(bytes.size >= IV_BYTES + TAG_BITS / 8)
            val iv = bytes.copyOfRange(0, IV_BYTES)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, secretKey(create = false), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        } catch (e: AEADBadTagException) {
            failed("decrypt", e, encoded)
            null
        } catch (e: BadPaddingException) {
            failed("decrypt", e, encoded)
            null
        } catch (e: IllegalStateException) {
            failed("decrypt", e, encoded)
            null
        } catch (e: Exception) {
            failed("decrypt", e, encoded)
            null
        }
    }

    @Synchronized
    fun remove(key: String) {
        try {
            checkNotNull(preferences).edit().remove(PREFIX + key).apply()
        } catch (e: Exception) {
            failed("remove", e)
        }
    }

    @Synchronized
    fun isAvailable(): Boolean = preferences?.getBoolean(KEYSTORE_UNRELIABLE, false) == false && keyAliasExists()

    /** A fresh, read-only provider lookup; never generate or delete an alias during a probe. */
    internal fun keyAliasExists(): Boolean = runCatching {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.containsAlias(ALIAS)
    }.getOrDefault(false)

    // Only called inside the guarded public operations above.
    private fun secretKey(create: Boolean): SecretKey {
        val store = keyStore ?: KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            .also { keyStore = it }
        val existing = store.getKey(ALIAS, null)
        if (existing is SecretKey) return existing
        check(create && existing == null)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).apply {
            init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build())
        }.generateKey()
    }

    private fun failed(op: String, error: Exception, sensitiveInput: String = "") {
        runCatching {
            PageLog.add(secureStoreFailureLog(op, error,
                hasKey = runCatching {
                    (keyStore ?: KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }).containsAlias(ALIAS)
                }.getOrDefault(false),
                provider = runCatching { KeyStore.getInstance(ANDROID_KEYSTORE).provider.name }.getOrNull(),
                sensitiveInput = sensitiveInput))
        }
    }
}

/** Redact inputs (including individual JSON fields) before truncation or publication. */
internal fun secureStoreFailureLog(
    op: String, error: Throwable, hasKey: Boolean, provider: String?, sensitiveInput: String = "",
): String {
    val secrets = mutableListOf(sensitiveInput)
    fun collect(value: Any?) {
        when (value) {
            is JSONObject -> value.keys().forEach { collect(value.opt(it)) }
            is JSONArray -> (0 until value.length()).forEach { collect(value.opt(it)) }
            is String -> secrets.add(value)
        }
    }
    runCatching {
        when (sensitiveInput.trimStart().firstOrNull()) {
            '{' -> collect(JSONObject(sensitiveInput))
            '[' -> collect(JSONArray(sensitiveInput))
        }
    }
    var message = error.message.orEmpty()
    secrets.filter(String::isNotBlank).sortedByDescending(String::length).forEach {
        message = message.replace(it, "***").replace(JSONObject.quote(it).removeSurrounding("\""), "***")
    }
    message = redactDiagnosticSecrets(message).replace('\n', ' ').replace('\r', ' ').take(120)
    return "secureStore op=$op type=${error.javaClass.simpleName}" +
        " hasKey=$hasKey provider=$provider cause=${error.cause?.javaClass?.simpleName} msg=$message"
}
