package com.github.mytv.music.data.playlist

import com.github.mytv.music.aggregate.TrackNormalizer
import com.github.mytv.music.data.Song

/** 「我的收藏」在结果里的名字；导出和导入面板里也用同一个称呼。 */
const val FAVORITES_LIST_NAME = "我的收藏"

/** 全歌单找歌的一条结果：[song] 加上它出现在哪些歌单里（[lists] 按歌单顺序，含「我的收藏」）。 */
data class PlaylistSongHit(
    val song: Song,
    val lists: List<String>,
) {
    val inFavorites: Boolean get() = FAVORITES_LIST_NAME in lists
}

/** 一台设备上「自己的歌单」：本地自建的和绑定的平台歌单都一样，内容都在本机。 */
data class OwnPlaylist(val id: String, val name: String, val songs: List<Song>)

/**
 * 在全歌单的并集里找歌：本地自建歌单 + 绑定的平台歌单（内容已缓存在本机）+ 我的收藏，不联网。
 *
 * 多个关键词按 AND 匹配歌名、歌手和专辑（和歌单内检索一套规则，见
 * [com.github.mytv.music.ui.components.filterCollectionSongs]）。同一首歌（同一个平台 id）在几个歌单里就合并成
 * 一条，按第一次出现的顺序排——用户歌单里的顺序通常比字母序好用。另一个平台的同名版本算另一条：
 * 合并了就不知道该放哪一首。
 */
fun searchOwnPlaylists(
    playlists: List<OwnPlaylist>,
    favorites: List<Song>,
    query: String,
): List<PlaylistSongHit> {
    val terms = query.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
        .map(TrackNormalizer::keyOf).filter { it.isNotBlank() }
    if (terms.isEmpty()) return emptyList()
    val songs = LinkedHashMap<String, Song>()
    val lists = HashMap<String, MutableSet<String>>()
    fun offer(song: Song, list: String) {
        val text = TrackNormalizer.keyOf(listOf(song.name, song.artist, song.album).joinToString(" "))
        if (!terms.all(text::contains)) return
        val key = song.key
        if (key.isBlank()) return
        songs.getOrPut(key) { song }
        lists.getOrPut(key) { LinkedHashSet() } += list
    }
    playlists.forEach { playlist ->
        val name = playlist.name.ifBlank { "未命名歌单" }
        playlist.songs.forEach { song -> offer(song, name) }
    }
    favorites.forEach { song -> offer(song, FAVORITES_LIST_NAME) }
    return songs.map { (key, song) -> PlaylistSongHit(song, lists[key].orEmpty().toList()) }
}
