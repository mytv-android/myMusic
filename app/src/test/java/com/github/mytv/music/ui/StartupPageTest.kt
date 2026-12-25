package com.github.mytv.music.ui

import android.content.Intent
import com.github.mytv.music.data.PINNED_TAB_ROUTES
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupPageTest {
    @Test
    fun oldStoredTabRoutesMapToTheSameTabs() {
        TopTab.entries.forEach { tab ->
            val page = StartupPage.byId(tab.route)
            assertEquals("旧设置存的入口路由要认出来", tab, page?.tab)
            assertEquals(tab.route, page?.id)
        }
    }

    @Test
    fun overlayDestinationsHaveNoUnderlyingTab() {
        assertEquals(StartupPage.Player, StartupPage.byId("player"))
        assertEquals(StartupPage.PosterWall, StartupPage.byId("poster_wall"))
        assertTrue(StartupPage.Player.isOverlay)
        assertTrue(StartupPage.PosterWall.isOverlay)
        assertNull(StartupPage.Player.tab)
        assertFalse(StartupPage.Library.isOverlay)
        assertNull(StartupPage.byId("bogus"))
        assertNull(StartupPage.byId(null))
    }

    @Test
    fun visibleTabsDropHiddenOnesButKeepLibrary() {
        assertEquals(TopTab.entries, visibleTopTabs(emptySet()))
        assertEquals(listOf(TopTab.Library), visibleTopTabs(setOf("charts", "playlists", "search")))
        // 「我的」是设置入口，旧设置里隐藏了也照样显示
        assertEquals(TopTab.entries, visibleTopTabs(setOf("library")))
        assertEquals(listOf(TopTab.Library), visibleTopTabs(TopTab.entries.map { it.route }.toSet()))
        assertTrue(TopTab.Library.route in PINNED_TAB_ROUTES)
    }

    @Test
    fun startupTabFallsBackToFirstVisibleEntry() {
        assertEquals(TopTab.Charts, startupTabFor("", emptySet()))
        assertEquals(TopTab.Playlists, startupTabFor("playlists", emptySet()))
        // 榜单被隐藏且没另选（或选中的也被隐藏）：落到第一个可见入口
        assertEquals(TopTab.Playlists, startupTabFor("", setOf("charts")))
        assertEquals(TopTab.Library, startupTabFor("search", setOf("charts", "playlists", "search")))
        // 启动页选的是整页/未知值时底层仍用第一个可见入口
        assertEquals(TopTab.Library, startupTabFor("poster_wall", setOf("charts", "playlists", "search")))
    }

    @Test
    fun launcherEntryIsAnyActionWithoutExplicitLandingTarget() {
        assertTrue(isLauncherEntry(Intent.ACTION_MAIN, hasWidgetTarget = false))
        // 有的电视桌面拉起应用时不给 action 或给自定义 action
        assertTrue(isLauncherEntry(null, hasWidgetTarget = false))
        assertTrue(isLauncherEntry("com.oem.tv.LAUNCH_APP", hasWidgetTarget = false))
        // 小组件、打开文件、分享文件各有落点，不算桌面启动
        assertFalse(isLauncherEntry(Intent.ACTION_MAIN, hasWidgetTarget = true))
        assertFalse(isLauncherEntry(Intent.ACTION_VIEW, hasWidgetTarget = false))
        assertFalse(isLauncherEntry(Intent.ACTION_SEND, hasWidgetTarget = false))
        assertFalse(isLauncherEntry(Intent.ACTION_SEND_MULTIPLE, hasWidgetTarget = false))
    }
}
