/*
 * Folia, https://github.com/chthollyphile/folia-major
 * Copyright (C) chthollyphile and the Folia contributors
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
 *
 * The MeshGradient and Dithering shaders are ported from Paper Shaders 0.0.80
 * (https://github.com/paper-design/shaders, https://shaders.paper.design), Copyright 2026 Paper,
 * licensed under the Apache License, Version 2.0 (http://www.apache.org/licenses/LICENSE-2.0);
 * rewritten in Kotlin for the CPU, see below.
 */
// 2026-12-01 myMusic 改写：取自 Folia main（@a82d000d）的 src/components/visualizer/backgrounds/latent/LatentBackground.tsx、
// latent/tuning.ts、latent/entry.tsx、backgrounds/useBlendedColors.ts，src/utils/colorPalette.ts（extractRepresentativeColorsFromPixels）、
// src/utils/colorExtractor.ts（loadImagePixels）、src/utils/colorMix.ts（mixColors）、src/services/baseThemes.ts（DEFAULT_THEME，
// 即 Midnight）、src/types.ts（DEFAULT_LATENT_BACKGROUND_TUNING），styleTransition/softFocus.ts（换色时长 80 + 520ms）；
// 两段着色器取自 Paper Shaders 0.0.80 的 shaders/mesh-gradient.js、shaders/dithering.js、vertex-shader.js、shader-utils.js、
// shader-mount.js（u_time = 累计毫秒 × 流速 × 0.001），以及 shaders-react 0.0.80 的默认值（MeshGradient 按 contain、
// Dithering 按 none、scale 0.6）。
// 照原样：默认调参（displayMode both、colorSource cover-theme、enhancedBeatResponse 开、遮罩 35%）、配色和缺色回退、
// 音频响应的每个公式、暂停时流速乘 0.12 并按 300ms 时间常数缓过去、减少动画时停在第 0 帧（不加滤镜）、换色按 easeOut³ 逐通道取整混过去。
// 和上游不同的地方：
// - 两段着色器在 CPU 上算，所有 Android 版本一样（电视多是 Android 6–11，没有 RenderEffect / AGSL）。点阵按格算（一格 2.5dp，
//   随低频缩小），每格一个像素画进小图，再按点阵图层的放大倍数最近邻铺开，格边锐利；格子按画布中心对齐，和上游一样。
//   为了电视的 CPU 一帧够快，两样东西不逐格精确算：warp 图案的相位约每 10dp 精确算一次（cos 查 8192 段的表）、格间双线性
//   插值，约 2% 的格子在 Bayer 阈值边上判得和逐格精确算不同；MeshGradient 约每 20dp 精确算一次、双线性插值，平均差 1.6/255，
//   误差集中在颜色急转处（p99 17/255）。都见单测。阈值比较改成“相位到 π 整数倍的距离 ≤ 每档 Bayer 预先算好的角度”，
//   等价于原来的 smoothstep 比较。soft-light 混合、不透明度、35% 遮罩逐格做（W3C 公式），每帧按当前颜色建查找表。
//   MeshGradient 的颗粒（grainOverlay 0.01，最多 ±2/255 的逐像素噪点）不画。
// - 上游的音频是 Web Audio 的五段（0..255），这里舞台只有低、中、高三段（0..1）：中低取低和中的平均，人声取中频（所以
//   targetMid = max(中频, 人声) 就是中频），响度用舞台的 power。上游的平滑和起音衰减是按每帧（60Hz）写的，这里换成按帧间隔
//   折算（1 − (1 − k)^(dt·60)），电视 30 帧时速度不变。
// - 上游两张画布都最多 1280×720 像素再拉伸，点阵格在 1080p 上只有约 1.67 个画布像素、格边发糊；这里每格都是整格。
// - 取色：上游把 1024px 封面用浏览器高质量缩放画成 50×50；这里用播放页已经解出来的 128px 软件位图按面积平均缩到 50×50，
//   再跑原样移植的加权中位切分（单测对过上游 Node 输出）。
// - 主题固定 Midnight（播放页一直是深色），只做 cover-theme 一种取色；上游“智能动感模式”的节拍驱动已退役，不做。
package com.github.mytv.music.ui.player.stage

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.player.COLOR_SAMPLE_PX
import com.github.mytv.music.ui.player.RhythmFeed
import com.github.mytv.music.ui.player.TvFrameGate
import com.github.mytv.music.ui.player.rememberSystemAnimationsOff
import com.github.mytv.music.ui.theme.LocalAppearance
import com.github.mytv.music.ui.theme.coverColorCacheKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** Folia 默认主题 Midnight（baseThemes.ts 的 DEFAULT_THEME）和 DEFAULT_LATENT_BACKGROUND_TUNING。 */
internal object LatentTuning {
    const val BACKGROUND = 0xFF09090B.toInt()
    const val PRIMARY = 0xFFF4F4F5.toInt()
    const val ACCENT = 0xFFF4F4F5.toInt()
    const val SECONDARY = 0xFF71717A.toInt()

    const val DITHER_SPEED = 0.1f
    const val DITHER_AUDIO_SPEED = 1.2f
    const val DITHER_SIZE = 2.5f
    const val DITHER_OPACITY = 0.55f
    const val MESH_SPEED = 0.3f
    const val MESH_AUDIO_SPEED = 2f
    const val MESH_DISTORTION = 0.8f
    const val MESH_SWIRL = 0.1f
    const val OVERLAY_OPACITY = 0.35f
    const val GRAIN_OVERLAY = 0.01f

    /** Dithering 的 sizing：fit none、scale 0.6（shaders-react 的默认预设）。 */
    const val DITHER_PATTERN_SCALE = 0.6f
    const val MESH_LAYER_SCALE = 1.025f
    const val DITHER_LAYER_SCALE = 1.015f
    const val PAUSED_SPEED_SCALE = 0.12f
    const val PAUSE_EASE_MS = 300f

    /** 换色时长：宿主的 softFocus 转场 enter.delay + enter.duration。 */
    const val BLEND_MS = 600f

    /** 低频最大时的点阵大小（max(0.5, 2.5 − 2.5 × 0.34)），按它分配格子图。 */
    val MIN_DITHER_SIZE = max(0.5f, DITHER_SIZE - DITHER_SIZE * 0.34f)
}

// ---------------------------------------------------------------- Paper Shaders 0.0.80 的两段着色器

/** 着色器移植：逐像素的精确版（金标准单测用）和格子图共用同一份算式，只是三角函数换成查表。 */
internal object PaperShaders {
    private val BAYER_4X4 = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

    /** 4×4 Bayer 表（dithering.js 的 bayer4x4，行优先，y 向上）。 */
    fun bayer4(x: Int, y: Int): Int = BAYER_4X4[(y and 3) * 4 + (x and 3)]

    /**
     * MeshGradient 一个像素：[fragX]、[fragY] 是 gl_FragCoord（左下为原点，像素中心带 .5），[width]×[height] 是画布，
     * fit contain、scale 1。[colors] 是 ARGB，最多 10 个。返回 RGB（不透明度这里恒为 1），按 8 位取整。
     */
    fun meshGradient(
        fragX: Float,
        fragY: Float,
        width: Float,
        height: Float,
        time: Float,
        colors: IntArray,
        distortion: Float,
        swirl: Float,
        grainOverlay: Float,
    ): Int {
        val count = colors.size
        val pos = FloatArray(count * 2)
        val rgb = colorFloats(colors)
        val t = meshT(time)
        meshPositions(t, count, pos, ::sinF, ::cosF)
        // 顶点着色器的 v_objectUV：fit contain 时盒子是短边见方
        val box = min(width, height)
        val ux = (fragX / width - 0.5f) * (width / box) + 0.5f
        val uy = (fragY / height - 0.5f) * (height / box) + 0.5f
        val out = FloatArray(3)
        meshCore(ux, uy, t, distortion, swirl, pos, rgb, count, out, ::sinF, ::cosF) { it.pow(3.5f) }
        if (grainOverlay > 0f) applyGrain(ux * 1000f, uy * 1000f, grainOverlay, out)
        return packRgb(out[0], out[1], out[2])
    }

