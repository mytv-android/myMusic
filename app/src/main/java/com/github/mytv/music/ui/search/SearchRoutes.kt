package com.github.mytv.music.ui.search

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import com.github.mytv.music.ui.AppNav
import com.github.mytv.music.ui.TvExitBackHandler

fun NavGraphBuilder.searchRoutes(app: AppNav) {
    composable("search") {
        TvExitBackHandler(app.model)
        val state by app.model.state.collectAsState()
        val search by app.model.searchState.collectAsState()
        val favorites by app.model.favorites.collectAsState()
        val playlists by app.model.localPlaylists.collectAsState()
        val recognition by app.model.recognitionState.collectAsState()
        val widgetRequest by app.model.searchRequest.collectAsState()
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
        )
    }
}
