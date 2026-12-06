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
// 2026-12-01 myMusic 改写：取自 AMLL core（@4d8e0270）的 packages/core/src/bg-render/palette/（index.ts、histogram.ts、auto.ts、
// kmeans.ts、octtree.ts、color-utilities.ts、types.ts）；上游这一目录又是移植自 Storyteller-Studios/Impressionist（MIT，
// AutoPaletteGenerator.cs、KMeansPaletteGenerator.cs、OctTreePaletteGenerator.cs、ColorUtilities.cs，K-Means 衍生自
// wieslawsoltes/PaletteGenerator（MIT），八叉树衍生自 bacowan/cSharpColourQuantization（Unlicense））。Isolation 与 Titanium 背景用它取四个主色。
// 照原样：直方图（全透明跳过、按首次出现的顺序）、mulberry32 + FNV 种子、K-Means（洗牌取初值 / K-Means++、空簇挪到最远色、
// 最多 250 轮）、八叉树（逐层合并、同数按样本数、再按 RGB 排序）、按互异色数与 LAB 分散度择优、主题色与明暗判定，
// 两种取向（accent / dominant）和三种算法（auto / kmeans / octtree）都搬了；浮点运算次序与 JS 的 double 一致，Node 跑出的金样本逐项对上。
// 改动：取色源不是原图，而是取色共用的 128px 软件位图（和 AmllMesh 同一个请求与缓存键）；按最长边 64 缩小用
// Bitmap.createScaledBitmap(filter = true)，即不带 mipmap 的双线性，对应上游 createImageBitmap 的 resizeQuality: "low"
// （上游从原尺寸缩，这里从 128px 缩，128 → 64 时双线性正好是 2×2 平均）；结果按“算法|封面地址”缓存 32 张（上游按图片地址缓存 32 张）。
package com.github.mytv.music.ui.player.stage.modes

import android.content.Context
import android.graphics.Bitmap
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.github.mytv.music.ui.theme.coverColorCacheKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** 取色算法（PaletteAlgorithm）。 */
internal enum class AmllPaletteAlgorithm { Auto, KMeans, OctTree }

/** 调色板的用途（PaletteIntent）：accent 取强调色、只留与主题色明暗一致的候选；dominant 要封面本身的颜色跨度，铺满全屏的背景用。 */
internal enum class AmllPaletteIntent { Accent, Dominant }

/** 直方图的一项（ColorCount）：颜色（RGB 时 0..255，LAB 时是 L/a/b 原值）和出现次数。 */
internal class AmllColorCount(val color: DoubleArray, var count: Int)

/** 主题色（ThemeColorResult）：RGB 0..255，L* ≤ 50 算偏暗。 */
internal class AmllThemeColor(val color: DoubleArray, val colorIsDark: Boolean)

/** 调色板（PaletteResult）：RGB 0..255，长度恒等于请求的数量。 */
internal class AmllPaletteResult(val palette: List<DoubleArray>, val paletteIsDark: Boolean, val themeColor: AmllThemeColor)

// ---- color-utilities.ts ----

internal fun amllRgbToXyz(rgb: DoubleArray): DoubleArray {
    val r = rgb[0] / 255
    val g = rgb[1] / 255
    val b = rgb[2] / 255
    return doubleArrayOf(
        r * 0.4124 + g * 0.3576 + b * 0.1805,
        r * 0.2126 + g * 0.7152 + b * 0.0722,
        r * 0.0193 + g * 0.1192 + b * 0.9505,
    )
}

internal fun amllXyzToRgb(xyz: DoubleArray): DoubleArray {
    val x = xyz[0]
    val y = xyz[1]
    val z = xyz[2]
    return doubleArrayOf(
        (x * 3.2406 - y * 1.5372 - z * 0.4986) * 255,
        (-x * 0.9689 + y * 1.8758 + z * 0.0415) * 255,
        (x * 0.0557 - y * 0.204 + z * 1.057) * 255,
    )
}

private const val D65_X = 0.95047
private const val D65_Y = 1.0
private const val D65_Z = 1.0883

private fun fxyz(t: Double): Double = if (t > 0.008856) Math.cbrt(t) else 7.787 * t + 16.0 / 116

internal fun amllXyzToLab(xyz: DoubleArray): DoubleArray = doubleArrayOf(
    116 * fxyz(xyz[1] / D65_Y) - 16,
    500 * (fxyz(xyz[0] / D65_X) - fxyz(xyz[1] / D65_Y)),
    200 * (fxyz(xyz[1] / D65_Y) - fxyz(xyz[2] / D65_Z)),
)

