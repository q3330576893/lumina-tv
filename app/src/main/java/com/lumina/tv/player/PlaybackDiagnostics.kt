package com.lumina.tv.player

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

data class LoadIdentity(val generation: Int, val physicalId: Long, val software: Boolean)

/** Per PlayerScreen instance, never global. Only numeric timings and fixed event names enter the log. */
internal class PlaybackDiagnostics(private val log: (String) -> Unit = {}) {
    val sessionId: String = UUID.randomUUID().toString()
    var identity: LoadIdentity? = null
        private set
    private var startedAt = 0L
    private var firstFrameMs: Long? = null
    private var stallAt: Long? = null
    private var bufferingAt: Long? = null
    private var stallCount = 0
    private var stallDurationMs = 0L
    private var retries = 0
    private var watchdogHits = 0
    private val events = ArrayDeque<JSONObject>()
    private val firstFailureTrace = mutableListOf<JSONObject>()
    private var failureCount = 0
    private var videoDecoder: String? = null
    private var audioDecoder: String? = null
    private var audioOutput: JSONObject? = null

    fun begin(generation: Int, now: Long): LoadIdentity {
        val previous = identity
        // Keep preparation and Media3 IDs distinct from controller-supplied physical IDs.
        val next = LoadIdentity(generation, -ids.incrementAndGet(), false)
        activate(next, now)
        if (previous != null) {
            retries++
            event(next, "retry", now, JSONObject().put("fromLoadIdentity", previous.json()))
        }
        return next
    }

    fun activate(load: LoadIdentity, now: Long) {
        if (identity == load) return
        val previous = identity
        // Complete an open interval under its original identity before changing ownership.
        previous?.let { stalled(it, false, now, false) }
        identity = load
        startedAt = now
        firstFrameMs = null
        stallAt = null
        bufferingAt = null
        stallCount = 0
        stallDurationMs = 0L
        watchdogHits = 0
        videoDecoder = null
        audioDecoder = null
        audioOutput = null
        event(load, "load_started", now, JSONObject().put("previousLoadIdentity", previous?.json() ?: JSONObject.NULL)
            .put("reason", if (previous == null) "initial_load" else "replacement_load"))
    }

    fun retry(load: LoadIdentity, now: Long) {
        if (load != identity) return
        retries++
        event(load, "retry", now)
    }

    fun firstFrame(load: LoadIdentity, now: Long, evidence: String) {
        if (load != identity || firstFrameMs != null) return
        firstFrameMs = (now - startedAt)
        event(load, "first_frame", now, JSONObject().put("latencyMs", firstFrameMs).put("evidence", evidence))
    }

    fun buffering(load: LoadIdentity, active: Boolean, now: Long, evidence: String) {
        if (load != identity) return
        if (active && bufferingAt == null) {
            bufferingAt = now
            event(load, "buffering_started", now, JSONObject()
                .put("reason", if (firstFrameMs == null) "startup" else "rebuffer").put("evidence", evidence))
        } else if (!active && bufferingAt != null) {
            event(load, "buffering_ended", now, JSONObject().put("durationMs", now - checkNotNull(bufferingAt)).put("evidence", evidence))
            bufferingAt = null
        }
    }

    fun stalled(load: LoadIdentity, stalled: Boolean, now: Long, countRebuffer: Boolean, bufferingObserved: Boolean = true) {
        if (load != identity) return
        if (bufferingObserved) buffering(load, stalled, now, "observed playback state")
        if (stalled && countRebuffer && stallAt == null) {
            stallAt = now
            stallCount++
            event(load, "stall_started", now)
        } else if (!stalled && stallAt != null) {
            val elapsed = (now - checkNotNull(stallAt))
            stallDurationMs += elapsed
            stallAt = null
            event(load, "stall_ended", now, JSONObject().put("durationMs", elapsed))
        }
    }

    fun watchdog(load: LoadIdentity, now: Long, reason: String = "unknown", evidence: JSONObject = JSONObject()) {
        if (load != identity) return
        watchdogHits++
        event(load, "watchdog", now, JSONObject().put("reason", reason).put("evidence", evidence))
    }

