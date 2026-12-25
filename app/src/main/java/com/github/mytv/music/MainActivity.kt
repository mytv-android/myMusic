package com.github.mytv.music

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.window.layout.WindowInfoTracker
import com.github.mytv.music.data.RemoteShortcutAction
import com.github.mytv.music.playback.ScreensaverState
import com.github.mytv.music.ui.RemoteShortcutKeyHandler
import com.github.mytv.music.ui.isLauncherEntry
import com.github.mytv.music.ui.components.Fold
import com.github.mytv.music.ui.components.LocalWindowFold
import com.github.mytv.music.ui.components.toFold
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import com.github.mytv.music.ui.MyMusicApp
import com.github.mytv.music.widget.ChartWidgetWorker
import com.github.mytv.music.widget.WidgetLinks
import com.github.mytv.music.ui.components.LocalDarkBarsRequests
import com.github.mytv.music.ui.components.LocalKeepScreenOnRequests
import com.github.mytv.music.ui.theme.LayoutMode
import com.github.mytv.music.ui.theme.MyMusicTheme
import com.github.mytv.music.ui.theme.appColorScheme
import com.github.mytv.music.ui.theme.effectiveDark
import com.github.mytv.music.ui.theme.effectiveSeed
import com.github.mytv.music.ui.theme.isTelevision
import com.github.mytv.music.ui.theme.wallpaperSeed

class MainActivity : ComponentActivity() {
    private val model get() = (application as com.github.mytv.music.MyMusicApp).musicViewModel
    private val handler = Handler(Looper.getMainLooper())
    private val remoteShortcutKeys = RemoteShortcutKeyHandler { action ->
        if (action == RemoteShortcutAction.Exit) finish() else model.runRemoteShortcut(action)
    }
    private val fold = MutableStateFlow<Fold?>(null)

