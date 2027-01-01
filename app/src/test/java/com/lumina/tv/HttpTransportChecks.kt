package com.lumina.tv

import com.lumina.tv.data.HttpTransportConsent
import com.lumina.tv.data.parseServerAddress
import java.io.File

internal object HttpTransportChecks {
    fun run() {
        val disk = M22Checks.DiskPrefs()
        val consent = HttpTransportConsent(disk.sp)
        fun address(raw: String) = checkNotNull(parseServerAddress(raw))
        val first = address("http://USER:private@EXAMPLE.invalid:80/Emby?token=private#secret")
        check(!consent.accepted(first))
        val before = disk.durable.toMap()
        check(!consent.accepted(address("http://example.invalid"))) // Cancel/check never writes.
        check(disk.durable == before)
        check(consent.accept(first))
        val restarted = HttpTransportConsent(disk.restart().sp)
        check(restarted.accepted(address("http://example.invalid/another")))
        check(!restarted.accepted(address("http://example.invalid:8096")))
        check(!restarted.accepted(address("http://other.invalid")))
        check(restarted.accepted(address("https://other.invalid")))
        val ipv6 = address("http://[2001:db8::1]:8096")
        check(consent.accept(ipv6) && consent.accepted(address("http://[2001:0db8::1]:8096/path")))
        check(disk.durable.values.none { "private" in it.toString() || "example.invalid" in it.toString() })
        val login = File("src/main/java/com/lumina/tv/ui/screens/LoginScreen.kt").readText()
        check(login.indexOf("if (!confirmTransport(endpoint)) return") < login.indexOf("client.login(base, name, password)"))
        check("login_transport_links" in login && "login_pair_transport" in login && "login_direct_input" in login)
        LoginProbeChecks.run() // Chosen-protocol-only probing and TLS failure termination remain mandatory.
    }
}
