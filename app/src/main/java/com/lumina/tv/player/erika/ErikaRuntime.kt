package com.lumina.tv.player.erika

import android.os.Looper
import android.os.SystemClock

/** Cache only a successful load. A failed speculative attempt must not poison a real open. */
internal class ErikaRuntimeCache<T : Any>(
    private val isMainThread: () -> Boolean,
    private val now: () -> Long,
    private val load: (String) -> T,
) {
    data class Loaded<T>(val api: T, val nativeLoadMs: Long, val prewarmNativeHit: Boolean)

    @Volatile private var loaded: Loaded<T>? = null
    private var attempted = false

    fun prewarm(engine: String, directory: String): Boolean = runCatching {
        if (engine != "auto" && engine != "erika") return false
        check(!isMainThread())
        synchronized(this) {
            if (attempted || loaded != null) return false
            attempted = true
            loadOnce(directory, prewarm = true)
            true
        }
    }.getOrDefault(false)

    fun acquire(directory: String): Loaded<T> {
        check(!isMainThread())
        loaded?.let { return it }
        synchronized(this) {
            // An open that had to wait for a concurrent preload is not a warm hit.
            return loaded?.copy(prewarmNativeHit = false) ?: loadOnce(directory, prewarm = false)
        }
    }

    private fun loadOnce(directory: String, prewarm: Boolean): Loaded<T> {
        val start = now()
        val api = load(directory)
        return Loaded(api, (now() - start).coerceAtLeast(0L), prewarm).also { loaded = it }
    }
}

/** JNA interfaces are process-wide. Presenters, windows and error slots stay worker-owned. */
internal object ErikaRuntime {
    private fun isMainThread() = Looper.myLooper() === Looper.getMainLooper()
    private val library = ErikaRuntimeCache(::isMainThread, SystemClock::elapsedRealtime, ErikaNative::load)
    private val platform by lazy { ErikaNative.loadAndroid() }

    fun prewarm(engine: String, directory: String) {
        if (library.prewarm(engine, directory)) runCatching { android() }
    }

    fun acquire(directory: String) = library.acquire(directory)

    fun android(): ErikaNative.AndroidApi {
        check(!isMainThread())
        return platform
    }
}
