package com.mytv.mymusic.playback

import com.mytv.mymusic.data.NotificationLyricsMode

internal data class NotificationLyricsMetadata(
    val title: String,
    val artist: String,
)

/** 系统媒体条只有歌名和歌手两行；按用户选择把当前歌词替换到其中一行。 */
internal fun resolveNotificationLyricsMetadata(
    mode: NotificationLyricsMode,
    title: String,
    artist: String,
    line: String?,
): NotificationLyricsMetadata {
    val lyric = line?.trim().orEmpty()
    return NotificationLyricsMetadata(
        title = if (mode == NotificationLyricsMode.ReplaceTitle && lyric.isNotEmpty()) lyric else title,
        artist = if (mode == NotificationLyricsMode.ReplaceArtist && lyric.isNotEmpty()) lyric else artist,
    )
}
