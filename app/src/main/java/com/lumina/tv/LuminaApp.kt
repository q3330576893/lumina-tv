package com.lumina.tv

import android.app.Application
import com.lumina.tv.diag.AppLog
import com.lumina.tv.data.LuminaUserAgent
import com.lumina.tv.data.luminaUserAgentInterceptor
import coil.ImageLoader
import coil.intercept.Interceptor
import coil.request.ImageResult
import com.lumina.tv.data.stableCacheDigest
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import okhttp3.OkHttpClient

/** Process-wide image loader shared by every Compose surface. */
class LuminaApp : Application(), ImageLoaderFactory {
    override fun onCreate() {
        super.onCreate()
        AppLog.start(filesDir, "pid=${android.os.Process.myPid()} sdk=${android.os.Build.VERSION.SDK_INT}")
        CrashHandler.install(this)
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .okHttpClient(OkHttpClient.Builder()
                .addInterceptor(luminaUserAgentInterceptor(LuminaUserAgent.VALUE))
                .build())
            .components { add(MediaImageCachePolicy) }
            .respectCacheHeaders(false)
            .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.15).build() }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("img_cache"))
                    .maxSizeBytes(512L * 1024 * 1024)
                    .build()
            }
            .crossfade(false)
            .build()
}

// Revalidate untagged Emby images on the first new request in each five-minute window.
// Hash the complete URL (including size, content version and credential) within the
// account partition. A stale request from a former login cannot seed a new token's key.
internal fun mediaImageCacheKey(raw: String, account: String, nowMs: Long): String? {
    val url = raw.toHttpUrlOrNull() ?: return null
    if ("Images" !in url.pathSegments) return null
    val version = url.queryParameter("tag")?.takeIf { it.isNotBlank() } ?: (nowMs / 300_000L).toString()
    return "image:v1:" + stableCacheDigest(account, url.toString(), version)
}

private object MediaImageCachePolicy : Interceptor {
    override suspend fun intercept(chain: Interceptor.Chain): ImageResult {
        val request = chain.request
        val url = request.data as? String ?: return chain.proceed(request)
        val key = mediaImageCacheKey(url, AppRuntime.client?.userId.orEmpty(), System.currentTimeMillis())
            ?: return chain.proceed(request)
        return chain.proceed(request.newBuilder()
            .diskCacheKey(key)
            .memoryCacheKey("$key:${chain.size}:${request.scale}")
            .build())
    }
}
