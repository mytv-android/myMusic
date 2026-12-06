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
// 2026-12-01 myMusic 改写：AMLL core（@4d8e0270）的 bg-render/pixi-renderer.ts（PixiRenderer）做成 AMLL 歌词的「封面」背景；
// 它用到的 Pixi 7.4.3 BlurFilter / ColorMatrixFilter 和 pixi-filters 5.1.1 BulgePinchFilter 按源码照算。
// 照原样：封面拉成正方形贴四个精灵，边长是长边的 √2、0.8、0.5、0.25 倍，初始转角随机；一、三号顺时针，二、四号逆时针，
// 每秒 0.06 / 0.12 / 0.06 / 0.08 弧度（原版按“60 帧为 1”的 delta 记）。二号在 (宽, 高) / 2.5；三号沿对角线绕中心摆，
// 幅度宽 / 4、每秒 0.045 弧度；四号在中心右下宽 / 40 处、按原版写法只抖 ±1 点。黑底。
// 整层依次过：模糊 5、10、20×2、40×2、80×2（短边超过 768 再加 160×4，超过 1536 再加 320×4）→ 饱和 1.2 → 亮度 0.6 → 对比 0.3
// （Pixi 叠乘矩阵时把偏移除了 255，对比实际只剩 ×1.3）→ 模糊 5 → 两个凸起（半径 (宽 + 高) / 2、强度 1，圆心随机取
// 左下 + 右上或右下 + 左上）。换封面时新的一组 1 秒淡入、旧的同时 1 秒淡出，四个精灵各自按透明度叠（不是整组合成）。
// 每遍调色都按预乘存、截到 0..1（显存是 8 位）。没有封面时保持上一张（原版 setAlbum 传空直接返回）。
// 改动：全部在 CPU 上算。精灵画进长边 48 格的小图（每格 2×2 取样）；整串模糊各遍的五点核都落在 5dp 的整数倍上，
// 先在 5dp 网格上卷成一个核再分到格子上，一次做完（和逐遍做只差在边缘：都按最近的格子补边）；调色按格做；
// 凸起在两倍大的输出图上按坐标映射双线性取样，再双线性放大铺满。原版的尺寸单位是 CSS 像素，这里按 dp 算
// （同一块屏在浏览器里的 CSS 宽度就是 dp 宽度）。每秒最多算 30 次（PixiRenderer 自己的上限，react-full 调到 60）。
// 初始转角按封面地址取种子（同一张封面每次一样，同 AmllMesh.kt）；凸起圆心每个渲染器选一次（原版改尺寸时会重选）。
// 暂停时精灵不转、不走，换封面的淡入淡出照样走完（原版暂停时整个 ticker 停住）；减少动画时直接换、不转。
package com.github.mytv.music.ui.player.stage.modes

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.github.mytv.music.ui.player.FrameGate
import com.github.mytv.music.ui.player.TV_FRAME_INTERVAL_NS
import com.github.mytv.music.ui.player.TvFrameGate
import com.github.mytv.music.ui.player.stage.LyricStageContext
import com.github.mytv.music.ui.player.stage.StageRandom
import com.github.mytv.music.ui.player.stage.stableHash
import com.github.mytv.music.ui.theme.coverColorCacheKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** 处理好的封面：拉成 [size]×[size] 的预乘 RGBA（0..1），和原版把纹理贴到正方形精灵上一样。[seed] 定初始转角。 */
internal class AmllPixiTexture(val rgba: FloatArray, val size: Int, val seed: Long)

/** 一组四个精灵（原版的 TimedContainer）：转角、自己的流动时间（60 帧为 1）、透明度。 */
internal class AmllPixiGroup(val texture: AmllPixiTexture) {
    val rotation = StageRandom(texture.seed).let { random -> DoubleArray(SPRITES) { random.next() * 2.0 * PI } }
    var time = 0.0
    var alpha = 0.0
}

/** 一个精灵这一帧的摆放（dp）：中心、边长、转角。 */
internal class AmllPixiSprite(var x: Double = 0.0, var y: Double = 0.0, var side: Double = 0.0, var cos: Double = 1.0, var sin: Double = 0.0)

