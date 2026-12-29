package com.github.mytv.music.ui.tv

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.github.mytv.music.data.CoverShapeChoice
import com.github.mytv.music.data.Song
import com.github.mytv.music.playback.NowPlayingShape
import com.github.mytv.music.ui.Cover
import com.github.mytv.music.ui.TopTab
import com.github.mytv.music.ui.components.TvFocusFill
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.player.polygon
import com.github.mytv.music.ui.theme.LocalAppearance

private val Collapsed = 88.dp
private val Expanded = 240.dp

/**
 * 电视导航抽屉：平时只显示图标；焦点进入后展开显示文字，并压暗右侧内容。展开是浮在内容上的，内容不重新布局。
 * 展开后不用按确定键：上下键把焦点移到哪一项就直接切到哪一项（[TvRailItem] 的 onFocus）；
 * 确定键照旧可以再按，落在当前入口上会回到该入口的首页。「正在播放」保持按确定键才开，免得经过就跳走。
 * 顺序按遥控器习惯把搜索放在最上面。顶上的“正在播放”按设置打开播放页或海报墙（[onOpenNowPlaying]）。
 */
@Composable
fun TvNavRail(
    selected: String,
    current: Song?,
    tabs: List<TopTab>,
    playing: Boolean,
    duration: Long,
    position: State<Long>,
    onSelect: (String) -> Unit,
    onSettings: () -> Unit,
    onOpenNowPlaying: () -> Unit,
    /** 焦点要进抽屉时先问一声，返回 true 表示已经转走（见 [TvContentFocus.divertFromRail]）。 */
    divertFocus: (FocusDirection) -> Boolean = { false },
) {
    var expanded by remember { mutableStateOf(false) }
    // 焦点在抽屉里时，新页面自己的默认焦点（程序请求，方向 Enter）不许把焦点抢走，
    // 否则上下键切一次页面抽屉就收起，得重新按左键进来；按右键进内容区（方向 Right）或按确定照旧放行
    var locked by remember { mutableStateOf(false) }
    // 鼠标点过的入口：焦点跟着点进来时不再重复触发 onFocus 的自动切换
    var clicked by remember { mutableStateOf("") }
    val width = animateDpAsState(if (expanded) Expanded else Collapsed, MaterialTheme.motionScheme.fastSpatialSpec(), label = "tvRail")
    val order = remember(tabs) { listOf(TopTab.Search, TopTab.Charts, TopTab.Playlists, TopTab.Library).filter { it in tabs } }
    // 从内容区按左键进入抽屉时，焦点落在当前入口上，而不是几何上最近的一项
    val tabFocus = remember(order) { order.associateWith { FocusRequester() } }
    val settingsFocus = remember { FocusRequester() }
    val selectedFocus = order.find { it.route == selected }?.let { tabFocus[it] }
        ?: if (selected == "settings") settingsFocus else order.firstOrNull()?.let { tabFocus[it] }
    // 外层只占收起时的 88dp 宽，展开的抽屉浮在内容上、内容不重新布局
    Box(Modifier.fillMaxHeight().width(Collapsed).zIndex(2f)) {
        Row(Modifier.fillMaxHeight().wrapContentWidth(Alignment.Start, unbounded = true)) {
            Column(
                Modifier
                    .fillMaxHeight()
                    .animatedWidth(width)
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .onFocusChanged {
                        expanded = it.hasFocus
                        // 焦点掉回抽屉（内容区的项被销毁）时不算用户正在抽屉里连续切，返回时照常让内容区把焦点收回去
                        if (!it.hasFocus) {
                            locked = false
                            clicked = ""
                        }
                    }
                    .focusProperties {
                        onEnter = { if (!divertFocus(requestedFocusDirection)) selectedFocus?.requestFocus() }
                        onExit = {
                            if (locked && requestedFocusDirection == FocusDirection.Enter) cancelFocusChange()
                        }
                    }
                    .focusGroup()
                    .padding(horizontal = 12.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (current != null) {
                    TvRailItem(
                        label = "正在播放",
                        detail = current.title,
                        selected = false,
                        expanded = expanded,
                        // 按确定打开播放页时放掉抽屉的焦点锁，由播放页接管焦点
                        onClick = {
                            clicked = ""
                            locked = false
                            onOpenNowPlaying()
                        },
                        leading = { color, focused ->
                            NowPlayingCover(
                                song = current,
                                position = position,
                                duration = duration,
                                playing = playing,
                                // 聚焦时底色是浅色，主题色压在上面看不清，改用内容色
                                ringColor = if (focused) color else MaterialTheme.colorScheme.primary,
                                trackColor = color.copy(alpha = 0.25f),
                            )
                        },
                        progressPosition = position,
                        progressDuration = duration,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                order.forEach { tab ->
                    val on = selected == tab.route
                    TvRailItem(
                        label = tab.label,
                        detail = "",
                        selected = on,
                        expanded = expanded,
                        // 按确定（旧操作）照旧让新页面拿焦点；上下键移过来（onFocus）才留在抽屉里连续切
                        onClick = {
                            clicked = tab.route
                            locked = false
                            onSelect(tab.route)
                        },
                        icon = if (on) tab.selectedIcon else tab.icon,
                        modifier = Modifier.focusRequester(tabFocus.getValue(tab)),
                        onFocus = {
                            if (clicked == tab.route) {
                                clicked = ""
                            } else {
                                clicked = ""
                                if (selected != tab.route) {
                                    locked = true
                                    onSelect(tab.route)
                                }
                            }
                        },
                    )
                }
                Spacer(Modifier.weight(1f))
                val on = selected == "settings"
                TvRailItem(
                    label = "设置",
                    detail = "",
                    selected = on,
                    expanded = expanded,
                    onClick = {
                        clicked = "settings"
                        locked = false
                        onSettings()
                    },
                    icon = if (on) Icons.Filled.Settings else Icons.Outlined.Settings,
                    modifier = Modifier.focusRequester(settingsFocus),
                    onFocus = {
                        // 切到设置页时放开焦点锁，让设置页把焦点接走、抽屉自动收起
                        if (clicked == "settings") {
                            clicked = ""
                        } else {
                            clicked = ""
                            if (selected != "settings") {
                                locked = false
                                onSettings()
                            }
                        }
                    },
                )
            }
            AnimatedVisibility(expanded, enter = fadeIn(), exit = fadeOut()) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(480.dp)
                        .background(
                            Brush.horizontalGradient(
                                listOf(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f), MaterialTheme.colorScheme.scrim.copy(alpha = 0f)),
                            ),
                        ),
                )
            }
        }
    }
}

