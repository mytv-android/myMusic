package com.github.mytv.music.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.Cover

/** 分段列表：相邻项间隔 2dp，组外角 16dp、组内角 4dp。 */
val SegmentGap = 2.dp
private val Outer = 16.dp
private val Inner = 4.dp

/** 列表 key：id 可能重复时后出现的加序号，否则 Lazy 列表会因重复 key 崩溃；不要拿位置当 key。 */
internal fun <T> distinctKeys(items: List<T>, id: (T) -> String): List<String> {
    val seen = HashMap<String, Int>()
    return items.map { item ->
        val base = id(item)
        val count = (seen[base] ?: 0) + 1
        seen[base] = count
        if (count == 1) base else "$base#$count"
    }
}

/** [selected]：选中的、电视焦点停着的那一项四角都用组外角，从一组里浮出来。 */
fun segmentShape(index: Int, count: Int, selected: Boolean = false): Shape = when {
    selected || count <= 1 -> RoundedCornerShape(Outer)
    index == 0 -> RoundedCornerShape(Outer, Outer, Inner, Inner)
    index == count - 1 -> RoundedCornerShape(Inner, Inner, Outer, Outer)
    else -> RoundedCornerShape(Inner)
}

/** 一组分段卡片：传入子项数量，每个子项自己按 index 取形状。 */
@Composable
fun SegmentedGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(SegmentGap), content = content)
}

/** 小节标题：不是卡片，左缩进 4dp 对齐卡片内文字。 */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: @Composable (RowScope.() -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = 4.dp, top = 20.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        trailing?.invoke(this)
    }
}