/**
 * 四个精灵在 [w]×[h]（dp）舞台上的位置和大小，照 onTick 里的写法（三、四号用的是更新后的时间）。结果写进 [out]。
 */
internal fun amllPixiPlace(group: AmllPixiGroup, w: Double, h: Double, out: Array<AmllPixiSprite>) {
    val maxSize = max(w, h)
    val t = group.time
    val wave3 = cos(t / 1000 * 0.75)
    val wave4 = cos(t * 0.006 * 0.75)
    out[0].set(w / 2, h / 2, maxSize * sqrt(2.0), group.rotation[0])
    out[1].set(w / 2.5, h / 2.5, maxSize * 0.8, group.rotation[1])
    out[2].set(w / 2 + w / 4 * wave3, h / 2 + w / 4 * wave3, maxSize * 0.5, group.rotation[2])
    out[3].set(w / 2 + w / 4 * 0.1 + wave4, h / 2 + w / 4 * 0.1 + wave4, maxSize * 0.25, group.rotation[3])
}

private fun AmllPixiSprite.set(x: Double, y: Double, side: Double, rotation: Double) {
    this.x = x
    this.y = y
    this.side = side
    cos = cos(rotation)
    sin = sin(rotation)
}

/** 原版的模糊串：(强度, 遍数)，短边按 dp 算。 */
internal fun amllPixiBlurChain(minBorderDp: Double): List<IntArray> = buildList {
    add(intArrayOf(5, 1))
    add(intArrayOf(10, 1))
    add(intArrayOf(20, 2))
    add(intArrayOf(40, 2))
    add(intArrayOf(80, 2))
    if (minBorderDp > 768) add(intArrayOf(160, 4))
    if (minBorderDp > 768 * 2) add(intArrayOf(320, 4))
}

/** 调色之后那一遍模糊 5。 */
internal val AMLL_PIXI_FINAL_BLUR: List<IntArray> = listOf(intArrayOf(5, 1))

/**
 * 一串 Pixi BlurFilter 合成的一维核，按 [cellDp] 宽的格子返回（中心在正中间）。
 * BlurFilterPass 每遍是五个点、间隔“强度 / 遍数”、权重 [PIXI_GAUSSIAN]；各遍的间隔都是 5dp 的整数倍，
 * 先在 5dp 网格上逐遍卷积（精确），再把每个网格点按线性插值分到相邻两格。
 */
internal fun amllPixiBlurKernel(blurs: List<IntArray>, cellDp: Double): FloatArray {
    var lattice = doubleArrayOf(1.0)
    var half = 0
    for ((strength, passes) in blurs) {
        require(strength % (passes * LATTICE_DP) == 0) { "blur $strength/$passes" }
        val step = strength / passes / LATTICE_DP
        repeat(passes) {
            val nextHalf = half + 2 * step
            val next = DoubleArray(nextHalf * 2 + 1)
            for (k in lattice.indices) {
                val weight = lattice[k]
                if (weight == 0.0) continue
                val at = k - half + nextHalf
                for (tap in -2..2) next[at + tap * step] += weight * PIXI_GAUSSIAN[tap + 2]
            }
            lattice = next
            half = nextHalf
        }
    }
    val radius = ceil(half * LATTICE_DP / cellDp).toInt() + 1
    val cells = DoubleArray(radius * 2 + 1)
    for (k in lattice.indices) {
        val weight = lattice[k]
        if (weight == 0.0) continue
        val position = (k - half) * LATTICE_DP / cellDp
        val lower = floor(position)
        val frac = position - lower
        val index = lower.toInt() + radius
        cells[index] += weight * (1 - frac)
        if (frac > 0) cells[index + 1] += weight * frac
    }
    // 两头权重可以忽略的格子去掉，剩下的归一
    var trim = 0
    while (trim < radius && cells[trim] < KERNEL_EPSILON && cells[cells.size - 1 - trim] < KERNEL_EPSILON) trim++
    val total = (trim until cells.size - trim).sumOf { cells[it] }
    return FloatArray(cells.size - trim * 2) { (cells[it + trim] / total).toFloat() }
}

