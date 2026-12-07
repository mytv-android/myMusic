package com.github.mytv.music.playback.karaoke

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import com.github.mytv.music.AppLog
import com.github.mytv.music.aggregate.TrackNormalizer
import com.github.mytv.music.aggregate.VersionKind
import com.github.mytv.music.data.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.floor

/**
 * 伴奏来源的调度：伴唱开着、换了歌、装好了分离组件时，给当前这首准备人声轨。
 *
 * 顺序：缓存里有就直接用 → 平台伴奏版（设置里优先，找到并对齐才用）→ 本机分离。
 * 都没有就一直用实时消人声。一次只做当前这一首，换歌就取消上一首的活。
 */
@UnstableApi
object KaraokeSources {
    // 和下载中那一行（按 MiB 四舍五入）对上
    const val DOWNLOAD_MB = 45

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableEngine = MutableStateFlow<EngineState>(EngineState.NotInstalled)
    val engine: StateFlow<EngineState> = mutableEngine.asStateFlow()
    private val mutableCache = MutableStateFlow(0L)

    /** 分离好的人声轨占了多少字节（设置页显示）。 */
    val cacheBytes: StateFlow<Long> = mutableCache.asStateFlow()

    /** 播放服务建好的 MediaSource.Factory：解码用同一套缓存和请求头。 */
    @Volatile
    var mediaSourceFactory: MediaSource.Factory? = null

    @Volatile
    private var currentItem: MediaItem? = null

    private var currentSong: () -> Song? = { null }
    private var searcher: suspend (Song) -> List<Song> = { emptyList() }
    private var resolver: suspend (Song) -> String? = { null }

    private var installJob: Job? = null
    private var sourceJob: Job? = null

    fun init(
        context: Context,
        currentSong: () -> Song?,
        searcher: suspend (Song) -> List<Song>,
        resolver: suspend (Song) -> String?,
    ) {
        appContext = context.applicationContext
        this.currentSong = currentSong
        this.searcher = searcher
        this.resolver = resolver
        scope.launch {
            mutableEngine.value = SeparationEngine.installedBytes(appContext)?.let { EngineState.Installed(it) }
                ?: EngineState.NotInstalled
            mutableCache.value = StemCache.totalBytes(appContext)
        }
        Karaoke.onMediaChanged = { mediaId -> if (Karaoke.state.value.enabled) prepare(mediaId) else sourceJob?.cancel() }
        scope.launch {
            Karaoke.state.map { it.enabled }.distinctUntilChanged().collect { on ->
                if (on) prepare(Karaoke.state.value.mediaId)
            }
        }
    }

    /** 播放服务：会话播放器当前这一项（在 [Karaoke.onCurrentMedia] 之前调）。 */
    fun onCurrentItem(item: MediaItem?) {
        currentItem = item
    }

