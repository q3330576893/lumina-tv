package com.lumina.tv

import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.diag.PlaybackFailureStore
import com.lumina.tv.player.diagnosticsGap
import org.json.JSONObject

internal object DiagnosticScenarioChecks {
    fun run() {
        check(diagnosticsGap(JSONObject()).getJSONArray("missing").length() == 0)
        val erika = JSONObject().put("engine", "erika").put("event", "erika_failure")
            .put("environment", JSONObject().put("native", JSONObject()))
        val missing = diagnosticsGap(erika).getJSONArray("missing").toString()
        check("environment.native" in missing && "media3." !in missing && "http." !in missing)
        val current = JSONObject().put("event", "Player.ERROR").put("engine", "media3")
            .put("timeline", JSONObject().put("source", "current"))
        check("media3.errorCode" in diagnosticsGap(current).getJSONArray("missing").toString())
        val historical = PlaybackFailureStore.historical(current.toString())
        for (source in listOf("current", "historical")) {
            val files = DiagExporter.addAuditEntries(mapOf("playback-failure.json" to historical,
                "stats.json" to JSONObject().put("source", source).put("frames", 4).toString()))
            val origins = JSONObject(files.getValue("sources.json")).getJSONObject("files")
            check(origins.getJSONObject("playback-failure.json").getString("source") == "lastSession")
            check(origins.getJSONObject("stats.json").getString("source") == source)
        }
        check(JSONObject(historical).getJSONObject("timeline").getString("source") == "lastSession")
    }
}
