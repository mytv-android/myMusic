package com.github.mytv.music.playback.karaoke

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * UVR MDX-Net 的前后处理，逐项照 UVR 5.6 `separate.py` 的 `SeperateMDX.demix` / `run_model` 和
 * `lib_v5/tfc_tdf_v3.py` 的 `STFT`（python-audio-separator 的 `mdx_separator.py` 是同一套）：
 *
 * - 分段：每段 hop × (dim_t − 1) 个样本（dim_t 帧）。整首前面补 n_fft/2 个零，后面补零到
 *   gen_size + n_fft/2 − (样本数 mod gen_size)（gen_size = 段长 − n_fft）；段起点每次挪 (1 − overlap) × 段长。
 *   每段输出乘 np.hanning（最后一段按实际长度取窗）累加，最后除以各段窗的和，再去掉前面补的 n_fft/2。
 * - 段内 STFT 同 `torch.stft(center=True)`：两端各反射补 n_fft/2，周期 hann 窗，只留前 dim_f 个频点，
 *   最低 3 个频点置零；模型输入输出都是 [1, 4, dim_f, dim_t]，4 路依次是左实、左虚、右实、右虚。
 * - 逆变换同 `torch.istft(center=True)`：dim_f 以上补零，DC / Nyquist 的虚部丢掉，乘窗叠加后除以窗平方和，
 *   两端各裁 n_fft/2。
 * - 主输出 = 模型输出 × compensate（UVR 在 demix 里就乘了）；另一路 = 原混音 − 主输出（UVR 5.6 的
 *   `mix.T - source.T`；UVR 6 改成了按 dim_f 截过频的混音，这里不跟）。
 *
 * 和 UVR 不同的只有内存：整首不一次性展开，一段一段地读、算、写，交叠的尾巴留到下一段。
 * 同一实例只给一个线程用。
 */
internal class MdxDsp(private val config: Config, private val model: Model) {
    /** 一个模型的参数：n_fft、dim_f、compensate 按 UVR 参数表（`model_data_new.json`）填。 */
    class Config(
        val nFft: Int,
        val dimF: Int,
        val compensate: Float,
        val dimT: Int = 256,
        val hop: Int = 1024,
        /** 段间交叠比例；0 时不加窗，直接平均。 */
        val overlap: Double = 0.25,
    ) {
        /** 一段的样本数。 */
        val chunk: Int = hop * (dimT - 1)
        val trim: Int = nFft / 2
        val step: Int = ((1.0 - overlap) * chunk).toInt()

        init {
            require(nFft % 2 == 0 && dimF in 1..nFft / 2 + 1) { "n_fft / dim_f 不对：$nFft / $dimF" }
            require(chunk - 2 * trim > 0 && trim < chunk) { "段太短：$chunk" }
            require(overlap >= 0.0 && step in 1..chunk) { "overlap 不对：$overlap" }
        }

        /** 模型输入输出的元素个数。 */
        val tensorSize: Int get() = 4 * dimF * dimT
    }

    /** 模型推理：input / output 形状 [1, 4, dim_f, dim_t]，下标 ((c × dim_f) + f) × dim_t + t。 */
    fun interface Model {
        fun run(input: FloatArray, output: FloatArray)
    }

    /** 读从 [start] 起 [count] 个立体声样本；只会读 [0, 总样本数) 之内的。 */
    fun interface Reader {
        fun read(start: Long, count: Int, left: FloatArray, right: FloatArray)
    }

    /** 按顺序收 [count] 个样本：主输出（已乘 compensate）和另一路（原混音 − 主输出）。 */
    fun interface Writer {
        fun write(primaryL: FloatArray, primaryR: FloatArray, secondaryL: FloatArray, secondaryR: FloatArray, count: Int)
    }

    private val nFft = config.nFft
    private val half = nFft / 2
    private val hop = config.hop
    private val dimF = config.dimF
    private val dimT = config.dimT
    private val chunk = config.chunk
    private val fft = MixedRadixFft(nFft)
    private val window = FloatArray(nFft) { (0.5 - 0.5 * cos(2.0 * PI * it / nFft)).toFloat() }

    /** torch.istft 的归一化：段内第 j 个输出样本处各帧窗平方和的倒数。 */
    private val inverseEnvelope = FloatArray(chunk).also { inv ->
        val envelope = DoubleArray(chunk + nFft)
        for (t in 0 until dimT) {
            for (m in 0 until nFft) envelope[t * hop + m] += window[m].toDouble() * window[m]
        }
        for (j in 0 until chunk) inv[j] = (1.0 / envelope[j + half]).toFloat()
    }
    private val fullWindow = hanning(chunk)
    private val re = FloatArray(nFft)
    private val im = FloatArray(nFft)
    private val input = FloatArray(config.tensorSize)
    private val output = FloatArray(config.tensorSize)
    private val olaL = FloatArray(chunk + nFft)
    private val olaR = FloatArray(chunk + nFft)

