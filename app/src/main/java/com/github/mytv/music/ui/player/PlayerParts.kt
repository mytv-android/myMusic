package com.github.mytv.music.ui.player

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import com.github.mytv.music.ui.player.share.LocalLyricPickProbe
import com.github.mytv.music.ui.player.share.lyricPickTarget
import com.github.mytv.music.ui.player.share.pickShareAction
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.ui.LyricLine
import com.github.mytv.music.ui.ParsedLyrics
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.distinctKeys
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.theme.BlurMode
import com.github.mytv.music.ui.theme.LocalAppearance
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** 控件 4 秒无操作后隐藏，播放和暂停一样。任意按下或按键唤醒；电视上唤醒的那一下不触发按键动作。 */
@Stable
class IdleState {
    var idle by mutableStateOf(false)
        internal set
    /** 是否允许进入空闲；读屏开着时为 false，此时返回键也不该只收起控件。 */
    var canAutoHide by mutableStateOf(true)
        internal set
    internal var tick by mutableLongStateOf(0L)

    fun poke() {
        idle = false
        tick++
    }

    /** 返回键在控制栏亮着时的处理：只收起控件，不退出播放页。 */
    fun sleep() {
        if (canAutoHide) idle = true
    }
}

/**
 * 计时与是否在播放无关：暂停、播放失败时控制栏同样淡出，按确认键或点一下屏幕再调出。
 * [holdAwake] 为 true 时不进入空闲：播放页上开着队列、定时、换源这类面板时，面板是单独的窗口，里面的按键到不了
 * 播放页的唤醒逻辑；照样计时的话环境模式会在面板后面开始，焦点也被挪到看不见的占位上，关掉面板后回不到原来的按钮。
 */
@Composable
fun rememberIdleState(holdAwake: Boolean = false, timeoutMs: Long = 4_000L, forceIdle: Boolean = false): IdleState {
    val state = remember { IdleState() }
    val screenReader = rememberScreenReaderOn()
    LaunchedEffect(state.tick, screenReader, holdAwake, forceIdle) {
        // 读屏用户看不到控件淡入淡出，隐藏后焦点会落到看不见的地方，所以不进入空闲
        state.canAutoHide = !screenReader
        // [forceIdle]：直接进空闲、不计时（电视开着歌词动画面板时整屏给舞台）；变回 false 时重新计时
        if (forceIdle && !screenReader) {
            state.idle = true
            return@LaunchedEffect
        }
        state.idle = false
        if (!screenReader && !holdAwake) {
            delay(timeoutMs)
            state.idle = true
        }
    }
    return state
}

/**
 * 是否开着读屏（TalkBack 等），开关变化时实时更新。
 *
 * 只认真正靠触摸探索 / 读屏焦点导航的无障碍服务：自动点击、随选朗读这类辅助 App 也常声明“会语音反馈”，
 * 按语音反馈判断的话它们一开，播放页就再也不会进入空闲。触摸探索开着、或服务声明了触摸探索模式，
 * 才说明用户是在看不见画面的情况下导航。
 */
@Composable
fun rememberScreenReaderOn(): Boolean {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager }
    fun spoken(): Boolean {
        val m = manager ?: return false
        if (!m.isEnabled) return false
        if (m.isTouchExplorationEnabled) return true
        return m.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_SPOKEN)
            .any { it.flags and AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE != 0 }
    }
    var on by remember { mutableStateOf(spoken()) }
    DisposableEffect(manager) {
        val state = AccessibilityManager.AccessibilityStateChangeListener { on = spoken() }
        val touch = AccessibilityManager.TouchExplorationStateChangeListener { on = spoken() }
        manager?.addAccessibilityStateChangeListener(state)
        manager?.addTouchExplorationStateChangeListener(touch)
        onDispose {
            manager?.removeAccessibilityStateChangeListener(state)
            manager?.removeTouchExplorationStateChangeListener(touch)
        }
    }
    return on
}

/**
 * 电视全屏歌词页（环境模式，控制条已淡出）直接用遥控器控制播放：上下键切歌、左右键快退快进。
 * 开启长按快捷操作后，短按松开时生效；按住则打开快捷面板，不再先切歌或连续快进。
 * 控制条亮着时不在这里接管：那时焦点在按钮上，方向键照旧在按钮间走。
 */
internal enum class TvTransport { Previous, Next, SeekBack, SeekForward }

/**
 * 方向键在电视全屏歌词页里的一步动作；null 表示这个按键不归这里管。
 * 切歌只在短按松开时生效一次；快退快进每次短按走一步。
 */
internal fun tvTransportOf(key: Key, repeatCount: Int): TvTransport? = when (key) {
    Key.DirectionUp -> if (repeatCount == 0) TvTransport.Previous else null
    Key.DirectionDown -> if (repeatCount == 0) TvTransport.Next else null
    Key.DirectionLeft -> TvTransport.SeekBack
    Key.DirectionRight -> TvTransport.SeekForward
    else -> null
}

/** 播放页长按方向键的快捷入口。上键的播放队列面板里同时能进海报墙。 */
internal enum class PlayerLongPressAction { Queue, Quality, Comments, Source }

internal fun playerLongPressActionOf(key: Key): PlayerLongPressAction? = when (key) {
    Key.DirectionUp -> PlayerLongPressAction.Queue
    Key.DirectionDown -> PlayerLongPressAction.Quality
    Key.DirectionLeft -> PlayerLongPressAction.Comments
    Key.DirectionRight -> PlayerLongPressAction.Source
    else -> null
}

/** 一次方向键按压的结果：忽略、消费但不动作、短按、长按。 */
internal enum class DirectionalPressResult { Ignore, Consume, Short, Long }

/**
 * 方向键短按 / 长按状态机。第一次按下只记录，松开才算短按；环境模式在第一次自动重复时算长按
 * （部分遥控器不带 [android.view.KeyEvent.isLongPress] 标志），控制条亮着时可把阈值调为不认普通重复。
 * 长按后的重复和松开只消费、不再动作；[downTime] 用来识别面板窗口拿走 KeyUp 后的下一次全新按下。
 */
internal class DirectionalPress {
    private var trackedKey: Key? = null
    private var downTime: Long? = null
    private var longFired = false

    fun isTracking(key: Key): Boolean = trackedKey == key

    fun isLongPressFired(): Boolean = longFired

