package com.lumina.tv.player

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.lumina.tv.diag.PageLog

internal enum class PlaybackFocusSignal { GAIN, LOSS, TRANSIENT_LOSS, DUCK }
internal enum class PlaybackFocusEffect { NONE, PAUSE, PAUSE_AND_UNDUCK, RESUME, DUCK, UNDUCK, UNDUCK_AND_RESUME }

internal data class PlaybackFocusPolicyState(val resumeOnGain: Boolean = false, val ducked: Boolean = false)

internal data class PlaybackFocusPolicyResult(val state: PlaybackFocusPolicyState, val effect: PlaybackFocusEffect)

internal fun reducePlaybackFocus(
    state: PlaybackFocusPolicyState,
    signal: PlaybackFocusSignal,
    desiredPlaying: Boolean,
    currentlyPlaying: Boolean,
): PlaybackFocusPolicyResult = when (signal) {
    PlaybackFocusSignal.GAIN -> {
        val resume = state.resumeOnGain && desiredPlaying
        PlaybackFocusPolicyResult(
            PlaybackFocusPolicyState(),
            when {
                state.ducked && resume -> PlaybackFocusEffect.UNDUCK_AND_RESUME
                state.ducked -> PlaybackFocusEffect.UNDUCK
                resume -> PlaybackFocusEffect.RESUME
                else -> PlaybackFocusEffect.NONE
            },
        )
    }
    PlaybackFocusSignal.LOSS -> PlaybackFocusPolicyResult(
        PlaybackFocusPolicyState(),
        if (state.ducked) PlaybackFocusEffect.PAUSE_AND_UNDUCK else PlaybackFocusEffect.PAUSE,
    )
    PlaybackFocusSignal.TRANSIENT_LOSS -> PlaybackFocusPolicyResult(
        PlaybackFocusPolicyState(resumeOnGain = desiredPlaying && currentlyPlaying, ducked = false),
        when {
            desiredPlaying && currentlyPlaying && state.ducked -> PlaybackFocusEffect.PAUSE_AND_UNDUCK
            desiredPlaying && currentlyPlaying -> PlaybackFocusEffect.PAUSE
            state.ducked -> PlaybackFocusEffect.UNDUCK
            else -> PlaybackFocusEffect.NONE
        },
    )
    PlaybackFocusSignal.DUCK -> PlaybackFocusPolicyResult(state.copy(ducked = true), PlaybackFocusEffect.DUCK)
}

/** Owns one platform focus request for one playback controller and never changes user play intent. */
class PlaybackAudioFocusController(context: Context, private val onFocusChanged: () -> Unit = {}) {
    data class PlaybackTarget(
        val isCurrent: () -> Boolean,
        val isPlaying: () -> Boolean,
        val userWantsPlayback: () -> Boolean,
        val pause: () -> Unit,
        val resume: () -> Unit,
        val duck: (Boolean) -> Boolean,
    )

    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var focusRequest: AudioFocusRequest? = null
    private var legacyListener: AudioManager.OnAudioFocusChangeListener? = null
    private var target: PlaybackTarget? = null
    private var policy = PlaybackFocusPolicyState()
    private var hasFocus = false
        set(value) {
            if (field == value) return
            field = value
            onFocusChanged()
        }
    private var focusRequested = false
    private var released = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        main.post {
            if (released || !focusRequested) return@post
            val signal = when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> PlaybackFocusSignal.GAIN
                AudioManager.AUDIOFOCUS_LOSS -> PlaybackFocusSignal.LOSS
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> PlaybackFocusSignal.TRANSIENT_LOSS
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> PlaybackFocusSignal.DUCK
                else -> return@post
            }
            hasFocus = signal == PlaybackFocusSignal.GAIN || signal == PlaybackFocusSignal.DUCK
            if (signal == PlaybackFocusSignal.LOSS) {
                focusRequested = false
                abandonPlatformFocus()
            }
            val owner = target?.takeIf { it.isCurrent() } ?: return@post
            val result = reducePlaybackFocus(policy, signal, owner.userWantsPlayback(), owner.isPlaying())
            policy = result.state
            when (result.effect) {
                PlaybackFocusEffect.NONE -> Unit
                PlaybackFocusEffect.PAUSE -> owner.pause()
                PlaybackFocusEffect.PAUSE_AND_UNDUCK -> {
                    owner.duck(false)
                    owner.pause()
                }
                PlaybackFocusEffect.RESUME -> owner.resume()
                PlaybackFocusEffect.DUCK -> if (!owner.duck(true)) {
                    policy = policy.copy(resumeOnGain = owner.userWantsPlayback() && owner.isPlaying())
                    owner.pause()
                }
                PlaybackFocusEffect.UNDUCK -> owner.duck(false)
                PlaybackFocusEffect.UNDUCK_AND_RESUME -> {
                    owner.duck(false)
                    owner.resume()
                }
            }
            PageLog.add("playbackAudioFocus action=${signal.name} desired=${owner.userWantsPlayback()} playing=${owner.isPlaying()}")
        }
    }

    val ownsFocus: Boolean get() = hasFocus

    @Synchronized
    fun acquire(owner: PlaybackTarget): Boolean {
        if (released || !owner.isCurrent()) return false
        target = owner
        if (hasFocus) return true
        val result = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                            .build(),
                    )
                    // Let the player handle AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK using its own volume.
                    .setWillPauseWhenDucked(false)
                    .setAcceptsDelayedFocusGain(true)
                    .setOnAudioFocusChangeListener(focusListener, main)
                    .build().also { focusRequest = it }
                manager.requestAudioFocus(request)
            } else {
                val listener = legacyListener ?: focusListener.also { legacyListener = it }
                manager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
            }
        }.getOrDefault(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        hasFocus = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        focusRequested = hasFocus || result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED
        if (result == AudioManager.AUDIOFOCUS_REQUEST_DELAYED) {
            policy = policy.copy(resumeOnGain = owner.userWantsPlayback())
        }
        if (!hasFocus) {
            owner.pause()
            PageLog.add("playbackAudioFocus action=request-$result")
        } else {
            PageLog.add("playbackAudioFocus action=request-granted")
        }
        return hasFocus
    }

    @Synchronized
    fun play(owner: PlaybackTarget): Boolean {
        policy = PlaybackFocusPolicyState()
        val acquired = acquire(owner)
        if (acquired && owner.isCurrent() && owner.userWantsPlayback()) owner.resume()
        return acquired
    }

    @Synchronized
    fun pauseByUser() {
        val wasDucked = policy.ducked
        policy = PlaybackFocusPolicyState()
        target?.takeIf { it.isCurrent() }?.let { owner -> if (wasDucked) owner.duck(false) }
        val request = focusRequest
        val listener = legacyListener
        hasFocus = false
        focusRequested = false
        abandonPlatformFocus(request, listener)
        PageLog.add("playbackAudioFocus action=user-pause")
    }

    private fun abandonPlatformFocus(
        request: AudioFocusRequest? = focusRequest,
        listener: AudioManager.OnAudioFocusChangeListener? = legacyListener,
    ) {
        runCatching {
            if (request != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) manager.abandonAudioFocusRequest(request)
            else if (listener != null) manager.abandonAudioFocus(listener)
        }
    }

    @Synchronized
    fun release() {
        if (released) return
        pauseByUser()
        released = true
        target = null
        focusRequest = null
        legacyListener = null
    }

}
