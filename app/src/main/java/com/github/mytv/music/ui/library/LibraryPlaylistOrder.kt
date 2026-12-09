package com.github.mytv.music.ui.library

import com.github.mytv.music.data.LibraryPlaylistSort
import com.github.mytv.music.ui.LocalPlaylistSummary
import java.text.Collator
import java.util.Locale

/** 整个歌单总览共用的本机偏好；[lastPlayedAt] 按本地歌单 id 记录。 */
data class LibraryPlaylistOrder(
    val sort: LibraryPlaylistSort = LibraryPlaylistSort.Added,
    val reversed: Boolean = false,
    val lastPlayedAt: Map<String, Long> = emptyMap(),
)

internal val LibraryPlaylistSort.label: String
    get() = when (this) {
        LibraryPlaylistSort.Added -> "最近添加"
        LibraryPlaylistSort.Name -> "名称 A–Z"
        LibraryPlaylistSort.RecentlyPlayed -> "最近播放"
    }

/** 先按所选方式完整排序，再整体反转；平台分组仍保留各组内部的这个顺序。 */
internal fun sortLibraryPlaylists(
    playlists: List<LocalPlaylistSummary>,
    order: LibraryPlaylistOrder,
): List<LocalPlaylistSummary> {
    val collator = Collator.getInstance(Locale.CHINA).apply { strength = Collator.PRIMARY }
    val byName = Comparator<LocalPlaylistSummary> { left, right -> collator.compare(left.name, right.name) }
    val sorted = when (order.sort) {
        LibraryPlaylistSort.Added -> playlists.sortedWith(
            compareByDescending<LocalPlaylistSummary> { it.createdAt }.then(byName).thenBy { it.id },
        )
        LibraryPlaylistSort.Name -> playlists.sortedWith(
            byName.thenByDescending { it.createdAt }.thenBy { it.id },
        )
        LibraryPlaylistSort.RecentlyPlayed -> playlists.sortedWith(
            compareByDescending<LocalPlaylistSummary> { order.lastPlayedAt[it.id] ?: 0L }
                .thenByDescending { it.createdAt }
                .then(byName)
                .thenBy { it.id },
        )
    }
    return if (order.reversed) sorted.asReversed() else sorted
}
