package com.github.mytv.music.playback

/**
 * 播放倍速（设置 › 播放与换源里的「播放速度」，播放页的更多菜单和电视控制条也能直接改）。
 * 存的是整首音频的时间伸缩倍率，音高由 Sonic 保持不动；伴唱的升降调是另一个参数，两处写回
 * `ExoPlayer.playbackParameters` 时要同时带上。
 *
 * 只提供几档常用值：滑块或任意值在界面上没有对应按钮，读回来也对不齐。
 */
object PlaybackSpeed {
    const val DEFAULT = 1f

    /** 档位，界面按这个顺序排。 */
    val OPTIONS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)

    val MIN: Float get() = OPTIONS.first()
    val MAX: Float get() = OPTIONS.last()

    /** 存下来的值收到最近的档位：键缺失、或者以后档位调整过，都不会留下界面上选不中的中间值。 */
    fun normalize(value: Float): Float {
        if (!value.isFinite()) return DEFAULT
        return OPTIONS.minByOrNull { kotlin.math.abs(it - value) } ?: DEFAULT
    }

    /** 界面上的短标签：1×、0.75×、1.5×。 */
    fun label(value: Float): String {
        val rounded = normalize(value)
        val text = if (rounded % 1f == 0f) rounded.toInt().toString() else rounded.toString().trimEnd('0').trimEnd('.')
        return "$text×"
    }
}
