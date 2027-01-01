package com.lumina.tv.player

import com.lumina.tv.diag.collectThrowableCauses
import androidx.media3.common.PlaybackException
import com.lumina.tv.data.ORIGIN_AUTH_RESPONSE_HEADER
import com.lumina.tv.data.LuminaUserAgent
import com.lumina.tv.data.isSameOrigin
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class PlaybackErrorClassification(val category: PlaybackErrorCategory, val code: Int, val action: String)

fun classifyPlaybackError(error: PlaybackException, embyServerUrl: String? = null): PlaybackErrorClassification {
    val causes = playbackErrorCauses(error)
    val responses = causes.filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
    val statusCodes = responses.map { it.responseCode }
    val authResponses = responses.filter { it.responseCode == 401 || it.responseCode == 403 }
    val embyAuthFailure = authResponses.any { response ->
        when (response.headerFields.entries.firstOrNull { it.key.equals(ORIGIN_AUTH_RESPONSE_HEADER, true) }?.value?.singleOrNull()) {
            "emby" -> true
            "external" -> false
            // Preserve unscoped callers; playback supplies an explicit server, including an empty
            // value when unavailable. With that context, unknown origin is never session evidence.
            else -> embyServerUrl == null || isSameOrigin(embyServerUrl, response.dataSpec?.uri?.toString())
        }
    }
    val category = when {
        isCertificateFailure(error) -> PlaybackErrorCategory.CERT_INVALID
        embyAuthFailure -> PlaybackErrorCategory.AUTH_FAILED
        authResponses.isNotEmpty() -> PlaybackErrorCategory.HTTP_PERMISSION
        statusCodes.any { it == 404 || it == 410 } -> PlaybackErrorCategory.SOURCE_GONE
        statusCodes.any { it == 408 || it == 429 || it in 500..599 } -> PlaybackErrorCategory.NETWORK_TRANSIENT
        error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED -> PlaybackErrorCategory.AUDIO_OUTPUT
        error.errorCode == PlaybackException.ERROR_CODE_DECODING_RESOURCES_RECLAIMED -> PlaybackErrorCategory.RESOURCE_RECLAIMED
        error.errorCode == PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND || statusCodes.any { it == 404 || it == 410 } -> PlaybackErrorCategory.SOURCE_GONE
        error.errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE -> PlaybackErrorCategory.HTTP_CONTENT_INVALID
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
            causes.any { it is SSLException } -> PlaybackErrorCategory.NETWORK_TRANSIENT
        error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> PlaybackErrorCategory.OTHER
        error.errorCode == PlaybackException.ERROR_CODE_IO_NO_PERMISSION ||
            error.errorCode == PlaybackException.ERROR_CODE_IO_CLEARTEXT_NOT_PERMITTED -> PlaybackErrorCategory.HTTP_PERMISSION
        error.errorCode in setOf(
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
        ) -> PlaybackErrorCategory.PARSING
        error.errorCode in setOf(
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        ) -> PlaybackErrorCategory.DECODING
        else -> PlaybackErrorCategory.OTHER
    }
    val action = if (category == PlaybackErrorCategory.HTTP_PERMISSION && authResponses.isNotEmpty())
        "refresh_link_or_change_source" else playbackErrorAction(category)
    return PlaybackErrorClassification(category, error.errorCode, action)
}

internal fun playbackErrorCauses(error: Throwable): List<Throwable> = collectThrowableCauses(error).frames

internal const val MAX_PLAYBACK_NETWORK_RETRY_DELAY_MS = 60_000L

/** Null declines automatic retry when the server asks us to wait beyond the bounded recovery window. */
internal fun playbackNetworkRetryDelayMs(error: PlaybackException, retryIndex: Int, nowMs: Long = System.currentTimeMillis()): Long? {
    if (retryIndex !in 0..1) return null
    val headers = playbackErrorCauses(error)
        .filterIsInstance<androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException>()
        .firstOrNull()?.headerFields.orEmpty()
    val serverDelay = playbackRetryAfterMs(headers, nowMs)
    if (serverDelay != null && serverDelay > MAX_PLAYBACK_NETWORK_RETRY_DELAY_MS) return null
    return maxOf(if (retryIndex == 0) 1_000L else 3_000L, serverDelay ?: 0L)
}

