package com.lumina.tv.ui.screens.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.media3.common.C
import androidx.media3.common.TrackSelectionOverride
import com.lumina.tv.AppRuntime
import com.lumina.tv.player.TrackMemoryType
import com.lumina.tv.player.TrackMemoryIdentity
import com.lumina.tv.player.Media3TrackKey
import com.lumina.tv.diag.PageLog
import com.lumina.tv.ui.screens.*
import androidx.compose.foundation.layout.BoxScope

@Composable
internal fun BoxScope.PlayerTrackMenus(c: PlayerController) = with(c) {
    val item = this.item
    val exo = media3Player
    AnimatedVisibility(
        visible = optionMenu,
        enter = fadeIn() + scaleIn(initialScale = 0.96f),
        exit = fadeOut() + scaleOut(targetScale = 0.98f),
    ) {
        val menuErika = erikaBackend.takeIf { activeEngine == "erika" }
        val erikaTracks = remember(menuErika, erikaMenuTrackRevision, subtitlePreference) { menuErika?.menuTracks() }
        val menuMpv = mpvBackend.takeIf { activeEngine == "mpv" }
        val mpvTracks = remember(menuMpv, mpvMenuTrackRevision, subtitlePreference) { menuMpv?.menuTracks() }
        OptionMenu(PlayerMenuState(
            exo = exo,
            item = item,
            resizeMode = resizeMode,
            currentSourceId = currentSourceId,
            subScale = subScale,
            audioDecodeMode = audioDecodeMode,
            audioSupport = audioSupport,
            seekStepSeconds = seekStepSeconds,
            subtitleOffsetMs = subtitleOffsetMs,
            activeEngine = activeEngine,
            audioCaps = audioCaps,
            subtitleStreams = playbackSource?.subtitleStreams
                ?: mediaSources.firstOrNull { it.id == currentSourceId }?.subtitleStreams
                ?: mediaSources.firstOrNull()?.subtitleStreams.orEmpty(),
            subtitlePreference = subtitlePreference,
            currentMpvSubtitleIndex = erikaTracks?.subtitleIndex ?: mpvTracks?.subtitleIndex,
            currentMpvSubtitleDisabled = erikaTracks?.subtitleDisabled == true || mpvTracks?.subtitleDisabled == true,
            audioStreams = playbackSource?.audioStreams
                ?: mediaSources.firstOrNull { it.id == currentSourceId }?.audioStreams
                ?: mediaSources.firstOrNull()?.audioStreams.orEmpty(),
            selectedAudioStreamIndex = if (activeEngine == "erika") erikaTracks?.audioIndex else if (activeEngine == "mpv") mpvTracks?.audioIndex else selectedAudioStreamIndex,
            audioMapping = audioMapping,
            subtitleMapping = subtitleMapping,
            mpvUncertainAudio = erikaTracks?.uncertainAudio ?: mpvTracks?.uncertainAudio.orEmpty(),
            currentMpvAudioId = erikaTracks?.playerAudioId ?: mpvTracks?.playerAudioId,
            onPlayerAudioSelected = { key, mpvId ->
                // A real player track is selectable even without an Emby identity; never persist it.
                pendingManualAudio = null
                AppRuntime.prefs?.rememberAudioTrack(item.id, -1, playbackSource)
                audioSelectionApplied = true
                if (activeEngine == "erika" && mpvId != null) erikaBackend?.selectPlayerAudioTrack(mpvId)
                if (activeEngine == "mpv" && mpvId != null) {
                    mpvBackend?.selectPlayerAudioTrack(mpvId)
                    mpvMenuTrackRevision++
                }
                if (activeEngine == "media3" && key != null && exo != null) {
                    val supported = exo?.currentTracks?.groups.orEmpty().any { it.mediaTrackGroup == key.group &&
                        key.index in 0 until it.length && it.isTrackSupported(key.index) }
                    if (supported) exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .clearOverridesOfType(C.TRACK_TYPE_AUDIO).addOverride(TrackSelectionOverride(key.group, key.index)).build()
                    else playbackStatusNotice = "本机不支持这条音轨"
                }
            },
            onAudioStreamSelected = { streamIndex, override, unsupported ->
                val source = playbackSource
                if (source != null && source.audioStreams.any { it.index == streamIndex }) {
                    audioSelectionApplied = true
                    audioRecoveryJob?.cancel()
                    audioRecoveryJob = null
                    audioRecoveryTrack = null
                    audioRecoverySourceId = null
                    val requiresNegotiation = currentTarget?.direct == false
                    val mapped = if (activeEngine == "erika") erikaBackend?.hasAudioMapping(streamIndex) == true else if (activeEngine == "mpv")
                        mpvBackend?.hasAudioMapping(streamIndex) == true else audioMapping.playerFor(streamIndex) != null
                    if (mapped || requiresNegotiation) currentPath = currentPath?.copy(audioTrack = streamIndex.toString())
                    pendingManualAudio = manualSelection(source, TrackMemoryType.Audio, streamIndex)
                    if (pendingManualAudio?.identity is TrackMemoryIdentity.Unavailable) {
                        AppRuntime.prefs?.rememberAudioTrack(item.id, streamIndex, source)
                    }
                    manualAudioStreamSelection = true
                    if (mapped && playbackStatusNotice == AUDIO_TRACK_UNRESOLVED_NOTICE) playbackStatusNotice = null
                    if (requiresNegotiation) {
                        loadSource(forceTranscode = currentTarget?.playMethod == "Transcode", audioStreamIndex = streamIndex)
                    } else if (!mapped) {
                        pendingManualAudio = null
                        showTimelineNotice(AUDIO_TRACK_UNRESOLVED_NOTICE)
                        PageLog.add("trackSelection action=unresolved embyIndex=$streamIndex")
                    } else if (activeEngine == "erika") {
                        erikaBackend?.setAudioTrack(streamIndex)
                    } else if (activeEngine == "mpv") {
                        mpvBackend?.setAudioTrack(streamIndex)
                        mpvMenuTrackRevision++
                        rememberConfirmedAudio(mpvBackend?.currentAudioEmbyIndex())
                    } else if (unsupported) {
                        audioDecodeNotice = "本机不支持所选音轨，正在尝试兼容播放路径"
                        PageLog.add("audioCapability action=manual-unsupported index=$streamIndex")
                        requestAudioRecovery("manual-unsupported")
                    } else if (exo != null && override != null && exo?.currentTracks?.groups.orEmpty().any { group ->
                            group.mediaTrackGroup == override.mediaTrackGroup && override.trackIndices.all { group.isTrackSupported(it) }
                        }) {
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .clearOverridesOfType(C.TRACK_TYPE_AUDIO).addOverride(override).build()
                    }
                }
            },
            onServerSubtitleSelected = { index ->
                playbackSource?.let { source ->
                    pendingManualSubtitle = manualSelection(source, TrackMemoryType.Subtitle, index)
                    if (pendingManualSubtitle?.identity is TrackMemoryIdentity.Unavailable) {
                        AppRuntime.prefs?.rememberSubtitleTrack(item.id, "track:emby:$index", source)
                    }
                    subtitlePreference = "track:emby:$index"
                    subtitleSelectionApplied = true
                    val mapped = subtitleMapping.playerFor(index)
                    if (currentTarget?.direct == false) {
                        loadSource(forceTranscode = currentTarget?.playMethod == "Transcode")
                    } else if (activeEngine == "erika") {
                        erikaBackend?.setSubtitleTrack(index)
                    } else if (activeEngine == "mpv") {
                        mpvBackend?.setSubtitleTrack(index)
                        rememberConfirmedSubtitle(mpvBackend?.currentSubtitleEmbyIndex())
                    } else if (exo != null && mapped != null && exo?.currentTracks?.groups.orEmpty().any {
                            it.mediaTrackGroup == mapped.group && it.isTrackSupported(mapped.index)
                        }) {
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).clearOverridesOfType(C.TRACK_TYPE_TEXT)
                            .addOverride(TrackSelectionOverride(mapped.group, mapped.index)).build()
                    } else {
                        playbackStatusNotice = "字幕对应关系不确定，可在菜单选择播放器字幕"
                    }
                }
            },
            onSubtitleSelected = { key ->
                subtitleSelectionApplied = true
                val stored = when {
                    key == null -> "off"
                    key == "auto" -> "auto"
                    else -> "track:$key"
                }
                val localKey = key?.takeUnless { it == "auto" }?.let {
                    val groupId = it.substringBeforeLast(':', "")
                    val trackIndex = it.substringAfterLast(':').toIntOrNull()
                    exo?.currentTracks?.groups.orEmpty().firstOrNull { group -> group.type == C.TRACK_TYPE_TEXT && group.mediaTrackGroup.id == groupId }
                        ?.let { group -> trackIndex?.let { index -> subtitleMapping.embyFor(Media3TrackKey(group.mediaTrackGroup, index)) } }
                }
                val serverPreference = when {
                    key == null || key == "auto" -> stored
                    key.startsWith("emby:") -> stored
                    localKey != null -> "track:emby:$localKey"
                    else -> null
                }
                pendingManualSubtitle = null
                val source = playbackSource
                val serverIndex = serverPreference?.removePrefix("track:emby:")?.toIntOrNull()
                if (source != null && serverIndex != null && source.subtitleStreams.count { it.index == serverIndex } == 1) {
                    pendingManualSubtitle = manualSelection(source, TrackMemoryType.Subtitle, serverIndex)
                    if (pendingManualSubtitle?.identity is TrackMemoryIdentity.Unavailable) {
                        AppRuntime.prefs?.rememberSubtitleTrack(item.id, serverPreference, source)
                    }
                } else {
                    // OFF/AUTO are durable modes. Unmapped local choices retire an earlier TRACK.
                    AppRuntime.prefs?.rememberSubtitleTrack(item.id, serverPreference?.takeIf { it == "off" || it == "auto" }, source)
                }
                subtitlePreference = stored
                if (currentTarget?.direct == false && serverPreference != null) {
                    loadSource(forceTranscode = currentTarget?.playMethod == "Transcode")
                } else if (key == "auto") {
                    loadSource(forceTranscode = false)
                } else if (activeEngine == "erika") {
                    if (key == null) erikaBackend?.disableSubtitle()
                    else key.removePrefix("emby:").toIntOrNull()?.let { erikaBackend?.setSubtitleTrack(it) }
                } else if (activeEngine == "mpv") {
                    if (key == null) mpvBackend?.disableSubtitle()
                    else if (key == "auto") mpvBackend?.enableSubtitleAuto()
                    else key.removePrefix("emby:").toIntOrNull()?.let { mpvBackend?.setSubtitleTrack(it) }
                    rememberConfirmedSubtitle(mpvBackend?.currentSubtitleEmbyIndex())
                } else if (exo != null) {
                    when {
                        key == null -> exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
                        key == "auto" -> exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).clearOverridesOfType(C.TRACK_TYPE_TEXT).build()
                        else -> {
                            val id = key.substringBeforeLast(':', "")
                            val index = key.substringAfterLast(':').toIntOrNull()
                            val group = exo?.currentTracks?.groups.orEmpty().firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.mediaTrackGroup.id == id }
                            if (group != null && index != null && index in 0 until group.length) {
                                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).clearOverridesOfType(C.TRACK_TYPE_TEXT)
                                    .addOverride(TrackSelectionOverride(group.mediaTrackGroup, index)).build()
                            }
                        }
                    }
                }
            },
            onSubtitleOffset = {
                subtitleOffsetMs = it.coerceIn(-10_000L, 10_000L)
                erikaBackend?.setSubtitleOffset(subtitleOffsetMs)
                mpvBackend?.setSubtitleOffset(subtitleOffsetMs)
                AppRuntime.prefs?.subtitleOffsetMs = subtitleOffsetMs
            },
            onSubScale = {
                erikaBackend?.setSubtitleScale(it)
                subScale = it
                AppRuntime.prefs?.subtitleScale = it
                val subtitleSp = when { it >= 2.3f -> 38.4f; it >= 1.9f -> 32f; it >= 1.5f -> 25.6f; it >= 1.2f -> 20.8f; else -> 16f }
                mpvBackend?.setSubtitleFontSize((subtitleSp * context.resources.displayMetrics.density).toInt())
            },
            onAudioDecodeMode = { mode ->
                audioDecodeMode = mode
                AppRuntime.prefs?.audioDecodeMode = mode
                audioDecodeNotice = when (mode) {
                    "soft" -> "已请求避免编码直通，实际解码路径以运行快照为准"
                    "passthrough" -> "已请求优先编码直通，实际输出以运行快照为准"
                    else -> "已切换到自动音频解码"
                }
                if (mode == "passthrough") enginePinned = "media3"
                engineSwitchTrace.add("audio-decode-mode=$mode")
                reloadForceTranscode = false
                requestPlaybackReload(sessionGeneration)
            },
            onSeekStepChanged = {
                seekStepSeconds = it
                AppRuntime.prefs?.seekStepSeconds = it
            },
            onSwitchEngine = {
                val next = if (activeEngine == "mpv") "media3" else "mpv"
                if (next == "media3" || mpvAvailable) {
                    beginManualAttempt()
                    closeOptionMenu()
                    enginePinned = next
                    reloadForceTranscode = false
                    reportError("正在切换播放内核…")
                    requestPlaybackReload(sessionGeneration)
                }
            },
            onlyMedia3Available = !mpvAvailable,
            onResizeMode = { resizeMode = it },
            onSwitchSource = { sid ->
                closeOptionMenu()
                pendingManualAudio = null
                pendingManualSubtitle = null
                AppRuntime.prefs?.rememberSource(item.id, sid)
                directFallbackTried = false
                transcodeFallbackTried = false
                forceDirectNext = false
                degraded = false
                currentSourceId = sid
                enginePinned = null
                audioRecoveryTrack = null
                audioRecoverySourceId = null
                reloadForceTranscode = AppRuntime.prefs?.forceTranscode ?: false
                requestPlaybackReload(sessionGeneration)
            },
            onRememberIntro = {
                AppRuntime.prefs?.setIntroSeconds(item.id, (position / 1000L).toInt())
                closeOptionMenu()
            },
            onClose = { closeOptionMenu() },
        ))
    }
}
