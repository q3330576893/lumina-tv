package com.lumina.tv

import com.lumina.tv.data.PlaybackStartIntent

import android.media.AudioManager
import android.os.Bundle
import android.content.ComponentCallbacks2
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import coil.imageLoader
import com.lumina.tv.data.trimLowStorage
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.Modifier
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.lumina.tv.data.MediaItem
import com.lumina.tv.data.PlaybackCache
import com.lumina.tv.ui.components.AuroraBackground
import com.lumina.tv.ui.screens.DetailScreen
import com.lumina.tv.ui.screens.HomeScreen
import com.lumina.tv.ui.screens.LoginScreen
import com.lumina.tv.ui.screens.player.PlayerScreen
import com.lumina.tv.ui.screens.SearchScreen
import com.lumina.tv.ui.screens.SplashScreen
import com.lumina.tv.ui.theme.LuminaTheme
import com.lumina.tv.ui.theme.ProvidePosterDisplayPreferences

sealed interface Screen {
    data class Login(val draft: com.lumina.tv.data.SavedServer? = null) : Screen
    data object Home : Screen
    data class Detail(val id: String, val previousId: String? = null) : Screen
    data class Play(val item: MediaItem, val sourceId: String? = null, val startIntent: PlaybackStartIntent = PlaybackStartIntent.Resume) : Screen
    data class Search(val keyword: String = "") : Screen
    data object Settings : Screen
}

/** 页面层级深度，用于决定导航切换动画方向。 */
private fun Screen.depth(): Int = when (this) {
    is Screen.Login -> 0
    Screen.Home -> 1
    is Screen.Detail -> 2
    is Screen.Play -> 3
    is Screen.Search -> 2
    Screen.Settings -> 2
}

