package com.github.mytv.music.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performScrollToNode
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.SwipePrefs
import com.github.mytv.music.data.TopList
import com.github.mytv.music.ui.charts.ChartsScreen
import com.github.mytv.music.ui.components.AppWindow
import com.github.mytv.music.ui.components.DeviceKind
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.LocalSongSwipeEnv
import com.github.mytv.music.ui.components.SongSwipeEnv
import com.github.mytv.music.ui.components.SwipeCoordinator
import com.github.mytv.music.ui.theme.Appearance
import com.github.mytv.music.ui.theme.MyMusicTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 榜单页的排布：宽屏上主推榜单铺满一行、更多榜单每行 4 个，左下不留空（#190）。密度 1，1dp 就是 1px。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class, qualifiers = "w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChartsLayoutTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    /** 小米平板 8 横屏扣掉侧栏后，内容区约 1100dp。 */
    @Test
    @Config(qualifiers = "w1100dp-h1400dp-mdpi")
    fun `tablet fills the width with the featured chart and four charts per row`() =
        render(AppWindow(DeviceKind.Tablet, 1180, 1400), "tablet") {
            assertSideBySide(width = 1100f)
            assertRow(from = 5, columns = 4, width = 1100f)
            assertRow(from = 9, columns = 4, width = 1100f)
        }

    /** 榜首歌名折成两行时比右边两行高，右边要跟着撑满，底边仍然对齐。 */
    @Test
    @Config(qualifiers = "w1100dp-h1400dp-mdpi")
    fun `rows stretch to match a taller spotlight`() {
        val title = "很长的歌名".repeat(12)
        render(AppWindow(DeviceKind.Tablet, 1180, 1400), "tablet-tall", firstTitle = title) {
            assertSideBySide(width = 1100f, firstTitle = title)
        }
    }

    /** 展开的折叠屏扣掉侧栏约 760dp。 */
    @Test
    @Config(qualifiers = "w760dp-h1400dp-mdpi")
    fun `unfolded phone also gets four charts per row`() =
        render(AppWindow(DeviceKind.Tablet, 841, 1400), "fold") {
            assertSideBySide(width = 760f)
            assertRow(from = 5, columns = 4, width = 760f)
        }

    @Test
    fun `phone keeps the stacked list and two columns`() =
        render(AppWindow(DeviceKind.Phone, 400, 800), "phone") {
            scrollTo("歌曲 3")
            val rows = (1..3).map { row("歌曲 $it") }
            assertEquals("上下排，左右对齐", 1, rows.map { it.left to it.right }.distinct().size)
            assertTrue(rows[0].bottom <= rows[1].top && rows[1].bottom <= rows[2].top)
            assertRow(from = 5, columns = 2, width = 400f, gutter = 16f)
        }

    private fun assertSideBySide(width: Float, firstTitle: String = "歌曲 1") {
        scrollTo("更多榜单")
        val (first, second, third) = listOf(firstTitle, "歌曲 2", "歌曲 3").map(::row)
        assertEquals("榜首贴左边", 24f, first.left, 1f)
        assertEquals("后面几首铺到右边", width - 24f, second.right, 1f)
        assertTrue("榜首在左、后面几首在右", first.right < second.left)
        assertEquals("两边一样宽", first.width, second.width, 1f)
        assertEquals("顶边对齐", first.top, second.top, 1f)
        assertEquals("底边对齐", first.bottom, third.bottom, 1f)
        val label = compose.onNode(hasText("更多榜单")).fetchSemanticsNode().boundsInRoot
        assertTrue("更多榜单紧接在主推榜单下面", label.top - first.bottom in 0f..90f)
    }

    /** 从第 [from] 个榜单起的一行正好 [columns] 个，从左边铺到右边。 */
    private fun assertRow(from: Int, columns: Int, width: Float, gutter: Float = 24f) {
        scrollTo("榜单 $from")
        val cards = (from until from + columns).map { row("榜单 $it") }
        assertEquals("在同一行", 1, cards.map { it.top }.distinct().size)
        assertEquals(gutter, cards.first().left, 1f)
        assertEquals(width - gutter, cards.last().right, 1f)
    }

    private fun scrollTo(text: String) {
        compose.onAllNodes(hasScrollToIndexAction() and vertical).onFirst().performScrollToNode(hasText(text))
    }

    /** 含这段文字、能点的那一行或那张卡片。 */
    private fun row(text: String): Rect =
        compose.onNode(hasText(text) and SemanticsMatcher.keyIsDefined(SemanticsActions.OnClick) and carousel.not())
            .fetchSemanticsNode().let { Rect(it.positionInRoot, Size(it.size.width.toFloat(), it.size.height.toFloat())) }

    private val vertical = SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)
    private val carousel = SemanticsMatcher("轮播项") { node ->
        generateSequence(node.parent) { it.parent }.any { it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null }
    }

    private fun render(window: AppWindow, name: String, firstTitle: String = "歌曲 1", block: () -> Unit) {
        val charts = ChartsUiState(
            providerId = "netease",
            providerName = "网易云音乐",
            charts = List(20) { TopList(id = "$it", name = "榜单 $it", updateFrequency = "每日更新", source = "netease") },
            featuredSongs = List(3) { Song(id = "$it", name = if (it == 0) firstTitle else "歌曲 ${it + 1}", artist = "歌手", source = "netease") },
        )
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                CompositionLocalProvider(
                    LocalAppWindow provides window,
                    LocalAppSnackbar provides SnackbarHostState(),
                    LocalSongSwipeEnv provides swipe,
                ) {
                    MyMusicTheme(Appearance(reduceMotion = true), null) { ChartsScreen(MusicUiState(), charts, actions) }
                }
            }
            compose.waitForIdle()
            shot(activity, "$name-top")
            block()
            shot(activity, name)
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /** 页面只在点按时才用到它背后的 ViewModel，这里不点，跳过构造即可。 */
    private val actions = run {
        val unsafe = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        unsafe.javaClass.getMethod("allocateInstance", Class::class.java).invoke(unsafe, MusicActions::class.java) as MusicActions
    }

    /** 触摸设备上歌曲行能左右滑，走的是另一套行布局，要一起量。 */
    private val swipe = SongSwipeEnv(
        actions = actions,
        prefs = mutableStateOf(SwipePrefs()),
        favorites = mutableStateOf(emptyMap()),
        downloads = mutableStateOf(emptyMap()),
        screenReader = mutableStateOf(false),
        openAddToPlaylist = {},
        coordinator = SwipeCoordinator(),
    )

    /** 设了 CHARTS_SHOTS 就把画面存下来看。 */
    private fun shot(activity: ComponentActivity, name: String) {
        val dir = System.getenv("CHARTS_SHOTS") ?: return
        compose.waitForIdle()
        val view = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
        val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
        File(dir).mkdirs()
        File(dir, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
