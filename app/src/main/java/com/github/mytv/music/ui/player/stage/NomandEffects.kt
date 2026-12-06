/*
 * Paper Shaders, https://github.com/paper-design/shaders
 * Copyright 2026 Paper, licensed under the Apache License, Version 2.0
 * (http://www.apache.org/licenses/LICENSE-2.0);
 * ported to Kotlin for the CPU for myMusic on 2026-12-04.
 *
 * Fragment shaders of @paper-design/shaders 0.0.80 (shaders/fluted-glass.js, halftone-dots.js,
 * lens-distortion.js, paper-texture.js, shader-utils.js, get-shader-noise-texture.js) rewritten for the CPU.
 */
// 2026-12-04 myMusic 改写：Folia 的 Nomand 背景（src/components/visualizer/backgrounds/nomand/NomandBackgroundLayer.tsx）
// 在漫游里可切的五种效果，数值都按它传给 Paper Shaders 的那一组（形状参数见 nomandShaderAdjustments.ts）：
// - 毛玻璃 FlutedGlass：size .5、distortion .5、blur .08、shadows .25、highlights .1、edges .25、lines / prism；
//   底色是 Midnight background，阴影 secondary，高光 primary。
// - 纸纹 PaperTexture：contrast .32、roughness .42、fiber .3、fiberSize .2、crumples .35、crumpleSize .35、
//   folds .65、foldCount 5、drops .2、seed 5.8，前景 accent、底色 background，预放大取 nomandShaderAdjustments 的公式。
// - 半调网点 HalftoneDots：size .5、radius 1.25、contrast .4、hex / gooey、grainMixer .12、grainOverlay .06、grainSize .5，
//   前景 accent、底色 background，反色按 resolveHalftoneInversion（深色主题下基准翻一次）。
// - 镜头畸变 LensDistortion：spread .45、bulge .3、dispersion .65，perspective .4、count 20、focusCenter .55、
//   focusEdges .8、swirl .08、lensCircle .1，其余照 shaders-react 默认值（bias 1、dispersionColor .6 等）。
// 和上游不同的地方：上游是 WebGL 逐像素；这里一次算一张位图——每像素的取点、噪声、模糊都照原式，像素密度按长边 720 封顶，
// 再由 Compose 双线性放大（点阵、格边这类锐利效果走 NomandBackground 的格子图）。fwidth 用输出像素间隔近似。
// 噪点纹理就是 Paper Shaders 的 get-shader-noise-texture 那张 128×128（assets/nomand/noise.png）。
package com.github.mytv.music.ui.player.stage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.github.mytv.music.data.NomandBackdropPrefs
import com.github.mytv.music.data.NomandEffect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

private const val TWO_PI = 6.28318530718f
private val PI_F = PI.toFloat()

/** 主题（Folia Midnight）：纸纹、毛玻璃、网点用的前景、底色和高光。 */
private val NOMAND_BACKGROUND = LatentTuning.BACKGROUND
private val NOMAND_PRIMARY = LatentTuning.PRIMARY
private val NOMAND_SECONDARY = LatentTuning.SECONDARY
private val NOMAND_ACCENT = LatentTuning.ACCENT

/** 效果的输出位图：长边最多这么多像素，画的时候铺满整页。 */
private const val EFFECT_MAX_SIDE = 720

internal class NomandNoise(private val pixels: IntArray, val size: Int) {
    /** 双线性采样，通道 [shift]（16=r、8=g、0=b）；[u]、[v] 是 0..1。 */
    fun channel(u: Float, v: Float, shift: Int): Float {
        val x = u * size - 0.5f
        val y = v * size - 0.5f
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        fun at(px: Int, py: Int): Int {
            val c = pixels[(py.coerceIn(0, size - 1)) * size + px.coerceIn(0, size - 1)]
            return (c shr shift) and 0xFF
        }
        val a = at(x0, y0) * (1 - fx) * (1 - fy)
        val b = at(x0 + 1, y0) * fx * (1 - fy)
        val c = at(x0, y0 + 1) * (1 - fx) * fy
        val d = at(x0 + 1, y0 + 1) * fx * fy
        return (a + b + c + d) / 255f
    }

    companion object {
        private var cached: NomandNoise? = null

        /** 128×128 只有一张，缩略图和舞台共用。 */
        @Synchronized
        fun load(context: Context): NomandNoise? {
            cached?.let { return it }
            return runCatching {
                context.assets.open("nomand/noise.png").use { stream ->
                    val bitmap = BitmapFactory.decodeStream(stream) ?: return null
                    val pixels = IntArray(bitmap.width * bitmap.height)
                    bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
                    NomandNoise(pixels, bitmap.width).also { cached = it }
                }
            }.getOrNull()
        }
    }
}

/** 一帧效果的像素（ARGB）。 */
internal class NomandPixels(val width: Int, val height: Int, val pixels: IntArray) {
    fun toBitmap(): Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
        setHasAlpha(false)
        setPixels(pixels, 0, width, 0, 0, width, height)
    }
}

private class Sampler(private val cover: NomandCover) {
    /** 双线性、CLAMP_TO_EDGE；[u]、[v] 是 0..1，可以越界。返回 0..1 的 RGBA。 */
    fun rgba(u: Float, v: Float): FloatArray {
        val x = u * cover.width - 0.5f
        val y = v * cover.height - 0.5f
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        val fx = x - x0
        val fy = y - y0
        fun at(px: Int, py: Int): Int = cover.pixels[py.coerceIn(0, cover.height - 1) * cover.width + px.coerceIn(0, cover.width - 1)]
        val c00 = at(x0, y0)
        val c10 = at(x0 + 1, y0)
        val c01 = at(x0, y0 + 1)
        val c11 = at(x0 + 1, y0 + 1)
        fun channel(shift: Int): Float {
            val a = ((c00 shr shift) and 0xFF) * (1 - fx) * (1 - fy)
            val b = ((c10 shr shift) and 0xFF) * fx * (1 - fy)
            val c = ((c01 shr shift) and 0xFF) * (1 - fx) * fy
            val d = ((c11 shr shift) and 0xFF) * fx * fy
            return (a + b + c + d) / 255f
        }
        return floatArrayOf(channel(16), channel(8), channel(0), channel(24))
    }
}

