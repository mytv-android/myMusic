package com.github.mytv.music.ui

import android.app.Activity
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavController
import androidx.navigation.NavHostController
import androidx.navigation.NavOptionsBuilder
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import androidx.compose.ui.input.nestedscroll.nestedScroll
import com.github.mytv.music.CrashReport
import com.github.mytv.music.CrashReporter
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.TvQrCorner
import kotlin.coroutines.cancellation.CancellationException
import com.github.mytv.music.data.TopList
import com.github.mytv.music.data.update.UpdatePrompt
import com.github.mytv.music.playback.PlaybackOrigin
import com.github.mytv.music.ui.adaptive.BottomPlayerBar
import com.github.mytv.music.ui.adaptive.BottomPlayerBarHeight
import com.github.mytv.music.ui.adaptive.NowPlayingPane
import com.github.mytv.music.ui.adaptive.PhoneBottomBar
import com.github.mytv.music.ui.adaptive.TabletNavRail
import com.github.mytv.music.ui.adaptive.phoneOverlayHeight
import com.github.mytv.music.ui.charts.discoverRoutes
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalSongSwipeEnv
import com.github.mytv.music.ui.components.LocalSwipeNotifier
import com.github.mytv.music.ui.components.SongSwipeEnv
import com.github.mytv.music.ui.components.SwipeCoordinator
import com.github.mytv.music.ui.components.SwipeNotifier
import com.github.mytv.music.ui.components.LocalCoverVisibilityScope
import com.github.mytv.music.ui.components.LocalSharedTransitionScope
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.LocalOverlayPadding
import com.github.mytv.music.ui.components.LocalPageChromeScheme
import com.github.mytv.music.ui.components.LocalSelectionChrome
import com.github.mytv.music.ui.components.PageChromeScheme
import com.github.mytv.music.ui.components.SelectionActionDock
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.SelectionChrome
import com.github.mytv.music.ui.components.rememberAppWindow
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.harness.HarnessPermissionDialog
import com.github.mytv.music.ui.harness.harnessRoutes
import com.github.mytv.music.ui.library.libraryRoutes
import com.github.mytv.music.ui.stats.statsRoutes
import com.github.mytv.music.ui.player.LocalPlayerBottomChrome
import com.github.mytv.music.ui.player.LocalLyricFont
import com.github.mytv.music.ui.player.LyricFonts
import com.github.mytv.music.ui.player.LyricFontRuntime
import com.github.mytv.music.ui.player.PlayerBottomChrome
import com.github.mytv.music.ui.player.PlayerScreen
import com.github.mytv.music.ui.player.QualityPickerSheet
import com.github.mytv.music.ui.player.QueueSheet
import com.github.mytv.music.ui.player.rememberScreenReaderOn
import com.github.mytv.music.ui.player.SleepTimerSheet
import com.github.mytv.music.ui.poster.PosterWallBottomChrome
import com.github.mytv.music.ui.poster.PosterWallScreen
import com.github.mytv.music.ui.search.searchRoutes
import com.github.mytv.music.ui.settings.LocalTvPhonePanel
import com.github.mytv.music.ui.settings.TvPhoneCornerQr
import com.github.mytv.music.ui.settings.TvPhonePanelHost
import com.github.mytv.music.ui.settings.TvPhonePanelRoot
import com.github.mytv.music.ui.settings.settingsRoutes
import com.github.mytv.music.ui.theme.LocalAppearance
import com.github.mytv.music.ui.theme.LocalHazeState
import com.github.mytv.music.ui.theme.PlayerTheme
import com.github.mytv.music.ui.theme.unscaledDp
import com.github.mytv.music.ui.tv.TvNavRail
import com.github.mytv.music.widget.SearchRequest
import com.github.mytv.music.widget.WidgetTarget
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

/** 顶层入口。设置不再占一格：手机在“我的”右上角，平板和电视在导航栏底部。 */
enum class TopTab(val route: String, val label: String, val icon: ImageVector, val selectedIcon: ImageVector) {
    Charts("charts", "榜单", Icons.Outlined.Insights, Icons.Filled.Insights),
    Playlists("playlists", "歌单", Icons.AutoMirrored.Outlined.QueueMusic, Icons.AutoMirrored.Filled.QueueMusic),
    Search("search", "搜索", Icons.Outlined.Search, Icons.Filled.Search),
    Library("library", "我的", Icons.Outlined.LibraryMusic, Icons.Filled.LibraryMusic),
}

/** 各功能的路由文件通过它拿到导航、ViewModel 和公共跳转。 */
class AppNav(
    val nav: NavHostController,
    val model: MusicViewModel,
    val actions: MusicActions,
    val openTab: (String) -> Unit,
    val openSettings: (String) -> Unit,
    private val navigateQueued: (String, NavOptionsBuilder.() -> Unit) -> Unit,
    private val openDetailQueued: (String, String) -> Unit,
) {
    fun back() {
        nav.popBackStack()
    }

    /** 和 [NavHostController.navigate] 一样，只是转场动画期间会排队，结束后再执行（见 MyMusicApp 里的说明）。 */
    fun navigate(route: String, options: NavOptionsBuilder.() -> Unit = {}) = navigateQueued(route, options)

    /** 压一层详情页，同样会排队；栈顶已经是同一页时不重复压。 */
    fun openDetail(base: String, key: String) = openDetailQueued(base, key)
}

