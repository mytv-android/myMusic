package com.github.mytv.music.playback.karaoke

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import androidx.core.content.ContextCompat
import com.github.mytv.music.AppLog
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * K 歌话筒：48kHz 单声道采集，每 10ms 报一次音量；降到 16kHz 跑 YIN 出音高（每 10ms 一帧，40ms 窗）。
 * 录音（干声）和耳返挂在 [listener] 上，拿到的是乘过增益的 48kHz 样本。
 *
 * 音源优先 VOICE_PERFORMANCE（Android 10 起，为 K 歌准备的低延迟、不做降噪），其次 UNPROCESSED、MIC。
 */
class MicEngine(private val context: Context) {
    /** 一帧音高：[atNanos] 是这 40ms 窗中点对应的采集时刻，[midi] 为 NaN 表示没在唱。 */
    data class PitchFrame(val atNanos: Long, val midi: Float)

    fun interface Listener {
        fun onSamples(samples: ShortArray, count: Int, atNanos: Long)
    }

    private val mutableLevel = MutableStateFlow(0f)
    val level: StateFlow<Float> = mutableLevel.asStateFlow()
    private val mutableFrames = MutableSharedFlow<PitchFrame>(extraBufferCapacity = 512, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val frames: SharedFlow<PitchFrame> = mutableFrames.asSharedFlow()

    @Volatile
    var gain = 1f

    @Volatile
    var listener: Listener? = null

    @Volatile
    private var running = false
    private var thread: Thread? = null

    val sampleRate = SAMPLE_RATE

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** 开始采集；没有权限或话筒被占用时返回 false。 */
    @SuppressLint("MissingPermission")
    fun start(): Boolean {
        if (running) return true
        if (!hasPermission()) return false
        val minBuffer = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuffer <= 0) return false
        val sources = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(MediaRecorder.AudioSource.VOICE_PERFORMANCE)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) add(MediaRecorder.AudioSource.UNPROCESSED)
            add(MediaRecorder.AudioSource.MIC)
        }
        var record: AudioRecord? = null
        for (source in sources) {
            val candidate = runCatching {
                AudioRecord(source, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuffer, CHUNK * 8))
            }.getOrNull()
            if (candidate?.state == AudioRecord.STATE_INITIALIZED) {
                record = candidate
                break
            }
            candidate?.release()
        }
        val active = record ?: return false
        running = true
        thread = Thread({ loop(active) }, "karaoke-mic").apply { start() }
        return true
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
        mutableLevel.value = 0f
    }

    private fun loop(record: AudioRecord) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val chunk = ShortArray(CHUNK)
        val yin = Yin(ANALYSIS_RATE, WINDOW)
        val ring = FloatArray(WINDOW)
        var filled = 0
        var sinceHop = 0
        val window = FloatArray(WINDOW)
        try {
            record.startRecording()
            while (running) {
                val read = record.read(chunk, 0, CHUNK)
                if (read <= 0) continue
                val now = System.nanoTime()
                val g = gain
                var energy = 0.0
                for (i in 0 until read) {
                    val v = (chunk[i] * g).toInt().coerceIn(-32768, 32767)
                    chunk[i] = v.toShort()
                    energy += v.toDouble() * v
                }
                val rms = sqrt(energy / read) / 32768.0
                val db = if (rms > 0) 20 * log10(rms) else -90.0
                mutableLevel.value = ((db + 60.0) / 60.0).toFloat().coerceIn(0f, 1f)
                listener?.onSamples(chunk, read, now)
                // 48k → 16k：三点平均
                var i = 0
                while (i + 2 < read) {
                    val v = (chunk[i] + chunk[i + 1] + chunk[i + 2]) / (3f * 32768f)
                    System.arraycopy(ring, 1, ring, 0, WINDOW - 1)
                    ring[WINDOW - 1] = v
                    if (filled < WINDOW) filled++
                    sinceHop++
                    i += 3
                    if (filled == WINDOW && sinceHop >= HOP) {
                        sinceHop = 0
                        ring.copyInto(window)
                        val samplesAhead = (read - i) / 3
                        val atNanos = now - (samplesAhead + WINDOW / 2) * 1_000_000_000L / ANALYSIS_RATE
                        val pitch = yin.detect(window, 0)
                        val midi = if (pitch != null && pitch.second >= 0.8f && db > GATE_DB) Yin.midiOf(pitch.first) else Float.NaN
                        mutableFrames.tryEmit(PitchFrame(atNanos, midi))
                    }
                }
            }
        } catch (error: Throwable) {
            AppLog.w("Karaoke", "话筒采集出错：${error.message}")
        } finally {
            runCatching { record.stop() }
            record.release()
            running = false
        }
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        private const val CHUNK = 480
        private const val ANALYSIS_RATE = 16_000
        private const val WINDOW = 640
        private const val HOP = 160
        private const val GATE_DB = -45.0
    }
}
