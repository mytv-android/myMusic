package com.github.mytv.music.playback

import com.github.mytv.music.data.NotificationLyricsMode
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

    @Test
    fun `bluetooth lyrics only publish on the active bluetooth media route`() {
        assertEquals(
            NotificationLyricsMode.Bluetooth,
            effectiveNotificationLyricsMode(NotificationLyricsMode.Bluetooth, MediaOutputRoute.BluetoothMedia),
        )
        // 只连着蓝牙、媒体实际走扬声器
        assertEquals(
            NotificationLyricsMode.Off,
            effectiveNotificationLyricsMode(NotificationLyricsMode.Bluetooth, MediaOutputRoute.Other),
        )
        // 读不到可靠路由时宁可保持原歌名
        assertEquals(
            NotificationLyricsMode.Off,
            effectiveNotificationLyricsMode(NotificationLyricsMode.Bluetooth, MediaOutputRoute.Unknown),
        )
    }

    @Test
    fun `other modes ignore the media route`() {
        listOf(NotificationLyricsMode.Off, NotificationLyricsMode.ReplaceTitle, NotificationLyricsMode.ReplaceArtist)
            .forEach { mode ->
                MediaOutputRoute.entries.forEach { route ->
                    assertEquals(mode, effectiveNotificationLyricsMode(mode, route))
                }
            }
    }

    @Test
    fun `bluetooth connected but playing on the phone keeps the original metadata`() {
        val mode = effectiveNotificationLyricsMode(NotificationLyricsMode.Bluetooth, MediaOutputRoute.Other)
        assertEquals(
            NotificationLyricsMetadata("歌名", "歌手"),
            resolveNotificationLyricsMetadata(mode, "歌名", "歌手", "当前歌词"),
        )
    }

    @Test
    fun `switching into the bluetooth route publishes the lyric`() {
        val mode = effectiveNotificationLyricsMode(NotificationLyricsMode.Bluetooth, MediaOutputRoute.BluetoothMedia)
        assertEquals(NotificationLyricsMode.Bluetooth, mode)
        assertEquals(
            NotificationLyricsMetadata("当前歌词", "歌名 - 歌手"),
            resolveBluetoothLyricsMetadata("歌名", "歌手", "当前歌词"),
        )
    }

    @Test
    fun `switching back to the phone while bluetooth stays connected restores the original metadata`() {
        val mode = effectiveNotificationLyricsMode(NotificationLyricsMode.Bluetooth, MediaOutputRoute.Other)
        assertEquals(
            NotificationLyricsMetadata("歌名", "歌手"),
            resolveNotificationLyricsMetadata(mode, "歌名", "歌手", "当前歌词"),
        )
    }

    @Test
    fun `sco is not a bluetooth media output`() {
        assertEquals(true, isBluetoothMediaOutputType(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_A2DP))
        assertEquals(true, isBluetoothMediaOutputType(android.media.AudioDeviceInfo.TYPE_BLE_HEADSET))
        assertEquals(true, isBluetoothMediaOutputType(android.media.AudioDeviceInfo.TYPE_BLE_SPEAKER))
        assertEquals(false, isBluetoothMediaOutputType(android.media.AudioDeviceInfo.TYPE_BLUETOOTH_SCO))
        assertEquals(false, isBluetoothMediaOutputType(android.media.AudioDeviceInfo.TYPE_BUILTIN_SPEAKER))
    }

    @Test
    fun `bluetooth lyrics put the current line on title and keep the track identity`() {
        assertEquals(
            NotificationLyricsMetadata("当前歌词", "歌名 - 歌手"),
            resolveBluetoothLyricsMetadata("歌名", "歌手", "当前歌词"),
        )
    }

    @Test
    fun `bluetooth lyrics without a line keep the original metadata`() {
        listOf(null, "", "  ").forEach { line ->
            assertEquals(
                NotificationLyricsMetadata("歌名", "歌手"),
                resolveBluetoothLyricsMetadata("歌名", "歌手", line),
            )
        }
    }

    @Test
    fun `bluetooth lyrics drop the separator when the artist is missing`() {
        assertEquals(
            NotificationLyricsMetadata("当前歌词", "歌名"),
            resolveBluetoothLyricsMetadata("歌名", " ", "当前歌词"),
        )
    }
}
