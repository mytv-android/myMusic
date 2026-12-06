package com.github.mytv.music.ui.player.stage

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.pow

/**
 * Latent 宿主背景（Folia @a82d000d 的 LatentBackground.tsx、colorPalette.ts，Paper Shaders 0.0.80 的 mesh-gradient、dithering）。
 *
 * 金标准怎么来的：
 * - 着色器：在 Chrome（WebGL2，片元 mediump 精度 23 位）里从 jsdelivr 载入 @paper-design/shaders@0.0.80 原版的
 *   vertexShaderSource、meshGradientFragmentShader、ditheringFragmentShader，按 ShaderMount 的做法铺两个三角形、
 *   设下面这些 uniform（mesh：fit contain、scale 1、grainMixer 0；dithering：fit none、scale 0.6、shape warp(2)、type 4x4(3)），
 *   readPixels 读回。像素按 readPixels 的顺序存（第 0 行在最下面），第 r 行第 c 列的 gl_FragCoord 是 (c + 0.5, r + 0.5)。
 *   mesh 存 RGB 十六进制；dithering 存每个像素是不是前景色（四个像素一个十六进制位，高位在前）。
 * - 取色：用 Node 24 直接跑 Folia 的 src/utils/colorPalette.ts（extractRepresentativeColorsFromPixels(pixels, 6)），
 *   输入是下面 [pixelImage] 按同一个整数哈希生成的 50×50 RGBA。
 */
class LatentBackgroundTest {
    private class MeshCase(
        val width: Int,
        val height: Int,
        val time: Float,
        val colors: IntArray,
        val distortion: Float,
        val swirl: Float,
        val grain: Float,
        val hex: String,
    )

    private class DitherCase(
        val width: Int,
        val height: Int,
        val pixelRatio: Float,
        val pxSize: Float,
        val time: Float,
        val front: Int,
        val back: Int,
        val bits: String,
    ) {
        fun isFront(index: Int): Boolean = (bits[index / 4].digitToInt(16) shr (3 - index % 4)) and 1 == 1
    }

    @Test
    fun meshGradientMatchesPaperShadersInChrome() {
        var worst = 0
        for (case in MESH_CASES) {
            for (r in 0 until case.height) {
                for (c in 0 until case.width) {
                    val i = r * case.width + c
                    val expected = case.hex.substring(i * 6, i * 6 + 6).toInt(16)
                    val actual = PaperShaders.meshGradient(
                        c + 0.5f, r + 0.5f, case.width.toFloat(), case.height.toFloat(), case.time, case.colors,
                        case.distortion, case.swirl, case.grain,
                    )
                    for (shift in intArrayOf(16, 8, 0)) {
                        val diff = abs(((expected shr shift) and 0xFF) - ((actual shr shift) and 0xFF))
                        worst = max(worst, diff)
                        assertTrue("mesh ${case.width}×${case.height} t=${case.time} ($c, $r) 差 $diff", diff <= 2)
                    }
                }
            }
        }
        println("MeshGradient 和 Chrome 的最大误差：$worst/255")
    }

    @Test
    fun ditheringMatchesPaperShadersInChrome() {
        var total = 0
        var differ = 0
        var worstMargin = 0f
        for (case in DITHER_CASES) {
            for (r in 0 until case.height) {
                for (c in 0 until case.width) {
                    val i = r * case.width + c
                    val value = PaperShaders.ditheringValue(
                        c + 0.5f, r + 0.5f, case.width.toFloat(), case.height.toFloat(), case.pixelRatio, case.pxSize, case.time,
                    )
                    total++
                    if ((value >= 0.5f) != case.isFront(i)) {
                        differ++
                        // 判得不一样的只能是正好落在 Bayer 阈值上的像素（GPU 和 CPU 的 sin 末位不同）
                        val margin = abs(value - 0.5f)
                        worstMargin = max(worstMargin, margin)
                        assertTrue("dithering ${case.width}×${case.height} ($c, $r) 离阈值 $margin", margin < 1e-3f)
                    }
                }
            }
        }
        println("Dithering 和 Chrome 判得不同的像素：$differ / $total，离阈值最多 $worstMargin")
        assertTrue(differ * 1000 <= total)
    }

    @Test
    fun warpThresholdsAreTheSmoothstepComparison() {
        // 相位到 π 整数倍的距离 ≤ 判定角，和 shape + k/16 − 0.5 ≥ 0.5 是同一件事（离阈值很近的除外）
        var phase = 0.0137f
        repeat(20_000) {
            phase += 0.3131f
            val shape = PaperShaders.warpShape(abs(kotlin.math.sin(phase)))
            val k = floor(phase / PI.toFloat() + 0.5f)
            val distance = abs(phase - k * PI.toFloat())
            for (level in 0..15) {
                val value = shape + (level / 16f - 0.5f)
                if (abs(value - 0.5f) < 1e-3f) continue
                assertEquals("相位 $phase 档 $level", value >= 0.5f, distance <= PaperShaders.warpThresholds[level])
            }
        }
    }

    @Test
    fun representativeColorsMatchFoliaInNode() {
        for ((name, expected) in COLOR_CASES) {
            val actual = representativeColors(pixelImage(name), 6).map { "#%06x".format(it and 0xFFFFFF) }
            assertEquals(name, expected, actual)
        }
    }

    @Test
    fun areaResampleAveragesEverySourcePixel() {
        // 100×100 左右两半两种颜色缩到 50×50：每格两个源像素宽，正好不跨界
        val argb = IntArray(100 * 100) { if (it % 100 < 50) 0xFF102030.toInt() else 0xFFF0E0D0.toInt() }
        val rgba = areaResampleRgba(argb, 100, 100)
        assertEquals(listOf(0x10, 0x20, 0x30, 0xFF), rgba.slice(0..3))
        assertEquals(listOf(0xF0, 0xE0, 0xD0, 0xFF), rgba.slice(49 * 4..49 * 4 + 3))
        // 128 → 50：一个源像素是 0.390625 格宽，第 24 格盖住源像素 61.44..64，其中只有 63 号是白的
        val stripes = IntArray(128 * 128) { if (it % 128 < 63) 0xFF000000.toInt() else 0xFFFFFFFF.toInt() }
        val mixed = areaResampleRgba(stripes, 128, 128)
        assertEquals(255f * 0.390625f, mixed[24 * 4].toFloat(), 0.5f)
        assertEquals(255, mixed[24 * 4 + 3])
        assertEquals(0, mixed[23 * 4])
        assertEquals(255, mixed[25 * 4])
    }

    @Test
    fun paletteFallsBackToMidnight() {
        val bg = 0xFF09090B.toInt()
        val primary = 0xFFF4F4F5.toInt()
        val secondary = 0xFF71717A.toInt()
        assertArrayEquals(intArrayOf(bg, bg, secondary, secondary, primary, secondary, primary, bg, primary), latentPalette(IntArray(0)))
        val a = 0xFF112233.toInt()
        val b = 0xFF445566.toInt()
        val c = 0xFF778899.toInt()
        assertArrayEquals(intArrayOf(bg, bg, a, a, primary, a, primary, bg, primary), latentPalette(intArrayOf(a)))
        assertArrayEquals(intArrayOf(bg, bg, a, a, b, c, b, bg, primary), latentPalette(intArrayOf(a, b, c)))
        // 多于四个时只用前四个
        assertArrayEquals(intArrayOf(bg, bg, a, a, b, c, a, bg, primary), latentPalette(intArrayOf(a, b, c, a, b, c)))
    }

    @Test
    fun colorMixRoundsLikeFolia() {
        // mixColors：Math.round 逐通道，0.5 进位
        assertEquals(0xFF050505.toInt(), latentMix(0xFF000000.toInt(), 0xFF0A0A0A.toInt(), 0.5f))
        assertEquals(0xFF010101.toInt(), latentMix(0xFF000000.toInt(), 0xFF010101.toInt(), 0.5f))
        assertEquals(0xFF0A0A0A.toInt(), latentMix(0xFF000000.toInt(), 0xFF0A0A0A.toInt(), 1.5f))
    }