    fun onDown(
        key: Key,
        repeatCount: Int,
        longPress: Boolean,
        downTime: Long = 0L,
        repeatLongPressThreshold: Int = 1,
    ): DirectionalPressResult {
        if (playerLongPressActionOf(key) == null) return DirectionalPressResult.Ignore
        // 长按后面板窗口可能拿走 KeyUp；下一次全新的按下（downTime 变了）必须重新开始
        if (trackedKey != key || (downTime > 0L && this.downTime != downTime)) {
            trackedKey = key
            this.downTime = downTime.takeIf { it > 0L }
            longFired = false
        }
        if (!longFired && (longPress || repeatCount >= repeatLongPressThreshold)) {
            longFired = true
            return DirectionalPressResult.Long
        }
        return DirectionalPressResult.Consume
    }

    fun onUp(key: Key): DirectionalPressResult {
        if (trackedKey != key) return DirectionalPressResult.Ignore
        val result = if (longFired) DirectionalPressResult.Consume else DirectionalPressResult.Short
        trackedKey = null
        downTime = null
        longFired = false
        return result
    }

    /** 焦点离开播放页、页面被切走时丢掉按到一半的键。 */
    fun cancel() {
        trackedKey = null
        downTime = null
        longFired = false
    }
}

/** 快退快进一步的毫秒数，和进度条上聚焦时的左右键同一步长。 */
internal const val TvSeekStepMs = 10_000L

/** 快退快进的目标位置：夹在 0 和 [duration] 之间（时长未知时只夹下界；直播由调用方挡住）。 */
internal fun seekStepTarget(position: Long, stepMs: Long, duration: Long): Long {
    val target = (position + stepMs).coerceAtLeast(0L)
    return if (duration > 0) target.coerceAtMost(duration) else target
}

/**
 * 电视全屏歌词页快退快进的浮层提示：记下最近一次的毫秒数和第几次（[tick] 每次 +1，用来重新开始收起计时），
 * 由电视播放页里的提示浮层消费。
 */
@Stable
class SeekHint {
    /** 最近一次快退快进的毫秒数：正前进、负后退。 */
    var deltaMs by mutableLongStateOf(0L)
        internal set
    /** 第几次操作；0 表示还没有提示过。 */
    var tick by mutableLongStateOf(0L)
        internal set

    internal fun show(deltaMs: Long) {
        this.deltaMs = deltaMs
        tick++
    }
}

/**
 * 音量键交给系统直接调节：播放页不唤醒控件（电视全屏歌词页里按一下不该退出环境模式），
 * 也不当成第一下按键吃掉——否则第一下只唤醒、第二下才调音量。
 */
internal fun isVolumeKey(key: Key): Boolean =
    key == Key.VolumeUp || key == Key.VolumeDown || key == Key.VolumeMute

/**
 * 除音量键（见 [isVolumeKey]）外任意按键唤醒控件。电视上额外：
 * - 唤醒的那一下吃掉（[consumeKeyWhenIdle]），否则焦点会被方向键带走、进度条会把它当成快进；
 * - 全屏歌词页（控制条已淡出）方向键短按控制播放：上下键 [onSkip] ±1 切歌，左右键 [onSeekBy] 相对快退快进；
 * - 传入 [onLongPress] 后，方向键按住打开快捷面板，短按延迟到松开执行，长按不再附带短按动作。
 * [resetKey] 变化时清掉按到一半的方向键，避免面板窗口拿走松开事件后状态残留。
 * [suspended] 为 true 时按下和按键都不唤醒（歌词分享的选句层、分享页盖在上面，下面的控件留在淡出状态）。
 */
@Composable
internal fun Modifier.wakeOnInput(
    idle: IdleState,
    consumeKeyWhenIdle: Boolean,
    onSkip: (Int) -> Unit = {},
    onSeekBy: (Long) -> Unit = {},
    onLongPress: ((PlayerLongPressAction) -> Unit)? = null,
    onAnyKey: (() -> Unit)? = null,
    suspended: () -> Boolean = { false },
    resetKey: Any? = null,
): Modifier {
    val press = remember(onLongPress != null) { DirectionalPress() }
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    DisposableEffect(onLongPress != null, resetKey) {
        onDispose { press.cancel() }
    }
    return this
        .pointerInput(idle) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press && !suspended()) idle.poke()
                }
            }
        }
        .onPreviewKeyEvent { event ->
            // 返回键留给播放页的返回处理：控制栏亮着时先收起，环境模式下才退出播放页
            if (event.key == Key.Back) return@onPreviewKeyEvent false
            // 音量键不唤醒、也不吃掉：第一下就交给系统调音量
            if (isVolumeKey(event.key)) return@onPreviewKeyEvent false
            val down = event.type == KeyEventType.KeyDown
            // 过渡动画按任意键收掉（电视上），不拦按键
            if (down) onAnyKey?.invoke()
            val longPressEnabled = onLongPress != null
            val tracksDirection = longPressEnabled && press.isTracking(event.key)
            val startsDirection = longPressEnabled && !suspended() && consumeKeyWhenIdle && idle.idle &&
                playerLongPressActionOf(event.key) != null
            if (tracksDirection || startsDirection) {
                val action = playerLongPressActionOf(event.key)
                return@onPreviewKeyEvent when (event.type) {
                    KeyEventType.KeyDown -> when (press.onDown(event.key, event.nativeKeyEvent.repeatCount, event.nativeKeyEvent.isLongPress, event.nativeKeyEvent.downTime)) {
                        DirectionalPressResult.Long -> {
                            action?.let { currentOnLongPress?.invoke(it) }
                            true
                        }
                        DirectionalPressResult.Consume -> true
                        DirectionalPressResult.Ignore -> false
                        DirectionalPressResult.Short -> false
                    }
                    KeyEventType.KeyUp -> when (press.onUp(event.key)) {
                        DirectionalPressResult.Short -> {
                            tvTransportOf(event.key, 0)?.let { transport ->
                                when (transport) {
                                    TvTransport.Previous -> onSkip(-1)
                                    TvTransport.Next -> onSkip(1)
                                    TvTransport.SeekBack -> onSeekBy(-TvSeekStepMs)
                                    TvTransport.SeekForward -> onSeekBy(TvSeekStepMs)
                                }
                            }
                            true
                        }
                        DirectionalPressResult.Consume -> true
                        DirectionalPressResult.Ignore -> false
                        DirectionalPressResult.Long -> false
                    }
                    else -> press.isTracking(event.key)
                }
            }
            // 没开长按快捷时保留原来的即时方向键控制
            if (consumeKeyWhenIdle && idle.idle) {
                tvTransportOf(event.key, event.nativeKeyEvent.repeatCount)?.let { action ->
                    if (down) {
                        when (action) {
                            TvTransport.Previous -> onSkip(-1)
                            TvTransport.Next -> onSkip(1)
                            TvTransport.SeekBack -> onSeekBy(-TvSeekStepMs)
                            TvTransport.SeekForward -> onSeekBy(TvSeekStepMs)
                        }
                    }
                    return@onPreviewKeyEvent true
                }
            }
            if (suspended()) return@onPreviewKeyEvent false
            val wasIdle = idle.idle
            idle.poke()
            consumeKeyWhenIdle && wasIdle
        }
}

