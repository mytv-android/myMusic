/*
 * Paper Shaders, https://github.com/paper-design/shaders
 * Copyright 2026 Paper, licensed under the Apache License, Version 2.0
 * (http://www.apache.org/licenses/LICENSE-2.0);
 * ported to Kotlin for the CPU for myMusic on 2026-12-03.
 *
 * The imageDithering fragment shader and its defaults are from @paper-design/shaders 0.0.80
 * (shaders/image-dithering.js), which Folia's Nomand background draws with.
 */
// 2026-12-03 myMusic 改写：取自 Folia main（@a82d000d）的 src/components/visualizer/backgrounds/nomand/
// （NomandBackgroundLayer.tsx、nomandShaderAdjustments.ts、tuning.ts、entry.tsx）的默认效果，以及 Paper Shaders 0.0.80
// 的 shaders/image-dithering.js、shader-sizing.js（fit cover 的取图）：
// - 封面按 cover 铺满，按 3dp 一格量化；每格取封面中心点的亮度，叠 8×8 Bayer 抖动后量化成 4 级，再用主题色画（非原色模式）：
//   前景是 accent、高光是 primary（Midnight 两者相同）、底色是 background，最后盖 35% 的 background。
// - 上游的 ditheringType 2x2/4x4/8x8、size、colorSteps、originalColors、inverted 和另外四种效果（毛玻璃、纸纹、半调网点、
//   镜头畸变）都保持默认值：8×8、3dp、4 级、非原色、不反色。别的效果以后要加时，按同一套 CPU 取图与量化来做。
// - 和上游不同的地方：上游在 WebGL 里逐像素采样；这里一格算一个像素、画进小图再最近邻铺开（点和格边都是锐的）。
//   dpr 按 Android 的 density 算（minPixelRatio 1），和上游在 3 倍屏上一致。fwidth 边缘抗锯齿按一格归一化近似。
package com.mytv.mymusic.ui.player.stage

import android.content.Context
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** NOMAND 的默认调参（DEFAULT_NOMAND_BACKGROUND_TUNING 里和像素画有关的那几项）。 */
internal object NomandDither {
    const val CELL_DP = 3f
    const val COLOR_STEPS = 4
    const val BAYER_SIZE = 8

    /** NomandBackgroundLayer 的 overlay（默认开、0.35）。 */
    const val OVERLAY_OPACITY = 0.35f

    /** 取封面的边长：格子只有 3dp，256px 足够铺满大屏。 */
    const val COVER_PX = 256
}

/** 8×8 Bayer 表（image-dithering.js 的 bayer8x8，行优先）。 */
private val BAYER_8X8 = intArrayOf(
    0, 32, 8, 40, 2, 34, 10, 42,
    48, 16, 56, 24, 50, 18, 58, 26,
    12, 44, 4, 36, 14, 46, 6, 38,
    60, 28, 52, 20, 62, 30, 54, 22,
    3, 35, 11, 43, 1, 33, 9, 41,
    51, 19, 59, 27, 49, 17, 57, 25,
    15, 47, 7, 39, 13, 45, 5, 37,
    63, 31, 55, 23, 61, 29, 53, 21,
)

/** getBayerValue(pxSizeUV, 8)：格坐标可以是负数，GLSL 的 fract 按非负小数处理（等价于 floorMod）。 */
internal fun bayer8(cellX: Int, cellY: Int): Int = BAYER_8X8[Math.floorMod(cellY, 8) * 8 + Math.floorMod(cellX, 8)]

/**
 * 一格画出来的颜色：亮度 → Bayer 抖动 → 4 级量化 → 前景/底色混合（非原色模式），再盖 35% 底色。
 * [frame] 是图像边缘的淡出，[alpha] 是封面这一点的透明度，顺序照 image-dithering.js（先夹再混 frame，量化后再乘一次 frame）。
 */
