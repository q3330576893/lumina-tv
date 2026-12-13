package com.lumina.tv.player.net

import com.lumina.tv.player.net.StreamCache.Companion.BLOCK_SIZE
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Standalone JVM smoke test with a loopback origin and a raw HTTP client. */
object LocalStreamProxyChecks {
    @JvmStatic
    fun main(args: Array<String>) {
        val dir = Files.createTempDirectory("stream-checks").toFile()
        val requests = CopyOnWriteArrayList<String>()
        val media = String(CharArray(3 * BLOCK_SIZE + 37) { 'A' + it % 23 })
        val waiting = CountDownLatch(1)
        val cancelled = CountDownLatch(1)
        val origin = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val worker = thread(isDaemon = true, name = "proxy-test-origin") {
            while (!origin.isClosed) {
                val peer = try {
                    origin.accept()
                } catch (e: SocketException) {
                    if (origin.isClosed) break else throw e
                }
                peer.use {
                    it.soTimeout = 4000
                    val input = it.getInputStream().bufferedReader()
                    val (method, path) = input.readLine().split(' ')
                    val headers = generateSequence { input.readLine() }.takeWhile { line -> line.isNotEmpty() }
                        .associate { line -> line.substringBefore(':').lowercase() to line.substringAfter(':').trim() }
                    check(headers["authorization"] == "Bearer fixture" && headers["accept-encoding"] == "identity")
                    if (path == "/wait") {
                        waiting.countDown()
                        try {
                            check(input.read() == -1)
                        } catch (_: SocketException) {
                            // Cancellation may reset the TCP connection.
                        }
                        cancelled.countDown()
                        return@use
                    }
                    fun respond(code: Int, body: String, range: String? = null) {
                        val response = buildString {
                            append("HTTP/1.1 $code Origin\r\nContent-Type: video/test\r\nAccept-Ranges: none\r\n")
                            if (range != null) append("Content-Range: $range\r\n")
                            append("Content-Length: ${body.length}\r\nConnection: close\r\n\r\n")
                            if (method != "HEAD") append(body)
                        }
                        it.getOutputStream().write(response.toByteArray())
                    }
                    when (path) {
                        "/media" -> {
                            val range = checkNotNull(headers["range"])
                            requests.add(range)
                            val window = StreamRange.parse(range)?.resolve(media.length.toLong())
                            if (window == null) respond(416, "outside", "bytes */${media.length}")
                            else respond(206, media.substring(window.first.toInt(), window.last.toInt() + 1),
                                "bytes ${window.first}-${window.last}/${media.length}")
                        }
                        "/full" -> respond(200, "0123456789")
                        "/empty" -> respond(200, "")
                        "/denied" -> respond(403, "denied")
                        "/failed" -> respond(503, "failed")
                        "/broken" -> respond(206, "345", "bytes 3-5/10")
                        "/truncated" -> it.getOutputStream().write(("HTTP/1.1 206 Origin\r\n" +
                            "Content-Range: bytes 0-9/10\r\nContent-Length: 10\r\n\r\n123").toByteArray())
                        "/partial" -> when (headers["range"]) {
                            null -> respond(200, "0123456789")
                            "bytes=2-4" -> respond(206, "234", "bytes 2-4/10")
                            "bytes=6-" -> respond(206, "6789", "bytes 6-9/10")
                            "bytes=-2" -> respond(206, "89", "bytes 8-9/10")
                            else -> respond(416, "outside", "bytes */10")
                        }
                        else -> error(path)
                    }
                }
            }
        }
        try {
            checkCache(dir, "http://127.0.0.1:${origin.localPort}", media, requests)
            LocalStreamProxy(dir).use { proxy ->
                fun register(id: String): URI {
                    val auth = mapOf("Authorization" to "Bearer fixture")
                    val local = URI(proxy.register(id, "http://127.0.0.1:${origin.localPort}/$id", auth))
                    check(local.host == "127.0.0.1" && local.path == "/stream/$id")
                    return local
                }
                val full = register("full")
                val partial = register("partial")
                for (url in listOf(full, partial)) {
                    for (method in listOf("GET", "HEAD")) {
                        verify(url, null, 200, "0123456789", method = method)
                        verify(url, "bytes=2-4", 206, "234", "bytes 2-4/10", method)
                        verify(url, "bytes=6-", 206, "6789", "bytes 6-9/10", method)
                        verify(url, "bytes=-2", 206, "89", "bytes 8-9/10", method)
                    }
                }
                verify(full, "bytes=0-0", 206, "0", "bytes 0-0/10")
                verify(full, "bytes=9-99", 206, "9", "bytes 9-9/10")
                verify(full, "bytes=-11", 206, "0123456789", "bytes 0-9/10")
                verify(full, "bytes=10-", 416, "", "bytes */10")
                verify(partial, "bytes=10-", 416, "outside", "bytes */10")
                verify(register("empty"), "bytes=-1", 416, "", "bytes */0")
                for (bad in listOf("bytes=5-3", "bytes=-0", "bytes=-", "bytes=0-1,4-5", "bytes=abc-",
                    "items=1-2", "bytes=9223372036854775808-", "bytes=0-1\r\nRange: bytes=2-3")) {
                    verify(full, bad, 416, "")
                }
                verify(register("denied"), "bytes=2-4", 403, "denied")
                verify(register("failed"), null, 503, "failed")
                verify(register("broken"), "bytes=2-4", 502, "")
                verify(register("truncated"), "bytes=0-2", 502, "")
                check(!dir.resolve("stream/truncated/0.bin").exists())
                proxy.unregister("truncated")
                open(register("wait"), "GET", null).use { socket ->
                    check(waiting.await(2, TimeUnit.SECONDS))
                    proxy.unregister("wait")
                    check(socket.getInputStream().read() == -1)
                    check(cancelled.await(2, TimeUnit.SECONDS))
                }
                verify(full, null, 200, "0123456789")
                for (id in listOf("empty", "denied", "failed", "broken", "partial")) proxy.unregister(id)
                verify(partial, null, 404, "")
                proxy.unregister("full")
                check(runCatching { Socket(full.host, full.port).close() }.isFailure)
                assertWorkersStopped()
                val restarted = register("full")
                verify(restarted, null, 200, "0123456789")
                Socket(restarted.host, restarted.port).use { idle ->
                    idle.soTimeout = 2000
                    proxy.shutdown()
                    try {
                        check(idle.getInputStream().read() == -1)
                    } catch (_: SocketException) {
                        // The idle socket may still have been in the listener backlog.
                    }
                }
                check(runCatching { register("full") }.exceptionOrNull() is IllegalStateException)
                assertWorkersStopped()
            }
        } finally {
            origin.close()
            worker.join(5000)
            dir.deleteRecursively()
        }
        check(!worker.isAlive)
        println("LocalStreamProxyChecks PASS")
    }