/** 转场动画期间记下、结束后补做的那一次导航；只保留最后一次请求。 */
private sealed interface PendingNav {
    data class Tab(val tab: String) : PendingNav
    data class Settings(val route: String) : PendingNav
    data class Route(val route: String, val options: NavOptionsBuilder.() -> Unit) : PendingNav
    data class Detail(val base: String, val key: String) : PendingNav
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun MyMusicApp(model: MusicViewModel) {
    val state by model.state.collectAsState()
    // DataStore 第一帧没到之前整个外壳都不组合：启动页、主题、外观都要等设置落地，
    // 不然冷启动会先按默认值画一帧再跳走
    val ready by model.settingsReady.collectAsState()
    if (!ready) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface))
        return
    }
    val favoritesState = model.favorites.collectAsState()
    val favorites by favoritesState
    val search by model.searchState.collectAsState()
    val sleep by model.sleepTimer.collectAsState()
    // 不在这里读 value：进度每 100ms 变一次，读了会让整棵界面跟着重组
    val position = model.position.collectAsState()
    val update by model.updateDetails.collectAsState()
    val updateProgress = model.updateState.collectAsState()
    val updatePrompt by model.updatePrompt.collectAsState()
    val transfer by model.transfer.collectAsState()
    val platformImport by model.platformImport.collectAsState()
    val aiClassifying by model.aiClassifying.collectAsState()
    val context = LocalContext.current
    // 冷启动异步取一次并写“已提示”标记；报告保留在本机，关于页仍可查看。
    var startupCrash by remember { mutableStateOf<CrashReport?>(null) }
    LaunchedEffect(context) {
        startupCrash = withContext(Dispatchers.IO) { CrashReporter.consumePending(context) }
    }

    val actions = remember(model) { MusicActions(model) }
    // 进程级 myHarness 运行时；入口在“我的”、播放页和歌单 / 专辑页
    val harness = remember(context) {
        (context.applicationContext as com.github.mytv.music.MyMusicApp).harness
    }
    // 分类授权对话框放在根级：加歌面板从播放页等任意路由打开时也要能弹权限确认
    val pendingPermission by remember(harness) {
        harness.state.map { it.pendingPermission }.distinctUntilChanged()
    }.collectAsState(initial = harness.state.value.pendingPermission)
    val snackbar = remember { SnackbarHostState() }
    val nav = rememberNavController()
    val window = rememberAppWindow(state.appearance.layout)
    // 减少动画设置同时控制页面转场
    val reduceMotion = LocalAppearance.current.reduceMotion
    // 电视：焦点在内容区里。返回时被 pop 掉的页面连同焦点一起销毁，靠它判断要不要把焦点收回来
    val contentFocus = remember { FocusRequester() }
    var contentFocused by remember { mutableStateOf(false) }
    // 返回后找不到原来那一项时的落脚点（内容区左上角 1dp 不可见点），平时不可聚焦
    val anchorFocus = remember { FocusRequester() }
    var anchorFocusable by remember { mutableStateOf(false) }
    // 播放页打开时它自己上报底部控件区的高度，更新胶囊读它让开
    val playerChrome = remember { PlayerBottomChrome() }
    val hazeState = rememberHazeState()
    val pageChrome = remember { PageChromeScheme() }
    val selectionChrome = remember { SelectionChrome() }
    // 导航栏里可见的入口（设置里可以隐藏）；启动页只在建图时定一次，切走的 tab 由返回栈同步
    val visibleTabs = remember(state.hiddenTabs) { visibleTopTabs(state.hiddenTabs) }
    val startupTab = startupTabFor(state.startupTab, state.hiddenTabs)
    var selectedTab by rememberSaveable { mutableStateOf(startupTab.route) }
    var queueOpen by rememberSaveable { mutableStateOf(false) }
    var timerOpen by rememberSaveable { mutableStateOf(false) }
    // 列表左右滑：收藏 / 下载状态包成 State 交给滑开的那一行自己读，平时列表不跟着下载进度重组
    val downloadsState = model.downloads.collectAsState()
    val swipePrefs = rememberUpdatedState(state.swipe)
    val screenReader = rememberUpdatedState(rememberScreenReaderOn())
    var swipePlaylistSong by remember { mutableStateOf<Song?>(null) }
    // 推荐卡「手动选择」：根级常驻收集，收到歌曲就打开加歌面板（key 只用进程级 runtime，不重复订阅）
    LaunchedEffect(harness) {
        harness.playlistPicker.collect { song -> swipePlaylistSong = song }
    }
    val swipeEnv = remember(actions) {
        SongSwipeEnv(
            actions = actions,
            prefs = swipePrefs,
            favorites = derivedStateOf { favoritesState.value.associateBy { it.key } },
            downloads = derivedStateOf { downloadsState.value.associate { it.key to it.state } },
            screenReader = screenReader,
            openAddToPlaylist = { swipePlaylistSong = it },
            coordinator = SwipeCoordinator(),
        )
    }
    val swipeScope = rememberCoroutineScope()
    // 滑动的提示走外壳的 Snackbar（和撤销条同一个），有撤销时带「撤销」按钮
    val swipeNotifier = remember(snackbar, swipeScope) {
        SwipeNotifier { message, undo ->
            swipeScope.launch {
                snackbar.currentSnackbarData?.dismiss()
                val result = snackbar.showSnackbar(message, actionLabel = if (undo != null) "撤销" else null, duration = SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) undo?.invoke()
            }
        }
    }

    // NavHost 的转场动画还没跑完时再导航，会去组合一个已经销毁的 entry，抛
    // "You cannot access the NavBackStackEntry's ViewModels after the NavBackStackEntry is destroyed"
    // （issuetracker.google.com/566503950，navigation 2.9 / 2.10 都有）。连点导航项、连点卡片
    // 都可能在动画中途再发起一次导航：动画期间只记下最后一次请求，等可见 entry 只剩一个再执行。
    var pendingNav by remember { mutableStateOf<PendingNav?>(null) }
    // 正在转场时 visibleEntries 是「退出的 + 进来的」两条；停下来只剩当前这一条
    val visibleEntries by nav.visibleEntries.collectAsState()
    fun navigating() = nav.visibleEntries.value.size > 1

    // 电视离开当前页（push 新页或切入口）前记下内容区正聚焦的那一项，返回时回到它
    fun captureContentFocus() {
        if (!window.isTv) return
        runCatching { contentFocus.saveFocusedChild() }
    }

    fun navigateRoute(route: String, options: NavOptionsBuilder.() -> Unit = {}) {
        captureContentFocus()
        if (navigating()) {
            pendingNav = PendingNav.Route(route, options)
        } else {
            nav.navigate(route, builder = options)
        }
    }

    fun openDetailRoute(base: String, key: String) {
        if (key.isBlank()) return
        captureContentFocus()
        if (navigating()) {
            pendingNav = PendingNav.Detail(base, key)
        } else {
            nav.openDetail(base, key)
        }
    }

    fun navigateTab(tab: String) {
        selectionChrome.current?.state?.exit()
        if (selectedTab == tab) {
            nav.popBackStack(tab, inclusive = false)
            return
        }
        captureContentFocus()
        selectedTab = tab
        nav.switchTab(tab, phone = window.isPhone)
    }

    fun navigateSettings(route: String) {
        val current = nav.currentBackStackEntry?.destination?.route
        // 设置是顶层目的地：已经在这一页上就不再入栈，免得把当前的设置 entry 换成新的一份
        if (current == route) return
        // 小于 840dp 的平板上设置分区是独立页：再点导航栏「设置」回到列表，不往栈上叠第二份设置
        if (route == "settings" && current?.startsWith("settings") == true &&
            nav.popBackStack("settings", inclusive = false)
        ) {
            return
        }
        captureContentFocus()
        nav.navigate(route) { launchSingleTop = true }
    }

    fun openTab(tab: String) {
        val pending = pendingNav
        when {
            !navigating() -> navigateTab(tab)
            // 转场途中移走又移回当前入口：只是作废前一次切换，不当成“再点一次回到首页”
            tab == selectedTab && (pending is PendingNav.Tab || pending is PendingNav.Settings) -> pendingNav = null
            else -> pendingNav = PendingNav.Tab(tab)
        }
    }

    fun openSettings(route: String) {
        if (navigating()) pendingNav = PendingNav.Settings(route) else navigateSettings(route)
    }

    // 转场结束（或者本来就不在转场）：把最后记下的那次导航补上
    LaunchedEffect(visibleEntries.size) {
        if (visibleEntries.size > 1) return@LaunchedEffect
        val pending = pendingNav ?: return@LaunchedEffect
        pendingNav = null
        when (pending) {
            is PendingNav.Tab -> navigateTab(pending.tab)
            is PendingNav.Settings -> navigateSettings(pending.route)
            is PendingNav.Route -> nav.navigate(pending.route, builder = pending.options)
            is PendingNav.Detail -> nav.openDetail(pending.base, pending.key)
        }
    }

    val app = remember(nav, model, actions) {
        AppNav(nav, model, actions, ::openTab, ::openSettings, ::navigateRoute, ::openDetailRoute)
    }
    // 电视「手机点歌 / 手机辅助输入」：应用打开就开服的常驻面板（见下面 TvPhonePanelRoot），各处二维码共用
    val phonePanel = remember { TvPhonePanelHost() }
    LaunchedEffect(window.showNowPlayingPane) { model.setAutoOpenPlayer(!window.showNowPlayingPane) }

    // 桌面小组件点进来要去的页面：冷启动和已在前台都从这里走（MainActivity 把 Intent 里的目标交给 ViewModel）
    val widgetTarget by model.widgetTarget.collectAsState()
    val lyricsRequest by model.lyricsViewRequest.collectAsState()
    LaunchedEffect(widgetTarget) {
        val target = widgetTarget ?: return@LaunchedEffect
        model.consumeWidgetTarget()
        // 播放页、定时面板之外的目标都在主界面上：先收起盖在上面的播放页和海报墙
        val overPlayer = target == WidgetTarget.Player || target == WidgetTarget.Lyrics || target == WidgetTarget.Timer
        if (!overPlayer) {
            actions.closePlayer()
            actions.closePosterWall()
        }
        when (target) {
            WidgetTarget.Player -> model.openPlayer(true)
            WidgetTarget.Lyrics -> {
                model.openPlayer(true)
                model.requestLyricsView()
            }
            WidgetTarget.Timer -> {
                model.openPlayer(true)
                timerOpen = true
            }
            WidgetTarget.Search -> {
                openTab(TopTab.Search.route)
                model.requestSearch(SearchRequest.Focus)
            }
            WidgetTarget.Recognize -> {
                openTab(TopTab.Search.route)
                model.requestSearch(SearchRequest.Recognize)
            }
            WidgetTarget.Login -> openSettings("settings/accounts")
            WidgetTarget.Favorites -> navigateRoute("favorites") { launchSingleTop = true }
            WidgetTarget.History -> navigateRoute("history") { launchSingleTop = true }
            WidgetTarget.Modes -> {
                openTab(TopTab.Playlists.route)
                actions.setPlaylistMode(PlaylistMode.Listening)
            }
            WidgetTarget.Charts -> openTab(TopTab.Charts.route)
            is WidgetTarget.Chart -> {
                openTab(TopTab.Charts.route)
                actions.openChart(TopList(id = target.id, name = target.name, source = target.source))
            }
            is WidgetTarget.LocalPlaylist -> navigateRoute("localPlaylist/${target.id}") { launchSingleTop = true }
            WidgetTarget.LocalMusic -> navigateRoute(com.github.mytv.music.ui.local.LOCAL_MUSIC_ROUTE) { launchSingleTop = true }
        }
    }

    // 选中的入口跟着返回栈走：详情页这类不是入口的页面归到栈里它下面最近的入口，
    // 从详情页进设置再返回时选中的回到原来的入口，不停在设置上
    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    // 手机输入面板扫码后先打开哪一页：在设置里扫先看输入，其余场合先看手机点歌
    LaunchedEffect(route) {
        phonePanel.initialScene = if (route == "settings/input-panel") "home" else "queue"
    }
    LaunchedEffect(route, window.isPhone) {
        if (route == null) return@LaunchedEffect
        if (harness.store.settings.value.permissions.browseRecordTitles) {
            harness.store.recordBrowse(harness.browseLabel(route))
        } else {
            harness.store.recordBrowse(route)
        }
        val owner = nav.currentBackStack.value.asReversed().firstNotNullOfOrNull { tabOf(it.destination.route, window.isPhone) }
        if (owner != null) selectedTab = owner
    }

    // 电视返回：被 pop 掉的页面连同里面聚焦的控件一起销毁，焦点随之落空，下一次按键的焦点搜索先碰到
    // 导航抽屉，抽屉就弹出来了。转场结束后把焦点收回内容区：先还给离开这一页时聚焦的那一项（见
    // captureContentFocus），交给页面自己的默认焦点，最后才落到隐形锚点上（下一次方向键进入页面第一项）。
    val stackEntries by nav.currentBackStack.collectAsState()
    var stackDepth by remember { mutableStateOf(stackEntries.size) }
    val contentFocusedNow = rememberUpdatedState(contentFocused)
    LaunchedEffect(window.isTv, stackEntries.size) {
        val depth = stackEntries.size
        val popped = depth < stackDepth
        stackDepth = depth
        if (!window.isTv || !popped || !contentFocusedNow.value) return@LaunchedEffect
        // 先等一帧让退场转场挂上
        withFrameNanos { }
        var frames = 0
        while (nav.visibleEntries.value.size > 1 && frames < 180) {
            withFrameNanos { }
            frames += 1
        }
        // 退场页面拆掉之后再看焦点有没有回来
        withFrameNanos { }
        withFrameNanos { }
        if (contentFocused) return@LaunchedEffect
        if (runCatching { contentFocus.restoreFocusedChild() }.getOrDefault(false)) return@LaunchedEffect
        // 页面自己的默认焦点（「我的」延迟 120ms 才请求）再等一下
        delay(200)
        if (contentFocused) return@LaunchedEffect
        anchorFocusable = true
        withFrameNanos { }
        runCatching { anchorFocus.requestFocus() }
    }

    // 每次回到前台都通知一次：从“安装未知来源”设置页授权返回后要靠它继续安装
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.onAppForeground() }
    LaunchedEffect(Unit) {
        // 两个互不相关的收集器合并成一个 effect，少一套协程与 effect 节点
        launch { model.syncEvents.collect { event -> snackbar.showSnackbar(event.message) } }
        launch {
            harness.navigation.collect { target ->
                when {
                    target.startsWith("settings") -> openSettings(target)
                    target == "library" -> openTab(TopTab.Library.route)
                    target == "charts" -> openTab(TopTab.Charts.route)
                    target == "playlists" -> openTab(TopTab.Playlists.route)
                    target == "search" -> openTab(TopTab.Search.route)
                    target == "favorites" -> navigateRoute("favorites") { launchSingleTop = true }
                    target == "history" -> navigateRoute("history") { launchSingleTop = true }
                    target == "downloads" -> navigateRoute("downloads") { launchSingleTop = true }
                    target == "stats" -> navigateRoute("stats") { launchSingleTop = true }
                    target == "syncCenter" -> navigateRoute("syncCenter") { launchSingleTop = true }
                    target == com.github.mytv.music.ui.local.LOCAL_MUSIC_ROUTE ->
                        navigateRoute(target) { launchSingleTop = true }
                    target == com.github.mytv.music.ui.local.CLOUD_MUSIC_ROUTE ->
                        navigateRoute(target) { launchSingleTop = true }
                }
            }
        }
        model.events.collect { event ->
            when (event) {
                // 详情页按 key 入栈：专辑页里点“更多专辑”、歌手页点专辑都是压一层，返回回到上一层
                is UiEvent.OpenCollection -> openDetailRoute(COLLECTION_ROUTE, event.key)
                is UiEvent.OpenLocalPlaylist -> navigateRoute("localPlaylist/${event.id}") { launchSingleTop = true }
                is UiEvent.OpenArtist -> openDetailRoute(com.github.mytv.music.ui.artist.ARTIST_ROUTE, event.key)
                // showSnackbar 会挂起到提示消失，放在 collect 里会把后面的跳转事件卡住几秒
                is UiEvent.Message -> launch { snackbar.showSnackbar(event.text) }
                // 只在本机的本地歌加进了同步的歌单：给“上传”，点了打开上传面板；只提示，不自动传
                is UiEvent.UploadPrompt -> launch {
                    val result = snackbar.showSnackbar(
                        message = event.text,
                        actionLabel = "上传",
                        withDismissAction = true,
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) model.openUploadSheet(event.ids)
                }
                is UiEvent.AiClassificationFailed -> launch {
                    val result = snackbar.showSnackbar(
                        "「${event.title}」收藏已保留，分类失败，可在加歌面板重试",
                        actionLabel = "AI 设置",
                        duration = SnackbarDuration.Long,
                    )
                    if (result == SnackbarResult.ActionPerformed) openSettings("settings/ai")
                }
                is UiEvent.AiClassified -> launch {
                    val result = snackbar.showSnackbar(
                        message = event.text,
                        actionLabel = "撤销",
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        // 分类结果写的是云歌单，撤销也要走平台接口，不能当成本机歌单
                        event.undo()
                    }
                }
            }
        }
    }
    LaunchedEffect(state.error) {
        val message = state.error
        if (message.isNotBlank()) {
            snackbar.showSnackbar(message)
            actions.clearError()
        }
    }
    // 播放页打开时换源结果写在音源 chip 下面；播放页没打开、或者需要用户决定（去平台打开）时才用 Snackbar
    LaunchedEffect(state.deepLink, state.playbackNotice, state.playerOpen) {
        val message = state.playbackNotice
        if (message.isBlank()) return@LaunchedEffect
        if (state.deepLink.isNotBlank()) {
            val result = snackbar.showSnackbar(
                message = message,
                actionLabel = "在平台打开",
                withDismissAction = true,
                // 电视上遥控器焦点到不了 Snackbar（播放页、榜单页、歌单页都一样），点不到 ×，
                // 一直显示就永远关不掉（#140）；电视一律限时自动消失，手机平板能点再留着等用户选
                duration = if (window.isTv) SnackbarDuration.Long else SnackbarDuration.Indefinite,
            )
            if (result == SnackbarResult.ActionPerformed) actions.openDeepLink()
            actions.clearNotice()
        } else if (!state.playerOpen) {
            snackbar.showSnackbar(message)
            actions.clearNotice()
        }
    }

    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val selectionDock = selectionChrome.current?.takeIf { it.showDock }
    // myHarness 的对话与设置页都是沉浸式界面：隐藏迷你播放器 / 底部播放条，把空间留给内容与输入区
    val hideMiniPlayer = route == "harness" || route?.startsWith("harness/") == true
    val overlayBottom = when {
        // 多选菜单与 MiniPlayer 同槽位；无播放进入时也按「Dock + 贴底导航」让位。
        window.isPhone -> phoneOverlayHeight(
            hasMini = selectionDock != null || (state.current != null && !hideMiniPlayer),
            dockedNavOnly = hideMiniPlayer && selectionDock == null && state.current != null,
        ) + navInset
        // 横屏和没有固定侧栏的宽页使用悬浮 Dock，原底部播放条此时不再占一排。
        selectionDock != null && !window.isTv -> BottomPlayerBarHeight + navInset
        window.showBottomPlayerBar && state.current != null && !hideMiniPlayer -> 0.dp
        else -> navInset
    }
    val playerVisible = state.playerOpen && state.current != null
    // 队列海报墙在主界面之上、播放页之下；播放页可以盖在墙上，关掉回到墙
    val posterVisible = state.posterOpen && state.current != null
    // K 歌整页盖在最上面：底下的主界面、海报墙、播放页都算被挡住，不拿焦点也不接遥控器
    val karaokeStage by com.github.mytv.music.playback.karaoke.Karaoke.state.collectAsState()
    val karaokeVisible = karaokeStage.stage && state.current != null
    val covered = playerVisible || posterVisible || karaokeVisible
    // 这三页都没有输入框，盖上来时把底下还聚焦着的搜索框收掉：输入法留着会把窗口压到约 500dp，
    // 播放页仍按满屏排（最小约 640dp），封面、歌名、歌词和按钮组会叠在一起。
    // 电视的遥控焦点由各页自己请求，这里不动。
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    LaunchedEffect(covered) {
        if (!covered || window.isTv) return@LaunchedEffect
        focusManager.clearFocus(force = true)
        keyboard?.hide()
    }
    // 更新胶囊要让开的那一截：播放页上报的控件区（测量里量的，已含它自己的底边让位）加系统导航栏——
    // 电视播放页不套 safeDrawing、量到的就是整屏坐标，不用再加；底部播放条不铺在内容上，多出来的是整条高度；
    // 海报墙让开右下角的按钮；其余就是普通底栏
    val pillBottom = when {
        playerVisible ->
            (if (window.isTv) 0.dp else navInset) + with(LocalDensity.current) { playerChrome.bottomPx.toDp() }
        posterVisible -> navInset + if (window.isTv) 0.dp else PosterWallBottomChrome
        window.showBottomPlayerBar && state.current != null && selectionDock == null && !hideMiniPlayer -> BottomPlayerBarHeight + navInset
        else -> overlayBottom
    }
    // 播放页还在组合里（含退场动画）：墙等它完全退场再拿遥控器焦点（播放页的焦点组退场途中不放焦点出去）
    val playerComposed = remember { mutableStateOf(false) }
    val enterSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val exitSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    val lyricFont by produceState<LyricFontRuntime?>(null, state.lyricFonts) {
        value = withContext(Dispatchers.IO) { LyricFonts.resolve(context, state.lyricFonts) }
    }

    CompositionLocalProvider(
        LocalAppWindow provides window,
        LocalLyricFont provides lyricFont,
        LocalHazeState provides hazeState,
        LocalAppSnackbar provides snackbar,
        // 电视不滑：不给环境，整套滑动代码不进组合
        LocalSongSwipeEnv provides if (window.isTv) null else swipeEnv,
        LocalSwipeNotifier provides swipeNotifier,
        LocalPageChromeScheme provides pageChrome,
        LocalSelectionChrome provides selectionChrome,
        // 播放页在这里往上报底部控件高度，胶囊在同一个范围里读
        LocalPlayerBottomChrome provides playerChrome,
        LocalTvPhonePanel provides if (window.isTv) phonePanel else null,
    ) {
        // 放在这些 Local 里面：面板的设置目录要按 LocalAppWindow 判断电视
        if (window.isTv) TvPhonePanelRoot(app, phonePanel)
        // 共享元素：手机上正在播放的封面从迷你播放器飞到播放页。
        // 底色跟着页面的外壳配色走：平板右侧播放栏顶上状态栏那一条露的是它，深色页面（海报视图）时状态栏图标是浅色的
        val shellSurface = MaterialTheme.colorScheme.surface
        SharedTransitionLayout(Modifier.fillMaxSize().drawBehind { drawRect(pageChrome.scheme?.surface ?: shellSurface) }) {
        CompositionLocalProvider(LocalSharedTransitionScope provides this) {
        Box(Modifier.fillMaxSize()) {
            // 手机横屏（≥600dp 走平板布局）时导航栏、挖孔在左右两侧，内容不能伸到下面
            Row(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                    // 播放页或海报墙盖在上面时，下面的页面不让读屏读到、也不让遥控器焦点进入
                    .then(if (covered) Modifier.clearAndSetSemantics {} else Modifier)
                    .focusProperties { onEnter = { if (covered) cancelFocusChange() } }
                    .focusGroup(),
            ) {
                when {
                    window.isTv -> TvNavRail(
                        // 转场途中排着的那次切换也算数：连续按上下键时选中项跟着焦点走，不落在后面
                        selected = when (val pending = pendingNav) {
                            is PendingNav.Tab -> pending.tab
                            is PendingNav.Settings -> "settings"
                            else -> selectedTab
                        },
                        current = state.current,
                        tabs = visibleTabs,
                        // 播放页等整页盖上来时抽屉看不见，封面和波浪停下，不白画
                        playing = state.playing && !covered,
                        duration = state.duration,
                        position = position,
                        onSelect = ::openTab,
                        onSettings = { openSettings("settings") },
                        onOpenNowPlaying = actions::openNowPlaying,
                    )
                    window.showRail -> ShellChromeTheme(pageChrome) {
                        TabletNavRail(
                            selected = selectedTab,
                            tabs = visibleTabs,
                            onSelect = ::openTab,
                            onSettings = { openSettings("settings") },
                        )
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    Box(
                        Modifier
                            .weight(1f)
                            // 电视：返回后焦点要落回内容区，而不是外壳那一行里的导航抽屉（见上面的返回恢复）
                            .then(
                                if (window.isTv) Modifier
                                    .focusRequester(contentFocus)
                                    .onFocusChanged { contentFocused = it.hasFocus }
                                    .focusProperties {
                                        // 按左键进抽屉再按右键回来时，回到刚才聚焦的那一项；
                                        // 页面主动 requestFocus 时别被旧焦点顶掉
                                        onEnter = {
                                            if (requestedFocusDirection != FocusDirection.Enter) contentFocus.restoreFocusedChild()
                                        }
                                        onExit = { contentFocus.saveFocusedChild() }
                                    }
                                    .focusGroup()
                                else Modifier,
                            ),
                    ) {
                        if (window.isTv) {
                            // 返回后找不到原来那一项时的落脚点：内容区左上角 1dp 不可见，平时不参与焦点搜索
                            Box(
                                Modifier
                                    .size(1.dp)
                                    .focusRequester(anchorFocus)
                                    .onFocusChanged { if (!it.isFocused) anchorFocusable = false }
                                    .focusProperties { canFocus = anchorFocusable }
                                    .focusGroup(),
                            )
                        }
                        CompositionLocalProvider(LocalOverlayPadding provides PaddingValues(bottom = overlayBottom)) {
                            NavHost(
                                navController = nav,
                                startDestination = startupTab.route,
                                // 手指一滚列表，开着的那一行收起
                                modifier = Modifier.fillMaxSize().nestedScroll(swipeEnv.coordinator.scrollConnection).hazeSource(hazeState),
                                enterTransition = { if (reduceMotion) EnterTransition.None else fadeIn(enterSpec) },
                                exitTransition = { if (reduceMotion) ExitTransition.None else fadeOut(exitSpec) },
                                popEnterTransition = { if (reduceMotion) EnterTransition.None else fadeIn(enterSpec) },
                                popExitTransition = { if (reduceMotion) ExitTransition.None else fadeOut(exitSpec) },
                            ) {
                                discoverRoutes(app)
                                com.github.mytv.music.ui.artist.artistRoutes(this, app)
                                searchRoutes(app)
                                libraryRoutes(app)
                                statsRoutes(app)
                                settingsRoutes(app)
                                harnessRoutes(app)
                            }
                        }
                        // 横屏与没有固定侧栏的宽页：Dock 只覆盖当前内容区，不跨导航轨和常驻播放窗格。
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !window.isPhone && selectionDock != null && !covered,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 16.dp)
                                .padding(bottom = navInset + 12.dp),
                            enter = fadeIn(),
                            exit = fadeOut(),
                        ) {
                            ShellChromeTheme(pageChrome) {
                                selectionDock?.let { SelectionActionDock(it, Modifier.widthIn(max = 560.dp)) }
                            }
                        }
                        androidx.compose.animation.AnimatedVisibility(
                            // 海报墙开着时也收起：迷你播放器的封面不能在墙底下和播放页的封面配成共享元素飞出来
                            visible = window.isPhone && !covered,
                            modifier = Modifier.align(Alignment.BottomCenter),
                            enter = fadeIn(),
                            exit = fadeOut(),
                        ) {
                            CompositionLocalProvider(LocalCoverVisibilityScope provides this) {
                                ShellChromeTheme(pageChrome) {
                                    PhoneBottomBar(
                                        state = state,
                                        position = position,
                                        selected = selectedTab,
                                        actions = actions,
                                        onSelect = ::openTab,
                                        onOpenQueue = { queueOpen = true },
                                        showMiniPlayer = !hideMiniPlayer,
                                    )
                                }
                            }
                        }
                        // 电视启动页角落的手机点歌二维码（类似 KTV 首页扫码点歌）：位置按设置，播放页等整页盖上来时隐藏
                        val qrCorner = state.tvQrCorner
                        if (window.isTv && !covered && qrCorner != TvQrCorner.None &&
                            route == startupTab.route && route != TopTab.Search.route
                        ) {
                            val pad = unscaledDp(24.dp, LocalAppearance.current.interfaceScale)
                            val alignment = when (qrCorner) {
                                TvQrCorner.TopLeft -> Alignment.TopStart
                                TvQrCorner.BottomLeft -> Alignment.BottomStart
                                TvQrCorner.TopRight -> Alignment.TopEnd
                                else -> Alignment.BottomEnd
                            }
                            val corner = when (qrCorner) {
                                TvQrCorner.TopLeft -> Modifier.padding(start = pad, top = pad)
                                TvQrCorner.BottomLeft -> Modifier.padding(start = pad, bottom = pad + navInset)
                                TvQrCorner.TopRight -> Modifier.padding(end = pad, top = pad)
                                else -> Modifier.padding(end = pad, bottom = pad + navInset)
                            }
                            TvPhoneCornerQr(phonePanel.ui, Modifier.align(alignment).then(corner))
                        }
                    }
                    if (window.showBottomPlayerBar && state.current != null && selectionDock == null && !hideMiniPlayer) {
                        ShellChromeTheme(pageChrome) {
                            BottomPlayerBar(state, position, actions, onOpenQueue = { queueOpen = true }, visible = !covered)
                        }
                    }
                }
                if (window.showNowPlayingPane) {
                    NowPlayingPane(state, position, favorites, actions, onOpenQueue = { queueOpen = true }, onOpenTimer = { timerOpen = true }, sleep = sleep, visible = !covered)
                }
            }
            AnimatedVisibility(
                visible = posterVisible,
                enter = fadeIn(enterSpec),
                exit = fadeOut(exitSpec),
            ) {
                PlayerTheme {
                    val playlists by model.localPlaylists.collectAsState()
                    PosterWallScreen(
                        state = state,
                        position = position,
                        favorites = favorites,
                        playlists = playlists,
                        actions = actions,
                        active = !playerVisible && !karaokeVisible,
                        focusReady = { !playerComposed.value },
                        onOpenQueue = { queueOpen = true },
                    )
                }
            }
            AnimatedVisibility(
                visible = playerVisible,
                // 手机上封面走共享元素，页面本身只淡入淡出；平板和电视没有迷你播放器，仍从下方滑入
                enter = if (reduceMotion || window.isPhone) fadeIn() else slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it / 3 } + fadeIn(),
                exit = if (reduceMotion || window.isPhone) fadeOut() else slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it / 3 } + fadeOut(),
            ) {
                DisposableEffect(Unit) {
                    playerComposed.value = true
                    onDispose { playerComposed.value = false }
                }
                CompositionLocalProvider(LocalCoverVisibilityScope provides this) {
                PlayerTheme {
                    PlayerScreen(
                        state = state,
                        position = position,
                        favorites = favorites,
                        sleep = sleep,
                        actions = actions,
                        // 电视在榜单 / 歌单首页用「播放全部」直接开播时，队列的来源详情页从没入过栈：
                        // 收起播放页就回到那一页并定位当前歌曲（手机迷你播放器右滑的同一套），
                        // 不然只能回首页，还得重新选一次榜单 / 歌单。详情页已经在栈顶时照常原地收起。
                        onClose = {
                            // 只有这两个首页有「直接起播整张榜单 / 歌单」的入口
                            val atTabRoot = route == TopTab.Charts.route || route == TopTab.Playlists.route
                            if (tvPlayerBackToOrigin(window.isTv, atTabRoot, state.playbackOrigin, state.current != null)) {
                                model.openPlaybackOrigin()
                            } else {
                                actions.closePlayer()
                            }
                        },
                        onOpenQueue = { queueOpen = true },
                        onOpenTimer = { timerOpen = true },
                        // K 歌整页盖在上面时播放页也算被挡住：不进环境模式、不抢焦点，否则遥控器的上键落到底下切了歌
                        sheetOpen = queueOpen || timerOpen || state.qualityPicker.open ||
                            karaokeVisible || com.github.mytv.music.ui.karaoke.KaraokeUi.sheetOpen,
                        covered = karaokeVisible,
                        lyricsRequest = lyricsRequest,
                        onLyricsRequestHandled = model::consumeLyricsView,
                    )
                }
                }
            }
            // K 歌整页：盖在播放页、海报墙之上
            AnimatedVisibility(
                visible = karaokeVisible,
                enter = fadeIn(),
                exit = fadeOut(),
            ) {
                PlayerTheme { com.github.mytv.music.ui.karaoke.KaraokeScreen(state, position, actions) }
            }
            // 放在播放页之上：播放页打开时的错误、“在平台打开”等提示也要看得见；同时让开底部播放条。
            // 分类进度和 Snackbar 上下叠在同一个底部居中区，同时出现时也不重叠
            Column(
                Modifier.align(Alignment.BottomCenter).padding(
                    bottom = 8.dp + when {
                        playerVisible -> navInset
                        // 让开海报墙右下角的定位和设置按钮
                        posterVisible -> navInset + if (window.isTv) 0.dp else PosterWallBottomChrome
                        window.showBottomPlayerBar && state.current != null && selectionDock == null && !hideMiniPlayer -> BottomPlayerBarHeight + navInset
                        else -> overlayBottom
                    },
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AiClassificationProgress(aiClassifying.values)
                SnackbarHost(snackbar)
            }
        }
        }
        }

        if (queueOpen) {
            PlayerTheme { QueueSheet(state, actions, onDismiss = { queueOpen = false }) }
        }
        if (timerOpen) {
            PlayerTheme { SleepTimerSheet(state, sleep, actions, onDismiss = { timerOpen = false }) }
        }
        pendingPermission?.let { request ->
            HarnessPermissionDialog(request, window.isTv, harness)
        }
        SideEffect {
            com.github.mytv.music.ui.karaoke.KaraokeUi.singSong = { song ->
                actions.singNow(song)
                com.github.mytv.music.ui.karaoke.KaraokeUi.openStage()
            }
            com.github.mytv.music.ui.karaoke.KaraokeUi.resume = actions::ensurePlaying
            com.github.mytv.music.ui.CoverExportUi.save = actions::saveCover
            // 播放页、歌单 / 专辑页呼出 myHarness：带上场景上下文，关掉盖在上面的播放页再进对话页
            com.github.mytv.music.harness.HarnessUi.open = { request ->
                if (request.source == "player") actions.closePlayer()
                harness.setSceneContext(request)
                navigateRoute("harness") { launchSingleTop = true }
            }
        }
        // 伴唱面板：播放页工具栏、电视控制条、K 歌页共用
        if (com.github.mytv.music.ui.karaoke.KaraokeUi.sheetOpen) {
            state.current?.let { song ->
                PlayerTheme {
                    com.github.mytv.music.ui.karaoke.VocalSheet(song, onDismiss = { com.github.mytv.music.ui.karaoke.KaraokeUi.sheetOpen = false })
                }
            }
        }
        // 列表滑动的「加到歌单」：和播放页同一个勾选面板，默认分组同样按这首歌的音源算
        swipePlaylistSong?.let { song ->
            AddToPlaylistSheet(
                song = song,
                providers = state.providers,
                actions = actions,
                defaultGroup = defaultPlaylistGroup(
                    song = song,
                    currentSong = state.current,
                    currentSourceId = state.currentSource?.providerId,
                    primarySong = state.currentTrack?.sources?.firstOrNull()?.song,
                ),
                onDismiss = { swipePlaylistSong = null },
            )
        }
        // 从文件导入的预览（设计稿 06 节 ⑬）：从哪一页导入都盖在上面，电视扫码收到的文件也直接弹
        if (transfer !is TransferUi.Idle) {
            com.github.mytv.music.ui.library.ImportPreviewSheet(transfer, actions)
        }
        // 登录成功后问一次「把这些歌单导入成绑定歌单」（设计稿 docs/platform-import.html）
        if (platformImport.open) {
            com.github.mytv.music.ui.library.PlatformImportSheet(platformImport, actions)
        }
        // 本地歌的上传面板（设计稿第 ⑥ 张）：本地音乐页、歌曲信息、加进歌单后的提示都从这里打开
        com.github.mytv.music.ui.local.LocalUploadSheetHost(
            onOpenAccounts = { openSettings("settings/accounts") },
            onConnectWebDav = { navigateRoute(com.github.mytv.music.ui.local.localWebDavRoute(app)) { launchSingleTop = true } },
        )
        if (state.qualityPicker.open) {
            if (covered) PlayerTheme { QualityPickerSheet(state, actions) } else QualityPickerSheet(state, actions)
        }
        if (state.sourcePickerTrack != null) {
            // 从播放页、海报墙打开时沿用它们的深色配色
            if (covered) PlayerTheme { SourcePickerSheet(state, actions) } else SourcePickerSheet(state, actions)
        }
        state.mergeTrack?.let { track ->
            val candidates = remember(search.aggregateGroups, state.canonicalQueue, track.id) {
                (search.aggregateGroups + state.canonicalQueue)
                    .distinctBy { it.id }
                    .filterNot { it.id == track.id }
            }
            MergeDialog(
                track = track,
                candidates = candidates,
                onMerge = { target -> actions.mergeTo(target) },
                onDismiss = actions::closeMerge,
            )
        }
        // 更新浮层：下载期间只占底栏上方一条，应用照常可用；只有安装被系统拦下时才要用户动手
        UpdateOverlay(
            update = update,
            prompt = updatePrompt,
            actions = actions,
            progress = { updateProgress.value.progress },
            bottomPadding = pillBottom,
        )
        // 每次启动发现新版本都弹一次；用户点「暂不更新」后本次运行只留底栏那条提醒
        if (updatePrompt == UpdatePrompt.Dialog) {
            update.info?.let { info -> UpdatePromptDialog(info, update.silentInstallExpected, actions) }
        }
        startupCrash?.let { report ->
            CrashReportDialog(report = report, onDismiss = { startupCrash = null })
        }
    }
}

