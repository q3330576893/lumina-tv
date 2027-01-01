package com.lumina.tv.player

import androidx.media3.common.C
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import com.lumina.tv.diag.PageLog
import com.lumina.tv.diag.AppLog
import java.io.IOException
import java.util.Locale

/** One load, bounded memory and one steady summary per elapsed-realtime window. */
internal class MediaLogWindow(startMs: Long, private val intervalMs: Long = 10_000L) {
    private var startedMs = startMs
    private val counts = linkedMapOf<String, Long>()
    fun record(kind: String, nowMs: Long, count: Long = 1): Boolean {
        counts[kind] = (counts[kind] ?: 0L) + count
        counts["events"] = (counts["events"] ?: 0L) + 1L
        return nowMs - startedMs >= intervalMs
    }
    fun drain(nowMs: Long): String {
        val result = counts.entries.joinToString(" ") { "${it.key}=${it.value}" } +
            " coalesced=${((counts["events"] ?: 0L) - 1L).coerceAtLeast(0L)} windowMs=${nowMs - startedMs}"
        counts.clear()
        startedMs = nowMs
        return result
    }
}

/** One physical load; no session/timeline bookkeeping inside Media3. All callbacks are contained. */
internal class PlaybackAnalytics(
    private val loadStartedAtMs: Long,
    private val accepts: (AnalyticsListener.EventTime) -> Boolean = { true },
    private val log: (String) -> Unit = PageLog::add,
) : AnalyticsListener {
    var bandwidthBps = 0L
        private set
    var totalBytes = 0L
        private set
    var lastCompletedAtMs: Long? = null
        private set
    private var totalLoadMs = 0L
    private var startupMs = 0L
    private var firstFrame = false
    private var dropped = 0L
    private var underruns = 0L
    private var loadErrors = 0L
    private var rebufferCount = 0L
    private var maxRebufferMs = 0L
    private var rebufferAtMs: Long? = null
    private val window = MediaLogWindow(loadStartedAtMs)
    private var lastEventMs = loadStartedAtMs
    private var callbackFailureLogged = false

    private fun event(kind: String, timeMs: Long, immediate: Boolean = false, count: Long = 1) {
        lastEventMs = timeMs
        val due = window.record(kind, timeMs, count)
        if (immediate || due) summary(if (immediate) kind else "window")
    }

    private fun guarded(eventTime: AnalyticsListener.EventTime?, action: (AnalyticsListener.EventTime) -> Unit) {
        runCatching {
            val event = eventTime ?: return@runCatching
            val timeline = event.timeline ?: return@runCatching
            if (timeline.isEmpty || !accepts(event)) return@runCatching
            // Window events legitimately have no period. Never dereference a missing period ID.
            event.mediaPeriodId?.let { it.periodUid }
            action(event)
        }.onFailure { failure ->
            if (!callbackFailureLogged) {
                callbackFailureLogged = true
                runCatching { log("m3o analytics callbackFailed=${failure.javaClass.name}") }
            }
        }
    }

    override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData) = guarded(eventTime) {
        if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA && loadEventInfo.bytesLoaded > 0 && loadEventInfo.loadDurationMs > 0) {
            lastCompletedAtMs = it.realtimeMs
            totalBytes += loadEventInfo.bytesLoaded
            totalLoadMs += loadEventInfo.loadDurationMs
            bandwidthBps = (totalBytes.toDouble() * 8_000.0 / totalLoadMs).toLong()
            event("loads", it.realtimeMs)
        }
    }

    // Media3 1.7.1 supplies wasCanceled, not an error count.
    override fun onLoadError(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData, error: IOException, wasCanceled: Boolean) = guarded(eventTime) {
        loadErrors++
        if (loadErrors == 1L) log("m3o loadError count=$loadErrors canceled=$wasCanceled error=${error.javaClass.name}")
        event("loadErrors", it.realtimeMs, immediate = loadErrors == 1L)
    }

    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) =
        guarded(eventTime) {
            if (!firstFrame) {
                startupMs = renderTimeMs - loadStartedAtMs
                firstFrame = true
                event("firstFrame", it.realtimeMs, immediate = true)
            }
        }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) =
        guarded(eventTime) {
            val first = dropped == 0L && droppedFrames > 0
            dropped += droppedFrames.coerceAtLeast(0)
            event("droppedFrames", it.realtimeMs, immediate = first, count = droppedFrames.coerceAtLeast(0).toLong())
        }

    override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long,
        elapsedSinceLastFeedMs: Long) = guarded(eventTime) {
            underruns++
            event("underruns", it.realtimeMs, immediate = underruns == 1L)
        }

    fun observeBuffering(buffering: Boolean, nowMs: Long) {
        if (buffering && firstFrame && rebufferAtMs == null) {
            rebufferAtMs = nowMs
            rebufferCount++
        }
        rebufferAtMs?.let { maxRebufferMs = maxOf(maxRebufferMs, nowMs - it) }
        if (!buffering && rebufferAtMs != null) {
            rebufferAtMs = null
            event("recovery", nowMs, immediate = true)
        }
    }

    fun summary(reason: String = "exit") {
        val aggregate = window.drain(lastEventMs)
        runCatching {
            log("m3o stats startup=$startupMs rebuffer=$rebufferCount/${maxRebufferMs}ms " +
                "dropped=$dropped underrun=$underruns bw=%.1fMbps".format(Locale.US, bandwidthBps / 1_000_000.0) +
                " reason=$reason $aggregate droppedLogs=${AppLog.droppedCount()}")
        }
    }
}