internal fun playbackRetryAfterMs(headers: Map<String, List<String>>, nowMs: Long): Long? {
    fun header(name: String): String? = headers.entries.firstOrNull { it.key.equals(name, true) }?.value?.firstOrNull()?.trim()
    val raw = header("Retry-After")?.takeIf { it.isNotEmpty() } ?: return null
    if (raw.all { it in '0'..'9' }) {
        // Saturate rather than overflow a very large delay into an immediate retry.
        return (raw.toLongOrNull() ?: Long.MAX_VALUE)
            .coerceAtMost(MAX_PLAYBACK_NETWORK_RETRY_DELAY_MS / 1_000L + 1L) * 1_000L
    }
    fun date(value: String): Long? = runCatching {
        ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    }.getOrNull()
    val retryAt = date(raw) ?: return null
    val reference = header("Date")?.let(::date) ?: nowMs
    return (retryAt - reference).coerceAtLeast(0L)
}

object PlaybackRangeProbe {
    internal fun evidence(response: Response, source: String): JSONObject {
        val range = response.header("Content-Range")
        val requested = response.request.header("Range") != null
        val parts = range?.let { byteRange.matchEntire(it.trim()) }?.groupValues
        val start = parts?.get(1)?.toLongOrNull()
        val end = parts?.get(2)?.toLongOrNull()
        val total = parts?.get(3)?.toLongOrNull()
        val verified = response.code == 206 && start != null && end != null && start <= end &&
            (total == null || end < total)
        val ignored = requested && response.code == 200
        val declared = response.header("Accept-Ranges")?.equals("bytes", true) == true
        return JSONObject().put("state", source).put("status", response.code)
            .put("rangeEvidence", when {
                verified -> "verified"
                ignored -> "ignored"
                declared -> "declared"
                else -> "unknown"
            })
            .put("rangeSupported", if (verified || ignored) verified else JSONObject.NULL)
            .put("contentRange", range ?: JSONObject.NULL)
            .put("contentType", response.header("Content-Type") ?: JSONObject.NULL)
            .put("finalUrlHost", response.request.url.host)
            .put("size", (if (response.code == 200) response.header("Content-Length")?.toLongOrNull() else total)
                ?: JSONObject.NULL)
            .put("redirects", generateSequence(response.priorResponse) { it.priorResponse }.count())
    }

    private val byteRange = Regex("bytes ([0-9]+)-([0-9]+)/([0-9]+|[*])", RegexOption.IGNORE_CASE)

    internal fun needsProbe(evidence: JSONObject): Boolean {
        val contentType = evidence.opt("contentType") as? String
        return contentType.isNullOrBlank() || (evidence.optString("rangeEvidence") !in listOf("verified", "ignored") &&
            !com.lumina.tv.ui.screens.isDefinitelyNonMediaResponse(contentType))
    }


    internal fun httpClient(playbackClient: OkHttpClient): OkHttpClient =
        playbackClient.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(7, TimeUnit.SECONDS)
            .callTimeout(7, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

    suspend fun probe(url: String, headers: Map<String, String>, playbackClient: OkHttpClient): JSONObject = suspendCancellableCoroutine { continuation ->
        val started = System.nanoTime() / 1_000_000L
        val request = runCatching {
            Request.Builder().url(url).header("Range", "bytes=0-1023").header("User-Agent", LuminaUserAgent.VALUE).apply {
                headers.forEach { (name, value) -> header(name, value) }
            }.build()
        }.getOrElse {
            continuation.resume(JSONObject().put("status", JSONObject.NULL).put("error", it.javaClass.simpleName))
            return@suspendCancellableCoroutine
        }
        val call = httpClient(playbackClient).newCall(request)
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resume(JSONObject()
                    .put("status", JSONObject.NULL)
                    .put("rangeSupported", JSONObject.NULL)
                    .put("size", JSONObject.NULL)
                    .put("redirects", 0)
                    .put("elapsedMs", System.nanoTime() / 1_000_000L - started)
                    .put("error", e.javaClass.simpleName))
            }

            override fun onResponse(call: Call, response: Response) {
                response.use {
                    if (!continuation.isActive) return
                    continuation.resume(evidence(it, "probe")
                        .put("elapsedMs", System.nanoTime() / 1_000_000L - started))
                }
            }
        })
    }
}