    fun failure(load: LoadIdentity, now: Long, reason: String, evidence: JSONObject) {
        if (load != identity) return
        event(load, "failure_observed", now, JSONObject().put("reason", reason)
            .put("failureNumber", failureCount + 1).put("evidence", evidence))
        failureCount++
    }

    fun recovery(load: LoadIdentity, now: Long, reason: String) {
        event(load, "recovery_action", now, JSONObject().put("reason", reason))
    }

    fun decoder(load: LoadIdentity, audio: Boolean, name: String?) {
        if (load != identity) return
        if (audio) audioDecoder = name else videoDecoder = name
    }

    fun audioTrack(load: LoadIdentity, encoding: Int, sampleRate: Int, channelMask: Int, offload: Boolean) {
        if (load != identity) return
        audioOutput = JSONObject().put("driver", "AudioTrack").put("encoding", encoding)
            .put("sampleRate", sampleRate).put("channelMask", channelMask).put("offload", offload)
            .put("evidence", "Media3.AnalyticsListener.onAudioTrackInitialized.AudioTrackConfig")
            .put("deviceWireFormat", "unknown")
    }

    fun releaseAudioTrack(load: LoadIdentity) {
        if (load == identity) audioOutput = null
    }

    /** mpv 已移除。只有 Media3 走回调回读，Erika 的解码信息来自其 stats 接口。 */
    fun actualDecoder(engine: String = "media3"): JSONObject = JSONObject()
        .put("audio", if (engine == "media3") observed(audioDecoder, "Media3.onAudioDecoderInitialized") else JSONObject.NULL)
        .put("video", if (engine == "media3") observed(videoDecoder, "Media3.onVideoDecoderInitialized") else JSONObject.NULL)
        .put("hardwareAcceleration", observed(null, "unavailable"))

    fun actualAudioOutput(): JSONObject =
        audioOutput?.let { JSONObject(it.toString()) }
            ?: JSONObject().put("value", "unknown").put("evidence", "no AudioTrack initialization callback for this load")

    fun snapshot(now: Long): JSONObject = JSONObject().put("sessionId", sessionId)
        .put("clock", "elapsedRealtime").put("timeUnit", "ms").put("timeOrigin", "boot")
        .put("loadStartedElapsedRealtimeMs", startedAt)
        .put("loadIdentity", identity?.json() ?: JSONObject.NULL)
        .put("firstFrameMs", firstFrameMs ?: JSONObject.NULL)
        .put("rebufferCount", stallCount)
        .put("rebufferDurationMs", stallDurationMs + (stallAt?.let { (now - it) } ?: 0L))
        .put("retryCountInSession", retries).put("watchdogHits", watchdogHits)
        .put("events", JSONArray(events.toList()))
        .put("firstFailureTrace", JSONArray(firstFailureTrace))

    fun identityJson(): JSONObject = JSONObject().put("sessionId", sessionId)
        .put("loadIdentity", identity?.json() ?: JSONObject.NULL)

    private fun event(load: LoadIdentity, name: String, now: Long, fields: JSONObject = JSONObject()) {
        if (load != identity) return
        fields.put("event", name).put("elapsedRealtimeMs", now).put("sessionId", sessionId).put("loadIdentity", load.json())
        events.addLast(fields)
        // Preserve the original failure chain across subsequent loads and manual retries.
        if (failureCount < 2 && firstFailureTrace.size < 64) firstFailureTrace += JSONObject(fields.toString())
        if (events.size > 160) events.removeFirst()
        log("playbackMetric event=$name session=$sessionId generation=${load.generation} load=${load.physicalId} software=${load.software} atMs=$now")
    }

    private fun observed(value: String?, evidence: String): JSONObject {
        val actual = value?.trim()?.takeIf { it.isNotEmpty() && it !in setOf("unavailable", "unknown", "N/A", "(null)") }
        return JSONObject().put("value", actual ?: "unknown").put("evidence", evidence)
    }

    private fun LoadIdentity.json() = JSONObject().put("generation", generation).put("physicalId", physicalId).put("software", software)
    private companion object { val ids = AtomicLong() }
}
