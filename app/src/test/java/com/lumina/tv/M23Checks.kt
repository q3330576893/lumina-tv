package com.lumina.tv

import androidx.compose.ui.unit.dp
import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.LatestEndpointCircuit
import com.lumina.tv.data.MediaItem
import com.lumina.tv.ui.components.mediaImageSize
import com.lumina.tv.ui.components.sizedMediaImageUrl
import com.lumina.tv.ui.screens.HOME_HERO_DETAIL_FALLBACK_PARALLELISM
import com.lumina.tv.ui.screens.homeHeroDetailWindow
import com.lumina.tv.ui.screens.homeHeroImageCandidates
import com.lumina.tv.ui.screens.loadHomeHeroDetails
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/** Real loopback HTTP and the production Hero publisher; no credentials or device required. */
object M23Checks {
    fun run() = runBlocking {
        withTimeout(20_000L) {
            batchRequests()
            heroWindowAndPublication()
            latestCircuit()
            latestRecovery()
            latestResults()
            newestHomeSnapshot()
            cancellationClosesSocket()
            sourceAndImageChecks()
        }
        println("M23 PASS: batch=50/50/23 fresh HTTP; hero=3 ids/1 write; fallback<=6; Latest retry=1/account, cooldown + single probe; socket cancellation; placeholders=16; layout image sizes; Splash first-frame+250ms")
    }

    private data class RecordedRequest(val path: String, val params: Map<String, String>)

    private class Server : NanoHTTPD("127.0.0.1", 0), AutoCloseable {
        val requests = CopyOnWriteArrayList<RecordedRequest>()
        @Volatile var status = Response.Status.OK
        @Volatile var body: String? = null
        @Volatile var played = false
        @Volatile var latestStatus = Response.Status.OK
        val base: String get() = "http://127.0.0.1:$listeningPort/emby"

        init { start(SOCKET_READ_TIMEOUT, true) }

        override fun serve(session: IHTTPSession): Response {
            val params = session.parameters.mapValues { it.value.first() }
            requests += RecordedRequest(session.uri, params)
            if (session.uri.endsWith("/Latest")) {
                return newFixedLengthResponse(latestStatus, "application/json", "[]")
            }
            val items = JSONArray()
            params["Ids"]?.split(',')?.forEach { id ->
                items.put(JSONObject().put("Id", id).put("Name", "Item $id").put("Type", "Movie")
                    .put("UserData", JSONObject().put("Played", played)))
            }
            return newFixedLengthResponse(status, "application/json", body ?: JSONObject().put("Items", items).toString())
        }

        override fun close() = stop()
    }

    private suspend fun latestResults() = coroutineScope {
        val hits = AtomicInteger()
        val entered = CompletableDeferred<Unit>()
        val stall = java.util.concurrent.atomic.AtomicBoolean(false)
        val reply = java.util.concurrent.atomic.AtomicReference<(Int) -> Pair<NanoHTTPD.Response.Status, String>> { NanoHTTPD.Response.Status.OK to "[]" }
        val server = object : NanoHTTPD("127.0.0.1", 0) {
            override fun serve(session: IHTTPSession): Response {
                val hit = hits.incrementAndGet()
                if (stall.get()) {
                    entered.complete(Unit)
                    Thread.sleep(7_000L)
                }
                val (status, body) = reply.get()(hit)
                return newFixedLengthResponse(status, "application/json", body)
            }
        }.apply { start(NanoHTTPD.SOCKET_READ_TIMEOUT, true) }
        try {
            suspend fun request(): Result<List<MediaItem>> {
                val client = EmbyClient("http://127.0.0.1:${server.listeningPort}/emby", userId = "latest")
                return try { client.getLatestResult(null) } finally { client.close() }
            }
            check(request().getOrThrow().isEmpty() && hits.get() == 1)
            hits.set(0)
            reply.set { NanoHTTPD.Response.Status.OK to "{}" }
            check(request().isFailure && hits.get() == 3)
            hits.set(0)
            reply.set { NanoHTTPD.Response.Status.INTERNAL_ERROR to "{}" }
            check(request().isFailure && hits.get() == 3)
            hits.set(0)
            reply.set { if (it == 1) NanoHTTPD.Response.Status.INTERNAL_ERROR to "{}"
                else NanoHTTPD.Response.Status.OK to """[{"Id":"latest","Name":"Latest","Type":"Movie"}]""" }
            check(request().getOrThrow().single().id == "latest" && hits.get() == 2)
            stall.set(true)
            val cancelled = async { request() }
            entered.await()
            cancelled.cancelAndJoin()
            check(cancelled.isCancelled)
            check(request().isFailure)
        } finally { server.stop() }
    }

