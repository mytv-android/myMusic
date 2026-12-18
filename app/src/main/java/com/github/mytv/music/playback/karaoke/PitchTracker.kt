package com.github.mytv.music.playback.karaoke

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 音准线上的一个音：歌曲时间（毫秒）。[pitch] 是打分用的连续音高（MIDI，带小数：参考人声这一段有声帧的中位数），
 * [midi] 是取整后画线用的半音。
 */
data class PitchNote(val startMs: Long, val endMs: Long, val midi: Int, val pitch: Float = midi.toFloat())

/**
 * YIN 基频估计（de Cheveigné & Kawahara 2002）。参数照 TarsosDSP / AllKaraoke 的取值（只参考参数，代码自己写）：
 * 累积均值归一化差函数（CMNDF）里第一个低于 0.20 的谷，在原始差函数上抛物线插值细化周期；
 * 窗 2048 @ 48kHz（约 42.7ms，别的采样率按时长换算），65–1000Hz。
 * 差函数里的互相关用 FFT 算：前半窗放实部、整窗放虚部，一次正变换拆出两边的频谱，相乘后一次逆变换。
 *
 * [analyze] 之后读候选（每个低于阈值的谷一个，按周期从短到长，第 0 个就是「第一个谷」）、[rms]，
 * [periodicityNear] 查某个音高附近的周期性（串音判定用）。同一实例只给一个线程用。
 */
