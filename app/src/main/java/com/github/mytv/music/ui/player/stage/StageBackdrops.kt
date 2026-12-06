/*
 * Folia, https://github.com/chthollyphile/folia-major
 * Copyright (C) chthollyphile and the Folia contributors
 * Modified for myMusic on 2026-12-03 (Kotlin / Jetpack Compose rewrite).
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
// 2026-12-03 myMusic 改写：取自 Folia main（@a82d000d）的 src/components/visualizer/backgrounds/common/entry.tsx、
// FluidBackground.tsx、GeometricBackground.tsx 与 GeometricBackground.css。上游内置背景里挑了不晃的几样，给 Folia 歌词模组当宿主背景选：
// - 隐现（LatentBackground.kt）与它的第 0 帧（上游 staticMode）。
// - 通用背景的封面层（useCoverColorBg）：模糊封面 + 对角渐变 + 主题底色（common.opacity 0.75）叠成的雾化底截图，静止。
// - 通用背景的几何层：15 个圆、方、三角、十字缓慢漂移旋转，20 个颗粒往上飘，带暗角；形状按频段微微涨缩。
// 和上游不同的地方：
// - 上游的模糊封面靠 CSS blur(40px) 加 1.5 倍放大；这里用播放页已经算好的 64px 软件模糊小图（BackdropSample.sheet）铺满，
//   放大倍率照上游 1.5，所有 Android 版本画出来一样。
// - 几何层按 CSS 关键帧的数值在 Compose 里积分（漂移 ±15/30px、旋转 0…360°、粒子每分钟 ~100px 的上升）；
//   CSS 的 animation-delay 用“延迟结束前停在第 0 帧”（fill-mode backwards）的语义。上游没有主题图标，图标槽照常画图形本身。
//   阴影、暗角和渐变都用 Compose 画，不读逐像素。
// - 音频响应：上游把五段的 10..200 映射到 0.95..1.45 的涨缩，这里用舞台的 bass / (bass+mid)/2 / mid / treble 映射同样的区间。
// - 减少动画、暂停：上游几何层在 staticMode 下整个不画、暂停时冻结所有循环；这里减少动画画第 0 帧（图形停在延迟结束前的样子），
//   暂停时冻结时间。（没有图形的空屏在缩略图里看不出是什么背景，所以留一张静帧。）
package com.github.mytv.music.ui.player.stage

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.data.NomandBackdropPrefs
import com.github.mytv.music.data.StageBackdropStyle
import com.github.mytv.music.ui.components.LocalAppWindow
import com.materialkolor.hct.Hct
import com.materialkolor.ktx.toColor
import com.materialkolor.ktx.toHct
import com.github.mytv.music.ui.player.RhythmFeed
import com.github.mytv.music.ui.player.TvFrameGate
import com.github.mytv.music.ui.player.backdropSample
import com.github.mytv.music.ui.player.cachedBackdropSample
import com.github.mytv.music.ui.player.coverBlobColors
import com.github.mytv.music.ui.player.rememberSystemAnimationsOff
import com.github.mytv.music.ui.theme.LocalAppearance
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

/** 设置里的名字。 */
internal val StageBackdropStyle.backdropLabel: String
    get() = when (this) {
        StageBackdropStyle.Latent -> "隐现"
        StageBackdropStyle.LatentStill -> "隐现·静止"
        StageBackdropStyle.Cover -> "封面渐变"
        StageBackdropStyle.Nomand -> "漫游"
        StageBackdropStyle.Geometric -> "几何"
        StageBackdropStyle.Solid -> "纯色"
    }

/**
 * Folia 歌词模组铺在下面的背景。[animate] 为 false 时画静帧（缩略图、减少动画）：
 * 隐现画第 0 帧，几何画图形还没有开始漂移的样子。
 */
@Composable
internal fun FoliaBackdrop(
    style: StageBackdropStyle,
    cover: String,
    seed: String,
    playing: Boolean,
    modifier: Modifier = Modifier,
    animate: Boolean = true,
    nomand: NomandBackdropPrefs = NomandBackdropPrefs(),
) {
    when (style) {
        StageBackdropStyle.Latent -> LatentBackground(cover, playing, modifier, animate = animate)
        StageBackdropStyle.LatentStill -> LatentBackground(cover, playing, modifier, animate = false)
        StageBackdropStyle.Cover -> CoverFluidBackdrop(cover, modifier)
        StageBackdropStyle.Nomand -> NomandBackdrop(cover, nomand, modifier)
        StageBackdropStyle.Geometric -> GeometricBackdrop(seed, playing, modifier, animate = animate)
        StageBackdropStyle.Solid -> SolidBackdrop(cover, modifier)
    }
}

