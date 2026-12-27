package com.lumina.tv.player.erika

import com.lumina.tv.diag.LogRedactor
import com.lumina.tv.player.PlaybackFailureReason
import org.json.JSONObject

internal const val NATIVE_OPEN_TIMEOUT_MS = 12_000L
internal const val NATIVE_COMMAND_TIMEOUT_MS = 800L
internal fun erikaTimeoutMs(operation: String) =
    if (operation == "open") NATIVE_OPEN_TIMEOUT_MS else NATIVE_COMMAND_TIMEOUT_MS

internal fun erikaStatusOk(status: Int, operation: String) =
    status == ErikaNative.OK || (operation == "drainEvents" && status == ErikaNative.NO_EVENT)

internal const val ERIKA_FIRST_FRAME_TIMEOUT_MS = 5_000L
internal const val ERIKA_SURFACE_WAIT_MS = 1_500L

internal enum class ErikaStage { SURFACE, OPEN, PLAYBACK }

internal enum class ErikaFailureKind(val pathReason: PlaybackFailureReason, val notice: String) {
    TLS(PlaybackFailureReason.HTTP, "安全连接失败，请检查证书或网络"),
    HTTP_STATUS(PlaybackFailureReason.HTTP, "服务器返回错误，请检查访问权限或更换片源"),
    REDIRECT(PlaybackFailureReason.HTTP, "片源重定向失败，请更换片源"),
    RANGE(PlaybackFailureReason.HTTP, "分段读取失败，请更换片源"),
    PROTOCOL(PlaybackFailureReason.HTTP, "不支持此传输协议，请更换片源"),
    PANIC(PlaybackFailureReason.INITIALIZATION, "播放内核异常，已隔离本次播放"),
    INVALID_ARGUMENT(PlaybackFailureReason.INITIALIZATION, "内核参数无效，请切换内核"),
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
    val status: Int? = null,
    val rawMessage: String? = null,
) {
    val fallbackReason: String get() = buildString {
        append("Erika ").append(kind.name)
        if (kind == ErikaFailureKind.SURFACE_UNAVAILABLE) append(" surface unavailable")
        if (timeoutMs != null) append(" ").append(timeoutMs).append("ms")
        if (operation != null) append(" operation=").append(operation)
        if (status != null) append(" status=").append(status).append(" (").append(ErikaNative.statusName(status)).append(")")
    }
}

private val uri = Regex("""(?i)\b[a-z][a-z0-9+.-]*://\S+""")
private val credentials = Regex("""(?i)\b(?:bearer|basic)\s+\S+""")
private val sensitive = Regex("""(?i)\b(?:[\w-]*token|api[-_]?key|signature|sig|query|auth|secret)["']?\s*(?:[:=]\s*|\s+)("[^"]*"|'[^']*'|[^\s,;&]+)""")
private val whitespace = Regex("""[\s\p{Cntrl}]+""")

/** Consume complete secrets before limiting the line, including escaped URLs from JSON errors. */
internal fun sanitizeErikaError(message: String): String {
    val clean = message.replace("\\/", "/").replace(uri, "<url>").substringBefore('?')
        .replace(credentials, "***").replace(sensitive, "***")
    return LogRedactor.redact(clean).replace(whitespace, " ").trim().take(160)
}

private val httpStatus = Regex("""\b(?:http(?:/\d(?:\.\d)?)?(?: (?:status|error|response|code))?|status(?: code)?)\s*[:=]?\s*[45](?:\d\d|xx)\b""")
private val timeout = Regex("""\b(?:timeout|timed out|timeoutms)\b|超时""")
private val milliseconds = Regex("""(?:timeoutms=|\b)(\d+)\s*ms\b|timeoutms=(\d+)\b""")
private val nativeOperation = Regex("""^erika native timeout operation=([a-z ]+) timeoutms=""")
private val network = Regex("""\b(?:https? (?:status |error )?[45]\d\d|dns|network|connection (?:reset|refused|failed)|unknown host|failed to resolve|unknownhostexception|connectexception)\b""")

/** The C ABI does not define a complete error table. Never infer a cause from a bare status
 * or copy native strings (which can include signed URLs) into the trace or the user notice. */