private fun mix(a: Float, b: Float, t: Float): Float = a + (b - a) * t
private fun clamp01(v: Float): Float = v.coerceIn(0f, 1f)
private fun jsMod(a: Float, b: Float): Float = a - b * floor(a / b)
private fun hash21(px0: Float, py0: Float): Float {
    var x = fract(px0 * 0.3183099f) + 0.1f
    var y = fract(py0 * 0.3678794f) + 0.1f
    val d = x * (x + 19.19f) + y * (y + 19.19f)
    x += d
    y += d
    return fract(x * y)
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
    return mix(mix(a, b, ux), mix(c, d, ux), uy)
}
private fun rotate(x: Float, y: Float, th: Float): FloatArray {
    val c = cos(th)
    val s = sin(th)
    return floatArrayOf(c * x - s * y, s * x + c * y)
}

/** 图像四周的淡出（shader 里的 getUvFrame），[padX]、[padY] 是 pad。 */
private fun uvFrame(uvx: Float, uvy: Float, padX: Float, padY: Float): Float {
    val aa = 0.0001f
    val left = smoothstep(-padX, -padX + aa, uvx)
    val right = smoothstep(1f + padX, 1f + padX - aa, uvx)
    val bottom = smoothstep(-padY, -padY + aa, uvy)
    val top = smoothstep(1f + padY, 1f + padY - aa, uvy)
    return left * right * bottom * top
}

/** shader 的 getUvFrame(uv)，fwidth 用输出像素间隔近似。 */
private fun uvFrameFw(uvx: Float, uvy: Float, invW: Float, invH: Float): Float {
    val invAax = 1f / (2f * invW).coerceIn(1e-5f, 0.02f)
    val invAay = 1f / (2f * invH).coerceIn(1e-5f, 0.02f)
    val loX = (uvx * invAax + 0.5f).coerceIn(0f, 1f)
    val hiX = ((1f - uvx) * invAax + 0.5f).coerceIn(0f, 1f)
    val loY = (uvy * invAay + 0.5f).coerceIn(0f, 1f)
    val hiY = ((1f - uvy) * invAay + 0.5f).coerceIn(0f, 1f)
    return loX * hiX * loY * hiY
}

/** 效果像素（预乘 RGB/A，已经是 0..1）压到主题底色上，再盖 35% 底色，打成不透明 ARGB。 */
private fun packOverBackground(pr: Float, pg: Float, pb: Float, pa: Float): Int {
    val bgR = ((NOMAND_BACKGROUND shr 16) and 0xFF) / 255f
    val bgG = ((NOMAND_BACKGROUND shr 8) and 0xFF) / 255f
    val bgB = (NOMAND_BACKGROUND and 0xFF) / 255f
    val a = clamp01(pa)
    var r = pr + bgR * (1f - a)
    var g = pg + bgG * (1f - a)
    var b = pb + bgB * (1f - a)
    r = r * (1f - NomandDither.OVERLAY_OPACITY) + bgR * NomandDither.OVERLAY_OPACITY
    g = g * (1f - NomandDither.OVERLAY_OPACITY) + bgG * NomandDither.OVERLAY_OPACITY
    b = b * (1f - NomandDither.OVERLAY_OPACITY) + bgB * NomandDither.OVERLAY_OPACITY
    fun byte(v: Float) = (clamp01(v) * 255f + 0.5f).toInt()
    return (0xFF shl 24) or (byte(r) shl 16) or (byte(g) shl 8) or byte(b)
}

/**
 * 渲染一种效果。[width]、[height] 是舞台的物理像素，[density] 是 Android 的 density（Paper Shaders 的 pixelRatio）。
 */
internal fun renderNomandEffect(
    cover: NomandCover,
    prefs: NomandBackdropPrefs,
    width: Int,
    height: Int,
    density: Float,
    noise: NomandNoise?,
): NomandPixels {
    val factor = min(1f, EFFECT_MAX_SIDE / max(width, height).toFloat())
    val ow = max(1, (width * factor).roundToInt())
    val oh = max(1, (height * factor).roundToInt())
    val out = IntArray(ow * oh)
    val sampler = Sampler(cover)
    val aspect = cover.width.toFloat() / cover.height
    val invW = 1f / ow
    val invH = 1f / oh
    for (y in 0 until oh) {
        val fy = (y + 0.5f) * height / oh
        val glY = height - fy
        for (x in 0 until ow) {
            val fx = (x + 0.5f) * width / ow
            // v_imageUV：fit cover、origin 居中、无旋转/偏移；y 在 GL 里向上
            val ux = fx / width - 0.5f
            val uy = glY / height - 0.5f
            val rgba = when (prefs.effect) {
                NomandEffect.FlutedGlass -> flutedGlass(
                    sampler, aspect, ux, uy, fx, glY, width.toFloat(), height.toFloat(), density, invW, invH,
                )
                NomandEffect.PaperTexture -> paperTexture(
                    sampler, noise, aspect, ux, uy, fx, glY, width.toFloat(), height.toFloat(), density, invW, invH,
                )
                NomandEffect.HalftoneDots -> halftoneDots(sampler, aspect, ux, uy, width.toFloat(), height.toFloat(), invW, invH)
                NomandEffect.LensDistortion -> lensDistortion(sampler, aspect, ux, uy, width.toFloat(), height.toFloat(), invW, invH)
                NomandEffect.Dithering -> floatArrayOf(0f, 0f, 0f, 0f)
            }
            out[y * ow + x] = packOverBackground(rgba[0], rgba[1], rgba[2], rgba[3])
        }
    }
    return NomandPixels(ow, oh, out)
}

