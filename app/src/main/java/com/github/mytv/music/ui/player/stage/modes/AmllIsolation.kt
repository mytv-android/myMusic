/*
 * AMLL (Apple Music-like Lyrics), https://github.com/amll-dev/applemusic-like-lyrics
 * Copyright (C) the AMLL contributors (amll-dev)
 * Modified for myMusic on 2026-12-01 (Kotlin / Jetpack Compose rewrite); the changes are listed below.
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published
 * by the Free Software Foundation, version 3 of the License.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
// 2026-12-01 myMusic 改写：取自 AMLL core（@4d8e0270）的 packages/core/src/bg-render/isolation/（index.ts、isolation.frag.glsl、
// isolation.vert.glsl）；着色器本身是 Storyteller-Studios/Cirrus（Apache-2.0）src/Cirrus/Resources/Isolation.cs（IsolationEffect）的
// WebGL1 移植，后者又移植自 Storyteller-Studios/Isolation（MIT）的 ShaderTest.UWP/Shaders/effect.hlsl。取色见 AmllPalette.kt。
// 照原样：封面取四个主色（auto、dominant），按每张封面洗一次的顺序排到四角，转成 OkLab；换封面时 1000ms smoothstep 过渡，
// 进度按渲染时钟走（暂停、减少动画、限帧时和画面对得上），从当前帧的实际颜色接着过渡；没有封面时过渡到中性深色 DEFAULT_COLORS；
// 每张封面重掷随机量（三个相位、波纹频率 / 幅度、流速和方向、渐变轴倾角、角度抖动）；流动时间 += 帧间隔 × flowSpeed（1）、
// 单帧最多 250ms；选项默认值 lightWave 关、dithering 开、paletteAlgorithm auto；渐变噪声、两道正弦扰动、OkLab 混色、lightWave 逐行照搬。
// 改动：画面是平滑渐变，不在 GPU 上逐像素画，而是每帧在 CPU 上算进长边 160px 的小图、双线性放大铺满，所有 Android 版本同一条路；
// gl_FragCoord 的 y 从下往上数，算小图时按行翻过来；屏幕空间抖动（±0.5/255 的噪声）放大后就成了色块，不搬；
// 渐变噪声的格子哈希只取决于格子坐标，每帧先算好用到的至多八个格子再逐像素查（结果不变）；哈希是 fract(sin(x) × 43758.5453)，
// GPU 的硬件 sin 在 x 上百时就差出 1e-5、乘完整个变样，上游在不同显卡上的噪声布局本来就不同，这里按精确的 float sin 算；
// 逐像素的 sin / cos 用取模后的多项式（误差 < 1e-7），sRGB 编码查 4096 档的表（误差 < 0.0001）；
// 每张封面的随机量用封面地址做种子（同一张封面每次一样，和网格背景一致；上游是 Math.random）；取图失败时保持现有配色（同上游）；
// 没有封面时同上游 setAlbum 过渡回默认色（react-full 的包装层遇到空封面不调 setAlbum、保持原色）；
// 暂停时流动停住、配色过渡照样走完再停；减少动画相当于上游的静态模式，但过渡期间流动时间也不走（上游静态模式下过渡那一秒还在流）；
// 手机上限 60 帧（react-full 给的 fps），电视 30 帧。
package com.github.mytv.music.ui.player.stage.modes

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.github.mytv.music.ui.player.FrameGate
import com.github.mytv.music.ui.player.TvFrameGate
import com.github.mytv.music.ui.player.stage.LyricStageContext
import com.github.mytv.music.ui.player.stage.StageRandom
import com.github.mytv.music.ui.player.stage.stableHash
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Isolation 的可调选项（IsolationRendererOptions），默认值即上游的 defaultOptions。 */
internal data class AmllIsolationOptions(
    /** lightwave 明度调制。 */
    val lightWave: Boolean = false,
    /** 屏幕空间抖动；小图放大画法用不上，留着只为和上游的选项一一对应。 */
    val dithering: Boolean = true,
    val paletteAlgorithm: AmllPaletteAlgorithm = AmllPaletteAlgorithm.Auto,
)

/**
 * 一帧的着色器输入（isolation.frag.glsl 的 uniform），外加按帧算好的渐变噪声：噪声点的 x 是整帧常量
 * （u_time × 0.1 + 相位 × 0.07），y 落在 ±0.25 + 相位 × 0.07 里，所以只会用到两列、至多四行格子的哈希。
 */
internal class AmllIsolationFrame {
    var width = 1f
    var height = 1f

