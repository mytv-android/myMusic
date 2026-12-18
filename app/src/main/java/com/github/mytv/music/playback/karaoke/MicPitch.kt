package com.github.mytv.music.playback.karaoke

import kotlin.math.abs

/**
 * 串音判定的参考信号：伴唱处理器送往 AudioTrack 的那份声音（挂在 [Karaoke.outputTap] 上），混成单声道、
 * 按歌曲时间放进环形缓冲（默认 4 秒）。音频线程只拷贝（[onOutput]），话筒分析线程按歌曲时间取窗（[read]）。
 * 送进来的比耳朵听到的早一个输出缓冲（零点几秒），取的时候早就在缓冲里了。
 *
 * 读写用序号锁：重置（跳转、换歌、换采样率）时序号先变奇数再变偶数，读的前后序号不一样就作废这一窗。
 */
class OutputReference(private val seconds: Int = 4) : OutputTap {
    @Volatile
    private var ring = FloatArray(0)

    @Volatile
    var sampleRate = 0
        private set

    /** 上次重置以来写进来的帧数。 */
    @Volatile
    private var written = 0L

    /** 第 0 帧对应的歌曲时间（微秒）。 */
    @Volatile
    private var baseUs = 0L

    @Volatile
    private var sequence = 0

    // 只在音频线程上读写：下一块应该从哪个歌曲时间开始
    private var expectUs = Long.MIN_VALUE

    override fun onOutput(samples: FloatArray, frames: Int, sampleRate: Int, songTimeUs: Long) {
        if (songTimeUs == Long.MIN_VALUE || frames <= 0 || sampleRate <= 0) {
            expectUs = Long.MIN_VALUE
            return
        }
        val expected = expectUs
        if (sampleRate != this.sampleRate || expected == Long.MIN_VALUE || abs(songTimeUs - expected) > RESYNC_US) {
            reset(sampleRate, songTimeUs)
        }
        val buffer = ring
        val size = buffer.size
        val start = written
        var index = (start % size).toInt()
        for (i in 0 until frames) {
            buffer[index] = (samples[2 * i] + samples[2 * i + 1]) * 0.5f
            index++
            if (index == size) index = 0
        }
        written = start + frames
        expectUs = songTimeUs + frames * 1_000_000L / sampleRate
    }

    private fun reset(rate: Int, songTimeUs: Long) {
        sequence++
        if (rate != sampleRate || ring.isEmpty()) ring = FloatArray(rate * seconds)
        sampleRate = rate
        baseUs = songTimeUs
        written = 0
        sequence++
    }

    /** 歌曲时间 [startUs] 起的 [count] 个样本拷进 [out]；还没送到、已经被覆盖或读的时候正在重置，返回 false。 */
    fun read(startUs: Long, out: FloatArray, count: Int): Boolean {
        val seq = sequence
        if (seq and 1 == 1) return false
        val rate = sampleRate
        val buffer = ring
        if (rate <= 0 || buffer.isEmpty() || count > buffer.size / 2) return false
        val base = baseUs
        val end = written
        val first = Math.floorDiv((startUs - base) * rate, 1_000_000L)
        if (first < 0 || first + count > end || first < end - buffer.size + rate / 10) return false
        val size = buffer.size
        var index = (first % size).toInt()
        for (i in 0 until count) {
            out[i] = buffer[index]
            index++
            if (index == size) index = 0
        }
        return sequence == seq
    }

    private companion object {
        const val RESYNC_US = 5_000L
    }
}

/**
 * 串音判定（设计稿 05）：外放时伴奏、导唱会漏进话筒，过了有声门限就测得出音高。拿 [reference] 在同一歌曲时刻
 * 跑同一个 YIN（升降调前的声音，按 [keyShift] 挪），话筒这一帧两条都满足就判为串音，不画、不计分：
 * - 音高：和参考的某个候选差 50 音分以内，或者参考在话筒这个周期上本来就有明显周期性（CMNDF ≤ 0.3）；
 * - 响度：话筒电平 ≤ 参考电平 + 串音增益 + 6dB。
 *
 * 串音增益先用校准值 [couplingDb]（按输出设备记）。唱段以外（前奏、间奏、对方的句子，见 [setSinging]）
 * 话筒明显高于底噪时再持续估一个（话筒 − 参考 的 30% 分位），取两者大的：音量调大了也跟得上。
 * 戴耳机时增益约 −90dB、唱段外话筒也只有底噪，响度这条永远不满足，判定自然失效。
 * 只在话筒分析线程上调 [check]。
 */
