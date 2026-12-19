package com.github.mytv.music.ui.search

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.github.mytv.music.ui.AppNav
import com.github.mytv.music.ui.TvExitBackHandler
import com.github.mytv.music.ui.settings.LocalTvPhonePanel
import com.github.mytv.music.ui.settings.TvPhonePanelCard

fun NavGraphBuilder.searchRoutes(app: AppNav) {
    composable("search") {
        TvExitBackHandler(app.model)
        val state by app.model.state.collectAsState()
        val search by app.model.searchState.collectAsState()
        val favorites by app.model.favorites.collectAsState()
        val playlists by app.model.localPlaylists.collectAsState()
        val recognition by app.model.recognitionState.collectAsState()
        val widgetRequest by app.model.searchRequest.collectAsState()
        // 电视搜索页右上角挂手机点歌二维码。服务在应用根上（TvPhonePanelRoot），第一次来这页才开，
        // 之后换页、开播放页都不断，手机一直连着
        val phonePanel = LocalTvPhonePanel.current
        LaunchedEffect(phonePanel) { phonePanel?.wanted = true }
        SearchScreen(
            state = state,
            search = search,
            favorites = favorites,
            playlists = playlists,
            actions = app.actions,
            recognition = recognition,
            onOpenSearchSettings = { app.openSettings("settings/search") },
            widgetRequest = widgetRequest,
            onWidgetRequestHandled = app.model::consumeSearchRequest,
            tvSidePanel = phonePanel?.let { host -> { modifier -> TvPhonePanelCard(host.ui, modifier) } },
        )
    }
}
