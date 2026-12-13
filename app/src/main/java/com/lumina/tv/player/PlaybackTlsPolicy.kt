package com.lumina.tv.player

import com.lumina.tv.data.canonicalServerKey
import java.util.concurrent.ConcurrentHashMap
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLProtocolException

internal const val CERTIFICATE_ERROR_MESSAGE = "证书验证失败（CERT_INVALID），请检查服务器证书、主机名和设备时间；自签证书需先配置受信任的证书"

private val nonCertificateHandshakePattern = Regex(
    "(?i)\\b(?:protocol[_ -]version|protocol negotiation failed|unsupported protocol|wrong version number|" +
        "no appropriate protocol|no (?:available |shared |supported |enabled )?cipher(?: suite)?s?|" +
        "cipher(?: suite)? negotiation failed|handshake[_ ](?:failure|failed)|" +
        "connection (?:reset|closed|aborted)|remote host terminated|peer (?:closed|shut down)|" +
        "unexpected (?:end of (?:stream|file)|eof)|(?:read|connect|handshake) timed out)\\b",
)

internal fun isCertificateFailure(error: Throwable): Boolean {
    val causes = playbackErrorCauses(error).toList()
    // Concrete certificate evidence takes precedence over generic handshake/transport descriptions.
    if (causes.any { it is SSLPeerUnverifiedException || it is java.security.cert.CertificateException ||
            it is java.security.cert.CertPathValidatorException }) return true
    if (causes.none { it is SSLHandshakeException }) return false
    // Preserve the established certificate fallback for unspecified handshakes, while excluding
    // explicit protocol/transport failures. A general SSLException alone is not certificate evidence.
    return causes.none {
        it is SSLProtocolException || it is java.net.SocketException ||
            it is java.net.SocketTimeoutException || it is java.io.EOFException ||
            (it is SSLException && nonCertificateHandshakePattern.containsMatchIn(it.message.orEmpty()))
    }
}

/** Error state is partitioned by canonical server identity, never used as a trust decision. */
internal object ServerCertificateErrors {
    private val errors = ConcurrentHashMap<String, String>()
    fun record(serverUrl: String) { canonicalServerKey(serverUrl)?.let { errors[it] = "CERT_INVALID" } }
    fun get(serverUrl: String): String? = canonicalServerKey(serverUrl)?.let(errors::get)
}
