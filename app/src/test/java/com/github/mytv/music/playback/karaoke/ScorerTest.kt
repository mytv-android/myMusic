package com.github.mytv.music.playback.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class ScorerTest {
    private val notes = listOf(PitchNote(1_000, 2_000, 60), PitchNote(2_000, 3_000, 62))
    private val lines = listOf(ScoreLine(900, 3_100, own = true))

    private fun sing(scorer: Scorer, from: Long, to: Long, midi: (Long) -> Float) {
        var t = from
        while (t <= to) {
            scorer.addFrame(t, midi(t))
            t += 10
        }
    }

    private fun reference(t: Long): Float = if (t < 2_000) 60f else 62f

    @Test
    fun `singing the reference scores full marks`() {
        val scorer = Scorer(notes, lines, ScoreLevel.Standard)
        sing(scorer, 900, 3_500, ::reference)
        val scored = scorer.completeUpTo(3_500)
        assertEquals(1, scored.size)
        assertEquals(100, scored.single().score)
        assertEquals("完美", Scorer.judge(scored.single().score))
        assertEquals(100, scorer.total)
    }

    @Test
    fun `an octave lower still counts as in tune`() {
        val scorer = Scorer(notes, lines, ScoreLevel.Pro)
        sing(scorer, 900, 3_500) { reference(it) - 12f }
        assertEquals(100, scorer.completeUpTo(3_500).single().score)
    }

    @Test
    fun `silence scores zero and a semitone off loses half the pitch part`() {
        val silent = Scorer(notes, lines, ScoreLevel.Standard)
        sing(silent, 900, 3_500) { Float.NaN }
        assertEquals(0, silent.completeUpTo(3_500).single().score)

        // 差 100 音分、容差 50：音准 0.5，起音仍在两倍容差内
        val sharp = Scorer(notes, lines, ScoreLevel.Standard)
        sing(sharp, 900, 3_500) { reference(it) + 1f }
        assertEquals(65, sharp.completeUpTo(3_500).single().score)
    }

    @Test
    fun `key shift moves the reference`() {
        val scorer = Scorer(notes, lines, ScoreLevel.Standard)
        scorer.keyShift = 2
        sing(scorer, 900, 3_500) { reference(it) + 2f }
        assertEquals(100, scorer.completeUpTo(3_500).single().score)
    }

    @Test
    fun `late entry costs rhythm and completeness`() {
        val scorer = Scorer(notes, lines, ScoreLevel.Standard)
        sing(scorer, 900, 3_500) { t -> if (t < 1_150) Float.NaN else reference(t) }
        val score = scorer.completeUpTo(3_500).single()
        assertTrue("${score.rhythm}", score.rhythm < 0.9f)
        assertTrue("${score.completeness}", score.completeness < 1f)
        assertTrue(score.score in 80..98)
    }

    @Test
    fun `partner lines in a duet are not scored and lines wait until settled`() {
        val duet = listOf(ScoreLine(900, 2_000, own = false), ScoreLine(2_000, 3_100, own = true))
        val scorer = Scorer(notes, duet, ScoreLevel.Standard)
        sing(scorer, 900, 3_200, ::reference)
        assertTrue(scorer.completeUpTo(3_200).isEmpty())
        sing(scorer, 3_210, 3_500, ::reference)
        val scored = scorer.completeUpTo(3_500)
        assertEquals(listOf(1), scored.map { it.line })
    }

    @Test
    fun `restart drops scores from the restart point`() {
        val scorer = Scorer(notes, lines, ScoreLevel.Standard)
        sing(scorer, 900, 3_500, ::reference)
        scorer.completeUpTo(3_500)
        assertNotNull(scorer.total)
        scorer.reset(0)
        assertNull(scorer.total)
        sing(scorer, 900, 3_500) { Float.NaN }
        assertEquals(0, scorer.completeUpTo(3_500).single().score)
    }

    @Test
    fun `off level or no notes disables scoring`() {
        assertTrue(!Scorer(notes, lines, ScoreLevel.Off).enabled)
        assertTrue(!Scorer(emptyList(), lines, ScoreLevel.Easy).enabled)
        assertEquals("S", Scorer.grade(95))
        assertEquals("A", Scorer.grade(85))
        assertEquals("B", Scorer.grade(70))
        assertEquals("C", Scorer.grade(69))
        assertEquals("加油", Scorer.judge(71))
    }

    @Test
    fun `yin finds the pitch of a sine and ignores silence`() {
        val rate = 16_000
        val yin = Yin(rate, 640)
        val tone = FloatArray(640) { (0.4 * sin(2 * PI * 220.0 * it / rate)).toFloat() }
        val result = yin.detect(tone, 0)
        assertNotNull(result)
        assertEquals(220f, result!!.first, 1.5f)
        assertTrue(result.second > 0.9f)
        assertEquals(57f, Yin.midiOf(220f), 0.01f)
        assertNull(yin.detect(FloatArray(640), 0))
    }

    @Test
    fun `segment joins frames into notes and skips glitches and short blips`() {
        val frames = ArrayList<Float>()
        repeat(20) { frames += 60.2f }
        frames += 61f
        repeat(20) { frames += 60f }
        repeat(5) { frames += Float.NaN }
        repeat(5) { frames += 64f }
        repeat(3) { frames += Float.NaN }
        repeat(15) { frames += 65f }
        repeat(15) { frames += 67f }
        val notes = PitchReference.segment(frames, 10)
        assertEquals(
            listOf(PitchNote(0, 410, 60), PitchNote(540, 690, 65), PitchNote(690, 840, 67)),
            notes,
        )
    }
}
