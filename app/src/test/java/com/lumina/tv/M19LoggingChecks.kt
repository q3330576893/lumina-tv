package com.lumina.tv

import androidx.compose.ui.focus.FocusDirection
import com.lumina.tv.diag.PageLog
import com.lumina.tv.ui.components.attemptFocusRecovery
import com.lumina.tv.ui.components.recoverFocus
import java.io.File
import kotlinx.coroutines.CancellationException

object M19LoggingChecks {
    fun run() {
        val before = PageLog.tail()
        repeat(100) {
            check(attemptFocusRecovery(FocusDirection.Right, listOf("next"), { true }))
            check(!attemptFocusRecovery(FocusDirection.Right, listOf("edge"), { false }))
            check(!attemptFocusRecovery(FocusDirection.Right, listOf("detached"), { error("not attached") }))
            for (direction in listOf(FocusDirection.Left, FocusDirection.Right, FocusDirection.Up, FocusDirection.Down)) {
                check(!recoverFocus(direction, emptyList()))
            }
        }
        check(PageLog.tail() == before)
        check("tvFocus" !in PageLog.tail())

        val logs = mutableListOf<String>()
        val log: (String) -> Unit = { logs += it }
        repeat(100) {
            check(!attemptFocusRecovery(FocusDirection.Down, listOf("a", "b", "a"), { false }, log))
        }
        check(logs.size == 1 && "exhausted" in logs.single())
        check("candidate=0 rejected" in logs.single() && "candidate=1 rejected" in logs.single())
        check(!attemptFocusRecovery(FocusDirection.Left, listOf("edge"), { false }, log))
        check(logs.size == 2)
        repeat(2) {
            check(!attemptFocusRecovery(FocusDirection.Left, listOf("detached"), { error("not attached") }, log))
        }
        check(logs.size == 3 && "IllegalStateException: not attached" in logs.last())
        check(!attemptFocusRecovery(FocusDirection.Left, listOf("detached"), { error("different attachment failure") }, log))
        check(logs.size == 4 && "different attachment failure" in logs.last())
        val requests = mutableListOf<String>()
        check(attemptFocusRecovery(FocusDirection.Left, listOf("bad", "good", "good"), {
            requests += it
            if (it == "bad") error("not attached during fallback") else true
        }, log))
        check(requests == listOf("bad", "good"))
        check(logs.size == 5 && "not attached during fallback" in logs.last() && "recovered" in logs.last())
        check(!attemptFocusRecovery(FocusDirection.Left, listOf("edge"), { false }, log))
        check(logs.size == 6) // Successful recovery starts a new failure sequence.
        val count = logs.size
        val cancelled = runCatching {
            attemptFocusRecovery(FocusDirection.Up, listOf("cancel"), { throw CancellationException("cancelled") }, log)
        }.exceptionOrNull()
        check(cancelled is CancellationException && logs.size == count)

        val root = if (File("src/main").isDirectory) File(".") else File("app")
        val guard = root.resolve("src/main/java/com/lumina/tv/ui/components/TvFocusGuard.kt").readText()
        check("log: ((String) -> Unit)? = null" in guard && "PageLog::add" !in guard)
        check("import com.lumina.tv.diag.PageLog" !in guard)
        check("AppLog.debug(message)" in guard && "IllegalStateException:" in guard)
        val pageLog = root.resolve("src/main/java/com/lumina/tv/diag/NetLog.kt").readText().substringAfter("object PageLog")
        check("records.size > 20" in pageLog)
        println("M19-2 PASS nullable default logger; 300 default attempts + 400 routine recoveries=0 PageLog writes; 100 repeated failures=1 diagnostic; new exceptions retained; successful fallback/cancellation covered; PageLog cap=20")
    }
}
