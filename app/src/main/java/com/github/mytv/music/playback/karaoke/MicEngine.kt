package com.github.mytv.music.playback.karaoke

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTimestamp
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
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.log10
import kotlin.math.sqrt

/**
 * K 歌话筒：48kHz 单声道采集，每 10ms 报一次音量；原生采样率直接跑 YIN（[MicPitchAnalyzer]，不降采样），每 10ms 一帧音高。
 * 录音（干声）和耳返挂在 [listener] 上，拿到的是乘过增益的 48kHz 样本。
 *
 * 音源优先 VOICE_PERFORMANCE（Android 10 起，为 K 歌准备的低延迟、不做降噪），其次 UNPROCESSED、MIC。
 *
 * 时间：每个样本的采集时刻按 AudioRecord.getTimestamp（Android 7 起，单调时钟，话筒端真正采到的时刻，输入延迟已经在里面）
 * 换算；拿不到时退回「读出来的时刻」。和输出端的歌曲时钟是同一个时基（System.nanoTime），只扣输入侧，不再扣输出延迟。
 *
 * 采集线程只读样本、算音量、交给录音和耳返，音高分析在另一个线程上做，慢了只丢分析不丢录音。
 */
class MicEngine(private val context: Context) {
    /**
     * 一帧音高。[atNanos] 是分析窗中心那个样本的采集时刻（System.nanoTime 时基）；[songMs] 是那一刻耳朵听到的歌曲时间
     * （已扣人声对齐，不知道时是 [Long.MIN_VALUE]）；[midi] 是连续音高，NaN 表示没在唱；[levelDb] 是这一窗的电平（dBFS）；
     * [bleed] 为 true 表示是伴奏漏进话筒，不画、不计分。
     */
    data class PitchFrame(val atNanos: Long, val songMs: Long, val midi: Float, val levelDb: Float, val bleed: Boolean = false)

    /** 采集时刻（System.nanoTime）→ 那一刻听到的歌曲时间（毫秒，已扣人声对齐）；不知道时返回 [Long.MIN_VALUE]。在分析线程上调用。 */
    fun interface SongTime {
        fun songMsAt(nanos: Long): Long
    }

    /** [atNanos] 是这一段最后一个样本之后的采集时刻（第一个样本的采集时刻 + 这一段的时长）。 */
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

    /** 帧的歌曲时间从哪来；没设时 [PitchFrame.songMs] 都是 [Long.MIN_VALUE]。 */
    @Volatile
    var songTime: SongTime? = null

    /** 串音判定；没设时不判。 */
    @Volatile
    var bleed: BleedGuard? = null

    @Volatile
    private var running = false
    private var thread: Thread? = null
    private var analysis: Thread? = null

    private class Chunk(val data: FloatArray) {
        var count = 0
        var firstNanos = 0L
        var discontinuity = false
    }

    private val free = ArrayBlockingQueue<Chunk>(POOL)
    private val ready = ArrayBlockingQueue<Chunk>(POOL)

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
        free.clear()
        ready.clear()
        repeat(POOL) { free.add(Chunk(FloatArray(CHUNK))) }
        running = true
        analysis = Thread({ analyze() }, "karaoke-pitch").apply { start() }
        thread = Thread({ loop(active) }, "karaoke-mic").apply { start() }
        return true
    }

    fun stop() {
        running = false
        thread?.join(500)
        thread = null
        analysis?.join(500)
        analysis = null
        mutableLevel.value = 0f
    }

    private fun loop(record: AudioRecord) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val chunk = ShortArray(CHUNK)
        val stamp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) AudioTimestamp() else null
        var stampFrame = -1L
        var stampNanos = 0L
        var sinceStamp = STAMP_EVERY
        var framesRead = 0L
        var dropped = false
        try {
            record.startRecording()
            while (running) {
                val read = record.read(chunk, 0, CHUNK)
                if (read <= 0) continue
                val now = System.nanoTime()
                if (stamp != null && ++sinceStamp >= STAMP_EVERY) {
                    sinceStamp = 0
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                        record.getTimestamp(stamp, AudioTimestamp.TIMEBASE_MONOTONIC) == AudioRecord.SUCCESS
                    ) {
                        stampFrame = stamp.framePosition
                        stampNanos = stamp.nanoTime
                    }
                }
                val duration = read * NANOS_PER_SAMPLE
                var firstNanos = if (stampFrame >= 0) stampNanos + ((framesRead - stampFrame) * NANOS_PER_SAMPLE).toLong() else Long.MIN_VALUE
                val endNanos = firstNanos + duration.toLong()
                // 时间戳不合理（还没采到就读出来了、或者老得离谱）：退回读出来的时刻
                if (firstNanos == Long.MIN_VALUE || endNanos > now + 2_000_000L || endNanos < now - 500_000_000L) {
                    firstNanos = now - duration.toLong()
                }
                framesRead += read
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
                listener?.onSamples(chunk, read, firstNanos + duration.toLong())
                // 交给分析线程；它落后太多、池子空了就丢这一块，下一块标记成断开
                val slot = free.poll()
                if (slot == null) {
                    dropped = true
                    continue
                }
                for (i in 0 until read) slot.data[i] = chunk[i] / 32768f
                slot.count = read
                slot.firstNanos = firstNanos
                slot.discontinuity = dropped
                dropped = false
                ready.offer(slot)
            }
        } catch (error: Throwable) {
            AppLog.w("Karaoke", "话筒采集出错：${error.message}")
        } finally {
            runCatching { record.stop() }
            record.release()
            running = false
        }
    }

    private fun analyze() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        val analyzer = MicPitchAnalyzer(SAMPLE_RATE)
        try {
            while (running) {
                val chunk = ready.poll(50, TimeUnit.MILLISECONDS) ?: continue
                if (chunk.discontinuity) analyzer.reset()
                analyzer.songTime = songTime
                analyzer.guard = bleed
                analyzer.feed(chunk.data, chunk.count, chunk.firstNanos) { mutableFrames.tryEmit(it) }
                free.offer(chunk)
            }
        } catch (error: Throwable) {
            AppLog.w("Karaoke", "话筒音高分析出错：${error.message}")
        }
    }

    companion object {
        const val SAMPLE_RATE = 48_000
        private const val CHUNK = 480
        private const val POOL = 64
        private const val NANOS_PER_SAMPLE = 1e9 / SAMPLE_RATE

        /** 每读这么多块取一次采集时间戳（约 100ms）。 */
        private const val STAMP_EVERY = 10
    }
}