/**
 * 电视收起播放页时是否回到队列所属的详情页：只在榜单 / 歌单首页直接起播（详情页从没入过栈）时成立。
 * 队列来自听歌模式、单首播放或自建歌单时没有平台详情页可回，照常原地收起。
 */
internal fun tvPlayerBackToOrigin(
    isTv: Boolean,
    atTabRoot: Boolean,
    origin: PlaybackOrigin?,
    hasSong: Boolean,
): Boolean = isTv && atTabRoot && hasSong &&
    origin != null && origin.kind == "collection" && origin.key.isNotBlank()

/**
 * 电视顶层入口的返回键：按一下弹退出框；选择框里的选项才执行退出，返回键与点框外只是收起弹窗，防止误触。
 * 有歌且设置里开了「后台播放」时给出后台播放 / 强制退出 / 取消；没歌或后台播放关闭时只给退出 / 取消。
 * 放在各入口路由里，页面自己的返回处理（编辑、菜单、播放页）比它晚注册，仍然优先。
 */
@Composable
fun TvExitBackHandler(model: MusicViewModel) {
    if (!LocalAppWindow.current.isTv) return
    val context = LocalContext.current
    val activity = context as? Activity
    val snackbar = LocalAppSnackbar.current
    val state by model.state.collectAsState()
    var exitOpen by remember { mutableStateOf(false) }
    val confirmFocus = remember { FocusRequester() }
    LaunchedEffect(exitOpen) {
        if (exitOpen) confirmFocus.requestFocusWithRetry()
    }
    // 电视没有手势，按键返回时事件流直接完成；统一走预测性返回，和触摸设备同一套分发
    PredictiveBackHandler { events ->
        try {
            events.collect { }
            snackbar.currentSnackbarData?.dismiss()
            exitOpen = true
        } catch (_: CancellationException) {
        }
    }
    if (exitOpen) {
        val hasSong = state.current != null
        val backgroundOption = hasSong && state.tvBackgroundPlay
        fun leave(action: () -> Unit = {}) {
            action()
            exitOpen = false
            activity?.finish()
        }
        AppAlertDialog(
            // 没选选项不能退出：返回 / 点框外都只收起弹窗
            onDismissRequest = { exitOpen = false },
            properties = DialogProperties(dismissOnClickOutside = false),
            title = { Text("退出应用") },
            text = {
                Text(
                    when {
                        backgroundOption -> "退出后音乐会在后台继续播放。强制退出会停止播放并关闭播放服务。"
                        hasSong -> "退出应用会暂停播放。"
                        else -> "确定退出应用？"
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (backgroundOption) leave { model.keepPlayingOnExit() } else leave()
                    },
                    modifier = Modifier.focusRequester(confirmFocus).tvFocusRing(CircleShape),
                ) { Text(if (backgroundOption) "后台播放" else "退出") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { exitOpen = false }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") }
                    if (backgroundOption) {
                        TextButton(onClick = { leave { model.forceExit() } }, modifier = Modifier.tvFocusRing(CircleShape)) {
                            Text("强制退出")
                        }
                    }
                }
            },
        )
    }
}