internal fun nomandCellColor(lum: Float, alpha: Float, frame: Float, bayer: Int, front: Int, back: Int, overlay: Float): Int {
    val dithering = bayer / 64f - 0.5f
    var brightness = (lum + dithering / NomandDither.COLOR_STEPS).coerceIn(0f, 1f)
    brightness *= frame
    brightness *= alpha
    var quant = floor(brightness * NomandDither.COLOR_STEPS + 0.5f) / NomandDither.COLOR_STEPS
    quant *= frame
    fun channel(shift: Int): Float {
        val fg = ((front shr shift) and 0xFF) / 255f * quant
        val bg = ((back shr shift) and 0xFF) / 255f * (1f - quant)
        return fg + bg
    }
    fun mixed(shift: Int): Int {
        val value = channel(shift)
        val bg = ((back shr shift) and 0xFF) / 255f
        return floor((value * (1f - overlay) + bg * overlay).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
    }
    return (0xFF shl 24) or (mixed(16) shl 16) or (mixed(8) shl 8) or mixed(0)
}

/** 一张封面的像素（ARGB，行优先）。 */
internal class NomandCover(val width: Int, val height: Int, val pixels: IntArray)

/** 画好的一帧：每格一个像素的位图和格子大小。 */
private class NomandShot(val image: ImageBitmap, val cols: Int, val rows: Int, val left: Float, val top: Float, val cellPx: Float)

/**
 * 上游 fit cover 的取图（image-dithering.js 的 getImageUV，origin 居中、无旋转/偏移/缩放）：
 * [ux]、[uy] 是画布坐标减中心的 ±0.5，返回 0..1 的封面 UV（y 已翻转）。
 */
internal fun nomandCoverUv(ux: Float, uy: Float, width: Float, height: Float, imageAspect: Float): Offset {
    val boxWidth = max(width / imageAspect, height) * imageAspect
    val boxHeight = boxWidth / imageAspect
    val scaleX = width / boxWidth
    val scaleY = height / boxHeight
    return Offset(ux * scaleX + 0.5f, 0.5f - uy * scaleY)
}

/** 一帧要画的东西：格子按画布中心对齐，和上游的 gl_FragCoord 一样。 */
private suspend fun renderNomand(
    cover: NomandCover?,
    width: Int,
    height: Int,
    density: Float,
): NomandShot? {
    if (width <= 0 || height <= 0) return null
    val cell = NomandDither.CELL_DP * density
    val halfCols = ceil(width * 0.5f / cell).toInt()
    val halfRows = ceil(height * 0.5f / cell).toInt()
    val cols = halfCols * 2
    val rows = halfRows * 2
    val pixels = IntArray(cols * rows)
    val front = LatentTuning.ACCENT
    val back = LatentTuning.BACKGROUND
    val overlay = NomandDither.OVERLAY_OPACITY
    val w = width.toFloat()
    val h = height.toFloat()
    val aspect = if (cover != null) cover.width.toFloat() / cover.height else 1f
    val padX = cell / w
    val padY = cell / h
    for (j in 0 until rows) {
        val cy = h * 0.5f + (j - halfRows + 0.5f) * cell
        for (i in 0 until cols) {
            val cx = w * 0.5f + (i - halfCols + 0.5f) * cell
            val uv = Offset(cx / w - 0.5f, cy / h - 0.5f)
            val imageUv = if (cover != null) nomandCoverUv(uv.x, uv.y, w, h, aspect) else Offset(0.5f, 0.5f)
            val frame = if (cover != null) uvFrame(imageUv.x, imageUv.y, padX, padY) else 0f
            val sample = if (cover != null) samplePixel(cover, imageUv.x, imageUv.y) else 0
            val a = ((sample ushr 24) and 0xFF) / 255f
            val r = ((sample shr 16) and 0xFF) / 255f
            val g = ((sample shr 8) and 0xFF) / 255f
            val b = (sample and 0xFF) / 255f
            val lum = 0.2126f * r + 0.7152f * g + 0.0722f * b
            pixels[j * cols + i] =
                nomandCellColor(lum, a, frame, bayer8(i - halfCols, j - halfRows), front, back, overlay)
        }
    }
    val bitmap = android.graphics.Bitmap.createBitmap(cols, rows, android.graphics.Bitmap.Config.ARGB_8888).apply {
        setHasAlpha(false)
        setPixels(pixels, 0, cols, 0, 0, cols, rows)
    }
    return NomandShot(
        image = bitmap.asImageBitmap(),
        cols = cols,
        rows = rows,
        left = w * 0.5f - cols / 2 * cell,
        top = h * 0.5f - rows / 2 * cell,
        cellPx = cell,
    )
}

/** getUvFrame(imageUV, pxSize/resolution)：图像四周一格宽的淡出（cover 铺满时只有图像边上有）。 */
private fun uvFrame(uvx: Float, uvy: Float, padX: Float, padY: Float): Float {
    val aa = 0.0001f
    fun smooth(edge0: Float, edge1: Float, x: Float): Float {
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }
    val left = smooth(-padX, -padX + aa, uvx)
    val right = smooth(1f + padX, 1f + padX - aa, uvx)
    val bottom = smooth(-padY, -padY + aa, uvy)
    val top = smooth(1f + padY, 1f + padY - aa, uvy)
    return left * right * bottom * top
}

/** 双线性采样（WebGL 默认 LINEAR + CLAMP_TO_EDGE）。[u]、[v] 是 0..1，可以略微越界。 */
private fun samplePixel(cover: NomandCover, u: Float, v: Float): Int {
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
    fun channel(shift: Int): Int {
        val a = ((c00 shr shift) and 0xFF) * (1f - fx) * (1f - fy)
        val b = ((c10 shr shift) and 0xFF) * fx * (1f - fy)
        val c = ((c01 shr shift) and 0xFF) * (1f - fx) * fy
        val d = ((c11 shr shift) and 0xFF) * fx * fy
        return (a + b + c + d).roundToInt().coerceIn(0, 255)
    }
    return (channel(24) shl 24) or (channel(16) shl 16) or (channel(8) shl 8) or channel(0)
}

private suspend fun loadNomandCover(context: Context, url: String): NomandCover? {
    if (url.isBlank()) return null
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(NomandDither.COVER_PX)
        .allowHardware(false)
        .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    return withContext(Dispatchers.Default) {
        runCatching {
            val bitmap = result.image.toBitmap()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            NomandCover(bitmap.width, bitmap.height, pixels)
        }.getOrNull()
    }
}

/**
 * Nomand（Paper 图片效果）的默认效果：封面像素画。静止，换歌时重画。
 * 上游另外四种效果（毛玻璃、纸纹、半调网点、镜头畸变）没有移植，保持默认的像素画。
 */
@Composable
internal fun NomandBackdrop(cover: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    val pixels by produceState<NomandCover?>(null, cover) { value = loadNomandCover(context, cover) }
    val shot by produceState<NomandShot?>(null, pixels, density, size) {
        value = null
        val source = pixels ?: return@produceState
        if (size.width <= 0 || size.height <= 0) return@produceState
        value = withContext(Dispatchers.Default) { renderNomand(source, size.width, size.height, density) }
    }
    Spacer(
        modifier
            .onSizeChanged { size = it }
            .drawBehind {
                drawRect(Color(LatentTuning.BACKGROUND))
                val frame = shot ?: return@drawBehind
                withTransform({
                    translate(frame.left, frame.top)
                    scale(frame.cellPx, frame.cellPx, Offset.Zero)
                }) {
                    drawImage(
                        frame.image,
                        srcSize = IntSize(frame.cols, frame.rows),
                        dstSize = IntSize(frame.cols, frame.rows),
                        filterQuality = FilterQuality.None,
                    )
                }
            },
    )
}
