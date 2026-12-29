package com.lumina.tv

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlaybackException
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer.DecoderInitializationException
import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.diag.PlaybackFailureHistory
import com.lumina.tv.diag.PlaybackFailureStore
import com.lumina.tv.player.*
import com.lumina.tv.ui.screens.PlaybackFailureObservation
import com.lumina.tv.ui.screens.decoderFallbackHistory
import com.lumina.tv.ui.screens.diagnosticProbe
import com.lumina.tv.ui.screens.observedAudioOutput
import com.lumina.tv.ui.screens.observedPlaybackFailure
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.util.zip.ZipFile

internal object PlaybackFailureSnapshotChecks {
    fun run() {
        for (analyticsFirst in listOf(false, true)) failureThenRecovery(analyticsFirst)
        missingPeriodStaysMissing()
        val empty = PlaybackFailureHistory("new")
        check(!empty.recovery("new", 1, "success") { error("healthy session") })
        check(!empty.record("old", 1, "watchdog", null, null) { error("retired session") })
        check(empty.frozen == "{}")
        val screens = File("src/main/java/com/lumina/tv/ui/screens")
        val payload = screens.resolve("PlayerDiagnostics.kt").readText()
            .substringAfter("fun buildPlayerDiagPayload(").substringBefore("internal object ExitSessionDiagnostics")
        val export = screens.resolve("player/PlayerControllerDiagnostics.kt").readText()
            .substringAfter("fun PlayerController.buildDiagPayload(").substringBefore("internal suspend fun")
        check("PlaybackFailureStore.snapshot(" in export && "payload.copy(" !in export)
        check(listOf("playbackFailureJson(", "PlaybackFailureInput(", "playbackHttpTrace.snapshot(", "failureGap(")
            .none { it in payload || it in export })
    }

    private fun missingPeriodStaysMissing() {
        val history = PlaybackFailureHistory("session")
        val failure = playbackErrorSample(PlaybackException.ERROR_CODE_UNSPECIFIED)
        check(history.record("session", 1, "Player.ERROR", failure, null) {
            JSONObject().put("media3", JSONObject()).put("timeline", JSONObject())
        })
        check(history.recovery("session", 1, "success") { JSONObject().put("event", "playback_resumed") })
        check(!history.recovery("session", 1, "success") { error("duplicate resume") })
        check(!history.record("session", 2, "watchdog", null, null) { error("second failure rebuilt") })
        check(history.recovery("session", 2, "success") { JSONObject().put("event", "first_frame") })
        check(!history.completePeriod("session", 1, failure, "retired"))
        check(!history.completePeriod("session", 2, failure, "period-B"))
        val missing = DiagExporter.failureGap(JSONObject(history.frozen)).getJSONArray("missing")
        check("media3.mediaPeriodId" in missing.toString())
    }

