package com.lumina.tv

import com.lumina.tv.data.*
import com.lumina.tv.diag.DiagExporter
import java.io.File
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.AEADBadTagException
import javax.crypto.BadPaddingException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONObject

/** Durable preferences plus an independently disposable key model a process restart on the affected ROM. */
object M22CChecks {
    private val session = Session("https://m22c.example.invalid/Emby", "m22c-private-token",
        "m22c-private-user", "m22c-private-name", "M22C")
    private val server = SavedServer(session.serverName, session.baseUrl, session.userName,
        session.userId, session.token, 1)

    private fun assertSavedServer(p: Prefs) {
        // upsertServer deliberately refreshes lastUsed; all credential and identity fields must match.
        check(p.savedServerList().single().copy(lastUsed = server.lastUsed) == server)
    }

    private class Crypto {
        var key: SecretKey? = null
        var available = true
        var encryptCalls = 0
        var decryptMode = "normal"
        val outputs = mutableListOf<String>()
        fun encrypt(value: String): String? {
            encryptCalls++
            if (!available) return null
            val secret = key ?: KeyGenerator.getInstance("AES").apply { init(128) }.generateKey().also { key = it }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secret)
            return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8)))
                .also(outputs::add)
        }
        fun decrypt(value: String): String? {
            when (decryptMode) {
                "tag" -> throw AEADBadTagException("fixture tag failure")
                "padding" -> throw BadPaddingException("fixture padding failure")
                "missing" -> throw IllegalStateException("fixture missing key")
                "null" -> return null
                "different" -> return "different plaintext"
            }
            val bytes = Base64.getDecoder().decode(value)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, checkNotNull(key), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
        }
    }

    private fun prefs(disk: M22Checks.DiskPrefs, crypto: Crypto, logs: MutableList<String> = mutableListOf()) =
        Prefs(disk.sp, crypto::encrypt, crypto::decrypt, secretLog = logs::add, keyAliasExists = { crypto.key != null })

    private fun fallbackDisk() = M22Checks.DiskPrefs(mapOf("secrets_migrated_v1" to true, KEYSTORE_UNRELIABLE to true))

    fun run() {
        val checks = listOf(
            "missing-key probe" to ::probe,
            "permanent fallback bypasses encrypt" to ::permanentFallback,
            "fallback restart restores login" to ::readAfterRestart,
            "orphan cleanup and durable marker" to ::orphanCleanup,
            "honest metadata and redaction" to ::metadata,
            "strict write-read-decrypt verification" to ::writeThenVerify,
            "manual encrypted recovery" to ::retryEncryption,
            "failure and interruption preserve readable data" to ::failurePreservation,
        )
        checks.forEachIndexed { index, (name, check) ->
            check()
            println("M22C PASS ${index + 1}/8: $name")
        }
        println("M22C PASS: 8/8 checks")
    }

    private fun probe() {
        var lookups = 0
        check(!isKeystoreUntrustworthy(M22Checks.DiskPrefs().sp) { lookups++; false })
        check(lookups == 0)
        for (entry in listOf("enc_saved_servers" to "orphan", "enc_session" to "orphan",
            "enc_token" to "orphan", SessionStore.KEY to "enc:orphan")) {
            val disk = M22Checks.DiskPrefs(mapOf(entry))
            check(isKeystoreUntrustworthy(disk.sp) { false })
            check(!isKeystoreUntrustworthy(disk.sp) { true })
            check(isKeystoreUntrustworthy(disk.sp) { error("fixture provider unavailable") })
        }
        check(!isKeystoreUntrustworthy(M22Checks.DiskPrefs(mapOf(SessionStore.KEY to "plain:{}")).sp) { false })
    }

    private fun permanentFallback() {
        val disk = fallbackDisk()
        var calls = 0
        val p = Prefs(disk.sp, { calls++; error("Encryption must not run") }, { error("No ciphertext expected") },
            secretLog = {}, keyAliasExists = { false })
        check(p.saveSession(session) && p.saveCurrentServer())
        check(calls == 0 && p.credentialStorage == "fallback" && !p.keystoreReliable)
        check(disk.durable.containsKey(SAVED_SERVERS_FALLBACK))
        check(disk.durable.getValue(SessionStore.KEY).toString().startsWith("plain:"))
        check(disk.durable.keys.none { it.startsWith(SecureStore.PREFIX) })
        check(p.savedServerList().single() == server.copy(lastUsed = p.savedServerList().single().lastUsed))
        check(p.readSession() == session && calls == 0)
    }

    private fun assertRuntimeRestore(p: Prefs) {
        val oldPrefs = AppRuntime.prefs
        val oldSession = AppRuntime.session
        val oldClient = AppRuntime.client
        try {
            AppRuntime.prefs = p
            AppRuntime.session = null
            AppRuntime.client = null
            check(AppRuntime.restore() == session)
            check(AppRuntime.client?.token == session.token)
        } finally {
            AppRuntime.client?.close()
            AppRuntime.prefs = oldPrefs
            AppRuntime.session = oldSession
            AppRuntime.client = oldClient
        }
    }

    private fun readAfterRestart() {
        val disk = M22Checks.DiskPrefs()
        val crypto = Crypto()
        check(prefs(disk, crypto).let { it.saveSession(session) && it.saveCurrentServer() })
        crypto.key = null // The preferences survive; the device-bound alias does not.
        val afterLoss = disk.restart()
        val p = prefs(afterLoss, crypto)
        check(!p.keystoreReliable && p.ciphertextOrphaned)
        val calls = crypto.encryptCalls
        // Old ciphertext with no backup cannot be recovered. The next login must survive every restart.
        check(p.readSession() == null)
        check(p.saveSession(session) && p.saveCurrentServer())
        var durable = afterLoss.restart()
        repeat(3) {
            val restored = prefs(durable, crypto)
            assertRuntimeRestore(restored)
            check(restored.savedServerList().single().token == session.token)
            check(!restored.keystoreReliable && crypto.encryptCalls == calls)
            durable = durable.restart()
        }
    }

    private fun orphanCleanup() {
        val disk = M22Checks.DiskPrefs(mapOf("secrets_migrated_v1" to true,
            "enc_saved_servers" to "orphan", "enc_session" to "orphan", "enc_token" to "orphan",
            "enc_future_credential" to "orphan", SessionStore.KEY to "enc:orphan",
            SessionStore.CHECKSUM to "obsolete", "theme" to "preserved"))
        val crypto = Crypto()
        val logs = mutableListOf<String>()
        val p = prefs(disk, crypto, logs)
        check(disk.durable.keys.none { it.startsWith(SecureStore.PREFIX) })
        check(disk.durable[SessionStore.KEY] == "none" && SessionStore.CHECKSUM !in disk.durable)
        check(disk.durable[KEYSTORE_UNRELIABLE] == true && disk.durable[CIPHERTEXT_ORPHANED] == true)
        check(disk.durable["theme"] == "preserved" && p.readSession() == null)
        check(logs.count { it == "credential keystoreUntrustworthy=true action=permanentFallback" } == 1)
        prefs(disk.restart(), crypto, logs)
        check(logs.count { it == "credential keystoreUntrustworthy=true action=permanentFallback" } == 1)
        check(crypto.encryptCalls == 0)
    }

    private fun metadata() {
        val disk = M22Checks.DiskPrefs()
        val crypto = Crypto()
        val logs = mutableListOf<String>()
        val p = prefs(disk, crypto, logs)
        check(p.saveSession(session) && p.saveCurrentServer())
        check(p.credentialStorage == "encrypted")
        crypto.key = null
        check(p.credentialStorage != "encrypted") // Entry presence alone must never report encrypted.
        val restarted = prefs(disk.restart(), crypto, logs)
        check(restarted.credentialStorage == "fallback" && !restarted.keystoreReliable && restarted.ciphertextOrphaned)
        val previous = AppRuntime.prefs
        try {
            AppRuntime.prefs = restarted
            val meta = DiagExporter.withCredentialStorage(JSONObject())
            check(meta.keys().asSequence().toSet() == setOf("credentialStorage", "keystoreReliable", "ciphertextOrphaned"))
            check(meta.getString("credentialStorage") == "fallback" && !meta.getBoolean("keystoreReliable") && meta.getBoolean("ciphertextOrphaned"))
            logs += meta.toString()
        } finally { AppRuntime.prefs = previous }
        for (error in listOf(AEADBadTagException(), BadPaddingException(), IllegalStateException())) {
            val line = secureStoreFailureLog("decrypt", error, false, "fixture")
            check("op=decrypt type=${error.javaClass.simpleName} hasKey=false" in line)
            logs += line
        }
        check((listOf(session.token, session.userId, session.userName, session.baseUrl) + crypto.outputs)
            .none { secret -> logs.any { secret in it } })
    }

    private fun writeThenVerify() {
        for (mode in listOf("tag", "padding", "missing", "null", "different")) {
            val disk = fallbackDisk()
            val crypto = Crypto()
            val p = prefs(disk, crypto)
            check(p.saveSession(session) && p.upsertServer(server))
            check(disk.sp.edit().remove(KEYSTORE_UNRELIABLE).commit())
            crypto.decryptMode = mode
            check(p.upsertServer(server.copy(name = "Updated")))
            check(disk.durable.containsKey(SAVED_SERVERS_FALLBACK) && "enc_saved_servers" !in disk.durable)
            check(p.savedServerList().single().name == "Updated")
            check(p.saveSession(session.copy(serverName = "Updated")))
            check(p.readSession()?.serverName == "Updated")
            check(disk.durable[SessionStore.KEY].toString().startsWith("plain:"))
            check(p.credentialStorage == "fallback" && crypto.key != null)
        }
    }

    private fun retryEncryption() {
        val disk = fallbackDisk()
        val crypto = Crypto()
        val p = prefs(disk, crypto)
        check(p.saveSession(session) && p.upsertServer(server))
        crypto.available = false
        check(!p.retryEncryptedStorage() && !p.keystoreReliable)
        check(p.readSession() == session)
        assertSavedServer(p)
        val calls = crypto.encryptCalls
        check(p.saveSession(session) && crypto.encryptCalls == calls)
        crypto.available = true
        check(p.retryEncryptedStorage())
        check(p.keystoreReliable && p.credentialStorage == "encrypted" && !p.ciphertextOrphaned)
        check(KEYSTORE_UNRELIABLE !in disk.durable && SAVED_SERVERS_FALLBACK !in disk.durable && SessionStore.FALLBACK !in disk.durable)
        check(disk.durable.values.none { session.token in it.toString() })
        assertRuntimeRestore(prefs(disk.restart(), crypto))
        assertSavedServer(p)
    }

    private fun failurePreservation() {
        for (publish in listOf(false, true)) {
            val oldJson = JSONObject().put("url", session.baseUrl).put("token", session.token)
            val legacy = M22Checks.DiskPrefs(mapOf("saved_servers" to "[$oldJson]"))
                .apply { failAtCommit = 2; publishFailedCommit = publish }
            val rejected = Crypto().apply { decryptMode = "different" }
            val legacyPrefs = prefs(legacy, rejected)
            check(legacyPrefs.credentialStorageError != null)
            check(legacyPrefs.savedServerList().single().token == session.token)
            check(prefs(legacy.restart(), rejected).savedServerList().single().token == session.token)
            // Fail the initial write or the replacement after readback rejects it.
            for (failOffset in 1..2) {
                val disk = fallbackDisk()
                val crypto = Crypto()
                val p = prefs(disk, crypto)
                check(p.upsertServer(server))
                check(disk.sp.edit().remove(KEYSTORE_UNRELIABLE).commit())
                crypto.decryptMode = "tag"
                disk.publishFailedCommit = publish
                disk.failAtCommit = disk.commits + failOffset
                check(!p.upsertServer(server.copy(name = "Next")))
                val durable = disk.restart()
                val next = prefs(durable, crypto)
                check(next.savedServerList().single().name == if (failOffset == 1) server.name else "Next")
                check(durable.durable.containsKey(SAVED_SERVERS_FALLBACK))

                val sessionDisk = fallbackDisk()
                val sp = prefs(sessionDisk, crypto)
                check(sp.saveSession(session))
                check(sessionDisk.sp.edit().remove(KEYSTORE_UNRELIABLE).commit())
                sessionDisk.publishFailedCommit = publish
                sessionDisk.failAtCommit = sessionDisk.commits + failOffset
                check(sp.saveSession(session.copy(serverName = "Next")) == (failOffset == 2))
                val reopened = prefs(sessionDisk.restart(), crypto)
                check(reopened.readSession()?.serverName == if (failOffset == 1) session.serverName else "Next")
            }
            // Interrupt each durable step of a manual retry, including cleanup and marker writes.
            for (failOffset in 1..4) {
                val disk = fallbackDisk()
                val crypto = Crypto()
                val p = prefs(disk, crypto)
                check(p.saveSession(session) && p.upsertServer(server))
                disk.publishFailedCommit = publish
                disk.failAtCommit = disk.commits + failOffset
                check(!p.retryEncryptedStorage())
                val reopened = prefs(disk.restart(), crypto)
                check(reopened.readSession() == session)
                assertSavedServer(reopened)
                check(!reopened.keystoreReliable)
                crypto.key = null
                val withoutKey = prefs(disk.restart(), crypto)
                check(withoutKey.readSession() == session)
                assertSavedServer(withoutKey)
            }
            val failedCleanup = M22Checks.DiskPrefs(mapOf("secrets_migrated_v1" to true, "enc_saved_servers" to "orphan"))
                .apply { failAtCommit = 1; publishFailedCommit = publish }
            val unavailable = Crypto()
            val guarded = prefs(failedCleanup, unavailable)
            check(!guarded.keystoreReliable && guarded.credentialStorageError != null)
            check(guarded.saveSession(session) && guarded.upsertServer(server))
            check(unavailable.encryptCalls == 0 && failedCleanup.durable[KEYSTORE_UNRELIABLE] == true)
            assertRuntimeRestore(prefs(failedCleanup.restart(), unavailable))
        }
        // A process lost after the ciphertext commit but before verification still has a complete backup.
        val disk = M22Checks.DiskPrefs()
        val crypto = Crypto()
        val p = prefs(disk, crypto)
        disk.failAtCommit = disk.commits + 2
        check(p.saveSessionResult(session) == SessionCommitResult.COMMITTED_PENDING_CLEANUP)
        crypto.key = null
        val restarted = prefs(disk.restart(), crypto)
        check(restarted.readSession() == session && !restarted.keystoreReliable)
        assertRuntimeRestore(restarted)
        retryDoesNotResurrectLogout()

        val root = if (File("src/main").isDirectory) File(".") else File("app")
        val data = root.resolve("src/main/java/com/lumina/tv/data")
        val prefsSource = data.resolve("Prefs.kt").readText()
        val secureSource = data.resolve("SecureStore.kt").readText()
        check("isKeystoreUntrustworthy(sp, keyAliasExists)" in prefsSource)
        check("hasCredentialCiphertext(sp) && runCatching(keyAliasExists)" in prefsSource)
        val put = prefsSource.substringAfter("private fun putSecret(").substringBefore("private fun migrateLegacySecrets()")
        check("if (keystoreReliable) encryptCredential" in put && "sp.getString(SecureStore.PREFIX + key" in put && "roundTrip == value" in put)
        check("secretKey(create = true)" !in secureSource.substringAfter("fun init(").substringBefore("fun put("))
        check("deleteEntry" !in secureSource.substringAfter("internal fun decrypt(").substringBefore("fun remove("))
        for (type in listOf("AEADBadTagException", "BadPaddingException", "IllegalStateException")) {
            check("catch (e: $type)" in secureSource)
        }
        println("M22C SOURCE PASS: startup probe before key creation; alias-aware status; strict readback; fallback bypass; decrypt never deletes alias")
    }

    private fun retryDoesNotResurrectLogout() {
        val disk = fallbackDisk()
        val crypto = Crypto()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val clearStarted = CountDownLatch(1)
        val clearFinished = CountDownLatch(1)
        val retried = AtomicBoolean(false)
        val cleared = AtomicBoolean(false)
        val p = Prefs(disk.sp, {
            entered.countDown()
            check(release.await(3, TimeUnit.SECONDS))
            crypto.encrypt(it)
        }, crypto::decrypt, secretLog = {}, keyAliasExists = { crypto.key != null })
        check(p.saveSession(session) && p.upsertServer(server))
        val retry = Thread { retried.set(p.retryEncryptedStorage()) }.apply { isDaemon = true }
        val logout = Thread {
            clearStarted.countDown()
            cleared.set(p.clearSession())
            clearFinished.countDown()
        }.apply { isDaemon = true }
        retry.start()
        try {
            check(entered.await(3, TimeUnit.SECONDS))
            logout.start()
            check(clearStarted.await(3, TimeUnit.SECONDS))
            check(!clearFinished.await(100, TimeUnit.MILLISECONDS))
        } finally {
            release.countDown()
            retry.join(3_000)
            logout.join(3_000)
        }
        check(!retry.isAlive && !logout.isAlive && retried.get() && cleared.get())
        check(prefs(disk.restart(), crypto).readSession() == null)
    }
}
