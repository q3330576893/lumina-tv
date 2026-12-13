package com.lumina.tv.ui.screens.player

import com.lumina.tv.player.HiddenPlaybackEvent
import com.lumina.tv.player.hiddenTouchEnabled
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import com.lumina.tv.ui.screens.*
import androidx.compose.foundation.layout.BoxScope

@Composable
internal fun BoxScope.PlayerSurface(c: PlayerController) = with(c) {
    val item = this.item
    val exo = media3Player
    if (activeEngine == "media3") AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                attachedPlayerView.set(this)
                useController = false
                player = exo
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                keepScreenOn = true
            }
        },
        update = { pv ->
            attachedPlayerView.set(pv)
            if (pv.player !== exo) pv.player = exo
            pv.resizeMode = resizeMode
            pv.subtitleView?.apply {
                visibility = android.view.View.VISIBLE
                setApplyEmbeddedStyles(false)
                setApplyEmbeddedFontSizes(false)
                setFractionalTextSize(0.0533f * subScale.coerceIn(0.5f, 3f))
                setBackgroundColor(if (subtitleBg) android.graphics.Color.argb(128, 0, 0, 0) else android.graphics.Color.TRANSPARENT)
                setStyle(androidx.media3.ui.CaptionStyleCompat(
                    subtitleColor,
                    android.graphics.Color.TRANSPARENT,
                    android.graphics.Color.TRANSPARENT,
                    if (subtitleOutline) androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE else androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_NONE,
                    if (subtitleOutline) android.graphics.Color.BLACK else android.graphics.Color.TRANSPARENT,
                    null,
                ))
                applyTvSubtitleInsets(subtitlePosition)
            }
        },
        onRelease = { pv ->
            pv.player = null
            attachedPlayerView.compareAndSet(pv, null)
        },
        modifier = Modifier.fillMaxSize(),
    )
    if (activeEngine != "media3") key(item.id) { AndroidView(
        factory = { ctx ->
            SurfaceView(ctx).apply {
                keepScreenOn = true
                currentSurface = holder.surface.takeIf { it.isValid }
                val callback = object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        currentSurface = holder.surface
                        if (activeEngine == "erika") erikaBackend?.attachSurface(holder.surface) else mpvBackend?.attachSurface(holder.surface, holder.surfaceFrame.width(), holder.surfaceFrame.height())
                    }
                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        currentSurface = holder.surface
                        currentSurfaceSize = width to height
                        if (activeEngine == "erika") erikaBackend?.attachSurface(holder.surface, width, height) else mpvBackend?.attachSurface(holder.surface, width, height)
                    }
                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        if (currentSurface === holder.surface) {
                            currentSurface = null
                            currentSurfaceSize = null
                            if (activeEngine == "erika") erikaBackend?.detachSurface() else mpvBackend?.detachSurface()
                        }
                    }
                }
                tag = callback
                holder.addCallback(callback)
            }
        },
        update = { view -> if (view.holder.surface.isValid) {
            currentSurface = view.holder.surface
            currentSurfaceSize = view.width to view.height
            if (activeEngine == "erika") erikaBackend?.attachSurface(view.holder.surface, view.width, view.height) else mpvBackend?.attachSurface(view.holder.surface, view.width, view.height)
        } },
        onRelease = { view ->
            (view.tag as? SurfaceHolder.Callback)?.let { view.holder.removeCallback(it) }
            if (currentSurface === view.holder.surface) {
                currentSurface = null
                currentSurfaceSize = null
                if (activeEngine == "erika") erikaBackend?.detachSurface() else mpvBackend?.detachSurface()
            }
        },
        modifier = Modifier.fillMaxSize(),
    ) }

    // Above both native surfaces, below buttons/menus/countdown: only blank hidden taps hit it.
    if (hiddenTouchEnabled(controlsVisible, optionMenu, quickPanel != QuickPanel.NONE, error != null)) {
        Box(Modifier.fillMaxSize().pointerInput(item.id) {
            detectTapGestures(onTap = {
                lastInteractionAt = android.os.SystemClock.elapsedRealtime()
                dispatchHiddenInput(HiddenPlaybackEvent.Tap)
            })
        })
    }
}
