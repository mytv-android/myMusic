package com.github.mytv.music.playback.karaoke

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 音准线上的一个音：歌曲时间（毫秒）和 MIDI 音高（半音取整）。 */
data class PitchNote(val startMs: Long, val endMs: Long, val midi: Int)

/**
 * YIN 基频估计。[window] 个样本一帧（约 40ms），最低能认到 sampleRate / (window / 2)。
 * 返回 (Hz, 置信度 0..1)；静音或认不出返回 null。同一实例只给一个线程用。
 */
internal class Yin(private val sampleRate: Int, private val window: Int) {
    private val half = window / 2
    private val diff = FloatArray(half)

    fun detect(samples: FloatArray, offset: Int, threshold: Float = 0.15f): Pair<Float, Float>? {
        var energy = 0f
        for (i in 0 until window) {
            val v = samples[offset + i]
            energy += v * v
        }
        if (sqrt(energy / window) < SILENCE_RMS) return null
        diff[0] = 1f
        var running = 0f
        val minTau = (sampleRate / MAX_HZ).toInt().coerceAtLeast(2)
        for (tau in 1 until half) {
            var sum = 0f
            for (i in 0 until half) {
                val d = samples[offset + i] - samples[offset + i + tau]
                sum += d * d
            }
            running += sum
            diff[tau] = if (running > 0f) sum * tau / running else 1f
        }
        var tau = minTau
        while (tau < half - 1) {
            if (diff[tau] < threshold) {
                while (tau + 1 < half && diff[tau + 1] < diff[tau]) tau++
                break
            }
            tau++
        }
        if (tau >= half - 1) return null
        // 抛物线插值求更细的周期
        val better = if (tau in 1 until half - 1) {
            val s0 = diff[tau - 1]
            val s1 = diff[tau]
            val s2 = diff[tau + 1]
            val denominator = 2f * (2f * s1 - s2 - s0)
            if (denominator != 0f) tau + (s2 - s0) / denominator else tau.toFloat()
        } else {
            tau.toFloat()
        }
        return sampleRate / better to (1f - diff[tau]).coerceIn(0f, 1f)
    }

    companion object {
        const val MAX_HZ = 1100f
        const val SILENCE_RMS = 0.01f

        fun midiOf(hz: Float): Float = (69.0 + 12.0 * ln(hz / 440.0) / ln(2.0)).toFloat()
    }
}

/**
 * 从人声轨提参考音高：降到约 11kHz，每 10ms 一帧 YIN，置信度 0.85 以下丢掉，按半音取整，
 * 同一音持续 120ms 以上才算一个音。结果缓存在人声轨旁边（`.notes`）。
 */
object PitchReference {
    private const val CONFIDENCE = 0.85f
    private const val MIN_NOTE_MS = 120L
    private const val VERSION = 1

    fun cached(stem: File): List<PitchNote>? {
        val file = notesFile(stem)
        if (!file.exists() || file.lastModified() < stem.lastModified() - 60_000) return null
        return runCatching {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() != VERSION) return null
                List(input.readInt()) { PitchNote(input.readLong(), input.readLong(), input.readInt()) }
            }
        }.getOrNull()
    }

    fun extract(track: StemTrack, stem: File?, cancelled: () -> Boolean = { false }): List<PitchNote> {
        val factor = (track.sampleRate / 11_025).coerceAtLeast(1)
        val rate = track.sampleRate / factor
        val window = rate * 40 / 1000
        val hop = rate / 100
        val yin = Yin(rate, window)
        val total = track.frames / factor
        val block = rate * 10
        val buffer = FloatArray(block + window)
        val raw = FloatArray((block + window) * factor)
        val frames = ArrayList<Float>()
        var start = 0
        while (start < total) {
            if (cancelled()) return emptyList()
            val count = minOf(block + window, total - start)
            track.read(start * factor, raw, count * factor)
            for (i in 0 until count) {
                var sum = 0f
                for (k in 0 until factor) sum += raw[i * factor + k]
                buffer[i] = sum / factor
            }
            var position = 0
            while (position + window <= count && position < block) {
                val result = yin.detect(buffer, position)
                frames += if (result != null && result.second >= CONFIDENCE) Yin.midiOf(result.first) else Float.NaN
                position += hop
            }
            start += block
        }
        val notes = segment(frames, 10L)
        if (stem != null) runCatching { save(notesFile(stem), notes) }
        return notes
    }

    /** 每帧音高（NaN = 不发声）切成音：相邻帧取整后一样就连起来，偶发一帧跳动不打断。 */
    internal fun segment(frames: List<Float>, frameMs: Long): List<PitchNote> {
        val notes = ArrayList<PitchNote>()
        var startIndex = -1
        var current = 0
        var glitch = 0
        fun close(endIndex: Int) {
            if (startIndex >= 0) {
                val startMs = startIndex * frameMs
                val endMs = endIndex * frameMs
                if (endMs - startMs >= MIN_NOTE_MS) notes += PitchNote(startMs, endMs, current)
            }
            startIndex = -1
            glitch = 0
        }
        for ((i, value) in frames.withIndex()) {
            if (value.isNaN()) {
                close(i)
                continue
            }
            val midi = value.roundToInt()
            when {
                startIndex < 0 -> {
                    startIndex = i
                    current = midi
                }
                midi == current -> glitch = 0
                glitch == 0 -> glitch = 1
                else -> {
                    close(i - 1)
                    startIndex = i - 1
                    current = midi
                }
            }
        }
        close(frames.size)
        return notes
    }

    private fun notesFile(stem: File) = File(stem.path.substringBeforeLast(".vox") + ".notes")

    private fun save(file: File, notes: List<PitchNote>) {
        DataOutputStream(file.outputStream().buffered()).use { out ->
            out.writeInt(VERSION)
            out.writeInt(notes.size)
            for (note in notes) {
                out.writeLong(note.startMs)
                out.writeLong(note.endMs)
                out.writeInt(note.midi)
            }
        }
    }
}
