package com.github.mytv.music.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.materialkolor.hct.Hct
import com.materialkolor.ktx.toColor
import com.materialkolor.ktx.toHct
import com.github.mytv.music.ui.theme.coverColorCacheKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * 经典播放页背景的封面取样，按封面地址缓存，一首歌在后台算一次：
 * - [sheet]：流光底图。128px 软件位图（取种子色时解出来的那张）面积平均到 [SHEET_PX]，
 *   再做高斯模糊（封面边长的 [SHEET_SIGMA]）、软压高光。
 * - [halo]：封面光晕。同一张位图面积平均后裁圆、饱和度 [HALO_SATURATION]，按原型的模糊量
 *   （封面边长的 30/280）在软件里模糊好，四周透明。
 * - [blobColors]：四团色光的颜色。先用封面量化色（[coverBlobColors]），取不满的位置用底图上那团光所在区域的平均色，
 *   明度都已夹好。
 *
 * 以前是让 Coil 直接解出 24px 小图：inSampleSize 隔行隔列抽点，封面上的噪点、星点、细字被抽中就成一整格亮色。
 * 电视上一格放大到一百多像素，Android 12 以下又不模糊，背景里就是一团团色块和圆斑。
 * 现在每个源像素都参与平均，模糊也在这里做完，所有 Android 版本画出来一样，不再用 RenderEffect。
 * 取不满的光团以前用播放页配色补：封面取不到种子色时，配色是上一首的，会凭空多出一团别的颜色。
 *
 * 只给经典背景（[LyricsBackdrop]）和封面光晕用；各歌词动画自己的背景和配色照它们的上游，不走这里。
 */
@Immutable
internal class BackdropSample(val sheet: ImageBitmap, val halo: ImageBitmap, val blobColors: List<Color>)

private val sampleCache = LruCache<String, BackdropSample>(SAMPLE_CACHE)
private val sampleLock = Mutex()

/** 内存里已有的取样，组合时用作初值，不阻塞。 */
internal fun cachedBackdropSample(url: String): BackdropSample? = if (url.isBlank()) null else sampleCache.get(url)

/**
 * 取 [url] 的封面取样；取不到图时返回 null。背景和光晕几乎同时来要同一张，计算按锁排队，后到的直接拿缓存。
 */
internal suspend fun backdropSample(context: Context, url: String): BackdropSample? {
    if (url.isBlank()) return null
    sampleCache.get(url)?.let { return it }
    // 与 CoverSeedRepository、coverBlobColors 同尺寸、同缓存键的软件位图，通常直接命中内存
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(COLOR_SAMPLE_PX)
        .allowHardware(false)
        .memoryCacheKey(coverColorCacheKey(url))
        .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    val picked = coverBlobColors(context, url)
    return sampleLock.withLock {
        sampleCache.get(url) ?: withContext(Dispatchers.Default) {
            runCatching { buildBackdropSample(result.image.toBitmap(), picked) }.getOrNull()
        }?.also { sampleCache.put(url, it) }
    }
}

/**
 * 软件模糊好的封面小图（[SHEET_PX] 见方）：面积平均后按 [sigmaFraction]（封面边长的比例）做高斯。
 * 给上游靠 RenderEffect 模糊、而 Android 12 以下没有 RenderEffect 的背景用，画出来和 12 以上一样。
 */