/** fit cover 的取图；[zoom] 是 shader 的 u_scale（预放大，>1 时只取中间一小块）。 */
private fun coverUv(ux: Float, uy: Float, width: Float, height: Float, aspect: Float, zoom: Float = 1f): FloatArray {
    val boxWidth = max(width / aspect, height) * aspect
    val boxHeight = boxWidth / aspect
    val sx = width / boxWidth / zoom
    val sy = height / boxHeight / zoom
    return floatArrayOf(ux * sx + 0.5f, 0.5f - uy * sy)
}

// ---------------------------------------------------------------- 半调网点（HalftoneDots）

private fun halftoneDots(sampler: Sampler, aspect: Float, ux: Float, uy: Float, width: Float, height: Float, invW: Float, invH: Float): FloatArray {
    // 上游：type gooey、grid hex、size .5、radius 1.25、contrast .4、grainMixer .12、grainOverlay .06
    val stepMultiplier = 6f
    val cellsPerSide = (300f + (7f - 300f) * 0.5f.pow(0.7f)) / stepMultiplier
    val cellSizeY = 1f / cellsPerSide
    var padX = cellSizeY * (1f / aspect)
    var padY = cellSizeY
    padX *= 0.7f
    padY *= 0.7f
    val imageUv = coverUv(ux, uy, width, height, aspect)
    val vx = imageUv[0]
    val vy = imageUv[1]
    val cu = (vx - 0.5f) / padX
    val cv = (vy - 0.5f) / padY
    val contrast = 15f * 0.4f.pow(1.5f)
    val baseRadius = 1.25f
    val stepSize = 1f / stepMultiplier
    var totalShape = 0f
    var o = -0.5f
    while (o < 0.5f) {
        var p = -0.5f
        while (p < 0.5f) {
            val rowIndex = floor((p + 0.5f) / stepSize)
            val colIndex = floor((o + 0.5f) / stepSize)
            if (jsMod(rowIndex + colIndex, 2f) == 1f) {
                p += stepSize
                continue
            }
            totalShape += halftoneBall(sampler, cu, cv, o, p, padX, padY, stepSize, contrast, baseRadius)
            p += stepSize
        }
        o += stepSize
    }
    // gooey：smoothstep(.5-aa, .5+aa, totalShape)
    val aa = 0.05f
    var finalShape = smoothstep(0.5f - aa, 0.5f + aa, totalShape)
    val grainSize = 1100f
    val grainU = (vx - 0.5f) * grainSize + 0.5f
    val grainV = (vy - 0.5f) * (grainSize / aspect) + 0.5f
    val grain = smoothstep(0.55f, 0.724f, valueNoise(grainU, grainV)) * 0.12f
    finalShape = mix(finalShape, 0f, grain)
    val fgR = ((NOMAND_ACCENT shr 16) and 0xFF) / 255f
    val fgG = ((NOMAND_ACCENT shr 8) and 0xFF) / 255f
    val fgB = (NOMAND_ACCENT and 0xFF) / 255f
    val bgR = ((NOMAND_BACKGROUND shr 16) and 0xFF) / 255f
    val bgG = ((NOMAND_BACKGROUND shr 8) and 0xFF) / 255f
    val bgB = (NOMAND_BACKGROUND and 0xFF) / 255f
    var r = fgR * finalShape + bgR * (1f - finalShape)
    var g = fgG * finalShape + bgG * (1f - finalShape)
    var b = fgB * finalShape + bgB * (1f - finalShape)
    // grainOverlay
    val ru1 = rotate(grainU, grainV, 1f)
    val ru2 = rotate(grainU, grainV, 2f)
    var overlayGrain = mix(valueNoise(ru1[0] + 3f, ru1[1] + 3f), valueNoise(ru2[0] - 1f, ru2[1] - 1f), 0.5f)
    overlayGrain = overlayGrain.pow(1.3f)
    val gv = overlayGrain * 2f - 1f
    val strength = 0.06f * abs(gv)
    val overlayStrength = strength.pow(0.8f)
    val target = if (gv >= 0f) 1f else 0f
    r = mix(r, target, 0.5f * overlayStrength)
    g = mix(g, target, 0.5f * overlayStrength)
    b = mix(b, target, 0.5f * overlayStrength)
    return floatArrayOf(r, g, b, 1f)
}

/** getLumBall 的 gooey 分支：返回 ball（已乘 outOfFrame）。 */
private fun halftoneBall(
    sampler: Sampler,
    cu: Float,
    cv: Float,
    offsetX: Float,
    offsetY: Float,
    padX: Float,
    padY: Float,
    stepSize: Float,
    contrast: Float,
    baseRadius: Float,
): Float {
    val px = cu + offsetX
    val py = cv + offsetY
    val iux = floor(px)
    val iuy = floor(py)
    val fux = fract(px)
    val fuy = fract(py)
    val samplingX = (iux + 0.5f - offsetX) * padX + 0.5f
    val samplingY = (iuy + 0.5f - offsetY) * padY + 0.5f
    val outOfFrame = uvFrame(samplingX, samplingY, padX * stepSize, padY * stepSize)
    val tex = sampler.rgba(samplingX, samplingY)
    fun sigmoid(v: Float): Float = 1f / (1f + exp(-contrast * (v - 0.5f)))
    var lum = 0.2126f * sigmoid(tex[0]) + 0.7152f * sigmoid(tex[1]) + 0.0722f * sigmoid(tex[2])
    lum = mix(1f, lum, tex[3])
    lum = 1f - lum
    val d = hypot(fux - 0.5f, fuy - 0.5f)
    val sizeRadius = mix(0.42f * baseRadius, 0f, lum)
    var ball = 1f - smoothstep(0f, sizeRadius, d)
    ball = ball.pow(2f + baseRadius)
    ball *= outOfFrame
    return ball
}

// ---------------------------------------------------------------- 毛玻璃（FlutedGlass）

