package com.lumina.tv.ui.screens.player

import com.lumina.tv.ui.components.requestTvFocus
import com.lumina.tv.data.catchingRequest
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.InputMode
import com.lumina.tv.data.LibraryCache
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.lumina.tv.ui.screens.*

@Composable
internal fun PlayerOverlayEffects(c: PlayerController) = with(c) {
    val exo = media3Player
    val item = this.item
    val episodePages = this.episodePages

    LaunchedEffect(controlsVisible, lastInteractionAt, isPlaying, speedState.boostActive, optionMenu, quickPanel,
        hiddenInputState.active, seekHoldActive, previewActive, seekInFlight) {
        if (controlsVisible && isPlaying && !optionMenu && quickPanel == QuickPanel.NONE && !speedState.boostActive &&
            !hiddenInputState.active && !seekHoldActive && !previewActive && !seekInFlight) {
            val remaining = (lastInteractionAt + 5_000L - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            delay(remaining)
            if (android.os.SystemClock.elapsedRealtime() - lastInteractionAt >= 5_000L) {
                controlsVisible = false
                hideFocus.requestTvFocus()
            }
        }
    }


    // 焦点：控制栏隐藏时由捕获层拿焦点，显示时把焦点交给播放按钮
    LaunchedEffect(pauseIndicatorUntil) {
        if (pauseIndicatorUntil > 0L) {
            val remaining = pauseIndicatorUntil - android.os.SystemClock.elapsedRealtime()
            if (remaining > 0L) delay(remaining)
            if (pauseIndicatorUntil <= android.os.SystemClock.elapsedRealtime()) pauseIndicatorUntil = 0L
        }
    }

    LaunchedEffect(volumeOsdUntil) {
        if (volumeOsdUntil <= 0L) return@LaunchedEffect
        delay((volumeOsdUntil - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        if (volumeOsdUntil <= android.os.SystemClock.elapsedRealtime()) volumeOsdVisible = false
    }

    LaunchedEffect(passthroughPromptVisible) {
        if (!passthroughPromptVisible) return@LaunchedEffect
        delay(8_000L)
        passthroughPromptVisible = false
    }

    LaunchedEffect(controlsVisible, optionMenu, quickPanel, hiddenInputState.active) {
        delay(80)
        if (!optionMenu && quickPanel == QuickPanel.NONE &&
            android.os.SystemClock.elapsedRealtime() >= restoreMenuFocusUntil
        ) {
            if (controlsVisible && !hiddenInputState.active) {
                if (!controlHasFocus) playFocus.requestTvFocus()
            } else {
                hideFocus.requestTvFocus()
            }
        }
    }

    LaunchedEffect(item.seriesId) {
        val sid = item.seriesId ?: return@LaunchedEffect
        seasonsLoading = true
        seasons = catchingRequest { client?.getSeasons(sid) }.getOrDefault(emptyList()).orEmpty()
        seasonsLoading = false
    }

    LaunchedEffect(quickPanel, selectedSeasonId, item.seriesId, episodePages, episodeRetry) {
        if (quickPanel != QuickPanel.EPISODES) return@LaunchedEffect
        val sid = item.seriesId ?: return@LaunchedEffect
        val c = client ?: return@LaunchedEffect
        val seasonId = selectedSeasonId
        episodesLoadFailed = false
        val cached = episodePages.cached(seasonId) { LibraryCache.episodesOf(sid, seasonId) }
        if (cached != null) {
            quickEpisodes = cached
            episodesLoading = false
            return@LaunchedEffect
        }
        quickEpisodes = LibraryCache.episodesStaleOf(sid, seasonId).orEmpty()
        episodesLoading = quickEpisodes.isEmpty()
        val revision = LibraryCache.userDataRevision
        val result = episodePages.fetch(seasonId, { c.getEpisodes(sid, seasonId) }) {
            LibraryCache.putEpisodes(sid, seasonId, it, revision)
        }
        if (result.error == null) quickEpisodes = result.episodes
        episodesLoadFailed = result.error != null
        episodesLoading = false
    }

    LaunchedEffect(quickPanel, seasons.firstOrNull()?.id, quickEpisodes.firstOrNull()?.id, episodesLoadFailed) {
        if (quickPanel == QuickPanel.NONE || quickContentHasFocus || inputMode.inputMode != InputMode.Keyboard) return@LaunchedEffect
        val firstFocus = if (quickPanel == QuickPanel.SPEED) {
            speedFirstFocus
        } else {
            seasons.firstOrNull()?.let { seasonFocuses.getOrPut(it.id) { FocusRequester() } }
                ?: quickEpisodes.firstOrNull()?.let { episodeItemFocuses.getOrPut(it.id) { FocusRequester() } }
                ?: episodeRetryFocus.takeIf { episodesLoadFailed }
        }
        if (firstFocus == null) return@LaunchedEffect
        withFrameNanos { }
        if (!quickContentHasFocus) firstFocus.requestTvFocus()
    }

    LaunchedEffect(quickPanel, selectedSeasonId, quickEpisodes, episodesLoading, seasonChangePendingFocus) {
        if (quickPanel != QuickPanel.EPISODES) {
            seasonChangePendingFocus = false
            return@LaunchedEffect
        }
        if (!seasonChangePendingFocus || episodesLoading) return@LaunchedEffect
        if (inputMode.inputMode != InputMode.Keyboard) {
            seasonChangePendingFocus = false
            return@LaunchedEffect
        }
        val firstEpisode = quickEpisodes.firstOrNull() ?: run {
            seasonChangePendingFocus = false
            return@LaunchedEffect
        }
        val requester = episodeItemFocuses.getOrPut(firstEpisode.id) { FocusRequester() }
        withFrameNanos { }
        requester.requestTvFocus()
        seasonChangePendingFocus = false
    }

    LaunchedEffect(showExitPrompt, exitPromptAt) {
        if (showExitPrompt) {
            delay(2_000)
            if (android.os.SystemClock.elapsedRealtime() - exitPromptAt >= 2_000L) {
                showExitPrompt = false
                exitPromptAt = 0L
            }
        }
    }

    BackHandler {
        lastInteractionAt = android.os.SystemClock.elapsedRealtime()
        when {
            chapterPanel -> {
                chapterPanel = false
                scope.launch { delay(80); menuFocus.requestTvFocus() }
            }
            optionMenu -> closeOptionMenu()
            quickPanel != QuickPanel.NONE -> {
                val was = quickPanel
                closeQuickPanel(if (was == QuickPanel.SPEED) speedFocus else episodeFocus)
            }
            controlsVisible -> {
                controlsVisible = false
                showExitPrompt = true
                exitPromptAt = android.os.SystemClock.elapsedRealtime()
            }
            showExitPrompt && android.os.SystemClock.elapsedRealtime() - exitPromptAt < 2_000L -> exitPlayback()
            else -> {
                showExitPrompt = true
                exitPromptAt = android.os.SystemClock.elapsedRealtime()
                controlsVisible = false
            }
        }
    }
}
