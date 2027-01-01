package com.lumina.tv

import com.lumina.tv.ui.screens.*
import com.lumina.tv.data.parseServerAddress
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLProtocolException
import java.security.cert.CertificateException
import java.io.File

internal object LoginProbeChecks {
    fun run() {
        check(loginProbeFailureKind(IOException("private", CertificateException("secret"))) == LoginProbeFailureKind.CERTIFICATE)
        check(loginProbeFailureKind(SocketTimeoutException("https://secret.invalid/?token=private")) == LoginProbeFailureKind.TIMEOUT)
        check(loginProbeFailureKind(ConnectException("secret")) == LoginProbeFailureKind.CONNECTION_REFUSED)
        check(loginProbeFailureKind(UnknownHostException("secret.invalid")) == LoginProbeFailureKind.DNS)
        check(loginProbeFailureKind(SSLProtocolException("protocol negotiation failed")) == LoginProbeFailureKind.OTHER)
        check(loginProbeFailureKind(SSLHandshakeException("protocol negotiation failed")) == LoginProbeFailureKind.OTHER)
        val failures = listOf(LoginProbeFailure(0, LoginProbeFailureKind.CONNECTION_REFUSED), LoginProbeFailure(1, LoginProbeFailureKind.CERTIFICATE))
        check(loginProbeFailureSummary(failures, true) == LoginProbeFailureKind.CERTIFICATE)
        check(loginProbeFailureSummary(failures.take(1), true) == LoginProbeFailureKind.TIMEOUT)
        check(loginProbeFailureSummary(failures.take(1), false) == LoginProbeFailureKind.CONNECTION_REFUSED)
        check(loginProbeFailureSummary(emptyList(), false) == LoginProbeFailureKind.OTHER)
        for (scheme in listOf("https", "http")) {
            val address = checkNotNull(parseServerAddress("$scheme://server.invalid:1234/emby"))
            check(loginProbeCandidates(address, false).all { it.startsWith("$scheme://") && it.endsWith("/emby") })
            check(loginProbeCandidates(address, true) == listOf(address.baseUrl))
        }
        val login = File("src/main/java/com/lumina/tv/ui/screens/LoginScreen.kt").readText()
        check("probeFailures += result" in login && "LoginProbeFailureKind.CERTIFICATE ->" in login)
        check("testConnection(candidate, timeoutMs = remainingMs)" in login)
        B1Checks.loginProbeTls()
    }
}