private fun flutedGlass(
    sampler: Sampler,
    aspect: Float,
    ux: Float,
    uy: Float,
    fx: Float,
    glY: Float,
    width: Float,
    height: Float,
    density: Float,
    invW: Float,
    invH: Float,
): FloatArray {
    val patternSize = mix(200f, 5f, 0.5f)
    val imageUv = coverUv(ux, uy, width, height, aspect)
    val imageX = imageUv[0]
    val imageY = imageUv[1]
    // 遮罩：margin 全为 0
    val maskX = (fx / width + 0.005f)
    val maskXr = (1f - fx / width + 0.005f)
    val maskY = (glY / height + 0.005f)
    val maskYr = (1f - glY / height + 0.005f)
    val sw = 0.005f
    val mask = smoothstep(0f, sw, maskX) * smoothstep(0f, sw, maskXr) * smoothstep(0f, sw, maskY) * smoothstep(0f, sw, maskYr)
    val maskOuter = smoothstep(-sw, 0f, maskX) * smoothstep(-sw, 0f, maskXr) * smoothstep(-sw, 0f, maskY) * smoothstep(-sw, 0f, maskYr)
    val maskStroke = maskOuter - mask
    val maskInner = smoothstep(-2f * sw, 0f, fx / width) * smoothstep(-2f * sw, 0f, 1f - fx / width) *
        smoothstep(-2f * sw, 0f, glY / height) * smoothstep(-2f * sw, 0f, 1f - glY / height)
    val maskStrokeInner = maskInner - mask
    // uv = (v_imageUV - .5) * patternSize
    val uvX = (imageX - 0.5f) * patternSize
    val uvY = (imageY - 0.5f) * patternSize
    val xNonSmooth = fract(uvX) + 0.0001f
    val fw = patternSize * invW
    val x = smoothFract(uvX, fw)
    var highlightsWidth = 2f * max(0.001f, fw) + 2f * maskStrokeInner
    var highlights = smoothstep(0f, highlightsWidth, xNonSmooth) * smoothstep(1f, 1f - highlightsWidth, xNonSmooth)
    highlights = 1f - highlights
    highlights *= 0.1f
    highlights = clamp01(highlights) * mask
    var shadows = x.pow(1.3f)
    var aa = max(max(fw, patternSize * invW), 0.0001f)
    var distortion = -((1.5f * x).pow(3f)) + 0.5f
    var frameFade = (1.5f * x).pow(3f)
    aa = max(0.2f, aa) + 0.1f
    val fadeX = smoothstep(0f, aa, xNonSmooth) * smoothstep(1f, 1f - aa, xNonSmooth)
    distortion = mix(0.5f, distortion, fadeX)
    shadows = min(min(shadows, 1f) + maskStrokeInner, 1f) * mask
    shadows = min(shadows, 1f) * (0.25f * 0.25f)
    distortion *= 1.5f
    frameFade *= 0.5f
    var fractX = fract(uvX) + distortion
    val floorX = floor(uvX)
    val strokeAdd = maskStroke.pow(4f)
    var uv2X = (floorX + fractX) / patternSize + strokeAdd + 0.5f
    var uv2Y = (floor(uvY) + fract(uvY)) / patternSize + strokeAdd + 0.5f
    val mixToWarp = smoothstep(0f, 0.7f, mask)
    uv2X = mix(imageX, uv2X, mixToWarp)
    uv2Y = mix(imageY, uv2Y, mixToWarp)
    val blur = 4f * smoothstep(0.5f, 1f, mask)
    var edgeDistortion = mix(0f, 0.04f, 0.25f) + 0.06f * frameFade * 0.25f
    edgeDistortion *= mask
    val frame = uvFrameSoft(uv2X, uv2Y, edgeDistortion, invW, invH)
    var stretch = 1f - smoothstep(0f, 0.5f, xNonSmooth) * smoothstep(1f, 0.5f, xNonSmooth)
    stretch = stretch.pow(2f) * mask * uvFrameSoft(uv2X, uv2Y, 0.1f + 0.05f * mask * frameFade, invW, invH)
    val blurred = getBlur(sampler, uv2X, uv2Y, 1f / width / density, 1f / height / density, blur)
    val shadowR = ((NOMAND_SECONDARY shr 16) and 0xFF) / 255f
    val shadowG = ((NOMAND_SECONDARY shr 8) and 0xFF) / 255f
    val shadowB = (NOMAND_SECONDARY and 0xFF) / 255f
    val highlightR = ((NOMAND_PRIMARY shr 16) and 0xFF) / 255f
    val highlightG = ((NOMAND_PRIMARY shr 8) and 0xFF) / 255f
    val highlightB = (NOMAND_PRIMARY and 0xFF) / 255f
    var r = highlightR * highlights
    var g = highlightG * highlights
    var b = highlightB * highlights
    var opacity = highlights
    shadows = mix(shadows * 1f, 0f, highlights)
    r = mix(r, shadowR, 0.5f * shadows)
    g = mix(g, shadowG, 0.5f * shadows)
    b = mix(b, shadowB, 0.5f * shadows)
    val shadowBoost = 0.5f * shadows.pow(0.5f)
    r += shadowBoost * shadowR
    g += shadowBoost * shadowG
    b += shadowBoost * shadowB
    opacity += shadows
    r = clamp01(r)
    g = clamp01(g)
    b = clamp01(b)
    opacity = clamp01(opacity)
    val reveal = (1f - opacity) * frame
    r += blurred[0] * reveal
    g += blurred[1] * reveal
    b += blurred[2] * reveal
    opacity += blurred[3] * reveal
    val bgR = ((NOMAND_BACKGROUND shr 16) and 0xFF) / 255f
    val bgG = ((NOMAND_BACKGROUND shr 8) and 0xFF) / 255f
    val bgB = (NOMAND_BACKGROUND and 0xFF) / 255f
    r += bgR * (1f - opacity)
    g += bgG * (1f - opacity)
    b += bgB * (1f - opacity)
    opacity = 1f
    return floatArrayOf(r * opacity, g * opacity, b * opacity, opacity)
}

