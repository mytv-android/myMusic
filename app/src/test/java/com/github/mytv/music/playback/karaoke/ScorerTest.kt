package com.github.mytv.music.playback.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
    fun `frame score ramps per level at 0, 50, 100 and 150 cents`() {
        fun at(level: ScoreLevel) = listOf(0f, 50f, 100f, 150f).map { Scorer.frameScore(it, level) }
        assertEquals(listOf(1f, 1f, 1f, 0.5f), at(ScoreLevel.Easy))
        assertEquals(listOf(1f, 1f, 0.5f, 0f), at(ScoreLevel.Standard))
        assertEquals(listOf(1f, 1f, 0f, 0f), at(ScoreLevel.Hard))
        assertEquals(listOf(1f, 0f, 0f, 0f), at(ScoreLevel.Expert))
        // 专家档 21.5 音分满分、50 音分归零，中点一半
        assertEquals(0.5f, Scorer.frameScore(35.75f, ScoreLevel.Expert), 1e-4f)
        assertEquals(0.5f, Scorer.frameScore(75f, ScoreLevel.Hard), 1e-4f)
        assertEquals(0f, Scorer.frameScore(0f, ScoreLevel.Off))
    }

    @Test
    fun `cents fold octaves into plus minus six semitones`() {
        assertEquals(0f, Scorer.centsOff(48f, 60f), 1e-3f)
        assertEquals(0f, Scorer.centsOff(84f, 60f), 1e-3f)
        assertEquals(50f, Scorer.centsOff(72.5f, 60f), 1e-3f)
        assertEquals(500f, Scorer.centsOff(55f, 60f), 1e-3f)
        assertEquals(600f, Scorer.centsOff(66f, 60f), 1e-3f)
    }

    @Test
    fun `line bonus follows completion 0_4, 0_65 and 0_9`() {
        assertEquals(0f, Scorer.lineBonus(0.4f), 1e-6f)
        assertEquals(0.25f, Scorer.lineBonus(0.65f), 1e-6f)
        assertEquals(1f, Scorer.lineBonus(0.9f), 1e-6f)
        assertEquals(0f, Scorer.lineBonus(0.1f), 1e-6f)
        assertEquals(1f, Scorer.lineBonus(1f), 1e-6f)
    }

    @Test
    fun `singing the reference scores full marks`() {
        val scorer = Scorer(notes, lines, ScoreLevel.Standard)
        sing(scorer, 900, 3_500, ::reference)
        val scored = scorer.completeUpTo(3_500)
        assertEquals(1, scored.size)
        assertEquals(100, scored.single().score)
        assertEquals("完美", Scorer.judge(scored.single().score))
        assertEquals(100, scorer.total)
        val totals = scorer.totals!!
        assertEquals(1f, totals.pitch, 1e-4f)
        assertEquals(1f, totals.completeness, 1e-4f)
    }

    @Test
    fun `an octave lower still counts as in tune`() {
        val scorer = Scorer(notes, lines, ScoreLevel.Expert)
        sing(scorer, 900, 3_500) { reference(it) - 12f }
        assertEquals(100, scorer.completeUpTo(3_500).single().score)
    }

    @Test
    fun `a line sung 100 cents sharp on standard gets half the note points`() {
        // 每格 0.5：完成度 0.5，行奖励 ((0.5 − 0.4) × 2)² = 0.04 → 45 + 0.4
        val sharp = Scorer(notes, lines, ScoreLevel.Standard)
        sing(sharp, 900, 3_500) { reference(it) + 1f }
        assertEquals(45, sharp.completeUpTo(3_500).single().score)
        // 简单档 100 音分以内满分
        val easy = Scorer(notes, lines, ScoreLevel.Easy)
        sing(easy, 900, 3_500) { reference(it) + 1f }
        assertEquals(100, easy.completeUpTo(3_500).single().score)
        // 困难档 100 音分就是 0
        val hard = Scorer(notes, lines, ScoreLevel.Hard)
        sing(hard, 900, 3_500) { reference(it) + 1f }
        assertEquals(0, hard.completeUpTo(3_500).single().score)
    }

    @Test
    fun `silence scores zero`() {
        val silent = Scorer(notes, lines, ScoreLevel.Standard)
        sing(silent, 900, 3_500) { Float.NaN }
        assertEquals(0, silent.completeUpTo(3_500).single().score)
        assertEquals("加油", Scorer.judge(0))
    }

    @Test
    fun `a gap up to 100ms inside a held note does not break it`() {
        // 1400..1480 没出声：前后有声帧 1390、1490，空了 90ms，按断开算不扣
        val short = Scorer(notes, lines, ScoreLevel.Standard)
        sing(short, 900, 3_500) { t -> if (t in 1_400..1_480) Float.NaN else reference(t) }
        assertEquals(100, short.completeUpTo(3_500).single().score)
        // 1400..1590 没出声：空了 200ms，±25ms 能借到两头各两格，中间 1420..1570 共 16 格丢分
        // 完成度 184 / 200 = 0.92 → 82.8 + 10
        val long = Scorer(notes, lines, ScoreLevel.Standard)
        sing(long, 900, 3_500) { t -> if (t in 1_400..1_590) Float.NaN else reference(t) }
        assertEquals(93, long.completeUpTo(3_500).single().score)
    }

    @Test
    fun `total weights by duration and adds the mean line bonus`() {
        val notes = listOf(PitchNote(0, 2_000, 60), PitchNote(3_000, 3_500, 64))
        val lines = listOf(ScoreLine(0, 2_000, own = true), ScoreLine(3_000, 3_500, own = true))
        val scorer = Scorer(notes, lines, ScoreLevel.Standard)
        sing(scorer, 0, 4_000) { t -> if (t < 2_000) 60f else Float.NaN }
        val scored = scorer.completeUpTo(4_000)
        assertEquals(listOf(100, 0), scored.map { it.score })
        // 格分 200 / 250 → 72，行奖励平均 (1 + 0) / 2 → 5
        assertEquals(77, scorer.total)
    }

    @Test
    fun `key shift moves the reference`() {
        val scorer = Scorer(notes, lines, ScoreLevel.Standard)
        scorer.keyShift = 2
        sing(scorer, 900, 3_500) { reference(it) + 2f }
        assertEquals(100, scorer.completeUpTo(3_500).single().score)
    }

    @Test
    fun `continuous reference pitch is scored, not the rounded semitone`() {
        // 参考音 60.4：唱 60.4 满分；唱 60（差 40 音分）在专家档只拿一部分
        val notes = listOf(PitchNote(1_000, 2_000, 60, 60.4f))
        val lines = listOf(ScoreLine(900, 2_100, own = true))
        val exact = Scorer(notes, lines, ScoreLevel.Expert)
        sing(exact, 900, 2_500) { 60.4f }
        assertEquals(100, exact.completeUpTo(2_500).single().score)
        val rounded = Scorer(notes, lines, ScoreLevel.Expert)
        sing(rounded, 900, 2_500) { 60f }
        assertTrue(rounded.completeUpTo(2_500).single().score < 60)
    }

    @Test
    fun `late entry costs rhythm and completeness`() {
        val scorer = Scorer(notes, lines, ScoreLevel.Standard)
        sing(scorer, 900, 3_500) { t -> if (t < 1_150) Float.NaN else reference(t) }
        val score = scorer.completeUpTo(3_500).single()
        assertTrue("${score.rhythm}", score.rhythm < 0.9f)
        assertTrue("${score.completeness}", score.completeness < 1f)
        assertTrue("${score.score}", score.score in 80..98)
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
        assertNull(scorer.totals)
        sing(scorer, 900, 3_500) { Float.NaN }
        assertEquals(0, scorer.completeUpTo(3_500).single().score)
    }

    @Test
    fun `off level or no notes disables scoring and grades follow the thresholds`() {
        assertFalse(Scorer(notes, lines, ScoreLevel.Off).enabled)
        assertFalse(Scorer(emptyList(), lines, ScoreLevel.Easy).enabled)
        assertEquals("S", Scorer.grade(90))
        assertEquals("A", Scorer.grade(80))
        assertEquals("B", Scorer.grade(65))
        assertEquals("C", Scorer.grade(64))
        assertEquals("完美", Scorer.judge(80))
        assertEquals("很好", Scorer.judge(79))
        assertEquals("不错", Scorer.judge(40))
        assertEquals("加油", Scorer.judge(39))
    }

    @Test
    fun `stored score level migrates from old names and ordinals`() {
        assertEquals(ScoreLevel.Expert, ScoreLevel.fromStored("Expert", 0))
        assertEquals(ScoreLevel.Hard, ScoreLevel.fromStored("Pro", 2))
        // 老版本只存了序号：关、简单、标准、专业
        assertEquals(ScoreLevel.Off, ScoreLevel.fromStored(null, 0))
        assertEquals(ScoreLevel.Easy, ScoreLevel.fromStored(null, 1))
        assertEquals(ScoreLevel.Standard, ScoreLevel.fromStored(null, 2))
        assertEquals(ScoreLevel.Hard, ScoreLevel.fromStored(null, 3))
        assertEquals(ScoreLevel.Standard, ScoreLevel.fromStored("Unknown", 9))
    }
}
