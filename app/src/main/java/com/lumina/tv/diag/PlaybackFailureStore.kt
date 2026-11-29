package com.lumina.tv.diag

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException
import java.util.concurrent.Executors

/** Freeze on the player thread, serialize every write on IO, retain evidence after leaving playback. */
internal object PlaybackFailureStore {
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "lumina-playback-failure").apply { isDaemon = true }
    }
    private var session: String? = null
    private var latest: String? = null

    @Synchronized
    fun begin(context: Context, sessionId: String) {
        session = sessionId
        latest = "{}"
        enqueue(context.applicationContext, "{}")
    }

    @Synchronized
    fun record(context: Context, sessionId: String, record: JSONObject) {
        if (session != sessionId) return
        val frozen = LogRedactor.redactJson(record.toString())
        latest = frozen
        enqueue(context.applicationContext, frozen)
    }

    @Synchronized
    fun snapshot(sessionId: String): String = if (session == sessionId) latest ?: "{}" else "{}"

    private fun enqueue(context: Context, frozen: String) {
        worker.execute {
            runCatching { write(File(context.filesDir, "diagnostics"), frozen) }
                .onFailure { PageLog.add("playbackFailure writeFailed=${it.javaClass.name}") }
        }
    }

    /** Also used by the JVM archive checks: no Android IO or fabricated facts. */
    internal fun write(directory: File, frozen: String): File {
        directory.mkdirs()
        val out = File(directory, "playback-failure.json")
        val temporary = Files.createTempFile(directory.toPath(), "failure-", ".tmp")
        try {
            Files.write(temporary, LogRedactor.redactJson(JSONObject(frozen).toString()).toByteArray(Charsets.UTF_8))
            try { Files.move(temporary, out.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, out.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally { Files.deleteIfExists(temporary) }
        return out
    }

    /** Called from export IO. Current in-memory evidence wins over a queued/previous disk write. */
    fun forExport(context: Context, supplied: String): String {
        if (runCatching { JSONObject(supplied).length() > 0 }.getOrDefault(false)) return supplied
        synchronized(this) { latest?.let { return it } }
        val file = File(context.filesDir, "diagnostics/playback-failure.json")
        return runCatching {
            if (!file.isFile) "{}" else JSONObject(file.readText(Charsets.UTF_8)).apply {
                if (length() > 0) put("source", "lastSession")
            }.toString()
        }.getOrDefault("{}")
    }
}