/** fluted glass 的 smoothFract：小数接近 .5 时折成 1-f，让格线两侧对称。 */
private fun smoothFract(x: Float, w: Float): Float {
    val f = fract(x)
    val edge = abs(f - 0.5f) - 0.5f
    val band = smoothstep(-w, w, edge)
    return mix(f, 1f - f, band)
}

/** fluted glass 的 getUvFrame：softness 是额外淡出宽度。 */
private fun uvFrameSoft(uvx: Float, uvy: Float, softness: Float, invW: Float, invH: Float): Float {
    val aax = 2f * invW
    val aay = 2f * invH
    val left = smoothstep(0f, aax + softness, uvx)
    val right = 1f - smoothstep(1f - softness - aax, 1f, uvx)
    val bottom = smoothstep(0f, aay + softness, uvy)
    val top = 1f - smoothstep(1f - softness - aay, 1f, uvy)
    return left * right * bottom * top
}

/** getBlur：沿 y 的高斯模糊，[sigma] <= .5 时直接取样。返回预乘颜色。 */
private fun getBlur(sampler: Sampler, u: Float, v: Float, texelX: Float, texelY: Float, sigma: Float): FloatArray {
    if (sigma <= 0.5f) {
        val c = sampler.rgba(u, v)
        return floatArrayOf(c[0] * c[3], c[1] * c[3], c[2] * c[3], c[3])
    }
    val radius = min(50, ceil(3f * sigma).toInt())
    val twoSigma2 = 2f * sigma * sigma
    val norm = 1f / kotlin.math.sqrt(TWO_PI * sigma * sigma)
    var sr = 0f
    var sg = 0f
    var sb = 0f
    var sa = 0f
    var weightSum = norm
    fun tap(offset: Float, weight: Float) {
        val c = sampler.rgba(u, v + offset * texelY)
        sr += c[0] * c[3] * weight
        sg += c[1] * c[3] * weight
        sb += c[2] * c[3] * weight
        sa += c[3] * weight
    }
    val first = sampler.rgba(u, v)
    sr += first[0] * first[3] * norm
    sg += first[1] * first[3] * norm
    sb += first[2] * first[3] * norm
    sa += first[3] * norm
    for (i in 1..radius) {
        val w = exp(-(i.toFloat() * i) / twoSigma2) * norm
        tap(i.toFloat(), w)
        tap(-i.toFloat(), w)
        weightSum += 2f * w
    }
    if (sa > 0f) {
        sr /= sa
        sg /= sa
        sb /= sa
    }
    return floatArrayOf(sr, sg, sb, sa / weightSum)
}

// ---------------------------------------------------------------- 镜头畸变（LensDistortion）

private fun lensDistortion(sampler: Sampler, aspect: Float, ux: Float, uy: Float, width: Float, height: Float, invW: Float, invH: Float): FloatArray {
    val invAspect = 1f / aspect
    val inradius = 0.5f * min(aspect, 1f)
    val outradius = 0.5f * hypot(aspect, 1f)
    val spread = 0.45f
    val bulge = 0.3f
    val reach = 0.7f * spread.pow(1.3f + 2.7f * spread)
    val zoom = lensOverscan(bulge, spread)
    val zoomed = coverUv(ux, uy, width, height, aspect, zoom)
    // getSpread 用的是畸变之前的位置和半径，baseUV 用畸变之后的
    val origFromX = (zoomed[0] - 0.5f) * aspect
    val origFromY = zoomed[1] - 0.5f
    val origRadius = hypot(origFromX, origFromY)
    var warpedX = origFromX
    var warpedY = origFromY
    var r = origRadius
    // lensWarp
    var bulgeFade = 1f
    if (origRadius >= 1e-5f) {
        val rn = origRadius / inradius
        val bulgeAmount = abs(bulge) * 1.4f
        bulgeFade = 1f - smoothstep(1.45f, 1.53f, rn * bulgeAmount)
        val map = tan(min(rn * bulgeAmount, 1.53f)) / tan(bulgeAmount)
        val bulgeScale = map / rn
        warpedX *= bulgeScale
        warpedY *= bulgeScale
    }
    r = hypot(warpedX, warpedY)
    // lensCircle .1
    if (r > 1e-5f) {
        val dirX = warpedX / r
        val dirY = warpedY / r
        val halfX = aspect * 0.5f
        val halfY = 0.5f
        val rBox = min(halfX / max(abs(dirX), 1e-4f), halfY / max(abs(dirY), 1e-4f))
        val band = inradius * mix(0.03f, 0.2f, 0.5f * (bulge + 1f))
        val innerEdge = inradius - band
        val over = smoothstep(0f, 1f, (r - innerEdge) / band)
        val g = r + (rBox - inradius) * over.pow(14f)
        val mixed = mix(r, g, 0.1f)
        warpedX = dirX * mixed
        warpedY = dirY * mixed
        r = mixed
    }
    val baseX = warpedX * invAspect + 0.5f
    val baseY = warpedY + 0.5f
    val edgeAA = (2f * max(invW, invH)).coerceIn(0.001f, 0.02f)
    // getSpread
    val uniformX = 1f
    val uniformY = 0f
    val invInradius = 1f / inradius
    var radialX = origFromX * invInradius
    var radialY = origFromY * invInradius
    val maxLen = (outradius + reach) * invInradius
    val radialLen = origRadius * invInradius
    if (radialLen > maxLen) {
        radialX *= maxLen / radialLen
        radialY *= maxLen / radialLen
    }
    var spreadX = mix(uniformX, radialX, 0.4f)
    var spreadY = mix(uniformY, radialY, 0.4f)
    val bandProximity = smoothstep(inradius * 0.8f, inradius, origRadius)
    val lensMaxing = bandProximity * 0.1f * 0.1f * 0.1f
    spreadX = mix(spreadX, radialX, lensMaxing)
    spreadY = mix(spreadY, radialY, lensMaxing)
    val warpedAbsX = abs(baseX - 0.5f)
    val warpedAbsY = abs(baseY - 0.5f)
    val inner = mix(1f, smoothstep(0f, mix(inradius, outradius, 0.55f), origRadius), 0.55f)
    val boxDist = max(warpedAbsX, warpedAbsY) * 2f
    val outer = mix(1f, 1f - min(boxDist, 1f), 0.8f)
    var strength = inner * outer
    strength *= mix(1f, mix(0.15f, 0.03f, max(-bulge, 0f)), lensMaxing)
    val outsideLen = hypot(max(warpedAbsX - 0.5f, 0f), max(warpedAbsY - 0.5f, 0f))
    val margin = max(reach * hypot(spreadX, spreadY) * (1f - 0.1f), edgeAA)
    strength *= 1f - smoothstep(0f, margin, outsideLen)
    val axisX = spreadX * (reach * strength) / aspect
    val axisY = spreadY * (reach * strength)
    val dispersionPower = 0.65f.pow(0.8f)
    val count = 20
    val invCount = 1f / count
    val invSpan = 1f / max(count - 1f, 1f)
    val hueBase = 0.6f + 0.5f
    var colorR = 0f
    var colorG = 0f
    var colorB = 0f
    var weightR = 0f
    var weightG = 0f
    var weightB = 0f
    var coverSum = 0f
    for (i in 0 until count) {
        val layer = i.toFloat()
        val hue = hueBase + layer * invCount
        var fanSpread = layer * invSpan
        fanSpread = fanSpread * fanSpread * fanSpread // bias 1 → pow(t, 3)
        val fanPos = 1f - 2f * fanSpread
        var tapX = baseX + axisX * fanPos - 0.5f
        var tapY = baseY + axisY * fanPos - 0.5f
        val swirlAngle = 0.08f * 0.4f * PI_F * strength * spread * min(1f, inradius / max(r, 1e-4f))
        if (swirlAngle != 0f) {
            tapX *= aspect
            val rot = rotate(tapX, tapY, swirlAngle * fanPos)
            tapX = rot[0] * invAspect
            tapY = rot[1]
        }
        val tap = sampleOverWhite(sampler, tapX + 0.5f, tapY + 0.5f, invW, invH)
        val hueRgb = hueColor(hue)
        val wR = 1f - dispersionPower * hueRgb[0]
        val wG = 1f - dispersionPower * hueRgb[1]
        val wB = 1f - dispersionPower * hueRgb[2]
        colorR += tap[0] * wR
        colorG += tap[1] * wG
        colorB += tap[2] * wB
        weightR += wR
        weightG += wG
        weightB += wB
        coverSum += tap[3]
    }
    val rn = colorR / max(weightR, 1e-4f)
    val gn = colorG / max(weightG, 1e-4f)
    val bn = colorB / max(weightB, 1e-4f)
    val coverAvg = coverSum * invCount
    val ground = min(rn, min(gn, bn))
    val alphaPre = max(coverAvg, 1f - ground)
    val pr = max(rn - (1f - alphaPre), 0f) * bulgeFade
    val pg = max(gn - (1f - alphaPre), 0f) * bulgeFade
    val pb = max(bn - (1f - alphaPre), 0f) * bulgeFade
    return floatArrayOf(pr, pg, pb, alphaPre * bulgeFade)
}

