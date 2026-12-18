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
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext
import kotlin.math.abs
import kotlin.math.floor

/** 选伴奏面板里一行没用上的原因。 */
enum class PickFailure {
    /** 对齐不上（编曲、剪辑不一样）：可以直接放这一版。 */
    Mismatch,

    /** 取不到地址或解不出来。 */
    Unplayable,
}

/**
 * 选伴奏面板的状态（[KaraokeSources.picker]）。[mediaId] 为空就是面板没开。
 * [chosen] 是手动选中、正在用的那一版（按歌记住，下次打开还在）；[auto] 是自动查找这首的结果。
 */
data class PickerState(
    val mediaId: String = "",
    val query: String = "",
    val searching: Boolean = false,
    val results: List<Song> = emptyList(),
    /** 正在对齐的那一行。 */
    val busy: String? = null,
    val failed: Map<String, PickFailure> = emptyMap(),
    /** 刚对不上的那一版：弹「换一个 / 直接放这一版」。 */
    val mismatch: Song? = null,
    val chosen: String? = null,
    val auto: SourceState = SourceState.Idle,
    /** 自动查找用的关键词（默认「歌名 伴奏」，可自定义并按歌记住）。 */
    val autoQuery: String = "",
    val autoQueryCustom: Boolean = false,
)

/**
 * 伴奏来源的调度：伴唱开着、换了歌、装好了分离组件时，给当前这首准备人声轨。
 *
 * 顺序：缓存里有就直接用 → 平台伴奏版（设置里优先，找到并对齐才用）→ 本机分离。
 * 都没有就一直用实时消人声。一次只做当前这一首，换歌就取消上一首的活。
 *
 * 平台伴奏版也能自己搜、自己挑（[openPicker]）：手动挑的对齐窗口放宽到 15 秒；对不上时可以
 * 「直接放这一版」——存成立体声的伴奏版轨，处理器按原曲的时间线整段换成它。手动的选择按歌记住。
 */
@UnstableApi
object KaraokeSources {
    // 和下载中那一行（按 MiB 四舍五入）对上
    const val DOWNLOAD_MB = 45

    /** 自动查找最多试几个平台；手动搜索搜全部能搜的。 */
    private const val AUTO_PROVIDERS = 3
    private const val PER_PROVIDER = 10
    private const val SEARCH_TIMEOUT_MS = 20_000L

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableEngine = MutableStateFlow<EngineState>(EngineState.NotInstalled)
    val engine: StateFlow<EngineState> = mutableEngine.asStateFlow()
    private val mutableCache = MutableStateFlow(0L)

    /** 分离好的人声轨占了多少字节（设置页显示）。 */
    val cacheBytes: StateFlow<Long> = mutableCache.asStateFlow()

    private val mutablePicker = MutableStateFlow(PickerState())
    val picker: StateFlow<PickerState> = mutablePicker.asStateFlow()

    /** 播放服务建好的 MediaSource.Factory：解码用同一套缓存和请求头。 */
    @Volatile
    var mediaSourceFactory: MediaSource.Factory? = null

    @Volatile
    private var currentItem: MediaItem? = null

    private var currentSong: () -> Song? = { null }

    /** 这首歌去哪些平台搜伴奏：这首的平台在前，其余是设置里开着搜索的。 */
    private var providers: suspend (Song) -> List<String> = { emptyList() }
    private var search: suspend (provider: String, query: String) -> List<Song> = { _, _ -> emptyList() }
    private var resolver: suspend (Song) -> String? = { null }

    private var installJob: Job? = null
    private var sourceJob: Job? = null
    private var searchJob: Job? = null
    private var pickJob: Job? = null

    /** 自动查找最近一次的结果（只记当前这首），选伴奏面板最上面一行显示它。 */
    @Volatile
    private var lastAuto: Pair<String, SourceState>? = null

    /** 选伴奏面板里解好的原曲（歌、采样率），挑第二个不用再解一遍。 */
    @Volatile
    private var pickOriginal: Pair<String, Int>? = null

