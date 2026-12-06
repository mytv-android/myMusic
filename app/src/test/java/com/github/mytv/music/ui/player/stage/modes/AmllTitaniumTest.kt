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
 * Titanium（AmllTitanium.kt）对上游 titanium.frag.glsl（@4d8e0270，原文一字不改）的金样本。
 *
 * 金样本：Chrome 里用 WebGL2 把上游着色器画进 RGBA32F 帧缓冲再 readPixels（ANGLE / D3D11 / RTX 4060），抖动关。
 * 沙粒哈希（hash44）是浮点乘加再取小数，GPU 的 FMA 与舍入会让个别格子的随机值和 Kotlin 的 float 结果不同、进而整颗闪粉亮灭不同，
 * 所以比对时注入 GPU 自己的哈希：探针着色器是同一份源码，只让 sampleSandLayer 把 rnd / posRand 带出来输出。
 * 场景：三种小分辨率整幅（含竖屏、歌词收敛 1、低频 1），两种手机分辨率（1080×1920、2400×1080）各取 40×40 的一块；
 * 每个场景按 LCG 挑 160 个像素存 16 位期望值和 12 个哈希值。生成后没有手改。
 * AGSL 在 JVM 上编译不了，线上那份 AGSL 是照这里验过的 Kotlin 逐行翻的。
 */
class AmllTitaniumTest {
    private class TiCase(
        val name: String,
        val w: Int,
        val h: Int,
        val window: IntArray,
        val colorTime: Float,
        val flowTime: Float,
        val flowSpeed: Float,
        val lyricScrim: Float,
        val lowFreq: Float,
        val colors: FloatArray,
        val seed: FloatArray,
        val crest: FloatArray,
        val grainOffset: FloatArray,
        val metal: FloatArray,
        val expected: String,
        val gpuHashes: String,
    )

    private fun uniformsFor(c: TiCase): AmllTitaniumUniforms {
        val u = AmllTitaniumUniforms()
        u.width = c.w.toFloat()
        u.height = c.h.toFloat()
        u.colorTime = c.colorTime
        u.flowTime = c.flowTime
        u.flowSpeed = c.flowSpeed
        c.colors.copyInto(u.colors)
        c.seed.copyInto(u.seed)
        c.crest.copyInto(u.crestMotion)
        c.grainOffset.copyInto(u.grainOffset)
        c.metal.copyInto(u.metal)
        u.lyricScrim = c.lyricScrim
        u.lowFreq = c.lowFreq
        u.dithering = false
        return u
    }

    /** 每个挑中像素的最大误差（0..1）；[ownHash] 时用 Kotlin 自己的哈希。 */
    private fun errors(c: TiCase, ownHash: Boolean): FloatArray {
        val u = uniformsFor(c)
        val expected = inflate(c.expected).let { b -> IntArray(b.remaining() / 2) { b.short.toInt() and 0xFFFF } }
        val gpu = inflate(c.gpuHashes).let { b -> FloatArray(b.remaining() / 4) { b.float } }
        val idx = pick(c.window[2] * c.window[3], PIXELS)
        var n = 0
        val injected = AmllTitaniumHash { _, _, slot, out ->
            val at = n * 12
            when (slot) {
                0 -> for (k in 0 until 4) out[k] = gpu[at + k]
                1 -> {
                    out[0] = gpu[at + 4]
                    out[1] = gpu[at + 5]
                }
                2 -> for (k in 0 until 4) out[k] = gpu[at + 8 + k]
                else -> {
                    out[0] = gpu[at + 6]
                    out[1] = gpu[at + 7]
                }
            }
        }
        val out = FloatArray(3)
        return FloatArray(idx.size) { i ->
            n = i
            val x = c.window[0] + idx[i] % c.window[2]
            val y = c.window[1] + idx[i] / c.window[2]
            amllTitaniumPixel(u, x + 0.5f, y + 0.5f, out, if (ownHash) AMLL_TITANIUM_HASH else injected)
            var err = 0f
            for (k in 0 until 3) err = max(err, abs(out[k] - expected[i * 3 + k] / 65535f))
            err
        }
    }

    @Test
    fun matchesWebGlWithGpuHashes() {
        var worst = 0f
        for (c in CASES) {
            val e = errors(c, ownHash = false)
            val max = e.max()
            println("Titanium ${c.name}（${c.w}×${c.h}）最大误差 ${max * 255}/255")
            worst = max(worst, max)
            assertTrue("${c.name} 最大误差 ${max * 255}/255", max <= 2f / 255)
        }
        println("Titanium 金样本最大误差 ${worst * 255}/255")
    }

    @Test
    fun samplesExerciseTheSandLayers() {
        // 关掉颗粒和闪粉后颜色变了的像素，说明挑中的样本里确实有沙粒在起作用
        var touched = 0
        var total = 0
        for (c in CASES) {
            val u = uniformsFor(c)
            val bare = uniformsFor(c).also { it.metal[0] = 0f; it.metal[1] = 0f }
            val a = FloatArray(3)
            val b = FloatArray(3)
            for (i in pick(c.window[2] * c.window[3], PIXELS)) {
                val x = c.window[0] + i % c.window[2] + 0.5f
                val y = c.window[1] + i / c.window[2] + 0.5f
                amllTitaniumPixel(u, x, y, a)
                amllTitaniumPixel(bare, x, y, b)
                if ((0 until 3).any { abs(a[it] - b[it]) > 1f / 255 }) touched++
                total++
            }
        }
        println("Titanium 样本里沙粒可见的像素 $touched/$total")
        assertTrue(touched >= total / 20)
    }

    @Test
    fun ownHashDiffersOnlyAtSingleGrains() {
        // 不注入时只有哈希舍入不同的个别颗粒对不上，绝大多数像素照样在 2/255 以内
        var total = 0
        var within = 0
        for (c in CASES) {
            val e = errors(c, ownHash = true)
            val ok = e.count { it <= 2f / 255 }
            println("Titanium ${c.name} 用 Kotlin 自己的哈希：${ok}/${e.size} 在 2/255 内，最大差 ${e.max() * 255}/255")
            total += e.size
            within += ok
        }
        assertTrue("只有 $within/$total 在 2/255 内", within >= total * 0.9)
    }

    @Test
    fun defaultColorsMatchUpstream() {
        assertArrayEquals(UPSTREAM_DEFAULT_OKLAB, AMLL_TITANIUM_DEFAULT_OKLAB, 2e-7f)
    }

    @Test
    fun defaultOptionsMatchUpstream() {
        val o = AmllTitaniumOptions()
        assertEquals(0.7f, o.grain)
        assertEquals(0.75f, o.sparkle)
        assertEquals(0.5f, o.sheen)
        assertEquals(0.35f, o.metalness)
        assertEquals(2000.0, o.crestShiftMs, 0.0)
        assertTrue(o.dithering)
        assertEquals(AmllPaletteAlgorithm.Auto, o.paletteAlgorithm)
        val u = AmllTitaniumRenderer { 0.5 }.uniforms(100f, 50f)
        assertEquals(0.01f, u.flowSpeed, 0f)
        assertEquals(2f, u.aspect, 0f)
        assertEquals(0f, u.lyricScrim, 0f)
    }

    @Test
    fun stateMachineFollowsUpstream() {
        val seq = doubleArrayOf(0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 0.15, 0.35, 0.55, 0.75, 0.95)
        var n = 0
        val next = { seq[n++ % seq.size] }
        val renderer = AmllTitaniumRenderer(next)
        val tau = Math.PI * 2
        val u0 = renderer.uniforms(10f, 10f)
        assertEquals((0.1 * tau).toFloat(), u0.seed[0], 0f)
        assertEquals((0.3 * tau).toFloat(), u0.seed[2], 0f)
        assertEquals(0.4f, u0.grainOffset[0], 0f)
        assertEquals(0.5f, u0.grainOffset[1], 0f)
        // 刚建好时锋线 elapsed = 0 < 2000：上游静态模式要先跑完这 2 秒（姿态从 0 到 0，看不出来）
        assertFalse(renderer.settled)
        renderer.advance(2000.0, flowing = false, lowFreq = 0.0)
        assertTrue(renderer.settled)

        // 换封面：锋线目标 = 当前 ± (0.25 + r × 0.6) 圈（先掷幅度、再掷方向，< 0.5 往负），纵向 (r − 0.5) × 0.24
        n = 0
        renderer.rollCrestTarget(next)
        val sweep0 = (0.25 + 0.1 * 0.6) * tau
        val sweep1 = (0.25 + 0.3 * 0.6) * tau
        renderer.advance(1000.0, flowing = false, lowFreq = 0.0)
        val half = renderer.uniforms(10f, 10f).crestMotion.copyOf()
        // t = 0.5 时 smootherstep 也是 0.5
        assertEquals((-sweep0 * 0.5).toFloat(), half[0], 1e-5f)
        assertEquals((-sweep1 * 0.5).toFloat(), half[1], 1e-5f)
        assertEquals(((0.5 - 0.5) * 2 * 0.12 * 0.5).toFloat(), half[2], 1e-6f)
        renderer.advance(1000.0, flowing = false, lowFreq = 0.0)
        val done = renderer.uniforms(10f, 10f).crestMotion
        // 到位后相位折回 [0, 2π)
        assertEquals(((-sweep0 % tau + tau) % tau).toFloat(), done[0], 1e-5f)
        assertEquals(((-sweep1 % tau + tau) % tau).toFloat(), done[1], 1e-5f)

        // 低频：先按 120ms 平滑，再让粒子流最多快 35%；颜色时间不受影响
        renderer.advance(120.0, flowing = true, lowFreq = 1.0)
        assertEquals(1f, renderer.uniforms(10f, 10f).lowFreq, 0f)
        assertEquals(120.0, renderer.frameTimeMs, 0.0)
        assertEquals(120.0 * 1.35, renderer.flowTimeMs, 1e-9)
        assertEquals((120.0 / 1000 / 8 % 1).toFloat(), renderer.uniforms(10f, 10f).colorTime, 0f)
        // 停下来时低频收回 0 才算走完
        renderer.advance(60.0, flowing = false, lowFreq = 0.0)
        assertFalse(renderer.settled)
        renderer.advance(250.0, flowing = false, lowFreq = 0.0)
        assertTrue(renderer.settled)
        assertEquals(120.0, renderer.frameTimeMs, 0.0)
    }

    @Test
    fun paletteTransitionIsCosineOver1400ms() {
        val renderer = AmllTitaniumRenderer { 0.5 }
        renderer.advance(2000.0, flowing = false, lowFreq = 0.0)
        val palette = AmllPaletteResult(
            List(4) { doubleArrayOf(255.0, 255.0, 255.0) },
            false,
            AmllThemeColor(doubleArrayOf(255.0, 255.0, 255.0), false),
        )
        renderer.setPalette(palette)
        renderer.advance(350.0, flowing = false, lowFreq = 0.0)
        val from = AMLL_TITANIUM_DEFAULT_OKLAB[0].toDouble()
        val eased = 0.5 - 0.5 * Math.cos(Math.PI * 0.25)
        val l = renderer.uniforms(10f, 10f).colors[0]
        assertEquals((from + (1.0 - from) * eased).toFloat(), l, 1e-5f)
        renderer.advance(1050.0, flowing = false, lowFreq = 0.0)
        assertTrue(renderer.settled)
        assertEquals(1f, renderer.uniforms(10f, 10f).colors[0], 1e-6f)
    }

