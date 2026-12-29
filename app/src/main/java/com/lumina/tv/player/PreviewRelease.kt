package com.lumina.tv.player

import kotlinx.coroutines.CompletableDeferred

internal sealed interface PreviewReleaseOutcome {
    data object NotCreated : PreviewReleaseOutcome
    data object Released : PreviewReleaseOutcome
    data class Failed(val cause: Throwable) : PreviewReleaseOutcome
}

internal class PreviewRelease {
    private val completion = CompletableDeferred<PreviewReleaseOutcome>()

    fun complete(outcome: PreviewReleaseOutcome) { completion.complete(outcome) }
    suspend fun await(): PreviewReleaseOutcome = completion.await()
}

internal fun releasePreviewPlayer(
    release: (() -> Unit)?,
    recordReleased: () -> Unit,
): PreviewReleaseOutcome {
    if (release == null) return PreviewReleaseOutcome.NotCreated
    try {
        release()
    } catch (failure: Throwable) {
        return PreviewReleaseOutcome.Failed(failure)
    }
    // Registration/logging errors do not invalidate a completed resource release.
    runCatching(recordReleased)
    return PreviewReleaseOutcome.Released
}

/** A successful later release cannot erase an earlier unconfirmed decoder release. */
internal class PreviewReleaseBarrier {
    private var latest: PreviewRelease? = null
    @Volatile private var failure: PreviewReleaseOutcome.Failed? = null

    fun begin(): PreviewRelease = PreviewRelease().also { latest = it }

    fun finish(release: PreviewRelease, outcome: PreviewReleaseOutcome) {
        if (outcome is PreviewReleaseOutcome.Failed) failure = outcome
        release.complete(outcome)
    }

    suspend fun await(): PreviewReleaseOutcome {
        val outcome = latest?.await() ?: PreviewReleaseOutcome.NotCreated
        return failure ?: outcome
    }
}
