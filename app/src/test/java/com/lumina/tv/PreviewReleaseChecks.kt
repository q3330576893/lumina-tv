package com.lumina.tv

import com.lumina.tv.player.PlayerLifecycleRegistry
import com.lumina.tv.player.PreviewReleaseBarrier
import com.lumina.tv.player.PreviewReleaseOutcome
import com.lumina.tv.player.releasePreviewPlayer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking

internal object PreviewReleaseChecks {
    fun run() = runBlocking {
        val player = Any()
        val registry = PlayerLifecycleRegistry { if ("event=release" in it) error("log unavailable") }
        registry.created(player, "media3", "preview")
        registry.decoderInitialized(player, "decoder")
        val releaseFailure = IllegalStateException("decoder still active")
        val failure = releasePreviewPlayer({ throw releaseFailure }) { registry.released(player, "preview") }
        check(failure == PreviewReleaseOutcome.Failed(releaseFailure) && registry.liveVideoDecoders == 1)
        val barrier = PreviewReleaseBarrier()
        val pending = barrier.begin()
        val waiter = async(start = CoroutineStart.UNDISPATCHED) { barrier.await() }
        check(!waiter.isCompleted)
        barrier.finish(pending, failure)
        pending.complete(PreviewReleaseOutcome.Released)
        check(waiter.await() == failure)
        val notCreated = releasePreviewPlayer(null) { error("No player") }
        check(notCreated == PreviewReleaseOutcome.NotCreated)
        barrier.finish(barrier.begin(), notCreated)
        check(barrier.await() == failure)

        val released = releasePreviewPlayer({}) { registry.released(player, "preview") }
        check(released == PreviewReleaseOutcome.Released && registry.liveVideoDecoders == 0)
    }
}