internal fun amllLabToXyz(lab: DoubleArray): DoubleArray {
    val delta = 6.0 / 29
    val fy = (lab[0] + 16) / 116
    val fx = fy + lab[1] / 500
    val fz = fy - lab[2] / 200
    return doubleArrayOf(
        if (fx > delta) D65_X * fx * fx * fx else (fx - 16.0 / 116) * 3 * delta * delta * D65_X,
        if (fy > delta) D65_Y * fy * fy * fy else (fy - 16.0 / 116) * 3 * delta * delta * D65_Y,
        if (fz > delta) D65_Z * fz * fz * fz else (fz - 16.0 / 116) * 3 * delta * delta * D65_Z,
    )
}

internal fun amllRgbToLab(rgb: DoubleArray): DoubleArray = amllXyzToLab(amllRgbToXyz(rgb))

internal fun amllLabToRgb(lab: DoubleArray): DoubleArray = amllXyzToRgb(amllLabToXyz(lab))

internal fun amllChannelToLinear(value: Double): Double =
    if (value <= 0.04045) value / 12.92 else Math.pow((value + 0.055) / 1.055, 2.4)

/** sRGB（0..1）→ OkLab。混色、颜色过渡都在这里做，取中点不会像 sRGB 那样发暗发浊。 */
internal fun amllSrgbToOkLab(red: Double, green: Double, blue: Double): DoubleArray {
    val lr = amllChannelToLinear(red)
    val lg = amllChannelToLinear(green)
    val lb = amllChannelToLinear(blue)
    val l = Math.cbrt(0.4122214708 * lr + 0.5363325363 * lg + 0.0514459929 * lb)
    val m = Math.cbrt(0.2119034982 * lr + 0.6806995451 * lg + 0.1073969566 * lb)
    val s = Math.cbrt(0.0883024619 * lr + 0.2817188376 * lg + 0.6299787005 * lb)
    return doubleArrayOf(
        0.2104542553 * l + 0.793617785 * m - 0.0040720468 * s,
        1.9779984951 * l - 2.428592205 * m + 0.4505937099 * s,
        0.0259040371 * l + 0.7827717662 * m - 0.808675766 * s,
    )
}

internal fun amllYToLStar(y: Double): Double =
    // CIE 标准写的是 0.008856 与 903.3，但 216/24389 和 24389/27 才是其本意
    if (y <= 216.0 / 24389) y * (24389.0 / 27) else Math.cbrt(y) * 116 - 16

private fun lStar(rgb: DoubleArray): Double {
    val y = 0.2126 * amllChannelToLinear(rgb[0] / 255) +
        0.7152 * amllChannelToLinear(rgb[1] / 255) +
        0.0722 * amllChannelToLinear(rgb[2] / 255)
    return amllYToLStar(y)
}

/** 取调色板时的“暗色候选”（L* ≤ 40），比主题色判定更严。 */
private fun paletteRgbLStarIsDark(rgb: DoubleArray): Boolean = lStar(rgb) <= 40

/** 取调色板时的“亮色候选”（L* ≥ 60）。 */
private fun paletteRgbLStarIsLight(rgb: DoubleArray): Boolean = lStar(rgb) >= 60

/** 主题色的明暗判定（L* ≤ 50）。 */
internal fun amllRgbLStarIsDark(rgb: DoubleArray): Boolean = lStar(rgb) <= 50

/** JS 比较函数返回差值，这里只要它的符号。 */
private fun sign(value: Double): Int = if (value < 0) -1 else if (value > 0) 1 else 0

private fun distanceSquared(a: DoubleArray, b: DoubleArray): Double {
    val dx = a[0] - b[0]
    val dy = a[1] - b[1]
    val dz = a[2] - b[2]
    return dx * dx + dy * dy + dz * dz
}

// ---- histogram.ts ----

/** 统计前缩到的最长边（DEFAULT_SAMPLE_SIZE）。 */
internal const val AMLL_PALETTE_SAMPLE_SIZE = 64

/** 按最长边缩到 [sampleSize]（不放大），返回采样宽高；JS 的 Math.round 与 Kotlin 的 roundToLong 对正数一致。 */
internal fun amllPaletteSampleSize(width: Int, height: Int, sampleSize: Int = AMLL_PALETTE_SAMPLE_SIZE): IntArray? {
    if (width <= 0 || height <= 0) return null
    val normalized = max(1, sampleSize)
    val scale = min(1.0, normalized.toDouble() / max(width, height))
    return intArrayOf(max(1, Math.round(width * scale).toInt()), max(1, Math.round(height * scale).toInt()))
}

