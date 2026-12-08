package com.github.mytv.music.ui.player.stage

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * 宿主副行：当前句的翻译或罗马音（按“歌词下面那一行”的设置），居中排在安全区底部往上 14dp 处，再让出 [lift]。
 * 换句时交叉淡入淡出；只随换句重组，位置在布局阶段按安全区算。
 */
@Composable
internal fun HostSubtitle(ctx: LyricStageContext, mode: LyricVisualizer) {
    val text = ctx.currentLine?.subtitle(ctx.subline).orEmpty()
    val insets = ctx.display.insets
    val size = ctx.display.textSp * SUBTITLE_SCALE
    val style = MaterialTheme.typography.bodyLarge.copy(
        fontFamily = ctx.font?.family ?: MaterialTheme.typography.bodyLarge.fontFamily,
        fontSize = size.sp,
        lineHeight = (size * 1.35f).sp,
        fontWeight = FontWeight.Medium,
        textAlign = TextAlign.Center,
    )
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Crossfade(text, Modifier.fillMaxSize(), MaterialTheme.motionScheme.defaultEffectsSpec(), label = "hostSubtitle") { shown ->
        if (shown.isBlank()) return@Crossfade
        Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
            Text(
                shown,
                style = style,
                color = color,
                maxLines = 3,
                modifier = Modifier.layout { measurable, constraints ->
                    val side = 16.dp.roundToPx()
                    val left = insets.start.roundToInt() + side
                    val available = (constraints.maxWidth - left - insets.end.roundToInt() - side).coerceAtLeast(0)
                    val placeable = measurable.measure(Constraints(maxWidth = available))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        val stage = Size(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat())
                        val bottom = ctx.display.safeRect(stage).bottom - 14.dp.toPx() - mode.subtitleInset(ctx, stage, this)
                        placeable.place(left + (available - placeable.width) / 2, (bottom - placeable.height).roundToInt())
                    }
                },
            )
        }
    }
}

private const val SUBTITLE_SCALE = 0.55f
