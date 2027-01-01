package com.lumina.tv.pair

/** Pairing grants configuration access; a scanned phone gets a separate, non-renewing remote lease. */
internal class PairingSessions(private val now: () -> Long) {
    private var foreground = false
    private var entryVisible = false
    private var account: String? = null
    private var offered: PairingAdvertisement? = null
    private var remote: PairingAdvertisement? = null

    @Synchronized fun foreground(value: Boolean) {
        foreground = value
        if (!value) revoke()
    }

    @Synchronized fun entry(value: Boolean) {
        entryVisible = value
        if (!value) offered = null
    }

    @Synchronized fun account(value: String?) {
        // An initial login binds the phone's existing lease; switching/logging out revokes it.
        if (account != null && account != value) { revoke(); entryVisible = false }
        account = value
    }

    @Synchronized fun revoke() { offered = null; remote = null }
    @Synchronized fun canAdvertise() = foreground && entryVisible
    @Synchronized fun advertisement(): PairingAdvertisement? = offered?.takeIf { canAdvertise() && now() < it.expiresAt }
    @Synchronized fun offer(value: PairingAdvertisement?) {
        if (value != null && remote?.endpoint != value.endpoint) remote = null
        offered = value?.takeIf { canAdvertise() }
    }
    @Synchronized fun pairingExpiry(token: String): Long? = advertisement()?.takeIf { it.accepts(token, now()) }?.expiresAt

    @Synchronized fun remoteExpiry(token: String): Long? {
        if (!foreground) return null
        remote?.takeIf { it.accepts(token, now()) }?.let { return it.expiresAt }
        // Only a currently displayed QR may establish a lease; remote polling never extends its TTL.
        val scanned = advertisement()?.takeIf { it.accepts(token, now()) } ?: return null
        remote = scanned
        return scanned.expiresAt
    }

    /** Capture this lease, so queued work cannot be re-authorized by a later scan/account. */
    @Synchronized fun remotePermit(token: String): () -> Boolean {
        if (remoteExpiry(token) == null) return { false }
        val lease = checkNotNull(remote)
        return { acceptsRemote(lease, token) }
    }

    @Synchronized private fun acceptsRemote(lease: PairingAdvertisement, token: String): Boolean =
        foreground && remote === lease && lease.accepts(token, now())

    @Synchronized fun nextExpiry(): Long? {
        if (!foreground) return null
        if (offered?.let { now() >= it.expiresAt } == true) offered = null
        if (remote?.let { now() >= it.expiresAt } == true) remote = null
        return listOfNotNull(advertisement()?.expiresAt, remote?.expiresAt?.takeIf { now() < it }).minOrNull()
    }
}
