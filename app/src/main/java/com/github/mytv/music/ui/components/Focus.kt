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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.boundingRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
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
import androidx.compose.ui.node.TraversableNode.Companion.TraverseDescendantsAction
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.traverseAncestors
import androidx.compose.ui.node.traverseDescendants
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

/** 亮色焦点框的宽度。3 米外看 1080p 电视，再细就和普通描边分不开。 */
private val TvFocusRingWidth = 4.dp

/** 焦点框内侧的深色缝：框压在主色按钮、浅色封面上时靠它和底下的内容分开。 */
private val TvFocusGapWidth = 2.dp

/** 焦点停在行内按钮（⋮、排序箭头）上时，外面那一行只留这么宽、这么淡的一圈，整行和按钮不会同时像光标。 */
private val TvFocusOuterWidth = 1.5.dp
private const val TV_FOCUS_OUTER_ALPHA = 0.45f

/**
 * 电视焦点框的颜色。故意不用主题色：主题色跟着封面变，按钮、选中项、正在播放的行都是同一个颜色，
 * 框画上去分不出来。白色会和满屏的白字、浅色封面混在一起，所以固定用亮黄，别处不用这个颜色。
 */
internal val TvFocusColor = Color(0xFFFFD600)
internal val TvFocusGapColor = Color.Black

/**
 * 遥控器焦点：放大 4%，沿控件内侧画一圈亮框加一道深色缝。只在电视上生效，放大用 draw 阶段的变换，不触发组合和布局。
 * 用 Modifier.Node 而不是 composed/内联动画：节点可复用，缩放值只在绘制时读取。
 */
@Composable
fun Modifier.tvFocusRing(shape: Shape = RoundedCornerShape(16.dp), scale: Float = 1.04f): Modifier {
    if (!LocalAppWindow.current.isTv) return this
    return this then TvFocusElement(
        shape = shape,
        scale = scale,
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
    val spec: AnimationSpec<Float>,
    val onFocused: (() -> Unit)?,
) : ModifierNodeElement<TvFocusNode>() {
    override fun create() = TvFocusNode(shape, scale, spec, onFocused)

    override fun update(node: TvFocusNode) {
        node.shape = shape
        node.targetScale = scale
        node.spec = spec
        node.onFocused = onFocused
    }
}

private class TvFocusNode(
    var shape: Shape,
    var targetScale: Float,
    var spec: AnimationSpec<Float>,
    var onFocused: (() -> Unit)?,
) : Modifier.Node(), FocusEventModifierNode, DrawModifierNode, FocusRequesterModifierNode, TraversableNode, TvFocusTarget {
    override val traverseKey: Any get() = TvFocusTarget

    private val animated = Animatable(1f)
    private var focused = false

    // 轮廓和描边只随尺寸、形状、密度、布局方向变化；缩放动画帧直接复用。
    // 任意路径不缓存：轮播项的遮罩形状是同一个实例，路径跟着滚动变
    private var rings: FocusRings? = null
    private var cachedShape: Shape? = null
    private var cachedSize: Size = Size.Zero
    private var cachedLayoutDirection: LayoutDirection? = null
    private var cachedDensity: Float = Float.NaN
    private var cachedFontScale: Float = Float.NaN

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
        // 焦点在行和行内按钮之间移动时，外面那一行自己的焦点状态不变，要由里面这个通知它换画法
        traverseAncestors { outer ->
            outer.invalidateDraw()
            true
        }
    }

    /** 焦点其实在里面另一个带框的控件上（行里的 ⋮、输入框里的清空）。 */
    private fun innerFocused(): Boolean {
        var found = false
        traverseDescendants { inner ->
            found = inner.focused
            if (found) TraverseDescendantsAction.CancelTraversal else TraverseDescendantsAction.ContinueTraversal
        }
        return found
    }

    override fun ContentDrawScope.draw() {
        val current = animated.value
        scale(current, current) {
            this@draw.drawContent()
            if (!focused) return@scale
            val rings = ringsFor(this@draw)
            if (innerFocused()) {
                drawOutline(rings.outer, TvFocusColor, alpha = TV_FOCUS_OUTER_ALPHA, style = rings.outerStroke)
            } else {
                drawOutline(rings.gap, TvFocusGapColor, style = rings.gapStroke)
                drawOutline(rings.ring, TvFocusColor, style = rings.ringStroke)
            }
        }
    }

    private fun ringsFor(scope: ContentDrawScope): FocusRings {
        rings?.let {
            if (
                cachedShape == shape &&
                cachedSize == scope.size &&
                cachedLayoutDirection == scope.layoutDirection &&
                cachedDensity == scope.density &&
                cachedFontScale == scope.fontScale
            ) return it
        }
        val outline = shape.createOutline(scope.size, scope.layoutDirection, scope)
        return with(scope) {
            val ring = TvFocusRingWidth.toPx()
            // 缝往框底下多垫 1px，两圈抗锯齿的边之间不漏出底色
            val gap = TvFocusGapWidth.toPx() + 1f
            val outer = TvFocusOuterWidth.toPx()
            FocusRings(
                ring = outline.inset(ring / 2),
                ringStroke = Stroke(ring),
                gap = outline.inset(ring - 1f + gap / 2),
                gapStroke = Stroke(gap),
                outer = outline.inset(outer / 2),
                outerStroke = Stroke(outer),
            )
        }.also {
            rings = it.takeIf { outline !is Outline.Generic }
            cachedShape = shape
            cachedSize = scope.size
            cachedLayoutDirection = scope.layoutDirection
            cachedDensity = scope.density
            cachedFontScale = scope.fontScale
        }
    }
}

private class FocusRings(
    val ring: Outline,
    val ringStroke: Stroke,
    val gap: Outline,
    val gapStroke: Stroke,
    val outer: Outline,
    val outerStroke: Stroke,
)

/**
 * 整个轮廓往里收 [by]：描边以轮廓为中线，收进去才不会画到控件外面，被紧挨着的下一行盖掉。
 * 圆角半径跟着减小，内外两圈保持同心。任意路径没法直接收，按中心缩小近似。
 */
internal fun Outline.inset(by: Float): Outline {
    val limit = by.coerceAtMost(minOf(bounds.width, bounds.height) / 2)
    return when (this) {
        is Outline.Rectangle -> Outline.Rectangle(rect.deflate(limit))
        is Outline.Rounded -> Outline.Rounded(
            RoundRect(
                rect = roundRect.boundingRect.deflate(limit),
                topLeft = roundRect.topLeftCornerRadius.shrink(limit),
                topRight = roundRect.topRightCornerRadius.shrink(limit),
                bottomRight = roundRect.bottomRightCornerRadius.shrink(limit),
                bottomLeft = roundRect.bottomLeftCornerRadius.shrink(limit),
            ),
        )
        is Outline.Generic -> {
            val box = path.getBounds()
            if (box.width <= 0f || box.height <= 0f) return this
            Outline.Generic(
                Path().apply {
                    addPath(path)
                    transform(
                        Matrix().apply {
                            translate(box.center.x, box.center.y)
                            scale(1f - 2 * limit / box.width, 1f - 2 * limit / box.height)
                            translate(-box.center.x, -box.center.y)
                        },
                    )
                },
            )
        }
    }
}

private fun CornerRadius.shrink(by: Float) = CornerRadius((x - by).coerceAtLeast(0f), (y - by).coerceAtLeast(0f))
