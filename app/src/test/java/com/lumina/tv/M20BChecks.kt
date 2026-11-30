package com.lumina.tv

import com.lumina.tv.data.EmbyClient
import com.lumina.tv.data.ItemsRequestDeduplicator
import com.lumina.tv.data.LibraryCache
import com.lumina.tv.data.Session
import com.lumina.tv.data.closeT07Client
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/** Regression coverage for cache invalidation across user-data and session boundaries. */
internal object M20BChecks {
    suspend fun run() {
        clearSharedRequests()
        userDataInvalidation()
        mutableIdentity()
        lateFailureAfterSwitch(latest = false)
        lateFailureAfterSwitch(latest = true)
        runtimeLifecycle()
        println("M20B PASS: account revision, library revision, reusable clear, shared cancellation, identity resets, late failure isolation, logout/accountSwitch/clientRebuild, owned dispatcher")
    }

    private data class Call(val path: String, val query: Map<String, String>)
    private class Http(private val reply: (Call) -> Pair<Int, String>) : NanoHTTPD("127.0.0.1", 0), AutoCloseable {
        val calls = CopyOnWriteArrayList<Call>()
        val base get() = "http://127.0.0.1:$listeningPort"
        init { start(SOCKET_READ_TIMEOUT, true) }
        override fun serve(session: IHTTPSession): Response {
            if ((session.headers["content-length"]?.toLongOrNull() ?: 0L) > 0L) session.parseBody(mutableMapOf())
            val call = Call(session.uri, session.parameters.mapValues { it.value.first() })
            calls += call
            val (status, body) = reply(call)
            return newFixedLengthResponse(Response.Status.lookup(status), "application/json", body)
        }
        override fun close() = stop()
    }

    private fun item(id: String) = JSONObject().put("Id", id).put("Name", id).put("Type", "Movie")
    private fun page(id: String, played: Boolean = false, favorite: Boolean = false): String =
        JSONObject().put("Items", JSONArray().put(item(id).put("UserData",
            JSONObject().put("Played", played).put("IsFavorite", favorite)))).toString()

    private suspend fun clearSharedRequests() = coroutineScope {
        val cache = ItemsRequestDeduplicator<String, Int>(nowMs = { 0L })
        val entered = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        try {
            check(cache.get("done") { 1 } == 1)
            val first = async(start = CoroutineStart.UNDISPATCHED) {
                cache.get("pending") {
                    entered.complete(Unit)
                    try { awaitCancellation() } finally { cancelled.complete(Unit) }
                }
            }
            entered.await()
            val second = async(start = CoroutineStart.UNDISPATCHED) { cache.get("pending") { error("duplicate load") } }
            cache.clear()
            first.join(); second.join(); cancelled.await()
            check(first.isCancelled && second.isCancelled) { "clear must cancel all shared waiters" }
            check(cache.get("done") { 2 } == 2) { "clear must discard completed results inside 300ms" }
            check(cache.get("pending") { 3 } == 3) { "clear must leave the cache reusable" }
            cache.close()
            val retired = async { cache.get("done") { error("closed load") } }
            retired.join()
            check(retired.isCancelled) { "closed requests must propagate cancellation" }
        } finally { cache.close() }
    }

    private suspend fun userDataInvalidation() {
        val played = AtomicBoolean(true)
        val favorite = AtomicBoolean(false)
        Http { call ->
            when {
                "/PlayedItems/" in call.path -> { played.set(false); 200 to "{\"Played\":false}" }
                "/FavoriteItems/" in call.path -> { favorite.set(true); 200 to "{\"IsFavorite\":true}" }
                else -> 200 to page("candidate", played.get(), favorite.get())
            }
        }.use { server ->
            val reader = EmbyClient(server.base, userId = "a")
            val writer = EmbyClient(server.base, userId = "a")
            val other = EmbyClient(server.base, userId = "b")
            try {
                check(reader.getItems().single().played && other.getItems().single().played)
                val revision = LibraryCache.userDataRevision
                check(!writer.setPlayed("candidate", false).getOrThrow())
                check(LibraryCache.userDataRevision == revision) { "fixture must exercise the independent account revision" }
                check(!reader.getItems().single().played) { "another client's watch mutation must invalidate list dedup" }
                val beforeOther = server.calls.size
                check(other.getItems().single().played && server.calls.size == beforeOther) { "account A must leave B's cached list intact" }
                check(reader.setFavorite("candidate", true).getOrThrow())
                check(reader.getItems().single().isFavorite) { "confirmed favorite change must invalidate list results" }
                val beforeClear = server.calls.size
                LibraryCache.clear()
                reader.getItems()
                check(server.calls.size == beforeClear + 1) { "library revision must still invalidate list dedup" }
            } finally { closeT07Client(reader); closeT07Client(writer); closeT07Client(other) }
        }
    }

