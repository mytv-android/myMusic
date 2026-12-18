package com.github.mytv.music.ui.stats

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.github.mytv.music.data.stats.StatsPeriod
import com.github.mytv.music.ui.AppNav
import com.github.mytv.music.ui.TvExitBackHandler

fun NavGraphBuilder.statsRoutes(app: AppNav) {
    composable("stats") {
        TvExitBackHandler(app.model)
        StatsScreen(app)
    }
    composable(
        "stats/recap/{period}",
        arguments = listOf(navArgument("period") { type = NavType.StringType }),
    ) { entry ->
        TvExitBackHandler(app.model)
        val period = StatsPeriod.entries.firstOrNull { it.name == entry.arguments?.getString("period") }
            ?: StatsPeriod.Week
        StatsRecapScreen(app, period)
    }
}