/** countColors：ARGB 像素逐个计数，全透明跳过，按首次出现的顺序（JS Map 的插入顺序）排。 */
internal fun amllCountColors(argb: IntArray): List<AmllColorCount> {
    val index = HashMap<Int, Int>()
    val keys = ArrayList<Int>()
    val counts = ArrayList<Int>()
    for (pixel in argb) {
        if (pixel ushr 24 == 0) continue
        val key = pixel and 0xFFFFFF
        val at = index[key]
        if (at == null) {
            index[key] = keys.size
            keys += key
            counts += 1
        } else {
            counts[at] = counts[at] + 1
        }
    }
    return List(keys.size) { i ->
        val key = keys[i]
        AmllColorCount(doubleArrayOf(((key shr 16) and 0xFF).toDouble(), ((key shr 8) and 0xFF).toDouble(), (key and 0xFF).toDouble()), counts[i])
    }
}

// ---- kmeans.ts ----

/** mulberry32，返回 [0, 1)；按直方图内容播种，同一张封面每次得到同样的调色板。 */
internal class AmllPaletteRandom(seed: Int) {
    private var state = seed

    fun next(): Double {
        state += 0x6D2B79F5
        var t = state
        t = (t xor (t ushr 15)) * (t or 1)
        t = t xor (t + (t xor (t ushr 7)) * (t or 61))
        return ((t xor (t ushr 14)).toLong() and 0xFFFFFFFFL).toDouble() / 4294967296.0
    }
}

/** seedFromHistogram：FNV-1a 风格地把每项的 R、G、B、次数（各取低 16 位）揉进种子。 */
internal fun amllSeedFromHistogram(entries: List<AmllColorCount>): Int {
    var hash = 0x811C9DC5.toInt()
    for (entry in entries) {
        for (k in 0 until 4) {
            val value = if (k < 3) entry.color[k] else entry.count.toDouble()
            hash = hash xor (jsRound(value).toInt() and 0xFFFF)
            hash *= 0x01000193
        }
    }
    return hash
}

/** JS 的 Math.round：.5 一律往正无穷进。 */
private fun jsRound(value: Double): Double = floor(value + 0.5)

private fun isNotNearWhite(color: DoubleArray): Boolean = color[0] <= 250 || color[1] <= 250 || color[2] <= 250

private fun filterOrFallback(entries: List<AmllColorCount>, predicate: (AmllColorCount) -> Boolean): List<AmllColorCount> {
    val filtered = entries.filter(predicate)
    return filtered.ifEmpty { entries.toList() }
}

private fun clampRgb(color: DoubleArray): DoubleArray = DoubleArray(3) { min(255.0, max(0.0, color[it])) }

/** JS 模板字符串里 −0 和 0 写出来一样，合并时当同一个颜色。 */
private fun colorKey(color: DoubleArray): Triple<Double, Double, Double> =
    Triple(color[0] + 0.0, color[1] + 0.0, color[2] + 0.0)

/** groupColors：同色合并计数（C# 的 GroupBy），保持首次出现的顺序。 */
private fun groupColors(entries: List<AmllColorCount>): List<AmllColorCount> {
    val grouped = LinkedHashMap<Triple<Double, Double, Double>, AmllColorCount>()
    for (entry in entries) {
        val key = colorKey(entry.color)
        val existing = grouped[key]
        if (existing != null) existing.count += entry.count else grouped[key] = AmllColorCount(entry.color.copyOf(), entry.count)
    }
    return grouped.values.toList()
}

private fun toLabEntries(entries: List<AmllColorCount>): List<AmllColorCount> =
    entries.map { AmllColorCount(amllRgbToLab(it.color), it.count) }

private fun findNearestCenterIndex(color: DoubleArray, centers: List<DoubleArray>): Int {
    var nearest = 0
    var minDist = Double.POSITIVE_INFINITY
    for (i in centers.indices) {
        val dist = distanceSquared(color, centers[i])
        if (dist < minDist) {
            nearest = i
            minDist = dist
        }
    }
    return nearest
}

