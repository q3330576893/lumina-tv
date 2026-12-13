package com.lumina.tv

import com.lumina.tv.diag.CrashStore
import com.lumina.tv.player.PlaybackLoadCoordinator
import com.lumina.tv.player.LoadRetirementFence
import com.lumina.tv.player.PlaybackErrorCategory
import com.lumina.tv.player.PlaybackErrorRoute
import com.lumina.tv.player.classifyPlaybackError
import com.lumina.tv.player.playbackErrorRoute
import com.lumina.tv.player.playbackErrorSample
import com.lumina.tv.player.shouldRecoverAudioWithoutSelection
import com.lumina.tv.player.PlayerHostLifecycleEvent
import com.lumina.tv.player.reducePlayerHostLifecycle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import java.io.File
import java.nio.file.Files

/** Regressions found while reviewing the B1–B12 changes, without an Android runtime. */
object B13Checks {
    @JvmStatic fun main(args: Array<String>) = runBlocking {
        val checks = linkedMapOf<String, suspend () -> Unit>(
            "crash" to { crashArchiveFailure() },
            "background" to { backgroundDuringLoad() },
            "audio" to { deferredAudioRecovery() },
        )
        val selected = if (args.isEmpty()) checks.keys else args.toList()
        require(selected.all { it in checks }) { "Unknown B13 check: ${args.toList()}" }
        for (name in selected) {
            checks.getValue(name)()
            println("B13 PASS $name")
        }
    }

    private fun deferredAudioRecovery() {
        check(shouldRecoverAudioWithoutSelection(sourceHasAudio = true, selectedAudioTrack = false, recoveryAlreadyTried = false))
        check(!shouldRecoverAudioWithoutSelection(sourceHasAudio = false, selectedAudioTrack = false, recoveryAlreadyTried = false))
        check(!shouldRecoverAudioWithoutSelection(sourceHasAudio = true, selectedAudioTrack = true, recoveryAlreadyTried = false))
        check(!shouldRecoverAudioWithoutSelection(sourceHasAudio = true, selectedAudioTrack = false, recoveryAlreadyTried = true))

        for (code in listOf(
            androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
        )) {
            val category = classifyPlaybackError(playbackErrorSample(code)).category
            check(category == PlaybackErrorCategory.AUDIO_OUTPUT && playbackErrorRoute(category) == PlaybackErrorRoute.AUDIO_OUTPUT) {
                "Real Media3 audio error no longer reaches AUDIO_OUTPUT: code=$code category=$category"
            }
        }

        val player = com.lumina.tv.playerScreenSource()
        val selectionRecovery = player.substringAfter("if (shouldRecoverAudioWithoutSelection(")
            .substringBefore("if (subtitleSelectionApplied)")
        check("delay(3_000)" in selectionRecovery)
        check("exo.playbackState == Player.STATE_READY" in selectionRecovery)
        check("selectedAudioAfterWait" in selectionRecovery)
        check("audio-track-not-selected" in selectionRecovery)
        check("requestAudioRecovery(reason)" in selectionRecovery)
    }

    private suspend fun backgroundDuringLoad() {
        val player = com.lumina.tv.playerScreenSource()
        val stop = player.substringAfter("if (event == Lifecycle.Event.ON_STOP) {")
            .substringBefore("val transition =")
        // JVM checks cannot dispatch Android lifecycle callbacks: pin the real Compose input too.
        check(Regex("val playbackRequested = loadCoordinator\\.desiredPlaying\\s*$").containsMatchIn(stop)) {
            "ON_STOP must read live play intent even while the backend is idle, awaiting Surface or focus"
        }
        for (stage in listOf("negotiation", "surface", "focus")) coroutineScope {
            val coordinator = PlaybackLoadCoordinator("A")
            val generation = coordinator.beginLoad("A")
            val permit = checkNotNull(coordinator.grantPermit(generation, LoadRetirementFence().awaitPermit()))
            val ready = CompletableDeferred<Unit>()
            var committedPlaying: Boolean? = null
            val lateLoad = async {
                ready.await()
                coordinator.commit(permit) { committedPlaying = it }
            }
            yield()
            val stopped = reducePlayerHostLifecycle(false, PlayerHostLifecycleEvent.ON_STOP,
                coordinator.desiredPlaying)
            check(stopped.pausePlayback && stopped.resumedByBackground) { stage }
            if (stopped.pausePlayback) coordinator.desiredPlaying = false
            ready.complete(Unit)
            check(lateLoad.await() && committedPlaying == false) { "Late $stage restarted playback" }
            check(coordinator.generation == generation) { "Background pause replaced the load" }
            val returned = reducePlayerHostLifecycle(stopped.resumedByBackground,
                PlayerHostLifecycleEvent.ON_START, coordinator.desiredPlaying)
            check(returned.restoreControls && !returned.pausePlayback && !returned.resumedByBackground)
            check(!coordinator.desiredPlaying)
        }
    }

    private fun crashArchiveFailure() {
        val directory = Files.createTempDirectory("b13-crash").toFile()
        try {
            // Rotation failures were already covered by B9; also fail the final archive write.
            val blockedArchive = File(directory, "crash-1.txt").apply { mkdirs() }
            File(blockedArchive, "block").writeText("keep archive unwritable")
            val store = CrashStore(directory)
            store.recordJava("same", "first scene token=b13-private-token", 1L)
            check("b13-private-token" !in File(directory, "crash-latest.txt").readText())
            val first = store.readStats().getJSONObject("same")
            check(first.getInt("count") == 1 && first.getLong("lastAt") == 1L)
            store.recordJava("same", "latest scene", 2L)
            val repeated = store.readStats().getJSONObject("same")
            check(repeated.getInt("count") == 2 && repeated.getLong("lastAt") == 2L)
            check(File(directory, "crash-latest.txt").readText() == "latest scene")
            check(blockedArchive.isDirectory && File(blockedArchive, "block").isFile)
        } finally { directory.deleteRecursively() }
    }
}
