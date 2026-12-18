package com.github.mytv.music.playback.karaoke

import com.github.mytv.music.AppLog
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sqrt

/** [PcmCapture] 解出来的 16 位立体声文件，按块读成单声道或立体声 float（越界补零）。 */
internal class PcmFile(file: File, val sampleRate: Int) : Closeable {
    private val raf = RandomAccessFile(file, "r")
    val frames: Long = raf.length() / 4
    private var bytes = ByteArray(0)

    fun readStereo(start: Long, count: Int, left: FloatArray, right: FloatArray) {
        java.util.Arrays.fill(left, 0, count, 0f)
        java.util.Arrays.fill(right, 0, count, 0f)
        val from = maxOf(start, 0L)
        val to = minOf(start + count, frames)
        if (to <= from) return
        val n = (to - from).toInt()
        if (bytes.size < n * 4) bytes = ByteArray(n * 4)
        raf.seek(from * 4)
        raf.readFully(bytes, 0, n * 4)
        val buffer = ByteBuffer.wrap(bytes, 0, n * 4).order(ByteOrder.LITTLE_ENDIAN)
        val offset = (from - start).toInt()
        for (i in 0 until n) {
            left[offset + i] = buffer.short / 32768f
            right[offset + i] = buffer.short / 32768f
        }
    }

    fun readMono(start: Long, count: Int, out: FloatArray, scratch: FloatArray) {
        readStereo(start, count, out, scratch)
        for (i in 0 until count) out[i] = (out[i] + scratch[i]) * 0.5f
    }

    override fun close() = raf.close()

    /**
     * 重采样成 [rate] 写到 [target]（同样 16 位立体声），平台之间 44.1k / 48k 常常不一样。
     * 四点三次插值：线性插值在高频掉得多（半个样本处 10kHz 掉 2.4dB），伴奏会发闷。
     */
    fun resampleTo(rate: Int, target: File, cancelled: () -> Boolean = { false }) {
        val ratio = sampleRate.toDouble() / rate
        val total = (frames / ratio).toLong()
        val block = 8192
        val need = (block * ratio).toInt() + 5
        val srcL = FloatArray(need)
        val srcR = FloatArray(need)
        val out = ByteBuffer.allocate(block * 4).order(ByteOrder.LITTLE_ENDIAN)
        RandomAccessFile(target, "rw").use { writer ->
            writer.setLength(0)
            var start = 0L
            while (start < total) {
                if (cancelled()) return
                val count = minOf(block.toLong(), total - start).toInt()
                val from = kotlin.math.floor(start * ratio).toLong() - 1
                readStereo(from, need, srcL, srcR)
                out.clear()
                for (i in 0 until count) {
                    val position = (start + i) * ratio - from
                    val index = position.toInt().coerceIn(1, need - 3)
                    val fraction = (position - index).toFloat()
                    out.putShort(pcm16(cubic(srcL, index, fraction)))
                    out.putShort(pcm16(cubic(srcR, index, fraction)))
                }
                writer.write(out.array(), 0, count * 4)
                start += count
            }
        }
    }

    private fun pcm16(value: Float): Short =
        (value * 32768f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
}

/** Catmull-Rom 四点插值：在 [index] 和 [index] + 1 之间、[fraction] 处（要求 index − 1 .. index + 2 都在范围里）。 */
internal fun cubic(y: FloatArray, index: Int, fraction: Float): Float {
    val y0 = y[index - 1]
    val y1 = y[index]
    val y2 = y[index + 1]
    val y3 = y[index + 2]
    val c1 = 0.5f * (y2 - y0)
    val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
    val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
    return ((c3 * fraction + c2) * fraction + c1) * fraction + y1
}

/**
 * 按对齐结果从伴奏版里取出和原曲第 start 帧起对得上的样本（带漂移时三次插值，整数偏移时直接读）。
 */
internal class MappedReader(private val file: PcmFile, private val mapping: InstrumentalAlign.Result) {
    private val integral: Long? = if (mapping.drift == 0.0 && abs(mapping.offset - Math.round(mapping.offset)) < 1e-3) {
        Math.round(mapping.offset)
    } else {
        null
    }
    private var srcL = FloatArray(0)
    private var srcR = FloatArray(0)

