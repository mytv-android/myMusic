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
// 2026-12-01 myMusic 改写：取自 AMLL core（@4d8e0270）的 packages/core/src/bg-render/titanium/（index.ts、titanium.frag.glsl、
// titanium.vert.glsl）。取色见 AmllPalette.kt。
// 照原样：封面四个主色（auto、dominant）按每次取色洗一次的顺序排到四角、转 OkLab，换封面时 1400ms 余弦过渡（按渲染时钟走，
// 从当前帧颜色接着过渡），没有封面时过渡到 DEFAULT_COLORS；每个实例掷一次 seed 与颗粒偏移；换封面时锋线在 crestShiftMs（2000）内
// 以五次 smootherstep 挪到新的随机姿态（两个谐波相位各转 ±0.25~0.85 圈、纵向偏移 ±0.12），到位后相位折回一圈内；
// 颜色时间 = 流动时间 / 8 秒取小数，粒子流时间单独积分、低频越强最多快 35%，低频先按 120ms 平滑；
// 选项默认值 grain 0.7、sparkle 0.75、sheen 0.5、metalness 0.35、crestShiftMs 2000、dithering 开、paletteAlgorithm auto；
// 着色器（高度场、两层沙粒、闪粉、高光、色调映射、抖动）逐行照搬，按显示分辨率逐像素画（react-full 的 renderScale 是 1）。
// 改动：着色器改写成 AGSL，用 RuntimeShader 画，只在 Android 13（API 33）起可用，更早的版本不支持（同上游 isSupported() 为假时
// 的处理，由调用方退回网格背景）；AGSL 的 fragCoord 是 y 向下，按 gl_FragCoord 翻过来；颜色数组拆成四个 vec3、布尔换成 float；
// smoothstep(1.0, 0.5, d) 写成 1.0 − smoothstep(0.5, 1.0, d)（数学上相等，边界倒置在部分 GPU 上是未定义行为）；
// u_lyricScrim 由 setHasLyric 驱动，react-full 的 PrebuiltLyricPlayer 不给背景传 hasLyric，所以它在歌词页上一直是 0，这里同样固定为 0；
// 低频取舞台的 bass（0..1），没有律动信号时为 0（react-full 的 lowFreqVolumeAtom 初值是 1，这里和网格背景一样按 0）；暂停、减少动画时低频按 0 收回；
// 换封面时锋线的转角与四色顺序用封面地址做种子（和网格背景一致；上游是 Math.random）；取图失败时保持现有配色、锋线不动（同上游）；
// 没有封面时同上游 setAlbum 过渡回默认色（react-full 的包装层遇到空封面不调 setAlbum、保持原色）；
// 暂停时流动停住、过渡（配色、锋线、低频回落）走完再停；减少动画相当于上游的静态模式，但过渡期间流动时间也不走；手机上限 60 帧，电视 30 帧。
// 沙粒哈希全是浮点乘加取小数，不同 GPU 的 FMA 与舍入会让个别颗粒的随机值不同（上游在不同显卡上也一样）。
package com.github.mytv.music.ui.player.stage.modes

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.platform.LocalContext
import com.github.mytv.music.ui.player.FrameGate
import com.github.mytv.music.ui.player.TvFrameGate
import com.github.mytv.music.ui.player.stage.LyricStageContext
import com.github.mytv.music.ui.player.stage.StageRandom
import com.github.mytv.music.ui.player.stage.stableHash
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Titanium 的可调选项（TitaniumRendererOptions），默认值即上游的 defaultOptions。强度类取值 0..1。 */
internal data class AmllTitaniumOptions(
    /** 细颗粒（粉末质感）。 */
    val grain: Float = 0.7f,
    /** 金属闪粉。 */
    val sparkle: Float = 0.75f,
    /** 金属高光。 */
    val sheen: Float = 0.5f,
    /** 金属化（向亮度去饱和）。 */
    val metalness: Float = 0.35f,
    /** 换封面时锋线迁移的时长（毫秒），0 是直接跳到新姿态。 */
    val crestShiftMs: Double = 2000.0,
    val dithering: Boolean = true,
    val paletteAlgorithm: AmllPaletteAlgorithm = AmllPaletteAlgorithm.Auto,
)

/** titanium.frag.glsl 的 uniform（颜色是 OkLab，四个首尾相接）。 */
internal class AmllTitaniumUniforms {
    var width = 1f
    var height = 1f
    var colorTime = 0f
    var flowTime = 0f
    var flowSpeed = FLOW_LENGTH / FLOW_CYCLE_SECONDS
    val colors = FloatArray(12)
    val seed = FloatArray(3)
    val crestMotion = FloatArray(3)
    val grainOffset = FloatArray(2)

    /** grain、sparkle、sheen、metalness。 */
    val metal = FloatArray(4)
    var lyricScrim = 0f
    var lowFreq = 0f
    var dithering = false
    val aspect: Float get() = width / height
}

/** hashGrid 的取值：[slot] 0 粗层 rnd、1 粗层 posRand、2 细层 rnd、3 细层 posRand；测试里换成 GPU 读回的值。 */
internal fun interface AmllTitaniumHash {
    fun grid(x: Float, y: Float, slot: Int, out: FloatArray)
}

