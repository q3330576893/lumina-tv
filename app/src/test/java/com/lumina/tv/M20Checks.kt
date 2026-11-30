package com.lumina.tv

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.ItemsRequestDeduplicator
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.closeT07Client
import com.lumina.tv.diag.PageLog
import com.lumina.tv.ui.screens.homeHeroDetailWindow
import com.lumina.tv.ui.screens.loadHomeHeroDetails
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/** Network counts come from a loopback HTTP server, not a mocked EmbyClient. */
object M20Checks {
    fun run() = runBlocking {
        withTimeout(30_000L) {
            batchWindow()
            batchFallback()
            duplicateLists()
            cancelListSocket()
            cancelListSocket(accountSwitch = true)
            latestCircuit()
            M20BChecks.run()
            sourceContracts()
        }
        println("M20 PASS: batch window, one publication, 50-ID cap, fallback concurrency=6, dedup=300ms, socket cancellation, Latest circuit, effect whitelist, first-frame splash and placeholders")
    }

    private data class Call(val path: String, val query: Map<String, String>)
    private class Http(private val reply: (Call) -> Pair<Int, String>) : NanoHTTPD("127.0.0.1", 0), AutoCloseable {
        val calls = CopyOnWriteArrayList<Call>()
        val base: String get() = "http://127.0.0.1:$listeningPort"
        init { start(SOCKET_READ_TIMEOUT, true) }
        override fun serve(session: IHTTPSession): Response {
            val call = Call(session.uri, session.parameters.mapValues { it.value.first() })
            calls += call
            val (status, body) = reply(call)
            return newFixedLengthResponse(Response.Status.lookup(status), "application/json", body)
        }
        override fun close() = stop()
    }

    private fun item(id: String) = JSONObject().put("Id", id).put("Name", id).put("Type", "Movie").put("Overview", "overview-$id")
    private fun page(ids: List<String>) = JSONObject().put("Items", JSONArray(ids.map(::item))).put("TotalRecordCount", ids.size).toString()
    private suspend fun await(latch: CountDownLatch) {
        check(withContext(Dispatchers.IO) { latch.await(3, TimeUnit.SECONDS) }) { "HTTP fixture barrier timed out" }
    }

    private suspend fun batchWindow() {
        Http { call -> 200 to page(call.query["Ids"].orEmpty().split(',').filter(String::isNotEmpty)) }.use { server ->
            val client = EmbyClient(server.base, userId = "m20")
            try {
                val pool = (0 until 24).map { MediaItem("id-$it", "Movie $it") }
                val ids = pool.map { it.id }
                var details = emptyMap<String, MediaItem>()
                var resolved = emptySet<String>()
                var assignments = 0
                suspend fun load(index: Int) = loadHomeHeroDetails(pool, homeHeroDetailWindow(ids, index), details, resolved,
                    fetch = { client.getItemsByIds(it) }, publish = { result, done -> details = result; resolved = done; assignments++ })
                load(0)
                check(server.calls.size == 1 && assignments == 1)
                check(server.calls.single().path == "/Users/m20/Items")
                check(server.calls.single().query["Ids"] == "id-0,id-1,id-2")
                check(details.size == 3 && details["id-0"]?.overview == "overview-id-0")
                check(server.calls.single().query["Limit"] == "3" && server.calls.single().query["Fields"]?.contains("Overview") == true)
                println("M20-1 HTTP candidates=24 initialBatchRequests=1 ids=3 singleDetails=0 detailsAssignments=1")
                load(0)
                check(server.calls.size == 1 && assignments == 1)
                load(1)
                check(server.calls.size == 2 && server.calls.last().query["Ids"] == "id-3" && assignments == 2)
                check(homeHeroDetailWindow(ids, 23) == listOf("id-23", "id-0", "id-1"))
                check(homeHeroDetailWindow(ids.take(2), 1) == listOf("id-1", "id-0"))
                check(homeHeroDetailWindow(emptyList(), 0).isEmpty())
                server.calls.clear()
                check(client.getItemsByIds(ids, "Overview").size == 24)
                check(server.calls.size == 1 && server.calls.single().query["Fields"] == "Overview")
                server.calls.clear()
                check(client.getItemsByIds((0 until 101).map { "chunk-$it" }).size == 101)
                check(server.calls.map { it.query["Limit"] } == listOf("50", "50", "1"))
                check(client.getItemsByIds(listOf("", " ")).isEmpty() && server.calls.size == 3)
                println("M20-1 HTTP fullBatchIds=24 requests=1; chunkIds=101 requests=3 sizes=50,50,1; repeatedWindowRequests=0")
            } finally { closeT07Client(client) }
        }
        Http { 400 to "{}" }.use { server ->
            val client = EmbyClient(server.base, userId = "m20")
            try { check(client.getItemsByIds(listOf("bad")).isEmpty() && server.calls.size == 1) }
            finally { closeT07Client(client) }
        }
    }

