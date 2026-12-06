/*
 * Copyright (C) 2026  Shubham Gorai
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */
// 2026-11-29 myMusic 改写：取自 Rush 7.5.3（@546e72f）的 component/HypnoticVisualizer.kt（流光的网格渐变）。
// 照原样：3×3 片、4×4 个顶点；内部顶点按正弦漂移，幅度 0.12（不到格距的一半，片不会翻过来）、一圈 60 秒，
// 频率都是一圈的整数倍，接上下一圈时不跳；边上的顶点只沿边滑、四角钉死；顶点色沿 12 色串按余弦波取样
// （相邻两色按 sRGB 插）；减少动画时停在相位 0.17；画在 1/4 分辨率再放大。
// 改动：原版的 MeshGradientPainter 只在 Android 14 起用，这里照 androidx 的同一套算法（Apache-2.0：MeshGradientConfig
// 按邻点推 Bezier 切线，BaseMeshGradientRenderer 的零扭转双三次 Bezier 片和 Oklab 里的 Catmull-Rom 取色）在 CPU 上算：
// 每片细分成约 4px 的小格，格点求位置和颜色，按三角形线性填进一张小图（长边最多 160px），所有 Android 版本都一样；
// 动画相位从 0.17 起步，刚进来、停在开头时和减少动画的静止帧是同一张。这个文件只有纯计算，不碰 android.*。
package com.github.mytv.music.ui.player.stage.modes

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.cbrt
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** [phase]（0..1 是一圈）时第 [row] 行第 [column] 列顶点的位置，归一化到 0..1。 */
internal fun rushMeshVertex(row: Int, column: Int, phase: Float): Offset {
    val fx = column / RUSH_MESH_COLUMNS.toFloat()
    val fy = row / RUSH_MESH_ROWS.toFloat()
    // 频率都是一圈的整数倍，接缝处正好对上；一圈只走一个周期，每帧的位移小，帧率低时也顺
    val driftX = sin((phase + fy * 1.5f + fx * 0.5f) * TAU) * RUSH_MESH_WOBBLE
    val driftY = sin((phase + fx * 1.7f - fy * 0.4f) * TAU) * RUSH_MESH_WOBBLE
    // 边上的顶点只沿边滑、四角不动，网格总是铺满
    return Offset(
        x = if (column == 0 || column == RUSH_MESH_COLUMNS) fx else fx + driftX,
        y = if (row == 0 || row == RUSH_MESH_ROWS) fy else fy + driftY,
    )
}

/** 同一顶点的颜色：在色串 [colors] 上按 fy·0.55 + fx·0.45 + 相位取样，先过一道余弦波。 */
internal fun rushMeshVertexColor(row: Int, column: Int, phase: Float, colors: List<Color>): Color {
    val fx = column / RUSH_MESH_COLUMNS.toFloat()
    val fy = row / RUSH_MESH_ROWS.toFloat()
    return rushMeshSample(colors, rushMeshWave(fy * 0.55f + fx * 0.45f + phase))
}

/** 把 [t] 映射成 0..1 的余弦波：一阶导连续，顶点色不会在折返处突然掉头（三角波会让网格里的色块一个个跳）。 */
internal fun rushMeshWave(t: Float): Float = (1f - cos(t * TAU)) / 2f

/** 色串上 [t]（0..1）处的颜色，相邻两色按 sRGB 线性插（Rush 的 sampleColor）。 */
internal fun rushMeshSample(colors: List<Color>, t: Float): Color {
    if (colors.size == 1) return colors[0]
    val scaled = t.coerceIn(0f, 1f) * (colors.size - 1)
    val index = floor(scaled).toInt().coerceAtMost(colors.size - 2)
    return rushLerp(colors[index], colors[index + 1], scaled - index)
}

/** 舞台动画时钟（秒）换成相位：60 秒一圈，从静止帧的 0.17 起步。 */
internal fun rushMeshPhase(seconds: Float): Float {
    val p = RUSH_MESH_STATIC_PHASE + seconds / RUSH_MESH_LOOP_S
    return p - floor(p)
}

