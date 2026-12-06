package com.github.mytv.music.data.native

import com.github.mytv.music.ui.LyricsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** QQ 接口这次只给普通 LRC 时的回退：原文和译文都要保留，不能整份丢掉。 */
class QQPlainLyricTest {
    @Test
    fun plainLrcIsRecognizedAndQrcHexIsNot() {
        assertTrue(looksLikePlainLrc("[00:06.34]你好吗 是我"))
        assertTrue(looksLikePlainLrc("[ti:x]\n[00:01]A"))
        assertFalse(looksLikePlainLrc("5b8899aabbcc"))
        assertFalse(looksLikePlainLrc("[ti:只有标签]"))
        assertFalse(looksLikePlainLrc(""))
    }

    @Test
    fun plainOriginalAndTranslationMergeIntoOneLyric() {
        val merged = mergeLyricLayers(
            original = "[00:01.00]Hello\n[00:03.00]Next",
            translation = "[00:01.00]你好\n[00:03.00]下一句",
        )
        val lines = LyricsParser.parse(merged).lines
        assertEquals(listOf("Hello", "Next"), lines.map { it.text })
        assertEquals(listOf("你好", "下一句"), lines.map { it.translation })
    }

    // ---------- QRC 三层：翻译/音译有自己的时间轴时按时间单调配对，不能按序号硬配 ----------

    private fun timed(ms: Int, text: String) = QQrcLine(
        QQrcTime(ms, true),
        QQrcTime(ms + 1_000, true),
        listOf(QQrcWord(QQrcTime(ms, true), QQrcTime(ms + 1_000, true), text)),
    )

    private fun untimed(text: String) = QQrcLine(
        QQrcTime(0, false),
        QQrcTime(0, false),
        listOf(QQrcWord(QQrcTime(0, false), QQrcTime(0, false), text)),
    )

    @Test
    fun qrcTranslationToleratesSmallOffsetBetweenLayers() {
        // 原文层和翻译层同一次接口返回，实测时间差几十毫秒，不能要求毫秒完全相同
        val out = convertVerbatimLrc(
            tags = emptyMap(),
            data = mapOf(
                "orig" to listOf(timed(1_000, "Hello"), timed(3_000, "World")),
                "ts" to listOf(timed(1_060, "你好"), timed(3_060, "世界")),
            ),
            order = listOf("orig", "ts"),
        )
        val lines = LyricsParser.parse(out).lines
        assertEquals(listOf("Hello", "World"), lines.map { it.text })
        assertEquals(listOf("你好", "世界"), lines.map { it.translation })
    }

    @Test
    fun qrcMissingTranslationLineDoesNotShiftTheRest() {
        val out = convertVerbatimLrc(
            tags = emptyMap(),
            data = mapOf(
                "orig" to listOf(timed(1_000, "Hello"), timed(3_000, "World"), timed(5_000, "Again")),
                "ts" to listOf(timed(1_000, "你好"), timed(5_000, "再来")),
            ),
            order = listOf("orig", "ts"),
        )
        val lines = LyricsParser.parse(out).lines
        assertEquals(listOf("Hello", "World", "Again"), lines.map { it.text })
        assertEquals(listOf("你好", "", "再来"), lines.map { it.translation })
    }

    @Test
    fun qrcUntimedTranslationWithDifferentLineCountIsDropped() {
        // 翻译层没有时间轴、又比原文少一句：按序号硬配会让「再来」贴到 World 上，
        // 这正是 #27 那种整段提前；判断不了对应关系就整层放弃，只保留原文。
        val out = convertVerbatimLrc(
            tags = emptyMap(),
            data = mapOf(
                "orig" to listOf(timed(1_000, "Hello"), timed(3_000, "World"), timed(5_000, "Again")),
                "ts" to listOf(untimed("你好"), untimed("再来")),
            ),
            order = listOf("orig", "ts"),
        )
        val lines = LyricsParser.parse(out).lines
        assertEquals(listOf("Hello", "World", "Again"), lines.map { it.text })
        assertTrue(lines.all { it.translation.isEmpty() })
    }

    @Test
    fun qrcRomanizationWithoutTranslationKeepsTranslationEmpty() {
        // 某一行只有原文和音译、没有译文：两行同时间戳会被解析成「原文 + 译文」，
        // 必须在后面补一行原文占位，音译才会落到 romanization 而不是假译文。
        val out = convertVerbatimLrc(
            tags = emptyMap(),
            data = mapOf(
                "orig" to listOf(timed(1_000, "Hello"), timed(3_000, "World"), timed(5_000, "Again")),
                "roma" to listOf(timed(1_000, "haro"), timed(3_000, "warudo"), timed(5_000, "agein")),
                "ts" to listOf(timed(3_000, "世界"), timed(5_000, "再来")),
            ),
            order = listOf("orig", "roma", "ts"),
        )
        val lines = LyricsParser.parse(out).lines
        assertEquals(listOf("Hello", "World", "Again"), lines.map { it.text })
        assertEquals(listOf("", "世界", "再来"), lines.map { it.translation })
        assertEquals(listOf("haro", "warudo", "agein"), lines.map { it.romanization })
        // 补占位行不能改动原文的逐字时轴
        assertEquals(1_000L, lines[0].words.first().startMs)
        assertEquals(2_000L, lines[0].words.first().endMs)
    }

    @Test
    fun qrcRomanizationOnlyLyricsKeepTranslationEmpty() {
        val out = convertVerbatimLrc(
            tags = emptyMap(),
            data = mapOf(
                "orig" to listOf(timed(1_000, "Hello"), timed(3_000, "World")),
                "roma" to listOf(timed(1_000, "haro"), timed(3_000, "warudo")),
            ),
            order = listOf("orig", "roma", "ts"),
        )
        val lines = LyricsParser.parse(out).lines
        assertTrue(lines.all { it.translation.isEmpty() })
        assertEquals(listOf("haro", "warudo"), lines.map { it.romanization })
    }
}
