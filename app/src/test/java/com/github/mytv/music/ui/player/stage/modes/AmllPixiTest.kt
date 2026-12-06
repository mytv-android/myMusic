package com.github.mytv.music.ui.player.stage.modes

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

/** AMLL 的 Pixi 背景（pixi-renderer.ts）在 CPU 上的移植。 */
class AmllPixiTest {
    /** 每遍五点核的方差：2 × (0.221461 × 1² + 0.153388 × 2²) × 间隔²。 */
    private fun passVariance(step: Double) = 2 * (0.221461 + 0.153388 * 4) * step * step

    private fun chainVariance(chain: List<IntArray>) = chain.sumOf { (strength, passes) -> passes * passVariance(strength.toDouble() / passes) }

    private fun kernelVariance(kernel: FloatArray, cellDp: Double): Double {
        val radius = kernel.size / 2
        return kernel.indices.sumOf { k -> kernel[k] * ((k - radius) * cellDp).let { it * it } }
    }

    @Test
    fun blurChainFollowsTheShortBorder() {
        assertEquals(5, amllPixiBlurChain(411.0).size)
        assertEquals(6, amllPixiBlurChain(800.0).size)
        assertEquals(7, amllPixiBlurChain(1600.0).size)
    }

    @Test
    fun blurKernelOnTheLatticeMatchesTheChain() {
        // 格子正好 5dp 时没有插值，方差就是各遍方差之和（两头权重低于 1e-5 的格子去掉了，差千分之几）
        for (minBorder in listOf(411.0, 800.0, 1600.0)) {
            val chain = amllPixiBlurChain(minBorder)
            val kernel = amllPixiBlurKernel(chain, 5.0)
            assertEquals(1.0, kernel.sum().toDouble(), 1e-5)
            assertEquals(chainVariance(chain), kernelVariance(kernel, 5.0), chainVariance(chain) * 3e-3)
        }
    }

    @Test
    fun blurKernelOnCoarseCellsKeepsTheSpread() {
        // 手机竖屏 411dp 短边：σ ≈ 85dp；19dp 一格时插值只多出约 1/6 格² 的方差
        val chain = amllPixiBlurChain(411.0)
        val cell = 914.0 / 48
        val kernel = amllPixiBlurKernel(chain, cell)
        val sigma = sqrt(kernelVariance(kernel, cell))
        assertEquals(sqrt(chainVariance(chain)), sigma, 2.0)
        assertTrue("sigma $sigma", sigma in 80.0..92.0)
        // 对称
        for (k in 0 until kernel.size / 2) assertEquals(kernel[k], kernel[kernel.size - 1 - k], 1e-6f)
    }

    @Test
    fun gradeIsSaturateThenDarkenWithoutTheContrastOffset() {
        val gray = floatArrayOf(0.5f, 0.5f, 0.5f, 1f)
        amllPixiGrade(gray, 0)
        // 0.5 → 饱和不变 → ×0.6 = 0.3 → ×1.3 − 0.15/255
        assertEquals(0.3f * 1.3f - 0.15f / 255f, gray[0], 1e-5f)

        val red = floatArrayOf(1f, 0f, 0f, 1f)
        amllPixiGrade(red, 0)
        // 饱和后 (1.8, −0.4, −0.4) 截到 (1, 0, 0)
        assertEquals(0.78f - 0.15f / 255f, red[0], 1e-5f)
        assertEquals(0f, red[1], 1e-6f)
        assertEquals(0f, red[2], 1e-6f)

        // 半透明：去预乘后算、再预乘
        val half = floatArrayOf(0.25f, 0.25f, 0.25f, 0.5f)
        amllPixiGrade(half, 0)
        assertEquals((0.3f * 1.3f - 0.15f / 255f) * 0.5f, half[0], 1e-5f)
        assertEquals(0.5f, half[3], 0f)
    }

    @Test
    fun bulgePullsTowardTheCenterAndLeavesTheRimAlone() {
        val out = DoubleArray(2)
        amllPixiBulge(10.0, 10.0, 10.0, 10.0, 100.0, out)
        assertEquals(10.0, out[0], 1e-9)
        // 半径一半处：0.25 + 0.75 × smoothstep(0.25) = 0.3671875
        amllPixiBulge(60.0, 10.0, 10.0, 10.0, 100.0, out)
        assertEquals(10.0 + 50.0 * 0.3671875, out[0], 1e-9)
        assertEquals(10.0, out[1], 1e-9)
        // 半径以外不动
        amllPixiBulge(200.0, 10.0, 10.0, 10.0, 100.0, out)
        assertEquals(200.0, out[0], 1e-9)
    }