/** 小图的尺寸：舞台的 1/4，长边最多 160px，最少 2×2。 */
internal fun rushMeshImageSize(width: Float, height: Float): IntSize {
    val longest = max(width, height)
    if (longest <= 0f) return IntSize(2, 2)
    val scale = min(1f / RUSH_MESH_DOWNSCALE, RUSH_MESH_MAX_PX / longest)
    // 减一点再进位：2400 × (160 / 2400) 的浮点误差不该多出一行
    fun side(v: Float) = ceil(v * scale - 0.01f).toInt().coerceIn(2, RUSH_MESH_MAX_PX.toInt())
    return IntSize(side(width), side(height))
}

/** Catmull-Rom 的四个权重写进 [out] 的 [at]..[at]+3：t = 0 全在第二个点，t = 1 全在第三个点。 */
internal fun rushCatmullRom(t: Float, out: FloatArray, at: Int = 0) {
    val t2 = t * t
    val t3 = t2 * t
    out[at] = 0.5f * (-t3 + 2f * t2 - t)
    out[at + 1] = 0.5f * (3f * t3 - 5f * t2 + 2f)
    out[at + 2] = 0.5f * (-3f * t3 + 4f * t2 + t)
    out[at + 3] = 0.5f * (t3 - t2)
}

/** 三次 Bernstein 基写进 [out] 的 [at]..[at]+3。 */
internal fun rushBernstein(t: Float, out: FloatArray, at: Int = 0) {
    val s = 1f - t
    out[at] = s * s * s
    out[at + 1] = 3f * t * s * s
    out[at + 2] = 3f * t * t * s
    out[at + 3] = t * t * t
}

/** sRGB（0..1）→ Oklab（L、a、b），写进 [out] 的 [at]..[at]+2。 */
internal fun rushSrgbToOklab(red: Float, green: Float, blue: Float, out: FloatArray, at: Int = 0) {
    val r = srgbToLinear(red)
    val g = srgbToLinear(green)
    val b = srgbToLinear(blue)
    val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
    val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
    val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
    out[at] = 0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s
    out[at + 1] = 1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s
    out[at + 2] = 0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s
}

/** Oklab → sRGB（夹到 0..1），写进 [out] 的 [at]..[at]+2。 */
internal fun rushOklabToSrgb(lightness: Float, a: Float, b: Float, out: FloatArray, at: Int = 0) {
    val l = lightness + 0.3963377774f * a + 0.2158037573f * b
    val m = lightness - 0.1055613458f * a - 0.0638541728f * b
    val s = lightness - 0.0894841775f * a - 1.2914855480f * b
    val l3 = l * l * l
    val m3 = m * m * m
    val s3 = s * s * s
    out[at] = linearToSrgb(4.0767416621f * l3 - 3.3077115913f * m3 + 0.2309699292f * s3)
    out[at + 1] = linearToSrgb(-1.2684380046f * l3 + 2.6097574011f * m3 - 0.3413193965f * s3)
    out[at + 2] = linearToSrgb(-0.0041960863f * l3 - 0.7034186147f * m3 + 1.7076147010f * s3)
}

private fun srgbToLinear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

private fun linearToSrgb(c: Float): Float {
    if (c <= 0f) return 0f
    val v = if (c <= 0.0031308f) c * 12.92f else 1.055f * c.pow(1f / 2.4f) - 0.055f
    return v.coerceIn(0f, 1f)
}

/**
 * 网格渐变的 CPU 渲染：16 个顶点 → 每片的 4×4 Bezier 控制点和 4×4 邻域色 → 细分格点的位置和颜色 → 三角形填色。
 * 缓冲区按尺寸复用，同样大小的图每帧不再分配。只在一个线程（主线程的绘制阶段）用。
 */
internal class RushMesh {
    private val posX = FloatArray(VERTS)
    private val posY = FloatArray(VERTS)
    private val lab = FloatArray(VERTS * 3)

    /** 每个顶点四个方向的 Bezier 切线（相对顶点、归一化坐标）：左、右、上、下，各 x、y。 */
    private val tangents = FloatArray(VERTS * 8)

    /** 每片 4×4 个控制点（归一化坐标，x、y 交替），行是 v、列是 u。 */
    private val control = FloatArray(PATCHES * 32)
    private val basisU = FloatArray(4)
    private val basisV = FloatArray(4)
    private val rgb = FloatArray(3)

