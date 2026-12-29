package com.lumina.tv

import com.lumina.tv.data.AccountContentState
import com.lumina.tv.data.B2MemoryPrefs
import com.lumina.tv.data.identityScope

internal object SearchHistoryChecks {
    fun run() {
        val disk = B2MemoryPrefs(mapOf("search_history" to """["unowned"]"""))
        fun session(user: String, store: B2MemoryPrefs = disk, server: String = "https://tv.test") =
            identityScope(server, user)?.let { AccountContentState(store.sp, it) }
        val a = checkNotNull(session("A"))
        val b = checkNotNull(session("B"))
        check(a.searchHistory().isEmpty() && b.searchHistory().isEmpty())
        a.rememberSearch("one")
        b.rememberSearch("one")
        a.rememberSearch(" ONE ")
        check(a.searchHistory() == listOf("ONE"))
        b.removeSearch("one")
        repeat(10) { b.rememberSearch("b$it") }
        check(b.searchHistory() == (9 downTo 2).map { "b$it" })
        a.recordSearches = false
        a.rememberSearch("ignored")
        check(session("") == null && session("B", server = "https://other.test")!!.searchHistory().isEmpty())
        val reboot = B2MemoryPrefs(disk.values)
        val restored = checkNotNull(session("A", reboot))
        check(!restored.recordSearches && restored.searchHistory() == listOf("ONE"))
        restored.clearSearchHistory()
        check(session("A", reboot)!!.searchHistory().isEmpty())
        val other = checkNotNull(session("B", reboot))
        check(other.recordSearches && other.searchHistory() == b.searchHistory())
        restored.recordSearches = true
        restored.rememberSearch("again")
        check(restored.searchHistory() == listOf("again"))
    }
}