    fun installEngine() {
        if (installJob?.isActive == true) return
        installJob = scope.launch {
            mutableEngine.value = EngineState.Downloading(0, SeparationEngine.estimatedBytes)
            var last = 0L
            try {
                SeparationEngine.install(
                    appContext,
                    progress = { done, total ->
                        if (done - last > 256 * 1024 || done == total) {
                            last = done
                            mutableEngine.value = EngineState.Downloading(done, total)
                        }
                    },
                    cancelled = { !isActive },
                )
                mutableEngine.value = SeparationEngine.installedBytes(appContext)?.let { EngineState.Installed(it) }
                    ?: EngineState.Failed("文件不完整")
                if (Karaoke.state.value.enabled) prepare(Karaoke.state.value.mediaId)
            } catch (error: InterruptedException) {
                mutableEngine.value = EngineState.NotInstalled
            } catch (error: CancellationException) {
                mutableEngine.value = EngineState.NotInstalled
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "分离组件下载失败：${error.message}")
                mutableEngine.value = EngineState.Failed(error.message ?: "下载失败")
            }
        }
    }

    fun cancelInstall() {
        installJob?.cancel()
        mutableEngine.value = EngineState.NotInstalled
    }

    fun deleteEngine() {
        installJob?.cancel()
        sourceJob?.cancel()
        scope.launch {
            SeparationEngine.delete(appContext)
            mutableEngine.value = EngineState.NotInstalled
        }
    }

    fun separateCurrent(force: Boolean) {
        prepare(Karaoke.state.value.mediaId, separate = true, force = force)
    }

    fun findInstrumental(force: Boolean) {
        prepare(Karaoke.state.value.mediaId, instrumental = true, force = force)
    }

    fun clearCache() {
        scope.launch {
            StemCache.clear(appContext)
            mutableCache.value = 0
        }
    }

    fun cachedEntries(): List<StemCache.Entry> = StemCache.entries(appContext)

    /** 录音合成要重新取原曲：和找伴奏版用同一个取地址的办法。 */
    internal suspend fun resolveUrl(song: Song): String? = runCatching { resolver(song) }.getOrNull()

    fun deleteCached(entry: StemCache.Entry) {
        scope.launch {
            StemCache.delete(entry)
            mutableCache.value = StemCache.totalBytes(appContext)
        }
    }

    private fun prepare(mediaId: String, separate: Boolean = false, instrumental: Boolean = false, force: Boolean = false) {
        if (mediaId.isEmpty() || !::appContext.isInitialized) return
        sourceJob?.cancel()
        sourceJob = scope.launch {
            try {
                if (!force) {
                    StemCache.open(appContext, mediaId)?.let { (track, kind) ->
                        Karaoke.attachStem(track, kind)
                        if (!separate && !instrumental) return@launch
                        if (separate && kind == AccompanimentSource.Stem) return@launch
                        if (instrumental && kind == AccompanimentSource.Instrumental) return@launch
                    }
                }
                run(mediaId, separate, instrumental)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "准备人声轨失败：${error.message}")
                if (Karaoke.state.value.stem.state == SourceState.Working) {
                    Karaoke.updateSource(AccompanimentSource.Stem, SourceStatus(SourceState.Failed), mediaId)
                }
                if (Karaoke.state.value.instrumental.state == SourceState.Working) {
                    Karaoke.updateSource(AccompanimentSource.Instrumental, SourceStatus(SourceState.Failed), mediaId)
                }
            }
        }
    }

    private suspend fun run(mediaId: String, separate: Boolean, instrumental: Boolean) {
        val prefs = KaraokePrefs.state.value
        val engineReady = engine.value is EngineState.Installed
        val tryInstrumental = instrumental || (!separate && prefs.preferInstrumental)
        val trySeparate = engineReady && !instrumental
        if (!tryInstrumental && !trySeparate) return
        val playing = currentItem?.takeIf { it.mediaId == mediaId } ?: return
        val factory = mediaSourceFactory ?: return
        val song = currentSong()
        val work = File(appContext.cacheDir, "karaoke").apply { mkdirs() }
        val originalFile = File(work, "original.pcm")
        if (trySeparate) Karaoke.updateSource(AccompanimentSource.Stem, SourceStatus(SourceState.Working), mediaId)
        if (tryInstrumental) Karaoke.updateSource(AccompanimentSource.Instrumental, SourceStatus(SourceState.Working), mediaId)
        try {
            // 会话里这一项刚换上时地址可能还空着（播放器解析完才补上），拿空地址去解只会打开 ""：自己取一次
            val item = if (playing.localConfiguration?.uri?.toString().isNullOrBlank()) {
                val url = song?.takeIf { it.key == mediaId }?.let { runCatching { resolver(it) }.getOrNull() }
                    ?: error("取不到原曲的播放地址")
                playing.buildUpon().setUri(url).build()
            } else {
                playing
            }
            val decoded = PcmCapture(appContext, factory).decode(item, originalFile) { fraction ->
                if (trySeparate) {
                    Karaoke.updateSource(
                        AccompanimentSource.Stem,
                        SourceStatus(SourceState.Working, (fraction * DECODE_SHARE).toInt()),
                        mediaId,
                    )
                }
            }
            coroutineContext.ensureActive()
            PcmFile(decoded.file, decoded.sampleRate).use { original ->
                if (tryInstrumental && song != null && fromInstrumental(mediaId, song, original, work)) return
                if (tryInstrumental) {
                    if (Karaoke.state.value.instrumental.state == SourceState.Working) {
                        Karaoke.updateSource(AccompanimentSource.Instrumental, SourceStatus(SourceState.Unavailable), mediaId)
                    }
                }
                if (trySeparate) separate(mediaId, song, original)
            }
        } finally {
            originalFile.delete()
            File(work, "instrumental.pcm").delete()
        }
    }

    /** 找同名伴奏版、对齐、换算成人声轨。 */
    private suspend fun fromInstrumental(mediaId: String, song: Song, original: PcmFile, work: File): Boolean {
        val target = TrackNormalizer.normalize(song)
        val candidates = runCatching { searcher(song) }.getOrDefault(emptyList())
            .filter { candidate ->
                val normalized = TrackNormalizer.normalize(candidate)
                normalized.version == VersionKind.Instrumental &&
                    normalized.titleKey == target.titleKey &&
                    (normalized.primaryArtistKey == target.primaryArtistKey ||
                        normalized.artistKeys.any { it in target.artistKeys }) &&
                    (song.duration <= 0 || candidate.duration <= 0 || abs(candidate.duration - song.duration) <= 2)
            }
            .take(3)
        if (candidates.isEmpty()) return false
        val factory = mediaSourceFactory ?: return false
        var aligned = false
        for (candidate in candidates) {
            coroutineContext.ensureActive()
            val url = runCatching { resolver(candidate) }.getOrNull() ?: continue
            val file = File(work, "instrumental.pcm")
            val decoded = runCatching {
                PcmCapture(appContext, factory).decode(
                    MediaItem.Builder().setUri(url).setMediaId("karaoke-instrumental").build(),
                    file,
                ) {}
            }.getOrNull() ?: continue
            if (decoded.sampleRate != original.sampleRate) continue
            PcmFile(decoded.file, decoded.sampleRate).use { instrumental ->
                val result = InstrumentalAlign.align(original, instrumental) { !scope.isActive }
                if (result != null) {
                    AppLog.i("Karaoke", "伴奏版对上：偏移 ${result.offset} 增益 ${result.gain} 相关 ${result.correlation}")
                    val writer = StemCache.writer(appContext, mediaId, AccompanimentSource.Instrumental, song)
                    val block = original.sampleRate * 4
                    val o = FloatArray(block)
                    val p = FloatArray(block)
                    val t = FloatArray(block)
                    var start = 0L
                    while (start < original.frames) {
                        coroutineContext.ensureActive()
                        val n = minOf(block.toLong(), original.frames - start).toInt()
                        original.readMono(start, n, o, t)
                        instrumental.readMono(start - result.offset, n, p, t)
                        for (i in 0 until n) o[i] -= result.gain * p[i]
                        writer.write(o, n)
                        start += n
                    }
                    val track = writer.finish(original.sampleRate)
                    mutableCache.value = StemCache.totalBytes(appContext)
                    Karaoke.attachStem(track, AccompanimentSource.Instrumental)
                    aligned = true
                }
            }
            if (aligned) return true
        }
        Karaoke.updateSource(AccompanimentSource.Instrumental, SourceStatus(SourceState.Failed), mediaId)
        return false
    }

    /** 本机分离：Spleeter 两个模型一段段跑，单声道人声写进缓存。 */
    private suspend fun separate(mediaId: String, song: Song?, original: PcmFile) {
        val dsp = SeparationEngine.open(appContext)
        val rate = original.sampleRate
        val ratio = rate.toDouble() / SpleeterDsp.SAMPLE_RATE
        val total = (original.frames / ratio).toLong()
        val writer = StemCache.writer(appContext, mediaId, AccompanimentSource.Stem, song)
        var srcL = FloatArray(0)
        var srcR = FloatArray(0)
        val context = coroutineContext
        val ok = dsp.separate(
            totalSamples = total,
            reader = { start, count, left, right ->
                if (rate == SpleeterDsp.SAMPLE_RATE) {
                    original.readStereo(start, count, left, right)
                } else {
                    // 线性插值重采样到 44.1kHz
                    val from = floor(start * ratio).toLong()
                    val need = (count * ratio).toInt() + 3
                    if (srcL.size < need) {
                        srcL = FloatArray(need)
                        srcR = FloatArray(need)
                    }
                    original.readStereo(from, need, srcL, srcR)
                    for (i in 0 until count) {
                        val position = (start + i) * ratio - from
                        val index = position.toInt().coerceIn(0, need - 2)
                        val fraction = (position - index).toFloat()
                        left[i] = srcL[index] + (srcL[index + 1] - srcL[index]) * fraction
                        right[i] = srcR[index] + (srcR[index + 1] - srcR[index]) * fraction
                    }
                }
            },
            write = { samples, count -> writer.write(samples, count) },
            progress = { done, chunks ->
                val percent = DECODE_SHARE + (100 - DECODE_SHARE) * done / chunks
                Karaoke.updateSource(AccompanimentSource.Stem, SourceStatus(SourceState.Working, percent.coerceAtMost(99)), mediaId)
            },
            cancelled = { !context.isActive },
        )
        if (!ok) {
            writer.abort()
            return
        }
        val track = writer.finish(SpleeterDsp.SAMPLE_RATE)
        mutableCache.value = StemCache.totalBytes(appContext)
        if (Karaoke.currentStem?.mediaId == mediaId && Karaoke.state.value.active == AccompanimentSource.Instrumental) {
            track?.close()
            Karaoke.updateSource(AccompanimentSource.Stem, SourceStatus(SourceState.Ready), mediaId)
            return
        }
        Karaoke.attachStem(track, AccompanimentSource.Stem)
    }

    private const val DECODE_SHARE = 10
}