    private var stepsX = 0
    private var stepsY = 0
    private var gridW = 0
    private var gridH = 0
    private var gx = FloatArray(0)
    private var gy = FloatArray(0)
    private var gr = FloatArray(0)
    private var gg = FloatArray(0)
    private var gb = FloatArray(0)
    private var colPatch = IntArray(0)
    private var colBern = FloatArray(0)
    private var colCr = FloatArray(0)
    private var rowPatch = IntArray(0)
    private var rowBern = FloatArray(0)
    private var rowCr = FloatArray(0)

    /** 按 [phase] 和色串 [colors] 摆好 16 个顶点、推切线、搭每片的控制点。 */
    fun prepare(phase: Float, colors: List<Color>) {
        for (row in 0..RUSH_MESH_ROWS) {
            for (column in 0..RUSH_MESH_COLUMNS) {
                val i = row * STRIDE + column
                val p = rushMeshVertex(row, column, phase)
                posX[i] = p.x
                posY[i] = p.y
                val c = rushMeshVertexColor(row, column, phase, colors)
                rushSrgbToOklab(c.red, c.green, c.blue, lab, i * 3)
            }
        }
        inferTangents()
        buildControlPoints()
    }

    /** 第 [patchRow] 行第 [patchColumn] 列那一片上 (u, v) 处的位置（归一化）。 */
    fun position(patchRow: Int, patchColumn: Int, u: Float, v: Float): Offset {
        rushBernstein(u, basisU)
        rushBernstein(v, basisV)
        return evalPosition(patchRow * RUSH_MESH_COLUMNS + patchColumn, basisU, 0, basisV, 0)
    }

    /** 同一处的颜色（sRGB）。 */
    fun color(patchRow: Int, patchColumn: Int, u: Float, v: Float): Color {
        rushCatmullRom(u, basisU)
        rushCatmullRom(v, basisV)
        evalColor(patchRow, patchColumn, basisU, 0, basisV, 0, rgb)
        return Color(rgb[0], rgb[1], rgb[2])
    }

    /**
     * 画进 [out]（[width] × [height]，ARGB，不透明）。[ground] 时先用中心那个格点的颜色铺底，
     * 浮点误差漏掉的个别像素也不会是空的。
     */
    fun render(phase: Float, colors: List<Color>, width: Int, height: Int, out: IntArray, ground: Boolean = true) {
        prepare(phase, colors)
        layoutGrid(width, height)
        if (ground) {
            val mid = (gridH / 2) * gridW + gridW / 2
            out.fill(argb(gr[mid], gg[mid], gb[mid]), 0, width * height)
        }
        for (gi in 0 until gridH - 1) {
            for (gj in 0 until gridW - 1) {
                val tl = gi * gridW + gj
                val tr = tl + 1
                val bl = tl + gridW
                val br = bl + 1
                fillTriangle(tl, tr, br, width, height, out)
                fillTriangle(tl, br, bl, width, height, out)
            }
        }
    }

    /** MeshGradientConfig.inferBezierControlPointsIfRequired：切线方向取两侧邻点的连线，长度是到那一侧邻点距离的 0.33。 */
    private fun inferTangents() {
        for (row in 0..RUSH_MESH_ROWS) {
            for (column in 0..RUSH_MESH_COLUMNS) {
                val i = row * STRIDE + column
                val left = if (column > 0) i - 1 else i
                val right = if (column < RUSH_MESH_COLUMNS) i + 1 else i
                var hx = posX[right] - posX[left]
                var hy = posY[right] - posY[left]
                val hLen = sqrt(hx * hx + hy * hy)
                if (hLen > 0f) {
                    hx = hx / hLen * TANGENT
                    hy = hy / hLen * TANGENT
                } else {
                    hx = 0f
                    hy = 0f
                }
                val dLeft = distance(left, i)
                val dRight = distance(right, i)
                val t = i * 8
                tangents[t] = -hx * dLeft
                tangents[t + 1] = -hy * dLeft
                tangents[t + 2] = hx * dRight
                tangents[t + 3] = hy * dRight

                val top = if (row > 0) i - STRIDE else i
                val bottom = if (row < RUSH_MESH_ROWS) i + STRIDE else i
                var vx = posX[bottom] - posX[top]
                var vy = posY[bottom] - posY[top]
                val vLen = sqrt(vx * vx + vy * vy)
                if (vLen > 0f) {
                    vx = vx / vLen * TANGENT
                    vy = vy / vLen * TANGENT
                } else {
                    vx = 0f
                    vy = 0f
                }
                val dTop = distance(top, i)
                val dBottom = distance(bottom, i)
                tangents[t + 4] = -vx * dTop
                tangents[t + 5] = -vy * dTop
                tangents[t + 6] = vx * dBottom
                tangents[t + 7] = vy * dBottom
            }
        }
    }