    /** u_time（秒）。 */
    var time = 0f

    /** 四个 OkLab 颜色首尾相接。 */
    val colors = FloatArray(12)
    val random = FloatArray(3)

    /** 波纹频率、幅度除数、流速（带方向）、渐变轴倾角（弧度）。 */
    val flowParams = FloatArray(4)
    var angleJitter = 0f
    var lightWave = false

    internal var cellX = 0f
    internal var offsetX = 0f
    internal var easedX = 0f
    internal var rowMin = 0
    internal var rowCount = 0

    /** 第 r 行（cellY = rowMin + r）的 (cellX, cellY)、(cellX + 1, cellY) 两个哈希，各两个分量。 */
    internal val hashes = FloatArray(MAX_HASH_ROWS * 4)
    internal var tiltSin = 0f
    internal var tiltCos = 1f

    /** uniform 填好之后调用：算噪声的 x 方向和用到的格子哈希、倾角的正余弦。 */
    fun prepare() {
        val noiseX = time * 0.1f + random[0] * 0.07f
        cellX = floor(noiseX)
        offsetX = noiseX - cellX
        easedX = offsetX * offsetX * (3f - 2f * offsetX)
        val base = random[1] * 0.07f
        rowMin = floor(base - 0.26f).toInt()
        rowCount = min(MAX_HASH_ROWS, floor(base + 0.26f).toInt() + 2 - rowMin)
        for (r in 0 until rowCount) {
            val cy = (rowMin + r).toFloat()
            amllIsolationHash(cellX, cy, hashes, r * 4)
            amllIsolationHash(cellX + 1f, cy, hashes, r * 4 + 2)
        }
        tiltSin = sin(flowParams[3])
        tiltCos = cos(flowParams[3])
    }

    companion object {
        const val MAX_HASH_ROWS = 4
    }
}

/** gradientHash：fract(sin(dot(p, …)) × 43758.5453)，按 float 算（GPU 的 highp）。 */
internal fun amllIsolationHash(x: Float, y: Float, out: FloatArray, at: Int) {
    out[at] = fract(sin(x * 127.1f + y * 311.7f) * 43758.5453f)
    out[at + 1] = fract(sin(x * 269.5f + y * 183.3f) * 43758.5453f)
}

private fun fract(x: Float): Float = x - floor(x)

private fun mix(a: Float, b: Float, t: Float): Float = a * (1f - t) + b * t

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** gradientNoise(vec2(帧常量, y))：四角梯度点积、smoothstep 插值，结果 0..1。 */
private fun gradientNoise(f: AmllIsolationFrame, y: Float): Float {
    val cellY = floor(y)
    val oy = y - cellY
    val ey = oy * oy * (3f - 2f * oy)
    val ox = f.offsetX
    val r = cellY.toInt() - f.rowMin
    val h = f.hashes
    val lo: Int
    val hi: Int
    val table: FloatArray
    if (r >= 0 && r + 1 < f.rowCount) {
        table = h
        lo = r * 4
        hi = lo + 4
    } else {
        // 预算范围之外（不会发生，留个兜底）：现算
        table = FloatArray(8)
        amllIsolationHash(f.cellX, cellY, table, 0)
        amllIsolationHash(f.cellX + 1f, cellY, table, 2)
        amllIsolationHash(f.cellX, cellY + 1f, table, 4)
        amllIsolationHash(f.cellX + 1f, cellY + 1f, table, 6)
        lo = 0
        hi = 4
    }
    val d00 = (-1f + 2f * table[lo]) * ox + (-1f + 2f * table[lo + 1]) * oy
    val d10 = (-1f + 2f * table[lo + 2]) * (ox - 1f) + (-1f + 2f * table[lo + 3]) * oy
    val d01 = (-1f + 2f * table[hi]) * ox + (-1f + 2f * table[hi + 1]) * (oy - 1f)
    val d11 = (-1f + 2f * table[hi + 2]) * (ox - 1f) + (-1f + 2f * table[hi + 3]) * (oy - 1f)
    val lower = mix(d00, d10, f.easedX)
    val upper = mix(d01, d11, f.easedX)
    return 0.5f + 0.5f * mix(lower, upper, ey)
}

/**
 * isolation.frag.glsl 的 main（不含抖动）：在 gl_FragCoord = ([fragX], [fragY])（y 从下往上）处的 sRGB 颜色，写进 [out] 的 0..2（0..1）。
 * 调用前先 [AmllIsolationFrame.prepare]。
 */