    private suspend fun newestHomeSnapshot() {
        val cache = com.lumina.tv.data.LibraryCache
        val previous = AppRuntime.session
        val session = com.lumina.tv.data.Session("https://host/emby", "token", "user", "name", "server")
        val account = com.lumina.tv.data.identityScope(session.baseUrl, session.userId)
        val empty = emptyList<MediaItem>()
        val now = System.currentTimeMillis()
        val disk = com.lumina.tv.data.LibraryCache.HomeData(empty, listOf(MediaItem("a", "A", "Movie")),
            empty, empty, empty, emptyList(), at = now - 1_000L)
        val memory = disk.copy(latest = listOf(MediaItem("b", "B", "Movie")), at = now, savedAt = now)
        try {
            AppRuntime.session = session
            val revision = cache.userDataRevision
            cache.putHome(memory, revision, account)
            check(cache.preferredHome(account, revision) { error("Fresh memory should skip disk I/O") } == memory)
            check(cache.homeFor("other-account", revision) == null)
            check(cache.preferredHome(account, revision - 1) { disk } == null)
            cache.invalidateHome()
            check(cache.preferredHome(account, revision) { disk } == disk)
            val expired = disk.copy(at = 0L, savedAt = 1L)
            check(cache.preferredHome(account, revision) { expired } == expired)
            check(cache.preferredHome(account, revision) {
                cache.putHome(memory, revision, account)
                expired
            } == memory)
        } finally {
            cache.invalidateHome()
            AppRuntime.session = previous
        }
    }

    private suspend fun batchRequests() {
        Server().use { server ->
            val client = EmbyClient(server.base, userId = "m23")
            try {
                val ids = List(123) { "id$it" }
                check(client.getItemsByIds(ids, "Overview,Genres").map { it.id } == ids)
                check(server.requests.map { it.params.getValue("Ids").split(',').size } == listOf(50, 50, 23))
                server.requests.forEach {
                    check(it.path == "/emby/Users/m23/Items")
                    check(it.params["Limit"] == it.params.getValue("Ids").split(',').size.toString())
                    check(it.params["Fields"] == "Overview,Genres")
                    check(it.params["EnableTotalRecordCount"] == "false")
                }
                server.requests.clear()
                check(!client.getItemsByIds(listOf("fresh")).single().played)
                server.played = true
                check(client.getItemsByIds(listOf("fresh")).single().played)
                check(server.requests.size == 2) { "Immediate repeat must issue a fresh request" }
                coroutineScope {
                    List(2) { async { client.getItemsByIds(listOf("fresh")) } }.awaitAll()
                }
                check(server.requests.size == 4) { "Concurrent requests must not be merged" }
                check(client.getItemsByIds(emptyList()).isEmpty())
                check(server.requests.size == 4)
                for (failure in listOf(NanoHTTPD.Response.Status.NOT_FOUND, NanoHTTPD.Response.Status.INTERNAL_ERROR)) {
                    server.status = failure
                    check(client.getItemsByIds(ids).isEmpty())
                }
                check(server.requests.size == 6) { "Failed chunks must not continue or retry" }
                server.status = NanoHTTPD.Response.Status.OK
                server.body = "{bad JSON"
                check(client.getItemsByIds(listOf("bad")).isEmpty())
            } finally { client.close() }
        }
    }