    private fun failureThenRecovery(analyticsFirst: Boolean) {
        val metrics = PlaybackDiagnostics()
        val session = metrics.sessionId
        val history = PlaybackFailureHistory(session)
        val key = PlaybackLoadKey(1, "movie", "A")
        val details = PlaybackLoadDetails(key)
        metrics.begin(1, 100)
        val format = Format.Builder().setId("track-A").setSampleMimeType("video/hevc").build()
        val cause = DecoderInitializationException(format, IOException("token=private-value"), false, -4999)
        val failure = ExoPlaybackException::class.java.declaredConstructors.single { it.parameterCount == 11 }
            .apply { isAccessible = true }
            .newInstance("decoder A", cause, PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                ExoPlaybackException.TYPE_RENDERER, "VideoRenderer", 0, format, C.FORMAT_UNSUPPORTED_TYPE,
                null, 0L, false) as ExoPlaybackException
        val phases = JSONObject().put("decoderInitMs", 21)
            .put("pathExclusions", JSONArray().put("excluded-A"))
            .put("rendererFailure", classifyRendererFailure(failure, "A").json())
        val probe = AudioCapabilities(emptyMap(), AudioProbeEvidence("probe-A", "{}", "{}", "observed"))
        val output = AudioOutputSnapshot(AudioOutputBinding(session, "movie", "A", "3", "media3", 1, 1),
            112, AudioOutputConfidence.OBSERVED, mapOf("driver" to "output-A"))
        check(observedAudioOutput(output, session, key.copy(generation = 2), "media3", 3)
            .getString("confidence") == "UNKNOWN")
        var builds = 0
        fun callback(period: String?) {
            details.recordMedia3Failure(failure, period)
            history.record(session, 1, "Player.ERROR", failure, details.mediaPeriodId) {
                builds++
                val input = PlaybackFailureInput(failure, failure, JSONObject().put("url", "https://a.test/file"),
                    session, 1, key.json(), "media3", null, "video/hevc", null, "init_failed",
                    decoderFallbackHistory(failure), probe.diagnosticProbe(),
                    JSONObject().put("selectedOutput", observedAudioOutput(output, session, key, "media3", 3)),
                    failureTimeline(100, 137, phases, metrics.snapshot(137), details.mediaPeriodId),
                    JSONObject(), JSONArray().put("arm64-v8a"), null, "preference=auto")
                observedPlaybackFailure(input, PlaybackFailureObservation("Player.ERROR", "media3", 1,
                    123, 456, null, 10, 20, null, null))
            }
        }
        callback(if (analyticsFirst) "period-A" else null)
        val timestamp = details.failureElapsedRealtimeMs
        val original = history.frozen
        fun reject(id: String, generation: Int, event: String, error: Throwable) {
            check(!history.record(id, generation, event, error, "wrong-period") { error("unexpected build") })
            check(history.frozen == original)
        }
        reject("other", 1, "Player.ERROR", failure)
        reject(session, 2, "Player.ERROR", failure)
        reject(session, 1, "watchdog", failure)
        reject(session, 1, "Player.ERROR", playbackErrorSample(failure.errorCode))
        phases.put("decoderInitMs", 999).remove("rendererFailure")
        history.recovery(session, 1, "attempt") { JSONObject().put("event", "retry") }
        callback(if (analyticsFirst) null else "period-A")
        check(details.mediaPeriodId == "period-A" && details.failureElapsedRealtimeMs == timestamp)
        history.recovery(session, 1, "failed") { JSONObject().put("sourceId", "A") }
        val next = metrics.begin(2, 200)
        metrics.firstFrame(next, 300, "output-B")
        check(history.recovery(session, 2, "success") { JSONObject().put("sourceId", "B") })
        check(!history.recovery(session, 1, "failed") { error("late result") })
        check(!history.recovery("other", 2, "failed") { error("wrong session") })
        check(!history.recovery(session, 3, "success") { error("unrelated healthy load") })
        check(!history.completePeriod(session, 1, failure, "late-period"))
        check(builds == 1)
        val directory = Files.createTempDirectory("rc83").toFile()
        try {
            val file = PlaybackFailureStore.write(directory, history.frozen)
            val archive = DiagExporter.writeArchive(File(directory, "snapshot.zip"), mapOf(
                "playback-failure.json" to file.readText(), "diagnostics-gap.json" to "{}",
                "meta.json" to """{"load":{"sourceId":"B"},"decoder":"decoder-B"}""")) { _, _ -> }
            ZipFile(archive).use { zip ->
                fun json(name: String) = JSONObject(zip.getInputStream(zip.getEntry(name)).bufferedReader().use { it.readText() })
                val record = json("playback-failure.json")
                check("private-value" !in record.toString() && "decoder-B" !in record.toString())
                check(record.getJSONObject("media3").getString("rendererName") == "VideoRenderer")
                check(record.getJSONObject("media3").getString("mediaPeriodId") == "period-A")
                check(record.getJSONObject("rendererFailure").getString("trackIdentity") == "track-A")
                check(record.getJSONObject("decoder").getJSONArray("fallbackHistory")
                    .getJSONObject(0).getString("mime") == "video/hevc")
                val audio = record.getJSONObject("audio")
                check(audio.getJSONObject("probe").getString("api") == "probe-A")
                check("output-A" in audio.getJSONObject("finalSelection").toString())
                val timeline = record.getJSONObject("timeline")
                check(timeline.getString("mediaPeriodId") == "period-A" && timeline.getInt("generation") == 1)
                check(timeline.getLong("failureElapsedMs") == 37L && timeline.getLong("failureElapsedRealtimeMs") == 137L)
                check(timeline.getJSONObject("stageDurationsMs").getInt("decoderInitMs") == 21)
                check(timeline.getJSONArray("pathExclusions").getString(0) == "excluded-A")
                check(timeline.getJSONArray("firstFailureTrace").length() == 1 && "output-B" !in timeline.toString())
                check(record.getJSONObject("lastRecoveryAttempt").getString("event") == "retry")
                val result = record.getJSONObject("lastRecovery")
                check(result.getString("result") == "success" && result.getInt("generation") == 2)
                check(result.getString("sourceId") == "B")
                val missing = json("diagnostics-gap.json").getJSONArray("missing").toString()
                check("decoder.name" in missing && "environment.hdr" in missing && "media3.mediaPeriodId" !in missing)
            }
        } finally { directory.deleteRecursively() }
    }
}
