package com.lumina.tv.player.erika

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Immutable worker observations. The main thread never calls a presenter to build diagnostics. */
internal data class ErikaOpenProbe(
    val surfaceScale: Double? = null,
    val surfaceWxH: String? = null,
    val createAtMs: Long? = null,
    val openAtMs: Long? = null,
    val activeEncoding: Int? = null,
    val fallbackReason: Int? = null,
    val statuses: Map<String, Int> = emptyMap(),
    val httpStatus: Int? = null,
    val openReturnedAtMs: Long? = null,
    val readyAtMs: Long? = null,
    val decoderAtMs: Long? = null,
    val firstFrameAtMs: Long? = null,
    val firstFrameSource: String? = null,
    val stutter: ErikaStutter = ErikaStutter(),
    val readAheadBytes: Long? = null,
    val nativeLoadMs: Long? = null,
    val prewarmNativeHit: Boolean? = null,
    val initControlsMs: Long? = null,
    val stage: ErikaStage? = null,
) {
    val openToFirstFrameMs get() = elapsedMs(openAtMs, firstFrameAtMs)

    fun record(operation: String, status: Int): ErikaOpenProbe =
        if (statuses[operation] == status) this else copy(statuses = statuses + (operation to status))
}

/** Freeze the first observation for a physical load. Only names and a digest leave this function. */
internal fun freezeErikaFailure(
    phases: JSONObject, sourceId: String, generation: Int, stage: ErikaStage, failure: ErikaFailure,
    url: String, headerNames: Set<String>, startPositionMs: Long, probe: ErikaOpenProbe,
    nowMs: Long, statsJson: String,
): String? {
    val previous = phases.optJSONObject("erikaFailure")
    if (previous?.optString("sourceId") == sourceId && previous.optInt("generation") == generation) return null
    val address = url.toHttpUrlOrNull()
    val hostHash = address?.host?.let {
        MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).take(8).joinToString("") { byte -> "%02x".format(byte) }
    }
    val open = probe.openAtMs
    val create = probe.createAtMs
    val snapshot = JSONObject()
        .put("sourceId", sourceId).put("generation", generation)
        .put("stage", stage.name).put("operation", failure.operation ?: JSONObject.NULL)
        .put("status", failure.status ?: JSONObject.NULL).put("kind", failure.kind.name)
        .put("httpStatus", failure.httpStatus ?: probe.httpStatus ?: JSONObject.NULL)
        .put("rawMessage", failure.rawMessage?.let(::sanitizeErikaError) ?: JSONObject.NULL)
        .put("exception", failure.exception?.json() ?: JSONObject.NULL)
        .put("firstFailure", (failure.firstFailure ?: failure.exception)?.json() ?: JSONObject.NULL)
        .put("urlScheme", address?.scheme ?: JSONObject.NULL).put("urlHostHash", hostHash ?: JSONObject.NULL)
        .put("headerNames", JSONArray(headerNames.sorted())).put("headerCount", headerNames.size)
        .put("startPositionMs", startPositionMs).put("surfaceWxH", probe.surfaceWxH ?: JSONObject.NULL)
        .put("surfaceScale", probe.surfaceScale ?: JSONObject.NULL)
        .put("createToOpenMs", if (create != null && open != null) (open - create).coerceAtLeast(0L) else JSONObject.NULL)
        .put("openToFailMs", if (open != null) (nowMs - open).coerceAtLeast(0L) else JSONObject.NULL)
        .put("operations", JSONObject(probe.statuses))
        .put("outputStatus", JSONObject().put("activeEncoding", probe.activeEncoding ?: JSONObject.NULL)
            .put("fallbackReason", probe.fallbackReason ?: JSONObject.NULL))
        .put("statsJson", JSONObject(statsJson))
    phases.put("erikaFailure", snapshot)
    return snapshot.toString()
}

private val GL_BACKEND = ErikaSafeRegex("\\bgl\\b")
internal const val MAX_DIAGNOSTIC_CHARS = 64 * 1024
internal data class ParsedDiagnostics(val stutter: ErikaStutter, val decoder: String?, val renderer: String?)

internal fun parseDiagnostics(bytes: ByteArray, failures: ErikaFailureRecorder? = null): ParsedDiagnostics? = runCatching {
    val text = bytes.toString(Charsets.UTF_8)
    if (text.length > MAX_DIAGNOSTIC_CHARS) return null
    val snapshot = JSONObject(text)
    val decoder = when (snapshot.optJSONObject("decoder")?.optString("activeBackend")?.lowercase()) {
        "mediacodec", "media_codec" -> "mediacodec"
        "software" -> "software"
        else -> null
    }
    val adapter = snapshot.optJSONObject("presenter")?.optString("gpuAdapter").orEmpty().lowercase()
    val renderer = when {
        "vulkan" in adapter -> "vulkan"
        "gles" in adapter || "opengl" in adapter || GL_BACKEND.containsMatchIn(adapter) -> "gles"
        else -> null
    }
    ParsedDiagnostics(readErikaStutter(snapshot), decoder, renderer)
}.onFailure { failures?.observeFailure(it, "parseDiagnostics", "diagnostics.parse") }.getOrNull()

/** Worker-confined. Only the immutable input crosses to the parser. */
internal class DiagnosticSlot(
    private val dispatch: (ByteArray, (ParsedDiagnostics?) -> Unit) -> Unit,
    private val publish: (ParsedDiagnostics) -> Unit,
) {
    private var generation = 0L
    private var busy = false
    private var pending: ByteArray? = null

    fun reset() {
        generation++
        pending = null
    }

    fun offer(bytes: ByteArray) {
        if (busy) {
            pending = bytes
            return
        }
        busy = true
        val started = generation
        dispatch(bytes) { result ->
            busy = false
            val next = pending
            pending = null
            if (next != null) offer(next)
            else if (started == generation && result != null) publish(result)
        }
    }
}