/** hashGrid（Dave Hoskins 的 hash44），按 float 算。 */
internal val AMLL_TITANIUM_HASH = AmllTitaniumHash { x, y, _, out ->
    var p0 = fract(x * 0.1031f)
    var p1 = fract(y * 0.1030f)
    var p2 = fract(x * 0.0973f)
    var p3 = fract(y * 0.1099f)
    // dot(p, p.wzxy + 33.33)
    val d = p0 * (p3 + 33.33f) + p1 * (p2 + 33.33f) + p2 * (p0 + 33.33f) + p3 * (p1 + 33.33f)
    p0 += d
    p1 += d
    p2 += d
    p3 += d
    // fract((p.xxyz + p.yzzw) * p.zywx)
    out[0] = fract((p0 + p1) * p2)
    out[1] = fract((p0 + p2) * p1)
    out[2] = fract((p1 + p2) * p3)
    out[3] = fract((p2 + p3) * p0)
}

private fun fract(x: Float): Float = x - floor(x)

private fun mix(a: Float, b: Float, t: Float): Float = a * (1f - t) + b * t

private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** GLSL 的 mod：x − y·floor(x / y)。 */
private fun glslMod(x: Float, y: Float): Float = x - y * floor(x / y)

private fun encodeSrgb(c: Float): Float =
    if (c <= 0.0031308f) 12.92f * c else 1.055f * Math.pow(max(c, 0f).toDouble(), 1 / 2.4).toFloat() - 0.055f

/**
 * 一层沙粒（sampleSandLayer）：返回遮罩、闪光、亮度×遮罩写进 [out] 的 0..2。
 * [scratch] 至少 8 个：前 4 个放 rnd，后 4 个放 posRand。
 */
private fun sandLayer(
    u: AmllTitaniumUniforms,
    hash: AmllTitaniumHash,
    slot: Int,
    px: Float,
    py: Float,
    scale: Float,
    shiftX: Float,
    shiftY: Float,
    flowX: Float,
    flowY: Float,
    nx: Float,
    ny: Float,
    nz: Float,
    hx: Float,
    hy: Float,
    hz: Float,
    gate: Float,
    scratch: FloatArray,
    out: FloatArray,
) {
    val wx = px + 0.08f * sin(py * 2.7f + u.seed[0] * 3f)
    val wy = py + 0.08f * cos(px * 2.3f + u.seed[1] * 2f)
    val cells = scale * MICRO_CELLS
    var bx = wx * cells
    var by = wy * cells
    val jx = sin(by * 0.11f + u.seed[0]) * 0.6f
    val jy = cos(bx * 0.09f + u.seed[1]) * 0.6f
    bx += jx
    by += jy
    val gx = bx + shiftX + glslMod(flowX * cells, HASH_PERIOD)
    val gy = by + shiftY + glslMod(flowY * cells, HASH_PERIOD)
    val cellX = floor(gx)
    val cellY = floor(gy)
    val localX = gx - cellX
    val localY = gy - cellY
    hash.grid(glslMod(cellX, HASH_PERIOD), glslMod(cellY, HASH_PERIOD), slot, scratch)
    val rx = scratch[0]
    val ry = scratch[1]
    val brightness = scratch[2]
    val presentRand = scratch[3]
    val sparkleRand = fract(brightness * 43.1f + presentRand * 91.7f)

    val threshold = mix(0.73f, 0.37f, gate)
    val present = smoothstep(threshold, threshold + 0.14f, presentRand)
    val ox = (rx - 0.5f) * 0.6f
    val oy = (ry - 0.5f) * 0.6f
    val radius = (0.3f + 0.3f * brightness) * mix(0.55f, 1f, gate)
    val dx = localX - 0.5f - ox
    val dy = localY - 0.5f - oy
    val distanceToCenter = sqrt(dx * dx + dy * dy) / max(radius, 1e-3f)
    // smoothstep(1.0, 0.5, d)：AGSL 里写成 1 − smoothstep(0.5, 1.0, d)，这里同一个写法
    var mask = (1f - smoothstep(0.5f, 1f, distanceToCenter)) * present
    val pixelsPerCell = u.height / cells
    mask *= (radius * pixelsPerCell).coerceIn(0.2f, 1f)
    hash.grid(floor(px * GLINT_CELLS + shiftX * 97f), floor(py * GLINT_CELLS + shiftY * 97f), slot + 1, scratch)
    var gnx = nx + ((rx - 0.5f) * 0.8f + (scratch[0] - 0.5f) * 1.4f)
    var gny = ny + ((ry - 0.5f) * 0.8f + (scratch[1] - 0.5f) * 1.4f)
    var gnz = nz
    val len = sqrt(gnx * gnx + gny * gny + gnz * gnz)
    gnx /= len
    gny /= len
    gnz /= len
    val sparkle = if (sparkleRand < SPARKLE_THRESHOLD) 0f else 1f
    val alignment = gnx * hx + gny * hy + gnz * hz
    val light = smoothstep(mix(0.74f, 0.42f, sparkle), mix(0.94f, 0.8f, sparkle), alignment)
    val glintGain = mix(0.9f, 3.2f, sparkle)
    out[0] = mask
    out[1] = light * mask * glintGain
    out[2] = brightness * mask
}

/**
 * titanium.frag.glsl 的 main：gl_FragCoord = ([fragX], [fragY])（y 从下往上）处的 sRGB 颜色写进 [out] 的 0..2。
 * 线上走的是同一段逻辑翻成的 AGSL（[TITANIUM_AGSL]）；这一份只给金样本测试用，[hash] 可换成 GPU 读回的值。
 */
