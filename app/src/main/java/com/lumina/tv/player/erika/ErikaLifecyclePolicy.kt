package com.lumina.tv.player.erika

/** A timed-out native call may still be running. Only a new engine may open another load. */
internal enum class ErikaLifecycle {
    ACTIVE, RELEASING, POISONED, DESTROYED;

    val acceptsCommands get() = this == ACTIVE
    val canCallPresenter get() = this == ACTIVE || this == RELEASING
    val canRetire get() = this == DESTROYED || this == POISONED

    fun beginRelease() = if (this == ACTIVE) RELEASING else this
    fun destroyed() = if (this == RELEASING) DESTROYED else this
    fun timedOut() = if (this == DESTROYED) DESTROYED else POISONED
    fun afterStatus(status: Int) = if (status == ErikaNative.PANIC && this != DESTROYED) POISONED else this
}

internal enum class SurfaceAction { INVALID, REUSE, ATTACH }

internal fun surfaceAction(valid: Boolean, sameSurface: Boolean): SurfaceAction = when {
    !valid -> SurfaceAction.INVALID
    sameSurface -> SurfaceAction.REUSE
    else -> SurfaceAction.ATTACH
}