/** 控制条亮着时没有系统长按标志的遥控器：前两次普通重复仍用于焦点导航，第三次重复约 500ms 后兜底。 */
internal const val VisibleLongPressRepeatThreshold = 3

/** 控制条亮着时是否消费这次方向键事件：普通按下/重复交回焦点导航，长按及其后续事件才吃掉。 */
internal fun shouldConsumeVisibleDirectionalEvent(
    result: DirectionalPressResult,
    type: KeyEventType,
    longPressFired: Boolean,
): Boolean = when (result) {
    DirectionalPressResult.Long -> true
    DirectionalPressResult.Consume -> type == KeyEventType.KeyUp || longPressFired
    DirectionalPressResult.Short -> false
    DirectionalPressResult.Ignore -> false
}

/**
 * 控制条亮着时的长按入口。挂在播放页根节点的冒泡阶段：进度条、歌词列表等先消费自己的方向键；
 * 普通按下和普通重复仍交回焦点系统，按住导航不被截断，只有系统长按标志或第三次重复兜底后才打开
 * [onLongPress]。已触发长按的重复和松开吃掉，不会顺带触发焦点按钮。
 * [resetKey] 变化（例如面板打开）时清掉按到一半的状态，避免面板窗口拿走松开事件后下一次同方向按键失效。
 */
@Composable
internal fun Modifier.playerLongPressKeys(
    enabled: Boolean,
    onLongPress: (PlayerLongPressAction) -> Unit,
    resetKey: Any? = null,
): Modifier {
    val press = remember { DirectionalPress() }
    val currentEnabled by rememberUpdatedState(enabled)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    DisposableEffect(Unit, resetKey) {
        onDispose { press.cancel() }
    }
    return onKeyEvent { event ->
        val action = playerLongPressActionOf(event.key) ?: return@onKeyEvent false
        if (!currentEnabled && !press.isTracking(event.key)) return@onKeyEvent false
        when (event.type) {
            KeyEventType.KeyDown -> {
                val result = press.onDown(
                    key = event.key,
                    repeatCount = event.nativeKeyEvent.repeatCount,
                    longPress = event.nativeKeyEvent.isLongPress,
                    downTime = event.nativeKeyEvent.downTime,
                    // 控制条亮着时保留按住连续移动焦点；系统长按标志优先，普通重复第三次再兜底
                    repeatLongPressThreshold = VisibleLongPressRepeatThreshold,
                )
                if (result == DirectionalPressResult.Long && currentEnabled) currentOnLongPress(action)
                shouldConsumeVisibleDirectionalEvent(result, event.type, press.isLongPressFired())
            }
            KeyEventType.KeyUp -> shouldConsumeVisibleDirectionalEvent(press.onUp(event.key), event.type, false)
            else -> press.isTracking(event.key)
        }
    }
}

/**
 * 形状封面轮廓旋转的前提：播放中、未减少动画（[reduceMotion] 已含系统“移除动画”）。
 * 设计稿要求播放时轮廓一直转，没有封面图时转的是首字占位的轮廓。
 */
internal fun ambientSpinEnabled(playing: Boolean, reduceMotion: Boolean): Boolean = playing && !reduceMotion

