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
// 2026-11-09 myMusic 改写：取自 Rush 7.2.1 的 Util.kt（ApplyLyricsBackground）、HypnoticVisualizer、CurveVisualizer、
// WaveVisualizer、GradientVisualizer。两个 AGSL 着色器和三种律动的画法、弹簧刚度照原样；改动：律动输入从系统 Visualizer
// 的波形字节换成舞台的低 / 中 / 高频（0..1，按交互稿换算到原来的 0..128 刻度），不需要录音权限；
// RuntimeShader 只建一次、每帧只更新 uniform（原版每次重组都新建）；弹簧在绘制阶段按舞台时钟积分，减少动画时背景停住。
// 2026-11-18 myMusic 改动：流光着色器开放给歌词分享的「流光」卡画静止帧（drawRushHypnoticStill），对应 Rush 分享卡的 animated = false。
// 2026-11-29 myMusic 改动：跟到 Rush 7.5.3（@546e72f）：流光从 AGSL 着色器换成 3×3 网格渐变（RushMesh.kt），在 CPU 上算进
// 长边最多 160px 的小图再放大，所有 Android 版本都画（原版要 Android 14，不再退回上下渐变）；每秒最多重算 30 次，
// 暂停时不算，减少动画时停在相位 0.17；分享卡的静止帧同一套。上面“两个 AGSL 着色器”现在只剩条纹那个。
package com.mytv.mymusic.ui.player.stage.modes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import com.mytv.mymusic.ui.player.stage.LyricStageContext
import com.mytv.mymusic.ui.player.stage.StageAudio
import com.mytv.mymusic.ui.player.stage.StageClock
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 背景用到的颜色，都是带过渡的状态，只在绘制阶段读。 */
internal class RushBackgroundColors(
    val background: State<Color>,
    val wave: State<Color>,
    val hypnoticLight: State<Color>,
    val hypnoticDark: State<Color>,
)

/** 按设置画背景：纯色、封面（模糊后盖 50% 底色）、流光，或三种律动之一。 */
@Composable
internal fun RushBackground(ctx: LyricStageContext, look: RushLook, colors: RushBackgroundColors, modifier: Modifier) {
    when (look.background) {
        RUSH_BG_COVER -> RushCoverBackground(ctx.song.cover, colors.background, modifier)
        RUSH_BG_HYPNOTIC -> RushHypnoticBackground(ctx.clock, ctx.display.reduceMotion, colors, modifier)
        RUSH_BG_RHYTHM -> when (look.rhythm) {
            RUSH_RHYTHM_GRADIENT -> RushGradientBackground(ctx.clock, ctx.audio, colors, modifier)
            RUSH_RHYTHM_CURVE -> RushCurveBackground(ctx.clock, ctx.audio, colors, modifier)
            else -> RushWaveBackground(ctx.clock, ctx.audio, colors, modifier)
        }
        else -> Spacer(modifier.drawBehind { drawRect(colors.background.value) })
    }
}

/**
 * 封面：24px 小图铺满后模糊 80dp（Android 12 起；更早的版本只靠小图放大的柔化），上面盖一层 50% 的底色，歌词才看得清。
 */
@Composable
private fun RushCoverBackground(url: String, background: State<Color>, modifier: Modifier) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, url) { value = loadRushCover(context, url) }
    Box(modifier.drawBehind { drawRect(background.value) }) {
        image?.let { art ->
            Spacer(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (Build.VERSION.SDK_INT >= 31) {
                            val radius = RUSH_COVER_BLUR.toPx()
                            renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
                        }
                        clip = true
                    }
                    .drawBehind {
                        // 居中裁成铺满
                        val scale = maxOf(size.width / art.width, size.height / art.height)
                        val srcW = (size.width / scale).coerceAtMost(art.width.toFloat())
                        val srcH = (size.height / scale).coerceAtMost(art.height.toFloat())
                        drawImage(
                            art,
                            srcOffset = IntOffset(((art.width - srcW) / 2f).roundToInt(), ((art.height - srcH) / 2f).roundToInt()),
                            srcSize = IntSize(srcW.roundToInt().coerceAtLeast(1), srcH.roundToInt().coerceAtLeast(1)),
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            filterQuality = FilterQuality.High,
                        )
                    },
            )
        }
        Spacer(Modifier.fillMaxSize().drawBehind { drawRect(background.value.copy(alpha = 0.5f)) })
    }
}


