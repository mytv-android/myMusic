package com.github.mytv.music.ui.components

import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.material3.RippleDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.invalidateDraw
import com.github.mytv.music.ui.theme.LocalTvFocusScheme

/**
 * 焦点落上来就整块反色的控件：电视上的按钮、列表行、标签都套它。
 *
 * Google TV 的焦点规范里，能按的控件靠「底色 + 内容色一起换」表示焦点，深色界面上变成一块浅灰、深色字，
 * 只有图片卡片才描边。这里的做法是焦点在时把 [content] 里的 MaterialTheme 换成同种子色的浅色版
 * （[LocalTvFocusScheme]）：里面照常从主题取色的文字、图标、开关、小标签全部跟着换，不用逐个写焦点色。
 *
 * 因此颜色要在 [content] 里面取；在外面先取好再带进来的，焦点落上来时不会变，浅底上会看不清。
 * 焦点停在里面另一个按钮（行尾的 ⋮）上时不算这个控件的焦点，保持原样。
 */
@Composable
fun TvFocusFill(content: @Composable (fill: TvFill) -> Unit) {
    if (!LocalAppWindow.current.isTv) {
        content(TvFill.None)
        return
    }
    var focused by remember { mutableStateOf(false) }
    val base = MaterialTheme.colorScheme
    val scheme = if (focused) LocalTvFocusScheme.current.value else base
    val contentColor = if (focused) scheme.onSurface else LocalContentColor.current
    val textStyle = LocalTextStyle.current
    val onFocused = remember { { now: Boolean -> focused = now } }
    val fill = remember(focused, scheme.surface) {
        TvFill(
            focused = focused,
            paint = TvFocusFillElement(scheme.surface, onFocused),
            observe = TvFocusFillElement(Color.Unspecified, onFocused),
        )
    }
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalContentColor provides contentColor,
            // MaterialTheme 会把文字样式重置成 bodyLarge，换回外面原来的
            LocalTextStyle provides textStyle,
            LocalRippleConfiguration provides NoFocusRipple,
            LocalSchemeOutsideFill provides base,
        ) {
            content(fill)
        }
    }
}

/** 最近一层 [TvFocusFill] 外面的配色；不在里面时是 null。 */
private val LocalSchemeOutsideFill = staticCompositionLocalOf<ColorScheme?> { null }

/** 写在反色控件里面的菜单等弹出层套它：控件停着焦点、正反着色时，弹出层仍用页面自己的配色。 */
@Composable
internal fun OutsideTvFocusFill(content: @Composable () -> Unit) {
    val scheme = LocalSchemeOutsideFill.current ?: return content()
    val textStyle = LocalTextStyle.current
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalContentColor provides scheme.onSurface,
            LocalTextStyle provides textStyle,
            content = content,
        )
    }
}

/** [TvFocusFill] 交给内容的焦点状态和修饰符，[paint]、[observe] 二选一挂在可聚焦的那一层外面。 */
@Immutable
class TvFill internal constructor(
    val focused: Boolean,
    /** 放在 `clip`、`background` 之后、`clickable` 之前：焦点在时盖一层焦点底色。 */
    val paint: Modifier,
    /** 只跟踪焦点、不画底色：给自己有容器色参数的组件（Surface、Button），焦点在时容器色传 `colorScheme.surface`。 */
    val observe: Modifier,
) {
    internal companion object {
        /** 不是电视：什么都不做。 */
        val None = TvFill(focused = false, paint = Modifier, observe = Modifier)
    }
}

/** 已经整块反色，再叠 M3 的焦点状态层只会把底色弄脏；按下、悬停、拖动仍是默认值。 */
@Suppress("DEPRECATION")
private val NoFocusRipple = RippleConfiguration(
    rippleAlpha = RippleAlpha(
        draggedAlpha = RippleDefaults.RippleAlpha.draggedAlpha,
        focusedAlpha = 0f,
        hoveredAlpha = RippleDefaults.RippleAlpha.hoveredAlpha,
        pressedAlpha = RippleDefaults.RippleAlpha.pressedAlpha,
    ),
)

private data class TvFocusFillElement(
    val color: Color,
    val onFocused: (Boolean) -> Unit,
) : ModifierNodeElement<TvFocusFillNode>() {
    override fun create() = TvFocusFillNode(color, onFocused)

    override fun update(node: TvFocusFillNode) {
        node.color = color
        node.onFocused = onFocused
    }
}

internal class TvFocusFillNode(
    var color: Color,
    var onFocused: (Boolean) -> Unit,
) : Modifier.Node(), FocusEventModifierNode, DrawModifierNode, TraversableNode {
    override val traverseKey: Any get() = TvFocusFillNode

    var focused = false
        private set

    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.isFocused == focused) return
        focused = focusState.isFocused
        onFocused(focused)
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        if (focused && color != Color.Unspecified) drawRect(color)
        drawContent()
    }

    /** 遍历用的 key。 */
    companion object
}
