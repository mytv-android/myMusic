package com.mytv.mymusic.ui.player.stage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Nomand 默认效果（Paper Shaders 0.0.80 的 image-dithering.js）：Bayer 表、cover 取图和量化。
 */
class NomandBackgroundTest {

    private val front = 0xFFF4F4F5.toInt()
    private val back = 0xFF09090B.toInt()

    @Test
    fun bayerWrapsNegativeCells() {
        assertEquals(0, bayer8(0, 0))
        assertEquals(42, bayer8(7, 0))
        assertEquals(42, bayer8(-1, 0))
        assertEquals(15, bayer8(0, 6))
    }

    @Test
    fun coverUvMatchesTheShaderCoverFit() {
        // 正方形封面放在 100×200 的竖屏里：横向只取中间一半，纵向铺满并翻转
        val right = nomandCoverUv(0.5f, 0f, 100f, 200f, imageAspect = 1f)
        assertEquals(0.75f, right.x, 1e-5f)
        val top = nomandCoverUv(0f, -0.5f, 100f, 200f, imageAspect = 1f)
        assertEquals(1f, top.y, 1e-5f)
        val bottom = nomandCoverUv(0f, 0.5f, 100f, 200f, imageAspect = 1f)
        assertEquals(0f, bottom.y, 1e-5f)
    }

    @Test
    fun luminanceQuantizesToFourSteps() {
        fun red(c: Int) = (c shr 16) and 0xFF
        val dark = nomandCellColor(0f, 1f, 1f, 0, front, back, NomandDither.OVERLAY_OPACITY)
        val bright = nomandCellColor(1f, 1f, 1f, 63, front, back, NomandDither.OVERLAY_OPACITY)
        assertTrue(red(bright) > red(dark) + 100)
        // 图像外的格子（frame 0）亮度再高也量化成 0
        val outside = nomandCellColor(1f, 1f, 0f, 63, front, back, NomandDither.OVERLAY_OPACITY)
        assertEquals(red(dark), red(outside))
    }
}
