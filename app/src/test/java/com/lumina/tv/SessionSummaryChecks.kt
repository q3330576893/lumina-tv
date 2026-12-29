package com.lumina.tv

import com.lumina.tv.data.B2MemoryPrefs
import com.lumina.tv.data.Prefs
import com.lumina.tv.data.Session
import com.lumina.tv.data.identityScope

object SessionSummaryChecks {
    fun run() {
        var decryptions = 0
        val disk = B2MemoryPrefs()
        fun preferences() = Prefs(disk.sp, encrypt = { "test:$it" }, decrypt = {
            decryptions++
            it.removePrefix("test:")
        }, secretLog = {}, keyAliasExists = { true })
        val a = Session("https://server", "tokenA", "a", "A", "Server A")
        val b = a.copy(token = "tokenB", userId = "b", serverName = "Server B")
        val oldPrefs = AppRuntime.prefs
        val oldSession = AppRuntime.session
        val oldClient = AppRuntime.client
        check(oldSession == null && oldClient == null)
        try {
            check(preferences().saveSession(a))
            val p = preferences()
            AppRuntime.prefs = p
            val beforeRestore = decryptions
            check(AppRuntime.restore() == a && decryptions == beforeRestore + 1)
            val beforeReads = decryptions
            p.hiddenViewIds = setOf("1", "25")
            for (size in listOf(1, 50)) {
                repeat(10) {
                    check(AppRuntime.serverDisplayName == "Server A")
                    check(AppRuntime.sessionSummary?.accountScope == identityScope(a.baseUrl, a.userId))
                    val hidden = p.hiddenViewIds
                    check((1..size).count { it.toString() in hidden } == if (size == 1) 1 else 2)
                    check(p.introSecondsFor("item") == 0)
                }
            }
            check(decryptions == beforeReads)
            check(p.upsertServer(com.lumina.tv.data.SavedServer("Server A", a.baseUrl, a.userName, a.userId, a.token, 1)))
            val oldClientForRename = AppRuntime.client
            check(AppRuntime.renameSavedServer(a.baseUrl, "New name"))
            check(AppRuntime.serverDisplayName == "New name" && AppRuntime.client === oldClientForRename)
            check(p.hiddenViewIds == setOf("1", "25"))
            AppRuntime.applySession(b)
            check(p.hiddenViewIds.isEmpty() && AppRuntime.serverDisplayName == "Server B")
            AppRuntime.applySession(a)
            check(p.hiddenViewIds == setOf("1", "25"))
            check(AppRuntime.logout() && p.hiddenViewIds.isEmpty() && AppRuntime.sessionSummary == null)
        } finally {
            AppRuntime.client?.close()
            AppRuntime.session = oldSession
            AppRuntime.client = oldClient
            AppRuntime.prefs = oldPrefs
        }
    }
}