private fun findFarthestColor(entries: List<AmllColorCount>, centers: List<DoubleArray>): DoubleArray {
    var farthest = doubleArrayOf(0.0, 0.0, 0.0)
    var maxDistance = Double.NEGATIVE_INFINITY
    for (entry in entries) {
        var nearestDistance = Double.POSITIVE_INFINITY
        for (center in centers) {
            val dist = distanceSquared(entry.color, center)
            if (dist < nearestDistance) nearestDistance = dist
        }
        if (nearestDistance > maxDistance) {
            maxDistance = nearestDistance
            farthest = entry.color
        }
    }
    return farthest
}

private fun kMeansPlusPlusCenters(entries: List<AmllColorCount>, clusterCount: Int, random: AmllPaletteRandom): MutableList<DoubleArray> {
    val firstIndex = floor(random.next() * entries.size).toInt()
    val selected = hashSetOf(firstIndex)
    val centers = mutableListOf(entries[firstIndex].color)
    for (i in 1 until clusterCount) {
        var accumulated = 0.0
        val accDistances = DoubleArray(entries.size)
        for (vectorId in entries.indices) {
            val target = entries[vectorId].color
            var minDistanceSquared = distanceSquared(centers[0], target)
            for (clusterIdx in 1 until i) {
                val current = distanceSquared(centers[clusterIdx], target)
                if (current < minDistanceSquared) minDistanceSquared = current
            }
            accumulated += minDistanceSquared * entries[vectorId].count
            accDistances[vectorId] = accumulated
        }
        if (accumulated <= Math.ulp(1.0)) {
            val next = entries.indices.firstOrNull { it !in selected } ?: break
            selected += next
            centers += entries[next].color
            continue
        }
        val targetPoint = random.next() * accumulated
        for (vectorId in entries.indices) {
            if (vectorId !in selected && accDistances[vectorId] >= targetPoint) {
                selected += vectorId
                centers += entries[vectorId].color
                break
            }
        }
        if (centers.size == i) {
            val next = entries.indices.firstOrNull { it !in selected } ?: break
            selected += next
            centers += entries[next].color
        }
    }
    return centers
}

private fun kMeansCluster(entries: List<AmllColorCount>, numClusters: Int, useKMeansPP: Boolean, random: AmllPaletteRandom): List<DoubleArray> {
    val clusterCount = min(numClusters, entries.size)
    if (clusterCount <= 0) return emptyList()

    val centers: MutableList<DoubleArray>
    if (useKMeansPP) {
        centers = kMeansPlusPlusCenters(entries, clusterCount, random)
    } else {
        // 等价于 C# 的 OrderByDescending(_ => random.Next()).Take(clusterCount)
        val shuffled = entries.mapTo(ArrayList(entries.size)) { it.color }
        for (i in shuffled.size - 1 downTo 1) {
            val j = floor(random.next() * (i + 1)).toInt()
            val swap = shuffled[i]
            shuffled[i] = shuffled[j]
            shuffled[j] = swap
        }
        centers = ArrayList(shuffled.subList(0, clusterCount))
    }

    val assignments = IntArray(entries.size)
    var changed = true
    var iterations = 0
    while (changed && iterations < 250) {
        changed = false
        iterations++
        for (i in entries.indices) assignments[i] = findNearestCenterIndex(entries[i].color, centers)
        for (i in 0 until clusterCount) {
            var sumX = 0.0
            var sumY = 0.0
            var sumZ = 0.0
            var weight = 0.0
            for (e in entries.indices) {
                if (assignments[e] != i) continue
                val entry = entries[e]
                sumX += entry.color[0] * entry.count
                sumY += entry.color[1] * entry.count
                sumZ += entry.color[2] * entry.count
                weight += entry.count
            }
            if (weight == 0.0) {
                // 空簇：把中心挪到离现有中心最远的颜色上，下一轮重新分配
                centers[i] = findFarthestColor(entries, centers)
                changed = true
                continue
            }
            val newCenter = doubleArrayOf(sumX / weight, sumY / weight, sumZ / weight)
            val old = centers[i]
            if (newCenter[0] != old[0] || newCenter[1] != old[1] || newCenter[2] != old[2]) {
                centers[i] = newCenter
                changed = true
            }
        }
    }
    return centers
}