    private suspend fun heroWindowAndPublication() = coroutineScope {
        val candidates = List(24) { MediaItem(id = "$it", name = "Item $it", type = "Movie") }
        val requested = mutableListOf<List<String>>()
        var details = emptyMap<String, MediaItem>()
        var writes = 0
        suspend fun load(index: Int) = loadHomeHeroDetails(candidates, index, details,
            fetchBatch = { ids ->
                requested += ids
                Result.success(candidates.filter { it.id in ids }.reversed().map { it.copy(overview = "detail ${it.id}") })
            },
            fetchItem = { error("Healthy batch must not issue an individual request") },
            publish = { writes++; details = it },
        )
        load(0)
        check(requested == listOf(listOf("0", "1", "2")))
        check(writes == 1 && details.size == 3 && details["1"]?.overview == "detail 1")
        load(0)
        check(writes == 1 && requested.size == 1)
        load(1)
        check(requested.last() == listOf("3") && writes == 2)
        load(23)
        check(requested.last() == listOf("23") && writes == 3)
        check(homeHeroDetailWindow(candidates, 23).map { it.id } == listOf("23", "0", "1"))
        check(homeHeroDetailWindow(candidates.take(2), 0).size == 2)
        check(homeHeroDetailWindow(emptyList(), 0).isEmpty())

        check(HOME_HERO_DETAIL_FALLBACK_PARALLELISM == 6)
        for (status in listOf(404, 500, 503)) {
            val started = AtomicInteger()
            val peak = AtomicInteger()
            val concurrent = AtomicInteger()
            val allStarted = CompletableDeferred<Unit>()
            var fallbackWrites = 0
            loadHomeHeroDetails(candidates, 0, emptyMap(),
                fetchBatch = { Result.failure(EmbyException("fixture batch unsupported", status)) },
                fetchItem = { media ->
                    val active = concurrent.incrementAndGet()
                    peak.updateAndGet { maxOf(it, active) }
                    if (started.incrementAndGet() == 3) allStarted.complete(Unit)
                    allStarted.await()
                    concurrent.decrementAndGet()
                    media
                },
                publish = { fallbackWrites++; check(it.size == 3) },
            )
            check(started.get() == 3 && peak.get() in 3..6 && fallbackWrites == 1)
        }
        loadHomeHeroDetails(candidates, 0, emptyMap(),
            fetchBatch = { Result.success(emptyList()) }, fetchItem = { error("Empty success is not unsupported") },
            publish = { check(it.keys == setOf("0", "1", "2")) },
        )
        val started = CompletableDeferred<Unit>()
        var cancelledWrites = 0
        val cancelled = launch {
            loadHomeHeroDetails(candidates, 0, emptyMap(),
                fetchBatch = { started.complete(Unit); awaitCancellation() },
                fetchItem = { error("Cancellation must not fall back") }, publish = { cancelledWrites++ },
            )
        }
        started.await()
        cancelled.cancelAndJoin()
        check(cancelledWrites == 0)
    }

    private suspend fun latestRecovery() = coroutineScope {
        var now = 0L
        val circuit = LatestEndpointCircuit(100) { now }
        suspend fun fail() {
            var called = false
            check(circuit.request<String> { called = true; throw EmbyException("offline", 503) } == null)
            check(called)
        }
        val pending = CompletableDeferred<String>()
        val first = async(start = CoroutineStart.UNDISPATCHED) { circuit.request { pending.await() } }
        check(circuit.request { "parent-b" } == "parent-b")
        pending.complete("parent-a")
        check(first.await() == "parent-a")
        fail()
        check(circuit.request { "A" } == "A")
        fail()
        val held = CompletableDeferred<Unit>()
        val lastSlot = async(start = CoroutineStart.UNDISPATCHED) {
            circuit.request<String> {
                held.await()
                throw EmbyException("offline", 500)
            }
        }
        check(circuit.request<String> { error("no failure slot") } == null)
        held.complete(Unit)
        check(lastSlot.await() == null)
        now = 99
        check(circuit.request<String> { error("cooldown") } == null)
        check(LatestEndpointCircuit().request { "other account" } == "other account")
        now++
        val release = CompletableDeferred<Unit>()
        val probe = async(start = CoroutineStart.UNDISPATCHED) { circuit.request { release.await(); "B" } }
        List(10) { async { check(circuit.request<String> { error("duplicate probe") } == null) } }.awaitAll()
        release.complete(Unit)
        check(probe.await() == "B")
        fail()
        check(circuit.request { "C" } == "C")
        fail(); fail()
        now += 100
        fail()
        check(circuit.request<String> { error("failed probe must reopen") } == null)
        now += 100
        val cancelled = launch(start = CoroutineStart.UNDISPATCHED) { circuit.request<Unit> { awaitCancellation() } }
        check(cancelled.isActive)
        cancelled.cancelAndJoin()
        check(circuit.request<String> { error("cancelled probe must reopen") } == null)
        now += 100
        check(circuit.request { "recovered" } == "recovered")
    }

