package com.github.mytv.music.ui.player

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.TvTransportAlign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvDockMetricsTest {
    /** 一行按钮实际占的宽度。 */
    private fun span(metrics: TvDockMetrics, n: Int): Dp = metrics.button * n + metrics.spacing * (n - 1).coerceAtLeast(0)

    @Test
    fun `few buttons keep the standard size`() {
        TvTransportAlign.entries.forEach { align ->
            assertEquals(TvDockMetrics(48.dp, 12.dp), tvDockMetrics(858.dp, 6, align))
        }
    }

    @Test
    fun `twelve buttons fit beside the transport keys`() {
        // 960dp 电视、控制条左右各留边后约 858dp：12 个按 48 + 12 要 708，加传输键 200 放不下
        val metrics = tvDockMetrics(858.dp, 12, TvTransportAlign.Start)
        assertTrue(metrics.spacing < 12.dp)
        assertTrue(span(metrics, 12) + 200.dp + 16.dp <= 858.dp + 0.5.dp)
        assertEquals(48.dp, metrics.button)
    }

    @Test
    fun `centered transport splits buttons and both halves fit`() {
        val width = 858.dp
        val metrics = tvDockMetrics(width, 12, TvTransportAlign.Center)
        val half = (width - 200.dp) / 2 - 16.dp
        assertEquals(6, tvDockCenterSplit(12))
        assertTrue(span(metrics, 6) <= half + 0.5.dp)
        // 单数时右边多一个
        assertEquals(5, tvDockCenterSplit(11))
    }

    @Test
    fun `very narrow rows shrink buttons but never below the minimum`() {
        val metrics = tvDockMetrics(500.dp, 12, TvTransportAlign.Center)
        assertEquals(4.dp, metrics.spacing)
        assertEquals(36.dp, metrics.button)
    }
}