class BleedGuard(private val reference: OutputReference) {
    /** 校准测得的串音增益（dB，话筒电平 − 送出去的电平）。 */
    @Volatile
    var couplingDb = KaraokePrefs.NO_COUPLING_DB

    /** 升降调（半音）：送出去的声音还没过 Sonic，参考音高要挪这么多才是耳朵听到的。 */
    @Volatile
    var keyShift = 0

    @Volatile
    private var singingStarts = LongArray(0)

    @Volatile
    private var singingEnds = LongArray(0)

    // 下面只在话筒分析线程上
    private var yin: Yin? = null
    private var buffer = FloatArray(0)
    private val online = FloatArray(ONLINE_CAPACITY)
    private val onlineSorted = FloatArray(ONLINE_CAPACITY)
    private var onlineHead = 0
    private var onlineCount = 0
    private var onlineSince = 0
    private var onlineDb = Float.NEGATIVE_INFINITY

    /** 该自己唱的句子（歌曲时间毫秒，按开始排好、不重叠）；句子以外拿来在线估串音增益。 */
    fun setSinging(starts: LongArray, ends: LongArray) {
        singingStarts = starts
        singingEnds = ends
    }

    /** 此刻用的串音增益：校准值和唱段外在线估的取大。 */
    val effectiveCouplingDb: Float get() = maxOf(couplingDb, onlineDb).coerceAtMost(0f)

    /**
     * 话筒这一帧是不是串音。[songMs] 是这一帧对应的歌曲时间，[midi] 是话筒音高（NaN = 没唱，只用来估增益），
     * [micDb] 是话筒电平，[floorDb] 是话筒此刻的底噪。
     */
    internal fun check(songMs: Long, midi: Float, micDb: Float, floorDb: Float): Boolean {
        val rate = reference.sampleRate
        if (rate <= 0) return false
        val detector = yin?.takeIf { it.sampleRate == rate } ?: Yin(rate).also {
            yin = it
            buffer = FloatArray(it.window)
        }
        val window = detector.window
        val startUs = songMs * 1000 - Yin.centerOf(window) * 1_000_000L / rate
        if (!reference.read(startUs, buffer, window)) return false
        var sum = 0.0
        for (i in 0 until window) sum += buffer[i] * buffer[i]
        val refDb = Yin.dbOf(kotlin.math.sqrt(sum / window).toFloat())
        if (refDb < REFERENCE_FLOOR_DB) return false
        if (!singingAt(songMs) && micDb > floorDb + 6f) learn(micDb - refDb)
        if (midi.isNaN()) return false
        if (micDb > refDb + effectiveCouplingDb + LEVEL_MARGIN_DB) return false
        // 响度够得上串音了，再看音高对不对得上
        val found = detector.analyze(buffer, 0)
        val heard = midi - keyShift
        for (i in 0 until found) {
            if (abs(detector.candidateMidi(i) - heard) <= PITCH_CENTS / 100f) return true
        }
        return detector.periodicityNear(heard, PITCH_CENTS) <= PERIODIC
    }

