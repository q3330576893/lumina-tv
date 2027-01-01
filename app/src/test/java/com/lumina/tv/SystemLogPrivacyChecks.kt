package com.lumina.tv

import com.lumina.tv.diag.minimizedSystemThrowable
import com.lumina.tv.diag.systemFailureSummary
import com.lumina.tv.diag.ProcessCrashHandler
import java.io.File
import java.io.IOException
import javax.net.ssl.SSLHandshakeException

internal object SystemLogPrivacyChecks {
    fun run() {
        val secret = "synthetic-private-credential-97531"
        val error = IOException("https://private.invalid/movie?api_key=$secret", SSLHandshakeException(secret)).apply {
            stackTrace = Array(50) { StackTraceElement("com.lumina.tv.Player", "prepare", secret, 42) }
        }
        val summary = systemFailureSummary("PLAYER_FAILURE", error)
        check(summary.startsWith("PLAYER_FAILURE cause[0]=IO"))
        check("cause[1]=TLS" in summary && "com.lumina.tv.Player.prepare:42" in summary)
        check(secret !in summary && "private.invalid" !in summary && "?" !in summary)
        check(summary.split("Player.prepare").size - 1 == 4)
        check(systemFailureSummary(secret, error).startsWith("UNCLASSIFIED_FAILURE"))
        val original = Thread.getDefaultUncaughtExceptionHandler()
        var received: Throwable? = null
        var persisted: Throwable? = null
        try {
            Thread.setDefaultUncaughtExceptionHandler { _, safe -> received = safe }
            ProcessCrashHandler { it() }.install({ _, raw -> persisted = raw }, {}, ::minimizedSystemThrowable)
            Thread.getDefaultUncaughtExceptionHandler()!!.uncaughtException(Thread.currentThread(), error)
            check(persisted === error && received !== error)
            val printed = received!!.stackTraceToString()
            check(secret !in printed && "PLAYER_FAILURE" !in printed && "UNCAUGHT_FAILURE" in printed)
            check(received!!.cause == null && received!!.suppressed.isEmpty())
        } finally { Thread.setDefaultUncaughtExceptionHandler(original) }
        File("src/main/java/com/lumina/tv").walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            check(!Regex("Log\\.[ew]\\(\"[^\"]*\",\\s*\"[^\\n]*\",\\s*(throwable|error|failure|err|e)\\)").containsMatchIn(file.readText())) { file.path }
        }
    }
}
