package com.lumina.tv

import com.lumina.tv.pair.PairingAdvertisement
import com.lumina.tv.pair.PairingEndpoint
import com.lumina.tv.pair.PairingSessions
import java.io.File

internal object PairingLifecycleChecks {
    fun run() {
        var now = 100L
        val sessions = PairingSessions { now }
        val endpoint = PairingEndpoint("192.0.2.1", 1234, 1)
        fun offer(token: String = "scan") = sessions.offer(PairingAdvertisement(endpoint, token, now + 300L))
        offer(); check(!sessions.canAdvertise() && sessions.remoteExpiry("scan") == null)
        sessions.foreground(true); sessions.entry(true); offer()
        check(sessions.pairingExpiry("scan") == 400L)
        check(sessions.remoteExpiry("wrong") == null)
        check(sessions.remoteExpiry("scan") == 400L)
        val queuedPermit = sessions.remotePermit("scan")
        check(queuedPermit())
        sessions.entry(false)
        check(sessions.pairingExpiry("scan") == null && sessions.remoteExpiry("scan") == 400L)
        sessions.account("A"); check(sessions.remoteExpiry("scan") == 400L)
        now = 399L; check(sessions.remoteExpiry("scan") == 400L)
        now = 400L; check(sessions.remoteExpiry("scan") == null && sessions.nextExpiry() == null)
        check(!queuedPermit())
        sessions.entry(true); offer(); sessions.remoteExpiry("scan")
        sessions.account("B"); check(sessions.nextExpiry() == null && !sessions.canAdvertise())
        sessions.entry(true); offer(); sessions.remoteExpiry("scan")
        val backgroundPermit = sessions.remotePermit("scan")
        sessions.foreground(false); check(sessions.nextExpiry() == null && sessions.remoteExpiry("scan") == null)
        check(!backgroundPermit())
        sessions.foreground(true); check(sessions.remoteExpiry("scan") == null)
        offer(); sessions.remoteExpiry("scan")
        check(!backgroundPermit()) // A new scan cannot revive already queued work, even with the same test token.
        offer("old-network"); check(sessions.remoteExpiry("old-network") != null)
        sessions.offer(PairingAdvertisement(endpoint.copy(listenerGeneration = 2), "new-network", now + 300L))
        check(sessions.remoteExpiry("old-network") == null && sessions.remoteExpiry("new-network") != null)
        offer("fresh"); sessions.remoteExpiry("fresh"); sessions.account(null)
        check(sessions.remoteExpiry("fresh") == null)
        val activity = File("src/main/java/com/lumina/tv/MainActivity.kt").readText()
        check("AppRuntime.startPairing(context)" !in activity)
        check("AppRuntime.pairingForeground(false)" in activity)
        val runtime = File("src/main/java/com/lumina/tv/AppRuntime.kt").readText().substringAfter("fun stateJson()")
        check("session?.userName" !in runtime && "serverDisplayName" !in runtime && ".put(\"playing\", nowPlaying.isNotBlank())" in runtime)
    }
}
