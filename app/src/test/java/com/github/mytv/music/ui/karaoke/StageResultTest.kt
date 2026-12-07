package com.github.mytv.music.ui.karaoke

import com.github.mytv.music.data.Song
import com.github.mytv.music.playback.karaoke.LineScore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StageResultTest {
    private val song = Song(id = "1", name = "晚风信笺", artist = "林间", source = "test")

    private fun line(start: Long, text: String, own: Boolean = true) =
        KLine(start, start + 3_000, text, emptyList(), null, own, "")

    @Test
    fun `best line is the highest scored line by index`() {
        val session = KaraokeSession("test:1")
        session.lines = listOf(line(0, "第一句"), line(4_000, "对方唱", own = false), line(8_000, "第三句"))
        session.scores = listOf(LineScore(0, 72, 0.7f, 0.8f, 1f), LineScore(2, 93, 0.95f, 0.9f, 1f))
        session.total = 83
        val result = StageResult.of(song, session, take = null, next = null)!!
        assertEquals("第三句", result.bestLine)
        assertEquals(93, result.bestScore)
        assertEquals(listOf(72, 93), result.lineScores)
        assertEquals("B", result.grade)
    }

    @Test
    fun `nothing to show without scores or a recording`() {
        val session = KaraokeSession("test:2")
        session.lines = listOf(line(0, "第一句"))
        assertNull(StageResult.of(song, session, take = null, next = null))
    }

    @Test
    fun `duration label pads seconds`() {
        assertEquals("3:08", durationLabel(188_400))
        assertEquals("0:05", durationLabel(5_000))
    }
}
