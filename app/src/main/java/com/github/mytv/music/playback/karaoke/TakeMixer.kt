package com.github.mytv.music.playback.karaoke

import android.content.ContentValues
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.github.mytv.music.AppLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.nio.channels.FileChannel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.coroutineContext
import kotlin.math.pow

/**
 * 一条录音的合成：伴奏 = 原曲 − (1 − 当时的人声比例) × 人声轨（对唱时对方的句子留原唱），再按当时的升降调变调；
 * 干声加混响、按对齐挪位、乘音量叠上去。人声轨用缓存里的（平台伴奏版或本机分离），没有就现场按实时消人声的办法估。
 *
 * [prepare] 把原曲、伴奏、干声都解成 PCM 放进缓存目录；之后试听（[play]）和导出（[export]）都按 [take] 里的参数现算，
 * 参数改了试听马上生效。只合录到的那一段，前后各留 2 秒。
 */
@UnstableApi
class TakeMixer(private val context: Context, initial: Take) : Closeable {
    sealed interface Phase {
        data class Preparing(val percent: Int) : Phase
        data object Ready : Phase
        data class Failed(val reason: String) : Phase
    }

    private val mutablePhase = MutableStateFlow<Phase>(Phase.Preparing(0))
    val phase: StateFlow<Phase> = mutablePhase.asStateFlow()

    /** 试听、导出用的参数；界面改了直接换。 */
    @Volatile
    var take: Take = initial

    private val work = File(context.cacheDir, "karaoke/mix/${initial.id}")
    private var music: Pcm? = null
    private var voice: Pcm? = null

    private val mutablePosition = MutableStateFlow(initial.songStartMs)
    val position: StateFlow<Long> = mutablePosition.asStateFlow()
    private val mutablePlaying = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = mutablePlaying.asStateFlow()

    private val mutablePeaks = MutableStateFlow(FloatArray(0))

    /** 干声包络：[startMs]..[endMs] 均分 [PEAK_BINS] 段，每段峰值 0..1，准备好之后才有。 */
    val peaks: StateFlow<FloatArray> = mutablePeaks.asStateFlow()

    @Volatile
    private var seekRequest = -1L

    @Volatile
    private var stopRequested = false
    private var previewThread: Thread? = null

    val startMs: Long get() = (take.songStartMs - EDGE_MS).coerceAtLeast(0)
    val endMs: Long
        get() {
            val end = take.songStartMs + take.durationMs + EDGE_MS
            val songEnd = music?.let { it.frames * 1000 / it.rate } ?: end
            return minOf(end, songEnd)
        }

    suspend fun prepare() = withContext(Dispatchers.IO) {
        try {
            // 合成缓存只留这一条的（整首 PCM 几十 MB）
            work.parentFile?.listFiles()?.filter { it != work }?.forEach { it.deleteRecursively() }
            work.mkdirs()
            val factory = KaraokeSources.mediaSourceFactory ?: DefaultMediaSourceFactory(context)
            // 干声
            val voiceFile = File(work, "voice.pcm")
            val voiceAudio = TakeStore.audio(context, take.id)
            val decodedVoice = PcmCapture(context, factory).decode(MediaItem.fromUri(Uri.fromFile(voiceAudio)), voiceFile) {}
            voice = Pcm.open(voiceFile, decodedVoice.sampleRate)
            mutablePhase.value = Phase.Preparing(5)
            // 伴奏（同一份参数做过就直接用）
            val musicFile = File(work, "music.pcm")
            val stamp = File(work, "music.txt")
            val signature = "${take.vocalPercent}|${take.keyShift}|${take.keepStarts}|${take.keepEnds}"
            val cached = stamp.takeIf { musicFile.isFile && it.isFile }?.readText()?.split('\n')
            if (cached != null && cached.getOrNull(0) == signature) {
                music = Pcm.open(musicFile, cached[1].toInt())
            } else {
                buildMusic(factory, musicFile)
                stamp.writeText("$signature\n${music!!.rate}")
            }
            mutablePosition.value = startMs
            mutablePeaks.value = computePeaks()
            mutablePhase.value = Phase.Ready
        } catch (error: kotlinx.coroutines.CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLog.w("Karaoke", "录音合成准备失败：${error.message}")
            mutablePhase.value = Phase.Failed(error.message ?: "准备失败")
        }
    }