    private suspend fun mutableIdentity() {
        val fail = AtomicBoolean(true)
        val lists = AtomicInteger()
        Http { call ->
            when {
                call.path.endsWith("/Latest") -> if (fail.get()) 500 to "{}" else 200 to page("latest")
                "Ids" in call.query -> if (fail.get()) 404 to "{}" else 200 to page("batch")
                call.path.endsWith("/Items") -> 200 to page("list-${lists.incrementAndGet()}")
                else -> 200 to item("batch").toString()
            }
        }.use { server ->
            val client = EmbyClient(server.base, userId = "a", token = "test-one")
            try {
                val changes: List<() -> Unit> = listOf(
                    { client.userId = "b" }, { client.userId = "a" },
                    { client.token = "test-two" }, { client.baseUrl = server.base + "/emby" },
                )
                for (change in changes) {
                    fail.set(true)
                    val old = client.getItems().single().id
                    check(client.getLatest(null).isEmpty())
                    check(client.getItemsByIds(listOf("batch")).single().id == "batch")
                    val before = server.calls.size
                    change()
                    fail.set(false)
                    check(client.getItems().single().id != old)
                    check(client.getLatest(null).single().id == "latest")
                    check(client.getItemsByIds(listOf("batch")).single().id == "batch")
                    check(server.calls.drop(before).count { "Ids" in it.query } == 1) { "batch capability must reset" }
                }
            } finally { closeT07Client(client) }
        }
    }

    private suspend fun lateFailureAfterSwitch(latest: Boolean) = coroutineScope {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        Http { call ->
            if (call.path.startsWith("/Users/a/")) {
                entered.countDown()
                check(release.await(3, TimeUnit.SECONDS)) { "late failure fixture timed out" }
                500 to "{}"
            } else 200 to page("batch")
        }.use { server ->
            val client = EmbyClient(server.base, userId = "a")
            try {
                val old = async { if (latest) client.getLatest(null) else client.getItemsByIds(listOf("batch")) }
                check(withContext(Dispatchers.IO) { entered.await(3, TimeUnit.SECONDS) })
                client.userId = "b"
                release.countDown()
                old.join()
                check(old.isCancelled) { "old account response must be retired" }
                val fresh = if (latest) client.getLatest(null) else client.getItemsByIds(listOf("batch"))
                check(fresh.single().id == "batch")
                check(server.calls.size == 2) { "old failure must not reopen a new account's circuit or trigger fallback" }
            } finally { release.countDown(); closeT07Client(client) }
        }
    }

    private fun metadata(client: EmbyClient): OkHttpClient =
        EmbyClient::class.java.getDeclaredField("http").apply { isAccessible = true }.get(client) as OkHttpClient

    private suspend fun runtimeLifecycle() = coroutineScope {
        val oldPrefs = AppRuntime.prefs
        val oldSession = AppRuntime.session
        val oldClient = AppRuntime.client
        val created = mutableListOf<EmbyClient>()
        Http { call ->
            when {
                call.path.endsWith("/Latest") -> 500 to "{}"
                "Ids" in call.query -> 404 to "{}"
                call.path.endsWith("/Items") -> 200 to page("batch")
                else -> 200 to item("batch").toString()
            }
        }.use { server ->
            try {
                AppRuntime.prefs = null
                AppRuntime.session = null
                AppRuntime.client = null
                for (user in listOf("a", "b", "b")) {
                    val previous = AppRuntime.client
                    AppRuntime.applySession(Session(server.base, "fixture", user, user, "fixture"))
                    val current = requireNotNull(AppRuntime.client).also(created::add)
                    check(metadata(current).dispatcher.maxRequestsPerHost == 6)
                    if (previous != null) {
                        check(metadata(previous).dispatcher !== metadata(current).dispatcher)
                        check(metadata(previous).dispatcher.executorService.isShutdown)
                        val retired = async { previous.getItems() }
                        retired.join()
                        check(retired.isCancelled)
                    }
                    current.getItems()
                    check(current.getLatest(null).isEmpty())
                    check(current.getItemsByIds(listOf("batch")).single().id == "batch")
                }
                check(server.calls.count { it.path.endsWith("/Latest") } == 6)
                check(server.calls.count { "Ids" in it.query } == 3)
                val current = requireNotNull(AppRuntime.client)
                check(AppRuntime.logout() && AppRuntime.client == null && AppRuntime.session == null)
                val retired = async { current.getItems() }
                retired.join()
                check(retired.isCancelled && metadata(current).dispatcher.executorService.isShutdown)
            } finally {
                created.forEach(::closeT07Client)
                AppRuntime.prefs = oldPrefs
                AppRuntime.session = oldSession
                AppRuntime.client = oldClient
            }
        }
    }
}
