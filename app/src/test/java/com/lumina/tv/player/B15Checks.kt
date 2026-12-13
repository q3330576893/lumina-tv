package com.lumina.tv.player

import java.io.File
import com.lumina.tv.diag.CrashStore
import com.lumina.tv.diag.LogRedactor
import com.lumina.tv.diag.boundedDiagnosticJson
import org.json.JSONObject

object B15Checks {
    @JvmStatic
    fun main(args: Array<String>) {
        v3EngineCircuitBreaker()
        v4CrashStatsJson()
        v5AudioOutputRecovery()
        println("B15 PASS V3/V4/V5: path exclusions, crash JSON and audio recovery")
    }

    private fun v3EngineCircuitBreaker() {
        val base = PlaybackPath("source", "media3", PlaybackDelivery.DIRECT_PLAY, "1", "auto")
        for (reason in listOf(PlaybackFailureReason.INITIALIZATION, PlaybackFailureReason.DECODING,
            PlaybackFailureReason.HTTP, PlaybackFailureReason.LOAD)) {
            val failures = PlaybackPathFailures()
            failures.recordEngineFailure(PlaybackPathFailure(base, reason, 1, "injected path failure"))
            check(failures.excludes(base))
            check(!failures.excludes(base.copy(audioMode = "soft", requestVariant = 2)))
            check(!failures.excludes(base.copy(sourceId = "other")))
            failures.clearForManualRetry() // Manual selection starts a fresh attempt and clears the breaker.
            check(!failures.excludes(base))
        }
        val audioFailures = PlaybackPathFailures()
        audioFailures.record(PlaybackPathFailure(base, PlaybackFailureReason.AUDIO_OUTPUT, 2, "silent"))
        check(!audioFailures.excludes(base.copy(audioMode = "soft")))
        println("B15 PASS V3: initialization/decoding/HTTP/load/audio exclusions stay path-scoped; manual retry clears availability, retaining history")
    }

    private fun v4CrashStatsJson() {
        val directory = java.nio.file.Files.createTempDirectory("b15-crash-stats").toFile()
        try {
            val file = File(directory, "crash-stats.json")
            val store = CrashStore(directory)
            store.recordExit("NATIVE", "cookie: private evidence", 123L)
            store.recordJava("fingerprint-a", "report", 124L)
            val first = JSONObject(file.readText())
            check(!first.optBoolean("truncated"))
            check(first.getJSONObject("lastCrash").getString("type") == "NATIVE")
            check(first.getJSONObject("fingerprint-a").getInt("count") == 1)

            val writers = (1..8).map { index ->
                Thread { CrashStore(directory).recordJava("fingerprint-$index", "report", 200L + index) }
            }
            writers.forEach(Thread::start)
            writers.forEach(Thread::join)
            val concurrent = JSONObject(file.readText())
            check((1..8).all { concurrent.getJSONObject("fingerprint-$it").getInt("count") == 1 })

            val tinyStore = CrashStore(directory, maxStatsBytes = 256)
            tinyStore.recordExit("NATIVE", "large-evidence-".repeat(80), 456L)
            val truncated = JSONObject(file.readText())
            check(truncated.getBoolean("truncated") && truncated.getInt("maxBytes") == 256)
            check(file.length() <= 256 && truncated.has("preview"))
            store.recordExit("ANR", "fresh evidence", 789L)
            val recovered = JSONObject(file.readText())
            check(!recovered.optBoolean("truncated") && recovered.getJSONObject("lastCrash").getLong("at") == 789L)
            store.recordExit("NATIVE", "evidence-".repeat(3_000), 890L)
            val boundedEvidence = JSONObject(file.readText()).getJSONObject("lastCrash").getString("evidence")
            check(boundedEvidence.toByteArray(Charsets.UTF_8).size <= 8 * 1024)
            file.writeText(JSONObject().put("truncated", true).put("originalBytes", 200_000)
                .put("maxBytes", 120 * 1024).put("preview", "legacy marker")
                .put("fingerprint-preserved", JSONObject().put("count", 7))
                .put("lastCrash", JSONObject().put("evidence", "discard this evidence")).toString())
            store.recordJava("fingerprint-new", "report", 901L)
            val retained = JSONObject(file.readText())
            check(!retained.optBoolean("truncated"))
            check(retained.getJSONObject("fingerprint-preserved").getInt("count") == 7)
            check(retained.getJSONObject("lastCrash").getString("evidence").isEmpty())
        } finally {
            directory.deleteRecursively()
        }
        val rawJson = JSONObject().put("lastCrash", JSONObject()
            .put("evidence", "line\ncookie: secret\ntrailing-field: intact").put("cookie", "private")).toString()
        val safeJson = JSONObject(LogRedactor.redactJson(rawJson)).getJSONObject("lastCrash")
        check(safeJson.getString("cookie") == "***")
        check("trailing-field: intact" in safeJson.getString("evidence"))
        val truncated = JSONObject(boundedDiagnosticJson(
            JSONObject().put("evidence", "x".repeat(200)).toString(), 32))
        check(truncated.getBoolean("truncated") && truncated.toString().toByteArray(Charsets.UTF_8).size <= 32)
        val malformed = JSONObject(boundedDiagnosticJson("{broken", 32))
        check(malformed.getBoolean("invalidJson") && !malformed.has("truncated"))
        check(malformed.toString().toByteArray(Charsets.UTF_8).size <= 32)
        println("B15 PASS V4: atomic/concurrent write round-trip, valid overflow JSON and structure-safe redaction")
    }

    private fun v5AudioOutputRecovery() {
        val initial = PlaybackPath("b15-source", "media3", PlaybackDelivery.DIRECT_PLAY, "1", "auto")
        val failures = PlaybackPathFailures()
        failures.record(PlaybackPathFailure(initial, PlaybackFailureReason.AUDIO_OUTPUT, 1, "first-frame-audio-output"))
        check(failures.excludes(initial))
        val recoveredSoftPath = initial.copy(audioMode = "soft", requestVariant = 1)
        val recoveredPassthroughPath = initial.copy(audioMode = "passthrough", delivery = PlaybackDelivery.DIRECT_STREAM)
        check(!failures.excludes(recoveredSoftPath)) // AUDIO_OUTPUT stays scoped to the original media3 path.
        check(!failures.excludes(recoveredPassthroughPath))
        println("B15 PASS V5: Media3 audio output failure leaves soft and passthrough variants available")
    }

}