internal class Yin(
    val sampleRate: Int,
    val window: Int = windowFor(sampleRate),
    private val threshold: Double = THRESHOLD,
) {
    private val half = window / 2
    private val minTau = floor(sampleRate / MAX_HZ).toInt().coerceAtLeast(2)
    private val maxTau = ceil(sampleRate / MIN_HZ).toInt().coerceAtMost(half - 2)
    private val size = Integer.highestOneBit((window - 1).coerceAtLeast(1)) shl 1
    private val fft = DoubleFft(size)
    private val re = DoubleArray(size)
    private val im = DoubleArray(size)
    private val energy = DoubleArray(window + 1)
    private val diff = DoubleArray(half)
    private val cmndf = DoubleArray(half)
    private val hz = FloatArray(MAX_CANDIDATES)
    private val value = FloatArray(MAX_CANDIDATES)
    private var analyzed = false

    // 这一次分析的窗（细化周期时要回去看原始样本）
    private var source = FloatArray(0)
    private var sourceOffset = 0

    /** 上一次 [analyze] 的候选个数。 */
    var candidates = 0
        private set

    /** 上一次 [analyze] 整窗的均方根，约 0..1。 */
    var rms = 0f
        private set

    fun candidateHz(i: Int): Float = hz[i]

    fun candidateMidi(i: Int): Float = midiOf(hz[i].toDouble())

    /** 候选那个谷的 CMNDF 值（越小越像周期信号）。 */
    fun candidateValue(i: Int): Float = value[i]

    /**
     * 分析 [samples] 里从 [offset] 起的一窗，返回候选个数。整窗均方根低于 [minRms] 时不做变换直接返回 0
     * （静音、底噪省掉 FFT），[rms] 照样更新。
     */
    fun analyze(samples: FloatArray, offset: Int, minRms: Float = 0f): Int {
        candidates = 0
        analyzed = false
        var sum = 0.0
        energy[0] = 0.0
        for (i in 0 until window) {
            val v = samples[offset + i].toDouble()
            sum += v * v
            energy[i + 1] = sum
        }
        rms = sqrt(sum / window).toFloat()
        if (sum < SILENT_ENERGY * window || rms < minRms) return 0
        for (i in 0 until size) {
            re[i] = if (i < half) samples[offset + i].toDouble() else 0.0
            im[i] = if (i < window) samples[offset + i].toDouble() else 0.0
        }
        fft.transform(re, im, inverse = false)
        // Z = A + iX：A_k = (Z_k + conj Z_−k) / 2，X_k = (Z_k − conj Z_−k) / 2i；互相关的频谱 P_k = conj(A_k) · X_k
        val mask = size - 1
        for (k in 0..size / 2) {
            val j = (size - k) and mask
            val zr = re[k]
            val zi = im[k]
            val wr = re[j]
            val wi = im[j]
            val ar = (zr + wr) * 0.5
            val ai = (zi - wi) * 0.5
            val xr = (zi + wi) * 0.5
            val xi = (wr - zr) * 0.5
            val pr = ar * xr + ai * xi
            val pi = ar * xi - ai * xr
            re[k] = pr
            im[k] = pi
            re[j] = pr
            im[j] = -pi
        }
        fft.transform(re, im, inverse = true)
        val e0 = energy[half]
        val last = minOf(half - 1, maxTau + 1)
        diff[0] = 0.0
        cmndf[0] = 1.0
        var running = 0.0
        for (tau in 1..last) {
            val r = re[tau] / size
            val d = (e0 + energy[tau + half] - energy[tau] - 2.0 * r).coerceAtLeast(0.0)
            diff[tau] = d
            running += d
            cmndf[tau] = if (running > 0.0) d * tau / running else 1.0
        }
        analyzed = true
        source = samples
        sourceOffset = offset
        var tau = minTau
        while (tau <= maxTau && candidates < MAX_CANDIDATES) {
            if (cmndf[tau] < threshold) {
                while (tau + 1 <= maxTau && cmndf[tau + 1] < cmndf[tau]) tau++
                record(tau)
                while (tau <= maxTau && cmndf[tau] < threshold) tau++
            } else {
                tau++
            }
        }
        return candidates
    }

    private fun record(tau: Int) {
        // 抛物线插值在原始差函数上做（CMNDF 按周期归一化过，谷底会稍微偏），并且把求和拉长到整窗剩下的部分：
        // 找谷用 YIN 的半窗，细化时多用的样本能压住伴奏 / 串音和人声之间的拍频把谷底拽偏（低音尤其明显）
        val length = window - tau - 1
        val s0 = lagDifference(tau - 1, length)
        val s1 = lagDifference(tau, length)
        val s2 = lagDifference(tau + 1, length)
        val curvature = s0 - 2.0 * s1 + s2
        val shift = if (curvature > 1e-12) ((s0 - s2) / (2.0 * curvature)).coerceIn(-1.0, 1.0) else 0.0
        hz[candidates] = (sampleRate / (tau + shift)).toFloat()
        value[candidates] = cmndf[tau].toFloat()
        candidates++
    }

    /** 窗里前 [length] 个样本和挪 [lag] 之后的差的平方和。 */
    private fun lagDifference(lag: Int, length: Int): Double {
        val x = source
        val base = sourceOffset
        var sum = 0.0
        for (j in base until base + length) {
            val d = x[j].toDouble() - x[j + lag]
            sum += d * d
        }
        return sum
    }

    /**
     * 上一窗在 [midi] 这个音高（±[cents] 音分）对应的周期上有多「周期」：这段周期里 CMNDF 的最小值，
     * 越小越像。没分析过（静音）或周期超出范围时是 1。
     */
    fun periodicityNear(midi: Float, cents: Float): Float {
        if (!analyzed || midi.isNaN()) return 1f
        val center = sampleRate / hzOf(midi)
        val ratio = 2.0.pow(cents / 1200.0)
        val from = floor(center / ratio).toInt().coerceAtLeast(minTau)
        val to = ceil(center * ratio).toInt().coerceAtMost(maxTau)
        if (from > to) return 1f
        var best = 1.0
        for (tau in from..to) if (cmndf[tau] < best) best = cmndf[tau]
        return best.toFloat()
    }

    companion object {
        const val THRESHOLD = 0.20
        const val MIN_HZ = 65.0
        const val MAX_HZ = 1000.0
        private const val MAX_CANDIDATES = 8
        private const val SILENT_ENERGY = 1e-10

        /** 窗长：2048 @ 48kHz 的时长（约 42.7ms）换算到 [sampleRate]，取偶数。 */
        fun windowFor(sampleRate: Int): Int = (((sampleRate * 2048L + 24_000) / 48_000).toInt() and 1.inv()).coerceAtLeast(64)

        /**
         * 一帧的时刻落在窗里第几个样本：差函数主要看前半窗（后半窗只是挪过来比的），
         * 取前半窗的后半段，约整窗的 3/8，起音、收音的判定才不会整体偏晚。
         */
        fun centerOf(window: Int): Int = window * 3 / 8

        fun midiOf(hz: Double): Float = (69.0 + 12.0 * ln(hz / 440.0) / ln(2.0)).toFloat()

        fun midiOf(hz: Float): Float = midiOf(hz.toDouble())

        fun hzOf(midi: Float): Double = 440.0 * 2.0.pow((midi - 69.0) / 12.0)

        /** 均方根（约 0..1）换成 dBFS；静音是 −120。 */
        fun dbOf(rms: Float): Float = if (rms > 1e-6f) (20.0 * log10(rms.toDouble())).toFloat() else -120f
    }
}

