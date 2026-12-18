package com.github.mytv.music.playback.karaoke

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import com.github.mytv.music.AppLog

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
