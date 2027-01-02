package com.lumina.tv

import com.lumina.tv.data.TimelinePosition
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.NextEpisodeResult
import com.lumina.tv.diag.PageLog
import com.lumina.tv.player.*
import com.lumina.tv.ui.screens.rememberHomeHeroItems
import com.lumina.tv.ui.screens.pickHeroItems
import com.lumina.tv.ui.screens.playbackContinuationPaused
import com.lumina.tv.ui.screens.media3DesiredPlayingAfterChange
import com.lumina.tv.ui.screens.media3AudioOnlyReady
import com.lumina.tv.ui.screens.isDefinitelyNonMediaResponse
import com.lumina.tv.ui.screens.media3AudioOffloadPreferences
import com.lumina.tv.ui.screens.m3oBufferPlan
import androidx.media3.common.Player
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import org.json.JSONObject
import com.lumina.tv.player.erika.ErikaFailure
import com.lumina.tv.player.erika.ErikaFailureKind
import com.lumina.tv.player.erika.ErikaOpenProbe
import com.lumina.tv.player.erika.ErikaStage
import com.lumina.tv.player.erika.freezeErikaFailure
import com.lumina.tv.ui.screens.player.erikaFailureLogLine
import com.lumina.tv.ui.screens.player.erikaPlaybackHeaders