/**
 * 三个 ColorMatrixFilter 依次作用在一个预乘像素（[px] 的 [i]..[i]+3）上：每个滤镜先去预乘、乘矩阵、再预乘，
 * 写回时截到 0..1（显存 8 位）。饱和 1.2 是 x = 1.8、y = −0.4 的矩阵，亮度 0.6 是对角 0.6，
 * 对比 0.3 是对角 1.3、偏移 −0.15 / 255（Pixi 叠乘时把偏移又除了 255）。
 */
internal fun amllPixiGrade(px: FloatArray, i: Int) {
    val a = px[i + 3]
    if (a <= 0f) {
        px[i] = 0f
        px[i + 1] = 0f
        px[i + 2] = 0f
        return
    }
    var r = px[i] / a
    var g = px[i + 1] / a
    var b = px[i + 2] / a
    val sr = SATURATE_X * r + SATURATE_Y * g + SATURATE_Y * b
    val sg = SATURATE_Y * r + SATURATE_X * g + SATURATE_Y * b
    val sb = SATURATE_Y * r + SATURATE_Y * g + SATURATE_X * b
    r = stored(sr, a)
    g = stored(sg, a)
    b = stored(sb, a)
    r = stored(r * BRIGHTNESS, a)
    g = stored(g * BRIGHTNESS, a)
    b = stored(b * BRIGHTNESS, a)
    px[i] = (r * CONTRAST + CONTRAST_OFFSET).times(a).coerceIn(0f, 1f)
    px[i + 1] = (g * CONTRAST + CONTRAST_OFFSET).times(a).coerceIn(0f, 1f)
    px[i + 2] = (b * CONTRAST + CONTRAST_OFFSET).times(a).coerceIn(0f, 1f)
}

/** 预乘后截到 0..1 存下，下一个滤镜再去预乘读回来。 */
private fun stored(value: Float, alpha: Float): Float = (value * alpha).coerceIn(0f, 1f) / alpha

/**
 * BulgePinchFilter（强度 1）的取样坐标：离圆心 ([cx], [cy]) 的距离 d 小于 [radius] 时，偏移乘
 * mix(1, smoothstep(0, r / d, d / r), 0.75)，即 0.25 + 0.75 × smoothstep(d² / r²)——圆心附近放大到 4 倍，边上不变。
 */
internal fun amllPixiBulge(x: Double, y: Double, cx: Double, cy: Double, radius: Double, out: DoubleArray) {
    val dx = x - cx
    val dy = y - cy
    val distance = sqrt(dx * dx + dy * dy)
    if (distance >= radius) {
        out[0] = x
        out[1] = y
        return
    }
    val t = (distance * distance / (radius * radius)).coerceIn(0.0, 1.0)
    val factor = 1 + (t * t * (3 - 2 * t) - 1) * BULGE_MIX
    out[0] = cx + dx * factor
    out[1] = cy + dy * factor
}

/**
 * Pixi 背景的状态和每帧计算。[advance] 推进淡入淡出、转角和流动时间，[render] 按舞台尺寸算出一张小图。
 * [bulgeFlip] 是原版 rebuildFilters 里那次 Math.random() > 0.5：true 时先左下后右上，false 时先右下后左上。
 */
internal class AmllPixiRenderer(private val bulgeFlip: Boolean) {
    /** 旧的在前；最后一个是当前这组（原版的 curContainer），其余是在淡出的（lastContainer）。 */
    private val groups = ArrayList<AmllPixiGroup>()
    private val sprites = Array(SPRITES) { AmllPixiSprite() }
    private val placed = ArrayList<Array<AmllPixiSprite>>()
    private val warp = DoubleArray(2)

    private var gridW = 0
    private var gridH = 0
    private var layoutW = Double.NaN
    private var layoutH = Double.NaN
    private var preX = FloatArray(0)
    private var preY = FloatArray(0)
    private var postX = FloatArray(0)
    private var postY = FloatArray(0)
    private var bufferA = FloatArray(0)
    private var bufferB = FloatArray(0)

    /** 输出图的尺寸（格子的两倍）。 */
    var outWidth = 0
        private set
    var outHeight = 0
        private set

