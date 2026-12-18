package com.lumina.tv.player.net

import com.lumina.tv.player.net.StreamCache.Companion.BLOCK_SIZE
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Headers
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.buffer
import okio.source
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** Loopback server. Pass context.cacheDir as the parent of the stream cache. */
class LocalStreamProxy(cacheDir: File, maxCacheBytes: Long = StreamCache.MAX_CACHE_BYTES) : AutoCloseable {
    private val cache = StreamCache(cacheDir, maxCacheBytes)
    private val transferLock = Any()

    fun cacheStats(): StreamCacheStats = cache.stats()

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
            // Close the client first so a cancelled upstream cannot race to send a 502.
            runCatching { socket.close() }
            call?.cancel()
        }
    }

    private class FailureHandler(val notify: () -> Unit)

    fun register(sessionId: String, url: String, headers: Map<String, String>,
        onFailure: (() -> Unit)? = null): String = synchronized(lock) {
        check(!closed) { "Proxy is shut down" }
        require(SESSION_ID.matches(sessionId)) { "Invalid session id" }
        val request = Request.Builder().url(url).apply {
            if (onFailure != null) tag(FailureHandler::class.java, FailureHandler(onFailure))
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
                val failures = synchronized(lock) {
                    if (server === listener) {
                        val handlers = sessions.values.mapNotNull { it.tag(FailureHandler::class.java) }
                        sessions.clear()
                        stopListener()
                        handlers
                    } else emptyList()
                }
                failures.forEach { it.notify() }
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
                // Cancellation uses lock, never the transfer lane held during blocking I/O.
                synchronized(transferLock) {
                    if (socket.isClosed) return
                    Transfer(connection, id, upstream, out).serve(method, rangeHeader, range)
                }
            }
        } catch (_: IOException) {
            // A disconnect or a truncated response terminates this one-request connection.
        } finally {
            synchronized(lock) { connections.remove(connection) }
        }
    }

    private inner class Transfer(
        val connection: Connection, val id: String, val upstream: Request, val out: OutputStream
    ) {
        private var response: Response? = null
        private var position = 0L
        private var committed = false

        private fun fetch(range: String?, head: Boolean = false): Response {
            response?.close()
            val request = upstream.newBuilder().apply {
                if (head) head()
                if (range != null) header("Range", range)
            }.build()
            val call = synchronized(lock) {
                if (connection.socket.isClosed || sessions[id] !== upstream) throw IOException("Cancelled")
                client.newCall(request).also { connection.call = it }
            }
            position = 0
            return call.execute().also { response = it }
        }

        fun serve(method: String, header: String?, range: StreamRange?) {
            try {
                if (method == "HEAD") return relay(fetch(header, head = true), range, head = true)
                val key = StreamCache.Key(id, upstream)
                val saved = cache.metadata(key)
                var writable = true
                val meta = saved ?: run {
                    // A suffix has no absolute offset until the origin reports the total.
                    val start = header?.substringAfter('=')?.substringBefore('-')?.toLongOrNull()
                    val first = start?.let { blockHeader(it / BLOCK_SIZE) } ?: header
                    val initial = fetch(first)
                    if (initial.code != 200 && initial.code != 206 ||
                        header == null && (initial.code != 200 || initial.length == null || initial.length == 0L)) {
                        return relay(initial, range)
                    }
                    val total = validate(initial, first?.let { StreamRange.parse(it) })
                    if (range != null && range.resolve(total) == null) {
                        if (initial.code == 200) return out.unsatisfied(total)
                        return relay(fetch(header), range)
                    }
                    if (initial.code == 206 && start == null && position % BLOCK_SIZE != 0L) {
                        initial.close()
                        response = null
                    }
                    StreamCache.Metadata(total, initial.headers).also { writable = cache.initialize(key, it) }
                }
                val window = if (range == null) 0L until meta.total else range.resolve(meta.total)
                    ?: return relay(fetch(header), range)
                for (block in window.first / BLOCK_SIZE..window.last / BLOCK_SIZE) {
                    val base = block * BLOCK_SIZE
                    val size = minOf(BLOCK_SIZE.toLong(), meta.total - base).toInt()
                    val offset = maxOf(0L, window.first - base).toInt()
                    val count = minOf(size.toLong(), window.last - base + 1).toInt() - offset
                    val bytes = cache.read(key, block, size, count, writable) ?: run {
                        val data = download(block, size, meta.total) ?: return
                        if (writable) cache.write(key, block, data)
                        data
                    }
                    if (!committed) {
                        committed = true
                        if (range == null) out.headers(200, "OK", meta.total, upstream = meta.headers)
                        else out.partial(window, meta.total, meta.headers)
                    }
                    // A player may abandon a response on seek. Only upstream failures need a reload.
                    try {
                        out.write(bytes, offset, count)
                    } catch (_: IOException) {
                        return
                    }
                }
            } catch (_: IOException) {
                if (!connection.socket.isClosed) {
                    upstream.tag(FailureHandler::class.java)?.notify?.invoke()
                    if (!committed) out.error(502, "Bad Gateway")
                }
            } finally {
                response?.close()
            }
        }

        private fun blockHeader(block: Long): String {
            val base = block * BLOCK_SIZE
            return "bytes=$base-${base + (BLOCK_SIZE - 1)}"
        }

        private fun download(block: Long, size: Int, total: Long): ByteArray? {
            val current = response ?: run {
                val header = blockHeader(block)
                val next = fetch(header)
                if (next.code != 200 && next.code != 206) {
                    if (committed) throw IOException("Block unavailable")
                    if (!committed) relay(next, null)
                    return null
                }
                if (validate(next, StreamRange.parse(header)) != total) throw IOException("Length changed")
                next
            }
            val source = current.body?.source() ?: throw IOException("Missing body")
            // Keep an ignored-Range 200 open and advance it only as far as the next missing block.
            val skip = block * BLOCK_SIZE - position
            if (skip > 0) {
                source.skip(skip)
                cache.recordUpstream(skip)
            }
            val bytes = source.readByteArray(size.toLong())
            cache.recordUpstream(size.toLong())
            position = block * BLOCK_SIZE + size
            if (current.code == 206 && position >= responseEnd) {
                current.close()
                response = null
            }
            return bytes
        }

        private val Response.length: Long?
            get() = header("Content-Length")?.toLongOrNull()?.takeIf { it >= 0 }

        private var responseEnd = 0L

        private fun validate(res: Response, requested: StreamRange?): Long {
            if (res.code == 200) return res.length ?: throw IOException("Unknown length")
            val fields = CONTENT_RANGE.matchEntire(res.header("Content-Range").orEmpty())?.groupValues
                ?: throw IOException("Invalid Content-Range")
            val total = fields[3].toLongOrNull() ?: throw IOException("Unknown length")
            val window = requested?.resolve(total) ?: throw IOException("Invalid range")
            if (fields[1].toLongOrNull() != window.first || fields[2].toLongOrNull() != window.last ||
                (res.length != null && res.length != window.last - window.first + 1)) {
                throw IOException("Unexpected Content-Range")
            }
            position = window.first
            responseEnd = window.last + 1
            return total
        }

        private fun relay(res: Response, range: StreamRange?, head: Boolean = false) {
            if (range != null && (res.code == 200 || res.code == 206)) {
                val total = validate(res, range)
                val window = range.resolve(total) ?: return out.unsatisfied(total)
                committed = true
                out.partial(window, total, res.headers)
                if (!head) {
                    val source = res.body?.source() ?: return
                    if (res.code == 200) {
                        source.skip(window.first)
                        cache.recordUpstream(window.first)
                    }
                    var remaining = window.last - window.first + 1
                    val buffer = ByteArray(32 * 1024)
                    while (remaining > 0) {
                        val count = source.read(buffer, 0, minOf(remaining, buffer.size.toLong()).toInt())
                        if (count == -1) return
                        cache.recordUpstream(count.toLong())
                        out.write(buffer, 0, count)
                        remaining -= count
                    }
                }
                return
            }
            committed = true
            out.headers(res.code, res.message, res.length, res.header("Content-Range"), res.headers)
            if (!head) res.body?.byteStream()?.copyTo(out, 32 * 1024)?.let(cache::recordUpstream)
        }
    }

    private fun OutputStream.partial(window: LongRange, total: Long, headers: Headers) =
        headers(206, "Partial Content", window.last - window.first + 1, "bytes ${window.first}-${window.last}/$total", headers)

    private fun OutputStream.unsatisfied(total: Long? = null) =
        headers(416, "Range Not Satisfiable", 0, total?.let { "bytes */$it" })

    private fun OutputStream.error(code: Int, reason: String) = headers(code, reason, 0)

    private fun OutputStream.headers(
        code: Int, reason: String, length: Long?, range: String? = null, upstream: Headers? = null
    ) {
        val text = buildString {
            append("HTTP/1.1 $code $reason\r\nAccept-Ranges: bytes\r\nConnection: close\r\n")
            if (length != null) append("Content-Length: $length\r\n")
            if (range != null) append("Content-Range: $range\r\n")
            for (name in FORWARDED_HEADERS) {
                upstream?.values(name)?.forEach { append("$name: $it\r\n") }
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
