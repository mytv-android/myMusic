package com.github.mytv.music.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessingPipeline
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import com.google.common.collect.ImmutableList
import com.github.mytv.music.playback.karaoke.Accompaniment
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.OutputTap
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
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

class VocalMixAudioProcessorTest {
    private val rate = 44_100
    private var media = 0

    @After
    fun reset() {
        Karaoke.setEnabled(false)
        Karaoke.setVocalPercent(Karaoke.PRESET_GUIDE)
        Karaoke.attachAccompaniment(null, AccompanimentSource.Stem)
        Karaoke.outputTap = null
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
    fun `accompaniment preset plays the accompaniment track sample for sample`() {
        val case = withAccompaniment(percent = 0)
        val out = run(case.left, case.right)
        // 伴奏轨按 16 位存，逐样本比：误差不超过 1 LSB
        assertWithin(maxError(out.first, case.accL, settled(out.first)), 1.5f / 32768f)
        assertWithin(maxError(out.second, case.accR, settled(out.second)), 1.5f / 32768f)
    }

    @Test
    fun `guide mixes seventy percent accompaniment with thirty percent original`() {
        val case = withAccompaniment(percent = Karaoke.PRESET_GUIDE)
        val out = run(case.left, case.right)
        val expectedL = FloatArray(case.left.size) { 0.7f * case.accL[it] + 0.3f * case.left[it] }
        val expectedR = FloatArray(case.right.size) { 0.7f * case.accR[it] + 0.3f * case.right[it] }
        assertWithin(maxError(out.first, expectedL, settled(out.first)), 2f / 32768f)
        assertWithin(maxError(out.second, expectedR, settled(out.second)), 2f / 32768f)
    }

    @Test
    fun `original preset keeps the original`() {
        val case = withAccompaniment(percent = Karaoke.PRESET_ORIGINAL)
        val out = run(case.left, case.right)
        assertWithin(maxError(out.first, case.left, settled(out.first)), 1e-5f)
    }

    @Test
    fun `a few samples of misalignment only comb the guide mix and never cancel it`() {
        // 伴奏轨晚 3 个样本：7350Hz 处两路反相，0.7 − 0.3 = 0.4，最深 −8dB
        val id = prepare(Karaoke.PRESET_GUIDE)
        val n = rate * 2
        val tone = FloatArray(n) { (0.5 * sin(2 * PI * 7350.0 * it / rate)).toFloat() }
        val late = FloatArray(n) { if (it >= 3) tone[it - 3] else 0f }
        attach(id, late, late)
        val out = run(tone, tone)
        val from = settled(out.first)
        var sum = 0.0
        for (k in from until out.first.size) sum += out.first[k] * out.first[k]
        val rms = sqrt(sum / (out.first.size - from))
        val ratio = rms / (0.5 / sqrt(2.0))
        assertTrue("幅度比 $ratio", ratio in 0.38..0.42)
    }

    @Test
    fun `re-anchors on the reported pts after a seek`() {
        val case = withAccompaniment(percent = 0, seconds = 4.0)
        val processor = processor()
        feed(processor, case.left, case.right, from = 0, to = rate)
        processor.flush()
        // 跳到 2.5 秒：渲染器报上新的 pts，后面的样本按它取伴奏轨
        processor.onSinkInput(2_500_000)
        val start = rate * 5 / 2
        val out = feed(processor, case.left, case.right, from = start, to = case.left.size)
        val expected = FloatArray(case.left.size - start) { case.accL[start + it] }
        assertWithin(maxError(out.first, expected, rate), 1.5f / 32768f)
    }

    @Test
    fun `live removal still runs without an accompaniment track`() {
        prepare(percent = 0)
        val (music, vocal) = parts(2.5)
        val left = FloatArray(music.size) { music[it] + vocal[it] }
        val right = FloatArray(music.size) { music[it] * 0.3f + vocal[it] }
        val out = run(left, right)
        // 中置的人声明显变小（实时消人声只是估计，不要求减干净）
        val from = settled(out.first)
        var before = 0.0
        var after = 0.0
        for (k in from until out.first.size - 2048) {
            before += (left[k] + right[k]).let { it * it }
            after += (out.first[k] + out.second[k]).let { it * it }
        }
        assertTrue("消人声前 $before 后 $after", after < before * 0.7)
        assertTrue(Karaoke.state.value.active == AccompanimentSource.Live)
        assertFalse(Karaoke.state.value.realAccompaniment)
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
        val case = withAccompaniment(percent = 0, aligned = false)
        assertTrue(Karaoke.state.value.direct)
        assertTrue(Karaoke.state.value.realAccompaniment)
        val out = run(case.left, case.right)
        assertWithin(maxError(out.first, case.accL, settled(out.first)), 1.5f / 32768f)
        assertWithin(maxError(out.second, case.accR, settled(out.second)), 1.5f / 32768f)
    }

    @Test
    fun `direct instrumental has only two levels so guide plays the instrumental`() {
        val case = withAccompaniment(percent = Karaoke.PRESET_GUIDE, aligned = false)
        assertEquals(Karaoke.PRESET_ACCOMPANIMENT, Karaoke.state.value.effectivePercent)
        val out = run(case.left, case.right)
        assertWithin(maxError(out.first, case.accL, settled(out.first)), 1.5f / 32768f)
    }

    @Test
    fun `direct instrumental at original percent keeps the original`() {
        val case = withAccompaniment(percent = Karaoke.PRESET_ORIGINAL, aligned = false)
        val out = run(case.left, case.right)
        assertWithin(maxError(out.first, case.left, settled(out.first)), 1e-5f)
    }

    @Test
    fun `output tap sees what is played with its song time`() {
        val case = withAccompaniment(percent = 0)
        val tapped = ArrayList<Float>()
        var firstTime = Long.MIN_VALUE
        var lastTime = Long.MIN_VALUE
        Karaoke.outputTap = OutputTap { samples, frames, sampleRate, songTimeUs ->
            assertEquals(rate, sampleRate)
            if (firstTime == Long.MIN_VALUE) firstTime = songTimeUs
            lastTime = songTimeUs
            for (k in 0 until frames * 2) tapped += samples[k]
        }
        val out = run(case.left, case.right)
        assertEquals(0L, firstTime)
        // 最后一块的歌曲时间落在歌尾前一个分析帧里（开伴唱后输出晚一个跳步）
        val end = case.left.size * 1_000_000L / rate
        assertTrue("最后一块 $lastTime", lastTime in end - 200_000..end)
        assertEquals(out.first.size * 2, tapped.size)
        for (k in out.first.indices step 97) assertEquals(out.first[k], tapped[k * 2], 1e-6f)
    }

    @Test
    fun `going from 96kHz back to 48kHz keeps passing audio through`() {
        // #144：96kHz 的帧长是 4096，历史写位置停在 3952；换回 48kHz（帧长 2048）后第一帧就越界
        Karaoke.setEnabled(false)
        val processor = processorAt(96_000)
        val (hiL, hiR) = tone(3952, 96_000)
        feed(processor, hiL, hiR, 0, hiL.size)
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        processor.flush()
        val (left, right) = tone(5000, 48_000)
        val out = feed(processor, left, right, 0, left.size)
        assertEquals(left.size, out.first.size)
        for (i in left.indices step 37) {
            assertEquals(left[i], out.first[i], 1e-6f)
            assertEquals(right[i], out.second[i], 1e-6f)
        }
    }

    @Test
    fun `going from 96kHz back to 48kHz with karaoke on keeps processing`() {
        prepare(percent = 0)
        val processor = processorAt(96_000)
        // 停在分析帧中间：上一种格式的跳步写位置比新格式的跳步还大
        val (hiL, hiR) = tone(96_000 + 1500, 96_000)
        feed(processor, hiL, hiR, 0, hiL.size)
        processor.configure(AudioProcessor.AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT))
        processor.flush()
        val (left, right) = tone(48_000, 48_000)
        val out = feed(processor, left, right, 0, left.size)
        // 开伴唱多一个跳步（1024 帧）的延迟，其余全部送出来
        assertTrue("输出 ${out.first.size} 帧", out.first.size >= left.size - 1024)
    }

