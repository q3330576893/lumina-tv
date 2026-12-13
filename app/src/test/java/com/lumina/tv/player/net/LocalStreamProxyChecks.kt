package com.lumina.tv.player.net

import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Standalone JVM smoke test with a loopback origin and a raw HTTP client. */
object LocalStreamProxyChecks {
    @JvmStatic
    fun main(args: Array<String>) {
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
                        "/full" -> respond(200, "0123456789")
                        "/empty" -> respond(200, "")
                        "/denied" -> respond(403, "denied")
                        "/failed" -> respond(503, "failed")
                        "/broken" -> respond(206, "345", "bytes 3-5/10")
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
            LocalStreamProxy().use { proxy ->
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
        }
        check(!worker.isAlive)
        println("LocalStreamProxyChecks PASS")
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
        check(data == if (method == "HEAD") "" else body) { reply }
    }
}
