package com.github.mytv.music.playback.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

class KaraokeDspTest {
    private val rate = 44_100

    @Test
    fun `mdx pipeline gives the mix back when the model returns its input`() {
        // 模型原样返回、补偿 1、频点全留：主输出应还原混音（最低 3 个频点 < 22Hz 本来就没有内容），另一路≈0。
        // 长度故意不整：覆盖补零、最后一段只有一截、段间交叠
        val total = 500_001
        val left = FloatArray(total) { (0.3 * sin(2 * PI * 300.0 * it / rate) + 0.1 * sin(2 * PI * 2500.0 * it / rate)).toFloat() }
        val right = FloatArray(total) { (0.2 * sin(2 * PI * 450.0 * it / rate) + 0.05 * sin(2 * PI * 15_000.0 * it / rate)).toFloat() }
        val config = MdxDsp.Config(nFft = 6144, dimF = 3073, compensate = 1f)
        val dsp = MdxDsp(config) { input, output -> input.copyInto(output) }
        val primaryL = FloatArray(total)
        val primaryR = FloatArray(total)
        var secondaryEnergy = 0.0
        var written = 0
        var chunks = 0
        val ok = dsp.separate(
            totalSamples = total.toLong(),
            reader = { start, count, l, r ->
                left.copyInto(l, 0, start.toInt(), start.toInt() + count)
                right.copyInto(r, 0, start.toInt(), start.toInt() + count)
            },
            writer = { pl, pr, sl, sr, count ->
                pl.copyInto(primaryL, written, 0, count)
                pr.copyInto(primaryR, written, 0, count)
                for (i in 0 until count) secondaryEnergy += sl[i].toDouble() * sl[i] + sr[i].toDouble() * sr[i]
                written += count
            },
            progress = { done, _ -> chunks = done },
        )
        assertTrue(ok)
        assertEquals(total, written)
        // 补零后 3072 + 500001 + 13023 = 516096 个样本，每段挪 195840 → 3 段
        assertEquals(3, chunks)
        // 歌曲首尾是突然起落的正弦，最低 3 个频点置零会在那里改掉一点（UVR 的 numpy 参考整段也只有 59.7 dB），
        // 所以避开首尾各一个 n_fft 比较；中间各段交界处都在比较范围里（参考实现约 118 dB）
        val from = 6144
        val to = total - 6144
        assertTrue("左 ${snr(left, primaryL, from, to)} dB", snr(left, primaryL, from, to) > 90)
        assertTrue("右 ${snr(right, primaryR, from, to)} dB", snr(right, primaryR, from, to) > 90)
        val mixEnergy = left.sumOf { it.toDouble() * it } + right.sumOf { it.toDouble() * it }
        assertTrue(10 * log10(mixEnergy / secondaryEnergy) > 55)
    }

    @Test
    fun `mdx pipeline handles a song shorter than one segment and stops when cancelled`() {
        val config = MdxDsp.Config(nFft = 5120, dimF = 2560, compensate = 1.019f)
        val dsp = MdxDsp(config) { input, output -> input.copyInto(output) }
        var written = 0
        val ok = dsp.separate(
            totalSamples = 1_000,
            reader = { _, count, l, r -> for (i in 0 until count) { l[i] = 0.1f; r[i] = -0.1f } },
            writer = { _, _, _, _, count -> written += count },
        )
        assertTrue(ok)
        assertEquals(1_000, written)

        var calls = 0
        val stopped = MdxDsp(config) { input, output ->
            calls++
            input.copyInto(output)
        }.separate(
            totalSamples = 2_000_000,
            reader = { _, _, _, _ -> },
            writer = { _, _, _, _, _ -> },
            cancelled = { calls >= 2 },
        )
        assertFalse(stopped)
        assertEquals(2, calls)
    }

