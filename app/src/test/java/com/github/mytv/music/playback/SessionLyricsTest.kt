package com.github.mytv.music.playback

import com.github.mytv.music.ui.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionLyricsTest {
    @Test
    fun `standard lrc rebuilds original lines with centiseconds`() {
        val raw = """
            [ti:晴天]
            [ar:周杰伦]
            [00:00.00]前奏
            [01:02.34]第一句
            [100:00.05]很后面的一句
        """.trimIndent()
        val extras = SessionLyrics.extras(raw)
        assertEquals(
            "[00:00.00]前奏\n[01:02.34]第一句\n[100:00.05]很后面的一句",
            extras[SessionLyrics.KEY_LRC],
        )
        assertFalse(extras.containsKey(SessionLyrics.KEY_TRANSLATION))
        assertEquals(1, extras.size)
    }

    @Test
    fun `same timestamp original and translation are split into two lrcs`() {
        val raw = """
            [00:01.00]原文一
            [00:01.00]译文一
            [00:03.50]原文二
            [00:03.50]译文二
        """.trimIndent()
        val extras = SessionLyrics.extras(raw)
        assertEquals("[00:01.00]原文一\n[00:03.50]原文二", extras[SessionLyrics.KEY_LRC])
        assertEquals("[00:01.00]译文一\n[00:03.50]译文二", extras[SessionLyrics.KEY_TRANSLATION])
    }

    @Test
    fun `three layers keep original and translation and drop romanization`() {
        val raw = """
            [00:01.00]原文一
            [00:01.00]romaji one
            [00:01.00]译文一
            [00:02.00]原文二
            [00:02.00]romaji two
            [00:02.00]译文二
        """.trimIndent()
        val extras = SessionLyrics.extras(raw)
        assertEquals("[00:01.00]原文一\n[00:02.00]原文二", extras[SessionLyrics.KEY_LRC])
        assertEquals("[00:01.00]译文一\n[00:02.00]译文二", extras[SessionLyrics.KEY_TRANSLATION])
    }

    @Test
    fun `translation key only contains lines that have a translation`() {
        val raw = """
            [00:01.00]原文一
            [00:01.00]译文一
            [00:03.00]原文二
        """.trimIndent()
        val extras = SessionLyrics.extras(raw)
        assertEquals("[00:01.00]原文一\n[00:03.00]原文二", extras[SessionLyrics.KEY_LRC])
        assertEquals("[00:01.00]译文一", extras[SessionLyrics.KEY_TRANSLATION])
    }

    @Test
    fun `blank and unsynced lyrics publish nothing`() {
        listOf(
            "",
            "   \n\t",
            "没有时间戳的歌词\n第二行",
            "[ti:只有标签]\n[ar:没有时间轴]",
        ).forEach { raw ->
            assertTrue("expected empty for: $raw", SessionLyrics.extras(raw).isEmpty())
        }
    }

    @Test
    fun `enhanced and inline word timings rebuild as plain lines`() {
        val enhanced = SessionLyrics.extras("[00:01.00]<00:01.00>你<00:01.50>好")
        assertEquals("[00:01.00]你好", enhanced[SessionLyrics.KEY_LRC])

        val inline = SessionLyrics.extras(
            """
            [00:24.670]徘[00:24.980]徊[00:25.320]过[00:25.700]
            [00:27.450]下一句
            """.trimIndent()
        )
        assertEquals("[00:24.67]徘徊过\n[00:27.45]下一句", inline[SessionLyrics.KEY_LRC])
    }

    @Test
    fun `multiple leading timestamps expand and offset shifts times`() {
        val repeated = SessionLyrics.extras("[00:01.00][00:05.00]副歌")
        assertEquals("[00:01.00]副歌\n[00:05.00]副歌", repeated[SessionLyrics.KEY_LRC])

        val shifted = SessionLyrics.extras(
            """
            [offset:500]
            [00:01.00]第一句
            [00:03.50]第二句
            """.trimIndent()
        )
        assertEquals("[00:01.50]第一句\n[00:04.00]第二句", shifted[SessionLyrics.KEY_LRC])
    }

    @Test
    fun `blank lines and surrounding whitespace are trimmed`() {
        val raw = "[00:01.00] 第一句   \n[00:02.00]\n[00:03.00]  \n[00:04.00]  第四句  "
        val extras = SessionLyrics.extras(raw)
        assertEquals("[00:01.00]第一句\n[00:04.00]第四句", extras[SessionLyrics.KEY_LRC])
        assertFalse(extras.containsKey(SessionLyrics.KEY_TRANSLATION))
    }

    @Test
    fun `duplicate timestamps and line order are preserved`() {
        val extras = SessionLyrics.extrasFor(
            listOf(
                LyricLine(timeMs = 1_000, text = "第一句"),
                LyricLine(timeMs = 1_000, text = "同时间戳另一句"),
                LyricLine(timeMs = 2_250, text = "第二句", translation = "译文"),
            )
        )
        assertEquals(
            "[00:01.00]第一句\n[00:01.00]同时间戳另一句\n[00:02.25]第二句",
            extras[SessionLyrics.KEY_LRC],
        )
        assertEquals("[00:02.25]译文", extras[SessionLyrics.KEY_TRANSLATION])
    }

    @Test
    fun `format time uses two digit minutes and centiseconds`() {
        assertEquals("00:00.00", SessionLyrics.formatTime(0L))
        assertEquals("00:00.99", SessionLyrics.formatTime(999L))
        assertEquals("00:03.50", SessionLyrics.formatTime(3_500L))
        assertEquals("00:59.99", SessionLyrics.formatTime(59_999L))
        assertEquals("01:00.00", SessionLyrics.formatTime(60_000L))
        assertEquals("01:05.04", SessionLyrics.formatTime(65_049L))
        assertEquals("100:00.05", SessionLyrics.formatTime(6_000_050L))
        assertEquals("00:00.00", SessionLyrics.formatTime(-1L))
    }
}
