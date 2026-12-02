package com.mytv.mymusic.ui

import com.mytv.mymusic.data.Song

/** 与上游播放页使用同一队列歌曲，不额外改变收藏归属和平台同步策略。 */
internal fun mediaCardFavoriteSong(state: MusicUiState, mediaId: String?): Song? =
    state.queue.firstOrNull { it.key == mediaId }
