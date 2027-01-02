package com.lumina.tv.ui.screens

import com.lumina.tv.data.EmbyException
import com.lumina.tv.data.MediaSource
import com.lumina.tv.data.RequestTimeoutException
import com.lumina.tv.data.catchingRequest
import com.lumina.tv.diag.collectThrowableCauses
import com.lumina.tv.data.detailSourceApplicable
import java.io.IOException
import java.io.InterruptedIOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONException

internal enum class SourceErrorKind {
    NotFound, EndpointUnsupported, AuthRequired, Forbidden, Timeout, Network, Http5xx,
    RateLimit, InvalidResponse, Unknown,
}

internal data class SourceLoadError(
    val kind: SourceErrorKind,
    val httpStatus: Int?,
    val retryable: Boolean,
    val exceptionClass: String,
    // Transport/enrichment attempt counts are not exposed by the shared probe.
    val attempt: Int? = null,
    val budgetMs: Long = 6_000L,
    val retryReason: String? = null,
)

internal fun classifyDetailSourceError(failure: Throwable): SourceLoadError {
    val causes = collectThrowableCauses(failure).frames
    causes.filterIsInstance<CancellationException>().firstOrNull()?.let { throw it }
    val http = causes.filterIsInstance<EmbyException>().firstOrNull { it.httpStatus != null }?.httpStatus
    val timeout = causes.filterIsInstance<RequestTimeoutException>().firstOrNull()
    val kind = when {
        http == 404 || http == 410 -> SourceErrorKind.NotFound
        http == 405 || http == 501 -> SourceErrorKind.EndpointUnsupported
        http == 401 -> SourceErrorKind.AuthRequired
        http == 403 -> SourceErrorKind.Forbidden
        http == 408 || causes.any { it is InterruptedIOException } -> SourceErrorKind.Timeout
        http == 429 -> SourceErrorKind.RateLimit
        http != null && http in 500..599 -> SourceErrorKind.Http5xx
        causes.any { it is IOException } -> SourceErrorKind.Network
        causes.any { it is JSONException } -> SourceErrorKind.InvalidResponse
        else -> SourceErrorKind.Unknown
    }
    return SourceLoadError(kind, http, kind in setOf(SourceErrorKind.Timeout, SourceErrorKind.Network,
        SourceErrorKind.Http5xx, SourceErrorKind.RateLimit, SourceErrorKind.InvalidResponse),
        failure.javaClass.name, budgetMs = timeout?.budgetMs ?: 6_000L, retryReason = timeout?.retryReason)
}

internal sealed interface SourceLoadState {
    val items: List<MediaSource> get() = emptyList()
    val fetchedAt: Long get() = 0L
    val failed: Boolean get() = this is Failed
    val loading: Boolean get() = this is Loading

    data object NotApplicable : SourceLoadState
    data class Loading(override val items: List<MediaSource>, override val fetchedAt: Long) : SourceLoadState
    data class Ready(override val items: List<MediaSource>, override val fetchedAt: Long) : SourceLoadState {
        val hasVideo: Boolean get() = items.all { source -> source.streams.any { it.type == "Video" } }
    }
    data class Empty(override val fetchedAt: Long) : SourceLoadState
    data class Failed(val error: SourceLoadError, override val items: List<MediaSource>,
        override val fetchedAt: Long) : SourceLoadState
}

internal fun cachedDetailSourceState(type: String?, items: List<MediaSource>, fetchedAt: Long): SourceLoadState =
    if (!detailSourceApplicable(type)) SourceLoadState.NotApplicable
    else if (items.isEmpty()) SourceLoadState.Empty(fetchedAt) else SourceLoadState.Ready(items, fetchedAt)

internal suspend fun loadDetailSources(
    type: String?,
    fetch: suspend () -> Result<List<MediaSource>>,
    previous: List<MediaSource> = emptyList(),
    previousFetchedAt: Long = 0L,
): SourceLoadState {
    if (!detailSourceApplicable(type)) return SourceLoadState.NotApplicable
    val result = catchingRequest {
        fetch().getOrThrow().also { items ->
            if (items.any { it.id.isBlank() } || items.map { it.id }.distinct().size != items.size) {
                throw JSONException("Invalid detail source identities")
            }
        }
    }
    currentCoroutineContext().ensureActive()
    return result.fold(
        onSuccess = { cachedDetailSourceState(type, it, System.currentTimeMillis()) },
        onFailure = { SourceLoadState.Failed(classifyDetailSourceError(it), previous, previousFetchedAt) },
    )
}

/** Request-owned source snapshot. A new context/generation fences both UI and cache publication. */
internal class DetailSourceRequests {
    private var context: Any? = null
    private var generation = 0L
    private var active: Long? = null
    var state: SourceLoadState = SourceLoadState.NotApplicable
        private set

    fun updateContext(value: Any?) {
        if (context != value) {
            context = value
            generation++
            active = null
            state = SourceLoadState.NotApplicable
        }
    }
    fun seed(value: SourceLoadState) { if (active == null) state = value }
    fun begin(type: String?): Long? {
        if (context == null || active != null) return null
        state = if (detailSourceApplicable(type)) SourceLoadState.Loading(state.items, state.fetchedAt)
            else SourceLoadState.NotApplicable
        return (++generation).also { active = it }
    }
    fun accepts(ticket: Long): Boolean = active == ticket
    fun complete(ticket: Long, value: SourceLoadState): Boolean {
        if (!accepts(ticket)) return false
        state = value
        active = null
        return true
    }
}

internal data class DetailSourceNotice(val text: String, val retryable: Boolean)

internal fun detailSourceNotice(type: String?, state: SourceLoadState): DetailSourceNotice? {
    if (!detailSourceApplicable(type) || state !is SourceLoadState.Failed) return null
    val text = when (state.error.kind) {
        SourceErrorKind.AuthRequired -> "请在设置中重新登录后读取版本信息"
        SourceErrorKind.Forbidden -> "没有读取版本信息的权限"
        SourceErrorKind.NotFound -> "当前条目没有可用版本信息"
        SourceErrorKind.EndpointUnsupported -> "服务器不支持读取版本信息"
        else -> if (state.items.isNotEmpty()) "版本刷新失败，仍可选择上次的版本"
            else if (state.error.retryable) "版本读取失败，请重试" else "版本信息暂不可用"
    }
    val fallback = if (state.items.isNotEmpty() && !state.error.retryable) "（保留上次的版本）" else ""
    return DetailSourceNotice(text + fallback, state.error.retryable)
}

internal fun detailSourceLog(type: String, generation: Long, state: SourceLoadState, elapsedMs: Long): String {
    val error = (state as? SourceLoadState.Failed)?.error
    return "sources type=$type generation=$generation state=${state.javaClass.simpleName} " +
        "fresh=${state is SourceLoadState.Ready || state is SourceLoadState.Empty} " +
        "kind=${error?.kind} httpStatus=${error?.httpStatus} exceptionClass=${error?.exceptionClass} attempt=${error?.attempt ?: "unknown"} " +
        "budgetMs=${error?.budgetMs ?: 6_000L} count=${state.items.size} elapsed=$elapsedMs"
}