/** 基 2 复数 FFT（双精度），原地变换。YIN 的差函数要两个大数相减，单精度会吃掉谷底。 */
private class DoubleFft(private val n: Int) {
    private val cosTable = DoubleArray(n / 2)
    private val sinTable = DoubleArray(n / 2)
    private val reversed = IntArray(n)

    init {
        require(n >= 2 && n and (n - 1) == 0) { "FFT 长度必须是 2 的幂：$n" }
        for (i in 0 until n / 2) {
            val angle = -2.0 * PI * i / n
            cosTable[i] = cos(angle)
            sinTable[i] = sin(angle)
        }
        val bits = Integer.numberOfTrailingZeros(n)
        for (i in 0 until n) reversed[i] = Integer.reverse(i) ushr (32 - bits)
    }

    /** [inverse] 为 true 时做逆变换，不除以 n。 */
    fun transform(re: DoubleArray, im: DoubleArray, inverse: Boolean) {
        for (i in 0 until n) {
            val j = reversed[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var size = 2
        while (size <= n) {
            val half = size / 2
            val step = n / size
            var start = 0
            while (start < n) {
                var k = 0
                for (j in start until start + half) {
                    val wr = cosTable[k]
                    val wi = if (inverse) -sinTable[k] else sinTable[k]
                    val l = j + half
                    val tr = re[l] * wr - im[l] * wi
                    val ti = re[l] * wi + im[l] * wr
                    re[l] = re[j] - tr
                    im[l] = im[j] - ti
                    re[j] += tr
                    im[j] += ti
                    k += step
                }
                start += size
            }
            size *= 2
        }
    }
}

/**
 * 自适应底噪：近 [capacity] 帧（每帧 10ms）电平的 [quantile] 分位。前奏、间奏、换气的地方自然就量到了；
 * 头一秒按最小值（一进来就开唱时分位数还不可信），封顶 [MAX_DB]，免得一直唱不停把底噪抬到唱的电平上。
 */
internal class NoiseFloor(private val capacity: Int = 800, private val quantile: Float = 0.05f) {
    private val ring = FloatArray(capacity)
    private val scratch = FloatArray(capacity)
    private var head = 0
    private var count = 0
    private var sinceUpdate = 0

    var value = START_DB
        private set

    fun add(db: Float) {
        ring[head] = db
        head = (head + 1) % capacity
        if (count < capacity) count++
        if (count <= WARMUP) {
            value = if (count == 1) db else minOf(value, db)
            value = value.coerceAtMost(MAX_DB)
            return
        }
        if (++sinceUpdate < UPDATE_EVERY) return
        sinceUpdate = 0
        System.arraycopy(ring, 0, scratch, 0, count)
        java.util.Arrays.sort(scratch, 0, count)
        value = scratch[(count * quantile).toInt().coerceIn(0, count - 1)].coerceAtMost(MAX_DB)
    }

    fun reset() {
        head = 0
        count = 0
        sinceUpdate = 0
        value = START_DB
    }

    companion object {
        const val START_DB = -90f
        const val MAX_DB = -30f
        private const val WARMUP = 100
        private const val UPDATE_EVERY = 25
    }
}

/**
 * 逐帧音高的后处理，话筒和参考人声共用（参数见设计稿 05）：
 * 1. 有声判定：电平 ≥ −50 dBFS，并且比自适应底噪（[NoiseFloor]）高 12dB；
 * 2. 候选里和上一帧差 5% 以内的优先（第一个谷常是八度错）；
 * 3. ±12 半音的跳变先沿用旧值一帧；
 * 4. 3 帧中值；连续 2 帧有声才算开唱。
 * [push] 吃第 n 帧的候选（MIDI，按周期从短到长）和电平，吐出第 n−1 帧的结果（NaN = 没唱）：
 * 中值和「连续 2 帧」都要看下一帧，所以整条管线晚一帧（10ms），但时刻不偏。
 */
internal class PitchSmoother(private val floor: NoiseFloor = NoiseFloor()) {
    private var last = Float.NaN
    private var held = false
    private val values = FloatArray(3) { Float.NaN }
    private val voiced = BooleanArray(3)
    private var frames = 0
    private var singing = false

    /** 此刻的底噪（dBFS）。 */
    val floorDb: Float get() = floor.value

    fun reset() {
        floor.reset()
        last = Float.NaN
        held = false
        values.fill(Float.NaN)
        voiced.fill(false)
        frames = 0
        singing = false
    }

    fun push(candidates: FloatArray, count: Int, levelDb: Float): Float {
        val gate = levelDb >= GATE_DB && levelDb >= floor.value + ABOVE_FLOOR_DB
        floor.add(levelDb)
        var chosen = Float.NaN
        if (gate && count > 0) {
            chosen = candidates[0]
            val previous = last
            if (!previous.isNaN()) {
                var bestDistance = CONTINUITY_SEMITONES
                for (i in 0 until count) {
                    val distance = abs(candidates[i] - previous)
                    if (distance <= bestDistance) {
                        bestDistance = distance
                        chosen = candidates[i]
                    }
                }
            }
        }
        var value = chosen
        val before = values[2]
        if (!chosen.isNaN() && !before.isNaN() && !held && abs(abs(chosen - before) - 12f) <= OCTAVE_SLACK) {
            value = before
            held = true
        } else {
            held = false
        }
        last = value
        values[0] = values[1]
        values[1] = values[2]
        values[2] = value
        voiced[0] = voiced[1]
        voiced[1] = voiced[2]
        voiced[2] = !value.isNaN()
        frames++
        if (frames < 2) return Float.NaN
        return emit(voiced[2])
    }

    /** 收尾：最后一帧没有下一帧可看，按已经在唱算。 */
    fun flush(): Float {
        if (frames == 0) return Float.NaN
        values[0] = values[1]
        values[1] = values[2]
        values[2] = Float.NaN
        voiced[0] = voiced[1]
        voiced[1] = voiced[2]
        voiced[2] = false
        return emit(next = singing)
    }

    private fun emit(next: Boolean): Float {
        val on = if (singing) voiced[1] else voiced[1] && next
        singing = on
        if (!on) return Float.NaN
        return if (voiced[0] && voiced[2]) median3(values[0], values[1], values[2]) else values[1]
    }

    companion object {
        const val GATE_DB = -50f
        const val ABOVE_FLOOR_DB = 12f

        /** 5% 的频率差折成半音。 */
        private val CONTINUITY_SEMITONES = (12.0 * ln(1.05) / ln(2.0)).toFloat()
        private const val OCTAVE_SLACK = 1f

        fun median3(a: Float, b: Float, c: Float): Float = maxOf(minOf(a, b), minOf(maxOf(a, b), c))
    }
}

/**
 * 参考音高：从干净人声轨（平台伴奏版做差或分离模型的人声）提。和话筒同一条管线（[Yin] + [PitchSmoother]），
 * 离线可以直接在人声轨的采样率上跑；每 10ms 一帧的连续音高按歌缓存在人声轨旁边（`.notes`），
 * 再离线做一遍八度跳变纠正。切音符（[notes]）不进缓存：逐字歌词、歌词偏移变了只重切。
 */
object PitchReference {
    const val FRAME_MS = 10L
    private const val VERSION = 2
    private const val MAGIC = 0x50544348 // "PTCH"

    /** 一个音最短多长（毫秒），滑音、换字中间的碎片比它短就丢掉。 */
    private const val MIN_NOTE_MS = 70L

    /** 同一个音里允许补上的小缺口（帧）。 */
    private const val MAX_HOLE = 2

    /** 偏离这段开头的音高超过这么多半音、连续 [SPLIT_FRAMES] 帧，就在这里切开。 */
    private const val SPLIT_SEMITONES = 0.7f
    private const val SPLIT_FRAMES = 4
    private const val ANCHOR_FRAMES = 15

    /** 切好的一段，头尾偏离中位数超过这么多半音的帧（滑音的尾巴）去掉。 */
    private const val TRIM_SEMITONES = 0.5f

    /** 缓存里有就直接读，没有就现提并存下；取消时返回 null。 */
    fun contour(track: StemTrack, cancelled: () -> Boolean = { false }): FloatArray? {
        track.file?.let { file -> cached(file)?.let { return it } }
        val contour = extract(track, cancelled) ?: return null
        track.file?.let { file -> runCatching { save(cacheFile(file), contour) } }
        return contour
    }

    /** 读缓存；人声轨比缓存新（重新分离、重新对齐过）时作废。 */
    fun cached(stem: File): FloatArray? {
        val file = cacheFile(stem)
        if (!file.exists() || file.lastModified() < stem.lastModified() - 60_000) return null
        return runCatching {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != MAGIC || input.readInt() != VERSION) return null
                val count = input.readInt()
                if (count !in 0..10_000_000) return null
                FloatArray(count) {
                    val cents = input.readShort()
                    if (cents == Short.MIN_VALUE) Float.NaN else cents / 100f
                }
            }
        }.getOrNull()
    }

