package com.lumina.tv

import android.content.SharedPreferences
import com.lumina.tv.data.*
import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.diag.PageLog
import org.json.JSONObject
import java.lang.reflect.Proxy
import java.security.ProviderException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec

object M22Checks {
    private val a = Session("https://m22.example.invalid/Emby", "m22-private-token-A", "m22-user-A", "m22-name-A", "m22-server-A")
    private val b = Session("https://m22-other.example.invalid/emby", "m22-private-token-B", "m22-user-B", "m22-name-B", "m22-server-B")

    fun run() {
        persistenceAndRecovery()
        failedCommits()
        cleanupFailurePublishesSession()
        replacementAndIsolation()
        retryAndRedaction()
        println("M22 PASS: encrypted/private fallback persistence, restart restore, migration, atomic identity, commit failures and log spy")
    }

    internal class Crypto {
        private val key = KeyGenerator.getInstance("AES").apply { init(128) }.generateKey()
        var available = true
        var calls = 0
        val outputs = mutableListOf<String>()
        fun encrypt(value: String): String? {
            calls++
            if (!available) return null
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            return Base64.getEncoder().encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()))
                .also(outputs::add)
        }
        fun decrypt(value: String): String? = runCatching {
            val bytes = Base64.getDecoder().decode(value)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            String(cipher.doFinal(bytes, 12, bytes.size - 12))
        }.getOrNull()
    }

    private fun prefs(memory: DiskPrefs, crypto: Crypto, logs: MutableList<String> = mutableListOf()): Prefs =
        Prefs(memory.sp, crypto::encrypt, crypto::decrypt, secretLog = { logs += it; PageLog.add(it) }, keyAliasExists = { true })

    private fun assertMetadata(prefs: Prefs, expected: String) {
        val previous = AppRuntime.prefs
        try {
            AppRuntime.prefs = prefs
            val meta = DiagExporter.withCredentialStorage(JSONObject())
            check(meta.keys().asSequence().toSet() == setOf("credentialStorage", "keystoreReliable", "ciphertextOrphaned"))
            check(meta.getString("credentialStorage") == expected)
            check(meta.getBoolean("keystoreReliable") && !meta.getBoolean("ciphertextOrphaned"))
        } finally { AppRuntime.prefs = previous }
    }

    /** Invoke the same restore entry point used at app startup with new Prefs over durable data. */
    private fun assertRuntimeRestore(prefs: Prefs, session: Session?) {
        val previousPrefs = AppRuntime.prefs
        val previousSession = AppRuntime.session
        val previousClient = AppRuntime.client
        try {
            AppRuntime.prefs = prefs
            AppRuntime.session = null
            AppRuntime.client = null
            check(AppRuntime.restore() == session)
            check(AppRuntime.session == session)
            if (session != null) {
                check(AppRuntime.client?.token == session.token && AppRuntime.client?.baseUrl == session.baseUrl)
            }
        } finally {
            AppRuntime.client?.close()
            AppRuntime.prefs = previousPrefs
            AppRuntime.session = previousSession
            AppRuntime.client = previousClient
        }
    }

    private fun persistenceAndRecovery() {
        val crypto = Crypto()
        val logs = mutableListOf<String>()
        val disk = DiskPrefs()
        val encrypted = prefs(disk, crypto, logs)
        check(encrypted.saveSession(a) && encrypted.saveCurrentServer())
        check(disk.durable[SessionStore.KEY].toString().startsWith("enc:"))
        check(disk.durable.containsKey("enc_saved_servers") && !disk.durable.containsKey(SAVED_SERVERS_FALLBACK))
        check(disk.durable.values.none { a.token in it.toString() })
        assertRuntimeRestore(prefs(disk.restart(), crypto, logs), a)
        assertMetadata(encrypted, "encrypted")
        println("M22 PASS encryption available: encrypted session/list commits and AppRuntime.restore after restart")

        val fallbackDisk = DiskPrefs()
        crypto.available = false
        crypto.calls = 0
        val fallback = prefs(fallbackDisk, crypto, logs)
        check(fallback.saveSession(a))
        check(fallback.saveCurrentServer())
        check(crypto.calls == 4) { "Each record must try encryption exactly twice before fallback" }
        check(fallback.credentialStorageError == null && fallback.credentialFallback)
        check(fallbackDisk.durable[CREDENTIAL_FALLBACK_FLAG] == true)
        check(fallbackDisk.durable["secret_migrated_v1_saved_servers"] != true)
        check(fallbackDisk.durable.containsKey(SAVED_SERVERS_FALLBACK))
        check(fallbackDisk.durable[SessionStore.KEY].toString().startsWith("plain:"))
        val restartedDisk = fallbackDisk.restart()
        val restarted = prefs(restartedDisk, crypto, logs)
        assertRuntimeRestore(restarted, a)
        val saved = restarted.savedServerList().single()
        check(saved.token == a.token && saved.userId == a.userId && saved.url == a.baseUrl)
        assertMetadata(restarted, "fallback")
        println("M22 PASS encryption unavailable: two attempts/record, saveCurrentServer=true, fallback list and startup session restored")

        crypto.available = true
        val recoveredDisk = restartedDisk.restart()
        val recovered = prefs(recoveredDisk, crypto, logs)
        assertRuntimeRestore(recovered, a)
        check(!recoveredDisk.durable.containsKey(SAVED_SERVERS_FALLBACK))
        check(recoveredDisk.durable[SessionStore.KEY].toString().startsWith("enc:"))
        check(recoveredDisk.durable[CREDENTIAL_FALLBACK_FLAG] == false)
        check(recoveredDisk.durable.values.none { a.token in it.toString() })
        assertMetadata(recovered, "encrypted")
        assertRuntimeRestore(prefs(recoveredDisk.restart(), crypto, logs), a)
        assertNoSecrets(logs, crypto.outputs)
        println("M22 PASS recovered startup migrates both records to encrypted storage and removes plaintext/flag")
    }

    private fun failedCommits() {
        val crypto = Crypto()
        for (publishInMemory in listOf(false, true)) {
            for ((offset, stage) in listOf(1 to "encryptedCommit", 2 to "removeLegacy", 3 to "flag")) {
                val disk = DiskPrefs()
                val logs = mutableListOf<String>()
                val p = prefs(disk, crypto, logs)
                check(p.saveSession(a) && p.saveCurrentServer())
                disk.publishFailedCommit = publishInMemory
                disk.failAtCommit = disk.commits + offset
                check(!p.upsertServer(SavedServer(a.serverName, a.baseUrl, a.userName, a.userId, b.token, 0L)))
                check(logs.any { it == "secret stage=$stage key=saved_servers result=false" })
                // M22C retains the verification backup when its cleanup cannot commit.
                check(disk.durable.containsKey(SAVED_SERVERS_FALLBACK) == (offset == 2))
                assertMetadata(p, "failed")
                val restarted = prefs(disk.restart(), crypto, logs)
                check(restarted.savedServerList().single().token == if (offset == 1) a.token else b.token)
                check(restarted.readSession() == a)
                assertNoSecrets(logs, crypto.outputs)
            }
            val disk = DiskPrefs()
            val p = prefs(disk, crypto)
            check(p.saveSession(a))
            disk.publishFailedCommit = publishInMemory
            disk.failAtCommit = disk.commits + 1
            check(!p.saveSession(b))
            check(p.userId == a.userId)
            check(prefs(disk.restart(), crypto).readSession() == a)
            crypto.available = false
            val logs = mutableListOf<String>()
            val failedFallback = DiskPrefs().apply { failAtCommit = 1; publishFailedCommit = publishInMemory }
            val fallback = prefs(failedFallback, crypto, logs)
            check(!fallback.upsertServer(SavedServer(a.serverName, a.baseUrl, a.userName, a.userId, a.token, 0L)))
            check(logs.any { it == "secret stage=fallbackCommit key=saved_servers result=false" })
            check(!failedFallback.durable.containsKey(SAVED_SERVERS_FALLBACK))
            assertMetadata(fallback, "failed")
            crypto.available = true
        }

        // An unsuccessful migration cannot delete the only durable plaintext copy.
        crypto.available = false
        val fallbackDisk = DiskPrefs()
        check(prefs(fallbackDisk, crypto).let { it.saveSession(a) && it.saveCurrentServer() })
        crypto.available = true
        val failedMigration = fallbackDisk.restart().apply { failAtCommit = 1; publishFailedCommit = true }
        prefs(failedMigration, crypto)
        check(failedMigration.durable.containsKey(SAVED_SERVERS_FALLBACK))
        val recovered = prefs(failedMigration.restart(), crypto)
        check(recovered.savedServerList().single().token == a.token && recovered.readSession() == a)
        println("M22 PASS each commit stage diagnosed; disk failure never triggers fallback; failed migration preserves durable plaintext")
    }

    private fun cleanupFailurePublishesSession() {
        for (publishInMemory in listOf(false, true)) {
            val crypto = Crypto()
            val disk = DiskPrefs()
            val p = prefs(disk, crypto)
            val previousPrefs = AppRuntime.prefs
            val previousSession = AppRuntime.session
            val previousClient = AppRuntime.client
            try {
                AppRuntime.prefs = p
                AppRuntime.session = null
                AppRuntime.client = null
                AppRuntime.applySession(a)
                disk.publishFailedCommit = publishInMemory
                disk.failAtCommit = disk.commits + 2
                AppRuntime.applySession(b)
                check(AppRuntime.session == b && AppRuntime.client?.token == b.token && p.userId == b.userId)
                check(p.credentialStorageError != null && disk.durable.containsKey(SessionStore.FALLBACK))
                val cold = disk.restart()
                assertRuntimeRestore(prefs(cold, crypto), b)
                check(!cold.durable.containsKey(SessionStore.FALLBACK))
                check(p.readSession() == b && p.credentialStorageError == null)
                check(!disk.durable.containsKey(SessionStore.FALLBACK))
            } finally {
                AppRuntime.client?.close()
                AppRuntime.prefs = previousPrefs
                AppRuntime.session = previousSession
                AppRuntime.client = previousClient
            }
        }
    }

    private fun replacementAndIsolation() {
        val crypto = Crypto()
        val disk = DiskPrefs()
        val logs = mutableListOf<String>()
        val p = prefs(disk, crypto, logs)
        check(p.saveSession(a) && p.saveCurrentServer())
        val original = disk.durable.toMap()
        crypto.available = false
        check(p.saveSession(b) && p.saveCurrentServer())
        check(!disk.durable.containsKey("enc_saved_servers"))
        val rebootDisk = disk.restart()
        val reboot = prefs(rebootDisk, crypto, logs)
        assertRuntimeRestore(reboot, b)
        check(reboot.savedServerList().map { it.token }.toSet() == setOf(a.token, b.token))
        check(reboot.clearSession())
        assertRuntimeRestore(prefs(rebootDisk.restart(), crypto), null)

        // Interrupt every staged field of a fallback session; the prior complete identity survives.
        for (operation in 1..6) {
            val interrupted = DiskPrefs(original).apply { failAtOperation = operation }
            val store = SessionStore(interrupted.sp, crypto::encrypt, crypto::decrypt, log = logs::add)
            check(!store.save(b))
            check(SessionStore(interrupted.restart().sp, crypto::encrypt, crypto::decrypt).read(migrate = false) == a)
        }
        // Even a legacy identity cannot replace a malformed current record or a logout tombstone.
        val corrupt = DiskPrefs(original + mapOf(SessionStore.CHECKSUM to "corrupt", "token" to b.token, "user_id" to b.userId, "base_url" to b.baseUrl))
        check(prefs(corrupt, crypto).readSession() == null)
        assertNoSecrets(logs, crypto.outputs)
        println("M22 PASS stale ciphertext replaced; account switch/restart, checksum isolation, logout and interrupted fallback commits")
    }

    private fun retryAndRedaction() {
        var attempts = 0
        val logs = mutableListOf<String>()
        val ciphertext = "m22-ciphertext-sentinel"
        check(encryptCredential("saved_servers", a.token, {
            if (++attempts == 1) null else ciphertext
        }, logs::add) == ciphertext && attempts == 2)
        attempts = 0
        check(encryptCredential("saved_servers", a.token, {
            attempts++; throw ProviderException(a.token)
        }, logs::add) == null && attempts == 2)
        val json = JSONObject().put("token", a.token).put("userName", a.userName).put("baseUrl", a.baseUrl).toString()
        val message = "Cannot encrypt ${a.token} ${a.userName} ${a.baseUrl} input=$json"
        val entry = secureStoreFailureLog("encrypt", ProviderException(message, IllegalStateException("cause")),
            hasKey = false, provider = "fixture", sensitiveInput = json)
        check("type=ProviderException" in entry && "hasKey=false" in entry && "provider=fixture" in entry)
        check("cause=IllegalStateException" in entry && "msg=" in entry)
        logs += entry
        logs += secureStoreFailureLog("decrypt", ProviderException("input=$ciphertext"), true, "fixture", ciphertext)
        val acrossLimit = secureStoreFailureLog("encrypt", ProviderException("x".repeat(110) + " token=" + a.token), false, "fixture", a.token)
        check("m22-private" !in acrossLimit)
        logs += acrossLimit
        assertNoSecrets(logs, listOf(ciphertext))
        println("M22 PASS transient retry succeeds; persistent encryption failure tries twice; structured diagnostics and complete log spy contain no credentials/ciphertext")
    }

    private fun assertNoSecrets(logs: List<String>, ciphertexts: List<String>) {
        val text = logs.joinToString("\n")
        val secrets = listOf(a.token, b.token, a.userName, b.userName, a.userId, b.userId, a.baseUrl, b.baseUrl) + ciphertexts
        check(secrets.none { it in text }) { "Credential or ciphertext reached the diagnostic sink" }
    }

    /** Models Android's failed commit publishing memory without persisting disk. */
    internal class DiskPrefs(initial: Map<String, Any> = mapOf("secrets_migrated_v1" to true)) {
        val durable = initial.toMutableMap()
        private val memory = initial.toMutableMap()
        var commits = 0
        var operations = 0
        var failAtCommit: Int? = null
        var failAtOperation: Int? = null
        var publishFailedCommit = false
        fun restart() = DiskPrefs(durable.toMap())
        val sp: SharedPreferences = proxy(SharedPreferences::class.java) { name, args ->
            when (name) {
                "getString", "getStringSet", "getBoolean", "getInt", "getLong" -> memory[args[0]] ?: args[1]
                "contains" -> memory.containsKey(args[0])
                "getAll" -> memory.toMap()
                "edit" -> editor()
                else -> error("Unexpected preference method $name")
            }
        }
        private fun editor(): SharedPreferences.Editor {
            val changes = linkedMapOf<String, Any?>()
            lateinit var edit: SharedPreferences.Editor
            edit = proxy(SharedPreferences.Editor::class.java) { name, args ->
                when (name) {
                    "putString", "putStringSet", "putBoolean", "remove" -> {
                        check(++operations != failAtOperation) { "Injected staged interruption" }
                        changes[args[0] as String] = if (name == "remove") null else args[1]
                        edit
                    }
                    "commit", "apply" -> {
                        val ok = ++commits != failAtCommit
                        fun publish(map: MutableMap<String, Any>) = changes.forEach { (key, value) ->
                            if (value == null) map.remove(key) else map[key] = value
                        }
                        if (ok || publishFailedCommit) publish(memory)
                        // Android persists the full memory snapshot, including earlier failed publications.
                        if (ok) { durable.clear(); durable.putAll(memory) }
                        if (name == "commit") ok else null
                    }
                    else -> error("Unexpected editor method $name")
                }
            }
            return edit
        }
        private fun <T : Any> proxy(type: Class<T>, invoke: (String, Array<out Any?>) -> Any?): T =
            checkNotNull(type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
                invoke(method.name, args ?: emptyArray())
            }))
    }
}