/** nomandShaderAdjustments 的 getLensDistortionOverscan。 */
private fun lensOverscan(bulge: Float, spread: Float): Float {
    val outRadius = 0.5f * hypot(16f / 9f, 1f)
    val clampedSpread = clamp01(spread)
    val reach = 0.7f * clampedSpread.pow(1.3f + 2.7f * clampedSpread)
    val edgeReach = reach * (1f - 0.8f)
    val headroom = max(0.35f, 1f - edgeReach / outRadius)
    if (bulge <= 0f) return applyOverscanMargin(1f / headroom)
    val bulgeAmount = min(bulge, 1f) * 1.4f
    fun cornerPush(scale: Float): Float {
        val cornerRn = 2f * outRadius / scale
        return tan(cornerRn * bulgeAmount) / tan(bulgeAmount) / cornerRn
    }
    val low0 = max(1f, 2f * outRadius * bulgeAmount / 1.45f)
    if (low0 >= 1.8f || cornerPush(1.8f) > 1.8f * headroom) return 1.8f
    if (low0 == 1f && cornerPush(1f) <= headroom) return applyOverscanMargin(1f / headroom)
    var low = low0
    var high = 1.8f
    repeat(32) {
        val mid = (low + high) / 2f
        if (cornerPush(mid) > mid * headroom) low = mid else high = mid
    }
    return applyOverscanMargin(high)
}

private fun applyOverscanMargin(scale: Float): Float = if (scale <= 1f) 1f else (scale + 0.01f).coerceAtMost(1.8f)

/** sampleOverWhite：图像外按白色，返回预乘的 (rgb, cover)。 */
private fun sampleOverWhite(sampler: Sampler, u: Float, v: Float, invW: Float, invH: Float): FloatArray {
    val img = sampler.rgba(u, v)
    val frame = uvFrameFw(u, v, invW, invH)
    val cover = img[3] * frame
    return floatArrayOf(mix(1f, img[0], cover), mix(1f, img[1], cover), mix(1f, img[2], cover), cover)
}

private fun hueColor(hue: Float): FloatArray {
    fun channel(offset: Float): Float {
        val raw = abs(jsMod(hue * 6f + offset, 6f) - 3f) - 1f
        val v = raw.coerceIn(0f, 1f)
        return v * v * (3f - 2f * v)
    }
    return floatArrayOf(channel(0f), channel(4f), channel(2f))
}

// ---------------------------------------------------------------- 纸纹（PaperTexture）