    /** 换封面。null（没有封面、取不到）时保持现在这张。[immediate] 时直接到位、删掉旧的（减少动画）。 */
    fun setCover(texture: AmllPixiTexture?, immediate: Boolean) {
        if (texture == null) return
        val group = AmllPixiGroup(texture)
        if (immediate) {
            groups.clear()
            group.alpha = 1.0
        }
        groups += group
    }

    /** 淡入淡出都走完了，静止时不用再跑帧。 */
    val settled: Boolean
        get() = groups.size <= 1 && (groups.lastOrNull()?.alpha ?: 1.0) >= 1.0

    /** 还没有过封面：只有黑底。 */
    val empty: Boolean
        get() = groups.isEmpty()

    /** 当前这组（测试用）。 */
    internal val current: AmllPixiGroup?
        get() = groups.lastOrNull()

    /** 推进 [deltaMs]；[flowing] 时当前这组继续转、继续走（播放中、没有减少动画）。 */
    fun advance(deltaMs: Double, flowing: Boolean) {
        val delta = deltaMs * 60 / 1000
        val current = groups.lastOrNull() ?: return
        for (i in groups.size - 2 downTo 0) {
            val old = groups[i]
            old.alpha = max(0.0, old.alpha - delta / 60)
            if (old.alpha <= 0) groups.removeAt(i)
        }
        current.alpha = min(1.0, current.alpha + delta / 60)
        if (!flowing) return
        current.time += delta * FLOW_SPEED
        current.rotation[0] += delta / 1000 * FLOW_SPEED
        current.rotation[1] -= delta / 500 * FLOW_SPEED
        current.rotation[2] += delta / 1000 * FLOW_SPEED
        current.rotation[3] -= delta / 750 * FLOW_SPEED
    }

    /** 按 [widthDp]×[heightDp] 的舞台算一帧，写进 [out]（[outWidth]×[outHeight] 的不透明 ARGB，调用前先 [prepare]）。 */
    fun render(widthDp: Double, heightDp: Double, out: IntArray) {
        prepare(widthDp, heightDp)
        drawSprites(widthDp, heightDp, bufferA)
        blur(bufferA, bufferB, preX, preY)
        for (i in 0 until gridW * gridH) amllPixiGrade(bufferA, i * 4)
        blur(bufferA, bufferB, postX, postY)
        bulge(widthDp, heightDp, bufferA, out)
    }

    /** 尺寸变了才重算格子、核和缓冲。 */
    fun prepare(widthDp: Double, heightDp: Double) {
        if (widthDp == layoutW && heightDp == layoutH) return
        layoutW = widthDp
        layoutH = heightDp
        val cell = max(widthDp, heightDp) / GRID_LONG_EDGE
        gridW = (widthDp / cell).roundToInt().coerceAtLeast(1)
        gridH = (heightDp / cell).roundToInt().coerceAtLeast(1)
        val cellW = widthDp / gridW
        val cellH = heightDp / gridH
        val chain = amllPixiBlurChain(min(widthDp, heightDp))
        preX = amllPixiBlurKernel(chain, cellW)
        preY = amllPixiBlurKernel(chain, cellH)
        postX = amllPixiBlurKernel(AMLL_PIXI_FINAL_BLUR, cellW)
        postY = amllPixiBlurKernel(AMLL_PIXI_FINAL_BLUR, cellH)
        bufferA = FloatArray(gridW * gridH * 4)
        bufferB = FloatArray(bufferA.size)
        outWidth = gridW * OUTPUT_SCALE
        outHeight = gridH * OUTPUT_SCALE
    }

