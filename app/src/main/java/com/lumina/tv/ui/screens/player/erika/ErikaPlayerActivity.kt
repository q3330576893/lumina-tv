package com.lumina.tv.ui.screens.player.erika

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.lumina.tv.AppRuntime
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.PlaybackStartIntent
import com.lumina.tv.player.erika.ErikaEngine
import com.lumina.tv.ui.screens.player.PlayerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * D2 最小 Erika 播放页：只用于验证内核可播，不接入现有 PlayerScreen 状态机。
 * 入口条件只有 playerEngine == "erika"（设置里能选到就必须能生效）。
 */
object ErikaPlaybackHandoff {
    @Volatile
    var pending: Pending? = null

    data class Pending(
        val item: MediaItem,
        val sourceId: String?,
        val startIntent: PlaybackStartIntent,
    )
}

class ErikaPlayerActivity : ComponentActivity() {

    companion object {
        fun launch(
            context: Context,
            item: MediaItem,
            sourceId: String?,
            startIntent: PlaybackStartIntent,
        ) {
            ErikaPlaybackHandoff.pending = ErikaPlaybackHandoff.Pending(item, sourceId, startIntent)
            context.startActivity(Intent(context, ErikaPlayerActivity::class.java))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        // 让诊断包能证明当前真的跑的 Erika，而不是回落到 Media3。
        AppRuntime.activePlayerEngine = "erika"
        val pending = ErikaPlaybackHandoff.pending
        ErikaPlaybackHandoff.pending = null
        setContent {
            ErikaPlayerScreen(pending) { finish() }
        }
    }

    override fun onDestroy() {
        if (AppRuntime.activePlayerEngine == "erika") AppRuntime.activePlayerEngine = "unknown"
        super.onDestroy()
    }
}

@Composable
private fun ErikaPlayerScreen(
    pending: ErikaPlaybackHandoff.Pending?,
    onExit: () -> Unit,
) {
    val context = LocalContext.current
    val engine = remember { ErikaEngine(context.applicationContext) }

    var durationMs by remember { mutableLongStateOf(0L) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    // 杜比视界片源在 Android 上被内核强制软解（RPU 映射），4K HEVC 软解在电视上必卡。
    // 命中 DV 就整段交给内置播放器，界面与 Media3 内核完全一致。
    var builtinFallback by remember { mutableStateOf<ErikaPlaybackHandoff.Pending?>(null) }

    DisposableEffect(Unit) {
        onDispose { engine.release() }
    }

    LaunchedEffect(pending) {
        val request = pending
        if (request == null) {
            error = "缺少播放参数"
            return@LaunchedEffect
        }
        val client = AppRuntime.client
        if (client == null) {
            error = "未连接服务器"
            return@LaunchedEffect
        }
        val target = runCatching {
            client.resolvePlayback(
                item = request.item,
                mediaSourceId = request.sourceId,
                startIntent = request.startIntent,
            )
        }.getOrElse {
            error = "解析播放地址失败：${it.message ?: it.javaClass.simpleName}"
            return@LaunchedEffect
        }
        val video = target.source.streams.firstOrNull { it.type == "Video" }
        val range = video?.videoRangeType.orEmpty()
        val isDolbyVision = video?.dvProfile != null || range.contains("DOVI", true) ||
            range.contains("DOLBY", true) || range.equals("DV", true)
        if (isDolbyVision) {
            // Erika 0.3.9 对 DV P5 只能软解；电视硬解不了就卡画面，直接换内置播放器（同一套 UI）。
            builtinFallback = request
            return@LaunchedEffect
        }
        val opened = withContext(Dispatchers.IO) {
            engine.open(target.url, target.headers, target.startPositionMs)
        }
        if (!opened) {
            error = engine.lastError ?: "打开失败"
            return@LaunchedEffect
        }
        engine.play()
        playing = true
    }

    LaunchedEffect(Unit) {
        while (true) {
            durationMs = engine.durationMs()
            positionMs = engine.positionMs()
            error = engine.lastError
            delay(500)
        }
    }

    BackHandler { onExit() }

    val fallback = builtinFallback
    if (fallback != null) {
        // 与 Media3 内核共用同一个播放页：进度条、控件、轨道菜单、字幕全部一致。
        if (AppRuntime.activePlayerEngine == "erika") AppRuntime.activePlayerEngine = "unknown"
        PlayerScreen(
            item = fallback.item,
            initialSourceId = fallback.sourceId,
            startIntent = fallback.startIntent,
            onBack = onExit,
        )
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) {
                            engine.setSurface(holder.surface)
                        }

                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                            engine.setSurface(holder.surface)
                        }

                        override fun surfaceDestroyed(holder: SurfaceHolder) {
                            engine.setSurface(null)
                        }
                    })
                }
            },
        )

        val message = error
        if (message != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC000000)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.padding(24.dp),
                ) {
                    Text(text = message, color = Color.White, fontSize = 18.sp)
                    Button(onClick = onExit) { Text("返回") }
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "${formatTime(positionMs)} / ${formatTime(durationMs)}",
                color = Color.White,
                fontSize = 14.sp,
            )
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(onClick = { engine.seekTo((engine.positionMs() - 10_000L).coerceAtLeast(0L)) }) {
                    Text("-10s")
                }
                Button(
                    onClick = {
                        if (playing) {
                            engine.pause()
                            playing = false
                        } else {
                            engine.play()
                            playing = true
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3A3A3A)),
                    shape = CircleShape,
                    modifier = Modifier.size(64.dp),
                ) {
                    Text(if (playing) "暂停" else "播放", color = Color.White, fontSize = 14.sp)
                }
                Button(onClick = { engine.seekTo(engine.positionMs() + 10_000L) }) {
                    Text("+10s")
                }
                Button(onClick = onExit, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF5A1F1F))) {
                    Text("返回")
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
