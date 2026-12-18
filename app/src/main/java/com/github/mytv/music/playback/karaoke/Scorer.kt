package com.github.mytv.music.playback.karaoke

import kotlin.math.abs
import kotlin.math.roundToInt

/** 打分用的一句：只给自己唱的句子打分（对唱时对方的句子 [own] = false）。 */
data class ScoreLine(val startMs: Long, val endMs: Long, val own: Boolean)

/**
 * 一句的分：[score] 0–100；[pitch] 唱着的时候准不准、[rhythm] 起音快慢、[completeness] 参考音里出声的比例，都是 0..1，
 * 只拿来显示（音准 / 节奏 / 完整三条），总分不按它们加权。
 */
data class LineScore(val line: Int, val score: Int, val pitch: Float, val rhythm: Float, val completeness: Float)

/** 整首到目前为止的三项（0..1），按参考音时长加权。 */
data class ScoreTotals(val pitch: Float, val rhythm: Float, val completeness: Float)

/**
 * 逐句打分，照 Performous / UltraStar Deluxe / Vocaluxe 的做法（只参考参数和公式）：
 * - 参考音每 10ms 一格，找 ±25ms 内的话筒音高，八度折叠到参考音 ±6 个半音以内，按难度的斜坡给 0..1：
 *   差 [ScoreLevel.fullCents] 以内满分，到 [ScoreLevel.zeroCents] 线性降到 0（Performous）；
 * - 没唱、串音的格是 0；两头都唱着、中间断开不超过 100ms 的格不算断，按近的那一边算（AllKaraoke）；
 * - 句完成度 f = 这句得到的格分 ÷ 这句参考音的格数；行奖励 f ≤ 0.4 得 0、≥ 0.9 满、中间 ((f − 0.4) × 2)²（USDX / Vocaluxe）；
 * - 每句 0–100 = 90 × f + 10 × 行奖励；总分 = 90 × 全部格分 ÷ 全部格数（长音占分多）+ 10 × 行奖励的平均；
 * - 一句 ≥ 80 算「完美」（Performous）。
 * 升降调会把参考音一起挪 [keyShift] 个半音。
 */
class Scorer(private val notes: List<PitchNote>, private val lines: List<ScoreLine>, private val level: ScoreLevel) {
    private var times = LongArray(4096)
    private var midis = FloatArray(4096)
    private var count = 0
    private var nextLine = 0
    private val results = ArrayList<LineScore>()
    private val tallies = ArrayList<Tally>()

    /** 一句的原始计数，总分按它们加权。 */
    private class Tally(
        val line: Int,
        val cells: Int,
        val hit: Float,
        val voiced: Int,
        val pitchSum: Float,
        val rhythmSum: Float,
        val noteCount: Int,
        val bonus: Float,
    )

    var keyShift = 0

    val enabled: Boolean get() = level != ScoreLevel.Off && notes.isNotEmpty()
    val scores: List<LineScore> get() = results

    /** 到目前为止的总分；还没打出分时是 null。 */
    val total: Int?
        get() {
            if (tallies.isEmpty()) return null
            val cells = tallies.sumOf { it.cells }
            if (cells == 0) return null
            val hit = tallies.sumOf { it.hit.toDouble() }
            val bonus = tallies.sumOf { it.bonus.toDouble() } / tallies.size
            return (NOTE_POINTS * hit / cells + BONUS_POINTS * bonus).roundToInt().coerceIn(0, 100)
        }

    /** 三项按时长加权的值；还没打出分时是 null。 */
    val totals: ScoreTotals?
        get() {
            if (tallies.isEmpty()) return null
            val cells = tallies.sumOf { it.cells }
            val voiced = tallies.sumOf { it.voiced }
            val notes = tallies.sumOf { it.noteCount }
            return ScoreTotals(
                pitch = if (voiced > 0) tallies.sumOf { it.pitchSum.toDouble() }.toFloat() / voiced else 0f,
                rhythm = if (notes > 0) tallies.sumOf { it.rhythmSum.toDouble() }.toFloat() / notes else 0f,
                completeness = if (cells > 0) voiced.toFloat() / cells else 0f,
            )
        }

