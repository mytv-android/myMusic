package com.github.mytv.music.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 等布局真正挂上焦点目标后再请求；电视窗口、懒加载列表和 Dialog 首次组合都可能比 effect 晚一帧。
 * 按帧数给重试预算而不是短墙钟：启动或首帧卡顿时单帧可能卡 1–2 秒，墙钟超时会被一帧吃光，
 * 弹窗内容刚挂上时循环已经退出，焦点就落空了。[timeoutMs] 只做兜底，避免内容始终没挂载时留下永久帧循环。
 */
internal suspend fun FocusRequester.requestFocusWithRetry(timeoutMs: Long = 10_000L, maxFrames: Int = 180) {
    withFrameNanos { }
    var frames = 0
    withTimeoutOrNull(timeoutMs) {
        while (frames < maxFrames) {
            if (runCatching { requestFocus() }.getOrDefault(false)) return@withTimeoutOrNull
            frames++
            withFrameNanos { }
        }
    }
}

/**
 * 电视遥控器：单行输入框把方向键当光标移动吃掉（上 → 行首、下 → 行尾），焦点进了输入框
 * 就再也挪不到相邻字段和按钮。上下键改成换焦点，左右键仍留给光标；非电视原样返回。
 */
@Composable
fun Modifier.tvFieldFocusExit(): Modifier {
    if (!LocalAppWindow.current.isTv) return this
    val focus = LocalFocusManager.current
    return onPreviewKeyEvent { event ->
        when (event.key) {
            Key.DirectionUp, Key.DirectionDown -> {
                if (event.type == KeyEventType.KeyDown) {
                    focus.moveFocus(if (event.key == Key.DirectionUp) FocusDirection.Up else FocusDirection.Down)
                }
                true
            }
            else -> false
        }
    }
}

/**
 * 遥控器焦点：放大 4% 并画一圈 3dp 主色描边。只在电视上生效，放大用 draw 阶段的变换，不触发组合和布局。
 * 用 Modifier.Node 而不是 composed/内联动画：节点可复用，缩放值只在绘制时读取。
 */
@Composable
fun Modifier.tvFocusRing(shape: Shape = RoundedCornerShape(16.dp), scale: Float = 1.04f): Modifier {
    if (!LocalAppWindow.current.isTv) return this
    return this then TvFocusElement(
        shape = shape,
        scale = scale,
        ring = MaterialTheme.colorScheme.primary,
        spec = MaterialTheme.motionScheme.fastSpatialSpec(),
        onFocused = null,
    )
}

/** 电视卡片焦点：放大更明显（8%），用于海报和横向卡片行。 */
@Composable
fun Modifier.tvCardFocus(shape: Shape = RoundedCornerShape(20.dp), onFocused: () -> Unit = {}): Modifier {
    if (!LocalAppWindow.current.isTv) return this
    return this then TvFocusElement(
        shape = shape,
        scale = 1.08f,
        ring = MaterialTheme.colorScheme.primary,
        spec = MaterialTheme.motionScheme.fastSpatialSpec(),
        onFocused = onFocused,
    )
}

/** 遥控器能停的一个控件。挂了焦点框的都算；电视内容区丢了焦点时靠它找就近的一项。 */
internal interface TvFocusTarget {
    /** 在 [root] 里看得见的部分；还没排版时是 null。 */
    fun boundsIn(root: LayoutCoordinates): Rect?

    /** 把焦点给它。不可用、里面没有可聚焦的东西时返回 false。 */
    fun takeFocus(): Boolean

    /** 遍历用的 key。 */
    companion object
}

private data class TvFocusElement(
    val shape: Shape,
    val scale: Float,
    val ring: Color,
    val spec: AnimationSpec<Float>,
    val onFocused: (() -> Unit)?,
) : ModifierNodeElement<TvFocusNode>() {
    override fun create() = TvFocusNode(shape, scale, ring, spec, onFocused)

    override fun update(node: TvFocusNode) {
        node.shape = shape
        node.targetScale = scale
        node.ring = ring
        node.spec = spec
        node.onFocused = onFocused
    }
}

private class TvFocusNode(
    var shape: Shape,
    var targetScale: Float,
    var ring: Color,
    var spec: AnimationSpec<Float>,
    var onFocused: (() -> Unit)?,
) : Modifier.Node(), FocusEventModifierNode, DrawModifierNode, FocusRequesterModifierNode, TraversableNode, TvFocusTarget {
    override val traverseKey: Any get() = TvFocusTarget

    private val animated = Animatable(1f)
    private var focused = false

    // 轮廓和描边只随尺寸、形状、密度、布局方向变化；缩放动画帧直接复用
    private var cachedOutline: Outline? = null
    private var cachedStroke: Stroke? = null
    private var cachedShape: Shape? = null
    private var cachedSize: Size = Size.Zero
    private var cachedLayoutDirection: LayoutDirection? = null
    private var cachedOutlineDensity: Float = Float.NaN
    private var cachedOutlineFontScale: Float = Float.NaN
    private var cachedStrokeDensity: Float = Float.NaN

    override fun boundsIn(root: LayoutCoordinates): Rect? {
        if (!isAttached) return null
        val own = requireLayoutCoordinates()
        return if (own.isAttached) root.localBoundingBoxOf(own) else null
    }

    override fun takeFocus(): Boolean = isAttached && requestFocus()

    override fun onFocusEvent(focusState: FocusState) {
        val now = focusState.isFocused || focusState.hasFocus
        if (now == focused) return
        focused = now
        if (now) onFocused?.invoke()
        coroutineScope.launch { animated.animateTo(if (now) targetScale else 1f, spec) }
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val current = animated.value
        scale(current, current) {
            this@draw.drawContent()
            if (focused) {
                val density = this.density
                val fontScale = this.fontScale
                if (cachedStroke == null || cachedStrokeDensity != density) {
                    cachedStroke = Stroke(width = 3.dp.toPx())
                    cachedStrokeDensity = density
                }
                val outline = if (
                    cachedOutline == null ||
                    cachedSize != size ||
                    cachedLayoutDirection != layoutDirection ||
                    cachedOutlineDensity != density ||
                    cachedOutlineFontScale != fontScale ||
                    cachedShape != shape
                ) {
                    shape.createOutline(size, layoutDirection, this).also {
                        cachedOutline = it
                        cachedShape = shape
                        cachedSize = size
                        cachedLayoutDirection = layoutDirection
                        cachedOutlineDensity = density
                        cachedOutlineFontScale = fontScale
                    }
                } else {
                    cachedOutline!!
                }
                drawOutline(outline, ring, style = cachedStroke!!)
            }
        }
    }
}
