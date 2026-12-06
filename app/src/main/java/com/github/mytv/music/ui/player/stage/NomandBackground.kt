/*
 * Paper Shaders, https://github.com/paper-design/shaders
 * Copyright 2026 Paper, licensed under the Apache License, Version 2.0
 * (http://www.apache.org/licenses/LICENSE-2.0);
 * ported to Kotlin for the CPU for myMusic on 2026-12-03/04.
 *
 * The imageDithering fragment shader and its defaults are from @paper-design/shaders 0.0.80
 * (shaders/image-dithering.js), which Folia's Nomand background draws with.
 */
// 2026-12-03/04 myMusic 改写：取自 Folia main（@a82d000d）的 src/components/visualizer/backgrounds/nomand/
// （NomandBackgroundLayer.tsx、nomandShaderAdjustments.ts、tuning.ts、entry.tsx），以及 Paper Shaders 0.0.80
// 的 shaders/image-dithering.js、shader-sizing.js（fit cover 的取图）。
// - 五种效果：像素画（ImageDithering）、毛玻璃（FlutedGlass）、纸纹（PaperTexture）、半调网点（HalftoneDots）、
//   镜头畸变（LensDistortion）。后四种在 NomandEffects.kt。像素画可以调点阵 2×2/4×4/8×8、格大小和色阶数。
// - 像素画：封面按 cover 铺满，按 [prefs.cellSize] dp 一格量化；每格取封面中心点的亮度，叠 Bayer 抖动后量化成
//   [prefs.colorSteps] 级，用主题色画（前景 accent、底色 background），最后盖 35% 的 background。
//   originalColors / inverted 和另外四种效果的细调保持上游默认值（NomandBackgroundLayer 传给 shader 的那一组）。
// - 和上游不同的地方：上游在 WebGL 里逐像素采样；这里像素画一格算一个像素、画进小图再最近邻铺开（点和格边都是锐的），
//   其余效果按长边 720 封顶算一张位图再双线性放大。dpr 按 Android 的 density 算（minPixelRatio 1）。
package com.github.mytv.music.ui.player.stage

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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.github.mytv.music.data.NomandBackdropPrefs
import com.github.mytv.music.data.NomandEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

/** 漫游的公共常量。 */
internal object NomandDither {
    /** NomandBackgroundLayer 的 overlay（默认开、0.35）。 */
    const val OVERLAY_OPACITY = 0.35f

    /** 取封面的边长：格子最小 0.5dp，256px 足够铺满大屏。 */
    const val COVER_PX = 256
}

/** 2×2、4×4、8×8 Bayer 表（image-dithering.js，行优先）。 */
private val BAYER_2X2 = intArrayOf(0, 2, 3, 1)
private val BAYER_4X4 = intArrayOf(
    0, 8, 2, 10,
    12, 4, 14, 6,
    3, 11, 1, 9,
    15, 7, 13, 5,
)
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

/**
 * getBayerValue(pxSizeUV, [size])：格坐标可以是负数，GLSL 的 fract 按非负小数处理（等价于 floorMod）。
 * 返回 0..(size²−1) 的档位。
 */
internal fun bayerValue(cellX: Int, cellY: Int, size: Int): Int {
    val table = when (size) {
        2 -> BAYER_2X2
        4 -> BAYER_4X4
        else -> BAYER_8X8
    }
    val s = when (size) {
        2, 4 -> size
        else -> 8
    }
    return table[Math.floorMod(cellY, s) * s + Math.floorMod(cellX, s)]
}

internal fun bayer8(cellX: Int, cellY: Int): Int = bayerValue(cellX, cellY, 8)

/**
 * 一格画出来的颜色：亮度 → Bayer 抖动 → 量化 → 前景/底色混合（非原色模式），再盖 35% 底色。
 * [frame] 是图像边缘的淡出，[alpha] 是封面这一点的透明度，顺序照 image-dithering.js（先夹再混 frame，量化后再乘一次 frame）。
 */
