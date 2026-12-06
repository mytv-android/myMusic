package com.github.mytv.music.ui

import com.github.mytv.music.data.Song

/** 媒体 ID 对应实际取流歌曲，收藏读写都归到同一队列项的原始来源。 */
internal fun mediaCardFavoriteSong(state: MusicUiState, mediaId: String?): Song? {
    val index = state.queue.indexOfFirst { it.key == mediaId }
    val song = state.queue.getOrNull(index) ?: return null
    return state.canonicalQueue.getOrNull(index)?.primarySource?.song ?: song
}