private suspend fun loadRushCover(context: Context, url: String): ImageBitmap? {
    if (url.isBlank()) return null
    // 单独的缓存键：和大封面共用地址做键时，24px 的小图会顶掉内存里的大封面，每次切歌大封面都得重新解码
    val request = ImageRequest.Builder(context).data(url).size(RUSH_COVER_PX).memoryCacheKey("$url#backdrop").build()
    val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
    return result.image.toBitmap().asImageBitmap()
}

private const val RUSH_COVER_PX = 24
/**
 * 流光：Rush 7.5.3 的网格渐变（顶点漂移、颜色沿 12 色串流动，见 RushMesh.kt），所有 Android 版本都一样。
 * 舞台时钟按 1/30 秒分档，跨档才重画这一层、重算网格；暂停时时钟不走，什么都不算；减少动画时停在相位 0.17。
 */
@Composable
private fun RushHypnoticBackground(clock: StageClock, reduceMotion: Boolean, colors: RushBackgroundColors, modifier: Modifier) {
    val mesh = remember { RushMeshCanvas() }
    val tick = remember(clock, reduceMotion) {
        if (reduceMotion) null else derivedStateOf { (clock.seconds * RUSH_MESH_FPS).toLong() }
    }
    Spacer(
        modifier.drawBehind {
            val phase = if (tick == null) RUSH_MESH_STATIC_PHASE else rushMeshPhase(tick.value / RUSH_MESH_FPS)
            with(mesh) { drawMesh(phase, colors.hypnoticLight.value, colors.hypnoticDark.value) }
        },
    )
}

/**
 * 流光的静止帧（相位 0.17，Rush 分享卡的 animated = false）：歌词分享的「流光」卡用，导出结果确定。
 * [cache] 是调用方记住的 [RushMeshCanvas]（分享卡还按旧名 [RushHypnoticShader] 建，没建时传 null，这里临时建一个）。
 * [colors] 是浅 → 深的渐变，只取两端，按 7.5.3 扩成 12 色串。
 */
internal fun DrawScope.drawRushHypnoticStill(cache: Any?, colors: List<Color>) {
    if (colors.isEmpty()) return
    val mesh = cache as? RushMeshCanvas ?: RushMeshCanvas()
    with(mesh) { drawMesh(RUSH_MESH_STATIC_PHASE, colors.first(), colors.last()) }
}

/**
 * 网格画进小图（舞台的 1/4、长边最多 160px，见 [rushMeshImageSize]）再拉伸铺满、双线性过滤。
 * 相位、两端色、尺寸都没变就直接画上一张；两张图轮流写，渲染线程还在画上一帧的那张时不会被改到。
 */
internal class RushMeshCanvas {
    private val mesh = RushMesh()
    private val bitmaps = arrayOfNulls<Bitmap>(2)
    private val images = arrayOfNulls<ImageBitmap>(2)
    private var front = -1
    private var pixels = IntArray(0)
    private var phase = Float.NaN
    private var light = Color.Unspecified
    private var dark = Color.Unspecified
    private var palette: List<Color> = emptyList()

    fun DrawScope.drawMesh(phase: Float, light: Color, dark: Color) {
        if (size.width < 1f || size.height < 1f) return
        val image = rushMeshImageSize(size.width, size.height)
        val w = image.width
        val h = image.height
        val shown = front.takeIf { it >= 0 }?.let { bitmaps[it] }
        val stale = shown == null || shown.width != w || shown.height != h ||
            phase != this@RushMeshCanvas.phase || light != this@RushMeshCanvas.light || dark != this@RushMeshCanvas.dark
        if (stale) {
            if (light != this@RushMeshCanvas.light || dark != this@RushMeshCanvas.dark || palette.isEmpty()) {
                palette = rushHypnoticColors(light, dark)
                this@RushMeshCanvas.light = light
                this@RushMeshCanvas.dark = dark
            }
            this@RushMeshCanvas.phase = phase
            if (pixels.size != w * h) pixels = IntArray(w * h)
            mesh.render(phase, palette, w, h, pixels)
            val next = if (front == 0) 1 else 0
            val target = bitmaps[next]?.takeIf { it.width == w && it.height == h }
                ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                    it.setHasAlpha(false)
                    bitmaps[next] = it
                    images[next] = it.asImageBitmap()
                }
            target.setPixels(pixels, 0, w, 0, 0, w, h)
            front = next
        }
        drawImage(
            images[front] ?: return,
            srcOffset = IntOffset.Zero,
            srcSize = IntSize(w, h),
            dstSize = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt()),
            filterQuality = FilterQuality.Low,
        )
    }

    companion object {
        /** 照着色器时代的写法留着（分享卡这样建）；网格在所有版本都能画，不会是 null。 */
        fun createOrNull(): RushMeshCanvas? = RushMeshCanvas()
    }
}