    /**
     * 分离 [totalSamples] 个样本（44.1kHz 立体声），结果按顺序交给 [writer]，总数等于 [totalSamples]。
     * [progress] 报已完成段数 / 总段数；[cancelled] 为 true 时尽快返回 false。
     */
    fun separate(
        totalSamples: Long,
        reader: Reader,
        writer: Writer,
        progress: (Int, Int) -> Unit = { _, _ -> },
        cancelled: () -> Boolean = { false },
    ): Boolean {
        if (totalSamples <= 0) return true
        val trim = config.trim
        val step = config.step
        val gen = chunk - 2 * trim
        val pad = gen + trim - totalSamples % gen
        val mixtureLength = trim + totalSamples + pad
        val chunks = ((mixtureLength + step - 1) / step).toInt()
        val compensate = config.compensate

        val partL = FloatArray(chunk)
        val partR = FloatArray(chunk)
        val waveL = FloatArray(chunk)
        val waveR = FloatArray(chunk)
        // 累加器覆盖 [段起点, 段起点 + 段长)，每段做完往前挪 step
        val accL = FloatArray(chunk)
        val accR = FloatArray(chunk)
        val divider = FloatArray(chunk)
        val primaryL = FloatArray(chunk)
        val primaryR = FloatArray(chunk)
        val secondaryL = FloatArray(chunk)
        val secondaryR = FloatArray(chunk)
        var emitted = 0L

        for (k in 0 until chunks) {
            if (cancelled()) return false
            val start = k.toLong() * step
            val length = minOf(chunk.toLong(), mixtureLength - start).toInt()
            readMixture(reader, start, totalSamples, partL, partR)
            transform(partL, partR, waveL, waveR)
            if (cancelled()) return false
            val w = if (length == chunk) fullWindow else hanning(length)
            for (n in 0 until length) {
                accL[n] += waveL[n] * w[n]
                accR[n] += waveR[n] * w[n]
                divider[n] += w[n]
            }

            // 下一段从 start + step 起，这之前的都不会再加；最后一段一直定到末尾
            val last = k == chunks - 1
            val finalEnd = if (last) start + length else start + step
            val from = maxOf(start, trim.toLong())
            val to = minOf(finalEnd, trim + totalSamples)
            if (to > from) {
                val offset = (from - start).toInt()
                val count = (to - from).toInt()
                for (i in 0 until count) {
                    val at = offset + i
                    val d = divider[at]
                    val pl = if (d != 0f) accL[at] / d * compensate else 0f
                    val pr = if (d != 0f) accR[at] / d * compensate else 0f
                    primaryL[i] = pl
                    primaryR[i] = pr
                    secondaryL[i] = partL[at] - pl
                    secondaryR[i] = partR[at] - pr
                }
                writer.write(primaryL, primaryR, secondaryL, secondaryR, count)
                emitted += count
            }
            if (!last) {
                shift(accL, step)
                shift(accR, step)
                shift(divider, step)
            }
            progress(k + 1, chunks)
        }
        return emitted == totalSamples
    }

    /** 补零后的整首（前面 trim 个零）从 [start] 起取一段：歌曲之外补零。 */
    private fun readMixture(reader: Reader, start: Long, total: Long, left: FloatArray, right: FloatArray) {
        left.fill(0f)
        right.fill(0f)
        val songStart = start - config.trim
        val from = maxOf(0L, songStart)
        val to = minOf(total, songStart + chunk)
        if (to <= from) return
        val offset = (from - songStart).toInt()
        val count = (to - from).toInt()
        if (offset == 0) {
            reader.read(from, count, left, right)
        } else {
            val l = FloatArray(count)
            val r = FloatArray(count)
            reader.read(from, count, l, r)
            l.copyInto(left, offset)
            r.copyInto(right, offset)
        }
    }

