package com.github.mytv.music.playback.karaoke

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

    /** 线性插值重采样成 [rate] 写到 [target]（同样 16 位立体声），平台之间 44.1k / 48k 常常不一样。 */
    fun resampleTo(rate: Int, target: File, cancelled: () -> Boolean = { false }) {
        val ratio = sampleRate.toDouble() / rate
        val total = (frames / ratio).toLong()
        val block = 8192
        val need = (block * ratio).toInt() + 3
        val srcL = FloatArray(need)
        val srcR = FloatArray(need)
        val out = ByteBuffer.allocate(block * 4).order(ByteOrder.LITTLE_ENDIAN)
        RandomAccessFile(target, "rw").use { writer ->
            writer.setLength(0)
            var start = 0L
            while (start < total) {
                if (cancelled()) return
                val count = minOf(block.toLong(), total - start).toInt()
                val from = kotlin.math.floor(start * ratio).toLong()
                readStereo(from, need, srcL, srcR)
                out.clear()
                for (i in 0 until count) {
                    val position = (start + i) * ratio - from
                    val index = position.toInt().coerceIn(0, need - 2)
                    val fraction = (position - index).toFloat()
                    out.putShort(pcm16(srcL[index] + (srcL[index + 1] - srcL[index]) * fraction))
                    out.putShort(pcm16(srcR[index] + (srcR[index + 1] - srcR[index]) * fraction))
                }
                writer.write(out.array(), 0, count * 4)
                start += count
            }
        }
    }

    private fun pcm16(value: Float): Short =
        (value * 32768f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
}

/**
 * 平台伴奏版和原曲对齐（两者同一采样率，按单声道算），全程分块读文件，不把整首放进内存。
 *
 * 先用 10ms 一格的响度包络在 ±[maxOffsetSeconds] 秒里粗找偏移，再在粗偏移附近 ±10ms 用样本做互相关精调，
 * 最后最小二乘求伴奏的增益（原曲 ≈ 增益 × 伴奏 + 人声）。相关峰不够高（不是同一版编曲）、
 * 偏移超出窗口或增益离谱都不用。自动查找窗口 2 秒；手动挑的放宽到 15 秒，剪过前奏的版本也能对上。
 */
internal object InstrumentalAlign {
    /** [offset] 为正表示伴奏要往后挪：原曲第 i 个样本对伴奏第 i − offset 个。 */
    data class Result(val offset: Int, val gain: Float, val correlation: Float)

    const val AUTO_OFFSET_SECONDS = 2
    const val MANUAL_OFFSET_SECONDS = 15
    private const val MIN_CORRELATION = 0.6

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
        if (best < MIN_CORRELATION || cancelled()) return null
        // 精调只看中段 6 秒：开头常有静音
        val coarse = bestLag * hop
        val fine = rate / 100 + hop
        val windowStart = original.frames / 3
        val windowLength = minOf(rate * 6L, original.frames - windowStart).toInt()
        if (windowLength <= rate) return null
        val origWindow = FloatArray(windowLength)
        original.readMono(windowStart, windowLength, origWindow, FloatArray(windowLength))
        val instStart = windowStart - coarse - fine
        val instLength = windowLength + 2 * fine
        val instWindow = FloatArray(instLength)
        instrumental.readMono(instStart, instLength, instWindow, FloatArray(instLength))
        var bestOffset = coarse
        var bestScore = Double.NEGATIVE_INFINITY
        for (delta in -fine..fine) {
            val offset = coarse + delta
            var sum = 0.0
            var i = 0
            while (i < windowLength) {
                // 原曲 windowStart + i 对伴奏 windowStart + i − offset
                val j = (windowStart + i - offset - instStart).toInt()
                if (j in 0 until instLength) sum += origWindow[i] * instWindow[j]
                i += 2
            }
            if (sum > bestScore) {
                bestScore = sum
                bestOffset = offset
            }
        }
        if (abs(bestOffset) > maxOffsetSeconds * rate || cancelled()) return null
        // 增益：整首最小二乘，分块读
        val block = rate * 4
        val o = FloatArray(block)
        val p = FloatArray(block)
        val t = FloatArray(block)
        var num = 0.0
        var den = 0.0
        var start = 0L
        while (start < original.frames) {
            if (cancelled()) return null
            val n = minOf(block.toLong(), original.frames - start).toInt()
            original.readMono(start, n, o, t)
            instrumental.readMono(start - bestOffset, n, p, t)
            for (i in 0 until n) {
                num += o[i] * p[i]
                den += p[i] * p[i]
            }
            start += n
        }
        if (den <= 0.0) return null
        val gain = (num / den).toFloat()
        if (gain !in 0.3f..3f) return null
        return Result(bestOffset, gain, best.toFloat())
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
