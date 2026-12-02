package com.mytv.mymusic.playback

import com.mytv.mymusic.data.NotificationLyricsMode
import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationLyricsTest {
    @Test
    fun `off keeps the original title and artist`() {
        assertEquals(
            NotificationLyricsMetadata("歌名", "歌手"),
            resolveNotificationLyricsMetadata(NotificationLyricsMode.Off, "歌名", "歌手", "当前歌词"),
        )
    }

    @Test
    fun `replace title only changes the title`() {
        assertEquals(
            NotificationLyricsMetadata("当前歌词", "歌手"),
            resolveNotificationLyricsMetadata(NotificationLyricsMode.ReplaceTitle, "歌名", "歌手", "当前歌词"),
        )
    }

    @Test
    fun `replace artist only changes the artist`() {
        assertEquals(
            NotificationLyricsMetadata("歌名", "当前歌词"),
            resolveNotificationLyricsMetadata(NotificationLyricsMode.ReplaceArtist, "歌名", "歌手", "当前歌词"),
        )
    }

    @Test
    fun `blank lyric restores the original metadata`() {
        listOf(NotificationLyricsMode.ReplaceTitle, NotificationLyricsMode.ReplaceArtist).forEach { mode ->
            assertEquals(
                NotificationLyricsMetadata("歌名", "歌手"),
                resolveNotificationLyricsMetadata(mode, "歌名", "歌手", "  "),
            )
        }
    }

    @Test
    fun `lyric is trimmed before replacement`() {
        assertEquals(
            NotificationLyricsMetadata("当前歌词", "歌手"),
            resolveNotificationLyricsMetadata(NotificationLyricsMode.ReplaceTitle, "歌名", "歌手", "  当前歌词  "),
        )
    }
}
