package com.github.mytv.music.ui.player

import androidx.compose.ui.graphics.Color
import com.materialkolor.ktx.toHct
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 经典背景的封面取样（设计稿 docs/tv-backdrop.html 第 03 节）。 */
class BackdropSampleTest {
    private fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int = (a shl 24) or (r shl 16) or (g shl 8) or b

    @Test
    fun areaAverageUsesEverySourcePixel() {
        // 128px 的棋盘格：隔点抽样会得到纯黑或纯白，面积平均每格都是一半黑一半白
        val size = 128
        val pixels = IntArray(size * size) { i -> if ((i / size + i % size) % 2 == 0) argb(255, 255, 255) else argb(0, 0, 0) }
        val out = areaAverage(pixels, size, SHEET_PX)
        for (v in out) assertEquals(0.5f, v, 1e-4f)
    }

    @Test
    fun areaAverageCountsTranslucentPixelsOverBlack() {
        val pixels = IntArray(4) { argb(255, 0, 0, a = 51) }
        val out = areaAverage(pixels, 2, 1)
        assertEquals(0.2f, out[0], 1e-3f)
        assertEquals(0f, out[1], 1e-6f)
    }

    @Test
    fun areaAverageUpscalesSmallCoversByNearestPixel() {
        val pixels = intArrayOf(argb(255, 0, 0), argb(0, 0, 255), argb(0, 255, 0), argb(255, 255, 255))
        val out = areaAverage(pixels, 2, 4)
        // 左上 2×2 都是红，右下 2×2 都是白
        assertEquals(1f, out[0], 1e-6f)
        assertEquals(0f, out[2], 1e-6f)
        val last = (4 * 4 - 1) * 3
        assertEquals(1f, out[last], 1e-6f)
        assertEquals(1f, out[last + 1], 1e-6f)
    }

    @Test
    fun blurKeepsFlatImagesFlatWithClampedEdges() {
        val side = 16
        val data = FloatArray(side * side * 3) { 0.4f }
        gaussianBlur(data, side, 3, sigma = 3.2f, clampEdges = true)
        for (v in data) assertEquals(0.4f, v, 1e-4f)
    }

    @Test
    fun blurSpreadsABrightTexelIntoAFaintPatch() {
        // 一个亮格（噪点、星点被抽中的样子）模糊后总量不变，峰值降到原来的 1/20 以下
        val side = SHEET_PX
        val data = FloatArray(side * side)
        data[(side / 2) * side + side / 2] = 1f
        gaussianBlur(data, side, 1, sigma = side * 0.05f, clampEdges = false)
        assertEquals(1f, data.sum(), 1e-3f)
        assertTrue("peak ${data.max()}", data.max() < 1f / 20f)
    }

    @Test
    fun highlightsAreSoftenedMonotonicallyAndKeepHue() {
        val dark = floatArrayOf(0.3f, 0.2f, 0.1f)
        softenHighlights(dark)
        assertEquals(0.3f, dark[0], 1e-6f)
        assertEquals(0.2f, dark[1], 1e-6f)

        var previous = 0f
        for (step in 0..20) {
            val v = 0.5f + step * 0.025f
            val gray = floatArrayOf(v, v, v)
            softenHighlights(gray)
            assertTrue("monotonic at $v", gray[0] >= previous - 1e-6f)
            previous = gray[0]
            // 线性亮度封顶 0.5，约 sRGB 0.735
            assertTrue("ceiling at $v: ${gray[0]}", gray[0] <= 0.736f)
        }

        val orange = floatArrayOf(1f, 0.6f, 0.2f)
        val before = Color(orange[0], orange[1], orange[2]).toHct()
        softenHighlights(orange)
        val after = Color(orange[0], orange[1], orange[2]).toHct()
        assertTrue("tone ${before.tone} -> ${after.tone}", after.tone < before.tone)
        assertTrue("hue ${before.hue} -> ${after.hue}", abs(after.hue - before.hue) < 4.0)
    }

    @Test
    fun haloIsAnOpaqueDiscFadingToTransparentCorners() {
        val size = 32
        val pixels = IntArray(size * size) { argb(200, 120, 40) }
        val rgba = haloTexture(pixels, size)
        val center = (HALO_PX / 2 * HALO_PX + HALO_PX / 2) * 4
        assertTrue("center alpha ${rgba[center + 3]}", rgba[center + 3] > 0.9f)
        for (corner in listOf(0, HALO_PX - 1, (HALO_PX - 1) * HALO_PX, HALO_PX * HALO_PX - 1)) {
            assertTrue("corner alpha ${rgba[corner * 4 + 3]}", rgba[corner * 4 + 3] < 0.01f)
        }
        // 预乘：颜色不超过透明度
        for (i in 0 until HALO_PX * HALO_PX) {
            for (c in 0..2) assertTrue(rgba[i * 4 + c] <= rgba[i * 4 + 3] + 1e-4f)
        }
    }

    @Test
    fun regionColorsFollowWhereEachBlobSits() {
        // 左半红、右半蓝：第一团（左上）、第三团（左下）取红，第二团（右中）、第四团（右上）取蓝
        val side = SHEET_PX
        val rgb = FloatArray(side * side * 3)
        for (y in 0 until side) {
            for (x in 0 until side) {
                val i = (y * side + x) * 3
                if (x < side / 2) rgb[i] = 1f else rgb[i + 2] = 1f
            }
        }
        val colors = regionColors(rgb, side)
        assertTrue(colors[0].red > colors[0].blue)
        assertTrue(colors[2].red > colors[2].blue)
        assertTrue(colors[1].blue > colors[1].red)
        assertTrue(colors[3].blue > colors[3].red)
    }

    @Test
    fun missingBlobColorsComeFromTheCoverNotThePlayerScheme() {
        val red = Color(0.85f, 0.2f, 0.2f)
        val gray = Color(0.8f, 0.8f, 0.8f)
        val colors = backdropBlobColors(listOf(red), List(4) { gray })
        assertEquals(4, colors.size)
        assertTrue(colors[0].red > colors[0].green)
        for (i in 1..3) {
            val hct = colors[i].toHct()
            assertTrue("region tone ${hct.tone}", hct.tone <= 56.5)
            assertTrue("region chroma ${hct.chroma}", hct.chroma < 5.0)
        }
    }
}
