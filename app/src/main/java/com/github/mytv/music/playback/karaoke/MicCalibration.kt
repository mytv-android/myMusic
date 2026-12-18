package com.github.mytv.music.playback.karaoke

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 话筒校准，照 Vocaluxe 的做法：放 440Hz 提示音，记话筒第一次认出 A4 的时刻，减去提示音真正放出来的时刻
 * （AudioTrack 时间戳）。话筒帧已经按采集时间戳、歌曲时间按输出端，两头的延迟都扣过了，测出来的是还剩下的残差
 * （设备报的延迟不准、电视自己的处理延迟、音高检测本身起音偏晚），按输出设备存成人声对齐。
 * 提示音放 4 次取中位数，至少 3 次对得上才算数。
 *
 * 同一次顺带测串音增益：提示音之后放 3 秒类似伴奏的声音（粉红噪声 + 和弦 + 鼓点），用户不出声，
 * 话筒电平减去送出去的电平取中位数；话筒根本没听见（戴耳机）时记成「没有串音」。
 */
object MicCalibration {
    class Result(
        /** 残差（毫秒，正数 = 话筒帧比歌曲时间晚）；没认出提示音时是 null。 */
        val latencyMs: Int?,
        /** 串音增益（dB）；没测成时是 null。 */
        val couplingDb: Float?,
    )

    /** 一次校准放的声音的时间表（样本）。 */
    internal class Plan(val rate: Int) {
        val lead = rate * 4 / 10
        val tone = rate / 4
        val gap = rate * 35 / 100
        val tones = 4
        val noiseStart = lead + tones * (tone + gap) + rate * 3 / 10
        val noiseLength = rate * 3
        val total = noiseStart + noiseLength + rate / 5

        fun toneStart(k: Int): Int = lead + k * (tone + gap)
    }

    internal const val TONE_HZ = 440.0
    private const val TONE_MIDI = 69f
    private const val TONE_AMPLITUDE = 0.35
    private const val NOISE_RMS = 0.1

    /** 残差上限，和调音面板里「人声对齐」能调的范围一致。 */
    private const val ALIGN_LIMIT_MS = 300

    /**
     * 需要话筒已经在采集（[MicEngine.frames] 在出帧）、歌先暂停。放完分析，返回 null 表示放不出声或拿不到输出时间戳。
     */
    suspend fun run(mic: MicEngine): Result? = withContext(Dispatchers.Default) {
        val plan = Plan(MicEngine.SAMPLE_RATE)
        val pcm = signal(plan)
        val frames = ArrayList<MicEngine.PitchFrame>()
        coroutineScope {
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                mic.frames.collect { frame -> synchronized(frames) { frames += frame } }
            }
            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(plan.rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(plan.total * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
            }.getOrNull()
            try {
                if (track == null || track.state == AudioTrack.STATE_UNINITIALIZED) return@coroutineScope null
                track.write(pcm, 0, plan.total)
                track.play()
                // 输出时间戳：放的过程中反复取，用最后一个可靠的倒推第 0 帧真正放出来的时刻
                var startNanos = Long.MIN_VALUE
                val stamp = AudioTimestamp()
                val until = System.nanoTime() + plan.total * 1_000_000_000L / plan.rate + 700_000_000L
                while (System.nanoTime() < until) {
                    if (track.getTimestamp(stamp) && stamp.framePosition > plan.rate / 10 && stamp.framePosition < plan.total) {
                        startNanos = stamp.nanoTime - stamp.framePosition * 1_000_000_000L / plan.rate
                    }
                    delay(50)
                }
                if (startNanos == Long.MIN_VALUE) return@coroutineScope null
                analyze(synchronized(frames) { frames.toList() }, startNanos, plan, pcm)
            } finally {
                collector.cancel()
                track?.let {
                    runCatching { it.stop() }
                    it.release()
                }
            }
        }
    }

    /** 校准要放的声音：前面静音量底噪，4 段 440Hz，再 3 秒「伴奏」。 */
    internal fun signal(plan: Plan): ShortArray {
        val rate = plan.rate
        val out = ShortArray(plan.total)
        val ramp = rate * 3 / 1000
        for (k in 0 until plan.tones) {
            val at = plan.toneStart(k)
            for (i in 0 until plan.tone) {
                val edge = minOf(i, plan.tone - 1 - i)
                val envelope = if (edge < ramp) 0.5 - 0.5 * cos(PI * edge / ramp) else 1.0
                out[at + i] = (sin(2 * PI * TONE_HZ * i / rate) * envelope * TONE_AMPLITUDE * 32767).toInt().toShort()
            }
        }
        val noise = accompaniment(rate, plan.noiseLength)
        for (i in 0 until plan.noiseLength) out[plan.noiseStart + i] = (noise[i] * 32767).toInt().coerceIn(-32768, 32767).toShort()
        return out
    }