    /** 刚对不上的那一版解好的文件（那一版、文件、采样率），「直接放这一版」要用。 */
    @Volatile
    private var pickInstrumental: Triple<String, File, Int>? = null

    fun init(
        context: Context,
        currentSong: () -> Song?,
        providers: suspend (Song) -> List<String>,
        search: suspend (provider: String, query: String) -> List<Song>,
        resolver: suspend (Song) -> String?,
    ) {
        appContext = context.applicationContext
        this.currentSong = currentSong
        this.providers = providers
        this.search = search
        this.resolver = resolver
        scope.launch {
            mutableEngine.value = SeparationEngine.installedBytes(appContext)?.let { EngineState.Installed(it) }
                ?: EngineState.NotInstalled
            mutableCache.value = StemCache.totalBytes(appContext)
        }
        Karaoke.onMediaChanged = { mediaId ->
            if (mutablePicker.value.mediaId.isNotEmpty() && mutablePicker.value.mediaId != mediaId) closePicker()
            if (Karaoke.state.value.enabled) prepare(mediaId) else sourceJob?.cancel()
        }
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

    // ---------- 选伴奏 ----------

    /** 打开选伴奏面板：关键词预填「歌名 伴奏」并马上搜。 */
    fun openPicker(song: Song) {
        if (!::appContext.isInitialized) return
        val mediaId = song.key
        if (mediaId != Karaoke.state.value.mediaId) return
        closePicker()
        val auto = lastAuto?.takeIf { it.first == mediaId }?.second
        mutablePicker.value = PickerState(
            mediaId = mediaId,
            auto = auto ?: SourceState.Idle,
            autoQuery = autoQuery(song),
            autoQueryCustom = KaraokePrefs.autoQuery(mediaId).isNotBlank(),
        )
        scope.launch {
            val chosen = StemCache.pickedKey(appContext, mediaId)
            mutablePicker.update { state ->
                if (state.mediaId != mediaId) return@update state
                // 自动找到的版本从缓存里直接用了、这次没跑过自动查找：也算自动找到
                val fromCache = auto == null && chosen == null && Karaoke.state.value.instrumental.state == SourceState.Ready
                state.copy(chosen = chosen, auto = if (fromCache) SourceState.Ready else state.auto)
            }
        }
        searchPicker(autoQuery(song))
    }

    fun defaultQuery(song: Song): String = "${song.name} 伴奏"

    /** 自动查找实际用的关键词：用户按歌改过就用改过的。 */
    fun autoQuery(song: Song): String = KaraokePrefs.autoQuery(song.key).ifBlank { defaultQuery(song) }

    /** 保存自定义的自动查找关键词（空串或默认关键词都算恢复默认），并马上按新词重新自动查找。 */
    fun saveAutoQuery(song: Song, query: String) {
        if (!::appContext.isInitialized) return
        val keyword = query.trim()
        val default = defaultQuery(song)
        val custom = keyword.isNotEmpty() && keyword != default
        KaraokePrefs.setAutoQuery(song.key, if (custom) keyword else "")
        mutablePicker.update {
            if (it.mediaId == song.key) {
                it.copy(autoQuery = if (custom) keyword else default, autoQueryCustom = custom)
            } else {
                it
            }
        }
        useAuto()
    }

    fun searchPicker(query: String) {
        val opened = mutablePicker.value
        if (opened.mediaId.isEmpty()) return
        val song = currentSong()?.takeIf { it.key == opened.mediaId } ?: return
        searchJob?.cancel()
        val keyword = query.trim()
        mutablePicker.update { it.copy(query = query, searching = keyword.isNotEmpty(), results = emptyList()) }
        if (keyword.isEmpty()) return
        searchJob = scope.launch {
            try {
                searchAll(song, keyword, Int.MAX_VALUE) { merged ->
                    val ranked = rank(song, merged)
                    mutablePicker.update { if (it.mediaId == song.key && it.query == query) it.copy(results = ranked) else it }
                }
            } finally {
                mutablePicker.update { if (it.mediaId == song.key && it.query == query) it.copy(searching = false) else it }
            }
        }
    }

    /** 点一行：取地址、解码、和原曲对齐（偏移放宽到 15 秒）。点别的行时前一个取消。 */
    fun pick(candidate: Song) {
        val opened = mutablePicker.value
        val mediaId = opened.mediaId
        if (mediaId.isEmpty() || opened.chosen == candidate.key) return
        val song = currentSong()?.takeIf { it.key == mediaId } ?: return
        pickJob?.cancel()
        mutablePicker.update { it.copy(busy = candidate.key, failed = it.failed - candidate.key, mismatch = null) }
        pickJob = scope.launch {
            try {
                val failure = alignManual(mediaId, song, candidate)
                mutablePicker.update { state ->
                    if (state.mediaId != mediaId) return@update state
                    when (failure) {
                        null -> state.copy(chosen = candidate.key, failed = state.failed - candidate.key)
                        PickFailure.Mismatch -> state.copy(failed = state.failed + (candidate.key to failure), mismatch = candidate)
                        PickFailure.Unplayable -> state.copy(failed = state.failed + (candidate.key to failure))
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "手动选伴奏失败：${error.message}")
                mutablePicker.update {
                    if (it.mediaId == mediaId) it.copy(failed = it.failed + (candidate.key to PickFailure.Unplayable)) else it
                }
            } finally {
                mutablePicker.update { if (it.busy == candidate.key) it.copy(busy = null) else it }
            }
        }
    }

    /** 对不上的对话框选「换一个」。 */
    fun dismissMismatch() {
        mutablePicker.update { it.copy(mismatch = null) }
        dropPickInstrumental()
    }

    /** 对不上的对话框选「直接放这一版」：存成立体声伴奏版轨，处理器整段换成它。 */
    fun playDirect() {
        val opened = mutablePicker.value
        val candidate = opened.mismatch ?: return
        val mediaId = opened.mediaId
        val decoded = pickInstrumental?.takeIf { it.first == candidate.key } ?: return
        // 文件归这次写入：对话框随后的关闭回调（换一个）不能把它删掉
        pickInstrumental = null
        val song = currentSong()?.takeIf { it.key == mediaId }
        pickJob?.cancel()
        mutablePicker.update { it.copy(mismatch = null, busy = candidate.key) }
        pickJob = scope.launch {
            try {
                val track = StemCache.writeDirect(appContext, mediaId, decoded.second, decoded.third, song, candidate.key)
                    ?: error("写伴奏版失败")
                mutableCache.value = StemCache.totalBytes(appContext)
                Karaoke.attachStem(track, AccompanimentSource.Instrumental)
                mutablePicker.update {
                    if (it.mediaId == mediaId) it.copy(chosen = candidate.key, failed = it.failed - candidate.key) else it
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "直接放伴奏版失败：${error.message}")
            } finally {
                mutablePicker.update { if (it.busy == candidate.key) it.copy(busy = null) else it }
                decoded.second.delete()
            }
        }
    }

    /** 「自动查找」：清掉这首的手动选择，按自动规则重新找（原来的「重新查找」）。 */
    fun useAuto() {
        val mediaId = mutablePicker.value.mediaId.ifEmpty { Karaoke.state.value.mediaId }
        if (mediaId.isEmpty() || !::appContext.isInitialized) return
        pickJob?.cancel()
        mutablePicker.update { it.copy(chosen = null, busy = null, mismatch = null) }
        sourceJob?.cancel()
        scope.launch {
            if (Karaoke.state.value.active == AccompanimentSource.Instrumental && Karaoke.currentStem?.mediaId == mediaId) {
                Karaoke.attachStem(null, AccompanimentSource.Instrumental)
            }
            StemCache.deleteInstrumental(appContext, mediaId)
            mutableCache.value = StemCache.totalBytes(appContext)
            prepare(mediaId, instrumental = true)
        }
    }

    fun closePicker() {
        searchJob?.cancel()
        pickJob?.cancel()
        mutablePicker.value = PickerState()
        pickOriginal = null
        dropPickInstrumental()
        if (::appContext.isInitialized) File(appContext.cacheDir, "karaoke/pick-original.pcm").delete()
    }

    private fun dropPickInstrumental() {
        pickInstrumental?.second?.delete()
        pickInstrumental = null
    }

    /** 手动挑的一版：成了返回 null 并已经换上；不成返回原因。 */
    private suspend fun alignManual(mediaId: String, song: Song, candidate: Song): PickFailure? {
        val factory = mediaSourceFactory ?: return PickFailure.Unplayable
        val work = File(appContext.cacheDir, "karaoke").apply { mkdirs() }
        val originalFile = File(work, "pick-original.pcm")
        val rate = pickOriginal?.takeIf { it.first == mediaId && originalFile.isFile }?.second
            ?: decodeOriginal(mediaId, song, originalFile) {}?.sampleRate?.also { pickOriginal = mediaId to it }
            ?: return PickFailure.Unplayable
        coroutineContext.ensureActive()
        dropPickInstrumental()
        val file = decodeInstrumental(factory, candidate, work, "pick-instrumental.pcm", rate) ?: return PickFailure.Unplayable
        val context = coroutineContext
        PcmFile(originalFile, rate).use { original ->
            PcmFile(file, rate).use { instrumental ->
                val result = InstrumentalAlign.align(original, instrumental, InstrumentalAlign.MANUAL_OFFSET_SECONDS) { !context.isActive }
                coroutineContext.ensureActive()
                if (result == null) {
                    pickInstrumental = Triple(candidate.key, file, rate)
                    return PickFailure.Mismatch
                }
                AppLog.i("Karaoke", "手动选的伴奏版对上：偏移 ${result.offset} 增益 ${result.gain} 相关 ${result.correlation}")
                val track = writeInstrumentalStem(mediaId, song, original, instrumental, result, pick = candidate.key)
                    ?: return PickFailure.Unplayable
                StemCache.deleteDirect(appContext, mediaId)
                Karaoke.attachStem(track, AccompanimentSource.Instrumental)
            }
        }
        file.delete()
        return null
    }

    // ---------- 自动 ----------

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
                    noteAuto(mediaId, SourceState.Failed)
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
        if (currentItem?.mediaId != mediaId || mediaSourceFactory == null) return
        val song = currentSong()
        val work = File(appContext.cacheDir, "karaoke").apply { mkdirs() }
        val originalFile = File(work, "original.pcm")
        if (trySeparate) Karaoke.updateSource(AccompanimentSource.Stem, SourceStatus(SourceState.Working), mediaId)
        if (tryInstrumental) {
            Karaoke.updateSource(AccompanimentSource.Instrumental, SourceStatus(SourceState.Working), mediaId)
            noteAuto(mediaId, SourceState.Working)
        }
        try {
            val decoded = decodeOriginal(mediaId, song, originalFile) { fraction ->
                if (trySeparate) {
                    Karaoke.updateSource(
                        AccompanimentSource.Stem,
                        SourceStatus(SourceState.Working, (fraction * DECODE_SHARE).toInt()),
                        mediaId,
                    )
                }
            } ?: return
            coroutineContext.ensureActive()
            PcmFile(decoded.file, decoded.sampleRate).use { original ->
                if (tryInstrumental && song != null && fromInstrumental(mediaId, song, original, work)) return
                if (tryInstrumental) {
                    if (Karaoke.state.value.instrumental.state == SourceState.Working) {
                        Karaoke.updateSource(AccompanimentSource.Instrumental, SourceStatus(SourceState.Unavailable), mediaId)
                    }
                    if (lastAuto?.let { it.first == mediaId && it.second == SourceState.Working } == true) {
                        noteAuto(mediaId, SourceState.Unavailable)
                    }
                }
                if (trySeparate) separate(mediaId, song, original)
            }
        } finally {
            originalFile.delete()
            File(work, "instrumental.pcm").delete()
        }
    }

    /**
     * 解当前这首原曲。会话里这一项刚换上时地址可能还空着（播放器解析完才补上），
     * 拿空地址去解只会打开 ""：自己取一次。
     */
    private suspend fun decodeOriginal(mediaId: String, song: Song?, file: File, progress: (Float) -> Unit): PcmCapture.Result? {
        val playing = currentItem?.takeIf { it.mediaId == mediaId } ?: return null
        val factory = mediaSourceFactory ?: return null
        val item = if (playing.localConfiguration?.uri?.toString().isNullOrBlank()) {
            val url = song?.takeIf { it.key == mediaId }?.let { runCatching { resolver(it) }.getOrNull() }
                ?: error("取不到原曲的播放地址")
            playing.buildUpon().setUri(url).build()
        } else {
            playing
        }
        return PcmCapture(appContext, factory).decode(item, file, progress)
    }

    /** 取地址、解成 PCM；采样率和原曲不一样就重采样过去。失败返回 null。 */
    private suspend fun decodeInstrumental(factory: MediaSource.Factory, candidate: Song, work: File, name: String, rate: Int): File? {
        val url = runCatching { resolver(candidate) }.getOrNull() ?: return null
        val raw = File(work, "$name.raw")
        val target = File(work, name)
        try {
            val decoded = try {
                PcmCapture(appContext, factory).decode(
                    MediaItem.Builder().setUri(url).setMediaId("karaoke-instrumental").build(),
                    raw,
                ) {}
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "伴奏版解不出来《${candidate.name}》：${error.message}")
                return null
            }
            target.delete()
            if (decoded.sampleRate == rate) {
                if (!raw.renameTo(target)) return null
            } else {
                val context = coroutineContext
                PcmFile(raw, decoded.sampleRate).use { it.resampleTo(rate, target) { !context.isActive } }
                coroutineContext.ensureActive()
            }
            return target
        } finally {
            raw.delete()
        }
    }