/**
 * 人声轨缓存：`files/karaoke/stems/<哈希>.<来源>.vox`，旁边一个 `.txt` 记歌名歌手（设置页列表用）。
 * 按最近使用淘汰，总量不超过设置里的上限。
 */
object StemCache {
    data class Entry(val file: File, val title: String, val artist: String, val kind: AccompanimentSource, val bytes: Long)

    private fun dir(context: Context) = File(context.filesDir, "karaoke/stems").apply { mkdirs() }

    private fun key(mediaId: String): String =
        MessageDigest.getInstance("SHA-1").digest(mediaId.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    private fun suffix(kind: AccompanimentSource) = if (kind == AccompanimentSource.Instrumental) "inst" else "sep"

    fun open(context: Context, mediaId: String): Pair<StemTrack, AccompanimentSource>? {
        val base = key(mediaId)
        for (kind in listOf(AccompanimentSource.Instrumental, AccompanimentSource.Stem)) {
            val file = File(dir(context), "$base.${suffix(kind)}.vox")
            if (!file.exists()) continue
            file.setLastModified(System.currentTimeMillis())
            StemTrack.open(mediaId, file)?.let { return it to kind }
        }
        return null
    }

    fun has(context: Context, mediaId: String): Boolean {
        val base = key(mediaId)
        return File(dir(context), "$base.inst.vox").exists() || File(dir(context), "$base.sep.vox").exists()
    }

    fun writer(context: Context, mediaId: String, kind: AccompanimentSource, song: Song?): Writer =
        Writer(context, mediaId, File(dir(context), "${key(mediaId)}.${suffix(kind)}.vox"), song)

    fun totalBytes(context: Context): Long = dir(context).listFiles()?.sumOf { it.length() } ?: 0L

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
    }