internal fun amllTitaniumPixel(u: AmllTitaniumUniforms, fragX: Float, fragY: Float, out: FloatArray, hash: AmllTitaniumHash = AMLL_TITANIUM_HASH) {
    val uvx = fragX / u.width
    val uvy = fragY / u.height
    val px = (uvx - 0.5f) * u.aspect
    val py = uvy - 0.5f
    val colorPhase = u.colorTime * 6.28318530718f

    val warpX = sin(py * 1.7f + colorPhase + u.seed[0]) * 0.08f
    val warpY = cos(px * 1.4f - colorPhase * 2f + u.seed[1]) * 0.08f
    val blendX = smoothstep(-0.6f, 0.6f, px + warpX)
    val blendY = smoothstep(-0.6f, 0.6f, py + warpY)
    val k = u.colors
    val lab = FloatArray(3) { c -> mix(mix(k[6 + c], k[9 + c], blendX), mix(k[c], k[3 + c], blendX), blendY) }
    val base = okLabToSrgb(lab[0], lab[1], lab[2])

    val luma = base[0] * 0.2126f + base[1] * 0.7152f + base[2] * 0.0722f
    for (c in 0 until 3) base[c] += TINT[c] * 0.02f * u.metal[2]
    val color = FloatArray(3) { c -> mix(base[c], luma * TINT[c], u.metal[3]) }

    var lx = 0.18f + 0.3f * sin(colorPhase)
    var ly = 0.8f
    var lz = 0.55f
    var len = sqrt(lx * lx + ly * ly + lz * lz)
    lx /= len
    ly /= len
    lz /= len
    var hx = lx
    var hy = ly
    var hz = lz + 1f
    len = sqrt(hx * hx + hy * hy + hz * hz)
    hx /= len
    hy /= len
    hz /= len

    val sx = u.seed[0]
    val sy = u.seed[1]
    val sz = u.seed[2]
    val cm = u.crestMotion
    val f1 = py - (0.45f * sin(px * 1.6f + sx + cm[0]) + 0.10f * sin(px * 3.4f + sy + cm[1])) - cm[2]
    val slope1 = -0.45f * 1.6f * cos(px * 1.6f + sx + cm[0]) - 0.10f * 3.4f * cos(px * 3.4f + sy + cm[1])
    val crest = f1
    val crestProximity = exp(-crest * crest * 6f)

    val ridgeHeight = 0.55f + 0.15f * sin(px * 1.1f + sz * 4f)
    val ridgeSlope = -ridgeHeight * crest / sqrt(crest * crest + RIDGE_WIDTH * RIDGE_WIDTH)
    val duneX = px * 1.8f + sx * 3f
    val duneY = py * 2.4f + px * 0.6f + sy * 5f
    val dhdx = ridgeSlope * (-slope1) + 0.10f * 1.8f * cos(duneX) + 0.10f * 0.6f * cos(duneY)
    val dhdy = ridgeSlope + 0.10f * 2.4f * cos(duneY)
    var nx = -dhdx
    var ny = -dhdy
    var nz = 1f
    len = sqrt(nx * nx + ny * ny + nz * nz)
    nx /= len
    ny /= len
    nz /= len

    val diffuse = max(nx * lx + ny * ly + nz * lz, 0f)
    for (c in 0 until 3) color[c] *= 0.16f + 0.95f * diffuse
    val shade = mix(1f, mix(0.48f, 1f, crestProximity), diffuse)
    for (c in 0 until 3) color[c] *= shade
    for (c in 0 until 3) color[c] += TINT[c] * (diffuse * 0.05f + (1f - diffuse) * 0.015f) * u.metal[2]
    val lightLevel = (diffuse * mix(0.35f, 1f, crestProximity)).coerceIn(0f, 1f)
    var grainGate = 0.1f + 0.9f * lightLevel * lightLevel
    grainGate *= mix(0.7f, 1f, smoothstep(0.06f, 0.45f, luma))

    val centerSlope = -0.45f * 1.6f * cos(sx) - 0.10f * 3.4f * cos(sy)
    var tx = 1f
    var ty = -centerSlope
    len = sqrt(tx * tx + ty * ty)
    tx /= len
    ty /= len
    val directionSign = (if (f1 < 0f) 0f else 1f) * 2f - 1f
    val flow = u.flowTime * u.flowSpeed
    val flowX = tx * directionSign * flow
    val flowY = ty * directionSign * flow
    val gpx = px + u.grainOffset[0]
    val gpy = py + u.grainOffset[1]

    val scratch = FloatArray(4)
    val coarse = FloatArray(3)
    val fine = FloatArray(3)
    sandLayer(u, hash, 0, gpx, gpy, 0.9f, 0f, 0f, flowX, flowY, nx, ny, nz, hx, hy, hz, grainGate, scratch, coarse)
    sandLayer(u, hash, 2, gpx, gpy, 2.9f, 0.37f, 0.61f, flowX * FINE_SPEED, flowY * FINE_SPEED, nx, ny, nz, hx, hy, hz, grainGate, scratch, fine)
    val sandMask = max(coarse[0], fine[0])
    val glint = max(coarse[1], fine[1])
    val grainBrightness = (coarse[2] + fine[2]) / max(coarse[0] + fine[0], 1e-3f)

    var grainGain = mix(0.34f, 1f, smoothstep(0f, 0.6f, diffuse)) * mix(0.32f, 1f, crestProximity)
    grainGain *= mix(1f, 0.7f, u.lyricScrim)
    val brightFaceGain = mix(1f, BRIGHT_FACE_PARTICLE_GAIN, smoothstep(BRIGHT_FACE_RAMP_START, BRIGHT_FACE_RAMP_END, diffuse))

    for (c in 0 until 3) {
        color[c] += HIGHLIGHT[c] * sandMask * (0.015f + 0.04f * grainBrightness) * u.metal[0] * grainGain * brightFaceGain
    }
    for (c in 0 until 3) {
        color[c] += HIGHLIGHT[c] * glint * (0.65f + 0.35f * grainBrightness) * (0.35f + 0.65f * diffuse) * u.metal[1] * grainGain * brightFaceGain
    }
    val grainTone = 1f + (grainBrightness - 0.5f) * 0.04f * u.metal[0]
    val scrim = mix(1f, 0.86f, u.lyricScrim)
    val pump = 1f - 0.08f * u.lowFreq
    for (c in 0 until 3) {
        var v = color[c] * grainTone
        v *= scrim
        v *= pump
        v /= 1f + max(v, 0f) * (0.28f + 0.35f * u.lyricScrim)
        color[c] = v
    }
    if (u.dithering) {
        val dither = interleavedGradientNoise(fragX, fragY) - 0.5f
        for (c in 0 until 3) color[c] += dither / 255f
    }
    for (c in 0 until 3) out[c] = color[c].coerceIn(0f, 1f)
}