    @Test
    fun softLightFollowsW3C() {
        for (cb in floatArrayOf(0f, 0.1f, 0.25f, 0.5f, 0.9f, 1f)) {
            assertEquals(cb, softLight(cb, 0.5f), 1e-6f)
            assertEquals(cb * cb, softLight(cb, 0f), 1e-6f)
        }
        // 源 > 0.5、底 ≤ 0.25 走多项式，> 0.25 走开方，两段在 0.25 处接上
        assertEquals(0.398336f, softLight(0.16f, 1f), 1e-6f)
        assertEquals(0.8f, softLight(0.64f, 1f), 1e-6f)
        assertEquals(softLight(0.25f, 0.8f), softLight(0.2500001f, 0.8f), 1e-5f)
        assertEquals(0.16f + 0.5f * (0.398336f - 0.16f), softLight(0.16f, 0.75f), 1e-6f)
    }

    @Test
    fun energyOnsetAndSpeedFollowFolia() {
        assertEquals(1f, latentBroadbandEnergy(1f, 1f, 1f, 1f, 1f), 1e-6f)
        assertEquals(0.5f.pow(0.55f), latentBroadbandEnergy(0.5f, 0.5f, 0.5f, 0.5f, 0.5f), 1e-6f)
        val mixed = (0.22f * 0.8f + 0.18f * 0.5f + 0.22f * 0.2f + 0.28f * 0.2f + 0.1f * 0.4f).pow(0.55f)
        assertEquals(mixed, latentBroadbandEnergy(0.8f, 0.5f, 0.2f, 0.2f, 0.4f), 1e-6f)
        // 起音：上一帧 × 0.84 和能量增量 × 7 取大
        assertEquals(0.7f, latentOnsetPulse(0.6f, 0.5f, 0.2f), 1e-6f)
        assertEquals(0.42f, latentOnsetPulse(0.5f, 0.6f, 0.5f), 1e-6f)
        assertEquals(1f, latentOnsetPulse(0.9f, 0.1f, 0f), 1e-6f)
        assertEquals(0.42f * 0.5f + 0.85f * 0.3f, latentBeatSpeedTarget(0.5f, 0.3f), 1e-6f)
        assertEquals(1f, latentBeatSpeedTarget(1f, 1f), 1e-6f)
        assertEquals(0.3f * 0.12f, latentShaderSpeed(0.3f, 2f, 1f, paused = true), 1e-6f)
        assertEquals(0.3f + (2f - 0.3f) * 0.25f, latentShaderSpeed(0.3f, 2f, 0.25f, paused = false), 1e-6f)
        assertEquals(2f, latentShaderSpeed(0.3f, 3f, 1f, paused = false), 1e-6f)
        // 每帧系数按帧间隔折算：一帧就是原值，30Hz 的一帧等于 60Hz 的两帧
        assertEquals(0.12f, latentEase(0.12f, 1f), 1e-6f)
        assertEquals(1f - 0.88f * 0.88f, latentEase(0.12f, 2f), 1e-6f)
    }

    @Test
    fun motionAccumulatesShaderTimeLikeShaderMount() {
        // 播放、没有声音：流速就是基础值，1 秒后 u_time = 流速
        val motion = LatentMotion(paused = false)
        repeat(60) { motion.step(1000f / 60f, false, 0f, 0f, 0f, 0f) }
        val frame = motion.frame(latentPalette(IntArray(0)))
        assertEquals(0.3f, frame.meshTime, 1e-4f)
        assertEquals(0.1f, frame.ditherTime, 1e-4f)
        assertEquals(1.04f, frame.saturate, 1e-6f)
        assertEquals(0.94f, frame.brightness, 1e-6f)
        assertEquals(2.5f, frame.pxSize, 1e-6f)
        assertEquals(0.55f, frame.ditherOpacity, 1e-6f)
    }

    @Test
    fun pauseEasesSpeedDownOverAboutASecond() {
        val motion = LatentMotion(paused = false)
        motion.step(16f, false, 0f, 0f, 0f, 0f)
        // 300ms 时间常数：一个时间常数后走了 63%，一秒多基本到 12%
        repeat(30) { motion.step(10f, true, 0f, 0f, 0f, 0f) }
        val expected = 0.3f * 0.12f + (0.3f - 0.3f * 0.12f) * exp(-1f)
        assertEquals(expected, motion.meshSpeed, 2e-3f)
        repeat(300) { motion.step(10f, true, 0f, 0f, 0f, 0f) }
        assertEquals(0.3f * 0.12f, motion.meshSpeed, 1e-4f)
        assertEquals(0.1f * 0.12f, motion.ditherSpeed, 1e-4f)
    }

    @Test
    fun loudMusicSpeedsUpAndDeforms() {
        val motion = LatentMotion(paused = false)
        // 安静一会儿再来一下重拍：起音把流速往上推
        repeat(30) { motion.step(1000f / 60f, false, 0.1f, 0.1f, 0.1f, 0.1f) }
        val calm = motion.meshSpeed
        repeat(6) { motion.step(1000f / 60f, false, 1f, 1f, 0.8f, 0.6f) }
        assertTrue("${motion.meshSpeed} vs $calm", motion.meshSpeed > calm + 0.5f)
        val frame = motion.frame(latentPalette(IntArray(0)))
        assertTrue(frame.distortion > 0.8f && frame.distortion <= 0.8f + 0.62f)
        assertTrue(frame.pxSize < 2.5f && frame.pxSize >= LatentTuning.MIN_DITHER_SIZE)
        assertTrue(frame.ditherLayerScale > 1.015f)
    }

    @Test
    fun smoothingIsFrameRateIndependent() {
        val at60 = LatentMotion(paused = false)
        val at30 = LatentMotion(paused = false)
        repeat(60) { at60.step(1000f / 60f, false, 0.7f, 0.6f, 0.4f, 0.2f) }
        repeat(30) { at30.step(1000f / 30f, false, 0.7f, 0.6f, 0.4f, 0.2f) }
        assertEquals(at60.power, at30.power, 1e-4f)
        assertEquals(at60.bass, at30.bass, 1e-4f)
        assertEquals(at60.mid, at30.mid, 1e-4f)
    }