    private suspend fun latestCircuit() {
        Server().use { server ->
            server.latestStatus = NanoHTTPD.Response.Status.INTERNAL_ERROR
            val first = EmbyClient(server.base, userId = "account-a")
            try {
                coroutineScope { List(4) { async { first.getLatest(null) } }.awaitAll() }
                check(server.requests.count { it.path.endsWith("/Latest") } == 2)
                repeat(3) { check(first.getLatest(null).isEmpty()) }
                check(server.requests.count { it.path.endsWith("/Latest") } == 2)
                // A tripped Latest endpoint must not block the other home rows.
                check(first.getItemsByIds(listOf("healthy-row")).single().id == "healthy-row")
            } finally { first.close() }
            val second = EmbyClient(server.base, userId = "account-b")
            try {
                second.getLatest(null)
                check(server.requests.count { it.path == "/emby/Users/account-b/Items/Latest" } == 2)
            } finally { second.close() }
            server.latestStatus = NanoHTTPD.Response.Status.OK
            val relogin = EmbyClient(server.base, userId = "account-a")
            try {
                repeat(2) { relogin.getLatest(null) }
                check(server.requests.count { it.path == "/emby/Users/account-a/Items/Latest" } == 4)
            } finally { relogin.close() }
            check(LatestEndpointCircuit.RETRY_LIMIT == 1)
        }
    }

    private suspend fun cancellationClosesSocket() = coroutineScope {
        // Run both library paging and batch detail cancellation through the actual OkHttp body reader.
        for (batch in listOf(false, true)) {
            ServerSocket(0, 10, InetAddress.getByName("127.0.0.1")).use { server ->
                val bodyStarted = CompletableDeferred<Unit>()
                val peer = async(Dispatchers.IO) {
                    server.accept().use { socket ->
                        socket.soTimeout = 3_000
                        val input = socket.getInputStream().bufferedReader()
                        while (!input.readLine().isNullOrEmpty()) Unit
                        socket.getOutputStream().apply {
                            write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 100000\r\n\r\n{\"Items\":[".toByteArray())
                            flush()
                        }
                        bodyStarted.complete(Unit)
                        input.read() // EOF proves cancellation reached the network socket during body reading.
                    }
                }
                val client = EmbyClient("http://127.0.0.1:${server.localPort}", userId = "cancel")
                try {
                    val request = async { if (batch) client.getItemsByIds(listOf("a")) else client.getItems(parentId = "library") }
                    bodyStarted.await()
                    request.cancelAndJoin()
                    check(withTimeout(2_000L) { peer.await() } == -1) { "Category change did not close HTTP socket" }
                    check(request.isCancelled)
                } finally { client.close() }
            }
        }
    }

