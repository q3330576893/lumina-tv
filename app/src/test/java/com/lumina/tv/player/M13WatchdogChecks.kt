package com.lumina.tv.player

/** Buffer quantity separates renderer stalls from transport stalls without bypassing EOF guards. */
object M13WatchdogChecks {
    fun run() {
        val input = PlaybackWatchdogInput(
            positionMs = 1_000, durationMs = 3_600_000, bufferedPositionMs = 727_799,
            positionAgeMs = 7_000, bufferedAgeMs = 4_000, stateAgeMs = 7_000,
            bytesUnchangedForMs = 4_000, loadingAgeMs = 10_000,
            buffering = true, ready = false, loading = true, downloadInProgress = false,
            mpvLoad = false, playWhenReady = true, seeking = false, startupComplete = true, suppressed = false,
        )
        check(playbackWatchdogReason(input) == WatchdogReason.RENDER_STALL)
        check(playbackWatchdogReason(input.copy(loading = false)) == WatchdogReason.RENDER_STALL)
        check(playbackWatchdogReason(input.copy(bufferedPositionMs = 12_000)) == WatchdogReason.BUFFERING_NO_PROGRESS)
        check(playbackWatchdogReason(input.copy(bufferedPositionMs = null)) == WatchdogReason.BUFFERING_NO_PROGRESS)
        check(playbackWatchdogReason(input.copy(positionMs = null)) == WatchdogReason.BUFFERING_NO_PROGRESS)
        check(playbackWatchdogReason(input.copy(stateAgeMs = 5_999)) == null)
        check(playbackWatchdogReason(input.copy(downloadInProgress = true)) == null)
        val nearEnd = input.copy(durationMs = 11_000)
        check(playbackWatchdogReason(nearEnd.copy(positionAgeMs = 59_999)) == null)
        check(playbackWatchdogReason(nearEnd.copy(positionAgeMs = 60_000)) == WatchdogReason.NO_END)
        check(playbackWatchdogReason(input.copy(startupComplete = false)) == null)
        check(playbackWatchdogReason(input.copy(suppressed = true)) == null)
        check(playbackWatchdogReason(input.copy(seeking = true)) == null)
        check(playbackWatchdogReason(input.copy(loadingAgeMs = 7_999)) == null)
        check(playbackWatchdogReason(input.copy(playWhenReady = false)) == null)
        val watchdog = PlaybackWatchdog()
        val identity = WatchdogLoadIdentity(2)
        val timeline = WatchdogTimelineSample(identity, 1_000, 3_600_000)
        fun tick(now: Long) = watchdog.onTick(timeline, identity, 727_799, 2, true, false,
            bytesLoaded = 1_000, isLoading = true, nowMs = now)
        check(tick(0) == null)
        check(tick(8_000) == WatchdogReason.RENDER_STALL)
        println("M13WatchdogChecks PASS: 727799 -> RENDER_STALL; 12000/unknown -> BUFFERING_NO_PROGRESS; EOF + startup/suppression/seek guards retained; sampled value wired")
    }
}
