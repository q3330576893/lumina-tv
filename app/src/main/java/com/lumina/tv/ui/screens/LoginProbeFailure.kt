package com.lumina.tv.ui.screens

import com.lumina.tv.diag.collectThrowableCauses
import com.lumina.tv.player.isCertificateFailure

internal enum class LoginProbeFailureKind { CERTIFICATE, TIMEOUT, CONNECTION_REFUSED, DNS, OTHER }
internal data class LoginProbeFailure(val candidateIndex: Int, val kind: LoginProbeFailureKind)

internal fun loginProbeFailureKind(error: Throwable): LoginProbeFailureKind {
    if (isCertificateFailure(error)) return LoginProbeFailureKind.CERTIFICATE
    val causes = collectThrowableCauses(error).frames
    return when {
        causes.any { it is java.net.SocketTimeoutException || it is kotlinx.coroutines.TimeoutCancellationException } -> LoginProbeFailureKind.TIMEOUT
        causes.any { it is java.net.ConnectException } -> LoginProbeFailureKind.CONNECTION_REFUSED
        causes.any { it is java.net.UnknownHostException } -> LoginProbeFailureKind.DNS
        else -> LoginProbeFailureKind.OTHER
    }
}

internal fun loginProbeFailureSummary(failures: List<LoginProbeFailure>, deadlineExpired: Boolean): LoginProbeFailureKind = when {
    failures.any { it.kind == LoginProbeFailureKind.CERTIFICATE } -> LoginProbeFailureKind.CERTIFICATE
    deadlineExpired || failures.any { it.kind == LoginProbeFailureKind.TIMEOUT } -> LoginProbeFailureKind.TIMEOUT
    failures.any { it.kind == LoginProbeFailureKind.CONNECTION_REFUSED } -> LoginProbeFailureKind.CONNECTION_REFUSED
    failures.any { it.kind == LoginProbeFailureKind.DNS } -> LoginProbeFailureKind.DNS
    else -> LoginProbeFailureKind.OTHER
}
