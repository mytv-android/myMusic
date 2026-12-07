package com.github.mytv.music.playback.karaoke

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sin

/**
 * 实时消人声的人声估计：短时傅里叶变换（sqrt-sine 窗、50% 重叠），逐频点估左右声道里「相位一致、响度相当」
 * 的中置成分，只在 120Hz–8kHz 里取。伴唱处理器逐帧调 [analyze]，录音合成时用 [extract] 整首离线跑。
 *
 * 帧长 [n]（48kHz 及以下 2048，更高 4096），跳步 n/2。同一实例只给一个线程用。
 */
internal class CenterExtractor(val n: Int, rate: Int) {
    val hop = n / 2

    /** sqrt-sine：分析、合成各乘一次，50% 重叠相加正好还原。 */
    val window = FloatArray(n) { sin(PI * (it + 0.5) / n).toFloat() }
    private val fft = Fft(n)
    private val specRe = FloatArray(n)
    private val specIm = FloatArray(n)
    private val centerRe = FloatArray(n)
    private val centerIm = FloatArray(n)
    private val maskSmooth = FloatArray(n / 2 + 1)
    private val binLo = ceil(LOW_HZ * n / rate).toInt().coerceAtLeast(1)
    private val binHi = floor(HIGH_HZ * n / rate).toInt().coerceAtMost(n / 2 - 1)

    /** 上一帧取样范围里的中、侧能量：判断单声道用。 */
    var mid = 0.0
        private set
    var side = 0.0
        private set

    fun reset() {
        maskSmooth.fill(0f)
    }

    /** 一帧（[n] 个未加窗的样本）估中置成分，合成后叠进 [ola]（已乘合成窗）。 */
    fun analyze(frameL: FloatArray, frameR: FloatArray, ola: FloatArray) {
        for (m in 0 until n) {
            val w = window[m]
            specRe[m] = frameL[m] * w
            specIm[m] = frameR[m] * w
        }
        fft.transform(specRe, specIm)
        centerRe.fill(0f)
        centerIm.fill(0f)
        var midSum = 0.0
        var sideSum = 0.0
        val half = n / 2
        for (k in 0..half) {
            val nk = (n - k) % n
            val zr = specRe[k]
            val zi = specIm[k]
            val cr = specRe[nk]
            val ci = -specIm[nk]
            // 左右两路实信号打包成一次复数 FFT 后拆开
            val lr = (zr + cr) * 0.5f
            val li = (zi + ci) * 0.5f
            val rr = (zi - ci) * 0.5f
            val ri = -(zr - cr) * 0.5f
            if (k < binLo || k > binHi) continue
            val sr = lr + rr
            val si = li + ri
            val dr = lr - rr
            val di = li - ri
            midSum += (sr * sr + si * si).toDouble()
            sideSum += (dr * dr + di * di).toDouble()
            val cross = lr * rr + li * ri
            val power = lr * lr + li * li + rr * rr + ri * ri
            val similarity = if (power > 1e-12f) 2f * cross / power else 0f
            // 只要明显居中的：相似度 0.5 以下不取，往上平方增长
            val raw = if (similarity <= 0.5f) 0f else ((similarity - 0.5f) * 2f).let { it * it }
            val mask = maskSmooth[k] * MASK_MEMORY + raw * (1f - MASK_MEMORY)
            maskSmooth[k] = mask
            val edge = edgeTaper(k)
            val cRe = mask * edge * sr * 0.5f
            val cIm = mask * edge * si * 0.5f
            centerRe[k] = cRe
            centerIm[k] = cIm
            if (k in 1 until half) {
                centerRe[n - k] = cRe
                centerIm[n - k] = -cIm
            }
        }
        fft.transform(centerRe, centerIm, inverse = true)
        val scale = 1f / n
        for (m in 0 until n) ola[m] += centerRe[m] * scale * window[m]
        mid = midSum
        side = sideSum
    }

    /**
     * 离线：整段立体声估出单声道人声，长度和输入一样（前后各补半帧零，对齐不偏移）。
     * [read] 读第 start 帧起 count 帧（越界补零），[write] 按顺序收输出。
     */
    fun extract(
        frames: Long,
        read: (start: Long, count: Int, left: FloatArray, right: FloatArray) -> Unit,
        write: (FloatArray, Int) -> Unit,
        cancelled: () -> Boolean = { false },
    ): Boolean {
        val frameL = FloatArray(n)
        val frameR = FloatArray(n)
        val ola = FloatArray(n)
        val inL = FloatArray(hop)
        val inR = FloatArray(hop)
        // 第一帧从 -hop 开始：输出第 k 个跳步对应输入同一位置
        var start = -hop.toLong()
        var emitted = 0L
        reset()
        while (emitted < frames) {
            if (cancelled()) return false
            System.arraycopy(frameL, hop, frameL, 0, n - hop)
            System.arraycopy(frameR, hop, frameR, 0, n - hop)
            read(start + n - hop, hop, inL, inR)
            inL.copyInto(frameL, n - hop)
            inR.copyInto(frameR, n - hop)
            analyze(frameL, frameR, ola)
            if (start >= 0) {
                val count = minOf(hop.toLong(), frames - emitted).toInt()
                write(ola, count)
                emitted += count
            }
            System.arraycopy(ola, hop, ola, 0, n - hop)
            java.util.Arrays.fill(ola, n - hop, n, 0f)
            start += hop
        }
        return true
    }

    private fun edgeTaper(k: Int): Float {
        val fromLow = k - binLo
        val fromHigh = binHi - k
        val edge = minOf(fromLow, fromHigh)
        return if (edge >= EDGE_BINS) 1f else (edge + 1f) / (EDGE_BINS + 1f)
    }

    companion object {
        const val LOW_HZ = 120.0
        const val HIGH_HZ = 8000.0
        const val EDGE_BINS = 4
        const val MASK_MEMORY = 0.5f

        fun frameSize(rate: Int): Int = if (rate > 64_000) 4096 else 2048
    }
}
