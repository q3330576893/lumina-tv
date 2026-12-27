package com.lumina.tv.player.erika

import com.lumina.tv.player.PlaybackFailureReason

internal const val ERIKA_FIRST_FRAME_TIMEOUT_MS = 5_000L
internal const val ERIKA_SURFACE_WAIT_MS = 1_500L

internal enum class ErikaStage { SURFACE, OPEN, PLAYBACK }

internal enum class ErikaFailureKind(val pathReason: PlaybackFailureReason, val notice: String) {
    NETWORK(PlaybackFailureReason.HTTP, "网络连接失败，请检查网络或更换片源"),
    UNSUPPORTED_CONTAINER(PlaybackFailureReason.PARSING, "暂不支持此封装格式，请更换片源或尝试转码"),
    DECODER_INITIALIZATION(PlaybackFailureReason.DECODING, "解码器初始化失败，请切换内核或尝试转码"),
    SURFACE_UNAVAILABLE(PlaybackFailureReason.SURFACE, "播放画面未就绪，请重试"),
    TIMEOUT(PlaybackFailureReason.WATCHDOG, "播放操作超时，请重试"),
    FIRST_FRAME_TIMEOUT(PlaybackFailureReason.FIRST_FRAME_TIMEOUT, "首帧加载超时，请检查网络或更换片源"),
    ENGINE_INITIALIZATION(PlaybackFailureReason.INITIALIZATION, "播放内核初始化失败，请切换内核"),
    PATH_EXCLUDED(PlaybackFailureReason.UNKNOWN, "当前播放路径已失败，请更换片源"),
    UNKNOWN(PlaybackFailureReason.UNKNOWN, "播放失败，请重试或更换片源"),
}

internal data class ErikaFailure(
    val kind: ErikaFailureKind,
    val timeoutMs: Long? = null,
    val operation: String? = null,
) {
    val fallbackReason: String get() = buildString {
        append("Erika ").append(kind.name)
        if (kind == ErikaFailureKind.SURFACE_UNAVAILABLE) append(" surface unavailable")
        if (timeoutMs != null) append(" ").append(timeoutMs).append("ms")
        if (operation != null) append(" operation=").append(operation)
    }
}

private val uri = Regex("""\b[a-z]+://\S+""")
private val timeout = Regex("""\b(?:timeout|timed out|timeoutms)\b|超时""")
private val milliseconds = Regex("""(?:timeoutms=|\b)(\d+)\s*ms\b|timeoutms=(\d+)\b""")
private val nativeOperation = Regex("""^erika native timeout operation=([a-z ]+) timeoutms=""")
private val network = Regex("""\b(?:https? (?:status |error )?[45]\d\d|dns|network|connection (?:reset|refused|failed)|unknown host|failed to resolve|unknownhostexception|connectexception)\b""")

/** The C ABI does not define a complete error table. Never infer a cause from a bare status
 * or copy native strings (which can include signed URLs) into the trace or the user notice. */
internal fun classifyErikaFailure(stage: ErikaStage, message: String): ErikaFailure {
    val text = message.lowercase().replace(uri, "")
    fun mentions(vararg phrases: String) = phrases.any { it in text }
    if (timeout.containsMatchIn(text)) {
        val duration = milliseconds.find(text)?.groupValues?.drop(1)?.firstNotNullOfOrNull(String::toLongOrNull)
        val operation = nativeOperation.find(text)?.groupValues?.get(1)
        return ErikaFailure(ErikaFailureKind.TIMEOUT, duration, operation)
    }
    return ErikaFailure(when {
        mentions("unsatisfiedlinkerror", "linkageerror", "dlopen failed", "native library", "presenter creation failed",
            "engine initialization failed", "内核初始化失败") -> ErikaFailureKind.ENGINE_INITIALIZATION
        stage == ErikaStage.SURFACE || mentions("surface", "anativewindow", "画面未就绪") ->
            ErikaFailureKind.SURFACE_UNAVAILABLE
        mentions("unsupported container", "unsupported format", "unsupported input format", "unknown input format",
            "demuxer not found", "unrecognized format", "不支持的封装") -> ErikaFailureKind.UNSUPPORTED_CONTAINER
        mentions("decoder init", "initialize decoder", "create decoder", "open decoder", "decoder creation",
            "mediacodec configure", "decoder not found", "解码器初始化失败") -> ErikaFailureKind.DECODER_INITIALIZATION
        network.containsMatchIn(text) || mentions("网络连接失败", "no route to host") -> ErikaFailureKind.NETWORK
        else -> ErikaFailureKind.UNKNOWN
    })
}

/** Only charge intervals whose endpoints both qualify, so a resume never bills the pause. */
internal class ErikaFirstFrameClock {
    private var activeSince: Long? = null
    private var elapsedMs = 0L

    fun expired(nowMs: Long, desiredPlaying: Boolean, foreground: Boolean, ownsFocus: Boolean): Boolean {
        if (!desiredPlaying || !foreground || !ownsFocus) {
            activeSince = null
            return false
        }
        activeSince?.let { elapsedMs += (nowMs - it).coerceAtLeast(0L) }
        activeSince = nowMs
        return elapsedMs >= ERIKA_FIRST_FRAME_TIMEOUT_MS
    }
}

/** Owned by one player page. Keep the failing generation's immutable stats with its source. */
internal data class ErikaFallback(val reason: String, val statsJson: String)

internal class ErikaFallbackMemory(private val sources: MutableMap<String, ErikaFallback> = mutableMapOf()) {
    operator fun get(sourceId: String?) = sourceId?.let(sources::get)

    fun record(sourceId: String, fallback: ErikaFallback): Boolean {
        if (sourceId in sources) return false
        sources[sourceId] = fallback
        return true
    }
}