    fun readStereo(start: Long, count: Int, left: FloatArray, right: FloatArray) {
        integral?.let {
            file.readStereo(start - it, count, left, right)
            return
        }
        val first = mapping.instrumentalPosition(start)
        val last = mapping.instrumentalPosition(start + count - 1)
        val from = kotlin.math.floor(first).toLong() - 1
        val need = (kotlin.math.floor(last).toLong() - from + 4).toInt().coerceAtLeast(4)
        if (srcL.size < need) {
            srcL = FloatArray(need)
            srcR = FloatArray(need)
        }
        file.readStereo(from, need, srcL, srcR)
        for (i in 0 until count) {
            val position = mapping.instrumentalPosition(start + i) - from
            val index = position.toInt().coerceIn(1, need - 3)
            val fraction = (position - index).toFloat()
            left[i] = cubic(srcL, index, fraction)
            right[i] = cubic(srcR, index, fraction)
        }
    }

    private var scratch = FloatArray(0)

    fun readMono(start: Long, count: Int, out: FloatArray) {
        if (scratch.size < count) scratch = FloatArray(count)
        readStereo(start, count, out, scratch)
        for (i in 0 until count) out[i] = (out[i] + scratch[i]) * 0.5f
    }
}

/**
 * 平台伴奏版和原曲对齐（两者同一采样率，按单声道算），全程分块读文件，不把整首放进内存。
 *
 * 1. 粗对：10ms 一格的响度包络在 ±[maxOffsetSeconds] 秒里找偏移；
 * 2. 分段精对：全曲均匀取若干段（约 20 秒一段，至少 4 段），每段约 3 秒在粗偏移附近 ±30ms 里用 FFT
 *    做互相关，峰值抛物线插值到亚样本。相关系数 ≥ 0.3 的段拿去拟合；两边都有声音、相关却低于 0.15
 *    或峰值落在搜索边上的段算「对不上的段」（中间剪过、换过编曲）；静音段不算；
 * 3. 拟合：各段偏移对时间做直线拟合，得到「起点偏移 + 漂移率」，重采样误差、编码器前置延迟都在这里吃掉；
 *    残差超过 2ms 的段剔掉重拟。剔掉的加上对不上的段多于四分之一，或全曲 25% 和 75% 两处偏移差超过 20ms，
 *    就判对不上——门限参考 karaoke-gen 的 instrumental_conform.py；
 * 4. 增益：按拟合出的映射整首最小二乘（原曲 ≈ 增益 × 伴奏 + 人声）。
 *
 * 逐样本对不上、但整首都跟着原曲走的（[Result.exact] 为 false）：各段偏移在一条直线上 ±20ms 以内、没有中间剪过的段。
 * 酷狗的打分伴奏多是这种——另外制作的伴奏，前奏和原曲的相关只有 0.8，各段偏移有几毫秒的抖动。这种不能拿来做减法，
 * 只能按映射整段替换着放（原唱 / 伴奏两档切），增益取 1（伴奏自己的母带响度）。
 *
 * 自动查找窗口 2 秒；手动挑的放宽到 15 秒，剪过前奏的版本也能对上。
 */
internal object InstrumentalAlign {
    /**
     * 原曲第 i 个样本对伴奏的第 [instrumentalPosition] (i) = i − [offset] − [drift] × i 个样本（可以带小数）。
     * [offset] 为正表示伴奏要往后挪。
     */
    data class Result(
        val offset: Double,
        val drift: Double,
        val gain: Float,
        val correlation: Float,
        /** 逐样本对上（能做减法、连续调人声比例）；false 是只跟得上时间线的另一版伴奏。 */
        val exact: Boolean = true,
    ) {
        fun instrumentalPosition(index: Long): Double = index - offset - drift * index
    }

