package com.github.mytv.music.ui.karaoke

import com.github.mytv.music.playback.karaoke.DuetPart
import com.github.mytv.music.ui.LyricLine
import com.github.mytv.music.ui.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KtvLinesTest {
    @Test
    fun `credits are dropped and line-only lyrics are split evenly`() {
        val lines = KtvLines.build(
            listOf(LyricLine(0, "作词：某某"), LyricLine(1_000, "你好世界"), LyricLine(3_000, "hello world")),
            durationMs = 10_000,
            part = DuetPart.All,
        )
        assertEquals(2, lines.size)
        assertEquals(listOf("你", "好", "世", "界"), lines[0].words.map { it.text })
        assertEquals(listOf(1_000L, 1_500L, 2_000L, 2_500L), lines[0].words.map { it.startMs })
        assertEquals(3_000L, lines[0].endMs)
        assertEquals(listOf("hello ", "world"), lines[1].words.map { it.text })
        assertEquals(10_000L, lines[1].endMs)
        assertTrue(lines.all { it.own && it.voice == null })
    }

    @Test
    fun `duet prefixes carry over and pick my part`() {
        val raw = listOf(
            LyricLine(1_000, "男：我来唱"),
            LyricLine(2_000, "接着唱"),
            LyricLine(3_000, "女：她来唱"),
            LyricLine(4_000, "合：一起唱"),
        )
        val male = KtvLines.build(raw, 6_000, DuetPart.Male)
        assertEquals(listOf("我来唱", "接着唱", "她来唱", "一起唱"), male.map { it.text })
        assertEquals(listOf('男', '男', '女', '合'), male.map { it.voice })
        assertEquals(listOf(true, true, false, true), male.map { it.own })
        val female = KtvLines.build(raw, 6_000, DuetPart.Female)
        assertEquals(listOf(false, false, true, true), female.map { it.own })
        assertTrue(KtvLines.build(raw, 6_000, DuetPart.All).all { it.own })
    }

    @Test
    fun `word timings lose the duet prefix and take the lyric offset`() {
        val words = listOf(
            LyricWord(1_000, 1_100, "女"),
            LyricWord(1_100, 1_200, "："),
            LyricWord(1_200, 1_500, "月"),
            LyricWord(1_500, 1_900, "亮"),
        )
        val line = KtvLines.build(listOf(LyricLine(1_000, "女：月亮", words)), 5_000, DuetPart.All, offsetMs = 300).single()
        assertEquals("月亮", line.text)
        assertEquals(listOf(1_500L, 1_800L), line.words.map { it.startMs })
        assertEquals(1_500L, line.startMs)
        assertEquals(2_200L, line.endMs)
    }

    @Test
    fun `current line and countdown follow the gaps`() {
        val lines = KtvLines.build(
            listOf(LyricLine(5_000, "一"), LyricLine(7_000, "二"), LyricLine(20_000, "三")),
            durationMs = 25_000,
            part = DuetPart.All,
        )
        assertEquals(-1, KtvLines.currentIndex(lines, 4_000))
        assertEquals(0, KtvLines.currentIndex(lines, 5_000))
        assertEquals(1, KtvLines.currentIndex(lines, 19_999))
        assertTrue(KtvLines.countsIn(lines, 0))
        assertFalse(KtvLines.countsIn(lines, 1))
        // 第二句只有行时间，最长按 8 秒算到 15 秒，离第三句 5 秒不算长间奏
        assertFalse(KtvLines.countsIn(lines, 2))
    }

    @Test
    fun `vocal lines keep the partner and drop my guide on the speaker`() {
        val raw = listOf(LyricLine(1_000, "男：甲"), LyricLine(2_000, "女：乙"))
        val lines = KtvLines.build(raw, 3_000, DuetPart.Male)
        val duet = KtvLines.vocalLines(lines, guideOff = false)!!
        assertEquals(0.7f, duet.removalAt(1_500, 0.7f), 0f)
        assertEquals(0f, duet.removalAt(2_500, 0.7f), 0f)
        val speaker = KtvLines.vocalLines(lines, guideOff = true)!!
        assertEquals(1f, speaker.removalAt(1_500, 0.7f), 0f)
        assertNull(KtvLines.vocalLines(KtvLines.build(raw, 3_000, DuetPart.All), guideOff = false))
    }

    @Test
    fun `latin words stay together when splitting`() {
        val words = KtvLines.evenSplit("Hi 你好 OK", 0, 400)
        assertEquals(listOf("Hi ", "你", "好 ", "OK"), words.map { it.text })
        assertEquals(listOf(0L, 100L, 200L, 300L), words.map { it.startMs })
    }
}
