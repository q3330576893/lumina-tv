package com.lumina.tv.data

import android.content.Context
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import coil.imageLoader

internal const val MIB = 1024L * 1024

internal fun trimRegenerable(free: () -> Long, preview: () -> Unit, images: () -> Unit) {
    if (free() >= 512 * MIB) return
    preview()
    if (free() < 512 * MIB) images()
}

@OptIn(coil.annotation.ExperimentalCoilApi::class)
internal fun Context.trimLowStorage() = trimRegenerable(
    free = { cacheDir.usableSpace },
    preview = { runCatching { PreviewVideoCache.clear(this) } },
    images = { runCatching { imageLoader.diskCache?.clear() } },
)

// A cache span can stay open past composition disposal. Serialize acquisition with
// maintenance, and keep the lease until Media3 closes the source, including failed opens.
internal class CacheReaders(private val lock: Any) {
    private var readers = 0
    fun idle() = synchronized(lock) { readers == 0 }
    fun acquire() = synchronized(lock) { readers++ }
    fun release() = synchronized(lock) { check(readers > 0); readers-- }

    fun protect(factory: DataSource.Factory): DataSource.Factory = DataSource.Factory {
        val source = factory.createDataSource()
        object : DataSource by source {
            private var held = false
            override fun open(dataSpec: DataSpec): Long {
                check(!held)
                acquire()
                held = true
                return source.open(dataSpec)
            }
            override fun close() {
                try { source.close() } finally {
                    if (held) {
                        held = false
                        release()
                    }
                }
            }
        }
    }
}
