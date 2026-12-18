package com.github.mytv.music.ui.karaoke

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.player.TransportGroupSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KaraokeControlBarTest {
    private val phoneBase = TransportGroupSize.Phone.copy(sideWidth = 44.dp, pressGrow = 12.dp)

    @Test
    fun wideBarKeepsFullSize() {
        val layout = stageBarLayout(560.dp, TransportGroupSize.Tablet.copy(sideWidth = 64.dp, pressGrow = 14.dp), gap = 24.dp)
        assertFalse(layout.stacked)
        assertEquals(48f, layout.toolButton.value, 0.01f)
        assertEquals(224f, layout.transport.width.value, 0.01f)
        assertEquals(56f, layout.toolHeight.value, 0.01f)
    }

    @Test
    fun standardPhoneShrinksProportionallyOnOneRow() {
        val width = 336.dp
        val layout = stageBarLayout(width, phoneBase, gap = 8.dp)
        assertFalse(layout.stacked)
        assertTrue(layout.toolButton < 48.dp)
        assertTrue(layout.toolButton >= 40.dp)
        assertTrue(layout.transport.width < phoneBase.width)
        assertTrue(layout.toolHeight >= layout.toolButton)
        assertFits(layout, width, 8.dp)
    }

    @Test
    fun ultraNarrowStacksTwoRowsWithoutClippingTools() {
        val width = 240.dp
        val layout = stageBarLayout(width, phoneBase, gap = 8.dp)
        assertTrue(layout.stacked)
        assertTrue(layout.transport.width <= width)
        assertFits(layout, width, 8.dp)
        assertTrue(layout.toolButton >= 24.dp)
        assertTrue(layout.toolButton <= 48.dp)
        // 三项工具都在行内，第三项不会因为前两项固定 48dp 被挤没
        val buttonPx = layout.toolButton.value
        assertTrue(buttonPx * STAGE_TOOL_COUNT + 20f <= width.value + 0.5f)
    }

    @Test
    fun stackedThresholdAvoidsTinySingleRow() {
        val atThreshold = stageBarLayout(300.dp, phoneBase, gap = 8.dp)
        assertTrue(atThreshold.stacked)
        val above = stageBarLayout(310.dp, phoneBase, gap = 8.dp)
        assertFalse(above.stacked)
        assertFits(above, 310.dp, 8.dp)
    }

    private fun assertFits(layout: StageBarLayout, width: Dp, gap: Dp) {
        if (layout.stacked) {
            assertTrue(layout.transport.width.value <= width.value + 0.5f)
            assertTrue(toolBarWidth(layout.toolButton).value <= width.value + 0.5f)
        } else {
            val total = layout.transport.width + gap + toolBarWidth(layout.toolButton)
            assertTrue("total ${total.value} <= ${width.value}", total.value <= width.value + 0.5f)
        }
    }
}