class MainActivity : ComponentActivity() {
    private var phoneSearch by mutableStateOf<String?>(null)
    private var startupCrashNotice by mutableStateOf<String?>(null)
    private var bootReady by mutableStateOf(false)

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
            level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL || level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND
        ) AppRuntime.client?.trimTrickplayMemory()
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == ComponentCallbacks2.TRIM_MEMORY_COMPLETE) {
            imageLoader.memoryCache?.clear()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        com.lumina.tv.ui.theme.glass.GlassRuntime.initialize(this)
        // Lumina phone and TV clients intentionally share the 16:9 landscape layout.
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        com.lumina.tv.diag.PageLog.add("activity_created restored=${savedInstanceState != null}")
        if (intent?.getBooleanExtra(BootReceiver.EXTRA_BOOT_LAUNCH, false) == true) {
            com.lumina.tv.diag.PageLog.add("bootLaunch activity_created")
        }
        lifecycleScope.launch(Dispatchers.IO) {
            var crashNotice: String? = null
            try {
                crashNotice = CrashHandler.takeStartupNotice(this@MainActivity)
                AppRuntime.init(this@MainActivity)
                PlaybackCache.initialize(applicationContext)
                AppRuntime.restore()
                lifecycleScope.launch(Dispatchers.IO) {
                    applicationContext.trimLowStorage()
                    PlaybackCache.autoTrim(applicationContext)
                }
            } catch (failure: Throwable) {
                com.lumina.tv.diag.SystemLog.error("STARTUP_INIT_FAILURE", failure)
            } finally {
                withContext(Dispatchers.Main) {
                    try {
                        startupCrashNotice = crashNotice
                        AppRuntime.prefs?.let {
                            com.lumina.tv.ui.theme.ThemeRuntime.applyTheme(it.themeColor)
                            com.lumina.tv.ui.theme.ThemeRuntime.applyGlass(it.glassStyle)
                            com.lumina.tv.ui.theme.glass.GlassRuntime.select(it.glassEffect)
                            com.lumina.tv.ui.theme.ThemeRuntime.applyBase(it.baseTheme)
                        }
                        window.setBackgroundDrawable(
                            android.graphics.drawable.ColorDrawable(
                                com.lumina.tv.ui.theme.ThemeRuntime.bgTop.toArgb(),
                            ),
                        )
                    } catch (failure: Throwable) {
                        com.lumina.tv.diag.SystemLog.error("STARTUP_UI_FAILURE", failure)
                    } finally {
                        bootReady = true
                    }
                }
            }
        }

        AppRuntime.onRemoteKey = { action -> runOnUiThread { dispatchRemote(action) } }
        AppRuntime.onSearch = { kw -> runOnUiThread { if (AppRuntime.session != null) phoneSearch = kw } }

        setContent {
            LuminaTheme {
                var bootDone by rememberSaveable { mutableStateOf(false) }
                val showMain = bootReady && bootDone
                val serverName = AppRuntime.serverDisplayName ?: "Emby"
                LaunchedEffect(Unit) {
                    androidx.compose.runtime.withFrameNanos { }
                    delay(250)
                    bootDone = true
                }
                AuroraBackground(active = !showMain) {
                    if (!bootDone) {
                        SplashScreen(serverName = serverName, modifier = Modifier.fillMaxSize())
                    } else if (showMain) {
                        ProvidePosterDisplayPreferences {
                            AppRoot(
                                phoneSearch = phoneSearch,
                                onConsumePhoneSearch = { phoneSearch = null },
                                crashNotice = startupCrashNotice,
                                onConsumeCrashNotice = { startupCrashNotice = null },
                            )
                        }
                    } else {
                        com.lumina.tv.ui.components.HomeLoadingSkeleton()
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        AppRuntime.onRemoteKey = null
        AppRuntime.onSearch = null
        super.onDestroy()
    }

    override fun onResume() {
        super.onResume()
        AppRuntime.pairingForeground(true)
        AppRuntime.client?.requestProgressFlush()
    }

    override fun onStop() {
        AppRuntime.pairingForeground(false)
        super.onStop()
    }

    /** 手机遥控 -> 系统按键事件，直接喂给当前 Compose 焦点系统。 */
    private fun dispatchRemote(action: String) {
        val code = when (action) {
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "ok" -> KeyEvent.KEYCODE_DPAD_CENTER
            "back" -> KeyEvent.KEYCODE_BACK
            "home" -> KeyEvent.KEYCODE_HOME
            "menu" -> KeyEvent.KEYCODE_MENU
            "playpause" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            else -> -1
        }
        if (code > 0) {
            dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            return
        }
        val am = getSystemService(AUDIO_SERVICE) as AudioManager
        when (action) {
            "volup" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, AudioManager.FLAG_SHOW_UI)
            "voldown" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
            "mute" -> am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, AudioManager.FLAG_SHOW_UI)
        }
    }
}

@Composable
private fun AppRoot(
    phoneSearch: String?,
    onConsumePhoneSearch: () -> Unit,
    crashNotice: String?,
    onConsumeCrashNotice: () -> Unit,
) {
    val context = LocalContext.current
    var showCrashLog by remember { mutableStateOf(false) }
    var crashLogText by remember { mutableStateOf("正在读取…") }
    LaunchedEffect(showCrashLog) {
        if (showCrashLog) crashLogText = withContext(Dispatchers.IO) {
            runCatching { CrashHandler.diagnosticReport(context) }.getOrDefault("无法读取崩溃日志")
        }
    }
    // 启动渐入：整体从轻微缩小 + 透明淡入，避免进 App 生硬
    var started by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { started = true }
    val appAlpha by animateFloatAsState(if (started) 1f else 0f, tween(180), label = "appAlpha")
    val appScale by animateFloatAsState(if (started) 1f else 0.985f, tween(180), label = "appScale")

    LaunchedEffect(crashNotice) {
        if (!crashNotice.isNullOrBlank()) {
            kotlinx.coroutines.delay(7000)
            onConsumeCrashNotice()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = appAlpha
                scaleX = appScale
                scaleY = appScale
            }
    ) {
        if (!crashNotice.isNullOrBlank()) {
            Snackbar(
                modifier = Modifier.align(androidx.compose.ui.Alignment.TopCenter).padding(top = 16.dp).zIndex(1f),
                action = {
                    TextButton(onClick = { showCrashLog = true; onConsumeCrashNotice() }) { Text("查看") }
                },
                dismissAction = { TextButton(onClick = onConsumeCrashNotice) { Text("关闭") } },
            ) { Text("检测到上次异常，日志已保存在本地") }
        }
        if (showCrashLog) {
            AlertDialog(
                onDismissRequest = { showCrashLog = false },
                title = { Text("上次崩溃日志") },
                text = {
                    Text(
                        crashLogText,
                        maxLines = 24,
                    )
                },
                confirmButton = { TextButton(onClick = { showCrashLog = false }) { Text("关闭") } },
            )
        }
        // Client identity changes on login, server switch and logout, but stays on a metadata rename.
        key(AppRuntime.client) {
            AccountNavigation(phoneSearch, onConsumePhoneSearch)
        }
    }
}

@Composable
private fun AccountNavigation(phoneSearch: String?, onConsumePhoneSearch: () -> Unit) {
    val stateHolder = rememberSaveableStateHolder()
    val navigation = remember {
        NavigationStack<Screen>(
            if (AppRuntime.session != null) Screen.Home else Screen.Login(),
            mutableStateListOf(),
        )
    }
    val currentEntry = navigation.current
    SideEffect {
        AppRuntime.screenLabel = when (currentEntry.destination) {
            is Screen.Login -> "\u767b\u5f55"
            Screen.Home -> "\u9996\u9875"
            is Screen.Detail -> "\u8be6\u60c5"
            is Screen.Play -> "\u64ad\u653e"
            is Screen.Search -> "\u641c\u7d22"
            Screen.Settings -> "\u8bbe\u7f6e"
        }
    }
    val accountClient = AppRuntime.client
    val accountScope = rememberCoroutineScope()
    var loggingOut by remember { mutableStateOf(false) }

    LaunchedEffect(phoneSearch) {
        if (!phoneSearch.isNullOrBlank()) {
            navigation.push(Screen.Search(phoneSearch))
            onConsumePhoneSearch()
        }
    }

    fun replaceRoot(destination: Screen) {
        navigation.replaceRoot(destination).forEach(stateHolder::removeState)
    }

    AnimatedContent(
        targetState = currentEntry,
        transitionSpec = {
            // 进入更深页面：从下方轻微上滑淡入；返回：向上滑出
            if (targetState.destination.depth() >= initialState.destination.depth()) {
                (fadeIn(tween(300)) + slideInVertically(tween(300)) { it / 14 }) togetherWith
                    fadeOut(tween(200))
            } else {
                fadeIn(tween(300)) togetherWith
                    (fadeOut(tween(240)) + slideOutVertically(tween(240)) { it / 14 })
            }
        },
        label = "nav",
    ) { entry ->
        val target = entry.destination
        val active = entry == currentEntry
        fun isCurrent() = navigation.current == entry && AppRuntime.client === accountClient
        fun navigate(destination: Screen) {
            if (isCurrent()) navigation.push(destination)
        }
        fun goBack() {
            if (isCurrent()) stateHolder.removeState(navigation.pop(Screen.Home))
        }
        fun logout() {
            if (!isCurrent() || loggingOut) return
            loggingOut = true
            val owner = AppRuntime.session
            accountScope.launch {
                try {
                    if (AppRuntime.logoutOnIo(owner, ::isCurrent)) replaceRoot(Screen.Login())
                } finally {
                    loggingOut = false
                }
            }
        }

        stateHolder.SaveableStateProvider(entry.id) {
            // Disarm saving even if an interrupted transition composes this entry after pop.
            val retained = navigation.contains(entry)
            SideEffect { if (!retained) stateHolder.removeState(entry.id) }
            when (target) {
                is Screen.Login -> LoginScreen(
                    onLoggedIn = { replaceRoot(Screen.Home) },
                    onCancel = { goBack() },
                    draft = target.draft,
                    onNavigate = { destination ->
                        when (destination) {
                            "search" -> navigate(Screen.Search())
                            "home" -> if (AppRuntime.session != null) replaceRoot(Screen.Home)
                            "play" -> if (AppRuntime.session != null) replaceRoot(Screen.Home)
                            "settings" -> if (AppRuntime.session != null) navigate(Screen.Settings)
                        }
                    },
                )

                is Screen.Home -> {
                    HomeScreen(
                        onOpenDetail = { id -> navigate(Screen.Detail(id)) },
                        onPlay = { item ->
                            if (item.type in setOf("Movie", "Episode")) navigate(Screen.Play(item))
                        },
                        onSearch = { navigate(Screen.Search()) },
                        onSettings = { navigate(Screen.Settings) },
                        onSwitchServer = { draft ->
                            navigate(Screen.Login(draft))
                        },
                        onLogout = { logout() },
                        active = active,
                    )
                }

                is Screen.Detail -> {
                    BackHandler(enabled = active) { goBack() }
                    DetailScreen(
                        id = target.id,
                        previewActive = active,
                        onPlay = { item -> navigate(Screen.Play(item)) },
                        onPlayWithSource = { item, sid -> navigate(Screen.Play(item, sid)) },
                        onPlayFromStart = { item, sid -> navigate(Screen.Play(item, sid, PlaybackStartIntent.FromStart)) },
                        onOpenDetail = { nextId -> navigate(Screen.Detail(nextId)) },
                        onBack = { goBack() },
                    )
                }

                is Screen.Play -> {
                    // AnimatedContent retains the outgoing page. Release its player in this frame,
                    // before the next page's LaunchedEffect can prepare another video decoder.
                    if (active) {
                        PlayerScreen(
                            item = target.item,
                            initialSourceId = target.sourceId,
                            startIntent = target.startIntent,
                            onBack = { goBack() },
                            onPlayNext = { next ->
                            if (isCurrent()) stateHolder.removeState(navigation.replaceCurrent(Screen.Play(next)))
                        },
                        )
                    }
                }

                is Screen.Search -> {
                    BackHandler(enabled = active) { goBack() }
                    SearchScreen(
                        initialKeyword = target.keyword,
                        onOpenDetail = { id -> navigate(Screen.Detail(id)) },
                        onBack = { goBack() },
                    )
                }

                is Screen.Settings -> {
                    BackHandler(enabled = active) { goBack() }
                    com.lumina.tv.ui.screens.settings.SettingsScreen(
                        onBack = { goBack() },
                        onLogout = { logout() },
                    )
                }
            }
        }
    }
}