    private suspend fun buildMusic(factory: androidx.media3.exoplayer.source.MediaSource.Factory, target: File) {
        val song = take.song
        val url = song.url.takeIf { it.startsWith("file:") || it.startsWith("content:") }
            ?: KaraokeSources.resolveUrl(song)
            ?: error("取不到原曲的播放地址")
        val originalFile = File(work, "original.pcm")
        val decoded = PcmCapture(context, factory).decode(MediaItem.Builder().setUri(url).setMediaId("karaoke-mix").build(), originalFile) { fraction ->
            mutablePhase.value = Phase.Preparing(5 + (fraction * 55).toInt())
        }
        val rate = decoded.sampleRate
        try {
            PcmFile(originalFile, rate).use { original ->
                val stem = StemCache.open(context, song.key)?.first
                var center: Pcm? = null
                if (stem == null) {
                    // 没有人声轨：按实时消人声的办法整首估一遍
                    val centerFile = File(work, "center.pcm")
                    writeCenter(original, centerFile)
                    center = Pcm.open(centerFile, rate, channels = 1)
                }
                mutablePhase.value = Phase.Preparing(80)
                try {
                    writeAccompaniment(original, stem, center, target)
                } finally {
                    stem?.close()
                    center?.close()
                    File(work, "center.pcm").delete()
                }
                music = Pcm.open(target, rate)
            }
        } finally {
            originalFile.delete()
        }
    }

    private suspend fun writeCenter(original: PcmFile, target: File) {
        val extractor = CenterExtractor(CenterExtractor.frameSize(original.sampleRate), original.sampleRate)
        val context = coroutineContext
        RandomAccessFile(target, "rw").use { raf ->
            raf.setLength(0)
            val bytes = ByteBuffer.allocate(extractor.hop * 2).order(ByteOrder.LITTLE_ENDIAN)
            extractor.extract(
                frames = original.frames,
                read = { start, count, left, right -> original.readStereo(start, count, left, right) },
                write = { samples, count ->
                    bytes.clear()
                    for (i in 0 until count) bytes.putShort(toPcm16(samples[i]))
                    raf.write(bytes.array(), 0, count * 2)
                },
                cancelled = { !context.isActiveCompat() },
            )
        }
    }

    /**
     * 伴奏 = 原曲 − 比例 × 人声，对方的句子留原唱；升降调时整段过一遍 Sonic。
     * 直接放的伴奏版（立体声轨）不减人声：按比例两档在原曲和伴奏版之间换，和播放时一样。
     */
    private suspend fun writeAccompaniment(original: PcmFile, stem: StemTrack?, center: Pcm?, target: File) {
        val rate = original.sampleRate
        val removal = 1f - take.vocalPercent / 100f
        val keeps = take.keepStarts.zip(take.keepEnds).sortedBy { it.first }
        var keep = 0
        val sonic = take.keyShift.takeIf { it != 0 }?.let { shift ->
            SonicAudioProcessor().apply {
                setSpeed(1f)
                setPitch(2f.pow(shift / 12f))
                configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
                flush(AudioProcessor.StreamMetadata.DEFAULT)
            }
        }
        val block = 8192
        val left = FloatArray(block)
        val right = FloatArray(block)
        val vocal = FloatArray(block)
        val bytes = ByteBuffer.allocateDirect(block * 4).order(ByteOrder.nativeOrder())
        val heap = ByteArray(block * 4 * 2)
        RandomAccessFile(target, "rw").use { raf ->
            raf.setLength(0)
            fun drain() {
                val out = sonic?.output ?: return
                while (out.hasRemaining()) {
                    val n = minOf(out.remaining(), heap.size)
                    out.get(heap, 0, n)
                    raf.write(heap, 0, n)
                }
            }
            var start = 0L
            while (start < original.frames) {
                coroutineContext.ensureActive()
                val count = minOf(block.toLong(), original.frames - start).toInt()
                original.readStereo(start, count, left, right)
                val direct = stem?.takeIf { it.direct }
                if (direct != null) {
                    java.util.Arrays.fill(vocal, 0, count, 0f)
                } else if (stem != null) {
                    for (i in 0 until count) vocal[i] = stem.sampleAt((start + i).toDouble() / rate)
                } else {
                    center?.readMono(start, count, vocal)
                }
                bytes.clear()
                for (i in 0 until count) {
                    val ms = (start + i) * 1000 / rate
                    while (keep < keeps.size && keeps[keep].second <= ms) keep++
                    val r = if (keep < keeps.size && ms >= keeps[keep].first) 0f else removal
                    if (direct != null) {
                        val seconds = (start + i).toDouble() / rate
                        val useDirect = r >= 0.5f
                        bytes.putShort(toPcm16(if (useDirect) direct.sampleAt(seconds, 0) else left[i]))
                        bytes.putShort(toPcm16(if (useDirect) direct.sampleAt(seconds, 1) else right[i]))
                    } else {
                        bytes.putShort(toPcm16(left[i] - r * vocal[i]))
                        bytes.putShort(toPcm16(right[i] - r * vocal[i]))
                    }
                }
                bytes.flip()
                if (sonic != null) {
                    sonic.queueInput(bytes)
                    drain()
                } else {
                    val n = bytes.remaining()
                    bytes.get(heap, 0, n)
                    raf.write(heap, 0, n)
                }
                start += count
                mutablePhase.value = Phase.Preparing(80 + (19 * start / original.frames).toInt())
            }
            if (sonic != null) {
                sonic.queueEndOfStream()
                while (!sonic.isEnded) drain()
                sonic.reset()
            }
        }
    }