/** createThemeColor：K-Means 取一个中心当主题色。 */
internal fun amllCreateThemeColor(
    sourceColors: List<AmllColorCount>,
    ignoreWhite: Boolean = false,
    toLab: Boolean = false,
    random: AmllPaletteRandom = AmllPaletteRandom(amllSeedFromHistogram(sourceColors)),
): AmllThemeColor {
    var entries = sourceColors.toList()
    if (ignoreWhite && entries.size > 1) entries = filterOrFallback(entries) { isNotNearWhite(it.color) }
    if (toLab) entries = toLabEntries(entries)
    entries = groupColors(entries)
    val centers = kMeansCluster(entries, 1, false, random)
    val first = centers.firstOrNull() ?: doubleArrayOf(0.0, 0.0, 0.0)
    val color = clampRgb(if (toLab) amllLabToRgb(first) else first)
    return AmllThemeColor(color, amllRgbLStarIsDark(color))
}

/** createKMeansPalette。 */
internal fun amllCreateKMeansPalette(
    sourceColors: List<AmllColorCount>,
    clusterCount: Int,
    themeColor: AmllThemeColor,
    ignoreWhite: Boolean = false,
    toLab: Boolean = false,
    useKMeansPP: Boolean = false,
    intent: AmllPaletteIntent = AmllPaletteIntent.Accent,
    random: AmllPaletteRandom = AmllPaletteRandom(amllSeedFromHistogram(sourceColors)),
): AmllPaletteResult {
    var effectiveIgnoreWhite = ignoreWhite
    var effectiveUseKMeansPP = useKMeansPP
    if (sourceColors.size == 1) {
        effectiveIgnoreWhite = false
        effectiveUseKMeansPP = false
    }
    val colorIsDark = themeColor.colorIsDark
    var entries = filterOrFallback(sourceColors) { entry ->
        // 明暗过滤是强调色的取向，dominant 下只剩 ignoreWhite 那一层
        when {
            intent == AmllPaletteIntent.Dominant -> !effectiveIgnoreWhite || isNotNearWhite(entry.color)
            colorIsDark -> paletteRgbLStarIsDark(entry.color)
            !effectiveIgnoreWhite -> paletteRgbLStarIsLight(entry.color)
            else -> paletteRgbLStarIsLight(entry.color) && isNotNearWhite(entry.color)
        }
    }
    if (toLab) entries = toLabEntries(entries)
    entries = groupColors(entries)

    val centers = kMeansCluster(entries, clusterCount, effectiveUseKMeansPP, random)
    val dominant = centers.map { clampRgb(if (toLab) amllLabToRgb(it) else it) }
    // 颜色不够时只能重复填充，原实现也是这么处理的
    val palette = List(clusterCount) { i -> if (dominant.isNotEmpty()) dominant[i % dominant.size].copyOf() else doubleArrayOf(0.0, 0.0, 0.0) }
    return AmllPaletteResult(palette, colorIsDark, themeColor)
}

// ---- octtree.ts ----

private const val MAX_COLOR_DEPTH = 8

private class PaletteEntry(val color: DoubleArray, val sampleCount: Int)

private class OctreeNode(private val owner: OctreeQuantizer, val parentNode: OctreeNode?, val indexInParent: Int) {
    val children = arrayOfNulls<OctreeNode>(8)
    var childCount = 0
    var leafNodeCount = 0
    var sampleCount = 0
    private var redSum = 0.0
    private var greenSum = 0.0
    private var blueSum = 0.0

    private val averageColor: DoubleArray
        get() = if (sampleCount == 0) {
            doubleArrayOf(0.0, 0.0, 0.0)
        } else {
            doubleArrayOf(redSum / sampleCount, greenSum / sampleCount, blueSum / sampleCount)
        }

    fun addColor(red: Int, green: Int, blue: Int, depth: Int, count: Int) {
        sampleCount += count
        redSum += red.toDouble() * count
        greenSum += green.toDouble() * count
        blueSum += blue.toDouble() * count
        if (depth == MAX_COLOR_DEPTH) {
            if (leafNodeCount == 0) leafNodeCount = 1
            return
        }
        val bitShift = 7 - depth
        val childIndex = (((red shr bitShift) and 1) shl 2) or (((green shr bitShift) and 1) shl 1) or ((blue shr bitShift) and 1)
        var child = children[childIndex]
        if (child == null) {
            child = OctreeNode(owner, this, childIndex)
            children[childIndex] = child
            childCount++
            owner.registerNodeAtDepth(child, depth)
        }
        val previousLeafNodeCount = child.leafNodeCount
        child.addColor(red, green, blue, depth + 1, count)
        leafNodeCount += child.leafNodeCount - previousLeafNodeCount
    }