    /**
     * Dithering（shape warp、type 4x4）一个像素的 shape + (bayer − 0.5)；≥ 0.5 时是前景色。参数同 [meshGradient]，
     * [pixelRatio] 是 u_pixelRatio，[pxSize] 是 u_pxSize（CSS 像素），sizing 按 fit none、[scale]。
     */
    fun ditheringValue(
        fragX: Float,
        fragY: Float,
        width: Float,
        height: Float,
        pixelRatio: Float,
        pxSize: Float,
        time: Float,
        scale: Float = LatentTuning.DITHER_PATTERN_SCALE,
    ): Float {
        val t = 0.5f * time
        val px = pxSize * pixelRatio
        val cellX = (fragX - 0.5f * width) / px
        val cellY = (fragY - 0.5f * height) / px
        val pixelizedX = (floor(cellX) + 0.5f) * px
        val pixelizedY = (floor(cellY) + 0.5f) * px
        // 图案坐标：normalizedUV × 分辨率 ÷ 像素比 ÷ scale + 0.5（origin 居中、没有偏移和旋转时其余几项都是 0）
        val sx = ((pixelizedX / width) * width / pixelRatio / scale + 0.5f) * 0.003f
        val sy = ((pixelizedY / height) * height / pixelRatio / scale + 0.5f) * 0.003f
        val phase = warpPhase(sx, sy, t, ::cosF)
        val shape = warpShape(abs(sinF(phase)))
        val bx = (fract(cellX / 4f) * 4f).toInt()
        val by = (fract(cellY / 4f) * 4f).toInt()
        return shape + (BAYER_4X4[by * 4 + bx] / 16f - 0.5f)
    }

    /** warp 图案：shapeUV 先乘 0.003，五轮扭曲，返回 sin 里的相位 t − y − x。 */
    inline fun warpPhase(x0: Float, y0: Float, t: Float, cos: (Float) -> Float): Float {
        var x = x0
        var y = y0
        x += 0.6f * cos(2.5f * y + t)
        y += 0.6f * cos(1.5f * x + t)
        x += 0.3f * cos(5f * y + t)
        y += 0.3f * cos(3f * x + t)
        x += 0.2f * cos(7.5f * y + t)
        y += 0.2f * cos(4.5f * x + t)
        x += 0.15f * cos(10f * y + t)
        y += 0.15f * cos(6f * x + t)
        x += 0.12f * cos(12.5f * y + t)
        y += 0.12f * cos(7.5f * x + t)
        return t - y - x
    }

    /** shape = smoothstep(0.02, 1, 0.15 / max(0.001, |sin 相位|))。 */
    fun warpShape(absSin: Float): Float = smoothstep(0.02f, 1f, 0.15f / max(0.001f, absSin))

    /**
     * 每档 Bayer 值 k（0..15）的判定角：相位到 π 整数倍的距离不超过它时是前景。shape 随 |sin| 单调减，
     * shape + k/16 − 0.5 ≥ 0.5 就是 |sin 相位| ≤ 0.15 / x，x 是 smoothstep(0.02, 1, x) = 1 − k/16 的解。
     */
    val warpThresholds: FloatArray = FloatArray(16) { k ->
        val target = 1.0 - k / 16.0
        val x = if (target >= 1.0) 1.0 else 0.02 + 0.98 * (0.5 - kotlin.math.sin(asin(1.0 - 2.0 * target) / 3.0))
        val limit = 0.15 / x
        if (limit >= 1.0) 10f else asin(limit).toFloat()
    }

    /** t = 0.5 × (u_time + 41.5)（firstFrameOffset）。 */
    fun meshT(time: Float): Float = 0.5f * (time + 41.5f)

    /** getPosition(i, t)：各色控制点，逐帧算一次。 */
    inline fun meshPositions(t: Float, count: Int, out: FloatArray, sin: (Float) -> Float, cos: (Float) -> Float) {
        for (i in 0 until count) {
            val fi = i.toFloat()
            val a = fi * 0.37f
            val b = 0.6f + fract(fi / 3f) * 0.9f
            val c = 0.8f + fract((fi + 1f) / 4f)
            out[i * 2] = 0.5f + 0.5f * sin(t * b + a)
            out[i * 2 + 1] = 0.5f + 0.5f * cos(t * c + a * 1.5f)
        }
    }

    /**
     * mesh-gradient.js 的 main（不含颗粒）：[ux]、[uy] 是 uv（v_objectUV + 0.5），[rgb] 各色 0..1，结果 0..1 写进 [out]。
     * [pow35] 是 pow(d, 3.5)。
     */
    inline fun meshCore(
        ux: Float,
        uy: Float,
        t: Float,
        distortion: Float,
        swirl: Float,
        pos: FloatArray,
        rgb: FloatArray,
        count: Int,
        out: FloatArray,
        sin: (Float) -> Float,
        cos: (Float) -> Float,
        pow35: (Float) -> Float,
    ) {
        var x = ux
        var y = uy
        val rx0 = x - 0.5f
        val ry0 = y - 0.5f
        val radius = smoothstep(0f, 1f, sqrt(rx0 * rx0 + ry0 * ry0))
        val center = 1f - radius
        var sy = smoothstep(0f, 1f, y)
        x += distortion * center / 1f * sin(t + 0.4f * sy) * cos(0.2f * t + 2.4f * sy)
        y += distortion * center / 1f * cos(t + 2f * smoothstep(0f, 1f, x))
        sy = smoothstep(0f, 1f, y)
        x += distortion * center / 2f * sin(t + 0.8f * sy) * cos(0.2f * t + 4.8f * sy)
        y += distortion * center / 2f * cos(t + 4f * smoothstep(0f, 1f, x))
        // rotate(uv − 0.5, −angle)
        val angle = 3f * swirl * radius
        val c = cos(-angle)
        val s = sin(-angle)
        val dx = x - 0.5f
        val dy = y - 0.5f
        val qx = c * dx - s * dy + 0.5f
        val qy = s * dx + c * dy + 0.5f
        var r = 0f
        var g = 0f
        var b = 0f
        var total = 0f
        for (i in 0 until count) {
            val ex = qx - pos[i * 2]
            val ey = qy - pos[i * 2 + 1]
            val weight = 1f / (pow35(sqrt(ex * ex + ey * ey)) + 1e-3f)
            r += rgb[i * 3] * weight
            g += rgb[i * 3 + 1] * weight
            b += rgb[i * 3 + 2] * weight
            total += weight
        }
        val norm = max(1e-4f, total)
        out[0] = r / norm
        out[1] = g / norm
        out[2] = b / norm
    }

    /** grainOverlay（只在逐像素的精确版里画）。[gx]、[gy] 是 grainUV = uv × 1000（扭曲之前的 uv）。 */
    private fun applyGrain(gx: Float, gy: Float, amount: Float, out: FloatArray) {
        val c1 = cosF(1f)
        val s1 = sinF(1f)
        val c2 = cosF(2f)
        val s2 = sinF(2f)
        var grain = valueNoise(c1 * gx - s1 * gy + 3f, s1 * gx + c1 * gy + 3f)
        grain += (valueNoise(c2 * gx - s2 * gy - 1f, s2 * gx + c2 * gy - 1f) - grain) * 0.5f
        grain = grain.pow(1.3f)
        val v = grain * 2f - 1f
        val target = if (v >= 0f) 1f else 0f
        val strength = (amount * abs(v)).pow(0.8f) * 0.35f
        for (i in 0..2) out[i] += (target - out[i]) * strength
    }

