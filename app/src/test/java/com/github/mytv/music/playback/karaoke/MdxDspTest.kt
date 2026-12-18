package com.github.mytv.music.playback.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.sin
import kotlin.random.Random

/**
 * MDX-Net 前后处理和 UVR 逐样本对照。期望值由 numpy 参考实现生成，那份实现又和照抄 UVR 5.6
 * `SeperateMDX.demix` + `lib_v5/tfc_tdf_v3.STFT` 的 torch 版对过（差约 137 dB）。
 * 假模型：输出 = 输入 × 按（声道 c、频点 f、帧 t）变化的固定掩码，顺带核对 [1, 4, dim_f, dim_t] 的排布。
 *
 * 资源 `karaoke/mdx_<名字>.bin`：小端 float32，依次是主输出左、主输出右、另一路左、另一路右，
 * 每路取第 0、stride、2·stride… 个样本。
 */
class MdxDspTest {
    @Test
    fun `small segments match the UVR reference sample for sample`() {
        golden("small_a", MdxDsp.Config(nFft = 120, dimF = 48, compensate = 1.035f, dimT = 16, hop = 32, overlap = 0.25), 1000, 1)
        golden("small_b", MdxDsp.Config(nFft = 90, dimF = 46, compensate = 1.019f, dimT = 8, hop = 30, overlap = 0.5), 800, 1)
    }

    @Test
    fun `UVR_MDXNET_9482 parameters match the UVR reference`() {
        golden("uvr_9482", MdxDsp.Config(nFft = 6144, dimF = 2048, compensate = 1.035f), 600_000, 499)
    }

    @Test
    fun `Inst_HQ_4 parameters match the UVR reference`() {
        golden("uvr_hq4", MdxDsp.Config(nFft = 5120, dimF = 2560, compensate = 1.019f), 450_000, 499)
    }

    @Test
    fun `mixed radix fft matches a direct DFT`() {
        val random = Random(3)
        for (n in intArrayOf(1, 2, 3, 7, 12, 90, 120, 5120, 6144)) {
            val re = FloatArray(n) { random.nextFloat() - 0.5f }
            val im = FloatArray(n) { random.nextFloat() - 0.5f }
            val expectRe = DoubleArray(n)
            val expectIm = DoubleArray(n)
            val cosTable = DoubleArray(n) { cos(-2.0 * PI * it / n) }
            val sinTable = DoubleArray(n) { sin(-2.0 * PI * it / n) }
            for (k in 0 until n) {
                var sr = 0.0
                var si = 0.0
                for (j in 0 until n) {
                    val at = ((j.toLong() * k) % n).toInt()
                    sr += re[j] * cosTable[at] - im[j] * sinTable[at]
                    si += re[j] * sinTable[at] + im[j] * cosTable[at]
                }
                expectRe[k] = sr
                expectIm[k] = si
            }
            MixedRadixFft(n).transform(re, im)
            var signal = 0.0
            var noise = 0.0
            for (k in 0 until n) {
                signal += expectRe[k] * expectRe[k] + expectIm[k] * expectIm[k]
                noise += (expectRe[k] - re[k]).let { it * it } + (expectIm[k] - im[k]).let { it * it }
            }
            val snr = 10 * log10(signal / maxOf(noise, 1e-30))
            assertTrue("n = $n：$snr dB", snr > 100)
        }
    }

    private fun golden(name: String, config: MdxDsp.Config, length: Int, stride: Int) {
        val (left, right) = testSignal(length)
        val dsp = MdxDsp(config) { input, output -> fakeModel(config, input, output) }
        val primaryL = FloatArray(length)
        val primaryR = FloatArray(length)
        val secondaryL = FloatArray(length)
        val secondaryR = FloatArray(length)
        var written = 0
        val ok = dsp.separate(
            totalSamples = length.toLong(),
            reader = { start, count, l, r ->
                left.copyInto(l, 0, start.toInt(), start.toInt() + count)
                right.copyInto(r, 0, start.toInt(), start.toInt() + count)
            },
            writer = { pl, pr, sl, sr, count ->
                pl.copyInto(primaryL, written, 0, count)
                pr.copyInto(primaryR, written, 0, count)
                sl.copyInto(secondaryL, written, 0, count)
                sr.copyInto(secondaryR, written, 0, count)
                written += count
            },
        )
        assertTrue(ok)
        assertEquals(length, written)

        val expected = load("karaoke/mdx_$name.bin")
        val points = (length + stride - 1) / stride
        assertEquals(4 * points, expected.size)
        val outputs = listOf(primaryL, primaryR, secondaryL, secondaryR)
        for ((channel, actual) in outputs.withIndex()) {
            var signal = 0.0
            var noise = 0.0
            for (i in 0 until points) {
                val want = expected[channel * points + i].toDouble()
                val got = actual[i * stride].toDouble()
                signal += want * want
                noise += (want - got) * (want - got)
            }
            val snr = 10 * log10(signal / maxOf(noise, 1e-30))
            assertTrue("$name 第 $channel 路：$snr dB", snr >= 60)
        }
    }

    /** 和 mdx_ref.py 的 fake_mask 一样：0.5 + 0.3·cos(0.37f + 1.3c) + 0.2·sin(0.21t + 0.5c)。 */
    private fun fakeModel(config: MdxDsp.Config, input: FloatArray, output: FloatArray) {
        val dimF = config.dimF
        val dimT = config.dimT
        for (c in 0 until 4) {
            for (f in 0 until dimF) {
                val bin = 0.3 * cos(0.37 * f + 1.3 * c)
                for (t in 0 until dimT) {
                    val mask = (0.5 + bin + 0.2 * sin(0.21 * t + 0.5 * c)).toFloat()
                    val at = (c * dimF + f) * dimT + t
                    output[at] = input[at] * mask
                }
            }
        }
    }

    /** 和 mdx_ref.py 的 test_signal 一样的公式（含 22Hz 以下、dim_f 以上的成分）。 */
    private fun testSignal(n: Int): Pair<FloatArray, FloatArray> {
        val noiseL = lcg(n, 12345)
        val noiseR = lcg(n, 777)
        val twoPi = 2.0 * PI
        val left = FloatArray(n) {
            val t = it.toDouble()
            (0.25 * sin(twoPi * 220.5 * t / 44100.0) +
                0.15 * sin(twoPi * 3000.25 * t / 44100.0 + 0.7) +
                0.08 * sin(twoPi * 11025.7 * t / 44100.0) +
                0.10 * sin(twoPi * 10.0 * t / 44100.0) +
                0.05 * noiseL[it]).toFloat()
        }
        val right = FloatArray(n) {
            val t = it.toDouble()
            (0.20 * sin(twoPi * 330.3 * t / 44100.0 + 0.2) +
                0.15 * sin(twoPi * 3000.25 * t / 44100.0 + 0.7) +
                0.10 * sin(twoPi * 17000.1 * t / 44100.0) +
                0.05 * noiseR[it]).toFloat()
        }
        return left to right
    }

    private fun lcg(n: Int, seed: Long): DoubleArray {
        var x = seed
        return DoubleArray(n) {
            x = (1103515245L * x + 12345L) % 2147483648L
            x / 2147483648.0 - 0.5
        }
    }

    private fun load(path: String): FloatArray {
        val bytes = javaClass.classLoader!!.getResourceAsStream(path)!!.use { it.readBytes() }
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        return FloatArray(buffer.remaining()).also { buffer.get(it) }
    }
}