    fun collectPaletteColors(result: MutableList<PaletteEntry>) {
        if (leafNodeCount == 0) return
        if (childCount == 0) {
            result += PaletteEntry(averageColor, sampleCount)
            return
        }
        for (child in children) child?.collectPaletteColors(result)
    }

    fun mergeChildrenIntoThisNode() {
        if (childCount == 0 || leafNodeCount <= 1) return
        val previousLeafNodeCount = leafNodeCount
        children.fill(null)
        childCount = 0
        leafNodeCount = if (sampleCount > 0) 1 else 0
        val leafReduction = previousLeafNodeCount - leafNodeCount
        var parent = parentNode
        while (parent != null) {
            parent.leafNodeCount -= leafReduction
            parent = parent.parentNode
        }
    }

    /** 合并会把整棵子树摘掉，被摘掉的节点仍留在深度索引里，需要显式排除。 */
    fun isAttachedToRoot(): Boolean {
        var current = this
        while (true) {
            val parent = current.parentNode ?: return true
            if (parent.children[current.indexInParent] !== current) return false
            current = parent
        }
    }
}

private class OctreeQuantizer {
    private val rootNode = OctreeNode(this, null, -1)
    private val nodesByDepth = List(MAX_COLOR_DEPTH) { ArrayList<OctreeNode>() }

    fun registerNodeAtDepth(node: OctreeNode, depth: Int) {
        nodesByDepth[depth] += node
    }

    fun addColor(color: DoubleArray, count: Int) {
        if (count <= 0) return
        // JS 的 & 先按 ToInt32 截断
        rootNode.addColor(color[0].toInt() and 0xFF, color[1].toInt() and 0xFF, color[2].toInt() and 0xFF, 0, count)
    }

    fun getPalette(maxColorCount: Int): List<DoubleArray> {
        if (maxColorCount <= 0 || rootNode.leafNodeCount == 0) return emptyList()
        val colors = ArrayList<PaletteEntry>()
        rootNode.collectPaletteColors(colors)
        if (colors.size <= maxColorCount) return colors.map { it.color }
        // JS 的 sort 是稳定的，sortWith 也是
        colors.sortWith { left, right ->
            val bySampleCount = right.sampleCount - left.sampleCount
            when {
                bySampleCount != 0 -> bySampleCount
                left.color[0] != right.color[0] -> sign(left.color[0] - right.color[0])
                left.color[1] != right.color[1] -> sign(left.color[1] - right.color[1])
                else -> sign(left.color[2] - right.color[2])
            }
        }
        return colors.subList(0, min(maxColorCount, colors.size)).map { it.color }
    }

    fun reduceToColorCount(targetColorCount: Int) {
        if (targetColorCount <= 0) return
        var remaining = rootNode.leafNodeCount - targetColorCount
        if (remaining <= 0) return
        var depth = MAX_COLOR_DEPTH - 2
        while (depth >= 0 && remaining > 0) {
            val nodesAtDepth = nodesByDepth[depth]
            // 原地排序：后面 findBestMergeCandidate 也按排好的顺序找
            nodesAtDepth.sortWith { left, right ->
                val byLeafCount = left.leafNodeCount - right.leafNodeCount
                if (byLeafCount != 0) byLeafCount else left.sampleCount - right.sampleCount
            }
            var i = 0
            while (i < nodesAtDepth.size && remaining > 0) {
                val candidate = nodesAtDepth[i++]
                if (candidate.childCount == 0) continue
                val leafReduction = candidate.leafNodeCount - 1
                if (leafReduction <= 0) continue
                if (leafReduction > remaining) continue
                remaining -= leafReduction
                candidate.mergeChildrenIntoThisNode()
            }
            depth--
        }
        while (rootNode.leafNodeCount > targetColorCount) {
            val candidate = findBestMergeCandidate() ?: break
            candidate.mergeChildrenIntoThisNode()
        }
    }

    private fun findBestMergeCandidate(): OctreeNode? {
        var best: OctreeNode? = null
        var bestLeafReduction = Int.MAX_VALUE
        var bestSampleCount = Int.MAX_VALUE
        for (depth in MAX_COLOR_DEPTH - 2 downTo 0) {
            for (candidate in nodesByDepth[depth]) {
                if (!candidate.isAttachedToRoot()) continue
                if (candidate.childCount == 0) continue
                val leafReduction = candidate.leafNodeCount - 1
                if (leafReduction <= 0) continue
                if (leafReduction < bestLeafReduction || (leafReduction == bestLeafReduction && candidate.sampleCount < bestSampleCount)) {
                    best = candidate
                    bestLeafReduction = leafReduction
                    bestSampleCount = candidate.sampleCount
                }
            }
        }
        return best
    }
}

