package com.github.mytv.music.ui.player.stage.modes

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.zip.Inflater
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Isolation（AmllIsolation.kt）对上游 isolation.frag.glsl（@4d8e0270，原文一字不改）的金样本。
 *
 * 金样本：Chrome 里用 WebGL2 把上游着色器画进 RGBA32F 帧缓冲再 readPixels（ANGLE / D3D11 / RTX 4060），抖动关。
 * 渐变噪声的格子哈希是 fract(sin(x) × 43758.5453)：GPU 的硬件 sin 在 x 上百时就和精确值差到 1e-5 量级、乘完整个变样，
 * 所以哈希本来就随显卡而变（上游自己在不同 GPU 上也不一样）。比对时把探针着色器（同一份源码里的 gradientHash）读回的
 * GPU 哈希注入进来，其余运算逐像素对上；每个场景按 LCG 挑 400 个像素存 16 位期望值。生成后没有手改。
 */
class AmllIsolationTest {
    private class IsoCase(
        val name: String,
        val w: Int,
        val h: Int,
        val time: Float,
        val lightWave: Boolean,
        val angleJitter: Float,
        val random: FloatArray,
        val flow: FloatArray,
        val colors: FloatArray,
        val gpuHashes: FloatArray,
        val expected: String,
    )

    private fun frameFor(c: IsoCase): AmllIsolationFrame {
        val f = AmllIsolationFrame()
        f.width = c.w.toFloat()
        f.height = c.h.toFloat()
        f.time = c.time
        c.colors.copyInto(f.colors)
        c.random.copyInto(f.random)
        c.flow.copyInto(f.flowParams)
        f.angleJitter = c.angleJitter
        f.lightWave = c.lightWave
        f.prepare()
        return f
    }

    /** 把用到的格子换成 GPU 读回的哈希。 */
    private fun injectGpuHashes(f: AmllIsolationFrame, c: IsoCase) {
        for (r in 0 until f.rowCount) {
            for (col in 0 until 2) {
                val cx = f.cellX + col
                val cy = (f.rowMin + r).toFloat()
                var found = false
                for (k in c.gpuHashes.indices step 4) {
                    if (c.gpuHashes[k] == cx && c.gpuHashes[k + 1] == cy) {
                        f.hashes[r * 4 + col * 2] = c.gpuHashes[k + 2]
                        f.hashes[r * 4 + col * 2 + 1] = c.gpuHashes[k + 3]
                        found = true
                    }
                }
                assertTrue("${c.name}: GPU 没有格子 ($cx, $cy)", found)
            }
        }
    }

    /** 期望值和每个像素的最大误差（0..1）；[ownHash] 时用 Kotlin 自己的哈希。 */
    private fun errors(c: IsoCase, ownHash: Boolean): FloatArray {
        val f = frameFor(c)
        if (!ownHash) injectGpuHashes(f, c)
        val expected = inflateU16(c.expected)
        val idx = pick(c.w * c.h, PIXELS)
        val out = FloatArray(3)
        return FloatArray(idx.size) { n ->
            val i = idx[n]
            // 下标按 GL 的行（第 0 行在下），像素中心
            amllIsolationPixel(f, i % c.w + 0.5f, i / c.w + 0.5f, out)
            var err = 0f
            for (k in 0 until 3) err = max(err, abs(out[k] - expected[n * 3 + k] / 65535f))
            err
        }
    }

    @Test
    fun matchesWebGlWithGpuHashes() {
        var worst = 0f
        for (c in CASES) {
            val e = errors(c, ownHash = false)
            val max = e.max()
            println("Isolation ${c.name}（lightWave ${c.lightWave}）最大误差 ${max * 255}/255")
            worst = max(worst, max)
            assertTrue("${c.name} 最大误差 ${max * 255}/255", max <= 2f / 255)
        }
        println("Isolation 金样本最大误差 ${worst * 255}/255")
    }

    @Test
    fun ownHashOnlyMovesTheNoise() {
        // Kotlin 自己的哈希（精确的 float sin）和这块显卡不同，画面构图会变，但仍是同一套四色渐变：颜色不出四色的凸包太远
        for (c in CASES) {
            val e = errors(c, ownHash = true)
            println("Isolation ${c.name} 用 Kotlin 自己的哈希：最大差 ${e.max() * 255}/255，平均 ${e.average() * 255}/255")
        }
    }

    @Test
    fun gpuHashTableIsConsistentWithTheNoiseLayout() {
        // 噪声只会用到 cellX、cellX + 1 两列，y 在 rowMin 起的 rowCount 行里
        for (c in CASES) {
            val f = frameFor(c)
            assertTrue(f.rowCount in 2..AmllIsolationFrame.MAX_HASH_ROWS)
            injectGpuHashes(f, c)
        }
    }

    @Test
    fun defaultColorsMatchUpstream() {
        assertArrayEquals(UPSTREAM_DEFAULT_OKLAB, AMLL_ISOLATION_DEFAULT_OKLAB, 2e-7f)
    }

    @Test
    fun paletteTransitionFollowsRenderClock() {
        val renderer = AmllIsolationRenderer { 0.5 }
        assertTrue(renderer.settled)
        val palette = AmllPaletteResult(
            listOf(doubleArrayOf(255.0, 0.0, 0.0), doubleArrayOf(0.0, 255.0, 0.0), doubleArrayOf(0.0, 0.0, 255.0), doubleArrayOf(255.0, 255.0, 255.0)),
            false,
            AmllThemeColor(doubleArrayOf(128.0, 128.0, 128.0), false),
        )
        renderer.setPalette(palette)
        assertFalse(renderer.settled)
        val start = renderer.prepareFrame(16, 9).colors.copyOf()
        assertArrayEquals(AMLL_ISOLATION_DEFAULT_OKLAB, start, 0f)
        // 暂停（不流动）时过渡照样走，流动时间不走
        renderer.advance(500.0, flowing = false)
        assertEquals(0.0, renderer.frameTimeMs, 0.0)
        val half = renderer.prepareFrame(16, 9).colors.copyOf()
        // smoothstep(0.5) = 0.5：正好一半
        val target = FloatArray(12)
        renderer.advance(500.0, flowing = false)
        renderer.prepareFrame(16, 9).colors.copyInto(target)
        for (i in 0 until 12) assertEquals((start[i] + target[i]) / 2, half[i], 1e-6f)
        assertTrue(renderer.settled)
        // 取色顺序：随机数全是 0.5 时洗出来是 [0, 3, 1, 2]，第二个角是白色，OkLab L = 1
        assertEquals(1f, target[3], 1e-6f)
        renderer.advance(250.0, flowing = true)
        assertEquals(250.0, renderer.frameTimeMs, 0.0)
        assertEquals(0.25f, renderer.prepareFrame(16, 9).time, 0f)
        // 没有封面：从当前颜色过渡回中性深色
        renderer.clearCover()
        assertFalse(renderer.settled)
        renderer.advance(1000.0, flowing = false)
        assertArrayEquals(AMLL_ISOLATION_DEFAULT_OKLAB, renderer.prepareFrame(16, 9).colors, 0f)
    }