private fun interleavedGradientNoise(x: Float, y: Float): Float = fract(52.9829189f * fract(x * 0.06711056f + y * 0.00583715f))

private fun okLabToSrgb(lab: Float, a: Float, b: Float): FloatArray {
    val lRoot = lab + 0.3963377774f * a + 0.2158037573f * b
    val mRoot = lab - 0.1055613458f * a - 0.0638541728f * b
    val sRoot = lab - 0.0894841775f * a - 1.2914855480f * b
    val l = lRoot * lRoot * lRoot
    val m = mRoot * mRoot * mRoot
    val s = sRoot * sRoot * sRoot
    return floatArrayOf(
        encodeSrgb(4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s),
        encodeSrgb(-1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s),
        encodeSrgb(-0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s),
    )
}

private val TINT = floatArrayOf(1.02f, 1f, 0.97f)
private val HIGHLIGHT = floatArrayOf(1f, 0.99f, 0.96f)
private const val MICRO_CELLS = 256f
private const val HASH_PERIOD = 256f
private const val GLINT_CELLS = 140f
private const val SPARKLE_THRESHOLD = 0.95f
private const val BRIGHT_FACE_PARTICLE_GAIN = 0.6f
private const val BRIGHT_FACE_RAMP_START = 0.3f
private const val BRIGHT_FACE_RAMP_END = 0.6f
private const val RIDGE_WIDTH = 0.018f
private const val FINE_SPEED = 1.35f

/** react-full 给背景的 fps（60）。 */
private const val FRAME_INTERVAL_NS = 1_000_000_000L / 60

/** 切后台回来时帧间隔会很大，封个顶，否则过渡会一帧跳完。 */
private const val MAX_FRAME_DELTA_MS = 250.0

/** 颜色与光照一轮的流动时间（秒）。 */
private const val COLOR_CYCLE_SECONDS = 8.0

/** 粒子沿锋线切线走完一轮的流动时间（秒）和每轮前进的距离（屏幕 UV）。 */
private const val FLOW_CYCLE_SECONDS = 4.0f
private const val FLOW_LENGTH = 0.04f

/** 还没拿到封面时的中性深色（sRGB 0..1）。 */
private val DEFAULT_COLORS = arrayOf(
    doubleArrayOf(0.13, 0.13, 0.15),
    doubleArrayOf(0.1, 0.1, 0.12),
    doubleArrayOf(0.17, 0.17, 0.19),
    doubleArrayOf(0.11, 0.11, 0.13),
)

/** [DEFAULT_COLORS] 的 OkLab，首尾相接（上游存进 Float32Array）。 */
internal val AMLL_TITANIUM_DEFAULT_OKLAB = FloatArray(12).also { out ->
    DEFAULT_COLORS.forEachIndexed { i, c ->
        val lab = amllSrgbToOkLab(c[0], c[1], c[2])
        for (k in 0 until 3) out[i * 3 + k] = lab[k].toFloat()
    }
}

/**
 * TitaniumRenderer 的状态：配色过渡、锋线迁移、低频平滑、两条时间轴。[advance] 每帧推进（对应 onTick + onRedraw），
 * [uniforms] 给出这一帧的着色器输入。不碰画布，单元测试可以直接驱动。
 */
internal class AmllTitaniumRenderer(random: () -> Double = { Math.random() }) {
    var options = AmllTitaniumOptions()

    /** 有歌词时背景收敛的程度；react-full 不传 hasLyric，目标一直是 0。 */
    var hasLyric = false
    private var lyricScrim = 0.0

    private var smoothedVolume = 0.0
    private var volume = 0.0

    /** 颜色呼吸用的流动时间（毫秒）。 */
    var frameTimeMs = 0.0
        private set

    /** 粒子流的独立时间轴（毫秒），低频越强走得越快。 */
    var flowTimeMs = 0.0
        private set

    private var transitionElapsed = PALETTE_TRANSITION_MS
    private val fromColors = AMLL_TITANIUM_DEFAULT_OKLAB.copyOf()
    private val toColors = AMLL_TITANIUM_DEFAULT_OKLAB.copyOf()
    private val colorBuffer = AMLL_TITANIUM_DEFAULT_OKLAB.copyOf()
    private val nextColors = FloatArray(12)

    private val seed = FloatArray(3)
    private val crestMotion = FloatArray(3)
    private val crestFrom = FloatArray(3)
    private val crestTo = FloatArray(3)
    private var crestShiftElapsed = 0.0
    private val grainOffset = FloatArray(2)
    private val paletteOrder = IntArray(4)

