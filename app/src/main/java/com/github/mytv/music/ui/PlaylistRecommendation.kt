package com.github.mytv.music.ui

import com.github.mytv.music.data.PlaylistEntity
import com.github.mytv.music.data.Song

/** 仅随当前卡片留在进程中。不能用刷新后的歌单或新登录的账号替代用户看到的目标。 */
internal class PlaylistRecommendation(
    val song: Song,
    val playlist: PlaylistEntity,
    val source: String,
    val reason: String,
    private val account: String,
) {
    fun matches(current: PlaylistEntity?, cookie: String): Boolean = current != null &&
        current.deletedAt == null && current.id == playlist.id && current.createdAt == playlist.createdAt &&
        current.name == playlist.name && current.linkProvider == playlist.linkProvider &&
        current.linkId == playlist.linkId && (!current.bound || (account.isNotBlank() && account == cookie))
}