    private fun valueNoise(x: Float, y: Float): Float {
        val ix = floor(x)
        val iy = floor(y)
        val fx = x - ix
        val fy = y - iy
        val a = hash21(ix, iy)
        val b = hash21(ix + 1f, iy)
        val c = hash21(ix, iy + 1f)
        val d = hash21(ix + 1f, iy + 1f)
        val ux = fx * fx * (3f - 2f * fx)
        val uy = fy * fy * (3f - 2f * fy)
        val x1 = a + (b - a) * ux
        val x2 = c + (d - c) * ux
        return x1 + (x2 - x1) * uy
    }

    private fun hash21(px: Float, py: Float): Float {
        var x = fract(px * 0.3183099f) + 0.1f
        var y = fract(py * 0.3678794f) + 0.1f
        val d = x * (x + 19.19f) + y * (y + 19.19f)
        x += d
        y += d
        return fract(x * y)
    }

    fun colorFloats(colors: IntArray): FloatArray = FloatArray(colors.size * 3) { i ->
        val c = colors[i / 3]
        when (i % 3) {
            0 -> ((c shr 16) and 0xFF) / 255f
            1 -> ((c shr 8) and 0xFF) / 255f
            else -> (c and 0xFF) / 255f
        }
    }

    fun sinF(x: Float): Float = kotlin.math.sin(x)

    fun cosF(x: Float): Float = kotlin.math.cos(x)
}

/** 查表的 sin / cos：4096 段线性插值，误差 3e-7，格子图的 MeshGradient 里代替精确的三角函数。 */
internal object FastTrig {
    private const val SIZE = 4096
    private const val TO_INDEX = (SIZE / (2.0 * PI)).toFloat()
    private const val QUARTER = (PI / 2.0).toFloat()
    private val table = FloatArray(SIZE + 1) { kotlin.math.sin(it * 2.0 * PI / SIZE).toFloat() }

    fun sin(x: Float): Float {
        val f = x * TO_INDEX
        var i = f.toInt()
        if (f < i) i--
        val frac = f - i
        val k = i and (SIZE - 1)
        val a = table[k]
        return a + (table[k + 1] - a) * frac
    }

    fun cos(x: Float): Float = sin(x + QUARTER)
}

internal fun fract(x: Float): Float = x - floor(x)

internal fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
    val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** 0..1 的 RGB 按 8 位取整打包成不透明 ARGB。 */
internal fun packRgb(r: Float, g: Float, b: Float): Int =
    (0xFF shl 24) or (unit8(r) shl 16) or (unit8(g) shl 8) or unit8(b)

