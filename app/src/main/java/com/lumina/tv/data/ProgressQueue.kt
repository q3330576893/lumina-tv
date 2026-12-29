package com.lumina.tv.data

import android.content.Context
import com.lumina.tv.diag.PageLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

class ProgressQueue internal constructor(
    private val file: File? = null,
    private val storage: ProgressStorage? = file?.let(::FileProgressStorage),
    private val io: SerialProgressIo = ProgressPersistence.io,
) {
    constructor(context: Context, serverUrl: String, userId: String) : this(File(
        context.filesDir,
        "progress_queue_${serverHash(serverUrl)}_${safeUserId(userId)}.json",
    ))

    private val entries = ArrayDeque<PendingProgress>()
    private enum class LoadState { Loading, Missing, Restored, Unreadable, Corrupt }
    private var loadState = if (storage == null) LoadState.Missing else LoadState.Loading
    private var corruptBytes: ByteArray? = null
    private var inFlight: PendingProgress? = null
    private val loaded = CompletableDeferred<Unit>()
    private var revision = 0L
    private var persistedRevision = -1L
    private var writeScheduled = false
    private var persistedSnapshots = 0L
    private var evictedBoundaries = 0L
    private var compactedHeartbeats = 0L
    private var discardRestored = false
    private var closed = false
    private var closingRevision = Long.MAX_VALUE
    private val closedPersistence = CompletableDeferred<Boolean>()
    private val waiters = mutableListOf<Pair<Long, CompletableDeferred<Boolean>>>()

    init {
        if (storage == null) {
            persistedRevision = revision
            loaded.complete(Unit)
        } else io.submit {
            try {
                load()
            } finally {
                loaded.complete(Unit)
            }
        }
    }

    internal suspend fun awaitLoaded() = loaded.await()

    @Synchronized
    fun barrier(): ProgressBarrier = ProgressBarrier(this, revision)

    /** True only after this revision (or a later snapshot) has actually reached storage. */
    suspend fun flushAndAwait(barrier: ProgressBarrier = barrier(), timeoutMs: Long = STOP_FLUSH_TIMEOUT_MS): Boolean {
        require(barrier.owner === this) { "Foreign progress barrier" }
        val completion = CompletableDeferred<Boolean>()
        val persisted = try {
            withTimeoutOrNull(timeoutMs) {
                awaitLoaded()
                synchronized(this@ProgressQueue) {
                    if (persistedRevision >= barrier.revision) completion.complete(true)
                    else if (closed && closedPersistence.isCompleted) completion.complete(false)
                    else {
                        waiters += barrier.revision to completion
                        if (!closed) scheduleWrite()
                    }
                }
                completion.await()
            } ?: false
        } finally {
            synchronized(this) { waiters.removeAll { it.second === completion } }
        }
        if (!persisted) logPersistence("progress flush failed")
        return persisted
    }

    @Synchronized
    internal fun enqueue(event: PendingProgress): ProgressBarrier {
        check(!closed) { "Progress queue is closed" }
        require(event.itemId.isNotBlank() && event.localSessionId.isNotBlank() && event.eventId.isNotBlank())
        require(event.sequence > 0L)
        if (entries.any { it.eventId == event.eventId }) return barrier()
        entries.addLast(event)
        trimToCapacity()
        changed()
        return barrier()
    }

    @Synchronized
    internal fun claimNext(): PendingProgress? {
        check(loaded.isCompleted) { "Progress queue has not loaded" }
        if (closed || loadState == LoadState.Unreadable || loadState == LoadState.Corrupt) return null
        check(inFlight == null) { "Only one progress event may be in flight" }
        return entries.firstOrNull()?.also { inFlight = it }
    }

    @Synchronized
    internal fun release(event: PendingProgress) {
        if (inFlight == event) inFlight = null
    }

    /** Only the exact event claimed for this HTTP request is acknowledged. No position comparison. */
    @Synchronized
    internal fun acknowledge(sent: PendingProgress): Boolean {
        if (closed) return false
        if (inFlight != sent) return false
        val removed = entries.removeAll {
            it.localSessionId == sent.localSessionId && it.sequence == sent.sequence && it.eventId == sent.eventId
        }
        inFlight = null
        if (removed) changed()
        return removed
    }

    @Synchronized
    internal fun snapshot(): List<PendingProgress> = entries.toList()

    @Synchronized
    fun clear() {
        if (closed) return
        discardRestored = true
        entries.clear()
        changed()
    }

    /** Seal admissions, then leave the final snapshot on the application writer ahead of reopen. */
    @Synchronized
    internal fun close(): ProgressBarrier {
        if (closed) return barrier()
        closed = true
        closingRevision = revision
        scheduleWrite()
        if (storage == null) closedPersistence.complete(true)
        return barrier()
    }

    private fun load() {
        var candidate: ByteArray? = null
        for (attempt in 1..LOAD_MAX_ATTEMPTS) {
            if (attempt > 1) {
                // Stay on FIFO IO: delayed recovery must not overwrite a replacement client's outbox.
                // Only this background writer waits; admissions and the flush deadline remain bounded.
                // Blocking is safe here: init submits load() to SerialProgressIo's Dispatchers.IO worker.
                try {
                    Thread.sleep(LOAD_RETRY_DELAY_MS * (attempt - 1))
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    candidate = null
                    break
                }
            }
            var invalid: ByteArray? = null
            val result = runCatching {
                val json = checkNotNull(storage).read()
                if (json == null) {
                    // File.exists() may also be false when access is denied. Only confirmed absence
                    // may initialize an empty outbox; an existing/unknown file must stay untouched.
                    check(file == null || Files.notExists(file.toPath())) { "Progress snapshot absence is unconfirmed" }
                    LoadState.Missing to emptyList<PendingProgress>()
                } else {
                    val restored = try {
                        decode(json)
                    } catch (failure: Exception) {
                        invalid = file?.readBytes()?.takeIf { it.toString(Charsets.UTF_8) == json }
                        throw failure
                    }
                    LoadState.Restored to restored
                }
            }.onFailure {
                logPersistence("progress load failed attempt=$attempt/$LOAD_MAX_ATTEMPTS error=${it.javaClass.simpleName}")
            }.getOrNull()
            if (result == null) {
                candidate = invalid?.takeIf {
                    if (attempt == 1) true else candidate?.contentEquals(it) == true
                }
                continue
            }

            // File order is enqueue order. Wall clocks and playback positions may move backwards.
            synchronized(this) {
                loadState = result.first
                val admitted = entries.toList()
                entries.clear()
                entries.addAll(((if (discardRestored) emptyList() else result.second) + admitted).distinctBy { it.eventId })
                trimToCapacity()
                changed()
            }
            return
        }
        // Unreadable or changing files remain untouched. A stable malformed file can be recovered explicitly.
        val corrupt = candidate
        if (corrupt != null) runCatching { quarantineCorruptFile(corrupt) }.onFailure {
            logPersistence("progress quarantine failed error=${it.javaClass.simpleName}; original retained")
        }
        synchronized(this) {
            corruptBytes = corrupt
            loadState = if (corrupt == null) LoadState.Unreadable else LoadState.Corrupt
        }
    }

    internal suspend fun canRecoverCorruption(): Boolean {
        awaitLoaded()
        return synchronized(this) { !closed && loadState == LoadState.Corrupt }
    }

    /** User-authorized replacement. Share the same FIFO as writes, close and client reopen. */
    internal suspend fun recoverCorruption(): Boolean {
        awaitLoaded()
        val result = CompletableDeferred<Boolean>()
        synchronized(this) {
            if (closed || loadState != LoadState.Corrupt) return false
            io.submit {
                val recovered = runCatching {
                    val (bytes, version, snapshot) = synchronized(this) {
                        if (closed || loadState != LoadState.Corrupt) return@runCatching false
                        Triple(checkNotNull(corruptBytes), revision, entries.toList())
                    }
                    val original = checkNotNull(file)
                    check(original.readBytes().contentEquals(bytes))
                    quarantineCorruptFile(bytes)
                    check(original.readBytes().contentEquals(bytes))
                    persist(snapshot)
                    synchronized(this) {
                        loadState = LoadState.Restored
                        corruptBytes = null
                        persistedRevision = version
                        val completed = waiters.filter { it.first <= version }
                        waiters.removeAll(completed.toSet())
                        completed.forEach { it.second.complete(true) }
                        if (revision > version) scheduleWrite()
                    }
                    true
                }.onFailure {
                    logPersistence("progress recovery failed error=${it.javaClass.simpleName}")
                }.getOrDefault(false)
                result.complete(recovered)
            }
        }
        return result.await()
    }

    private fun decode(json: String): List<PendingProgress> {
        val input = JSONTokener(json)
        val array = JSONArray(input)
        check(input.nextClean() == '\u0000') { "Trailing progress data" }
        return (0 until array.length()).map { index ->
            // A malformed row makes the snapshot untrusted; silently skipping it loses progress too.
            val item = array.getJSONObject(index)
            val itemId = item.stringOrNull("itemId")
                ?: error("Missing progress itemId")
            val localSessionId = item.stringOrNull("localSessionId")
            val eventId = item.stringOrNull("eventId")
            val sequence = item.optLong("sequence", 0L)
            val identified = localSessionId != null && eventId != null && sequence > 0L
            // Legacy rows cannot reveal playback boundaries. Give EACH row an isolated historical
            // session, persist it on this writer, and never infer a live session from item/source IDs.
            val orphanId = if (identified) null else UUID.randomUUID().toString()
            PendingProgress(
                localSessionId = if (identified) checkNotNull(localSessionId) else "orphan-$orphanId",
                sequence = if (identified) sequence else 1L,
                eventId = if (identified) checkNotNull(eventId) else "orphan-event-$orphanId",
                playSessionId = item.stringOrNull("playSessionId"),
                sourceId = item.stringOrNull("sourceId") ?: item.stringOrNull("mediaSourceId"),
                itemId = itemId,
                eventType = ProgressEventType.entries.firstOrNull { it.name.equals(item.optString("eventType"), true) }
                    ?: ProgressEventType.Stop,
                positionMs = item.optLong("positionMs").coerceAtLeast(0L),
                paused = item.optBoolean("paused", false),
                playMethod = item.optString("playMethod", "DirectPlay"),
                at = item.optLong("at"),
            )
        }
    }

    private fun quarantineCorruptFile(contents: ByteArray) {
        val original = checkNotNull(file)
        val digest = MessageDigest.getInstance("SHA-256").digest(contents).joinToString("") { "%02x".format(it) }
        val copy = File(original.parentFile, "${original.name}.corrupt-$digest")
        if (!copy.exists()) {
            val staged = File.createTempFile("${original.name}.corrupt-", ".tmp", original.parentFile)
            try {
                FileOutputStream(staged).use { output ->
                    output.write(contents)
                    output.fd.sync()
                }
                check(staged.readBytes().contentEquals(contents))
                Files.move(staged.toPath(), copy.toPath(), StandardCopyOption.ATOMIC_MOVE)
            } finally {
                staged.delete()
            }
            logPersistence("progress corrupt snapshot quarantined; original retained")
        }
        check(copy.isFile && copy.readBytes().contentEquals(contents)) { "Invalid progress quarantine copy" }
    }

    private fun trimToCapacity() {
        // Only coalesce under pressure. Never cross a session boundary or evict the claimed head.
        while (entries.size > MAX_ENTRIES) {
            val redundantIndex = (0 until entries.lastIndex).firstOrNull { index ->
                val event = entries[index]
                val next = entries[index + 1]
                val previous = entries.getOrNull(index - 1)
                event != inFlight && event.eventType == ProgressEventType.Progress &&
                    next.eventType == ProgressEventType.Progress && next.localSessionId == event.localSessionId &&
                    next.paused == event.paused && next.sequence > event.sequence &&
                    (previous == null || previous.localSessionId != event.localSessionId || previous.paused == event.paused)
            }
            if (redundantIndex != null) {
                entries.removeAt(redundantIndex)
                compactedHeartbeats++
                continue
            }
            val evicted = entries.firstOrNull { it != inFlight && it.eventType == ProgressEventType.Progress }
                ?: entries.firstOrNull { it != inFlight } ?: break
            entries.remove(evicted)
            if (evicted.eventType != ProgressEventType.Progress) evictedBoundaries++
        }
    }

    internal data class PersistenceStats(val snapshots: Long, val compactedHeartbeats: Long, val evictedBoundaries: Long)

    @Synchronized
    internal fun persistenceStats() = PersistenceStats(persistedSnapshots, compactedHeartbeats, evictedBoundaries)

    // Only called under the memory lock; JSON and filesystem work never run under it.
    private fun changed() {
        revision++
        scheduleWrite()
    }

    private fun scheduleWrite() {
        if (storage == null) {
            persistedRevision = revision
            return
        }
        if (writeScheduled || closedPersistence.isCompleted) return
        writeScheduled = true
        io.submit {
            val (version, snapshot, failedWaiters) = synchronized(this) {
                writeScheduled = false
                val version = revision
                Triple(version, entries.toList(), waiters.filter { it.first <= version })
            }
            val recovered = synchronized(this) { loadState == LoadState.Missing || loadState == LoadState.Restored }
            // A flush arriving during an in-progress write queues a retry. Skip it only when
            // the completed write already made this exact revision durable.
            val alreadyPersisted = synchronized(this) { persistedRevision >= version }
            val success = recovered && (alreadyPersisted || runCatching { persist(snapshot) }.onFailure {
                logPersistence("progress persistence failed=${it.javaClass.simpleName}")
            }.isSuccess)
            synchronized(this) {
                if (success) persistedRevision = version
                // A failed snapshot only fails callers that were waiting when that attempt
                // began. Callers that arrived during the filesystem write must observe a
                // subsequent retry, even when it writes the same queue revision.
                val completed = if (success) waiters.filter { it.first <= version } else failedWaiters
                waiters.removeAll(completed.toSet())
                completed.forEach { it.second.complete(success) }
                if (closed && version >= closingRevision && !writeScheduled) {
                    closedPersistence.complete(success)
                    if (!success) logPersistence("progress close persistence failed; pending retained")
                    logPersistence("progress outbox snapshots=$persistedSnapshots compacted=$compactedHeartbeats boundaryEvictions=$evictedBoundaries")
                }
            }
        }
    }

    private fun persist(snapshot: List<PendingProgress>) {
            val json = JSONArray().apply {
                snapshot.forEach { event ->
                    put(JSONObject()
                        .put("localSessionId", event.localSessionId)
                        .put("sequence", event.sequence)
                        .put("eventId", event.eventId)
                        .put("playSessionId", event.playSessionId ?: JSONObject.NULL)
                        .put("sourceId", event.sourceId ?: JSONObject.NULL)
                        .put("itemId", event.itemId)
                        .put("eventType", event.eventType.name)
                        .put("positionMs", event.positionMs)
                        .put("paused", event.paused)
                        .put("playMethod", event.playMethod)
                        .put("at", event.at))
                }
            }.toString()
            checkNotNull(storage).write(json)
        synchronized(this) { persistedSnapshots++ }
    }

    companion object {
        const val MAX_ENTRIES = 50
        const val STOP_FLUSH_TIMEOUT_MS = 2_000L
        internal const val LOAD_MAX_ATTEMPTS = 3
        private const val LOAD_RETRY_DELAY_MS = 100L

        private fun logPersistence(message: String) {
            runCatching { PageLog.add(message) }
        }

        private fun JSONObject.stringOrNull(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

        private fun serverHash(serverUrl: String): String = MessageDigest.getInstance("SHA-256")
            .digest(requireNotNull(canonicalServerKey(serverUrl)) { "Invalid server address" }.toByteArray(Charsets.UTF_8))
            .take(8)
            .joinToString("") { "%02x".format(it) }

        private fun safeUserId(userId: String): String =
            userId.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "unknown" }
    }
}
