package com.github.mytv.music.ui.karaoke

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.player.PlayerToolbar
import com.github.mytv.music.ui.player.ToolbarIconButton
import com.github.mytv.music.ui.player.TransportButtonGroup
import com.github.mytv.music.ui.player.TransportGroupSize

/** 底部工具栏里固定有三项：升降调、录音、调音。缩放时按这个数量反推每项可用宽度。 */
internal const val STAGE_TOOL_COUNT = 3

private val ToolPadding = 6.dp
private val ToolExtra = 8.dp
private val ToolHeightRatio = 56f / 48f
private val ToolButtonBase = 48.dp
private val ToolButtonMin = 24.dp

@Immutable
internal data class StageBarLayout(
    val stacked: Boolean,
    val transport: TransportGroupSize,
    val toolButton: Dp,
    val toolHeight: Dp,
)

internal fun toolBarWidth(button: Dp): Dp = button * STAGE_TOOL_COUNT + ToolPadding * 2 + ToolExtra

internal fun toolBarHeight(button: Dp): Dp = button * ToolHeightRatio

internal fun scaledTransportSize(base: TransportGroupSize, maxWidth: Dp): TransportGroupSize {
    val factor = if (maxWidth >= base.width) {
        1f
    } else {
        (maxWidth.value / base.width.value).coerceIn(0.05f, 1f)
    }
    return base.copy(
        height = base.height * factor,
        sideWidth = base.sideWidth * factor,
        playWidth = base.playWidth * factor,
        iconSize = base.iconSize * factor,
        playIconSize = base.playIconSize * factor,
        pressGrow = base.pressGrow * factor,
        innerCorner = base.innerCorner * factor,
        gap = base.gap * factor,
        playingGap = base.playingGap * factor,
    )
}

/**
 * 底部控制条（按钮组 + 工具栏）在给定宽度下的排法。
 *
 * 一行放得下就原样；窄一点但还够宽（≥ [stackBelow] 且整体缩放不低于 [minSingleScale]）时
 * 按钮组和三件工具一起按比例缩小，仍保持一行；再窄（大字号大显示比例）就竖着叠两行，
 * 按钮组只缩到整行放得下，工具栏三件按行内宽度平分，保证第三件不会被挤没。
 */
internal fun stageBarLayout(
    maxWidth: Dp,
    base: TransportGroupSize,
    gap: Dp = 8.dp,
    stackBelow: Dp = 300.dp,
    minSingleScale: Float = 0.85f,
): StageBarLayout {
    val width = maxWidth.coerceAtLeast(1.dp)
    val fullTools = toolBarWidth(ToolButtonBase)
    if (width >= base.width + gap + fullTools) {
        return StageBarLayout(
            stacked = false,
            transport = base,
            toolButton = ToolButtonBase,
            toolHeight = toolBarHeight(ToolButtonBase),
        )
    }
    val scaleDen = base.width.value + STAGE_TOOL_COUNT * ToolButtonBase.value
    val singleScale = (width.value - gap.value - (ToolPadding * 2 + ToolExtra).value) / scaleDen
    if (width >= stackBelow && singleScale >= minSingleScale) {
        val scale = singleScale.coerceAtMost(1f)
        val button = ToolButtonBase * scale
        val transportWidth = width - gap - toolBarWidth(button)
        return StageBarLayout(
            stacked = false,
            transport = scaledTransportSize(base, transportWidth),
            toolButton = button,
            toolHeight = toolBarHeight(button),
        )
    }
    val button = ((width - (ToolPadding * 2 + ToolExtra)) / STAGE_TOOL_COUNT).coerceIn(ToolButtonMin, ToolButtonBase)
    return StageBarLayout(
        stacked = true,
        transport = scaledTransportSize(base, width),
        toolButton = button,
        toolHeight = toolBarHeight(button),
    )
}

/** 一行放不下时自动改成两行 / 等比缩小的底部控制条。 */
@Composable
internal fun StageControlBar(
    c: StageControls,
    base: TransportGroupSize,
    modifier: Modifier = Modifier,
    gap: Dp = 8.dp,
) {
    BoxWithConstraints(modifier) {
        val layout = remember(maxWidth, base, gap) { stageBarLayout(maxWidth, base, gap) }
        if (layout.stacked) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(minOf(gap, 12.dp)),
            ) {
                StageTransport(c, layout.transport)
                StageTools(c, layout.toolHeight, layout.toolButton)
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StageTransport(c, layout.transport)
                StageTools(c, layout.toolHeight, layout.toolButton)
            }
        }
    }
}

/** 按钮组：左右换成「重唱」「切歌」，K 歌里上一首没意义。 */
@Composable
internal fun StageTransport(c: StageControls, size: TransportGroupSize) {
    val window = LocalAppWindow.current
    val focus = remember { FocusRequester() }
    TransportButtonGroup(
        playing = c.playing,
        onPrevious = c.onRestart,
        onPlayPause = c.onPlayPause,
        onNext = c.onNext,
        size = size,
        playFocusRequester = focus.takeIf { window.isTv },
        leadIcon = Icons.Filled.Replay,
        leadLabel = "重唱",
        trailIcon = Icons.Filled.SkipNext,
        trailLabel = "切歌",
    )
    if (window.isTv) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** 工具栏：升降调（不是原调时染主色）、录音（录音中变红）、调音。 */
@Composable
internal fun StageTools(c: StageControls, height: Dp, button: Dp = ToolButtonBase) {
    val icon = button * 0.5f
    PlayerToolbar(height = height) {
        ToolbarIconButton(Icons.Filled.Piano, "升降调", c.onKey, selected = c.karaoke.keyShift != 0, size = button, iconSize = icon)
        RecordButton(c, button, icon)
        ToolbarIconButton(Icons.Filled.Tune, "调音", c.onTune, size = button, iconSize = icon)
    }
}

@Composable
internal fun RecordButton(c: StageControls, size: Dp = 48.dp, iconSize: Dp = 24.dp) {
    ToolbarIconButton(
        Icons.Filled.FiberManualRecord,
        if (c.recording) "停止录音" else "录音",
        c.onRecord,
        tint = if (c.recording) MaterialTheme.colorScheme.error else Color.Unspecified,
        size = size,
        iconSize = iconSize,
    )
}