    /** 一段：STFT → 模型 → 逆 STFT，输出和输入一样长（[chunk]）。 */
    internal fun transform(partL: FloatArray, partR: FloatArray, waveL: FloatArray, waveR: FloatArray) {
        val plane = dimF * dimT
        for (t in 0 until dimT) {
            val base = t * hop - half
            for (m in 0 until nFft) {
                val at = reflect(base + m)
                val w = window[m]
                re[m] = partL[at] * w
                im[m] = partR[at] * w
            }
            fft.transform(re, im)
            for (f in 0 until dimF) {
                val at = f * dimT + t
                if (f < 3) {
                    input[at] = 0f
                    input[plane + at] = 0f
                    input[2 * plane + at] = 0f
                    input[3 * plane + at] = 0f
                    continue
                }
                // 左右两路实信号打包成一次复数 FFT 后拆开
                val nf = (nFft - f) % nFft
                val zr = re[f]
                val zi = im[f]
                val cr = re[nf]
                val ci = im[nf]
                input[at] = (zr + cr) * 0.5f
                input[plane + at] = (zi - ci) * 0.5f
                input[2 * plane + at] = (zi + ci) * 0.5f
                input[3 * plane + at] = (cr - zr) * 0.5f
            }
        }

        model.run(input, output)

        olaL.fill(0f)
        olaR.fill(0f)
        val nyquist = half
        val bins = minOf(dimF, half + 1)
        val scale = 1f / nFft
        for (t in 0 until dimT) {
            re.fill(0f)
            im.fill(0f)
            for (f in 0 until bins) {
                val at = f * dimT + t
                val xr = output[at]
                val yr = output[2 * plane + at]
                val edge = f == 0 || f == nyquist
                val xi = if (edge) 0f else output[plane + at]
                val yi = if (edge) 0f else output[3 * plane + at]
                // Z = X + iY；Z[n − f] = conj(X) + i·conj(Y)
                re[f] = xr - yi
                im[f] = xi + yr
                if (!edge) {
                    re[nFft - f] = xr + yi
                    im[nFft - f] = yr - xi
                }
            }
            // 逆变换 = 共轭 → 正变换 → 共轭；实部是左声道、虚部是右声道
            for (m in 0 until nFft) im[m] = -im[m]
            fft.transform(re, im)
            val base = t * hop
            for (m in 0 until nFft) {
                val w = window[m] * scale
                olaL[base + m] += re[m] * w
                olaR[base + m] -= im[m] * w
            }
        }
        for (j in 0 until chunk) {
            val inv = inverseEnvelope[j]
            waveL[j] = olaL[j + half] * inv
            waveR[j] = olaR[j + half] * inv
        }
    }

    /** torch.stft 的 reflect 补边：段外的下标镜像回段内（不重复端点）。 */
    private fun reflect(index: Int): Int = when {
        index < 0 -> -index
        index >= chunk -> 2 * (chunk - 1) - index
        else -> index
    }

    private fun hanning(length: Int): FloatArray {
        if (config.overlap == 0.0) return FloatArray(length) { 1f }
        if (length == 1) return floatArrayOf(1f)
        return FloatArray(length) { (0.5 - 0.5 * cos(2.0 * PI * it / (length - 1))).toFloat() }
    }

    private fun shift(values: FloatArray, by: Int) {
        System.arraycopy(values, by, values, 0, values.size - by)
        java.util.Arrays.fill(values, values.size - by, values.size, 0f)
    }
}

/**
 * 任意长度的复数 FFT（Stockham 自动排序，基 4 / 2 / 3 / 5，其余质因子走通用 DFT），原地变换、不归一化。
 * MDX 的 n_fft 是 6144（2¹¹·3）、5120（2¹⁰·5），基 2 的 [Fft] 做不了。同一实例只给一个线程用。
 */
internal class MixedRadixFft(val n: Int) {
    private val radices: IntArray
    private val cosTable = FloatArray(n)
    private val sinTable = FloatArray(n)
    private val workRe = FloatArray(n)
    private val workIm = FloatArray(n)
    private val maxRadix: Int
    private val aRe: FloatArray
    private val aIm: FloatArray
    private val twRe: FloatArray
    private val twIm: FloatArray

    init {
        require(n >= 1) { "FFT 长度必须是正数：$n" }
        val list = ArrayList<Int>()
        var rest = n
        while (rest % 4 == 0) { list += 4; rest /= 4 }
        for (p in intArrayOf(2, 3, 5)) {
            while (rest % p == 0) { list += p; rest /= p }
        }
        var p = 7
        while (rest > 1) {
            while (rest % p == 0) { list += p; rest /= p }
            p += 2
        }
        radices = list.toIntArray()
        for (i in 0 until n) {
            val angle = -2.0 * PI * i / n
            cosTable[i] = cos(angle).toFloat()
            sinTable[i] = sin(angle).toFloat()
        }
        maxRadix = radices.maxOrNull() ?: 1
        aRe = FloatArray(maxRadix)
        aIm = FloatArray(maxRadix)
        twRe = FloatArray(maxRadix)
        twIm = FloatArray(maxRadix)
    }

