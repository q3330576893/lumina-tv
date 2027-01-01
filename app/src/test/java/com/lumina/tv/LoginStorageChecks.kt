package com.lumina.tv

import com.lumina.tv.data.*
import java.io.File

/** Extends M22/M22C's durable-memory fault model for new-login consent and session-only identities. */
internal object LoginStorageChecks {
    private val a = Session("https://old.invalid/emby", "old-private-token", "old-id", "old-user", "old-server")
    private val b = Session("https://new.invalid/emby", "new-private-token", "new-id", "new-user", "new-server")
    private fun prefs(disk: M22Checks.DiskPrefs, crypto: M22Checks.Crypto, logs: MutableList<String> = mutableListOf()) =
        Prefs(disk.sp, crypto::encrypt, crypto::decrypt, secretLog = logs::add, keyAliasExists = { true })

    fun run() {
        encryptedAndCompatibility()
        sessionOnlyAndTombstone()
        stagedFailures()
        cryptoFailuresAndStalePreparation()
        val login = File("src/main/java/com/lumina/tv/ui/screens/LoginScreen.kt").readText()
        check("login_session_only" in login && "login_storage_warning" in login && "login_compatible_confirm" in login)
        check(login.indexOf("answer.await()", login.indexOf("if (prepared == null)")) < login.indexOf("AppRuntime.commitLogin"))
        println("R-C64 PASS: consent, cancellation, session-only restart/tombstone, atomic credentials and every write stage")
    }

    private fun encryptedAndCompatibility() {
        val crypto = M22Checks.Crypto()
        val disk = M22Checks.DiskPrefs()
        val logs = mutableListOf<String>()
        val p = prefs(disk, crypto, logs)
        val before = disk.durable.toMap()
        val prepared = checkNotNull(p.prepareLogin(a, LoginStorageMode.ENCRYPTED))
        check(disk.durable == before) // Preparing or cancelling cannot publish a credential.
        check(p.commitPreparedLogin(prepared))
        check(disk.durable.values.none { a.token in it.toString() })
        val restarted = prefs(disk.restart(), crypto, logs)
        check(restarted.readSession() == a && restarted.savedServerList().single().token == a.token)
        check(restarted.credentialStorage == "encrypted")

        crypto.available = false
        val baseline = disk.durable.toMap()
        val commits = disk.commits
        check(p.prepareLogin(b, LoginStorageMode.ENCRYPTED) == null)
        check(disk.durable == baseline && disk.commits == commits)
        check(p.readSession() == a) // Dismissing the compatibility prompt retains the previous account.
        val compatible = checkNotNull(p.prepareLogin(b, LoginStorageMode.COMPATIBLE))
        check(disk.durable == baseline) // Explicit confirmation is still needed to commit this preparation.
        check(p.commitPreparedLogin(compatible))
        val fallback = prefs(disk.restart(), crypto, logs)
        check(fallback.readSession() == b && fallback.savedServerList().any { it.token == b.token })
        check(fallback.credentialFallback)
        check(logs.none { a.token in it || b.token in it || b.baseUrl in it || b.userName in it })

        // M22C permanent fallback: new credentials still require consent; old readable copies survive cancellation.
        disk.sp.edit().putBoolean(KEYSTORE_UNRELIABLE, true).commit()
        val unreliableDisk = disk.restart()
        val unreliable = prefs(unreliableDisk, crypto)
        val state = unreliable.readSession()
        check(unreliable.prepareLogin(a, LoginStorageMode.ENCRYPTED) == null)
        check(unreliable.readSession() == state)
        check(unreliable.commitPreparedLogin(checkNotNull(unreliable.prepareLogin(a, LoginStorageMode.COMPATIBLE))))
        check(prefs(unreliableDisk.restart(), crypto).readSession() == a)
    }

    private fun sessionOnlyAndTombstone() {
        for (unreliable in listOf(false, true)) {
            val crypto = M22Checks.Crypto()
            val disk = M22Checks.DiskPrefs()
            val p = prefs(disk, crypto)
            check(p.saveSession(a) && p.saveCurrentServer())
            // Even stale legacy fields must never resurrect once the memory-only login succeeds.
            disk.sp.edit().putString("base_url", a.baseUrl).putString("token", a.token).putString("user_id", a.userId).commit()
            if (unreliable) {
                crypto.available = false
                disk.sp.edit().putBoolean(KEYSTORE_UNRELIABLE, true).commit()
            }
            check(p.commitPreparedLogin(checkNotNull(p.prepareLogin(b, LoginStorageMode.SESSION_ONLY))))
            check(p.sessionOnly && p.readSession() == b && p.hasSession())
            check(p.baseUrl == b.baseUrl && p.token == b.token && p.userId == b.userId && p.userName == b.userName)
            val durable = disk.durable.toMap()
            check(durable[SessionStore.KEY] == "none" && !durable.containsKey("token"))
            check(!p.saveCurrentServer() && !p.retryEncryptedStorage())
            p.serverName = "memory-name"
            check(p.readSession() == b.copy(serverName = "memory-name"))
            check(p.renameSavedServer(b.baseUrl, "memory-rename"))
            check(p.readSession()?.serverName == "memory-rename")
            check(disk.durable == durable && disk.durable.values.none { b.token in it.toString() })
            val restarted = prefs(disk.restart(), crypto)
            check(!restarted.sessionOnly && restarted.readSession() == null && !restarted.hasSession())
            assertRuntimeRestoreEmpty(restarted)
            // A later explicit encrypted login can leave memory-only mode without reviving the old identity.
            crypto.available = true
            if (!unreliable) {
                check(p.commitPreparedLogin(checkNotNull(p.prepareLogin(b, LoginStorageMode.ENCRYPTED))))
                check(!p.sessionOnly && prefs(disk.restart(), crypto).readSession() == b)
            } else {
                check(p.clearSession() && !p.sessionOnly)
                check(prefs(disk.restart(), crypto).readSession() == null)
            }
        }
    }