    private fun computePeaks(): FloatArray {
        val voice = voice ?: return FloatArray(0)
        val from = startMs
        val span = (endMs - from).coerceAtLeast(1)
        val out = FloatArray(PEAK_BINS)
        val rate = voice.rate
        for (bin in 0 until PEAK_BINS) {
            val binStart = from + span * bin / PEAK_BINS
            val binEnd = from + span * (bin + 1) / PEAK_BINS
            val first = (binStart - take.songStartMs) * rate / 1000
            val last = (binEnd - take.songStartMs) * rate / 1000
            if (last <= 0 || first >= voice.frames) continue
            var peak = 0f
            // 每段最多看 2000 个点，够画
            val step = ((last - first) / 2000).coerceAtLeast(1)
            var frame = first.coerceAtLeast(0)
            while (frame < last.coerceAtMost(voice.frames)) {
                peak = maxOf(peak, kotlin.math.abs(voice.sample(frame, 0)))
                frame += step
            }
            out[bin] = peak
        }
        val max = out.maxOrNull()?.takeIf { it > 0f } ?: return out
        for (i in out.indices) out[i] = out[i] / max
        return out
    }

    // ---------- 合成 ----------

    private class MixState(rate: Int) {
        val reverb = Reverb(rate)
        var preset: ReverbPreset? = null
    }

    /** 从歌曲第 [from] 帧起合 [count] 帧，交错写进 [out]。 */
    private fun mix(from: Long, count: Int, out: ShortArray, state: MixState) {
        val music = music ?: return
        val voice = voice
        val params = take
        if (state.preset != params.reverb) {
            state.preset = params.reverb
            state.reverb.setPreset(params.reverb)
        }
        val rate = music.rate
        for (i in 0 until count) {
            val frame = from + i
            val ml = music.sample(frame, 0)
            val mr = music.sample(frame, 1)
            var v = 0f
            if (voice != null) {
                val seconds = (frame * 1000.0 / rate - params.songStartMs - params.nudgeMs) / 1000.0
                v = voice.interpolate(seconds, 0)
            }
            v = state.reverb.process(v) * params.voiceGain
            out[i * 2] = toPcm16(ml * params.musicGain + v)
            out[i * 2 + 1] = toPcm16(mr * params.musicGain + v)
        }
    }

