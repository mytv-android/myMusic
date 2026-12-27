package com.github.mytv.music.ui.tv

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.getFocusedRect
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.traverseDescendants
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.components.TvFocusTarget
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.math.max
import kotlin.math.min

/**
 * 电视内容区的焦点兜底。
 *
 * 手上的控件被销毁或禁用时（清除后按钮变灰、开关把整行挪到另一组、跳到别的设置分区、换页），Compose 只会清空焦点，
 * 系统随即从根上按“向下”重新分配一次，第一个接到的总是导航抽屉：按一下确定，侧边栏就弹出来盖住内容。
 * 这里把这次分配从抽屉截下来（[divertFromRail]），先停在内容区里一个看不见的落脚点上；页面自己有安排
 * （请求了焦点）就听页面的，没有就由 [TvContentFocusAnchor] 交给丢焦点的地方就近的一项。
 * 用户自己按左键进抽屉不受影响。
 *
 * [page] 是当前页的标识：换了页，旧页面上的位置就不作数，从页面开头找。
 */
@Stable
internal class TvContentFocus(private val page: () -> Any?) {
    val group = FocusRequester()
    internal val anchor = FocusRequester()

    /** 焦点在内容区里，包括停在落脚点上。 */
    var focused by mutableStateOf(false)
        private set

    /** 焦点停在落脚点上，还没有真正的控件接手。 */
    var parked by mutableStateOf(false)
        private set

    /** 最后拿着焦点的是内容区（不是抽屉）。焦点已经落空时也保留，用来判断该不该收回来。 */
    var owned = false
        private set

    internal var anchorEnabled by mutableStateOf(false)
        private set

    /** 收回焦点时先还给离开前聚焦的那一项：返回上一页、关掉盖在上面的整页时用。 */
    private var restore = false

    internal val keys = MutableStateFlow(0)
    internal var node: TvContentGroupNode? = null
    private var lastRect: Rect? = null
    private var lastPage: Any? = null

    /** 丢焦点的地方；已经换了页就没有。 */
    private val lost: Rect? get() = lastRect?.takeIf { lastPage == page() }

    /** 记下手上这一项的位置；控件没了之后就问不到了，所以每次按键前后都记。 */
    internal fun capture() {
        if (parked) return
        lastRect = node?.focusedRect() ?: return
        lastPage = page()
    }

    /** 离开当前页之前记下正聚焦的那一项，返回时回到它。 */
    fun save() {
        runCatching { group.saveFocusedChild() }
    }

    /**
     * 焦点要进抽屉时先问这里，返回 true 表示已经转给内容区。
     * 只截系统的重新分配：内容区刚丢了焦点、方向是系统固定用的“向下”。
     */
    fun divertFromRail(direction: FocusDirection): Boolean {
        if (direction == FocusDirection.Down && owned && !focused && park()) return true
        owned = false
        return false
    }

    private fun park(): Boolean {
        anchorEnabled = true
        val taken = runCatching { anchor.requestFocus() }.getOrDefault(false)
        if (!taken) anchorEnabled = false
        return taken
    }

    /** 返回上一页时调用：焦点落空后先试着还给离开时的那一项。 */
    fun restoreOnReturn() {
        restore = true
    }

    /** 返回的转场结束后调用：系统没有重新分配焦点就自己停过去；页面已经拿到焦点，之后再丢就不算返回了。 */
    fun finishReturn() {
        when {
            !owned -> Unit
            !focused -> park()
            !parked -> restore = false
        }
    }

    internal fun restoreSaved(): Boolean {
        if (!restore) return false
        restore = false
        return runCatching { group.restoreFocusedChild() }.getOrDefault(false)
    }

    /** 页面没有安排焦点时，交给就近的一项。都聚焦不了（还在加载）就留在落脚点，等下一次方向键（[onKey]）。 */
    internal fun settle() {
        val targets = node?.targets().orEmpty()
        val order = lost?.let { nearestTo(it, targets.map { t -> t.first }) }
            // 新页面：从左上角开始的第一项
            ?: targets.indices.sortedWith(compareBy({ targets[it].first.top }, { targets[it].first.left }))
        order.any { targets[it].second.takeFocus() }
    }

    /** 停在落脚点上时方向键由这里接：落脚点不在任何列表里，系统的方向搜索从它出发什么都找不到。 */
    internal fun onKey(event: KeyEvent): Boolean {
        if (!parked) {
            capture()
            keys.value++
            return false
        }
        if (event.type != KeyEventType.KeyDown) return false
        val direction = when (event.key) {
            Key.DirectionUp -> FocusDirection.Up
            Key.DirectionDown -> FocusDirection.Down
            Key.DirectionLeft -> FocusDirection.Left
            Key.DirectionRight -> FocusDirection.Right
            else -> return false
        }
        val targets = node?.targets().orEmpty()
        return toward(direction, lost ?: PageStart, targets.map { it.first }).any { targets[it].second.takeFocus() }
    }

    internal fun onGroupFocus(hasFocus: Boolean) {
        focused = hasFocus
        if (!hasFocus) return
        owned = true
        if (!anchorEnabled) restore = false
    }

    internal fun onAnchorFocus(isFocused: Boolean) {
        parked = isFocused
        if (!isFocused) anchorEnabled = false
    }

    private companion object {
        val PageStart = Rect(0f, 0f, 1f, 1f)
    }
}

private fun overlap(a1: Float, a2: Float, b1: Float, b2: Float): Float = min(a2, b2) - max(a1, b1)

/**
 * [candidates] 里离 [lost] 近的在前：先是占着同一块地方的（按钮换成了别的、下一行顶了上来），
 * 再是同一列里上下最近的，一样近时取下面那个。不在同一列的不要：双栏设置里跳到左栏会把右栏切走。
 */