// ---------------------------------------------------------------- 纯色（取封面主色）

/** 纯色的明度（HCT tone）：够暗，白字看得清；再亮就要像浅色主题了。 */
private const val SOLID_TONE = 20.0

/** 封面颜色太艳时压一点彩度，避免整页晃眼。 */
private const val SOLID_MAX_CHROMA = 48.0

/** 纯色背景：封面里得分最高的那个颜色，保留色相、压到深色明度；没有封面色时用主题底色。 */
internal fun solidBackdropColor(dominant: Color?): Color {
    if (dominant == null || dominant.alpha <= 0f) return Color(LatentTuning.BACKGROUND)
    val hct = dominant.toHct()
    return Hct.from(hct.hue, min(hct.chroma, SOLID_MAX_CHROMA), SOLID_TONE).toColor()
}

@Composable
private fun SolidBackdrop(cover: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val target by produceState(Color(LatentTuning.BACKGROUND), cover) {
        value = solidBackdropColor(if (cover.isBlank()) null else coverBlobColors(context, cover).firstOrNull())
    }
    val color by animateColorAsState(target, tween(600), label = "solidBackdrop")
    Box(modifier.background(color))
}

// ---------------------------------------------------------------- 通用背景的封面层

/** 上游把 40px 的 CSS 模糊按屏宽放大，这里直接铺播放页算好的软件模糊小图，放大倍率照上游 1.5。 */
private const val COVER_ZOOM = 1.5f

/** 上游通用背景的底色不透明度（common.opacity 的默认 0.75）。 */
private const val COVER_BG_ALPHA = 0.75f

/** 对角渐变的两个颜色：Folia Midnight 的主色和次色。 */
private val CoverGradientPrimary = Color(LatentTuning.PRIMARY)
private val CoverGradientSecondary = Color(LatentTuning.SECONDARY)

/**
 * 通用背景的封面层：模糊封面铺满，对角方向上主色 → 透明 → 透明 → 次色的渐变按 overlay 混合 40% 叠上去，
 * 再盖 75% 的主题底色，最后是暗角。静止，换歌时整张换。
 */
@Composable
internal fun CoverFluidBackdrop(cover: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val sheet by produceState(cachedBackdropSample(cover)?.sheet, cover) {
        value = if (cover.isBlank()) null else backdropSample(context, cover)?.sheet
    }
    Box(
        modifier.drawBehind {
            drawRect(Color(LatentTuning.BACKGROUND))
            sheet?.let { image ->
                val scale = max(size.width / image.width, size.height / image.height) * COVER_ZOOM
                val dw = (image.width * scale).roundToInt()
                val dh = (image.height * scale).roundToInt()
                drawImage(
                    image = image,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(image.width, image.height),
                    dstOffset = IntOffset(((size.width - dw) / 2f).roundToInt(), ((size.height - dh) / 2f).roundToInt()),
                    dstSize = IntSize(dw, dh),
                    filterQuality = FilterQuality.Medium,
                )
            }
            // 上游在封面上面盖一层主题底色（useCoverColorBg 时 opacity 0.75）
            drawRect(Color(LatentTuning.BACKGROUND).copy(alpha = COVER_BG_ALPHA))
            // linear-gradient(to bottom right, primary, transparent, transparent, secondary)，overlay、40%
            drawRect(
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0f to CoverGradientPrimary.copy(alpha = 0.4f),
                        0.5f to CoverGradientPrimary.copy(alpha = 0f),
                        0.5f to CoverGradientSecondary.copy(alpha = 0f),
                        1f to CoverGradientSecondary.copy(alpha = 0.4f),
                    ),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                ),
                blendMode = BlendMode.Overlay,
            )
            drawVignette()
        },
    )
}

/** 上游的暗角：radial-gradient(circle, transparent 40%, rgba(0,0,0,.6) 100%)。 */
private fun DrawScope.drawVignette() {
    drawRect(
        brush = Brush.radialGradient(
            colorStops = arrayOf(
                0f to Color.Transparent,
                0.4f to Color.Transparent,
                1f to Color.Black.copy(alpha = 0.6f),
            ),
            center = Offset(size.width / 2f, size.height / 2f),
            radius = hypot(size.width, size.height) / 2f,
        ),
    )
}

// ---------------------------------------------------------------- 通用背景的几何层

internal enum class GeometricShapeKind { Circle, Square, Triangle, Cross }

/**
 * 一个图形：位置和大小照上游的 CSS 数值（% 和 CSS px，这里当 dp 用），[durationS]、[delayS] 是 CSS 动画的时长和延迟，
 * [opacity] 是图形本身的不透明度，[reverse] 是漂移方向，[filled] 是实心（否则圆和方是 1px 描边），[rotation] 是初始角度。
 */
