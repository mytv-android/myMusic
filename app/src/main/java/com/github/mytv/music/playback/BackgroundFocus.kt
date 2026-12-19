package com.github.mytv.music.playback

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 电视允许后台播放、人离开了应用（按 Home、切到别的应用、退出时选了后台播放）的这段时间，
 * 播放器暂时不占系统音频焦点。
 *
 * 不少电视的桌面一回来就在小窗里自动放视频（直播信号源、推荐片花），它们会申请音频焦点；
 * 我们占着焦点的话 ExoPlayer 收到「永久失去焦点」就自己暂停了——这就是「开了后台播放，按主页键还是停」。
 * 后台播放的约定是「离开应用音乐不中断」，所以离开时放开焦点，回到前台再按「独占播放」设置重新申请。
 *
 * 只在主线程写；[PlaybackService] 和 [CrossfadeController] 把它和独占播放设置合在一起用。
 */
object BackgroundFocus {
    private val state = MutableStateFlow(false)

    /** true 时不申请音频焦点，别的应用抢焦点也不会把我们暂停。 */
    val relaxed: StateFlow<Boolean> = state.asStateFlow()

    fun relax() {
        state.value = true
    }

    fun restore() {
        state.value = false
    }
}
