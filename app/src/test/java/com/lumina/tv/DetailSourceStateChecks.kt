package com.lumina.tv

import com.lumina.tv.data.*
import com.lumina.tv.ui.screens.*
import fi.iki.elonen.NanoHTTPD
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLException
import kotlinx.coroutines.*
import org.json.JSONException

object DetailSourceStateChecks {
    fun run() = runBlocking {
        classifications()
        containersAndCache()
        httpInventory()
        independentRetryAndOwners()
        uiContracts()
        println("S-2 PASS: container zero probes, structured failures, strict inventories, source-only retry, cache timestamps, cancellation and generation fences")
    }

    private fun source(id: String = "old") = MediaSource(id, "secret-title", "mkv", true, true, emptyList())
    private fun item(type: String, id: String = "item") = MediaItem(id, "private-title", type)

    private fun classifications() {
        val statuses = listOf(
            Triple(404, SourceErrorKind.NotFound, false), Triple(410, SourceErrorKind.NotFound, false),
            Triple(405, SourceErrorKind.EndpointUnsupported, false), Triple(501, SourceErrorKind.EndpointUnsupported, false),
            Triple(401, SourceErrorKind.AuthRequired, false), Triple(403, SourceErrorKind.Forbidden, false),
            Triple(408, SourceErrorKind.Timeout, true), Triple(429, SourceErrorKind.RateLimit, true),
            Triple(500, SourceErrorKind.Http5xx, true), Triple(503, SourceErrorKind.Http5xx, true),
            Triple(400, SourceErrorKind.Unknown, false),
        )
        for ((status, kind, retryable) in statuses) {
            val error = classifyDetailSourceError(IllegalStateException("misleading 200", EmbyException("no digits", status)))
            check(error.kind == kind && error.httpStatus == status && error.retryable == retryable)
            check(error.exceptionClass == IllegalStateException::class.java.name && error.attempt == null)
            val failed = SourceLoadState.Failed(error, emptyList(), 10L)
            check(detailSourceNotice("Movie", failed)?.retryable == retryable)
            check(detailSourceNotice("Episode", failed)?.retryable == retryable)
            check(detailSourceNotice("Series", failed) == null && detailSourceNotice("Season", failed) == null)
        }
        check(classifyDetailSourceError(EmbyException("HTTP 404 429 500")).kind == SourceErrorKind.Unknown)
        for (failure in listOf(IOException(), UnknownHostException(), SSLException("TLS"))) {
            check(classifyDetailSourceError(RuntimeException(failure)).let { it.kind == SourceErrorKind.Network && it.retryable })
        }
        check(classifyDetailSourceError(SocketTimeoutException()).kind == SourceErrorKind.Timeout)
        check(classifyDetailSourceError(java.io.InterruptedIOException()).kind == SourceErrorKind.Timeout)
        val timeout = classifyDetailSourceError(RequestTimeoutException(75L, "fixture retry budget"))
        check(timeout.kind == SourceErrorKind.Timeout && timeout.budgetMs == 75L && timeout.retryReason == "fixture retry budget")
        check(classifyDetailSourceError(JSONException("bad shape")).let { it.kind == SourceErrorKind.InvalidResponse && it.retryable })
        val cancelled = CancellationException("cancel")
        for (failure in listOf(cancelled, RuntimeException(cancelled))) {
            check(runCatching { classifyDetailSourceError(failure) }.exceptionOrNull() === cancelled)
        }
        val cyclic = IOException()
        cyclic.initCause(IOException(cyclic))
        check(classifyDetailSourceError(cyclic).kind == SourceErrorKind.Network)
    }