private fun paperTexture(
    sampler: Sampler,
    noise: NomandNoise?,
    aspect: Float,
    ux: Float,
    uy: Float,
    fx: Float,
    glY: Float,
    width: Float,
    height: Float,
    density: Float,
    invW: Float,
    invH: Float,
): FloatArray {
    val contrast = 0.32f
    val roughness = 0.42f
    val fiberAmount = 0.3f
    val seed = 5.8f
    val zoom = paperOverscan(roughness, fiberAmount)
    val imageUv = coverUv(ux, uy, width, height, aspect, zoom)
    var imageX = imageUv[0]
    var imageY = imageUv[1]
    val patternX = (imageX - 0.5f) * 5f * aspect
    val patternY = (imageY - 0.5f) * 5f
    if (noise == null) {
        val c = sampler.rgba(imageX, imageY)
        return floatArrayOf(c[0] * c[3], c[1] * c[3], c[2] * c[3], c[3])
    }
    val roughUvX = 1.5f * (fx - 0.5f * width) / density
    val roughUvY = 1.5f * (glY - 0.5f * height) / density
    val roughX = paperRoughness(noise, roughUvX + 1f, roughUvY) - paperRoughness(noise, roughUvX - 1f, roughUvY)
    val roughY = paperRoughness(noise, roughUvX + 1f, roughUvY) - paperRoughness(noise, roughUvX - 1f, roughUvY)
    val crumpleU = fract(patternX * 0.02f / 0.35f - seed) * 32f
    val crumpleV = fract(patternY * 0.02f / 0.35f - seed) * 32f
    val crumples = 0.35f * (paperCrumples(noise, crumpleU + 0.05f, crumpleV) - paperCrumples(noise, crumpleU, crumpleV))
    val fiberU = (2f / 0.2f) * patternX
    val fiberV = (2f / 0.2f) * patternY
    var fiber = paperFiberNoise(noise, fiberU, fiberV)
    fiber = 0.5f * fiberAmount * (fiber - 1f)
    var normalX = 0f
    var normalY = 0f
    var normalImageX = 0f
    var normalImageY = 0f
    val foldsU = patternX * 0.12f
    val foldsV = patternY * 0.12f
    val rotFolds = rotate(foldsU, foldsV, 4f * seed)
    val w = paperFolds(noise, rotFolds[0], rotFolds[1], seed)
    val rot2 = rotate(
        rotFolds[0] + 0.007f * cos(seed),
        rotFolds[1] + 0.007f * cos(seed),
        0.01f * sin(seed),
    )
    val w2 = paperFolds(noise, rot2[0], rot2[1], seed)
    val drops = 0.2f * paperDrops(noise, patternX * 2f, patternY * 2f, seed)
    val foldWeight = 0.65f * min(5f * contrast, 1f) * 4f
    normalX += foldWeight * max(0f, w[0] + w2[0])
    normalY += foldWeight * max(0f, w[1] + w2[1])
    normalImageX += 0.65f * 2f * w[0]
    normalImageY += 0.65f * 2f * w[1]
    normalX += crumples
    normalY += crumples
    normalImageX += 1.5f * crumples
    normalImageY += 1.5f * crumples
    normalX += 3f * drops
    normalY += 3f * drops
    normalImageX += 0.2f * drops
    normalImageY += 0.2f * drops
    normalX += roughness * 1.5f * roughX
    normalY += roughness * 1.5f * roughY
    normalX += fiber
    normalY += fiber
    normalImageX += roughness * 0.75f * roughX
    normalImageY += roughness * 0.75f * roughY
    normalImageX += 0.2f * fiber
    normalImageY += 0.2f * fiber
    val nz = 9.5f - 9f * contrast.pow(0.1f)
    val normalLen = kotlin.math.sqrt(normalX * normalX + normalY * normalY + nz * nz)
    val lightLen = kotlin.math.sqrt(6f)
    val res = (normalX * 1f / normalLen * (1f / lightLen)) +
        (normalY * 2f / normalLen * (2f / lightLen)) +
        (nz / normalLen * (1f / lightLen))
    imageX += 0.02f * normalImageX
    imageY += 0.02f * normalImageY
    val frame = uvFrameFw(imageX, imageY, invW, invH)
    val img = sampler.rgba(imageX, imageY)
    val tone = 0.6f * contrast.pow(0.4f) * (res - 0.7f)
    val fgR = ((NOMAND_ACCENT shr 16) and 0xFF) / 255f
    val fgG = ((NOMAND_ACCENT shr 8) and 0xFF) / 255f
    val fgB = (NOMAND_ACCENT and 0xFF) / 255f
    val bgR = ((NOMAND_BACKGROUND shr 16) and 0xFF) / 255f
    val bgG = ((NOMAND_BACKGROUND shr 8) and 0xFF) / 255f
    val bgB = (NOMAND_BACKGROUND and 0xFF) / 255f
    val covered = frame * img[3]
    var r = fgR * res
    var g = fgG * res
    var b = fgB * res
    var a = res
    r += bgR * (1f - a)
    g += bgG * (1f - a)
    b += bgB * (1f - a)
    a += 1f * (1f - a)
    a = mix(a, 1f, covered)
    r -= 0.007f * drops
    g -= 0.007f * drops
    b -= 0.007f * drops
    r = mix(r, img[0] + tone, covered)
    g = mix(g, img[1] + tone, covered)
    b = mix(b, img[2] + tone, covered)
    return floatArrayOf(r * a, g * a, b * a, a)
}

/** nomandShaderAdjustments 的 getPaperTextureOverscan。 */
private fun paperOverscan(roughness: Float, fiber: Float): Float {
    val maxNormal = 2f * 0.65f + 1.5f * 0.35f + 0.2f * 0.2f + 0.75f * clamp01(roughness) + 0.1f * clamp01(fiber)
    val margin = 0.02f * maxNormal
    return applyOverscanMargin(1f / (1f - 2f * min(max(margin, 0f), 0.45f)))
}

private fun noiseG(noise: NomandNoise, px: Float, py: Float, scale: Float, offset: Float): Float {
    val u = fract(floor(px) / scale + offset)
    val v = fract(floor(py) / scale + offset)
    return noise.channel(u, v, 8)
}

private fun noiseGB(noise: NomandNoise, px: Float, py: Float, scale: Float, offset: Float): FloatArray {
    val u = fract(floor(px) / scale + offset)
    val v = fract(floor(py) / scale + offset)
    return floatArrayOf(noise.channel(u, v, 8), noise.channel(u, v, 0))
}