/** createOctTreePalette。 */
internal fun amllCreateOctTreePalette(
    sourceColors: List<AmllColorCount>,
    clusterCount: Int,
    themeColor: AmllThemeColor = amllCreateThemeColor(sourceColors, false, true),
    ignoreWhite: Boolean = false,
    intent: AmllPaletteIntent = AmllPaletteIntent.Accent,
): AmllPaletteResult {
    val quantizer = OctreeQuantizer()
    val effectiveIgnoreWhite = if (sourceColors.size == 1) false else ignoreWhite
    val filtered = sourceColors.filter { entry ->
        val c = entry.color
        when {
            effectiveIgnoreWhite && c[0] > 250 && c[1] > 250 && c[2] > 250 -> false
            // 明暗过滤是强调色的取向，dominant 下只剩上面的忽略纯白
            intent == AmllPaletteIntent.Dominant -> true
            themeColor.colorIsDark -> paletteRgbLStarIsDark(c)
            else -> paletteRgbLStarIsLight(c)
        }
    }
    val entries = filtered.ifEmpty { sourceColors }
    for (entry in entries) quantizer.addColor(entry.color, entry.count)
    quantizer.reduceToColorCount(clusterCount)
    val quantized = quantizer.getPalette(clusterCount)
    val palette = if (quantized.size < clusterCount) {
        List(clusterCount) { i -> if (quantized.isNotEmpty()) quantized[i % quantized.size].copyOf() else doubleArrayOf(0.0, 0.0, 0.0) }
    } else {
        quantized
    }
    return AmllPaletteResult(palette, themeColor.colorIsDark, themeColor)
}

// ---- auto.ts ----

/** 调色板在 LAB 空间里到自身质心的平均平方距离，衡量色彩分散程度。 */
private fun calculateSpatialDiversity(palette: List<DoubleArray>): Double {
    if (palette.isEmpty()) return 0.0
    val lab = palette.map(::amllRgbToLab)
    var cl = 0.0
    var ca = 0.0
    var cb = 0.0
    for (v in lab) {
        cl += v[0]
        ca += v[1]
        cb += v[2]
    }
    cl /= lab.size
    ca /= lab.size
    cb /= lab.size
    var sum = 0.0
    for (v in lab) {
        val dl = v[0] - cl
        val da = v[1] - ca
        val db = v[2] - cb
        sum += dl * dl + da * da + db * db
    }
    return sum / lab.size
}

/** 互不相同的颜色数（JS 里按 join(",") 去重）。 */
private fun countDistinctColors(palette: List<DoubleArray>): Int = palette.mapTo(HashSet()) { colorKey(it) }.size

/**
 * createAutoPalette：K-Means 与八叉树都跑一遍再择优。先比互异色数，同数时 dominant 或暗色取更分散的一支，
 * 亮色的 accent 取更聚拢的一支（八叉树 0 分散度直接判负）。两边共用一个随机源，主题色、K-Means 依次消耗。
 */
internal fun amllCreateAutoPalette(
    sourceColors: List<AmllColorCount>,
    clusterCount: Int,
    ignoreWhite: Boolean = false,
    toLab: Boolean = false,
    useKMeansPP: Boolean = false,
    intent: AmllPaletteIntent = AmllPaletteIntent.Accent,
): AmllPaletteResult {
    val random = AmllPaletteRandom(amllSeedFromHistogram(sourceColors))
    val themeColor = amllCreateThemeColor(sourceColors, ignoreWhite, toLab, random)
    val kmeans = amllCreateKMeansPalette(sourceColors, clusterCount, themeColor, ignoreWhite, toLab, useKMeansPP, intent, random)
    val octTree = amllCreateOctTreePalette(sourceColors, clusterCount, themeColor, ignoreWhite, intent)

    val kMeansDistinct = countDistinctColors(kmeans.palette)
    val octTreeDistinct = countDistinctColors(octTree.palette)
    if (kMeansDistinct != octTreeDistinct) return if (kMeansDistinct > octTreeDistinct) kmeans else octTree

    val kMeansDiversity = calculateSpatialDiversity(kmeans.palette)
    val octTreeDiversity = calculateSpatialDiversity(octTree.palette)
    if (intent == AmllPaletteIntent.Dominant || kmeans.paletteIsDark) {
        return if (kMeansDiversity >= octTreeDiversity) kmeans else octTree
    }
    return if (kMeansDiversity <= octTreeDiversity || octTreeDiversity == 0.0) kmeans else octTree
}

