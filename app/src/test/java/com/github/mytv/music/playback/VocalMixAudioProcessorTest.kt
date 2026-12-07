package com.github.mytv.music.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.SourceState
import com.github.mytv.music.playback.karaoke.StemTrack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

class VocalMixAudioProcessorTest {
    private val rate = 44_100
    private var media = 0

    @After
    fun reset() {
        Karaoke.setEnabled(false)
        Karaoke.setVocalPercent(Karaoke.PRESET_GUIDE)
        Karaoke.attachStem(null, AccompanimentSource.Stem)
    }

    @Test
    fun `passes audio through untouched when off`() {
        Karaoke.setEnabled(false)
        val (left, right) = song(1.0)
        val out = run(left, right)
        assertEquals(left.size, out.first.size)
        for (i in left.indices) {
            assertEquals(left[i], out.first[i], 1e-6f)
            assertEquals(right[i], out.second[i], 1e-6f)
        }
    }

    @Test
    fun `removes the stem completely at zero percent`() {
        val residual = residualWithStem(percent = 0, keep = 0f)
        assertTrue("剩余 $residual", residual < 0.005)
    }

    @Test
    fun `keeps thirty percent of the stem as guide vocal`() {
        val residual = residualWithStem(percent = 30, keep = 0.3f)
        assertTrue("剩余 $residual", residual < 0.005)
    }

    @Test
    fun `keeps the original at one hundred percent`() {
        val residual = residualWithStem(percent = 100, keep = 1f)
        assertTrue("剩余 $residual", residual < 0.005)
    }

    @Test
    fun `re-anchors on the reported pts after a seek`() {
        val id = prepare(percent = 0)
        val (music, vocal) = parts(4.0)
        val left = FloatArray(music.size) { music[it] + vocal[it] }
        Karaoke.attachStem(StemTrack.ofSamples(id, rate, vocal.toPcm16()), AccompanimentSource.Stem)
        val processor = processor()
        feed(processor, left, left, from = 0, to = rate)
        processor.flush()
        // 跳到 2.5 秒：渲染器报上新的 pts，后面的样本按它对人声轨
        processor.onSinkInput(2_500_000)
        val start = rate * 5 / 2
        val out = feed(processor, left, left, from = start, to = left.size)
        val expected = FloatArray(left.size - start) { music[start + it] }
        val residual = bestResidual(out.first, expected, from = rate / 2, to = out.first.size - 2048)
        assertTrue("剩余 $residual", residual < 0.005)
    }

    @Test
    fun `reports mono songs as unusable for live removal`() {
        prepare(percent = 0)
        val (music, vocal) = parts(3.0)
        val mono = FloatArray(music.size) { music[it] + vocal[it] }
        run(mono, mono)
        assertEquals(SourceState.Unavailable, Karaoke.state.value.live.state)
    }

    private fun residualWithStem(percent: Int, keep: Float): Double {
        val id = prepare(percent)
        val (music, vocal) = parts(2.5)
        val musicRight = FloatArray(music.size) { music[it] * 0.6f + 0.1f * sin(2 * PI * 97.0 * it / rate).toFloat() }
        val left = FloatArray(music.size) { music[it] + vocal[it] }
        val right = FloatArray(music.size) { musicRight[it] + vocal[it] }
        Karaoke.attachStem(StemTrack.ofSamples(id, rate, vocal.toPcm16()), AccompanimentSource.Stem)
        val out = run(left, right)
        val expected = FloatArray(music.size) { music[it] + keep * vocal[it] }
        // 前 0.8 秒是开伴唱的淡入和人声轨淡入
        return bestResidual(out.first, expected, from = (rate * 0.8).toInt(), to = out.first.size - 2048)
    }

    private fun prepare(percent: Int): String {
        val id = "song-${media++}-${System.nanoTime()}"
        Karaoke.onSlotMedia(0, id)
        Karaoke.onCurrentMedia(id)
        Karaoke.setVocalPercent(percent)
        Karaoke.setEnabled(true)
        return id
    }

    private fun processor(): VocalMixAudioProcessor {
        val processor = VocalMixAudioProcessor(0)
        processor.configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_FLOAT))
        processor.flush()
        processor.onOutputStreamOffset(0)
        processor.onSinkInput(0)
        return processor
    }

    private fun run(left: FloatArray, right: FloatArray): Pair<FloatArray, FloatArray> =
        feed(processor(), left, right, 0, left.size)

    private fun feed(
        processor: VocalMixAudioProcessor,
        left: FloatArray,
        right: FloatArray,
        from: Int,
        to: Int,
    ): Pair<FloatArray, FloatArray> {
        val outL = ArrayList<Float>()
        val outR = ArrayList<Float>()
        var i = from
        while (i < to) {
            val n = minOf(1000, to - i)
            val buffer = ByteBuffer.allocateDirect(n * 8).order(ByteOrder.LITTLE_ENDIAN)
            for (k in 0 until n) {
                buffer.putFloat(left[i + k])
                buffer.putFloat(right[i + k])
            }
            buffer.flip()
            processor.queueInput(buffer)
            val output = processor.getOutput().order(ByteOrder.LITTLE_ENDIAN)
            while (output.remaining() >= 8) {
                outL += output.float
                outR += output.float
            }
            i += n
        }
        return outL.toFloatArray() to outR.toFloatArray()
    }

    /** 输出比输入晚一个跳步左右：在 0..3000 样本里找最贴合的延迟，返回该延迟下的均方根误差。 */
    private fun bestResidual(out: FloatArray, expected: FloatArray, from: Int, to: Int): Double {
        var best = Double.MAX_VALUE
        for (lag in 0..3000) {
            var sum = 0.0
            var count = 0
            var k = from
            while (k < to) {
                val j = k - lag
                if (j in expected.indices) {
                    val d = out[k] - expected[j]
                    sum += d * d
                    count++
                }
                k += 3
            }
            if (count > 0) best = minOf(best, sqrt(sum / count))
        }
        return best
    }

    private fun parts(seconds: Double): Pair<FloatArray, FloatArray> {
        val n = (seconds * rate).toInt()
        val music = FloatArray(n) {
            val t = it.toDouble() / rate
            (0.25 * sin(2 * PI * 220 * t) + 0.1 * sin(2 * PI * 1310 * t)).toFloat()
        }
        val vocal = FloatArray(n) {
            val t = it.toDouble() / rate
            (0.3 * sin(2 * PI * 523.25 * t) * (0.6 + 0.4 * sin(2 * PI * 1.5 * t))).toFloat()
        }
        return music to vocal
    }

    private fun song(seconds: Double): Pair<FloatArray, FloatArray> {
        val (music, vocal) = parts(seconds)
        return FloatArray(music.size) { music[it] + vocal[it] } to FloatArray(music.size) { music[it] * 0.5f + vocal[it] }
    }

    private fun FloatArray.toPcm16(): ShortArray = ShortArray(size) { (this[it] * 32767f).toInt().toShort() }
}