    /** 整条人声轨逐帧提音高：第 i 帧是歌曲时间 i × 10ms 处，NaN = 没唱。取消时返回 null。 */
    fun extract(track: StemTrack, cancelled: () -> Boolean = { false }): FloatArray? {
        val rate = track.sampleRate
        if (rate <= 0 || track.frames <= 0) return FloatArray(0)
        val yin = Yin(rate)
        val window = yin.window
        val center = Yin.centerOf(window)
        val count = (track.frames.toLong() * 100 / rate).toInt() + 1
        val out = FloatArray(count) { Float.NaN }
        val smoother = PitchSmoother()
        val midis = FloatArray(8)
        val block = rate * 10
        val buffer = FloatArray(block + window)
        var bufferStart = Int.MIN_VALUE / 2
        val minRms = GATE_RMS
        for (i in 0 until count) {
            if (i % 200 == 0 && cancelled()) return null
            val start = (i.toLong() * rate / 100).toInt() - center
            if (start < bufferStart || start + window > bufferStart + buffer.size) {
                bufferStart = start
                track.read(bufferStart, buffer, buffer.size)
            }
            val found = yin.analyze(buffer, start - bufferStart, minRms)
            for (k in 0 until found) midis[k] = yin.candidateMidi(k)
            val value = smoother.push(midis, found, Yin.dbOf(yin.rms))
            if (i > 0) out[i - 1] = value
        }
        if (count > 0) out[count - 1] = smoother.flush()
        correctOctaves(out)
        return out
    }