    private suspend fun containersAndCache() {
        try {
            LibraryCache.clear()
            for (type in listOf("Series", "Season", "Folder", "BoxSet", "", "Unknown")) {
                var calls = 0
                val main = item(type)
                val parts = loadDetailParts(main, { listOf(item("Season", "season")) },
                    { calls++; error("Container PlaybackInfo") }, listOf(source()), 42L)
                check(calls == 0 && parts.sourceRefresh == SourceLoadState.NotApplicable)
                check(parts.sources.isEmpty() && !parts.sourceRefresh.failed && !parts.sourceRefresh.loading)
                check(parts.cacheData(main)?.let { it.sources.isEmpty() && it.sourcesAt == 0L } == true)
                LibraryCache.putDetail(main.id, LibraryCache.DetailData(main, emptyList(), emptyList(), listOf(source()), 100L, 42L))
                check(LibraryCache.detailStale(main.id)?.let { it.sources.isEmpty() && it.sourcesAt == 0L } == true)
                check(cachedDetailSourceState(type, listOf(source()), 42L) == SourceLoadState.NotApplicable)
            }
            // Simulate a cache written before the gate existed; reads must purge it in place.
            val field = LibraryCache::class.java.getDeclaredField("details").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST") val entries = field.get(LibraryCache) as MutableMap<String, LibraryCache.DetailData>
            val legacy = LibraryCache.DetailData(item("Series"), emptyList(), emptyList(), listOf(source()), System.currentTimeMillis(), 42L)
            entries["legacy"] = legacy
            check(LibraryCache.detail("legacy")?.sources?.isEmpty() == true)
            check(entries["legacy"]?.sourcesAt == 0L && entries["legacy"]?.sources?.isEmpty() == true)
            LibraryCache.putEpisodes("series", "season", listOf(item("Episode", "episode")))
            check(LibraryCache.episodesOf("series", "season")?.single()?.id == "episode")

            for (type in listOf("Movie", "Episode")) {
                val main = item(type)
                val old = listOf(source())
                val failed = loadDetailSources(type, { Result.failure(EmbyException("offline", 503)) }, old, 42L)
                val failureCache = checkNotNull(DetailRequestParts(completeSeasonDirectoryLoad(Result.success(emptyList())), failed).cacheData(main, 100L))
                check(failed is SourceLoadState.Failed && failureCache.sources == old && failureCache.sourcesAt == 42L && failureCache.at == 100L)
                val empty = loadDetailSources(type, { Result.success(emptyList()) }, old, 42L)
                val emptyCache = checkNotNull(DetailRequestParts(completeSeasonDirectoryLoad(Result.success(emptyList())), empty).cacheData(main, 100L))
                check(empty is SourceLoadState.Empty && emptyCache.sources.isEmpty() && emptyCache.sourcesAt > 42L && emptyCache.at == 100L)
                check(detailSourceNotice(type, empty) == null)
                check(detailSourceNotice(type, SourceLoadState.Loading(old, 42L)) == null)
                check(detailSourceNotice(type, failed)?.text?.contains("仍可选择上次") == true)
                val duplicate = loadDetailSources(type, { Result.success(listOf(source("same"), source("same"))) })
                check(duplicate is SourceLoadState.Failed && duplicate.error.kind == SourceErrorKind.InvalidResponse)
            }
        } finally { LibraryCache.clear() }
    }