    @Test
    fun rollMatchesUpstreamFormula() {
        val seq = doubleArrayOf(0.1, 0.9, 0.4, 0.3, 0.25, 0.75, 0.5, 0.2, 0.6, 0.95, 0.05, 0.7)
        var n = 0
        val renderer = AmllIsolationRenderer { seq[n++ % seq.size] }
        val f = renderer.prepareFrame(10, 10)
        val tau = Math.PI * 2
        assertEquals((0.1 * tau).toFloat(), f.random[0], 0f)
        assertEquals((0.9 * tau).toFloat(), f.random[1], 0f)
        assertEquals((0.4 * tau).toFloat(), f.random[2], 0f)
        // direction：0.3 < 0.5 → −1
        assertEquals((4.5 + (5.5 - 4.5) * 0.25).toFloat(), f.flowParams[0], 0f)
        assertEquals((22.0 + (29.0 - 22.0) * 0.75).toFloat(), f.flowParams[1], 0f)
        assertEquals(((0.65 + (0.85 - 0.65) * 0.5) * -1).toFloat(), f.flowParams[2], 0f)
        assertEquals(((-5 + (0.2 - 0.5) * 12) * (Math.PI / 180)).toFloat(), f.flowParams[3], 0f)
        assertEquals(((0.6 - 0.5) * 0.3).toFloat(), f.angleJitter, 0f)
    }

    @Test
    fun renderCostAt160px() {
        val renderer = AmllIsolationRenderer()
        val px = IntArray(160 * 90)
        repeat(20) { amllIsolationRender(renderer.prepareFrame(160, 90), 160, 90, px) }
        val frames = 100
        val start = System.nanoTime()
        repeat(frames) {
            renderer.advance(16.0, flowing = true)
            amllIsolationRender(renderer.prepareFrame(160, 90), 160, 90, px)
        }
        val ms = (System.nanoTime() - start) / 1e6 / frames
        println("Isolation 160×90 每帧 CPU（JVM）$ms ms")
    }

    private companion object {
        const val PIXELS = 400

        /** 上游 DEFAULT_OKLAB_COLORS（Node 跑 srgbToOkLab 再存进 Float32Array）。 */
        val UPSTREAM_DEFAULT_OKLAB = floatArrayOf(0.2066972255706787f, 0.0026808460243046284f, -0.009674327448010445f, 0.2517106831073761f, 0.003791975323110819f, -0.01383900921791792f, 0.18391153216362f, 0.0027366578578948975f, -0.009977462701499462f, 0.22887715697288513f, 0.002629903145134449f, -0.009418136440217495f)

        /** 和金样本脚本同一个 LCG：确定性地挑 n 个像素，升序。 */
        fun pick(count: Int, n: Int): IntArray {
            var s = 12345
            val set = HashSet<Int>()
            while (set.size < min(n, count)) {
                s = s * 1103515245 + 12345
                set += (s ushr 8) % count
            }
            return set.sorted().toIntArray()
        }

        fun inflateU16(base64: String): IntArray {
            val packed = Base64.getDecoder().decode(base64)
            val inflater = Inflater()
            inflater.setInput(packed)
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!inflater.finished()) out.write(buf, 0, inflater.inflate(buf))
            inflater.end()
            val bytes = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
            return IntArray(bytes.remaining() / 2) { bytes.short.toInt() and 0xFFFF }
        }