internal suspend fun softBlurredCover(context: Context, url: String, sigmaFraction: Float): ImageBitmap? {
    if (url.isBlank()) return null
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(COLOR_SAMPLE_PX)
        .allowHardware(false)
        .memoryCacheKey(coverColorCacheKey(url))
        .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    return withContext(Dispatchers.Default) {
        runCatching {
            val bitmap = result.image.toBitmap()
            val side = minOf(bitmap.width, bitmap.height)
            val pixels = IntArray(side * side)
            bitmap.getPixels(pixels, 0, side, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
            val rgb = areaAverage(pixels, side, SHEET_PX)
            gaussianBlur(rgb, SHEET_PX, RGB, (SHEET_PX * sigmaFraction).coerceAtLeast(0.5f), clampEdges = true)
            rgbBitmap(rgb, SHEET_PX)
        }.getOrNull()
    }
}

private fun buildBackdropSample(bitmap: Bitmap, picked: List<Color>): BackdropSample {
    // 居中裁成正方形，和封面的显示方式一致
    val side = minOf(bitmap.width, bitmap.height)
    val pixels = IntArray(side * side)
    bitmap.getPixels(pixels, 0, side, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)

    val sheet = areaAverage(pixels, side, SHEET_PX)
    gaussianBlur(sheet, SHEET_PX, RGB, SHEET_PX * SHEET_SIGMA, clampEdges = true)
    softenHighlights(sheet)

    val halo = haloTexture(pixels, side)
    val colors = backdropBlobColors(picked, regionColors(sheet, SHEET_PX))
    return BackdropSample(rgbBitmap(sheet, SHEET_PX), premultipliedBitmap(halo, HALO_PX), colors)
}

/**
 * 把 [size]×[size] 的 ARGB 像素缩到 [out]×[out]，返回交错的 RGB（sRGB，0..1）。源比目标大时每格是落在里面的所有源像素的平均
 * （面积平均，不会漏像素）；源比目标小时取最近的源像素，后面的高斯会把它抹平。半透明像素按压在黑底上算。
 */
internal fun areaAverage(argb: IntArray, size: Int, out: Int): FloatArray {
    val rgb = FloatArray(out * out * RGB)
    if (size >= out) {
        val counts = IntArray(out * out)
        for (y in 0 until size) {
            val row = y * out / size * out
            for (x in 0 until size) {
                val cell = row + x * out / size
                accumulate(rgb, cell, argb[y * size + x])
                counts[cell]++
            }
        }
        for (cell in counts.indices) {
            val n = counts[cell].toFloat()
            for (c in 0 until RGB) rgb[cell * RGB + c] /= n
        }
    } else {
        for (oy in 0 until out) {
            val sy = ((oy + 0.5f) * size / out).toInt().coerceAtMost(size - 1)
            for (ox in 0 until out) {
                val sx = ((ox + 0.5f) * size / out).toInt().coerceAtMost(size - 1)
                accumulate(rgb, oy * out + ox, argb[sy * size + sx])
            }
        }
    }
    return rgb
}

private fun accumulate(rgb: FloatArray, cell: Int, pixel: Int) {
    val alpha = (pixel ushr 24) / 255f
    rgb[cell * RGB] += (pixel shr 16 and 0xFF) / 255f * alpha
    rgb[cell * RGB + 1] += (pixel shr 8 and 0xFF) / 255f * alpha
    rgb[cell * RGB + 2] += (pixel and 0xFF) / 255f * alpha
}

/**
 * 原地做分离高斯，[data] 是 [side]×[side]、每像素 [channels] 个交错通道。核半径取 3σ。
 * [clampEdges] 为 true 时边外按最近的边缘像素算（底图铺满，不该在边上变暗）；false 时边外当 0（光晕四周透明）。
 */
internal fun gaussianBlur(data: FloatArray, side: Int, channels: Int, sigma: Float, clampEdges: Boolean) {
    val radius = ceil(sigma * 3f).toInt().coerceAtLeast(1)
    val kernel = FloatArray(radius * 2 + 1) { exp(-((it - radius) * (it - radius)) / (2f * sigma * sigma)) }
    val total = kernel.sum()
    for (i in kernel.indices) kernel[i] /= total
    val temp = FloatArray(data.size)
    blurPass(data, temp, side, channels, kernel, radius, clampEdges, horizontal = true)
    blurPass(temp, data, side, channels, kernel, radius, clampEdges, horizontal = false)
}

private fun blurPass(
    src: FloatArray,
    dst: FloatArray,
    side: Int,
    channels: Int,
    kernel: FloatArray,
    radius: Int,
    clampEdges: Boolean,
    horizontal: Boolean,
) {
    for (line in 0 until side) {
        for (pos in 0 until side) {
            val out = if (horizontal) (line * side + pos) * channels else (pos * side + line) * channels
            for (c in 0 until channels) dst[out + c] = 0f
            for (k in -radius..radius) {
                var at = pos + k
                if (at < 0 || at >= side) {
                    if (!clampEdges) continue
                    at = at.coerceIn(0, side - 1)
                }
                val weight = kernel[k + radius]
                val from = if (horizontal) (line * side + at) * channels else (at * side + line) * channels
                for (c in 0 until channels) dst[out + c] += src[from + c] * weight
            }
        }
    }
}

/**
 * 原地软压高光（交错 RGB，sRGB 0..1）：线性亮度超过 [HIGHLIGHT_KNEE] 的部分按指数软压，最高到 [HIGHLIGHT_CEILING]，
 * 三个线性分量按同一比例缩，色相和饱和度不变。暗底封面上的一盏灯、一行白字不再成为背景里最亮的一团。
 */
internal fun softenHighlights(rgb: FloatArray) {
    val span = HIGHLIGHT_CEILING - HIGHLIGHT_KNEE
    for (i in 0 until rgb.size / RGB) {
        val r = srgbToLinear(rgb[i * RGB])
        val g = srgbToLinear(rgb[i * RGB + 1])
        val b = srgbToLinear(rgb[i * RGB + 2])
        val y = LUMA_R * r + LUMA_G * g + LUMA_B * b
        if (y <= HIGHLIGHT_KNEE) continue
        val scale = (HIGHLIGHT_KNEE + span * (1f - exp(-(y - HIGHLIGHT_KNEE) / span))) / y
        rgb[i * RGB] = linearToSrgb(r * scale)
        rgb[i * RGB + 1] = linearToSrgb(g * scale)
        rgb[i * RGB + 2] = linearToSrgb(b * scale)
    }
}

/**
 * 光晕图：[HALO_PX] 见方、预乘的 RGBA。封面画在正中的圆里（直径占边长的 [HALO_IMAGE] / [HALO_SIDE]，即原型内缩 4% 再放大 1.12），
 * 软压高光、饱和度 [HALO_SATURATION]（同 ColorMatrix.setToSaturation），再按原型的 σ（封面边长的 30/280）模糊，圆外晕开到透明。
 */
internal fun haloTexture(argb: IntArray, size: Int): FloatArray {
    val circle = (HALO_PX * HALO_IMAGE / HALO_SIDE).roundToInt()
    val image = areaAverage(argb, size, circle)
    softenHighlights(image)
    val rgba = FloatArray(HALO_PX * HALO_PX * RGBA)
    val offset = (HALO_PX - circle) / 2
    val center = circle / 2f
    for (y in 0 until circle) {
        for (x in 0 until circle) {
            // 圆边按覆盖率抗锯齿
            val coverage = (center - hypot(x + 0.5f - center, y + 0.5f - center) + 0.5f).coerceIn(0f, 1f)
            if (coverage <= 0f) continue
            val src = (y * circle + x) * RGB
            val r = image[src]
            val g = image[src + 1]
            val b = image[src + 2]
            val luma = SAT_R * r + SAT_G * g + SAT_B * b
            val out = ((y + offset) * HALO_PX + x + offset) * RGBA
            rgba[out] = (luma + (r - luma) * HALO_SATURATION).coerceIn(0f, 1f) * coverage
            rgba[out + 1] = (luma + (g - luma) * HALO_SATURATION).coerceIn(0f, 1f) * coverage
            rgba[out + 2] = (luma + (b - luma) * HALO_SATURATION).coerceIn(0f, 1f) * coverage
            rgba[out + 3] = coverage
        }
    }
    gaussianBlur(rgba, HALO_PX, RGBA, HALO_PX / HALO_SIDE * HALO_SIGMA, clampEdges = false)
    return rgba
}

/** 底图上四团光各自所在区域（以 [FlowBlobs] 的起始中心为心、边长一半的方块）的平均色。 */
internal fun regionColors(rgb: FloatArray, side: Int): List<Color> = FlowBlobs.map { blob ->
    val x0 = ((blob.cx - REGION_HALF) * side).roundToInt().coerceIn(0, side - 1)
    val x1 = ((blob.cx + REGION_HALF) * side).roundToInt().coerceIn(x0 + 1, side)
    val y0 = ((blob.cy - REGION_HALF) * side).roundToInt().coerceIn(0, side - 1)
    val y1 = ((blob.cy + REGION_HALF) * side).roundToInt().coerceIn(y0 + 1, side)
    var r = 0f
    var g = 0f
    var b = 0f
    for (y in y0 until y1) {
        for (x in x0 until x1) {
            val i = (y * side + x) * RGB
            r += rgb[i]
            g += rgb[i + 1]
            b += rgb[i + 2]
        }
    }
    val n = ((x1 - x0) * (y1 - y0)).toFloat()
    Color(r / n, g / n, b / n)
}

/** 先用封面量化色 [picked]，取不满的用区域平均色 [regions]（明度上限低一些，灰封面不会冲出一团白雾）。 */
internal fun backdropBlobColors(picked: List<Color>, regions: List<Color>): List<Color> = List(FlowBlobs.size) { i ->
    picked.getOrNull(i)?.let { clampTone(it, MAX_BLOB_TONE) } ?: clampTone(regions[i], MAX_REGION_TONE)
}

/** 太暗的颜色在 Screen 下看不出，太亮会把歌词底色冲淡；明度夹到原型调过的区间，色相和彩度不动。 */
internal fun clampTone(color: Color, maxTone: Double = MAX_BLOB_TONE): Color {
    val hct = color.toHct()
    val tone = hct.tone.coerceIn(MIN_BLOB_TONE, maxTone)
    return if (tone == hct.tone) color else Hct.from(hct.hue, hct.chroma, tone).toColor()
}

private fun srgbToLinear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

private fun linearToSrgb(c: Float): Float {
    val v = c.coerceIn(0f, 1f)
    return if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f
}

private fun channel(value: Float): Int = (value.coerceIn(0f, 1f) * 255f + 0.5f).toInt()

private fun rgbBitmap(rgb: FloatArray, side: Int): ImageBitmap {
    val pixels = IntArray(side * side) { i ->
        (0xFF shl 24) or (channel(rgb[i * RGB]) shl 16) or (channel(rgb[i * RGB + 1]) shl 8) or channel(rgb[i * RGB + 2])
    }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** 预乘的 RGBA 转成 Bitmap 要的非预乘 ARGB。 */
private fun premultipliedBitmap(rgba: FloatArray, side: Int): ImageBitmap {
    val pixels = IntArray(side * side) { i ->
        val a = rgba[i * RGBA + 3]
        if (a < 0.5f / 255f) {
            0
        } else {
            (channel(a) shl 24) or (channel(rgba[i * RGBA] / a) shl 16) or
                (channel(rgba[i * RGBA + 1] / a) shl 8) or channel(rgba[i * RGBA + 2] / a)
        }
    }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888).asImageBitmap()
}

/** 取色、取样共用的软件位图边长。 */
internal const val COLOR_SAMPLE_PX = 128
internal const val SHEET_PX = 64
internal const val HALO_PX = 96

/** 光晕边长是封面的几倍；光晕图和 CoverStage 的光晕节点共用。 */
internal const val HALO_SIDE = 1.7f

/** 原型：封面内缩 4% 再放大 1.12。 */
private const val HALO_IMAGE = 0.92f * 1.12f

/** 原型是 CSS blur(30px)（标准差）对 280px 封面。 */
private const val HALO_SIGMA = 30f / 280f
private const val HALO_SATURATION = 1.4f
private const val SHEET_SIGMA = 0.05f
private const val HIGHLIGHT_KNEE = 0.30f
private const val HIGHLIGHT_CEILING = 0.50f
private const val REGION_HALF = 0.25f
private const val MIN_BLOB_TONE = 30.0
private const val MAX_BLOB_TONE = 72.0
private const val MAX_REGION_TONE = 56.0
private const val SAMPLE_CACHE = 16
private const val RGB = 3
private const val RGBA = 4
private const val LUMA_R = 0.2126f
private const val LUMA_G = 0.7152f
private const val LUMA_B = 0.0722f

// ColorMatrix.setToSaturation 用的亮度权重
private const val SAT_R = 0.213f
private const val SAT_G = 0.715f
private const val SAT_B = 0.072f