    /** 每格 2×2 取样，各组（旧的在下）各精灵依次按“源 × α + 底 × (1 − 源透明度 × α)”叠上去。 */
    private fun drawSprites(w: Double, h: Double, dst: FloatArray) {
        while (placed.size < groups.size) placed += Array(SPRITES) { AmllPixiSprite() }
        for ((g, group) in groups.withIndex()) amllPixiPlace(group, w, h, placed[g])
        val cellW = w / gridW
        val cellH = h / gridH
        val sample = FloatArray(4)
        val sum = FloatArray(4)
        for (j in 0 until gridH) {
            for (i in 0 until gridW) {
                sum.fill(0f)
                for (sy in 0 until SUPERSAMPLE) {
                    val y = (j + (sy + 0.5) / SUPERSAMPLE) * cellH
                    for (sx in 0 until SUPERSAMPLE) {
                        val x = (i + (sx + 0.5) / SUPERSAMPLE) * cellW
                        var r = 0f
                        var gr = 0f
                        var b = 0f
                        var a = 0f
                        for ((g, group) in groups.withIndex()) {
                            val alpha = group.alpha.toFloat()
                            if (alpha <= 0f) continue
                            for (sprite in placed[g]) {
                                if (!sampleSprite(group.texture, sprite, x, y, sample)) continue
                                val keep = 1f - sample[3] * alpha
                                r = sample[0] * alpha + r * keep
                                gr = sample[1] * alpha + gr * keep
                                b = sample[2] * alpha + b * keep
                                a = sample[3] * alpha + a * keep
                            }
                        }
                        sum[0] += r
                        sum[1] += gr
                        sum[2] += b
                        sum[3] += a
                    }
                }
                val at = (j * gridW + i) * 4
                for (c in 0 until 4) dst[at + c] = sum[c] / (SUPERSAMPLE * SUPERSAMPLE)
            }
        }
    }

    /** 分离卷积两遍，结果回到 [data]；边外按最近的格子算。 */
    private fun blur(data: FloatArray, temp: FloatArray, kernelX: FloatArray, kernelY: FloatArray) {
        convolve(data, temp, kernelX, horizontal = true)
        convolve(temp, data, kernelY, horizontal = false)
    }

    private fun convolve(src: FloatArray, dst: FloatArray, kernel: FloatArray, horizontal: Boolean) {
        val radius = kernel.size / 2
        val lines = if (horizontal) gridH else gridW
        val length = if (horizontal) gridW else gridH
        for (line in 0 until lines) {
            for (pos in 0 until length) {
                var r = 0f
                var g = 0f
                var b = 0f
                var a = 0f
                for (k in kernel.indices) {
                    val at = (pos + k - radius).coerceIn(0, length - 1)
                    val from = (if (horizontal) line * gridW + at else at * gridW + line) * 4
                    val weight = kernel[k]
                    r += src[from] * weight
                    g += src[from + 1] * weight
                    b += src[from + 2] * weight
                    a += src[from + 3] * weight
                }
                val to = (if (horizontal) line * gridW + pos else pos * gridW + line) * 4
                dst[to] = r
                dst[to + 1] = g
                dst[to + 2] = b
                dst[to + 3] = a
            }
        }
    }

    /** 两个凸起：先按第二个映射、再按第一个（滤镜按数组顺序作用），在格子上双线性取样，压在黑底上。 */
    private fun bulge(w: Double, h: Double, src: FloatArray, out: IntArray) {
        val radius = (w + h) / 2
        val firstX = (if (bulgeFlip) 0.25 else 0.75) * w
        val secondX = (if (bulgeFlip) 0.75 else 0.25) * w
        val cellW = w / gridW
        val cellH = h / gridH
        for (oy in 0 until outHeight) {
            val y = (oy + 0.5) * h / outHeight
            for (ox in 0 until outWidth) {
                val x = (ox + 0.5) * w / outWidth
                amllPixiBulge(x, y, secondX, 0.0, radius, warp)
                amllPixiBulge(warp[0], warp[1], firstX, h, radius, warp)
                val gx = (warp[0] / cellW - 0.5).coerceIn(0.0, gridW - 1.0)
                val gy = (warp[1] / cellH - 0.5).coerceIn(0.0, gridH - 1.0)
                val x0 = gx.toInt().coerceAtMost(gridW - 1)
                val y0 = gy.toInt().coerceAtMost(gridH - 1)
                val x1 = min(x0 + 1, gridW - 1)
                val y1 = min(y0 + 1, gridH - 1)
                val fx = (gx - x0).toFloat()
                val fy = (gy - y0).toFloat()
                var argb = 0xFF shl 24
                for (c in 0 until 3) {
                    val top = src[(y0 * gridW + x0) * 4 + c] * (1 - fx) + src[(y0 * gridW + x1) * 4 + c] * fx
                    val bottom = src[(y1 * gridW + x0) * 4 + c] * (1 - fx) + src[(y1 * gridW + x1) * 4 + c] * fx
                    val value = ((top * (1 - fy) + bottom * fy).coerceIn(0f, 1f) * 255f + 0.5f).toInt()
                    argb = argb or (value shl (16 - c * 8))
                }
                out[oy * outWidth + ox] = argb
            }
        }
    }
}

