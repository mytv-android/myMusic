package com.github.mytv.music.playback

import android.app.Notification
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaNotification
import com.github.mytv.music.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
@Suppress("DEPRECATION")
@androidx.annotation.OptIn(UnstableApi::class)
class FlymeStatusBarLyricsTest {
    private val flags = FlymeTickerFlags(alwaysShow = 0x01000000, onlyUpdate = 0x02000000)

    @Test
    fun `line changes update the same media notification with Flyme flags`() {
        val posted = mutableListOf<Pair<Int, String?>>()
        val lyrics = lyrics(posted)
        val media = mediaNotification()
        lyrics.decorate(media)

        lyrics.update("  第一句  ")
        assertEquals(listOf(42 to "第一句"), posted)
        assertEquals("第一句", media.notification.tickerText.toString())
        assertTrue(media.notification.flags and Notification.FLAG_NO_CLEAR != 0)
        assertTrue(media.notification.flags and flags.alwaysShow != 0)
        assertTrue(media.notification.flags and flags.onlyUpdate != 0)
        assertEquals(R.drawable.ic_stat_flyme_lyric, media.notification.icon)
        assertEquals(Notification.PRIORITY_MAX, media.notification.priority)
        assertFalse(media.notification.extras.getBoolean("ticker_icon_switch", true))
        assertEquals(R.drawable.ic_stat_flyme_lyric, media.notification.extras.getInt("ticker_icon"))

        lyrics.update("第一句")
        assertEquals(1, posted.size)

        lyrics.update("第二句")
        assertEquals(listOf(42 to "第一句", 42 to "第二句"), posted)
    }

    @Test
    fun `clearing restores the original media notification`() {
        val posted = mutableListOf<Pair<Int, String?>>()
        val lyrics = lyrics(posted)
        val media = mediaNotification()
        lyrics.decorate(media)
        lyrics.update("当前句")

        lyrics.update(null)

        assertEquals(Notification.FLAG_ONGOING_EVENT, media.notification.flags)
        assertEquals("原始 ticker", media.notification.tickerText.toString())
        assertEquals(123, media.notification.icon)
        assertEquals(Notification.PRIORITY_DEFAULT, media.notification.priority)
        assertFalse(media.notification.extras.containsKey("ticker_icon_switch"))
        assertFalse(media.notification.extras.containsKey("ticker_icon"))
        assertEquals(2, posted.size)
        assertEquals("原始 ticker", posted.last().second)
    }

    @Test
    fun `a line received before notification creation is applied on creation`() {
        val posted = mutableListOf<Pair<Int, String?>>()
        val lyrics = lyrics(posted)
        lyrics.update("提前收到")

        val media = mediaNotification()
        assertSame(media, lyrics.decorate(media))

        assertTrue(posted.isEmpty())
        assertEquals("提前收到", media.notification.tickerText.toString())
        assertTrue(media.notification.flags and flags.alwaysShow != 0)
    }

    @Test
    fun `metadata change publishes the new line only through media3 rebuild`() {
        val posted = mutableListOf<Pair<Int, String?>>()
        val lyrics = lyrics(posted)
        lyrics.decorate(mediaNotification())
        lyrics.update("旧句")
        assertEquals(1, posted.size)

        lyrics.update("新句", deferToMedia3 = true)

        assertEquals(1, posted.size)
        val rebuilt = mediaNotification()
        lyrics.decorate(rebuilt)
        assertEquals("新句", rebuilt.notification.tickerText.toString())
        assertEquals(1, posted.size)
    }

    @Test
    fun `detach never reposts a removed media notification`() {
        val posted = mutableListOf<Pair<Int, String?>>()
        val lyrics = lyrics(posted)
        lyrics.decorate(mediaNotification())
        lyrics.update("当前句")
        assertEquals(1, posted.size)

        lyrics.detach()
        lyrics.update("服务销毁后的进度")

        assertEquals(1, posted.size)
    }

    @Test
    fun `unsupported systems leave the notification untouched`() {
        val posted = mutableListOf<Pair<Int, String?>>()
        val lyrics = FlymeStatusBarLyrics(
            RuntimeEnvironment.getApplication(),
            FlymeTickerFlags(alwaysShow = 0, onlyUpdate = 0),
        ) { id, notification -> posted += id to notification.tickerText?.toString() }
        val media = mediaNotification()

        assertFalse(lyrics.supported)
        assertSame(media, lyrics.decorate(media))
        lyrics.update("不应发布")
        assertTrue(posted.isEmpty())
        assertEquals(Notification.FLAG_ONGOING_EVENT, media.notification.flags)
        assertEquals("原始 ticker", media.notification.tickerText.toString())
        assertEquals(123, media.notification.icon)
        assertEquals(Notification.PRIORITY_DEFAULT, media.notification.priority)
    }

    private fun lyrics(posted: MutableList<Pair<Int, String?>>) = FlymeStatusBarLyrics(
        RuntimeEnvironment.getApplication(),
        flags,
    ) { id, notification -> posted += id to notification.tickerText?.toString() }

    private fun mediaNotification() = MediaNotification(
        42,
        Notification().apply {
            flags = Notification.FLAG_ONGOING_EVENT
            tickerText = "原始 ticker"
            icon = 123
            priority = Notification.PRIORITY_DEFAULT
        },
    )
}