/** 旧名：流光以前是 AGSL 着色器，分享卡（ShareCards）还按这个名字建缓存。 */
internal typealias RushHypnoticShader = RushMeshCanvas

/** 波浪：下半屏一道曲线，左端跟中频、中间跟低频、右端跟高频，弹簧刚度 50、不回弹（Rush 的 WaveVisualizer）。 */
@Composable
private fun RushWaveBackground(clock: StageClock, audio: StageAudio?, colors: RushBackgroundColors, modifier: Modifier) {
    val springs = remember { RushBands(RUSH_WAVE_STIFFNESS) }
    val path = remember { Path() }
    Spacer(
        modifier.drawBehind {
            springs.advance(clock, audio, RUSH_WAVE_INPUT_SCALE)
            drawRect(colors.background.value)
            val w = size.width
            val half = size.height / 2f
            val yMid = half * (1f - springs.mid / RUSH_WAVE_RANGE)
            val yBass = half * (1f - springs.bass / RUSH_WAVE_RANGE)
            val yTreble = half * (1f - springs.treble / RUSH_WAVE_RANGE)
            path.reset()
            path.moveTo(0f, size.height)
            path.lineTo(0f, yMid)
            path.cubicTo(w / 4f, yMid, w / 4f, yBass, w / 2f, yBass)
            path.cubicTo(w * 3f / 4f, yBass, w * 3f / 4f, yTreble, w, yTreble)
            path.lineTo(w, size.height)
            path.close()
            drawPath(path, colors.wave.value)
        },
    )
}

/** 渐变：上面底色、下面波浪色，分界随低频往上推，弹簧刚度 25（Rush 的 GradientVisualizer）。 */
@Composable
private fun RushGradientBackground(clock: StageClock, audio: StageAudio?, colors: RushBackgroundColors, modifier: Modifier) {
    val springs = remember { RushBands(RUSH_GRADIENT_STIFFNESS) }
    Spacer(
        modifier.drawBehind {
            springs.advance(clock, audio, RUSH_WAVE_INPUT_SCALE)
            val wave = colors.wave.value
            val edge = (1f - springs.bass / RUSH_WAVE_RANGE).coerceIn(0f, 1f)
            drawRect(Brush.verticalGradient(0f to colors.background.value, edge to wave, 1f to wave))
        },
    )
}

/** 条纹：Android 13 起是 Rush 的 AGSL 横条纹，低频加粗、中高频扭动，弹簧刚度 200；更早退回纯色波浪色（Rush 也这样退）。 */
@Composable
private fun RushCurveBackground(clock: StageClock, audio: StageAudio?, colors: RushBackgroundColors, modifier: Modifier) {
    val shader = remember { if (Build.VERSION.SDK_INT >= 33) RushCurveShader.createOrNull() else null }
    val springs = remember { RushBands(RUSH_CURVE_STIFFNESS) }
    Spacer(
        modifier.drawBehind {
            if (shader != null && Build.VERSION.SDK_INT >= 33) {
                springs.advance(clock, audio, RUSH_CURVE_INPUT_SCALE)
                shader.update(
                    clock.seconds * RUSH_SHADER_TIME_SCALE,
                    size.width,
                    size.height,
                    colors.background.value,
                    colors.wave.value,
                    springs.bass,
                    springs.mid,
                    springs.treble,
                )
                drawRect(shader.brush)
            } else {
                drawRect(colors.wave.value)
            }
        },
    )
}

/**
 * 低 / 中 / 高三段的弹簧（临界阻尼，Rush 用的 DampingRatioNoBouncy）。在绘制阶段按舞台动画时钟积分：
 * 同一帧画两次也只走一步；暂停、减少动画时时钟不走，背景就停住。输入是 0..1 的电平乘 [scale]（原版 0..128 的刻度）。
 */
internal class RushBands(stiffness: Float) {
    private val bassSpring = RushSpring(stiffness)
    private val midSpring = RushSpring(stiffness)
    private val trebleSpring = RushSpring(stiffness)
    private var lastSeconds = Float.NaN

    val bass: Float get() = bassSpring.value
    val mid: Float get() = midSpring.value
    val treble: Float get() = trebleSpring.value

