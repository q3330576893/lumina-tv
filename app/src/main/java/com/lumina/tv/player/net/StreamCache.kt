package com.lumina.tv.player.net

import okhttp3.Headers
import okhttp3.Request
import okio.ByteString.Companion.encodeUtf8
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING

data class StreamCacheStats(
    val bytesFromUpstream: Long,
    val bytesFromCache: Long,
    val hitCount: Long,
    val missCount: Long,
    val cachedBytes: Long
)

/** One owner per cache directory. The proxy serializes transfers, including cache access. */
internal class StreamCache(cacheDir: File, private val maxBytes: Long = MAX_CACHE_BYTES) {
    private val root = File(cacheDir, "stream")
    private val files = LinkedHashMap<File, Long>(16, 0.75f, true)
    private var used = 0L
    private var lastAccess = 0L
    private var bytesFromUpstream = 0L
    private var bytesFromCache = 0L
    private var hitCount = 0L
    private var missCount = 0L

    class Key(val id: String, request: Request) {
        // Headers.toString() redacts credentials. Hash the actual fields without persisting them.
        val fingerprint = buildString {
            appendLine(id)
            appendLine(request.url)
            for ((name, value) in request.headers) appendLine("$name:$value")
        }.encodeUtf8().sha256().hex()
    }

    data class Metadata(val total: Long, val headers: Headers)

    init {
        require(maxBytes in 1..MAX_CACHE_BYTES)
        // Rebuild access order once. Include dormant sessions and their indexes in the budget.
        root.walkTopDown().maxDepth(2).filter { it.isFile }.sortedBy { it.lastModified() }.forEach {
            if (it.extension == "tmp" && it.delete()) return@forEach
            val size = it.length()
            files[it] = size
            used += size
            lastAccess = maxOf(lastAccess, it.lastModified())
        }
        makeRoom(0)
    }

    @Synchronized
    fun stats() = StreamCacheStats(bytesFromUpstream, bytesFromCache, hitCount, missCount, used)

    @Synchronized
    fun recordUpstream(count: Long) {
        bytesFromUpstream += count
    }

    private fun index(key: Key) = File(root, "${key.id}/index.json")

    fun metadata(key: Key): Metadata? {
        val file = index(key)
        if (!file.isFile) return null
        return try {
            val json = JSONObject(file.readText())
            if (json.getString("key") != key.fingerprint) return null
            val total = json.getLong("total").takeIf { it > 0 } ?: return null
            val headers = Headers.Builder()
            for (name in ENTITY_HEADERS) if (json.has(name)) headers.add(name, json.getString(name))
            Metadata(total, headers.build())
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    @Synchronized
    fun initialize(key: Key, metadata: Metadata): Boolean {
        val file = index(key)
        // Never associate leftover blocks with a new URL, header set or missing index.
        for (old in files.keys.filter { it.parentFile == file.parentFile }) {
            if (!remove(old)) return false
        }
        val json = JSONObject().put("key", key.fingerprint).put("total", metadata.total)
        for (name in ENTITY_HEADERS) metadata.headers[name]?.let { json.put(name, it) }
        return publish(file, json.toString().toByteArray())
    }

    @Synchronized
    fun read(key: Key, block: Long, size: Int, count: Int, enabled: Boolean): ByteArray? {
        val file = File(root, "${key.id}/$block.bin")
        if (enabled && files.containsKey(file) && file.length() == size.toLong()) {
            val data = try { file.readBytes() } catch (_: IOException) { null }
            if (data?.size == size) {
                touch(file)
                touch(index(key))
                hitCount++
                bytesFromCache += count
                return data
            }
        }
        missCount++
        return null
    }

    @Synchronized
    fun write(key: Key, block: Long, bytes: ByteArray) {
        val index = index(key)
        if (!index.isFile) return
        // Keep the index newer than every block that depends on it, including after restart.
        if (publish(File(root, "${key.id}/$block.bin"), bytes, index)) touch(index)
    }

    private fun touch(file: File) {
        files[file] ?: return // Access-order lookup also resolves equal filesystem timestamps.
        lastAccess = maxOf(System.currentTimeMillis(), lastAccess + 1)
        file.setLastModified(lastAccess)
    }

    private fun remove(file: File): Boolean {
        if (!file.delete() && file.exists()) return false
        used -= files.remove(file) ?: 0L
        return true
    }

    private fun makeRoom(size: Long, keep: File? = null): Boolean {
        if (size > maxBytes) return false
        if (used + size <= maxBytes) return true
        for (file in files.keys.toList()) {
            if (file != keep) remove(file)
            if (used + size <= maxBytes) return true
        }
        return false
    }

    private fun publish(file: File, data: ByteArray, keep: File? = null): Boolean {
        if (!remove(file) || !makeRoom(data.size.toLong(), keep)) return false
        val tmp = File(file.parentFile, "${file.name}.tmp")
        return try {
            file.parentFile?.mkdirs()
            tmp.writeBytes(data)
            Files.move(tmp.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            files[file] = data.size.toLong()
            used += data.size
            touch(file)
            true
        } catch (_: IOException) {
            false // Cache failures must not abort an otherwise valid response.
        } finally {
            tmp.delete()
        }
    }

    companion object {
        const val BLOCK_SIZE = 1024 * 1024
        const val MAX_CACHE_BYTES = 512L * 1024 * 1024
        private val ENTITY_HEADERS = listOf("Content-Type", "Content-Encoding")
    }
}
