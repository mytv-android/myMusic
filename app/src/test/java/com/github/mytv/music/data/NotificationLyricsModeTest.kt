package com.github.mytv.music.data

import org.junit.Assert.assertEquals
import org.junit.Test

class NotificationLyricsModeTest {
    @Test
    fun `new installs default to off`() {
        assertEquals(NotificationLyricsMode.Off, resolveNotificationLyricsMode(null, null))
    }

    @Test
    fun `legacy enabled setting keeps replacing artist`() {
        assertEquals(NotificationLyricsMode.ReplaceArtist, resolveNotificationLyricsMode(null, true))
    }

    @Test
    fun `legacy disabled setting stays off`() {
        assertEquals(NotificationLyricsMode.Off, resolveNotificationLyricsMode(null, false))
    }

    @Test
    fun `new mode takes precedence over legacy setting`() {
        assertEquals(
            NotificationLyricsMode.ReplaceTitle,
            resolveNotificationLyricsMode(NotificationLyricsMode.ReplaceTitle.name, true),
        )
    }

    @Test
    fun `unknown mode falls back to off`() {
        assertEquals(NotificationLyricsMode.Off, resolveNotificationLyricsMode("unknown", true))
    }
}
