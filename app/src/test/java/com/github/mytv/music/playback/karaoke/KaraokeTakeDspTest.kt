package com.github.mytv.music.playback.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class KaraokeTakeDspTest {
    private val rate = 44_100

    /** 整段跑一遍离线中置提取，返回输出。 */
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
        assertEquals(left.size, written)
        return out
    }

    private fun rms(values: FloatArray, from: Int, to: Int): Double {
        var sum = 0.0
        for (i in from until to) sum += values[i].toDouble() * values[i]
        return sqrt(sum / (to - from))
    }

    @Test
    fun `center extractor keeps a centred voice in place`() {
        val total = rate * 2
        val voice = FloatArray(total) { (0.4 * sin(2 * PI * 440.0 * it / rate)).toFloat() }
        val out = extract(voice, voice)
        val from = rate / 2
        val to = total - rate / 2
        assertEquals(1.0, rms(out, from, to) / rms(voice, from, to), 0.05)
        // 没有时间偏移：逐点差很小
        var error = 0.0
        for (i in from until to) error += (out[i] - voice[i]).toDouble().let { it * it }
        assertTrue(sqrt(error / (to - from)) < 0.05 * rms(voice, from, to))
    }

    @Test
    fun `center extractor drops what is only on the sides`() {
        val total = rate * 2
        val left = FloatArray(total) { (0.4 * sin(2 * PI * 440.0 * it / rate)).toFloat() }
        val right = FloatArray(total) { -left[it] }
        val out = extract(left, right)
        assertTrue(rms(out, rate / 2, total - rate / 2) < 0.01 * rms(left, rate / 2, total - rate / 2))
    }

    @Test
    fun `reverb off passes the voice through untouched`() {
        val reverb = Reverb(48_000).apply { setPreset(ReverbPreset.Off) }
        val input = FloatArray(4_800) { (0.3 * sin(2 * PI * 300.0 * it / 48_000)).toFloat() }
        val buffer = input.copyOf()
        reverb.process(buffer, buffer.size)
        for (i in input.indices) assertEquals(input[i], buffer[i], 1e-6f)
    }

    @Test
    fun `reverb tail rings after an impulse and dies away`() {
        val sampleRate = 48_000
        val reverb = Reverb(sampleRate).apply { setPreset(ReverbPreset.Ktv) }
        val out = FloatArray(sampleRate * 4)
        out[0] = 1f
        reverb.process(out, out.size)
        val early = rms(out, sampleRate / 20, sampleRate / 2)
        val late = rms(out, sampleRate * 3, sampleRate * 4)
        assertTrue("混响要有尾巴", early > 1e-3)
        assertTrue("尾巴要衰减", late < early * 0.1)
        assertTrue(out.all { it.isFinite() })
        // 换预设前清掉尾巴，静音进静音出
        reverb.reset()
        val silence = FloatArray(1_000)
        reverb.process(silence, silence.size)
        assertTrue(silence.all { it == 0f })
    }

    /** 造一段话筒录音：底噪 + 5 个 2kHz 脉冲，比输出时间戳晚 [lateMs] 才收到。 */
    private fun probeCapture(lateMs: Int, clicks: Int = 5): Pair<List<Pair<Long, ShortArray>>, Long> {
        val micRate = MicEngine.SAMPLE_RATE
        val lead = micRate * 3 / 10
        val spacing = micRate * 4 / 10
        val clickFrames = micRate * 4 / 1000
        val startNanos = 5_000_000_000L
        // 话筒比播放早 80ms 开始录
        val firstNanos = startNanos - 80_000_000L
        val total = lead + spacing * 5 + micRate
        val random = Random(7)
        val samples = ShortArray(total) { (random.nextInt(-40, 40)).toShort() }
        for (k in 0 until clicks) {
            val heardNanos = startNanos + (lead + k.toLong() * spacing) * 1_000_000_000L / micRate + lateMs * 1_000_000L
            val at = ((heardNanos - firstNanos) * micRate / 1_000_000_000L).toInt()
            for (i in 0 until clickFrames) {
                val envelope = 0.5 - 0.5 * cos(2 * PI * i / clickFrames)
                samples[at + i] = (samples[at + i] + sin(2 * PI * 2000.0 * i / micRate) * envelope * 9000).toInt().toShort()
            }
        }
        // 切成话筒线程那样的 480 样本一段，时间戳是每段最后一个样本读出来的时刻
        val chunks = ArrayList<Pair<Long, ShortArray>>()
        var offset = 0
        while (offset < total) {
            val count = minOf(480, total - offset)
            val endNanos = firstNanos + (offset + count).toLong() * 1_000_000_000L / micRate
            chunks += endNanos to samples.copyOfRange(offset, offset + count)
            offset += count
        }
        return chunks to startNanos
    }

    @Test
    fun `latency probe finds how late the microphone hears the clicks`() {
        val (chunks, start) = probeCapture(lateMs = 37)
        val measured = LatencyProbe.detect(chunks, start)
        assertNotNull(measured)
        assertTrue("测得 $measured ms", measured!! in 35..41)
    }

    @Test
    fun `latency probe gives up when too few clicks come back`() {
        val (chunks, start) = probeCapture(lateMs = 30, clicks = 2)
        assertNull(LatencyProbe.detect(chunks, start))
    }
}