    @Test
    fun `draining the old song after a new format is configured uses the old format`() {
        // DefaultAudioSink 换格式：先 configure 新格式，再按旧格式排空上一首，最后才 flush
        prepare(percent = 0)
        val processor = processorAt(96_000)
        val (hiL, hiR) = tone(96_000 + 3000, 96_000)
        feed(processor, hiL, hiR, 0, hiL.size)
        processor.configure(AudioProcessor.AudioFormat(48_000, 1, C.ENCODING_PCM_16BIT))
        processor.queueEndOfStream()
        val tail = processor.getOutput()
        // 尾巴还是旧格式：立体声 float，每帧 8 字节，补出来的不超过一个旧分析帧
        assertEquals(0, tail.remaining() % 8)
        assertTrue("尾巴 ${tail.remaining() / 8} 帧", tail.remaining() / 8 in 1..4096)
        processor.flush()
        val mono = ShortArray(4800) { (sin(2 * PI * 440.0 * it / 48_000) * 8000).toInt().toShort() }
        val buffer = ByteBuffer.allocateDirect(mono.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        mono.forEach { buffer.putShort(it) }
        buffer.flip()
        processor.queueInput(buffer)
        val out = processor.getOutput()
        assertEquals(0, out.remaining() % 2)
    }

    private fun processorAt(sampleRate: Int): VocalMixAudioProcessor {
        val processor = VocalMixAudioProcessor(0)
        processor.configure(AudioProcessor.AudioFormat(sampleRate, 2, C.ENCODING_PCM_FLOAT))
        processor.flush()
        processor.onOutputStreamOffset(0)
        processor.onSinkInput(0)
        return processor
    }

    private fun tone(frames: Int, sampleRate: Int): Pair<FloatArray, FloatArray> =
        FloatArray(frames) { (0.3 * sin(2 * PI * 440.0 * it / sampleRate)).toFloat() } to
            FloatArray(frames) { (0.2 * sin(2 * PI * 660.0 * it / sampleRate)).toFloat() }

    private fun assertWithin(error: Float, limit: Float) = assertTrue("最大误差 $error（上限 $limit）", error <= limit)

    private class Case(val left: FloatArray, val right: FloatArray, val accL: FloatArray, val accR: FloatArray)

    /** 原曲 = 伴奏 + 人声（立体声），伴奏轨按 16 位存；返回的伴奏是量化后的值。 */
    private fun withAccompaniment(percent: Int, seconds: Double = 2.5, aligned: Boolean = true): Case {
        val id = prepare(percent)
        val (music, vocal) = parts(seconds)
        val accL = quantize(FloatArray(music.size) { music[it] })
        val accR = quantize(FloatArray(music.size) { music[it] * 0.6f + 0.1f * sin(2 * PI * 97.0 * it / rate).toFloat() })
        val left = FloatArray(music.size) { accL[it] + vocal[it] }
        val right = FloatArray(music.size) { accR[it] + vocal[it] }
        attach(id, accL, accR, aligned)
        return Case(left, right, accL, accR)
    }

    private fun attach(id: String, accL: FloatArray, accR: FloatArray, aligned: Boolean = true) {
        val interleaved = ShortArray(accL.size * 2) {
            val v = if (it % 2 == 0) accL[it / 2] else accR[it / 2]
            Math.round(v * 32768f).coerceIn(-32768, 32767).toShort()
        }
        val track = StemTrack.ofSamples(id, rate, interleaved, channels = 2)
        Karaoke.attachAccompaniment(
            Accompaniment(track, null, aligned),
            if (aligned) AccompanimentSource.Stem else AccompanimentSource.Instrumental,
        )
    }

    private fun quantize(values: FloatArray) = FloatArray(values.size) { Math.round(values[it] * 32768f).coerceIn(-32768, 32767) / 32768f }

    /** 开伴唱的 8ms 淡入、伴奏轨 0.3 秒淡入、人声比例 80ms 平滑都走完：从 1 秒起看。 */
    private fun settled(out: FloatArray) = minOf(rate, out.size)

    /**
     * 输出比输入晚一个固定延迟（开伴唱后多一个跳步）：先在 0..3000 里找贴合的延迟，再返回该延迟下最大的逐样本误差。
     */
    private fun maxError(out: FloatArray, expected: FloatArray, from: Int): Float {
        var bestLag = 0
        var best = Double.MAX_VALUE
        for (lag in 0..3000) {
            var sum = 0.0
            var k = from
            while (k < out.size - 2048) {
                val j = k - lag
                if (j in expected.indices) {
                    val d = out[k] - expected[j]
                    sum += d * d
                }
                k += 7
            }
            if (sum < best) {
                best = sum
                bestLag = lag
            }
        }
        var worst = 0f
        for (k in from until out.size - 2048) {
            val j = k - bestLag
            if (j in expected.indices) worst = maxOf(worst, abs(out[k] - expected[j]))
        }
        return worst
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
