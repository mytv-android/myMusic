package com.github.mytv.music.playback.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class PitchReferenceTest {
    private val rate = 44_100

    /** 合成人声的一段：[toMidi] 不同时是从 [midi] 滑过去的滑音；[vibrato] 是 ±30 音分、5.5Hz 的颤音。 */
    private class Part(val startMs: Long, val endMs: Long, val midi: Float, val toMidi: Float = midi, val vibrato: Boolean = false)

    // 中间没有空隙的两段是连着唱的（连音、滑音），有空隙的是换气
    private val parts = listOf(
        Part(300, 700, 57f),
        Part(700, 1_000, 60f),
        Part(1_150, 1_750, 64f, vibrato = true),
        Part(1_750, 1_830, 64f, toMidi = 67f),
        Part(1_830, 2_300, 67f),
        Part(2_420, 2_800, 52f),
        Part(3_000, 3_400, 72f),
        Part(3_500, 3_900, 45f),
    )

    /** 期望的音符：滑音不单独算音，两边的音在滑音起止处结束 / 开始。 */
    private val expected = listOf(
        PitchNote(300, 700, 57),
        PitchNote(700, 1_000, 60),
        PitchNote(1_150, 1_750, 64),
        PitchNote(1_830, 2_300, 67),
        PitchNote(2_420, 2_800, 52),
        PitchNote(3_000, 3_400, 72),
        PitchNote(3_500, 3_900, 45),
    )

    /** 人声（6 个谐波，均方根约 −16 dBFS，换气处 8ms 渐变）+ 低 24dB 的「伴奏残留」（和弦 + 噪声，从头响到尾）。 */
    private fun vocal(): ShortArray {
        val seconds = 4.2
        val n = (seconds * rate).toInt()
        val out = DoubleArray(n)
        val harmonics = doubleArrayOf(1.0, 0.6, 0.4, 0.25, 0.15, 0.1)
        var phase = 0.0
        val fade = rate * 8 / 1000
        for (i in 0 until n) {
            val ms = i * 1000.0 / rate
            val part = parts.firstOrNull { ms >= it.startMs && ms < it.endMs } ?: continue
            val progress = (ms - part.startMs) / (part.endMs - part.startMs)
            var midi = part.midi + (part.toMidi - part.midi) * progress
            if (part.vibrato) midi += 0.3 * sin(2 * PI * 5.5 * (ms - part.startMs) / 1000.0)
            val hz = 440.0 * Math.pow(2.0, (midi - 69.0) / 12.0)
            phase += 2 * PI * hz / rate
            // 只在前后没有连着的段时渐入渐出
            val startSample = (part.startMs * rate / 1000).toInt()
            val endSample = (part.endMs * rate / 1000).toInt()
            val joinedBefore = parts.any { it.endMs == part.startMs }
            val joinedAfter = parts.any { it.startMs == part.endMs }
            var envelope = 1.0
            if (!joinedBefore && i - startSample < fade) envelope = 0.5 - 0.5 * cos(PI * (i - startSample) / fade)
            if (!joinedAfter && endSample - 1 - i < fade) envelope = minOf(envelope, 0.5 - 0.5 * cos(PI * (endSample - 1 - i) / fade))
            var v = 0.0
            for (k in harmonics.indices) v += harmonics[k] * sin(phase * (k + 1))
            out[i] = v * 0.2 * envelope
        }
        // 伴奏残留：G2 + D3 + 白噪声，整体比人声低 24dB
        val random = Random(9)
        val bed = DoubleArray(n) { i ->
            sin(2 * PI * 98.0 * i / rate) + 0.7 * sin(2 * PI * 146.83 * i / rate) + 0.8 * random.nextGaussian()
        }
        var voiceSum = 0.0
        var voiceCount = 0
        for (v in out) if (v != 0.0) {
            voiceSum += v * v
            voiceCount++
        }
        var bedSum = 0.0
        for (v in bed) bedSum += v * v
        val bedScale = sqrt(voiceSum / voiceCount) * Math.pow(10.0, -24.0 / 20.0) / sqrt(bedSum / n)
        return ShortArray(n) { i -> ((out[i] + bed[i] * bedScale) * 32767).toInt().coerceIn(-32768, 32767).toShort() }
    }

    private fun check(notes: List<PitchNote>, label: String) {
        val report = notes.joinToString { "${it.startMs}-${it.endMs}:${"%.2f".format(it.pitch)}" }
        assertEquals("$label 切出来的：$report", expected.size, notes.size)
        for ((note, want) in notes.zip(expected)) {
            assertEquals("$label 音高 $report", want.midi, note.midi)
            assertTrue("$label 音高误差 $report", abs(note.pitch - want.midi) <= 0.10f)
            assertTrue("$label 起点 ${want.startMs} $report", abs(note.startMs - want.startMs) <= 30)
            assertTrue("$label 终点 ${want.endMs} $report", abs(note.endMs - want.endMs) <= 30)
        }
    }

    @Test
    fun `reference notes match the synthetic vocal within 10 cents and 30 ms`() {
        val contour = PitchReference.extract(StemTrack.ofSamples("test", rate, vocal()))!!
        assertEquals(421, contour.size)
        // 逐帧：音的中段（离边界 40ms 以上、不在滑音里）都认出来了，颤音以外差不到 10 音分
        for (part in parts) {
            if (part.toMidi != part.midi) continue
            for (frame in ((part.startMs + 40) / 10)..((part.endMs - 40) / 10)) {
                val value = contour[frame.toInt()]
                assertTrue("${frame * 10}ms 没认出来", !value.isNaN())
                val tolerance = if (part.vibrato) 0.4f else 0.1f
                assertEquals("${frame * 10}ms", part.midi, value, tolerance)
            }
        }
        // 换气的地方是空的
        for (ms in listOf(1_060L, 2_360L, 2_900L, 3_450L, 4_050L)) assertTrue("${ms}ms", contour[(ms / 10).toInt()].isNaN())

        check(PitchReference.notes(contour), "按有声段切")
        // 逐字：每个字一个音，滑音落在两个字中间
        val cuts = longArrayOf(300, 700, 1_000, 1_150, 1_750, 1_830, 2_300, 2_420, 2_800, 3_000, 3_400, 3_500, 3_900)
        check(PitchReference.notes(contour, cuts), "按逐字切")
    }

    @Test
    fun `word cuts split a held run even when the pitch repeats`() {
        val contour = FloatArray(100) { if (it in 10 until 90) 62f else Float.NaN }
        assertEquals(1, PitchReference.notes(contour).size)
        val notes = PitchReference.notes(contour, longArrayOf(100, 500, 900))
        assertEquals(listOf(95L to 495L, 495L to 895L), notes.map { it.startMs to it.endMs })
        assertTrue(notes.all { it.midi == 62 })
    }

    @Test
    fun `short holes are bridged, long ones and short blips are not`() {
        val contour = FloatArray(120) { Float.NaN }
        for (i in 10 until 40) contour[i] = 60f
        // 两帧的洞补上
        for (i in 42 until 60) contour[i] = 60f
        // 五帧的洞断开
        for (i in 65 until 90) contour[i] = 60f
        // 50ms 的碎片丢掉
        for (i in 100 until 105) contour[i] = 67f
        val notes = PitchReference.notes(contour)
        assertEquals(listOf(95L to 595L, 645L to 895L), notes.map { it.startMs to it.endMs })
    }

    @Test
    fun `octave jumps inside a voiced run are folded back`() {
        val contour = FloatArray(60) { if (it < 50) 60f else Float.NaN }
        contour[20] = 72f
        contour[21] = 72.1f
        contour[30] = 48f
        PitchReference.correctOctaves(contour)
        assertEquals(60f, contour[20], 1e-4f)
        assertEquals(60.1f, contour[21], 1e-4f)
        assertEquals(60f, contour[30], 1e-4f)
        assertTrue(contour[55].isNaN())
    }
}