/** Read-side deltas only. Never add completed-load bytes or bandwidth sample bytes to this ledger. */
internal class MediaTransferProgress {
    private var generation = Int.MIN_VALUE
    private val active = java.util.IdentityHashMap<Any, Boolean>()
    private var networkBytes = 0L
    private var localBytes = 0L
    private var receivedAt: Long? = null
    private var sampleAt: Long? = null
    private var sampleBytes: Long? = null
    private var estimate: Long? = null
    private var legacyBytes: Long? = null
    private var legacyChangedAt: Long? = null

    @Synchronized fun begin(load: Int) {
        generation = load; active.clear(); networkBytes = 0; localBytes = 0
        receivedAt = null; sampleAt = null; sampleBytes = null; estimate = null
        legacyBytes = null; legacyChangedAt = null
    }
    @Synchronized fun started(load: Int, source: Any, network: Boolean) {
        if (load == generation) active[source] = network
    }
    @Synchronized fun bytes(load: Int, source: Any, network: Boolean, count: Int, nowMs: Long) {
        if (load != generation || active[source] != network || count <= 0) return
        if (network) { networkBytes += count; receivedAt = nowMs } else localBytes += count
    }
    @Synchronized fun ended(load: Int, source: Any) { if (load == generation) active.remove(source) }
    @Synchronized fun bandwidthSample(load: Int, bytes: Long, bitrate: Long, nowMs: Long) {
        if (load != generation) return
        sampleAt = nowMs; sampleBytes = bytes; estimate = bitrate
    }
    @Synchronized fun observeLegacy(load: Int, bytes: Long, nowMs: Long) {
        if (load != generation) return
        if (legacyBytes != bytes) { legacyBytes = bytes; legacyChangedAt = nowMs }
    }
    @Synchronized fun snapshot(load: Int, nowMs: Long): JSONObject {
        if (load != generation) return JSONObject().put("state", "stale")
        return JSONObject().put("generation", generation).put("observationOnly", true)
            .put("networkBytes", networkBytes).put("cacheOrLocalBytes", localBytes)
            .put("lastNetworkReceiveElapsedRealtimeMs", receivedAt ?: JSONObject.NULL)
            .put("networkBytesUnchangedForMs", receivedAt?.let { nowMs - it } ?: JSONObject.NULL)
            .put("bandwidthSampleAgeMs", sampleAt?.let { nowMs - it } ?: JSONObject.NULL)
            .put("bandwidthSampleBytes", sampleBytes ?: JSONObject.NULL)
            .put("bandwidthEstimateBps", estimate ?: JSONObject.NULL)
            .put("estimateSource", if (sampleAt == null) "unknown" else "Media3.BandwidthMeter")
            .put("transferSource", "DataSource.TransferListener; video boundary only")
            .put("legacyWatchdogBytes", legacyBytes ?: JSONObject.NULL)
            .put("legacyBytesUnchangedForMs", legacyChangedAt?.let { nowMs - it } ?: JSONObject.NULL)
            .put("activeTransfers", active.size)
    }
}

/** Exactly one observation boundary around video cache-or-upstream, excluding subtitle memory copies. */
internal fun observeMediaTransfers(
    factory: androidx.media3.datasource.DataSource.Factory, progress: MediaTransferProgress, generation: Int,
    nowMs: () -> Long = android.os.SystemClock::elapsedRealtime,
): androidx.media3.datasource.DataSource.Factory = androidx.media3.datasource.DataSource.Factory {
    factory.createDataSource().apply {
        addTransferListener(object : androidx.media3.datasource.TransferListener {
            override fun onTransferInitializing(source: androidx.media3.datasource.DataSource,
                dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) = Unit
            override fun onTransferStart(source: androidx.media3.datasource.DataSource,
                dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) {
                progress.started(generation, source, isNetwork)
            }
            override fun onBytesTransferred(source: androidx.media3.datasource.DataSource,
                dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
                progress.bytes(generation, source, isNetwork, bytesTransferred, nowMs())
            }
            override fun onTransferEnd(source: androidx.media3.datasource.DataSource,
                dataSpec: androidx.media3.datasource.DataSpec, isNetwork: Boolean) {
                progress.ended(generation, source)
            }
        })
    }
}
