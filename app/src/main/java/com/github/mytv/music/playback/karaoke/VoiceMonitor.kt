package com.github.mytv.music.playback.karaoke

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Build
import com.github.mytv.music.AppLog
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 耳返：话筒 → 混响 → 低延迟输出，在话筒线程里直接写，不另起线程。只在有线 / USB 耳机上开
 * （外放会啸叫，蓝牙延迟太大）；Android 8 以下没有低延迟输出，不开。
 * [latencyMs] 是估的往返延迟：输出缓冲 + 话筒读一次的长度 + 采集缓冲，超过 [MAX_LATENCY_MS] 调用方自动关掉。
 */
class VoiceMonitor {
    // 话筒线程读、界面线程换
    @Volatile
    private var track: AudioTrack? = null
    private val reverb = Reverb(MicEngine.SAMPLE_RATE)
    private var buffer = FloatArray(0)
    private var out = ShortArray(0)

    @Volatile
    var latencyMs = 0
        private set

    @Volatile
    private var preset = ReverbPreset.Ktv

    @Volatile
    private var presetChanged = true

    val running: Boolean get() = track != null

    fun setReverb(value: ReverbPreset) {
        preset = value
        presetChanged = true
    }

    fun start(): Boolean {
        if (track != null) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val rate = MicEngine.SAMPLE_RATE
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val created = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build(),
                )
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .setBufferSizeInBytes(min)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.onFailure { AppLog.w("Karaoke", "耳返输出打不开：${it.message}") }.getOrNull() ?: return false
        if (created.state != AudioTrack.STATE_INITIALIZED) {
            created.release()
            return false
        }
        // 能缩就把缓冲缩到两个突发，延迟最小
        runCatching {
            val burst = created.bufferCapacityInFrames.coerceAtMost(rate / 100)
            created.setBufferSizeInFrames(burst * 2)
        }
        val outputMs = created.bufferSizeInFrames * 1000 / rate
        latencyMs = outputMs + MIC_CHUNK_MS + INPUT_BUFFER_MS
        reverb.reset()
        created.play()
        track = created
        return true
    }

    /** 话筒线程：增益后的样本。 */
    fun onSamples(samples: ShortArray, count: Int) {
        val target = track ?: return
        if (presetChanged) {
            presetChanged = false
            reverb.setPreset(preset)
        }
        if (buffer.size < count) {
            buffer = FloatArray(count)
            out = ShortArray(count)
        }
        for (i in 0 until count) buffer[i] = samples[i] / 32768f
        reverb.process(buffer, count)
        for (i in 0 until count) out[i] = (buffer[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        target.write(out, 0, count, AudioTrack.WRITE_NON_BLOCKING)
    }

    fun stop() {
        val target = track ?: return
        track = null
        runCatching { target.stop() }
        target.release()
    }

    companion object {
        const val MAX_LATENCY_MS = 60
        private const val MIC_CHUNK_MS = 10
        private const val INPUT_BUFFER_MS = 10
    }
}

/**
 * 人声对齐的测量：外放时放 5 个短脉冲，话筒收回来，和输出时间戳对上算出「话筒比实际晚多少」；
 * 戴耳机时收不到声音，按采集缓冲估一个值。
 */
object LatencyProbe {
    private const val RATE = MicEngine.SAMPLE_RATE
    private const val CLICKS = 5
    private const val LEAD_FRAMES = RATE * 3 / 10
    private const val SPACING_FRAMES = RATE * 4 / 10
    private const val CLICK_FRAMES = RATE * 4 / 1000
    private const val BIN = RATE / 1000

    /** 戴耳机时的估计值（毫秒）。 */
    const val HEADPHONE_ESTIMATE_MS = 20

    /** 需要话筒已经在采集。收不到足够的脉冲返回 null。 */
    suspend fun measure(mic: MicEngine): Int? = withContext(Dispatchers.Default) {
        val total = LEAD_FRAMES + SPACING_FRAMES * CLICKS
        val pcm = ShortArray(total)
        for (k in 0 until CLICKS) {
            val at = LEAD_FRAMES + k * SPACING_FRAMES
            for (i in 0 until CLICK_FRAMES) {
                val envelope = 0.5 - 0.5 * cos(2 * PI * i / CLICK_FRAMES)
                pcm[at + i] = (sin(2 * PI * 2000.0 * i / RATE) * envelope * 30000).toInt().toShort()
            }
        }
        val captured = ArrayList<Pair<Long, ShortArray>>()
        val done = CompletableDeferred<Unit>()
        val previous = mic.listener
        val captureUntil = System.nanoTime() + (total.toLong() * 1_000_000_000L / RATE) + 600_000_000L
        mic.listener = MicEngine.Listener { samples, count, atNanos ->
            previous?.onSamples(samples, count, atNanos)
            if (atNanos <= captureUntil) {
                synchronized(captured) { captured += atNanos to samples.copyOf(count) }
            } else {
                done.complete(Unit)
            }
        }
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(total * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        }.getOrNull()
        try {
            if (track == null || track.state == AudioTrack.STATE_UNINITIALIZED) return@withContext null
            track.write(pcm, 0, total)
            track.play()
            // 输出时间戳：第 0 帧真正放出来的时刻
            var startNanos = Long.MIN_VALUE
            val stamp = AudioTimestamp()
            withTimeoutOrNull(1_500) {
                while (startNanos == Long.MIN_VALUE) {
                    if (track.getTimestamp(stamp) && stamp.framePosition > 0) {
                        startNanos = stamp.nanoTime - stamp.framePosition * 1_000_000_000L / RATE
                    } else {
                        delay(20)
                    }
                }
            }
            withTimeoutOrNull(5_000) { done.await() }
            if (startNanos == Long.MIN_VALUE) return@withContext null
            val chunks = synchronized(captured) { captured.toList() }
            detect(chunks, startNanos)
        } finally {
            mic.listener = previous
            track?.let {
                runCatching { it.stop() }
                it.release()
            }
        }
    }

    /** 逐毫秒算高通后的能量，每个脉冲在它该响的时刻之后找第一处明显高出底噪的地方。 */
    internal fun detect(chunks: List<Pair<Long, ShortArray>>, startNanos: Long): Int? {
        if (chunks.isEmpty()) return null
        val firstNanos = chunks.first().let { (at, s) -> at - s.size * 1_000_000_000L / RATE }
        val samples = ShortArray(chunks.sumOf { it.second.size })
        var filled = 0
        chunks.forEach { (_, s) ->
            s.copyInto(samples, filled)
            filled += s.size
        }
        val bins = samples.size / BIN
        if (bins < 10) return null
        val energy = DoubleArray(bins)
        var previous = 0f
        for (b in 0 until bins) {
            var sum = 0.0
            for (i in 0 until BIN) {
                val v = samples[b * BIN + i] / 32768f
                val d = v - previous
                previous = v
                sum += (d * d).toDouble()
            }
            energy[b] = sum
        }
        val floor = energy.sorted()[bins / 2].coerceAtLeast(1e-9)
        val latencies = ArrayList<Long>()
        for (k in 0 until CLICKS) {
            val expected = startNanos + (LEAD_FRAMES + k.toLong() * SPACING_FRAMES) * 1_000_000_000L / RATE
            val fromBin = ((expected - firstNanos) / 1_000_000L - 20).toInt().coerceAtLeast(0)
            val toBin = (fromBin + 350).coerceAtMost(bins)
            if (fromBin >= toBin) continue
            var peak = 0.0
            for (b in fromBin until toBin) peak = maxOf(peak, energy[b])
            if (peak < floor * 30) continue
            val threshold = maxOf(floor * 12, peak * 0.3)
            val onset = (fromBin until toBin).firstOrNull { energy[it] >= threshold } ?: continue
            val onsetNanos = firstNanos + onset * 1_000_000L
            latencies += (onsetNanos - expected) / 1_000_000L
        }
        if (latencies.size < 3) return null
        val sorted = latencies.sorted()
        val median = sorted[sorted.size / 2]
        if (sorted.count { abs(it - median) <= 15 } < 3) return null
        return median.toInt().coerceIn(-300, 300)
    }
}