    private suspend fun batchFallback() {
        for (status in listOf(404, 500)) {
            val active = AtomicInteger()
            val peak = AtomicInteger()
            val six = CountDownLatch(6)
            Http { call ->
                if (call.query.containsKey("Ids")) status to "{}" else {
                    val current = active.incrementAndGet()
                    peak.updateAndGet { maxOf(it, current) }
                    six.countDown()
                    check(six.await(3, TimeUnit.SECONDS)) { "Fallback did not start six requests" }
                    try { 200 to item(call.path.substringAfterLast('/')).toString() }
                    finally { active.decrementAndGet() }
                }
            }.use { server ->
                val client = EmbyClient(server.base, userId = "m20")
                try {
                    check(client.getItemsByIds((0 until 12).map { "fallback-$it" }).size == 12)
                    check(peak.get() == 6 && server.calls.count { it.query.containsKey("Ids") } == 1)
                    check(server.calls.count { !it.query.containsKey("Ids") } == 12)
                    println("M20-1 HTTP fallbackStatus=$status singleRequests=12 peakConcurrency=${peak.get()}")
                } finally { closeT07Client(client) }
            }
        }
    }

    private suspend fun duplicateLists() = coroutineScope {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        Http {
            entered.countDown()
            check(release.await(3, TimeUnit.SECONDS))
            200 to page(listOf("shared"))
        }.use { server ->
            val client = EmbyClient(server.base, userId = "m20")
            try {
                val a = async(start = CoroutineStart.UNDISPATCHED) { client.getItems(parentId = "library", types = "Movie") }
                val b = async(start = CoroutineStart.UNDISPATCHED) { client.getItems(parentId = "library", types = "Movie") }
                await(entered)
                a.cancelAndJoin()
                check(!b.isCancelled && server.calls.size == 1)
                release.countDown()
                check(b.await().single().id == "shared")
                check(client.getItems(parentId = "library", types = "Movie").single().id == "shared")
                check(server.calls.size == 1)
                delay(330)
                client.getItems(parentId = "library", types = "Movie")
                check(server.calls.size == 2)
                client.getItems(parentId = "library", types = "Series")
                client.getItems(parentId = "library", types = "Movie", startIndex = 40)
                client.getItems(parentId = "library", types = "Movie", fields = "Genres")
                client.getItems(parentId = "library", types = "Movie", genre = "Drama")
                client.userId = "other"
                client.getItems(parentId = "library", types = "Movie")
                check(server.calls.size == 7)
                println("M20-2 HTTP concurrentAndSequentialIdentical=1 expiryReload=1 distinctParameterOrAccountRequests=5 sharedCallerCancellation=PASS")
            } finally { release.countDown(); closeT07Client(client) }
        }
        var now = 0L
        var loads = 0
        val clocked = ItemsRequestDeduplicator<String, Int>(nowMs = { now })
        try {
            check(clocked.get("x") { ++loads } == 1)
            now = 299
            check(clocked.get("x") { ++loads } == 1)
            now = 300
            check(clocked.get("x") { ++loads } == 2)
        } finally { clocked.close() }
    }