    /**
     * 系统栏图标该不该用浅色（页面是深色的），界面每次组合时更新。系统栏样式不把它抄成定值，每次现读：
     * enableEdgeToEdge 第一次调用时往 decor 里塞一个隐藏 View，之后每次配置变化（旋转、折叠屏开合、改窗口大小，
     * activity 自己处理、不重建）都按**第一次**传进去的样式把系统栏重设一遍，后面的调用换不掉它。
     * 以前第一次传的是跟系统深浅色的默认样式，开着播放页一转屏、一折叠，状态栏图标就变回深色。
     */
    private var barsDark = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        // 设置加载完成前不收起启动屏，避免先按默认外观画一帧再跳走
        splashScreen.setKeepOnScreenCondition { !model.settingsReady.value }
        // 启动主题换成 Theme.MyMusic 后窗口底色回到系统默认，先垫成启动屏同色；设置就绪后按真实主题刷新（见 setContent）
        window.setBackgroundDrawable(ColorDrawable(getColor(R.color.splash_surface)))
        // ViewModel 是进程级的，activity 退出后它还在：全新启动时收起上次留下的播放页。
        // 从桌面打开应用才算「启动」：小组件、通知、打开文件各有落点，不按启动时自动播放处理进程还活着的那份队列
        model.onUiLaunched(
            fresh = savedInstanceState == null,
            fromLauncher = isLauncherEntry(intent?.action, WidgetLinks.parse(intent) != null),
        )
        if (savedInstanceState == null) {
            openWidgetTarget(intent)
            openExternalFile(intent)
            // 桌面上有榜单组件时顺带刷一次榜（上次刷新超过半小时才刷）
            ChartWidgetWorker.refreshOnOpen(this)
        }
        // 界面组合出来之前先跟系统深浅色
        barsDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        applySystemBars()
        // 折叠屏的折痕、双屏的铰链：窗口横跨它时才报，分屏和小窗里是空的
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WindowInfoTracker.getOrCreate(this@MainActivity)
                    .windowLayoutInfo(this@MainActivity)
                    .collect { fold.value = it.toFold() }
            }
        }
        setContent {
            val model = remember { model }
            val state by model.state.collectAsState()
            val fold by fold.collectAsState()
            // 电视固定深色；播放页、海报墙、详情页的海报视图固定深色，打开时系统栏图标跟着变浅
            val tvDevice = remember { isTelevision() }
            // 启动屏收起后窗口底色要和界面首帧的 surface 一致；换主题、封面种子、深浅后跟着刷新
            val ready by model.settingsReady.collectAsState()
            val context = LocalContext.current
            val wallpaperSeed = remember(context) { context.wallpaperSeed() }
            val systemDark = isSystemInDarkTheme()
            LaunchedEffect(ready, state.appearance, state.coverSeed, tvDevice, systemDark, wallpaperSeed) {
                if (!ready) return@LaunchedEffect
                val appearance = state.appearance
                val cover = state.coverSeed.takeIf { it != 0 }?.let { androidx.compose.ui.graphics.Color(it) }
                val surface = appColorScheme(
                    seed = appearance.effectiveSeed(cover, wallpaperSeed),
                    dark = appearance.effectiveDark(systemDark, tvDevice),
                    appearance = appearance,
                ).surface
                window.setBackgroundDrawable(ColorDrawable(surface.toArgb()))
            }
            // 手动布局模式同时锁定屏幕方向；自动保持系统默认
            LaunchedEffect(state.appearance.layout) {
                requestedOrientation = when (state.appearance.layout) {
                    LayoutMode.Auto -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                    LayoutMode.Phone -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    LayoutMode.Tablet -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                    LayoutMode.Tv -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                }
            }
            val darkBars = remember { mutableIntStateOf(0) }
            val keepOnRequests = remember { mutableIntStateOf(0) }
            // 播放时保持屏幕常亮（设置 › 播放页 › 播放时阻止屏保，只对电视生效）：系统屏保是屏幕超时才启动的，
            // 屏幕不超时它就不启动。暂停、关掉开关都不挂；离开应用后窗口不可见，旗标不生效，照常息屏。
            // 手机 / 平板看全屏歌词、逛海报墙时同样常亮，由页面自己请求（RequestKeepScreenOn）
            LaunchedEffect(tvDevice, state.appearance.layout, state.keepScreenOn, state.playing, keepOnRequests.intValue) {
                val tvAwake =
                    (tvDevice || state.appearance.layout == LayoutMode.Tv) && state.keepScreenOn && state.playing
                if (tvAwake || keepOnRequests.intValue > 0) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            val dark = tvDevice ||
                state.appearance.layout == LayoutMode.Tv ||
                state.appearance.isDark(isSystemInDarkTheme()) ||
                ((state.playerOpen || state.posterOpen) && state.current != null) ||
                darkBars.intValue > 0
            // 配置变化后 enableEdgeToEdge 的钩子重设系统栏时会把三键导航的白色遮罩重新打开（见 [barsDark]），
            // 它在这次组合之前就跑完了：跟着配置再设一次
            val configuration = LocalConfiguration.current
            SideEffect(dark, configuration) {
                barsDark = dark
                applySystemBars()
            }
            MyMusicTheme(
                appearance = state.appearance,
                coverSeed = state.coverSeed.takeIf { it != 0 }?.let { androidx.compose.ui.graphics.Color(it) },
            ) {
                CompositionLocalProvider(
                    LocalDarkBarsRequests provides darkBars,
                    LocalKeepScreenOnRequests provides keepOnRequests,
                    LocalWindowFold provides fold,
                ) { MyMusicApp(model) }
            }
        }
    }

    /** 系统栏透明，图标深浅按 [barsDark]。 */
    private fun applySystemBars() {
        // Android 6–7 的导航栏图标只能是白色，导航栏颜色固定取 darkScrim；全透明时浅色主题下按键看不见
        val navDarkScrim = if (android.os.Build.VERSION.SDK_INT < 26) Color.argb(0x80, 0x1b, 0x1b, 0x1b) else Color.TRANSPARENT
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { barsDark },
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, navDarkScrim) { barsDark },
        )
        // 三键导航下系统会在导航栏铺一层白色遮罩，盖住我们自己的磨砂底栏
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
    }

    /**
     * 遥控器快捷指令在 Compose 之前拦按键：命中的键整个吃掉，没绑定的照常交给界面和系统。
     * 只在电视布局下生效；设置页里的按键捕获对话框是独立窗口，按键不会经过这里。
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val bindings = model.remoteShortcuts.value
        if (bindings.isNotEmpty() && model.remoteShortcutKeysEnabled() && remoteShortcutKeys.handle(event, bindings)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openWidgetTarget(intent)
        openExternalFile(intent)
    }

    /** 桌面小组件点开 App 时带着目标页（播放页、搜索、某个榜单……），交给界面去跳。 */
    private fun openWidgetTarget(intent: Intent?) {
        val target = WidgetLinks.parse(intent) ?: return
        WidgetLinks.consume(intent)
        model.openFromWidget(target)
    }

    /**
     * 文件管理器「用 myMusic 打开」、别的应用「分享到 myMusic」进来的音频、歌单文件、音源脚本。
     * 认不出的类型直接忽略：那时我们本就不该出现在「打开方式」列表里，弹错误只会打扰用户。
     * 旋转、折叠开合不重建 activity（configChanges 里声明过），同一个 Intent 不会被处理两遍。
     */
    private fun openExternalFile(intent: Intent?) {
        val open = ExternalFiles.read(intent) ?: return
        model.openExternalFile(open)
    }

    /**
     * 电视默认不当背景音乐播放器：用户主动离开（按 Home、切到别的应用、从最近任务切换）时才暂停，
     * 手机和平板保留后台播放。设置 › 播放页 › 电视 › 后台播放打开后电视也一样，进来就什么都不做。
     *
     * 这条回调本身说明不了「用户自己走了」：别的界面被拉到前台时它照样会来（除非对方设了
     * FLAG_ACTIVITY_NO_USER_ACTION），电视的屏保就是这么弹的；息屏、系统弹窗也会让 activity 走一遍
     * 生命周期，人其实还留在应用里。在这儿直接暂停，就是「放一会儿屏保一弹就不响了」。
     * 所以先延一手，等屏保的广播落地、看清是谁盖的再决定，见 [pauseOnLeave]。
     */
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // 开着后台播放：先把音频焦点放开，免得桌面小窗视频一抢焦点播放器就自己停了
        if (!isChangingConfigurations) model.onUserLeaving()
        pauseOnLeave(resumeOnReturn = true)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) model.onUserLeaving()
        // 电视根页面连按两次返回是 finish()：activity 直接结束，不算「用户离开」，onUserLeaveHint 不会来。
        // 双击返回的退出弹窗已在 ViewModel 记录本次选择；未选择后台播放时沿用原暂停退出。
        if (isFinishing) pauseOnLeave(resumeOnReturn = false)
    }

    override fun onDestroy() {
        handler.removeCallbacks(leaveGuard)
        remoteShortcutKeys.cancel()
        super.onDestroy()
    }

    private fun pauseOnLeave(resumeOnReturn: Boolean) {
        // 旋转等配置变更只是重建 activity，人还在应用里
        if (isChangingConfigurations) return
        // 无后台许可的 finish 回前台不续播：屏保在不在盖着都按退出处理
        if (!resumeOnReturn) {
            handler.removeCallbacks(leaveGuard)
            model.onAppBackgrounded(false)
            return
        }
        // 延一下再判断。屏保弹上来时这条回调照样会来（别的界面被拉到前台就会给前台的 activity 报
        // 「用户离开」），而屏保的 DREAMING_STARTED 广播可能比它还晚到；人也可能是在屏保上按了 Home
        // （屏保收掉、人去桌面，那才真的要停）。等广播落地、看清是谁盖的再决定
        handler.removeCallbacks(leaveGuard)
        handler.postDelayed(leaveGuard, LEAVE_GUARD_MS)
    }

    /** [pauseOnLeave] 里延后的那一下：屏保还盖着就不停，人真去了外面才暂停。 */
    private val leaveGuard = Runnable {
        // 屏保、息屏还盖着界面：是被它挡住的，音乐接着放。人已经回到应用里（屏保一闪而过）也什么都不做
        if (ScreensaverState.covered || isFinishing || lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            return@Runnable
        }
        model.onAppBackgrounded(true)
    }

    private companion object {
        /** 等屏保的 DREAMING_STARTED 广播落地的时间：那之前看不清是不是屏保盖的。 */
        const val LEAVE_GUARD_MS = 600L
    }
}
