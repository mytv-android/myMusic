package com.github.mytv.music.ui.karaoke

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.mytv.music.playback.PlaybackClock
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.KaraokePrefs
import com.github.mytv.music.playback.karaoke.LineScore
import com.github.mytv.music.playback.karaoke.PitchNote
import com.github.mytv.music.playback.karaoke.Scorer
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 歌曲时钟：此刻耳朵听到的歌曲时间。
 *
 * 有 [output]（[PlaybackClock]，AudioSink 报的位置，ExoPlayer 已经扣过 AudioTrack 缓冲和设备延迟）时按它走：
 * 它在渲染器时间轴上（含播放列表各项的偏移），歌曲时间 = 渲染器时间 − 这一项的偏移。偏移本身拿不到，
 * 用播放页报的进度（[update]，100ms 一次）估：两者之差取最近 3 秒的中位数，跳转、刚开始放的一秒不算；
 * 第一项（点歌、换队列）的偏移正好是 Media3 的 10¹² 微秒，估的值离它 60ms 以内就直接用它。
 * 换歌时 [resetOffset]。估出来之前、输出端还没报位置（刚跳转）时退回旧办法：进度按真实时间外推。
 *
 * 话筒分析线程按采集时刻 [at] 换算，界面每帧 [now]，都只读 volatile 字段。
 */
internal class SongClock(private val output: PlaybackClock? = null) {
    @Volatile private var base = 0L
    @Volatile private var baseNanos = 0L
    @Volatile var playing = false
        private set

    /** 渲染器时间 − 歌曲时间（微秒）；还没估出来是 [UNKNOWN]。 */
    @Volatile private var offsetUs = UNKNOWN

    // 下面只在界面线程上
    private val samples = LongArray(WINDOW)
    private val sorted = LongArray(WINDOW)
    private var sampleCount = 0
    private var sampleHead = 0
    private var outliers = 0
    private var settleUntil = 0L

    fun update(positionMs: Long, playing: Boolean, nanos: Long = System.nanoTime()) {
        val predicted = fallbackAt(nanos)
        val resumed = playing && !this.playing
        base = positionMs
        baseNanos = nanos
        this.playing = playing
        // 跳转、刚开始放：播放页的进度要一会儿才和声音对上
        if (resumed || abs(positionMs - predicted) > JUMP_MS) settleUntil = nanos + SETTLE_NANOS
        val clock = output ?: return
        if (!playing || nanos < settleUntil) return
        val audible = clock.audibleUs(nanos)
        if (audible == PlaybackClock.UNSET) return
        addSample(audible - positionMs * 1000)
    }

    /** 换歌：新的一项偏移不一样，重新估。 */
    fun resetOffset() {
        offsetUs = UNKNOWN
        sampleCount = 0
        sampleHead = 0
        outliers = 0
    }

    private fun addSample(candidate: Long) {
        val current = offsetUs
        if (current != UNKNOWN && abs(candidate - current) > OUTLIER_US) {
            // 连着好几次对不上：偏移变了（无缝接到下一首而页面还没换歌），重新估
            if (++outliers < MAX_OUTLIERS) return
            resetOffset()
        }
        outliers = 0
        samples[sampleHead] = candidate
        sampleHead = (sampleHead + 1) % WINDOW
        if (sampleCount < WINDOW) sampleCount++
        if (sampleCount < MIN_SAMPLES) return
        System.arraycopy(samples, 0, sorted, 0, sampleCount)
        java.util.Arrays.sort(sorted, 0, sampleCount)
        val median = sorted[sampleCount / 2]
        offsetUs = if (abs(median - FIRST_ITEM_OFFSET_US) <= SNAP_US) FIRST_ITEM_OFFSET_US else median
    }

    fun at(nanos: Long): Long {
        val clock = output
        val offset = offsetUs
        if (clock != null && offset != UNKNOWN) {
            val ref = System.nanoTime()
            val audible = clock.audibleUs(ref)
            if (audible != PlaybackClock.UNSET) {
                // 从「现在」按倍速推到 nanos：话筒帧的采集时刻在过去几十毫秒，不受输出时钟往回推的上限影响
                val elapsedUs = if (playing) ((nanos - ref) / 1000 * clock.playbackSpeed).toLong() else 0L
                return Math.floorDiv(audible - offset + elapsedUs, 1000L)
            }
        }
        return fallbackAt(nanos)
    }

    private fun fallbackAt(nanos: Long): Long = if (playing) base + (nanos - baseNanos) / 1_000_000 else base

    fun now(): Long = at(System.nanoTime())

    private companion object {
        const val UNKNOWN = Long.MIN_VALUE

        /** Media3 MediaPeriodQueue.INITIAL_RENDERER_POSITION_OFFSET_US：队列重建后第一项的渲染器偏移。 */
        const val FIRST_ITEM_OFFSET_US = 1_000_000_000_000L
        const val SNAP_US = 60_000L
        const val WINDOW = 31
        const val MIN_SAMPLES = 5
        const val OUTLIER_US = 150_000L
        const val MAX_OUTLIERS = 8
        const val JUMP_MS = 2_000L
        const val SETTLE_NANOS = 1_000_000_000L
    }
}