/** paper-texture.js 的 roughness()。 */
private fun paperRoughness(noise: NomandNoise, px0: Float, py0: Float): Float {
    var px = px0 * 0.1f
    var py = py0 * 0.1f
    var o = 0f
    var i = 1
    while (i < 4) {
        val fx0 = floor(px)
        val fy0 = floor(py)
        val fx1 = ceil(px)
        val fy1 = ceil(py)
        val fX = fract(px)
        val fY = fract(py)
        val a = mix(mix(noiseG(noise, fx0, fy0, 50f, 0.5f), noiseG(noise, fx0, fy1, 50f, 0.5f), fY),
            mix(noiseG(noise, fx1, fy0, 50f, 0.5f), noiseG(noise, fx1, fy1, 50f, 0.5f), fY), fX)
        o += a
        o += 0.2f / exp(2f * abs(sin(0.2f * px + 0.5f * py)))
        px *= 2.1f
        py *= 2.1f
        i++
    }
    return o / 3f
}

/** paper-texture.js 的 crumplesShape / crumpledNoise。 */
private fun paperCrumples(noise: NomandNoise, tx: Float, ty: Float): Float =
    paperCrumpledNoise(noise, tx * 0.25f, ty * 0.25f, 16f) * paperCrumpledNoise(noise, tx * 0.5f, ty * 0.5f, 2f)

private fun paperCrumpledNoise(noise: NomandNoise, tx: Float, ty: Float, pw: Float): Float {
    val px = floor(tx)
    val py = floor(ty)
    var wsum = 0f
    var cl = 0f
    for (y in -1..1) {
        for (x in -1..1) {
            val qx = x + px
            val qy = y + py
            val q2x = qx - floor(qx / 8f) * 8f
            val q2y = qy - floor(qy / 8f) * 8f
            val gb = noiseGB(noise, q2x, q2y, 50f, 0.5f)
            val cx = qx + gb[0]
            val cy = qy + gb[1]
            val rx = cx - tx
            val ry = cy - ty
            val wx = smoothstep(0f, 1f, 1f - abs(rx)).pow(pw)
            val wy = smoothstep(0f, 1f, 1f - abs(ry)).pow(pw)
            val w = wx * wy
            cl += (0.5f + 0.5f * sin((q2x + q2y * 5f) * 8f)) * w
            wsum += w
        }
    }
    return (if (wsum != 0f) cl / wsum else 0f).pow(0.5f) * 2f
}

/** paper-texture.js 的 folds()。 */
private fun paperFolds(noise: NomandNoise, ux: Float, uy: Float, seed: Float): FloatArray {
    var px = 0f
    var py = 0f
    var l = 9f
    var i = 0f
    while (i < 15f) {
        if (i >= 5f) break
        val gb = noiseGB(noise, i, i * seed, 50f, 0.5f)
        val an = gb[0] * TWO_PI
        val fx = cos(an) * gb[1]
        val fy = sin(an) * gb[1]
        val dist = hypot(ux - fx, uy - fy)
        l = min(l, dist)
        if (l == dist) {
            px = ux - fx
            py = uy - fy
        }
        i += 1f
    }
    val t = l.pow(0.25f)
    return floatArrayOf(mix(px, 0f, t), mix(py, 0f, t))
}

/** paper-texture.js 的 drops()。 */
private fun paperDrops(noise: NomandNoise, ux: Float, uy: Float, seed: Float): Float {
    val ix = floor(ux)
    val iy = floor(uy)
    val fx = fract(ux)
    val fy = fract(uy)
    var minDist = 1f
    for (j in -1..1) {
        for (i in -1..1) {
            val gb = noiseGB(noise, ix + i, iy + j, 50f, 0.5f)
            val offX = 0.5f + 0.5f * sin(10f * seed + TWO_PI * gb[0])
            val offY = 0.5f + 0.5f * sin(10f * seed + TWO_PI * gb[1])
            val posX = i + offX - fx
            val posY = j + offY - fy
            minDist = min(minDist, minDist * hypot(posX, posY))
        }
    }
    return 1f - smoothstep(0.05f, 0.09f, minDist.pow(0.5f))
}

/** fiberNoise（shader-utils.js）：四条边的噪声梯度。 */
private fun paperFiberNoise(noise: NomandNoise, ux: Float, uy: Float): Float {
    val eps = 0.001f
    val n1 = paperFiberFbm(noise, ux + eps, uy)
    val n2 = paperFiberFbm(noise, ux - eps, uy)
    val n3 = paperFiberFbm(noise, ux, uy + eps)
    val n4 = paperFiberFbm(noise, ux, uy - eps)
    return hypot(n1 - n2, n3 - n4) / (2f * eps)
}

private fun paperFiberFbm(noise: NomandNoise, ux: Float, uy: Float): Float {
    var x = ux
    var y = uy
    var total = 0f
    var amplitude = 1f
    repeat(4) {
        val rot = rotate(x, y, 0.7f)
        x = rot[0]
        y = rot[1]
        total += paperFiberValueNoise(noise, x, y) * amplitude
        x *= 2f
        y *= 2f
        amplitude *= 0.6f
    }
    return total
}

private fun paperFiberValueNoise(noise: NomandNoise, x: Float, y: Float): Float {
    val ix = floor(x)
    val iy = floor(y)
    val fx = x - ix
    val fy = y - iy
    val a = noise.channel(fract(ix / 100f), fract(iy / 100f), 0)
    val b = noise.channel(fract((ix + 1f) / 100f), fract(iy / 100f), 0)
    val c = noise.channel(fract(ix / 100f), fract((iy + 1f) / 100f), 0)
    val d = noise.channel(fract((ix + 1f) / 100f), fract((iy + 1f) / 100f), 0)
    val ux = fx * fx * (3f - 2f * fx)
    val uy = fy * fy * (3f - 2f * fy)
    return mix(mix(a, b, ux), mix(c, d, ux), uy)
}
