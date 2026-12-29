package com.lumina.tv

import com.lumina.tv.diag.collectThrowableCauses
import com.lumina.tv.player.isCertificateFailure
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException

internal object ThrowableCauseChecks {
    fun run() {
        val root = IllegalStateException("outer")
        val inner = IllegalArgumentException("inner", root)
        root.initCause(inner)
        val cycle = collectThrowableCauses(root)
        check(cycle.frames == listOf(root, inner) && cycle.truncation?.contains("cycle") == true)
        var deep: Throwable = IllegalStateException("leaf")
        repeat(1000) { deep = IllegalStateException("wrapper", deep) }
        val limited = collectThrowableCauses(deep)
        check(limited.frames.size == 32 && limited.truncation?.contains("limit=32") == true)
        val handshake = SSLHandshakeException("handshake failed").apply { initCause(CertificateException("bad certificate")) }
        check(isCertificateFailure(IllegalStateException(handshake)))
        check(!isCertificateFailure(root) && !isCertificateFailure(deep))
        check(collectThrowableCauses(handshake).truncation == null)
    }
}