/** 话筒音高的近几秒（歌曲时间、MIDI，NaN 是没唱），音准线画轨迹用。只在主线程读写。 */
internal class MicTrail(capacity: Int = 1024) {
    private val times = LongArray(capacity)
    private val midis = FloatArray(capacity)
    private var head = 0
    var size = 0
        private set

    fun add(timeMs: Long, midi: Float) {
        if (size > 0 && timeMs < time(size - 1) - 500) clear()
        times[head] = timeMs
        midis[head] = midi
        head = (head + 1) % times.size
        if (size < times.size) size++
    }

    fun clear() {
        size = 0
        head = 0
    }

    /** 第 [i] 个（0 最旧）。 */
    fun time(i: Int): Long = times[index(i)]
    fun midi(i: Int): Float = midis[index(i)]

    private fun index(i: Int) = (head - size + i + times.size * 2) % times.size
}

data class ScoreSummary(val pitch: Int, val rhythm: Int, val completeness: Int)

/** 一句唱完飘出来的评语，[atMs] 是打出来的那一刻（uptime 毫秒）。 */
data class JudgeFlash(val label: String, val score: Int, val atMs: Long)

/**
 * 逐字歌词的字界（歌曲时间毫秒，排好序、去重），切参考音符用。只认真的逐字时间：
 * 只有行时间的句子（[KtvLines.evenSplit] 按字数均分出来的，各字一样长、首尾相接）不算。
 */
internal fun syllableCuts(lines: List<KLine>): LongArray {
    val cuts = ArrayList<Long>()
    for (line in lines) {
        val words = line.words
        if (words.size < 2) continue
        val lengths = words.map { it.endMs - it.startMs }
        val even = lengths.max() - lengths.min() <= 2 && words.zipWithNext().all { (a, b) -> a.endMs == b.startMs }
        if (even) continue
        for (word in words) {
            cuts += word.startMs
            cuts += word.endMs
        }
    }
    return cuts.distinct().sorted().toLongArray()
}

/** K 歌页这一首的状态：歌词句子、参考音、话筒轨迹、打分。打分和轨迹都在主线程上改。 */
@Stable
internal class KaraokeSession(val songKey: String) {
    var lines by mutableStateOf<List<KLine>>(emptyList())

    /** 参考人声逐帧的音高（10ms 一帧），离线提好、按歌缓存；没有干净人声轨时是 null。 */
    var contour by mutableStateOf<FloatArray?>(null)
    var notes by mutableStateOf<List<PitchNote>>(emptyList())
    var micOn by mutableStateOf(false)
    var total by mutableStateOf<Int?>(null)
    var summary by mutableStateOf<ScoreSummary?>(null)
    var judge by mutableStateOf<JudgeFlash?>(null)
    var scores by mutableStateOf<List<LineScore>>(emptyList())
    val trail = MicTrail()
    var scorer by mutableStateOf<Scorer?>(null)

    // 结算和录音用：换歌那一刻 Karaoke 的状态已经归零，这里记着这首最后的样子
    var keyShift = 0
    var accompaniment: AccompanimentSource? = null

    /** 唱到了结尾附近（没按「切歌」）：换歌或播完时出结算页。 */
    var reachedEnd = false

    /** 按了「切歌」：这首不出结算。 */
    var skipped = false

    /** 这首的结算页已经出过。 */
    var settled = false

    /** 歌词时间偏移（毫秒，正数 = 往后挪），只对这首歌，按歌记住。 */
    var lyricOffset by mutableIntStateOf(KaraokePrefs.lyricOffsetMs(songKey))
        private set

    fun changeLyricOffset(ms: Int) {
        lyricOffset = ms
        KaraokePrefs.setLyricOffsetMs(songKey, ms)
    }

    /** 有参考音（人声轨可用）才画音准线、才打分。 */
    val hasLane: Boolean get() = notes.isNotEmpty()
    val scoring: Boolean get() = hasLane && micOn && scorer?.enabled == true

    fun onScored(fresh: List<LineScore>, nowMs: Long) {
        val scorer = scorer ?: return
        if (fresh.isEmpty()) return
        scores = scorer.scores.toList()
        total = scorer.total
        summary = scorer.totals?.let {
            ScoreSummary(
                pitch = (it.pitch * 100).roundToInt(),
                rhythm = (it.rhythm * 100).roundToInt(),
                completeness = (it.completeness * 100).roundToInt(),
            )
        }
        val last = fresh.last()
        judge = JudgeFlash(Scorer.judge(last.score), last.score, nowMs)
    }

    /** 重唱：从 [fromMs] 起的分和轨迹作废。 */
    fun restart(fromMs: Long = 0) {
        scorer?.reset(fromMs)
        trail.clear()
        val scorer = scorer
        scores = scorer?.scores?.toList().orEmpty()
        total = scorer?.total
        summary = scorer?.totals?.let {
            ScoreSummary((it.pitch * 100).roundToInt(), (it.rhythm * 100).roundToInt(), (it.completeness * 100).roundToInt())
        }
        judge = null
        // 跳回去重唱：结尾要重新唱到；还在结尾附近的话下一次进度就会再标上
        reachedEnd = false
        settled = false
        skipped = false
    }
}