internal fun amllIsolationPixel(f: AmllIsolationFrame, fragX: Float, fragY: Float, out: FloatArray) {
    val uvx = fragX / f.width
    val uvy = fragY / f.height
    var gx = uvx - 0.5f
    var gy = uvy - 0.5f
    val degree = gradientNoise(f, gx * gy + f.random[1] * 0.07f)
    val noiseAngle = ((degree - 0.5f) * 720f + 180f) * PI_F / 180f
    val angle = noiseAngle + f.angleJitter
    val s = fastSin(angle)
    val c = fastCos(angle)
    val rx = gx * c - gy * s
    val ry = gx * s + gy * c
    gx = rx
    gy = ry

    val frequency = f.flowParams[0]
    val amplitude = f.flowParams[1]
    val speed = f.time * f.flowParams[2]
    gx += fastSin(gy * frequency + speed) / amplitude
    gy += fastSin(gx * frequency * 1.5f + speed) / (amplitude * 0.5f)

    val rotatedX = gx * f.tiltCos - gy * f.tiltSin
    val horizontal = smoothstep(-0.3f, 0.2f, rotatedX)
    val vertical = 1f - smoothstep(-0.3f, 0.5f, gy)
    val k = f.colors
    var l = mix(mix(k[0], k[3], horizontal), mix(k[6], k[9], horizontal), vertical)
    val a = mix(mix(k[1], k[4], horizontal), mix(k[7], k[10], horizontal), vertical)
    val b = mix(mix(k[2], k[5], horizontal), mix(k[8], k[11], horizontal), vertical)
    if (f.lightWave) l = lightWave(f, l, uvx, uvy)
    okLabToSrgb(l, a, b, out)
    out[0] = out[0].coerceIn(0f, 1f)
    out[1] = out[1].coerceIn(0f, 1f)
    out[2] = out[2].coerceIn(0f, 1f)
}

/** applyLightWave 里对明度的那部分：L 乘 1.1 − 0.1 × wave3 再钳到 0..1。 */
private fun lightWave(f: AmllIsolationFrame, l: Float, uvx: Float, uvy: Float): Float {
    val x = -1f + 1.5f * uvx
    val y = -1f + 1.5f * uvy
    val time = f.time * 0.2f
    val yPhase = y / 0.3f
    val xPhase = x / 0.2f
    val timeWarp = fastCos(fastSin(time) * 2f) * 0.1f
    val movement = (x + y) * 0.001f + timeWarp + fastSin(x * 0.01f)
    val wave1 = fastSin(yPhase + 2f * time + f.random[0]) * 0.5f - yPhase - xPhase * 0.5f
    val wave2 = fastCos(wave1 + fastSin(movement + time) + fastSin(y * 0.025f + time) + fastSin((x + y) * 0.01f) * 3f + f.random[1])
    val wave3 = abs(fastSin(wave2 + fastCos(yPhase + time + xPhase + wave2) + fastCos(xPhase) + fastSin(x * 0.001f) + f.random[2]))
    return (l * (1.1f - 0.1f * wave3)).coerceIn(0f, 1f)
}

private fun okLabToSrgb(lab: Float, a: Float, b: Float, out: FloatArray) {
    val lRoot = lab + 0.3963377774f * a + 0.2158037573f * b
    val mRoot = lab - 0.1055613458f * a - 0.0638541728f * b
    val sRoot = lab - 0.0894841775f * a - 1.2914855480f * b
    val l = lRoot * lRoot * lRoot
    val m = mRoot * mRoot * mRoot
    val s = sRoot * sRoot * sRoot
    out[0] = encodeSrgb(4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s)
    out[1] = encodeSrgb(-1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s)
    out[2] = encodeSrgb(-0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s)
}

/** sRGB 编码：线性段照算，幂段在 0..1 内查表插值，超出 1 的反正要被钳掉。 */
private fun encodeSrgb(c: Float): Float {
    if (c <= 0.0031308f) return 12.92f * c
    if (c >= 1f) return 1f
    val x = c * SRGB_LUT_STEPS
    val i = x.toInt()
    val t = x - i
    return SRGB_LUT[i] + (SRGB_LUT[i + 1] - SRGB_LUT[i]) * t
}

private const val SRGB_LUT_STEPS = 4096
private val SRGB_LUT = FloatArray(SRGB_LUT_STEPS + 1) { i ->
    val c = i.toDouble() / SRGB_LUT_STEPS
    (if (c <= 0.0031308) 12.92 * c else 1.055 * Math.pow(c, 1 / 2.4) - 0.055).toFloat()
}