    const val AUTO_OFFSET_SECONDS = 2
    const val MANUAL_OFFSET_SECONDS = 15
    private const val MIN_ENVELOPE_CORRELATION = 0.5
    private const val MIN_SEGMENT_CORRELATION = 0.3
    private const val FAILED_SEGMENT_CORRELATION = 0.15
    private const val SEGMENT_SECONDS = 20.0
    private const val MIN_SEGMENTS = 4
    private const val MAX_RESIDUAL_SECONDS = 0.002
    private const val MAX_SPREAD_SECONDS = 0.020
    private const val LOOSE_RESIDUAL_SECONDS = 0.020
    private const val LOOSE_SPREAD_SECONDS = 0.100
    private const val SEARCH_SECONDS = 0.03

    fun align(
        original: PcmFile,
        instrumental: PcmFile,
        maxOffsetSeconds: Int = AUTO_OFFSET_SECONDS,
        cancelled: () -> Boolean = { false },
    ): Result? {
        val rate = original.sampleRate
        val hop = rate / 100
        val a = envelope(original, hop)
        val b = envelope(instrumental, hop)
        val maxLag = maxOffsetSeconds * 100
        var bestLag = 0
        var best = -1.0
        for (lag in -maxLag..maxLag) {
            if (lag % 200 == 0 && cancelled()) return null
            val c = normalizedCorrelation(a, b, lag)
            if (c > best) {
                best = c
                bestLag = lag
            }
        }
        if (cancelled()) return null
        if (best < MIN_ENVELOPE_CORRELATION) return reject("包络相关 %.2f（偏移 %d0ms）".format(best, bestLag))
        val segments = segmentOffsets(original, instrumental, bestLag.toLong() * hop, cancelled) ?: return null
        val usable = segments.filter { it.usable }
        val failed = segments.count { it.failed }
        val exact = fit(usable, failed, rate, original.frames)
        // 宽松的一档要有至少 3 段作证，免得一两段碰巧对上就当成同一首
        if (exact == null && usable.size >= 3) {
            val loose = fit(usable, failed, rate, original.frames, LOOSE_RESIDUAL_SECONDS, LOOSE_SPREAD_SECONDS)
            if (loose != null && abs(loose.first) <= maxOffsetSeconds * rate + hop && !cancelled()) {
                AppLog.i(
                    "Karaoke",
                    "伴奏只跟得上时间线：偏移 %.1fms，分段 ".format(loose.first * 1000 / rate) +
                        usable.joinToString(" ") { "%.1f".format(it.offset * 1000 / rate) },
                )
                return Result(loose.first, loose.second, 1f, best.toFloat(), exact = false)
            }
        }
        val fit = exact
            ?: return reject(
                "分段 ${segments.size} 段：" + segments.joinToString(" ") { segment ->
                    if (segment.failed) "×%.2f".format(segment.correlation) else "%.1fms/%.2f".format(segment.offset * 1000 / rate, segment.correlation)
                },
            )
        val (offset, drift) = fit
        if (cancelled()) return null
        if (abs(offset) > maxOffsetSeconds * rate + hop) return reject("偏移 %.0fms 超出范围".format(offset * 1000 / rate))
        val mapping = Result(offset, drift, 1f, best.toFloat())
        // 增益：整首最小二乘，分块读
        val block = rate * 4
        val o = FloatArray(block)
        val p = FloatArray(block)
        val t = FloatArray(block)
        val reader = MappedReader(instrumental, mapping)
        var num = 0.0
        var den = 0.0
        var start = 0L
        while (start < original.frames) {
            if (cancelled()) return null
            val n = minOf(block.toLong(), original.frames - start).toInt()
            original.readMono(start, n, o, t)
            reader.readMono(start, n, p)
            for (i in 0 until n) {
                num += o[i] * p[i]
                den += p[i] * p[i]
            }
            start += n
        }
        if (den <= 0.0) return reject("伴奏是静音")
        val gain = (num / den).toFloat()
        if (gain !in 0.3f..3f) return reject("响度比 %.2f".format(gain))
        return mapping.copy(gain = gain)
    }

    private fun reject(reason: String): Result? {
        AppLog.i("Karaoke", "伴奏对不上：$reason")
        return null
    }

    /** 一段的精确偏移：[center] 是原曲里这段的中点（样本），[offset] 带小数，[correlation] 是归一化相关。 */
    internal data class Segment(val center: Long, val offset: Double, val correlation: Double, val failed: Boolean = false) {
        val usable: Boolean get() = !failed && correlation >= MIN_SEGMENT_CORRELATION
    }