    @Test
    fun spritesArePlacedLikeOnTick() {
        val texture = AmllPixiTexture(FloatArray(4 * 4) { 1f }, 2, seed = 42)
        // 同一颗种子，初始转角一样，都在 0..2π
        val first = AmllPixiGroup(texture)
        val again = AmllPixiGroup(texture)
        for (i in 0 until 4) {
            assertEquals(first.rotation[i], again.rotation[i], 0.0)
            assertTrue(first.rotation[i] in 0.0..(2 * PI))
        }
        // 流动时间 60（1 秒）：三号沿对角线摆到 cos(60 / 1000 × 0.75)，四号抖 cos(60 × 0.006 × 0.75) 点
        val sprites = Array(4) { AmllPixiSprite() }
        amllPixiPlace(AmllPixiGroup(texture).apply { time = 60.0 }, 1000.0, 500.0, sprites)
        assertEquals(1000 * sqrt(2.0), sprites[0].side, 1e-9)
        assertEquals(400.0, sprites[1].x, 1e-9)
        assertEquals(200.0, sprites[1].y, 1e-9)
        assertEquals(800.0, sprites[1].side, 1e-9)
        assertEquals(500 + 250 * cos(0.045), sprites[2].x, 1e-9)
        assertEquals(250 + 250 * cos(0.045), sprites[2].y, 1e-9)
        assertEquals(500 + 25 + cos(60 * 0.006 * 0.75), sprites[3].x, 1e-9)
        assertEquals(250 + 25 + cos(60 * 0.006 * 0.75), sprites[3].y, 1e-9)
        assertEquals(250.0, sprites[3].side, 1e-9)
    }

    @Test
    fun advanceTurnsTheCurrentGroupAtTheTickerRates() {
        val renderer = AmllPixiRenderer(bulgeFlip = false)
        renderer.setCover(AmllPixiTexture(FloatArray(4 * 4) { 1f }, 2, seed = 7), immediate = true)
        val group = renderer.current!!
        val start = group.rotation.copyOf()
        // 1 秒 = 原版 60 个 delta：0.06 / −0.12 / 0.06 / −0.08 弧度，时间走 60
        repeat(30) { renderer.advance(1000.0 / 30, flowing = true) }
        assertEquals(0.06, group.rotation[0] - start[0], 1e-9)
        assertEquals(-0.12, group.rotation[1] - start[1], 1e-9)
        assertEquals(0.06, group.rotation[2] - start[2], 1e-9)
        assertEquals(-0.08, group.rotation[3] - start[3], 1e-9)
        assertEquals(60.0, group.time, 1e-9)
        // 暂停时不转
        renderer.advance(1000.0, flowing = false)
        assertEquals(60.0, group.time, 1e-9)
    }

    @Test
    fun newCoverFadesInOverOneSecondWhileTheOldOneFadesOut() {
        val renderer = AmllPixiRenderer(bulgeFlip = true)
        val a = AmllPixiTexture(FloatArray(4 * 4) { 1f }, 2, seed = 1)
        val b = AmllPixiTexture(FloatArray(4 * 4) { 0.5f }, 2, seed = 2)
        renderer.setCover(a, immediate = true)
        assertTrue(renderer.settled)
        renderer.setCover(b, immediate = false)
        assertTrue(!renderer.settled)
        repeat(29) { renderer.advance(1000.0 / 30, flowing = false) }
        assertTrue(!renderer.settled)
        renderer.advance(1000.0 / 30 + 1, flowing = false)
        assertTrue(renderer.settled)
        // 没有封面：保持现在这张
        renderer.setCover(null, immediate = false)
        assertTrue(renderer.settled)
        assertTrue(!renderer.empty)
    }

    @Test
    fun renderFillsAnOpaqueDarkenedPicture() {
        val renderer = AmllPixiRenderer(bulgeFlip = true)
        // 纯白封面：饱和不变 → ×0.6 → ×1.3 ≈ 0.78，到处一样
        val white = AmllPixiTexture(FloatArray(8 * 8 * 4) { 1f }, 8, seed = 3)
        renderer.setCover(white, immediate = true)
        renderer.prepare(411.0, 914.0)
        val out = IntArray(renderer.outWidth * renderer.outHeight)
        renderer.render(411.0, 914.0, out)
        val expected = ((0.78f - 0.15f / 255f) * 255f + 0.5f).toInt()
        for (argb in out) {
            assertEquals(0xFF, argb ushr 24)
            assertTrue("red ${argb shr 16 and 0xFF}", abs((argb shr 16 and 0xFF) - expected) <= 1)
        }
    }
}
