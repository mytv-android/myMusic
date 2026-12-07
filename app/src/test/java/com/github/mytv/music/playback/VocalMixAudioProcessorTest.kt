package com.github.mytv.music.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import com.google.common.collect.ImmutableList
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.SourceState
import com.github.mytv.music.playback.karaoke.StemTrack
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `ends after the tail is flushed even when end of stream is queued repeatedly`() {
        prepare(percent = 0)
        val (left, right) = song(1.0)
        // 和 DefaultAudioSink 一样前面垫一个处理器：它结束后管线每轮都会再给后面的调一次 queueEndOfStream
        val ahead = PassThrough()
        val vocal = VocalMixAudioProcessor(0)
        val pipeline = AudioProcessingPipeline(ImmutableList.of(ahead, vocal))
        pipeline.configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_FLOAT))
        pipeline.flush(AudioProcessor.StreamMetadata.DEFAULT)
        vocal.onOutputStreamOffset(0)
        vocal.onSinkInput(0)
        val input = ByteBuffer.allocateDirect(left.size * 8).order(ByteOrder.LITTLE_ENDIAN)
        for (i in left.indices) {
            input.putFloat(left[i])
            input.putFloat(right[i])
        }
        input.flip()
        var frames = 0L
        // 每次最多取 100 块：坏的时候每取一次都有新的静音，不设上限会一直取下去
        fun drain() {
            repeat(100) {
                val output = pipeline.output
                if (!output.hasRemaining()) return
                frames += output.remaining() / 8
                output.position(output.limit())
            }
        }
        while (input.hasRemaining()) {
            pipeline.queueInput(input)
            drain()
        }
        assertFalse(pipeline.isEnded)
        pipeline.queueEndOfStream()
        repeat(20) { drain() }
        assertTrue("管线没有结束，已输出 $frames 帧", pipeline.isEnded)
        // 尾巴只补一次：多出来的不超过一个分析帧
        assertTrue("输出 $frames 帧，输入 ${left.size} 帧", frames <= left.size + 2048)
    }

    @Test
    fun `reports mono songs as unusable for live removal`() {
        prepare(percent = 0)
        val (music, vocal) = parts(3.0)
        val mono = FloatArray(music.size) { music[it] + vocal[it] }
        run(mono, mono)
        assertEquals(SourceState.Unavailable, Karaoke.state.value.live.state)
    }

    @Test
    fun `plays the direct instrumental instead of the original`() {
        val (left, right, directL, directR) = withDirect(percent = 0)
        assertTrue(Karaoke.state.value.direct)
        val out = run(left, right)
        val l = bestResidual(out.first, directL, from = (rate * 0.8).toInt(), to = out.first.size - 2048)
        val r = bestResidual(out.second, directR, from = (rate * 0.8).toInt(), to = out.second.size - 2048)
        assertTrue("左 $l 右 $r", l < 0.005 && r < 0.005)
    }

    @Test
    fun `direct instrumental has only two levels so guide plays the instrumental`() {
        val (left, right, directL, _) = withDirect(percent = Karaoke.PRESET_GUIDE)
        assertEquals(Karaoke.PRESET_ACCOMPANIMENT, Karaoke.state.value.effectivePercent)
        val out = run(left, right)
        val residual = bestResidual(out.first, directL, from = (rate * 0.8).toInt(), to = out.first.size - 2048)
        assertTrue("剩余 $residual", residual < 0.005)
    }

    @Test
    fun `direct instrumental at original percent keeps the original`() {
        val (left, right, _, _) = withDirect(percent = Karaoke.PRESET_ORIGINAL)
        val out = run(left, right)
        val residual = bestResidual(out.first, left, from = (rate * 0.8).toInt(), to = out.first.size - 2048)
        assertTrue("剩余 $residual", residual < 0.005)
    }

    /** 原曲左右、直接放的伴奏版左右（另一套音高，立体声交错存）。 */
    private fun withDirect(percent: Int): List<FloatArray> {
        val id = prepare(percent)
        val (left, right) = song(2.5)
        val directL = FloatArray(left.size) { (0.2 * sin(2 * PI * 330.0 * it / rate)).toFloat() }
        val directR = FloatArray(left.size) { (0.15 * sin(2 * PI * 660.0 * it / rate)).toFloat() }
        val interleaved = ShortArray(left.size * 2) {
            val v = if (it % 2 == 0) directL[it / 2] else directR[it / 2]
            (v * 32767f).toInt().toShort()
        }
        Karaoke.attachStem(StemTrack.ofSamples(id, rate, interleaved, channels = 2), AccompanimentSource.Instrumental)
        return listOf(left, right, directL, directR)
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

    /** 原样交出去，垫在伴唱前面。 */
    private class PassThrough : BaseAudioProcessor() {
        override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat = inputAudioFormat

        override fun queueInput(inputBuffer: ByteBuffer) {
            val output = replaceOutputBuffer(inputBuffer.remaining())
            output.put(inputBuffer)
            output.flip()
        }
    }
}