/**
 * 分段歌曲行：封面 48dp、圆角 12dp，最小高度 64dp（随字号增长）。
 * 当前播放的行用 secondaryContainer 底色并显示均衡器标记。
 * [dimmed]：这台设备上哪里都放不了的本地歌（“只在 Pixel 8 上”），封面和标题淡一半；行照样能点、能按 ⋮。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    title: String,
    subtitle: String,
    cover: String,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rank: Int? = null,
    playing: Boolean = false,
    badges: @Composable (RowScope.() -> Unit)? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    onMore: (() -> Unit)? = null,
    moreFocus: FocusRequester? = null,
    onLongClick: (() -> Unit)? = onMore,
    container: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    dimmed: Boolean = false,
    /** 专辑曲目：每首都是同一张封面，不画；序号就是曲目号。 */
    showCover: Boolean = true,
    /** 前三名加粗变主色（榜单 / 热门）；专辑曲目号不需要。 */
    rankEmphasis: Boolean = true,
    /** 序号的读屏文案；默认“第 N 名”，专辑曲目传“第 N 首”。 */
    rankLabel: (Int) -> String = { "第 $it 名" },
    /** 左右滑（[rememberRowSwipe]）；null = 不滑（电视、没接入的列表、多选中）。 */
    swipe: RowSwipe? = null,
    /** 鼠标悬停时滑动按钮替换 [trailing]；trailing 本身是按钮的列表传 false，滑动按钮插在它前面。 */
    hoverReplacesTrailing: Boolean = true,
    /** 多选状态与这一行的 key；非空且激活时统一接管勾选标记、读屏、滑动和长按。 */
    selection: SelectionState? = null,
    selectionKey: String? = null,
) {
    val shape = segmentShape(index, count)
    val selecting = selection?.active == true && selectionKey != null
    val selected = selecting && selection.selected.contains(selectionKey)
    val background = if (selected || playing) MaterialTheme.colorScheme.secondaryContainer else container
    val effectiveOnMore = if (selecting) null else onMore
    val effectiveOnLongClick = if (selecting) null else onLongClick
    val effectiveSwipe = if (selecting) null else swipe
    val effectiveTrailing: (@Composable (RowScope.() -> Unit))? = if (selection != null && selectionKey != null && selection.active) {
        { SelectionRowTrailing(selection, selectionKey) }
    } else {
        trailing
    }
    val padding = PaddingValues(start = if (rank != null) 8.dp else 12.dp, end = if (effectiveOnMore != null) 0.dp else 16.dp, top = 8.dp, bottom = 8.dp)
    if (effectiveSwipe == null) {
        TvFocusFill { fill ->
            val focusShape = segmentShape(index, count, selected = fill.focused)
            Row(
                modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .tvFocusRing(focusShape, scale = 1.02f)
                    .clip(focusShape)
                    .background(background)
                    .then(fill.paint)
                    .combinedClickable(onClick = onClick, onLongClick = effectiveOnLongClick, onLongClickLabel = effectiveOnLongClick?.let { "更多操作" })
                    .semantics {
                        if (selecting) {
                            role = Role.Checkbox
                            this.selected = selected
                            toggleableState = ToggleableState(selected)
                            stateDescription = listOfNotNull(
                                if (selected) "已选择" else "未选择",
                                if (playing) "正在播放" else null,
                            ).joinToString("；")
                        } else if (playing) {
                            stateDescription = "正在播放"
                        }
                    }
                    .padding(padding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SongRowBody(title, subtitle, cover, rank, playing, badges, effectiveTrailing, effectiveOnMore, moreFocus, dimmed, showCover, rankEmphasis, rankLabel)
            }
        }
        return
    }
    SwipeRowFrame(
        swipe = effectiveSwipe,
        shape = shape,
        modifier = modifier,
        background = background,
        onClick = onClick,
        onLongClick = effectiveOnLongClick,
        playing = playing,
        padding = padding,
    ) { hovered ->
        // 鼠标悬停：行尾换成滑动的那几个按钮（稿子里时长藏起来、按钮出来）
        val shownTrailing: (@Composable RowScope.() -> Unit)? = if (hovered) {
            {
                SwipeHoverButtons(effectiveSwipe)
                if (!hoverReplacesTrailing) effectiveTrailing?.invoke(this)
            }
        } else {
            effectiveTrailing
        }
        SongRowBody(title, subtitle, cover, rank, playing, badges, shownTrailing, effectiveOnMore, moreFocus, dimmed, showCover, rankEmphasis, rankLabel)
    }
}

@Composable
private fun RowScope.SongRowBody(
    title: String,
    subtitle: String,
    cover: String,
    rank: Int?,
    playing: Boolean,
    badges: @Composable (RowScope.() -> Unit)?,
    trailing: @Composable (RowScope.() -> Unit)?,
    onMore: (() -> Unit)?,
    moreFocus: FocusRequester? = null,
    dimmed: Boolean,
    showCover: Boolean,
    rankEmphasis: Boolean,
    rankLabel: (Int) -> String,
) {
    val fade = if (dimmed) Modifier.alpha(0.5f) else Modifier
    val content = if (playing) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
    if (rank != null) {
        val emphasized = rankEmphasis && rank <= 3
        Text(
            rank.toString(),
            Modifier.width(32.dp).semantics { contentDescription = rankLabel(rank) },
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (emphasized) FontWeight.Black else FontWeight.Medium,
            color = if (emphasized) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
    if (showCover) Box(fade) { Cover(cover, title, 48.dp, corner = 12.dp) }
    Column(Modifier.weight(1f).padding(start = if (showCover) 14.dp else 6.dp, end = 8.dp)) {
        Text(
            title,
            modifier = fade,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (playing) FontWeight.Bold else FontWeight.Medium,
            color = content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            badges?.let {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) { it() }
                Box(Modifier.width(6.dp))
            }
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = if (playing) content.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
    trailing?.invoke(this)
    if (onMore != null) {
        IconButton(
            onClick = onMore,
            modifier = Modifier
                .then(if (moreFocus != null) Modifier.focusRequester(moreFocus) else Modifier)
                .tvFocusRing(CircleShape),
        ) {
            Icon(Icons.Filled.MoreVert, "更多操作：$title", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 设置项 / 导航项：图标在 40dp 圆形容器里，右侧是值或箭头。 */
@Composable
fun ListRow(
    title: String,
    index: Int,
    count: Int,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    iconTone: IconTone = IconTone.Secondary,
    summary: String = "",
    value: String = "",
    selected: Boolean = false,
    danger: Boolean = false,
    showChevron: Boolean = onClick != null,
    singleLine: Boolean = false,
    leading: @Composable (() -> Unit)? = null,
    trailing: @Composable (RowScope.() -> Unit)? = null,
    /** 标题下面的附加内容（下载进度条之类），在 [summary] 之后。 */
    below: @Composable (() -> Unit)? = null,
) {
    TvFocusFill { fill ->
        val shape = segmentShape(index, count, selected = selected || fill.focused)
        val background = if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow
        Row(
            modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .tvFocusRing(shape, scale = 1.02f)
                .clip(shape)
                .background(background)
                // 整行点不了的，焦点只会在行尾的按钮上，行自己不反色
                .then(if (onClick != null) fill.paint.combinedClickable(onClick = onClick) else Modifier)
                // 选中只靠底色表现（双栏左栏、分类列表），读屏要读出“已选择”
                .then(if (selected) Modifier.semantics { this.selected = true } else Modifier)
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when {
                leading != null -> leading()
                icon != null -> ToneIcon(icon, iconTone)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                    overflow = if (singleLine) TextOverflow.Ellipsis else TextOverflow.Clip,
                    color = when {
                        danger -> MaterialTheme.colorScheme.error
                        selected -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                )
                if (summary.isNotBlank()) {
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = if (singleLine) 1 else Int.MAX_VALUE,
                        overflow = if (singleLine) TextOverflow.Ellipsis else TextOverflow.Clip,
                        color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                below?.invoke()
            }
            if (value.isNotBlank()) {
                Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
            }
            trailing?.invoke(this)
            if (showChevron && trailing == null) {
                Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 开关行：整行可点，读屏角色是开关。 */
@Composable
fun SwitchRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
    summary: String = "",
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    ListRow(
        title = title,
        index = index,
        count = count,
        onClick = if (enabled) ({ onCheckedChange(!checked) }) else null,
        // Switch 的 onCheckedChange 为 null 时不带开关状态语义，读屏的开 / 关要由整行提供
        modifier = modifier.semantics {
            role = Role.Switch
            toggleableState = ToggleableState(checked)
        },
        icon = icon,
        summary = summary,
        showChevron = false,
        trailing = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

enum class IconTone { Primary, Secondary, Tertiary, Error }

@Composable
fun ToneIcon(icon: ImageVector, tone: IconTone = IconTone.Secondary, size: Dp = 40.dp) {
    val (bg, fg) = when (tone) {
        IconTone.Primary -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        IconTone.Secondary -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        IconTone.Tertiary -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        IconTone.Error -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
    }
    Box(Modifier.size(size).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Icon(icon, null, Modifier.size(size * 0.55f), tint = fg)
    }
}