private const val PI_F = Math.PI.toFloat()

/**
 * 逐像素用的 sin：按 2π 取模（double，流动相位一直在长也不丢精度），折到 [−π/2, π/2] 后用到 11 次的泰勒多项式，
 * 误差 < 1e-7，比 GPU 的 sin 还准；ART 上 Math.sin 是一次本地调用，这里省掉每像素四次。
 */
private fun fastSin(x: Float): Float = sinPoly(x.toDouble())

private fun fastCos(x: Float): Float = sinPoly(x.toDouble() + HALF_PI)

private fun sinPoly(x: Double): Float {
    var r = x - TWO_PI * Math.rint(x * INV_TWO_PI)
    if (r > HALF_PI) r = Math.PI - r else if (r < -HALF_PI) r = -Math.PI - r
    val r2 = r * r
    return (r * (1 + r2 * (-1 / 6.0 + r2 * (1 / 120.0 + r2 * (-1 / 5040.0 + r2 * (1 / 362880.0 + r2 * (-1 / 39916800.0))))))).toFloat()
}

private const val TWO_PI = Math.PI * 2
private const val INV_TWO_PI = 1 / TWO_PI
private const val HALF_PI = Math.PI / 2

/** 把一帧画进 [width]×[height] 的 ARGB（第 0 行在上）。 */
internal fun amllIsolationRender(f: AmllIsolationFrame, width: Int, height: Int, out: IntArray) {
    val px = FloatArray(3)
    for (j in 0 until height) {
        // gl_FragCoord.y 从下往上数
        val fragY = height - j - 0.5f
        val row = j * width
        for (i in 0 until width) {
            amllIsolationPixel(f, i + 0.5f, fragY, px)
            out[row + i] = (0xFF shl 24) or (to8(px[0]) shl 16) or (to8(px[1]) shl 8) or to8(px[2])
        }
    }
}

private fun to8(c: Float): Int = (c * 255f + 0.5f).toInt()

/** 还没拿到封面时的中性深色（sRGB 0..1）。 */
private val DEFAULT_COLORS = arrayOf(
    doubleArrayOf(0.09, 0.09, 0.11),
    doubleArrayOf(0.13, 0.13, 0.16),
    doubleArrayOf(0.07, 0.07, 0.09),
    doubleArrayOf(0.11, 0.11, 0.13),
)

/** [DEFAULT_COLORS] 的 OkLab，首尾相接（上游存进 Float32Array）。 */
internal val AMLL_ISOLATION_DEFAULT_OKLAB = FloatArray(12).also { out ->
    DEFAULT_COLORS.forEachIndexed { i, c ->
        val lab = amllSrgbToOkLab(c[0], c[1], c[2])
        for (k in 0 until 3) out[i * 3 + k] = lab[k].toFloat()
    }
}

/**
 * IsolationRenderer 的状态：随机量、配色过渡和流动时间。[advance] 每帧推进，[frame] 给出这一帧的 uniform。
 * 不碰画布，单元测试可以直接驱动。
 */
internal class AmllIsolationRenderer(initialRandom: () -> Double = { Math.random() }) {
    var options = AmllIsolationOptions()

    private var transitionElapsed = PALETTE_TRANSITION_MS
    private val fromColors = AMLL_ISOLATION_DEFAULT_OKLAB.copyOf()
    private val toColors = AMLL_ISOLATION_DEFAULT_OKLAB.copyOf()
    private val colorBuffer = AMLL_ISOLATION_DEFAULT_OKLAB.copyOf()
    private val nextColors = FloatArray(12)

    private val randomValues = FloatArray(3)
    private val flowParams = FloatArray(4)
    private var angleJitter = 0.0
    private val paletteOrder = IntArray(4)

    /** 流动时间（毫秒）。 */
    var frameTimeMs = 0.0
        private set

    val frame = AmllIsolationFrame()

    init {
        rollRandomParameters(initialRandom)
    }