    private fun segmentOffsets(original: PcmFile, instrumental: PcmFile, coarse: Long, cancelled: () -> Boolean): List<Segment>? {
        val rate = original.sampleRate
        var window = Integer.highestOneBit(rate * 3)
        val frames = original.frames
        if (frames < window * 2L) window = Integer.highestOneBit((frames / 2).toInt().coerceAtLeast(1024))
        val search = (rate * SEARCH_SECONDS).toInt()
        val size = Integer.highestOneBit(window + 2 * search - 1) shl 1
        val count = maxOf(MIN_SEGMENTS, Math.round(frames / (SEGMENT_SECONDS * rate)).toInt())
        val fft = Fft(size)
        val xr = FloatArray(size)
        val xi = FloatArray(size)
        val yr = FloatArray(size)
        val yi = FloatArray(size)
        val scratch = FloatArray(window + 2 * search)
        val ySquares = DoubleArray(window + 2 * search + 1)
        val out = ArrayList<Segment>()
        for (k in 0 until count) {
            if (cancelled()) return null
            val center = ((k + 0.5) * frames / count).toLong()
            val start = center - window / 2
            if (start < 0 || start + window > frames) continue
            // 原曲这段 x，伴奏对应那段 y（两头各多 search 个样本）
            xr.fill(0f); xi.fill(0f); yr.fill(0f); yi.fill(0f)
            original.readMono(start, window, xr, scratch)
            val yStart = start - coarse - search
            val yLength = window + 2 * search
            instrumental.readMono(yStart, yLength, yr, scratch)
            var xx = 0.0
            for (i in 0 until window) xx += xr[i] * xr[i]
            ySquares[0] = 0.0
            for (i in 0 until yLength) ySquares[i + 1] = ySquares[i] + yr[i] * yr[i]
            if (xx < window * 1e-6 || ySquares[yLength] < yLength * 1e-6) continue
            fft.transform(xr, xi)
            fft.transform(yr, yi)
            // conj(X) · Y：相关 r[j] = Σ x[i]·y[i + j]
            for (i in 0 until size) {
                val re = xr[i] * yr[i] + xi[i] * yi[i]
                val im = xr[i] * yi[i] - xi[i] * yr[i]
                xr[i] = re
                xi[i] = im
            }
            fft.transform(xr, xi, inverse = true)
            var bestJ = -1
            var bestScore = Double.NEGATIVE_INFINITY
            for (j in 0..2 * search) {
                val energy = ySquares[j + window] - ySquares[j]
                if (energy <= 0.0) continue
                val score = xr[j] / sqrt(energy)
                if (score > bestScore) {
                    bestScore = score
                    bestJ = j
                }
            }
            val correlation = if (bestJ < 0) 0.0 else bestScore / size / sqrt(xx)
            if (bestJ <= 0 || bestJ >= 2 * search || correlation < FAILED_SEGMENT_CORRELATION) {
                out += Segment(center, 0.0, correlation, failed = true)
                continue
            }
            if (correlation < MIN_SEGMENT_CORRELATION) continue
            // 抛物线插值到亚样本
            val y0 = xr[bestJ - 1].toDouble()
            val y1 = xr[bestJ].toDouble()
            val y2 = xr[bestJ + 1].toDouble()
            val denominator = y0 - 2 * y1 + y2
            val fraction = if (denominator < 0.0) (0.5 * (y0 - y2) / denominator).coerceIn(-0.5, 0.5) else 0.0
            // 原曲 start + i 对伴奏 yStart + i + j，即偏移 = start − (yStart + j) = coarse + search − j
            val offset = coarse + search - (bestJ + fraction)
            out += Segment(center, offset, correlation)
        }
        return out
    }

