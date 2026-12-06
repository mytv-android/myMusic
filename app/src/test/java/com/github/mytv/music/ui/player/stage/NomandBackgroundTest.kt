package com.github.mytv.music.ui.player.stage

import com.github.mytv.music.data.NomandBackdropPrefs
import com.github.mytv.music.data.NomandEffect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Nomand（Paper Shaders 0.0.80 的 image-dithering.js）：Bayer 表、cover 取图和量化。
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
    fun bayerTablesMatchTheShader() {
        assertEquals(0, bayerValue(0, 0, 2))
        assertEquals(2, bayerValue(1, 0, 2))
        assertEquals(3, bayerValue(0, 1, 2))
        assertEquals(1, bayerValue(1, 1, 2))
        assertEquals(0, bayerValue(0, 0, 4))
        assertEquals(8, bayerValue(1, 0, 4))
        assertEquals(15, bayerValue(0, 3, 4))
        assertEquals(21, bayerValue(7, 7, 8))
        assertEquals(63, bayerValue(0, 7, 8))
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
    fun everyImageEffectRendersOpaquePixels() {
        val cover = NomandCover(32, 32, IntArray(32 * 32) { i ->
            val x = i % 32
            val y = i / 32
            (0xFF shl 24) or ((x * 8) shl 16) or ((y * 8) shl 8) or 128
        })
        val noisePixels = IntArray(16 * 16) { i ->
            val a = (i * 37 + 11) and 0xFF
            val b = (i * 53 + 7) and 0xFF
            val c = (i * 97 + 3) and 0xFF
            (0xFF shl 24) or (a shl 16) or (b shl 8) or c
        }
        val noise = NomandNoise(noisePixels, 16)
        for (effect in NomandEffect.entries) {
            if (effect == NomandEffect.Dithering) continue
            val out = renderNomandEffect(cover, NomandBackdropPrefs(effect = effect), 64, 96, 1f, noise)
            assertEquals(64 * 96, out.pixels.size)
            assertTrue("$effect 必须是不透明的", out.pixels.all { (it ushr 24) == 0xFF })
            assertTrue("$effect 应该画得出东西", out.pixels.distinct().size > 20)
        }
    }

    @Test
    fun luminanceQuantizesToTheConfiguredSteps() {
        fun red(c: Int) = (c shr 16) and 0xFF
        val dark = nomandCellColor(0f, 1f, 1f, 0, 8, 4, front, back, NomandDither.OVERLAY_OPACITY)
        val bright = nomandCellColor(1f, 1f, 1f, 63, 8, 4, front, back, NomandDither.OVERLAY_OPACITY)
        assertTrue(red(bright) > red(dark) + 100)
        // 图像外的格子（frame 0）亮度再高也量化成 0
        val outside = nomandCellColor(1f, 1f, 0f, 63, 8, 4, front, back, NomandDither.OVERLAY_OPACITY)
        assertEquals(red(dark), red(outside))
        // 色阶越少，同一亮度越容易量化到两档之外
        val oneStep = nomandCellColor(0.74f, 1f, 1f, 0, 8, 1, front, back, NomandDither.OVERLAY_OPACITY)
        val eightSteps = nomandCellColor(0.74f, 1f, 1f, 0, 8, 7, front, back, NomandDither.OVERLAY_OPACITY)
        assertTrue(red(oneStep) != red(eightSteps))
    }
}
