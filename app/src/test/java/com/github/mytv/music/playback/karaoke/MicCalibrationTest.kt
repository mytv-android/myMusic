package com.github.mytv.music.playback.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random

class MicCalibrationTest {
    private val rate = MicEngine.SAMPLE_RATE
    private val plan = MicCalibration.Plan(rate)
    private val pcm = MicCalibration.signal(plan)

    /** 第 0 个样本真正放出来的时刻（随便取一个 nanoTime）。 */
    private val startNanos = 7_000_000_000L

    /**
     * 模拟话筒：喇叭放的声音晚 [delayMs]、按 [couplingDb] 衰减后收进来，再加 −70 dBFS 的底噪。
     * 话筒第 i 个样本的采集时刻 = startNanos + i / rate，走真实的分析管线。
     */
    private fun record(delayMs: Int, couplingDb: Double?): List<MicEngine.PitchFrame> {
        val delay = rate * delayMs / 1000
        val gain = couplingDb?.let { Math.pow(10.0, it / 20.0) } ?: 0.0
        val total = plan.total + delay + rate / 2
        val random = Random(21)
        val mic = FloatArray(total) { i ->
            val j = i - delay
            val played = if (j in pcm.indices) pcm[j] / 32768.0 else 0.0
            (played * gain + random.nextGaussian() * 3.16e-4).toFloat()
        }
        val analyzer = MicPitchAnalyzer(rate)
        val frames = ArrayList<MicEngine.PitchFrame>()
        val chunk = rate / 100
        val buffer = FloatArray(chunk)
        var at = 0
        while (at + chunk <= total) {
            System.arraycopy(mic, at, buffer, 0, chunk)
            analyzer.feed(buffer, chunk, startNanos + at * 1_000_000_000L / rate) { frames += it }
            at += chunk
        }
        return frames
    }

    @Test
    fun `the calibration signal has four tones then the accompaniment`() {
        val toneRms = (0 until plan.tone).map { pcm[plan.toneStart(0) + it] / 32768.0 }.let { v -> Math.sqrt(v.sumOf { it * it } / v.size) }
        assertEquals(0.35 / Math.sqrt(2.0), toneRms, 0.01)
        val noise = (0 until plan.noiseLength).map { pcm[plan.noiseStart + it] / 32768.0 }
        assertEquals(0.1, Math.sqrt(noise.sumOf { it * it } / noise.size), 0.01)
        assertTrue((0 until plan.lead).all { pcm[it].toInt() == 0 })
    }

    @Test
    fun `speaker calibration finds the residual delay and the bleed coupling`() {
        for (delayMs in listOf(73, 0, 180)) {
            val result = MicCalibration.analyze(record(delayMs, -18.0), startNanos, plan, pcm)
            val latency = result.latencyMs
            assertNotNull("$delayMs ms 没认出提示音", latency)
            // 音高检测本身起音偏晚一点（不到一帧），这部分也一起记进残差
            assertTrue("$delayMs ms 测成 $latency", latency!! - delayMs in -5..15)
            val coupling = result.couplingDb
            assertNotNull(coupling)
            assertEquals("$delayMs ms 串音增益", -18f, coupling!!, 2f)
        }
    }

    @Test
    fun `headphones hear nothing, so there is no coupling and no tone`() {
        val result = MicCalibration.analyze(record(0, null), startNanos, plan, pcm)
        assertNull(result.latencyMs)
        assertEquals(KaraokePrefs.NO_COUPLING_DB, result.couplingDb)
    }
}
