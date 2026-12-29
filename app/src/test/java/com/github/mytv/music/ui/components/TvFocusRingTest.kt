package com.github.mytv.music.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.theme.Appearance
import com.github.mytv.music.ui.theme.LocalTvFocusScheme
import com.github.mytv.music.ui.theme.MyMusicTheme
import com.github.mytv.music.ui.theme.SchemeStyle
import com.github.mytv.music.ui.theme.tvFocusScheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 电视焦点样式：把控件画成位图，按像素看底色换没换、描边画在哪一层。密度 1，1dp 就是 1px。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h300dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvFocusRingTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val row = FocusRequester()
    private val button = FocusRequester()
    private lateinit var normal: ColorScheme
    private lateinit var focused: ColorScheme
    private var iconColor = Color.Unspecified

    @Test
    fun `picture card gets a neutral outline and a gap inside its bounds`() = render(DeviceKind.Tv, { Card() }) { shot ->
        val ring = normal.onSurface.toArgb()
        val gap = normal.surface.toArgb()
        row.requestFocus()
        val image = shot()
        // 卡片占 x 100..300、y 100..180：描边 3dp、缝 2dp，都在卡片里面，外面一个像素都不沾
        assertEquals(page, image.getPixel(200, 98))
        assertEquals(ring, image.getPixel(200, 101))
        assertEquals(gap, image.getPixel(200, 104))
        assertNotEquals(gap, image.getPixel(200, 107))
        assertEquals(ring, image.getPixel(200, 178))
        assertEquals(ring, image.getPixel(101, 140))
    }

    @Test
    fun `focused row inverts as a whole and draws no outline`() = render(DeviceKind.Tv, { RowWithButton() }) { shot ->
        val plate = focused.surface.toArgb()
        assertEquals(page, shot().getPixel(200, 140))
        row.requestFocus()
        val image = shot()
        assertEquals(plate, image.getPixel(200, 101))
        assertEquals(plate, image.getPixel(200, 140))
        assertEquals("里面的图标跟着换成深色", focused.onSurface, iconColor)
        assertEquals(page, image.getPixel(200, 98))
    }

    @Test
    fun `focus on an inner button inverts the button and leaves the row alone`() = render(DeviceKind.Tv, { RowWithButton() }) { shot ->
        val plate = focused.surface.toArgb()
        row.requestFocus()
        shot()
        button.requestFocus()
        val inner = shot()
        assertEquals("行恢复原样，只有按钮像光标", page, inner.getPixel(200, 140))
        // 按钮 48dp，贴着行的右边居中：x 252..300、y 116..164
        assertEquals(plate, inner.getPixel(276, 124))
        // 行只剩一圈淡边：有，但不是实心的描边色
        assertNotEquals(page, inner.getPixel(200, 100))
        assertNotEquals(normal.onSurface.toArgb(), inner.getPixel(200, 100))

        row.requestFocus()
        assertEquals(plate, shot().getPixel(200, 140))
    }

    @Test
    fun `menus inside a focused row keep the page colors`() {
        var menu: ColorScheme? = null
        val content = @Composable {
            TvFocusFill { fill ->
                Box(Modifier.size(200.dp, 80.dp).focusRequester(row).then(fill.paint).clickable {}) {
                    iconColor = LocalContentColor.current
                    OutsideTvFocusFill { menu = MaterialTheme.colorScheme }
                }
            }
        }
        render(DeviceKind.Tv, content) { shot ->
            row.requestFocus()
            shot()
            assertEquals(focused.onSurface, iconColor)
            assertEquals(normal, menu)
        }
    }

    @Test
    fun `phones draw nothing`() {
        render(DeviceKind.Phone, { Card() }) { shot ->
            row.requestFocus()
            assertNotEquals(normal.onSurface.toArgb(), shot().getPixel(200, 101))
        }
        render(DeviceKind.Phone, { RowWithButton() }) { shot ->
            row.requestFocus()
            assertNotEquals(focused.surface.toArgb(), shot().getPixel(200, 140))
        }
    }

    /** 换多少种主题色都要一眼看出焦点在哪、字也看得清；底色又不能是刺眼的纯白。 */
    @Test
    fun `focus plate is readable for any theme color`() {
        val seeds = listOf(0xFF7E57C2, 0xFFE53935, 0xFFFFD600, 0xFF43A047, 0xFF1E88E5, 0xFF9E9E9E, 0xFF000000, 0xFFFFFFFF)
        for (style in SchemeStyle.entries) for (seed in seeds) {
            val scheme = tvFocusScheme(Color(seed), style.palette, 0.0)
            val name = "$style ${seed.toString(16)}"
            assertTrue(name, contrast(scheme.surface, Color(0xFF141218)) > 10f)
            assertTrue(name, scheme.surface.luminance() < 0.9f)
            assertTrue(name, contrast(scheme.onSurface, scheme.surface) > 7f)
            for (color in listOf(scheme.onSurfaceVariant, scheme.primary, scheme.error)) {
                assertTrue(name, contrast(color, scheme.surface) > 3f)
            }
        }
    }

    @Test
    fun `inset keeps rounded rings concentric`() {
        val rounded = Outline.Rounded(RoundRect(Rect(0f, 0f, 100f, 40f), CornerRadius(20f))).inset(4f) as Outline.Rounded
        assertEquals(Rect(4f, 4f, 96f, 36f), rounded.bounds)
        assertEquals(CornerRadius(16f), rounded.roundRect.topLeftCornerRadius)

        // 半径比收进去的还小：变成直角，不能是负数
        val small = Outline.Rounded(RoundRect(Rect(0f, 0f, 100f, 40f), CornerRadius(2f))).inset(4f) as Outline.Rounded
        assertEquals(CornerRadius.Zero, small.roundRect.topLeftCornerRadius)

        // 比框还小的控件收到一条线为止，不会翻过来
        assertEquals(Rect(3f, 3f, 7f, 3f), Outline.Rectangle(Rect(0f, 0f, 10f, 6f)).inset(5f).bounds)

        val path = Path().apply { addRect(Rect(10f, 20f, 110f, 70f)) }
        val generic = Outline.Generic(path).inset(5f).bounds
        assertEquals(15f, generic.left, 0.01f)
        assertEquals(25f, generic.top, 0.01f)
        assertEquals(105f, generic.right, 0.01f)
        assertEquals(65f, generic.bottom, 0.01f)
    }

    private fun contrast(a: Color, b: Color): Float {
        val hi = maxOf(a.luminance(), b.luminance())
        val lo = minOf(a.luminance(), b.luminance())
        return (hi + 0.05f) / (lo + 0.05f)
    }

    private val page get() = normal.primary.toArgb()

    private fun render(kind: DeviceKind, content: @Composable () -> Unit, block: (shot: () -> Bitmap) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                CompositionLocalProvider(LocalAppWindow provides AppWindow(kind, 400, 300)) {
                    MyMusicTheme(Appearance(theme = "dark", reduceMotion = true), null) {
                        val input = LocalInputModeManager.current
                        SideEffect { input.requestInputMode(InputMode.Keyboard) }
                        normal = MaterialTheme.colorScheme
                        focused = LocalTvFocusScheme.current.value
                        Box(Modifier.fillMaxSize().background(normal.primary).padding(start = 100.dp, top = 100.dp)) { content() }
                    }
                }
            }
            compose.waitForIdle()
            block {
                compose.waitForIdle()
                val view = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    /** 封面卡片：自己不反色。都不放大，像素位置好算。 */
    @Composable
    private fun Card() {
        Box(Modifier.size(200.dp, 80.dp).focusRequester(row).tvFocusRing(RectangleShape, scale = 1f).clickable {})
    }

    /** 一行可点的条目，右端有一个自己会反色的按钮。 */
    @Composable
    private fun RowWithButton() {
        TvFocusFill { fill ->
            iconColor = LocalContentColor.current
            Box(
                Modifier
                    .size(200.dp, 80.dp)
                    .focusRequester(row)
                    .tvFocusRing(RectangleShape, scale = 1f)
                    .then(fill.paint)
                    .clickable {},
                contentAlignment = Alignment.CenterEnd,
            ) {
                IconButton(onClick = {}, Modifier.size(48.dp).focusRequester(button).tvFocusRing(CircleShape, scale = 1f)) {}
            }
        }
    }
}