    /**
     * 离线的八度跳变纠正：在同一段连续有声里看前后各 12 帧的中位数，差了 9 个半音以上的帧挪回中位数那个八度。
     * 不跨过没唱的地方，真的跳八度（中间有换气）不受影响。
     */
    internal fun correctOctaves(contour: FloatArray, radius: Int = 12) {
        val source = contour.copyOf()
        val scratch = FloatArray(radius * 2 + 1)
        var i = 0
        while (i < source.size) {
            if (source[i].isNaN()) {
                i++
                continue
            }
            var end = i
            while (end < source.size && !source[end].isNaN()) end++
            for (k in i until end) {
                var n = 0
                for (j in maxOf(i, k - radius) until minOf(end, k + radius + 1)) scratch[n++] = source[j]
                if (n < 5) continue
                java.util.Arrays.sort(scratch, 0, n)
                val median = scratch[n / 2]
                val diff = source[k] - median
                if (abs(diff) >= 9f) contour[k] = source[k] - 12f * (diff / 12f).roundToInt()
            }
            i = end
        }
    }

    /**
     * 逐帧音高切成音符（按开始时间排好）。[cuts] 是逐字歌词每个字的起止（歌曲时间毫秒）：有就在这些地方强制断开，
     * 一个字一个音、取这个字有声帧的中位数（拖腔里音高明显变了再切开）；没有逐字时间的地方按有声段 + 半音变化切。
     * 每个音头尾滑音的部分去掉，短于 70ms 的丢掉。
     */
    fun notes(contour: FloatArray, cuts: LongArray = LongArray(0), frameMs: Long = FRAME_MS): List<PitchNote> {
        val n = contour.size
        val cutBefore = BooleanArray(n + 1)
        for (ms in cuts) {
            val index = Math.floorDiv(ms + frameMs / 2, frameMs).toInt()
            if (index in 0..n) cutBefore[index] = true
        }
        val notes = ArrayList<PitchNote>()
        val pieces = ArrayList<IntArray>()
        var i = 0
        while (i < n) {
            if (contour[i].isNaN()) {
                i++
                continue
            }
            // 一段连续有声：一两帧的小缺口、两边音高接得上的补上
            var end = i + 1
            while (end < n) {
                if (!contour[end].isNaN()) {
                    if (cutBefore[end]) break
                    end++
                    continue
                }
                var resume = end
                while (resume < n && contour[resume].isNaN() && resume - end < MAX_HOLE) resume++
                val bridged = resume < n && !contour[resume].isNaN() && resume - end <= MAX_HOLE &&
                    abs(contour[resume] - contour[end - 1]) < SPLIT_SEMITONES &&
                    (end..resume).none { cutBefore[it] }
                if (!bridged) break
                end = resume
            }
            pieces.clear()
            splitByPitch(contour, i, end, pieces)
            for (piece in pieces) toNote(contour, piece[0], piece[1], frameMs)?.let(notes::add)
            i = end
        }
        return notes
    }

