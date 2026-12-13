package com.lumina.tv.player.net

import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.BufferedSource
import okio.buffer
import okio.source
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Session registry and loopback HTTP server. Only registered upstream requests can be executed. */
class LocalStreamProxy : AutoCloseable {
    private val client = OkHttpClient.Builder()
        .followRedirects(false)
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .build()
    private val lock = Any()
    private val sessions = mutableMapOf<String, Request>()
    private val connections = mutableSetOf<Connection>()
    private var server: ServerSocket? = null
    private var pool: ThreadPoolExecutor? = null
    private var closed = false

    private class Connection(val socket: Socket) {
        var sessionId: String? = null
        var call: Call? = null

        fun cancel() {
            call?.cancel()
            runCatching { socket.close() }
        }
    }

    fun register(sessionId: String, url: String, headers: Map<String, String>): String = synchronized(lock) {
        check(!closed) { "Proxy is shut down" }
        require(SESSION_ID.matches(sessionId)) { "Invalid session id" }
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
            removeHeader("Range")
            header("Accept-Encoding", "identity")
        }.build()
        val listener = server ?: startListener()
        cancelSession(sessionId)
        sessions[sessionId] = request
        "http://127.0.0.1:${listener.localPort}/stream/$sessionId"
    }

    fun unregister(sessionId: String) = synchronized(lock) {
        sessions.remove(sessionId)
        if (sessions.isEmpty()) stopListener() else cancelSession(sessionId)
    }

    fun shutdown() = synchronized(lock) {
        closed = true
        sessions.clear()
        stopListener()
    }

    override fun close() = shutdown()

    private fun cancelSession(id: String) {
        connections.forEach { if (it.sessionId == id) it.cancel() }
    }

    private fun startListener(): ServerSocket {
        // Pin IPv4 even on devices whose default loopback is ::1.
        val listener = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        val executor = ThreadPoolExecutor(4, 4, 0L, TimeUnit.MILLISECONDS, ArrayBlockingQueue(8)) { task ->
            Thread(task, "lumina-stream-proxy").apply { isDaemon = true }
        }
        server = listener
        pool = executor
        executor.execute { acceptLoop(listener, executor) }
        return listener
    }

    private fun stopListener() {
        server?.close()
        server = null
        connections.forEach { it.cancel() }
        connections.clear()
        pool?.shutdownNow()
        pool = null
    }

    private fun acceptLoop(listener: ServerSocket, executor: ThreadPoolExecutor) {
        while (!listener.isClosed) {
            val socket = try {
                listener.accept()
            } catch (_: IOException) {
                synchronized(lock) {
                    if (server === listener) {
                        sessions.clear()
                        stopListener()
                    }
                }
                return
            }
            if (!socket.inetAddress.isLoopbackAddress) {
                socket.close()
                continue
            }
            val connection = Connection(socket)
            synchronized(lock) {
                if (listener !== server) {
                    connection.cancel()
                    return
                }
                connections.add(connection)
                try {
                    executor.execute { handle(connection) }
                } catch (_: RejectedExecutionException) {
                    connections.remove(connection)
                    connection.cancel()
                }
            }
        }
    }

    private fun handle(connection: Connection) {
        try {
            connection.socket.use { socket ->
                socket.soTimeout = 10_000
                val input = socket.getInputStream().source().buffer()
                val out = socket.getOutputStream()
                val parts = input.readUtf8LineStrict(8192).split(' ', limit = 3)
                if (parts.size != 3) return out.error(400, "Bad Request")
                val method = parts[0]
                if (method != "GET" && method != "HEAD") return out.error(405, "Method Not Allowed")
                val path = parts[1].substringBefore('?')
                if (!path.startsWith("/stream/")) return out.error(404, "Not Found")
                val id = path.removePrefix("/stream/")
                val upstream = synchronized(lock) {
                    if (socket.isClosed) return
                    connection.sessionId = id
                    sessions[id]
                } ?: return out.error(404, "Not Found")

                var rangeHeader: String? = null
                var remaining = 16_384L
                while (true) {
                    if (remaining <= 0) return out.error(431, "Request Header Fields Too Large")
                    val line = input.readUtf8LineStrict(remaining)
                    if (line.isEmpty()) break
                    remaining -= line.length + 2
                    if (line.substringBefore(':').trim().equals("Range", ignoreCase = true)) {
                        if (rangeHeader != null) return out.unsatisfied()
                        rangeHeader = line.substringAfter(':', "").trim()
                    }
                }
                val range = rangeHeader?.let { StreamRange.parse(it) ?: return out.unsatisfied() }
                val request = upstream.newBuilder().method(method, null).apply {
                    if (rangeHeader != null) header("Range", rangeHeader)
                }.build()
                // Publish the call under the same lock that invalidates a session.
                val call = synchronized(lock) {
                    if (socket.isClosed || sessions[id] !== upstream) return
                    client.newCall(request).also { connection.call = it }
                }
                val response = try {
                    call.execute()
                } catch (_: IOException) {
                    return out.error(502, "Bad Gateway")
                }
                response.use { relay(it, range, method == "HEAD", out) }
            }
        } catch (_: IOException) {
            // A disconnect or a truncated response terminates this one-request connection.
        } finally {
            synchronized(lock) { connections.remove(connection) }
        }
    }

    private fun relay(response: Response, range: StreamRange?, head: Boolean, out: OutputStream) {
        // HEAD has an empty OkHttp body even when the representation has a known size.
        val length = response.header("Content-Length")?.toLongOrNull()?.takeIf { it >= 0 }
        val contentRange = response.header("Content-Range")
        if (range == null || (response.code != 200 && response.code != 206)) {
            out.headers(response.code, response.message, length, contentRange, response)
            if (!head) response.body?.byteStream()?.copyTo(out, 32 * 1024)
            return
        }

        val partial = response.code == 206
        val fields = if (partial) CONTENT_RANGE.matchEntire(contentRange.orEmpty())?.groupValues else null
        val total = if (partial) fields?.get(3)?.toLongOrNull() else length
        if (total == null) return out.error(502, "Bad Gateway")
        val window = range.resolve(total) ?: return out.unsatisfied(total)
        val count = window.last - window.first + 1
        if (partial && (fields?.get(1)?.toLongOrNull() != window.first ||
                fields[2].toLongOrNull() != window.last || (length != null && length != count))) {
            return out.error(502, "Bad Gateway")
        }
        out.headers(206, "Partial Content", count, "bytes ${window.first}-${window.last}/$total", response)
        if (head) return
        val source = response.body?.source() ?: return
        // An upstream 200 ignored Range. Discard the prefix and stop exactly at the requested end.
        if (!partial) source.skip(window.first)
        source.copyRange(out, count)
    }

    private fun BufferedSource.copyRange(out: OutputStream, count: Long) {
        val buffer = ByteArray(32 * 1024)
        var remaining = count
        while (remaining > 0) {
            val read = read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
            if (read == -1) return
            out.write(buffer, 0, read)
            remaining -= read
        }
    }

    private fun OutputStream.unsatisfied(total: Long? = null) =
        headers(416, "Range Not Satisfiable", 0, total?.let { "bytes */$it" })

    private fun OutputStream.error(code: Int, reason: String) = headers(code, reason, 0)

    private fun OutputStream.headers(
        code: Int, reason: String, length: Long?, range: String? = null, upstream: Response? = null
    ) {
        val text = buildString {
            append("HTTP/1.1 $code $reason\r\nAccept-Ranges: bytes\r\nConnection: close\r\n")
            if (length != null) append("Content-Length: $length\r\n")
            if (range != null) append("Content-Range: $range\r\n")
            for (name in FORWARDED_HEADERS) {
                upstream?.headers(name)?.forEach { append("$name: $it\r\n") }
            }
            append("\r\n")
        }
        write(text.toByteArray(Charsets.ISO_8859_1))
    }

    private companion object {
        val SESSION_ID = Regex("[A-Za-z0-9_-]{1,128}")
        val CONTENT_RANGE = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+)", RegexOption.IGNORE_CASE)
        val FORWARDED_HEADERS = listOf("Content-Type", "Content-Encoding", "WWW-Authenticate", "Retry-After", "Location")
    }
}
