package com.github.mytv.music.ui.theme

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.data.AppSettings
import com.github.mytv.music.data.INTERFACE_SCALE_DEFAULT
import com.github.mytv.music.ui.toAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class InterfaceScaleTest {
    @Test
    fun `default scale keeps the system density unchanged`() {
        val source = Density(2f, 1.25f)

        assertSame(source, appDensity(source, INTERFACE_SCALE_DEFAULT, FontScale.Standard))
        assertEquals(INTERFACE_SCALE_DEFAULT, AppSettings().interfaceScale)
        assertEquals(INTERFACE_SCALE_DEFAULT, Appearance().interfaceScale)
    }

    @Test
    fun `page scale multiplies dp and sp exactly once`() {
        val source = Density(2f, 1.25f)
        val scaled = appDensity(source, 150, FontScale.Standard)

        assertEquals(3f, scaled.density, 0.0001f)
        assertEquals(1.25f, scaled.fontScale, 0.0001f)
        // 非线性字号换算只随 fontScale 变化；页面比例应只贡献一次 density 倍率。
        assertEquals(with(source) { 16.sp.toPx() } * 1.5f, with(scaled) { 16.sp.toPx() }, 0.0001f)
        with(scaled) {
            assertEquals(48f, 16.dp.toPx(), 0.0001f)
        }
    }

    @Test
    fun `font scale remains an independent multiplier`() {
        val scaled = appDensity(Density(2f, 1.25f), 150, FontScale.Large)

        assertEquals(3f, scaled.density, 0.0001f)
        assertEquals(1.4375f, scaled.fontScale, 0.0001f)
    }

    @Test
    fun `persisted scale is clamped before reaching the theme`() {
        assertEquals(50, AppSettings(interfaceScale = 0).toAppearance().interfaceScale)
        assertEquals(140, AppSettings(interfaceScale = 140).toAppearance().interfaceScale)
        assertEquals(200, AppSettings(interfaceScale = 500).toAppearance().interfaceScale)
    }

    @Test
    fun `density clamps out of range scale values`() {
        val source = Density(2f, 1.25f)

        assertEquals(1f, appDensity(source, 0, FontScale.Standard).density, 0.0001f)
        assertEquals(4f, appDensity(source, 500, FontScale.Standard).density, 0.0001f)
    }

    @Test
    fun `unscaled dp keeps physical size across interface scale`() {
        val source = Density(2f, 1.25f)
        // 码的标称 200dp 在 2x 屏上永远是 400px，不随界面比例 50%–200% 缩放
        for (scale in listOf(0, 50, 80, 100, 150, 200, 500)) {
            val scaled = appDensity(source, scale, FontScale.Standard)
            val physical = with(scaled) { unscaledDp(200.dp, scale).toPx() }
            assertEquals(400f, physical, 0.001f)
        }
        assertEquals(200.dp, unscaledDp(200.dp, 100))
        assertEquals(100.dp, unscaledDp(150.dp, 150))
    }

    @Test
    fun `low ram devices always reduce motion`() {
        val plain = Appearance()
        assertFalse(plain.effectiveFor(lowRam = false).reduceMotion)
        val forced = plain.effectiveFor(lowRam = true)
        assertTrue(forced.reduceMotion)
        assertEquals(plain.copy(reduceMotion = true), forced)

        val other = Appearance(theme = "dark", interfaceScale = 80, reduceMotion = false)
        assertEquals(other.copy(reduceMotion = true), other.effectiveFor(lowRam = true))
        assertEquals(other, other.effectiveFor(lowRam = false))

        val already = Appearance(reduceMotion = true, interfaceScale = 150)
        assertEquals(already, already.effectiveFor(lowRam = true))
    }
}