    /** 一段有声 [from, to) 按音高变化切开：和这段开头的音高（前 15 帧中位数）差 0.7 个半音以上、连续 4 帧，就从第一帧切。 */
    private fun splitByPitch(contour: FloatArray, from: Int, to: Int, out: MutableList<IntArray>) {
        val scratch = FloatArray(ANCHOR_FRAMES)
        var start = from
        var anchor = medianOf(contour, start, minOf(to, start + ANCHOR_FRAMES), scratch)
        var deviating = 0
        var deviationStart = -1
        var k = start
        while (k < to) {
            val v = contour[k]
            if (!v.isNaN() && k - start >= 3 && abs(v - anchor) > SPLIT_SEMITONES) {
                if (deviating == 0) deviationStart = k
                deviating++
                if (deviating >= SPLIT_FRAMES) {
                    out += intArrayOf(start, deviationStart)
                    start = deviationStart
                    anchor = medianOf(contour, start, minOf(to, start + ANCHOR_FRAMES), scratch)
                    deviating = 0
                    k = start
                }
            } else if (!v.isNaN()) {
                deviating = 0
            }
            k++
        }
        out += intArrayOf(start, to)
    }

    /** 去掉头尾滑音、取中位数成一个音；太短返回 null。 */
    private fun toNote(contour: FloatArray, from: Int, to: Int, frameMs: Long): PitchNote? {
        if (to - from < 1) return null
        val scratch = FloatArray(to - from)
        val median = medianOf(contour, from, to, scratch)
        if (median.isNaN()) return null
        var first = from
        var last = to - 1
        while (first < last && (contour[first].isNaN() || abs(contour[first] - median) > TRIM_SEMITONES)) first++
        while (last > first && (contour[last].isNaN() || abs(contour[last] - median) > TRIM_SEMITONES)) last--
        val startMs = (first * frameMs - frameMs / 2).coerceAtLeast(0)
        val endMs = last * frameMs + frameMs / 2
        if (endMs - startMs < MIN_NOTE_MS) return null
        val pitch = medianOf(contour, first, last + 1, scratch)
        return PitchNote(startMs, endMs, pitch.roundToInt(), pitch)
    }

    private fun medianOf(contour: FloatArray, from: Int, to: Int, scratch: FloatArray): Float {
        var n = 0
        for (i in from until to) {
            val v = contour[i]
            if (!v.isNaN() && n < scratch.size) scratch[n++] = v
        }
        if (n == 0) return Float.NaN
        java.util.Arrays.sort(scratch, 0, n)
        return if (n % 2 == 1) scratch[n / 2] else (scratch[n / 2 - 1] + scratch[n / 2]) / 2f
    }

    private fun cacheFile(stem: File) = File(stem.path.substringBeforeLast(".vox") + ".notes")

    private fun save(file: File, contour: FloatArray) {
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(MAGIC)
            out.writeInt(VERSION)
            out.writeInt(contour.size)
            for (v in contour) out.writeShort(if (v.isNaN()) Short.MIN_VALUE.toInt() else (v * 100f).roundToInt().coerceIn(-32_000, 32_000))
        }
    }

    /** 有声门限 −50 dBFS 换成均方根：低于它的帧不做变换。 */
    private val GATE_RMS = 10.0.pow(PitchSmoother.GATE_DB / 20.0).toFloat()
}
