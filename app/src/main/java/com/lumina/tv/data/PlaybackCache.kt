package com.lumina.tv.data

import android.content.Context
import android.net.Uri
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.NoOpCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import com.lumina.tv.AppRuntime
import com.lumina.tv.diag.PageLog
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object PlaybackCache {
    private const val DEFAULT_LIMIT = 512L * 1024L * 1024L
    private const val DAY_MS = 24L * 60L * 60L * 1000L
    private val readers = CacheReaders(this)
    private val sensitiveParams = setOf("api_key", "apikey", "token", "access_token", "authorization", "auth", "x-emby-token")
    private data class OpenCache(val cache: SimpleCache, val database: StandaloneDatabaseProvider)
    private var instance: OpenCache? = null
    @Volatile private var limitBytes = DEFAULT_LIMIT
    private var configured = false

    /** Only applies prefs; does not create SimpleCache. Safe before every entry point. */
    @Synchronized
    fun initialize(context: Context) {
        AppRuntime.init(context)
        val savedLimit = requireNotNull(AppRuntime.prefs).playbackCacheBytes
        setLimit(savedLimit)
        if (!configured) {
            configured = true
            PageLog.add("playbackCache initialized bytes=$savedLimit enabled=${savedLimit > 0L}")
        }
    }

    fun setLimit(bytes: Long) {
        val normalized = bytes.coerceAtLeast(0L)
        synchronized(this) {
            if (limitBytes == normalized) return
            check(readers.idle())
            releaseLocked()
            limitBytes = normalized
        }
    }

    fun enabled(): Boolean = limitBytes > 0L

    fun get(context: Context): SimpleCache? {
        synchronized(this) {
            return runCatching {
                initialize(context)
                if (!enabled()) return null
                openCacheLocked(context)
            }.getOrNull()
        }
    }

    private fun cacheDirectory(context: Context) = File(context.applicationContext.filesDir, "playback_cache")

    /** Callers hold this object's lock, including maintenance while normal cache use is disabled. */
    private fun openCacheLocked(context: Context): SimpleCache {
        instance?.let { return it.cache }
        val database = StandaloneDatabaseProvider(context.applicationContext)
        try {
            val cache = SimpleCache(
                cacheDirectory(context),
                if (enabled()) LeastRecentlyUsedCacheEvictor(limitBytes) else NoOpCacheEvictor(),
                database,
            )
            instance = OpenCache(cache, database)
            return cache
        } catch (failure: Exception) {
            runCatching { database.close() }.onFailure { failure.addSuppressed(it) }
            throw failure
        }
    }

    private fun releaseLocked() {
        val open = instance ?: return
        // Media3 1.7.1 holds the cache monitor during initialization. Synchronized release
        // waits for it, flushes the index and unlocks the folder without closing the provider.
        open.cache.release()
        instance = null
        open.database.close()
    }

    fun dataSourceFactory(context: Context, upstream: androidx.media3.datasource.DataSource.Factory): androidx.media3.datasource.DataSource.Factory? =
        runCatching {
            val cache = get(context) ?: return null
            CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(upstream)
                .setCacheKeyFactory(CacheKeyFactory { spec -> safeKey(spec) })
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .let(readers::protect)
        }.getOrNull()

    fun spaceBytes(context: Context): Long = PlaybackCacheStorage(cacheDirectory(context), this).spaceBytes()

    fun clear(context: Context): Result<Unit> = PlaybackCacheStorage(cacheDirectory(context), this).clear(
        release = { check(readers.idle()); releaseLocked() },
        delete = { directory ->
            val database = StandaloneDatabaseProvider(context.applicationContext)
            try { SimpleCache.delete(directory, database) } finally { database.close() }
        },
    ).onFailure { PageLog.add("playbackCache clear failed=${it.javaClass.simpleName}") }

    suspend fun autoTrim(context: Context, force: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        synchronized(this@PlaybackCache) {
            runCatching {
                if (!readers.idle()) return@runCatching
                initialize(context)
                val now = System.currentTimeMillis()
                if (!force && now - (AppRuntime.prefs?.playbackCacheLastTrimAt ?: 0L) < DAY_MS) return@runCatching
                if (cacheDirectory(context).exists()) {
                    val cache = openCacheLocked(context)
                    try {
                        trimPlaybackSpans(
                            cache.keys.asSequence().flatMap { cache.getCachedSpans(it).asSequence() },
                            now, DAY_MS, limitBytes, space = { cache.cacheSpace },
                            modified = { it.file?.lastModified() }, remove = cache::removeSpan,
                        )
                    } finally {
                        if (!enabled()) releaseLocked()
                    }
                }
                AppRuntime.prefs?.playbackCacheLastTrimAt = now
            }
        }.onFailure { error ->
            PageLog.add("playbackCache autoTrim failed=${error.javaClass.simpleName}")
        }
    }

    fun mediaKey(server: String, user: String, itemId: String, source: MediaSource,
        target: EmbyClient.PlaybackTarget): String? = playbackCacheKey(
        server = server,
        user = user,
        itemId = itemId,
        sourceId = source.id,
        contentValidator = source.contentValidator,
        sourceSize = source.size,
        mode = target.playMethod,
        routeIdentity = stablePlaybackRouteIdentity(target.url),
        audioIndex = target.trackIntent?.audioIndex,
        subtitleMode = target.trackIntent?.subtitleMode?.name,
        subtitleIndex = target.trackIntent?.requestedSubtitleIndex,
        startPositionMs = target.startPositionMs,
    )

    private fun safeKey(spec: DataSpec): String {
        val raw = spec.key ?: spec.uri.toString()
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return sha256(raw)
        if (uri.isOpaque) return raw
        val builder = uri.buildUpon().clearQuery()
        uri.queryParameterNames.forEach { name ->
            if (name.lowercase() !in sensitiveParams) {
                uri.getQueryParameters(name).forEach { value -> builder.appendQueryParameter(name, value) }
            }
        }
        return builder.build().toString()
    }

    private fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}

/** Maintenance shares the instance lock and reports failed/partial deletes instead of claiming success. */
internal class PlaybackCacheStorage(private val directory: File, private val lock: Any) {
    fun spaceBytes(): Long = synchronized(lock) { diskBytes(directory) }

    private fun diskBytes(file: File): Long = when {
        !file.exists() -> 0L
        file.isFile -> file.length()
        else -> checkNotNull(file.listFiles()) { "Cannot inspect playback cache" }.sumOf(::diskBytes)
    }

    fun clear(release: () -> Unit, delete: (File) -> Unit): Result<Unit> = synchronized(lock) {
        runCatching {
            release()
            if (directory.exists()) {
                delete(directory)
                check(!directory.exists()) { "Playback cache was only partially cleared" }
            }
        }
    }
}

internal fun <T> trimPlaybackSpans(
    spans: Sequence<T>,
    now: Long,
    maxAge: Long,
    limit: Long,
    space: () -> Long,
    modified: (T) -> Long?,
    remove: (T) -> Unit,
) {
    val candidates = ArrayList<Pair<T, Long>>()
    val mayTrimBySize = limit > 0
    for (span in spans) {
        val timestamp = modified(span) ?: continue
        if (now - timestamp >= maxAge) remove(span)
        else if (mayTrimBySize) candidates.add(span to timestamp)
    }
    if (mayTrimBySize && space() > limit * 0.9) {
        candidates.sortBy { it.second }
        for ((span, _) in candidates) {
            if (space() <= limit * 0.7) break
            remove(span)
        }
    }
}
