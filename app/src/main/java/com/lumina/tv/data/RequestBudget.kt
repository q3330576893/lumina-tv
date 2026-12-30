package com.lumina.tv.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** One monotonic deadline is inherited by retries, child requests and fallbacks. */
internal class RequestDeadline(
    val expiresAtNanos: Long,
    val budgetMs: Long = 20_000L,
    val retried: AtomicBoolean = AtomicBoolean(),
) : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<RequestDeadline>
    fun remainingNanos(): Long = (expiresAtNanos - System.nanoTime()).coerceAtLeast(1L)
}

internal fun remainingBudgetMillis(deadlineNanos: Long, nowNanos: Long = System.nanoTime()): Long =
    TimeUnit.NANOSECONDS.toMillis((deadlineNanos - nowNanos).coerceAtLeast(0L))

/** A request-owned deadline is an ordinary retryable network failure, not caller cancellation. */
internal class RequestTimeoutException(val budgetMs: Long, val retryReason: String? = null) :
    SocketTimeoutException(retryReason ?: "Request timed out after ${budgetMs}ms")

/** JSON and the enclosing detail fallback share one retry, even across shorter child deadlines. */
internal suspend fun awaitRequestRetry(delayMs: Long, reason: String): Boolean {
    val context = currentCoroutineContext()
    context.ensureActive()
    val deadline = context[RequestDeadline] ?: return false
    if (!deadline.retried.compareAndSet(false, true)) return false
    val remaining = remainingBudgetMillis(deadline.expiresAtNanos)
    if (delayMs >= remaining) {
        throw RequestTimeoutException(deadline.budgetMs, "$reason requires ${delayMs}ms, only ${remaining}ms remaining")
    }
    kotlinx.coroutines.delay(delayMs)
    context.ensureActive()
    return true
}

suspend fun <T> withRequestBudget(timeoutMs: Long = 20_000L, block: suspend CoroutineScope.() -> T): T {
    val context = currentCoroutineContext()
    context.ensureActive()
    val parent = context[RequestDeadline]
    val duration = TimeUnit.MILLISECONDS.toNanos(timeoutMs)
    if (parent != null && parent.remainingNanos() <= duration) return kotlinx.coroutines.coroutineScope(block)
    val deadline = RequestDeadline(System.nanoTime() + duration, timeoutMs, parent?.retried ?: AtomicBoolean())
    // withTimeoutOrNull only handles its own timeout. Box the result so a successful
    // null return can be distinguished from an elapsed request budget.
    val result = withTimeoutOrNull(timeoutMs) {
        Result.success(withContext(deadline, block))
    }
    if (result != null) return result.getOrThrow()
    context.ensureActive()
    throw RequestTimeoutException(timeoutMs)
}

internal suspend fun <T> withMetadataContext(timeoutMs: Long = 20_000L, block: suspend CoroutineScope.() -> T): T =
    withRequestBudget(timeoutMs) { withContext(Dispatchers.IO, block) }

/** Third-party metadata has its own cap; searches/logos inherit the earliest deadline. */
internal suspend fun <T> withThirdPartyMetadataContext(timeoutMs: Long = 8_000L, block: suspend CoroutineScope.() -> T): T {
    val context = currentCoroutineContext()
    context.ensureActive()
    val expiresAt = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs)
    val deadline = RequestDeadline(minOf(expiresAt, context[RequestDeadline]?.expiresAtNanos ?: expiresAt))
    return withTimeout(timeoutMs) {
        withContext(Dispatchers.IO + deadline, block)
    }
}

/** Unlike runCatching, this never converts cancellation into a fallback value. */
inline fun <T> catchingRequest(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}

internal suspend fun <T> catchingSuspendRequest(block: suspend () -> T): Result<T> = try {
    Result.success(block())
} catch (cancelled: CancellationException) {
    throw cancelled
} catch (failure: Exception) {
    Result.failure(failure)
}

/** read must only consume the response, without writing UI/cache state. Not for media streams. */
internal suspend fun <T> OkHttpClient.readCancellable(request: Request, read: (Response) -> T): T {
    val context = currentCoroutineContext()
    context.ensureActive()
    val call = newCall(request)
    context[RequestDeadline]?.let {
        val callTimeout = call.timeout().timeoutNanos().takeIf { nanos -> nanos > 0 } ?: Long.MAX_VALUE
        call.timeout().timeout(minOf(callTimeout, it.remainingNanos()), TimeUnit.NANOSECONDS)
    }
    return suspendCancellableCoroutine { continuation ->
        // Remains registered while onResponse reads the body, not just until headers arrive.
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    val value = response.use(read)
                    continuation.context.ensureActive()
                    continuation.resume(value)
                } catch (failure: Exception) {
                    continuation.resumeWithException(failure)
                }
            }
        })
    }
}