    private suspend fun httpInventory() {
        val reply = AtomicReference(200 to """{"MediaSources":[{"Id":"A","MediaStreams":[{"Type":"Video"}]}]}""")
        val calls = CopyOnWriteArrayList<String>()
        val perMode = AtomicInteger()
        val enrichFailure = AtomicReference(false)
        val delayMs = AtomicLong()
        val retryAfter = AtomicReference<String?>()
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                session.parseBody(HashMap())
                calls += session.uri
                if (!session.uri.endsWith("/PlaybackInfo")) return newFixedLengthResponse(Response.Status.OK,
                    "application/json", """{"Id":"retry-same","Type":"Movie","Name":"private-title"}""")
                val call = perMode.incrementAndGet()
                if (delayMs.get() > 0L) Thread.sleep(delayMs.get())
                val (status, text) = if (enrichFailure.get() && call > 1) 503 to "{}" else reply.get()
                val code = object : Response.IStatus {
                    override fun getRequestStatus() = status
                    override fun getDescription() = "$status fixture"
                }
                return newFixedLengthResponse(code, "application/json", text).also { response ->
                    retryAfter.get()?.let { response.addHeader("Retry-After", it) }
                }
            }
        }.apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
        val client = EmbyClient("http://127.0.0.1:${server.listeningPort}/Emby", userId = "test")
        var id = 0
        suspend fun load(type: String = "Movie"): SourceLoadState {
            perMode.set(0)
            return loadDetailSources(type, { client.getDetailMediaSourcesResult("fixture-${id++}", null, timeoutMs = 1_000L) })
        }
        try {
            for (type in listOf("Series", "Season")) check(load(type) == SourceLoadState.NotApplicable)
            check(calls.isEmpty())
            for (type in listOf("Movie", "Episode")) {
                check(load(type) is SourceLoadState.Ready && perMode.get() == 1)
            }
            reply.set(200 to """{"MediaSources":[]}""")
            check(load() is SourceLoadState.Empty && perMode.get() == 2) // initial + DeviceProfile
            reply.set(200 to """{"MediaSources":[{"Id":"audio-only"}]}""")
            enrichFailure.set(true)
            val recovered = load()
            check(recovered is SourceLoadState.Ready && recovered.items.single().id == "audio-only" && !recovered.hasVideo && perMode.get() == 2)
            reply.set(200 to """{"MediaSources":[]}""")
            check(load() is SourceLoadState.Failed) // empty initial cannot hide failed enrichment
            enrichFailure.set(false)
            for (body in listOf("<html>bad</html>", "", "{}", """{"MediaSources":{}}""", """{"MediaSources":[1]}""", """{"MediaSources":[{"Id":""}]}""")) {
                reply.set(200 to body)
                val state = load()
                check(state is SourceLoadState.Failed && state.error.kind == SourceErrorKind.InvalidResponse && state.error.retryable) { "body=$body state=$state" }
            }
            for (status in listOf(404, 410, 405, 501, 401, 403, 408, 429, 500, 503)) {
                reply.set(status to "{}")
                val failed = load()
                check(failed is SourceLoadState.Failed && failed.error.httpStatus == status)
                check(failed.error == classifyDetailSourceError(EmbyException("fixture", status)))
            }
            reply.set(429 to "{}")
            retryAfter.set("0")
            check((load() as SourceLoadState.Failed).error.kind == SourceErrorKind.RateLimit && perMode.get() == 2)
            retryAfter.set("invalid")
            check((load() as SourceLoadState.Failed).error.kind == SourceErrorKind.RateLimit && perMode.get() == 1)
            retryAfter.set("60")
            val retryBudget = load()
            check(retryBudget is SourceLoadState.Failed && retryBudget.error.kind == SourceErrorKind.Timeout && retryBudget.error.budgetMs == 1_000L)
            retryAfter.set(null)
            check(calls.all { it.endsWith("/PlaybackInfo") })
            delayMs.set(250L)
            val timedOut = loadDetailSources("Episode", { client.getDetailMediaSourcesResult("timeout", null, timeoutMs = 50L) })
            check(timedOut is SourceLoadState.Failed && timedOut.error.kind == SourceErrorKind.Timeout && timedOut.error.retryable) { "state=$timedOut" }
            delayMs.set(0L)

            calls.clear()
            val main = client.getItemForDetail("retry-same")
            reply.set(503 to "{}")
            val initial = loadDetailParts(main, { error("Movie seasons") }, { client.getDetailMediaSourcesResult(main.id, null) })
            check(initial.sourceRefresh is SourceLoadState.Failed)
            val cache = checkNotNull(initial.cacheData(main, 100L))
            LibraryCache.putDetail(main.id, cache)
            reply.set(200 to """{"MediaSources":[{"Id":"retry-ok","MediaStreams":[{"Type":"Video"}]}]}""")
            val retried = loadDetailSources(main.type, { client.getDetailMediaSourcesResult(main.id, null) }, initial.sources, initial.sourceRefresh.fetchedAt)
            check(retried is SourceLoadState.Ready && retried.items.single().id == "retry-ok")
            LibraryCache.putDetail(main.id, cache.copy(sources = retried.items, sourcesAt = retried.fetchedAt))
            val updated = checkNotNull(LibraryCache.detailStale(main.id))
            check(updated.item == main && updated.at == cache.at && updated.seasons == cache.seasons)
            check(calls.size == 3 && calls.count { it.endsWith("/PlaybackInfo") } == 2 && calls.none { it.endsWith("/Seasons") })
            check(calls.count { it.endsWith("/Users/test/Items/retry-same") } == 1)
        } finally { client.close(); server.stop(); LibraryCache.clear() }
    }

    private suspend fun independentRetryAndOwners() = coroutineScope {
        val requests = DetailSourceRequests()
        val context = listOf("movie", "account", "content-v1", 1L)
        requests.updateContext(context)
        val main = item("Movie")
        var mainRequests = 0
        var seasonRequests = 0
        var sourceRequests = 0
        var uiWrites = 0
        var cacheWrites = 0
        val ready = SourceLoadState.Ready(listOf(source()), 42L)
        requests.seed(ready)
        mainRequests++
        val directory = loadDetailDirectory(main) { seasonRequests++; emptyList() }
        val metadata = checkNotNull(DetailRequestParts(directory, ready).cacheData(main, 100L))
        val first = checkNotNull(requests.begin(main.type))
        check(requests.begin(main.type) == null && requests.state is SourceLoadState.Loading)
        val failure = loadDetailSources(main.type, { sourceRequests++; Result.failure(IOException()) }, ready.items, ready.fetchedAt)
        check(requests.complete(first, failure))
        check(requests.state.items == ready.items && requests.state.fetchedAt == 42L)
        val retry = checkNotNull(requests.begin(main.type))
        val success = loadDetailSources(main.type, { sourceRequests++; Result.success(listOf(source("new"))) }, requests.state.items, requests.state.fetchedAt)
        check(requests.complete(retry, success))
        val updated = metadata.copy(sources = requests.state.items, sourcesAt = requests.state.fetchedAt)
        check(mainRequests == 1 && seasonRequests == 0 && sourceRequests == 2)
        check(updated.item === metadata.item && updated.seasons === metadata.seasons && updated.at == metadata.at && updated.sources.single().id == "new")
        check(!requests.complete(first, failure)) // older generation may never replace the retry

        // Noncooperative old producers complete after every ownership dimension changes (including ABA).
        for (newContext in listOf(listOf("other", "account", "content-v1", 1L),
            listOf("movie", "new-account", "content-v1", 1L), listOf("movie", "account", "content-v2", 1L),
            listOf("movie", "account", "content-v1", 2L), listOf("movie", Any(), "content-v1", 1L))) {
            requests.updateContext(context)
            val ticket = checkNotNull(requests.begin(main.type))
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            val late = async {
                entered.complete(Unit)
                release.await()
                if (requests.complete(ticket, ready)) { uiWrites++; cacheWrites++ }
            }
            entered.await()
            requests.updateContext(newContext)
            requests.updateContext(context)
            val replacement = checkNotNull(requests.begin(main.type))
            release.complete(Unit); late.await()
            check(uiWrites == 0 && cacheWrites == 0 && requests.accepts(replacement))
            check(requests.complete(replacement, success))
        }
        val entered = CompletableDeferred<Unit>()
        var published = false
        val cancelled = launch {
            loadDetailSources("Episode", { entered.complete(Unit); awaitCancellation() })
            published = true
        }
        entered.await(); cancelled.cancelAndJoin()
        check(cancelled.isCancelled && !published)
        val cancellation = CancellationException("wrapped")
        check(runCatching { loadDetailSources("Movie", { Result.failure(RuntimeException(cancellation)) }) }.exceptionOrNull() === cancellation)
    }

    private fun uiContracts() {
        val screen = File("src/main/java/com/lumina/tv/ui/screens/DetailScreen.kt").readText()
        val main = screen.substringAfter("LaunchedEffect(id, client, accountScope, detailRevision, detailRetry) {")
            .substringBefore("// Independent from main metadata")
        check("getDetailMediaSourcesResult" !in main && "sourcesRetry" !in main)
        val sourceEffect = screen.substringAfter("// Independent from main metadata").substringBefore("LaunchedEffect(sourceState")
        check("item?.contentVersion, sourcesRetry)" in sourceEffect && "sourceRequests.complete(ticket, loaded)" in sourceEffect)
        for (forbidden in listOf("getItemForDetail", "getSeasons", "selectSeason(", "previewMetadataReady =", "showSourceMenu =", "selectSource(", "LibraryCache.clear", "rememberSource")) check(forbidden !in sourceEffect)
        val retryRow = screen.substringAfter("val sourceNotice = detailSourceNotice").substringBefore("if (episodeLoading)")
        check("if (sourceNotice != null)" in retryRow && "if (sourceNotice.retryable)" in retryRow)
        check("if (!sourcesLoading)" in retryRow && "sourcesRetry++" in retryRow && "detailRetry++" !in retryRow)
        check("if (sources.isNotEmpty()) {" in screen && "enabled = sources.isNotEmpty()" in screen)
        val focus = screen.substringAfter("LaunchedEffect(sourceState, sourceRetryFocusPending, previewActive,")
            .substringBefore("LaunchedEffect(id, accountScope, item?.type")
        check("withFrameNanos" in focus && "sourceFocus.requestTvFocus(playFocus) else playFocus.requestTvFocus()" in focus)
        check("!previewActive || loading || item == null" in focus)
        val log = detailSourceLog("Movie", 2, SourceLoadState.Failed(classifyDetailSourceError(IOException("signed?token=secret")), listOf(source()), 42L), 10L)
        check(listOf("type=Movie", "generation=2", "kind=Network", "count=1", "elapsed=10").all { it in log })
        check(listOf("secret", "title", "signed").none { it in log })
    }
}