    private fun checkCache(dir: File, origin: String, media: String, requests: List<String>) {
        val auth = mapOf("Authorization" to "Bearer fixture")
        fun LocalStreamProxy.registerMedia(id: String) = URI(register(id, "$origin/media", auth))
        fun slice(url: URI, first: Int, last: Int) = verify(url, "bytes=$first-$last", 206,
            media.substring(first, last + 1), "bytes $first-$last/${media.length}")
        LocalStreamProxy(dir).use { proxy ->
            val url = proxy.registerMedia("sparse")
            slice(url, BLOCK_SIZE + 7, BLOCK_SIZE + 69)
            val cold = proxy.cacheStats()
            check(cold.missCount == 1L && cold.hitCount == 0L && cold.bytesFromUpstream == BLOCK_SIZE.toLong())
            slice(url, BLOCK_SIZE + 7, BLOCK_SIZE + 69)
            val warm = proxy.cacheStats()
            check(warm.hitCount == 1L && warm.bytesFromCache == 63L && warm.bytesFromUpstream == cold.bytesFromUpstream)
            check(requests == listOf("bytes=1048576-2097151"))
            slice(url, 0, 3_000_000)
            check(requests.drop(1) == listOf("bytes=0-1048575", "bytes=2097152-3145727"))
            slice(url, BLOCK_SIZE - 3, BLOCK_SIZE + 2)
            check(requests.size == 3)
            verify(url, "bytes=-9", 206, media.takeLast(9), "bytes ${media.length - 9}-${media.lastIndex}/${media.length}")
            check(dir.resolve("stream/sparse/3.bin").length() == 37L)
            verify(url, null, 200, media)
            check(requests.size == 4)
            slice(proxy.registerMedia("isolated"), 0, 15)
            check(requests.size == 5)
            val changed = URI(proxy.register("isolated", "$origin/full", auth))
            verify(changed, "bytes=0-2", 206, "012", "bytes 0-2/10")
        }
        LocalStreamProxy(dir).use { proxy ->
            slice(proxy.registerMedia("sparse"), 0, 15)
            check(requests.size == 5 && proxy.cacheStats().hitCount == 1L)
        }

        val lru = dir.resolve("lru")
        val limit = 2L * BLOCK_SIZE + 1024
        LocalStreamProxy(lru, limit).use { proxy ->
            val a = proxy.registerMedia("a")
            val b = proxy.registerMedia("b")
            slice(a, 0, 2)
            slice(b, 0, 2)
            proxy.unregister("b")
            slice(a, 0, 2)
            slice(a, BLOCK_SIZE, BLOCK_SIZE + 2)
            check(lru.resolve("stream/a/0.bin").isFile && lru.resolve("stream/a/1.bin").isFile)
            check(!lru.resolve("stream/b/0.bin").exists())
            val files = lru.walkTopDown().filter { it.isFile }.toList()
            val used = files.sumOf { it.length() }
            check(used == proxy.cacheStats().cachedBytes && used <= limit)
            check(files.none { it.extension == "tmp" })
            slice(proxy.registerMedia("b"), 0, 2)
            check(proxy.cacheStats().missCount == 4L)
        }
        // A new session's index needs a little space, even before its first block arrives.
        val tight = dir.resolve("tight")
        val occupied = LocalStreamProxy(tight).use { proxy ->
            slice(proxy.registerMedia("first"), 0, 2)
            proxy.cacheStats().cachedBytes
        }
        LocalStreamProxy(tight, occupied + 1).use { proxy ->
            slice(proxy.registerMedia("second"), media.lastIndex, media.lastIndex)
            check(proxy.cacheStats().cachedBytes <= occupied + 1)
            check(!tight.resolve("stream/first/0.bin").exists())
            check(tight.resolve("stream/first/index.json").isFile)
            check(tight.resolve("stream/second/3.bin").length() == 37L)
        }
    }