    /** 各段偏移拟合成直线（起点偏移、漂移率）；[failed] 是对不上的段数。对不上返回 null。 */
    internal fun fit(
        segments: List<Segment>,
        failed: Int,
        rate: Int,
        frames: Long,
        residualSeconds: Double = MAX_RESIDUAL_SECONDS,
        spreadSeconds: Double = MAX_SPREAD_SECONDS,
    ): Pair<Double, Double>? {
        if (segments.isEmpty()) return null
        val limit = residualSeconds * rate
        val kept = segments.toMutableList()
        while (true) {
            val (offset, drift) = lineFit(kept)
            val worst = kept.maxBy { abs(it.offset - (offset + drift * it.center)) }
            if (abs(worst.offset - (offset + drift * worst.center)) <= limit) {
                val bad = segments.size - kept.size + failed
                if (bad * 4 > segments.size + failed) return null
                // 全曲 25% 和 75% 两处差太多：中间剪过、或者根本不是同一版
                if (abs(drift * frames * 0.5) > spreadSeconds * rate) return null
                return offset to drift
            }
            kept.remove(worst)
            if (kept.isEmpty()) return null
        }
    }

    private fun lineFit(segments: List<Segment>): Pair<Double, Double> {
        if (segments.size == 1) return segments[0].offset to 0.0
        val n = segments.size
        val mx = segments.sumOf { it.center.toDouble() } / n
        val my = segments.sumOf { it.offset } / n
        var sxy = 0.0
        var sxx = 0.0
        for (s in segments) {
            val dx = s.center - mx
            sxy += dx * (s.offset - my)
            sxx += dx * dx
        }
        val drift = if (sxx > 0.0) sxy / sxx else 0.0
        return (my - drift * mx) to drift
    }

    private fun envelope(file: PcmFile, hop: Int): FloatArray {
        val count = (file.frames / hop).toInt()
        val out = FloatArray(count)
        val block = hop * 400
        val buffer = FloatArray(block)
        val scratch = FloatArray(block)
        var k = 0
        var start = 0L
        while (k < count) {
            val n = minOf(block.toLong(), file.frames - start).toInt()
            file.readMono(start, n, buffer, scratch)
            var m = 0
            while (m + hop <= n && k < count) {
                var sum = 0f
                for (q in m until m + hop) sum += buffer[q] * buffer[q]
                out[k++] = sqrt(sum / hop)
                m += hop
            }
            start += n
            if (n < block) break
        }
        return out
    }

    private fun normalizedCorrelation(a: FloatArray, b: FloatArray, lag: Int): Double {
        var ma = 0.0
        var mb = 0.0
        var n = 0
        for (i in a.indices) {
            val j = i - lag
            if (j !in b.indices) continue
            ma += a[i]
            mb += b[j]
            n++
        }
        if (n < 100) return -1.0
        ma /= n
        mb /= n
        var sab = 0.0
        var saa = 0.0
        var sbb = 0.0
        for (i in a.indices) {
            val j = i - lag
            if (j !in b.indices) continue
            val x = a[i] - ma
            val y = b[j] - mb
            sab += x * y
            saa += x * x
            sbb += y * y
        }
        return if (saa <= 0.0 || sbb <= 0.0) -1.0 else sab / sqrt(saa * sbb)
    }
}

/** 把 [file] 当成 [rate] 采样率的立体声来读（四点三次插值），分离模型要固定的 44.1kHz。 */
internal class ResampledReader(private val file: PcmFile, val rate: Int) {
    private val ratio = file.sampleRate.toDouble() / rate

    /** 重采样后的总帧数。 */
    val frames: Long = (file.frames / ratio).toLong()

    private var srcL = FloatArray(0)
    private var srcR = FloatArray(0)

    fun read(start: Long, count: Int, left: FloatArray, right: FloatArray) {
        if (file.sampleRate == rate) {
            file.readStereo(start, count, left, right)
            return
        }
        val from = kotlin.math.floor(start * ratio).toLong() - 1
        val need = (count * ratio).toInt() + 5
        if (srcL.size < need) {
            srcL = FloatArray(need)
            srcR = FloatArray(need)
        }
        file.readStereo(from, need, srcL, srcR)
        for (i in 0 until count) {
            val position = (start + i) * ratio - from
            val index = position.toInt().coerceIn(1, need - 3)
            val fraction = (position - index).toFloat()
            left[i] = cubic(srcL, index, fraction)
            right[i] = cubic(srcR, index, fraction)
        }
    }
}