    /** 每张封面重掷的随机量：三个相位、流动参数、角度抖动、四色顺序。 */
    fun rollRandomParameters(random: () -> Double) {
        for (i in 0 until 3) randomValues[i] = (random() * TAU).toFloat()
        val direction = if (random() < 0.5) -1 else 1
        flowParams[0] = lerp(4.5, 5.5, random()).toFloat()
        flowParams[1] = lerp(22.0, 29.0, random()).toFloat()
        flowParams[2] = (lerp(0.65, 0.85, random()) * direction).toFloat()
        flowParams[3] = ((-5 + (random() - 0.5) * 12) * DEG_TO_RAD).toFloat()
        angleJitter = (random() - 0.5) * 0.3
        for (i in paletteOrder.indices) paletteOrder[i] = i
        for (i in paletteOrder.size - 1 downTo 1) {
            val swap = floor(random() * (i + 1)).toInt()
            val t = paletteOrder[i]
            paletteOrder[i] = paletteOrder[swap]
            paletteOrder[swap] = t
        }
    }

    /** 取色结果到了：按洗好的顺序转 OkLab，过渡过去（[immediate] 时直接到位，上游只在换算法时这样）。 */
    fun setPalette(palette: AmllPaletteResult, immediate: Boolean = false) {
        for (i in 0 until 4) {
            val c = palette.palette[paletteOrder[i]]
            val lab = amllSrgbToOkLab(c[0] / 255, c[1] / 255, c[2] / 255)
            for (k in 0 until 3) nextColors[i * 3 + k] = lab[k].toFloat()
        }
        transitionTo(nextColors, immediate)
    }

    /** 没有封面：过渡回中性深色。 */
    fun clearCover() = transitionTo(AMLL_ISOLATION_DEFAULT_OKLAB, false)

    private fun transitionTo(next: FloatArray, immediate: Boolean) {
        if (immediate) {
            next.copyInto(fromColors)
        } else {
            // 从当前这一帧的实际颜色接着往下过渡，免得连续换封面时颜色回跳
            updateColorBuffer()
            colorBuffer.copyInto(fromColors)
        }
        next.copyInto(toColors)
        transitionElapsed = if (immediate) PALETTE_TRANSITION_MS else 0.0
    }

    private fun updateColorBuffer() {
        if (transitionElapsed >= PALETTE_TRANSITION_MS) {
            toColors.copyInto(colorBuffer)
            return
        }
        val progress = transitionElapsed / PALETTE_TRANSITION_MS
        val eased = progress * progress * (3 - 2 * progress)
        for (i in colorBuffer.indices) colorBuffer[i] = lerp(fromColors[i].toDouble(), toColors[i].toDouble(), eased).toFloat()
    }

    /** 配色过渡走完了：不流动时可以停帧。 */
    val settled: Boolean get() = transitionElapsed >= PALETTE_TRANSITION_MS

    /** 推进 [deltaMs]（已封顶 250）：[flowing] 时流动时间走（× flowSpeed 1），配色过渡总是走。 */
    fun advance(deltaMs: Double, flowing: Boolean) {
        if (flowing) frameTimeMs += deltaMs * FLOW_SPEED
        if (transitionElapsed < PALETTE_TRANSITION_MS) transitionElapsed += deltaMs
        updateColorBuffer()
    }

    /** 填好 [width]×[height] 下这一帧的 uniform 并 prepare。 */
    fun prepareFrame(width: Int, height: Int): AmllIsolationFrame {
        val f = frame
        f.width = width.toFloat()
        f.height = height.toFloat()
        f.time = (frameTimeMs / 1000).toFloat()
        colorBuffer.copyInto(f.colors)
        randomValues.copyInto(f.random)
        flowParams.copyInto(f.flowParams)
        f.angleJitter = angleJitter.toFloat()
        f.lightWave = options.lightWave
        f.prepare()
        return f
    }

    private companion object {
        const val PALETTE_TRANSITION_MS = 1000.0
        const val FLOW_SPEED = 1.0
        const val TAU = Math.PI * 2
        const val DEG_TO_RAD = Math.PI / 180

        fun lerp(from: Double, to: Double, amount: Double): Double = from + (to - from) * amount
    }
}

/**
 * 小图（长边最多 [AMLL_ISOLATION_IMAGE_PX]）的双缓冲：[version] 变了或尺寸变了才重算，两张图轮流写，
 * 渲染线程还在画上一帧的那张时不会被改到（和 RushMeshCanvas 一个做法）。
 */
private class AmllIsolationCanvas {
    private val bitmaps = arrayOfNulls<Bitmap>(2)
    private val images = arrayOfNulls<ImageBitmap>(2)
    private var front = -1
    private var pixels = IntArray(0)
    private var drawnVersion = -1

