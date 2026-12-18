package com.github.mytv.music.ui.theme

import com.github.mytv.music.data.AppSettings
import com.github.mytv.music.ui.toAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class FontScaleTest {
    @Test
    fun `all six exact scales round trip through nearest lookup`() {
        assertEquals(6, FontScale.entries.size)
        FontScale.entries.forEach { scale ->
            assertSame(scale, FontScale.of(scale.scale))
        }
    }

    @Test
    fun `values immediately around each midpoint choose the nearest neighbor`() {
        assertSame(FontScale.Small, FontScale.of(0.849f))
        assertSame(FontScale.Medium, FontScale.of(0.851f))
        assertSame(FontScale.Medium, FontScale.of(0.949f))
        assertSame(FontScale.Standard, FontScale.of(0.951f))
        assertSame(FontScale.Standard, FontScale.of(1.074f))
        assertSame(FontScale.Large, FontScale.of(1.076f))
        assertSame(FontScale.Large, FontScale.of(1.224f))
        assertSame(FontScale.Larger, FontScale.of(1.226f))
        assertSame(FontScale.Larger, FontScale.of(1.399f))
        assertSame(FontScale.Largest, FontScale.of(1.401f))
    }

    @Test
    fun `default remains standard and outlying values use the nearest endpoint`() {
        assertSame(FontScale.Standard, Appearance().fontScale)
        assertSame(FontScale.Standard, AppSettings().toAppearance().fontScale)
        assertSame(FontScale.Small, FontScale.of(0f))
        assertSame(FontScale.Largest, FontScale.of(2f))
    }
}
