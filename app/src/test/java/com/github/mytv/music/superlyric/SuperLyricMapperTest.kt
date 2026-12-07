package com.github.mytv.music.superlyric

import com.github.mytv.music.data.LyricSubline
import com.github.mytv.music.data.LyricTextPrefs
import com.github.mytv.music.data.Song
import com.github.mytv.music.ui.LyricLine
import com.github.mytv.music.ui.LyricWord
import com.github.mytv.music.ui.ParsedLyrics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SuperLyricMapperTest {
    @Test
    fun `timed words translations and durations survive conversion`() {
        val parsed = ParsedLyrics(
            lines = listOf(
                LyricLine(
                    timeMs = 1_000,
                    text = "hello",
                    words = listOf(
                        LyricWord(1_000, 1_200, "he"),
                        LyricWord(1_200, 1_800, "llo"),
                    ),
                    translation = "你好",
                    romanization = "hallo",
                ),
                LyricLine(timeMs = 3_000, text = "world", translation = "世界"),
            ),
            raw = "raw",
            synced = true,
        )

        val result = SuperLyricMapper.toLyric(testSong(), 10_000, parsed, LyricSubline.Both)!!

        assertEquals("netease:42", result.id)
        assertEquals("Song", result.title)
        assertEquals("Artist", result.artist)
        assertEquals("Album", result.album)
        assertEquals(10_000, result.duration)
        assertEquals(2, result.lines.size)
        assertEquals(1_000, result.lines[0].start)
        assertEquals(3_000, result.lines[0].end)
        assertEquals("你好", result.lines[0].translation)
        assertEquals("hallo", result.lines[0].phonetic)
        assertEquals(listOf(1_000L, 1_200L), result.lines[0].words.orEmpty().map { it.start })
        assertEquals(listOf(1_200L, 1_800L), result.lines[0].words.orEmpty().map { it.end })
        assertEquals("hello", result.lines[0].words.orEmpty().joinToString("") { it.text })
        assertEquals(10_000, result.lines[1].end)
    }

    @Test
    fun `loading and empty lyrics do not publish`() {
        val input = input()
        assertNull(SuperLyricMapper.prepare(input.copy(lyricsReady = false)))
        assertNull(SuperLyricMapper.toLyric(testSong(), 0, ParsedLyrics(emptyList(), "", false), LyricSubline.Both))
    }

    @Test
    fun `subline choice controls translation and phonetic`() {
        val parsed = ParsedLyrics(
            lines = listOf(
                LyricLine(1_000, "原文", translation = "翻译", romanization = "roman"),
            ),
            raw = "raw",
            synced = true,
        )

        val both = SuperLyricMapper.toLyric(testSong(), 10_000, parsed, LyricSubline.Both)!!
        assertEquals("翻译", both.lines.single().translation)
        assertEquals("roman", both.lines.single().phonetic)

        val romaOnly = SuperLyricMapper.toLyric(testSong(), 10_000, parsed, LyricSubline.Romanization)!!
        assertNull(romaOnly.lines.single().translation)
        assertEquals("roman", romaOnly.lines.single().phonetic)

        val translationOnly = SuperLyricMapper.toLyric(testSong(), 10_000, parsed, LyricSubline.Translation)!!
        assertEquals("翻译", translationOnly.lines.single().translation)
        assertNull(translationOnly.lines.single().phonetic)
    }

    @Test
    fun `missing romanization falls back to translation`() {
        val parsed = ParsedLyrics(
            lines = listOf(LyricLine(1_000, "原文", translation = "翻译")),
            raw = "raw",
            synced = true,
        )

        val result = SuperLyricMapper.toLyric(testSong(), 10_000, parsed, LyricSubline.Romanization)!!

        assertEquals("翻译", result.lines.single().translation)
        assertNull(result.lines.single().phonetic)
    }

    @Test
    fun `single line uses word end when duration is unknown`() {
        val parsed = ParsedLyrics(
            lines = listOf(
                LyricLine(500, "word", listOf(LyricWord(500, 750, "word"))),
            ),
            raw = "raw",
            synced = true,
        )

        val result = SuperLyricMapper.toLyric(testSong(duration = 0), 0, parsed, LyricSubline.Both)!!

        assertEquals(750, result.lines.single().end)
    }

    private fun input() = SuperLyricTrackInput(
        song = testSong(),
        durationMs = 10_000,
        lyricsRaw = "[00:01.00]hello",
        lyricsReady = true,
        lyricText = LyricTextPrefs(),
        subline = LyricSubline.Both,
        enabled = true,
    )

    private fun testSong(duration: Int = 200) = Song(
        id = "42",
        name = "Song",
        artist = "Artist",
        album = "Album",
        duration = duration,
        source = "netease",
    )
}
