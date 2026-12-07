package com.github.mytv.music.playback.karaoke

import kotlin.math.abs
import kotlin.math.roundToInt

/** 打分用的一句：只给自己唱的句子打分（对唱时对方的句子 [own] = false）。 */
data class ScoreLine(val startMs: Long, val endMs: Long, val own: Boolean)

data class LineScore(val line: Int, val score: Int, val pitch: Float, val rhythm: Float, val completeness: Float)

/**
 * 逐句打分：音准 70%、节奏 20%、完整度 10%。
 * - 音准：参考音每 10ms 一格，找 ±25ms 内的话筒音高，八度折叠后差多少音分；容差内满分，再往外两倍容差线性降到 0。没唱的格算 0；
 * - 节奏：每个参考音的起音和它开头差多少（见 [onsetScore]）；
 * - 完整度：参考音时长里出声的比例。
 * 升降调会把参考音一起挪 [keyShift] 个半音。
 */
class Scorer(private val notes: List<PitchNote>, private val lines: List<ScoreLine>, level: ScoreLevel) {
    private val tolerance = level.toleranceCents
    private var times = LongArray(4096)
    private var midis = FloatArray(4096)
    private var count = 0
    private var nextLine = 0
    private val results = ArrayList<LineScore>()

    var keyShift = 0

    val enabled: Boolean get() = tolerance > 0f && notes.isNotEmpty()
    val scores: List<LineScore> get() = results

    /** 已打分句子的平均分；还没有时是 null。 */
    val total: Int? get() = if (results.isEmpty()) null else results.map { it.score }.average().roundToInt()

    /** 话筒一帧：歌曲时间（已扣掉人声对齐）和音高（NaN = 没出声）。时间要大体递增。 */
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

    /** 从头再来：清掉话筒帧和已打的分。 */
    fun reset(fromMs: Long = 0) {
        count = 0
        results.removeAll { lines[it.line].startMs >= fromMs }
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
        var frames = 0
        var voiced = 0
        var pitchSum = 0f
        var rhythmSum = 0f
        for (note in refs) {
            val target = note.midi + keyShift
            var t = maxOf(note.startMs, line.startMs)
            val end = minOf(note.endMs, line.endMs)
            while (t < end) {
                frames++
                val user = userAt(t)
                if (!user.isNaN()) {
                    voiced++
                    val cents = centsOff(user, target.toFloat())
                    pitchSum += if (cents <= tolerance) 1f else (1f - (cents - tolerance) / (2f * tolerance)).coerceAtLeast(0f)
                }
                t += FRAME_MS
            }
            rhythmSum += onsetScore(note.startMs, target.toFloat())
        }
        if (frames == 0) return null
        val pitch = pitchSum / frames
        val rhythm = rhythmSum / refs.size
        val completeness = voiced.toFloat() / frames
        val score = (100f * (0.7f * pitch + 0.2f * rhythm + 0.1f * completeness)).roundToInt().coerceIn(0, 100)
        return LineScore(index, score, pitch, rhythm, completeness)
    }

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
        return best
    }

    /**
     * 起音：起点 −200..+300ms 里离起点最近、音高也对得上（两倍容差内）的那一帧，差 0ms 满分、300ms 降到 0。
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
                if (distance < bestMatch && centsOff(midi, target) <= 2f * tolerance) bestMatch = distance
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

    /** 八度折叠后差多少音分。 */
    private fun centsOff(midi: Float, target: Float): Float {
        var diff = midi - target
        diff -= 12f * (diff / 12f).roundToInt()
        return abs(diff) * 100f
    }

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
        private const val EARLY_MS = 200L
        private const val LATE_MS = 300L
        private const val SETTLE_MS = 300L

        /** 每句唱完弹的评语。 */
        fun judge(score: Int): String = when {
            score >= 95 -> "完美"
            score >= 86 -> "很好"
            score >= 72 -> "不错"
            else -> "加油"
        }

        /** 整首的等级。 */
        fun grade(total: Int): String = when {
            total >= 95 -> "S"
            total >= 85 -> "A"
            total >= 70 -> "B"
            else -> "C"
        }
    }
}