internal fun nomandCellColor(
    lum: Float,
    alpha: Float,
    frame: Float,
    bayer: Int,
    bayerSize: Int,
    colorSteps: Int,
    front: Int,
    back: Int,
    overlay: Float,
): Int {
    val levels = bayerSize * bayerSize
    val dithering = bayer / levels.toFloat() - 0.5f
    val steps = colorSteps.coerceAtLeast(1)
    var brightness = (lum + dithering / steps).coerceIn(0f, 1f)
    brightness *= frame
    brightness *= alpha
    var quant = floor(brightness * steps + 0.5f) / steps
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

/** 画好的一帧：位图、格子大小（[cellPx] > 0 是像素画的格子图）和拉伸到整页的标记。 */
private class NomandFrame(
    val image: ImageBitmap,
    val cols: Int,
    val rows: Int,
    val left: Float,
    val top: Float,
    val cellPx: Float,
    val stretch: Boolean,
)

/**
 * 上游 fit cover 的取图（image-dithering.js 的 getImageUV，origin 居中、无旋转/偏移）：
 * [ux]、[uy] 是画布坐标减中心的 ±0.5，返回 0..1 的封面 UV（y 已翻转）。
 */
internal fun nomandCoverUv(ux: Float, uy: Float, width: Float, height: Float, imageAspect: Float): Offset {
    val boxWidth = max(width / imageAspect, height) * imageAspect
    val boxHeight = boxWidth / imageAspect
    val scaleX = width / boxWidth
    val scaleY = height / boxHeight
    return Offset(ux * scaleX + 0.5f, 0.5f - uy * scaleY)
}

/** 像素画的一帧：格子按画布中心对齐，和上游的 gl_FragCoord 一样。 */
private fun renderNomandDither(
    cover: NomandCover?,
    prefs: NomandBackdropPrefs,
    width: Int,
    height: Int,
    density: Float,
): NomandFrame? {
    if (width <= 0 || height <= 0) return null
    val cell = prefs.cellSize * density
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
    val bayerSize = prefs.ditherType
    val steps = prefs.colorSteps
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
            pixels[j * cols + i] = nomandCellColor(
                lum, a, frame,
                bayerValue(i - halfCols, j - halfRows, bayerSize),
                bayerSize, steps, front, back, overlay,
            )
        }
    }
    val bitmap = android.graphics.Bitmap.createBitmap(cols, rows, android.graphics.Bitmap.Config.ARGB_8888).apply {
        setHasAlpha(false)
        setPixels(pixels, 0, cols, 0, 0, cols, rows)
    }
    return NomandFrame(
        image = bitmap.asImageBitmap(),
        cols = cols,
        rows = rows,
        left = w * 0.5f - cols / 2 * cell,
        top = h * 0.5f - rows / 2 * cell,
        cellPx = cell,
        stretch = false,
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
 * Nomand（Paper 图片效果）背景：像素画按格算，其余四种效果一次算一张位图。静止，换歌、换效果或改参数时重画。
 */
@Composable
internal fun NomandBackdrop(cover: String, prefs: NomandBackdropPrefs, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    var size by remember { mutableStateOf(IntSize.Zero) }
    val pixels by produceState<NomandCover?>(null, cover) { value = loadNomandCover(context, cover) }
    val noise = remember(context) { NomandNoise.load(context) }
    val frame by produceState<NomandFrame?>(null, pixels, prefs, density, size) {
        value = null
        val source = pixels ?: return@produceState
        if (size.width <= 0 || size.height <= 0) return@produceState
        value = withContext(Dispatchers.Default) {
            if (prefs.effect == NomandEffect.Dithering) {
                renderNomandDither(source, prefs, size.width, size.height, density)
            } else {
                val rendered = renderNomandEffect(source, prefs, size.width, size.height, density, noise)
                val bitmap = rendered.toBitmap().asImageBitmap()
                NomandFrame(bitmap, rendered.width, rendered.height, 0f, 0f, 0f, stretch = true)
            }
        }
    }
    Spacer(
        modifier
            .onSizeChanged { size = it }
            .drawBehind {
                drawRect(Color(LatentTuning.BACKGROUND))
                val shot = frame ?: return@drawBehind
                if (shot.stretch) {
                    drawImage(
                        image = shot.image,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(shot.cols, shot.rows),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(this.size.width.roundToInt(), this.size.height.roundToInt()),
                        filterQuality = FilterQuality.Medium,
                    )
                } else {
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
            },
    )
}
