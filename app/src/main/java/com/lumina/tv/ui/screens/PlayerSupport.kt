package com.lumina.tv.ui.screens

import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.RequestTimeoutException
import com.lumina.tv.player.CERTIFICATE_ERROR_MESSAGE
import com.lumina.tv.player.RetirementBlockedException
import com.lumina.tv.player.isCertificateFailure
import android.os.BatteryManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.ConnectivityManager
import androidx.compose.foundation.layout.width
import androidx.compose.ui.input.key.type
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.MediaStream
import com.lumina.tv.player.audioMimeForSourceHint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.util.Locale
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

const val AUDIO_TRACK_UNRESOLVED_NOTICE = "这条音轨的对应关系不确定，请选择下方播放器音轨"

fun timelineNoticeMayClear(current: String?, expected: String): Boolean = current == expected

internal fun formatTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

internal fun buildSeekPreviewHint(dir: Int, tierSec: Int, targetMs: Long, chapter: String?): String {
    val arrow = if (dir > 0) "»" else "«"
    val sign = if (dir > 0) "+" else "-"
    val body = "$sign${tierSec}s  $arrow  ${formatTime(targetMs)}"
    return if (chapter.isNullOrBlank()) body else "$body · $chapter"
}

internal inline fun CoroutineScope.safeLaunch(crossinline block: suspend () -> Unit) =
    launch {
        try { block() }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: Exception) { android.util.Log.e("LuminaTV", "Async player operation failed", e) }
    }

internal fun playbackNetworkMessage(error: Throwable): String {
    if (error is RetirementBlockedException) return "旧播放资源未能确认释放，已停止新播放"
    val causeChain = generateSequence(error) { it.cause }.toList()
    val message = causeChain.joinToString(" ") { it.message.orEmpty() }
    val status = causeChain.filterIsInstance<com.lumina.tv.data.EmbyException>().firstNotNullOfOrNull { it.httpStatus }
    return when {
        isCertificateFailure(error) -> CERTIFICATE_ERROR_MESSAGE
        causeChain.any { it is RequestTimeoutException } -> "播放请求超时，请重试"
        status == 401 || status == 403 || message.contains("HTTP 401") || message.contains("HTTP 403") -> "登录已失效，请重新登录"
        status != null && status >= 500 -> "服务器错误（$status）"
        causeChain.any { it is java.net.SocketException || it is java.net.SocketTimeoutException || it is java.io.InterruptedIOException } ||
            message.contains("connection reset", true) || message.contains("timeout", true) || message.contains("timed out", true) -> "网络中断，请检查连接后重试"
        else -> error.message?.takeIf { it.isNotBlank() } ?: "播放请求失败，请重试"
    }
}

/** Complete a failed preparation only while its load still owns the screen. */
internal suspend fun finishPlaybackLoadFailure(
    failure: Exception,
    ownsLoad: () -> Boolean,
    updateStalled: (Boolean) -> Unit,
    clearTarget: () -> Unit,
    publishError: (String) -> Unit,
): Boolean {
    if (failure is CancellationException) throw failure
    currentCoroutineContext().ensureActive()
    if (!ownsLoad()) return false
    clearTarget()
    updateStalled(false)
    publishError(playbackNetworkMessage(failure))
    return true
}

internal fun audioMime(codec: String?): String? = audioMimeForSourceHint(codec.orEmpty())

/** Returns a skip reason for next-episode prewarming; any available network is allowed. */
internal fun prewarmNextSkipReason(context: Context, next: MediaItem): String? {
    val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return "no_network"
    val network = connectivity.activeNetwork ?: return "no_network"
    connectivity.getNetworkCapabilities(network) ?: return "no_network"

    val batteryPercent = runCatching {
        context.getSystemService(BatteryManager::class.java)
            ?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            ?.takeIf { it in 0..100 }
    }.getOrNull() ?: runCatching {
        val status = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = status?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = status?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) (level * 100) / scale else null
    }.getOrNull()
    if (batteryPercent != null && batteryPercent <= 20) return "battery_low"

    val resolution = next.resolution.orEmpty()
    val width = Regex("(\\d{3,5})\\s*[x×]\\s*\\d{3,5}", RegexOption.IGNORE_CASE)
        .find(resolution)?.groupValues?.getOrNull(1)?.toIntOrNull()
    if ((width != null && width >= 3840) || resolution.contains("4K", ignoreCase = true) ||
        resolution.contains("2160", ignoreCase = true)
    ) return "high_bitrate"
    return null
}

internal suspend fun ensureAnime4kShaders(context: Context, names: List<String>): List<String>? =
    withContext(Dispatchers.IO) {
        runCatching {
            val shaderDirectory = java.io.File(context.cacheDir, "anime4k")
            if (!shaderDirectory.isDirectory && !shaderDirectory.mkdirs()) {
                error("anime4k cache directory unavailable")
            }
            names.map { name ->
                val target = java.io.File(shaderDirectory, name)
                val assetLength = runCatching {
                    context.assets.openFd("anime4k/$name").use { it.length }
                }.getOrNull()?.takeIf { it >= 0L }
                val targetIsFile = target.isFile
                val sameLength = targetIsFile && assetLength != null && target.length() == assetLength
                if (!sameLength) {
                    val contents = context.assets.open("anime4k/$name").use { it.readBytes() }
                    val sameCompressedContents = assetLength == null && targetIsFile &&
                        target.readBytes().contentEquals(contents)
                    if (!sameCompressedContents) target.writeBytes(contents)
                }
                target.absolutePath
            }
        }.getOrNull()
    }