/**
 * 外壳的手机底栏、平板导航栏和底部播放条：整页深色的页面（详情页海报视图）登记了配色就换成它，否则沿用当前主题。
 * 始终包这一层，切换时里面的内容不重建；配色只在这里读，过渡期间只重组这一小块。
 */
/** 返回栈里这一页对应的入口：顶层页就是它自己；设置在手机上归到“我的”，在平板和电视上是导航栏底部的“设置”；别的页面不算。 */
/** 详情页（榜单 / 歌单 / 专辑 / 歌手）的路由前缀，参数是 Uri 编码过的页面 key。 */
internal const val COLLECTION_ROUTE = "collection"

/**
 * 压一层详情页。栈顶已经是同一页（连点两下）就不再压；不用 launchSingleTop——
 * 它会把栈顶同类页面换掉，专辑页点“更多专辑”后就回不到原来那张了。
 */
internal fun NavHostController.openDetail(base: String, key: String) {
    if (key.isBlank()) return
    val top = currentBackStackEntry
    if (top?.destination?.route == "$base/{key}" && top.arguments?.getString("key") == key) return
    navigate("$base/${android.net.Uri.encode(key)}")
}

/**
 * 切到另一个页签：原来那个页签的返回栈存起来，要去的恢复出来。
 *
 * 平板和电视的「设置」是导航栏里单独的入口，不属于任何页签，离开时直接弹掉、不存状态。
 * 否则 popUpTo(saveState) 会把它记在起始页（或它底下那个页签）名下，下次切回那个入口时又恢复出来：
 * 侧边栏焦点停在「榜单」，内容和选中项却跳回了「设置」（#169）。手机的设置归「我的」，照旧保留。
 */
internal fun NavController.switchTab(tab: String, phone: Boolean) {
    while (!phone) {
        val settings = currentBackStack.value.firstOrNull { tabOf(it.destination.route, phone = false) == "settings" } ?: break
        if (!popBackStack(settings.destination.id, inclusive = true)) break
    }
    navigate(tab) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

private fun tabOf(route: String?, phone: Boolean): String? = when {
    route == null -> null
    TopTab.entries.any { it.route == route } -> route
    route.startsWith("settings") -> if (phone) TopTab.Library.route else "settings"
    else -> null
}

@Composable
private fun ShellChromeTheme(page: PageChromeScheme, content: @Composable () -> Unit) {
    val scheme = page.scheme
    val outerContent = LocalContentColor.current
    MaterialExpressiveTheme(
        colorScheme = scheme ?: MaterialTheme.colorScheme,
        motionScheme = MaterialTheme.motionScheme,
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
    ) {
        CompositionLocalProvider(LocalContentColor provides (scheme?.onSurface ?: outerContent), content = content)
    }
}
