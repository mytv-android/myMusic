package com.github.mytv.music.ui

import android.app.Application
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.github.mytv.music.data.PlaylistEntity
import com.github.mytv.music.data.PlaylistEntryEntity
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.sync.SyncUiState
import com.github.mytv.music.ui.components.AppWindow
import com.github.mytv.music.ui.components.DeviceKind
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.library.LocalPlaylistScreen
import com.github.mytv.music.ui.theme.Appearance
import com.github.mytv.music.ui.theme.MyMusicTheme
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 歌单内检索：滑到列表中间点搜索，输入框要直接出现在最前面并拿到焦点，不用先滑回顶部。密度 1，1dp 就是 1px。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PinnedSearchTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val songs = List(100) { Song(id = "$it", name = "晴天${100 + it}", artist = "周杰伦", source = "netease") }

    @Test
    fun `platform playlist on a phone`() = check(AppWindow(DeviceKind.Phone, 400, 800), "collection-phone") { Collection() }

    @Test
    @Config(qualifiers = "w1100dp-h800dp-mdpi")
    fun `platform playlist on a tablet`() = check(AppWindow(DeviceKind.Tablet, 1100, 800), "collection-tablet") { Collection() }

    @Test
    fun `local playlist on a phone`() = check(AppWindow(DeviceKind.Phone, 400, 800), "local-phone") { LocalPlaylist() }

    @Test
    @Config(qualifiers = "w1100dp-h800dp-mdpi")
    fun `local playlist on a tablet`() = check(AppWindow(DeviceKind.Tablet, 1100, 800), "local-tablet") { LocalPlaylist() }

    @Test
    @Config(qualifiers = "w960dp-h540dp-mdpi")
    fun `platform playlist on a tv`() = check(AppWindow(DeviceKind.Tv, 960, 540), "collection-tv") { Collection() }

    @Test
    @Config(qualifiers = "w960dp-h540dp-mdpi")
    fun `local playlist on a tv`() = check(AppWindow(DeviceKind.Tv, 960, 540), "local-tv") { LocalPlaylist() }

    /** 检索时头部的操作行收起来了，长按结果出来的多选操作条要跟着搜索框，不能滚到屏幕外。 */
    @Test
    fun `selection bar stays with the field while searching`() {
        listOf<@Composable () -> Unit>({ Collection() }, { LocalPlaylist() }).forEach { content ->
            render(AppWindow(DeviceKind.Phone, 400, 800), content) { page ->
                page.scrollTo(60)
                page.click("歌单内检索")
                page.type("晴天1")
                compose.onNodeWithText("晴天103").performTouchInput { longClick() }
                compose.onNodeWithText("已选 1 首").assertIsDisplayed()
            }
        }
    }

    /** 嵌在“我的”右栏时没有顶栏，搜索框一直摆在列表上方。 */
    @Test
    fun `embedded local playlist keeps the field on screen`() =
        render(AppWindow(DeviceKind.Phone, 400, 800), { LocalPlaylist(embedded = true) }) { page ->
            page.scrollTo(60)
            assertTrue(page.field()!!.boundsInRoot.top < 100f)
            page.type("晴天107")
            page.assertOnlyResult("晴天107")
        }

    private fun check(window: AppWindow, name: String, content: @Composable () -> Unit) = render(window, content) { page ->
        assertNull("没点搜索时不占地方", page.field())
        page.scrollTo(60)
        val before = page.firstSong()
        assertTrue(before.first > "晴天140")

        page.click("歌单内检索")
        val field = page.field()
        assertNotNull("滑到中间点搜索，输入框要直接出现", field)
        assertEquals("打开就能输入", true, field!!.config.getOrNull(SemanticsProperties.Focused))
        page.shot("$name-open")

        page.type("晴天107")
        page.assertOnlyResult("晴天107")
        page.shot("$name-typed")

        // 换个关键词从第一条看起
        page.type("晴天1")
        assertEquals("晴天100", page.firstSong().first)
        page.scrollTo(30)
        page.type("晴天15")
        assertEquals("晴天150", page.firstSong().first)

        page.click("关闭歌单内检索")
        assertNull(page.field())
        assertEquals("关掉检索回到原来滑到的地方", before, page.firstSong())
    }

    @Composable
    private fun Collection() = CollectionScreen(
        state = MusicUiState(),
        collection = CollectionUiState(key = "k", title = "我喜欢的音乐", source = "netease", songs = songs),
        favorites = emptyList(),
        playlists = emptyList(),
        actions = actions,
        onBack = {},
        onOpenPlaybackSettings = {},
    )

    @Composable
    private fun LocalPlaylist(embedded: Boolean = false) = LocalPlaylistScreen(
        playlistId = "p",
        detailFlow = detail,
        state = MusicUiState(),
        sync = SyncUiState(),
        librarySearch = LibrarySearchUiState(),
        favorites = emptyList(),
        playlists = emptyList(),
        actions = actions,
        onBack = {},
        onOpenSync = {},
        embedded = embedded,
    )

    private val detail = flowOf(
        LocalPlaylistDetail(
            playlist = PlaylistEntity("p", "自建歌单", 0L, 0L),
            entries = songs.mapIndexed { i, song -> PlaylistEntryEntity("p", i, song.key, "") },
            songs = songs,
            songByPosition = songs.withIndex().associate { it.index to it.value },
        ),
    )

    /** 页面只在点歌时才用到它背后的 ViewModel，这里不点歌，跳过构造即可。 */
    private val actions = run {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, MusicActions::class.java) as MusicActions
    }

    private fun render(window: AppWindow, content: @Composable () -> Unit, block: (Page) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                CompositionLocalProvider(
                    LocalAppWindow provides window,
                    LocalAppSnackbar provides SnackbarHostState(),
                    LocalResources provides BlankStrings(LocalResources.current),
                ) {
                    MyMusicTheme(Appearance(reduceMotion = true), null) { content() }
                }
            }
            block(Page(activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)))
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private inner class Page(private val view: View) {
        fun field(): SemanticsNode? = compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().firstOrNull()

        /** 屏幕上最靠上的那首歌和它的位置。 */
        fun firstSong(): Pair<String, Float> = songRows().first()

        private fun songRows() = compose.onAllNodes(songTitle, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { it.boundsInRoot.height > 0f }
            .map { it.config[SemanticsProperties.Text].first().text to it.boundsInRoot.top }
            .sortedBy { it.second }

        fun assertOnlyResult(title: String) {
            val rows = songRows()
            assertEquals(listOf(title), rows.map { it.first })
            val gap = rows.single().second - field()!!.boundsInRoot.bottom
            assertTrue("结果要紧跟在搜索框下面，实际隔了 $gap", gap in 0f..60f)
        }

        /** 双栏时左栏也能滚，歌曲列表是最靠右的那个。 */
        fun scrollTo(index: Int) {
            val lists = compose.onAllNodes(hasScrollToIndexAction())
            val nodes = lists.fetchSemanticsNodes()
            lists[nodes.indices.maxBy { nodes[it].boundsInRoot.left }].performScrollToIndex(index)
        }

        fun click(description: String) {
            compose.onNodeWithContentDescription(description).performClick()
        }

        fun type(text: String) {
            compose.onNode(hasSetTextAction()).performTextReplacement(text)
        }

        /** 设了 PINNED_SEARCH_SHOTS 就把画面存下来看。 */
        fun shot(name: String) {
            val dir = System.getenv("PINNED_SEARCH_SHOTS") ?: return
            compose.waitForIdle()
            val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            File(dir).mkdirs()
            File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    /** 单测不打包资源，Material 输入框自带的读屏文案（“输入无效”之类）取不到，给空串。 */
    @Suppress("DEPRECATION")
    private class BlankStrings(base: Resources) : Resources(base.assets, base.displayMetrics, base.configuration) {
        override fun getText(id: Int): CharSequence = try {
            super.getText(id)
        } catch (_: NotFoundException) {
            ""
        }
    }

    private val songTitle = SemanticsMatcher("歌名") { node ->
        SemanticsActions.SetText !in node.config &&
            node.config.getOrNull(SemanticsProperties.Text)?.firstOrNull()?.text.orEmpty().matches(Regex("晴天\\d{3}"))
    }
}
