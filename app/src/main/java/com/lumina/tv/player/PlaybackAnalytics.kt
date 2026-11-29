package com.lumina.tv.player

import androidx.media3.common.C
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import com.lumina.tv.diag.PageLog
import java.io.IOException
import java.util.Locale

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
    private var totalLoadMs = 0L
    private var startupMs = 0L
    private var firstFrame = false
    private var dropped = 0L
    private var underruns = 0L
    private var loadErrors = 0L
    private var rebufferCount = 0L
    private var maxRebufferMs = 0L
    private var rebufferAtMs: Long? = null

    private fun guarded(eventTime: AnalyticsListener.EventTime?, action: (AnalyticsListener.EventTime) -> Unit) {
        runCatching {
            val event = eventTime ?: return@runCatching
            val timeline = event.timeline ?: return@runCatching
            if (timeline.isEmpty || !accepts(event)) return@runCatching
            // Window events legitimately have no period. Never dereference a missing period ID.
            event.mediaPeriodId?.let { it.periodUid }
            action(event)
            summary()
        }.onFailure { failure ->
            runCatching { log("m3o analytics callbackFailed=${failure.javaClass.name}") }
        }
    }

    override fun onLoadCompleted(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData) = guarded(eventTime) {
        if (mediaLoadData.dataType == C.DATA_TYPE_MEDIA && loadEventInfo.bytesLoaded > 0 && loadEventInfo.loadDurationMs > 0) {
            totalBytes += loadEventInfo.bytesLoaded
            totalLoadMs += loadEventInfo.loadDurationMs
            bandwidthBps = (totalBytes.toDouble() * 8_000.0 / totalLoadMs).toLong()
        }
    }

    // Media3 1.7.1 supplies wasCanceled, not an error count.
    override fun onLoadError(eventTime: AnalyticsListener.EventTime, loadEventInfo: LoadEventInfo,
        mediaLoadData: MediaLoadData, error: IOException, wasCanceled: Boolean) = guarded(eventTime) {
        loadErrors++
        log("m3o loadError count=$loadErrors canceled=$wasCanceled error=${error.javaClass.name}")
    }

    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) =
        guarded(eventTime) {
            if (!firstFrame) startupMs = (renderTimeMs - loadStartedAtMs).coerceAtLeast(0L)
            firstFrame = true
        }

    override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) =
        guarded(eventTime) { dropped += droppedFrames.coerceAtLeast(0) }

    override fun onAudioUnderrun(eventTime: AnalyticsListener.EventTime, bufferSize: Int, bufferSizeMs: Long,
        elapsedSinceLastFeedMs: Long) = guarded(eventTime) { underruns++ }

    fun observeBuffering(buffering: Boolean, nowMs: Long) {
        if (buffering && firstFrame && rebufferAtMs == null) {
            rebufferAtMs = nowMs
            rebufferCount++
        }
        rebufferAtMs?.let { maxRebufferMs = maxOf(maxRebufferMs, nowMs - it) }
        if (!buffering) rebufferAtMs = null
    }

    fun summary() {
        runCatching {
            log("m3o stats startup=$startupMs rebuffer=$rebufferCount/${maxRebufferMs}ms " +
                "dropped=$dropped underrun=$underruns bw=%.1fMbps".format(Locale.US, bandwidthBps / 1_000_000.0))
        }
    }
}