internal fun media3AudioTracks(tracks: Tracks): List<MediaStream> = tracks.groups
    .filter { it.type == C.TRACK_TYPE_AUDIO }
    .flatMap { group ->
        (0 until group.length).map { index ->
            val format = group.getTrackFormat(index)
            MediaStream(
                index = format.id?.toIntOrNull() ?: index,
                type = "Audio",
                codec = format.sampleMimeType?.substringAfter('/') ?: format.codecs,
                language = format.language,
                title = format.label,
                isDefault = group.isTrackSelected(index),
                isExternal = false,
                displayTitle = format.label,
                channels = format.channelCount.takeIf { it > 0 },
                sampleRate = format.sampleRate.takeIf { it > 0 },
            )
        }
    }

/** Unknown/generic types keep container recovery available, including application media manifests. */
internal fun isDefinitelyNonMediaResponse(contentType: String): Boolean {
    val type = contentType.substringBefore(';').trim().lowercase(java.util.Locale.ROOT)
    return type.startsWith("image/") || type in setOf(
        "text/html", "text/plain", "text/css", "text/javascript", "text/csv",
        "application/json", "application/problem+json", "application/xhtml+xml",
    )
}

internal fun media3AudioOffloadPreferences(mode: String): androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences =
    androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.DEFAULT.buildUpon()
        .setAudioOffloadMode(if (mode == "passthrough")
            androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_ENABLED
        else androidx.media3.common.TrackSelectionParameters.AudioOffloadPreferences.AUDIO_OFFLOAD_MODE_DISABLED)
        .build()

internal fun media3AudioOnlyReady(hasVideo: Boolean, hasSelectedAudio: Boolean): Boolean =
    !hasVideo && hasSelectedAudio

internal fun playbackContinuationPaused(desiredPlaying: Boolean, enginePlaying: Boolean, naturallyEnded: Boolean): Boolean =
    !desiredPlaying || (!enginePlaying && !naturallyEnded)

/** User actions set the intent at their call site; engine pauses during reload/end must not replace it. */
internal fun media3DesiredPlayingAfterChange(desiredPlaying: Boolean, playWhenReady: Boolean, reason: Int): Boolean =
    when (reason) {
        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS,
        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY,
        Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE,
        Player.PLAY_WHEN_READY_CHANGE_REASON_SUPPRESSED_TOO_LONG -> playWhenReady
        else -> desiredPlaying
    }

/** M3O-1: time-based buffering with one allocator byte ceiling shared by forward and retained data.
 * Back-buffer seconds are converted to milliseconds at the LoadControl boundary. */
internal data class M3oBufferPlan(
    val tier: String,
    val minMs: Int,
    val maxMs: Int,
    val forPlaybackMs: Int,
    val afterRebufferMs: Int,
    val targetBytes: Int,
    val backSec: Int,
)

internal class StartupBandwidthMonitor {
    private var generation: Int? = null
    private var lowSinceMs: Long? = null

    fun sample(load: Int, nowMs: Long, bandwidthBps: Long, requiredBps: Long, eligible: Boolean): String? {
        if (generation != load) { generation = load; lowSinceMs = null }
        if (!eligible || bandwidthBps <= 0 || requiredBps <= 0 || bandwidthBps >= requiredBps * 1.2) {
            lowSinceMs = null
            return null
        }
        val since = lowSinceMs ?: nowMs.also { lowSinceMs = it }
        if (nowMs - since < 6_000L) return null
        return "当前网络 %.1f Mbps，片源需要 %.0f Mbps".format(java.util.Locale.US,
            bandwidthBps / 1_000_000.0, requiredBps / 1_000_000.0)
    }
}

internal fun bufferingTimeoutAttribution(bufferedAheadMs: Long?, bandwidthNotice: String? = null): Pair<String, String> =
    if (bufferedAheadMs != null && bufferedAheadMs >= 30_000L)
        "正在准备画面，请稍候" to "渲染"
    else if (bandwidthNotice != null) bandwidthNotice to "带宽"
    else "缓冲超时：服务端未返回数据" to "连接"

internal fun m3oBufferPlan(totalMemMb: Int, highBitrate: Boolean, fastStart: Boolean): M3oBufferPlan {
    val tier = when {
        totalMemMb in 1..2048 -> "low"
        totalMemMb in 2049..4096 -> "mid"
        totalMemMb > 4096 -> "high"
        else -> "mid"
    }
    val minMs: Int
    val maxMs: Int
    val bytes: Int
    val backSec: Int
    when (tier) {
        "low" -> {
            minMs = 15_000; maxMs = 30_000; bytes = 64 * 1024 * 1024; backSec = 10
        }
        "high" -> if (highBitrate) {
            minMs = 50_000; maxMs = 90_000; bytes = 256 * 1024 * 1024; backSec = 30
        } else {
            minMs = 30_000; maxMs = 60_000; bytes = 192 * 1024 * 1024; backSec = 30
        }
        else -> if (highBitrate) {
            minMs = 30_000; maxMs = 60_000; bytes = 160 * 1024 * 1024; backSec = 20
        } else {
            minMs = 30_000; maxMs = 50_000; bytes = 128 * 1024 * 1024; backSec = 20
        }
    }
    val forPlaybackMs = if (fastStart) {
        if (tier == "high" && highBitrate) 1_500 else 1_000
    } else 2_500
    val afterRebufferMs = if (fastStart) {
        if (highBitrate) 3_000 else 2_500
    } else 5_000
    return M3oBufferPlan(tier, minMs, maxMs, forPlaybackMs, afterRebufferMs, bytes, backSec)
}