    private fun noteAuto(mediaId: String, state: SourceState) {
        lastAuto = mediaId to state
        mutablePicker.update { if (it.mediaId == mediaId) it.copy(auto = state) else it }
    }

    /** 自动认得出的伴奏版：同名、同歌手、明确是伴奏版、时长差 ≤ 2 秒。 */
    private fun autoMatch(song: Song, target: com.github.mytv.music.aggregate.NormalizedTrack, candidate: Song): Boolean {
        val normalized = TrackNormalizer.normalize(candidate)
        return normalized.version == VersionKind.Instrumental &&
            normalized.titleKey == target.titleKey &&
            (normalized.primaryArtistKey == target.primaryArtistKey || normalized.artistKeys.any { it in target.artistKeys }) &&
            (song.duration <= 0 || candidate.duration <= 0 || abs(candidate.duration - song.duration) <= 2)
    }

    /** 自动认得出的在前，其余按和原曲的时长差排（时长未知的放最后）。 */
    internal fun rank(song: Song, results: List<Song>): List<Song> {
        val target = TrackNormalizer.normalize(song)
        return results.sortedWith(
            compareBy<Song>({ !autoMatch(song, target, it) }, { candidate ->
                if (song.duration <= 0 || candidate.duration <= 0) Int.MAX_VALUE else abs(candidate.duration - song.duration)
            }),
        )
    }