    fun DrawScope.draw(renderer: AmllIsolationRenderer, version: Int) {
        if (size.width < 1f || size.height < 1f) return
        val longEdge = max(size.width, size.height)
        val scale = min(1f, AMLL_ISOLATION_IMAGE_PX / longEdge)
        val w = max(1, (size.width * scale).roundToInt())
        val h = max(1, (size.height * scale).roundToInt())
        val shown = front.takeIf { it >= 0 }?.let { bitmaps[it] }
        if (shown == null || shown.width != w || shown.height != h || version != drawnVersion) {
            drawnVersion = version
            if (pixels.size != w * h) pixels = IntArray(w * h)
            amllIsolationRender(renderer.prepareFrame(w, h), w, h, pixels)
            val next = if (front == 0) 1 else 0
            val target = bitmaps[next]?.takeIf { it.width == w && it.height == h }
                ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    it.setHasAlpha(false)
                    bitmaps[next] = it
                    images[next] = it.asImageBitmap()
                }
            target.setPixels(pixels, 0, w, 0, 0, w, h)
            front = next
        }
        drawImage(
            images[front] ?: return,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(w, h),
            dstSize = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt()),
            filterQuality = FilterQuality.Low,
        )
    }
}

/** 小图的长边（像素）。 */
private const val AMLL_ISOLATION_IMAGE_PX = 160f

/** react-full 给背景的 fps（60）。 */
private const val FRAME_INTERVAL_NS = 1_000_000_000L / 60

/**
 * Isolation 背景：封面四个主色的流动渐变，每帧在 CPU 上算进长边 160px 的小图再双线性放大。
 * 帧循环只在播放中（或配色过渡没走完）时跑；手机上限 60 帧，电视 30 帧；暂停时流动停住、过渡走完再停；减少动画时不流动。
 */
@Composable
internal fun AmllIsolationBackground(ctx: LyricStageContext, modifier: Modifier = Modifier, options: AmllIsolationOptions = AmllIsolationOptions()) {
    val context = LocalContext.current
    val renderer = remember { AmllIsolationRenderer() }
    val canvas = remember { AmllIsolationCanvas() }
    val gate = remember { FrameGate(FRAME_INTERVAL_NS) }
    val tick = remember { mutableIntStateOf(0) }
    val generation = remember { mutableIntStateOf(0) }
    val shownCover = remember { arrayOfNulls<String>(1) }
    val tv = ctx.display.tv
    val cover = ctx.song.cover
    SideEffect {
        if (renderer.options.lightWave != options.lightWave || renderer.options.dithering != options.dithering) {
            renderer.options = renderer.options.copy(lightWave = options.lightWave, dithering = options.dithering)
            tick.intValue++
        }
    }
    LaunchedEffect(cover, options.paletteAlgorithm) {
        val algorithmChanged = renderer.options.paletteAlgorithm != options.paletteAlgorithm
        renderer.options = renderer.options.copy(paletteAlgorithm = options.paletteAlgorithm)
        if (cover.isBlank()) {
            shownCover[0] = null
            renderer.clearCover()
        } else {
            // 取图失败时保持现有配色，随机量也不重掷（上游 setAlbum 在取图失败时直接返回）
            val palette = loadAmllPalette(context, cover, options.paletteAlgorithm) ?: return@LaunchedEffect
            if (algorithmChanged && shownCover[0] == cover) {
                // 只换了算法：上游 setOptions 直接到位、不重掷随机量
                renderer.setPalette(palette, immediate = true)
            } else {
                val random = StageRandom(stableHash(cover))
                renderer.rollRandomParameters { random.next().toDouble() }
                renderer.setPalette(palette)
            }
            shownCover[0] = cover
        }
        generation.intValue++
        tick.intValue++
    }
    val flowing = !ctx.paused.value && !ctx.display.reduceMotion
    LaunchedEffect(renderer, flowing, tv, generation.intValue) {
        if (!flowing && renderer.settled) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val done = withFrameNanos { now ->
                if (!(if (tv) TvFrameGate else gate).due(now)) return@withFrameNanos false
                val deltaMs = ((now - last) / 1e6).coerceIn(0.0, MAX_FRAME_DELTA_MS)
                last = now
                renderer.advance(deltaMs, flowing)
                tick.intValue++
                !flowing && renderer.settled
            }
            if (done) break
        }
    }
    Spacer(
        modifier
            .fillMaxSize()
            .drawBehind {
                val version = tick.intValue
                with(canvas) { draw(renderer, version) }
            },
    )
}

/** 切后台回来时帧间隔会很大，封个顶，否则过渡会一帧跳完。 */
private const val MAX_FRAME_DELTA_MS = 250.0