    private fun singingAt(songMs: Long): Boolean {
        val starts = singingStarts
        val ends = singingEnds
        var lo = 0
        var hi = starts.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (starts[mid] - SINGING_MARGIN_MS <= songMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found >= 0 && songMs < ends[found] + SINGING_MARGIN_MS
    }

    private fun learn(differenceDb: Float) {
        online[onlineHead] = differenceDb
        onlineHead = (onlineHead + 1) % ONLINE_CAPACITY
        if (onlineCount < ONLINE_CAPACITY) onlineCount++
        if (onlineCount < ONLINE_MIN || ++onlineSince < 25) return
        onlineSince = 0
        System.arraycopy(online, 0, onlineSorted, 0, onlineCount)
        java.util.Arrays.sort(onlineSorted, 0, onlineCount)
        onlineDb = onlineSorted[(onlineCount * 0.3f).toInt()]
    }

    /** 换歌、跳转：在线估的增益保留（同一个设备、同一个音量），只清掉分析器。 */
    internal fun reset() {
        yin = null
    }

    companion object {
        /** 话筒音高和参考差多少音分以内算同一个音。 */
        const val PITCH_CENTS = 50f

        /** 响度余量：话筒比「参考 + 串音增益」再高 6dB 以上才算真在唱。 */
        const val LEVEL_MARGIN_DB = 6f
        private const val PERIODIC = 0.3f
        private const val REFERENCE_FLOOR_DB = -60f
        private const val SINGING_MARGIN_MS = 500L
        private const val ONLINE_CAPACITY = 600
        private const val ONLINE_MIN = 100
    }
}

/**
 * 话筒音高管线（纯计算，单元测试直接喂合成信号）：原生采样率、YIN 窗约 42.7ms、每 10ms 一帧，
 * 有声判定和平滑见 [PitchSmoother]，串音交给 [guard]。每帧的时刻是窗里 [Yin.centerOf] 那个样本的采集时刻，
 * 歌曲时间由 [songTime] 换算（输出端时钟，已扣人声对齐）。平滑要看下一帧，帧晚 10ms 吐出来，时刻不变。
 */
internal class MicPitchAnalyzer(val sampleRate: Int) {
    @Volatile
    var songTime: MicEngine.SongTime? = null

    @Volatile
    var guard: BleedGuard? = null

    private val yin = Yin(sampleRate)
    private val window = yin.window
    private val hop = (sampleRate / 100).coerceAtLeast(1)
    private val center = Yin.centerOf(window)
    private val ring = FloatArray(window)
    private val frame = FloatArray(window)
    private val midis = FloatArray(8)
    private val smoother = PitchSmoother()
    private val nanosPerSample = 1e9 / sampleRate
    private var ringPos = 0
    private var filled = 0
    private var sinceHop = 0
    private var pendingNanos = Long.MIN_VALUE
    private var pendingDb = 0f

    /** 断了（丢帧、重开）：窗和平滑都从头来。 */
    fun reset() {
        ringPos = 0
        filled = 0
        sinceHop = 0
        pendingNanos = Long.MIN_VALUE
        smoother.reset()
        guard?.reset()
    }

    /** 喂一段样本（约 −1..1），[firstNanos] 是第一个样本的采集时刻。每出一帧调一次 [emit]。 */
    fun feed(samples: FloatArray, count: Int, firstNanos: Long, emit: (MicEngine.PitchFrame) -> Unit) {
        for (i in 0 until count) {
            ring[ringPos] = samples[i]
            ringPos++
            if (ringPos == window) ringPos = 0
            if (filled < window) filled++
            sinceHop++
            if (filled == window && sinceHop >= hop) {
                sinceHop = 0
                // 窗的最后一个样本是这一段的第 i 个
                val centerNanos = firstNanos + ((i - (window - 1 - center)) * nanosPerSample).toLong()
                analyzeFrame(centerNanos, emit)
            }
        }
    }

    private fun analyzeFrame(centerNanos: Long, emit: (MicEngine.PitchFrame) -> Unit) {
        val tail = window - ringPos
        System.arraycopy(ring, ringPos, frame, 0, tail)
        System.arraycopy(ring, 0, frame, tail, ringPos)
        val found = yin.analyze(frame, 0, GATE_RMS)
        for (k in 0 until found) midis[k] = yin.candidateMidi(k)
        val db = Yin.dbOf(yin.rms)
        val value = smoother.push(midis, found, db)
        val previous = pendingNanos
        if (previous != Long.MIN_VALUE) {
            val songMs = songTime?.songMsAt(previous) ?: Long.MIN_VALUE
            val bleed = if (songMs != Long.MIN_VALUE) guard?.check(songMs, value, pendingDb, smoother.floorDb) == true else false
            emit(MicEngine.PitchFrame(previous, songMs, value, pendingDb, bleed && !value.isNaN()))
        }
        pendingNanos = centerNanos
        pendingDb = db
    }

    private companion object {
        val GATE_RMS = Math.pow(10.0, PitchSmoother.GATE_DB / 20.0).toFloat()
    }
}
