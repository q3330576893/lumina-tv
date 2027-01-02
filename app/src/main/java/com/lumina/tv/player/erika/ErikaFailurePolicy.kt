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

internal enum class ErikaStage { SURFACE, OPEN, PLAYBACK, INIT_CONTROLS }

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
    CLASS_LOAD(PlaybackFailureReason.INITIALIZATION, "播放内核类加载失败，请切换内核"),
    PATH_EXCLUDED(PlaybackFailureReason.UNKNOWN, "当前播放路径已失败，请更换片源"),
    UNKNOWN(PlaybackFailureReason.UNKNOWN, "播放失败，请重试或更换片源"),
}

internal data class ErikaFailure(
    val kind: ErikaFailureKind,
    val timeoutMs: Long? = null,
    val operation: String? = null,
    val status: Int? = null,
    val rawMessage: String? = null,
    val httpStatus: Int? = null,
    val exception: ErikaExceptionSnapshot? = null,
    val firstFailure: ErikaExceptionSnapshot? = null,
) {
    val notice: String get() = when {
        kind != ErikaFailureKind.HTTP_STATUS || httpStatus == null -> kind.notice
        httpStatus >= 500 -> "HTTP $httpStatus，服务器暂时不可用，请稍后重试"
        else -> "服务器返回 $httpStatus，请检查访问权限或片源"
    }

    val fallbackReason: String get() = buildString {
        append("Erika ").append(kind.name)
        if (kind == ErikaFailureKind.SURFACE_UNAVAILABLE) append(" surface unavailable")
        if (timeoutMs != null) append(" ").append(timeoutMs).append("ms")
        if (operation != null) append(" operation=").append(operation)
        if (status != null) append(" status=").append(status).append(" (").append(ErikaNative.statusName(status)).append(")")
        if (httpStatus != null) append(" http=").append(httpStatus)
    }
}

private val uriOrQuery = ErikaSafeRegex("""(?i)(?:\b[a-z][a-z0-9+.-]*://|\?)\S+""")
private val credentials = ErikaSafeRegex("""(?i)\b(?:bearer|basic)\s+\S+""")
private val sensitive = ErikaSafeRegex("""(?i)\b(?:[\w-]*token|api[-_]?key|signature|sig|query|auth|secret)["']?\s*(?:[:=]\s*|\s+)("[^"]*"|'[^']*'|[^\s,;&]+)""")
private val whitespace = ErikaSafeRegex("""[\s\p{Cntrl}]+""")

/** Consume complete secrets before limiting the line, including escaped URLs from JSON errors. */
internal fun sanitizeErikaError(message: String): String {
    return runCatching {
        val clean = uriOrQuery.replaceIn(message.substringBefore('?').replace("\\/", "/"), "<url>")
        val scrubbed = sensitive.replaceIn(credentials.replaceIn(clean, "***"), "***")
        whitespace.replaceIn(LogRedactor.redact(scrubbed), " ").trim().take(320)
    }.getOrDefault("<redacted>")
}

private val reqwestStatus = ErikaSafeRegex("""(?i)\bHTTP\s+status\s+(?:client|server)\s+error\s*\(\s*([45]\d{2})\b""")
private val legacyStatus = ErikaSafeRegex("""(?i)\b(?:http(?:/\d(?:\.\d)?)?(?:\s+(?:status|error|response|code))?|status(?:\s+code)?)\s*[:=]?\s*([45](?:\d\d|xx))\b""")

/** Read the full error before the display limit. Ignore status-like query parameters. */
internal fun erikaHttpStatus(message: String): Int? {
    val match = reqwestStatus.find(message)
        ?: legacyStatus.find(uriOrQuery.replaceIn(message.replace("\\/", "/"), "<url>"))
    return match?.groupValues?.get(1)?.toIntOrNull()
}

private val timeout = ErikaSafeRegex("""\b(?:timeout|timed out|timeoutms)\b|超时""")
private val milliseconds = ErikaSafeRegex("""(?:timeoutms=|\b)(\d+)\s*ms\b|timeoutms=(\d+)\b""")
private val nativeOperation = ErikaSafeRegex("""(?i)^erika native timeout operation=([a-z ]+) timeoutms=(\d+)""")
private val network = ErikaSafeRegex("""\b(?:https? (?:status |error )?[45]\d\d|dns|network|connection (?:reset|refused|failed)|unknown host|failed to resolve|unknownhostexception|connectexception)\b""")