    private fun sourceAndImageChecks() {
        val root = File("src/main/java/com/lumina/tv")
        val home = root.resolve("ui/screens/HomeScreen.kt").readText()
        val heroLoad = home.substringAfter("var details by remember").substringBefore("val enrichedItems")
        check(Regex("\\bdetails\\s*=").findAll(heroLoad).count() == 1)
        check("loadHomeHeroDetails" in heroLoad && "snapshotFlow { selection.intValue }" in heroLoad)
        check(!Regex("semaphore\\.withPermit[\\s\\S]{0,100}getItem\\(media.id\\)").containsMatchIn(home))
        check("LaunchedEffect(tab, selectedLibrary, gridStateKey, userDataRevision, client)" in home)
        check("LaunchedEffect(selectedLibrary, gridStateKey, userDataRevision, gridRetryRequested)" in home)
        check("else -> \"tab:${'$'}{tab.name}\"" in home) // Paging also cancels when its owning category changes.
        check("movies = it; loading = false" in home && "series = it; loading = false" in home)
        check("HomeLoadingSkeleton()" in home)

        var images = 0
        root.resolve("ui").walkTopDown().filter { it.extension == "kt" }.forEach { file ->
            val text = file.readText()
            Regex("\\bAsyncImage\\(").findAll(text).forEach { start ->
                var depth = 1
                var end = start.range.last + 1
                while (depth > 0 && end < text.length) {
                    when (text[end++]) { '(' -> depth++; ')' -> depth-- }
                }
                val call = text.substring(start.range.first, end)
                check("placeholder = mediaImagePlaceholder()" in call) { "Missing placeholder: $file" }
                check("error = mediaImagePlaceholder()" in call) { "Missing error: $file" }
                check("fallback = mediaImagePlaceholder()" in call) { "Missing null fallback: $file" }
                images++
            }
        }
        check(images == 16) // Removing HomeLibraryRow removes its single AsyncImage.
        check(".crossfade(false)" in root.resolve("LuminaApp.kt").readText())
        check(".size(1280, 720)" !in home && ".size(384, 216)" !in home)
        val size = mediaImageSize(141.dp, (141f * 9f / 16f).dp, 2f)
        check(size.width == 282 && size.height == 159) // 141dp at density 2, with the layout's 16:9 ratio.
        val original = "http://localhost/emby/Items/id/Images/Primary?tag=image&maxHeight=480"
        val sized = checkNotNull(sizedMediaImageUrl(original, size)).toHttpUrl()
        check(sized.queryParameter("maxHeight") == size.height.toString())
        check(sized.queryParameter("maxWidth") == size.width.toString())
        check(sized.queryParameter("tag") == "image")
        check(sizedMediaImageUrl(sized.toString(), size) == sized.toString())
        val imageClient = EmbyClient("http://localhost/emby")
        try {
            val imageItem = MediaItem(id = "image", name = "Image", imageTag = "poster", backdropTags = mapOf(0 to "wide"))
            for (bounds in listOf(size, mediaImageSize(960.dp, 432.dp, 2f))) {
                val candidates = homeHeroImageCandidates(imageClient, imageItem, bounds.width, bounds.height)
                check(candidates.map { it.source } == listOf("emby"))
                candidates.forEach { candidate ->
                    val query = candidate.url.toHttpUrl()
                    check(query.encodedPath.endsWith("/Images/Backdrop/0") && query.queryParameter("quality") == "90")
                    check(query.queryParameter("maxWidth") == bounds.width.toString())
                    check(query.queryParameter("maxHeight") == bounds.height.toString())
                }
            }
        } finally { imageClient.close() }

        val activity = root.resolve("MainActivity.kt").readText()
        val splashExit = activity.substringAfter("val serverName =").substringBefore("AuroraBackground")
        check("LaunchedEffect(Unit)" in splashExit && "withFrameNanos" in splashExit && "delay(250)" in splashExit)
        check("bootReady" !in splashExit && "loading" !in splashExit && "getItems" !in splashExit)
        check("if (!bootDone)" in activity && "HomeLoadingSkeleton()" in activity)
        val runtime = root.resolve("AppRuntime.kt").readText()
        check("client?.close()" in runtime.substringAfter("private fun activateSession").substringBefore("fun renameSavedServer"))
        check("client = EmbyClient(" in runtime && "client = null" in runtime.substringAfter("fun logout()"))
        val client = root.resolve("data/EmbyClient.kt").readText()
        val batchCode = client.substringAfter("internal suspend fun getItemsByIdsResult").substringBefore("suspend fun getAllItems")
        check("ids.chunked(50)" in batchCode && "LibraryCache" !in batchCode && "userDataRevision" !in batchCode)
        println("M23 SOURCE PASS: detailsAssignments=1 AsyncImage placeholders=$images; Splash exit independent of bootReady/network")
    }
}
