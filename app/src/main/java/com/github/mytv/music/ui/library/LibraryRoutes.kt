package com.github.mytv.music.ui.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.github.mytv.music.playback.karaoke.TakeStore
import com.github.mytv.music.ui.AppNav
import com.github.mytv.music.ui.karaoke.KaraokeTakesScreen
import com.github.mytv.music.ui.karaoke.TakeEditor
import com.github.mytv.music.ui.TvExitBackHandler
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.local.CLOUD_MUSIC_ROUTE
import com.github.mytv.music.ui.local.LOCAL_MUSIC_ROUTE
import com.github.mytv.music.ui.local.localMusicRoutes
import kotlinx.coroutines.launch

/**
 * 我的：本机音乐库、喜欢 / 最近 / 下载、自建歌单和同步。
 * 手机上设置入口在“我的”右上角；平板和电视在导航栏底部。
 */
fun NavGraphBuilder.libraryRoutes(app: AppNav) {
    composable("library") {
        TvExitBackHandler(app.model)
        val state by app.model.state.collectAsState()
        val favorites by app.model.favorites.collectAsState()
        val history by app.model.history.collectAsState()
        val downloads by app.model.downloads.collectAsState()
        val localPlaylists by app.model.localPlaylists.collectAsState()
        val playlistOrder by app.model.libraryPlaylistOrder.collectAsState()
        val covers by app.model.localPlaylistCovers.collectAsState()
        val sync by app.model.syncState.collectAsState()
        val listen by app.model.listenTaskState.collectAsState()
        val soda by app.model.sodaWelfare.collectAsState()
        val kugou by app.model.kugouWelfare.collectAsState()
        val statsBrief by app.model.statsBrief.collectAsState()
        val harness = com.github.mytv.music.ui.harness.rememberHarnessRuntime()
        val harnessState by harness.state.collectAsState()
        val nav = remember(app) {
            LibraryNav(
                openSettings = { app.openSettings("settings") },
                openSync = { app.navigate("syncCenter") },
                openPlaylist = { id -> app.navigate("localPlaylist/$id") },
                openFavorites = { app.navigate("favorites") },
                openHistory = { app.navigate("history") },
                openDownloads = { app.navigate("downloads") },
                openCharts = { app.openTab("charts") },
                openWelfare = { app.navigate("welfare") },
                openKugouWelfare = { app.navigate("kugouWelfare") },
                openLocalMusic = { app.navigate(LOCAL_MUSIC_ROUTE) },
                openCloudMusic = { app.navigate(CLOUD_MUSIC_ROUTE) },
                openKaraokeTakes = { app.navigate("karaokeTakes") },
                openStats = { app.navigate("stats") },
                openHarness = { app.navigate("harness") { launchSingleTop = true } },
            )
        }
        // 「K 歌录音」入口有录音才出现：进「我的」时读一下录音目录
        val context = LocalContext.current
        LaunchedEffect(Unit) { TakeStore.refresh(context.applicationContext) }
        // 「我的」页的入口卡也要显示任务进度，进页面就把服务端状态读回来
        LaunchedEffect(Unit) {
            app.model.ensureSodaWelfareLoaded()
            app.model.ensureKugouWelfareLoaded()
        }
        LibraryScreen(
            state = state,
            favorites = favorites,
            history = history,
            downloads = downloads,
            playlists = localPlaylists,
            order = playlistOrder,
            covers = covers,
            sync = sync,
            listen = listen,
            soda = soda,
            kugou = kugou,
            actions = app.actions,
            nav = nav,
            // ≥840dp 平板：选中的歌单直接显示在右栏，不跳页
            detailPane = { id, onClosed -> LocalPlaylistHost(app, id, embedded = true, onBack = onClosed) },
            statsBrief = statsBrief,
            harnessConnected = harnessState.connected,
        )
    }
    composable(
        "localPlaylist/{playlistId}",
        arguments = listOf(navArgument("playlistId") { type = NavType.StringType }),
    ) { entry ->
        val id = entry.arguments?.getString("playlistId").orEmpty()
        LocalPlaylistHost(app, id, embedded = false, onBack = app::back)
    }
    composable("karaokeTakes") {
        KaraokeTakesScreen(onBack = app::back, onOpen = { take -> app.navigate("karaokeTake/${take.id}") })
    }
    composable(
        "karaokeTake/{takeId}",
        arguments = listOf(navArgument("takeId") { type = NavType.StringType }),
    ) { entry ->
        val id = entry.arguments?.getString("takeId").orEmpty()
        val takes by TakeStore.takes.collectAsState()
        val state by app.model.state.collectAsState()
        val playing by rememberUpdatedState(state.playing)
        val context = LocalContext.current
        // 进程重建后录音列表是空的：先读一遍
        LaunchedEffect(Unit) { if (takes.isEmpty()) TakeStore.refresh(context.applicationContext) }
        // 删掉以后列表里没了也别闪成空页：记住找到过的那条
        val kept = remember(id) { arrayOfNulls<com.github.mytv.music.playback.karaoke.Take>(1) }
        takes.firstOrNull { it.id == id }?.let { kept[0] = it }
        val take = kept[0] ?: return@composable
        TakeEditor(
            initial = take,
            onBack = app::back,
            pauseMain = { if (playing) app.actions.transport("play") },
        )
    }
    composable("favorites") {
        val state by app.model.state.collectAsState()
        val favorites by app.model.favorites.collectAsState()
        val downloads by app.model.downloads.collectAsState()
        val localPlaylists by app.model.localPlaylists.collectAsState()
        FavoritesScreen(
            state = state,
            favorites = favorites,
            downloads = downloads,
            playlists = localPlaylists,
            actions = app.actions,
            onBack = app::back,
            onBrowse = { app.openTab("charts") },
        )
    }
    composable("history") {
        val state by app.model.state.collectAsState()
        val history by app.model.history.collectAsState()
        val favorites by app.model.favorites.collectAsState()
        val localPlaylists by app.model.localPlaylists.collectAsState()
        HistoryScreen(
            state = state,
            history = history,
            favorites = favorites,
            playlists = localPlaylists,
            actions = app.actions,
            onBack = app::back,
        )
    }
    composable("downloads") {
        val state by app.model.state.collectAsState()
        val downloads by app.model.downloads.collectAsState()
        val localPlaylists by app.model.localPlaylists.collectAsState()
        // mediaCacheSize 会扫描缓存目录；用 produceState 放到后台，记录变化后再刷新
        val cacheBytes by produceState(initialValue = 0L, downloads) {
            value = app.model.mediaCacheSize()
        }
        DownloadsScreen(
            state = state,
            downloads = downloads,
            cacheBytes = cacheBytes,
            playlists = localPlaylists,
            actions = app.actions,
            onBack = app::back,
        )
    }
    composable("welfare") {
        val soda by app.model.sodaWelfare.collectAsState()
        val listen by app.model.listenTaskState.collectAsState()
        val snackbar = LocalAppSnackbar.current
        val scope = rememberCoroutineScope()
        WelfareScreen(
            soda = soda,
            todayMinutes = listen.todayMinutes,
            onRefresh = app.model::refreshSodaWelfare,
            onApply = {
                app.model.applySodaFreeVip { result ->
                    scope.launch { snackbar.showSnackbar(result.message) }
                }
            },
            // 没登录汽水时去平台账号页扫码
            onLogin = { app.openSettings("settings/accounts") },
            onBack = app::back,
        )
    }
    composable("kugouWelfare") {
        val kugou by app.model.kugouWelfare.collectAsState()
        val state by app.model.state.collectAsState()
        val snackbar = LocalAppSnackbar.current
        val scope = rememberCoroutineScope()
        KugouWelfareScreen(
            kugou = kugou,
            autoClaim = state.kugouWelfareAuto,
            onAutoClaimChange = app.model::setKugouWelfareAuto,
            onRefresh = app.model::refreshKugouWelfare,
            onClaim = {
                app.model.claimKugouDayVip { result ->
                    scope.launch { snackbar.showSnackbar(result.message) }
                }
            },
            // 没登录酷狗时去平台账号页扫码
            onLogin = { app.openSettings("settings/accounts") },
            onBack = app::back,
        )
    }
    localMusicRoutes(app)
    composable("syncCenter") {
        val sync by app.model.syncState.collectAsState()
        SyncCenterScreen(sync, app.actions, onBack = app::back) { provider ->
            app.navigate("syncConnect/$provider")
        }
    }
    composable(
        "syncConnect/{provider}",
        arguments = listOf(navArgument("provider") { type = NavType.StringType }),
    ) { entry ->
        val sync by app.model.syncState.collectAsState()
        SyncConnectScreen(
            sync = sync,
            actions = app.actions,
            initialProvider = entry.arguments?.getString("provider"),
            onBack = app::back,
            onConnected = app::back,
        )
    }
}

@Composable
private fun LocalPlaylistHost(app: AppNav, id: String, embedded: Boolean, onBack: () -> Unit) {
    val detailFlow = remember(id) { app.model.localPlaylistDetail(id) }
    val state by app.model.state.collectAsState()
    val sync by app.model.syncState.collectAsState()
    val librarySearch by app.model.librarySearch.collectAsState()
    val favorites by app.model.favorites.collectAsState()
    val localPlaylists by app.model.localPlaylists.collectAsState()
    val boundAccess by app.actions.boundAccess.collectAsState()
    LocalPlaylistScreen(
        playlistId = id,
        detailFlow = detailFlow,
        state = state,
        sync = sync,
        librarySearch = librarySearch,
        favorites = favorites,
        playlists = localPlaylists,
        boundAccess = boundAccess[id],
        actions = app.actions,
        onBack = onBack,
        onOpenSync = { app.navigate("syncCenter") },
        embedded = embedded,
    )
}