    fun delete(entry: Entry) {
        entry.file.delete()
        File(entry.file.path.substringBeforeLast(".vox") + ".txt").delete()
    }

    fun entries(context: Context): List<Entry> = dir(context).listFiles { file -> file.name.endsWith(".vox") }
        ?.sortedByDescending { it.lastModified() }
        ?.map { file ->
            val meta = File(file.path.substringBeforeLast(".vox") + ".txt").takeIf { it.exists() }?.readLines().orEmpty()
            Entry(
                file = file,
                title = meta.getOrNull(0).orEmpty().ifBlank { "未知歌曲" },
                artist = meta.getOrNull(1).orEmpty(),
                kind = if (file.name.contains(".inst.")) AccompanimentSource.Instrumental else AccompanimentSource.Stem,
                bytes = file.length(),
            )
        }
        .orEmpty()

    private fun evict(context: Context, keep: File) {
        val limit = KaraokePrefs.state.value.stemCacheMb * 1024L * 1024L
        val files = dir(context).listFiles { file -> file.name.endsWith(".vox") }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= limit) break
            if (file == keep) continue
            total -= file.length()
            file.delete()
            File(file.path.substringBeforeLast(".vox") + ".txt").delete()
        }
    }

    class Writer internal constructor(
        private val context: Context,
        private val mediaId: String,
        private val target: File,
        private val song: Song?,
    ) {
        private val temp = File(target.path + ".part")
        private val raf = RandomAccessFile(temp, "rw").apply {
            setLength(0)
            seek(StemTrack.HEADER_BYTES.toLong())
        }
        private var bytes = ByteArray(0)
        private var frames = 0

        fun write(samples: FloatArray, count: Int) {
            if (bytes.size < count * 2) bytes = ByteArray(count * 2)
            for (i in 0 until count) {
                val v = (samples[i] * 32767f).toInt().coerceIn(-32768, 32767)
                bytes[i * 2] = v.toByte()
                bytes[i * 2 + 1] = (v shr 8).toByte()
            }
            raf.write(bytes, 0, count * 2)
            frames += count
        }

        fun finish(sampleRate: Int): StemTrack? {
            StemTrack.writeHeader(raf, sampleRate, frames)
            raf.close()
            target.delete()
            if (!temp.renameTo(target)) return null
            song?.let { File(target.path.substringBeforeLast(".vox") + ".txt").writeText("${it.name}\n${it.artist}") }
            evict(context, target)
            return StemTrack.open(mediaId, target)
        }

        fun abort() {
            runCatching { raf.close() }
            temp.delete()
        }
    }
}