    private val uniforms = AmllTitaniumUniforms()

    init {
        // 每个实例掷一次：锋线相位与颗粒纹理位置
        for (i in 0 until 3) seed[i] = (random() * TAU).toFloat()
        grainOffset[0] = random().toFloat()
        grainOffset[1] = random().toFloat()
        rollPaletteOrder(random)
    }

    /** 重排主题色落到四个角上的顺序，每次取色洗一次。 */
    fun rollPaletteOrder(random: () -> Double) {
        for (i in paletteOrder.indices) paletteOrder[i] = i
        for (i in paletteOrder.size - 1 downTo 1) {
            val swap = floor(random() * (i + 1)).toInt()
            val t = paletteOrder[i]
            paletteOrder[i] = paletteOrder[swap]
            paletteOrder[swap] = t
        }
    }

    /** 换封面：从当前姿态出发，掷一个新的锋线目标。 */
    fun rollCrestTarget(random: () -> Double) {
        updateCrestMotion()
        crestMotion.copyInto(crestFrom)
        for (i in 0 until 2) {
            val sweep = (0.25 + random() * 0.6) * TAU
            crestTo[i] = (crestMotion[i] + if (random() < 0.5) -sweep else sweep).toFloat()
        }
        crestTo[2] = ((random() - 0.5) * 2 * CREST_SHIFT_Y).toFloat()
        crestShiftElapsed = 0.0
    }

