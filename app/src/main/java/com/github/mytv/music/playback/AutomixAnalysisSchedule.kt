package com.github.mytv.music.playback

internal const val AUTOMIX_ANALYSIS_REMAINING_MS = 90_000L

/** 地址预载仍尽早做，整曲下载与节拍分析留到接歌前 90 秒。短歌会立即满足条件。 */
internal fun shouldAnalyzeForAutomix(positionMs: Long, durationMs: Long): Boolean =
    positionMs >= 0L && durationMs - positionMs in 1L..AUTOMIX_ANALYSIS_REMAINING_MS