internal fun nearestTo(lost: Rect, candidates: List<Rect>): List<Int> {
    fun area(r: Rect) =
        overlap(lost.left, lost.right, r.left, r.right).coerceAtLeast(0f) *
            overlap(lost.top, lost.bottom, r.top, r.bottom).coerceAtLeast(0f)
    fun gap(r: Rect) = if (r.top >= lost.bottom) r.top - lost.bottom else lost.top - r.bottom
    return candidates.indices
        .filter { overlap(lost.left, lost.right, candidates[it].left, candidates[it].right) > 0f }
        .sortedWith(
            compareBy(
                { -area(candidates[it]) },
                { gap(candidates[it]) },
                { -candidates[it].top },
            ),
        )
}

/** 从 [from] 往 [direction] 走能到的 [candidates]，近的在前；正对着的优先于斜着的。 */
internal fun toward(direction: FocusDirection, from: Rect, candidates: List<Rect>): List<Int> {
    val vertical = direction == FocusDirection.Up || direction == FocusDirection.Down
    val sign = if (direction == FocusDirection.Down || direction == FocusDirection.Right) 1f else -1f
    fun ahead(r: Rect) = sign * if (vertical) r.center.y - from.center.y else r.center.x - from.center.x
    fun aside(r: Rect) = max(
        0f,
        -if (vertical) overlap(from.left, from.right, r.left, r.right) else overlap(from.top, from.bottom, r.top, r.bottom),
    )
    return candidates.indices
        .filter { ahead(candidates[it]) > 0f }
        .sortedWith(compareBy({ aside(candidates[it]) > 0f }, { ahead(candidates[it]) + aside(candidates[it]) }))
}

/** 挂在内容区最外层，代替 focusGroup。 */
internal fun Modifier.tvContentFocus(focus: TvContentFocus): Modifier = this
    .onPreviewKeyEvent(focus::onKey)
    .focusRequester(focus.group)
    .onFocusChanged { focus.onGroupFocus(it.hasFocus) }
    .focusProperties {
        // 按左键进抽屉再按右键回来时，回到刚才聚焦的那一项；页面主动 requestFocus 时别被旧焦点顶掉
        onEnter = {
            if (requestedFocusDirection != FocusDirection.Enter) focus.group.restoreFocusedChild()
        }
        // 播放页这类整页盖上来时也走这里，关掉后要回到这一项
        onExit = {
            focus.save()
            focus.restoreOnReturn()
        }
    }
    .then(TvContentGroupElement(focus))

/**
 * 落脚点：内容区左上角 1dp，看不见，平时不可聚焦，不参与方向键的焦点搜索。
 * [transitioning] 为真时页面转场还没结束，先等新页面排好。
 */
@Composable
internal fun TvContentFocusAnchor(focus: TvContentFocus, transitioning: () -> Boolean) {
    val windowInfo = LocalWindowInfo.current
    val busy = rememberUpdatedState(transitioning)
    LaunchedEffect(focus) {
        // 按键之后列表还会滚一小段，停稳了再记一次位置
        focus.keys.collectLatest {
            delay(400)
            focus.capture()
        }
    }
    LaunchedEffect(focus, focus.parked) {
        if (!focus.parked) return@LaunchedEffect
        withFrameNanos { }
        var frames = 0
        while (busy.value() && frames < 180) {
            withFrameNanos { }
            frames += 1
        }
        // 弹窗、下拉菜单开着时焦点在它们的窗口里，等关掉再收；这期间背后不画焦点框
        snapshotFlow { windowInfo.isWindowFocused }.first { it }
        withFrameNanos { }
        if (focus.restoreSaved()) return@LaunchedEffect
        // 页面自己的安排优先（「我的」延迟 120ms 才请求默认焦点）；请求到了 parked 变假，这里随之取消
        delay(200)
        focus.settle()
    }
    Box(
        Modifier
            .size(1.dp)
            .focusRequester(focus.anchor)
            .onFocusChanged { focus.onAnchorFocus(it.isFocused) }
            .focusProperties { canFocus = focus.anchorEnabled }
            .focusGroup(),
    )
}

private data class TvContentGroupElement(val focus: TvContentFocus) : ModifierNodeElement<TvContentGroupNode>() {
    override fun create() = TvContentGroupNode(focus)

    override fun update(node: TvContentGroupNode) = node.bind(focus)
}

/** 和 focusGroup 一样自己不可聚焦，另外能报出里面聚焦的那一项、所有能聚焦的控件在内容区里的位置。 */
internal class TvContentGroupNode(private var focus: TvContentFocus) : DelegatingNode() {
    private val target = delegate(FocusTargetModifierNode(Focusability.Never))

    override fun onAttach() {
        focus.node = this
    }

    override fun onDetach() {
        if (focus.node === this) focus.node = null
    }

    fun bind(next: TvContentFocus) {
        if (next === focus) return
        if (focus.node === this) focus.node = null
        focus = next
        focus.node = this
    }

    fun focusedRect(): Rect? = if (isAttached) runCatching { target.getFocusedRect() }.getOrNull() else null

    /** 看得见的控件；滚出屏幕、还没排版的不算。 */
    fun targets(): List<Pair<Rect, TvFocusTarget>> {
        if (!isAttached) return emptyList()
        val root = requireLayoutCoordinates()
        val found = mutableListOf<Pair<Rect, TvFocusTarget>>()
        traverseDescendants(TvFocusTarget) { node ->
            if (node is TvFocusTarget) {
                node.boundsIn(root)?.takeIf { it.width > 0f && it.height > 0f }?.let { found += it to node }
            }
            TraversableNode.Companion.TraverseDescendantsAction.ContinueTraversal
        }
        return found
    }
}