    private fun updateCrestMotion() {
        val duration = max(0.0, options.crestShiftMs)
        if (duration <= 0 || crestShiftElapsed >= duration) {
            crestTo.copyInto(crestMotion)
            // 相位折回一圈内，避免长期累加后精度下降
            for (i in 0 until 2) crestMotion[i] = (((crestMotion[i] % TAU) + TAU) % TAU).toFloat()
            crestMotion.copyInto(crestTo)
            return
        }
        val t = crestShiftElapsed / duration
        val eased = t * t * t * (t * (t * 6 - 15) + 10)
        for (i in 0 until 3) crestMotion[i] = lerp(crestFrom[i].toDouble(), crestTo[i].toDouble(), eased).toFloat()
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
    fun clearCover() = transitionTo(AMLL_TITANIUM_DEFAULT_OKLAB, false)

    private fun transitionTo(next: FloatArray, immediate: Boolean) {
        if (immediate) {
            next.copyInto(fromColors)
        } else {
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
        // 余弦缓动：首尾都很软，中段也不会显得急
        val eased = 0.5 - 0.5 * cos(Math.PI * progress)
        for (i in colorBuffer.indices) colorBuffer[i] = lerp(fromColors[i].toDouble(), toColors[i].toDouble(), eased).toFloat()
    }

    /**
     * 推进 [deltaMs]（已封顶 250）。[flowing] 时两条时间轴走（× flowSpeed 1）；[lowFreq] 是这一帧的低频（0..1），
     * 先按 120ms 平滑再用；配色、锋线、歌词收敛总是走。
     */
    fun advance(deltaMs: Double, flowing: Boolean, lowFreq: Double) {
        // onTick
        if (flowing) frameTimeMs += deltaMs * FLOW_SPEED
        volume = lowFreq.coerceIn(0.0, 1.0)
        val volumeStep = min(1.0, deltaMs / 120)
        smoothedVolume += (volume - smoothedVolume) * volumeStep
        if (flowing) flowTimeMs += deltaMs * FLOW_SPEED * (1 + LOW_FREQ_FLOW_GAIN * smoothedVolume)
        // onRedraw
        val scrimStep = min(1.0, deltaMs / 350)
        lyricScrim += ((if (hasLyric) 1.0 else 0.0) - lyricScrim) * scrimStep
        if (transitionElapsed < PALETTE_TRANSITION_MS) transitionElapsed += deltaMs
        updateColorBuffer()
        if (crestShiftElapsed < options.crestShiftMs) crestShiftElapsed += deltaMs
        updateCrestMotion()
    }

    /** 配色、锋线、歌词收敛和低频回落都走完了：不流动时可以停帧。 */
    val settled: Boolean
        get() = transitionElapsed >= PALETTE_TRANSITION_MS &&
            abs((if (hasLyric) 1.0 else 0.0) - lyricScrim) < 0.001 &&
            crestShiftElapsed >= options.crestShiftMs &&
            abs(volume - smoothedVolume) < 0.001

    /** 这一帧在 [width]×[height]（像素）下的 uniform。 */
    fun uniforms(width: Float, height: Float): AmllTitaniumUniforms {
        val u = uniforms
        u.width = width
        u.height = height
        u.colorTime = ((frameTimeMs / 1000 / COLOR_CYCLE_SECONDS) % 1).toFloat()
        u.flowTime = (flowTimeMs / 1000).toFloat()
        colorBuffer.copyInto(u.colors)
        seed.copyInto(u.seed)
        crestMotion.copyInto(u.crestMotion)
        grainOffset.copyInto(u.grainOffset)
        val o = options
        u.metal[0] = o.grain.coerceIn(0f, 1f)
        u.metal[1] = o.sparkle.coerceIn(0f, 1f)
        u.metal[2] = o.sheen.coerceIn(0f, 1f)
        u.metal[3] = o.metalness.coerceIn(0f, 1f)
        u.lyricScrim = lyricScrim.toFloat()
        u.lowFreq = smoothedVolume.toFloat()
        u.dithering = o.dithering
        return u
    }

    private companion object {
        const val PALETTE_TRANSITION_MS = 1400.0
        const val FLOW_SPEED = 1.0
        const val TAU = Math.PI * 2
        const val CREST_SHIFT_Y = 0.12
        const val LOW_FREQ_FLOW_GAIN = 0.35

        fun lerp(from: Double, to: Double, amount: Double): Double = from + (to - from) * amount
    }
}

/** RuntimeShader 包一层：只建一次，每帧只更新 uniform。 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AmllTitaniumShader private constructor(private val shader: RuntimeShader) {
    val brush = ShaderBrush(shader)

    fun update(u: AmllTitaniumUniforms) {
        shader.setFloatUniform("uResolution", u.width, u.height)
        shader.setFloatUniform("uAspect", u.aspect)
        shader.setFloatUniform("uColorTime", u.colorTime)
        shader.setFloatUniform("uFlowTime", u.flowTime)
        shader.setFloatUniform("uFlowSpeed", u.flowSpeed)
        val c = u.colors
        shader.setFloatUniform("uColor0", c[0], c[1], c[2])
        shader.setFloatUniform("uColor1", c[3], c[4], c[5])
        shader.setFloatUniform("uColor2", c[6], c[7], c[8])
        shader.setFloatUniform("uColor3", c[9], c[10], c[11])
        shader.setFloatUniform("uSeed", u.seed[0], u.seed[1], u.seed[2])
        shader.setFloatUniform("uCrestMotion", u.crestMotion[0], u.crestMotion[1], u.crestMotion[2])
        shader.setFloatUniform("uGrainOffset", u.grainOffset[0], u.grainOffset[1])
        shader.setFloatUniform("uMetal", u.metal[0], u.metal[1], u.metal[2], u.metal[3])
        shader.setFloatUniform("uLyricScrim", u.lyricScrim)
        shader.setFloatUniform("uLowFreq", u.lowFreq)
        shader.setFloatUniform("uDithering", if (u.dithering) 1f else 0f)
    }

    companion object {
        fun createOrNull(): AmllTitaniumShader? = try {
            AmllTitaniumShader(RuntimeShader(TITANIUM_AGSL))
        } catch (_: RuntimeException) {
            null
        }
    }
}

/**
 * 当前设备能不能画 Titanium：Android 13 起、AGSL 编译得过。为假时调用方照上游 resolveBackgroundRenderer 退回网格背景。
 */
internal val amllTitaniumSupported: Boolean by lazy {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && AmllTitaniumShader.createOrNull() != null
}

/**
 * Titanium 流沙背景：AGSL 逐像素画，封面主色铺底，金属沙面随锋线起伏、沙粒沿锋线流动，低频越强越暗一点、流得越快。
 * 帧循环只在播放中（或过渡没走完）时跑；手机上限 60 帧，电视 30 帧。Android 13 以下画黑底（调用方应先看 [amllTitaniumSupported]）。
 * 读 `ctx.audio.bass`，模式要 wantsAudio。
 */
@Composable
internal fun AmllTitaniumBackground(ctx: LyricStageContext, modifier: Modifier = Modifier, options: AmllTitaniumOptions = AmllTitaniumOptions()) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Spacer(modifier.fillMaxSize().drawBehind { drawRect(Color.Black) })
        return
    }
    val context = LocalContext.current
    val shader = remember { AmllTitaniumShader.createOrNull() }
    val renderer = remember { AmllTitaniumRenderer() }
    val gate = remember { FrameGate(FRAME_INTERVAL_NS) }
    val tick = remember { mutableIntStateOf(0) }
    val generation = remember { mutableIntStateOf(0) }
    val shownCover = remember { arrayOfNulls<String>(1) }
    val tv = ctx.display.tv
    val cover = ctx.song.cover
    SideEffect {
        val current = renderer.options
        if (current.copy(paletteAlgorithm = options.paletteAlgorithm) != options) {
            renderer.options = options.copy(paletteAlgorithm = current.paletteAlgorithm)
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
            // 取图失败时保持现有配色、锋线不动（上游 setAlbum 在取图失败时直接返回）
            val palette = loadAmllPalette(context, cover, options.paletteAlgorithm) ?: return@LaunchedEffect
            val random = StageRandom(stableHash(cover))
            val next = { random.next().toDouble() }
            if (algorithmChanged && shownCover[0] == cover) {
                // 只换了算法：上游 setOptions 重洗四色顺序、直接到位，锋线不动
                renderer.rollPaletteOrder(next)
                renderer.setPalette(palette, immediate = true)
            } else {
                renderer.rollCrestTarget(next)
                renderer.rollPaletteOrder(next)
                renderer.setPalette(palette)
            }
            shownCover[0] = cover
        }
        generation.intValue++
        tick.intValue++
    }
    val flowing = !ctx.paused.value && !ctx.display.reduceMotion
    val audio = ctx.audio
    LaunchedEffect(renderer, flowing, tv, generation.intValue) {
        if (!flowing && renderer.settled) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            val done = withFrameNanos { now ->
                if (!(if (tv) TvFrameGate else gate).due(now)) return@withFrameNanos false
                val deltaMs = ((now - last) / 1e6).coerceIn(0.0, MAX_FRAME_DELTA_MS)
                last = now
                // 暂停、减少动画时低频按 0 收回（上游静态模式下不因低频重绘）
                val lowFreq = if (flowing && audio != null) audio.bass.toDouble() else 0.0
                renderer.advance(deltaMs, flowing, lowFreq)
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
                tick.intValue
                if (shader == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    drawRect(Color.Black)
                    return@drawBehind
                }
                shader.update(renderer.uniforms(size.width, size.height))
                drawRect(shader.brush)
            },
    )
}

