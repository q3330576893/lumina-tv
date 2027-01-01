package com.lumina.tv.diag

/** Never send Throwable messages, cause messages, file names or arbitrary request data to logcat. */
internal fun systemFailureSummary(code: String, error: Throwable): String {
    val stableCode = code.takeIf { it.matches(Regex("[A-Z][A-Z0-9_]{0,63}")) } ?: "UNCLASSIFIED_FAILURE"
    val chain = collectThrowableCauses(error, 8)
    return buildString {
        append(stableCode)
        chain.frames.forEachIndexed { index, cause ->
            append(" cause[").append(index).append("]=").append(systemExceptionCategory(cause))
            cause.stackTrace.asSequence()
                .filter { it.className.startsWith("com.lumina.tv.") }
                .filter { it.className.matches(Regex("[A-Za-z0-9_.$]+")) && it.methodName.matches(Regex("[A-Za-z0-9_$<>-]+")) }
                .take(4).forEach { frame ->
                    append(" at ").append(frame.className).append('.').append(frame.methodName)
                        .append(':').append(frame.lineNumber.coerceAtLeast(-1))
                }
        }
        if (chain.truncation != null) append(" causes_truncated")
    }
}

internal fun systemExceptionCategory(error: Throwable): String = when (error) {
    is javax.net.ssl.SSLException, is java.security.cert.CertificateException -> "TLS"
    is java.net.SocketTimeoutException, is java.util.concurrent.TimeoutException -> "TIMEOUT"
    is java.net.ConnectException -> "CONNECTION"
    is java.net.UnknownHostException -> "DNS"
    is java.io.IOException -> "IO"
    is java.util.concurrent.CancellationException -> "CANCELLED"
    is SecurityException -> "SECURITY"
    is IllegalArgumentException -> "ARGUMENT"
    is IllegalStateException -> "STATE"
    is OutOfMemoryError -> "MEMORY"
    else -> "OTHER"
}

/** The platform's final crash handler receives a bounded representation as well. */
internal fun minimizedSystemThrowable(error: Throwable): Throwable =
    RuntimeException(systemFailureSummary("UNCAUGHT_FAILURE", error)).apply { stackTrace = emptyArray() }

internal object SystemLog {
    fun error(code: String, error: Throwable) { android.util.Log.e("LuminaTV", systemFailureSummary(code, error)) }
    fun warning(code: String, error: Throwable) { android.util.Log.w("LuminaTV", systemFailureSummary(code, error)) }
}
