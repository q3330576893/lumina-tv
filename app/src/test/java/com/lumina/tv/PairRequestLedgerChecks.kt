package com.lumina.tv

import com.lumina.tv.pair.PairConfig
import com.lumina.tv.pair.PairRequestLedger
import com.lumina.tv.pair.PairRequestState
import kotlinx.coroutines.runBlocking
import com.lumina.tv.pair.phoneDelta
import com.lumina.tv.ui.screens.player.canStep
import java.io.File

internal object PairRequestLedgerChecks {
    fun run() = runBlocking {
        check(phoneDelta("forward") == 10_000L && phoneDelta("rewind") == -10_000L && phoneDelta("left") == null)
        check(!canStep(0, 5000, -10000) && canStep(0, 5000, 10000))
        check(!canStep(5000, 5000, 10000) && !canStep(0, 0, 10000))
        val phonePage = File("src/main/java/com/lumina/tv/pair/PairingServer.kt").readText().substringAfter("<script>")
        check("var pairSubmitting=false" in phonePage && "var pairRequestId=null" in phonePage)
        check("pollPairStatus(pairRequestId)" in phonePage && "'&requestId='+encodeURIComponent(id)" in phonePage)
        check("setInterval(" !in phonePage && "visibilitychange" in phonePage && "running=null" in phonePage)
        check("return r.state==='pending'||r.state==='processing'" in phonePage)
        check("s.ok===false||s.remainingMs<=0" in phonePage && "Math.pow(2,failures)" in phonePage)
        check("await response.json()" in phonePage && "finally{" in phonePage && "controller.abort()" in phonePage)
        var now = 1_000L
        val requests = PairRequestLedger { now }
        val config = PairConfig("", "", "http", "tv", "8096", "/", "user", "password")
        val old = checkNotNull(requests.begin("qr", 2_000L, config, legacyClient = true))
        check(requests.status("qr", null) == PairRequestState.Pending)
        check(requests.takeForm(old) === config && requests.takeForm(old) == null)
        now = 2_000L
        check(!requests.isPending(old))
        check(old.awaitEnd(now) == PairRequestState.Expired)
        check(requests.begin("qr", 3_000L, config, legacyClient = true) == null)
        val current = checkNotNull(requests.begin("qr", 3_000L, config, legacyClient = false))
        check(!requests.resolve(old, PairRequestState.Confirmed) { error("stale commit") })
        check(!requests.cancel("qr", old.id) && !requests.cancel("qr", null))
        check(requests.status("qr", current.id) == PairRequestState.Pending)
        check(requests.status("different", current.id) == PairRequestState.Expired)
        check(requests.resolve(current, PairRequestState.Confirmed))
        check(requests.takeForm(current) == null)
        check(requests.status("qr", null) == PairRequestState.Expired)
        check(requests.status("qr", current.id) == PairRequestState.Confirmed)

        val cancelled = checkNotNull(requests.begin("qr", 3_000L, config, legacyClient = false))
        check(requests.cancel("qr", cancelled.id) && requests.takeForm(cancelled) == null)
        check(cancelled.awaitEnd(now) == PairRequestState.Cancelled)
        val committing = checkNotNull(requests.begin("qr", 3_000L, config, legacyClient = false))
        val publish = checkNotNull(requests.reserveCommit(committing))
        check(requests.reserveCommit(committing) == null)
        check(!requests.cancel("qr", committing.id))
        check(!requests.resolve(committing, PairRequestState.Cancelled))
        now = 3_001L
        check(requests.status("qr", committing.id) == PairRequestState.Pending)
        publish(PairRequestState.Confirmed)
        check(committing.awaitEnd(now) == PairRequestState.Confirmed)
        now += 60_000
        check(requests.status("qr", current.id) == PairRequestState.Expired)
        check(requests.status("qr", cancelled.id) == PairRequestState.Expired)
    }
}
