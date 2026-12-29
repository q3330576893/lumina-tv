package com.lumina.tv.diag

import java.util.IdentityHashMap

internal data class ThrowableCauseChain(val frames: List<Throwable>, val truncation: String?)

internal fun collectThrowableCauses(error: Throwable?, limit: Int = 32): ThrowableCauseChain {
    require(limit > 0)
    val seen = IdentityHashMap<Throwable, Boolean>()
    val frames = ArrayList<Throwable>()
    var current = error
    while (current != null && frames.size < limit && seen.put(current, true) == null) {
        frames += current
        current = current.cause
    }
    val truncation = when {
        current == null -> null
        seen.containsKey(current) -> "[Cause chain truncated: cycle detected]"
        else -> "[Cause chain truncated: limit=$limit]"
    }
    return ThrowableCauseChain(frames, truncation)
}