/**
 * 精灵在 ([x], [y]) 处的颜色（预乘，写进 [out]）；不在精灵上时返回 false。
 * Pixi 的转角在 y 向下的坐标里是顺时针；纹理按 LINEAR、边缘夹紧取样。
 */
private fun sampleSprite(texture: AmllPixiTexture, sprite: AmllPixiSprite, x: Double, y: Double, out: FloatArray): Boolean {
    val dx = x - sprite.x
    val dy = y - sprite.y
    val u = (sprite.cos * dx + sprite.sin * dy) / sprite.side + 0.5
    val v = (-sprite.sin * dx + sprite.cos * dy) / sprite.side + 0.5
    if (u < 0 || u > 1 || v < 0 || v > 1) return false
    val n = texture.size
    val tx = (u * n - 0.5).coerceIn(0.0, n - 1.0)
    val ty = (v * n - 0.5).coerceIn(0.0, n - 1.0)
    val x0 = tx.toInt().coerceAtMost(n - 1)
    val y0 = ty.toInt().coerceAtMost(n - 1)
    val x1 = min(x0 + 1, n - 1)
    val y1 = min(y0 + 1, n - 1)
    val fx = (tx - x0).toFloat()
    val fy = (ty - y0).toFloat()
    val px = texture.rgba
    for (c in 0 until 4) {
        val top = px[(y0 * n + x0) * 4 + c] * (1 - fx) + px[(y0 * n + x1) * 4 + c] * fx
        val bottom = px[(y1 * n + x0) * 4 + c] * (1 - fx) + px[(y1 * n + x1) * 4 + c] * fx
        out[c] = top * (1 - fy) + bottom * fy
    }
    return true
}

/** 取封面（和取色共用的 128px 软件位图）、拉成 [PIXI_TEXTURE_PX] 见方的预乘纹理；取不到时返回 null。 */
internal suspend fun loadAmllPixiTexture(context: Context, url: String): AmllPixiTexture? {
    if (url.isBlank()) return null
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(PIXI_COVER_SAMPLE_PX)
        .allowHardware(false)
        .memoryCacheKey(coverColorCacheKey(url))
        .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    return withContext(Dispatchers.Default) {
        runCatching {
            val source = result.image.toBitmap()
            val small = Bitmap.createScaledBitmap(source, PIXI_TEXTURE_PX, PIXI_TEXTURE_PX, true)
            val argb = IntArray(PIXI_TEXTURE_PX * PIXI_TEXTURE_PX)
            small.getPixels(argb, 0, PIXI_TEXTURE_PX, 0, 0, PIXI_TEXTURE_PX, PIXI_TEXTURE_PX)
            if (small !== source) small.recycle()
            val rgba = FloatArray(argb.size * 4)
            for (k in argb.indices) {
                val c = argb[k]
                val a = (c ushr 24) / 255f
                rgba[k * 4] = (c shr 16 and 0xFF) / 255f * a
                rgba[k * 4 + 1] = (c shr 8 and 0xFF) / 255f * a
                rgba[k * 4 + 2] = (c and 0xFF) / 255f * a
                rgba[k * 4 + 3] = a
            }
            AmllPixiTexture(rgba, PIXI_TEXTURE_PX, stableHash(url))
        }.getOrNull()
    }
}

/**
 * 「封面」背景：黑底上四块转动的封面，整层重度模糊、调暗、两处凸起。换封面时新的一组 1 秒淡入。
 * 帧循环只在播放中（或淡入淡出没走完）时跑，每秒最多 30 帧；每帧在 CPU 上算一张小图再放大铺满。
 */