    /** 话筒一帧：歌曲时间和音高（NaN = 没出声或串音）。时间要大体递增。 */
    fun addFrame(songMs: Long, midi: Float) {
        if (count > 0 && songMs < times[count - 1] - 1000) {
            // 往回跳了（重唱、拖进度）：之后的旧帧作废
            var keep = count
            while (keep > 0 && times[keep - 1] > songMs) keep--
            count = keep
        }
        if (count == times.size) {
            times = times.copyOf(count * 2)
            midis = midis.copyOf(count * 2)
        }
        times[count] = songMs
        midis[count] = midi
        count++
    }

    /** 从头再来：清掉话筒帧和 [fromMs] 以后的分。 */
    fun reset(fromMs: Long = 0) {
        count = 0
        results.removeAll { lines[it.line].startMs >= fromMs }
        tallies.removeAll { lines[it.line].startMs >= fromMs }
        nextLine = lines.indexOfFirst { it.endMs > fromMs }.let { if (it < 0) lines.size else it }
    }

    /** 唱完（结束超过 300ms）还没打分的句子现在打，返回新打出的分。 */
    fun completeUpTo(songMs: Long): List<LineScore> {
        if (!enabled) return emptyList()
        val out = ArrayList<LineScore>()
        while (nextLine < lines.size && lines[nextLine].endMs + SETTLE_MS <= songMs) {
            val line = lines[nextLine]
            if (line.own) scoreLine(nextLine, line)?.let {
                results += it
                out += it
            }
            nextLine++
        }
        return out
    }

    private fun scoreLine(index: Int, line: ScoreLine): LineScore? {
        val refs = notes.filter { it.endMs > line.startMs && it.startMs < line.endMs }
        if (refs.isEmpty()) return null
        var cells = 0
        var voiced = 0
        var hit = 0f
        var pitchSum = 0f
        var rhythmSum = 0f
        for (note in refs) {
            val target = note.pitch + keyShift
            var t = maxOf(note.startMs, line.startMs)
            val end = minOf(note.endMs, line.endMs)
            while (t < end) {
                cells++
                val user = userAt(t)
                if (!user.isNaN()) {
                    voiced++
                    val score = frameScore(centsOff(user, target), level)
                    hit += score
                    pitchSum += score
                }
                t += FRAME_MS
            }
            rhythmSum += onsetScore(note.startMs, target)
        }
        if (cells == 0) return null
        val completion = hit / cells
        val bonus = lineBonus(completion)
        tallies += Tally(index, cells, hit, voiced, pitchSum, rhythmSum, refs.size, bonus)
        val score = (NOTE_POINTS * completion + BONUS_POINTS * bonus).roundToInt().coerceIn(0, 100)
        return LineScore(
            line = index,
            score = score,
            pitch = if (voiced > 0) pitchSum / voiced else 0f,
            rhythm = rhythmSum / refs.size,
            completeness = voiced.toFloat() / cells,
        )
    }

    /**
     * [t] 处唱的音高：±25ms 内最近的有声帧；没有时看两边最近的有声帧，隔得不超过 100ms（中间只是断了一下）
     * 就按近的那一边算，否则是 NaN。
     */
    private fun userAt(t: Long): Float {
        val i = lowerBound(t - MATCH_MS)
        var best = Float.NaN
        var bestDistance = Long.MAX_VALUE
        var k = i
        while (k < count && times[k] <= t + MATCH_MS) {
            val d = abs(times[k] - t)
            if (!midis[k].isNaN() && d < bestDistance) {
                bestDistance = d
                best = midis[k]
            }
            k++
        }
        if (!best.isNaN()) return best
        var before = lowerBound(t) - 1
        while (before >= 0 && midis[before].isNaN() && t - times[before] <= GAP_MS) before--
        var after = lowerBound(t)
        while (after < count && midis[after].isNaN() && times[after] - t <= GAP_MS) after++
        if (before < 0 || after >= count || midis[before].isNaN() || midis[after].isNaN()) return Float.NaN
        // 两个有声帧之间空出来的时长
        if (times[after] - times[before] - FRAME_MS > GAP_MS) return Float.NaN
        return if (t - times[before] <= times[after] - t) midis[before] else midis[after]
    }