    fun play() {
        val music = music ?: return
        if (previewThread != null) return
        stopRequested = false
        val rate = music.rate
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT)
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(min, rate / 5 * 4))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        }.getOrNull() ?: return
        mutablePlaying.value = true
        previewThread = Thread({
            val state = MixState(rate)
            val block = 2048
            val out = ShortArray(block * 2)
            var frame = mutablePosition.value * rate / 1000
            val end = endMs * rate / 1000
            track.play()
            try {
                while (!stopRequested) {
                    val seek = seekRequest
                    if (seek >= 0) {
                        seekRequest = -1
                        frame = seek * rate / 1000
                        state.reverb.reset()
                    }
                    if (frame >= end) {
                        mutablePosition.value = startMs
                        break
                    }
                    val count = minOf(block.toLong(), end - frame).toInt()
                    mix(frame, count, out, state)
                    track.write(out, 0, count * 2)
                    frame += count
                    mutablePosition.value = frame * 1000 / rate
                }
            } finally {
                runCatching { track.pause() }
                runCatching { track.flush() }
                track.release()
                mutablePlaying.value = false
                previewThread = null
            }
        }, "karaoke-preview").apply { start() }
    }

    fun pause() {
        stopRequested = true
        previewThread?.join(500)
    }

    fun seekTo(ms: Long) {
        val target = ms.coerceIn(startMs, endMs)
        if (previewThread != null) seekRequest = target else mutablePosition.value = target
    }

    /**
     * 离线合成 M4A（立体声 256kbps），复制到 Music/myMusic/K 歌/，返回文件名。
     * Android 9 及以下写公共目录，调用方先申请存储权限。
     */
    suspend fun export(progress: (Int) -> Unit): String = withContext(Dispatchers.IO) {
        val music = music ?: error("还没准备好")
        val rate = music.rate
        val temp = File(work, "export.m4a")
        temp.delete()
        val writer = AacWriter(temp, rate, 2, EXPORT_BITRATE)
        val state = MixState(rate)
        val block = 4096
        val out = ShortArray(block * 2)
        val from = startMs * rate / 1000
        val end = endMs * rate / 1000
        try {
            var frame = from
            while (frame < end) {
                ensureActive()
                val count = minOf(block.toLong(), end - frame).toInt()
                mix(frame, count, out, state)
                writer.write(out, count * 2)
                frame += count
                progress((100 * (frame - from) / (end - from).coerceAtLeast(1)).toInt())
            }
            writer.finish()
        } catch (error: Throwable) {
            writer.abort()
            temp.delete()
            throw error
        }
        val date = SimpleDateFormat("yyyyMMdd-HHmm", Locale.ROOT).format(Date(take.createdAt))
        val name = listOf(take.song.name, take.song.artist, date)
            .filter { it.isNotBlank() }
            .joinToString(" - ")
            .replace(Regex("""[\\/:*?"<>|]"""), "_") + ".m4a"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) saveModern(temp, name) else saveLegacy(temp, name)
        } finally {
            temp.delete()
        }
        name
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveModern(file: File, name: String) {
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, name)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/$FOLDER")
            put(MediaStore.Audio.Media.TITLE, name.removeSuffix(".m4a"))
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("无法写入 Music/$FOLDER")
        try {
            resolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output, 256 * 1024) } }
                ?: error("无法写入 Music/$FOLDER")
        } catch (error: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
    }

    private fun saveLegacy(file: File, name: String) {
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), FOLDER).apply { mkdirs() }
        val target = File(dir, name)
        file.copyTo(target, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(target.path), arrayOf("audio/mp4"), null)
    }

    override fun close() {
        pause()
        music?.close()
        voice?.close()
        music = null
        voice = null
    }

    /** 内存映射的 16 位交错 PCM。 */
    private class Pcm(private val channel: FileChannel, private val samples: ShortBuffer, val rate: Int, val channels: Int) : Closeable {
        val frames: Long = samples.limit().toLong() / channels

        fun sample(frame: Long, ch: Int): Float {
            if (frame < 0 || frame >= frames) return 0f
            return samples.get((frame * channels + ch).toInt()) / 32768f
        }

        fun interpolate(seconds: Double, ch: Int): Float {
            val position = seconds * rate
            if (position < 0) return 0f
            val index = position.toLong()
            val fraction = (position - index).toFloat()
            val a = sample(index, ch)
            val b = sample(index + 1, ch)
            return a + (b - a) * fraction
        }

        fun readMono(start: Long, count: Int, out: FloatArray) {
            for (i in 0 until count) out[i] = sample(start + i, 0)
        }

        override fun close() {
            runCatching { channel.close() }
        }

        companion object {
            fun open(file: File, rate: Int, channels: Int = 2): Pcm {
                val channel = RandomAccessFile(file, "r").channel
                val map = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()).order(ByteOrder.LITTLE_ENDIAN)
                return Pcm(channel, map.asShortBuffer(), rate, channels)
            }
        }
    }

    companion object {
        /** Music 下的文件夹。 */
        const val FOLDER = "myMusic/K 歌"
        private const val EDGE_MS = 2_000L
        private const val EXPORT_BITRATE = 256_000
        const val PEAK_BINS = 96

        private fun toPcm16(value: Float): Short = (value * 32767f).toInt().coerceIn(-32768, 32767).toShort()

        private fun kotlin.coroutines.CoroutineContext.isActiveCompat(): Boolean =
            this[kotlinx.coroutines.Job]?.isActive != false
    }
}
