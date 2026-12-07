package com.github.mytv.music.ui.karaoke

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.KaraokePrefs
import com.github.mytv.music.playback.karaoke.LineScore
import com.github.mytv.music.playback.karaoke.PitchNote
import com.github.mytv.music.playback.karaoke.Scorer
import kotlin.math.roundToInt

/**
 * 歌曲时钟：播放页的进度 100ms 报一次，这里记下报的那一刻，按真实时间外推到任意时刻。
 * 话筒线程的音高帧带着采集时刻，换算成歌曲时间就靠它。
 */
internal class SongClock {
    @Volatile private var base = 0L
    @Volatile private var baseNanos = 0L
    @Volatile var playing = false
        private set

    fun update(positionMs: Long, playing: Boolean, nanos: Long = System.nanoTime()) {
        base = positionMs
        baseNanos = nanos
        this.playing = playing
    }

    fun at(nanos: Long): Long = if (playing) base + (nanos - baseNanos) / 1_000_000 else base

    fun now(): Long = at(System.nanoTime())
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

/** K 歌页这一首的状态：歌词句子、参考音、话筒轨迹、打分。打分和轨迹都在主线程上改。 */
@Stable
internal class KaraokeSession(val songKey: String) {
    var lines by mutableStateOf<List<KLine>>(emptyList())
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
        val all = scorer.scores.toList()
        scores = all
        total = scorer.total
        summary = ScoreSummary(
            pitch = (all.map { it.pitch }.average() * 100).roundToInt(),
            rhythm = (all.map { it.rhythm }.average() * 100).roundToInt(),
            completeness = (all.map { it.completeness }.average() * 100).roundToInt(),
        )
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
        if (scores.isEmpty()) summary = null
        judge = null
        // 跳回去重唱：结尾要重新唱到；还在结尾附近的话下一次进度就会再标上
        reachedEnd = false
        settled = false
        skipped = false
    }
}
