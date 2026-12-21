package com.github.mytv.music.ui.components

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import com.github.mytv.music.ui.theme.LocalAppearance

/** 外壳的共享元素作用域；只有手机上迷你播放器 / 海报墙大卡 ↔ 播放页之间用到。 */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/** 当前这一侧（迷你播放器或播放页）所在的 AnimatedVisibility。 */
val LocalCoverVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

const val NowPlayingCoverKey = "now-playing-cover"

/**
 * 正在播放的封面在迷你播放器和播放页之间飞过去：从 48dp 的圆角封面变成播放页的形状封面，收起时再飞回来。
 * [clip] 是飞行途中浮层的裁切。播放页的形状封面自己在内容里按形变和旋转做遮罩，浮层画的就是此刻的形状，
 * 那一侧传 RectangleShape 即可；迷你播放器一侧是固定圆角。
 * 没有作用域（平板、电视）或打开了减少动画时不做共享元素。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedNowPlayingCover(clip: Shape): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalCoverVisibilityScope.current ?: return this
    if (LocalAppearance.current.reduceMotion) return this
    return with(shared) {
        this@sharedNowPlayingCover.sharedElement(
            sharedContentState = rememberSharedContentState(NowPlayingCoverKey),
            animatedVisibilityScope = visibility,
            boundsTransform = NowPlayingCoverBounds,
            clipInOverlayDuringTransition = OverlayClip(clip),
        )
    }
}

/**
 * 海报墙大卡这一侧：墙在播放页底下一直开着，没有跟着播放页进出的 AnimatedVisibility，
 * 由调用方按 [visible]（播放页没盖上来）自己管显隐。打开播放页时封面从大卡飞过去，关上时飞回大卡。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedNowPlayingCover(clip: Shape, visible: Boolean): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    if (LocalAppearance.current.reduceMotion) return this
    return with(shared) {
        this@sharedNowPlayingCover.sharedElementWithCallerManagedVisibility(
            sharedContentState = rememberSharedContentState(NowPlayingCoverKey),
            visible = visible,
            boundsTransform = NowPlayingCoverBounds,
            clipInOverlayDuringTransition = OverlayClip(clip),
        )
    }
}

/**
 * 列表里的封面 ↔ 详情页头部封面：两边按各自的 [clip] 裁切，形状不同的封面（圆角、圆、Arch）直接互相变形。
 * [key] 用详情页的「类型|平台|id」；对不上、没有作用域、不在手机、或打开了减少动画时不做。
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedCollectionCover(key: String?, clip: Shape): Modifier {
    val shared = LocalSharedTransitionScope.current ?: return this
    val visibility = LocalCoverVisibilityScope.current ?: return this
    // 列表转场只在手机上做：电视和双栏平板的列表和详情本来就同时在场，飞过去反而干扰操作
    if (key.isNullOrBlank() || !LocalAppWindow.current.isPhone || LocalAppearance.current.reduceMotion) return this
    return with(shared) {
        this@sharedCollectionCover.sharedBounds(
            sharedContentState = rememberSharedContentState("collection-cover:$key"),
            animatedVisibilityScope = visibility,
            boundsTransform = NowPlayingCoverBounds,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
            clipInOverlayDuringTransition = OverlayClip(clip),
        )
    }
}

/** 与播放页展开同一条空间弹簧（阻尼 0.8，刚度 380）。 */
@OptIn(ExperimentalSharedTransitionApi::class)
private val NowPlayingCoverBounds = BoundsTransform { _, _ -> spring(dampingRatio = 0.8f, stiffness = 380f) }
