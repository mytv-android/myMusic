package com.github.mytv.music.data

/** “我的”页自建歌单总览的排序方式；名字落盘，未知值回到最近添加。 */
enum class LibraryPlaylistSort {
    Added,
    Name,
    RecentlyPlayed;

    companion object {
        fun fromName(value: String?): LibraryPlaylistSort =
            entries.firstOrNull { it.name == value } ?: Added
    }
}
