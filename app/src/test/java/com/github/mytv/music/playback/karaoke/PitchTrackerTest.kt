package com.github.mytv.music.playback.karaoke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class PitchTrackerTest {
    private val micRate = 48_000
    private val outRate = 44_100

    /** 一段音：正弦或限带锯齿波（谐波到 8kHz、幅度 1/k），按均方根 [rms] 归一，[fromS]..[toS] 秒之外是 0。 */
    private fun tone(hz: Double, rate: Int, seconds: Double, rms: Double, saw: Boolean, fromS: Double = 0.0, toS: Double = seconds): DoubleArray {
        val n = (seconds * rate).toInt()
        val out = DoubleArray(n)
        val from = (fromS * rate).toInt()
        val to = minOf(n, (toS * rate).toInt())
        val harmonics = if (saw) (8_000.0 / hz).toInt().coerceAtLeast(1) else 1
        for (k in 1..harmonics) {
            val step = 2 * PI * hz * k / rate
            val amp = 1.0 / k
            for (i in from until to) out[i] += amp * sin(step * i)
        }
        var sum = 0.0
        for (i in from until to) sum += out[i] * out[i]
        val scale = if (to > from) rms / sqrt(sum / (to - from)) else 0.0
        for (i in from until to) out[i] *= scale
        return out
    }

    private fun noise(n: Int, rms: Double, seed: Long): DoubleArray {
        val random = Random(seed)
        return DoubleArray(n) { random.nextGaussian() * rms }
    }

    private fun mix(vararg parts: DoubleArray): FloatArray {
        val n = parts.minOf { it.size }
        return FloatArray(n) { i -> parts.sumOf { it[i] }.toFloat() }
    }

    private fun db(value: Double) = Math.pow(10.0, value / 20.0)

    /** 话筒信号按 10ms 一块喂进分析器；第 i 个样本的采集时刻 = i / 48000 秒，歌曲时间同一条轴。 */
    private fun analyze(mic: FloatArray, guard: BleedGuard? = null): List<MicEngine.PitchFrame> {
        val analyzer = MicPitchAnalyzer(micRate)
        analyzer.songTime = MicEngine.SongTime { nanos -> Math.floorDiv(nanos, 1_000_000L) }
        analyzer.guard = guard
        val frames = ArrayList<MicEngine.PitchFrame>()
        val chunk = micRate / 100
        val buffer = FloatArray(chunk)
        var at = 0
        while (at + chunk <= mic.size) {
            System.arraycopy(mic, at, buffer, 0, chunk)
            analyzer.feed(buffer, chunk, at * 1_000_000_000L / micRate) { frames += it }
            at += chunk
        }
        return frames
    }

    /** 送出去的声音（伴唱处理器那份，立体声）按 1024 帧一块写进参考缓冲。 */
    private fun feedOutput(reference: OutputReference, output: DoubleArray) {
        val block = 1024
        val stereo = FloatArray(block * 2)
        var at = 0
        while (at < output.size) {
            val n = minOf(block, output.size - at)
            for (i in 0 until n) {
                stereo[2 * i] = output[at + i].toFloat()
                stereo[2 * i + 1] = output[at + i].toFloat()
            }
            reference.onOutput(stereo, n, outRate, at * 1_000_000L / outRate)
            at += n
        }
    }

    private fun between(frames: List<MicEngine.PitchFrame>, fromMs: Long, toMs: Long) = frames.filter { it.songMs in fromMs..toMs }

    @Test
    fun `yin finds a sine and ignores silence`() {
        val yin = Yin(micRate)
        assertEquals(2048, yin.window)
        val tone = FloatArray(yin.window) { (0.4 * sin(2 * PI * 220.0 * it / micRate)).toFloat() }
        assertTrue(yin.analyze(tone, 0) > 0)
        assertEquals(57f, yin.candidateMidi(0), 0.02f)
        assertEquals(0, yin.analyze(FloatArray(yin.window), 0))
        assertEquals(1882, Yin.windowFor(44_100))
        assertEquals(57f, Yin.midiOf(220f), 0.001f)
    }

    @Test
    fun `mic pitch is within 10 cents from 80 to 1000 Hz with bleed 20 dB down`() {
        val seconds = 1.5
        val report = ArrayList<String>()
        val failed = ArrayList<String>()
        for (hz in listOf(80.0, 98.0, 123.47, 165.0, 220.0, 311.13, 440.0, 587.33, 784.0, 1000.0)) {
            for (saw in listOf(true, false)) for (bleedRatio in listOf(1.37, 0.79, 1.12)) {
                val voice = tone(hz, micRate, seconds, 0.1, saw, fromS = 0.3, toS = 1.4)
                // 串音：不成谐波关系的另一个音（锯齿），比人声低 20dB，从头响到尾
                val bleed = tone(hz * bleedRatio, micRate, seconds, 0.01, saw = true)
                val mic = mix(voice, bleed, noise(voice.size, db(-70.0), 11))
                val frames = between(analyze(mic), 400, 1_300)
                val expected = Yin.midiOf(hz)
                assertTrue(frames.size >= 85)
                for (frame in frames) assertTrue("$hz Hz saw=$saw 串音×$bleedRatio ${frame.songMs}ms 没认出音高", !frame.midi.isNaN())
                val errors = frames.map { (it.midi - expected) * 100f }
                val worst = errors.maxOf { abs(it) }
                val mean = abs(errors.average()).toFloat()
                val label = "%.0fHz%s×%.2f".format(hz, if (saw) "锯齿" else "正弦", bleedRatio)
                report += "$label %.1f/%.1f".format(mean, worst)
                if (saw) {
                    // 带谐波的声音（像人声）：每一帧都在 10 音分以内
                    if (worst > 10f) failed += "$label 单帧 $worst"
                } else {
                    // 纯正弦：串音的分音离它不到窗的频率分辨率（约 25Hz）时，两个分音叠出来的瞬时频率本身就在晃，
                    // 单帧放宽到 20 音分；整段（打分看的一个长音）平均仍在 10 音分以内
                    if (worst > 20f || mean > 10f) failed += "$label 单帧 $worst 平均 $mean"
                }
            }
        }
        println("误差 平均/单帧最大（音分）：$report")
        assertTrue(failed.joinToString(), failed.isEmpty())
    }

    @Test
    fun `silence and room noise are not voiced`() {
        val mic = mix(noise(micRate * 2, db(-60.0), 5))
        assertTrue(analyze(mic).all { it.midi.isNaN() })
    }

    @Test
    fun `octave errors and single wrong frames are smoothed away`() {
        val smoother = PitchSmoother()
        // 底噪先量出来
        repeat(120) { smoother.push(FloatArray(0), 0, -80f) }
        val out = ArrayList<Float>()
        val input = listOf(60f, 60f, 60.05f, 72f, 60f, 60f, 59.95f, 60f)
        for (midi in input) out += smoother.push(floatArrayOf(midi), 1, -20f)
        out += smoother.flush()
        // 第一帧有声晚一帧吐出来：前面一个 NaN 是底噪最后一帧
        val voiced = out.filter { !it.isNaN() }
        assertEquals(input.size, voiced.size)
        assertTrue(voiced.all { abs(it - 60f) < 0.1f })
    }

    @Test
    fun `a single voiced blip does not start a note`() {
        val smoother = PitchSmoother()
        repeat(120) { smoother.push(FloatArray(0), 0, -80f) }
        val out = ArrayList<Float>()
        out += smoother.push(floatArrayOf(60f), 1, -20f)
        out += smoother.push(FloatArray(0), 0, -80f)
        out += smoother.push(FloatArray(0), 0, -80f)
        assertTrue(out.all { it.isNaN() })
    }

    @Test
    fun `bleed from the speaker is recognised and scores nothing`() {
        val seconds = 2.6
        // 送出去的：0.3..2.3 秒一个 A3（锯齿，−14 dBFS）
        val output = tone(220.0, outRate, seconds, 0.2, saw = true, fromS = 0.3, toS = 2.3)
        val reference = OutputReference()
        feedOutput(reference, output)
        val guard = BleedGuard(reference).apply {
            couplingDb = -20f
            setSinging(longArrayOf(0), longArrayOf(10_000))
        }
        // 话筒只收到喇叭漏进来的：低 20dB
        val heard = tone(220.0, micRate, seconds, 0.2 * db(-20.0), saw = true, fromS = 0.3, toS = 2.3)
        val frames = analyze(mix(heard, noise(heard.size, db(-70.0), 3)), guard)
        val during = between(frames, 350, 2_250)
        // 漏进来的声音够响、测得出音高，判定才有意义
        assertTrue(during.count { !it.midi.isNaN() } > 150)
        assertTrue("没判成串音的帧：${during.filter { !it.midi.isNaN() && !it.bleed }.map { it.songMs }}", during.none { !it.midi.isNaN() && !it.bleed })

        val scorer = Scorer(listOf(PitchNote(300, 2_300, 57)), listOf(ScoreLine(300, 2_300, own = true)), ScoreLevel.Easy)
        for (frame in frames) scorer.addFrame(frame.songMs, if (frame.bleed) Float.NaN else frame.midi)
        assertEquals(0, scorer.completeUpTo(3_000).single().score)
    }

    @Test
    fun `singing over the bleed is not rejected, even on the guide's note`() {
        val seconds = 2.6
        val output = tone(220.0, outRate, seconds, 0.2, saw = true, fromS = 0.3, toS = 2.3)
        val reference = OutputReference()
        feedOutput(reference, output)
        val guard = BleedGuard(reference).apply {
            couplingDb = -20f
            setSinging(longArrayOf(0), longArrayOf(10_000))
        }
        val heard = tone(220.0, micRate, seconds, 0.2 * db(-20.0), saw = true, fromS = 0.3, toS = 2.3)
        for (hz in listOf(330.0, 220.0)) {
            val voice = tone(hz, micRate, seconds, 0.1, saw = true, fromS = 0.5, toS = 2.0)
            val frames = between(analyze(mix(heard, voice, noise(heard.size, db(-70.0), 4)), guard), 600, 1_900)
            assertTrue(frames.size > 120)
            for (frame in frames) {
                assertTrue("$hz Hz ${frame.songMs}ms 被当成串音", !frame.bleed)
                assertEquals(Yin.midiOf(hz), frame.midi, 0.1f)
            }
        }
    }

    @Test
    fun `with headphones nothing is bleed`() {
        val seconds = 2.0
        val output = tone(220.0, outRate, seconds, 0.3, saw = true, fromS = 0.2, toS = 1.8)
        val reference = OutputReference()
        feedOutput(reference, output)
        val guard = BleedGuard(reference).apply { setSinging(longArrayOf(0), longArrayOf(10_000)) }
        // 耳机：话筒里只有人声，唱的正好是伴奏的音
        val voice = tone(220.0, micRate, seconds, 0.03, saw = true, fromS = 0.4, toS = 1.6)
        val frames = between(analyze(mix(voice, noise(voice.size, db(-70.0), 6)), guard), 500, 1_500)
        assertTrue(frames.size > 90)
        assertTrue(frames.none { it.bleed || it.midi.isNaN() })
    }

    @Test
    fun `coupling is learned outside the singing lines when not calibrated`() {
        val seconds = 3.6
        val output = tone(220.0, outRate, seconds, 0.2, saw = true, fromS = 0.2, toS = 3.4)
        val reference = OutputReference()
        feedOutput(reference, output)
        // 没校准过；2.5 秒以后才是自己唱的句子，之前（留出 0.5 秒余量）的串音拿来估增益
        val guard = BleedGuard(reference).apply { setSinging(longArrayOf(2_500), longArrayOf(10_000)) }
        val heard = tone(220.0, micRate, seconds, 0.2 * db(-18.0), saw = true, fromS = 0.2, toS = 3.4)
        val frames = analyze(mix(heard, noise(heard.size, db(-70.0), 8)), guard)
        assertEquals(-18f, guard.effectiveCouplingDb, 2f)
        val singing = between(frames, 2_600, 3_300).filter { !it.midi.isNaN() }
        assertTrue(singing.size > 60)
        assertTrue(singing.all { it.bleed })
    }
}