/**
 * titanium.frag.glsl 翻成的 AGSL，逐行对着上面的 [amllTitaniumPixel]：fragCoord 是 y 向下的局部坐标，先翻成 gl_FragCoord；
 * u_colors[4] 拆成 uColor0..3，u_enableDithering 换成 uDithering（> 0.5 为开）；smoothstep(1.0, 0.5, d) 写成 1.0 − smoothstep(0.5, 1.0, d)。
 */
internal const val TITANIUM_AGSL = """
uniform float2 uResolution;
uniform float uAspect;
uniform float uColorTime;
uniform float uFlowTime;
uniform float uFlowSpeed;
uniform float3 uColor0;
uniform float3 uColor1;
uniform float3 uColor2;
uniform float3 uColor3;
uniform float3 uSeed;
uniform float3 uCrestMotion;
uniform float2 uGrainOffset;
uniform float4 uMetal;
uniform float uLyricScrim;
uniform float uLowFreq;
uniform float uDithering;

const float3 LUMA_WEIGHT = float3(0.2126, 0.7152, 0.0722);
const float3 TITANIUM_TINT = float3(1.02, 1.0, 0.97);
const float3 HIGHLIGHT_COLOR = float3(1.0, 0.99, 0.96);
const float MICRO_CELLS = 256.0;
const float HASH_PERIOD = 256.0;
const float GLINT_CELLS = 140.0;
const float SPARKLE_THRESHOLD = 0.95;
const float BRIGHT_FACE_PARTICLE_GAIN = 0.6;
const float BRIGHT_FACE_RAMP_START = 0.3;
const float BRIGHT_FACE_RAMP_END = 0.6;
const float RIDGE_WIDTH = 0.018;
const float FINE_SPEED = 1.35;

float encodeSrgb(float channel) {
    return channel <= 0.0031308 ? 12.92 * channel : 1.055 * pow(max(channel, 0.0), 1.0 / 2.4) - 0.055;
}

float3 okLabToSrgb(float3 color) {
    float lRoot = color.x + 0.3963377774 * color.y + 0.2158037573 * color.z;
    float mRoot = color.x - 0.1055613458 * color.y - 0.0638541728 * color.z;
    float sRoot = color.x - 0.0894841775 * color.y - 1.2914855480 * color.z;
    float l = lRoot * lRoot * lRoot;
    float m = mRoot * mRoot * mRoot;
    float s = sRoot * sRoot * sRoot;
    float3 linearColor = float3(
        4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s,
        -1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s,
        -0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s
    );
    return float3(encodeSrgb(linearColor.r), encodeSrgb(linearColor.g), encodeSrgb(linearColor.b));
}

float interleavedGradientNoise(float2 position) {
    return fract(52.9829189 * fract(dot(position, float2(0.06711056, 0.00583715))));
}

float4 hashGrid(float2 cell) {
    float4 p = fract(cell.xyxy * float4(0.1031, 0.1030, 0.0973, 0.1099));
    p += dot(p, p.wzxy + 33.33);
    return fract((p.xxyz + p.yzzw) * p.zywx);
}

float4 sampleSandLayer(float2 point, float scale, float2 shift, float2 flowOffset, float3 surfaceNormal, float3 halfDir, float gate) {
    float2 warped = point + 0.08 * float2(sin(point.y * 2.7 + uSeed.x * 3.0), cos(point.x * 2.3 + uSeed.y * 2.0));
    float2 base = warped * (scale * MICRO_CELLS);
    base += float2(sin(base.y * 0.11 + uSeed.x), cos(base.x * 0.09 + uSeed.y)) * 0.6;
    float2 grid = base + shift + mod(flowOffset * (scale * MICRO_CELLS), float2(HASH_PERIOD));
    float2 cell = floor(grid);
    float2 local = fract(grid);
    float4 rnd = hashGrid(mod(cell, HASH_PERIOD));
    float brightness = rnd.z;
    float presentRand = rnd.w;
    float sparkleRand = fract(rnd.z * 43.1 + rnd.w * 91.7);

    float threshold = mix(0.73, 0.37, gate);
    float present = smoothstep(threshold, threshold + 0.14, presentRand);
    float2 offset = (rnd.xy - 0.5) * 0.6;
    float radius = (0.3 + 0.3 * brightness) * mix(0.55, 1.0, gate);
    float distanceToCenter = length(local - 0.5 - offset) / max(radius, 0.001);
    float mask = (1.0 - smoothstep(0.5, 1.0, distanceToCenter)) * present;
    float pixelsPerCell = uResolution.y / (scale * MICRO_CELLS);
    mask *= clamp(radius * pixelsPerCell, 0.2, 1.0);
    float4 posRand = hashGrid(floor(point * GLINT_CELLS + shift * 97.0));
    float3 grainNormal = normalize(surfaceNormal + float3((rnd.xy - 0.5) * 0.8 + (posRand.xy - 0.5) * 1.4, 0.0));
    float sparkle = step(SPARKLE_THRESHOLD, sparkleRand);
    float alignment = dot(grainNormal, halfDir);
    float light = smoothstep(mix(0.74, 0.42, sparkle), mix(0.94, 0.8, sparkle), alignment);
    float glintGain = mix(0.9, 3.2, sparkle);

    return float4(mask, light * mask * glintGain, brightness * mask, 0.0);
}

float4 main(float2 fragCoord) {
    float2 glCoord = float2(fragCoord.x, uResolution.y - fragCoord.y);
    float2 uv = glCoord / uResolution;
    float2 point = float2((uv.x - 0.5) * uAspect, uv.y - 0.5);
    float colorPhase = uColorTime * 6.28318530718;

    float2 warp = float2(sin(point.y * 1.7 + colorPhase + uSeed.x), cos(point.x * 1.4 - colorPhase * 2.0 + uSeed.y)) * 0.08;
    float2 blended = point + warp;
    float blendX = smoothstep(-0.6, 0.6, blended.x);
    float blendY = smoothstep(-0.6, 0.6, blended.y);
    float3 okLab = mix(mix(uColor2, uColor3, blendX), mix(uColor0, uColor1, blendX), blendY);
    float3 base = okLabToSrgb(okLab);

    float luma = dot(base, LUMA_WEIGHT);
    base += TITANIUM_TINT * 0.02 * uMetal.z;
    float3 color = mix(base, float3(luma) * TITANIUM_TINT, uMetal.w);

    float3 lightDir = normalize(float3(0.18 + 0.3 * sin(colorPhase), 0.8, 0.55));
    float3 halfDir = normalize(lightDir + float3(0.0, 0.0, 1.0));

    float f1 = point.y - (0.45 * sin(point.x * 1.6 + uSeed.x + uCrestMotion.x) + 0.10 * sin(point.x * 3.4 + uSeed.y + uCrestMotion.y)) - uCrestMotion.z;
    float slope1 = -0.45 * 1.6 * cos(point.x * 1.6 + uSeed.x + uCrestMotion.x) - 0.10 * 3.4 * cos(point.x * 3.4 + uSeed.y + uCrestMotion.y);
    float crest = f1;
    float crestProximity = exp(-crest * crest * 6.0);

    float ridgeHeight = 0.55 + 0.15 * sin(point.x * 1.1 + uSeed.z * 4.0);
    float ridgeSlope = -ridgeHeight * crest / sqrt(crest * crest + RIDGE_WIDTH * RIDGE_WIDTH);
    float duneX = point.x * 1.8 + uSeed.x * 3.0;
    float duneY = point.y * 2.4 + point.x * 0.6 + uSeed.y * 5.0;
    float dhdx = ridgeSlope * (-slope1) + 0.10 * 1.8 * cos(duneX) + 0.10 * 0.6 * cos(duneY);
    float dhdy = ridgeSlope + 0.10 * 2.4 * cos(duneY);
    float3 surfaceNormal = normalize(float3(-dhdx, -dhdy, 1.0));

    float diffuse = max(dot(surfaceNormal, lightDir), 0.0);
    color *= 0.16 + 0.95 * diffuse;
    color *= mix(1.0, mix(0.48, 1.0, crestProximity), diffuse);
    color += TITANIUM_TINT * (diffuse * 0.05 + (1.0 - diffuse) * 0.015) * uMetal.z;
    float lightLevel = clamp(diffuse * mix(0.35, 1.0, crestProximity), 0.0, 1.0);
    float grainGate = 0.1 + 0.9 * lightLevel * lightLevel;
    grainGate *= mix(0.7, 1.0, smoothstep(0.06, 0.45, luma));

    float centerSlope = -0.45 * 1.6 * cos(uSeed.x) - 0.10 * 3.4 * cos(uSeed.y);
    float2 tangent = normalize(float2(1.0, -centerSlope));
    float directionSign = step(0.0, f1) * 2.0 - 1.0;
    float2 flowOffset = tangent * directionSign * (uFlowTime * uFlowSpeed);
    float2 grainPoint = point + uGrainOffset;

    float4 coarse = sampleSandLayer(grainPoint, 0.9, float2(0.0), flowOffset, surfaceNormal, halfDir, grainGate);
    float4 fine = sampleSandLayer(grainPoint, 2.9, float2(0.37, 0.61), flowOffset * FINE_SPEED, surfaceNormal, halfDir, grainGate);
    float sandMask = max(coarse.x, fine.x);
    float glint = max(coarse.y, fine.y);
    float grainBrightness = (coarse.z + fine.z) / max(coarse.x + fine.x, 0.001);

    float grainGain = mix(0.34, 1.0, smoothstep(0.0, 0.6, diffuse)) * mix(0.32, 1.0, crestProximity);
    grainGain *= mix(1.0, 0.7, uLyricScrim);
    float brightFaceGain = mix(1.0, BRIGHT_FACE_PARTICLE_GAIN, smoothstep(BRIGHT_FACE_RAMP_START, BRIGHT_FACE_RAMP_END, diffuse));

    color += HIGHLIGHT_COLOR * sandMask * (0.015 + 0.04 * grainBrightness) * uMetal.x * grainGain * brightFaceGain;
    color += HIGHLIGHT_COLOR * glint * (0.65 + 0.35 * grainBrightness) * (0.35 + 0.65 * diffuse) * uMetal.y * grainGain * brightFaceGain;

    color *= 1.0 + (grainBrightness - 0.5) * 0.04 * uMetal.x;
    color *= mix(1.0, 0.86, uLyricScrim);
    color *= 1.0 - 0.08 * uLowFreq;
    color = color / (1.0 + max(color, 0.0) * (0.28 + 0.35 * uLyricScrim));

    if (uDithering > 0.5) {
        float dither = interleavedGradientNoise(glCoord) - 0.5;
        color += float3(dither / 255.0);
    }
    return float4(clamp(color, 0.0, 1.0), 1.0);
}
"""
