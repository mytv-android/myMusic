package com.github.mytv.music.playback.karaoke

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sqrt

/**
 * Spleeter 2stems 的前后处理，照 sherpa-onnx `offline-source-separation-spleeter-impl.h`：
 * 44.1kHz、n_fft 4096、hop 1024、hann 窗、不居中；取前 1024 个频点的幅度谱，每 512 帧一段喂给
 * 人声 / 伴奏两个模型，软掩码 = v² / (v² + a²)，乘回原复数谱后逆变换、重叠相加。
 *
 * 和 sherpa-onnx 不同的地方：整首不一次性展开（四分钟的歌全谱要三百多 MB），而是一段一段地读、
 * 算、写，重叠相加的尾巴留到下一段；左右声道的人声直接合成单声道写出（播放时从两个声道各减一份）。
 */
internal class SpleeterDsp(
    private val vocals: Model,
    private val accompaniment: Model,
) {
    /** 模型推理：input / output 形状 {2, splits, 512, 1024}。 */
    fun interface Model {
        fun run(input: FloatArray, splits: Int, output: FloatArray)
    }

    /** 读 [count] 个 44.1kHz 立体声样本（从 [start] 起，超出歌曲长度补零）。 */
    fun interface Reader {
        fun read(start: Long, count: Int, left: FloatArray, right: FloatArray)
    }

    private val fft = Fft(N_FFT)
    private val window = FloatArray(N_FFT) { (0.5 - 0.5 * cos(2.0 * PI * it / N_FFT)).toFloat() }

    /**
     * 分离整首，单声道人声按顺序交给 [write]（每次若干样本，总数等于 [totalSamples]）。
     * [progress] 报已完成段数 / 总段数；[cancelled] 为 true 时尽快返回 false。
     */
    fun separate(
        totalSamples: Long,
        reader: Reader,
        write: (FloatArray, Int) -> Unit,
        progress: (Int, Int) -> Unit = { _, _ -> },
        cancelled: () -> Boolean = { false },
    ): Boolean {
        if (totalSamples <= 0) return true
        val numFrames = if (totalSamples <= N_FFT) 1 else ((totalSamples - N_FFT + HOP - 1) / HOP + 1).toInt()
        val chunks = (numFrames + CHUNK - 1) / CHUNK
        val span = (CHUNK - 1) * HOP + N_FFT
        val left = FloatArray(span)
        val right = FloatArray(span)
        val planeSize = CHUNK * BINS
        val specLRe = FloatArray(planeSize)
        val specLIm = FloatArray(planeSize)
        val specRRe = FloatArray(planeSize)
        val specRIm = FloatArray(planeSize)
        val magnitude = FloatArray(2 * planeSize)
        val vocalOut = FloatArray(2 * planeSize)
        val accompanimentOut = FloatArray(2 * planeSize)
        val re = FloatArray(N_FFT)
        val im = FloatArray(N_FFT)
        // 重叠相加的累加器：从 accStart 起覆盖一段加一帧
        val acc = FloatArray(CHUNK * HOP + N_FFT)
        var accStart = 0L
        var written = 0L
        val outBuffer = FloatArray(CHUNK * HOP + N_FFT)

        for (k in 0 until chunks) {
            if (cancelled()) return false
            val frame0 = k * CHUNK
            val frames = minOf(CHUNK, numFrames - frame0)
            reader.read(frame0.toLong() * HOP, span, left, right)
            magnitude.fill(0f)
            for (f in 0 until frames) {
                val base = f * HOP
                for (m in 0 until N_FFT) {
                    val w = window[m]
                    re[m] = left[base + m] * w
                    im[m] = right[base + m] * w
                }
                fft.transform(re, im)
                val row = f * BINS
                for (b in 0 until BINS) {
                    val nb = (N_FFT - b) % N_FFT
                    val zr = re[b]
                    val zi = im[b]
                    val cr = re[nb]
                    val ci = -im[nb]
                    val lr = (zr + cr) * 0.5f
                    val li = (zi + ci) * 0.5f
                    val rr = (zi - ci) * 0.5f
                    val ri = -(zr - cr) * 0.5f
                    specLRe[row + b] = lr
                    specLIm[row + b] = li
                    specRRe[row + b] = rr
                    specRIm[row + b] = ri
                    magnitude[row + b] = sqrt(lr * lr + li * li)
                    magnitude[planeSize + row + b] = sqrt(rr * rr + ri * ri)
                }
            }
            if (cancelled()) return false
            vocals.run(magnitude, 1, vocalOut)
            if (cancelled()) return false
            accompaniment.run(magnitude, 1, accompanimentOut)

            for (f in 0 until frames) {
                re.fill(0f)
                im.fill(0f)
                val row = f * BINS
                for (b in 0 until BINS) {
                    val maskL = mask(vocalOut[row + b], accompanimentOut[row + b])
                    val maskR = mask(vocalOut[planeSize + row + b], accompanimentOut[planeSize + row + b])
                    val vr = (maskL * specLRe[row + b] + maskR * specRRe[row + b]) * 0.5f
                    val vi = (maskL * specLIm[row + b] + maskR * specRIm[row + b]) * 0.5f
                    re[b] = vr
                    im[b] = vi
                    if (b > 0) {
                        re[N_FFT - b] = vr
                        im[N_FFT - b] = -vi
                    }
                }
                fft.transform(re, im, inverse = true)
                val offset = ((frame0 + f).toLong() * HOP - accStart).toInt()
                val scale = 1f / N_FFT
                for (m in 0 until N_FFT) acc[offset + m] += re[m] * scale * window[m]
            }

            // 下一帧从 (frame0 + frames) × HOP 开始，之前的样本都不会再被加
            val last = k == chunks - 1
            val finalEnd = if (last) totalSamples else (frame0 + frames).toLong() * HOP
            val count = (minOf(finalEnd, totalSamples) - accStart).toInt().coerceAtLeast(0)
            for (i in 0 until count) {
                val s = accStart + i
                val denominator = windowSquareSum(s, numFrames)
                outBuffer[i] = if (denominator > 1e-6f) acc[i] / denominator else 0f
            }
            if (count > 0) write(outBuffer, count)
            written += count
            // 累加器往前挪
            System.arraycopy(acc, count, acc, 0, acc.size - count)
            java.util.Arrays.fill(acc, acc.size - count, acc.size, 0f)
            accStart += count
            progress(k + 1, chunks)
        }
        return written == totalSamples
    }

    /** 覆盖样本 [s] 的各帧窗平方和（逆变换的归一化分母）。 */
    private fun windowSquareSum(s: Long, numFrames: Int): Float {
        val first = maxOf(0L, (s - N_FFT + HOP) / HOP)
        val lastFrame = minOf((numFrames - 1).toLong(), s / HOP)
        var sum = 0f
        var i = first
        while (i <= lastFrame) {
            val m = (s - i * HOP).toInt()
            if (m in 0 until N_FFT) {
                val w = window[m]
                sum += w * w
            }
            i++
        }
        return sum
    }

    private fun mask(v: Float, a: Float): Float {
        val v2 = v * v
        return (v2 + 1e-10f / 2f) / (v2 + a * a + 1e-10f)
    }

    companion object {
        const val SAMPLE_RATE = 44_100
        const val N_FFT = 4096
        const val HOP = 1024
        const val BINS = 1024
        const val CHUNK = 512
    }
}
