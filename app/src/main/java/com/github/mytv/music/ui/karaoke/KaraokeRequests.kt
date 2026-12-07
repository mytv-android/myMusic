package com.github.mytv.music.ui.karaoke

import com.github.mytv.music.data.Song

/**
 * 点歌台的点歌人和这次唱过的歌。点歌本身就是播放队列，这里只记队列里没有的两样：
 * 每首是谁点的（电视「已点」里显示「小李 点的」），和唱完的歌（点歌台「唱过」）。只在内存里。
 */
internal object KaraokeRequests {
    private const val MAX_NAMES = 300
    private const val MAX_SUNG = 30

    private val names = object : LinkedHashMap<String, String>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MAX_NAMES
    }
    private val sung = ArrayDeque<Song>()

    /** 记下点歌人：一首规范曲目的各个源都记，最后进队列的是哪个源都认得。 */
    @Synchronized
    fun noteOrder(keys: Collection<String>, name: String) {
        if (name.isBlank()) return
        keys.forEach { names[it] = name }
    }

    @Synchronized
    fun by(key: String): String = names[key].orEmpty()

    /** 唱完一首：放到「唱过」最前面，同一首只留一条。 */
    @Synchronized
    fun markSung(song: Song) {
        sung.removeAll { it.key == song.key }
        sung.addFirst(song)
        while (sung.size > MAX_SUNG) sung.removeLast()
    }

    @Synchronized
    fun sung(): List<Song> = sung.toList()
}
