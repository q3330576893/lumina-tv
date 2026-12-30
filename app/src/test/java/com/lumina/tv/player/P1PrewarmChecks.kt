package com.lumina.tv.player

import com.lumina.tv.data.*
import fi.iki.elonen.NanoHTTPD
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.*
import java.io.IOException

object P1PrewarmChecks {
    fun run() = runBlocking {
        playbackInfoReuse()
        val coordinator = PlaybackLoadCoordinator("A")
        val fence = LoadRetirementFence()
        var generation = coordinator.beginLoad("A")
        var permit = checkNotNull(coordinator.grantPermit(generation, fence.awaitPermit()))
        var now = 0L
        val state = NextEpisodePrewarm()
        fun begin() = checkNotNull(state.begin(now, generation, permit, coordinator::accepts))
        var lookups = 0
        suspend fun run(token: PrewarmState.Lookup, result: NextEpisodeResult<String>) = runPrewarmLookup(state, token, { now },
            { coordinator.accepts(token.permit) }, { lookups++; result }, { it }, { true })
        repeat(4) { index ->
            val token = begin()
            check(token.attempt == index + 1)
            run(token, NextEpisodeResult.RetryableFailure(IOException("temporary fixture failure")))
            val failed = state.state as PrewarmState.RetryableFailure
            check(state.begin(now, generation, permit, coordinator::accepts) == null)
            now = failed.nextRetryAt
        }
        check(state.begin(now + 60_000, generation, permit, coordinator::accepts) == null && lookups == 4)
        state.resume()
        run(begin(), NextEpisodeResult.Found("episode-2"))
        check(state.state == PrewarmState.Found("episode-2"))
        check(state.begin(now, generation, permit, coordinator::accepts) == null)

        for (boundary in listOf("pause", "background", "source", "generation", "permit", "cancel", "warm-cancel")) {
            state.resume()
            val token = begin()
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var warms = 0
            val job = launch(start = CoroutineStart.UNDISPATCHED) {
                runPrewarmLookup(state, token, { now }, { coordinator.accepts(token.permit) },
                    lookup = {
                        if (boundary != "warm-cancel") { entered.complete(Unit); release.await() }
                        NextEpisodeResult.Found("late")
                    }, id = { it }, warm = {
                        warms++
                        if (boundary == "warm-cancel") { entered.complete(Unit); release.await() }
                        true
                    })
            }
            entered.await()
            when (boundary) {
                "source", "generation" -> generation = coordinator.beginLoad(if (boundary == "source") "B" else "A")
                "permit" -> fence.track(LoadRetirement().also { it.succeed() })
            }
            state.invalidate()
            job.cancelAndJoin()
            release.complete(Unit)
            check(state.state == PrewarmState.Cancelled && !job.isActive)
            check(warms == if (boundary == "warm-cancel") 1 else 0)
            permit = checkNotNull(coordinator.grantPermit(generation, fence.awaitPermit()))
            val next = begin()
            // A finally or completion belonging to the old job cannot erase the new Lookup.
            state.finish(token); state.found(token, "stale"); state.noNext(token)
            check(state.owns(next))
            run(next, NextEpisodeResult.Found("fresh"))
            check(state.state == PrewarmState.Found("fresh"))
        }
        state.resume()
        val invalid = begin()
        runPrewarmLookup(state, invalid, { now }, { false }, { error("must not query") }, { it: String -> it }, { true })
        check(state.state == PrewarmState.Cancelled)
        var cacheWrites = 0
        commitPrewarmResult({ true }) { cacheWrites++ }
        check(runCatching { commitPrewarmResult({ false }) { cacheWrites++ } }.exceptionOrNull() is CancellationException)
        val lateIo = CompletableDeferred<Unit>()
        val startedIo = CompletableDeferred<Unit>()
        val lateJob = launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) { startedIo.complete(Unit); lateIo.await() }
            commitPrewarmResult({ true }) { cacheWrites++ }
        }
        startedIo.await()
        lateJob.cancel()
        lateIo.complete(Unit)
        lateJob.join()
        check(cacheWrites == 1) { "Stale/cancelled warmup populated the target cache" }
        val client = java.io.File("src/main/java/com/lumina/tv/data/EmbyClient.kt").readText()
            .substringAfter("suspend fun prewarmPlayback(").substringBefore("suspend fun getTrickplayFrame")
        check("cacheResult = false" in client && "commitPrewarmResult(isCurrent)" in client)
        state.resume()
        val neverDispatched = begin()
        val cancelledScope = CoroutineScope(Job().also { it.cancel() })
        val unstarted = cancelledScope.launch { error("A cancelled job must never dispatch") }
        state.bind(neverDispatched, unstarted)
        unstarted.join()
        check(state.state == PrewarmState.Cancelled)
        state.resume()
        run(begin(), NextEpisodeResult.NoNext)
        val queriesAtEnd = lookups
        repeat(3) { state.resume(); state.invalidate(); check(state.begin(now, generation, permit, coordinator::accepts) == null) }
        check(state.state == PrewarmState.NoNext && lookups == queriesAtEnd)
        println("P1PrewarmChecks PASS: initial+3 backoffs; resume; pause/background/source/generation/permit cancellation; lookup/warm cleanup; stale writes; NoNext tombstone")
    }

    fun detailProbeLifetime() = runBlocking {
        withTimeout(5_000) {
            val probes = PlaybackProbes(this, graceMs = 150)
            val key = PlaybackProbeKey("last", "A", null, false, 120_000_000L, SourceStrategy())
            val video = MediaStream(0, "Video", "h264", null, null, false, false, null)
            val sources = listOf(MediaSource("A", "A", "mkv", true, true, listOf(video)))
            val release = CompletableDeferred<Unit>()
            val started = mutableListOf<String>()
            val cancelled = mutableListOf<String>()
            val live = mutableSetOf<String>()
            var peak = 0
            fun page(k: PlaybackProbeKey) = async(start = CoroutineStart.UNDISPATCHED) {
                probes.detail(k) {
                    started += k.itemId
                    check(live.add(k.itemId))
                    peak = maxOf(peak, live.size)
                    try {
                        release.await()
                        Result.success(sources)
                    } catch (e: CancellationException) {
                        cancelled += k.itemId
                        throw e
                    } finally {
                        live.remove(k.itemId)
                    }
                }
            }
            repeat(9) { i ->
                val opened = page(key.copy(itemId = "old$i"))
                yield()
                check("old$i" in live)
                opened.cancelAndJoin()
            }
            val last = page(key)
            val duplicate = page(key)
            yield()
            last.cancelAndJoin()
            delay(200)
            check(live == setOf("last") && started.size == 10 && cancelled.size == 9 && peak <= 4)
            duplicate.cancelAndJoin()
            val player = async(start = CoroutineStart.UNDISPATCHED) { probes.take(key) }
            check(probes.take(key) == null)
            delay(200)
            check(player.isActive && live == setOf("last"))
            release.complete(Unit)
            check(player.await() == sources && live.isEmpty() && probes.take(key) == null)
            println("R-C42 PASS starts=${started.size} cancelled=${cancelled.size} peak=$peak duplicate=0 playback=1")

            // Losing an offer must not orphan a live page or a player. Reopening in grace joins it.
            val blocked = CompletableDeferred<Unit>()
            val pending = async(start = CoroutineStart.UNDISPATCHED) {
                probes.detail(key) { blocked.await(); Result.success(sources) }
            }
            yield()
            pending.cancelAndJoin()
            val reopened = async(start = CoroutineStart.UNDISPATCHED) {
                probes.detail(key) { error("second request during grace") }
            }
            probes.offer(key.copy(sourceId = null), sources)
            delay(200)
            check(reopened.isActive)
            blocked.complete(Unit)
            check(reopened.await().getOrThrow() == sources)
            check(probes.take(key) == null && probes.take(key.copy(sourceId = null)) == sources)

            val retired = CompletableDeferred<Unit>()
            val detail = async(start = CoroutineStart.UNDISPATCHED) {
                probes.detail(key) { try { awaitCancellation() } finally { retired.complete(Unit) } }
            }
            yield()
            val cancelledPlayer = async(start = CoroutineStart.UNDISPATCHED) { probes.take(key) }
            detail.cancelAndJoin()
            check(!retired.isCompleted)
            cancelledPlayer.cancelAndJoin()
            retired.await()
        }
    }

    private suspend fun playbackInfoReuse() = coroutineScope {
        val calls = CopyOnWriteArrayList<JSONObject>()
        val index = java.util.concurrent.atomic.AtomicInteger(1)
        class Gate(val playback: Boolean, val fail: Boolean = false) {
            val started = CompletableDeferred<Unit>()
            val release = CountDownLatch(1)
        }
        val gate = AtomicReference<Gate>()
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                check(session.uri == "/Items/ep/PlaybackInfo")
                val body = mutableMapOf<String, String>()
                session.parseBody(body)
                val input = JSONObject(body.getValue("postData"))
                calls += input
                val block = gate.get()?.takeIf { it.playback == input.getBoolean("IsPlayback") }
                if (block != null && gate.compareAndSet(block, null)) {
                    block.started.complete(Unit)
                    check(block.release.await(5, TimeUnit.SECONDS))
                    if (block.fail) return newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "application/json", "{}")
                }
                val audio = index.get()
                return newFixedLengthResponse(Response.Status.OK, "application/json",
                    """{"PlaySessionId":"play","MediaSources":[{"Id":"A","SupportsDirectPlay":true,
                    "DefaultAudioStreamIndex":$audio,"DefaultSubtitleStreamIndex":3,"MediaStreams":[
                    {"Type":"Video","Index":0,"Codec":"h264"},{"Type":"Audio","Index":$audio,"Codec":"aac"},
                    {"Type":"Subtitle","Index":3,"Codec":"srt"}]}]}""")
            }
        }.apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
        val previous = com.lumina.tv.AppRuntime.prefs
        com.lumina.tv.AppRuntime.prefs = null
        val client = EmbyClient("http://127.0.0.1:${server.listeningPort}", userId = "q1")
        val item = MediaItem("ep", "Episode", "Episode")
        val request = PlaybackRequestKey("ep", false, "A", null, false, 120_000_000L, SourceStrategy(),
            PlaybackStartIntent.Resume, 0L, false, false, false)
        suspend fun prepare(key: PlaybackRequestKey = request) = client.preparePlaybackStart(key, null, null, true)
        suspend fun resolve(preparation: PlaybackPreparation) = preparation.awaitTarget() ?: client.resolvePlayback(
            item, mediaSourceId = "A", preparedTracks = preparation.tracks)
        fun requests() = calls.map { it.getBoolean("IsPlayback") }
        try {
            client.getDetailMediaSources("ep", "A")
            val first = prepare()
            val normal = resolve(first)
            check(first.tracks.reusedProbe && requests() == listOf(false, true))
            check(normal.source.id == "A" && normal.audioStreamIndex == 1 && normal.trackIntent?.subtitleIndex == 3)
            check(calls.last().getInt("AudioStreamIndex") == 1 && calls.last().getInt("SubtitleStreamIndex") == 3)
            check(!prepare().tracks.reusedProbe && requests().last() == false)

            val key = request.probeKey()
            var time = 0L
            val probes = PlaybackProbes(this) { time }
            val sources = first.tracks.availableSources
            probes.offer(key, sources)
            for (other in listOf(key.copy(itemId = "other"), key.copy(sourceId = "B"), key.copy(audioIndex = 2),
                key.copy(forceTranscode = true), key.copy(maxStreamingBitrate = 40_000_000),
                key.copy(strategy = SourceStrategy(bitrate = NumericPref.HIGH)))) check(probes.take(other) == null)
            time = 30_000L
            check(probes.take(key) == null)
            val a = sources.single()
            check(!key.accepts(listOf(a.copy(streams = a.streams + a.audioStreams))))
            check(!key.accepts(listOf(a.copy(id = "other"))))
            check(!normal.copy(audioStreamIndex = 2).matches(first.tracks.intent))
            val removedAudio = a.copy(streams = a.streams.filterNot { it.type == "Audio" })
            check(!first.tracks.accepts(removedAudio, reducedOutput = false))
            check(first.tracks.accepts(removedAudio, reducedOutput = true))
            check(!first.tracks.accepts(a.copy(defaultAudioStreamIndex = 2), reducedOutput = false))

            val cached = client.resolvePlayback(item, mediaSourceId = "A", preparedTracks = first.tracks, cacheResult = true)
            fun lookup(id: String, audio: Int) = client.cachedPlaybackTarget("ep", false, id, audio, false,
                startIntent = PlaybackStartIntent.Resume, requestedPositionMs = 0L, trackIntent = first.tracks.intent)
            check(lookup("B", 1) == null && lookup("A", 2) == null)
            check(lookup("A", 1) === cached && lookup("A", 1) == null)

            val dts = com.lumina.tv.data.PlaybackCapabilities(declareDtsDirectPlay = true)
            fun audioCodecs() = calls.last().getJSONObject("DeviceProfile").getJSONArray("DirectPlayProfiles")
                .getJSONObject(0).getString("AudioCodec").split(',')
            client.prewarmPlayback(item, sourceId = "A", capabilities = dts)
            check("dts" in audioCodecs())
            val fresh = prepare()
            check(fresh.awaitTarget() == null)
            check(client.cachedPlaybackTarget("ep", false, "A", 1, false, startIntent = request.startIntent,
                requestedPositionMs = 0, trackIntent = fresh.tracks.intent) == null)
            resolve(fresh)
            check("dts" !in audioCodecs())
            check(request.probeKey() != request.copy(capabilities = dts).probeKey())


            val next = item.copy(positionTicks = 91_239_999L)
            val resume = request.copy(sourceId = null, requestedPositionMs = 9_123L)
            val resolvedKey = resume.forTracks(first.tracks.intent)
            check(resolvedKey == resume.copy(audioStreamIndex = 1, sourceId = "A").forTracks(first.tracks.intent))
            for (other in listOf(resume.copy(startIntent = PlaybackStartIntent.FromStart),
                resume.copy(requestedPositionMs = 0), resume.copy(forceDirect = true), resume.copy(forceTranscode = true),
                resume.copy(maxStreamingBitrate = 40_000_000L), resume.copy(strategy = SourceStrategy(bitrate = NumericPref.HIGH)),
                resume.copy(manualAudioSelection = true))) check(other.forTracks(first.tracks.intent) != resolvedKey)
            check(playbackTargetFresh(1000, 120_999) && !playbackTargetFresh(1000, 121_000) && !playbackTargetFresh(1000, 999))
            fun consume(tracks: PreparedPlaybackTracks, audio: Int? = tracks.intent.audioIndex) =
                client.cachedPlaybackTarget("ep", false, null, audio, false, startIntent = resume.startIntent,
                    requestedPositionMs = resume.requestedPositionMs, trackIntent = tracks.intent)
            for (newLookup in listOf(false, true)) {
                calls.clear()
                client.prewarmPlayback(next)
                // Manual switch or a new automatic next-episode inventory handed to the player.
                if (newLookup) client.getDetailMediaSources("ep", null)
                val ready = prepare(resume).tracks
                check(consume(ready, 2) == null)
                val hit = checkNotNull(consume(ready))
                check(hit.trackIntent == ready.intent && hit.startPositionMs == 9_123L && hit.audioStreamIndex == 1)
                check(consume(ready) == null && requests() == listOf(false, true, false))
            }
            client.prewarmPlayback(next)
            index.set(2)
            val different = prepare(resume).tracks
            check(different.intent.audioIndex == 2 && consume(different) == null)
            index.set(1)
            client.prewarmPlayback(next)
            val independent = prepare(resume.copy(requestedPositionMs = 0L)).tracks
            check(consume(independent) == null)
            check(consume(prepare(resume).tracks) != null)

            calls.clear()
            val pending = Gate(false).also(gate::set)
            val detail = async { client.getDetailMediaSources("ep", "A") }
            withTimeout(5_000) { pending.started.await() }
            val player = async { prepare() }
            pending.release.countDown()
            check(player.await().tracks.availableSources == detail.await() && requests() == listOf(false))

            calls.clear()
            val handoff = Gate(false).also(gate::set)
            val leaving = async { client.getDetailMediaSources("ep", "A") }
            withTimeout(5_000) { handoff.started.await() }
            leaving.cancelAndJoin()
            val playback = async { prepare() }
            delay(450)
            handoff.release.countDown()
            check(playback.await().tracks.reusedProbe && requests() == listOf(false))

            calls.clear()
            client.getDetailMediaSources("ep", "A")
            index.set(2)
            val changed = resolve(prepare())
            check(changed.audioStreamIndex == 2 && requests() == listOf(false, true, false, true))
            check(calls.last().getInt("AudioStreamIndex") == 2)
            index.set(1)
            for (fail in listOf(false, true)) {
                calls.clear()
                val post = Gate(true, fail).also(gate::set)
                val warm = async { runCatching { client.prewarmPlayback(item, "A") } }
                withTimeout(5_000) { post.started.await() }
                val shared = prepare()
                check(shared.pending != null)
                post.release.countDown()
                val joined = resolve(shared)
                check(warm.await().isFailure == fail)
                check(joined.url == normal.url && joined.source == normal.source && joined.trackIntent == shared.tracks.intent)
                check(requests() == if (fail) listOf(false, true, true) else listOf(false, true))
                check(client.cachedPlaybackTarget("ep", false, "A", 1, false, startIntent = PlaybackStartIntent.Resume,
                    requestedPositionMs = 0L, trackIntent = shared.tracks.intent) == null)
            }
        } finally {
            client.close()
            server.stop()
            com.lumina.tv.AppRuntime.prefs = previous
        }
        println("PlaybackInfo PASS detail handoff, expiry, track validation, in-flight prewarm and failure retry")
    }
}