    private fun stagedFailures() {
        for (mode in LoginStorageMode.entries) {
            val crypto = M22Checks.Crypto()
            val seed = M22Checks.DiskPrefs()
            val first = prefs(seed, crypto)
            check(first.saveSession(a) && first.saveCurrentServer())
            val original = seed.durable.toMap()
            if (mode == LoginStorageMode.COMPATIBLE) crypto.available = false
            val probe = M22Checks.DiskPrefs(original)
            val good = prefs(probe, crypto)
            val next = checkNotNull(good.prepareLogin(b, mode))
            val opStart = probe.operations
            val commitStart = probe.commits
            check(good.commitPreparedLogin(next))
            val operations = probe.operations - opStart
            val commits = probe.commits - commitStart
            for (publish in listOf(false, true)) {
                for (stage in 1..(operations + commits)) {
                    val disk = M22Checks.DiskPrefs(original)
                    val p = prefs(disk, crypto)
                    val prepared = checkNotNull(p.prepareLogin(b, mode))
                    disk.publishFailedCommit = publish
                    if (stage <= operations) disk.failAtOperation = disk.operations + stage
                    else disk.failAtCommit = disk.commits + stage - operations
                    check(!p.commitPreparedLogin(prepared)) { "Unexpected publication: $mode/$stage" }
                    check(!p.sessionOnly)
                    // Model an unrelated preference write flushing Android's in-memory snapshot.
                    disk.sp.edit().putBoolean("unrelated", true).commit()
                    val restarted = prefs(disk.restart(), crypto)
                    check(restarted.readSession() == a) { "Lost previous session: $mode/$stage/$publish" }
                    check(restarted.savedServerList().single().token == a.token)
                    check(disk.durable.values.none { b.token in it.toString() })
                }
            }
        }
    }

    private fun cryptoFailuresAndStalePreparation() {
        val crypto = M22Checks.Crypto()
        val seed = M22Checks.DiskPrefs()
        check(prefs(seed, crypto).saveSession(a))
        val original = seed.durable.toMap()
        // Fail verification of either record before or after durable publication.
        for (failAt in 1..4) {
            val disk = M22Checks.DiskPrefs(original)
            var reads = 0
            val p = Prefs(disk.sp, crypto::encrypt, {
                if (++reads == failAt) null else crypto.decrypt(it)
            }, secretLog = {}, keyAliasExists = { true })
            val prepared = p.prepareLogin(b, LoginStorageMode.ENCRYPTED)
            if (failAt <= 2) check(prepared == null && disk.durable == original)
            else check(prepared != null && !p.commitPreparedLogin(prepared))
            check(prefs(disk.restart(), crypto).readSession() == a)
            check(disk.durable.values.none { b.token in it.toString() })
        }
        val disk = M22Checks.DiskPrefs(original)
        val p = prefs(disk, crypto)
        val stale = checkNotNull(p.prepareLogin(b, LoginStorageMode.ENCRYPTED))
        check(p.saveSession(a.copy(serverName = "edited")))
        check(!p.commitPreparedLogin(stale))
        check(prefs(disk.restart(), crypto).readSession()?.serverName == "edited")
        val changedPolicy = checkNotNull(p.prepareLogin(b, LoginStorageMode.ENCRYPTED))
        disk.sp.edit().putBoolean(KEYSTORE_UNRELIABLE, true).commit()
        check(!p.commitPreparedLogin(changedPolicy))

        val retryDisk = M22Checks.DiskPrefs(original)
        val retry = prefs(retryDisk, crypto)
        val temporary = checkNotNull(retry.prepareLogin(b, LoginStorageMode.SESSION_ONLY))
        retryDisk.failAtCommit = retryDisk.commits + 1
        check(!retry.commitPreparedLogin(temporary) && retry.credentialStorageError != null)
        check(retry.commitPreparedLogin(checkNotNull(retry.prepareLogin(b, LoginStorageMode.SESSION_ONLY))))
        check(retry.credentialStorageError == null && retry.sessionOnly)
    }

    private fun assertRuntimeRestoreEmpty(p: Prefs) {
        val oldPrefs = AppRuntime.prefs
        val oldSession = AppRuntime.session
        val oldClient = AppRuntime.client
        try {
            AppRuntime.prefs = p
            AppRuntime.session = null
            AppRuntime.client = null
            check(AppRuntime.restore() == null && AppRuntime.session == null && AppRuntime.client == null)
        } finally {
            AppRuntime.prefs = oldPrefs
            AppRuntime.session = oldSession
            AppRuntime.client = oldClient
        }
    }
}