    /** BaseMeshGradientRenderer.buildControlPointMatrix：四角是顶点，四边按切线，内部四点取零扭转。 */
    private fun buildControlPoints() {
        for (pr in 0 until RUSH_MESH_ROWS) {
            for (pc in 0 until RUSH_MESH_COLUMNS) {
                val base = (pr * RUSH_MESH_COLUMNS + pc) * 32
                val tl = pr * STRIDE + pc
                val tr = tl + 1
                val bl = tl + STRIDE
                val br = bl + 1
                setControl(base, 0, 0, posX[tl], posY[tl])
                setControl(base, 0, 3, posX[tr], posY[tr])
                setControl(base, 3, 0, posX[bl], posY[bl])
                setControl(base, 3, 3, posX[br], posY[br])
                // 横边：左上往右、右上往左、左下往右、右下往左
                setControl(base, 0, 1, posX[tl] + tangents[tl * 8 + 2], posY[tl] + tangents[tl * 8 + 3])
                setControl(base, 0, 2, posX[tr] + tangents[tr * 8], posY[tr] + tangents[tr * 8 + 1])
                setControl(base, 3, 1, posX[bl] + tangents[bl * 8 + 2], posY[bl] + tangents[bl * 8 + 3])
                setControl(base, 3, 2, posX[br] + tangents[br * 8], posY[br] + tangents[br * 8 + 1])
                // 竖边：左上往下、左下往上、右上往下、右下往上
                setControl(base, 1, 0, posX[tl] + tangents[tl * 8 + 6], posY[tl] + tangents[tl * 8 + 7])
                setControl(base, 2, 0, posX[bl] + tangents[bl * 8 + 4], posY[bl] + tangents[bl * 8 + 5])
                setControl(base, 1, 3, posX[tr] + tangents[tr * 8 + 6], posY[tr] + tangents[tr * 8 + 7])
                setControl(base, 2, 3, posX[br] + tangents[br * 8 + 4], posY[br] + tangents[br * 8 + 5])
                // 内部：零扭转向量
                twist(base, 1, 1, 0, 1, 1, 0, 0, 0)
                twist(base, 1, 2, 0, 2, 1, 3, 0, 3)
                twist(base, 2, 1, 2, 0, 3, 1, 3, 0)
                twist(base, 2, 2, 2, 3, 3, 2, 3, 3)
            }
        }
    }

    private fun setControl(base: Int, r: Int, c: Int, x: Float, y: Float) {
        val i = base + (r * 4 + c) * 2
        control[i] = x
        control[i + 1] = y
    }

    /** 控制点 (r, c) = (r1, c1) + (r2, c2) − (r0, c0)。 */
    private fun twist(base: Int, r: Int, c: Int, r1: Int, c1: Int, r2: Int, c2: Int, r0: Int, c0: Int) {
        val a = base + (r1 * 4 + c1) * 2
        val b = base + (r2 * 4 + c2) * 2
        val o = base + (r0 * 4 + c0) * 2
        setControl(base, r, c, control[a] + control[b] - control[o], control[a + 1] + control[b + 1] - control[o + 1])
    }

    private fun distance(a: Int, b: Int): Float {
        val dx = posX[a] - posX[b]
        val dy = posY[a] - posY[b]
        return sqrt(dx * dx + dy * dy)
    }