// ---- index.ts ----

/** createPaletteFromEntries：直方图 → [clusterCount] 个主色；空直方图给全黑。 */
internal fun amllPaletteFromEntries(
    entries: List<AmllColorCount>,
    clusterCount: Int,
    algorithm: AmllPaletteAlgorithm = AmllPaletteAlgorithm.Auto,
    intent: AmllPaletteIntent = AmllPaletteIntent.Accent,
    ignoreWhite: Boolean = false,
    toLab: Boolean = false,
    useKMeansPP: Boolean = false,
): AmllPaletteResult {
    val count = max(0, clusterCount)
    if (entries.isEmpty()) {
        return AmllPaletteResult(List(count) { doubleArrayOf(0.0, 0.0, 0.0) }, true, AmllThemeColor(doubleArrayOf(0.0, 0.0, 0.0), true))
    }
    return when (algorithm) {
        AmllPaletteAlgorithm.KMeans -> {
            val theme = amllCreateThemeColor(entries, ignoreWhite, toLab)
            amllCreateKMeansPalette(entries, count, theme, ignoreWhite, toLab, useKMeansPP, intent)
        }
        AmllPaletteAlgorithm.OctTree -> {
            val theme = amllCreateThemeColor(entries, ignoreWhite, true)
            amllCreateOctTreePalette(entries, count, theme, ignoreWhite, intent)
        }
        AmllPaletteAlgorithm.Auto -> amllCreateAutoPalette(entries, count, ignoreWhite, toLab, useKMeansPP, intent)
    }
}

/** 背景用的四个主色：上游 Isolation / Titanium 的 createPaletteFromImageAsync(source, 4, { algorithm, intent: "dominant" })。 */
internal const val AMLL_PALETTE_COLORS = 4

/** 位图缩到最长边 64（双线性、不带 mipmap）再统计直方图、取 [AMLL_PALETTE_COLORS] 个主色。 */
internal fun amllPaletteFromBitmap(source: Bitmap, algorithm: AmllPaletteAlgorithm): AmllPaletteResult {
    val size = amllPaletteSampleSize(source.width, source.height)
        ?: return amllPaletteFromEntries(emptyList(), AMLL_PALETTE_COLORS, algorithm, AmllPaletteIntent.Dominant)
    val w = size[0]
    val h = size[1]
    val small = if (w == source.width && h == source.height) source else Bitmap.createScaledBitmap(source, w, h, true)
    val argb = IntArray(w * h)
    small.getPixels(argb, 0, w, 0, 0, w, h)
    if (small !== source) small.recycle()
    return amllPaletteFromEntries(amllCountColors(argb), AMLL_PALETTE_COLORS, algorithm, AmllPaletteIntent.Dominant)
}

private const val PALETTE_CACHE_LIMIT = 32
private const val PALETTE_COVER_PX = 128

/** 最近用过的调色板（PALETTE_CACHE_LIMIT 张），换回上一首时不用重算。 */
private val paletteCache = object : LinkedHashMap<String, AmllPaletteResult>(16, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, AmllPaletteResult>?): Boolean = size > PALETTE_CACHE_LIMIT
}

/**
 * 取封面的四个主色（dominant）。和取色、网格背景共用 128px 的软件位图与缓存键；结果按“算法|地址”缓存。
 * 空地址或取图失败返回 null（上游取图失败时保持现有配色）。
 */
internal suspend fun loadAmllPalette(context: Context, url: String, algorithm: AmllPaletteAlgorithm = AmllPaletteAlgorithm.Auto): AmllPaletteResult? {
    if (url.isBlank()) return null
    val key = "${algorithm.name}|$url"
    synchronized(paletteCache) { paletteCache[key] }?.let { return it }
    val request = ImageRequest.Builder(context)
        .data(url)
        .size(PALETTE_COVER_PX)
        .allowHardware(false)
        .memoryCacheKey(coverColorCacheKey(url))
        .build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    val palette = withContext(Dispatchers.Default) {
        runCatching { amllPaletteFromBitmap(result.image.toBitmap(), algorithm) }.getOrNull()
    } ?: return null
    synchronized(paletteCache) { paletteCache[key] = palette }
    return palette
}
