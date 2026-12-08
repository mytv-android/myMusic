package com.github.mytv.music.ui.player.stage

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.StageSpectrumStyle
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

internal val StageSpectrumStyle.spectrumLabel: String
    get() = when (this) {
        StageSpectrumStyle.Flow -> "流波"
        StageSpectrumStyle.Bars -> "光柱"
        StageSpectrumStyle.Ribbon -> "丝带"
    }

/** 矮横屏少占一点，常规屏幕和电视给频谱足够成为底部舞台的高度。 */
internal fun spectrumStageHeight(heightDp: Int, tv: Boolean): Dp = when {
    heightDp < 420 -> 84.dp
    tv -> 148.dp
    heightDp >= 600 -> 132.dp
    else -> 112.dp
}

/**
 * 底部全宽频谱：没有卡片边界，深色半透明底幕向上渐隐，封面色从歌词下方托起一层柔光。
 * 所有画法只在绘制阶段读帧时钟和律动；路径、重采样数组和画刷随尺寸缓存，不在每帧分配。
 */
@Composable
internal fun SpectrumLayer(
    audio: StageAudio,
    clock: StageClock,
    insets: StageInsets,
    colors: StageColors,
    style: StageSpectrumStyle,
    height: Dp,
) {
    key(style, colors, height) {
        Spacer(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics {}
            .drawWithCache {
                val stageHeight = height.toPx()
                val bottom = (size.height - insets.bottom).coerceIn(0f, size.height)
                val top = (bottom - stageHeight).coerceAtLeast(0f)
                // areaStart/areaEnd 是平板、电视明确允许铺到的范围；手机没给时真正铺到舞台两边。
                val left = if (insets.areaStart >= 0f) insets.areaStart.coerceIn(0f, size.width) else 0f
                val right = (if (insets.areaEnd >= 0f) size.width - insets.areaEnd else size.width).coerceIn(left, size.width)
                val width = right - left
                val gradientRight = left + width.coerceAtLeast(1f)
                val gradientBottom = max(bottom, top + 1f)
                val cover = colors.cover
                val scrim = Brush.verticalGradient(
                    0f to Color.Transparent,
                    0.3f to Color.Black.copy(alpha = 0.025f),
                    1f to Color.Black.copy(alpha = 0.24f),
                    startY = top,
                    endY = gradientBottom,
                )
                val glow = Brush.radialGradient(
                    0f to cover[0].copy(alpha = 0.18f),
                    0.55f to cover[1].copy(alpha = 0.07f),
                    1f to Color.Transparent,
                    center = Offset(left + width / 2f, bottom),
                    radius = max(width * 0.58f, stageHeight * 1.4f).coerceAtLeast(1f),
                )
                val flowFill = Brush.verticalGradient(
                    0f to cover[0].copy(alpha = 0.5f),
                    0.52f to cover[1].copy(alpha = 0.22f),
                    1f to cover[2].copy(alpha = 0.035f),
                    startY = top,
                    endY = gradientBottom,
                )
                val ghostFill = Brush.verticalGradient(
                    listOf(cover[2].copy(alpha = 0.16f), Color.Transparent),
                    startY = top,
                    endY = gradientBottom,
                )
                val crest = Brush.horizontalGradient(
                    listOf(
                        cover[0].copy(alpha = 0.88f),
                        colors.text.copy(alpha = 0.82f),
                        cover[1].copy(alpha = 0.86f),
                        cover[2].copy(alpha = 0.76f),
                    ),
                    startX = left,
                    endX = gradientRight,
                )
                val barFill = Brush.linearGradient(
                    listOf(
                        colors.text.copy(alpha = 0.84f),
                        cover[0].copy(alpha = 0.8f),
                        cover[1].copy(alpha = 0.66f),
                        cover[2].copy(alpha = 0.38f),
                    ),
                    start = Offset(left, top),
                    end = Offset(gradientRight, gradientBottom),
                )
                val reflection = Brush.verticalGradient(
                    listOf(cover[1].copy(alpha = 0.16f), Color.Transparent),
                    startY = bottom - stageHeight * 0.2f,
                    endY = gradientBottom,
                )
                val ribbonFill = Brush.verticalGradient(
                    0f to cover[0].copy(alpha = 0.06f),
                    0.52f to cover[1].copy(alpha = 0.3f),
                    1f to cover[2].copy(alpha = 0.035f),
                    startY = top,
                    endY = gradientBottom,
                )

                val bandCount = audio.bands.size
                val levels = FloatArray(bandCount)
                val ghostLevels = FloatArray(bandCount)
                val flowY = FloatArray(bandCount)
                val ghostY = FloatArray(bandCount)
                val upperY = FloatArray(bandCount)
                val lowerY = FloatArray(bandCount)
                val flowArea = Path()
                val flowLine = Path()
                val ghostArea = Path()
                val ribbonArea = Path()
                val ribbonUpper = Path()
                val ribbonLower = Path()
                val barCount = (width / 9.dp.toPx()).roundToInt().coerceIn(48, 96)
                val barLevels = FloatArray(barCount)
                val barGap = 1.5.dp.toPx()
                val barSlot = width / barCount
                val barWidth = (barSlot - barGap).coerceAtLeast(1f)
                val barRadius = CornerRadius(barWidth / 2f)
                val baseline = bottom - stageHeight * 0.2f
                val minBar = 2.dp.toPx()
                val crestStroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val ribbonStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                val echoStroke = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

                onDrawBehind {
                    // 读一下帧时钟，订阅 StageFrames 的逐帧重绘；暂停时时钟停住，画面也停住。
                    clock.ms
                    if (width < 1f || bottom <= top) return@onDrawBehind
                    val live = audio.live
                    drawRect(scrim, Offset(0f, top), Size(size.width, bottom - top))
                    drawRect(glow, Offset(0f, top), Size(size.width, bottom - top), alpha = if (live) 0.4f + audio.power.coerceIn(0f, 1f) * 0.6f else 0.35f)
                    when (style) {
                        StageSpectrumStyle.Flow -> {
                            resampleSpectrum(audio.bands, levels, live)
                            for (i in levels.indices) {
                                val value = sqrt(levels[i])
                                val neighbour = if (i == levels.lastIndex) value else sqrt((levels[i] + levels[i + 1]) / 2f)
                                ghostLevels[i] = neighbour * 0.58f
                                flowY[i] = bottom - max(minBar, value * stageHeight * 0.86f)
                                ghostY[i] = bottom - max(minBar, ghostLevels[i] * stageHeight * 0.86f)
                            }
                            traceSmooth(ghostArea, ghostY, left, right)
                            ghostArea.lineTo(right, bottom)
                            ghostArea.lineTo(left, bottom)
                            ghostArea.close()
                            drawPath(ghostArea, ghostFill)
                            traceSmooth(flowArea, flowY, left, right)
                            flowArea.lineTo(right, bottom)
                            flowArea.lineTo(left, bottom)
                            flowArea.close()
                            drawPath(flowArea, flowFill)
                            traceSmooth(flowLine, flowY, left, right)
                            drawPath(flowLine, crest, style = crestStroke)
                        }

                        StageSpectrumStyle.Bars -> {
                            resampleSpectrum(audio.bands, barLevels, live)
                            for (i in barLevels.indices) {
                                val h = max(minBar, sqrt(barLevels[i]) * stageHeight * 0.68f)
                                val x = left + i * barSlot + (barSlot - barWidth) / 2f
                                val reflectionH = h * 0.28f
                                if (live && reflectionH > minBar) {
                                    drawRoundRect(
                                        reflection,
                                        topLeft = Offset(x, baseline + 3.dp.toPx()),
                                        size = Size(barWidth, reflectionH.coerceAtMost(bottom - baseline - 3.dp.toPx())),
                                        cornerRadius = barRadius,
                                    )
                                }
                                drawRoundRect(
                                    barFill,
                                    topLeft = Offset(x, baseline - h),
                                    size = Size(barWidth, h),
                                    cornerRadius = barRadius,
                                )
                            }
                        }

                        StageSpectrumStyle.Ribbon -> {
                            resampleSpectrum(audio.bands, levels, live)
                            for (i in levels.indices) {
                                val upper = sqrt(levels[i])
                                val lower = sqrt(levels[levels.lastIndex - i])
                                upperY[i] = bottom - stageHeight * (0.38f + upper * 0.46f)
                                lowerY[i] = bottom - stageHeight * (0.08f + lower * 0.18f)
                            }
                            traceSmooth(ribbonArea, upperY, left, right)
                            traceSmooth(ribbonArea, lowerY, left, right, reverse = true, reset = false, move = false)
                            ribbonArea.close()
                            drawPath(ribbonArea, ribbonFill)
                            traceSmooth(ribbonLower, lowerY, left, right)
                            drawPath(ribbonLower, crest, alpha = 0.3f, style = echoStroke)
                            traceSmooth(ribbonUpper, upperY, left, right)
                            drawPath(ribbonUpper, crest, style = ribbonStroke)
                        }
                    }
                }
            },
        )
    }
}

