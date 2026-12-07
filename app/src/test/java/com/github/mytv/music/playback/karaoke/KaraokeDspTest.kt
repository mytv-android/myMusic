package com.github.mytv.music.playback.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.random.Random

class KaraokeDspTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `spleeter pipeline reconstructs the mono mix when the mask is all vocal`() {
        // 人声模型原样返回幅度谱、伴奏模型全零：掩码≈1，输出应还原 (L + R) / 2（11kHz 以下）
        val total = 600_000
        val left = FloatArray(total) { (0.3 * sin(2 * PI * 300.0 * it / 44_100) + 0.1 * sin(2 * PI * 2500.0 * it / 44_100)).toFloat() }
        val right = FloatArray(total) { (0.2 * sin(2 * PI * 450.0 * it / 44_100)).toFloat() }
        val dsp = SpleeterDsp(
            vocals = { input, _, output -> input.copyInto(output) },
            accompaniment = { _, _, output -> output.fill(0f) },
        )
        val out = ArrayList<Float>()
        var chunks = 0
        val ok = dsp.separate(
            totalSamples = total.toLong(),
            reader = { start, count, l, r ->
                for (i in 0 until count) {
                    val s = start + i
                    l[i] = if (s < total) left[s.toInt()] else 0f
                    r[i] = if (s < total) right[s.toInt()] else 0f
                }
            },
            write = { samples, count -> for (i in 0 until count) out += samples[i] },
            progress = { done, _ -> chunks = done },
        )
        assertTrue(ok)
        assertEquals(total, out.size)
        assertEquals(2, chunks)
        var worst = 0f
        for (i in 200 until total - 200) worst = maxOf(worst, abs(out[i] - (left[i] + right[i]) / 2))
        assertTrue("最大误差 $worst", worst < 2e-3f)
    }

    @Test
    fun `aligns an instrumental with the original and finds the gain`() {
        val rate = 16_000
        val seconds = 20
        val n = rate * seconds
        val random = Random(7)
        // 伴奏：带节奏起伏的噪声，包络能对上
        val instrumental = FloatArray(n) {
            val t = it.toDouble() / rate
            val beat = if ((t * 2).toInt() % 2 == 0) 1.0 else 0.35
            ((random.nextFloat() - 0.5f) * 0.5 * beat * (0.6 + 0.4 * sin(2 * PI * 0.31 * t))).toFloat()
        }
        val offset = 1234
        val vocal = FloatArray(n) { (0.1 * sin(2 * PI * 440.0 * it / rate)).toFloat() }
        val original = FloatArray(n) { i ->
            val j = i - offset
            (if (j in 0 until n) 0.8f * instrumental[j] else 0f) + vocal[i]
        }
        val a = PcmFile(write(original), rate)
        val b = PcmFile(write(instrumental), rate)
        val result = InstrumentalAlign.align(a, b)
        a.close()
        b.close()
        assertNotNull(result)
        assertEquals(offset, result!!.offset)
        assertEquals(0.8f, result.gain, 0.05f)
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

    private fun write(mono: FloatArray): File {
        val file = temp.newFile()
        val buffer = ByteBuffer.allocate(mono.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in mono) {
            val s = (v * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            buffer.putShort(s)
            buffer.putShort(s)
        }
        file.writeBytes(buffer.array())
        return file
    }
}
