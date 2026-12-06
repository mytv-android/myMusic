package com.github.mytv.music.playback

import com.github.mytv.music.data.NotificationLyricsMode

internal data class NotificationLyricsMetadata(
    val title: String,
    val artist: String,
)

/**
 * 蓝牙歌词只在媒体**实际**走蓝牙音频时生效。
 * 只连上蓝牙、实际走扬声器（Other），或这个系统版本读不到可靠路由（Unknown），都按关闭处理，
 * 避免把歌词顶掉真正的歌名。
 */
internal fun effectiveNotificationLyricsMode(
    mode: NotificationLyricsMode,
    route: MediaOutputRoute,
): NotificationLyricsMode =
    if (mode == NotificationLyricsMode.Bluetooth && route != MediaOutputRoute.BluetoothMedia) {
        NotificationLyricsMode.Off
    } else {
        mode
    }

/**
 * 蓝牙歌词：车机通常只显示歌名，所以把当前歌词放歌名，歌手行保留“歌名 - 歌手”。
 * 没有歌词时两行都保持原样，避免把上一首或空字符串发到车机。
 */
internal fun resolveBluetoothLyricsMetadata(
    title: String,
    artist: String,
    line: String?,
): NotificationLyricsMetadata {
    val lyric = line?.trim().orEmpty()
    if (lyric.isEmpty()) return NotificationLyricsMetadata(title, artist)
    val identity = listOf(title.trim(), artist.trim()).filter { it.isNotEmpty() }.joinToString(" - ")
    return NotificationLyricsMetadata(lyric, identity)
}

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