/** The C ABI does not define a complete error table. Never infer a cause from a bare status
 * or copy native strings (which can include signed URLs) into the trace or the user notice. */
internal fun classifyErikaFailure(stage: ErikaStage, message: String): ErikaFailure =
    classifyErikaFailure(stage, ErikaState.Error(message))

internal fun classifyErikaFailure(stage: ErikaStage, error: ErikaState.Error): ErikaFailure {
    // Typed VM errors take precedence over all status/message heuristics and need no regex.
    val typed = error.exception?.kind ?: when (error.message.substringBefore(':').substringAfterLast('.')) {
        "NoClassDefFoundError", "ExceptionInInitializerError", "VerifyError", "LinkageError" -> ErikaFailureKind.CLASS_LOAD
        "UnsatisfiedLinkError" -> ErikaFailureKind.ENGINE_INITIALIZATION
        else -> null
    }
    if (typed != null) return ErikaFailure(typed, operation = error.operation, status = error.status,
        rawMessage = error.exception?.let { "${it.exception.exceptionClass}: ${it.exception.message}" }
            ?: sanitizeErikaError(error.rawMessage ?: error.message), exception = error.exception)
    val message = error.rawMessage ?: error.message
    val httpStatus = error.httpStatus?.takeIf { it in 400..599 } ?: erikaHttpStatus(message)
    val safe = sanitizeErikaError(message)
    val text = safe.lowercase()
    val nativeTimeout = nativeOperation.find(error.message) ?: nativeOperation.find(text)
    fun mentions(vararg phrases: String) = phrases.any { it in text }
    val kind = when {
        error.status == ErikaNative.PANIC -> ErikaFailureKind.PANIC
        error.status == ErikaNative.NULL_POINTER || error.status == ErikaNative.INVALID_UTF8 -> ErikaFailureKind.INVALID_ARGUMENT
        nativeTimeout != null -> ErikaFailureKind.TIMEOUT
        httpStatus != null -> ErikaFailureKind.HTTP_STATUS
        timeout.containsMatchIn(text) -> ErikaFailureKind.TIMEOUT
        mentions("tls", "ssl", "certificate", "handshake", "cert verify", "证书") -> ErikaFailureKind.TLS
        mentions("redirect", "重定向") -> ErikaFailureKind.REDIRECT
        legacyStatus.containsMatchIn(text) -> ErikaFailureKind.HTTP_STATUS
        mentions("protocol", "unsupported scheme") -> ErikaFailureKind.PROTOCOL
        mentions("range", "partial content") -> ErikaFailureKind.RANGE
        mentions("unsatisfiedlinkerror", "dlopen failed", "native library", "presenter creation failed",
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
        error.operation == "create" -> ErikaFailureKind.ENGINE_INITIALIZATION
        error.operation == "attach" -> ErikaFailureKind.SURFACE_UNAVAILABLE
        else -> ErikaFailureKind.UNKNOWN
    }
    val duration = if (kind == ErikaFailureKind.TIMEOUT) {
        nativeTimeout?.groupValues?.get(2)?.toLongOrNull()
            ?: milliseconds.find(text)?.groupValues?.drop(1)?.firstNotNullOfOrNull(String::toLongOrNull)
    } else null
    return ErikaFailure(kind, duration, error.operation ?: nativeTimeout?.groupValues?.get(1), error.status,
        rawMessage = safe.takeIf { error.rawMessage != null }, httpStatus = httpStatus, exception = error.exception)
}

/** Only charge intervals whose endpoints both qualify, so a resume never bills the pause. */
internal class ErikaFirstFrameClock {
    private var activeSince: Long? = null
    private var elapsedMs = 0L
    val remainingMs get() = (ERIKA_FIRST_FRAME_TIMEOUT_MS - elapsedMs).coerceAtLeast(0L)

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