/** E4 uses the same recovery and control decisions as the app, without a device or credentials. */
object E4Checks {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        containerFallbacks()
        stopSamples()
        heroRecomposition()
        decoderLifetimes()
        retirementPermits()
        playbackSpeeds()
        creditsCountdowns()
        continuationPauseIntent()
        audioOnlyReady()
        directMimeAndOffload()
        bufferBounds()
        pathFailureScope()
        erikaFailureSnapshot()
        watchdogEndWait()
        audioModeEngineOrder()
        println("E4 PASS: container transcoding, Stop sample gate, real Compose hero recomposition, decoder lifetimes, boost/selection/reload, countdown cancellation/resume and soft-mode engine exclusions")
    }

    private fun containerFallbacks() {
        val path = PlaybackPath("blurayiso", "media3", PlaybackDelivery.DIRECT_PLAY, "1", "auto")
        for (serverSupportsTranscoding in listOf(false, true)) {
            val failures = PlaybackPathFailures()
            failures.record(PlaybackPathFailure(path, PlaybackFailureReason.PARSING, 1, "container-unsupported"))
            val source = JSONObject().put("Id", "blurayiso")
                .put("SupportsTranscoding", serverSupportsTranscoding).put("TranscodingUrl", "/transcode.m3u8")
            val info = JSONObject().put("MediaSources", org.json.JSONArray().put(source)).toString()
            val canTranscode = serverTranscodingAvailable(playbackSourceJson(info, "blurayiso"))
            check(canTranscode == serverSupportsTranscoding)
            val expected = if (canTranscode) ContainerRecovery.TRANSCODE else ContainerRecovery.TERMINAL
            check(containerRecovery(canTranscode, transcodeTried = false) == expected)
            check(containerRecovery(canTranscode, transcodeTried = true) == ContainerRecovery.TERMINAL)
            check(failures.excludes(path))
        }
        check(!serverTranscodingAvailable(null))
        check(!serverTranscodingAvailable(JSONObject().put("SupportsTranscoding", true)))
        check(!serverTranscodingAvailable(JSONObject().put("SupportsTranscoding", true).put("TranscodingUrl", "")))
        check(!serverTranscodingAvailable(JSONObject().put("SupportsTranscoding", false).put("TranscodingUrl", "/exists")))
        check(playbackSourceJson("invalid", "source") == null)
        check(playbackSourceJson("{\"MediaSources\":[]}", "source") == null)
    }

    private fun stopSamples() {
        val reports = mutableListOf<TimelinePosition>()
        var skips = 0
        fun stop(observed: Long?, last: Long?) = withStopPositionSample(observed, last,
            onMissing = { skips++ }) { reports += TimelinePosition(it, null) }
        stop(null, null)
        check(reports.isEmpty() && skips == 1) // Neither reportStop nor its success diagnostics run.
        stop(4_123L, null)
        stop(null, 6_789L)
        stop(8_001L, 6_789L)
        stop(0L, null) // An observed zero is a real sample, unlike a requested/missing position.
        check(reports.map { it.reportPositionMs } == listOf(4_123L, 6_789L, 8_001L, 0L))
        check(reports.all { it.timelineUnverified && it.playerPositionMs != null } && skips == 1)
    }

    private suspend fun heroRecomposition() = coroutineScope {
        val clock = object : MonotonicFrameClock {
            override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = onFrame(System.nanoTime())
        }
        val recomposer = Recomposer(coroutineContext + clock)
        val runner = launch(clock) { recomposer.runRecomposeAndApplyChanges() }
        val applier = object : AbstractApplier<Unit>(Unit) {
            override fun insertTopDown(index: Int, instance: Unit) = Unit
            override fun insertBottomUp(index: Int, instance: Unit) = Unit
            override fun remove(index: Int, count: Int) = Unit
            override fun move(from: Int, to: Int, count: Int) = Unit
            override fun onClear() = Unit
        }
        val composition = Composition(applier, recomposer)
        val items = (1..12).map { MediaItem("e4-hero-$it", "Hero $it", "Movie", backdropTag = "wide-$it") }
        var unrelated by mutableStateOf(0)
        var latest by mutableStateOf(items.take(4))
        var unavailable by mutableStateOf(emptySet<String>())
        var computations = 0
        var compositions = 0
        var result = emptyList<MediaItem>()
        try {
            composition.setContent {
                unrelated // Simulate focus/scroll/control state changing independently of the inputs.
                compositions++
                result = rememberHomeHeroItems(latest, items, emptyList(), items.take(2), unavailable) { pool, ids, size ->
                    computations++
                    check(pool.map { it.id }.distinct().size == pool.size && size == com.lumina.tv.ui.screens.HomeHeroSpec.COUNT)
                    check(pool.none { it.id in unavailable } && ids == latest.map { it.id }.toSet())
                    pickHeroItems(pool, ids, size)
                }
            }
            val original = result
            val originalLogs = PageLog.tail()
            repeat(12) {
                unrelated++
                Snapshot.sendApplyNotifications()
                yield()
                recomposer.awaitIdle()
                check(result === original && computations == 1)
            }
            check(compositions >= 13 && PageLog.tail() == originalLogs)
            // Recent membership can change while the deduplicated pool stays equal.
            latest = items.takeLast(4)
            Snapshot.sendApplyNotifications()
            yield()
            recomposer.awaitIdle()
            check(computations == 2)
            unavailable = setOf(result.first().id)
            Snapshot.sendApplyNotifications()
            yield()
            recomposer.awaitIdle()
            check(computations == 3 && result.none { it.id in unavailable })
        } finally {
            composition.dispose()
            recomposer.close()
            runner.join()
        }
    }

    private fun decoderLifetimes() {
        val logs = mutableListOf<String>()
        val lifecycle = PlayerLifecycleRegistry(logs::add)
        val preview = Any()
        val playback = Any()
        val erika = Any()
        check(lifecycle.created(preview, "media3", "detail-preview") == 1L)
        check(lifecycle.created(preview, "media3", "detail-preview") == 1L)
        lifecycle.decoderInitialized(preview, "hevc")
        check(lifecycle.liveVideoDecoders == 1)
        check(lifecycle.created(playback, "media3", "playback") == 2L)
        lifecycle.decoderInitialized(playback, "hevc")
        check(lifecycle.liveVideoDecoders == 2 && logs.any { it.startsWith("decoder: overlap count=2") })
        lifecycle.decoderReleased(preview, "hevc")
        lifecycle.decoderReleased(preview, "hevc") // Late/duplicate release cannot underflow.
        lifecycle.released(preview, "navigation")
        check(lifecycle.liveVideoDecoders == 1)
        lifecycle.released(playback, "exit") // Teardown may suppress the final analytics callback.
        lifecycle.decoderReleased(playback, "hevc")
        check(lifecycle.liveVideoDecoders == 0)
        check(lifecycle.created(erika, "erika", "playback") == 3L)
        lifecycle.released(erika, "exit")
        lifecycle.released(erika, "duplicate")
        check(logs.count { it.startsWith("playerLifecycle event=create") } == 3)
        check(logs.count { it.startsWith("playerLifecycle event=release") } == 3)
        logs.clear()
        // The fixed navigation order retires the preview before preparing the main video.
        lifecycle.created(preview, "media3", "detail-preview")
        lifecycle.decoderInitialized(preview, "hevc")
        lifecycle.released(preview, "navigation")
        lifecycle.created(playback, "media3", "playback")
        lifecycle.decoderInitialized(playback, "hevc")
        lifecycle.released(playback, "exit")
        check(lifecycle.liveVideoDecoders == 0 && logs.none { it.startsWith("decoder: overlap") })
    }

    fun checkRetirementPermits() = runBlocking { retirementPermits() }

    private suspend fun CoroutineScope.retirementPermits() {
        val delayedFence = LoadRetirementFence()
        val delayedRetirement = LoadRetirement()
        delayedFence.track(delayedRetirement)
        val delayedWait = async { delayedFence.awaitPermit() }
        delay(3_050L)
        check(!delayedWait.isCompleted && delayedRetirement.outcome == RetirementOutcome.Pending)
        delayedRetirement.succeed()
        check(delayedWait.await().isValid())

        val neverFence = LoadRetirementFence()
        val neverRetires = LoadRetirement()
        neverFence.track(neverRetires)
        check(withTimeoutOrNull(50L) { neverFence.awaitPermit() } == null)
        check(neverRetires.outcome == RetirementOutcome.Pending)

        val cleanupIo = LoadScopedIo("cleanup-fails", { true }, {})
        val cleanupRetirement = cleanupIo.retire { throw IllegalStateException("injected destroy failure") }
        val cleanupFence = LoadRetirementFence().apply { track(cleanupRetirement) }
        val cleanupOutcome = cleanupRetirement.await()
        check(cleanupOutcome is RetirementOutcome.Failed)
        val cleanupBlock = runCatching { cleanupFence.awaitPermit() }.exceptionOrNull()
        check(cleanupBlock is RetirementBlockedException)

        val cancelFence = LoadRetirementFence()
        val cancelRetirement = LoadRetirement()
        cancelFence.track(cancelRetirement)
        val cancelledWait = async { cancelFence.awaitPermit() }
        yield()
        cancelledWait.cancelAndJoin()
        check(cancelRetirement.outcome == RetirementOutcome.Pending)
        cancelRetirement.succeed()
        check(cancelFence.awaitPermit().isValid())

        val staleFence = LoadRetirementFence()
        val staleRetirement = LoadRetirement()
        staleFence.track(staleRetirement)
        val coordinator = PlaybackLoadCoordinator()
        val oldGeneration = coordinator.beginLoad("A")
        val delayedGrant = async {
            coordinator.grantPermit(oldGeneration, staleFence.awaitPermit())
        }
        yield()
        val currentGeneration = coordinator.beginLoad("B")
        staleRetirement.succeed()
        check(delayedGrant.await() == null) // Late retirement success cannot revive an old generation.
        val currentPermit = checkNotNull(coordinator.grantPermit(currentGeneration, staleFence.awaitPermit()))
        check(coordinator.commit(currentPermit) { })
        val switchedGeneration = coordinator.beginLoad("C")
        check(!coordinator.commit(currentPermit) { error("stale commit") })
        val switchedPermit = checkNotNull(coordinator.grantPermit(switchedGeneration, staleFence.awaitPermit()))
        check(coordinator.commit(switchedPermit) { })

        val lifecycle = PlayerLifecycleRegistry { }
        val exo = Any()
        lifecycle.created(exo, "media3", "playback")
        lifecycle.decoderInitialized(exo, "hevc")
        val decoderFence = LoadRetirementFence()
        Media3DecoderRetirements.decoderInitialized(exo, "hevc")
        val decoderRetirement = Media3DecoderRetirements.begin(exo)
        decoderFence.track(decoderRetirement)
        Media3DecoderRetirements.finish(exo, decoderRetirement)
        check(withTimeoutOrNull(50L) { decoderFence.awaitPermit() } == null)
        val warnings = mutableListOf<String>()
        val blocked = runCatching {
            decoderFence.awaitLoadPermit(20, 30) { warnings += it }
        }.exceptionOrNull()
        check(blocked is RetirementBlockedException && warnings == listOf("waiting", "blocked"))
        check("hevc" in Media3DecoderRetirements.pendingDecoders())
        var visibleError = ""
        check(com.lumina.tv.ui.screens.finishPlaybackLoadFailure(blocked, { true }, {}, {}, ::sampleString) { visibleError = it })
        check(visibleError.contains("未能确认释放") && !decoderRetirement.isCompleted)
        Media3DecoderRetirements.decoderReleased(exo, "other")
        check(!decoderRetirement.isCompleted)
        lifecycle.decoderReleased(exo, "hevc")
        Media3DecoderRetirements.decoderReleased(exo, "hevc")
        Media3DecoderRetirements.decoderReleased(exo, "hevc")
        check(decoderFence.awaitLoadPermit { error("already retired") }.isValid())
        check(decoderFence.awaitPermit().isValid())
    }

    private fun playbackSpeeds() {
        for (selected in listOf(0.75f, 1f, 1.5f, 2f)) {
            val user = PlaybackSpeedState(selected)
            val boosted = user.boost(true)
            check(boosted.userSpeed == selected && boosted.effectiveSpeed == 3f)
            val released = boosted.boost(false)
            check(released.userSpeed == selected && released.effectiveSpeed == selected)
            val menuDuringBoost = boosted.select(1.25f)
            check(!menuDuringBoost.boostActive && menuDuringBoost.userSpeed == 1.25f && menuDuringBoost.effectiveSpeed == 1.25f)
            check(menuDuringBoost.boost(false).effectiveSpeed == 1.25f)
            val newLoad = boosted.forNewLoad()
            check(!newLoad.boostActive && newLoad.userSpeed == selected && newLoad.effectiveSpeed == selected)
            val persistedUserSpeed = menuDuringBoost.userSpeed
            check(PlaybackSpeedState(persistedUserSpeed).effectiveSpeed == 1.25f) // New episode/controller.
        }
    }

    private suspend fun creditsCountdowns() = coroutineScope {
        val ticks = Channel<Unit>(Channel.UNLIMITED)
        val logs = mutableListOf<String>()
        val completed = mutableListOf<String>()
        val countdown = CreditsCountdown<String>(this, logs::add) { ticks.receive() }
        var playing = true
        var lookups = 0
        fun start() = countdown.start(3, next = { lookups++; NextEpisodeResult.Found("next") }, canContinue = { playing }, onComplete = completed::add)
        suspend fun tick() { ticks.send(Unit); yield() }
        val window = creditsWindowStartMs(600_000L, 580_000L, 30)
        check(window == 580_000L && creditsWindowStartMs(600_000L, null, 30) == 570_000L)
        check(creditsWindowStartMs(600_000L, 700_000L, 30) == 570_000L)
        check(creditsWindowStartMs(600_000L, null, 0) == null)
        start() // Natural entry starts once.
        yield()
        check(countdown.remainingSeconds == 3 && countdown.active && lookups == 1)
        start()
        yield()
        check(lookups == 1)
        check(!shouldCancelCreditsForSeek(570_000L, 590_000L, window, chapter = false)) // Forward into credits.
        check(!shouldCancelCreditsForSeek(595_000L, 590_000L, window, chapter = false)) // Backward within credits.
        check(!shouldCancelCreditsForSeek(595_000L, 579_500L, window, chapter = false)) // Boundary jitter.
        tick()
        check(countdown.remainingSeconds == 2)
        playing = false
        countdown.cancel("pause")
        yield()
        check(countdown.remainingSeconds == 0 && countdown.nextItem == null && !countdown.active && completed.isEmpty())
        playing = true // Resume while still in the window starts a full fresh countdown.
        start()
        yield()
        check(countdown.remainingSeconds == 3 && lookups == 2)
        tick()
        check(countdown.remainingSeconds == 2)
        check(shouldCancelCreditsForSeek(590_000L, 540_000L, window, chapter = false))
        countdown.cancel("seek-before-credits")
        yield()
        check(countdown.remainingSeconds == 0 && !countdown.active && completed.isEmpty())
        start()
        yield()
        check(shouldCancelCreditsForSeek(590_000L, 579_500L, window, chapter = true))
        check(!shouldCancelCreditsForSeek(590_000L, 585_000L, window, chapter = true))
        countdown.cancel("chapter-before-credits")
        yield()
        check(completed.isEmpty())
        start()
        yield()
        countdown.cancel("remote-key", allowRestart = false)
        start()
        yield()
        check(countdown.remainingSeconds == 0 && !countdown.active)
        countdown.cancel("load")
        start()
        yield()
        tick(); tick(); tick()
        check(completed == listOf("next") && countdown.remainingSeconds == 0)
        check(logs.any { it.contains("reason=pause") } && logs.any { it.contains("reason=seek-before-credits") })

        // A cancelled lookup cannot later revive a countdown, even if the lookup ignores cancellation.
        val lookupStarted = CompletableDeferred<Unit>()
        val lookupResult = CompletableDeferred<String>()
        val slow = CreditsCountdown<String>(this, logs::add) { ticks.receive() }
        slow.start(3, next = {
            lookupStarted.complete(Unit)
            NextEpisodeResult.Found(withContext(NonCancellable) { lookupResult.await() })
        }, canContinue = { true }, onComplete = { error("Cancelled lookup completed playback") })
        lookupStarted.await()
        slow.cancel("pause-during-lookup")
        lookupResult.complete("late-next")
        yield()
        check(!slow.active && slow.remainingSeconds == 0 && slow.nextItem == null)
        ticks.close()
    }

    private fun continuationPauseIntent() {
        check(!playbackContinuationPaused(true, enginePlaying = false, naturallyEnded = true))
        check(playbackContinuationPaused(false, enginePlaying = false, naturallyEnded = true))
        check(playbackContinuationPaused(true, enginePlaying = false, naturallyEnded = false))
        for (reason in listOf(Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
            Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
            Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE,
            Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG)) {
            check(!media3DesiredPlayingAfterChange(true, false, reason))
        }
        check(media3DesiredPlayingAfterChange(true, false, Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM))
        check(media3DesiredPlayingAfterChange(true, false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST))
        check(!media3DesiredPlayingAfterChange(false, true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST))
    }

    private fun audioOnlyReady() {
        check(media3AudioOnlyReady(hasVideo = false, hasSelectedAudio = true))
        check(!media3AudioOnlyReady(hasVideo = true, hasSelectedAudio = true))
        check(!media3AudioOnlyReady(hasVideo = false, hasSelectedAudio = false)) // Empty/unknown tracks are not audio-only.
    }

    private fun directMimeAndOffload() {
        for (type in listOf("video/mp4", "audio/mpeg", "application/ogg", "application/vnd.apple.mpegurl",
            "application/x-mpegURL", "application/dash+xml", "application/octet-stream", "text/xml", "text/vtt",
            "text/unknown", "", "application/unknown")) {
            check(!isDefinitelyNonMediaResponse(type)) { type }
        }
        for (type in listOf("text/html; charset=utf-8", "image/jpeg", "application/json", "TEXT/PLAIN")) {
            check(isDefinitelyNonMediaResponse(type)) { type }
        }
        val enabled = androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        val disabled = androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED
        check(media3AudioOffloadPreferences("passthrough").audioOffloadMode == enabled)
        for (mode in listOf("auto", "soft")) check(media3AudioOffloadPreferences(mode).audioOffloadMode == disabled)
    }

    private fun bufferBounds() {
        for ((mem, backSec, ceilingMb) in listOf(Triple(2048, 10, 64), Triple(4096, 20, 160), Triple(8192, 30, 256))) {
            for (highBitrate in listOf(false, true)) for (fastStart in listOf(false, true)) {
                val plan = m3oBufferPlan(mem, highBitrate, fastStart)
                check(plan.backSec * 1000 == backSec * 1000 && plan.backSec * 1000 in 10_000..30_000)
                check(plan.targetBytes in 1..(ceilingMb * 1024 * 1024))
                check(plan.maxMs >= plan.minMs && plan.minMs >= plan.afterRebufferMs)
            }
        }
        check(m3oBufferPlan(0, false, true).targetBytes <= 160 * 1024 * 1024)
    }

    private fun pathFailureScope() {
        val path = PlaybackPath("source", "erika", PlaybackDelivery.DIRECT_PLAY, "dts", "auto")
        for (reason in listOf(PlaybackFailureReason.HTTP, PlaybackFailureReason.LOAD)) {
            val failures = PlaybackPathFailures()
            failures.recordEngineFailure(PlaybackPathFailure(path, reason, 1, "one request failed"))
            check(failures.excludes(path))
            check(!failures.excludes(path.copy(delivery = PlaybackDelivery.TRANSCODE)))
            check(!failures.excludes(path.copy(delivery = PlaybackDelivery.DIRECT_STREAM)))
            check(!failures.excludes(path.copy(audioTrack = "aac")))
            check(!failures.excludes(path.copy(requestVariant = 1)))
            check(!failures.excludes(path.copy(sourceId = "other")))
        }
        val failures = PlaybackPathFailures()
        failures.recordEngineFailure(PlaybackPathFailure(path, PlaybackFailureReason.INITIALIZATION, 1, "native init failed"))
        check(failures.excludes(path))
        check(!failures.excludes(path.copy(delivery = PlaybackDelivery.TRANSCODE))) // M03: exact-path evidence cannot poison another delivery.
        check(!failures.excludes(path.copy(engine = "media3")))
        failures.clearForManualRetry()
        check(!failures.excludes(path))
    }

    private fun erikaFailureSnapshot() {
        val phases = JSONObject()
        val probe = ErikaOpenProbe(2.0, "1920x1080", 10L, 25L, 2, 4)
            .record("attach", 0).record("open", 0).record("drainEvents", 5)
            .record("refreshTracks", 0).record("tracks", 3)
        val url = "https://private.test/hidden?token=secret"
        val headers = erikaPlaybackHeaders(url, mapOf("X-Emby-Authorization" to "private", "X-Emby-Token" to "secret",
            "X-MediaBrowser-Token" to "hidden", "Range" to "bytes=0-"))
        val failure = ErikaFailure(ErikaFailureKind.HTTP_STATUS, operation = "tracks", status = 3, httpStatus = 403,
            rawMessage = "HTTP 403\r\nBearer secret api_key=hidden " + "x".repeat(310) + " $url")
        fun freeze(id: String, gen: Int, error: ErikaFailure = failure) = freezeErikaFailure(phases, id, gen, ErikaStage.OPEN,
            error, url, headers.keys, 345L, probe.copy(httpStatus = error.httpStatus), 85L, """{"renderedFrames":0}""")
        val first = checkNotNull(freeze("a", 7))
        val later = failure.copy(httpStatus = 503, rawMessage = "HTTP error 503 $url")
        check(freeze("a", 7, later) == null)
        check(phases.getJSONObject("erikaFailure").getInt("httpStatus") == 403)
        val snapshot = JSONObject(first)
        check(snapshot.getString("stage") == "OPEN" && snapshot.isNull("exception") && snapshot.isNull("firstFailure"))
        val line = erikaFailureLogLine(failure)
        check(line.startsWith("Erika open failed operation=tracks status=3 http=403 msg=HTTP 403"))
        check(line.length == 300 && '\n' !in line && '\r' !in line)
        check(snapshot.getString("rawMessage").length == 320)
        check(listOf("private", "secret", "hidden", "Bearer", "api_key", "?", "://").none {
            it in first || it in line || it in erikaFailureLogLine(later)
        })
        check(snapshot.getString("urlScheme") == "https" && snapshot.getString("urlHostHash").length == 16)
        check(snapshot.getInt("headerCount") == 4)
        check(snapshot.getJSONArray("headerNames").toString() == org.json.JSONArray(headers.keys.sorted()).toString())
        check(snapshot.getString("surfaceWxH") == "1920x1080" && snapshot.getDouble("surfaceScale") == 2.0)
        check(snapshot.getLong("createToOpenMs") == 15L && snapshot.getLong("openToFailMs") == 60L)
        check(snapshot.getInt("status") == 3 && snapshot.getString("operation") == "tracks")
        check(snapshot.getInt("httpStatus") == 403 && snapshot.getString("kind") == "HTTP_STATUS")
        check(snapshot.getJSONObject("operations").getInt("open") == 0 && snapshot.getJSONObject("operations").getInt("tracks") == 3)
        check(snapshot.getJSONObject("outputStatus").getInt("activeEncoding") == 2)
        check(snapshot.getJSONObject("outputStatus").getInt("fallbackReason") == 4)
        check(snapshot.getJSONObject("statsJson").getInt("renderedFrames") == 0)
        check(JSONObject(checkNotNull(freeze("a", 8, later))).getInt("httpStatus") == 503)
        check(JSONObject(checkNotNull(freeze("b", 8, ErikaFailure(ErikaFailureKind.NETWORK)))).isNull("httpStatus"))
        check(phases.getJSONObject("erikaFailure").getString("sourceId") == "b")
        check(snapshot.getString("sourceId") == "a" && snapshot.getInt("generation") == 7)
    }

    private fun watchdogEndWait() {
        val end = PlaybackWatchdogInput(
            positionMs = 115_000L, durationMs = 120_000L, positionAgeMs = 4_000L,
            bufferedAgeMs = 10_000L, stateAgeMs = 10_000L, bytesUnchangedForMs = 10_000L,
            loadingAgeMs = 10_000L, buffering = false, ready = true, loading = false,
            downloadInProgress = false, playWhenReady = true,
            seeking = false, startupComplete = true, suppressed = false,
        )
        for (buffering in listOf(false, true)) for (loading in listOf(false, true)) {
            val input = end.copy(buffering = buffering, ready = !buffering, loading = loading)
            for (age in listOf(4_000L, 59_999L)) check(playbackWatchdogReason(input.copy(positionAgeMs = age)) == null)
            check(playbackWatchdogReason(input.copy(positionAgeMs = 60_000L)) == WatchdogReason.NO_END)
        }
        check(playbackWatchdogReason(end.copy(positionAgeMs = 60_000L, downloadInProgress = true)) == null)
        check(playbackWatchdogReason(end.copy(positionAgeMs = 60_000L, playWhenReady = false)) == null)
        check(playbackWatchdogReason(end.copy(positionAgeMs = 60_000L, seeking = true)) == null)
        check(playbackWatchdogReason(end.copy(positionMs = 110_000L)) == null) // Inclusive 10s window.
        check(playbackWatchdogReason(end.copy(positionMs = 109_999L)) == WatchdogReason.PLAYING_NO_PROGRESS)
        check(playbackWatchdogReason(end.copy(durationMs = 0L)) == WatchdogReason.PLAYING_NO_PROGRESS)
    }

    private fun audioModeEngineOrder() {
        val path = PlaybackPath("source", "media3", PlaybackDelivery.DIRECT_PLAY, "1", "soft")
        val failures = PlaybackPathFailures()
        check(selectPlaybackEngine("media3", null, path, failures, true) == "media3")
        check(selectPlaybackEngine("auto", "media3", path, failures, true) == "media3")
        failures.record(PlaybackPathFailure(path, PlaybackFailureReason.DECODING, 1, "excluded"))
        check(selectPlaybackEngine("media3", null, path, failures, false) == null)
        check(selectPlaybackEngine("media3", null, path.copy(sourceId = "other"), failures, false) == "media3")
    }
}