    /** 类似伴奏的声音：粉红噪声 + 三和弦（避开 A4）+ 每半秒一下底鼓，整体均方根约 0.1。固定种子，每次一样。 */
    internal fun accompaniment(rate: Int, length: Int): FloatArray {
        val random = java.util.Random(7)
        val out = FloatArray(length)
        var b0 = 0.0
        var b1 = 0.0
        var b2 = 0.0
        val chord = doubleArrayOf(130.81, 164.81, 196.0, 261.63)
        for (i in 0 until length) {
            val white = random.nextGaussian()
            // Paul Kellet 的简化粉红滤波
            b0 = 0.99765 * b0 + white * 0.0990460
            b1 = 0.96300 * b1 + white * 0.2965164
            b2 = 0.57000 * b2 + white * 1.0526913
            val pink = (b0 + b1 + b2 + white * 0.1848) * 0.05
            var tone = 0.0
            for (f in chord) tone += sin(2 * PI * f * i / rate)
            val beat = i % (rate / 2)
            val kick = sin(2 * PI * 60.0 * beat / rate) * exp(-beat / (rate * 0.06))
            out[i] = (pink * 0.6 + tone * 0.08 + kick * 0.5).toFloat()
        }
        // 归一到目标均方根，两头 20ms 渐入渐出
        var sum = 0.0
        for (v in out) sum += v.toDouble() * v
        val scale = NOISE_RMS / sqrt(sum / length).coerceAtLeast(1e-9)
        val fade = rate / 50
        for (i in 0 until length) {
            val edge = minOf(i, length - 1 - i)
            val envelope = if (edge < fade) edge.toDouble() / fade else 1.0
            out[i] = (out[i] * scale * envelope).toFloat()
        }
        return out
    }

    /**
     * 纯计算的那一半（单元测试直接喂）：[frames] 是放的这段时间里话筒出的帧，[startNanos] 是第 0 个样本真正放出来的时刻。
     */
    internal fun analyze(frames: List<MicEngine.PitchFrame>, startNanos: Long, plan: Plan, pcm: ShortArray): Result {
        val rate = plan.rate
        fun nanosOf(sample: Int): Long = startNanos + sample * 1_000_000_000L / rate
        val sorted = frames.sortedBy { it.atNanos }
        // 1. 延迟：每段提示音开头之后，话筒第一次认出 A4 的那一帧
        val found = ArrayList<Long>()
        for (k in 0 until plan.tones) {
            val onset = nanosOf(plan.toneStart(k))
            val hit = sorted.firstOrNull {
                it.atNanos >= onset - 50_000_000L && it.atNanos <= onset + 500_000_000L &&
                    !it.midi.isNaN() && abs(it.midi - TONE_MIDI) <= 0.5f
            } ?: continue
            found += hit.atNanos - onset
        }
        var latencyMs: Int? = null
        if (found.size >= 3) {
            val ordered = found.sorted()
            val median = ordered[ordered.size / 2]
            if (ordered.count { abs(it - median) <= 15_000_000L } >= 3) latencyMs = (median / 1_000_000L).toInt().coerceIn(-ALIGN_LIMIT_MS, ALIGN_LIMIT_MS)
        }
        // 2. 串音增益：「伴奏」那 3 秒（按测出来的延迟挪过去），话筒电平 − 送出去的电平
        val shift = (latencyMs ?: 0) * 1_000_000L
        val quiet = sorted.filter { it.atNanos in nanosOf(rate / 20)..nanosOf(plan.lead - rate / 20) }.map { it.levelDb }
        val floorDb = quiet.sorted().getOrNull(quiet.size / 2) ?: -90f
        val window = Yin.windowFor(rate)
        val center = Yin.centerOf(window)
        val from = nanosOf(plan.noiseStart + rate / 5) + shift
        val to = nanosOf(plan.noiseStart + plan.noiseLength - rate / 10) + shift
        val differences = ArrayList<Float>()
        val levels = ArrayList<Float>()
        for (frame in sorted) {
            if (frame.atNanos !in from..to) continue
            val at = ((frame.atNanos - shift - startNanos) * rate / 1_000_000_000L).toInt() - center
            if (at < 0 || at + window > pcm.size) continue
            var sum = 0.0
            for (i in at until at + window) {
                val v = pcm[i] / 32768.0
                sum += v * v
            }
            val outDb = Yin.dbOf(sqrt(sum / window).toFloat())
            if (outDb < -45f) continue
            levels += frame.levelDb
            differences += frame.levelDb - outDb
        }
        val couplingDb = when {
            differences.size < 50 -> null
            // 话筒里只有底噪：戴着耳机，或者喇叭根本传不过来
            levels.sorted()[levels.size / 2] < floorDb + 3f -> KaraokePrefs.NO_COUPLING_DB
            else -> differences.sorted()[differences.size / 2].coerceIn(KaraokePrefs.NO_COUPLING_DB, 0f)
        }
        return Result(latencyMs, couplingDb)
    }
}