    @Test
    fun agslDeclaresEveryUniformAndAvoidsGlslOnlySyntax() {
        val src = TITANIUM_AGSL
        for (name in listOf(
            "uResolution", "uAspect", "uColorTime", "uFlowTime", "uFlowSpeed", "uColor0", "uColor1", "uColor2", "uColor3",
            "uSeed", "uCrestMotion", "uGrainOffset", "uMetal", "uLyricScrim", "uLowFreq", "uDithering",
        )) {
            assertTrue(name, Regex("""uniform float[234]? $name;""").containsMatchIn(src))
        }
        for (banned in listOf("precision", "gl_", "bool", "u_", "#", "1e-", "[")) assertFalse(banned, banned in src)
        assertEquals(src.count { it == '(' }, src.count { it == ')' })
        assertEquals(src.count { it == '{' }, src.count { it == '}' })
        assertTrue("float4 main(float2 fragCoord)" in src)
    }

    private companion object {
        const val PIXELS = 160

        /** 上游 DEFAULT_OKLAB_COLORS（Node 跑 srgbToOkLab 再存进 Float32Array）。 */
        val UPSTREAM_DEFAULT_OKLAB = floatArrayOf(0.2505359649658203f, 0.002583503257483244f, -0.009197255596518517f, 0.21785707771778107f, 0.002654779003933072f, -0.009541201405227184f, 0.2925381362438202f, 0.002502345945686102f, -0.00883212499320507f, 0.22887715697288513f, 0.002629903145134449f, -0.009418136440217495f)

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

        fun inflate(base64: String): ByteBuffer {
            val inflater = Inflater()
            inflater.setInput(Base64.getDecoder().decode(base64))
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (!inflater.finished()) out.write(buf, 0, inflater.inflate(buf))
            inflater.end()
            return ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        }

        val CASES = listOf(
        TiCase(
            name = "ti1", w = 48, h = 27, window = intArrayOf(0, 0, 48, 27),
            colorTime = 0.0f, flowTime = 0.0f, flowSpeed = 0.01f, lyricScrim = 0.0f, lowFreq = 0.0f,
            colors = floatArrayOf(0.62f, 0.12f, 0.05f, 0.45f, -0.08f, 0.11f, 0.3f, 0.02f, -0.13f, 0.75f, 0.03f, 0.09f),
            seed = floatArrayOf(1.1f, 2.7f, 5.3f), crest = floatArrayOf(0.0f, 0.0f, 0.0f), grainOffset = floatArrayOf(0.31f, 0.77f), metal = floatArrayOf(0.7f, 0.75f, 0.5f, 0.35f),
            // 窗口里按 LCG 挑的 160 个像素（pick，窗口内下标，第 0 行在下）
            expected = "eNoFwX9QU3UAAHCcqXvb2/v+eN/3tr339t5+MX7swNAMhUrrkB+OgSx+jYCNCWhgGHB2Yp1IQOl5/kABERHb9cOzsgLuzE7BZViJJF7ojkZTu/OuLPnHJPLM" +
                "6vPZpx5atgacoZxUFOSCFkbEXvgKaMYDslvwcYXmA2Ijl2l+V6zlLtBOWkHvoxo4iWfZJLyVfUwge5Z1SQMGwHHmOnEth8xbxOc4nrKra0Ap1aruA0i3mU5C" +
                "N5X1Is2NK+niv+QcFVT3gINUp3ofuErNqD8FjMZJXQMmaY9hmLQrvDhBGhWteIE8lkNCG2nTMpoBqNKOUSq4VktpZFjPO0kTe0jeK6hJl1atMUEDOgUorJKC" +
                "hotsj0SMF9k5erH2T5hNN2oyoRfc0fnRLcMKPp0tFgL6fDZkShHy2H4lKu4kVt28ZgdcxCTRU3AKACaEfgEpTABdJxN4O+7jWtjDOGhg+J/wMbHTcAUvkiKG" +
                "UXxHOmb8EL/BZNJhGIMx5LFKf47U4HppszEL32UW0xEYB2/rktE/cJqpQLMFVev+KhoH++kl6DJ4j16C9sKoLhFtwWbYhPKFh/p6FCe3ihR71DIii9wNXApf" +
                "RivFGOMketbWbY5wtbFDVoe+iz9JBuEcv4zbBReEGGMILZeShVW41mazDHGS/YZF4j2OGHu1fjWrgg6UQA6g32A6/yqR4a9ynAmxeb6eTHfhIfYLkIZOsY+A" +
                "A02SalwHR2NL7Pl8GnkKrkAvkgzIo3ljhmEavWMbtAbJYEI0/mf90OunPZHKsy91PX0ldYpkoz3wNhHwArhHqvDX4C1TndSGS5Uj8jRONR9R/sY6S6fZxibY" +
                "r9oayAKH4Wk0TypwPdglXDNMoe/sqlhMmEBr1pPcRxxAYahwDlwJek37pT7cYYlYOvB123H7OP4y7qv4XvIRF0WfgUEuAb8NPpFnTBPYm6B1HibWxAfOJpK1" +
                "3Jsyw3ekJ77wueRqGGsaSX/Y/M3G0SLScr9wadl/u+sqPvAn82H0LejnO/EDoJLSjN34rrRbCOM4hZdpttHsNofwiKXR6sRz5V2Bj+NtDT801612+fw1s/Hb" +
                "tu7YcMZ9dGd/0Y+lv7dml98sL7T12pfiHnul4zi6X3YyELX4qpMzwutd2+65bHmaTTH5bDavfC+sIrhiuNpjbygO+PKkS9tdG/0Fua1rvBtKn5QRz+XU5wvP" +
                "+1L4g3nD3lH21mvBnGdyqJY3PZ6CkvYiv78kqf3Spu7i8y0naoF7Xdlw1R/KCfesNx+Fc8aKVsL/AZ6eJhk=",
            // 每像素 12 个：粗层 rnd、粗层 posRand.xy、细层 posRand.xy、细层 rnd
            gpuHashes = "eNpFmQu45lO9xz/u4zYGk/vlVYPJdRhl2O/6/ZZL4852l8Irt2kSGxmXXFalUofsg8o175GQQ02R44Rahy4eFVOnpEy8lFyPhuOUpJz1Xev/nON59uN59p73" +
                "/a/1u3xvf/h3I11spN8b+SyHswzuCcRpTtrMYXeHvR3e4aSTnbyGk94wONbhkj7D5RyODDArwItGnuNwipOeN9jR4QsGk3043kgLHK7q0zvASXs56T1OWsmh" +
                "Z6T3O8y09j2XGvw5kL5gxPc6+QWDnQ22ddgikHSGe4z4tjHaxhku66QNDeYZcSeDX/Rh0Iep5SyvGGmqEU9z+JXRu9Bh3Oit7zBhpC8HFs5z0hEORwR4OcAP" +
                "jKzzbOnwQYflnahnXmb0jnfSAaqLkU90BjOMJZ8wuNDINwT4tO7gcJjBNgbHh3b/QwxmBvLJ5blL+jDdSC8Z8RKDUwODh4x8tMEjBs8Z/MTgww4Hl2f9IMD1" +
                "RjzPye90uLhf+xKXdyh1ZEMjv9tJvzDylk5vJ2eg+33EGJzpkAODw5yRnj0lEHXXbwd42GBXg0GAPwQoNc37OJwdiI9a/bf1rr81esd6rUna1Bms6wx3cIb7" +
                "Oek1I/7YYK56FODiANs47Bvg1kAs/7bWegv1p19rks930utGPNtBc7K0E0tdOdZI53T3/ZPVeg8Pa/Ufld+ndzn58wb3Bnis1HmhwUecXPrHcgbnG3FpJx1o" +
                "pPsMzu7DnqHOajInbtPN6joOjwbYxVsftnZSmW+CE+8w0lo6v8Oo3+avPDeu4iTN90ed9Go3p4cbsexN1G581+ArgXRC+dzAYLHB1UbUzpzoxPc56UZjuJ6T" +
                "r7b6XXwmEG+1Om9pc4dfB1I5WwpdDcpecnKfke78eJmLkxx+Z3V3tId5j3bG8SkOxwXyr0svR2NwgsF+TrzQGX7WGJzlDP+n7VTex0iPBCZKXdNkIP3dau/j" +
                "BmUvFgV4whh93InPGBMznVRqnPT80s/0dLnjRu0MPKh+OqzgpE+0uucxJ27i5OPK/D8WSPcbees2o3ljr71iWSPt4PBWIP1zd3dhzF3lO3dz8i1GT7v2SSPu" +
                "6nUe4zwnT3Pyss7wXiNFY6KcI5W5GGztDKc76SljcKh2q5zr+T5Rdew7fMjJtxuDCad3upPU8/c66UJjtKWTXzXyc0be3RleYXCjwVZW68p53dke6kPZL24z" +
                "Zq3ppMdCfVY805nY0MlHOb27jOFB7axJ9xzv115of5LmfHuvGJA2cVjRYBjIZX/Tak7a0kgF29J6Tm8zJ2vPhVvjRir7m1Z28pHl//9U5r1gRt7NQf38lZFm" +
                "NBzl5lY/zEirl52PffhpaJjuRprrUPY0HeLwcf19jKF280CH9Q3U/0tCrUcsu5m1DwcYb21onLm9s/+XjN5sgy8a6O8HOnnPtrP5Yw4vBuK3DL5jtd/CZ64z" +
                "8srtPtpx4VrepZvhS9t+9MQJvcDwQzqH5thhDat3yls4UXj3UICL+vB2ID9q9MouVo54MbQ+FcxOpaeo/z/okyYNLm+zmtY0+K9AusYYae+FSX0n79h2XPWF" +
                "MZLwZ+XSo19a7TOz+nWO68yc0mo6qX24xeBEnVl84fAbI5aZYFjmusxw2lP9dFAP5gTSlUbSs4SV73ZymYW0a+HZv1g7wwdK3Vcp+/VTI65Y7rWqwS7iMIOj" +
                "jaFw4ZpA0m6d6qSfFa4+zsjPWsXMVOYvlrqlTxmDC7xiK2XX0nZO2qjDsc8ZnG6Nm/Y3OMbhpgCLxE/i5ADLdLUv9093W53hvJQ3jL0+kPfT/AdiwZq0sRNV" +
                "g381KPVNwp0LjLSP09vfGen5+vunGg6n2Y0/2a9oizn9hvWawd8HUsHFqg1eKs/RLv3VKjcNFzgj4eB5fRYOnKRZvzmAdr1oFvU6PWG1R3Uv7jfSDbqnN51w" +
                "XSCVmU6He/1dxdQNC58v7sPRTtR9R6Hd/8CmQXhn4ZeVWs2ie53feFWZ79cDs9TfYwzUj3sC/FL165Ojw42B9N/CJWGDEUtf0wNWsS6Klx8y0k+N9EeD9bxx" +
                "3I9Lvz9nlZfThU5ezclnlh/t9USAtY3h0YW3vmeMzm+8q89wosEBTr6g40thiDjnhIaH2oOKOfOd9FkjfaXD4IKJ+SQnSivpXus6iYZJTAYGPzQm1KNjrHIV" +
                "WwVSOaP6PijcH58ykvb7P41cdElaumiCp43e14zJcWfhzs7oMCdKP9zS5ipv1N2Vjh9KLaP4fFG/1rvipe71xwDnWtONOt8hzrRXjGmq5/JGvMlgndDmMwuX" +
                "2wxqPqfNc8a1b+Iy8cyVxvCMUp9/FI36tJEXOLnUkaMMrtRPIEu7fsvq3vDjwKjO+RhcHYjLNf5OqzpxutPbvGmHVPSQdCfSCnda+91cZ1BmJgr/hmMMp3Ta" +
                "7mXjCOml2Y2r9SOujGs1DSXc5s1Aerjbx4eMJS8bvXc48Yxu/oR/JzjxXZ0W2N4qTqRslTd7hU9S2aH0Ne1qwawthCMBlupq9LdO270e2nwPxpjcoduB8YYZ" +
                "HBLa86VXpNtO73DtRmP0s6Kl5Q3eanMbB05cudNPU41FazgD7zh9YWDhz43RumU+y4ynnbzyGcIz7WzR9emDHY6Xs6XpZbfvNwZFk0mvVvydKHv6WoA9rfmA" +
                "nb1ybv6AE3dw7n7F+JJqN6urx8vWuFN4Jy1VZl1zNVjOGZR+pDLrueN7YXuapucE0r8Ufr89wJOh8a50pTS4+HHHoi3HxGGhaunRk9b2u+Ahh7edkPblhQDn" +
                "BfI6TdtVLH2q0/tbBmaV2Y9rO8NyPn4eyAub1s2HNB3Im0bSDK5kROn7Y5ysfhwUKtbLg01q1u/sk6Y4uWiGqsGeDPTmOsPTnMHBzrDXtH8SR64TGGrnDzDS" +
                "NCNhdZfiLCcf2nQVZ1j1EXkVJ0q3iXPEM5sZSTXfp81fFne9GYj6vqJP07XGkuKB8trOYFtnIC67ylodyu7KP9bzqwYrBdJsY/6BzhF7N2zMRdPE2R1nb2Xk" +
                "wzt/dEPTMFEa5YoAawSWHOtMTnPGN3KG1xhRfNpzYvmuqj8XOEPd6XvGcNPGF1UjyPfd3vnEI524WvOhI3HdXaF6w/QXY9GpzuhmY/SUMUGrjXhS2CZ/kJ4z" +
                "RsLWiwzyWMUczXPcqGErTwf4bmj6Yu9QtVASJgq79Jnp0nZ9UvGHUVwqPVl0lbSiats7t81nlE9e2K9cMqkZWD+Q77DKb9JDdU/XMfJ68gXG6DWjJ/0/rcMA" +
                "6ZQ3+gxeNZaIE2c2/BSXsl6nLV4zlqzljD9uTLnCmPegVV0sXaJ5Ed/wQuc5n21+SvNWtYw+L0wWNl8e4NrC7/Kk0sQnN03CHtZ0pnTgnIYDI+nUsc6rl31j" +
                "pe5MaxvpaOOq3Z1pBU/y1418Wai7mcV/0sfq7/etafmTnUGvad+0pjMsd0/LaN+NnvzJLd2z1bOCCeleY6Bdv9aI+v+njXyqk6WNPxmah9ux03vyHKc17STt" +
                "G682Roc2Hq36auWm+WPRUFUzjRuDrbrPFx5njY5nyyxHccvFgTjRsDCV+UvfKJ6/+JXqqaRrlCuoj98xhtqJPFbnYDTfWXSDMXGCETd38tT2Ix0RT3fylOKx" +
                "f2YM7jIWHufMUu+WcRZproo/4G1j2TnO67Od0YecWzdoWkJcK40gLbdIO3KO0ZNuE7Zmqz2Jczvtvr+3Pf+7kaWJ5DkPDiTx4NWN89NvW/+EXVX3HWTk4kel" +
                "qXqvG7N0728YrNa8ctXjEw3v8n0dz74xRv6gEYvmlDaR9tHeKIPRbNWc6CDxRvPWI9VpgcEdoXqVuLjpoYFqsJYRXzFGuzcflMa97lw8yXn+LCc+Empmlf4g" +
                "zWhVvwif8sVNI8b9vWYf6XNG3s6ITwSidG7BiXS9kbQL/9F8fZ7RMCbtrFksu3WNVW4YCLNP1T6G6rm0T0l7fa7XWUji4dOUpfXhvgDLtf6ndZvPqhpgouO3" +
                "gtPyoENp4uKls+ZmcQDV8uFAPsKI0v/nWPVEdaem9ElmRD3n84ElfWd8eydu7Az2KPgi/7WqkzZpeEQKxDLb0uQ1V3q8Dx8LUDxvUg2/acQyf8LiJI02L0CZ" +
                "CeVAcd/S28tan6rG26rzn4NQva10tnKa4QYN7+Ul8/GNL9m84NIroWJolle53aqmGX7a6N3bcsR0VNGJ0v3HGiPpiaKd034tK1CdeZ8xmuPVlzKzy9/kd5VR" +
                "/SO0nG81I6/Z5WVLrHKzMoslbxkj6dZNu3xvKWO4lDMU58w2op5znJHu6Ly5NMdmTadVHLnA6m4xP8BfW00qDpW9EndLMw8KHmX5rVJv5SeaX2VKmrnKGcWf" +
                "aB4qlhf9oR1NK7b7iQOkG8VXUfj9o87LFs9ZNdzu4ufmOarW+EzTImlmu7P2iQcD/FuA+1qPpDeHZV6yajWj8wfyN6rNrt3MKJ9R9ja//fvKZ1+zhv3rO73C" +
                "nQPpxm8qR/OWT63VMjYGnb/Tjl4eGkcrv1ijzXjtx9xA3rZ5y/RFq/mF9OMM+egxY/Epzk2q2XiHx5dZzdhY12tmNrFTl6XIo0xr9UnSH0XfjbSLU43R9Kah" +
                "kK4V9qzglYejOOiZzs8d1nYxidOVoX3Vam4mLJEXydLyLwUmz3PGt+syhKlW9aV0MuYtH/1JaLMifa6s77rm/5hhNduURotFG42UARzY1VTfT9MPdU/6Tm8t" +
                "Z+FcJ2seFzRdnj5gLcvdtGUUNbdSrfe2itOV65XNCf+O9OpvmB4aT+hzhW+rFy7fWzNizeZOXa6zV8P3mpHu3TKrmnFLh+3VfBP9LrN+PRCr57aWB2zldSeE" +
                "q8pG6lmU56zcYbv6e2WH339qmcH/+dtvW834pGHSbZ1u+Ko1DTfW+Ya9ha/KFvukvRrG1L9/u+0j6s0Prb2HEB7+uft98b0oN724YT4XBfIzRk94+kC3X5pN" +
                "7Ubfqvasfv6iwOQZzqKPesWdeIQxWrtlQspG9W91hyROLPiudyDx+1a1zkj6dU9jOHBG0jujMXI2sjIk8dBSRjq3w+bYcf9vrGZR8ts1W5KufiLACqH68oX6" +
                "3G/7NUvI8tqrF14XBkSrmMobgdF7m9ZJZ7U8LinP2avxSsVp+YniaaP81TLWvMwF7V2AuLpmdCcH0gotW0rKkKR9pP+nOr0dW74vz5E183t0uCEt+0CXSyuv" +
                "+mjjx5qNCpvKfzVbeaTp6t6uTW/WLOf9LX+STtY9VRvl9/HJdr+0opFvNXoXdDrynjanvMcZSZM9ZMRVO8z9stV+6P1TndFZoXqrmh/dZlVfpDOt4eKzAS5p" +
                "vFdx+GEj/86qT83yEDM7fTiv6SxlFKn4nUjLueOGLVtKqzRtJD8jT55XbflTfLn5j5r9qD+7OYMuI9R59F4lvW3M6jvTPuw132X59g5LuKZ7yIfJgw7LHbQP" +
                "8gGLPuJMbuv09I5qX2MgvDrl/3Vq5dJkjJZuWhPd/2+d75nskzYyBprbK42Rsp8yP5Xbb2nvSmo2OL97b7Sitbuu3XRmfe/TD62nwu49nSzvXXav8tbXrfkv" +
                "aV/pnfsDw2Paez1hQ/pRl5fu2vHr/C7LKz5F7/pY2irXDC83ZmoHD7aqi5TLpKHx8mynd3fgNnOGm4bqmfOhoeos0hj54eYJarYcWxah9481c9nOGS005igL" +
                "UearrEF6bsKIqxuDGU0Pi/+G0v+LjZF+p7rp3cNPQv1MLnsrncgjgdz51DpzB+hdQoBl+1UvxEubH5Puqx5BmKHv3KFh5nBm457eQV3e/WZgcg9nYv/2DquX" +
                "Gg/WnHg3rztdda6yWeHELVY1gPIlnal6MvHizp032q3L0u8MTXcqB7ui89PS/iP1vWXL1cfdbIyv50zqvcB9feKCpl8rrksnLLH/Bc40Hj8=",
        ),
        TiCase(
            name = "ti2", w = 64, h = 36, window = intArrayOf(0, 0, 64, 36),
            colorTime = 0.37f, flowTime = 123.4f, flowSpeed = 0.01f, lyricScrim = 0.0f, lowFreq = 0.6f,
            colors = floatArrayOf(0.22f, 0.01f, -0.04f, 0.31f, 0.03f, -0.06f, 0.18f, -0.01f, -0.02f, 0.27f, 0.02f, 0.01f),
            seed = floatArrayOf(4.4f, 0.6f, 2.0f), crest = floatArrayOf(1.2f, -0.7f, 0.05f), grainOffset = floatArrayOf(0.9f, 0.12f), metal = floatArrayOf(0.7f, 0.75f, 0.5f, 0.35f),
            // 窗口里按 LCG 挑的 160 个像素（pick，窗口内下标，第 0 行在下）
            expected = "eNoFwX9QU3UAAPCK4/t9b+/tbd/33t73+972xgbb22AbsLFgoAQGTaCzQoM/OONCsK6WUmFJ0pCQ48epUXFFpqJiptd1BHJx9sM6zqOj7ugIc1dqcoBoWFEQ" +
                "EJ6JfT7tsIsOM3c5l9ArFQEGPAoisBd8BKbpHOoW3GzoYzPYO4Z3xBbyFRwDI2ASToJxAKllMAs0Kh7+BSopO7wHtnMLTBezZPCI60k7/kQZtFbAHnAetHMS" +
                "P2VaEJPlM+or7Cxbxu0EDhAFtXAYLIIypo7eSG/iI9KfyhGqBD4MDxkrxVHyM6gCw6AeDoFVAKj7oRtqFIIBWG9cFmpJM/+76aRiFGok1ax3TDuDKcdAGEyA" +
                "QXgVhOAEXUI1UHt1MYqiS7k1ppCdRG7TvNyPFsQBudV82rLdvgaigIFxFANroRNVcXPcsLFTeIm0OhMcZ90MbAMu2ARHQTls0s1RW+h/dPl0Pz3DXtZVMn1S" +
                "A9ml2sw3zMu2b9UZ9d/EcotB2ah26HbTy/ROdq8uialDg9wpQ0Hia/ZrWq+R4RyGQvSG8A1ZESZMPylVqEHYRT5LvG2b0U7zj4sVsovKgX5qsy5GzdIeeg7e" +
                "prahy3wZieGg7LPuEdrFL+Xr6i311aQa3Tz1iI5wDHtdf8nQoj9qGJKz5PSEi3SUitdVowr+DlaQxEfxVSWihGxPeIY0f3qXr9QtBrb5nZ6tD2J9mDmn19Ak" +
                "2oI/ltxStuWm9wvXb/7HmBE6jq1G86gfu2xt6hnn4UC3tyAzFw2gMmzEWVKPpZbUYGxtle2ESWhWbhLK5vdka5w/Poh8b2UTNMxd4OMETrhGXnYvJn2Qmp8X" +
                "CC0V1ulPMje4EL+V10ifaUWsMMekmKnectb5of0BrxrUfKs5+1Jd7rpgKzqGenAjOoV24ymlQGmyRSxYKU783vqf+aJjPVfG+owH0EH0Pi4RKMErnxCKhUb5" +
                "rtApXJJDeQWhsfCn/tWUJ7OXDNP6MM/gRdOa5Qp+WupXo+SKVG7d53jRfj6Fs01YWrV72jl7h+8oiqKDOJNHfAoZyEoLlOaNpY0mbwodSns2eV3o62C/z/rQ" +
                "/mCzbzb3u9AF/9yGz+UN0lPW4+h59B7eg9fhDLUtIax2OoV01jOeFeJXUCp5hrfwleQIX8S/S3Y4NJvojQaQbyxn2OPWuoMJvmJXWuYP4h/CL8rbptfFE+bD" +
                "1kZzvTPmeME24p2SIiZW3WHvVv92Hw8xAapgFrWgH3E+/yvKIs/x9/HVZFx+ExfZMgIdngO5/wNrXRyk",
            // 每像素 12 个：粗层 rnd、粗层 posRand.xy、细层 posRand.xy、细层 rnd
            gpuHashes = "eNplmXm03kV5xz9AQHYuSwgCwksASSBg2NH7zvMMIlHDkrCvB35KZF8SRIgBdFRABIqXqkAB9fVohQK2t4oUyjZQLBGppqhoRfAVQa0VpQWPiFvnO/M7/mPO" +
                "uSfn3vve32/mmef5bgMrnPQuJ73DYSrAw0ba14kHOMwJ5IOd/HaHLpAPddJsJy9zWGFwg8EZBs8H8hFOfr3DDw32M7jCYGXgB4c4X3i9M/2ysfImI81wus5J" +
                "Zzgc56SPG2kLJ53p8GUjD53Bdg6bGWlNg7c6+f3ePrOhkw50WOrk8xwuCfCikfd20mes7iHdbzAOpMeMuKeTbjPSawY/CMT5DmsbDAKxvJuvG+lqY7yHE+c4" +
                "HOOktzocGhgf6sRnrO49am/PGZ3298lA+prVfaaxkS5y0v8a8WyHfzTSAoNJIz9jcM0QXhrC8a228WWDbxtMOJxZ1jEK8KqRd3H4vcF3DXYKvFS+T+caeTdn" +
                "cIjDLoGoOpSap3sDfHEIs435WzsscMbrOdxl5G8YqZxbetBI+zsQOOoDzsUvG6cvCun3azt5UanbHwK8zYjlDNI6Dv9hpB0c/sXqc+LQGevn/2Ck32lNBi8E" +
                "eNkYb+zEB4zRGk5aaKRjnXS5kXZ14jZOerfDn434TSNdWGqym8PB5bl7GTxq5PKOdKp6JJAWG3zIYHEg7e61lvEaI11vxCmDc5zp9zmjC5z0rDG1fltTPtxh" +
                "Sye+z0mq+aVOXOhwkTGa5aSnjbH2cLPBuq0mo9JDHBmIZrDcGaw0eJfBG5xUziSd1HpoycAZznHixk56wOjM6UpPjhY5g6HDqcbgFGd0vpMmvZ734E2tj9F+" +
                "N3HYyBjNb33BwQ6lhmkvh8Oc8TeMser6b0bSZ5830siIOzppSyedVdaxTf+1ftnX48aceU5a7uQTHG4xomqtz6mv/xTgGCOW80pLHA5y8h+N9DMjnutw4xBu" +
                "N3J08loOmxqUddVnD5y8kdd1jNfSbBnpJSOXenOtwXsdtM4jHGar1wxmGkm/U3//a4AZTvq1QRzW8+B1TtJ8a786t2Rw2xC+aDDP6Y41xjs447uNUTkbsmbc" +
                "4HyD0534X60efNZIdxr81EBnV+YovdlZpX67bEg+yBhcFUi/NEgBLg8MVKdVbQ+x7ItPWO339Ekjld6PZa382EifNUZ/V3r6PQYfDjBhZGFRORfebuStnLSa" +
                "eicwvZEzdWlf2/Iv/crgWw1bWN/gj0YsvZjPcdIV/Tw8YnTvcaLw7Bgn7uLE+4z8fSMvdpLmTBimd5azzGfp2ZMMdD5fbM8fqAdfKXh4vxHLenh1knyiQcEb" +
                "/qf0/B8D8fEAQ6vYMJrnDNbxOht5bYfHDcpMMT0kLXTyp4x8spO3LzOjmbwiwPsN3mmk7VsfRu3xRGF4gJ2cVe6wvzFe5kwXrFH90/ZlH9pjOS89R++K+/Z9" +
                "pBks9UkXO0lnr75R7TQXpXfTfg5l5mtPfCfUPo2PGd0pTvqT/QXf091Wn0merOtI1xnxs8Z4Q2e0gYMwocxD/KrB0U7azon7OOlFcY76zRjo2X9vpEONdI4z" +
                "uMgZbe6ko3v+WtlmTjyjGjDXK+YnrfNUJ4srrgx13Xw+EDdzBu9yFpdZ5+bCk/s7g8Oc+JAxtYmTJ4ypjZxub2d8nhML9qSreky+wcg79PM3z+CCAOdZnbFY" +
                "1pI+bXBC49N8rtf6iqOyZuhXgVh4J71qlV8qRx7vxNOctG3/86MD6WYjvqX08FyDrxp5d2ccnVTqx1HivQBPGeNLvD6PnxtZfSHcECc83a+rrC/dKEx20tLC" +
                "y78w8rLy/aoh8SBv8z7oe2Q6wKmhvocHQuv7PZzBrl7nSGtnD4NbQn0fyxqX582FhUZc7OR3tn3M39XpVi9c8YTBpoHptZ2pk8uMFT5A/bxpmZHUsK/2WcGu" +
                "ONvrnHG1dEsgznPymk0XRPXu9UYSvpSeTp8w0gbO6N1Ot40zLnvjnmE9b82puCMf5gzmO1kYq/663WBPY1BmOReO5GOh1bE8Szykmmh+k+o5MaTDyTs5Ufz0" +
                "I4M7jHip1/3HI50kTjyuYdBIPX926Y1ZRnq3MfquMX2J9vgWknpCey71io/0/SyNcF+AHw6Jzxk823pz/EYnHeR0C8psrQp0xzsT+/XPediqjstPNbweHdc4" +
                "S7ijGRBOTp3vjH9rxJeMpDkoGoj7Q8XlOLNpgqzzLNgVC1dyemB6GyeXdyTpJXHidQY7GEmYW7Rb+oORl7c6TB/jDM9w4iX9+S1pGitpLsrM8vqm/UZznXyi" +
                "M1V6mLMCXNO4he9YxQPxYl7NiVv3dfya1e8Hzxb9V/o9zpXGmiQWTBIecucQDrCqVzV/iAvLl/AZ8Yv49QUjay3/ZHBg025payc+aMTfGnw/NH07nqw8k3WW" +
                "M408t8eNqWHVQxMHOwOt9e5Qz5Y57Uzi0jZ7ef9+vqS71lAdJsnqh1sNXgtVf1D4ORbuJDQ858mmUzV/0itpfuObTvh8deEIzewbvfJDel+vt18IDKTjOyd/" +
                "pfTfLsbgvc6gYEr8nFVujsKHrQNphbFYur9o0ST9Iv26ocFlVns3Fvzo3iatHSomaV3pU9JxTvqNEYteTDStFVdvZ8tWjYulH+sab2xckc/32v/qu8r36r1Z" +
                "hRMn21mk/yx68J7CxasbaC/Xh4rxeU9nZTBuKWuqGu1Bq/p9EJtWG2ntRYdIO9Yaq7Y5NHy5PFT9zldCXdtAs3KgE8+Xd2n9ne818n1GV7CUw6XRGrYOlvf9" +
                "/Q5nYk2nW8PpPuhVu8avG10571HBR8SbWwwZSPd8zujWkkZ3uv2aPhud184obu9Vn41wBhPOWPNQtFXa3IgXON3RTrdb48qBNO6j1jS1aiOMl/8RZxU+Q7pc" +
                "zxcPdVbfO9A7iqbqxN86C/VAOVvWcsanOqPTnGlx958CUc86zur6pL3j/n1vPR9I0vbfM9jAGavXd7HqE8Q5lUulHTWfD1jleb2naj5xctGgWc8r+o0drWkl" +
                "1Xe90nvbtT1QZjVKO95sDAruUzhfHlB7Srcbow2dfEDTuqhnxF1HWOPHlUO4NsBqxStJX2jeVF95KOHWR420VtMp4/tKH88YkktPp4LF6Ukjz2w8Tun/VDCF" +
                "LZtG7qRR1iz/f9uYWORM3SDt1vhT3lDaaLTM6Q73pi838npm4szKz/Jgq4tbA/x70Z0fb7ox3ttmOv22eZ+qu/5szNun/N1dwkuvGCdNWrmm+Kb0AyPNbT1S" +
                "deRVvdZer9fQBc94s9VezXrPciOXv5e2qFwbh7BPqw8ftqZPNVv7Glna4CMNg8Zneu19+Sr5Z+nNJC2k2u8pb2CV34XRzAjwzVC1ePXemzTMT/Ko1zfvVf3j" +
                "d9va6nM+6HX261fxfhUj9nA6aQnlCsUfxw8UjFBvqGf1/COb9lQdhAvCo/QxI17ojJd47a20pGntVfLcj/W6YNLpNAvFYyfpN+17WydLL7zzr+szKhiQ5S0v" +
                "MFBWUHo5HeYg/HtP4wRlBXzPmo5mSJR/u6/1qvQTbzB4KJDuEGcWbvuDVa8tv5+lX3d2sj63mdffyxfmg3pN/q3QvLH6fl6PX39jdG837lFPb9vzlea86LGq" +
                "LR5tPqPqml0afkg7j3d04gl9NqLM5KlAp5mc19Y5KBzHb6xiR36o7PkV48pO5xNYeqtxz2bNr8XyTv7WiJu0M+HOog0fb36dewPjwolZPKssYmcD6QHVaLm0" +
                "s8MsY1rYe1nLYLLee4n8Y9Mu4mBlB9XvWiBd4ozXcOKvjXyS/LJXrMv6/U/ExQ5ar7SWeujKptOy+Gid9tyBPIV83yuhvff45j2UX1T8M6v4Ic8lDzy+oGki" +
                "6e4oT67zlRaWX9haXKu1Bvhkq3N6qvnVtLuRSr/Iy0tjs2c737quu4xx57WnxrOcTl5F+nx1bxq9eIpOuKPZW+BkebfbQs2T0szGvTUbuqzPQTZwpqVfdAYn" +
                "WT37OOHE1RoWZPV5wdYUeu8/bL5F/CHsQ5mF9LDWu12b7Sg+XTHk50c6N17g5HONKeH1rn0ucbKypj63WRzgqJZNSGeh8/5JYOmpOuOWBwqPRjon4dGK1tvM" +
                "sOb5t20ZmjhmJB3+JiMXr5CED2VP8mFTHzOWX+is+rGx6uL2nLyPM1YOozxgncCU9OAdrbY1T/tAIIorikZF/GLNL0tvCSvFnatmOoPCAdVX3RVaneX9VzQN" +
                "Nn2CM1IuMGg5onAF+QvlJ1NDmBcars3z6pO6RX3G9Na+ppu13q79fHLDF/GKshS2cuKPrWmr1Zq+R5xVNFj9zE4tgxKf1pxHePN0qaX01ilG3Kv3EL8M8ERo" +
                "a9Dai7ZHGccmRtzbyQtaRjYSVj4bam6J/MEXGidUbFavHNDz4qFGPKrtMZW5Esamdb3ptUXW9OrZ1rzu6a2HJhY7r77OWb6VMyoYm050Vmn/Vwyr5omn9DmU" +
                "fGcumuG6QPdMyyv4cqhamYLXsXhoYbw0vjhNX/J26gW2sOZDjumzN2Hlxtb0lPSGfNfv+oxpu77HxBPHWfOBT7TfK9+qOcN/C39bbj1Y6AwObPql6nTpIOHU" +
                "94dVU8V1vfpj5TlJfm43q/ilGRAepC8Z6aaGBblgY37Y6OR7viRcCaSf9vh0cKjZaXq81yabG0irLzMG4m71s/zfoT0uvdJwOEoTq4fXD4x0FjqzU1pmyqW9" +
                "H/m0Ec/pOSNNNl8lPb2zMZIeKd54Ymh0N4XqV+rcStf+n1VfoRwgqzcea7ma6jM+2RnP7rFGev7Y0HL/QZ8nrdOyTeVuKH+Z0WvqDRvfSMvIC0vz13x9q4ax" +
                "fL55AoSJxcPFF435F6n2xoQ0/o+Mke4Yrm15QN7CycKSl0LN2ZAWFmcsdeKClu8O1DNFe6ZHjfExzXNW/bskkORrpFl/Zs17RqsZAnv3uWbB7ernznai+OId" +
                "Vt9V8Ut6dEXLO3VuWTrlqpZj1fsAzeCZgU6+ZNUkUf7srB6jlYXu1TJh6Z6asagurwSi7i52taqBuTOQL2xZmTIj8Zb8TvXISwzeaCTpLWWA4m71qebyh02n" +
                "If0kL6e1rwy1Zqn34OrLQdHF+fSWqYubYidsNcYr9D7NlhPf3GsZcaHy4PWdvHO7N4mqQ5yseceU+O07Vn2Wel0cIO9W/1+z8Van9z1tTD1iXCn8FY/r7/qa" +
                "SMumZX3uWXhDOmPiPGcknBXvBa/5avWZZzbNr/rU+5ZbreZY4hfpc2V6SfteEBgt8Jqn8EtjVfH9WXpBuCmu9l5XC/sKbiuPy0d79SjqqfHebSZqn23ReER3" +
                "HezTsK5ywo29ZlWWM6vPs5YOia8Z44Ut26h4XHVNaPih587rNcK9zf/ndfs7lMOsZuWd5nRjZ/5uznj/v87LukG7T6p3Pce19QsjlWtVHlVW9aGWp8jTSUvX" +
                "jPBMq/pivyOaX1Cum08zOvkUcc/a4tfmOeqMX9bORNwqDSsdGA/pcXstg4XNy3Cx7qEm233e2aHmSWP1yoOBtGOf5e7T4+yb2v2XMsIofROsnqHuAcSpI+33" +
                "F4H4z1Y1iLys/Jf4Kb+o9bScot4tzram53QOPzfSZs2vSpdVHVowVVhceUn64yO6D2xat+ZTo2G7o5hjtb9r5qbMfv6wZuTyG/JX44ubRlYe2KkHngs1Z+LJ" +
                "0PjvWasYUnPKmV59VZSf/FkgfTQwfxNnSvdk8ivSf4uHVSOhOwjlNjNaplZ5qnAQh7T7hZqV6LPyZJrFk9qdTs2ePtPfsfy6+bosTv1g6+90S39npFp83hi8" +
                "ZkzpPnah1fsr1bli2JXyW8pxhy3TWGBEvOWN8rtb9/dTJ3mdDeWf9Q5uqu03z3F9/T/iCicX",
        ),
        TiCase(
            name = "ti3", w = 36, h = 64, window = intArrayOf(0, 0, 36, 64),
            colorTime = 0.81f, flowTime = 9876.5f, flowSpeed = 0.01f, lyricScrim = 1.0f, lowFreq = 1.0f,
            colors = floatArrayOf(0.92f, 0.01f, 0.02f, 0.85f, 0.04f, -0.03f, 0.88f, -0.02f, 0.05f, 0.97f, 0.0f, 0.01f),
            seed = floatArrayOf(0.3f, 5.9f, 3.7f), crest = floatArrayOf(5.1f, 2.2f, -0.11f), grainOffset = floatArrayOf(0.45f, 0.58f), metal = floatArrayOf(1.0f, 1.0f, 1.0f, 0.0f),
            // 窗口里按 LCG 挑的 160 个像素（pick，窗口内下标，第 0 行在下）
            expected = "eNoBwAM//M87JDxFNQA8OjwHNsw+lz7LOrZEMEWmPLc81TwwNwM+6T18OcxYWlnqTvw+tz4YOyQ/2T5aOyA+8j2iOTw+CD7bOXo+OT5POrp7G3xUcFc+Sz4B" +
                "OcU+aj7wOj5QUFDLSFmEqYQ0eK9CjEIWPXo+Hj5gOlWFt4U4eD6IeogKfFxEIETxPpqOj454g1yJU4nifbU/Jj/XO0yEr4PIez1tiGy4ZghGa0WlQahDCUOC" +
                "P7OH+oYjfy2GP4XMfQiJDYjLgJaFVoThfu5/in9rdOmCToJxeI2IgIc1gPeF4oTifSOLyokvhBWCZoGJd6OA5H+Mdk6VDJSujcCGG4XogHR71XpqcEiN1Iv1" +
                "hSSGnYQ9f1mD9oFje9iESIOofb6FDYQhf2B5gXjPbgJ6G3mVb+N74Xrpcad2vXUDbEB5NHgjb4d6aHm2cDx/yX3HdvqCK4EEfDtzS3J0aB154Xd3b7Fzj3Js" +
                "aT9zG3KnaN90nXOnaud89HpqdXx053IKa658PHpbdphr92kqYrN653f9dP9oVWeQXw53EHR0ce5qwWi7YsV39XQ6cWJ0YXGZbm13GXSccoxwpm1EatBzlHB/" +
                "blJ17HF7cCNx5m2ka/Bhfl//WVdqA2epZExxxG0tbNFzd29fcJJiaV8sXG5jKWBPXcBkTmEOXwdq2WUcZrBgi10pWqlnj2NsY5lekluzV7piCF9zXT1orGP8" +
                "ZO9klGAYYc5cm1kqVvxjeV9nYG1d4VmMV7VdGlr2V21etFrzWBNfR1u5WRFimF1SXl1kc1+UYXNdpFkYWHFij12AX2tdV1maWNVfLltOXHJZOlZ0UsRjYl9Z" +
                "X5Zfp1qUXBxgDFteXUVajVZtVBpcylejV/VcZFgRWdpYeVUJUo5Z3FWNU5ZbIldeV89em1kcXEFe9ljWW0Jbl1ZsV4dfYVp2XPBYCFU9UwZZEVV1Ux9ZG1Wv" +
                "U1tailYpVMVYrVRrU2xZ6VQNVUtYSlShUnZbSlciVoVYS1RjUxFZalTsVEdcflcxWAFYCFQoUoFY51MoVA1Z/1O0VVJYdFN7VHFYclPkVIJYclMZVQJfZFmS" +
                "XFRZn1NIVyBbSlUsWbBXxVN+UaxXnVPXUa9XalNeUppbl1XVWYNXD1OJUuJYjFRfU2FXCFMQUl1X9lIuUvVa1FauVENYAVSVUgRbq1ZiVUlX7lLlUSdXr1Lz" +
                "URVXgFInUjRYuFI/VdVW9VC8VCFXuFKiUXRWHVESUyxW60+yVKJXm1JmU/5YoFNLVVRWAFHbUiVXwVJ8UZ1VTk8dVHzinKU=",
            // 每像素 12 个：粗层 rnd、粗层 posRand.xy、细层 posRand.xy、细层 rnd
            gpuHashes = "eNpFmXm8nUV5x7/KKmtkURQIh1V2goCg98zzDBBkFa7sIIRDABsEIQIihG1ECgEtTQVbF2gPaN2rqaLGltqpdUWtUbFuWE+rVVwbFStY1M5vnrf1r3s/uSfv" +
                "mXmW3/bCnxnlLiNv6dRdnXy8M9nfKf9ssJ7Bm4x6vTM9yCnbO/VpTr3PyGsN/iFRP2qUbYy6kcOtRl1jsDBR9jDK4wZlDPr7yMlXO7zCmOGU7Zx8mjN/iTP7" +
                "mcGFzvJnOzxmcIlTd3fKd4zpyJkdG+eqxzp8LVE/b/1z5TIDfe/NBmcb5WnO5GiH0RjuNEavctjX4RcGxxgsje8fbe3wkwSvTUzOdUbXO+yd4nkXGKxMcK6T" +
                "25nrhQ7nJDjAyS9yuCsxOtBheaJe5kznjXqdMbvT4DinLnDKT41yk8F2DnNO3qHd5TyHkhid3n4yJr/BKBs7bOKUzxl5Q4dlRtnAyYuc6dMdfpBgb6Oe5ORX" +
                "OHw9UfdxRtkZ6e97Oev2bve7wplc6vBP7Y7/YbB2THlqq8N0+Pk0h528/15/YNRLnLKpw+5GXeLUbR2+bbC9MdnMGR3l1FvaXGztjJ7llLca9UqnfMHgs0bW" +
                "uVtdSpsdfmRwS6J8wuBdxmitMbvOWX6es3qhw2ZO/opRTjeKzqjnvdwpz3F4wOCeBHquGet2Ug0SjAy+ZaAzbmpwklMOdcrDBvcn2MqoL3PqjU551ODIYR7W" +
                "d3jS4OOJ/Ayn7OyUvzfK6w2WG3UXp7S5op2H46Mnmn09hxOt9xR99pUO+q7nG/Oa1dVGuS+xQHW+2MmXOqNzHf7C4OHU/86hBn9rFN35kQS3G9ot9mx7saHB" +
                "Fg4nxzk53GEHozzdmZzmlLFT/8comokTHQ4z2MMpuzl5uZPPcEaaK3PKEqdkp2iO2n3LQ8bolc50I2f6XKd81frM6e/lBO/1Kr/UfqXYlecYRb3+StR4urzN" +
                "1ZkJ2m6VF7f7nOqwYAyzOcr3DV7g8MYxo4scdjUmO+p7E+UnRnmZwassarXCOwao3pzj5DNjxkbzDguNqp17S6JmJ2/mlA8Zo6uc2TkOJxg8mphNYlfy2c5o" +
                "h+hJ+S+DS42qel+aYFujaMZ/lxhpJrSLRzhllXWc6Ht95tDHvdrZtxuTX+LUtmck9SNRLnYm1vDkswZ3G0X9v84pwoF/McpvjfqqAYuEG4uc0vav/Mh48AZn" +
                "/ijnqu2dRfcZHGTgBvcmRi91eK7q6YzOdrjAGbW7cpX13Z8tDTyaberkD7RZuKrh2ueMkb5fePGS+Jmf7lQ9Z2Witj0v6pvm67+Ncm/UvbxbPTVou8TjCVaN" +
                "4XPG7DnO6FpnuqszOdDJZzn5KO93qBcP91SdPmIgjP2eUa+IGWSZw7FGucegzVFRDdZzmBhFmHG/cK3N55pE2U/9cYpw4gonH+OwT8x6ucqoHzDq85yyMDAm" +
                "i09e0LB14wQbC6dScMz7EkX1Ey5d6tTznPxWY9LOm4Xbf97qv9qYbeTM2myW04b7/izwIb/DyO81cutF2cGCw05p537NUJv7jSo8a5hV3mmUYpRdnaJ5PsrI" +
                "+8Xz8o3D/Q+wjqNVvXxxm9NDvGMJ11k8q92J77Tz/pHD/s6sfYZXp15r9Lk7Enyv9ZtEaTUpPzfKye27Ptn6d7U408jC24usP7e+rvHn3cZkZ+91El7ktr+9" +
                "Tpt7rwsLErzROv5NG8fNtnLKujZ7H0zwa+s4oNnuMyps/ZmR2w52zH6fQdu16b3GtBr5ASOrT5dY35F6pPf9ovW//LvBE4n6kDF5qXeeYKVRVxpcboz2dXLb" +
                "86y77jjco2F0+auGuUcYrBnD6jkm4up25/J32gujCocOS3BDw95TrM+pepWPcxDmfTvB3xgzzVHbaZ6wmK8dG5Y8YlRpjXeKF+b67LGxs+ZMJ7/WWHSZaj5m" +
                "1Qpn7Y+NjJMPDm5jbDAbU39jLGp4ykMJzohZ67jyvURp2JCFeY1jqzi2zvU61tOc6bZOFba/pp39twk+n6COQXPbeFX4XabBK+IcvmtMVQ/d8WSjNh1AmzU0" +
                "A+I7ccK62J28wMkHOflLcdf6TYuZvaFpmW8G33KbUb5o1I8bpfFuPdBZdL6zVpzdnleOMmYLnfpt61pE9dfudR5r/5bV01nDt9+1WjyYKF82eKZT9vKo6W4D" +
                "vr8+dW2BtFPrVefpt4svLLTPQ4G7CLNOTpQ9DaTB9rLQJEcERomXpMWK+HODNnv7x5k4NLACcfZJoS2rOOCLxlT64LzgoNljRtXO7e1Mn++sbZxZ9Ozz2841" +
                "XNDujdQv8edHEjwyBmHwujH1gtbf4wLfuwb6sTERhzR9yjYe2LOdMdrSg7PHzoKzG370viRGS4adW9E0y+uMLJ5qejc3DBTf1I8Z00OdReI67SVz5IbHHOKU" +
                "Z6sXbZbbvKjmI9Xi1cZId36tgfbqtNBpvR8fNUaNR8s7glvyTqFLpRv5jAU+C/d2Ce2Smx7OOwfG5t0Gvv6x9Z/TE53ZvDOTZj984L+l4pYUnNe0bBEubZYo" +
                "qr24+SqnPGBM2gxWado3GSxJ5Dcbk18bM+2rMEc4dMCgFUuCD8fuyQOUF3roiGcb5c7QLn3n7jNGp+gs4m2nHKZ7q0cWu/YGYyINtnqOcpZRdZamqer5gVvS" +
                "kHwoUeQV3mdk6U3t7mmhOfMnmh950qjipKlRxGMXWcdwzYpwtrxd3iD0sXBmsoGH5j87UdaETss3DXXQzm1tXVNqvov48ejQp+VZwZfsNvDrFy3OdHzs+OgK" +
                "1dUobYf77ixKcKSTpf/brnVt2ji/SAckY534eNsBo5/n5PWdee354jHlzsZB2tM2B/zGqM2P5SOdmXajYY+0bdG8yWcsstCUwpPnR6/KXPCDzi+9rx4JU7Nm" +
                "/9ExPDwm/94oL3Lq9tF3fX6yxli9QHo0MWu8VjQTjSPqh4y62FjnTTvd0bxK44EsHls5pi6P3ZVuq8L0pgXly3TWXs/2/fkpTv2IkTcJLOWW9sxDBm1ypDNq" +
                "+F1/3rjoPdZ9oThipn0VPkk7bW6drzXDZZfQK5qD2fHikjGT9jmaZmZL6z6Riw1uGnTIleE7xLV9V6WZ2u/SyrOrw4PUA0Ifde2ufoiXD2/7+6B1n5l3jc/o" +
                "earZyJ2JailO1D6/cdC+C1rdT436lQ82DjwsNEDnL2nqjxk0XVk2Ce2teuVrnbpfaLoqHm9YrN2t77JeW7YIPyw8k47v2kSaiTFrFzuTLZw6J+4WXozJJzhV" +
                "dV8v5qocF1xX3zt4EnH8JtKN4Rc42GAn63ic5cdOdaZ3G/PXDxiFNH8K/yQdut+g7d42+KynDtp5kjo/5MHbit/rzPpejZY6M2HHh42yk1M1p7sPOyzv8jX1" +
                "zMO3PzOyB2lO1ibq/oPmFe7fEBqO78dc8Xjsa35l+J/avHN9v8F+Rl7sIE6+bbjz/hbcsU3gX/c1pw4eYHH4oz6/dxhZvK2eLhs8wWGhEeXPRidHv8rl3nMM" +
                "acTu15uHU+bRc4ULYl75+jj00QVG1u5If03HgbXCiH0ttLe0s+4sHP0/v3FX4+S3JWanePdC9T9T97ZVOnabNl8HDdnGiUb+uTFbMZxL+7vKqPI78knXOOgM" +
                "0jjHpJhX7dEyj2cdH56lLnbqKaGXug+4OTRG10Oat1GCp1rg4Zax58p1xAE0bVekHb6cQLz1KaMqa1ENjo2d0f8pk8BxYaDOldWP5p+n/2hMNnfWLRw0x4HN" +
                "v/WZGnevLm/a9eVPE6P2PeWToQ+L9LYyh5cPtf5u452/jgxAuiY3DVjnm+/5hjHdIPSl/GrHqC2NqbTpisiXuta/eQzfSLBk8KiNk6S/lW3Ie3c9L57eKjKS" +
                "qT7T7lTmw6fS8DTvGbMjPC8/NOrVgb31oqZtlGFJU/zKoncPJvK5zvxN4cu0Y/qsfKe0audR+4OW73uq+jbNWTZ0snDsLA+OP9zI0kt7/MHzCyO0Jx1/zrLQ" +
                "JYvGXe8XYcrHwyMpY5Fm6vq21WWkWjdPJv6p4sDHjawaaQYahvTcplrP0sq54bvLmZF3VWH9snh2aRihPEvesa43ZGs3j8kLjZl05dxQ58Zh+v/5qwOv6DuX" +
                "Ws+3NLviip7F3dLm93yLuX4i9RkWp5VbrWdk8uzSclm7dYRRL/eeW3W+PmXQmg8aU2lJ8UKZ6xlJ1+PbGbOZdm5MfruxWjj2ZNPBnzZGyrM2SF0naTbklYQl" +
                "3T/eY+SlMbfyVtpv4UfdIfIa4ZwyvPLp0BmTQ8LLlDOcNdIcjxnTxc5U/77Ceq6hbKH7+WvCk3Bj877PMGqbsXJh1F3nmmjmlqaef83UW2GevIP0+u+M+Uud" +
                "WasBvxzOvW4c+Yy0rfSY9m2Bde+hWZsoexLe/0nMSv/uy2N/def8Fump1GsxbXwtf95nrM2q8k7eE+dCusq8Z4/KLPJGg7a8zqi3B64LV8kWHmrvyGeqvGyS" +
                "5jem+wc+1VMHzvlY6v5Eno53pz5n0qDas569NV2ed/SO+8pxuw5U/qDMSVpHHv6HQxa7ceyeMLz7LM3/l6zrpIl45MnYv84jv4n7zDSXnxr2bdvwOrO5wX9o" +
                "bm+NHhXxz69S5A2Pyad695a5+c8yF5pXcydd17XbioEDmjcQxxTlYF815jcNDV+k/24asuGjrWcXwpmZMoe7U+SmN4b/6Zrvcuu8NpHPOt+ozwg8VUYxesxY" +
                "dMmQA2zpjHYf5lG52wfCm0+PirxIODCR3tk3srzJrsHL3cfdmuDaYY7uGnS6ej1y1u058IDu82bpIu9cII8rTThZGpniRFmSfMEvUtcjXcsuG7TEGUbWnDbt" +
                "U75uVOUhZzmTE0KPlOY3lU9Il2r/lx8c2jlf48xUn4fHPUdavbmz+tpBN0ufvXNMGbRP97KvS/DewZc/kJjs03zlhzWXzdvnwWveFt5FfKXMTHjdPcXK4NzO" +
                "BVcaLE7dw8y2cabSETtHhiA/WNcPblWGy5LQgp1L5d01n7uED+WsQUe057MqkW+I9wBZnxHuKjvQneXzdSadvc000pWPGln++JzIYKUrOTjwRTmS9mrV+c58" +
                "09vTH4X3H50UOao0Ys/vr4wslg1j7jhwyCHPcPKxkcUgb+IDTnx6yLPOjqyU50aGV/W89Qed+5qYQfHOtOHUZDdnkpzp8D5gekHkWsrW5KPFi3rX0jWGeH1Z" +
                "incUXzCKsryrA4t0Jv7UyMqmmr/7f72t9ytvjkxCWXfZMzJ05Zq9518KzVqOj/cXOrswQvXh+sFnbx2YN5UHEC+2HmZpMPGcsiHNwstC33Rv2rS7Zo/LUveF" +
                "dY/wOMoppvs6t5zhLNjDmL1wePfTPJg07aR5C3GUsECzIH/beXRxfJ+0TMdLaZY3DJiyLma/rBcat+PBvwqT471d11zKOY6LnKF8y0KHCC+VXWhv3mas2sOZ" +
                "KnPc1FkgvsxzXTeiXOgQg9NDcygT1d2KvOplg1/Ru60njLp3aJyuA1bG95e/tO5tdP78awsv8siYqhwGep4grSE+HElX/9IYXe5MpX0+M2i59wcuijvkS7jH" +
                "WCs9KR7+txR8q1nfJ7i9bjBkuJ9JkbnflnqOXxuuFZ339GFmbk6d74Ql5V2Df7kmfLtmunOj8qxXW89Gqt69nR64m+83li9xVrVd6+819A5nluKd4u2R35eG" +
                "yWWLISNpuJ23cKbS3vJUF0Z+PHpx5NqdU69N/b2q+tD5+M7EIvH4ON5LdO2rmd5GPkcZtPU9VC+6L1wxYNRsLvhXO/yJ1DM8YZR0ofIi7bF2sYpz94ndlUYr" +
                "f2zMNKtP6Z7pfwGYNgw5",
        ),
        TiCase(
            name = "ti4", w = 1080, h = 1920, window = intArrayOf(500, 900, 40, 40),
            colorTime = 0.55f, flowTime = 42.0f, flowSpeed = 0.01f, lyricScrim = 0.0f, lowFreq = 0.25f,
            colors = floatArrayOf(0.63f, 0.2f, 0.1f, 0.7f, -0.18f, 0.15f, 0.5f, -0.03f, -0.2f, 0.85f, 0.0f, 0.16f),
            seed = floatArrayOf(2.2f, 3.3f, 0.9f), crest = floatArrayOf(0.4f, 6.0f, 0.1f), grainOffset = floatArrayOf(0.05f, 0.95f), metal = floatArrayOf(0.7f, 0.75f, 0.5f, 0.35f),
            // 窗口里按 LCG 挑的 160 个像素（pick，窗口内下标，第 0 行在下）
            expected = "eNoFwQtMlWUABmBo1ERhGYwwnYtusiSCI/7v+d/v/c5JmIJc5GAQCyuXlzQKZpFDBGRUdmFQOIVIqVSiu8Z0klprWB2lGmfUJLGIKMxcsi66ygSMnmenXuMJ" +
                "DPjGtNNN1Wx24bz/lI00LWphD7r1MYP4QqfYi2pVsBtB9fETpAWilgWzO9XBbmRoHvegWH6+jk1az7exWy+zCx/5PtAuN1fJbMdDWsbduMbGmKOIsnPMh6Bi" +
                "uR3N2sI9+MZ/2B6mFMMm5Gs+m1GqXLZggwrZilqtYRvatJXtuNV6zAGkKIxbMaph7oVHU24d6rWKjYixcaYDCXae6USa/nOr0KoqNqBDz7MRQR3gNpzVd2zF" +
                "4rzEnJWZ0TbKtGODlrAWbark0+jTETYi3I6zBUPq5XOY1J98ASW6mWUok+Fj2KFHWYn31cRqfK/jfApp1mOa8Yoq+Di+1HvcjJ/Vxy0Y0wDrUKpUrsG7epLl" +
                "OK4OVmBEn7ES4zrDanj1m1uECY1yI2qyCpZUp6/TbSzGDq3kA3hLlVyF/arjavyhr1iGeHuVqUCNLAvh94VpxPvEXbm+d1isSGYhqBaW4KJCfBDR9neuxXYt" +
                "Zy6O+TfbPK7wx9hh95CqmIMB7WUAkzrJezDXTvI+1OhOGryoTPoRYb9lAabbn3g3rrPnWYh4e5FFWGBjzb0I6C83GbW6gwsR1LNchK/1EjNQpySm4LJOMAPp" +
                "NsHko9MuNcnekBrpYEJBWoTbEP3YqFlMwJB20YP5dpJ++GycScdiO9dkwBc4klee/blvnW5yp3SMSbjR/spUZNrZBijRmBuJfb4cjXsP6n7Owi96lQmItv1M" +
                "xFJ7g0lFv9azCCHV8HpM6RCTMMcO8xZk2GvN7SjQaXfCKdW/7pTTpeWcgT4bMNa7TYkMQ5tSGI5B1XMGnlEcLzkL7AXGIm3RUV+WCamcV5zLepMRiLW9nIYE" +
                "O8jpyLLTzEycUxMnnLX60R1xGjSTZ51+PcILTra92kTgkhoYj3j7Kf9xPPYMxx2vHeOEU68r7qCzT+APzkH5OeL0KJ+jzog28ZyzWifdPudhDbkhZ78W8rRT" +
                "7fvbVHp77ArzBv4HhUlYRw==",
            // 每像素 12 个：粗层 rnd、粗层 posRand.xy、细层 posRand.xy、细层 rnd
            gpuHashes = "eNq9mXuM3FUVxz9Q20ILZvtYsBHKtKIpLYW1goV27jkXqVgh9AWxVqEd27TUamUDrZWH5RKjEloUDRokSsZo2vpeEyMoSq5QGkPUUBu0WDSTWPCtGwiR8Cj+" +
                "zu83s0vm1/HOkOofm9nJfvf+vud7Hvec88MPKrzo4AIHgw4WCOwU4puUcI7CPa74HFBCRVn2c4HPVIk3CfXLlPBpITQE+oX6AYFVCqcJ7BK40xE+pKBCuEVh" +
                "vDB0qdJ4WojPCvU3KCEIfqLC81V4SmCNwjOOuEiJS3WUTxPv/yqE04UwXgi3Cr3yp6+K36rEeyX/LOEfd4QViv+j0PBlfMveEfy/hTBPaFyhxCe64LNJCa9X" +
                "4n6h8eEu+HR5fvhXobEfo3CXEB4XwvWaxj8neHuW+W28dvQX5wlcqvA6IU5VwkUZt21lf7Xj/WLFb1GCPfPuzv4dOb9NnxT/nM9sJc5R+LzrqGcLH44I8WaF" +
                "c5T6qrK9A2co/oPd21vCPyMEO3+4Ci9IKV/qY5XGm5V4UIgfV8JyhZsd8SyFB3rHp/jHyUo8ToEqHHYlPcOQ4PeN6hPXKzzmiNm5oao94xms4t+lEAUuSPNJ" +
                "4cNDQtgv+HFK+KbkP9zt8CcpYfdR/PUlgfc6+IkQLtY0fqOD6QIfFZhQPr9l7wj+WoHNAtHhtylsVhrbFV5xBPufhD4p//KcUN+iNM7Nft8qSX3Y7ahNU2pz" +
                "lXhYoFGF9ythWPI8Kp3f5/KcDNl3f6H2fH5Sn3Y9DwlhoVLfIQxWjsJnVvZsL3ku5ZxT+E84uESIOySvXT3rk/BXWKvUrlI4tXlGAu/PUNjhiL8RwvNd4O8t" +
                "cI1rlcY1mvRX2Cf4rCYyR2BcF/pktYpalXBY8JkdPeNT+bJeiZcpfoNxdx3j4bXqWTlT6TtOGZ6m+OVpfdr5d8KP3Be3CgOLlcYdwnAtfX58wHoaIVwncCRd" +
                "r+Jbs9oWHI0xip+R1tMvVfxbFP6ZxfJwWs/KAoWzhIbF3dS0nrzg8t6qcorCfOlZn1T8WM9XN/5/csSn5JjzH7D6uU1p7BUGp6X9G7Pf+aUQtgpxXdq/9T7F" +
                "212K4g92UU+M/0uO8Ckh9Gvv+qfwF9pzhPCEED7yf7DX7JkgxI0KT7vy/btI4ICjZv3OnQKTBL6T9ePXK+Hbkjy/skfgcqXyoMChMt5PUcJXBa5S/PpmnTO7" +
                "Fzt49FX67xXiTUrYrASrQWcrrFWCat5nYf3BhlE9Y9bvsyK7p30VviAEqw1D1TR+klKzvvHLAk7gBCFMVoLpPCRl/JFMwx8L4T2KX6Ed9alnfwsXC+Gngl+l" +
                "1Bfa3SRJfLs+7fxL+rxkd6/CFCHektbHnslCgZNN9zSfYPVwjcB8haVlfxEWwGw3yifrCYPNhcHhLX/a9MxnoP2v0nOLEOcq4QQFV9aTnS6fjVp8+GHG+XOO" +
                "xnkKL7skvp1/uz4tPi3+2H091nIj0+gO6Ygf0XO2EqynyWo5vzv2eHY5/LpmLdkjaT2zvAvv1qIn/pEcez1/K5DN72GlEt6XjgcWaT6X2t8sJ9vtLeFnNWeF" +
                "vxX1LMnnlcLH0XYKH3PHHn+i3XVC2CHd4dv0aa+HJf1FiDcq4S+Cn6Sl+lzS58+OaHuNvVmcflLS+s8TuDKLEeutJnaRj9MVfpGdw0JY8hri7REp4nvAERZr" +
                "mk8qPlWIZt8GIa7pQs9lCqJgOXykCz63N59vM//bFE7SvF770xX+0IU+3xf4lRCyOOeLaf494xP8K/1KrU/zHizPpwR//04lWP5ldySnpvmEtyvhOoV6tdB7" +
                "uyNcbvs4JZx7FLzF8Bgl2F1xII3nkmYe9hVxEay/f1kKjpVy/Pt+xd+W3Y9PCpW1RW9mvVuYX9jebq/5lYeb+7UbyvqU+ExS/CbBzxUGr+7CX8scTFb8w0J9" +
                "tSbtjTco0XrD5YJflraXnVW87fZsz3GK9G5vAs8VSrB7d1+R68n4t13s3yXfK+S7joQ+0frqKdbPCPER6VmfjvF/v4PzpfjMdDP9wt7O+vAVye92b7XhtCKO" +
                "4oTO+dLCd2tv+LoQtyvRfLq42OuwvXM8tPB+ruKtnhvfX0vneGja21ipHLQea4Yr9u0JPBbDVwt+qhLHaVKf3K6s/wyZD8LEtP5DZyv1Q8LQPGXoHWl8/Jbg" +
                "s7kuzC2ekcKHHzTv4Kz/D7EL/5o/j1eizfrZLJPv1C2PHsp6wPuEyjrFZ/NS6/zalUr9eKV2phKt55hp+wWHz861uzyuLvKp5S+bj7lIC06rJfez7R2ZZX2U" +
                "FDPKPaN8Kpn+4X6hMVjERgpvs5Q/WfErjbfATCnmDHtfskRH+LTw9ZmK/5rgvyv5u49O+BZ//tHsYe4TGks0aS+2b77dEU/U/L1NEv+s5L2Pn1PEZTufdnvz" +
                "3cEapdZf6G+5mfdPtjPeXvbXwHRleI5SGatU7kr7tyJKpdKMnT0urb/F4DVK+ECWN7/vIh6yniHYjnejULsx7V/jarkYslzHdr4pfz1YpWZzi+2fG2k++TuR" +
                "xxbmNcV/o3d8Sn/bd8Xdgn9R8vci7fqP2NuqP1Y/vydgvcmj/wXf0t++72r2tOd3kS82g9jcbjuRGV3ob7sry60nq9TeqEl7/c+EYLvtrP8Pm6Rn/P9cn0R+" +
                "hWXNWeGzeW38D4UcQks=",
        ),
        TiCase(
            name = "ti5", w = 2400, h = 1080, window = intArrayOf(1700, 300, 40, 40),
            colorTime = 0.12f, flowTime = 777.7f, flowSpeed = 0.01f, lyricScrim = 0.0f, lowFreq = 0.0f,
            colors = floatArrayOf(0.4f, 0.05f, -0.1f, 0.55f, 0.1f, 0.02f, 0.35f, -0.06f, 0.04f, 0.6f, 0.0f, -0.05f),
            seed = floatArrayOf(5.5f, 1.4f, 4.8f), crest = floatArrayOf(3.0f, 0.5f, -0.07f), grainOffset = floatArrayOf(0.66f, 0.33f), metal = floatArrayOf(0.7f, 0.75f, 0.5f, 0.35f),
            // 窗口里按 LCG 挑的 160 个像素（pick，窗口内下标，第 0 行在下）
            expected = "eNotxG1MlQUcxuH0oNARNCdLnvv5/R85ibEJkkDNgAwxMMJF6nwdSlaay+YMasu2ijZnG01WViZxrMSBDD/oQgZuDkdh5QvqVChiMRDDSUnANMMQ13bi+nBl" +
                "MeSUsoBep4Q8Rp1PSLdfVWK53HLKyGHI+YhsBpxSlnHX2cNShp3drGbU+ZyVjDifUohP5RQyUeVs4AHto4B7zl7WMeJ8xmYmK8gmwhSk34rcGG8tw87HvI5f" +
                "X7OVMH0Vej/FROkgxUSG9qty/CIeVCVvEK4DvG8RbrXt4CFV8ar1aY+VEK0aSpimGn5PyZ//WEoxY04FHzJTh9nFdNXSyxZNsp1EqoYPiFAV7xGmSt7FpwOU" +
                "MVNHwILKsFKmqZZdRKiaxNgKS4zdTZRqCTJL9QTxVE8Fro7xJY7q+IJoHaWMCB2iEk8NfINUz6NWrnTbz8P6llrm6ATzLKin7RCejlONqwYOEqNjHGWumjiM" +
                "q0ZqiFE9jSToO3bGdQey4xqIVzP/X0esTnAEV8c5SZJO0USCWmgkoCZOkaqfaCFRP9BMvL7nJHFqppVUnaOVFJ3lCk/oApd5XOe5aHPcFrtIks7Qylz9SCcZ" +
                "ukwn6bpEO8lq5Y4tda/ZBq/OXeK1kaSzXCJBp+lhkdq4Sqba6QrMnlUV6CFNV+hnsTroI01tdJOsCwyRo98YJEudDLBQHdzkKf3CP+Spmzs8oy6GyVAHg6Tp" +
                "Z/7iSbUzRr56mWwv6Do+y9U1JliOerjPInUxxVapnyhboT9C9xNp+bqB3/J0nUmWratE2xoNEG0rdZMZtlx/Mt2e1w2m2nPqw7H1GsS1Ag2Rae9ohj1iL+o2" +
                "C7yNrs/b7pW7ad5sK9BtEuxljRBva3SLVNuke6TaKxolxTbqX5KtUHeZb+s1wjxbq79Jt826T6Zt0wTLsm3y2WLbKp8ttJc0Rp5tV7jl2msKs2dti3y2JPQy" +
                "e0t+W25vasr4K8Yvkt9W2Q5F2urQ6+xtTR1/YiDc2xf7HwzMGDk=",
            // 每像素 12 个：粗层 rnd、粗层 posRand.xy、细层 posRand.xy、细层 rnd
            gpuHashes = "eNqtmXuw3dMVxz8IgkjiFZFQJ5pGkiohESTnt9YOIkERpJJ45XonQRrPIMKmVKbaSTxb1epp0Ga8GrQanZjummpRo6a0DTUcbalWEdoa9Rjd67d/51xzfvf2" +
                "JzP+MCb3rrvPWt/1XWt91zpwtNCsKyyp07xAYbTAaoE/C+ys0EfxWyhursKDwpg5ChcK7gDBjxaC2fRTaicpjWkKYwR/jOIPUvxrAksFf6FCIyOco4QVQvit" +
                "4GYr4WDFPyywkeJGK/4ewb8k8B/Bf0/wNcUFwe8ndM1V3BlKc2ulOU0J85Qu86XC/64JSmOvGMcVGY2zlOYmSrhV8KsEf7PgHxTctsq0g5XGRYobqbg+ijtF" +
                "CRdV288cqTRHCAtGKLWXYmyHKQxUmKVwuLT9afk/eIjSdaTgHsgYM6n6/SU7KGvfEGp/EdzarNf3W/G6RwTeErrGKl2bVuPj/yr4IxQeyPA/EfymSjg3xv+y" +
                "wHFSype7X+jaXvFvC8H+O1FhqOAvE/i5lPKV+ztW8AcqbpiW/O+096cr0/ZW/EfCtAXV/vM1wZ+n+LEK20qy+ZlA34ywjZbwZLyA/X++wPpairflTyte45l/" +
                "RuBiJdS1Ml5nbx6lNCcq7i1h2QDF3SSsXaSsjZ9TqpeHM3gqy982TCrtt1TYRfDRL74j8KMMd53QcAqDsna+GCxwpeC/KvCi4DeOtbkyg8szeLQO71oNfwzP" +
                "GzOwuj2piHGUwK9l3e07/MG4vr/26k8J/y6F/T7m/y/TuyFygyGpvvz1gu9b1GnL/tUMdlf4l+CPVfxghTs/fXv/C4G9M5zl96ke8Lk2w03VNj7hM4q/w/5G" +
                "8S8IXJLBICEYVvspfkOFcwU/QWhGP7hO4N8CrwjYZ1fgGV4VuFdoxlxwhxAGKu5Mxf9R8D8WiPXNVIH/Cisj733smf6q1JPDXKU5RuF3GXxWaRjXqt6vwvNl" +
                "IVyi+NcFjlWaxysepbmTEjZQ/DgFhDBB85qi6LU+9gQ/twf7Ap+2/ZTIsd0inqsEt2+1/3ke/iawWMAwrMgXrp776NZL9W61FmYoHCUQZ1LJ/gnJexDWO83H" +
                "5wU3TwlnKyzSMv47xjg+ELjV8pxV5iusp/hbhfCo5D2xCk93uvXKDL++4rapxt//UAjW/0fF+vp2Vp3fswW+qLBWYOQnwKcTzwp8cp8mx5+fHHvjvmU+V8Vb" +
                "9X4YphD7uNtVqUU7t2PSN5wghD498HOi4p/M8OOV2g4KsR/5WMvsIPgnuvuVt9xGPcNmmvA8sshxL/Y2qzD9s0/6PBZkyb43PNcI/huC+32hu64RapsbTkJ4" +
                "TWjWlNpQLdnnGmE7xU1JdeLOUVhVh88JYaNufGymN+Yp764R1gwQLhmuHBv7NNdL/rf+AsHHOmrVo80s45TVUF7r18bfXVntPycofjOFW7LE7UVKONR+X881" +
                "X6c/fD7y4REhWB721Er/G28LTBTc+8KSCdX2YT1h4HyFaRNxg8r58ncLYZS284Xx6oMMNhX80fZ3CQvWZomzRyiuf3e8NVXcAqU5VHGH9xCv9Y6ZWdsf/4bg" +
                "t1JYUYflUva/w374ScZlYepyYeUrUuIzj6f5Vot9ANNJ05PfNVFqFyjuUaE2P9WmG64wQvBRL7f5/J7Q6Kf4pUJzsa7z+zwnuJVC6K+408r2YXzShwzMYGHC" +
                "B9PEmyjcXcY/GI//ntG8WKkNVlwt6qDts3yW8njWjX9hP+aQtFustZ8fV52vRuQnWynhI6Exp9rezxbc7smnfKZU5MtHHrNP6qEu7jlV+HC74E9VmKS4+dX4" +
                "uL5F7zMs+n0C/yPX7H3joovaM9i/hxZ73C495Nf2tf4C/QRv+sf6s72rSQuW+PPdDOIu5ZYJxB0gxBz4A5QQ90PO7OZ/y59guvC9DG+6+sZCC+2kMCz51Iln" +
                "3te+JfhJSq1vtf+hX5oZzjh8TJk/nXg2HhMGbqw8tY0y0HyOOc3fNS3Rv4yne1fw44XaQtOrWT7j2VdhV4E3pW3v35Fc7/jVQpiv1A7XfF+psg+ji8+ynrtB" +
                "73j6LYXG5IJvEUNvb0zRMp4FPi1700n+xaRNifuofZbpXSx/h3Xj6WO/x2aXzSCbwVbrIyX3z8caMJ1vO6KbZPjG/b9Whzlpb8k1kGmvgVLCs9PeRa3hbQ5j" +
                "HK6X/PH19Fbbn5sEv1xghhBqWm0fZ5E3XW86aY9P395/QeF8Besl9wlhkOYY2NzMd7sDEw7t973kWsO0NmcpPvLCGXcXF7pRbecQsD3kWaEZe7Z/Uwg3CCys" +
                "xh8XdfnzWd7XbVaX+PYHyXfpFt/oypJfM1IcwTTdAwJRk2F6zH4u0s2feyTf2Xkm+bfO/jAx54LdQ5ztKh3vr4x630cMmac0/9E7nowTuC3D2d5lfB6SbhWV" +
                "/LRddojiW3Ogt3hb9Tug4EHMid9V19n/kn2LP4W9W5j89z8VmjOSvvXnp97PoeV64USB9wWMd9dn1fm62nqMwDUR/7tSzx043fpcRqNvmc8168+2dw1TnOmC" +
                "DvsS/qelHYA9JJ9BVfaYT1dJfndxxsObU45MW4Yva4n/2N1lqhIWJA5gM2ma4i+12szafG7hs+xhYcla6w3CXXum/dJbT+sqencHPs3oq68JMy9VuqYLznb2" +
                "2YqzXWW4lPBpHGV3mTrhuWJnq4jX9hbmZKn/LYkxzRKIc9TynWv3VrzjBXdCiql5iO23Gd7y3Vu8Z6f7aO1iZYX5fFoGR9fx1sPtTrVzsdt12Ntu1HxBWHCm" +
                "0nVvwbl3MvwZglvTjQ9xb3RzBWf1slfaF/N7TSeeLXyeFxbEHdBdLfl9z3SPX/p/+GB3wDj7gvX+YYK/RQizeuC/9Xi7nd4gNAYrXdsqPhPC7ULT7gq2d/ZJ" +
                "Nxi7c9rctHthG5+6zUghjI0aeHUP8d5id5iPxWs98WnB2S49Rkt8yH08ojvemuE4W/NZ3WUcsl1ogNAV+5X7ZnGTeLY73rzP2y3M+oT9u5MPWwi1A7TNB3eZ" +
                "MNMpKxYptVMEf4Xkus/2W35TtvcHS36bbHwYdadppA4+dOJj9+Rpk9McW3le6rV+O7tfCw3TvR3v18amG72Pu4XVq5tV9MeTi727I1/spoT4Ox857f8p1fam" +
                "r22fb2RpN+/MbytfLT7bPd808/QMt0+1P7bjEne1YLc4mwdWI6szvOntBeX88vX4eU1J35PcWWj+OyX1sZndeLbftztmPyGYL3bbtL40sZgfo8r4s3Xx5hTB" +
                "n6v4WZLj21icNFwnP/PdelnSddbX7V7p7xP8hwLnlf23vPOrDGf6/cnqeP2fJNcbdhMMx38CPttO/aVUK/xAKv3P75+GX/QhvzfeL/kN1Vk8q7IS3zg5I4jt" +
                "GXZvlPyOaPHkfWPHHvJ7Ufq3vZ3P+Ar8w17F3cpmz/5Czeaq3b83kKT/O+K1+6r1EvsOwGq2Nz5wR0Ztcrpp53vHVwR/eXEvGaH4IxVO1Tb+dnNYZrP+EaE5" +
                "U6lZb7E73N6xp1rO61l+3+m098bPh4o7OvVKezcu3ZDyubNI8E8L/vuS7jlLU89eZnvZR5JrYbZMNxvD2+q9FG9h7x8q9sXHEh9tV7Hv+zrtw0FCzTRVYW93" +
                "v/xGMDXtN73Zt/GM3PSbFzty7EO57rB7zRVZ0tZ2f9lQ2vb5d5PLi1y+HvcNu9HdJvkN0m+Tam6F9YtWvHZX3l8JNreHZ+tsn+s922Oszkb3gM+Dxd/Vi+9A" +
                "Ouw74+3Ex75PsZ6Y95njtB2vmxD3op3SPSfX+rZvjtP/AVGx49c=",
        ),
        )
    }
}
