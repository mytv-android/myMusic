package com.github.mytv.music.playback.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

/** 分段对齐：偏移 + 漂移率拟合到亚毫秒；中间剪过的版本判对不上，不能静默用错。 */
class InstrumentalAlignTest {
    @get:Rule
    val temp = TemporaryFolder()

    private val rate = 16_000

    /** 连续时间的「伴奏」：一把随机频率的正弦叠起来，乘上不规则的节奏包络，任意时刻都能精确取值。 */
    private class Band(seed: Int) {
        private val random = Random(seed)
        private val freqs = DoubleArray(24) { 120.0 + random.nextDouble() * 5000.0 }
        private val phases = DoubleArray(24) { random.nextDouble() * 2 * PI }
        private val levels = FloatArray(400) { 0.25f + random.nextFloat() }

        fun at(t: Double): Float {
            if (t < 0) return 0f
            var sum = 0.0
            for (k in freqs.indices) sum += sin(2 * PI * freqs[k] * t + phases[k])
            val beat = levels[((t * 4).toInt()).coerceIn(0, levels.size - 1)]
            return (sum / freqs.size * 0.5 * beat).toFloat()
        }
    }

    @Test
    fun `fits offset and speed drift to well under a millisecond`() {
        val band = Band(3)
        val seconds = 60
        val n = rate * seconds
        val shift = 0.03725
        val speed = 1.0001
        val instrumental = FloatArray(n) { band.at(it.toDouble() / rate) }
        // 原曲：伴奏版晚 37.25ms、快 0.01%，再叠人声
        val original = FloatArray(n) { i ->
            val t = i.toDouble() / rate
            0.8f * band.at((t - shift) * speed) + (0.05 * sin(2 * PI * 440.0 * t)).toFloat()
        }
        PcmFile(write(original), rate).use { a ->
            PcmFile(write(instrumental), rate).use { b ->
                val result = InstrumentalAlign.align(a, b)
                assertNotNull(result)
                result!!
                for (second in listOf(5, 20, 40, 55)) {
                    val i = (second * rate).toLong()
                    val truth = (i.toDouble() / rate - shift) * speed * rate
                    val errorMs = abs(result.instrumentalPosition(i) - truth) / rate * 1000
                    assertTrue("$second 秒处误差 $errorMs ms（$result）", errorMs <= 1.0)
                }
                assertEquals(0.8f, result.gain, 0.05f)
                assertTrue(result.exact)
            }
        }
    }

    @Test
    fun `a separately produced accompaniment that only follows the timeline is a loose match`() {
        val band = Band(11)
        val seconds = 120
        val n = rate * seconds
        val shift = 0.117
        val instrumental = FloatArray(n) { band.at(it.toDouble() / rate) }
        // 另外制作的伴奏：整体晚 117ms，每 20 秒一段各差几毫秒（照《晴天》酷狗打分伴奏实测：-115 -122 -120 -111 -117 -115），
        // 逐样本对不上；再叠人声
        val sections = doubleArrayOf(0.002, -0.005, -0.003, 0.006, 0.0, 0.002)
        val original = FloatArray(n) { i ->
            val t = i.toDouble() / rate
            val wobble = sections[(t / 20).toInt().coerceAtMost(sections.size - 1)]
            0.8f * band.at(t - shift - wobble) + (0.05 * sin(2 * PI * 440.0 * t)).toFloat()
        }
        PcmFile(write(original), rate).use { a ->
            PcmFile(write(instrumental), rate).use { b ->
                val result = InstrumentalAlign.align(a, b)
                assertNotNull(com.github.mytv.music.AppLog.snapshot().joinToString { it.message }, result)
                result!!
                assertTrue("应判成只跟得上时间线：$result", !result.exact)
                assertEquals(1f, result.gain)
                val offsetMs = result.offset / rate * 1000
                assertEquals(117.0, offsetMs, 6.0)
            }
        }
    }

    @Test
    fun `mapped reader follows the drift`() {
        val band = Band(5)
        val n = rate * 4
        val instrumental = FloatArray(n) { band.at(it.toDouble() / rate) }
        val mapping = InstrumentalAlign.Result(offset = 100.5, drift = -0.0002, gain = 1f, correlation = 1f)
        PcmFile(write(instrumental), rate).use { file ->
            val reader = MappedReader(file, mapping)
            val out = FloatArray(4000)
            reader.readMono(20_000, out.size, out)
            var worst = 0f
            for (k in out.indices) {
                val expected = band.at(mapping.instrumentalPosition(20_000L + k) / rate)
                worst = maxOf(worst, abs(out[k] - expected))
            }
            // 16 位量化 + 三次插值（5kHz 以下的成分在 16kHz 采样下）
            assertTrue("最大误差 $worst", worst < 0.02f)
        }
    }

    @Test
    fun `trimmed intro still aligns in the manual window`() {
        val band = Band(7)
        val n = rate * 50
        val cut = 8.0
        val instrumental = FloatArray(n) { band.at(it.toDouble() / rate + cut) }
        val original = FloatArray(n) { i ->
            val t = i.toDouble() / rate
            0.8f * band.at(t) + (0.05 * sin(2 * PI * 330.0 * t)).toFloat()
        }
        PcmFile(write(original), rate).use { a ->
            PcmFile(write(instrumental), rate).use { b ->
                val result = InstrumentalAlign.align(a, b, InstrumentalAlign.MANUAL_OFFSET_SECONDS)
                assertNotNull(result)
                assertEquals(cut * rate, result!!.offset, rate / 1000.0)
            }
        }
    }

    @Test
    fun `a cut in the middle is a mismatch, not a silent misalignment`() {
        val band = Band(9)
        val n = rate * 80
        val instrumental = FloatArray(n) { k ->
            val t = k.toDouble() / rate
            // 伴奏版 40 秒处剪掉 8 秒
            band.at(if (t < 40.0) t else t + 8.0)
        }
        val original = FloatArray(n) { i ->
            val t = i.toDouble() / rate
            0.8f * band.at(t) + (0.05 * sin(2 * PI * 330.0 * t)).toFloat()
        }
        PcmFile(write(original), rate).use { a ->
            PcmFile(write(instrumental), rate).use { b ->
                assertNull(InstrumentalAlign.align(a, b, InstrumentalAlign.MANUAL_OFFSET_SECONDS))
            }
        }
    }

    @Test
    fun `line fit drops a stray segment but rejects too many`() {
        val segments = List(8) { InstrumentalAlign.Segment(it * 320_000L, 1000.0 + it * 0.5, 0.8) }
        val stray = segments.toMutableList().apply { this[3] = this[3].copy(offset = 1400.0) }
        val fit = InstrumentalAlign.fit(stray, failed = 0, rate = rate, frames = 2_560_000L)
        assertNotNull(fit)
        assertEquals(1000.0, fit!!.first, 0.01)
        // 三段对不上（8 段里多于四分之一）：判对不上
        assertNull(InstrumentalAlign.fit(stray, failed = 2, rate = rate, frames = 2_560_000L))
    }

    private fun write(mono: FloatArray): File {
        val file = temp.newFile()
        val buffer = ByteBuffer.allocate(mono.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in mono) {
            val s = Math.round(v * 32767f).coerceIn(-32768, 32767).toShort()
            buffer.putShort(s)
            buffer.putShort(s)
        }
        file.writeBytes(buffer.array())
        return file
    }
}