    /** 当前平台在前、并行搜，每个平台前 10 条；每有一个平台回来就把合并后的结果交给 [onUpdate]。 */
    private suspend fun searchAll(song: Song, query: String, providerLimit: Int, onUpdate: (List<Song>) -> Unit = {}): List<Song> {
        val ids = runCatching { providers(song) }.getOrDefault(emptyList()).take(providerLimit)
        val batches = arrayOfNulls<List<Song>>(ids.size)
        fun merged(): List<Song> = synchronized(batches) { batches.filterNotNull().flatten() }
            .filter { it.key != song.key }
            .distinctBy { it.key }
        coroutineScope {
            ids.forEachIndexed { index, provider ->
                launch {
                    val batch = withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                        try {
                            search(provider, query)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            emptyList()
                        }
                    }.orEmpty().take(PER_PROVIDER)
                    synchronized(batches) { batches[index] = batch }
                    onUpdate(merged())
                }
            }
        }
        return merged()
    }

    /** 找同名伴奏版、对齐、换算成人声轨。 */
    private suspend fun fromInstrumental(mediaId: String, song: Song, original: PcmFile, work: File): Boolean {
        val target = TrackNormalizer.normalize(song)
        val candidates = searchAll(song, autoQuery(song), AUTO_PROVIDERS)
            .filter { autoMatch(song, target, it) }
            .take(3)
        if (candidates.isEmpty()) return false
        val factory = mediaSourceFactory ?: return false
        val context = coroutineContext
        for (candidate in candidates) {
            coroutineContext.ensureActive()
            val file = decodeInstrumental(factory, candidate, work, "instrumental.pcm", original.sampleRate) ?: continue
            val aligned = PcmFile(file, original.sampleRate).use { instrumental ->
                val result = InstrumentalAlign.align(original, instrumental) { !context.isActive } ?: return@use false
                // 用户在面板里手动选过就不拿自动的盖掉
                if (StemCache.pickedKey(appContext, mediaId) != null) return@use true
                AppLog.i("Karaoke", "伴奏版对上：偏移 ${result.offset} 增益 ${result.gain} 相关 ${result.correlation}")
                val track = writeInstrumentalStem(mediaId, song, original, instrumental, result, pick = null)
                Karaoke.attachStem(track, AccompanimentSource.Instrumental)
                noteAuto(mediaId, SourceState.Ready)
                true
            }
            if (aligned) return true
        }
        Karaoke.updateSource(AccompanimentSource.Instrumental, SourceStatus(SourceState.Failed), mediaId)
        noteAuto(mediaId, SourceState.Failed)
        return false
    }

    /** 人声轨 = 原曲 − 增益 × 对齐后的伴奏版，写进缓存。[pick] 是手动选的那一版（按歌记住）。 */
    private suspend fun writeInstrumentalStem(
        mediaId: String,
        song: Song,
        original: PcmFile,
        instrumental: PcmFile,
        result: InstrumentalAlign.Result,
        pick: String?,
    ): StemTrack? {
        val writer = StemCache.writer(appContext, mediaId, AccompanimentSource.Instrumental, song, pick)
        val block = original.sampleRate * 4
        val o = FloatArray(block)
        val p = FloatArray(block)
        val t = FloatArray(block)
        var start = 0L
        try {
            while (start < original.frames) {
                coroutineContext.ensureActive()
                val n = minOf(block.toLong(), original.frames - start).toInt()
                original.readMono(start, n, o, t)
                instrumental.readMono(start - result.offset, n, p, t)
                for (i in 0 until n) o[i] -= result.gain * p[i]
                writer.write(o, n)
                start += n
            }
        } catch (error: Throwable) {
            writer.abort()
            throw error
        }
        val track = writer.finish(original.sampleRate)
        mutableCache.value = StemCache.totalBytes(appContext)
        return track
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

    /** 直接放的伴奏版（立体声）：和 `.inst` 二选一，手动选的那个留下。 */
    private const val DIRECT = "dir"

    private fun meta(file: File) = File(file.path.substringBeforeLast(".vox") + ".txt")

    /** 先直接放的伴奏版，再平台伴奏版换算的人声轨，最后本机分离。 */
    fun open(context: Context, mediaId: String): Pair<StemTrack, AccompanimentSource>? {
        val base = key(mediaId)
        for ((name, kind) in listOf(
            DIRECT to AccompanimentSource.Instrumental,
            suffix(AccompanimentSource.Instrumental) to AccompanimentSource.Instrumental,
            suffix(AccompanimentSource.Stem) to AccompanimentSource.Stem,
        )) {
            val file = File(dir(context), "$base.$name.vox")
            if (!file.exists()) continue
            file.setLastModified(System.currentTimeMillis())
            StemTrack.open(mediaId, file)?.let { return it to kind }
        }
        return null
    }

    fun has(context: Context, mediaId: String): Boolean {
        val base = key(mediaId)
        return listOf("inst", "sep", DIRECT).any { File(dir(context), "$base.$it.vox").exists() }
    }

    /** 这首手动选过的伴奏版（[Song.key]），没手动选过是 null。 */
    fun pickedKey(context: Context, mediaId: String): String? {
        val base = key(mediaId)
        return listOf(DIRECT, "inst").firstNotNullOfOrNull { name ->
            val file = File(dir(context), "$base.$name.vox")
            if (!file.exists()) return@firstNotNullOfOrNull null
            meta(file).takeIf { it.exists() }?.readLines()?.getOrNull(2)?.removePrefix("pick:")?.takeIf { it.isNotBlank() }
        }
    }

    /** 清掉这首的平台伴奏版（自动找的、手动选的、直接放的都算），本机分离的留着。 */
    fun deleteInstrumental(context: Context, mediaId: String) {
        val base = key(mediaId)
        for (name in listOf("inst", DIRECT)) {
            val file = File(dir(context), "$base.$name.vox")
            file.delete()
            meta(file).delete()
        }
    }

    fun deleteDirect(context: Context, mediaId: String) {
        val file = File(dir(context), "${key(mediaId)}.$DIRECT.vox")
        file.delete()
        meta(file).delete()
    }

    /** [pick] 是手动选的那一版，记进旁边的 `.txt` 第三行。 */
    fun writer(context: Context, mediaId: String, kind: AccompanimentSource, song: Song?, pick: String? = null): Writer =
        Writer(context, mediaId, File(dir(context), "${key(mediaId)}.${suffix(kind)}.vox"), song, pick)

    /**
     * 直接放的伴奏版：把解好的 16 位立体声 PCM 原样包上文件头存进缓存（替掉这首的 `.inst`），
     * 返回能直接挂上的轨道。
     */
    fun writeDirect(context: Context, mediaId: String, pcm: File, sampleRate: Int, song: Song?, pick: String): StemTrack? {
        val target = File(dir(context), "${key(mediaId)}.$DIRECT.vox")
        val temp = File(target.path + ".part")
        val frames = (pcm.length() / 4).toInt()
        RandomAccessFile(temp, "rw").use { raf ->
            raf.setLength(0)
            StemTrack.writeHeader(raf, sampleRate, frames, channels = 2)
            raf.seek(StemTrack.HEADER_BYTES.toLong())
            pcm.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    raf.write(buffer, 0, n)
                }
            }
        }
        target.delete()
        if (!temp.renameTo(target)) {
            temp.delete()
            return null
        }
        writeMeta(target, song, pick)
        val inst = File(dir(context), "${key(mediaId)}.inst.vox")
        inst.delete()
        meta(inst).delete()
        evict(context, target)
        return StemTrack.open(mediaId, target)
    }

    private fun writeMeta(target: File, song: Song?, pick: String?) {
        if (song == null && pick == null) return
        val lines = listOf(song?.name.orEmpty(), song?.artist.orEmpty()) + listOfNotNull(pick?.let { "pick:$it" })
        meta(target).writeText(lines.joinToString("\n"))
    }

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
                kind = if (file.name.contains(".sep.")) AccompanimentSource.Stem else AccompanimentSource.Instrumental,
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
        private val pick: String? = null,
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
            meta(target).delete()
            writeMeta(target, song, pick)
            evict(context, target)
            return StemTrack.open(mediaId, target)
        }

        fun abort() {
            runCatching { raf.close() }
            temp.delete()
        }
    }
}
