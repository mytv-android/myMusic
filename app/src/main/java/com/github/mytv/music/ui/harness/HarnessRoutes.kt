package com.github.mytv.music.ui.harness

import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.github.mytv.music.ui.AppNav

/** myHarness 的路由：对话、模型接入与权限。入口在「我的」、播放页与歌单 / 专辑页。 */
fun NavGraphBuilder.harnessRoutes(app: AppNav) {
    composable("harness") {
        HarnessScreen(
            app = app,
            onOpenModels = { app.navigate("harness/models") },
            onOpenPermissions = { app.navigate("harness/permissions") },
        )
    }
    composable("harness/models") {
        HarnessModelsScreen(
            onBack = app::back,
            onEdit = { id -> app.navigate("harness/model/$id") },
            onOpenPermissions = { app.navigate("harness/permissions") },
            onOpenAi = { app.navigate("settings/ai") },
            onOpenMcp = { app.navigate("harness/mcp") },
        )
    }
    composable("harness/mcp") {
        HarnessMcpScreen(onBack = app::back)
    }
    composable(
        "harness/model/{configId}",
        arguments = listOf(navArgument("configId") { type = NavType.StringType }),
    ) { entry ->
        val id = entry.arguments?.getString("configId").orEmpty()
        HarnessModelEditScreen(
            configId = id.takeIf { it.isNotBlank() && it != "new" },
            onBack = app::back,
        )
    }
    composable("harness/permissions") {
        HarnessPermissionsScreen(onBack = app::back)
    }
}