@Composable
internal fun AmllPixiBackground(ctx: LyricStageContext, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val renderer = remember { AmllPixiRenderer(bulgeFlip = Random.nextDouble() > 0.5) }
    val canvas = remember(renderer) { AmllPixiCanvas(renderer) }
    val gate = remember { FrameGate(TV_FRAME_INTERVAL_NS) }
    val tick = remember { mutableIntStateOf(0) }
    val generation = remember { mutableIntStateOf(0) }
    val reduceMotion = ctx.display.reduceMotion
    val tv = ctx.display.tv
    val cover = ctx.song.cover
    val reduce by rememberUpdatedState(reduceMotion)
    LaunchedEffect(cover) {
        val texture = loadAmllPixiTexture(context, cover)
        renderer.setCover(texture, immediate = reduce)
        generation.intValue++
        tick.intValue++
    }
    val flowing = !ctx.paused.value && !reduceMotion
    LaunchedEffect(renderer, flowing, tv, generation.intValue) {
        if ((!flowing && renderer.settled) || renderer.empty) return@LaunchedEffect
        val frameGate = if (tv) TvFrameGate else gate
        var last = withFrameNanos { it }
        while (true) {
            val done = withFrameNanos { now ->
                if (!frameGate.due(now)) return@withFrameNanos false
                val deltaMs = ((now - last) / 1e6).coerceIn(0.0, 100.0)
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
                val frame = tick.intValue
                with(canvas) { drawPixi(frame) }
            },
    )
}

/** 把渲染器的输出放进两张轮流写的位图（渲染线程还在画上一帧的那张时不会被改到），双线性放大铺满。 */
private class AmllPixiCanvas(private val renderer: AmllPixiRenderer) {
    private val bitmaps = arrayOfNulls<Bitmap>(2)
    private val images = arrayOfNulls<ImageBitmap>(2)
    private var front = -1
    private var pixels = IntArray(0)
    private var drawnFrame = -1
    private var drawnW = 0f
    private var drawnH = 0f

    fun DrawScope.drawPixi(frame: Int) {
        drawRect(Color.Black)
        if (renderer.empty || size.width < 1f || size.height < 1f) return
        if (frame != drawnFrame || size.width != drawnW || size.height != drawnH || front < 0) {
            val w = (size.width / density).toDouble()
            val h = (size.height / density).toDouble()
            renderer.prepare(w, h)
            val ow = renderer.outWidth
            val oh = renderer.outHeight
            if (pixels.size != ow * oh) pixels = IntArray(ow * oh)
            renderer.render(w, h, pixels)
            val next = if (front == 0) 1 else 0
            val target = bitmaps[next]?.takeIf { it.width == ow && it.height == oh }
                ?: Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).also {
                    it.setHasAlpha(false)
                    bitmaps[next] = it
                    images[next] = it.asImageBitmap()
                }
            target.setPixels(pixels, 0, ow, 0, 0, ow, oh)
            front = next
            drawnFrame = frame
            drawnW = size.width
            drawnH = size.height
        }
        val image = images[front] ?: return
        drawImage(
            image,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(image.width, image.height),
            dstSize = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt()),
            filterQuality = FilterQuality.Low,
        )
    }
}

/** Pixi BlurFilterPass 的五点高斯权重（kernelSize 5）。 */
private val PIXI_GAUSSIAN = doubleArrayOf(0.153388, 0.221461, 0.250301, 0.221461, 0.153388)

private const val SPRITES = 4
private const val FLOW_SPEED = 1.0
private const val LATTICE_DP = 5
private const val KERNEL_EPSILON = 1e-5
private const val GRID_LONG_EDGE = 48
private const val SUPERSAMPLE = 2
private const val OUTPUT_SCALE = 2
private const val PIXI_TEXTURE_PX = 64
private const val PIXI_COVER_SAMPLE_PX = 128

/** saturate(1.2)：x = 1 + 2 × 1.2 / 3，y = −(x − 1) / 2。 */
private const val SATURATE_X = 1.8f
private const val SATURATE_Y = -0.4f
private const val BRIGHTNESS = 0.6f
private const val CONTRAST = 1.3f
private const val CONTRAST_OFFSET = -0.15f / 255f

/** strength × 0.75。 */
private const val BULGE_MIX = 0.75
