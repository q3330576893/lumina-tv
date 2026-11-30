package com.lumina.tv.data

import android.content.SharedPreferences
import com.lumina.tv.ui.screens.loadDetailRecommendations
import com.lumina.tv.ui.components.VideoSourceProbe
import com.lumina.tv.ui.components.previewProbeCacheKey
import com.lumina.tv.ui.components.previewProbeRequestIdentity
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.json.JSONObject
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.File
import java.lang.reflect.Proxy
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

/** Account isolation, atomic cache commits, credential-scoped probes and reverse-proxy HTTP paths. */
object P5Checks {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        addressChecks()
        contentStateChecks()
        previewChecks()
        homeDiskChecks()
        withTimeout(20_000L) {
            previewProbeChecks()
            recommendationAndHttpChecks()
        }
        println("P5 PASS: normalized identity/basePath, account partitions, atomic/idempotent migration, recommendation invalidation, preview versions/recovery, proxy HTTP; R5-04 atomic home commits; R7-3 credential/client-scoped probes")
    }

    private fun addressChecks() {
        val expected = "https://example.test/Emby"
        val manual = requireNotNull(parseServerAddress(" HTTPS://Example.Test:443/Emby/ "))
        val qr = requireNotNull(parseServerAddress("https://example.test/Emby/web/index.html?user=a&pass=b#login"))
        val pairing = requireNotNull(parseServerAddress("example.test", "https", "443", "/Emby/"))
        val legacyPairing = requireNotNull(parseServerAddress(expected))
        check(listOf(manual, qr, pairing, legacyPairing).all { it.baseUrl == expected }) { "p5-addressChecks-L50" }
        check(manual.withEndpoint("http", 8096).baseUrl == "http://example.test:8096/Emby") { "p5-addressChecks-L51" }
        check(manual.resolve("/Videos/id/stream") == "$expected/Videos/id/stream") { "p5-addressChecks-L52" }
        check(manual.resolve("/Emby/Videos/id/stream") == "$expected/Videos/id/stream") { "p5-addressChecks-L53" }
        check(parseServerAddress("https://[::1]:8920/emby/")?.hostWithPath == "[::1]/emby") { "p5-addressChecks-L54" }
        check(parseServerAddress("host/emby", "http", "8096")?.baseUrl == "http://host:8096/emby") { "p5-addressChecks-L55" }
        check(parseServerAddress("host", "http", "99999") == null) { "p5-addressChecks-L56" }
        check(parseServerAddress("ftp://host/emby") == null) { "p5-addressChecks-L57" }
        check(identityScope(expected, "a") == identityScope("HTTPS://EXAMPLE.TEST:443/Emby/", "a")) { "p5-addressChecks-L58" }
        check(identityScope(expected, "a") != identityScope(expected, "b")) { "p5-addressChecks-L59" }
        check(identityScope(expected, "a") != identityScope("https://example.test/emby", "a")) { "p5-addressChecks-L60" }
        check(identityScope(expected, "a") != identityScope("https://example.test", "a")) { "p5-addressChecks-L61" }
        check(identityScope(expected, "") == null) { "p5-addressChecks-L62" }
    }

    private fun contentStateChecks() {
        val a = requireNotNull(identityScope("https://host/emby", "a"))
        val b = requireNotNull(identityScope("https://host/emby", "b"))
        val item = MediaItem("same", "same", positionTicks = 123L)
        val prefs = MemoryPrefs(mapOf("global_intro_seconds" to 17))
        val first = AccountContentState(prefs.sp, a)
        val second = AccountContentState(prefs.sp, b)
        first.setIntroSeconds(item.id, 30)
        second.setIntroSeconds(item.id, 60)
        first.toggleViewHidden("library")
        first.hideResumeItem(item, 100L)
        check(JSONObject(first.introMapJson).getInt(item.id) == 30) { "p5-contentStateChecks-L76" }
        check(JSONObject(second.introMapJson).getInt(item.id) == 60) { "p5-contentStateChecks-L77" }
        check(first.hiddenViewIds == setOf("library") && second.hiddenViewIds.isEmpty()) { "p5-contentStateChecks-L78" }
        check(first.visibleResumeItems(listOf(item)).isEmpty()) { "p5-contentStateChecks-L79" }
        check(second.visibleResumeItems(listOf(item)) == listOf(item)) { "p5-contentStateChecks-L80" }
        check(AccountContentState(prefs.sp, a).visibleResumeItems(listOf(item)).isEmpty()) { "p5-contentStateChecks-L81" }
        check(first.visibleResumeItems(listOf(item.copy(positionTicks = 456L))).size == 1) { "p5-contentStateChecks-L82" }
        check(first.hiddenResumeIds.isEmpty()) { "p5-contentStateChecks-L83" }
        check(prefs.values["global_intro_seconds"] == 17) { "p5-contentStateChecks-L84" }
        prefs.transactions.filter { edit -> edit.keys.any { it.startsWith("hidden_resume_") } }.forEach { edit ->
            check(edit.containsKey("hidden_resume_ids_account_v1_$a")) { "p5-contentStateChecks-L86" }
            check(edit.containsKey("hidden_resume_positions_account_v1_$a")) { "p5-contentStateChecks-L87" }
        }

        val legacy = mapOf<String, Any>("intro_map" to "{\"same\":42}", "hidden_view_ids" to setOf("library"),
            "hidden_resume_ids" to "{\"same\":100,\"incomplete\":90}", "hidden_resume_positions" to "{\"same\":123}")
        val unknown = MemoryPrefs(legacy)
        listOf(a, b, a, b).forEach { scope ->
            val state = AccountContentState(unknown.sp, scope)
            check(state.introMapJson == "{}" && state.hiddenViewIds.isEmpty() && state.hiddenResumeIds.isEmpty()) { "p5-contentStateChecks-L95" }
        }
        check(legacy.all { (key, value) -> unknown.values[key] == value }) { "p5-contentStateChecks-L97" }

        val known = MemoryPrefs(legacy + ("legacy_content_owner_scope" to a))
        check(AccountContentState(known.sp, b).hiddenResumeIds.isEmpty()) { "p5-contentStateChecks-L100" }
        val beforeMigration = LibraryCache.userDataRevision
        val migrated = AccountContentState(known.sp, a)
        check(LibraryCache.userDataRevision > beforeMigration) { "p5-migration-publishes-cache-revision" }
        check(JSONObject(migrated.introMapJson).getInt("same") == 42) { "p5-contentStateChecks-L102" }
        check(migrated.hiddenViewIds == setOf("library")) { "p5-contentStateChecks-L103" }
        check(migrated.hiddenResumeIds == mapOf("same" to 100L)) { "p5-contentStateChecks-L104" }
        check(migrated.visibleResumeItems(listOf(item)).isEmpty()) { "p5-contentStateChecks-L105" }
        val import = known.transactions.last()
        check(import.keys.containsAll(listOf("hidden_resume_ids", "hidden_resume_positions",
            "hidden_resume_ids_account_v1_$a", "hidden_resume_positions_account_v1_$a", "content_migrated_account_v1_$a"))) { "p5-contentStateChecks-L107" }
        val count = known.transactions.size
        val migratedRevision = LibraryCache.userDataRevision
        AccountContentState(known.sp, a)
        check(LibraryCache.userDataRevision == migratedRevision) { "p5-idempotent-migration-keeps-cache-revision" }
        check(known.transactions.size == count) { "p5-contentStateChecks-L111" }
        check(AccountContentState(known.sp, b).hiddenResumeIds.isEmpty()) { "p5-contentStateChecks-L112" }

        val interrupted = MemoryPrefs(legacy + ("legacy_content_owner_scope" to a))
        interrupted.failApply = true
        val beforeInterruption = LibraryCache.userDataRevision
        check(runCatching { AccountContentState(interrupted.sp, a) }.isFailure) { "p5-contentStateChecks-L116" }
        check(LibraryCache.userDataRevision == beforeInterruption) { "p5-failed-migration-keeps-cache-revision" }
        check(interrupted.values["hidden_resume_ids"] == legacy["hidden_resume_ids"]) { "p5-contentStateChecks-L117" }
        check(!interrupted.values.containsKey("content_migrated_account_v1_$a")) { "p5-contentStateChecks-L118" }
        interrupted.failApply = false
        check(AccountContentState(interrupted.sp, a).hiddenResumeIds == migrated.hiddenResumeIds) { "p5-contentStateChecks-L120" }
        check(LibraryCache.userDataRevision > beforeInterruption) { "p5-migration-retry-publishes-cache-revision" }
    }

    private fun previewChecks() {
        val item = MediaItem("same", "same", runtimeTicks = 100L, contentVersion = "v1")
        val source = MediaSource("source", "main", "mp4", true, true, emptyList(), size = 1000L)
        fun key(user: String = "a", current: MediaItem = item, media: MediaSource = source, type: String = "clip") =
            requireNotNull(previewCacheKey("https://host/emby", user, current, media, type))
        val first = key()
        check(first == key()) { "p5-previewChecks-L129" }
        check(first != key(user = "b")) { "p5-previewChecks-L130" }
        check(first != key(media = source.copy(id = "other"))) { "p5-previewChecks-L131" }
        check(first != key(current = item.copy(contentVersion = "v2"))) { "p5-previewChecks-L132" }
        check(first != key(media = source.copy(size = 2000L))) { "p5-previewChecks-L133" }
        check(first != key(type = "trailer")) { "p5-previewChecks-L134" }
        check(first == key(current = item.copy(positionTicks = 99L, played = true))) { "p5-previewChecks-L135" }
        check(previewResourceKey(first, "etag1", null, "1000") != previewResourceKey(first, "etag2", null, "1000")) { "p5-previewChecks-L136" }
        check(previewContentVersion(JSONObject("{\"Path\":\"a\",\"DateModified\":\"v1\"}")) !=
            previewContentVersion(JSONObject("{\"Path\":\"a\",\"DateModified\":\"v2\"}"))) { "p5-previewChecks-L137" }
        val normal = PreviewCacheRecovery()
        check(!normal.shouldRemove(false) && !normal.shouldRemove(true)) { "p5-previewChecks-L140" }
        check(!normal.retry(false, false)) { "p5-previewChecks-L141" } // Network / decoder capability failure.
        val suspected = PreviewCacheRecovery()
        check(suspected.retry(false, true) && !suspected.shouldRemove(false)) { "p5-previewChecks-L143" }
        check(suspected.shouldRemove(true) && !suspected.shouldRemove(true)) { "p5-previewChecks-L144" }
        check(!suspected.retry(false, true)) { "p5-previewChecks-L145" }
        val corrupt = PreviewCacheRecovery()
        check(corrupt.retry(true, false) && corrupt.shouldRemove(false)) { "p5-previewChecks-L147" }
        check(!corrupt.retry(true, false) && !corrupt.shouldRemove(true)) { "p5-previewChecks-L148" }
    }

    private fun homeDiskChecks() {
        val directory = Files.createTempDirectory("p5-home-disk").toFile()
        val lock = Any()
        val account = AtomicReference<String?>("a")
        val revision = AtomicLong(1L)
        var now = 100_000L
        val store = HomeCacheDiskStore(lock, 30_000L, account::get, revision::get) { now }
        val file = File(directory, "home.json")
        fun snapshot(write: Boolean = false) = requireNotNull(store.snapshot(file, account.get(), revision.get(), write))
        fun write(text: String): Boolean = store.write(snapshot(true)) { check(!Thread.holdsLock(lock)) { "p5-homeDiskChecks-L160" }; text }
        try {
            check(store.snapshot(file, "b", revision.get()) == null) { "p5-homeDiskChecks-L162" }
            check(store.snapshot(file, "a", 0L) == null) { "p5-homeDiskChecks-L163" }
            check(write("first") && file.readText() == "first") { "p5-homeDiskChecks-L164" }
            check(store.snapshot(file, "a", revision.get(), forWrite = true) == null) { "p5-homeDiskChecks-L165" }
            check(store.read(snapshot()) { check(!Thread.holdsLock(lock)) { "p5-homeDiskChecks-L166-outside-lock" }; it } == "first") { "p5-homeDiskChecks-L166-result" }
            now += 30_000L
            val older = snapshot(true)
            val newer = snapshot(true)
            check(store.write(newer) { "newest" }) { "p5-homeDiskChecks-L170" }
            check(!store.write(older) { "older" } && file.readText() == "newest") { "p5-homeDiskChecks-L171" }

            store.invalidate()
            val obsoleteRevision = snapshot(true)
            revision.incrementAndGet()
            check(!store.write(obsoleteRevision) { "stale revision" }) { "p5-homeDiskChecks-L176" }
            val obsoleteAccount = snapshot(true)
            val obsoleteRead = snapshot()
            account.set("b")
            check(!store.write(obsoleteAccount) { "wrong account" }) { "p5-homeDiskChecks-L180" }
            check(store.read(obsoleteRead) { it } == null && file.readText() == "newest") { "p5-homeDiskChecks-L181" }
            account.set("a")
            store.invalidate()

            val readStarted = CountDownLatch(1)
            val readRelease = CountDownLatch(1)
            val result = AtomicReference<String?>("unpublished")
            val readerSnapshot = snapshot()
            val reader = thread {
                result.set(store.read(readerSnapshot) {
                    check(!Thread.holdsLock(lock)) { "p5-homeDiskChecks-L191" }
                    readStarted.countDown()
                    check(readRelease.await(3, TimeUnit.SECONDS)) { "p5-homeDiskChecks-L193" }
                    it
                })
            }
            try {
                check(readStarted.await(3, TimeUnit.SECONDS)) { "p5-homeDiskChecks-L198" }
                synchronized(lock) { revision.incrementAndGet(); store.invalidate() }
            } finally { readRelease.countDown(); reader.join(3_000L) }
            check(!reader.isAlive && result.get() == null) { "p5-homeDiskChecks-L201" }

            // A paused serializer must not hold the cache lock or resurrect a removed/account-switched file.
            for (switchAccount in listOf(false, true)) {
                store.invalidate()
                val writeStarted = CountDownLatch(1)
                val writeRelease = CountDownLatch(1)
                val committed = AtomicReference<Boolean?>()
                val pending = snapshot(true)
                val writer = thread {
                    committed.set(store.write(pending) {
                        check(!Thread.holdsLock(lock)) { "p5-homeDiskChecks-L212" }
                        writeStarted.countDown()
                        check(writeRelease.await(3, TimeUnit.SECONDS)) { "p5-homeDiskChecks-L214" }
                        "stale"
                    })
                }
                try {
                    check(writeStarted.await(3, TimeUnit.SECONDS)) { "p5-homeDiskChecks-L219" }
                    synchronized(lock) {
                        if (switchAccount) account.set("b")
                        store.invalidate(file)
                    }
                } finally { writeRelease.countDown(); writer.join(3_000L) }
                check(!writer.isAlive && committed.get() == false && !file.exists()) { "p5-homeDiskChecks-L225" }
                check(directory.listFiles().orEmpty().none { it.name.endsWith(".tmp") }) { "p5-homeDiskChecks-L226" }
                account.set("a")
            }

            // A failed replacement leaves the existing document intact and does not consume its retry interval.
            check(write("retained")) { "p5-homeDiskChecks-L231" }
            now += 30_000L
            check(!store.write(snapshot(true)) { throw java.io.IOException("encode failure") }) { "p5-homeDiskChecks-L233" }
            check(file.readText() == "retained" && write("retry") && file.readText() == "retry") { "p5-homeDiskChecks-L234" }
            val blocked = File(directory, "blocked").also { check(it.mkdir()) { "p5-homeDiskChecks-L235" } }
            File(blocked, "child").writeText("keep")
            val blockedSnapshot = requireNotNull(store.snapshot(blocked, "a", revision.get(), true))
            check(!store.write(blockedSnapshot) { "cannot replace a nonempty directory" }) { "p5-homeDiskChecks-L238" }
            check(File(blocked, "child").readText() == "keep") { "p5-homeDiskChecks-L239" }
        } finally { directory.deleteRecursively() }
    }

    private suspend fun previewProbeChecks() {
        val attempts = AtomicInteger()
        val firstClient = OkHttpClient.Builder().addInterceptor { chain ->
            attempts.incrementAndGet()
            val allowed = chain.request().header("Authorization") == "Bearer restored-secret"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(if (allowed) 200 else 403).message("probe")
                .header("Content-Type", if (allowed) "video/mp4" else "application/json")
                .body((if (allowed) "0000ftypvideo" else "{}").toResponseBody()).build()
        }.build()
        val secondClient = firstClient.newBuilder().build()
        val url = "https://preview.example.test/movie.mp4?api_key=url-secret"
        val bad = linkedMapOf("Authorization" to "Bearer expired-secret", "Cookie" to "SID=cookie-secret")
        val good = bad + ("Authorization" to "Bearer restored-secret")
        try {
            val key = previewProbeCacheKey(url, "media", bad, firstClient)
            val reordered = linkedMapOf("cookie" to "SID=cookie-secret", "authorization" to "Bearer expired-secret")
            check(key == previewProbeCacheKey(url, "media", reordered, firstClient)) { "p5-previewProbeChecks-L260" }
            check(key != previewProbeCacheKey(url, "media", good, firstClient)) { "p5-previewProbeChecks-L261" }
            check(key != previewProbeCacheKey(url, "media", bad, secondClient)) { "p5-previewProbeChecks-L262" }
            check(key != previewProbeCacheKey("$url&v=2", "media", bad, firstClient)) { "p5-previewProbeChecks-L263" }
            check(key != previewProbeCacheKey(url, "other-media", bad, firstClient)) { "p5-previewProbeChecks-L264" }
            check(previewProbeRequestIdentity(bad, null) != previewProbeRequestIdentity(good, null)) { "p5-previewProbeChecks-L265" }
            check(key.resourceDigest.matches(Regex("[0-9a-f]{64}"))) { "p5-previewProbeChecks-L266" }
            for (secret in listOf("expired-secret", "restored-secret", "cookie-secret", "url-secret")) {
                check(secret !in key.toString()) { "p5-previewProbeChecks-L268" }
            }
            check(VideoSourceProbe.probe(url, "media", bad, firstClient).valid == false && attempts.get() == 1) { "p5-previewProbeChecks-L270" }
            check(VideoSourceProbe.probe(url, "media", reordered, firstClient).valid == false && attempts.get() == 1) { "p5-previewProbeChecks-L271" }
            check(VideoSourceProbe.probe(url, "media", good, firstClient).valid == true && attempts.get() == 2) { "p5-previewProbeChecks-L272" }
            check(VideoSourceProbe.probe(url, "media", good, firstClient).valid == true && attempts.get() == 3) { "p5-previewProbeChecks-L273" }
            check(VideoSourceProbe.probe(url, "media", bad, secondClient).valid == false && attempts.get() == 4) { "p5-previewProbeChecks-L274" }
        } finally {
            firstClient.connectionPool.evictAll()
            secondClient.connectionPool.evictAll()
            firstClient.dispatcher.executorService.shutdownNow()
            secondClient.dispatcher.executorService.shutdownNow()
        }
    }

    private suspend fun recommendationAndHttpChecks() {
        val requests = CopyOnWriteArrayList<String>()
        var watched = true
        val server = ServerSocket(0, 10, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true, name = "p5-proxy") {
            try {
                while (!server.isClosed) server.accept().use { socket ->
                    val input = socket.getInputStream().bufferedReader()
                    val line = input.readLine()
                    val headers = generateSequence { input.readLine()?.takeIf { it.isNotEmpty() } }
                        .associate { it.substringBefore(':').lowercase() to it.substringAfter(':').trim() }
                    repeat(headers["content-length"]?.toIntOrNull() ?: 0) { input.read() }
                    val parts = line.split(' ')
                    val target = parts[1]
                    requests += line
                    val body = when {
                        target.contains("AuthenticateByName") -> "{\"AccessToken\":\"fake\",\"User\":{\"Id\":\"a\",\"Name\":\"A\"}}"
                        target.contains("/System/Info") -> "{\"ServerName\":\"proxy\"}"
                        target.contains("/PlayedItems/") -> { watched = parts[0] != "DELETE"; "{\"Played\":$watched}" }
                        target.contains("/Sessions/") -> "{}"
                        target.contains("/Similar") || target.contains("/Users/") -> {
                            val penalized = watched && !target.contains("/Users/b/") && !target.contains("UserId=b")
                            """{"Items":[{"Id":"candidate","Name":"candidate","Type":"Movie","Genres":["Drama"],"CommunityRating":9,"UserData":{"Played":$penalized}},{"Id":"other","Name":"other","Type":"Movie","Genres":["Drama"],"CommunityRating":1,"UserData":{"Played":false}}]}"""
                        }
                        else -> "{}"
                    }.toByteArray()
                    socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray() + body)
                }
            } catch (e: SocketException) { check(server.isClosed) { "p5-recommendationAndHttpChecks-L311" } }
        }
        val base = "http://127.0.0.1:${server.localPort}/emby"
        val a = EmbyClient(base, userId = "a")
        val b = EmbyClient(base, userId = "b")
        try {
            check(a.testConnection("$base/") == "proxy") { "p5-recommendationAndHttpChecks-L317" }
            check(a.login(base, "a", "fake").baseUrl == base) { "p5-recommendationAndHttpChecks-L318" }
            check(a.imageUrl("item", "tag")?.startsWith("$base/Items/") == true) { "p5-recommendationAndHttpChecks-L319" }
            val absUrl = EmbyClient::class.java.getDeclaredMethod("absUrl", String::class.java).apply { isAccessible = true }
            check(absUrl.invoke(a, "/Videos/item/stream") == "$base/Videos/item/stream") { "p5-recommendationAndHttpChecks-L321" }
            check(absUrl.invoke(a, "/emby/Videos/item/stream") == "$base/Videos/item/stream") { "p5-recommendationAndHttpChecks-L322" }
            val current = MediaItem("current", "current", type = "Movie", genres = listOf("Drama"))
            check(loadDetailRecommendations(a, current.id, current).first().id == "other") { "p5-recommendationAndHttpChecks-L324" }
            val before = requests.size
            check(loadDetailRecommendations(a, current.id, current).first().id == "other") { "p5-recommendationAndHttpChecks-L326" }
            check(requests.size == before) { "p5-recommendationAndHttpChecks-L327" } // Normal re-entry makes no recommendation request.
            check(loadDetailRecommendations(b, current.id, current).first().id == "candidate") { "p5-recommendationAndHttpChecks-L328" }
            val account = requireNotNull(identityScope(base, "a"))
            val oldRevision = DetailRecommendationCache.revision(account)
            check(!a.setPlayed("candidate", false).getOrThrow()) { "p5-recommendationAndHttpChecks-L331" }
            check(DetailRecommendationCache.revision(account) > oldRevision) { "p5-recommendationAndHttpChecks-L332" }
            check(loadDetailRecommendations(a, current.id, current).first().id == "candidate") { "p5-recommendationAndHttpChecks-L333" }
            val key = RelatedCacheKey(account, "race", "Movie", "", "")
            DetailRecommendationCache.put(key, listOf(current), "today", oldRevision)
            check(DetailRecommendationCache.get(key, "today") == null) { "p5-recommendationAndHttpChecks-L336" }
            val bBefore = requests.size
            loadDetailRecommendations(b, current.id, current)
            check(requests.size == bBefore) { "p5-recommendationAndHttpChecks-L339" } // A's mutation leaves B's cache intact.
            val revisionBeforeStart = DetailRecommendationCache.revision(account)
            val start = a.reportStart("candidate", 0L, "source", "DirectPlay", null)
            withTimeout(3_000L) {
                while (DetailRecommendationCache.revision(account) == revisionBeforeStart) yield()
            }
            val revisionBeforeProgress = DetailRecommendationCache.revision(account)
            a.reportProgress(start, 10_000L, false)
            withTimeout(3_000L) {
                while (DetailRecommendationCache.revision(account) == revisionBeforeProgress ||
                    requests.none { it.contains("/Sessions/Playing/Progress") }) yield()
            }
            check(requests.all { it.split(' ')[1].startsWith("/emby/") }) { "p5-recommendationAndHttpChecks-L351" }
        } finally { a.close(); b.close(); server.close(); worker.join(1_000L) }
    }

    private class MemoryPrefs(initial: Map<String, Any>) {
        val values = initial.toMutableMap()
        val transactions = mutableListOf<Map<String, Any?>>()
        var failApply = false
        val sp: SharedPreferences = proxy(SharedPreferences::class.java) { name, args ->
            when (name) {
                "getString", "getStringSet", "getBoolean" -> values[args[0]] ?: args[1]
                "contains" -> values.containsKey(args[0])
                "edit" -> editor()
                else -> error(name)
            }
        }
        private fun editor(): SharedPreferences.Editor {
            val changes = linkedMapOf<String, Any?>()
            lateinit var edit: SharedPreferences.Editor
            edit = proxy(SharedPreferences.Editor::class.java) { name, args ->
                when (name) {
                    "remove" -> { changes[args[0] as String] = null; edit }
                    "putBoolean", "putString", "putStringSet" -> { changes[args[0] as String] = args[1]; edit }
                    "apply" -> {
                        check(!failApply) { "p5-MemoryPrefs-L375" }
                        transactions += changes.toMap()
                        changes.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                        null
                    }
                    else -> error(name)
                }
            }
            return edit
        }
    }

    private fun <T : Any> proxy(type: Class<T>, call: (String, Array<out Any?>) -> Any?): T =
        checkNotNull(type.cast(Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            call(method.name, args ?: emptyArray())
        }))
}