private fun unit8(v: Float): Int = floor(v.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

/** W3C Compositing 的 soft-light：[backdrop] 是下层（mesh），[source] 是上层（点阵），都是 0..1。 */
internal fun softLight(backdrop: Float, source: Float): Float {
    if (source <= 0.5f) return backdrop - (1f - 2f * source) * backdrop * (1f - backdrop)
    val d = if (backdrop <= 0.25f) ((16f * backdrop - 12f) * backdrop + 4f) * backdrop else sqrt(backdrop)
    return backdrop + (2f * source - 1f) * (d - backdrop)
}

// ---------------------------------------------------------------- Folia 的音频响应和配色

/** resolveLatentBroadbandEnergy：五段已经归一到 0..1（上游先除 255）。 */
internal fun latentBroadbandEnergy(bass: Float, lowMid: Float, mid: Float, vocal: Float, treble: Float): Float {
    val energy = bass.coerceIn(0f, 1f) * 0.22f + lowMid.coerceIn(0f, 1f) * 0.18f + mid.coerceIn(0f, 1f) * 0.22f +
        vocal.coerceIn(0f, 1f) * 0.28f + treble.coerceIn(0f, 1f) * 0.1f
    return energy.pow(0.55f)
}

/** resolveLatentOnsetPulse：[decay] 是上一帧起音的衰减（上游每帧 0.84）。 */
internal fun latentOnsetPulse(current: Float, previous: Float, previousPulse: Float, decay: Float = 0.84f): Float =
    max(previousPulse * decay, ((current - previous) * 7f).coerceIn(0f, 1f))

/** resolveLatentBeatSpeedTarget。 */
internal fun latentBeatSpeedTarget(energy: Float, onset: Float): Float = (energy * 0.42f + onset * 0.85f).coerceIn(0f, 1f)

/** resolveLatentShaderSpeed。 */
internal fun latentShaderSpeed(base: Float, audio: Float, amount: Float, paused: Boolean): Float =
    (if (paused) base * LatentTuning.PAUSED_SPEED_SCALE else base + (audio - base) * amount).coerceIn(0f, 2f)

/** 上游按 60Hz 每帧写的缓动系数 [perFrame]，折算到 [frames]（帧间隔 ÷ 1/60 秒）帧。 */
internal fun latentEase(perFrame: Float, frames: Float): Float = 1f - (1f - perFrame).pow(frames)

/**
 * resolveLatentShaderColors（cover-theme）加上宿主的底色，排成 useBlendedColors 那一串：
 * [底色, 点阵背景, 点阵前景, mesh 0..5]。封面色缺的位置：c0 → 次色、c1 → 主色、c2 → c0、c3 → c1。
 */
internal fun latentPalette(cover: IntArray): IntArray {
    val c0 = cover.getOrNull(0) ?: LatentTuning.SECONDARY
    val c1 = cover.getOrNull(1) ?: LatentTuning.PRIMARY
    val c2 = cover.getOrNull(2) ?: c0
    val c3 = cover.getOrNull(3) ?: c1
    val bg = LatentTuning.BACKGROUND
    return intArrayOf(bg, bg, c0, c0, c1, c2, c3, bg, LatentTuning.ACCENT)
}

/** mixColors：逐通道线性混合后取整（Math.round，0.5 进位）。 */
internal fun latentMix(from: Int, to: Int, amount: Float): Int {
    val t = amount.coerceIn(0f, 1f)
    fun channel(shift: Int): Int {
        val a = (from shr shift) and 0xFF
        val b = (to shr shift) and 0xFF
        return floor(a + (b - a) * t + 0.5f).toInt()
    }
    return (0xFF shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

/**
 * extractRepresentativeColorsFromPixels：按 4 位量化成直方图，按权重做中位切分，取 [count] 个、按占比排。
 * [rgba] 是 RGBA 字节（0..255）连排，和画布的 getImageData 一样；alpha 低于 128 的像素不算。
 */
internal fun representativeColors(rgba: IntArray, count: Int = 6): IntArray {
    if (count <= 0) return IntArray(0)
    // LinkedHashMap：和 JS 的 Map 一样按插入顺序，切分时的稳定排序才和上游同序
    val histogram = LinkedHashMap<Int, LongArray>()
    var index = 0
    while (index + 3 < rgba.size) {
        if (rgba[index + 3] >= 128) {
            val r = rgba[index]
            val g = rgba[index + 1]
            val b = rgba[index + 2]
            val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            val entry = histogram.getOrPut(key) { LongArray(4) }
            entry[0] += r.toLong()
            entry[1] += g.toLong()
            entry[2] += b.toLong()
            entry[3]++
        }
        index += 4
    }
    val colors = histogram.values.map { e ->
        WeightedColor(jsRound(e[0].toDouble() / e[3]), jsRound(e[1].toDouble() / e[3]), jsRound(e[2].toDouble() / e[3]), e[3])
    }
    if (colors.isEmpty()) return IntArray(0)
    val buckets = mutableListOf(ColorBucket(colors, colors.sumOf { it.weight }))
    while (buckets.size < min(count, colors.size)) {
        var bucketIndex = -1
        var bestScore = -1.0
        for ((i, bucket) in buckets.withIndex()) {
            if (bucket.colors.size < 2) continue
            val widest = max(channelRange(bucket.colors, 0), max(channelRange(bucket.colors, 1), channelRange(bucket.colors, 2)))
            val score = widest * sqrt(bucket.weight.toDouble())
            if (score > bestScore) {
                bestScore = score
                bucketIndex = i
            }
        }
        if (bucketIndex < 0) break
        val split = splitBucket(buckets[bucketIndex]) ?: break
        buckets.removeAt(bucketIndex)
        buckets.addAll(bucketIndex, split.toList())
    }
    return buckets.map { bucket ->
        var r = 0L
        var g = 0L
        var b = 0L
        for (c in bucket.colors) {
            r += c.r * c.weight
            g += c.g * c.weight
            b += c.b * c.weight
        }
        WeightedColor(jsRound(r.toDouble() / bucket.weight), jsRound(g.toDouble() / bucket.weight), jsRound(b.toDouble() / bucket.weight), bucket.weight)
    }.sortedByDescending { it.weight }.map { (0xFF shl 24) or (it.r shl 16) or (it.g shl 8) or it.b }.toIntArray()
}

private class WeightedColor(val r: Int, val g: Int, val b: Int, val weight: Long) {
    fun channel(i: Int): Int = when (i) {
        0 -> r
        1 -> g
        else -> b
    }
}

private class ColorBucket(val colors: List<WeightedColor>, val weight: Long)

private fun channelRange(colors: List<WeightedColor>, channel: Int): Int {
    var lo = 255
    var hi = 0
    for (c in colors) {
        lo = min(lo, c.channel(channel))
        hi = max(hi, c.channel(channel))
    }
    return hi - lo
}

private fun splitBucket(bucket: ColorBucket): Pair<ColorBucket, ColorBucket>? {
    if (bucket.colors.size < 2) return null
    val ranges = IntArray(3) { channelRange(bucket.colors, it) }
    var channel = 0
    for (candidate in 1..2) if (ranges[candidate] > ranges[channel]) channel = candidate
    val sorted = bucket.colors.sortedBy { it.channel(channel) }
    val midpoint = bucket.weight / 2.0
    var accumulated = 0L
    var splitIndex = 1
    for (i in 0 until sorted.size - 1) {
        accumulated += sorted[i].weight
        splitIndex = i + 1
        if (accumulated >= midpoint) break
    }
    val left = sorted.subList(0, splitIndex)
    val right = sorted.subList(splitIndex, sorted.size)
    return ColorBucket(left, left.sumOf { it.weight }) to ColorBucket(right, right.sumOf { it.weight })
}

/** JS 的 Math.round：0.5 往正无穷进。 */
private fun jsRound(v: Double): Int = floor(v + 0.5).toInt()

/**
 * loadImagePixels 的替身：把 [bitmap] 按面积平均缩成 [size]×[size]（上游画进 50×50 的画布，不裁成正方形），
 * 返回 RGBA 字节。每个源像素按落在目标格里的面积分摊；颜色按预乘算再还原，和画布一样。
 */
internal fun areaResampleRgba(argb: IntArray, width: Int, height: Int, size: Int = 50): IntArray {
    val acc = DoubleArray(size * size * 4)
    val sx = size.toDouble() / width
    val sy = size.toDouble() / height
    for (y in 0 until height) {
        val y0 = y * sy
        val y1 = (y + 1) * sy
        for (x in 0 until width) {
            val p = argb[y * width + x]
            val a = ((p ushr 24) and 0xFF) / 255.0
            val r = ((p shr 16) and 0xFF) * a
            val g = ((p shr 8) and 0xFF) * a
            val b = (p and 0xFF) * a
            val x0 = x * sx
            val x1 = (x + 1) * sx
            var ty = floor(y0).toInt()
            while (ty < size && ty < y1) {
                val hy = min(y1, ty + 1.0) - max(y0, ty.toDouble())
                if (hy > 0) {
                    var tx = floor(x0).toInt()
                    while (tx < size && tx < x1) {
                        val wx = min(x1, tx + 1.0) - max(x0, tx.toDouble())
                        if (wx > 0) {
                            val w = wx * hy
                            val o = (ty * size + tx) * 4
                            acc[o] += r * w
                            acc[o + 1] += g * w
                            acc[o + 2] += b * w
                            acc[o + 3] += a * w
                        }
                        tx++
                    }
                }
                ty++
            }
        }
    }
    // 每个目标格的面积是 1
    return IntArray(size * size * 4) { i ->
        val cell = i / 4 * 4
        val alpha = acc[cell + 3]
        if (i % 4 == 3) {
            jsRound(alpha * 255).coerceIn(0, 255)
        } else if (alpha <= 0) {
            0
        } else {
            jsRound(acc[i] / alpha).coerceIn(0, 255)
        }
    }
}

private val latentColorCache = LruCache<String, IntArray>(LATENT_COLOR_CACHE)

/** 内存里已有的封面代表色，组合时当初值。 */
internal fun cachedLatentColors(url: String): IntArray? = if (url.isBlank()) null else latentColorCache.get(url)

/**
 * 封面的 6 个代表色（extractRepresentativeColors(url, 6)）；取不到图时是空数组（按 Midnight 回退）。
 * 用播放页取种子色时已经解出来的 128px 软件位图，通常直接命中内存。
 */
internal suspend fun latentCoverColors(context: Context, url: String): IntArray {
    if (url.isBlank()) return IntArray(0)
    latentColorCache.get(url)?.let { return it }
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(COLOR_SAMPLE_PX)
        .allowHardware(false)
        .memoryCacheKey(coverColorCacheKey(url))
        .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return IntArray(0)
    val colors = withContext(Dispatchers.Default) {
        runCatching {
            val bitmap = result.image.toBitmap()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            representativeColors(areaResampleRgba(pixels, bitmap.width, bitmap.height), 6)
        }.getOrNull()
    } ?: return IntArray(0)
    latentColorCache.put(url, colors)
    return colors
}

// ---------------------------------------------------------------- 每帧的参数

/**
 * 一帧要画的东西：两段着色器的时间（u_time）和 uniform、图层的 CSS 样式。[saturate] 为 NaN 时不加滤镜（静帧，
 * 上游 staticMode 不跑帧循环，滤镜一直没写上）。[colors] 是 [latentPalette] 那一串。
 */
internal class LatentFrame(
    val meshTime: Float,
    val ditherTime: Float,
    val distortion: Float,
    val swirl: Float,
    val pxSize: Float,
    val ditherOpacity: Float,
    val ditherLayerScale: Float,
    val meshLayerScale: Float,
    val saturate: Float,
    val brightness: Float,
    val colors: IntArray,
) {
    companion object {
        /** 第 0 帧，减少动画和缩略图用。 */
        fun still(colors: IntArray) = LatentFrame(
            0f, 0f, LatentTuning.MESH_DISTORTION, LatentTuning.MESH_SWIRL, LatentTuning.DITHER_SIZE, LatentTuning.DITHER_OPACITY,
            LatentTuning.DITHER_LAYER_SCALE, LatentTuning.MESH_LAYER_SCALE, Float.NaN, 1f, colors,
        )
    }
}

/**
 * LatentBackground.tsx 的帧循环：平滑音频、算起音和流速、暂停缓动，累计两段着色器的时间。只在主线程用。
 * 时间按上游 ShaderMount 记：毫秒 × 流速，传进着色器时乘 0.001。
 */
internal class LatentMotion(paused: Boolean) {
    private var meshFrameMs = 0.0
    private var ditherFrameMs = 0.0
    private var playing = if (paused) 0f else 1f
    private var started = false
    var power = 0f
        private set
    var bass = 0f
        private set
    var mid = 0f
        private set
    private var beatSpeed = 0f
    private var previousEnergy = 0f
    private var onset = 0f
    var meshSpeed = 0f
        private set
    var ditherSpeed = 0f
        private set

    /** 推进 [dtMs] 毫秒。音频四项都是 0..1（舞台的 power、bass、mid、treble），没有分析时传 0。 */
    fun step(dtMs: Float, paused: Boolean, audioPower: Float, audioBass: Float, audioMid: Float, audioTreble: Float) {
        val frames = dtMs / FRAME_MS
        val pauseStep = if (started) 1f - exp(-dtMs / LatentTuning.PAUSE_EASE_MS) else 0f
        started = true
        playing += ((if (paused) 0f else 1f) - playing) * pauseStep
        // 中低取低和中的平均，人声取中频
        val lowMid = (audioBass + audioMid) * 0.5f
        val energy = if (paused) 0f else latentBroadbandEnergy(audioBass, lowMid, audioMid, audioMid, audioTreble)
        power += ((if (paused) 0f else audioPower.coerceIn(0f, 1f)) - power) * latentEase(0.12f, frames)
        bass += ((if (paused) 0f else audioBass.coerceIn(0f, 1f)) - bass) * latentEase(0.16f, frames)
        mid += ((if (paused) 0f else audioMid.coerceIn(0f, 1f)) - mid) * latentEase(0.13f, frames)
        onset = latentOnsetPulse(energy, previousEnergy, onset, ONSET_DECAY.pow(frames))
        previousEnergy = energy
        val target = latentBeatSpeedTarget(energy, onset)
        beatSpeed += (target - beatSpeed) * latentEase(if (target > beatSpeed) 0.42f else 0.14f, frames)
        meshSpeed = speedOf(LatentTuning.MESH_SPEED, LatentTuning.MESH_AUDIO_SPEED)
        ditherSpeed = speedOf(LatentTuning.DITHER_SPEED, LatentTuning.DITHER_AUDIO_SPEED)
        meshFrameMs += dtMs * meshSpeed
        ditherFrameMs += dtMs * ditherSpeed
    }

    private fun speedOf(base: Float, audio: Float): Float {
        val still = latentShaderSpeed(base, audio, beatSpeed, true)
        return still + (latentShaderSpeed(base, audio, beatSpeed, false) - still) * playing
    }

    /** 这一帧的着色器参数和图层样式。 */
    fun frame(colors: IntArray): LatentFrame = LatentFrame(
        meshTime = (meshFrameMs * 1e-3).toFloat(),
        ditherTime = (ditherFrameMs * 1e-3).toFloat(),
        distortion = LatentTuning.MESH_DISTORTION + power * 0.62f,
        swirl = LatentTuning.MESH_SWIRL + mid * 0.38f,
        pxSize = max(0.5f, LatentTuning.DITHER_SIZE - bass * LatentTuning.DITHER_SIZE * 0.34f),
        ditherOpacity = min(1f, LatentTuning.DITHER_OPACITY + bass * 0.25f),
        ditherLayerScale = LatentTuning.DITHER_LAYER_SCALE + bass * 0.025f,
        meshLayerScale = LatentTuning.MESH_LAYER_SCALE + power * 0.018f,
        saturate = 1.04f + mid * 0.34f,
        brightness = 0.94f + power * 0.16f,
        colors = colors,
    )

    private companion object {
        const val FRAME_MS = 1000f / 60f
        const val ONSET_DECAY = 0.84f
    }
}

// ---------------------------------------------------------------- 格子图

/**
 * 画好的一张格子图：每格一个像素，[cols]×[rows] 格；画的时候平移到 ([left], [top])、每格放大成 [cellPx] 像素，最近邻。
 */
internal class LatentShot(val image: ImageBitmap, val cols: Int, val rows: Int, val left: Float, val top: Float, val cellPx: Float)

/** warp 用的最近邻 cos 表：8192 段，误差 ≤ 4e-4。电视的顺序执行核上比插值的 [FastTrig] 快一倍。 */
private const val WARP_COS_SIZE = 8192
private const val WARP_COS_INDEX = (WARP_COS_SIZE / (2.0 * PI)).toFloat()

/** 加上 32 圈再取整：参数不小于 −200 时下标都是正的，取整就是四舍五入。 */
private const val WARP_COS_OFFSET = WARP_COS_SIZE * 32 + 0.5f
private val warpCosTable = FloatArray(WARP_COS_SIZE) { kotlin.math.cos(it * 2.0 * PI / WARP_COS_SIZE).toFloat() }

private fun warpCos(x: Float): Float = warpCosTable[(x * WARP_COS_INDEX + WARP_COS_OFFSET).toInt() and (WARP_COS_SIZE - 1)]


/**
 * 在 CPU 上画一帧 Latent：点阵格子图里每格是“mesh 的颜色 soft-light 上点阵色、再盖 35% 底色”的结果。
 * 格子按画布中心对齐（i = ⌊(x − W/2) / 格宽⌋，y 向上，和 gl_FragCoord 一样）；位图第 0 行是最上面那行格子。
 * 两层网格：相位网格每隔 [step] 格（约 10dp）一个点，精确算 warp 相位；颜色网格再稀一倍（约 20dp），精确算 MeshGradient、
 * 加滤镜、查表得到两种点阵色各自混好的颜色。格子从两层网格各自双线性插值，再按相位挑颜色。
 * 不是线程安全的：同一时间只在一个后台任务里用。
 */
internal class LatentRenderer {
    var cols = 0
        private set
    var rows = 0
        private set

    /** 相位网格每隔几格一个点；颜色网格是它的 [MESH_EVERY] 倍。 */
    var step = 1
        private set

    private val meshPos = FloatArray(12)
    private val meshRgb = FloatArray(18)
    private var gridCols = 0
    private var gridRows = 0
    private var meshCols = 0
    private var meshRows = 0

    /** 相位网格上的相位 ÷ π + [PHASE_OFFSET]（插值是线性的，先除好；加的整数让它恒为正）。 */
    private var phase = FloatArray(0)

    /** 颜色网格上两种点阵色各自混好的 ARGB。 */
    private var front = IntArray(0)
    private var back = IntArray(0)
    private val lut = IntArray(2 * 3 * 256)
    private val sqrtTable = FloatArray(256) { sqrt(it / 255f) }
    private var weights = IntArray(0)
    private val rows0 = RowBuffer()
    private val rows1 = RowBuffer()

    /** 宽 [width]、高 [height] 像素的画面里，[pxSize]（dp）的格子要多少列、多少行。 */
    fun gridSize(width: Int, height: Int, density: Float, pxSize: Float): IntSize {
        val cell = pxSize * density
        return IntSize(2 * ceil(width * 0.5f / cell).toInt(), 2 * ceil(height * 0.5f / cell).toInt())
    }

    /** 画一帧进 [out]（行距 [cols]）。[parallel] 时按行分两半并行。返回格子大小（像素）。 */
    suspend fun render(frame: LatentFrame, width: Int, height: Int, density: Float, out: IntArray, parallel: Boolean = false): Float {
        val w = width.toFloat()
        val h = height.toFloat()
        val cell = frame.pxSize * density
        val halfCols = ceil(w * 0.5f / cell).toInt()
        val halfRows = ceil(h * 0.5f / cell).toInt()
        cols = halfCols * 2
        rows = halfRows * 2
        require(out.size >= cols * rows) { "格子图放不下" }
        // 点距约 10dp，长边最多 GRID_MAX_POINTS 个点；低频把格子缩小时每段的格数跟着变，点数不变
        val spacing = max(GRID_SPACING_DP * density, max(w, h) / GRID_MAX_POINTS)
        val step = max(1, (spacing / cell + 0.5f).toInt())
        val span = step * MESH_EVERY
        this.step = step
        // 第 a 个点在第 a × step 列格子的中心；最后一个点落在格子外面，供最后一段插值
        gridCols = (cols - 1) / step + 2
        gridRows = (rows - 1) / step + 2
        meshCols = (cols - 1) / span + 2
        meshRows = (rows - 1) / span + 2
        if (phase.size < gridCols * gridRows) phase = FloatArray(gridCols * gridRows)
        if (front.size < meshCols * meshRows) {
            front = IntArray(meshCols * meshRows)
            back = IntArray(meshCols * meshRows)
        }
        if (weights.size != span) weights = IntArray(span) { (it * 256 + span / 2) / span }
        rows0.ensure(gridCols, meshCols)
        rows1.ensure(gridCols, meshCols)
        val colors = frame.colors
        for (i in 0 until 6) {
            val c = colors[3 + i]
            meshRgb[i * 3] = ((c shr 16) and 0xFF) / 255f
            meshRgb[i * 3 + 1] = ((c shr 8) and 0xFF) / 255f
            meshRgb[i * 3 + 2] = (c and 0xFF) / 255f
        }
        val meshT = PaperShaders.meshT(frame.meshTime)
        PaperShaders.meshPositions(meshT, 6, meshPos, FastTrig::sin, FastTrig::cos)
        buildLut(frame)
        // 相位只用到 |sin|，t 按 2π 取模不改结果，长时间播放后精度也不掉
        val t = ((0.5 * frame.ditherTime) % (2.0 * PI)).toFloat()
        val ctx = GridContext(frame, t, meshT, w, h, density, cell, halfCols, halfRows)
        if (parallel && gridRows > 8) {
            coroutineScope {
                listOf(
                    async(Dispatchers.Default) {
                        fillPhase(ctx, 0, gridRows / 2)
                        fillMesh(ctx, 0, meshRows / 2)
                    },
                    async(Dispatchers.Default) {
                        fillPhase(ctx, gridRows / 2, gridRows)
                        fillMesh(ctx, meshRows / 2, meshRows)
                    },
                ).awaitAll()
                listOf(
                    async(Dispatchers.Default) { fillCells(ctx, 0, rows / 2, out, rows0) },
                    async(Dispatchers.Default) { fillCells(ctx, rows / 2, rows, out, rows1) },
                ).awaitAll()
            }
        } else {
            fillPhase(ctx, 0, gridRows)
            fillMesh(ctx, 0, meshRows)
            fillCells(ctx, 0, rows, out, rows0)
        }
        return cell
    }

    private class GridContext(
        val frame: LatentFrame,
        val t: Float,
        val meshT: Float,
        val width: Float,
        val height: Float,
        val density: Float,
        val cell: Float,
        val halfCols: Int,
        val halfRows: Int,
    )

    /** 一行格子用的网格行（上下两行网格按行插值好的）。 */
    private class RowBuffer {
        var phase = FloatArray(0)
        var front = IntArray(0)
        var back = IntArray(0)

        fun ensure(gridCols: Int, meshCols: Int) {
            if (phase.size < gridCols) phase = FloatArray(gridCols)
            if (front.size < meshCols) {
                front = IntArray(meshCols)
                back = IntArray(meshCols)
            }
        }
    }

    /** 每个通道、点阵两种颜色各一张 256 项的表：mesh 值 → soft-light、不透明度、遮罩之后的 8 位值。 */
    private fun buildLut(frame: LatentFrame) {
        val colors = frame.colors
        val bg = colors[0]
        val opacity = frame.ditherOpacity
        val overlay = LatentTuning.OVERLAY_OPACITY
        for (state in 0..1) {
            val source = if (state == 0) colors[2] else colors[1]
            for (ch in 0..2) {
                val shift = 16 - ch * 8
                val cs = ((source shr shift) and 0xFF) / 255f
                val over = ((bg shr shift) and 0xFF) / 255f
                val base = (state * 3 + ch) * 256
                for (v in 0..255) {
                    val cb = v / 255f
                    val blended = if (cs <= 0.5f) {
                        cb - (1f - 2f * cs) * cb * (1f - cb)
                    } else {
                        val d = if (cb <= 0.25f) ((16f * cb - 12f) * cb + 4f) * cb else sqrtTable[v]
                        cb + (2f * cs - 1f) * (d - cb)
                    }
                    val mixed = cb + (blended - cb) * opacity
                    val shown = mixed + (over - mixed) * overlay
                    lut[base + v] = floor(shown.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                }
            }
        }
    }

    /** 相位网格第 [from] 到 [until] 行：精确的 warp 相位，两个点交错着算（顺序执行的 CPU 不用干等上一步的结果）。 */
    private fun fillPhase(ctx: GridContext, from: Int, until: Int) {
        val t = ctx.t
        val step = step
        val gridCols = gridCols
        val cell = ctx.cell
        val toPattern = 0.003f / (ctx.density * LatentTuning.DITHER_PATTERN_SCALE)
        val x0 = (-ctx.halfCols + 0.5f) * cell * toPattern + 0.0015f
        val dx = step * cell * toPattern
        val phase = phase
        for (b in from until until) {
            val y0 = (ctx.halfRows - 1 - b * step + 0.5f) * cell * toPattern + 0.0015f
            // 第一轮的 x 位移只看行
            val shiftX = 0.6f * warpCos(2.5f * y0 + t)
            val row = b * gridCols
            var a = 0
            while (a < gridCols) {
                var xa = x0 + a * dx + shiftX
                var xb = xa + dx
                var ya = y0
                var yb = y0
                ya += 0.6f * warpCos(1.5f * xa + t)
                yb += 0.6f * warpCos(1.5f * xb + t)
                xa += 0.3f * warpCos(5f * ya + t)
                xb += 0.3f * warpCos(5f * yb + t)
                ya += 0.3f * warpCos(3f * xa + t)
                yb += 0.3f * warpCos(3f * xb + t)
                xa += 0.2f * warpCos(7.5f * ya + t)
                xb += 0.2f * warpCos(7.5f * yb + t)
                ya += 0.2f * warpCos(4.5f * xa + t)
                yb += 0.2f * warpCos(4.5f * xb + t)
                xa += 0.15f * warpCos(10f * ya + t)
                xb += 0.15f * warpCos(10f * yb + t)
                ya += 0.15f * warpCos(6f * xa + t)
                yb += 0.15f * warpCos(6f * xb + t)
                xa += 0.12f * warpCos(12.5f * ya + t)
                xb += 0.12f * warpCos(12.5f * yb + t)
                ya += 0.12f * warpCos(7.5f * xa + t)
                yb += 0.12f * warpCos(7.5f * xb + t)
                phase[row + a] = (t - ya - xa) * INV_PI + PHASE_OFFSET
                // 列数是单数时最后一个是多算的，不写
                if (a + 1 < gridCols) phase[row + a + 1] = (t - yb - xb) * INV_PI + PHASE_OFFSET
                a += 2
            }
        }
    }

    /**
     * 颜色网格第 [from] 到 [until] 行：MeshGradient（格中心 → 屏幕按点阵图层放大 → mesh 图层的 uv）加 saturate、
     * brightness 滤镜，再查表得到两种点阵色各自混好的颜色。
     */
    private fun fillMesh(ctx: GridContext, from: Int, until: Int) {
        val frame = ctx.frame
        val span = step * MESH_EVERY
        val meshCols = meshCols
        val cell = ctx.cell
        val toUv = frame.ditherLayerScale / (frame.meshLayerScale * min(ctx.width, ctx.height))
        val filter = !frame.saturate.isNaN()
        val s = frame.saturate
        val m00 = 0.213f + 0.787f * s
        val m01 = 0.715f - 0.715f * s
        val m02 = 0.072f - 0.072f * s
        val m10 = 0.213f - 0.213f * s
        val m11 = 0.715f + 0.285f * s
        val m12 = 0.072f - 0.072f * s
        val m20 = 0.213f - 0.213f * s
        val m21 = 0.715f - 0.715f * s
        val m22 = 0.072f + 0.928f * s
        val bright = frame.brightness
        val meshOut = FloatArray(3)
        val front = front
        val back = back
        val lut = lut
        for (n in from until until) {
            val uy = (ctx.halfRows - 1 - n * span + 0.5f) * cell * toUv + 0.5f
            val row = n * meshCols
            for (m in 0 until meshCols) {
                val ux = (m * span - ctx.halfCols + 0.5f) * cell * toUv + 0.5f
                PaperShaders.meshCore(
                    ux, uy, ctx.meshT, frame.distortion, frame.swirl, meshPos, meshRgb, 6, meshOut, FastTrig::sin, FastTrig::cos,
                ) { d -> d * d * d * sqrt(d) }
                var r = meshOut[0].coerceIn(0f, 1f)
                var g = meshOut[1].coerceIn(0f, 1f)
                var b = meshOut[2].coerceIn(0f, 1f)
                if (filter) {
                    val sr = (m00 * r + m01 * g + m02 * b).coerceIn(0f, 1f)
                    val sg = (m10 * r + m11 * g + m12 * b).coerceIn(0f, 1f)
                    val sb = (m20 * r + m21 * g + m22 * b).coerceIn(0f, 1f)
                    r = (sr * bright).coerceIn(0f, 1f)
                    g = (sg * bright).coerceIn(0f, 1f)
                    b = (sb * bright).coerceIn(0f, 1f)
                }
                val vr = (r * 255f + 0.5f).toInt()
                val vg = (g * 255f + 0.5f).toInt()
                val vb = (b * 255f + 0.5f).toInt()
                front[row + m] = OPAQUE or (lut[vr] shl 16) or (lut[256 + vg] shl 8) or lut[512 + vb]
                back[row + m] = OPAQUE or (lut[768 + vr] shl 16) or (lut[1024 + vg] shl 8) or lut[1280 + vb]
            }
        }
    }

    /**
     * 格子第 [from] 到 [until] 行：相位、两种颜色各自从自己的网格双线性插值，相位到 π 整数倍的距离和这一格 Bayer 档的
     * 判定角比，决定用哪种颜色。
     */
    private fun fillCells(ctx: GridContext, from: Int, until: Int, out: IntArray, buffer: RowBuffer) {
        val step = step
        val span = step * MESH_EVERY
        val inv = 1f / step
        val weights = weights
        val gridCols = gridCols
        val meshCols = meshCols
        val cols = cols
        val halfCols = ctx.halfCols
        val thresholds = PaperShaders.warpThresholds
        val rowThreshold = FloatArray(4)
        val rowPhase = buffer.phase
        val rowFront = buffer.front
        val rowBack = buffer.back
        val phase = phase
        val front = front
        val back = back
        for (r in from until until) {
            val j = ctx.halfRows - 1 - r
            for (q in 0..3) rowThreshold[q] = thresholds[PaperShaders.bayer4(q, j)] * INV_PI
            val b = r / step
            val wy = r - b * step
            val top = b * gridCols
            if (wy == 0) {
                System.arraycopy(phase, top, rowPhase, 0, gridCols)
            } else {
                val fy = wy * inv
                for (a in 0 until gridCols) rowPhase[a] = phase[top + a] + (phase[top + gridCols + a] - phase[top + a]) * fy
            }
            val n = r / span
            val wc = r - n * span
            val upper = n * meshCols
            if (wc == 0) {
                System.arraycopy(front, upper, rowFront, 0, meshCols)
                System.arraycopy(back, upper, rowBack, 0, meshCols)
            } else {
                val weight = weights[wc]
                for (m in 0 until meshCols) {
                    rowFront[m] = lerpPacked(front[upper + m], front[upper + meshCols + m], weight)
                    rowBack[m] = lerpPacked(back[upper + m], back[upper + meshCols + m], weight)
                }
            }
            val line = r * cols
            var c = 0
            var a = 0
            var m = 0
            while (c < cols) {
                val f0 = rowFront[m]
                val f1 = rowFront[m + 1]
                val k0 = rowBack[m]
                val k1 = rowBack[m + 1]
                var w = 0
                var part = 0
                while (part < MESH_EVERY && c < cols) {
                    var p = rowPhase[a]
                    val dp = (rowPhase[a + 1] - p) * inv
                    val end = min(c + step, cols)
                    while (c < end) {
                        // 相位 ÷ π 的小数部分离 0.5 多远，就是相位离最近的 π 整数倍多远（÷ π）；i = c − halfCols 只看低两位
                        val hit = abs(p - p.toInt() - 0.5f) <= rowThreshold[(c - halfCols) and 3]
                        out[line + c] = lerpPacked(if (hit) f0 else k0, if (hit) f1 else k1, weights[w])
                        p += dp
                        w++
                        c++
                    }
                    a++
                    part++
                }
                m++
            }
        }
    }

    private companion object {
        const val GRID_SPACING_DP = 10f
        const val GRID_MAX_POINTS = 128f

        /** 颜色网格每隔几个相位网格点一个点。 */
        const val MESH_EVERY = 2
        const val INV_PI = (1.0 / PI).toFloat()
        const val PHASE_OFFSET = 64.5f
        const val OPAQUE = 0xFF shl 24

        /** 两个不透明 ARGB 逐通道插值，[w] 是 0..256 的权重（四舍五入）。 */
        fun lerpPacked(a: Int, b: Int, w: Int): Int {
            val iw = 256 - w
            val rb = (((a and 0xFF00FF) * iw + (b and 0xFF00FF) * w + 0x800080) ushr 8) and 0xFF00FF
            val g = (((a and 0xFF00) * iw + (b and 0xFF00) * w + 0x8000) ushr 8) and 0xFF00
            return OPAQUE or rb or g
        }
    }
}

// ---------------------------------------------------------------- 宿主背景

/**
 * Folia 的宿主背景 Latent：封面色的 MeshGradient 上 soft-light 叠一层 Dithering 点阵，再盖 35% 底色，跟着音乐变速、变形。
 * Folia 的七个模组（虹光、52Hz、MiSide 掉落、巨幕、跳一跳、星潮、黑胶）在上游都画在它上面（[HostBackdrop.Latent]）。
 * 电视限 30 帧（[TvFrameGate]）；减少动画时画第 0 帧、不跑循环、不开律动。每帧在后台线程算格子图，三张位图轮流写。
 */
@Composable
internal fun LatentBackground(cover: String, playing: Boolean, modifier: Modifier = Modifier, animate: Boolean = true) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val tv = LocalAppWindow.current.isTv
    // [animate] 为 false 时画第 0 帧（“隐现·静止”背景和缩略图），和减少动画一样不跑循环
    val still = !animate || LocalAppearance.current.reduceMotion || rememberSystemAnimationsOff()
    val analyzer = remember(context) { (context.applicationContext as? MyMusicApp)?.rhythmAnalyzer }
    val coverColors by produceState(cachedLatentColors(cover), cover) { value = latentCoverColors(context, cover) }
    val palette = remember(coverColors) { latentPalette(coverColors ?: IntArray(0)) }
    val host = remember { LatentHost(tv, palette) }
    val scope = rememberCoroutineScope()
    val wantsAudio = analyzer != null && !still
    val audio = remember(wantsAudio) { if (wantsAudio) StageAudio() else null }
    val feed = remember(analyzer, audio) { if (analyzer != null && audio != null) StageAudioFeed(analyzer, audio) else null }
    if (wantsAudio && analyzer != null) RhythmFeed(analyzer, playing)
    val paused by rememberUpdatedState(!playing)

    if (still) {
        LaunchedEffect(host, palette, host.size, density) { host.renderStill(palette, density) }
    } else {
        LaunchedEffect(host, palette) { host.retarget(palette, immediate = false) }
        LaunchedEffect(host, density, feed) {
            var last = withFrameNanos { it }
            while (true) {
                withFrameNanos { now ->
                    if (tv && !TvFrameGate.due(now)) return@withFrameNanos
                    val dtMs = ((now - last) / 1e6f).coerceIn(0f, MAX_STEP_MS)
                    last = now
                    if (paused) feed?.clear() else feed?.advance(now, dtMs / 1000f)
                    host.step(now, dtMs, paused, audio)
                    host.collect()
                    host.launchFrame(scope, density)
                }
            }
        }
    }
    Spacer(
        modifier
            .onSizeChanged { host.size = it }
            .drawBehind {
                host.tick.intValue
                drawLatent(host.shot)
            },
    )
}

/** 缩略图里的 Latent：第 0 帧，封面 [cover] 的颜色（没有封面按 Midnight 回退）。 */
@Composable
internal fun LatentStill(cover: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val coverColors by produceState(cachedLatentColors(cover), cover) { value = latentCoverColors(context, cover) }
    val palette = remember(coverColors) { latentPalette(coverColors ?: IntArray(0)) }
    val host = remember { LatentHost(tv = false, palette) }
    LaunchedEffect(host, palette, host.size, density) { host.renderStill(palette, density) }
    Spacer(
        modifier
            .onSizeChanged { host.size = it }
            .drawBehind {
                host.tick.intValue
                drawLatent(host.shot)
            },
    )
}

private fun DrawScope.drawLatent(shot: LatentShot?) {
    if (shot == null) {
        drawRect(Color(LatentTuning.BACKGROUND))
        return
    }
    withTransform({
        translate(shot.left, shot.top)
        scale(shot.cellPx, shot.cellPx, Offset.Zero)
    }) {
        drawImage(
            shot.image,
            srcSize = IntSize(shot.cols, shot.rows),
            dstSize = IntSize(shot.cols, shot.rows),
            filterQuality = FilterQuality.None,
        )
    }
}

/**
 * 一个 Latent 实例的状态：帧循环（主线程）推进 [LatentMotion]、换色，后台任务画格子图；同一时间最多一个任务在画。
 * 位图三张轮流：正在显示的、上一帧显示过（渲染线程可能还在用）的，和正在写的。
 */
@Stable
private class LatentHost(private val tv: Boolean, initial: IntArray) {
    val tick = mutableIntStateOf(0)
    var size by mutableStateOf(IntSize.Zero)

    @Volatile
    var shot: LatentShot? = null
        private set

    private val renderer = LatentRenderer()
    private val motion = LatentMotion(paused = false)
    private val bitmaps = arrayOfNulls<Bitmap>(3)
    private val images = arrayOfNulls<ImageBitmap>(3)
    private var pixels = IntArray(0)
    private var written = 0
    private var job: Job? = null

    @Volatile
    private var finished: LatentShot? = null

    private val drawn = initial.copyOf()
    private var from = initial.copyOf()
    private var target = initial.copyOf()
    private var blendStart = Long.MIN_VALUE
    private var blendPending = false

    /** 换到新的配色：[immediate] 时立刻换，否则下一帧起按 [LatentTuning.BLEND_MS] 混过去。 */
    fun retarget(colors: IntArray, immediate: Boolean) {
        if (colors.contentEquals(target)) return
        target = colors.copyOf()
        if (immediate) {
            target.copyInto(drawn)
            blendPending = false
        } else {
            from = drawn.copyOf()
            blendPending = true
            blendStart = Long.MIN_VALUE
        }
    }

    fun step(now: Long, dtMs: Float, paused: Boolean, audio: StageAudio?) {
        if (blendPending) {
            if (blendStart == Long.MIN_VALUE) blendStart = now
            val t = ((now - blendStart) / 1e6f / LatentTuning.BLEND_MS).coerceIn(0f, 1f)
            val eased = if (t >= 1f) 1f else 1f - (1f - t) * (1f - t) * (1f - t)
            for (i in drawn.indices) drawn[i] = if (t >= 1f) target[i] else latentMix(from[i], target[i], eased)
            if (t >= 1f) blendPending = false
        }
        motion.step(dtMs, paused, audio?.power ?: 0f, audio?.bass ?: 0f, audio?.mid ?: 0f, audio?.treble ?: 0f)
    }

    /** 上一个任务画完了就换上它的图。 */
    fun collect() {
        val done = finished ?: return
        finished = null
        shot = done
        tick.intValue++
    }

    /** 没有任务在画时，按这一帧的参数起一个。 */
    fun launchFrame(scope: CoroutineScope, density: Float) {
        if (job?.isActive == true) return
        val size = size
        if (size.width <= 0 || size.height <= 0) return
        val frame = motion.frame(drawn.copyOf())
        job = scope.launch(Dispatchers.Default) { finished = draw(frame, size, density) }
    }

    /** 静帧：按 [colors] 画一次第 0 帧。 */
    suspend fun renderStill(colors: IntArray, density: Float) {
        retarget(colors, immediate = true)
        val size = size
        if (size.width <= 0 || size.height <= 0) return
        val frame = LatentFrame.still(colors.copyOf())
        val result = withContext(Dispatchers.Default) { draw(frame, size, density) }
        shot = result
        tick.intValue++
    }

    private suspend fun draw(frame: LatentFrame, size: IntSize, density: Float): LatentShot {
        // 位图按最小的点（低频最大）分配，点变大时只用左上那一块
        val most = renderer.gridSize(size.width, size.height, density, min(frame.pxSize, LatentTuning.MIN_DITHER_SIZE))
        if (pixels.size < most.width * most.height) pixels = IntArray(most.width * most.height)
        val cell = renderer.render(frame, size.width, size.height, density, pixels, parallel = tv && PARALLEL)
        val cols = renderer.cols
        val rows = renderer.rows
        val next = (written + 1) % bitmaps.size
        val bitmap = bitmaps[next]?.takeIf { it.width >= cols && it.height >= rows && it.width == most.width && it.height == most.height }
            ?: Bitmap.createBitmap(most.width, most.height, Bitmap.Config.ARGB_8888).also {
                it.setHasAlpha(false)
                bitmaps[next] = it
                images[next] = it.asImageBitmap()
            }
        bitmap.setPixels(pixels, 0, cols, 0, 0, cols, rows)
        written = next
        val scale = cell * frame.ditherLayerScale
        return LatentShot(
            image = images[next]!!,
            cols = cols,
            rows = rows,
            left = size.width * 0.5f - cols / 2 * scale,
            top = size.height * 0.5f - rows / 2 * scale,
            cellPx = scale,
        )
    }

    private companion object {
        /** 电视上格子图按行分两半并行算（四核的电视盒子多数还空着两个核）。 */
        val PARALLEL = Runtime.getRuntime().availableProcessors() >= 4
    }
}

private const val MAX_STEP_MS = 100f
private const val LATENT_COLOR_CACHE = 32