internal fun classifyErikaFailure(stage: ErikaStage, message: String): ErikaFailure {
    val text = sanitizeErikaError(message).lowercase()
    fun mentions(vararg phrases: String) = phrases.any { it in text }
    if (timeout.containsMatchIn(text)) {
        val duration = milliseconds.find(text)?.groupValues?.drop(1)?.firstNotNullOfOrNull(String::toLongOrNull)
        val operation = nativeOperation.find(text)?.groupValues?.get(1)
        return ErikaFailure(ErikaFailureKind.TIMEOUT, duration, operation)
    }
    return ErikaFailure(when {
        mentions("tls", "ssl", "certificate", "handshake", "cert verify", "证书") -> ErikaFailureKind.TLS
        mentions("redirect", "重定向") -> ErikaFailureKind.REDIRECT
        httpStatus.containsMatchIn(text) -> ErikaFailureKind.HTTP_STATUS
        mentions("protocol", "unsupported scheme") -> ErikaFailureKind.PROTOCOL
        mentions("range", "partial content") -> ErikaFailureKind.RANGE
        mentions("unsatisfiedlinkerror", "linkageerror", "dlopen failed", "native library", "presenter creation failed",
            "engine initialization failed", "内核初始化失败") -> ErikaFailureKind.ENGINE_INITIALIZATION
        stage == ErikaStage.SURFACE || mentions("surface", "anativewindow", "画面未就绪") ->
            ErikaFailureKind.SURFACE_UNAVAILABLE
        mentions("unsupported container", "unsupported format", "unsupported input format", "unknown input format",
            "demuxer not found", "unrecognized format", "不支持的封装") -> ErikaFailureKind.UNSUPPORTED_CONTAINER
        mentions("decoder init", "initialize decoder", "create decoder", "open decoder", "decoder creation",
            "mediacodec configure", "decoder not found", "解码器初始化失败") -> ErikaFailureKind.DECODER_INITIALIZATION
        network.containsMatchIn(text) || mentions("网络连接失败", "no route to host", "input/output", "input output", "i/o error") ->
            ErikaFailureKind.NETWORK
        mentions("unsupported", "not supported") -> ErikaFailureKind.UNSUPPORTED_CONTAINER
        else -> ErikaFailureKind.UNKNOWN
    })
}

internal fun classifyErikaFailure(stage: ErikaStage, error: ErikaState.Error): ErikaFailure {
    val raw = error.rawMessage?.let(::sanitizeErikaError)
    val cause = when (error.status) {
        ErikaNative.PANIC -> ErikaFailure(ErikaFailureKind.PANIC)
        ErikaNative.NULL_POINTER, ErikaNative.INVALID_UTF8 -> ErikaFailure(ErikaFailureKind.INVALID_ARGUMENT)
        else -> classifyErikaFailure(stage, raw ?: error.message)
    }
    val kind = when {
        cause.kind != ErikaFailureKind.UNKNOWN -> cause.kind
        error.operation == "create" -> ErikaFailureKind.ENGINE_INITIALIZATION
        error.operation == "attach" -> ErikaFailureKind.SURFACE_UNAVAILABLE
        else -> cause.kind
    }
    return cause.copy(kind = kind, operation = error.operation ?: cause.operation, status = error.status, rawMessage = raw)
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
internal data class ErikaFallback(val reason: String, val statsJson: String, val failureJson: String)

internal class ErikaFallbackMemory(private val sources: MutableMap<String, ErikaFallback> = mutableMapOf()) {
    operator fun get(sourceId: String?) = sourceId?.let(sources::get)

    fun restore(phases: JSONObject, sourceId: String?) {
        val saved = get(sourceId)
        phases.put("fallbackReason", saved?.reason ?: JSONObject.NULL)
        if (saved == null) phases.remove("erikaFailure")
        else phases.put("erikaFailure", JSONObject(saved.failureJson))
    }

    fun record(sourceId: String, fallback: ErikaFallback): Boolean {
        if (sourceId in sources) return false
        sources[sourceId] = fallback
        return true
    }
}