    fun advance(clock: StageClock, audio: StageAudio?, scale: Float) {
        val now = clock.seconds
        val dt = if (lastSeconds.isNaN()) 0f else (now - lastSeconds).coerceIn(0f, 0.1f)
        lastSeconds = now
        if (dt <= 0f) return
        bassSpring.step((audio?.bass ?: 0f) * scale, dt)
        midSpring.step((audio?.mid ?: 0f) * scale, dt)
        trebleSpring.step((audio?.treble ?: 0f) * scale, dt)
    }
}

/** 质量为 1、阻尼比为 1 的弹簧，按解析解走一步，帧间隔不均也不会发散。 */
internal class RushSpring(stiffness: Float) {
    private val omega = sqrt(stiffness)
    var value = 0f
        private set
    private var velocity = 0f

    fun step(target: Float, dt: Float) {
        val offset = value - target
        val decay = exp(-omega * dt)
        val k = velocity + omega * offset
        value = target + (offset + k * dt) * decay
        velocity = (velocity - omega * k * dt) * decay
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class RushCurveShader private constructor(private val shader: RuntimeShader) {
    val brush = ShaderBrush(shader)

    fun update(time: Float, width: Float, height: Float, background: Color, wave: Color, bass: Float, mid: Float, treble: Float) {
        shader.setFloatUniform("uResolution", width, height, if (height > 0f) width / height else 1f)
        shader.setFloatUniform("uTime", time)
        shader.setFloatUniform("cardBackground", background.red, background.green, background.blue)
        shader.setFloatUniform("cardWaveBackground", wave.red, wave.green, wave.blue)
        shader.setFloatUniform("uBass", bass)
        shader.setFloatUniform("uMid", mid)
        shader.setFloatUniform("uTreble", treble)
    }

    companion object {
        fun createOrNull(): RushCurveShader? = try {
            RushCurveShader(RuntimeShader(CURVE_AGSL))
        } catch (_: RuntimeException) {
            null
        }
    }
}

private const val CURVE_AGSL = """
uniform float uTime;
uniform vec3 uResolution;
uniform vec3 cardBackground;
uniform vec3 cardWaveBackground;
uniform float uBass;
uniform float uMid;
uniform float uTreble;

vec4 main(vec2 fragCoord) {
    vec2 uv = fragCoord / uResolution.xy;
    float lineCount = 3.0;
    float baseWidth = 0.1;
    float lineWidth = baseWidth + uBass * 0.005;
    float distortAmp = (uMid * 0.001) + (uTreble * 0.001);
    float distortion = sin(uv.x * 10.0 + uTime * 0.2) * distortAmp;
    distortion += sin(uv.x * 25.0 + uTime * 0.5) * distortAmp * 0.5;
    float pattern = fract((uv.y + distortion) * lineCount);
    float line = step(1.0 - lineWidth, pattern);
    vec3 color = mix(cardBackground, cardWaveBackground, line);
    return vec4(color, 1.0);
}
"""

internal const val RUSH_BG_SOLID = "solid"
internal const val RUSH_BG_COVER = "cover"
internal const val RUSH_BG_HYPNOTIC = "hypnotic"
internal const val RUSH_BG_RHYTHM = "rhythm"
internal const val RUSH_RHYTHM_WAVE = "wave"
internal const val RUSH_RHYTHM_GRADIENT = "gradient"
internal const val RUSH_RHYTHM_CURVE = "curve"

/** 原版条纹着色器的时间是“帧数 / 10”（按 60 帧算）：秒 × 1000 / 16.6 / 10。 */
private const val RUSH_SHADER_TIME_SCALE = 1000f / 16.6f / 10f
/** 原版律动的刻度是 0..128（波形字节的绝对值）。 */
private const val RUSH_WAVE_RANGE = 128f
/** 0..1 的电平换到原版刻度：波浪、渐变按 100，条纹按 60（条纹的线宽对低频很敏感）。 */
private const val RUSH_WAVE_INPUT_SCALE = 100f
private const val RUSH_CURVE_INPUT_SCALE = 60f
/** Spring.StiffnessVeryLow / 25 / Spring.StiffnessLow。 */
private const val RUSH_WAVE_STIFFNESS = 50f
private const val RUSH_GRADIENT_STIFFNESS = 25f
private const val RUSH_CURVE_STIFFNESS = 200f
private val RUSH_COVER_BLUR = 80.dp