    @Test
    fun rendererDitherMatchesTheShaderOnMostCells() = runBlocking {
        // 前景白、背景黑、不透明度 1，mesh 一律灰：前景格比背景格亮得多，读得出每格判成了什么
        val gray = 0xFF808080.toInt()
        val colors = intArrayOf(0xFF09090B.toInt(), 0xFF000000.toInt(), 0xFFFFFFFF.toInt(), gray, gray, gray, gray, gray, gray)
        var total = 0
        var differ = 0
        val setups = listOf(Triple(960 to 540, 2f, 0f), Triple(412 to 915, 2.75f, 9.7f), Triple(1280 to 800, 1.5f, 31f))
        for ((size, density, time) in setups) {
            val (w, h) = size
            val frame = LatentFrame(0f, time, 0.8f, 0.1f, 2.5f, 1f, 1.015f, 1.025f, Float.NaN, 1f, colors)
            val renderer = LatentRenderer()
            val out = IntArray(w * h)
            val cell = renderer.render(frame, w, h, density, out)
            val cols = renderer.cols
            val rows = renderer.rows
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val i = c - cols / 2
                    val j = rows / 2 - 1 - r
                    // 这一格中心在画布上的 gl_FragCoord（y 向上）
                    val value = PaperShaders.ditheringValue(w / 2f + (i + 0.5f) * cell, h / 2f + (j + 0.5f) * cell, w.toFloat(), h.toFloat(), density, 2.5f, time)
                    val front = ((out[r * cols + c] shr 16) and 0xFF) > 80
                    total++
                    if (front != (value >= 0.5f)) differ++
                }
            }
        }
        // 相位约 10dp 精确算一次、格间插值：只有离 Bayer 阈值很近的格子会判得不一样
        println("格子图点阵和逐格精确算判得不同：$differ / $total")
        assertTrue("判得不同的格子 $differ / $total", differ * 40 < total)
    }

    @Test
    fun rendererMeshMatchesTheShader() = runBlocking {
        val bg = 0xFF09090B.toInt()
        val night = intArrayOf(0xFF16133B.toInt(), 0xFF2D1C60.toInt(), 0xFF1B1B5C.toInt(), 0xFF332466.toInt(), bg, 0xFFF4F4F5.toInt())
        val bright = intArrayOf(0xFFECE4D8.toInt(), 0xFF776982.toInt(), 0xFFE14134.toInt(), 0xFFE56D63.toInt(), bg, 0xFFF4F4F5.toInt())
        val errors = ArrayList<Int>()
        for ((mesh, setup) in listOf(night to Triple(0f, 0.8f, 0.1f), bright to Triple(31f, 1.42f, 0.48f))) {
            val (time, distortion, swirl) = setup
            val w = 960
            val h = 540
            val density = 2f
            // 点阵不透明度 0：格子里就是 mesh 再盖 35% 底色
            val frame = LatentFrame(time, 0f, distortion, swirl, 2.5f, 0f, 1.015f, 1.025f, Float.NaN, 1f, intArrayOf(bg, bg, mesh[0]) + mesh)
            val renderer = LatentRenderer()
            val out = IntArray(w * h)
            val cell = renderer.render(frame, w, h, density, out)
            val cols = renderer.cols
            val rows = renderer.rows
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val i = c - cols / 2
                    val j = rows / 2 - 1 - r
                    // 格中心 → 屏幕（点阵图层放大 1.015）→ mesh 图层（放大 1.025）
                    val sx = (i + 0.5f) * cell * 1.015f / 1.025f
                    val sy = (j + 0.5f) * cell * 1.015f / 1.025f
                    val expected = PaperShaders.meshGradient(w / 2f + sx, h / 2f + sy, w.toFloat(), h.toFloat(), time, mesh, distortion, swirl, 0f)
                    for (shift in intArrayOf(16, 8, 0)) {
                        val m = ((expected shr shift) and 0xFF) / 255f
                        val o = ((bg shr shift) and 0xFF) / 255f
                        val want = floor((m + (o - m) * 0.35f) * 255f + 0.5f).toInt()
                        errors += abs(want - ((out[r * cols + c] shr shift) and 0xFF))
                    }
                }
            }
        }
        errors.sort()
        val mean = errors.average()
        val p99 = errors[errors.size * 99 / 100]
        // mesh 约 20dp 精确算一次、双线性插值：误差集中在颜色急转的地方
        println("格子图 mesh 和逐像素精确算：平均 ${"%.2f".format(mean)}/255，p99 $p99/255，最大 ${errors.last()}/255")
        assertTrue(mean < 2.0)
        assertTrue(p99 <= 20)
    }

    @Test
    fun stillFrameIsFrameZeroWithoutFilters() {
        val still = LatentFrame.still(latentPalette(IntArray(0)))
        assertEquals(0f, still.meshTime)
        assertEquals(0f, still.ditherTime)
        assertTrue(still.saturate.isNaN())
        assertEquals(1.025f, still.meshLayerScale)
        assertEquals(1.015f, still.ditherLayerScale)
        assertEquals(0.55f, still.ditherOpacity)
    }

    @Test
    fun renderCost() = runBlocking {
        // 只打印：电视 1080p（density 2，384×216 格）、低频最大时（点 1.65dp），和最坏的 density 1（768×432 格）
        val colors = latentPalette(intArrayOf(0xFF16133B.toInt(), 0xFF2D1C60.toInt(), 0xFF1B1B5C.toInt(), 0xFF332466.toInt()))
        for ((density, px) in listOf(2f to 2.5f, 2f to 1.65f, 1f to 2.5f)) {
            val renderer = LatentRenderer()
            val out = IntArray(1920 * 1080)
            var time = 0f
            fun frame() = LatentFrame(time, time / 3f, 1.1f, 0.3f, px, 0.7f, 1.03f, 1.035f, 1.2f, 1.02f, colors)
            repeat(40) {
                time += 0.05f
                renderer.render(frame(), 1920, 1080, density, out)
            }
            val n = 60
            val start = System.nanoTime()
            repeat(n) {
                time += 0.05f
                renderer.render(frame(), 1920, 1080, density, out)
            }
            val single = (System.nanoTime() - start) / 1e6 / n
            val start2 = System.nanoTime()
            repeat(n) {
                time += 0.05f
                renderer.render(frame(), 1920, 1080, density, out, parallel = true)
            }
            val parallel = (System.nanoTime() - start2) / 1e6 / n
            println("1920×1080 density $density 点 ${px}dp：${renderer.cols}×${renderer.rows} 格，单线程 ${"%.2f".format(single)}ms，两线程 ${"%.2f".format(parallel)}ms")
        }
    }

    /** 和 colors-golden.ts 同一个整数哈希。 */
    private fun hash(x: Int, y: Int, seed: Int): Int {
        var h = x * 374761393 + y * 668265263 + seed * 2147483647
        h = (h xor (h ushr 13)) * 1274126177
        h = h xor (h ushr 16)
        return h
    }

    private fun pixelImage(name: String): IntArray {
        val data = IntArray(50 * 50 * 4)
        for (y in 0 until 50) {
            for (x in 0 until 50) {
                val px = when (name) {
                    "gradient" -> intArrayOf(x * 5, y * 5, 128, 255)
                    "noise" -> hash(x, y, 1).let { intArrayOf(it and 255, (it ushr 8) and 255, (it ushr 16) and 255, 255) }
                    "blocks" -> {
                        val v = hash(x shr 3, y shr 3, 7)
                        val n = hash(x, y, 9) and 15
                        intArrayOf(((v and 255) shr 1) + n, (((v ushr 8) and 255) shr 2) + n, (((v ushr 16) and 255) shr 1) + 40 + n, 255)
                    }
                    "twoTone" -> if (x * x + y * y < 400) intArrayOf(230, 60, 40, 255) else intArrayOf(20, 24, 60, 255)
                    "alpha" -> hash(x, y, 3).let { intArrayOf((it and 127) + 64, ((it ushr 8) and 63) + 100, (it ushr 16) and 255, (it ushr 24) and 255) }
                    "gray" -> (hash(x shr 2, y shr 2, 5) and 255).let { intArrayOf(it, it, it, 255) }
                    else -> intArrayOf(12, 200, 90, 255)
                }
                px.copyInto(data, (y * 50 + x) * 4)
            }
        }
        return data
    }

    private companion object {
        /** Node 24 跑 Folia @a82d000d 的 colorPalette.ts 得到的 6 个代表色。 */
        val COLOR_CASES = mapOf(
            "gradient" to listOf("#3d3b80", "#bc3f80", "#97bc80", "#419680", "#39d680", "#d7bf80"),
            "noise" to listOf("#bd3e81", "#bebf80", "#413b40", "#3f37c2", "#41ba40", "#41bac5"),
            "blocks" to listOf("#232449", "#6b2450", "#661893", "#192c7d", "#6c3b97", "#1723a6"),
            "twoTone" to listOf("#14183c", "#e63c28"),
            "alpha" to listOf("#5e833e", "#9f843e", "#60849b", "#a2849d", "#5e83dc", "#9a84e1"),
            "gray" to listOf("#717171", "#e6e6e6", "#181818", "#a8a8a8", "#414141", "#c8c8c8"),
            "solid" to listOf("#0cc85a"),
        )

        val MESH_CASES = listOf(
        MeshCase(
            40, 24, 0f, intArrayOf(0xFF71717A.toInt(), 0xFFF4F4F5.toInt(), 0xFF71717A.toInt(), 0xFFF4F4F5.toInt(), 0xFF09090B.toInt(), 0xFFF4F4F5.toInt()),
            0.8f, 0.1f, 0.01f,
            "9c9ca29c9ca19c9ca29c9ca19b9ba09a9aa09a9aa099999f99999f97979d97979d96969c95959b95959b93939992929992929891919890909690909791919792929994949a94949a94949a" +
            "93939a9191988e8e958d8d94929299a4a4aab3b3b8b9b9beb9b9beb6b6bab5b5bab3b3b8b2b2b7b0b0b4b0b0b49d9da39d9da29c9ca19b9ba19b9ba19a9a9f9a9a9f99999f99999f98989e" +
            "97979d97979d95959c95959c93939a93939991919891919890909790909790909792929894949a95959b95959b95959b9393998f8f968d8d94919198a3a3a9b8b8bdc0c0c4bdbdc1b9b9bd" +
            "b7b7bbb5b5b9b3b3b7b2b2b6b1b1b69d9da29d9da29c9ca19c9ca29b9ba09b9ba19a9a9f9a9aa099999e99999f97979d97979d95959c95959b94949b939399929299919197909097909097" +
            "90909793939994949a95959c96969c96969c94949b9090978e8e958f8f96a4a4aac0c0c4c5c5c9c0c0c4bbbbbfb7b7bbb6b6bab3b3b7b3b3b7b3b3b79d9da29c9ca19d9da39c9ca19b9ba1" +
            "9b9ba09a9aa09a9aa099999f99999f97979d96969c96969c95959b94949a92929991919891919890909791919791919894949a95959c96969c96969c97979d94949b9191988e8e95919198" +
            "ababb0c8c8cbcacacec2c2c6bbbbbfb8b8bcb5b5b9b5b5b9b5b5b9b4b4b89d9da29d9da29d9da29c9ca19b9ba19b9ba09b9ba09a9aa099999e99999f97979d96969c96969c94949a929299" +
            "9292999090968f8f9690909790909792929894949a97979d97979e98989f97979d95959c9292998e8e9595959cbababecfcfd2cacacec0c0c4b9b9bdb6b6bab6b6bab6b6bab6b6b9b5b5b9" +
            "9e9ea39d9da29d9da29c9ca29b9ba19c9ca19a9aa099999f99999f99999f97979d96969c94949b94949a9191989090978f8f968f8f9690909792929995959c97979e99999f98989f99999f" +
            "97979e95959b919198909097a5a5abcccccfd0d0d3c4c4c8b9b9beb7b7bbb5b5b9b6b6bab7b7bbb8b8bbb6b6ba9d9da29d9da29d9da29d9da29c9ca29b9ba19b9ba199999f98989e97979d" +
            "96969c94949a9292999090978f8f968e8e958f8f9690909793939995959c98989e9a9aa09a9aa09a9aa09a9aa098989e94949b9191989d9da3c6c6cad5d5d8c7c7cbb8b8bcb2b2b7b5b5b9" +
            "b8b8bcb9b9bdbababeb8b8bcb7b7bb9e9ea39e9ea39d9da29d9da39c9ca19c9ca19b9ba199999f98989e97979d95959b9292999090978e8e958d8d948f8f9692929995959b97979e9a9aa0" +
            "9b9ba19b9ba19b9ba19a9aa099999f95959c95959ba0a0a6c7c7cbd5d5d8c6c6cab1b1b6aeaeb3b3b3b7b8b8bcbcbcc0bebec1bdbdc0bcbcbfb9b9bd9e9ea39e9ea39d9da29d9da29d9da3" +
            "9c9ca29b9ba199999f98989e94949b9191978f8f968c8c938c8c938e8e9593939a96969c99999f9b9ba19c9ca29c9ca29b9ba19b9ba198989f97979e9999a0b1b1b6d2d2d5d1d1d4bbbbbf" +
            "a8a8ada8a8aeb2b2b7bcbcc0c0c0c4c2c2c5c1c1c4bfbfc2bdbdc0bbbbbe9e9ea39e9ea39d9da29e9ea39d9da29d9da29a9aa099999f95959b8f8f968c8c938a8a918a8a928f8f96939399" +
            "98989e9a9aa09b9ba19d9da29c9ca29b9ba19a9aa099999f9c9ca2afafb4ceced1d3d3d6bdbdc2a6a6aca0a0a6a9a9aeb9b9bdc3c3c6c7c7cac8c8cac6c6c9c2c2c5c0c0c3bfbfc2bdbdc0" +
            "9e9ea39e9ea39e9ea39e9ea39d9da29d9da29b9ba197979d9090978b8b9388888f88888f8c8c9391919896969d9a9aa09b9ba19b9ba19a9aa09b9ba19a9aa0a0a0a6bababed3d3d6cfcfd2" +
            "b4b4b89f9fa59b9ba1a3a3a9b6b6bac5c5c9ceced1d0d0d2ceced0cacaccc6c6c9c3c3c6c1c1c3bebec1bdbdbf9f9fa39f9fa49f9fa49e9ea39e9ea39f9fa49d9da395959b8b8b9286868e" +
            "86868e8888908f8f9693939996969c99999f98989e98989f9999a0a7a7adc7c7cad4d4d7c1c1c5a5a5aa97979e9a9aa0a6a6abb9b9bdc9c9ccd3d3d6d6d6d8d6d6d8d1d1d3cccccec6c6c8" +
            "c3c3c5c1c1c4bebec1bdbdbfbbbbbe9f9fa39f9fa39e9ea39f9fa49f9fa49f9fa49e9ea495959b86868e81818984848c8989908f8f9693939a94949b94949b96969ca4a4aacccccfd4d4d7" +
            "b6b6ba97979e93939a9d9da3b0b0b5c2c2c6d2d2d4d9d9dbdddddfdcdcded7d7d9d0d0d2c9c9cbc4c4c6c0c0c3bebec0bebec0bcbcbfbcbcbebbbbbda0a0a59f9fa3a0a0a49f9fa49f9fa4" +
            "a0a0a5a0a0a698989f84848c7f7f8781818987878e8b8b928e8e958e8e9594949bb7b7bcd8d8dbbdbdc19292998e8e959b9ba1b1b1b6c9c9ccd6d6d8dedee0e1e1e2dfdfe1dbdbddd5d5d6" +
            "cbcbcdc5c5c7bfbfc1bbbbbdbababdbababcbababcb9b9bbb9b9bbbababc9f9fa49f9fa39e9ea39e9ea39f9fa3a0a0a5a1a1a7a1a1a78d8d947d7d867d7d8582828a86868e88888f8e8e95" +
            "bbbbbfd9d9dca3a3a988888f8f8f96a8a8adc5c5c8d4d4d6dddddee0e0e2e1e1e3dedee0d5d5d7cdcdcfc4c4c6bdbdbfb9b9bbb5b5b8b4b4b7b5b5b7b5b5b8b6b6b8b7b7b9b8b8bab6b6b9" +
            "9f9fa49f9fa39e9ea39e9ea39f9fa39f9fa4a2a2a7a7a7aca4a4aa88888f7b7b847d7d857f7f8786868db3b3b8d8d8da93939a87878e9f9fa4bcbcc0cfcfd1d7d7d9dbdbdddddddfdbdbdd" +
            "d6d6d7cbcbccc1c1c3bababbb5b5b7b1b1b3afafb2afafb1b0b0b2b1b1b3b3b3b5b4b4b6b4b4b6b5b5b7b4b4b6a0a0a59f9fa49f9fa39f9fa39f9fa39e9ea3a0a0a6a7a7acb6b6bbb4b4b9" +
            "94949b87878f8a8a92acacb2d6d6d994949a898990b1b1b5c8c8caceced0d1d1d3d5d5d6d5d5d7d0d0d2c7c7c8bdbdbeb5b5b7afafb1acacaeaaaaacaaaaacaaaaacaaaaacababadaeaeb0" +
            "afafb1b0b0b2b1b1b3b0b0b3b0b0b2a1a1a59f9fa4a1a1a59f9fa39e9ea39f9fa49e9ea3a3a3a8b0b0b5c3c3c7ceced1c4c4c8c5c5c9d5d5d8a1a1a785858cafafb3c1c1c3bebebfc1c1c2" +
            "c2c2c3c0c0c1b9b9bab1b1b3acacaea7a7a9a5a5a7a4a4a6a4a4a6a3a3a5a5a5a7a5a5a7a6a6a8a7a7a9a9a9aba9a9abaaaaacaaaaacababada9a9aba0a0a4a1a1a5a0a0a4a0a0a4a0a0a4" +
            "9f9fa39e9ea39f9fa5a6a6abb0b0b5aeaeb3b8b8bdbbbbbf9a9aa082828a97979dbbbbbdafafb0a3a3a49e9ea09f9fa09e9ea09d9d9e9d9d9f9c9c9e9c9c9e9c9c9e9c9c9e9e9ea09e9ea0" +
            "9e9ea09f9fa19f9fa19f9fa1a0a0a2a2a2a3a2a2a4a2a2a4a3a3a5a2a2a4a0a0a5a0a0a4a1a1a5a1a1a59f9fa39f9fa39f9fa39d9da1a0a0a5a6a6ac9d9da387878e8181897f7f8788888f" +
            "ababaea9a9ab93939584848680808284848689898b8d8d8f90909292929493939594949695959794949694949693939593939593939593939594949694949695959797979999999b9a9a9c" +
            "a1a1a5a2a2a6a1a1a5a1a1a5a1a1a5a0a0a49f9fa39d9da29d9da2a0a0a5a1a1a78989907f7f8783838a9393989e9ea18a8a8c7373756666686565676c6c6d7373757a7a7b7f7f81828284" +
            "8484868484868383858282847f7f817e7e807d7d7f7d7d7f7e7e808181828484868888898d8d8f919193939395a2a2a6a1a1a5a2a2a6a1a1a5a1a1a5a1a1a5a1a1a59f9fa39d9da19d9da2" +
            "9e9ea399999f84848c83838989898e7f7f826565675151534646484242434444464b4b4d52525458585a5e5e605f5f615f5f615f5f615e5e605e5e605f5f606161636565676c6c6d717173" +
            "7777797d7d7f83838588888a8d8d8fa1a1a5a2a2a5a2a2a5a2a2a6a2a2a5a2a2a6a1a1a5a1a1a5a0a0a49e9ea29c9ca09c9ca194949a86868d84848a79797c59595c4343453d3d3f3c3c3d" +
            "3a3a3c39393b3a3a3c3c3c3d3c3c3e3e3e4040404243434545454748484a4d4d4f53535559595b62626369696b71717278787a7f7f8084848688888ba3a3a6a3a3a6a2a2a5a2a2a6a2a2a6" +
            "a2a2a6a2a2a6a3a3a6a2a2a6a0a0a49d9da19b9ba099999e93939989898f84848978787c6060635050524e4e505454565c5c5d6060626161635f5f615b5b5c575758525254505052525253" +
            "5353555858595d5d5f62626469696b7070727676787d7d7f818183868688",
        ),
        MeshCase(
            24, 40, 7.25f, intArrayOf(0xFF16133B.toInt(), 0xFF2D1C60.toInt(), 0xFF1B1B5C.toInt(), 0xFF332466.toInt(), 0xFF09090B.toInt(), 0xFFF4F4F5.toInt()),
            1.42f, 0.48f, 0.01f,
            "221f5b211f5b201e5b1f1e5b1f1e5b1e1d5b1f1e5b1f1e5a201f5821205522214f2321452120391d1c2d1a192417171f16151c15151b15151a16151b16161b17171c19181e1c1b21201e5c" +
            "201e5c1e1d5c1e1d5c1d1c5c1d1c5c1c1c5b1d1d5b1e1e5b21205924225426254b25233d1f1e2d18172013131811111511111511101411111513131714141816161a19181d1f1d5c1e1d5c" +
            "1d1d5c1d1d5d1c1b5b1c1c5c1c1c5c1e1d5d201e5c23215c2a275d312e5b353254312f4423222c16161b1110140f0f120f0e110f0f1210101312121514141817171b1e1c5c1d1c5c1c1c5c" +
            "1c1b5c1c1c5c1c1c5c1d1c5c201d5d25205f2923602e2762352e653e376849436b4b47613635401c1c2014141712121510101310101312121514141718171b1d1c5c1c1c5c1c1b5c1e1d5d" +
            "1d1b5c1e1c5c231d5d281e5f2c1e602c1e5f2d1f602f21613226633a3068483f705a53785c596a3130361d1c2017161a15151816151918181b1e1d211d1c5c1d1c5c1d1c5d1e1c5d221c5d" +
            "271c5e2b1c5f2d1d602d1d602d1c5f2d1d602d1e5f2e2060312362362a6543396f544a7976718a5b59613332362626292524282525292a2a2e1f1c5c211d5e221c5d251c5e291c5f2c1d60" +
            "2c1c5f2d1d602d1d602c1d5e2a1d5a291d572b1f5a2f225e332762392d6742376e4e43777e78958987905f5e634e4e5249484d4a494e241c5d261c5e281d5f2a1c5f2c1c5f2d1c602c1c5f" +
            "2c1c5d261b542018491e17461f1948261d512e235a372c633f346b41366d4539704d41778a83a1adabb393929885848a7e7d83291e5f291d5f2b1d5f2c1c5f2c1c5f2d1d602a1c5a21194d" +
            "1c174419154018143d17143d18143e1e18462e24593f336a4337704336704438714e41789d98b1c2c0c8bababfb1b0b62a1d5f2b1d5f2c1c5f2c1c5f2c1c5f2a1c5b231a4f1e17471c1643" +
            "1b16421a164119154018143e17143c18143e251d4f3e336a42357040326f43357054487daba7bcceccd4cecdd32b1d5e2c1e602c1c5f2c1c5e2a1c5c271b56241a50211a4c211a4b201949" +
            "201a481f19471d18451c174318153e17143c1c1743382e6442357040326f483b755d5284b1acc1d2d0d82b1d5e2d1e5f2b1d5d2b1d5c291d5a281c57261c54251c52251c51251d50241c4e" +
            "241d4e221c4c221c4b201a481b164217143d18143d2e255843377040326f4c3f78695e8cb3afc32b1d5d2b1e5d2a1d5b291d5a291e5a291e58281e57281f57271e55271e54282054261f52" +
            "261f51251f50251e4f221c4b1e194619153f17133c251d4e4438703f316e4f427a7167932b1e5c2a1e5b291e5a291e59291f592a205a291f592920592920582a2058292057292056292156" +
            "292154282153261f50241e4e201b491a164117143c1f1a4743386f40326f4e4279291e5a291e5a291f59291f592920592a20592a215a2a215a2a225a2a22592a22592a22592a21582a2257" +
            "292156292154292253261f4f221c4a1b174216133c1e194645397040326f291f5a2a215a2a215a2a215a2a215a2b225b2b225a2c245c2c245b2b235a2b235a2b235a2b235a2b23592a2258" +
            "2a22562a2255282152262050221c4a1b164116133b241d4c4438702a205a2a20592a21592b225a2b225a2c245b2c245b2d255c2c245b2c255b2c255b2c255b2c245b2c245a2c245a2b2358" +
            "2a2257292254282152251f4f201b4819153f16133b332a5d2a20592a21592a22592b235a2c235a2c255b2c255b2e265c2e265c2d265b2e275c2d265b2d265b2d255b2c245a2c245a2b2358" +
            "2a2256292153272051231d4c1d184416133b1c18422a21582a22592b22592b235a2c245a2c255b2d255b2f275d2e265c2e275c2e275b2f285d2e265c2d265b2e265c2d255b2b23592a2257" +
            "292255282152251f4e201b4818143d17143c2a21582b22592c245a2c245a2d265c2d255a2d265b2f285d2e275c2f285c2e275c2f285d2e275c2e265b2d265b2d255b2c24592b23582a2255" +
            "29225326204f211c4919153f17143c2a21572a22582c245a2c245a2c255a2e265c2e265c2e275c2e275c2e275c2f285c2e275c2f285d2e275b2e275c2d255a2d255a2b23582a2356292253" +
            "272150221c4a1a164016133b2921562b23592b23592c245a2c245a2d255a2d265b2e275b2e275b2e275b2e275c2e275c2f285c2e275b2d265a2e265b2c24592c24582b245629225327204f" +
            "221c4919153f16133b2a22572a22572b22582b23582c24592d255a2d265a2e265b2e275b2e275b2f275c2e275b2e275b2e265a2d265a2d255a2d25592c25572b2455292252272150201b47" +
            "18143d18143d2820542921562a22562b23582b24582c24592d265a2d265a2e265a2e265a2e275b2e265a2d265a2d265a2e265a2c25582c24572b24562a2354282251241e4c1d194416133b" +
            "18143d271f532820532a22562b23572c24582b24582c24582d25592d265a2d25592d26592d265a2e265a2d25592d25582c25572c25562b24552a235327204f211b4819153f17143c1e1a44" +
            "261f51261f522820532921542922552a23562b23572d25592d25592d25592c25582c25582c25582c25582c25572c25562c25552a2453282150231d4b1c184216133b17143c27214e241d4e" +
            "251e4f261f502720522821532a23552a22552a23562b24572c25572b24562b24562c25562c25562c25552c25562a2453282251241f4d1e194519163e16133b1b1740302957221c4b231c4c" +
            "241e4e251f4f2620512720522821532922532922542a23542a23552b24552b24552b24542b24542a2453282251251f4d201b471a163f16133b17143c221d48372f5e201a48221c4a221c4b" +
            "231d4c241e4e251f4f2620502720512822522922532a23532a24542a24542a2453292352282250251f4d211c481b174117143c17143c1a163f2923503b33621e19451f1a47201a48211b49" +
            "221c4b231d4c241e4d26204f27215028215128225129225129225129235127214f251f4d221d491d184318153d16133b17143d1f1b452e28553d35631c18431d18441e1945201b47201b48" +
            "221d4a231d4b241e4c251f4d26204e27214f27214f27214f26204e241f4c221d491e19441a163f18143d18153d1a163f241f4a322b593f37651c18421c18431c18431e19451e1a46211c48" +
            "211c49221d4a231e4b241f4c251f4d25204d251f4c241e4b221d491f1a451b174118153e18153d18153d1d194329244f362f5c4139661a16401c18421b17411c18421d18431e1944201b47" +
            "211c48211c49241e4b231e4a231e4a231d49221e49201b461d18431a163f18153d18153d1c1841211d472c265238315e41396719153f19163f1a16401b17411b17411d18431e19441f1a45" +
            "201b46211c47221d49211c48201c47201c461d19431b174119163f19163e1a17401f1b4426214c302a553a3360433b6819163f19153e19163f1a163f1b17411c18421d19431d19441e1a45" +
            "1f1b45201c471f1b461f1b451e19431d19431b17401a163f1b17401d1942221e482a2550342d593d3562453e6a18153d19153e18153e19153e1a163f1b17401b17411c18421d19431f1b45" +
            "1f1a451e1a441e19431d19431c18411c18411c18411d1943211d4727224c2f295438325e3f3864463f6b19153e18153e18153e19163f19163f1a16401b17411b18411c18421d19431d1943" +
            "1e1a441d19431d19431c18421d19421e1a44211d4725204b2c2651332d583a345f413a6547406b19153e18143d19153e19163f1a17401a163f1a17401b17411c18411d19421d19431d1943" +
            "1d19431f1a441e1a43201c45221e4825204a2a2550312b5637305c3d3662433c6749426d18143d18153d18153d19153e19163f1a163f1a17401b18411c18421e1a431e1a431e1a43201b45" +
            "1f1b45201c46221e4825204b2a244f2f2954352f5a3a335f403964443d6849416c18153e18153e19153e1a163f1a163f1a163f1c18411b18411c18421d19431e1a431f1b44201c45211d47" +
            "241f4926214b29244f2d2853322c5837315c3e3762413a66463f6a49416c",
        ),
        MeshCase(
            36, 36, 123.4f, intArrayOf(0xFFECE4D8.toInt(), 0xFF776982.toInt(), 0xFFE14134.toInt(), 0xFFE56D63.toInt(), 0xFF09090B.toInt(), 0xFFF4F4F5.toInt()),
            0.8f, 0.1f, 0f,
            "d29e98d2a49ed3aaa4d5b1abd7b8b2d9bfb8dbc6bedecbc3dfcec6e0d0c7e1d0c7e1cfc6e0ccc3dfc6bdddbdb4dcb0a8db9f96dc8980dd7268df5e53e05145e14c40e14c40e25348e36359" +
            "e4786fe68a83e79994e8a6a1e9b2afebbfbceccccaeed7d6f0e0dff0e5e5f1e8e8d1aaa5d2b0abd4b7b1d6beb8d9c5bedccbc4dfd1c8e1d4cbe2d6cde2d6cde2d6cce2d4cae1d0c7dfcac1" +
            "ddc2b9dcb8afdbaca3da9c94db8a81dd746bdf6056e05348e14e42e15044e25b50e46f66e5857de79690e8a39ee9b0aceabcb9ecc9c7eed5d4efdfdff1e5e5f1e9e9d0b3afd2bab5d5c1bb" +
            "d8c8c1dccec7dfd3cbe0d5cde1d6cee2d7cee2d7cde2d5cce0d1c8decac1dbc0b8dab6aed9aca4d9a39cd99a93da9088db837add7168df6055e15449e15145e2564be3685ee57f77e6928c" +
            "e8a19ce9ada9eabab7ecc7c5eed4d2efdedef1e6e6f1eaead1bcb7d4c2bdd8c9c3dbcfc8ded3cbdfd4ccdfd4ccdfd4cce0d5cce0d4cbdfcfc7dcc6bed8bab2d6ada5d6a29bd79a93d9958e" +
            "da918adb8c84dc857ddd7b72de6d63e05e54e1554ae2564ae36258e57a71e68f89e89f9ae9aca8eab8b5ecc5c3eed2d1efdeddf1e6e6f2eaebd2c2bed6c9c3d9cec7dbd1cadbd1cadad0c9" +
            "dbd0c9ddd2caded2caddcec6dac6bed7b8b1d4a9a3d49d97d69891da9892dd9b95df9c96e09892df8e87df837bdf766de0695fe15d52e2594ee36156e5766ee68e87e89f9ae9aca8eab8b4" +
            "ebc4c2edd2d0efddddf1e6e6f2ebebd4c7c2d7cbc6d8cdc7d6ccc6d4cac5d5cac5d8cdc6dacec7dacdc5d9c8c0d6bfb7d3b1aad2a29bd49791d79690dc9e99e2ada9e6b9b6e8bcb9e7b2ae" +
            "e49d97e2867ee1746be1665ce25e54e36358e5766de78f88e8a09be9ada8eab8b5ebc4c2edd1d0efdeddf1e6e7f2ececd3c8c3d2c8c3cfc5c1cdc2bfcdc2bfcfc3c0d1c5c1d3c6c1d4c6c0" +
            "d4c3bdd3beb7d2b3add1a49dd2968fd6938ddd9f9ae4b7b4eacccbedd7d6eed7d6ecc6c4e7a49fe3847de27067e2655be3685ee57a71e7928be8a39de9afaaeab9b6ecc5c3eed2d1efdede" +
            "f1e7e7f2ecedccc1bfc7bcbcc3b8b8c1b5b7c0b5b6c1b5b6c1b5b5c2b5b5c4b6b6c7b9b7cbbbb7ceb9b3cfada7d09a94d48f89db9b96e5bab7ecd4d3efe2e2f1e7e7f0e1e0ecc6c4e79a94" +
            "e47c73e36e64e47066e6817ae89791e9a7a2e9b1adeabcb8ecc7c5eed4d2f0e0dff1e8e8f2ededbeb2b5b7acb0b3a7adafa3a9ab9ea6a79aa3a396a0a1939ea1949ea799a1b2a3a8c1b0af" +
            "cbb4afcea29cd28e88db9a94e6bfbcedd9d8f0e6e6f2ececf2eaeaefd8d7e9aca7e5867ee4766ee57a72e78d86e8a09ae9aca7eab5b1ebbebceccac8eed6d5f0e2e1f2eaeaf2eeeeaca0a8" +
            "a699a3a0939e9a8c9a9486958f81928b7d8f897b8d897b8d8c7e8f958694ab9ca2c4b0aecca39dd38c86dea29ee9cbc9eedcdcf1e7e7f2eeeef2ededf0dcdbeaafabe68b84e58078e78981" +
            "e89a95e9a8a4e9b1adeab9b6ebc2c0edcdccefd9d9f0e4e4f2ebecf2eeef9c8f9c9688979082938a7d8f86788c83758a8273888173888173888475898b7d8ea5969ec5afabce958fd8918b" +
            "e6bebbecd4d3eedcdcf1eaebf3eff0f2ebecefd2d0e9a5a0e78c85e78c85e89a94e9a7a3e9b0ace9b6b3eabdbaebc6c4edd2d0efdeddf1e7e7f2ededf3efef8f82938a7c8f86788b827489" +
            "8072877f71877f70867f7086807186837588918291baa8a8cc9d97d68d86e5bab7eacecdeacfceefe3e3f3eff0f3eeeff0dfdeebb7b4e89992e8948de89e98e9a9a5e9b0ace9b5b1e9bbb7" +
            "eac2bfeccccaeed7d6f0e2e2f2eaeaf2eeeef3eff086798c8375898072887f71867e70867e70867e70857f70868173878e7f8fb8a6a6cc9993d88f89e6bfbce8c6c4e7c2c0eedfdff3f0f0" +
            "f3efeff0dfdeecbbb7e99f9ae89c96e9a5a0e9ada9e9b2aee9b5b1e9b9b6eabfbdebc8c6edd2d1efdeddf1e7e7f2ecedf2efeff2efef8173887f71877e70867e70867e70857e70857f7086" +
            "827387938391bfa9a6cf8d86dd9d97e7c2c0e5b6b3e6bdbaf0e7e7f3f0f1f2ececefd6d4ebb4b0e9a39ee9a6a1e9ada8e9b1ade8b3afe8b5b2e8b9b6e9bebbeac6c4eccfceeedad9f0e4e4" +
            "f1eaebf2eeeef2efeff2eeee7f71867e70867e70857e70857e70857f70868475889f8f98c5a39ed48780e2afabe5b7b4e2aaa5eacccbf3eff0f3eff0f1e2e2edc6c3eaaeaaeaaaa6eaafab" +
            "e9b2aee8b3afe8b4b0e7b5b2e7b9b6e8bebbeac5c3ebcecdeed9d8f0e2e2f1e9e9f2ededf2eeeff2eeeef1ebec7e70867e70857e70857e70857f7186867889ac999dca948fd98c86e4b2af" +
            "e2a6a1e3aeabf0e5e5f3f0f1f2eaeaefd3d2ecbab7ebb1adeab3afe9b4b1e8b4b0e7b4b0e6b4b1e6b6b3e7bab7e8bfbde9c6c4ebcfceedd9d8efe1e1f1e8e8f2ececf2edeef2ededf1ebeb" +
            "efe6e77e70857e70857e70857f718688798ab19d9ecd8b84db928ce2aaa5e09e99e7c0bef2efeff3eff0f1e0e0edc8c6ecbab6ebb7b3e9b7b3e8b5b2e7b4b1e6b4b1e6b5b2e6b8b5e7bcb9" +
            "e8c2c0eac9c8ecd2d1eedbdaefe2e2f1e8e8f1ebecf2ecedf1ececf0e9eaefe5e6eddfdf7e70857e70857f7185877889af999bcd8881dc8f89e19f9ae09b95eacdccf3f0f1f3edeef0dad9" +
            "edc6c4ebbdbaeabab7e8b8b5e7b6b3e6b5b2e6b6b3e6b8b5e6bcb9e7c1bee9c7c5eacfcdecd6d6eededef0e4e4f1e8e8f1eaebf1ebebf1eaeaf0e7e8eee3e3ecdddde9d6d67e70857f7085" +
            "837487a39095c88b85da8780e09792df9590e9cbc9f3f0f1f3edeef0dbdaedc9c7ebc1beeabdbae8bab7e7b9b6e6b9b6e6bab8e6bebbe7c2c0e9c8c6eacecdecd5d4eddcdbefe2e1f0e6e6" +
            "f0e8e9f1e9eaf0e9e9f0e7e8efe4e4ede0e0ebdadae8d3d3e5cccb7e6f84807185907f8cbc9390d67e76de908ade8d87e4b5b2f2eeeff3eff0f1e1e1eed0ceecc6c4eac1bfe9bfbce8bebb" +
            "e7bfbce7c1bfe8c5c3e9cac9ead0cfecd6d5eddcdbeee1e1efe4e5f0e7e7f0e8e8f0e8e8efe6e6eee4e4ede0e0ebdcdce9d6d6e6d0cfe3c8c7e0c0bf7e7084837485a38d91cd7f79db837c" +
            "de867fde958feededef3f0f1f2ebebf0dbdaedcfcdebc9c6eac6c4e9c6c4e9c7c5eacbc9eacfcdebd4d3edd9d8eededdefe2e1efe4e4f0e6e6f0e7e7efe6e6efe5e5eee2e3eddfdfebdcdc" +
            "ead7d7e7d2d1e5cbcae1c4c3debdbbdab5b37f7083877786b08e8cd57971dd827bdc817ae1a49ff1ebecf3f0f1f2e9e9f0dcdceed3d2ecd0ceecd0ceecd1d0ecd5d4edd9d8eedddceee0e0" +
            "efe3e3efe5e6f0e6e7efe6e6efe5e5eee4e4ede1e1ecdedeebdbdae9d7d6e7d2d1e5cdcce2c6c5dfc0bedcb8b6d8b1afd5aba87e6f828a7985b88682d9776fdd7c75db7f78e2aba7f2edee" +
            "f3f0f1f2ebecf0e2e2efdcdbeedad9eedbdbeededeefe1e1efe4e4f0e6e6f0e7e8f0e8e8f0e7e7efe6e6eee3e3ede1e0ecddddeadad9e9d6d5e7d2d1e5cdcce3c7c6e0c1c0ddbbb9dab4b2" +
            "d6adabd3a7a5cfa29f7e6f818a7882ba807cda766edd7870db7c74e0a39ff1eaeaf3f1f1f3eff0f2eaeaf1e6e6f0e5e5f0e6e6f1e8e8f1e9eaf1eaebf1eaebf0e9e9f0e7e7efe4e5ede1e1" +
            "ecddddeadad9e9d6d5e7d1d0e5cdcce3c7c6e0c2c0ddbcbadab5b3d7afadd4a9a7d0a3a1cd9e9bca9a977d6d7f86747fb67e79da746bdd756cda776fdc918ceddbdaf3f0f1f3f1f2f3eff0" +
            "f2eeeef2ededf2edeef2edeef2edeef2ecedf1eaebf0e7e8eee4e4eddfdfebdadae9d6d5e7d1d0e5cccbe3c7c6e0c2c0debcbadbb6b4d8b0aed4aaa8d1a5a2ce9f9dcb9b98c89794c59390" +
            "7c6c7e806f7ba97b78d97269de736ada736bd8807ae3b4b0f1e9e9f3f0f1f3f1f2f3f1f2f3f0f1f3f0f1f2eff0f2eeeef1ebebf0e7e7eee2e2ecdcdce9d7d6e7d1d0e5cccbe3c7c5e0c1bf" +
            "debcbadbb6b4d8b0aed5aba8d2a5a2cea09dcb9b98c89794c69491c3908dc18e8b7a6b7c7b6b79957476d47169de7168db7068d6766ed98c86e6c1bff0e7e8f3eff0f3f0f1f3f0f1f2eff0" +
            "f2edeef1eaeaefe5e5eddedeead7d7e7d0d0e5cac9e2c5c3e0bfbeddbab8dbb4b2d8afadd5aaa7d2a5a2cfa09dcc9b98c99794c69491c3908dc18e8bbf8b88bd8986796979786877816b70" +
            "c2716bdd7067dd6f66d57068d47972d98f8ae3b7b4ecd8d7efe5e5f0e8e8f0e7e7efe3e3edddddead5d5e7cdcce4c6c5e1c0bedfbbb9dcb6b4dab1afd7acaad4a7a5d1a3a0ce9e9bcb9a97" +
            "c89693c69390c3908dc18d8abf8b88bd8986bb8784ba858278687776667475646e9a6c6ad86e66de6f65d96e65d17069d17a73d58a84dca09ce2b7b4e5c4c2e6c8c6e5c7c5e3c2c0e1bbb9" +
            "deb6b4dcb2b0daafacd8aba8d5a7a4d2a3a0d09f9ccd9b98ca9895c89491c5918ec38f8cc08c89be8a87bc8885bb8683b98481b88380b6817e77667574647271606d776064bf6c66dd6e65" +
            "dd6d64d36c64cc7069cd7871d0827cd48d88d79893d99f9bd9a39fd8a4a0d7a3a0d6a29fd4a09dd29e9bd09c98cd9996cb9793c99490c6918ec48f8cc18d89bf8a87bd8885bc8783ba8582" +
            "b88380b7827fb6807db57f7bb37d797665737262706e5f6b6a5962855e5ed26c64de6d64db6c63ce6b63c86e67c8756fca7c77cc837ece8984cf8e89cf918dce938ecd938fcb928eca918d" +
            "c8908cc68e8bc48d89c28b87c08986be8884bc8683ba8581b98380b8827fb6807db57f7cb47d7ab27c78b17a76b0787475647171616d6d5d69675762645156995f5cd76c63dd6c63d86b62" +
            "ca6961c36c65c3726cc47873c57d78c6827dc68580c68682c58783c38783c28783c08783bf8682bd8581bc8480ba837fb9827eb8817db67f7cb57e7bb47d7ab37c78b17a77b07875af7673" +
            "ad7471ab726e75636f705f6b6c5b666556605d4e56614a4ca8605bd96b62dd6c62d76a61c76760bf6962be6e68be736ebe7772be7b76be7d78be7e7abd7f7bbb7f7bba7f7bb97f7bb87e7b" +
            "b77e7ab67d7ab47c79b37b78b27a77b17975b07774af7672ad7470ac726eaa706ca86d6aa66b6874626e705e696b5a6464545e5c4d565243495d4344ad5e58d76a61db6b62d76960c7655e" +
            "bc655eb96863b86d67b8716cb8746fb77671b77773b67874b57874b47874b37874b27774b17773b07672af7571ae7370ad726eab706daa6e6ba86c69a66a67a46864a26662a0646074626d" +
            "705e686a596364535d5c4c5551434a47383d563b3ca65954d46860d96a61d76960ca655dbc625bb5635db36660b36964b26c67b26d69b16f6ab06f6baf706cae706cad6f6bac6f6bab6e6a" +
            "aa6c69a96b67a76966a56864a36662a164609f625e9d605d9b5f5b985d5a74626c705d676b596264535c5c4c5452434a45383e3c2e324b3233934f4bcb645cd5685fd6685fcd655dbf6159" +
            "b45e58af5f59ad605bac625dab645fab6560aa6561a96561a76561a66460a5645fa3635ea1615d9f605c9d5e5a9b5d59985b57965a569458559157548f5753",
        ),
        )

        val DITHER_CASES = listOf(
        DitherCase(
            96, 60, 2f, 2.5f, 0f, 0xFFFFFFFF.toInt(), 0xFF000000.toInt(),
            "00000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000f8000f83e0f8000000000000f800" +
            "0f83e0f8000000000000f8000f83e0f8000000000000f8000f83e0f8000000000000f8000f83e0f80000000000000000000000000000000000000000000000000000000000000000000000" +
            "0000000000000000000000000000000000000000000000000000000000000000000003e0f800000000000000000003e0f800000000000000000003e0f800000000000000000003e0f80000" +
            "0000000000000003e0f80000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000" +
            "00f8000f8000f83e0f80000000f8000f8000f83e0f80000000f8000f8000f83e0f80000000f8000f8000f83e0f80000000f8000f8000f83e0f800000000000000000000000000000000000" +
            "000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000003e00000000000000000000003e00000000000000000000" +
            "003e00000000000000000000003e00000000000000000000003e00000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000" +
            "0000000000000000000000000000000000000f8000f8000f8000f80000000f8000f8000f8000f80000000f8000f8000f8000f80000000f8000f8000f8000f80000000f8000f8000f8000f8" +
            "00000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000003e000000000" +
            "00000000000003e00000000000000000000003e00000000000000000000003e00000000000000000000003e000",
        ),
        DitherCase(
            81, 123, 1.37f, 1.65f, 13.3f, 0xFFFFFFFF.toInt(), 0xFF000000.toInt(),
            "ffffffffffffffffffffffffffffffffffffffffffffffffffffffffffffe7ffffffffffffffffe7f3fffffffffffffffff3fe7fffffffffffffffffff3ffffffffffffffffffe03ffffff" +
            "ffffffffe7f301fffffffffffffff3f980fffffffffffffff9fcf39ffffffffffffffffff9cffffffffffffffffff001fffffffffffffffff800fffffffffffffffffc399fffffffffffff" +
            "fffe1ccfffffffffffffffff00003ffffffffffffff980001ffffffffffffffcc0000ffffffffffffffe780c07fffffffffffffffc0603fffffffffffffff8000003fffffffffffffc0000" +
            "01fffffffffffffe1c0e673fffffffffffff0e07339fffffffffffff80000003ffffffffffffc0000001ffffffffffffe0000000fffffffffffffc0603019ffffffffffffe030180cfffff" +
            "fffffffc00000000cffffffffffe0000000067ffffffffffce070381ccffffffffffe70381c0e67fffffffffc000000000067fffffffe000000000033ffffffff000000000019ffffffffe" +
            "030180c06031ffffffff0180c0603018fffffffe00000000000019fffe730000000000000cffff39e73381c0e073198fc7e33399c0e070398cc7e3f19e000000000000000e070f00000000" +
            "000000070387800000000000000381c3f980c06030180c063319fcc06030180c0603198cff8000000000000000007fc000000000000000003fffcce070380c0663319fffe670381c060331" +
            "98c31ff000000000000000018ff80000000000000000c7fc00000000000000019fffe030180c06030180cffff0180c06030180c018cffe000000000000000c67ff0000000000000019ccff" +
            "f3381c06030180cce67ff99c0e030180c06000c7ff000000000000000063ff800000000000000031ffc0000000000000ce673fffcc06030180c067339fffe6030180c060006033fffc0000" +
            "000000003019fffe00000000000ce6733fffce030180c06673399fffe70180c06033399ccffff380c0603018000018cffe000000000000000c67ff0000000000673399cffff30180c00033" +
            "99cce7fff980c060000000000cc67f0000000000000006633f800000000673399cce7fff98c06033399cce673fffcc6030199cce67339fffe630180c00000000031ffc0000000000000001" +
            "8ffe00000033980ce67339ffc6603019cc0673399cffe330180000000000019fffe000000000000000cffff00003399cce673398fffe30199cce673399cc7fff180cce673399cce63fff8c" +
            "06000000000000e67ff800000000000000733ffc00180c0603019cc663fff80c06030180ce6331fffc000000000000006733ffc00000000000003399ffe01cce670399cc66331ffc0e6733" +
            "81cce633198ffe073399c0e673198cc7ff00000000000000001cffe0000000000000000e7ff006033980c0603198cff803019cc0603018cc67fc00000000000000000ce600000000000000" +
            "0006730e070399c0e030198cc7870381cce070180cc663c381c0e670380c066331e00000000000000000000000000000000000000000000000c06030180c06300000006030180c06031800" +
            "00000000000000000000000000000000000000070381c0e673180c06630381c0e073398c06033181c0e070399cc6030198c000000000000000000000000000000000000000000000000000" +
            "18cc00030000000000000c660001800000000000000000000000000000000000000000000000000000000000000",
        ),
        DitherCase(
            63, 63, 2.75f, 2.5f, 2f, 0xFF2D1C60.toInt(), 0xFF09090B.toInt(),
            "0fe00001fc00001e1fc00003f800003c3f800007f00000787f00000fe00000f000000000000000000000000000000000000000000000000000000000000000000000000000000000000000" +
            "000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000" +
            "00000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000001fc00003f800003c3f800007f00000787f00000fe00000f0fe00001f" +
            "c00001e1fc00003f800003c3f800007f0000078000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000" +
            "000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000000" +
            "0000000000000000000000000000000000000000000000000000000000000000000000fe03f81fc00001e1fc07f03f800003c3f80fe07f00000787f01fc0fe00000f0fe03f81fc00001e1f" +
            "c07f03f800003c3f80fe07f000007f800000000000000f000000000000001e000000000000003c000000000000000",
        ),
        )
    }
}