    @Test
    fun `soft mask weight follows the center cut formula`() {
        // 完全居中 0.5，只在一边 0，左右反相 0；L = 1、R = 0.5：|L−R|/|L+R| = 1/3 → 0.5 − 1/6
        assertEquals(0.5f, CenterExtractor.centerWeight(0.7f, -0.2f, 0.7f, -0.2f), 1e-6f)
        assertEquals(0f, CenterExtractor.centerWeight(0.7f, -0.2f, 0f, 0f), 1e-6f)
        assertEquals(0f, CenterExtractor.centerWeight(0.7f, -0.2f, -0.7f, 0.2f), 1e-6f)
        assertEquals(1f / 3f, CenterExtractor.centerWeight(1f, 0f, 0.5f, 0f), 1e-6f)
        assertEquals(0f, CenterExtractor.centerWeight(0f, 0f, 0f, 0f), 0f)
    }

    @Test
    fun `soft mask takes a centred tone whole and leaves a hard-panned one`() {
        val total = rate * 2
        val tone = FloatArray(total) { (0.4 * sin(2 * PI * 1000.0 * it / rate)).toFloat() }
        val silent = FloatArray(total)
        val center = extract(tone, tone)
        val panned = extract(tone, silent)
        val from = rate / 2
        val to = total - rate / 2
        assertEquals(1.0, rms(center, from, to) / rms(tone, from, to), 0.02)
        assertTrue(rms(panned, from, to) < 0.01 * rms(tone, from, to))
    }

    @Test
    fun `soft mask leaves content below 200 Hz untouched`() {
        val total = rate * 2
        val bass = FloatArray(total) { (0.4 * sin(2 * PI * 100.0 * it / rate)).toFloat() }
        val out = extract(bass, bass)
        val from = rate / 2
        val to = total - rate / 2
        assertTrue(rms(out, from, to) < 0.02 * rms(bass, from, to))
    }

    @Test
    fun `stem track interpolates between samples and is silent outside`() {
        val track = StemTrack.ofSamples("m", 10, shortArrayOf(0, 16384, 32767))
        assertEquals(0.25f, track.sampleAt(0.05), 1e-3f)
        assertEquals(0f, track.sampleAt(-1.0), 0f)
        assertEquals(0f, track.sampleAt(10.0), 0f)
    }

    @Test
    fun `vocal lines override the removal inside a line only`() {
        val lines = VocalLines(longArrayOf(1000, 5000), longArrayOf(3000, 6000), floatArrayOf(0f, 1f))
        assertEquals(0.7f, lines.removalAt(500, 0.7f), 0f)
        assertEquals(0f, lines.removalAt(1500, 0.7f), 0f)
        assertEquals(0.7f, lines.removalAt(4000, 0.7f), 0f)
        assertEquals(1f, lines.removalAt(5500, 0.7f), 0f)
    }

    /** 整段跑一遍离线中置提取。 */
    private fun extract(left: FloatArray, right: FloatArray): FloatArray {
        val extractor = CenterExtractor(CenterExtractor.frameSize(rate), rate)
        val out = FloatArray(left.size)
        var written = 0
        val done = extractor.extract(
            frames = left.size.toLong(),
            read = { start, count, l, r ->
                for (i in 0 until count) {
                    val at = start + i
                    val inside = at >= 0 && at < left.size
                    l[i] = if (inside) left[at.toInt()] else 0f
                    r[i] = if (inside) right[at.toInt()] else 0f
                }
            },
            write = { samples, count ->
                samples.copyInto(out, written, 0, count)
                written += count
            },
        )
        assertTrue(done)
        return out
    }

    private fun rms(values: FloatArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (i in from until to) sum += values[i].toDouble() * values[i]
        return sqrt(sum / (to - from))
    }

    private fun snr(reference: FloatArray, test: FloatArray, from: Int, to: Int): Double {
        var signal = 0.0
        var noise = 0.0
        for (i in from until to) {
            signal += reference[i].toDouble() * reference[i]
            val d = reference[i].toDouble() - test[i]
            noise += d * d
        }
        return 10 * log10(signal / maxOf(noise, 1e-30))
    }
}