    /**
     * 起音（只显示用）：起点 −200..+300ms 里离起点最近、音高也在斜坡以内的那一帧，差 0ms 满分、300ms 降到 0。
     * 连着唱（上一个音没断）时起点那一帧就对得上，不算晚；一直没对上音高只按出声时间给一半。
     */
    private fun onsetScore(onset: Long, target: Float): Float {
        var k = lowerBound(onset - EARLY_MS)
        var bestMatch = Long.MAX_VALUE
        var bestVoiced = Long.MAX_VALUE
        while (k < count && times[k] <= onset + LATE_MS) {
            val midi = midis[k]
            if (!midi.isNaN()) {
                val distance = abs(times[k] - onset)
                if (distance < bestVoiced) bestVoiced = distance
                if (distance < bestMatch && centsOff(midi, target) < level.zeroCents) bestMatch = distance
            }
            k++
        }
        return when {
            bestMatch != Long.MAX_VALUE -> timing(bestMatch)
            bestVoiced != Long.MAX_VALUE -> timing(bestVoiced) * 0.5f
            else -> 0f
        }
    }

    private fun timing(distance: Long): Float = (1f - distance / LATE_MS.toFloat()).coerceAtLeast(0f)

    private fun lowerBound(t: Long): Int {
        var lo = 0
        var hi = count
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (times[mid] < t) lo = mid + 1 else hi = mid
        }
        return lo
    }

    companion object {
        private const val FRAME_MS = 10L
        private const val MATCH_MS = 25L
        private const val GAP_MS = 100L
        private const val EARLY_MS = 200L
        private const val LATE_MS = 300L
        private const val SETTLE_MS = 300L
        private const val NOTE_POINTS = 90.0
        private const val BONUS_POINTS = 10.0

        /** 一句到这个分数算「完美」（Performous：一句 80%）。 */
        const val PERFECT = 80

        /** 八度折叠到 ±6 个半音以内之后差多少音分。 */
        fun centsOff(midi: Float, target: Float): Float {
            var diff = midi - target
            diff -= 12f * (diff / 12f).roundToInt()
            return abs(diff) * 100f
        }

        /** 一格的分（0..1）：[ScoreLevel.fullCents] 以内满分，到 [ScoreLevel.zeroCents] 线性降到 0。 */
        fun frameScore(cents: Float, level: ScoreLevel): Float {
            if (level == ScoreLevel.Off) return 0f
            return when {
                cents <= level.fullCents -> 1f
                cents >= level.zeroCents -> 0f
                else -> (level.zeroCents - cents) / (level.zeroCents - level.fullCents)
            }
        }

        /** 行奖励（0..1）：完成度 ≤ 0.4 得 0，≥ 0.9 满分，中间 ((f − 0.4) × 2)²。 */
        fun lineBonus(completion: Float): Float = when {
            completion <= 0.4f -> 0f
            completion >= 0.9f -> 1f
            else -> ((completion - 0.4f) * 2f).let { it * it }
        }

        /** 每句唱完弹的评语。 */
        fun judge(score: Int): String = when {
            score >= PERFECT -> "完美"
            score >= 60 -> "很好"
            score >= 40 -> "不错"
            else -> "加油"
        }

        /** 整首的等级。 */
        fun grade(total: Int): String = when {
            total >= 90 -> "S"
            total >= 80 -> "A"
            total >= 65 -> "B"
            else -> "C"
        }
    }
}