    private fun evalPosition(patch: Int, bu: FloatArray, bui: Int, bv: FloatArray, bvi: Int): Offset {
        val base = patch * 32
        var x = 0f
        var y = 0f
        for (r in 0 until 4) {
            var rx = 0f
            var ry = 0f
            for (c in 0 until 4) {
                val w = bu[bui + c]
                val i = base + (r * 4 + c) * 2
                rx += w * control[i]
                ry += w * control[i + 1]
            }
            val w = bv[bvi + r]
            x += w * rx
            y += w * ry
        }
        return Offset(x, y)
    }

    /**
     * 这一片周围 4×4 个顶点（出界的按边上的算）在 Oklab 里做 Catmull-Rom：先沿 u 插每一行、夹到 Oklab 的范围，
     * 再沿 v 插，换回 sRGB 写进 [out]（androidx 的 computeCatmullRomSurfaceColors）。
     */
    private fun evalColor(pr: Int, pc: Int, cu: FloatArray, cui: Int, cv: FloatArray, cvi: Int, out: FloatArray) {
        var l = 0f
        var a = 0f
        var b = 0f
        for (r in 0 until 4) {
            val row = (pr - 1 + r).coerceIn(0, RUSH_MESH_ROWS)
            var rl = 0f
            var ra = 0f
            var rb = 0f
            for (c in 0 until 4) {
                val column = (pc - 1 + c).coerceIn(0, RUSH_MESH_COLUMNS)
                val i = (row * STRIDE + column) * 3
                val w = cu[cui + c]
                rl += w * lab[i]
                ra += w * lab[i + 1]
                rb += w * lab[i + 2]
            }
            val w = cv[cvi + r]
            l += w * rl.coerceIn(0f, 1f)
            a += w * ra.coerceIn(-0.5f, 0.5f)
            b += w * rb.coerceIn(-0.5f, 0.5f)
        }
        rushOklabToSrgb(l, a, b, out)
    }

    /** 每片细分成约 4px 的小格（每个方向 2–12 格），算出所有格点的像素位置和颜色（0..255）。 */
    private fun layoutGrid(width: Int, height: Int) {
        val sx = ceil(width / RUSH_MESH_COLUMNS.toFloat() / RUSH_MESH_CELL_PX).toInt().coerceIn(2, RUSH_MESH_MAX_STEPS)
        val sy = ceil(height / RUSH_MESH_ROWS.toFloat() / RUSH_MESH_CELL_PX).toInt().coerceIn(2, RUSH_MESH_MAX_STEPS)
        if (sx != stepsX || sy != stepsY) {
            stepsX = sx
            stepsY = sy
            gridW = RUSH_MESH_COLUMNS * sx + 1
            gridH = RUSH_MESH_ROWS * sy + 1
            val n = gridW * gridH
            gx = FloatArray(n)
            gy = FloatArray(n)
            gr = FloatArray(n)
            gg = FloatArray(n)
            gb = FloatArray(n)
            colPatch = IntArray(gridW)
            colBern = FloatArray(gridW * 4)
            colCr = FloatArray(gridW * 4)
            for (j in 0 until gridW) {
                val patch = min(j / sx, RUSH_MESH_COLUMNS - 1)
                val u = (j - patch * sx) / sx.toFloat()
                colPatch[j] = patch
                rushBernstein(u, colBern, j * 4)
                rushCatmullRom(u, colCr, j * 4)
            }
            rowPatch = IntArray(gridH)
            rowBern = FloatArray(gridH * 4)
            rowCr = FloatArray(gridH * 4)
            for (i in 0 until gridH) {
                val patch = min(i / sy, RUSH_MESH_ROWS - 1)
                val v = (i - patch * sy) / sy.toFloat()
                rowPatch[i] = patch
                rushBernstein(v, rowBern, i * 4)
                rushCatmullRom(v, rowCr, i * 4)
            }
        }
        for (i in 0 until gridH) {
            val pr = rowPatch[i]
            for (j in 0 until gridW) {
                val pc = colPatch[j]
                val k = i * gridW + j
                val p = evalPosition(pr * RUSH_MESH_COLUMNS + pc, colBern, j * 4, rowBern, i * 4)
                gx[k] = p.x * width
                gy[k] = p.y * height
                evalColor(pr, pc, colCr, j * 4, rowCr, i * 4, rgb)
                gr[k] = rgb[0] * 255f
                gg[k] = rgb[1] * 255f
                gb[k] = rgb[2] * 255f
            }
        }
    }

