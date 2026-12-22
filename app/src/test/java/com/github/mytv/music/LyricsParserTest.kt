package com.github.mytv.music

import com.github.mytv.music.ui.LyricsParser
import com.github.mytv.music.ui.offsetBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsParserTest {
    @Test
    fun parsesStandardLrcWithOffset() {
        val parsed = LyricsParser.parse(
            """
            [ti:晴天]
            [ar:周杰伦]
            [offset:500]
            [00:01.00]第一行
            [00:03.50]第二行
            """.trimIndent()
        )
        assertTrue(parsed.synced)
        assertEquals(2, parsed.lines.size)
        assertEquals(1_500L, parsed.lines[0].timeMs)
        assertEquals(4_000L, parsed.lines[1].timeMs)
        assertEquals(0, LyricsParser.activeLineIndex(parsed.lines, 1_600L))
        assertEquals(1, LyricsParser.activeLineIndex(parsed.lines, 4_100L))
    }

    @Test
    fun expandsRepeatedTimestamps() {
        val parsed = LyricsParser.parse("[00:01.00][00:05.00]副歌")
        assertEquals(2, parsed.lines.size)
        assertEquals("副歌", parsed.lines[0].text)
        assertEquals("副歌", parsed.lines[1].text)
    }

    @Test
    fun parsesEnhancedWordTimings() {
        val parsed = LyricsParser.parse("[00:01.00]<00:01.00>你<00:01.50>好")
        assertEquals(1, parsed.lines.size)
        assertEquals(2, parsed.lines.single().words.size)
        assertEquals("你好", parsed.lines.single().text)
        assertEquals(1_000L, parsed.lines.single().words[0].startMs)
        assertEquals(1_500L, parsed.lines.single().words[1].startMs)
    }

    @Test
    fun parsesInlinePerWordTimestamps() {
        val parsed = LyricsParser.parse(
            """
            [00:24.670]徘[00:24.980]徊[00:25.320]过[00:25.700]
            [00:25.750]多[00:26.030]少[00:26.500]
            [00:26.520]Vocals [00:26.700]Recorded [00:26.900]by [00:27.100]Leung[00:27.400]
            [00:27.450]下一句
            """.trimIndent()
        )
        assertEquals(4, parsed.lines.size)
        val first = parsed.lines[0]
        assertEquals(24_670L, first.timeMs)
        assertEquals("徘徊过", first.text)
        assertEquals(listOf("徘", "徊", "过"), first.words.map { it.text })
        assertEquals(listOf(24_670L, 24_980L, 25_320L), first.words.map { it.startMs })
        assertEquals(listOf(24_980L, 25_320L, 25_700L), first.words.map { it.endMs })

        val second = parsed.lines[1]
        assertEquals("多少", second.text)
        assertEquals(listOf(25_750L, 26_030L), second.words.map { it.startMs })
        assertEquals(listOf(26_030L, 26_500L), second.words.map { it.endMs })

        val english = parsed.lines[2]
        assertEquals("Vocals Recorded by Leung", english.text)
        assertEquals(listOf("Vocals ", "Recorded ", "by ", "Leung"), english.words.map { it.text })
        assertEquals(27_400L, english.words.last().endMs)
    }

    @Test
    fun plainLyricsFallBackToRawText() {
        val parsed = LyricsParser.parse("没有时间戳的歌词\n第二行")
        assertFalse(parsed.synced)
        assertEquals(0, parsed.lines.size)
    }

    @Test
    fun offsetShiftsLinesAndWordTimings() {
        val parsed = LyricsParser.parse("[00:01.00]<00:01.00>你<00:01.50>好\n[00:03.00]下一句")
        val shifted = parsed.offsetBy(500L)
        assertEquals(1_500L, shifted.lines[0].timeMs)
        assertEquals(3_500L, shifted.lines[1].timeMs)
        assertEquals(1_500L, shifted.lines[0].words[0].startMs)
        assertEquals(2_000L, shifted.lines[0].words[1].startMs)
        // 原文不变
        assertEquals(1_000L, parsed.lines[0].timeMs)
    }

    @Test
    fun offsetNeverGoesNegative() {
        val parsed = LyricsParser.parse("[00:01.00]第一句\n[00:03.00]第二句")
        val shifted = parsed.offsetBy(-2_000L)
        assertEquals(0L, shifted.lines[0].timeMs)
        assertEquals(1_000L, shifted.lines[1].timeMs)
    }

    @Test
    fun offsetIgnoresUnsyncedLyrics() {
        val parsed = LyricsParser.parse("没有时间戳的歌词")
        assertEquals(parsed, parsed.offsetBy(500L))
    }
}
