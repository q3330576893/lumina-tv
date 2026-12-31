package com.lumina.tv

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.MediaSource
import com.lumina.tv.data.PlaybackInfoCapture
import com.lumina.tv.data.PlaybackMode
import com.lumina.tv.data.PreparedPlaybackTracks
import com.lumina.tv.data.RequestTimeoutException
import com.lumina.tv.data.TimelineOrigin
import com.lumina.tv.data.resolvePlaybackTrackIntent
import com.lumina.tv.data.withRequestBudget
import com.lumina.tv.diag.DiagExporter
import com.lumina.tv.player.PlaybackLoadDetails
import com.lumina.tv.player.PlaybackLoadKey
import com.lumina.tv.ui.screens.SEARCH_REQUEST_TIMEOUT_SECONDS
import com.lumina.tv.ui.screens.UserFlagMutation
import com.lumina.tv.ui.screens.finishPlaybackLoadFailure
import com.lumina.tv.ui.screens.runSearchPageRequest
import com.lumina.tv.ui.screens.searchErrorPresentation
import com.lumina.tv.ui.screens.searchFailureMessage
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile

object B16Checks {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        val failures = mutableListOf<String>()
        suspend fun verify(label: String, checkScenario: suspend () -> Unit) {
            try {
                checkScenario()
                println("B16 PASS $label")
            } catch (failure: IllegalStateException) {
                println("B16 FAIL $label: ${failure.message}")
                failures += label
            }
        }
        withTimeout(45_000L) {
            // Cold HTTP fixture setup can block runBlocking past both the 20ms and 500ms deadlines.
            verify("W1 nested timeout and successful null") { budgetOwnership() }
            // Exercise the real 20s and 8s budgets in parallel.
            val playback = async { verify("W1 PlaybackInfo deadline") { deadline() } }
            val first = async { verify("W1 search first page deadline") { deadline(0) } }
            val append = async { verify("W1 search append deadline") { deadline(40) } }
            val cancellations = async {
                for (startIndex in listOf(null, 0, 40)) {
                    verify("W1 Back during Retry-After (startIndex=$startIndex)") { cancelled(startIndex) }
                    verify("W1 caller deadline during Retry-After (startIndex=$startIndex)") { callerTimeout(startIndex) }
                }
            }
            verify("W17 three exports and stale load keys") { diagnosticOwnership() }
            verify("W-B3 user flag thrown and returned failures") { userFlagFailures() }
            verify("W-B3 user flag cancellation rollback") { userFlagCancellation() }
            verify("W-B3 bounded identity-based crash causes") { crashCauseChains() }
            playback.await()
            first.await()
            append.await()
            cancellations.await()
        }
        check(failures.isEmpty()) { failures.joinToString() }
        println("B16 PASS: request deadline ownership and load-bound diagnostics")
    }

    private suspend fun deadline(startIndex: Int? = null) {
        Fixture { new429() }.use { fixture ->
            val page = RequestPage(startIndex)
            withTimeout(3_000L) { page.load(fixture) }
            fixture.assertCallClosed(startIndex)
            val failure = page.failure
            check(failure is RequestTimeoutException && failure.budgetMs == if (startIndex == null) 20_000L else 8_000L)
            check(failure.retryReason?.contains("HTTP 429 Retry-After") == true)
            check(page.message?.contains("超时") == true && page.message?.contains("重试") == true && !page.loading)
            if (startIndex == null) check(!page.targetPresent)
            if (startIndex == 40) {
                check(page.searchResults.single().id == "kept-result")
                check(page.searchPresentation.primary == null && page.searchPresentation.append == page.message)
            } else if (startIndex == 0) {
                check(page.searchResults.isEmpty() && page.searchPresentation.primary == page.message)
            }
        }
    }

    private suspend fun cancelled(startIndex: Int?) = coroutineScope {
        Fixture { new429("4") }.use { fixture ->
            val page = RequestPage(startIndex)
            val request = async { page.load(fixture) }
            fixture.assertCallClosed(startIndex)
            check(request.isActive)
            request.cancelAndJoin()
            check(page.message == null && page.failure == null && request.isCancelled)
        }
    }

    private suspend fun callerTimeout(startIndex: Int?) {
        Fixture { new429("4") }.use { fixture ->
            val page = RequestPage(startIndex)
            var propagated: CancellationException? = null
            val outcome = runCatching {
                withTimeout(2_000L) {
                    try {
                        page.load(fixture)
                    } catch (failure: CancellationException) {
                        propagated = failure
                        throw failure
                    }
                }
            }.exceptionOrNull()
            fixture.assertCallClosed(startIndex)
            check(outcome is TimeoutCancellationException && outcome === propagated && page.message == null && page.failure == null)
        }
    }

    private suspend fun budgetOwnership() {
        check(withRequestBudget<String?>(Long.MAX_VALUE) { null } == null)
        val pending = CompletableDeferred<Unit>()
        val inner = runCatching {
            withRequestBudget(Long.MAX_VALUE) { withTimeout(0) { pending.await() } }
        }.exceptionOrNull()
        check(inner is TimeoutCancellationException)
        val inherited = runCatching {
            withRequestBudget(1) { withRequestBudget(500) { pending.await() } }
        }.exceptionOrNull()
        check(inherited is RequestTimeoutException && inherited.budgetMs == 1L)
        val child = runCatching {
            withRequestBudget(500) { withRequestBudget(20) { pending.await() } }
        }.exceptionOrNull()
        check(child is RequestTimeoutException && child.budgetMs == 20L)
        val calls = AtomicInteger()
        Fixture {
            if (calls.incrementAndGet() == 1) new429("0") else NanoHTTPD.newFixedLengthResponse("""{"Id":"test","Name":"test","Type":"Movie"}""")
        }.use { fixture ->
            withRequestBudget(5_000) {
                check(fixture.client.getItemForDetail("test").id == "test")
                check(!com.lumina.tv.data.awaitRequestRetry(0, "outer"))
            }
            check(calls.get() == 2)
        }
        Fixture { error("unexpected network call") }.use { fixture ->
            val attempts = AtomicInteger()
            val field = EmbyClient::class.java.getDeclaredField("http").apply { isAccessible = true }
            field.set(fixture.client, (field.get(fixture.client) as OkHttpClient).newBuilder().addInterceptor {
                attempts.incrementAndGet()
                throw java.io.IOException("disconnected")
            }.build())
            withRequestBudget(5_000) {
                check(runCatching { fixture.client.getItemForDetail("test") }.exceptionOrNull() is java.io.IOException)
                check(!com.lumina.tv.data.awaitRequestRetry(0, "outer"))
            }
            check(attempts.get() == 2)
        }
        coroutineScope {
            val parentCancellation = CancellationException("parent request cancelled")
            val request = async(start = CoroutineStart.UNDISPATCHED) {
                withRequestBudget(Long.MAX_VALUE) { pending.await() }
            }
            request.cancel(parentCancellation)
            check(runCatching { request.await() }.exceptionOrNull() === parentCancellation)
        }

        var cleanup = false
        check(!finishPlaybackLoadFailure(EmbyException("retired request"), { false },
            { cleanup = true }, { cleanup = true }, ::sampleString, { cleanup = true }))
        check(!cleanup)
    }

    private suspend fun diagnosticOwnership() {
        Fixture { session ->
            when (session.uri) {
                "/Items/first/PlaybackInfo" -> NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.UNAUTHORIZED, "application/json", "{}")
                "/Items/replacement/PlaybackInfo" -> NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.SERVICE_UNAVAILABLE, "application/json", "{}")
                else -> {
                    val itemId = session.uri.substringAfter("/Items/").substringBefore('/')
                    // Valid PlaybackInfo with no route lets the JVM exercise capture before route validation.
                    val sourceId = if (itemId == "server-replaced-source") "other-source" else SOURCE.id
                    NanoHTTPD.newFixedLengthResponse("""{"MediaSources":[{"Id":"$sourceId","Container":"mkv","SupportsDirectPlay":false,"SupportsDirectStream":false}],"PlaySessionId":"response-$itemId"}""")
                }
            }
        }.use { fixture ->
            val first = newLoad(1, "first")
            check(first.snapshot(first.key).playbackJson().getString("urlType") == "pending")
            val firstFailure = runCatching { fixture.client.preparePlaybackTracks("first", SOURCE.id, null) }.exceptionOrNull()
            first.recordFailure(checkNotNull(firstFailure as? EmbyException))
            export(first).assertNegotiationFailure(401)
            println("B16 PASS W17 first load failure")

            val old = newLoad(2, "old")
            fixture.captureResponse(old)
            old.acceptTarget(targetWithCapturedResponse(old))
            old.rangeProbeDiagnostics = JSONObject().put("status", 206).put("marker", "old-range")
            old.lastPlaybackErrorJson = JSONObject().put("errorCodeName", "old-error").toString()
            val replacement = newLoad(3, "replacement") // Same source id is insufficient; item and generation also matter.
            val replaceFailure = runCatching {
                fixture.negotiate(replacement.key.itemId, replacement.playbackInfoCapture)
            }.exceptionOrNull()
            replacement.recordFailure(checkNotNull(replaceFailure as? EmbyException))
            val replaced = export(replacement)
            replaced.assertNegotiationFailure(503)
            check("old-" !in replaced.playback.toString() + replaced.info.toString() + replaced.errors.toString())
            val wrongKeys = listOf(
                old.key.copy(generation = 3),
                old.key.copy(itemId = "replacement"),
                old.key.copy(sourceId = "other-source"),
            )
            for (wrongKey in wrongKeys) {
                val stale = old.snapshot(wrongKey)
                check(stale.urlType == "stale" && stale.playMethod == "stale")
                check(stale.negotiation.getString("state") == "stale" && stale.rangeProbe.getString("state") == "stale")
                check(stale.errorsJson().getString("state") == "stale" && stale.errorsJson().isNull("media3"))
                check(JSONObject(stale.playbackInfoJson).getString("state") == "stale")
            }
            // A retired request can finish on IO after a new load begins; captures remain separate.
            val late = newLoad(2, "late-old")
            fixture.captureResponse(late)
            check(replacement.playbackInfoCapture.latest == null)
            println("B16 PASS W17 replacement load failure and stale keys")

            val redirected = newLoad(4, "server-replaced-source")
            fixture.captureResponse(redirected)
            val mismatchedResponse = JSONObject(redirected.snapshot(redirected.key).playbackInfoJson)
            check(mismatchedResponse.getString("state") == "stale" && !mismatchedResponse.has("MediaSources"))

            val media3 = newLoad(5, "media3")
            fixture.captureResponse(media3)
            media3.acceptTarget(targetWithCapturedResponse(media3))
            val exported = export(media3)
            exported.assertOwnedResponse("media3")
            check(exported.engine.getString("active") == "media3")
            check(exported.errors.getString("state") == "unavailable")
            check(exported.errors.isNull("loadFailure") && exported.errors.isNull("media3"))
            println("B16 PASS W17 successful Media3 load")
        }
    }

    private suspend fun userFlagFailures() {
        val uncaught = mutableListOf<Throwable>()
        val parent = SupervisorJob()
        val owner = CoroutineScope(parent + Dispatchers.Unconfined +
            CoroutineExceptionHandler { _, failure -> uncaught += failure })
        try {
            for (returnedFailure in listOf(false, true)) {
                val action = UserFlagMutation(initial = true)
                val failure = RequestTimeoutException(20_000L)
                var feedback = 0
                action.toggle(owner, { target ->
                    check(!target && !action.value && action.pending)
                    if (returnedFailure) Result.failure(failure) else throw failure
                }, { error("Failed mutation must not report success") }, {
                    check(it === failure && action.value && action.pending)
                    feedback++
                })
                check(action.value && !action.pending && feedback == 1 && parent.isActive && uncaught.isEmpty())
                action.toggle(owner, { Result.success(it) }, { check(!it) }, { throw it })
                check(!action.value && !action.pending && uncaught.isEmpty())
            }
            val budget = UserFlagMutation()
            var timedOut = false
            budget.toggle(owner, { target -> withRequestBudget(0) { Result.success(target) } },
                { error("Expired request budget must not report success") }, {
                    check(it is RequestTimeoutException)
                    timedOut = true
                })
            check(timedOut && !budget.value && !budget.pending && parent.isActive && uncaught.isEmpty())
        } finally {
            parent.cancelAndJoin()
        }
    }

    private suspend fun userFlagCancellation() {
        for (mode in listOf("thrown", "returned", "caller", "wrapped")) {
            val uncaught = mutableListOf<Throwable>()
            val parent = SupervisorJob()
            val owner = CoroutineScope(parent + Dispatchers.Unconfined +
                CoroutineExceptionHandler { _, failure -> uncaught += failure })
            try {
                val action = UserFlagMutation(initial = true)
                val gate = CompletableDeferred<Unit>()
                val cancelled = CancellationException("cancel mutation: $mode")
                var feedback = 0
                action.toggle(owner, {
                    try {
                        gate.await()
                    } catch (failure: CancellationException) {
                        if (mode == "wrapped") return@toggle Result.failure(RequestTimeoutException(20_000L))
                        throw failure
                    }
                    if (mode == "returned") Result.failure(cancelled) else throw cancelled
                }, { feedback++ }, { feedback++ })
                check(!action.value && action.pending)
                val request = parent.children.single()
                var completion: Throwable? = null
                request.invokeOnCompletion { completion = it }
                if (mode == "caller" || mode == "wrapped") request.cancel(cancelled) else gate.complete(Unit)
                request.join()
                check(request.isCancelled && completion === cancelled)
                check(action.value && !action.pending && feedback == 0 && parent.isActive && uncaught.isEmpty())
            } finally {
                parent.cancelAndJoin()
            }
        }
        val parent = SupervisorJob().apply { cancel() }
        val owner = CoroutineScope(parent + Dispatchers.Unconfined)
        val action = UserFlagMutation()
        var touched = false
        action.toggle(owner, { touched = true; Result.success(it) }, { touched = true }, { touched = true })
        check(!action.value && !action.pending && !touched)
        parent.join()
    }

    private fun crashCauseChains() {
        for (size in listOf(1, 32, 33, 80)) {
            val causes = List(size) { IllegalStateException("cause $it") }
            causes.zipWithNext().forEach { (cause, next) -> cause.initCause(next) }
            val chain = collectCrashCauseChain(causes.first())
            check(chain.frames.size == minOf(size, 32) && chain.frames.indices.all { chain.frames[it] === causes[it] })
            check(if (size > 32) chain.truncation?.contains("limit=32") == true else chain.truncation == null)
        }
        val first = IllegalStateException("first")
        val second = IllegalStateException("second")
        first.initCause(second)
        second.initCause(first)
        val cycle = collectCrashCauseChain(first)
        check(cycle.frames.size == 2 && cycle.truncation?.contains("cycle") == true)
        val self = object : Throwable("self") { override val cause: Throwable get() = this }
        val selfCycle = collectCrashCauseChain(self)
        check(selfCycle.frames.single() === self && selfCycle.truncation?.contains("cycle") == true)

        class EqualCause(cause: Throwable?) : Throwable("equal", cause) {
            override fun equals(other: Any?) = other is EqualCause
            override fun hashCode() = 0
        }
        val leaf = EqualCause(null)
        val middle = EqualCause(leaf)
        val root = EqualCause(middle)
        val distinct = collectCrashCauseChain(root)
        check(distinct.frames.size == 3 && distinct.frames[0] === root &&
            distinct.frames[1] === middle && distinct.frames[2] === leaf && distinct.truncation == null)
    }

    private fun newLoad(generation: Int, itemId: String) = PlaybackLoadDetails(PlaybackLoadKey(generation, itemId, SOURCE.id))

    private fun targetWithCapturedResponse(load: PlaybackLoadDetails) = EmbyClient.PlaybackTarget(
        url = "http://127.0.0.1/video.mp4",
        mode = PlaybackMode.DirectPlay,
        source = SOURCE,
        startPositionMs = 0,
        playSessionId = null,
        audioStreamIndex = null,
        streamStartOffsetMs = 0,
        timelineOrigin = TimelineOrigin.CONTENT,
        playbackInfo = checkNotNull(load.playbackInfoCapture.latest),
    )

    private data class Export(val playback: JSONObject, val info: JSONObject, val errors: JSONObject, val engine: JSONObject) {
        fun assertNegotiationFailure(status: Int) {
            check(info.getString("state") == "unavailable" && !info.has("MediaSources"))
            check(playback.getString("urlType") == "unavailable" &&
                playback.getJSONObject("rangeProbe").getString("state") == "unavailable")
            val negotiation = playback.getJSONObject("negotiation")
            check(negotiation.getString("exceptionType") == "EmbyException" && negotiation.getInt("httpStatus") == status)
            check(errors.getJSONObject("loadFailure").getInt("httpStatus") == status && errors.isNull("media3"))
        }

        fun assertOwnedResponse(itemId: String) {
            check(info.getString("state") == "ready" && info.getString("PlaySessionId") == "response-$itemId")
            check(info.getJSONArray("MediaSources").getJSONObject(0).getString("Id") == SOURCE.id)
        }
    }

    private fun export(load: PlaybackLoadDetails): Export {
        val snapshot = load.snapshot(load.key)
        val meta = JSONObject().put("playback", snapshot.playbackJson())
            .put("engine", JSONObject().put("active", "media3"))
        val zip = Files.createTempFile("lumina-b16-diag-", ".zip").toFile()
        try {
            DiagExporter.writeArchive(zip, mapOf(
                "meta.json" to meta.toString(),
                "playback-info.json" to snapshot.playbackInfoJson,
                "errors.json" to snapshot.errorsJson().toString(),
            ))
            ZipFile(zip).use { archive ->
                fun read(entry: String) = archive.getInputStream(archive.getEntry(entry)).bufferedReader(Charsets.UTF_8)
                    .use { JSONObject(it.readText()) }
                val info = read("playback-info.json")
                val errors = read("errors.json")
                for (owner in listOf(info.getJSONObject("load"), errors.getJSONObject("load"))) {
                    check(owner.getInt("generation") == load.key.generation &&
                        owner.getString("itemId") == load.key.itemId && owner.getString("sourceId") == load.key.sourceId)
                }
                val exportedMeta = read("meta.json")
                return Export(exportedMeta.getJSONObject("playback"), info, errors, exportedMeta.getJSONObject("engine"))
            }
        } finally {
            Files.deleteIfExists(zip.toPath())
        }
    }

    private class RequestPage(private val startIndex: Int?) {
        var loading = true
        var failure: Exception? = null
        var targetPresent = true
        private var playerError: String? = null
        private var searchError: String? = null
        private var appendError: String? = null
        var searchResults = if (startIndex == 40) listOf(MediaItem("kept-result", "Kept", "Movie")) else emptyList()
        val searchPresentation get() = searchErrorPresentation(searchResults.size, searchError, appendError)
        val message get() = playerError ?: searchPresentation.primary ?: searchPresentation.append

        suspend fun load(fixture: Fixture) {
            if (startIndex == null) {
                try {
                    fixture.negotiate("rate-limited")
                } catch (e: Exception) {
                    finishPlaybackLoadFailure(e, { true }, { loading = it }, { targetPresent = false }, ::sampleString) {
                        failure = e
                        playerError = it
                    }
                }
            } else {
                runSearchPageRequest(onFailure = { e ->
                    failure = e
                    if (startIndex == 0) searchError = searchFailureMessage(e, ::sampleString) else appendError = searchFailureMessage(e, ::sampleString)
                }, onFinished = { loading = false }) {
                    val page = fixture.client.getItems(searchTerm = "B16", startIndex = startIndex,
                        requestTimeoutSeconds = SEARCH_REQUEST_TIMEOUT_SECONDS)
                    searchResults = if (startIndex == 0) page else searchResults + page
                }
            }
        }
    }

    private class Fixture(respond: (NanoHTTPD.IHTTPSession) -> NanoHTTPD.Response) : AutoCloseable {
        private val requests = AtomicInteger()
        private val closed = CompletableDeferred<Call>()
        private val idle = CompletableDeferred<Unit>()
        private val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                requests.incrementAndGet()
                if (session.method == Method.POST) session.parseBody(mutableMapOf())
                return respond(session).apply { addHeader("Connection", "close") }
            }
        }.apply { start(2_000, true) }
        val client = EmbyClient("http://127.0.0.1:${server.listeningPort}", userId = "b16")
        private val http: OkHttpClient

        init {
            val field = EmbyClient::class.java.getDeclaredField("http").apply { isAccessible = true }
            http = (field.get(client) as OkHttpClient).newBuilder()
                .eventListener(object : EventListener() {
                    override fun callEnd(call: Call) { closed.complete(call) }
                }).build()
            field.set(client, http)
            http.dispatcher.idleCallback = Runnable { idle.complete(Unit) }
        }

        suspend fun assertCallClosed(startIndex: Int?) {
            val request = withTimeout(3_000L) { idle.await(); closed.await().request() }
            if (startIndex == null) check(request.method == "POST" && request.url.encodedPath == "/Items/rate-limited/PlaybackInfo")
            else check(request.url.encodedPath == "/Users/b16/Items" && request.url.queryParameter("StartIndex") == startIndex.toString())
            check(requests.get() == 1 && http.dispatcher.runningCallsCount() == 0 &&
                http.dispatcher.queuedCallsCount() == 0)
        }

        suspend fun negotiate(id: String, capture: PlaybackInfoCapture? = null) {
            val prepared = PreparedPlaybackTracks(SOURCE, resolvePlaybackTrackIntent(SOURCE, null, "auto", null, null), listOf(SOURCE))
            client.resolvePlayback(MediaItem(id, id, "Movie"), preparedTracks = prepared, playbackInfoCapture = capture)
        }

        suspend fun captureResponse(load: PlaybackLoadDetails) {
            val failure = runCatching { negotiate(load.key.itemId, load.playbackInfoCapture) }.exceptionOrNull()
            check(failure is EmbyException)
            val info = checkNotNull(load.playbackInfoCapture.latest)
            check(info.itemId == load.key.itemId)
        }

        override fun close() {
            client.close()
            http.dispatcher.executorService.shutdownNow()
            http.connectionPool.evictAll()
            server.stop()
        }
    }

    private fun new429(seconds: String = "30"): NanoHTTPD.Response =
        NanoHTTPD.newFixedLengthResponse(NanoHTTPD.Response.Status.TOO_MANY_REQUESTS, "application/json", "{}")
            .apply { addHeader("Retry-After", seconds) }

    private val SOURCE = MediaSource("same-source", "B16", "mkv", true, true, emptyList())
}