    private fun assertWorkersStopped() {
        val workers = Thread.getAllStackTraces().keys.filter { it.name == "lumina-stream-proxy" }
        workers.forEach { it.join(2000) }
        check(workers.none { it.isAlive }) { "Proxy thread still running after listener closed" }
    }

    private fun open(url: URI, method: String, range: String?) = Socket(url.host, url.port).apply {
        soTimeout = 3000
        val header = if (range == null) "" else "Range: $range\r\n"
        getOutputStream().write("$method ${url.path} HTTP/1.1\r\nHost: ${url.authority}\r\n$header\r\n".toByteArray())
    }

    private fun verify(url: URI, range: String?, code: Int, body: String, contentRange: String? = null, method: String = "GET") {
        val reply = open(url, method, range).use { it.getInputStream().bufferedReader().readText() }
        val (head, data) = reply.split("\r\n\r\n", limit = 2)
        check(head.startsWith("HTTP/1.1 $code ")) { "$method $url $range -> $head" }
        if (code == 206) check(head.startsWith("HTTP/1.1 206 Partial Content"))
        check("Accept-Ranges: bytes" in head.lines())
        check("Content-Length: ${body.length}" in head.lines())
        check(head.lines().find { it.startsWith("Content-Range:") } == contentRange?.let { "Content-Range: $it" })
        if (body.isNotEmpty()) check("Content-Type: video/test" in head.lines())
        check(data == if (method == "HEAD") "" else body) { "$method $url $range -> $head, ${data.length} bytes" }
    }
}
