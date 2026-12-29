package com.lumina.tv.pair

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

internal enum class PairRequestState(val wireValue: String) {
    Pending("pending"), Confirmed("confirmed"), Cancelled("cancelled"), Unavailable("unavailable"),
    Failed("failed"), Expired("expired"),
}

/** A ticket contains identity and completion only. The login screen owns the delivered form. */
internal class PairRequestTicket(val expiresAt: Long) {
    val id = UUID.randomUUID().toString()
    private val end = CompletableDeferred<PairRequestState>()
    @Volatile internal var committing = false

    fun finish(state: PairRequestState) { end.complete(state) }
    suspend fun awaitEnd(now: Long): PairRequestState =
        withTimeoutOrNull((expiresAt - now).coerceAtLeast(1)) { end.await() }
            ?: if (committing || end.isCompleted) end.await() else PairRequestState.Expired
}

internal class PairRequestLedger(private val now: () -> Long) {
    private data class Active(val ticket: PairRequestTicket, val token: String, var config: PairConfig?)
    private data class Receipt(val token: String, val state: PairRequestState, val expiresAt: Long)
    private data class LegacyBinding(val id: String, val expiresAt: Long)
    private var active: Active? = null
    private var closed = false
    private val receipts = LinkedHashMap<String, Receipt>()
    private val legacy = HashMap<String, LegacyBinding>()

    @Synchronized fun begin(token: String, expiresAt: Long, config: PairConfig, legacyClient: Boolean): PairRequestTicket? {
        prune()
        if (closed || active != null || expiresAt <= now()) return null
        if (legacyClient && (token in legacy || legacy.size >= 32)) return null
        return PairRequestTicket(expiresAt).also { ticket ->
            active = Active(ticket, token, config)
            if (legacyClient) legacy[token] = LegacyBinding(ticket.id, expiresAt + RECEIPT_TTL_MS)
        }
    }

    @Synchronized fun takeForm(ticket: PairRequestTicket): PairConfig? {
        prune()
        val request = active?.takeIf { it.ticket === ticket } ?: return null
        return request.config.also { request.config = null }
    }

    @Synchronized fun isPending(ticket: PairRequestTicket): Boolean {
        prune()
        return active?.ticket === ticket
    }

    @Synchronized fun resolve(ticket: PairRequestTicket, state: PairRequestState, commit: () -> Unit = {}): Boolean {
        if (!isPending(ticket) || ticket.committing) return false
        require(state != PairRequestState.Pending)
        commit()
        finish(checkNotNull(active), state)
        return true
    }

    @Synchronized fun reserveCommit(ticket: PairRequestTicket): ((PairRequestState) -> Unit)? {
        if (!isPending(ticket) || ticket.committing) return null
        ticket.committing = true
        return { state ->
            synchronized(this) {
                active?.takeIf { it.ticket === ticket }?.let { finish(it, state) }
            }
        }
    }

    @Synchronized fun status(token: String, requestId: String?): PairRequestState {
        prune()
        val id = requestId ?: legacy[token]?.id ?: return PairRequestState.Expired
        val request = active
        if (request != null && request.token == token && request.ticket.id == id) return PairRequestState.Pending
        return receipts[id]?.takeIf { it.token == token }?.state ?: PairRequestState.Expired
    }

    @Synchronized fun hasLegacyBinding(token: String): Boolean {
        prune()
        return token in legacy
    }

    @Synchronized fun cancel(token: String, requestId: String?): Boolean {
        prune()
        val id = requestId ?: legacy[token]?.id ?: return false
        val request = active?.takeIf { it.token == token && it.ticket.id == id && !it.ticket.committing } ?: return false
        finish(request, PairRequestState.Cancelled)
        return true
    }

    @Synchronized fun clear() {
        closed = true
        active?.takeUnless { it.ticket.committing }?.let { finish(it, PairRequestState.Cancelled) }
        receipts.clear()
        legacy.clear()
    }

    private fun prune() {
        val time = now()
        active?.takeIf { time >= it.ticket.expiresAt && !it.ticket.committing }?.let { finish(it, PairRequestState.Expired) }
        receipts.entries.removeAll { time >= it.value.expiresAt }
        legacy.entries.removeAll { time >= it.value.expiresAt }
    }

    private fun finish(request: Active, state: PairRequestState) {
        active = null
        request.config = null
        receipts[request.ticket.id] = Receipt(request.token, state, now() + RECEIPT_TTL_MS)
        while (receipts.size > 32) receipts.remove(receipts.keys.first())
        request.ticket.finish(state)
        request.ticket.committing = false
    }

    private companion object { const val RECEIPT_TTL_MS = 60_000L }
}