    /**
     * 像素中心落在三角形里（含边）的按重心坐标插颜色。重心坐标和颜色都是像素位置的线性函数：
     * 每行起点算一次，往右每个像素加一个常数。
     */
    private fun fillTriangle(a: Int, b: Int, c: Int, width: Int, height: Int, out: IntArray) {
        val ax = gx[a]
        val ay = gy[a]
        val bx = gx[b]
        val by = gy[b]
        val cx = gx[c]
        val cy = gy[c]
        val area = (bx - ax) * (cy - ay) - (cx - ax) * (by - ay)
        if (abs(area) < 1e-6f) return
        val inv = 1f / area
        val x0 = max(0, ceil(min(ax, min(bx, cx)) - 0.5f).toInt())
        val x1 = min(width - 1, floor(max(ax, max(bx, cx)) - 0.5f).toInt())
        val y0 = max(0, ceil(min(ay, min(by, cy)) - 0.5f).toInt())
        val y1 = min(height - 1, floor(max(ay, max(by, cy)) - 0.5f).toInt())
        if (x0 > x1 || y0 > y1) return
        val stepA = (by - cy) * inv
        val stepB = (cy - ay) * inv
        // 颜色写成 c + wa·(a − c) + wb·(b − c)
        val rc = gr[c]
        val gc = gg[c]
        val bc = gb[c]
        val ra = gr[a] - rc
        val ga = gg[a] - gc
        val ba = gb[a] - bc
        val rb = gr[b] - rc
        val gb2 = gg[b] - gc
        val bb = gb[b] - bc
        val px0 = x0 + 0.5f
        for (y in y0..y1) {
            val py = y + 0.5f
            var wa = ((bx - px0) * (cy - py) - (cx - px0) * (by - py)) * inv
            var wb = ((cx - px0) * (ay - py) - (ax - px0) * (cy - py)) * inv
            var index = y * width + x0
            for (x in x0..x1) {
                if (wa >= -EDGE && wb >= -EDGE && 1f - wa - wb >= -EDGE) {
                    out[index] = argb(rc + wa * ra + wb * rb, gc + wa * ga + wb * gb2, bc + wa * ba + wb * bb)
                }
                wa += stepA
                wb += stepB
                index++
            }
        }
    }

    private fun argb(r: Float, g: Float, b: Float): Int =
        (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)

    private fun channel(v: Float): Int = (v + 0.5f).toInt().coerceIn(0, 255)

    private companion object {
        const val STRIDE = RUSH_MESH_COLUMNS + 1
        const val VERTS = (RUSH_MESH_ROWS + 1) * STRIDE
        const val PATCHES = RUSH_MESH_ROWS * RUSH_MESH_COLUMNS

        /** androidx 推切线的系数。 */
        const val TANGENT = 0.33f

        /** 重心坐标的容差：两片共用的边上的像素两边都画，不留缝。 */
        const val EDGE = 1e-4f
    }
}

/** 网格竖向、横向的片数。 */
internal const val RUSH_MESH_ROWS = 3
internal const val RUSH_MESH_COLUMNS = 3

/** 顶点最多漂开画面的几分之几：不到格距的一半（1 / 3 / 2），相邻顶点不会交叉、片不会翻过来。 */
internal const val RUSH_MESH_WOBBLE = 0.12f

/** 一圈的秒数。 */
internal const val RUSH_MESH_LOOP_S = 60f

/** 不动画时的相位，静止的那一帧也好看。 */
internal const val RUSH_MESH_STATIC_PHASE = 0.17f

/** 小图是舞台的几分之一（Rush 的 DOWNSCALE）和长边上限。 */
internal const val RUSH_MESH_DOWNSCALE = 4f
internal const val RUSH_MESH_MAX_PX = 160f

/** 每秒最多重算几次。 */
internal const val RUSH_MESH_FPS = 30f

private const val RUSH_MESH_CELL_PX = 4f
private const val RUSH_MESH_MAX_STEPS = 12
private const val TAU = 6.2831855f
