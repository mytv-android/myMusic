package com.github.mytv.music.ui.components

/**
 * 预测性返回手势的进度：夹到 0..1，个别系统给出的非有限值（NaN 等）按 0 处理。
 * 播放页拿它算圆角，NaN 会让 RoundedCornerShape 抛异常。
 */
internal fun backGestureProgress(progress: Float): Float =
    if (progress.isFinite()) progress.coerceIn(0f, 1f) else 0f
