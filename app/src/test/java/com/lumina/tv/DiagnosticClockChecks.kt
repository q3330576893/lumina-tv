package com.lumina.tv

import com.lumina.tv.diag.shareDiagnosticFiles
import com.lumina.tv.player.*
import org.json.JSONObject
import java.io.File

internal object DiagnosticClockChecks {
    fun run() {
        var elapsedMs = 1_000L
        var awakeMs = 1_000L
        val clock = { elapsedMs }
        val metrics = PlaybackDiagnostics()
        val load = metrics.begin(1, clock())
        val started = clock()
        elapsedMs += 3_600_000 // Simulated deep sleep advances elapsedRealtime, while nanoTime/uptime may pause.
        awakeMs += 5
        metrics.firstFrame(load, clock(), "fixture")
        val timeline = failureTimeline(started, clock(), JSONObject(), metrics.snapshot(clock()), null)
        check(timeline.getLong("failureElapsedMs") == 3_600_000L && awakeMs == 1_005L)
        check(timeline.getString("clock") == "elapsedRealtime" && timeline.getString("timeOrigin") == "boot")
        check(timeline.getString("elapsedOrigin") == "load_start" && timeline.getString("timeUnit") == "ms")
        val invalid = failureTimeline(1_000, 999, JSONObject(), JSONObject(), null)
        check(invalid.getLong("failureElapsedMs") == -1L && !invalid.getBoolean("clockOrderValid"))
        val next = metrics.begin(2, clock())
        metrics.firstFrame(load, 1, "retired")
        check(metrics.snapshot(clock()).isNull("firstFrameMs"))
        metrics.firstFrame(next, clock() - 1, "clock regression")
        check(metrics.snapshot(clock()).getLong("firstFrameMs") == -1L)
        val minimal = shareDiagnosticFiles(mapOf("errors.json" to JSONObject().put("timeline", timeline)
            .put("networkProgress", JSONObject().put("networkBytes", 123).put("bandwidthSampleAgeMs", 10)
                .put("source", "current")).toString()))
        val exported = JSONObject(minimal.getValue("errors.json"))
        check(exported.getJSONObject("timeline").getString("clock") == "elapsedRealtime")
        check(exported.getJSONObject("networkProgress").getLong("networkBytes") == 123L)
        check(exported.getJSONObject("networkProgress").getString("source") == "current")
        val details = File("src/main/java/com/lumina/tv/player/PlaybackLoadDetails.kt").readText()
        check("nanoTime" !in details && "failureElapsedRealtimeMs" !in details)
    }
}