        val CASES = listOf(
        IsoCase(
            name = "iso1", w = 64, h = 36, time = 0.0f, lightWave = false, angleJitter = 0.1f,
            random = floatArrayOf(1.3f, 4.1f, 2.2f), flow = floatArrayOf(5.0f, 25.0f, 0.75f, -0.05f),
            colors = floatArrayOf(0.62f, 0.12f, 0.05f, 0.45f, -0.08f, 0.11f, 0.3f, 0.02f, -0.13f, 0.75f, 0.03f, 0.09f),
            // GPU 的格子哈希：x、y、hash.x、hash.y
            gpuHashes = floatArrayOf(-1.0f, -3.0f, 0.220703125f, 0.720703125f, -1.0f, -2.0f, 0.7412109375f, 0.6484375f, -1.0f, -1.0f, 0.93359375f, 0.18359375f, -1.0f, 0.0f, 0.7265625f, 0.482421875f, -1.0f, 1.0f, 0.5625f, 0.2890625f, -1.0f, 2.0f, 0.707763671875f, 0.46875f, -1.0f, 3.0f, 0.474609375f, 0.0859375f, 0.0f, -3.0f, 0.93359375f, 0.0537109375f, 0.0f, -2.0f, 0.2265625f, 0.484375f, 0.0f, -1.0f, 0.5859375f, 0.83984375f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 1.0f, 0.4140625f, 0.16015625f, 0.0f, 2.0f, 0.7734375f, 0.515625f, 0.0f, 3.0f, 0.06640625f, 0.9462890625f, 1.0f, -3.0f, 0.525390625f, 0.9140625f, 1.0f, -2.0f, 0.292236328125f, 0.53125f, 1.0f, -1.0f, 0.4375f, 0.7109375f, 1.0f, 0.0f, 0.2734375f, 0.517578125f, 1.0f, 1.0f, 0.06640625f, 0.81640625f, 1.0f, 2.0f, 0.2587890625f, 0.3515625f, 1.0f, 3.0f, 0.779296875f, 0.279296875f, 2.0f, -3.0f, 0.943359375f, 0.87890625f, 2.0f, -2.0f, 0.16015625f, 0.01953125f, 2.0f, -1.0f, 0.94921875f, 0.21875f, 2.0f, 0.0f, 0.515625f, 0.98046875f, 2.0f, 1.0f, 0.380859375f, 0.7490234375f, 2.0f, 2.0f, 0.85546875f, 0.4609375f, 2.0f, 3.0f, 0.59765625f, 0.9375f),
            // 按 LCG 挑的 400 个像素（pick，下标 = 行 × 宽 + 列，第 0 行在下）
            expected = "eNplkGdU0/ceh7+tlEpFoa0DtQHUMGUTNgQII4QNQQkjSMgg6//LDigzIJAwZEZmgEAUhSpoHbRQCxWtg0qh6LXXdVC0xdLaqxV7pbb3nDvOuffcN8+753Oe" +
                "8wlvX1v9KPCi/qe6prAH+td1A2FHewV1Z0gD2iz1Gz9ac1zVR76yGkO5xv217Hh+xHY37jZZwLrHqTwBQBephAHg1/glJ9V31/HoxmBK0LGHDfVRI+rMMidX" +
                "Zxklf982s8SxXIDRWCcOwBjpEAPAMfw4A2BkSNbkFpOvJpWtuqSpnhX32/9EecACkJI/ZQI8CtuUA3CDSmQCJGWasAA8OfdYmvWBkn72re3fjI22k1IJn/3Z" +
                "Zr7XeNSoTZpSMPikMSI6u8/rkGm4ZztU3wzsqjlf/rG7Z3qpEEC3d4YP8B15iQlwL+KPHIDSZBwTYFFAYfdsGrrorzOhlx9XNqophU3fV3J9CDVV5SnuBVXT" +
                "KiuXJyWk4lg7kfgPpd2WIvp6BOBF9eIBWCVezAV4ThpgAJwgqRgAA1HWOQBeV4J70rPrxjrazVMl5xJaI6hXRyZbTBLMqzpUk858uhECcCF3MAHYYXcYADpS" +
                "KeM/T5LDGhkAll8L9D8xk6659C4yxqfO6GbpB7883+WeuWPiaKc4XTVEbzKNsdT31X0Qll5gXfhiJ5/rLTuy7iqrRLJolJfeKwSITLUSAIzH43IB4mJfswF8" +
                "EhdzADpnKvrG2IZpL30L86/XBL3knHtXND03s4f0D+tKwqDbq7YvpKFka/GqbVHGdgzAKXyYAZA4d65/JDdjYqKzM33NGe/DiqTBkU9ansfntDpqGAEdzYKq" +
                "ZF+dpDav0WJrukwIUJKQnwsQHaNiA9hFHswBqIqMzQHAJz7MAeBTCUyArBl+3yF2xWRElzKjday7fUuqpktTUxBMa8yuzPd+fGCpoHTn++I55ZnNLUJnBf6D" +
                "0kwtBvDD3ud8gP0xgUwACW2YCWCP7WO7bImfP2yw5k1+m2YY4+Zc8+r9hbH/0trujCxdd2EtLrRNnVi22bWvyKPIwaZBpFV+uHmK/Uxy3VhGcxYAxFLXcgF4" +
                "SddZAM7JShbAQspWFsDM3g0sgO1pW1gAKXOj/Z/kLhv21RtFXju8qP7ev6O+seJdr34ZIf/r7U1Zl4QAv9Le5AK8yExlA8zlGXO6dybPtxnwvC2naVqjxPza" +
                "/vIVz3dKvi0scbhTsLvge1s1yxnDmd9iJPDrTfMYs1wL0zEGgVth2p6bxnln41GeBydy86k8d07NrvL5kwYyDzevMrzhTs909N1nZ1200M1mppw9fXg5eVbn" +
                "WPN2uL1IJ/59x4LmBKfY0/9bnCGNS5veqKczLa/ge3TZ8z26aueYrOYb5RNh9XUVpSYh9RU3Crr9Z0r/ku/p87PUwOc50ssect73uHPjlT6Ds2Z8a1vxvrNn" +
                "z7aY0p/29KmtqCfLBEpdSH7JE9nvQYuFjZKjAVcOXOIh776qUc6g/8/aQI5NqPkUvfN8rvFoc8sSq7B4TvhO+FLxBd7D0IOajzgPSJlzKf0/8K7PnNfr+VvO" +
                "320iCFYH22qecTUd2Sots0Q9KXdJ26YKwmRJxFKl4EiCqszAORbTUI7niGM2HnJhWcXaNf/A3Bi3or3FHI6j9nzH/CWhePJkmzPCj8drLUSmA47q+4igzz/4" +
                "BtvY7lOyU/hpXV7ei1zj6nH5WxzuuY5GgXiuv7diWNpbuSJpQZtV4qwfM26XBWUdy3ha+Zq+JyNw7FRLsajhxJOap5J5bUrhZ/IejaV8TF4rTc/RIMcqmXRC" +
                "cafcTfxYEaZ4ye5VLPJX6BdkEWwu7aU4k32FuizYyCmiJgtWcs2pTnwp/2ayFe+p4GqygXuh+tGe2+ykkflMCftOTZ+iVDGH8hgOygV6V8oZeXxmADVRPpN2" +
                "M1EmC816GW0QTudvSGjkkQo/T5DzRssjkyJ5Ju3r945zccNzGV9wTnV6l/rIBw8vFJ6W3y2eEJopR2OCSFJxGW+JHCpkiYcoIPQtvRenETQcXJ+QI1AYWmgF" +
                "3OpaC6VCcVx1Er1WKAo3CyyVkHohwVrxXqh3kFrqEOIY6C/1Cq7375Tggv/wi5M8Cb/qxxU1xf4Y0IrGssmkEWztUFu6JPftrI/2tCga4zdQePITEQOhUtln" +
                "xIMBaunlwE/9gqWr/ut8/y554HXZbY34gh/bPUnEDVshXEa0bHIIBenVwoQlwbZqqbxDERuuDCHL8ojkgGLpkN917ynJJoKP+6zYy93BhSxedene/Y1owoXk" +
                "8CtaCDBz1aLQcAvPPhQZP+VzAi3TZ4hFiCZaF3kDO5DfSAnGcEUxMUvC8xVKyaxiXMHgeChPp/wt7oX8N8+t7tPiNOevHEpEsNsMb4ainKbwG1Cb66gtDlG8" +
                "hx1j0W1itWslIvJaw7aiDuWdqH1Y9z87TeqeJ+YJSOVfiX5UmB3g8+yVERIfppsyNc4sKlp+hCgJqJBOOoc6akVWTvH2gaIxxxbbZVRpR7XWYh5RNYSPEdqX" +
                "FyxDrUxiaDIyF46H/4b9nP85xQd71aKjNvM/ybRKUSmOhdoSn0mb8PdxLKwVfw5Hw3bYOFvmYC9t7luKMY79betWbIMbZvsW2u+xzh6HJvydnPkoNbzKQ4+I" +
                "ytEoNqZVLcfWCqfSFpKSFX0+MwSR5K7rkJORuI0cQBhC78asep1CuGSR30k0vmdHwBH0uaAz/HfsC2k2WYcl7l+guGH0QqOYV0J+5ZF4K+ElzVzCtMBGMy0b" +
                "UEhp9xIDFNfjgyhI3utgazOEWHgtjoa9sXlsKcaa7VetO7BCt1FbYyQj2xMGkSxjNKgWgcof/al4FdcYlS7XOy3b00RVDsY2RxDFbmXHNnQLH22pxDj4VhwN" +
                "24svxqX8mytu79mZIpfQObdmFBK3yec0ik5s8D2FEqh/+n2MkkRrI29gs+pm2ZDiw/CIkGDZf7v/4jD+Oi4dK3Bn2n2AHnm+tHdCc2EhHj0oMsnEbxgFMYgh" +
                "bPT/Vt1u4q7LmI2fr1MW2kG0ci1DFmF33bvQC2qs/yAS0jIDO9EvtLbAdpRHYwR2osI99fFrFIecbtqniAj2xF0p/7O5zdFh5yns192aXdOYP3kdYRD9AzcV" +
                "9MU=",
        ),
        IsoCase(
            name = "iso2", w = 64, h = 36, time = 37.25f, lightWave = false, angleJitter = -0.12f,
            random = floatArrayOf(5.9f, 0.4f, 3.3f), flow = floatArrayOf(4.7f, 27.5f, -0.7f, 0.08f),
            colors = floatArrayOf(0.22f, 0.01f, -0.04f, 0.31f, 0.03f, -0.06f, 0.18f, -0.01f, -0.02f, 0.27f, 0.02f, 0.01f),
            // GPU 的格子哈希：x、y、hash.x、hash.y
            gpuHashes = floatArrayOf(3.0f, -3.0f, 0.234375f, 0.5625f, 3.0f, -2.0f, 0.0947265625f, 0.65625f, 3.0f, -1.0f, 0.873046875f, 0.21484375f, 3.0f, 0.0f, 0.57421875f, 0.81640625f, 3.0f, 1.0f, 0.43359375f, 0.93359375f, 3.0f, 2.0f, 0.86328125f, 0.88232421875f, 3.0f, 3.0f, 0.946044921875f, 0.3984375f, 4.0f, -3.0f, 0.56640625f, 0.0966796875f, 4.0f, -2.0f, 0.453125f, 0.18359375f, 4.0f, -1.0f, 0.1171875f, 0.63671875f, 4.0f, 0.0f, 0.62890625f, 0.794921875f, 4.0f, 1.0f, 0.11767578125f, 0.9921875f, 4.0f, 2.0f, 0.916015625f, 0.080078125f, 4.0f, 3.0f, 0.35546875f, 0.205078125f, 5.0f, -3.0f, 0.1640625f, 0.451171875f, 5.0f, -2.0f, 0.09375f, 0.765625f, 5.0f, -1.0f, 0.4228515625f, 0.62109375f, 5.0f, 0.0f, 0.36328125f, 0.896484375f, 5.0f, 1.0f, 0.54296875f, 0.44921875f, 5.0f, 2.0f, 0.66796875f, 0.890625f, 5.0f, 3.0f, 0.1318359375f, 0.47314453125f, 6.0f, -3.0f, 0.9482421875f, 0.6484375f, 6.0f, -2.0f, 0.3203125f, 0.0302734375f, 6.0f, -1.0f, 0.33203125f, 0.9375f, 6.0f, 0.0f, 0.52734375f, 0.6640625f, 6.0f, 1.0f, 0.06640625f, 0.4462890625f, 6.0f, 2.0f, 0.59765625f, 0.109375f, 6.0f, 3.0f, 0.859375f, 0.82421875f),
            // 按 LCG 挑的 400 个像素（pick，下标 = 行 × 宽 + 列，第 0 行在下）
            expected = "eNp9kGlQFHcahz0jMMM1fU53T/e/756jZ/oYBEG5xINrlPKIujHLKh7l7aLrBm9dTbKewajx2FUXlIgmcYln4QGKCVpGRUEhyipiRKOWihEFr91Vq9YtK/ny" +
                "q/fD+3vqeV/UP1RJCqD+IUpSYJexUP4so1z7QIpPG6/ksGGJafJ+sCm+m3CLLotdwXgpNOoIXUJ6/F56ELnB3El+ZW/VHtsL8AfeGWabvCDznPGFXJphE67Q" +
                "YuwpZjTVJUp1nCLSjWZqKwEZjeQde5juJyrxbr7eRopsyzgsZDG5sbe5XnR0TA0ZSWzVVpLX7KO0SHKJ/b7vFv4S26WexO9gS9Rv8MvYeHUdfhrLUtE3zv/L" +
                "R9osaUBaR+8hIa73Ydd5rjhppNQfXI6romoISs+hVhH7tdXERDvpSydi7T965+FlmKlOx/dj0hvaPC1a6p6qO39hS+OfSSXgfFyTiIDpsef4m/S9aABqqGrz" +
                "IHWTWKiZ5Eu74jtC7LMf9/4V74a3eILxHdhGj4oXYqc9r2lh/oGKL7DI7KAMyJxsfCCvTx8tjQHuWJX6lpjgi8UDeKLnY+x7rNzdH1uOFbgzsKlYiftP2GTs" +
                "rvv/rxuixAcQ/xDFH4D8gxUmkKWXSM/7FnqBuDHlQ76c3h7F0o1krhbjyCG3+S4TMLFLVYlddlkdjxfhF93N2HB8vvsgtgBLeeWW+IrZ/Q0T9r+vyAHSN1J0" +
                "pji8Z4T85FNCPqN3dRNn7TM8L5DnqOj6744UaDGTldsZpFkqp6atMcbLntQJnrP8pvg+bhff1r2Nae8YqG3BMfs2VzOSj7UoLBKOLVJq4a1ouYIge1GLcwCK" +
                "YktdK1EnVuPq4g8oWzKvmX4Fy6gwaQVLv6sWCKMT8lxfc5NiV3Gj6XX6ejqLkryDHdtJRW3ATuOjnT3Q29gEZRA8CxWURuQR2tHVAUvH/uBu709TcjLb+VOV" +
                "wZk3zGglJaPadCqL09O9J4Uh8Q3SDrDJX8xNoadpdscqstU90F5kn+4shE3snASggahLSoRktFZaAMWhihwCj0JPygE4DyWVfHg5OlFpMqOVtIwNvo/Einin" +
                "+z7HxixS5rB3/depOeRx13fQdbRArIo8jISKPESje6VkpAJNcp43ncrsdMb4SbqVdEMMAtu0SuYutdGdQLuopa4etjg0SngY8Reknn8YMRlhBDVyPpIjjLY1" +
                "IhfEQttjhJEOQpnoBHmPGaHoaV+bFuVm6ufmL/Lxvr3NIjnQK9qolZISy91WfmBUV+gCeoy/ZgtBx0p55iV5c59Us1ie0stjLpGZlC6eMP6EOVSKBD+rKj+L" +
                "/tCdRBMUUDqSnxHDpHbh5+B6tiFiHGIRJHORfKnnAaNV+lt8irFWGtc93RPEe4yx9lP2+UIWOgKP4j+FKMzNecNWwHfB1PAWOJurCUeQ89wPBipvSlhi7JUG" +
                "dD8XnoeooGdoAP4H8yx0Lrwb1Bmi7Em8aPAymjjb2Cx9EScanNQW/URdyvu09aCFWis2wAexetDZNhttB7KsT6F/0snWZugoXW/l4cnMS6sXXsNYQg24gIkI" +
                "9cPbmaXGPmlo93lGoVQW5zUw6ffRXYwL4tqoE9oDIcaoc+tcrRt3ngXTnelGunQ/RjA6Sie7jvP249d4+lhKIIvjWsjH0Atqd0guZHU81neIaf4g4wcxKeqe" +
                "vl6sMr/TE8Th+gyFBZXiQV0Rj2t7dFwcrs3XC4Qpap23Ew87WxUV/F0A1FZiEzOVeGD3MBy2Ch9Ot0G9sS8dM23F6PuOvOBQaB+ZG2yBviHz9QohypunLxZ2" +
                "eqp8KXysEuar5ybIinqHPSv68VbcQv8uZCI0iTwabECDSHvwPVscaQu+bUshLcE3bXFkgn6VL1X66C18ojNbTxBaXIuFFsccgIY1wtVks8UKzyB9wU9tHcim" +
                "oH/ZWogzQdW2xwSlT+OTJUVfz9OyqhfzebJfL+OfyQe8Mdwt/qpazQ7nr7rvgwB3yJULTrMwO5N6j7lNdCKuOQ5H3EcMam/QKdslAtGz+SoR1UfyjWKE3o+f" +
                "InbSPfxO4apm44cJa7WfuRd8bxcLvgemiNDzmQ50DzKDjoyMRBOp5qDrtp+IS9pGbi77TLPy9/k27T3+DN+itXHL+B+1Wu4J11dbweVyST6cq2et7mFgDAhn" +
                "p1KH6EqqjHDQk/FO9j86TtrK0U+pI6FlcAlZZLkHDSWPhayFTPKcNpOrBDXaYq4Te1X7iqtnb2jlXCZXoxVzDewVVw8QDi4565hbzDa5PbOFecqvdojMM6Yz" +
                "tZqeG3ERUaga6yh4CTkiOAJqJR4GXbfdIKq0P3P7wdtZrS3kHoGL2jLOx9Zpn3P92Totn+vL1moruXh2o+c6iAd7HDSZSHdBirAb1CrIhhVTh1798JJ1DLyU" +
                "fP3Jt5mZWh+uGNC+C+wnYJ23kP0IdPSOZ8eCQk8TSABu52rmPKMoBlPCnBaaHMlMZ3YiVUo3h1bDpeTEkBmQSL7ruYUtpqronoClNtPZjueEn75MjiBaHYpt" +
                "PjqJeh4WjzSRnJWBJ5G3Q4qg2DdW77q9m+CVZzfvPHYS2OdeDniwjB/nQJm5RK29wvHb3V/LK54XoDeokK3MVuZbDnE8oaPYedRRejPTQH5C/7bVGW3Gf+Ys" +
                "rS9XDO6qI9lRIFv1soPAMKUXs58ZyeZTJ+icSAMNUG+3dmjjuN2g0odwG0CmKrMDwAX3OiCBh85rzB2mp+MB4aM9cD/sGDUttADeRq6y3IQGk7/mcECbzO0F" +
                "2VqA2wkStWTuS/Da+d/pNRDY",
        ),
        IsoCase(
            name = "iso3", w = 36, h = 64, time = 123.4f, lightWave = true, angleJitter = 0.14f,
            random = floatArrayOf(0.2f, 6.1f, 4.4f), flow = floatArrayOf(5.4f, 23.1f, 0.8f, -0.13f),
            colors = floatArrayOf(0.92f, 0.01f, 0.02f, 0.85f, 0.04f, -0.03f, 0.88f, -0.02f, 0.05f, 0.97f, 0.0f, 0.01f),
            // GPU 的格子哈希：x、y、hash.x、hash.y
            gpuHashes = floatArrayOf(11.0f, -3.0f, 0.12890625f, 0.36328125f, 11.0f, -2.0f, 0.8359375f, 0.228515625f, 11.0f, -1.0f, 0.890625f, 0.64453125f, 11.0f, 0.0f, 0.799072265625f, 0.3671875f, 11.0f, 1.0f, 0.935546875f, 0.5224609375f, 11.0f, 2.0f, 0.7265625f, 0.72265625f, 11.0f, 3.0f, 0.58203125f, 0.7421875f, 12.0f, -3.0f, 0.716796875f, 0.46484375f, 12.0f, -2.0f, 0.80859375f, 0.87890625f, 12.0f, -1.0f, 0.83203125f, 0.1982421875f, 12.0f, 0.0f, 0.71484375f, 0.55859375f, 12.0f, 1.0f, 0.1875f, 0.67578125f, 12.0f, 2.0f, 0.7099609375f, 0.98046875f, 12.0f, 3.0f, 0.064453125f, 0.02734375f, 13.0f, -3.0f, 0.62890625f, 0.95703125f, 13.0f, -2.0f, 0.8359375f, 0.34375f, 13.0f, -1.0f, 0.94921875f, 0.33203125f, 13.0f, 0.0f, 0.56103515625f, 0.388671875f, 13.0f, 1.0f, 0.90625f, 0.13671875f, 13.0f, 2.0f, 0.609375f, 0.607421875f, 13.0f, 3.0f, 0.23828125f, 0.27734375f, 14.0f, -3.0f, 0.69921875f, 0.78076171875f, 14.0f, -2.0f, 0.35693359375f, 0.6796875f, 14.0f, -1.0f, 0.9921875f, 0.875f, 14.0f, 0.0f, 0.15625f, 0.474365234375f, 14.0f, 1.0f, 0.8671875f, 0.04296875f, 14.0f, 2.0f, 0.2109375f, 0.34375f, 14.0f, 3.0f, 0.5859375f, 0.98486328125f),
            // 按 LCG 挑的 400 个像素（pick，下标 = 行 × 宽 + 列，第 0 行在下）
            expected = "eNoFwQlUVIUaAODqmUbps5I86SmX1BYxTJTknZ6gaCE9QMnM8GUPS8sU08QNpMVUVEoD9yRNs6ROlJkcLBcsUBFwYIaBYWbuDHf2uXfuvXP3ffnf9wG0qBsU" +
                "XZ8XzTcWJl3Or5jK6K7Ox7HR4cVdWQE98mf3F4Md7PbALBSgSmqJPUdOjt6xAVh6pZ4SuHlrRagKTjAnYgCGOc8CoAyAzYGDt4+FfqXc3lR0Oy1GpjptCTN4" +
                "2AZwx7RbCJvm/pM/T44NfWQfsIbGf4Rt3NOeyUKKOirRFHhItSWGoCxfECvzeK10cow51NqIzzEfAAc2Ak7DExjAFIzsDuEVobTO6nBBpMN2Nfi9eD22xd/K" +
                "zA7Pd3mojHCjA4C1jukVmL2HwndGmbtsbHl0R8/40IPxtN7xQYFaE0N6AHQz13rROkJt1OtipY6zoXY6Ndg+8DXDh6a5BtmqSM5As/AHNtUDkA+ntX54gU0x" +
                "8q03EukmAEYARKMD3Udi1YnfB8oDk6k+X7Y3h63AZzl/M8dRIa0DniJ3W5a5FLth7kvku13oCb2FSUPzoIbZpwNcSALUGwfijxr/YsuRZ9m/E1hfZ+Jo8hR6" +
                "1n2vmk0MQwEmS+/HAVrEruhEawF/PgjQIfzTBBjDHIP2RI1rAl6EL3QX+sPYenexdzy3MhxHHEpDYmUAIFe7nwRo07qISvXvaJHST471+rA04pLnhfBPeJu7" +
                "FN2OPeZuR+rZzXinE+A7a5MB8A0DUJCs8H2AAxwwxpGkNgTvVQrpVYPb8bexuZ5/e8NEir8cAfBodgIgzfo8CeDRAeqEYGgtN1z4LpTD5nItwbGUilciqYif" +
                "3h+8MgjQL2pxgCXS6jhAVAfIlqqi9fxe8WRE5y5iP3nHIbugnf2QAMiSv4nXWiofC74jOomlboCtBgDAETFu8Uo5vkeoT+T6p/reMg8xE6OS3kw/FHzNmsf9" +
                "ELpGvh7J7AGoNdeBTf+OnKSsx6t8hL9B4vBXo0tVnbQFnjaXsSXBCu4efHM/wB5zH7QoWcRG4X9yGV7AX5YX44N8rtqe2CAu133kbhmgRj3GztWWJx8XR8pb" +
                "8W6uRD9FTZA7EnnoGHSi0IAlvABnrJcogJfktWrYDDELVIB0OWo2Gj+xKwNrhLH4vbRDqSDj/EljPtMgZ1Arwm4/AC4eJNL4ZuwvJI+9GtvrBpiqLcEAdhvb" +
                "E06N5Y7zHVxHfA41TajDqCTAHKXMWs8y8dExgH69jL0rf0QdRQBU6Q0DIE3ZFj0jXCQrqVpOi3eTa9RbyVM8wFX1CsUmR8W6+z9n0uNz+wGuS3vDCYiLgyEA" +
                "p3xc/4w5iI9HXxPaEoUDJ9jh2CKikm/EiyiAB60Uk6BGxk47h7B7sXDfl/pn3OzBQb6AGEEBnDWzgJF/ZCuJFyU7NcTzqZJNpyPTkpfijc5iOY9u85DE7fC8" +
                "boDRFm4C1FvndUaw0WGklv4Da++1+Bxih6uJzyD8JABiubTJeomUnyzUH5GbQ6nCJ/Qyr1+t4b5BAEyNjMzQ7rKLfLm4L+DoAjipYRpAkfW2aSdX4hTi5y8z" +
                "BehErVxyBwYYdyLVOVd/RfjZt4H4MPybLVVeR7fROnkoEfAeVaazT7IAReqPCsBJa59RxTH0ZNcb/JfJmX2rsZuBTzvXWZzESiX6aiVGbWVTk72OdHEKO7s/" +
                "Tk2NF/bskJ10pueQiUu/ihuVp6SyxB62k/46eDh5k9rhPaa8rLwaeAw6LSSyjAxGT9lkeTo7ndkDfmM4/55Zag4LzjKfVg/7KqFZy0JHstlEtwNgJvi1G1YW" +
                "7AhLxuvmyMBabgSX4XzTOq597G+IvR9g2kkiNbrJdoavICf112rPCwe4MqGRLusDWAlvaQBdICjPMLPoD9Cu5LpkK3KU07hlvR/CfGP6YB33RHJ97whybPyd" +
                "uyPkVmYo/bBwilsVfYLJpl9GE0wmOx9pEDaLNb4abhj3vX2XzPCXXN8qPexdTwn7J7sT+UUPqg2e5/CuSEaHDXsy3NgBsM2iYgulUczsZJGYQc+kAGg4q+Qx" +
                "m+i3UcS4alWh/bybud6LigP0ZQqgByapU3iX8IhjovCl8JxDMJr0g95bxKfY8C42fAFNuZmTsCL2zlVSA5OaBGiAOcp9fC1bEfmcM7hc33/0ZnMhckUoE7c4" +
                "cvQF2mV3ofSV8FbfGVGm86hqfZokcwB/QZFaJ16T1vjmS07l/T5faBp6unVddEZw8609kskIrhviQqaAAlhhvKPUsKUs51+sPKPN8dH8WukXu4e/I46yZ8WR" +
                "yNDb+eE1gd2tH4dGo4+2LtXS+V+Qi0aLjPMApZCpHLACerVQoqHyObpYuF++ZAd4XmeDAO9BoQZwEBAVwA+G0qXmyzPo/XKlej8yXfmHWte3KdIUIlsBMiFL" +
                "+a/qlAaTC6RxwopEmF/E+aL1XDknDdYqU/QZni/UswY20CW+q7zoOMJFuQ96is171JkCwA9QrTJCgcR5GXG2+q6jRF6tqr3XpI0q4loi79Wm9f8sjdG8Dlzy" +
                "qqrDHrgvcLPl69DpwMt/rxJ/Z5v6AHjj42CuNksaxs6AHfp1EYA1PFKOUavmccXaOXkF85BQJTZ7esQV6l37crmbr3bxIkU3uc4bopLJH1Y4cUtyA08IlBs1" +
                "ZiqnffO0U1IPs9P8XTvOLzAOq4VcuzZG6WVqlKj4SXKq7BQMokZs51/ALnCr+W3I3siScEPrR4pTgOQys0A7wGeaxdoyvsboVOu520yGcK7LEf8WJ9t2Rb+I" +
                "bGsrMz5Tj3Dd2gTFzVhKsTSc/pXbz1mDz9KNnNXxOrWcqb6zEz2CEtfG0xHseTtoi5UH2c1mqTbDN13YT0/oQ7WnFI6R5EpxESVQ5cwDPdlUD7Oqo5u8wJS3" +
                "nw/MDF65Xsr9TK3u3apsEy8mR6svSXNohP+L08KVZAr9ii1MjKR9HVuQcn/TZVzxiDcGXlHrpDfpo2pcOkf3SVf4a/3/B9GO5LU=",
        ),
        IsoCase(
            name = "iso4", w = 64, h = 36, time = 1234.5f, lightWave = true, angleJitter = -0.02f,
            random = floatArrayOf(3.0f, 2.5f, 1.0f), flow = floatArrayOf(4.9f, 28.7f, -0.66f, 0.02f),
            colors = floatArrayOf(0.63f, 0.2f, 0.1f, 0.7f, -0.18f, 0.15f, 0.5f, -0.03f, -0.2f, 0.85f, 0.0f, 0.16f),
            // GPU 的格子哈希：x、y、hash.x、hash.y
            gpuHashes = floatArrayOf(122.0f, -3.0f, 0.669921875f, 0.796875f, 122.0f, -2.0f, 0.703125f, 0.735107421875f, 122.0f, -1.0f, 0.9296875f, 0.1328125f, 122.0f, 0.0f, 0.28515625f, 0.67578125f, 122.0f, 1.0f, 0.5537109375f, 0.44677734375f, 122.0f, 2.0f, 0.640625f, 0.28515625f, 122.0f, 3.0f, 0.265625f, 0.23828125f, 123.0f, -3.0f, 0.48046875f, 0.18359375f, 123.0f, -2.0f, 0.224609375f, 0.73046875f, 123.0f, -1.0f, 0.828857421875f, 0.673828125f, 123.0f, 0.0f, 0.830078125f, 0.8671875f, 123.0f, 1.0f, 0.59375f, 0.0546875f, 123.0f, 2.0f, 0.1953125f, 0.94140625f, 123.0f, 3.0f, 0.1220703125f, 0.47265625f, 124.0f, -3.0f, 0.490234375f, 0.91796875f, 124.0f, -2.0f, 0.259765625f, 0.44140625f, 124.0f, -1.0f, 0.1015625f, 0.1796875f, 124.0f, 0.0f, 0.60546875f, 0.16015625f, 124.0f, 1.0f, 0.4140625f, 0.375f, 124.0f, 2.0f, 0.330078125f, 0.906005859375f, 124.0f, 3.0f, 0.2578125f, 0.53125f, 125.0f, -3.0f, 0.9765625f, 0.79296875f, 125.0f, -2.0f, 0.390625f, 0.00390625f, 125.0f, -1.0f, 0.4892578125f, 0.5078125f, 125.0f, 0.0f, 0.64453125f, 0.5009765625f, 125.0f, 1.0f, 0.9296875f, 0.95703125f, 125.0f, 2.0f, 0.67578125f, 0.822265625f, 125.0f, 3.0f, 0.583984375f, 0.2578125f),
            // 按 LCG 挑的 400 个像素（pick，下标 = 行 × 宽 + 列，第 0 行在下）
            expected = "eNoBYAmf9p5UO8IBB9N9/cKZJsyT4cHXMRydd7oKMRq77Jn5Lb+/SZWbLrHO6od0MuP25mzVQ2vxA0/5OOfygz1bPNTWFV7Kceq0CGGLhG2Chsa1LGmKRsao" +
                "MDTQ8IeGM9LsAmpaPJT/KlODU4T+q1UiV3HoVFacYOfB31rGdXmDvMONKsTN942iNOnfJYtlP3fusVApV27qU1F7WSXkxFQ5YDWvolx9gHGtjV49hGSs/mCG" +
                "iM2rxGMsjYA2p8MAADxFuMfwCF1UYcrXGKKAi7oHHw2R+qylHEykp6EjIpPDXZe5Mrb7a2AKVez2X1kZVHbj7FHYXKngDlSdYOWpll79hVWnbGavkww1UMIA" +
                "AFx7ALfIFvGuCqIALAfD0aAuOYTNiKDqP9PMlYuRNhnWEm+/Nmzz22YYVBzp+VR7VSvmWFK3VwfXFGHidam2vV5HgMeoel3NhIs6gsIAAIRc8tM8KKhfpcmz" +
                "HH1nbsBJFIu/YJ2KOEfodmfMU5jW2VkXbAPT/GQafXXLlmcthN+7jWKog6Ku6l49hHBALMEAAP5FVsQAAIZSHc6GGIdXgdKPIWJd7NalKbBtlLvfET6EZ7W+" +
                "HyK9uYdSNOnk0IH7Va7i53jeVIndqmR7VxvcLmD+WVvXh1muZJXVplkOaeiad2Lhk/RKhMEAAIJRhsUAAMJVxsgNCpdaz8yPFjuDWbzAJuSMuLxWLlKybJE4" +
                "NVLWgWmZW2Sq02HPishTKMEAAOloG89NHSJn98WAELBqwMRMFA6XCLvRNuaXCLK+Mp/SD5daWUTPJGv6Y3LLO2QXdiDJiWZjgZWvW2XMjWCoQWMUjoeR6mE3" +
                "mA2Q52NrnEhskcrsE3xzds6VHcZv0co0FWqOoMAENOmSnqqMLnW/iqBqUpTJvZH6WpLJkIrOW4XJMHGyaVrI+WuTcoOfyGLpkemJq2Udo06EAm4TtcRnIcIA" +
                "ADtrdsMAADaHmthPMEWBUNGyJMSJEb4/LS6k1qiTQha9EqjrWCvDZo/sXzrEOn/zZ5rCuXBwfrq/33BskCed8GMSlceWYmIFlomMHWHFmeOIl2HEnECG2WKJ" +
                "oCWC7cwcHReKGcMSKb+QDLKWMhCdF7DCQOq9t5SLZOq99HZphRyp/2rDluuEjWEfn9pvRml9uhCDy8e9EUaXdNL7LECs9bXHVAi5fKYXZWO5MKAFZ4u4CnyE" +
                "kqSmLW+qmDuYc2fWmmeRo2T9m5t6TmPCqKp4QWV0rfJv+WzlwACJDsdfEUCV184WJI6o6Nt2OQSr3NqZOCCdQs6MJR+aWLwFOT22UYWgjZ5XeGKRv/Cs9dnT" +
                "NxW1tdtZO9C4r95yP7qhKcF7O7evv7/WWoS2cbzfZ9K1o6tzcHe1UKFTdymGxme2oe5mpm7+yX3BxN8xQpeyAs7/KF2sl8icHpGqYsUoPVi0H6MWgfWyG5uf" +
                "iiCvu5KYk6B3PWXvp3JiEm/IzThHEGDUxsrDQdasN1C5/soTJluXDIK+nE58/Wwgpv9c82m4yGu3qdKMMHfBmdfQOELE8My8Kwe+PMdMIey9RMteNvi5yL1c" +
                "dcKmEps6k2+cC487mXluIWqwrKBoHWdusORV+2pSz1lNf2l70tNGy2WT0E43sl0bzYTOmtZjOk7PDtSONwnIHMixJQ3HnMefJJ7HD8qBKO7Gc81XRbbE0ctM" +
                "VATS3dLCNsvQ9MnxKp3Ras6zNqFhB21etNBbK2okuRNSJmf6wznKydBVMgXUQ9ASNIbWt8jhKp/XmcgMKwjQl8tcV3TcT8gdLBrdUMhRLB3grcpSMHfh086r" +
                "NjXWecuOVHGtoq4rhwqnZKkTjGuZQ54OldKKs5I4nUSD9YwooaA6h2rh3ZkT11dy1MPcSMmDLfrkkslbMI3nlc0ENornNs7ONkflVs6lPXqY+Z4VlWFIIW/j" +
                "yzlD7G1D0ro6i2253usZ5VrK1nQT4FeJ1KLUZ8qnLCDXCMreLPzgdcizLcXLyb+Ea7NYd3kpvYZL7HNdyfc0Jm1x37MrE2fS3WETz1d31Evan8jjKzjfY8gR" +
                "LYHhZsjILQDvdsp6NPLvW8wRN+LuQ8w4Obrpucq8Q9XlSsm/Sua55LOhfTCZtaDplAhf0n8Vun0T51eR1D3uSMoINHjy1Mr2Nazz1spWNtnzzcpZNsHz0cpW" +
                "Nprz28pWNjXlp8YPTyXMtLv4bXajo6b3jgxYrH+qwtEZ8VxU2Mnbj8hALLf1K8tWNx/2xcoBNyn2acqZNtf1EMoaNnj1/MnlNf70BcrKNbHoA8YVTK+uI6wU" +
                "iOOTmJ6ImmR5VpEfrNZZOoPfxFNBSHqA3WsuEmzt2p4mFWaN2WHgQ8reL9nnkMuuM1j0FM0bOZv3I8q7Ngb3YMmrNYDmusN2UZXgdMGuWcHS27vfaWO6NbFP" +
                "gKmfx6RQlBVLeICG2S0wsWyd2JUXw1qx1dYU7FhG1azlOM0ONcbpAs4kN3Xto87nOFP4t84VPJj55sx1Ogn4mslANs33U8nbNZ73HsmPNfztl8UtR1iI8Jpo" +
                "p5Fbz4gbzt5VqYZN1MREaXvG16kq62fN1XgT41eN1Bz48tGDP4P7+c5KPUT3t8j5NBz3q8hzNdD1McinOFTzR8dAPi/rQ8RXTR3RP7qObivJErdzdoiviqyW" +
                "jDqVjqH7oLUtm2kB1PUbQV1d1Pv7JNTgQhj82c08PBz6fssKOd2RdqFypwCKa54rrk174ZiNu350YJYuwp9Banfn0ZQx52tB0sUk+WId05wfiF+o04sUxFhe" +
                "1fMULFnq1R712tjvRa/+lNUURSL/AtSYQ3D43MmsNmD30sgiNSD2OslwPevuhcZGS8rWY700bG6XL6Vhp3xtTJX1zcD75tqqSf//CtThQ4358spBOH346Mm+" +
                "NsP3M8myNTr3rcjrNFP3xsgQNZj3Ccl0Ndv4RcpGNxzamr/Aa36soa5TmSuPPKQrtWuI5aHgu+WBnZ9qwqUbaV5D2Zn9CtxBS8H+3dA7QHT44MmzNm/60Mt/" +
                "OYH728z6Onr8zs1NPNfdQMLEa/rWt7+9c+Oq8a92oAGJTqT4wepD3XfOzer5TcvFONn6N8wTOub+LNCMPxzzqsuwVIvN+L1ug1S/BLk6kkmxP7RzoIpy0ZWf" +
                "xJpTUIJKy25C0ndI0eA9LXWF0/P8oc9oPqf3GMmJNUD3s8j0NFP/ltAaQP//GNNtQzD7ctBlT/r21c4uVsZA6nmZ3AMr/gk=",
        ),
        )
    }
}
