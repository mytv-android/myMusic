package com.github.mytv.music.ui

import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.composable
import androidx.navigation.createGraph
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** 导航栏切页签：详见 [switchTab]。起始页是榜单，和默认启动页一致。 */
@RunWith(RobolectricTestRunner::class)
class SwitchTabTest {
    private val nav = NavHostController(RuntimeEnvironment.getApplication()).apply {
        navigatorProvider.addNavigator(ComposeNavigator())
        graph = createGraph(startDestination = "charts") {
            listOf("charts", "search", "playlists", "library", "settings", "settings/search", "collection/{key}").forEach { route ->
                composable(route) {}
            }
        }
    }

    private fun routes() = nav.currentBackStack.value.mapNotNull { it.destination.route }

    @Test
    fun `电视从设置一路移到启动页入口时不会跳回设置`() {
        nav.navigate("settings")
        nav.switchTab("library", phone = false)
        nav.switchTab("playlists", phone = false)
        nav.switchTab("charts", phone = false)
        assertEquals(listOf("charts"), routes())
    }

    @Test
    fun `从设置直接切到启动页`() {
        nav.navigate("settings")
        nav.navigate("settings/search")
        nav.switchTab("charts", phone = false)
        assertEquals(listOf("charts"), routes())
    }

    @Test
    fun `离开设置后原来页签的详情页还在`() {
        nav.switchTab("library", phone = false)
        nav.navigate("collection/a")
        nav.navigate("settings")
        nav.switchTab("playlists", phone = false)
        nav.switchTab("library", phone = false)
        assertEquals(listOf("charts", "library", "collection/{key}"), routes())
    }

    @Test
    fun `手机的设置归在我的里，切回来还停在设置`() {
        nav.switchTab("library", phone = true)
        nav.navigate("settings")
        nav.switchTab("playlists", phone = true)
        nav.switchTab("library", phone = true)
        assertEquals(listOf("charts", "library", "settings"), routes())
    }
}