/** 双击收藏时的心形爆发，裁成 12 瓣饼干形；减少动画时不播放。 */
@Composable
fun HeartBurst(trigger: Int, modifier: Modifier = Modifier) {
    if (trigger == 0 || LocalAppearance.current.reduceMotion) return
    val scale = remember(trigger) { Animatable(0.2f) }
    val alpha = remember(trigger) { Animatable(1f) }
    LaunchedEffect(trigger) {
        launch { scale.animateTo(1.1f, BurstSpring) }
        delay(450)
        alpha.animateTo(0f, tween(400))
    }
    Box(
        modifier
            .size(124.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
                this.alpha = alpha.value
            }
            .clip(MaterialShapes.Cookie12Sided.toShape())
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Favorite, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

private val BurstSpring = androidx.compose.animation.core.spring<Float>(dampingRatio = 0.6f, stiffness = 800f)

/** 同步歌词拆行；无时间戳歌词按原文缓存，避免每次重组重新分列。 */
internal fun ParsedLyrics.displayLines(): List<LyricLine> =
    if (synced) lines else raw.lineSequence().filter { it.isNotBlank() }.map { LyricLine(-1, it) }.toList()

/**
 * 歌词列排版：常规行字号 [baseSp]、当前行放大倍数 [grow]、行距 [gapDp]，
 * 以及当前行中心在视口里的高度比例 [anchor]。各预设对照设计稿里每种布局的歌词列。
 */
data class LyricsSizing(val baseSp: Float, val grow: Float, val gapDp: Float, val anchor: Float) {
    /** 当前行放大后的视觉字号。 */
    val currentSp: Float get() = baseSp * grow

    companion object {
        val PhoneLyrics = LyricsSizing(23f, 1.22f, 18f, 0.42f)
        val Tablet = LyricsSizing(28f, 1.36f, 24f, 0.44f)
        val TabletFocus = LyricsSizing(34f, 1.42f, 28f, 0.46f)
        val Tv = LyricsSizing(22f, 1.36f, 12f, 0.42f)
        val TvAmbient = LyricsSizing(26f, 1.38f, 16f, 0.44f)
    }
}

/** 行高取字号的 1.3 倍，和原来 titleLarge / headlineMedium 的行高基本一致。 */
private const val LyricLineHeight = 1.3f
private const val FarLyricBlurDp = 1.4f
/** 翻译相对正文的字号倍数和行高，跟海报墙大卡的比例接近。 */
private const val LyricTranslationScale = 0.62f
private const val LyricTranslationLineHeight = 1.25f
private val LyricTranslationGap = 2.dp

/** 歌词栏两端渐隐的范围（视口高度的比例，对照设计稿的遮罩）：顶上 0–14% 淡入，底下 80–100% 淡出。 */
internal const val LyricFadeTop = 0.14f
internal const val LyricFadeBottom = 0.8f

/** 压到两端渐隐区的歌词行：占位中心在视口里的位置 [center] 和视口高度 [viewport]（px）。 */
@Immutable
internal data class LyricEdge(val center: Float, val viewport: Float)

/**
 * 歌词栏上下两端渐隐，滚出栏外的行不会被硬切在歌名下面、控制条上面。原来是整栏离屏合成后用渐变擦两端，
 * 当前行的逐字填色每帧都让整栏重新合成；现在只有占位压到渐隐区的那几行各自离屏、按自己在视口里的位置擦，样子不变。
 * [itemTop]、[itemSize] 是这一行占位在视口里的顶边和高度（px），[viewport] 是视口高度。离两端都远时返回 null。
 */
internal fun lyricEdgeOf(itemTop: Int, itemSize: Int, viewport: Int): LyricEdge? {
    if (viewport <= 0) return null
    val top = itemTop.toFloat()
    if (top >= viewport * LyricFadeTop && top + itemSize <= viewport * LyricFadeBottom) return null
    return LyricEdge(top + itemSize / 2f, viewport.toFloat())
}

/**
 * 视口里的高度 [viewportY] 换到行图层的本地坐标：图层竖直居中在占位里，以自己的中心为原点缩放了 [scale] 倍，
 * 未缩放时高 [layerHeight]。遮罩渐变按视口顶边、底边换算后的位置铺，和整栏一张遮罩逐像素一致。
 */
internal fun lyricEdgeLocalY(viewportY: Float, edge: LyricEdge, scale: Float, layerHeight: Float): Float =
    (viewportY - edge.center) / scale.coerceAtLeast(0.01f) + layerHeight / 2f

/** 离当前行的远近：0 当前行，1 相邻行，2 更远。没有当前行（未同步歌词）时都按相邻行显示，不模糊。 */
internal fun lyricDistance(index: Int, active: Int): Int =
    if (active < 0) 1 else abs(index - active).coerceAtMost(2)

/** [distance] 在动画中连续变化：0→1 透明度从 100% 降到 60%，1→2 再降到 38%。 */
internal fun lyricAlpha(distance: Float): Float {
    val d = distance.coerceIn(0f, 2f)
    return if (d <= 1f) 1f - 0.4f * d else 0.6f - 0.22f * (d - 1f)
}

/** 只有更远的行模糊；Android 12 以下没有 RenderEffect，只降透明度。 */
internal fun lyricBlurDp(distance: Float, blurSupported: Boolean): Float =
    if (blurSupported) (distance - 1f).coerceIn(0f, 1f) * FarLyricBlurDp else 0f

/** 某行此刻的视觉字号：常规字号 [base] 按放大进度 [lift]（0 常规行，1 当前行）放大到 [grow] 倍。 */
internal fun lyricVisualSp(base: Float, grow: Float, lift: Float): Float = base * (1f + (grow - 1f) * lift)

/**
 * 当前行放大回弹允许超过排版字号的上限。API 23–27 的 OpenGL 渲染器把放大图层里的文字按取整后的倍数（至少 1 倍）
 * 栅格化再拉伸，超过 1 倍就发虚，那几版截在 1；API 28 起按最终变换栅格化，fastSpatial 那一下回弹（最多约 3%）照常显示。
 */
internal val LyricScaleCap: Float = if (Build.VERSION.SDK_INT >= 28) 1.03f else 1f

/**
 * 图层缩放：所有行都按放大后的字号 [layoutSp] 排版，这里基本只缩不放：缩小时按原大栅格化再缩，仍然清楚。
 * 只有弹簧回弹那一点能放大到 [cap]（见 [LyricScaleCap]），排版字号不变，折行不受影响。
 */
internal fun lyricLayerScale(visualSp: Float, layoutSp: Float, cap: Float = LyricScaleCap): Float =
    (visualSp / layoutSp).coerceAtMost(cap)

/**
 * 排版字号：保留的旧字号 [heldSp] 和新预设放大后的字号 [targetSp] 取大。换成更小的预设时，过渡期间仍按旧的大字号排版，
 * 正在缩小的当前行不会超过排版字号、也不会超出列宽；过渡结束后再换成新字号。
 */
internal fun lyricLayoutSp(heldSp: Float, targetSp: Float): Float = max(heldSp, targetSp)

/** 占位高度按缩放后的视觉高度算：常规行缩小后不留大块空白，当前行长大时把邻行推开，而不是压在上面。 */
internal fun lyricSlotHeight(textHeight: Int, scale: Float, gapPx: Float): Int =
    (textHeight * scale + gapPx).roundToInt()

/** 某行中心到锚点的距离（px），正数表示在锚点下方、需要往后滚。 */
internal fun lyricAnchorError(itemOffset: Int, itemSize: Int, viewportStartOffset: Int, viewportHeight: Int, anchor: Float): Float =
    itemOffset - viewportStartOffset + itemSize / 2f - viewportHeight * anchor

/**
 * 弹簧进度为 [progress] 时这一帧要滚的距离。终点 = 已滚 + 剩余，每帧重算：
 * 目标行和上一行同时在缩放、终点一直在移动，也能沿弹簧曲线落到锚点。
 */
internal fun anchorScrollStep(scrolled: Float, remaining: Float, progress: Float): Float =
    (scrolled + remaining) * progress - scrolled

/**
 * 同步歌词：当前行放大并停在锚点，相邻行 60%、更远的行 38% 透明度（Android 12+ 再轻微模糊），上下两端渐隐（[lyricEdgeOf]）；
 * 点某一行跳到该处播放，手动滚动后 3 秒回到当前行。
 * [active] 以 State 下传，每行只在自己离当前行的远近变化时重组；进度只由当前行的逐字 leaf 读取。
 * 运行中换 [sizing]（如电视进入环境模式）会平滑过渡；视口高度逐帧变化（电视环境模式的过渡）时只重新测量，不重组。
 * [loading] 为 true 且没有可显示的同步歌词时显示加载态：既不会把尚未解析误报成“没有歌词”，
 * 也不会把未同步原文里的时间戳当成歌词；已有上一份同步歌词时继续保留到新结果就绪。
 * 换歌（[songKey] 变了）按 M3 共享轴过渡：旧词 fastEffects 淡出，新词从下方 [LyricSwitchRise] 用 defaultSpatial 升上来、
 * slowEffects 淡入；回到上一首时从上方落下（[SongTrail]）；减少动画时只淡入淡出。每份歌词各用自己的列表状态，
 * 淡出的那份停在换歌前那一刻的当前句和进度上。换歌后头一两帧解析器还拿着上一首的歌词（[lyricsOwner]）：
 * 这时仍按上一首显示、停住不动，不拿新歌的进度去对旧词。「正在加载」晚 [LoadingRevealDelayMs] 毫秒才露出来，
 * 新词很快到时直接从旧词过渡到新词，不闪一下加载字样。
 */
@Composable
fun LyricsList(
    lyrics: ParsedLyrics,
    active: State<Int>,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    loading: Boolean = false,
    position: State<Long>? = null,
    playing: Boolean = false,
    sizing: LyricsSizing,
    songKey: String = "",
) {
    // 换预设时字号、行距、锚点一起过渡；这三个值只在布局阶段读取，过渡期间不重组。换歌时新旧两份共用
    val spatial = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    val base = animateFloatAsState(sizing.baseSp, spatial, label = "lyricBase")
    val grow = animateFloatAsState(sizing.grow, spatial, label = "lyricGrow")
    val gap = animateFloatAsState(sizing.gapDp, spatial, label = "lyricGap")
    val anchor = animateFloatAsState(sizing.anchor, spatial, label = "lyricAnchor")
    val layoutSp = rememberLyricLayoutSp(sizing) { base.value == sizing.baseSp && grow.value == sizing.grow }
    val trail = remember { SongTrail() }
    // 每换一首只记一次：这首是不是刚才那首之前放过的（按了上一首）
    val backward = remember(songKey) { trail.visit(songKey) < 0 }
    // 这份歌词是哪首歌的：加载中歌词没换时还是上一首的。只在歌词、加载状态（不加载时还有歌曲）变了时重算
    val ownerState = remember { mutableStateOf(initialLyricsOwner(songKey, lyrics, loading)) }
    val owner = remember(lyrics, loading, if (loading) null else songKey) { lyricsOwner(ownerState.value, songKey, loading) }
    SideEffect { ownerState.value = owner }
    val stale = owner != songKey && lyrics.raw.isNotBlank()
    val shown = if (stale && owner == UnknownLyricsOwner) {
        // 刚建出来就在加载、手里的词说不清是哪首歌的：先显示占位，不拿新歌的进度去滚一份可能是上一首的词
        LyricsShown(LoadingContentKey, NoParsedLyrics, true, backward, false)
    } else {
        LyricsShown(lyricsContentKey(if (stale) owner else songKey, lyrics, loading), lyrics, loading, backward, stale)
    }
    val motion = MaterialTheme.motionScheme
    val reduceMotion = LocalAppearance.current.reduceMotion || rememberSystemAnimationsOff()
    val rise = with(LocalDensity.current) { LyricSwitchRise.roundToPx() }
    val enterMove = motion.defaultSpatialSpec<IntOffset>()
    val enterFade = motion.slowEffectsSpec<Float>()
    val exitFade = motion.fastEffectsSpec<Float>()
    AnimatedContent(
        targetState = shown,
        modifier = modifier,
        transitionSpec = {
            val fadeInNew = fadeIn(enterFade)
            val enter = when {
                targetState.key == LoadingContentKey -> fadeIn(tween(LoadingRevealMs, delayMillis = LoadingRevealDelayMs))
                reduceMotion -> fadeInNew
                else -> {
                    val from = if (targetState.backward) -rise else rise
                    slideInVertically(enterMove) { from } + fadeInNew
                }
            }
            (enter togetherWith fadeOut(exitFade)).using(null)
        },
        contentKey = { it.key },
        label = "lyricsSwitch",
    ) { content ->
        // 淡出的那份、还拿着上一首歌词的那一两帧，都不跟着新歌的当前句和进度走：否则旧词会换高亮、逐字填色退回开头
        val frozen = content.stale || transition.targetState == EnterExitState.PostExit
        LyricsColumn(
            lyrics = content.lyrics,
            loading = content.loading,
            active = rememberHeld(active, frozen),
            onSeek = onSeek,
            position = position?.let { rememberHeld(it, frozen) },
            playing = playing,
            sizing = sizing,
            base = base,
            grow = grow,
            gap = gap,
            anchor = anchor,
            layoutSp = layoutSp,
        )
    }
}

/** 换歌时新词升起（或回到上一首时落下）的距离。 */
private val LyricSwitchRise = 36.dp

/** [LyricsList] 过渡里的一份内容；[key] 相同的两份是同一首歌，原地换内容、不做过渡。 */
@Immutable
private data class LyricsShown(
    val key: String,
    val lyrics: ParsedLyrics,
    val loading: Boolean,
    val backward: Boolean,
    /** 换歌后还拿着上一首歌词的那一两帧（见 [lyricsOwner]）。 */
    val stale: Boolean,
)

/** 「正在加载歌词」换歌后等这么久才淡入（毫秒），淡入用时 [LoadingRevealMs]。 */
private const val LoadingRevealDelayMs = 600
private const val LoadingRevealMs = 200

internal const val LoadingContentKey = "\u0000loading"
internal const val NoLyricsContentKey = "\u0000none"

/**
 * 歌词列的内容键：显示歌词列表时是歌曲键，同一首歌重新取词、换翻译设置都原地更新；
 * 显示「正在加载」「没有歌词」时是占位键，换歌先过渡到占位，新词就绪再从占位过渡进来。
 */
internal fun lyricsContentKey(songKey: String, lyrics: ParsedLyrics, loading: Boolean): String = when {
    loading && (lyrics.raw.isBlank() || !lyrics.synced) -> LoadingContentKey
    lyrics.raw.isBlank() -> NoLyricsContentKey
    else -> songKey
}

/**
 * 正在显示的歌词属于哪首歌。换歌后新歌词取回、解析完之前 [loading] 一直为 true，解析器手里还是上一首的结果，
 * 归属不变（[previous]）；不在加载时就是当前这首 [songKey]。在歌词或加载状态变化时调用。
 */
internal fun lyricsOwner(previous: String, songKey: String, loading: Boolean): String = if (loading) previous else songKey

/** 归属说不清：歌词列在换歌途中才建出来（换布局、重进播放页），解析器手里的词可能还是上一首的。 */
internal const val UnknownLyricsOwner = "\u0000unknown"

private val NoParsedLyrics = ParsedLyrics(emptyList(), "", false)

/** 歌词列刚建出来时这份歌词的归属：已经加载完就是当前这首，还在加载且手里有词时说不清（[UnknownLyricsOwner]）。 */
internal fun initialLyricsOwner(songKey: String, lyrics: ParsedLyrics, loading: Boolean): String =
    if (loading && lyrics.raw.isNotBlank()) UnknownLyricsOwner else songKey

/**
 * 换歌方向：记住依次显示过的歌。新的一首正好是上一首之前那首（按了上一首，或连按几次），算往回，从上方落下；
 * 其余都算往前。同一首重复出现（单曲循环、重新取词）不算换歌。
 */
internal class SongTrail(private val limit: Int = 64) {
    private val keys = ArrayDeque<String>()

    /** 记下 [key]：往回返回 -1，往前 1，和上一次相同 0。 */
    fun visit(key: String): Int {
        if (keys.lastOrNull() == key) return 0
        if (keys.size >= 2 && keys[keys.size - 2] == key) {
            keys.removeLast()
            return -1
        }
        keys.addLast(key)
        if (keys.size > limit) keys.removeFirst()
        return 1
    }
}

/** [frozen] 时停在冻结前最后读到的值，之后不再跟随 [source]，也不再因它重组或重画。 */
@Composable
private fun <T> rememberHeld(source: State<T>, frozen: Boolean): State<T> {
    val frozenState = rememberUpdatedState(frozen)
    return remember(source) { HeldState(source, frozenState) }
}

@Stable
private class HeldState<T>(private val source: State<T>, private val frozen: State<Boolean>) : State<T> {
    private var last: T = source.value

    override val value: T
        get() = if (frozen.value) last else source.value.also { last = it }
}

@Composable
private fun LyricsColumn(
    lyrics: ParsedLyrics,
    loading: Boolean,
    active: State<Int>,
    onSeek: (Long) -> Unit,
    position: State<Long>?,
    playing: Boolean,
    sizing: LyricsSizing,
    base: State<Float>,
    grow: State<Float>,
    gap: State<Float>,
    anchor: State<Float>,
    layoutSp: Float,
) {
    // 列表状态在空/加载分支之前创建：同一首歌的歌词重建时 LazyColumn 也能接回原滚动位置；换歌时整份换新
    val list = rememberLazyListState()
    if (loading && (lyrics.raw.isBlank() || !lyrics.synced)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("正在加载歌词…", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    if (lyrics.raw.isBlank()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
            Text("这首歌没有歌词", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val lines = remember(lyrics) { lyrics.displayLines() }
    val lyricKeys = remember(lines) { distinctKeys(lines) { it.timeMs.toString() } }
    val typography = MaterialTheme.typography.titleLarge
    val lyricFont = LocalLyricFont.current
    // 所有行都按当前行放大后的字号排版：当前行图层不缩放，字是原大栅格化的；其他行缩小显示。
    // 非当前行一直带着缩放、换行时还要连续缩放，Animated 让字形不按像素取整，缩放过程中字不抖
    val style = remember(typography, layoutSp, lyricFont) {
        typography.withLyricFont(lyricFont?.family).copy(
            fontSize = layoutSp.sp,
            lineHeight = (layoutSp * LyricLineHeight).sp,
            textMotion = TextMotion.Animated,
        )
    }
    // 播放/暂停只有当前行的逐字填色关心，以 State 下传，其他行不跟着重组
    val playingState = rememberUpdatedState(playing)
    val dragged by list.interactionSource.collectIsDraggedAsState()
    var manualAt by remember { mutableLongStateOf(0L) }
    SideEffect(dragged) { if (dragged) manualAt = System.currentTimeMillis() }
    // 上下留白按锚点比例分配：当前行中心固定在 anchor 处，视口高度变化后也不用重新滚动。
    // 视口高度在测量阶段交给留白，不用 BoxWithConstraints：它每次约束变化都重新组合，电视进出环境模式时歌词栏是逐帧变高的
    val padding = remember(anchor) { AnchorPadding(anchor) }
    val edgeOf = remember(list) { { index: Int -> list.edgeOf(index) } }
    LyricsAutoScroll(active, list, manualAt, lyrics, sizing, anchor)
    LazyColumn(
        state = list,
        modifier = Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                padding.height = if (constraints.hasBoundedHeight) constraints.maxHeight.toDp() else 0.dp
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            },
        contentPadding = padding,
    ) {
        itemsIndexed(
            lines,
            key = { index, _ -> lyricKeys[index] },
            contentType = { _, _ -> "lyric" },
        ) { index, line ->
            LyricRow(
                line = line,
                index = index,
                active = active,
                synced = lyrics.synced,
                style = style,
                layoutSp = layoutSp,
                base = base,
                grow = grow,
                gap = gap,
                position = position,
                playing = playingState,
                edgeOf = edgeOf,
                onSeek = onSeek,
            )
        }
    }
}

/** 第 [index] 行此刻压不压到两端渐隐区；不在可见范围内时为 null。 */
private fun LazyListState.edgeOf(index: Int): LyricEdge? {
    val info = layoutInfo
    val visible = info.visibleItemsInfo
    val first = visible.firstOrNull()?.index ?: return null
    // 可见项按序号连续排列，直接按偏移取
    val item = visible.getOrNull(index - first)?.takeIf { it.index == index } ?: return null
    return lyricEdgeOf(item.offset - info.viewportStartOffset, item.size, info.viewportSize.height)
}

/**
 * 当前的排版字号（见 [lyricLayoutSp]）。换成更大的预设时立刻换；换成更小的预设时保留旧字号，
 * 等 [settled]（常规字号和放大倍数都过渡到位）再换，这一下只重组一次可见的行。
 */
@Composable
private fun rememberLyricLayoutSp(sizing: LyricsSizing, settled: () -> Boolean): Float {
    val held = remember { mutableFloatStateOf(sizing.currentSp) }
    val layoutSp = lyricLayoutSp(held.floatValue, sizing.currentSp)
    LaunchedEffect(sizing) {
        // 中途又换预设时从此刻的排版字号接着保留，不会缩到正在显示的字号以下
        held.floatValue = layoutSp
        snapshotFlow(settled).first { it }
        held.floatValue = sizing.currentSp
    }
    return layoutSp
}

/**
 * 上下留白跟随动画中的锚点；LazyColumn 只在测量时读取，锚点过渡时整列平移而不重组。
 * [height] 是视口高度，由 LazyColumn 上的布局修饰符在测量它之前写入，不必是快照状态：高度变了 LazyColumn 本来就要重新测量。
 */
@Stable
private class AnchorPadding(private val anchor: State<Float>) : PaddingValues {
    var height: Dp = 0.dp

    override fun calculateTopPadding(): Dp = height * anchor.value
    override fun calculateBottomPadding(): Dp = height * (1f - anchor.value)
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp = 0.dp
    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp = 0.dp
}

@Composable
private fun LyricsAutoScroll(
    active: State<Int>,
    list: LazyListState,
    manualAt: Long,
    lyrics: ParsedLyrics,
    sizing: LyricsSizing,
    anchor: State<Float>,
) {
    val activeIndex = active.value
    val spec = MaterialTheme.motionScheme.slowSpatialSpec<Float>()
    // 换了一份歌词后第一次直接定位，不从上一首的滚动位置滑过来
    val placed = remember(lyrics) { mutableStateOf(false) }
    LaunchedEffect(activeIndex, manualAt, sizing, lyrics) {
        if (activeIndex < 0) return@LaunchedEffect
        val since = System.currentTimeMillis() - manualAt
        if (since < 3_000) delay(3_000 - since)
        list.centerOn(activeIndex, { anchor.value }, if (placed.value) spec else null)
        placed.value = true
    }
}

/** 把第 [index] 行的中心移到锚点；[spec] 为 null 时直接定位。 */
private suspend fun LazyListState.centerOn(index: Int, anchor: () -> Float, spec: AnimationSpec<Float>?) {
    // 直接定位多用于刚换歌词，旧的布局信息可能还是上一首的，先跳一次强制重新测量
    if (spec == null) {
        scrollToItem(index)
    } else if (layoutInfo.visibleItemsInfo.none { it.index == index }) {
        animateScrollToItem(index)
    }
    scroll {
        if (spec == null) {
            anchorErrorOf(index, anchor())?.let { scrollBy(it) }
            return@scroll
        }
        var scrolled = 0f
        animate(0f, 1f, animationSpec = spec) { progress, _ ->
            val remaining = anchorErrorOf(index, anchor()) ?: return@animate
            scrolled += scrollBy(anchorScrollStep(scrolled, remaining, progress))
        }
    }
}

private fun LazyListState.anchorErrorOf(index: Int, anchor: Float): Float? {
    val info = layoutInfo
    val item = info.visibleItemsInfo.firstOrNull { it.index == index } ?: return null
    return lyricAnchorError(item.offset, item.size, info.viewportStartOffset, info.viewportSize.height, anchor)
}

@Composable
private fun LyricRow(
    line: LyricLine,
    index: Int,
    active: State<Int>,
    synced: Boolean,
    style: TextStyle,
    layoutSp: Float,
    base: State<Float>,
    grow: State<Float>,
    gap: State<Float>,
    position: State<Long>?,
    playing: State<Boolean>,
    edgeOf: (Int) -> LyricEdge?,
    onSeek: (Long) -> Unit,
) {
    // 每行只订阅自己离当前行的远近：换行时只有前后几行重组，远处的行不动
    val distance by remember(index, active) { derivedStateOf { lyricDistance(index, active.value) } }
    // 全屏歌词长按选句：登记这一行是第几句；读屏用户用自定义操作选它
    val pick = LocalLyricPickProbe.current
    // 只在图层和绘制里读：中间的行一直是 null，滚动时不重画；只有渐隐区里的几行随位置重画遮罩
    val edge = remember(index, edgeOf) { derivedStateOf(structuralEqualityPolicy()) { edgeOf(index) } }
    val current = distance == 0
    val motion = MaterialTheme.motionScheme
    // 透明度、模糊、缩放都只在布局和 graphicsLayer 里读取，动画逐帧不重组
    val emphasis = animateFloatAsState(distance.toFloat(), motion.defaultEffectsSpec(), label = "lyricEmphasis")
    // 放大进度：0 常规行，1 当前行；放大倍数本身在列表层过渡，换预设时不用每行各起一个动画。
    // 一行字的缩放是小范围变换，按 M3E 用 fastSpatial：当前句先长到位、轻轻回弹一下，整列（slowSpatial）再落定
    val lift = animateFloatAsState(if (current) 1f else 0f, motion.fastSpatialSpec(), label = "lyricLift")
    // 用户在外观里明确关掉模糊时也只降透明度
    val blurSupported = Build.VERSION.SDK_INT >= 31 && LocalAppearance.current.blur != BlurMode.Off
    val origin = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TransformOrigin(1f, 0.5f) else TransformOrigin(0f, 0.5f)
    val layerScale = { lyricLayerScale(lyricVisualSp(base.value, grow.value, lift.value), layoutSp) }
    val translationStyle = remember(style, layoutSp) {
        style.copy(
            fontSize = (layoutSp * LyricTranslationScale).sp,
            lineHeight = (layoutSp * LyricTranslationScale * LyricTranslationLineHeight).sp,
        )
    }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .lyricPickTarget(pick, index)
            .then(if (pick?.enabled == true) Modifier.semantics { customActions = listOf(pickShareAction(pick, index)) } else Modifier)
            // 电视上遥控器停在哪一句要看得清，渐隐区里也一样：描边画在行的裁切和渐隐图层外面。
            // 不放大：整行放大会让左对齐的字横着跳一下
            .tvFocusRing(LyricRowShape, scale = 1f)
            .clip(LyricRowShape)
            .then(if (synced && line.timeMs >= 0) Modifier.clickable(onClickLabel = "从这一句播放") { onSeek(line.timeMs) } else Modifier)
            .padding(horizontal = 8.dp)
            // 文字按放大后的字号、整列宽度排版，变成当前行时不重新折行；占位高度按缩小后的视觉高度算，
            // 缩放本身在下面的 graphicsLayer 里做，不重新排版
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val scale = lyricLayerScale(lyricVisualSp(base.value, grow.value, lift.value), layoutSp)
                val width = if (constraints.hasBoundedWidth) constraints.maxWidth else placeable.width
                val height = constraints.constrainHeight(lyricSlotHeight(placeable.height, scale, gap.value.dp.toPx()))
                layout(width, height) {
                    placeable.placeRelative(0, (height - placeable.height) / 2)
                }
            }
            .graphicsLayer {
                val scale = layerScale()
                scaleX = scale
                scaleY = scale
                transformOrigin = origin
                val level = emphasis.value
                alpha = lyricAlpha(level)
                val blur = lyricBlurDp(level, blurSupported).dp.toPx()
                renderEffect = if (blur > 0.05f) BlurEffect(blur, blur, TileMode.Decal) else null
                // 渐隐区里的行离屏合成，下面才能用遮罩擦；其余不模糊的行把透明度直接乘到绘制上，
                // 60% / 38% 的行不用每帧各开一个临时图层
                compositingStrategy = when {
                    edge.value != null -> CompositingStrategy.Offscreen
                    blur > 0.05f -> CompositingStrategy.Auto
                    else -> CompositingStrategy.ModulateAlpha
                }
            }
            .drawWithCache {
                val mask = edge.value?.let {
                    val scale = layerScale()
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        LyricFadeTop to Color.Black,
                        LyricFadeBottom to Color.Black,
                        1f to Color.Transparent,
                        startY = lyricEdgeLocalY(0f, it, scale, size.height),
                        endY = lyricEdgeLocalY(it.viewport, it, scale, size.height),
                    )
                }
                onDrawWithContent {
                    drawContent()
                    mask?.let { drawRect(it, blendMode = BlendMode.DstIn) }
                }
            },
    ) {
        Column(
            Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(LyricTranslationGap),
        ) {
            // 逐字数据只用于当前行：其他行保持整行文本，避免列表里出现成倍的字级节点
            if (current && synced && line.words.isNotEmpty() && position != null) {
                KaraokeLine(line, position, playing.value, style, weight = LyricWeight, fadeUnsung = true)
            } else {
                Text(
                    line.text,
                    modifier = Modifier.fillMaxWidth(),
                    style = style,
                    fontWeight = LyricWeight,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            // 翻译 / 罗马音跟在原文下面：和海报墙、桌面组件同一套并行动规则
            if (line.translation.isNotBlank()) {
                Text(
                    line.translation,
                    modifier = Modifier.fillMaxWidth(),
                    style = translationStyle,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * 逐字卡拉OK行：底层暗字、上层亮字按各字起止时间裁剪。播放进度 100ms 刷新一次，
 * 播放中用帧时钟在两次校准之间线性外推；时间只在 draw 阶段读取，逐帧变化不触发列表重组。
 * 电视上和背景、封面旋转共用 30 帧节拍（[TvFrameGate]），十英尺外看不出填色少了一半帧；
 * [capFrames] 为 true 时（海报墙的大卡）手机、平板上也限 30 帧。
 * [playing] 为 false 时停在当前进度，不跑帧循环。
 * [weight] 是两层的字重；[fadeUnsung] 为 true 时（经典歌词列）没唱到的那层从原亮度用 defaultEffects 降到 [KaraokeUnsungAlpha]，
 * 和整行透明度同一个弹簧，换句时这半句不会先闪暗（见 [karaokeUnsungBrightness]）；透明度只在绘制时读。
 */
@Composable
internal fun KaraokeLine(
    line: LyricLine,
    position: State<Long>,
    playing: Boolean,
    style: TextStyle,
    capFrames: Boolean = LocalAppWindow.current.isTv,
    weight: FontWeight = FontWeight.Black,
    fadeUnsung: Boolean = false,
) {
    val now = remember { mutableLongStateOf(0L) }
    LaunchedEffect(position.value, playing, capFrames) {
        if (!playing) {
            now.longValue = position.value
            return@LaunchedEffect
        }
        val base = position.value
        val startNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { frameNanos ->
                if (!capFrames || TvFrameGate.due(frameNanos)) now.longValue = base + (frameNanos - startNanos) / 1_000_000
            }
        }
    }
    val sung = MaterialTheme.colorScheme.onSurface
    val unsung = MaterialTheme.colorScheme.onSurface.copy(alpha = KaraokeUnsungAlpha)
    // 停稳判定比默认的 0.01 细：整行透明度（delta 更大）先到位，这层后到，乘积不会在收尾时掉到 45% 以下
    val unsungLevel = remember { Animatable(if (fadeUnsung) 1f else KaraokeUnsungAlpha, KaraokeFadeThreshold) }
    if (fadeUnsung) {
        val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        LaunchedEffect(Unit) { unsungLevel.animateTo(KaraokeUnsungAlpha, fade) }
    }
    val unsungStyle = remember(style, weight) { style.copy(fontWeight = weight) }
    val unsungColor = remember(sung, unsungLevel) { ColorProducer { sung.copy(alpha = sung.alpha * unsungLevel.value) } }
    val words = line.words
    FlowRow(
        // 每个字是暗字、亮字两层 Text，读屏会逐字、每字两遍地读；整行只读一遍原文。点按跳转的语义在外层行上，合并后照常可用
        modifier = Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = line.text },
    ) {
        for ((wordIndex, word) in words.withIndex()) {
            // 与整行文本一致：首行首字去前导空格、末字去尾随空格
            val text = word.text
                .let { if (wordIndex == 0) it.trimStart() else it }
                .let { if (wordIndex == words.lastIndex) it.trimEnd() else it }
            Box {
                if (fadeUnsung) {
                    BasicText(text, style = unsungStyle, color = unsungColor)
                } else {
                    Text(text, style = style, fontWeight = weight, color = unsung)
                }
                Text(
                    text,
                    style = style,
                    fontWeight = weight,
                    color = sung,
                    modifier = Modifier
                        .matchParentSize()
                        .drawWithContent {
                            val progress = ((now.longValue - word.startMs).toFloat() /
                                (word.endMs - word.startMs).coerceAtLeast(1L)).coerceIn(0f, 1f)
                            if (progress > 0f) {
                                clipRect(0f, 0f, size.width * progress, size.height) {
                                    this@drawWithContent.drawContent()
                                }
                            }
                        },
                )
            }
        }
    }
}

private val LyricRowShape = RoundedCornerShape(12.dp)

/**
 * 经典歌词列所有行同一字重：系统中日韩字体和导入的字体都没有可变字重轴，字重做不了过渡；
 * 当前行只靠大小和亮度区分，换句时没有跳变，拉丁字母也不会因为变宽重新折行。
 */
private val LyricWeight = FontWeight.Bold

/** 逐字行没唱到的部分的亮度。 */
internal const val KaraokeUnsungAlpha = 0.45f

/** 没唱到那层淡下去时的停稳判定。 */
internal const val KaraokeFadeThreshold = 0.0005f

/**
 * 换句时当前行没唱到那半句的实际亮度：整行透明度从相邻行的 [lyricAlpha]（distance 1）升到 1，
 * 逐字层从 1 降到 [KaraokeUnsungAlpha]，两者走同一条弹簧进度 [progress]（0 刚换句，1 到位）。
 */
internal fun karaokeUnsungBrightness(progress: Float): Float {
    val row = lyricAlpha(1f - progress)
    val layer = 1f + (KaraokeUnsungAlpha - 1f) * progress
    return row * layer
}
