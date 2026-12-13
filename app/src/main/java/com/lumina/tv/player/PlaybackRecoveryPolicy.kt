package com.lumina.tv.player

import org.json.JSONObject

internal enum class ContainerRecovery { TRANSCODE, TERMINAL }

/** Only for non-HLS container failures; HLS keeps its direct-stream recovery. */
internal fun containerRecovery(
    serverTranscodingAvailable: Boolean,
    transcodeTried: Boolean,
): ContainerRecovery = when {
    serverTranscodingAvailable && !transcodeTried -> ContainerRecovery.TRANSCODE
    else -> ContainerRecovery.TERMINAL
}

internal fun playbackSourceJson(playbackInfoJson: String?, sourceId: String?): JSONObject? = runCatching {
    val sources = JSONObject(playbackInfoJson.orEmpty()).optJSONArray("MediaSources")
    (0 until (sources?.length() ?: 0)).mapNotNull { sources?.optJSONObject(it) }
        .firstOrNull { it.optString("Id") == sourceId }
}.getOrNull()

internal fun serverTranscodingAvailable(sourceJson: JSONObject?): Boolean = sourceJson != null &&
    sourceJson.optBoolean("SupportsTranscoding", false) && sourceJson.optString("TranscodingUrl").isNotBlank()

/** No Stop, diagnostics claiming a Stop, or requested-start fallback without a real sample. */
internal inline fun withStopPositionSample(
    observedPositionMs: Long?,
    lastPlayerPositionMs: Long?,
    onMissing: () -> Unit,
    report: (Long) -> Unit,
) {
    val positionMs = observedPositionMs ?: lastPlayerPositionMs
    if (positionMs == null) {
        onMissing()
        return
    }
    report(positionMs)
}
