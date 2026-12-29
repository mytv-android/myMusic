package com.github.mytv.music.ui.components

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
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
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.theme.Appearance
import com.github.mytv.music.ui.theme.MyMusicTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.TimeUnit

/** 电视焦点框：把控件画成位图，按像素看框在不在、画在哪一层。密度 1，1dp 就是 1px。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w400dp-h300dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TvFocusRingTest {
    private val row = FocusRequester()
    private val button = FocusRequester()
    private val ring = TvFocusColor.toArgb()
    private val gap = TvFocusGapColor.toArgb()

    @Test
    fun `focused control gets a bright ring and a dark gap inside its bounds`() = render(DeviceKind.Tv) { shot ->
        row.requestFocus()
        val image = shot()
        // 行占 x 100..300、y 100..180：框 4dp、缝 2dp，都在控件里面，外面一个像素都不沾
        assertNotEquals(ring, image.getPixel(200, 98))
        assertEquals(ring, image.getPixel(200, 102))
        assertEquals(gap, image.getPixel(200, 105))
        assertNotEquals(gap, image.getPixel(200, 110))
        assertEquals(ring, image.getPixel(200, 177))
        assertEquals(ring, image.getPixel(102, 140))
    }

    @Test
    fun `focus on an inner button leaves only a faint outline on the row`() = render(DeviceKind.Tv) { shot ->
        row.requestFocus()
        shot()
        button.requestFocus()
        val inner = shot()
        assertNotEquals("行不能再像光标", ring, inner.getPixel(200, 102))
        // 按钮 48dp，贴着行的右边居中：y 116..164，圆形最上端在 x 276
        assertEquals(ring, inner.getPixel(276, 118))

        row.requestFocus()
        val back = shot()
        assertEquals(ring, back.getPixel(200, 102))
        assertNotEquals(ring, back.getPixel(276, 118))
    }

    @Test
    fun `phones draw no ring`() = render(DeviceKind.Phone) { shot ->
        row.requestFocus()
        assertNotEquals(ring, shot().getPixel(200, 102))
    }

    @Test
    fun `ring stands out from the gap and from dark containers`() {
        assertTrue(contrast(TvFocusColor, TvFocusGapColor) > 12f)
        assertTrue(contrast(TvFocusColor, Color(0xFF49454F)) > 6f)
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

    private fun render(kind: DeviceKind, block: (shot: () -> Bitmap) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            activity.setContent {
                CompositionLocalProvider(LocalAppWindow provides AppWindow(kind, 400, 300)) {
                    MyMusicTheme(Appearance(reduceMotion = true), null) {
                        val input = LocalInputModeManager.current
                        SideEffect { input.requestInputMode(InputMode.Keyboard) }
                        RowWithButton()
                    }
                }
            }
            settle()
            block {
                settle()
                val view = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0)
                Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            }
        } finally {
            controller.pause().stop().destroy()
        }
    }

    private fun settle() = repeat(20) { shadowOf(Looper.getMainLooper()).idleFor(16, TimeUnit.MILLISECONDS) }

    /** 一行可点的条目，右端有一个自己带框的按钮；都不放大，像素位置好算。 */
    @Composable
    private fun RowWithButton() {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary).padding(start = 100.dp, top = 100.dp)) {
            Box(
                Modifier
                    .size(200.dp, 80.dp)
                    .focusRequester(row)
                    .tvFocusRing(RectangleShape, scale = 1f)
                    .clickable {},
                contentAlignment = Alignment.CenterEnd,
            ) {
                Box(Modifier.size(48.dp).focusRequester(button).tvFocusRing(CircleShape, scale = 1f).clickable {})
            }
        }
    }
}
