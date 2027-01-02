package com.lumina.tv.player.erika

import org.json.JSONArray
import org.json.JSONObject

internal fun elapsedMs(start: Long?, end: Long?): Long? =
    if (start != null && end != null && start >= 0 && end >= start) end - start else null

internal data class ErikaStutter(
    val seekPrerollDroppedFrames: Long? = null,
    val jitter: Double? = null,
    val lateDrops: Long? = null,
    val decodeInitMs: Long? = null,
)

/** Only numeric metrics cross the worker boundary. Never keep native JSON or log messages. */
internal fun readErikaStutter(snapshot: JSONObject?): ErikaStutter = runCatching {
    val presenter = snapshot?.optJSONObject("presenter")
    val sections = listOfNotNull(presenter, presenter?.optJSONObject("stats"), snapshot?.optJSONObject("stats"),
        snapshot?.optJSONObject("decoder"), snapshot)
    fun number(key: String) = sections.firstNotNullOfOrNull {
        (it.opt(key) as? Number)?.toDouble()?.takeIf { value -> value.isFinite() && value >= 0 }
    }
    fun count(key: String) = number(key)?.takeIf { it < Long.MAX_VALUE && it % 1.0 == 0.0 }?.toLong()
    ErikaStutter(count("seekPrerollDroppedFrames"), number("jitter"), count("lateDrops"), count("decodeInitMs"))
}.getOrDefault(ErikaStutter())

/** One main-thread-owned object per physical load, including failed or incomplete opens. */
internal class ErikaStartup(private val playStartAt: Long, val failures: ErikaFailureRecorder = ErikaFailureRecorder()) {
    val longTasks = MainThreadLongTasks(failures)
    val json = JSONObject().apply {
        for (field in listOf("engine", "openStartAt", "openReturnedAt", "readyAt", "firstFrameAt",
            "uiFirstFrameAt", "firstFrameToUiMs", "openMs", "decodeInitMs", "openToFirstFrameMs", "readyToFirstFrameMs",
            "loadToReadyMs", "loadToFirstFrameMs", "prewarmHit", "resolvePlaybackMs", "prepMs",
            "firstFrameSource", "seekPrerollDroppedFrames", "jitter", "lateDrops",
            "droppedFrameCallbacks", "skippedFrames", "readAheadBytes", "nativeLoadMs", "prewarmNativeHit",
            "initControlsMs")) put(field, JSONObject.NULL)
        put("mainThreadLongTasks", longTasks.entries)
    }

    fun preparation(ms: Long, hit: Boolean) {
        json.put("prepMs", ms.takeIf { it >= 0 } ?: JSONObject.NULL).put("prewarmHit", hit)
    }

    fun resolved(ms: Long) {
        json.put("resolvePlaybackMs", ms.takeIf { it >= 0 } ?: JSONObject.NULL)
    }

    fun selected(engine: String) {
        json.put("engine", engine.takeIf { it == "erika" || it == "media3" } ?: JSONObject.NULL)
    }

    private var lastProbe: ErikaOpenProbe? = null
    fun observe(probe: ErikaOpenProbe, loadAt: Long, readyAt: Long?, uiFrameAt: Long? = null, audioOnly: Boolean = false) {
        failures.first?.let { runCatching { json.put("firstFailure", it.json()) } }
        if (lastProbe === probe && uiFrameAt == null && (readyAt == null || !json.isNull("readyAt"))) return
        lastProbe = probe
        runCatching {
            val ready = probe.readyAtMs ?: readyAt
            val open = probe.openAtMs
            val metrics = probe.stutter
            fun time(key: String, value: Long?) { json.put(key, value?.takeIf { it >= 0 } ?: JSONObject.NULL) }
            time("openStartAt", elapsedMs(playStartAt, open))
            time("openReturnedAt", elapsedMs(playStartAt, probe.openReturnedAtMs))
            time("openMs", elapsedMs(open, probe.openReturnedAtMs))
            time("nativeLoadMs", probe.nativeLoadMs)
            time("initControlsMs", probe.initControlsMs)
            json.put("prewarmNativeHit", probe.prewarmNativeHit ?: JSONObject.NULL)
            json.put("readAheadBytes", probe.readAheadBytes?.takeIf { it >= 0 } ?: JSONObject.NULL)
            time("readyAt", elapsedMs(playStartAt, ready))
            time("loadToReadyMs", elapsedMs(loadAt, ready))
            // Event timestamps describe when the worker observed decoder creation.
            time("decodeInitMs", metrics.decodeInitMs ?: elapsedMs(open, probe.decoderAtMs))
            time("seekPrerollDroppedFrames", metrics.seekPrerollDroppedFrames)
            time("lateDrops", metrics.lateDrops)
            json.put("jitter", metrics.jitter?.takeIf { it.isFinite() && it >= 0 } ?: JSONObject.NULL)
            if (uiFrameAt != null && json.isNull("uiFirstFrameAt")) {
                val first = probe.firstFrameAtMs ?: uiFrameAt.takeIf { audioOnly }
                time("firstFrameAt", elapsedMs(playStartAt, first))
                time("uiFirstFrameAt", elapsedMs(playStartAt, uiFrameAt))
                time("firstFrameToUiMs", elapsedMs(first, uiFrameAt))
                time("openToFirstFrameMs", probe.openToFirstFrameMs ?: elapsedMs(open, first))
                time("readyToFirstFrameMs", elapsedMs(ready, first))
                time("loadToFirstFrameMs", elapsedMs(loadAt, first))
                val source = if (audioOnly) "audio-only" else probe.firstFrameSource
                json.put("firstFrameSource", source?.takeIf { it == "stats" || it == "render_tick" || it == "audio-only" }
                    ?: JSONObject.NULL)
            }
        }.onFailure { failures.observeFailure(it, "observe", "startup.observe") }
    }
}

internal class MainThreadLongTasks(
    private val failures: ErikaFailureRecorder = ErikaFailureRecorder(),
    private val extract: (String) -> String = LooperDispatchNames()::extract,
) {
    val entries = JSONArray()
    private var startedAt: Long? = null
    private var dispatch = ""
    private var disabled = false

    fun line(message: String, now: Long) {
        if (disabled) return
        runCatching { consume(message, now) }.onFailure {
            disabled = true
            startedAt = null
            dispatch = ""
            failures.observeFailure(it, "extract", "Looper.Printer")
        }
    }

    private fun consume(message: String, now: Long) {
        if (entries.length() >= 8) return
        if (message.startsWith(">>>>> Dispatching")) {
            startedAt = now
            dispatch = message.take(512)
        } else if (message.startsWith("<<<<< Finished")) {
            val ms = elapsedMs(startedAt, now)
            startedAt = null
            if (ms != null && ms > 50) {
                // Ignore arbitrary Runnable.toString() text, including URLs and credentials.
                entries.put(JSONObject().put("ms", ms).put("what", extract(dispatch)))
            }
            dispatch = ""
        }
    }
}
