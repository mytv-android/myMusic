package com.github.mytv.music.ui.player

/** 移出一首后，编辑模式焦点落到下一首可移出的歌；没有则落到前一首，正在播放的歌跳过。 */
internal fun queueEditFocusIndex(size: Int, removedIndex: Int, currentIndex: Int): Int? {
    if (removedIndex !in 0 until size) return null
    for (index in removedIndex + 1 until size) {
        if (index != currentIndex) return index
    }
    for (index in removedIndex - 1 downTo 0) {
        if (index != currentIndex) return index
    }
    return null
}
