package com.mytv.mymusic.ui.theme

import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mytv.mymusic.data.AppSettings
import com.mytv.mymusic.data.INTERFACE_SCALE_DEFAULT
import com.mytv.mymusic.ui.components.scaledWindowDp
import com.mytv.mymusic.ui.toAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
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
    fun `window breakpoints use scaled dp`() {
        assertEquals(600, scaledWindowDp(1200, 200))
        assertEquals(1200, scaledWindowDp(1200, 100))
        assertEquals(2400, scaledWindowDp(1200, 50))
        assertEquals(600, scaledWindowDp(1200, Int.MAX_VALUE))
    }
}