internal class GeometricShapeSpec(
    val kind: GeometricShapeKind,
    val x: Float,
    val y: Float,
    val size: Float,
    val durationS: Float,
    val delayS: Float,
    val opacity: Float,
    val reverse: Boolean,
    val filled: Boolean,
    val rotation: Float,
)

/** 一个往上飘的颗粒。 */
internal class GeometricParticleSpec(
    val size: Float,
    val left: Float,
    val top: Float,
    val opacity: Float,
    val durationS: Float,
    val delayS: Float,
)

internal class GeometricBackdropSpec(val shapes: List<GeometricShapeSpec>, val particles: List<GeometricParticleSpec>)

/**
 * 上游 GeometricBackground 的抽签：15 个图形、20 个颗粒，数值区间照原样（原版用 Math.random，换歌重新抽；
 * 这里按歌曲种子，预览和舞台画的是同一份）。
 */
internal fun geometricBackdropSpec(seed: String): GeometricBackdropSpec {
    val random = Random(seed.hashCode())
    val kinds = GeometricShapeKind.entries
    val shapes = List(15) {
        GeometricShapeSpec(
            kind = kinds[random.nextInt(kinds.size)],
            x = random.nextFloat() * 100f,
            y = random.nextFloat() * 100f,
            size = 40f + random.nextFloat() * 100f,
            durationS = 30f + random.nextFloat() * 30f,
            delayS = random.nextFloat() * 5f,
            opacity = 0.11f + random.nextFloat() * 0.08f,
            reverse = random.nextFloat() > 0.5f,
            filled = random.nextFloat() < 0.3f,
            rotation = random.nextFloat() * 360f,
        )
    }
    val particles = List(20) {
        GeometricParticleSpec(
            size = random.nextFloat() * 4f + 1f,
            left = random.nextFloat() * 100f,
            top = random.nextFloat() * 100f,
            opacity = random.nextFloat() * 0.3f,
            durationS = 15f + random.nextFloat() * 20f,
            delayS = random.nextFloat() * 10f,
        )
    }
    return GeometricBackdropSpec(shapes, particles)
}

/** CSS 的 animation-delay + fill-mode backwards：还没到延迟时停在第 0 帧，之后按 [durationS] 循环。 */
internal fun animationProgress(elapsedS: Float, delayS: Float, durationS: Float): Float {
    val local = elapsedS - delayS
    if (local <= 0f || durationS <= 0f) return 0f
    return (local % durationS) / durationS
}

/** geometric-drift 的平移：0% → 50% → 100% 是 (−15·dir, 30·dir) → (15·dir, −30·dir) → 回到起点。 */
internal fun geometricDrift(p: Float, reverse: Boolean): Offset {
    val tri = if (p <= 0.5f) p * 2f else (1f - p) * 2f
    val dir = if (reverse) -1f else 1f
    return Offset((-15f + 30f * tri) * dir, (30f - 60f * tri) * dir)
}

/** geometric-rise 的不透明度：0% 和 100% 是 0，50% 是峰值。 */
internal fun geometricRiseOpacity(p: Float, peak: Float): Float = peak * (1f - kotlin.math.abs(p * 2f - 1f))

/**
 * 通用背景的几何层：主题底色上 15 个图形缓慢漂移旋转、20 个颗粒上升，四周一圈暗角。
 * 形状按频段涨缩（上游 10..200 → 0.95..1.45）。减少动画时画第 0 帧，暂停时冻结时间。
 */