/** 48 段数据可重采样成更密的光柱；线性插值保留两端，暂停或无信号时归零。 */
internal fun resampleSpectrum(source: FloatArray, target: FloatArray, live: Boolean) {
    if (target.isEmpty()) return
    if (!live || source.isEmpty()) {
        target.fill(0f)
        return
    }
    if (source.size == 1 || target.size == 1) {
        target.fill(source[0].coerceIn(0f, 1f))
        return
    }
    val scale = (source.size - 1).toFloat() / (target.size - 1)
    for (i in target.indices) {
        val position = i * scale
        val low = position.toInt()
        val high = min(low + 1, source.lastIndex)
        val fraction = position - low
        target[i] = (source[low] * (1f - fraction) + source[high] * fraction).coerceIn(0f, 1f)
    }
}

/** Catmull-Rom 平滑曲线转成三次贝塞尔；反向追加可把上下两条线闭合成丝带。 */
private fun traceSmooth(
    path: Path,
    y: FloatArray,
    left: Float,
    right: Float,
    reverse: Boolean = false,
    reset: Boolean = true,
    move: Boolean = true,
) {
    if (reset) path.rewind()
    if (y.isEmpty()) return
    if (y.size == 1) {
        val x = if (reverse) right else left
        if (move) path.moveTo(x, y[0]) else path.lineTo(x, y[0])
        return
    }
    val step = (right - left) / (y.size - 1)
    val direction = if (reverse) -1f else 1f
    fun index(at: Int): Int = if (reverse) y.lastIndex - at else at
    fun value(at: Int): Float = y[index(at.coerceIn(0, y.lastIndex))]
    fun x(at: Int): Float = left + index(at) * step
    if (move) path.moveTo(x(0), value(0)) else path.lineTo(x(0), value(0))
    for (i in 0 until y.lastIndex) {
        val y0 = value(i - 1)
        val y1 = value(i)
        val y2 = value(i + 1)
        val y3 = value(i + 2)
        path.cubicTo(
            x(i) + direction * step / 3f,
            y1 + (y2 - y0) / 6f,
            x(i + 1) - direction * step / 3f,
            y2 - (y3 - y1) / 6f,
            x(i + 1),
            y2,
        )
    }
}