/** 宽度动画在布局阶段读值，展开/收起时只重新测量，不触发重组。 */
private fun Modifier.animatedWidth(width: State<Dp>): Modifier = layout { measurable, constraints ->
    val w = width.value.roundToPx().coerceIn(constraints.minWidth, constraints.maxWidth)
    val placeable = measurable.measure(constraints.copy(minWidth = w, maxWidth = w))
    layout(w, placeable.height) { placeable.place(0, 0) }
}

@Composable
private fun TvRailItem(
    label: String,
    detail: String,
    selected: Boolean,
    expanded: Boolean,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    leading: (@Composable (content: Color, focused: Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
    onFocus: (() -> Unit)? = null,
    progressPosition: State<Long>? = null,
    progressDuration: Long = 0L,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val currentOnFocus by rememberUpdatedState(onFocus)
    LaunchedEffect(focused) {
        if (focused) currentOnFocus?.invoke()
    }
    TvFocusFill { fill ->
        val container = when {
            fill.focused -> MaterialTheme.colorScheme.surface
            selected -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        }
        val content = when {
            fill.focused -> MaterialTheme.colorScheme.onSurface
            selected -> MaterialTheme.colorScheme.onSecondaryContainer
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        }
        Surface(
            onClick = onClick,
            // 当前入口只靠底色区分，读屏要读出“已选择”
            modifier = modifier.fillMaxWidth().height(56.dp).tvFocusRing(RoundedCornerShape(28.dp), scale = 1f).then(fill.observe).semantics {
                if (selected) this.selected = true
                // 收起时只有封面（没有图标描述），要给一个名字
                if (!expanded && icon == null) contentDescription = listOf(label, detail).filter { it.isNotBlank() }.joinToString("，")
            },
            shape = RoundedCornerShape(28.dp),
            color = container,
            contentColor = content,
            interactionSource = interaction,
        ) {
            Box(Modifier.fillMaxWidth()) {
                Row(
                    // Surface 把 56dp 的最小高度传给了外面的 Box，这一行只有内容高，要自己居中
                    Modifier.align(Alignment.CenterStart).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    // 图标和封面共用一个 32dp 的格子：收起时正好在胶囊正中，展开时文字左缘对齐
                    Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
                        when {
                            leading != null -> leading(content, focused)
                            icon != null -> Icon(icon, if (expanded) null else label, Modifier.size(28.dp))
                        }
                    }
                    if (expanded) {
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = if (selected || focused) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                            if (detail.isNotBlank()) {
                                Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
                // 抽屉展开时在「正在播放」这一行底部画进度条
                if (expanded && progressPosition != null) {
                    Canvas(Modifier.matchParentSize()) {
                        // 只垫在文字下面：左边是波浪进度环，伸过去会贴在一起，胶囊的圆角也会切掉线头
                        val y = size.height - 4.dp.toPx()
                        val stroke = 3.dp.toPx()
                        val start = Offset(64.dp.toPx(), y)
                        val end = Offset(size.width - 24.dp.toPx(), y)
                        drawLine(content.copy(alpha = 0.22f), start, end, stroke, StrokeCap.Round)
                        val progress = progressOf(progressPosition.value, progressDuration)
                        if (progress > 0f) {
                            drawLine(content, start, Offset(start.x + (end.x - start.x) * progress, y), stroke, StrokeCap.Round)
                        }
                    }
                }
            }
        }
    }
}

/** 播放进度 0..1；时长未知时按 0 算。 */
private fun progressOf(positionMs: Long, durationMs: Long): Float =
    if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)

/** 一圈转完的时长。 */
private const val SPIN_PERIOD_MS = 14_000

/** 波浪进度环的外径，比图标格子大一圈，隔远了也看得清。 */
private val RingSize = 46.dp

/** 环里封面的边长：和波谷之间留一道底色，不和进度环糊在一起。 */
private val RingCoverSize = 28.dp

/**
 * 抽屉里的正在播放：和播放页同一套样子——封面裁成这首歌的花瓣形状，播放时轮廓慢慢转、画面保持正向；
 * 外圈是波浪进度环，暂停或减少动画时拉平停住。
 */
@Composable
private fun NowPlayingCover(
    song: Song,
    position: State<Long>,
    duration: Long,
    playing: Boolean,
    ringColor: Color,
    trackColor: Color,
) {
    val moving = playing && !LocalAppearance.current.reduceMotion
    val playerShape by NowPlayingShape.current.collectAsState()
    val choice = playerShape.shape.takeIf { playerShape.songKey == song.key } ?: CoverShapeChoice.Cookie12
    // 「无花瓣」是圆角方形，和播放页一样不转
    val spin = moving && choice != CoverShapeChoice.Plain
    val rotation = remember { Animatable(0f) }
    LaunchedEffect(spin, choice) {
        if (!spin) {
            if (choice == CoverShapeChoice.Plain) rotation.snapTo(0f)
            return@LaunchedEffect
        }
        while (true) {
            val start = rotation.value
            rotation.animateTo(start + 360f, tween(SPIN_PERIOD_MS, easing = LinearEasing))
            rotation.snapTo(0f)
        }
    }
    // 名字由整行给，进度不逐次报给读屏
    Box(Modifier.requiredSize(RingSize).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
        CircularWavyProgressIndicator(
            progress = { progressOf(position.value, duration) },
            modifier = Modifier.matchParentSize(),
            color = ringColor,
            trackColor = trackColor,
            amplitude = { if (moving) 1f else 0f },
            // 停住时波速也为 0，只在进度变化时重画
            waveSpeed = if (moving) WavyProgressIndicatorDefaults.CircularWavelength else 0.dp,
        )
        Box(
            Modifier
                .size(RingCoverSize)
                .graphicsLayer { rotationZ = rotation.value }
                .clip((choice.polygon ?: MaterialShapes.Cookie12Sided).toShape()),
        ) {
            Cover(
                url = song.cover,
                key = song.title,
                size = RingCoverSize,
                shape = RectangleShape,
                modifier = Modifier.graphicsLayer { rotationZ = -rotation.value },
            )
        }
    }
}