    private suspend fun cancelListSocket(accountSwitch: Boolean = false) = coroutineScope {
        val entered = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val server = ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true, name = "m20-cancel-http") {
            server.accept().use { socket ->
                try {
                    val input = socket.getInputStream().bufferedReader()
                    while (!input.readLine().isNullOrEmpty()) { }
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 100000\r\n\r\n".toByteArray())
                        flush()
                    }
                    entered.countDown()
                    // The client must close a body still being read, not merely abandon UI publication.
                    socket.soTimeout = 2500
                    check(socket.getInputStream().read() == -1)
                    closed.countDown()
                } catch (_: java.net.SocketException) { closed.countDown() }
            }
        }
        val client = EmbyClient("http://127.0.0.1:${server.localPort}", userId = "m20")
        try {
            val request = async { client.getItems(parentId = "cancelled-category") }
            await(entered)
            if (accountSwitch) {
                client.userId = "next-account"
                request.join()
            } else request.cancelAndJoin()
            await(closed)
            check(request.isCancelled)
            println("M20-2 HTTP ${if (accountSwitch) "accountSwitchCancellation" else "lastCallerCancellation"}=PASS socketClosed=true")
        } finally { closeT07Client(client); server.close(); worker.join(3000) }
    }

    private suspend fun latestCircuit() = coroutineScope {
        val count = AtomicInteger()
        val before = PageLog.tail().lines().count { "latestUnavailable" in it }
        Http { count.incrementAndGet(); 500 to "{}" }.use { server ->
            val client = EmbyClient(server.base, userId = "m20")
            try {
                (0 until 8).map { async { client.getLatest("library-$it") } }.awaitAll().forEach { check(it.isEmpty()) }
                check(count.get() == 2 && server.calls.all { it.path.endsWith("/Items/Latest") })
                check(PageLog.tail().lines().count { "latestUnavailable" in it } - before == 1)
                client.getLatest(null)
                check(count.get() == 2)
                println("M20-4 HTTP callers=9 latestRequests=2 retries=1 circuitOpen=true PageLogEntries=1")
            } finally { closeT07Client(client) }
            val newSession = EmbyClient(server.base, userId = "m20")
            try { newSession.getLatest(null); check(count.get() == 4) }
            finally { closeT07Client(newSession) }
        }
    }

    private fun sourceContracts() {
        val root = if (File("src/main").isDirectory) File("src/main/java/com/lumina/tv") else File("app/src/main/java/com/lumina/tv")
        val home = root.resolve("ui/screens/HomeScreen.kt").readText()
        check("getItem(media.id)" !in home && "Semaphore(2)" !in home)
        val hero = home.substringAfter("private fun Hero(").substringBefore("private fun HeroThumbnail(")
        check("client.getItemsByIds(ids)" in hero)
        check(Regex("\\bdetails\\s*=").findAll(hero).count() == 1)
        val allowed = setOf("client", "tab", "gridStateKey", "gridState", "userDataRevision", "selectedLibrary", "reloadToken",
            "views", "gridRetryRequested", "itemIds", "active", "lifecycle", "item", "lowMemory", "imageWidth", "imageHeight")
        val dataEffects = mutableListOf<String>()
        Regex("LaunchedEffect\\(([^)]*)\\)\\s*\\{").findAll(home).forEach { match ->
            var depth = 1
            var end = match.range.last + 1
            while (depth > 0 && end < home.length) {
                when (home[end++]) { '{' -> depth++; '}' -> depth-- }
            }
            val body = home.substring(match.range.last + 1, end)
            if (Regex("getItems(?:Page|ByIds)?\\(|getViews\\(|getLatest\\(|loadFrame\\(|loadHomeHeroImage\\(|loadHomeHeroDetails\\(").containsMatchIn(body)) {
                val keys = match.groupValues[1].split(',').map(String::trim)
                check(keys.all { it in allowed }) { "Data effect key outside whitelist: $keys" }
                check(keys.none { Regex("index|focus", RegexOption.IGNORE_CASE).containsMatchIn(it) })
                dataEffects += keys.joinToString(",")
            }
        }
        check(dataEffects.size >= 7)
        check("loadLibraryCounts(c, views)" !in home && "visibleViews.take(3)" in home)
        check("if (visibleViews.isEmpty()) return@LaunchedEffect" in home)
        check("val vA = async { section" in home && "{ views = it }" in home)
        val restore = home.substringAfter("LaunchedEffect(client, tab, gridStateKey, gridState, userDataRevision, selectedLibrary)")
            .substringBefore("var viewContents")
        check("scope.launch" !in restore)
        val artwork = root.resolve("ui/components/LoadingArtwork.kt").readText()
        check("placeholder = placeholder, error = placeholder, fallback = placeholder" in artwork)
        check(".crossfade(false)" in artwork && "LoadingSkeleton" in artwork && "drawWithCache" in artwork)
        check("ValueAnimator.areAnimatorsEnabled()" in artwork && "Lifecycle.State.STARTED" in artwork)
        check("imageHeight = with(LocalDensity.current)" in home && "size(imageWidth, imageHeight)" in home)
        check("loading && tab != HomeTab.Recommend" in home && "if (frame == null) LoadingSkeleton" in home)
        val main = root.resolve("MainActivity.kt").readText()
        val splash = main.substringAfter("val startedAt = android.os.SystemClock.elapsedRealtime()")
            .substringBefore("bootDone = true")
        check("withFrameNanos { }" in splash && "300L" in splash && "bootReady" !in splash && "loading" !in splash)
        check("boot-transition" !in main && "delay(320)" !in main)
        check("invokeOnCancellation { call.cancel() }" in root.resolve("data/RequestBudget.kt").readText())
        println("M20-2 source dataEffects=${dataEffects.size} forbiddenIndexOrFocusKeys=0 whitelist=PASS")
        dataEffects.forEach { println("M20 effect keys=[$it]") }
        println("M20-3 source splash=firstFrame+300ms placeholders=PASS measuredImageSizes=PASS progressiveViews=PASS")
    }
}
