package com.lumina.tv.player.erika

import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.IdentityHashMap

/** No regex, Android API or Throwable is retained by the failure reporting boundary. */
internal data class ErikaExceptionFrame(val exceptionClass: String, val message: String,
    val stackFrames: List<String>, val stackTruncated: Boolean) {
    fun json() = JSONObject().put("exceptionClass", exceptionClass).put("message", message)
        .put("stackFrames", JSONArray(stackFrames)).put("stackTruncated", stackTruncated)
}

class ErikaExceptionSnapshot internal constructor(
    internal val exception: ErikaExceptionFrame, internal val causes: List<ErikaExceptionFrame>, internal val causesTruncated: Boolean,
    internal val kind: ErikaFailureKind?, internal val operation: String, internal val source: String,
    internal val stage: ErikaStage, internal val observedAtMs: Long,
) {
    internal fun json() = exception.json().put("causes", JSONArray(causes.map { it.json() }))
        .put("causesTruncated", causesTruncated).put("operation", operation).put("source", source)
        .put("stage", stage.name).put("observedAtMs", observedAtMs).put("kind", kind?.name ?: JSONObject.NULL)

    companion object {
        internal fun capture(failure: Throwable, operation: String, source: String, stage: ErikaStage, nowMs: Long): ErikaExceptionSnapshot {
            fun identifier(value: String) = value.take(160).filter {
                it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it in "._$<>"
            }
            fun frame(error: Throwable): ErikaExceptionFrame {
                // Arbitrary exception text can contain titles, URLs and credentials. Keep only
                // a class identifier from a VM class-load error; fail closed for all other text.
                val raw = if (error is NoClassDefFoundError || error is ClassNotFoundException)
                    error.message.orEmpty().removePrefix("Could not initialize class ") else ""
                val message = raw.takeIf { it.isNotEmpty() && it.length <= 160 &&
                    '.' in it && it == identifier(it) } ?: "<redacted>"
                val stack = error.stackTrace
                return ErikaExceptionFrame(identifier(error.javaClass.name), message,
                    Collections.unmodifiableList(stack.take(8).map {
                        "${identifier(it.className)}.${identifier(it.methodName)}:${it.lineNumber}"
                    }), stack.size > 8)
            }
            val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
            val chain = mutableListOf<ErikaExceptionFrame>()
            var current: Throwable? = failure
            var kind: ErikaFailureKind? = null
            while (current != null && chain.size < 4 && seen.add(current)) {
                if (current is UnsatisfiedLinkError) kind = ErikaFailureKind.ENGINE_INITIALIZATION
                else if (current is LinkageError && kind == null) kind = ErikaFailureKind.CLASS_LOAD
                chain += frame(current)
                current = current.cause
            }
            return ErikaExceptionSnapshot(chain.first(), Collections.unmodifiableList(chain.drop(1)), current != null,
                kind, identifier(operation), identifier(source), stage, nowMs)
        }
    }
}

/** One event per physical load, shared by worker diagnostics and main-thread observation. */
internal class ErikaFailureRecorder(private val clock: () -> Long = { System.nanoTime() / 1_000_000L }) {
    @Volatile var stage = ErikaStage.SURFACE
    var onFirst: ((ErikaExceptionSnapshot) -> Unit)? = null
    @Volatile var first: ErikaExceptionSnapshot? = null
        private set

    @Synchronized fun record(failure: Throwable, operation: String, source: String,
        stage: ErikaStage = this.stage): ErikaExceptionSnapshot {
        val snapshot = ErikaExceptionSnapshot.capture(failure, operation, source, stage, clock())
        if (first == null) {
            first = snapshot
            runCatching { onFirst?.invoke(snapshot) }
        }
        return snapshot
    }

    fun observeFailure(failure: Throwable, operation: String, source: String) {
        // Reporting optional observation must never become another playback failure.
        runCatching { if (first == null) record(failure, operation, source) }
    }
}

/** Timing is optional; neither a clock nor an observer may replace the action's exception. */
internal inline fun <T> measureErikaControls(clock: () -> Long, measured: (Long?) -> Unit, action: () -> T): T {
    val start = runCatching { clock() }.getOrNull()
    try {
        return action()
    } finally {
        runCatching { measured(elapsedMs(start, clock())) }
    }
}
