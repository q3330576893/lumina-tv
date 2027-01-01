package com.lumina.tv.diag

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.lang.ref.WeakReference
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.AtomicMoveNotSupportedException
import java.util.concurrent.Executors

/** The root stays the first failure. Only a period from the very same exception may complete it. */
internal class PlaybackFailureHistory(val sessionId: String) {
    var frozen = "{}"
        private set
    private var firstGeneration: Int? = null
    private var firstEvent: String? = null
    private var firstError: WeakReference<Throwable>? = null
    private var periodMissing = false
    private var latestGeneration = Int.MIN_VALUE
    private var awaitingRecovery = false

    fun record(
        session: String, generation: Int, event: String, error: Throwable?, period: String?,
        build: () -> JSONObject,
    ): Boolean {
        if (session != sessionId || generation < latestGeneration) return false
        if (firstGeneration == null) {
            frozen = LogRedactor.redactJson(build().toString())
            firstGeneration = generation
            latestGeneration = generation
            awaitingRecovery = true
            firstEvent = event
            firstError = error?.let { WeakReference(it) }
            periodMissing = period.isNullOrBlank()
            return true
        }
        if (event == "Player.ERROR" && error != null && generation == firstGeneration && firstError?.get() === error) {
            return completePeriod(session, generation, error, period)
        }
        // A later failure may recover too, but cannot replace the original evidence.
        awaitingRecovery = true
        return false
    }

    fun completePeriod(session: String, generation: Int, error: Throwable, period: String?): Boolean {
        if (!periodMissing || session != sessionId || generation != firstGeneration || generation < latestGeneration ||
            firstEvent != "Player.ERROR" || firstError?.get() !== error || period.isNullOrBlank()) return false
        val record = JSONObject(frozen)
        val media3 = record.getJSONObject("media3")
        if (!media3.isNull("mediaPeriodId")) return false
        val safePeriod = LogRedactor.redact(period)
        media3.put("mediaPeriodId", safePeriod)
        record.getJSONObject("timeline").put("mediaPeriodId", safePeriod)
        frozen = record.toString()
        periodMissing = false
        return true
    }

    fun recovery(session: String, generation: Int, result: String, evidence: () -> JSONObject): Boolean {
        if (session != sessionId || firstGeneration == null || generation < latestGeneration) return false
        if (result == "success" && !awaitingRecovery) return false
        val record = JSONObject(frozen)
        val key = if (result == "attempt") "lastRecoveryAttempt" else "lastRecovery"
        val entry = evidence().put("generation", generation).put("sessionId", session).put("result", result)
        record.put(key, JSONObject(LogRedactor.redactJson(entry.toString())))
        frozen = record.toString()
        latestGeneration = generation
        awaitingRecovery = result != "success"
        return true
    }
}

/** Freeze on the player thread, serialize every write on IO, retain evidence after leaving playback. */
internal object PlaybackFailureStore {
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "lumina-playback-failure").apply { isDaemon = true }
    }
    private var history: PlaybackFailureHistory? = null

    @Synchronized
    fun begin(context: Context, sessionId: String) {
        history = PlaybackFailureHistory(sessionId)
        enqueue(context.applicationContext, "{}")
    }

    @Synchronized
    fun update(context: Context, change: (PlaybackFailureHistory) -> Boolean) {
        val current = history ?: return
        if (change(current)) enqueue(context.applicationContext, current.frozen)
    }

    @Synchronized
    fun snapshot(sessionId: String): String = history?.takeIf { it.sessionId == sessionId }?.frozen ?: "{}"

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

    internal fun historical(text: String): String = JSONObject(text).apply {
        fun mark(value: Any?) {
            when (value) {
                is JSONObject -> value.keys().asSequence().toList().forEach { key ->
                    if (key == "source" && value.optString(key) == "current") value.put(key, "lastSession")
                    else mark(value.opt(key))
                }
                is org.json.JSONArray -> for (i in 0 until value.length()) mark(value.opt(i))
            }
        }
        mark(this)
        if (length() > 0) put("source", "lastSession")
    }.toString()

    /** Even an empty player snapshot is authoritative. Only environment exports consult history. */
    fun forExport(context: Context, supplied: String?): String {
        if (supplied != null) return supplied
        synchronized(this) { history?.let { return historical(it.frozen) } }
        val file = File(context.filesDir, "diagnostics/playback-failure.json")
        return runCatching {
            if (!file.isFile) "{}" else historical(file.readText(Charsets.UTF_8))
        }.getOrDefault("{}")
    }
}