    /** 正变换 X[k] = Σ x[j]·e^(−2πijk/n)；逆变换由调用方共轭两次。 */
    fun transform(re: FloatArray, im: FloatArray) {
        var srcRe = re
        var srcIm = im
        var dstRe = workRe
        var dstIm = workIm
        var len = n
        var s = 1
        for (r in radices) {
            val m = len / r
            when (r) {
                4 -> radix4(srcRe, srcIm, dstRe, dstIm, m, s)
                2 -> radix2(srcRe, srcIm, dstRe, dstIm, m, s)
                else -> radixAny(srcRe, srcIm, dstRe, dstIm, r, m, s)
            }
            val tr = srcRe; srcRe = dstRe; dstRe = tr
            val ti = srcIm; srcIm = dstIm; dstIm = ti
            len = m
            s *= r
        }
        if (srcRe !== re) {
            srcRe.copyInto(re)
            srcIm.copyInto(im)
        }
    }

    // 一级：输入 x[q + s(p + j·m)]（j < r），输出 y[q + s(r·p + k)] = (Σ_j x·ω_r^{jk})·ω_len^{pk}，len = m·r = n/s

    private fun radix2(xr: FloatArray, xi: FloatArray, yr: FloatArray, yi: FloatArray, m: Int, s: Int) {
        for (p in 0 until m) {
            val wr = cosTable[p * s]
            val wi = sinTable[p * s]
            for (q in 0 until s) {
                val a = q + s * p
                val b = a + s * m
                val ar = xr[a]; val ai = xi[a]
                val br = xr[b]; val bi = xi[b]
                val out = q + s * 2 * p
                yr[out] = ar + br
                yi[out] = ai + bi
                val dr = ar - br
                val di = ai - bi
                yr[out + s] = dr * wr - di * wi
                yi[out + s] = dr * wi + di * wr
            }
        }
    }

    private fun radix4(xr: FloatArray, xi: FloatArray, yr: FloatArray, yi: FloatArray, m: Int, s: Int) {
        val sm = s * m
        for (p in 0 until m) {
            val w1 = p * s
            val w1r = cosTable[w1]; val w1i = sinTable[w1]
            val w2r = cosTable[2 * w1]; val w2i = sinTable[2 * w1]
            val w3r = cosTable[3 * w1]; val w3i = sinTable[3 * w1]
            for (q in 0 until s) {
                val i0 = q + s * p
                val a0r = xr[i0]; val a0i = xi[i0]
                val a1r = xr[i0 + sm]; val a1i = xi[i0 + sm]
                val a2r = xr[i0 + 2 * sm]; val a2i = xi[i0 + 2 * sm]
                val a3r = xr[i0 + 3 * sm]; val a3i = xi[i0 + 3 * sm]
                val t0r = a0r + a2r; val t0i = a0i + a2i
                val t1r = a0r - a2r; val t1i = a0i - a2i
                val t2r = a1r + a3r; val t2i = a1i + a3i
                val t3r = a1r - a3r; val t3i = a1i - a3i
                // ω₄ = −i：b1 = t1 − i·t3，b3 = t1 + i·t3
                val b1r = t1r + t3i; val b1i = t1i - t3r
                val b2r = t0r - t2r; val b2i = t0i - t2i
                val b3r = t1r - t3i; val b3i = t1i + t3r
                val out = q + s * 4 * p
                yr[out] = t0r + t2r
                yi[out] = t0i + t2i
                yr[out + s] = b1r * w1r - b1i * w1i
                yi[out + s] = b1r * w1i + b1i * w1r
                yr[out + 2 * s] = b2r * w2r - b2i * w2i
                yi[out + 2 * s] = b2r * w2i + b2i * w2r
                yr[out + 3 * s] = b3r * w3r - b3i * w3i
                yi[out + 3 * s] = b3r * w3i + b3i * w3r
            }
        }
    }

    private fun radixAny(xr: FloatArray, xi: FloatArray, yr: FloatArray, yi: FloatArray, r: Int, m: Int, s: Int) {
        val sm = s * m
        // ω_r^{jk} 就是 n 点表里的第 jk·(n/r) 项
        val stride = n / r
        for (p in 0 until m) {
            for (k in 0 until r) {
                val at = p * k * s
                twRe[k] = cosTable[at]
                twIm[k] = sinTable[at]
            }
            for (q in 0 until s) {
                val i0 = q + s * p
                for (j in 0 until r) {
                    aRe[j] = xr[i0 + j * sm]
                    aIm[j] = xi[i0 + j * sm]
                }
                val out = q + s * r * p
                for (k in 0 until r) {
                    var sr = 0f
                    var si = 0f
                    for (j in 0 until r) {
                        val at = (j * k % r) * stride
                        val cr = cosTable[at]
                        val ci = sinTable[at]
                        sr += aRe[j] * cr - aIm[j] * ci
                        si += aRe[j] * ci + aIm[j] * cr
                    }
                    yr[out + s * k] = sr * twRe[k] - si * twIm[k]
                    yi[out + s * k] = sr * twIm[k] + si * twRe[k]
                }
            }
        }
    }
}