@Composable
internal fun GeometricBackdrop(seed: String, playing: Boolean, modifier: Modifier = Modifier, animate: Boolean = true) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val tv = LocalAppWindow.current.isTv
    val animationsOff = LocalAppearance.current.reduceMotion || rememberSystemAnimationsOff()
    val still = !animate || animationsOff
    val spec = remember(seed) { geometricBackdropSpec(seed) }
    val analyzer = remember(context) { (context.applicationContext as? MyMusicApp)?.rhythmAnalyzer }
    val wantsAudio = analyzer != null && !still
    val audio = remember(wantsAudio) { if (wantsAudio) StageAudio() else null }
    val feed = remember(analyzer, audio) { if (analyzer != null && audio != null) StageAudioFeed(analyzer, audio) else null }
    analyzer?.let { if (wantsAudio) RhythmFeed(it, playing) }
    val paused by rememberUpdatedState(!playing)
    var elapsed by remember(seed) { mutableFloatStateOf(0f) }
    val tick = remember { mutableIntStateOf(0) }
    LaunchedEffect(seed, still, tv, feed) {
        tick.intValue++
        if (still) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                if (tv && !TvFrameGate.due(now)) return@withFrameNanos
                val dt = ((now - last) / 1e9f).coerceIn(0f, 0.1f)
                last = now
                if (paused) {
                    feed?.clear()
                } else {
                    elapsed += dt
                    feed?.advance(now, dt)
                }
                tick.intValue++
            }
        }
    }
    Box(
        modifier.drawBehind {
            tick.intValue
            drawRect(Color(LatentTuning.BACKGROUND))
            val bass = audio?.bass ?: 0f
            val mid = audio?.mid ?: 0f
            val treble = audio?.treble ?: 0f
            val lowMid = (bass + mid) * 0.5f
            for (shape in spec.shapes) {
                val p = animationProgress(elapsed, shape.delayS, shape.durationS)
                val drift = geometricDrift(p, shape.reverse)
                val scale = 0.95f + 0.5f * when (shape.kind) {
                    GeometricShapeKind.Circle -> bass
                    GeometricShapeKind.Square -> lowMid
                    GeometricShapeKind.Triangle -> mid
                    GeometricShapeKind.Cross -> treble
                }
                val sizePx = shape.size * density
                drawShape(
                    shape = shape,
                    center = Offset(
                        shape.x / 100f * this.size.width + sizePx / 2f + drift.x * density,
                        shape.y / 100f * this.size.height + sizePx / 2f + drift.y * density,
                    ),
                    sizePx = sizePx,
                    rotation = shape.rotation + 360f * p,
                    scale = scale,
                )
            }
            for (particle in spec.particles) {
                val p = animationProgress(elapsed, particle.delayS, particle.durationS)
                val alpha = geometricRiseOpacity(p, particle.opacity)
                if (alpha <= 0f) continue
                val sizePx = particle.size * density
                drawCircle(
                    color = Color(LatentTuning.ACCENT).copy(alpha = alpha),
                    radius = sizePx / 2f,
                    center = Offset(
                        particle.left / 100f * this.size.width,
                        particle.top / 100f * this.size.height - 100f * density * p,
                    ),
                )
            }
            drawVignette()
        },
    )
}

/** 一个图形：圆和方可以是 1dp 描边或实心，三角和十字总是实心（上游 clip-path 的样子）。 */
private fun DrawScope.drawShape(shape: GeometricShapeSpec, center: Offset, sizePx: Float, rotation: Float, scale: Float) {
    val color = Color(LatentTuning.SECONDARY).copy(alpha = shape.opacity)
    val stroke = Stroke(width = 1.dp.toPx())
    withTransform({
        translate(center.x, center.y)
        rotate(rotation)
        scale(scale, scale)
    }) {
        when (shape.kind) {
            GeometricShapeKind.Circle -> drawCircle(
                color = color,
                radius = sizePx / 2f,
                style = if (shape.filled) Fill else stroke,
            )
            GeometricShapeKind.Square -> drawRect(
                color = color,
                topLeft = Offset(-sizePx / 2f, -sizePx / 2f),
                size = Size(sizePx, sizePx),
                style = if (shape.filled) Fill else stroke,
            )
            GeometricShapeKind.Triangle -> {
                val path = Path().apply {
                    moveTo(0f, -sizePx / 2f)
                    lineTo(-sizePx / 2f, sizePx / 2f)
                    lineTo(sizePx / 2f, sizePx / 2f)
                    close()
                }
                drawPath(path, color)
            }
            GeometricShapeKind.Cross -> drawPath(CrossPath.scaled(sizePx), color)
        }
    }
}

/** 上游十字的 clip-path：12 个点的百分比，画的时候换换算成以图形中心为原点的坐标。 */
private object CrossPath {
    private val points = floatArrayOf(
        20f, 0f, 0f, 20f, 30f, 50f, 0f, 80f, 20f, 100f, 50f, 70f,
        80f, 100f, 100f, 80f, 70f, 50f, 100f, 20f, 80f, 0f, 50f, 30f,
    )

    fun scaled(sizePx: Float): Path {
        val path = Path()
        for (i in points.indices step 2) {
            val x = (points[i] / 100f - 0.5f) * sizePx
            val y = (points[i + 1] / 100f - 0.5f) * sizePx
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return path
    }
}

/** 舞台缩略图里的静帧：隐现与隐现静止都画第 0 帧，封面层和几何层原样画一次。 */
@Composable
internal fun FoliaBackdropStill(
    style: StageBackdropStyle,
    cover: String,
    seed: String,
    nomand: NomandBackdropPrefs = NomandBackdropPrefs(),
    modifier: Modifier = Modifier,
) {
    when (style) {
        StageBackdropStyle.Latent, StageBackdropStyle.LatentStill -> LatentStill(cover, modifier)
        else -> FoliaBackdrop(style, cover, seed, playing = false, modifier = modifier, animate = false, nomand = nomand)
    }
}
