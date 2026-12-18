package com.github.mytv.music.playback.karaoke

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.MediaSource
import com.github.mytv.music.AppLog
import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.NormalizedTrack
import com.github.mytv.music.aggregate.TrackNormalizer
import com.github.mytv.music.aggregate.VersionKind
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.local.LOCAL_SOURCE
import com.github.mytv.music.data.native.KugouAccompany
import com.github.mytv.music.data.playlist.PlaylistSongHit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

/** 选伴奏面板里一行没用上的原因。 */
enum class PickFailure {
    /** 对齐不上（编曲、剪辑不一样）：可以直接放这一版。 */
    Mismatch,

    /** 取不到地址或解不出来。 */
    Unplayable,
}

/** 选伴奏的两档：全网（和搜索页同一个聚合搜索）、我的歌单（自建、导入 / 绑定的平台歌单、我的收藏、本地音乐）。 */
enum class PickerTab { Net, Mine }

/**
 * 选伴奏面板里的一行。全网的一行是聚合搜索合并好的一首（[track]，几个平台都有就几个 [candidates]，
 * 按平台优先级排，点了先用第一个，取不到换下一个）；我的歌单的一行是一首歌加它所在的歌单名（[lists]）。
 */
data class PickerRow(
    val key: String,
    val title: String,
    val artist: String,
    val cover: String,
    val duration: Int,
    val candidates: List<Song>,
    /** 认得出是伴奏版：排在「伴奏版」下，其余在「其它版本」。 */
    val accompaniment: Boolean,
    val track: CanonicalTrack? = null,
    val lists: List<String> = emptyList(),
) {
    fun has(songKey: String?): Boolean = songKey != null && candidates.any { it.key == songKey }
}

/**
 * 选伴奏面板的状态（[KaraokeSources.picker]）。[mediaId] 为空就是面板没开。
 * [chosen] 是手动选中、正在用的那一版的 [Song.key]（按歌记住，下次打开还在）；[auto] 是自动查找这首的结果。
 */
data class PickerState(
    val mediaId: String = "",
    val query: String = "",
    val tab: PickerTab = PickerTab.Net,
    val searching: Boolean = false,
    val results: List<PickerRow> = emptyList(),
    /** 正在对齐的那一行（[PickerRow.key]）。 */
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
 * 伴奏来源的调度：伴唱开着、换了歌、装好了分离组件时，给当前这首准备伴奏轨。
 *
 * 顺序：缓存里有就直接用 → 平台伴奏版（设置里优先，找到并对齐才用）→ 本机分离。
 * 都没有就一直用实时消人声。一次只做当前这一首，换歌就取消上一首的活。
 *
 * 平台伴奏版的自动查找：① 酷狗伴奏匹配给的官方伴奏（打分伴奏 / 和声伴奏，别的平台的歌先在酷狗找到原曲）
 * → ② 我的歌单和本地音乐（自己收的伴奏最可能就是这一版）→ ③ 全网搜「歌名 伴奏」；
 * ②③ 要求认得出是伴奏版、同名、同歌手、时长差 ≤ 2 秒，都要对齐通过才用。
 *
 * 也能自己搜、自己挑（[openPicker]）：搜索和应用内搜索页同一个引擎；手动挑的对齐窗口放宽到 15 秒；对不上时可以
 * 「直接放这一版」——存成立体声的伴奏版轨，处理器按原曲的时间线整段换成它。手动的选择按歌记住。
 */
@UnstableApi
object KaraokeSources {
    /** 分离组件要下载多少 MB（和下载中那一行按 MiB 四舍五入对上）。 */
    val DOWNLOAD_MB: Int get() = ((SeparationEngine.estimatedBytes + 512 * 1024) / (1024 * 1024)).toInt()

    /** 自动查找 ②③ 最多试几首。 */
    private const val AUTO_TRIES = 3

    /** K 歌页开着时，已点的歌提前准备前几首。 */
    private const val AHEAD_SONGS = 3
    private const val SEARCH_TIMEOUT_MS = 20_000L
    private const val RESOLVE_WAIT_MS = 15_000L

    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutableEngine = MutableStateFlow<EngineState>(EngineState.NotInstalled)
    val engine: StateFlow<EngineState> = mutableEngine.asStateFlow()
    private val mutableCache = MutableStateFlow(0L)

    /** 伴奏缓存占了多少字节（设置页显示）。 */
    val cacheBytes: StateFlow<Long> = mutableCache.asStateFlow()

    private val mutablePendingSeparation = MutableStateFlow<String?>(null)

    /** 点了分离时播放器还没装上这首（刚启动、还没点播放）：记下歌的 key，装上就开始分离。 */
    val pendingSeparation: StateFlow<String?> = mutablePendingSeparation.asStateFlow()

    private val mutablePicker = MutableStateFlow(PickerState())
    val picker: StateFlow<PickerState> = mutablePicker.asStateFlow()

    /** 播放服务建好的 MediaSource.Factory：解码用同一套缓存和请求头。 */
    @Volatile
    var mediaSourceFactory: MediaSource.Factory? = null

    @Volatile
    private var currentItem: MediaItem? = null

    private var currentSong: () -> Song? = { null }

    /** 全网：应用内搜索页的聚合搜索，结果陆续回来陆续交出（最后一次是最终结果）。 */
    private var searchNet: (String) -> Flow<List<CanonicalTrack>> = { flowOf(emptyList()) }

    /** 我的歌单：自建、导入 / 绑定的平台歌单、我的收藏，再加本地音乐。 */
    private var searchMine: suspend (String) -> List<PlaylistSongHit> = { emptyList() }

    /** 单个平台的搜索：在酷狗找原曲用。 */
    private var search: suspend (provider: String, query: String) -> List<Song> = { _, _ -> emptyList() }
    private var resolver: suspend (Song) -> String? = { null }

    /** 已点的歌：K 歌页开着时当前这首之后的队列（点歌台「已点」）。 */
    private var upcoming: () -> List<Song> = { emptyList() }

    /** 这首歌在别的平台的同一首（聚合搜索合并好的那一行里的各个平台版本），找酷狗原曲先用它。 */
    private var twins: (Song) -> List<Song> = { emptyList() }

    /** 各平台登录态：选伴奏的平台徽标按它判断完整 / 试听 / VIP（和搜索页一样）。 */
    var cookies: () -> Map<String, String> = { emptyMap() }
        private set

    private var installJob: Job? = null
    private var sourceJob: Job? = null
    private var searchJob: Job? = null
    private var pickJob: Job? = null
    private var aheadJob: Job? = null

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
        searchNet: (String) -> Flow<List<CanonicalTrack>>,
        searchMine: suspend (String) -> List<PlaylistSongHit>,
        search: suspend (provider: String, query: String) -> List<Song>,
        resolver: suspend (Song) -> String?,
        cookies: () -> Map<String, String>,
        upcoming: () -> List<Song>,
        twins: (Song) -> List<Song>,
    ) {
        appContext = context.applicationContext
        this.cookies = cookies
        this.upcoming = upcoming
        this.twins = twins
        this.currentSong = currentSong
        this.searchNet = searchNet
        this.searchMine = searchMine
        this.search = search
        this.resolver = resolver
        scope.launch {
            mutableEngine.value = SeparationEngine.installedBytes(appContext)?.let { EngineState.Installed(it) }
                ?: EngineState.NotInstalled
            mutableCache.value = StemCache.totalBytes(appContext)
        }
        Karaoke.onMediaChanged = { mediaId ->
            if (mutablePicker.value.mediaId.isNotEmpty() && mutablePicker.value.mediaId != mediaId) closePicker()
            val pending = mutablePendingSeparation.getAndUpdate { null }
            when {
                pending == mediaId -> prepare(mediaId, separate = true)
                Karaoke.state.value.enabled -> prepare(mediaId)
                else -> sourceJob?.cancel()
            }
        }
        scope.launch {
            Karaoke.state.map { it.enabled }.distinctUntilChanged().collect { on ->
                if (on) prepare(Karaoke.state.value.mediaId)
            }
        }
        scope.launch {
            Karaoke.state.map { it.stage }.distinctUntilChanged().collectLatest { stage ->
                if (!stage) return@collectLatest
                try {
                    prepareQueue()
                } finally {
                    // 退出 K 歌：手上那首也停（它跑在 scope 里，不随这里取消）
                    aheadJob?.cancel()
                }
            }
        }
    }

    /**
     * K 歌页开着时给已点的歌提前准备伴奏轨（只写缓存，轮到它时直接用）：同一套自动查找，找到官方伴奏或
     * 平台伴奏版就不再分离。一次只做一首；当前这首在准备、在手动选伴奏时让路，轮到它被换上时把这边的活取消。
     */
    private suspend fun prepareQueue() {
        val tried = HashSet<String>()
        while (true) {
            coroutineContext.ensureActive()
            val busy = sourceJob?.isActive == true || pickJob?.isActive == true || installJob?.isActive == true
            val next = if (busy || mediaSourceFactory == null) {
                null
            } else {
                upcoming().take(AHEAD_SONGS).firstOrNull { song ->
                    song.key !in tried && song.key != Karaoke.state.value.mediaId && !StemCache.has(appContext, song.key)
                }
            }
            if (next == null) {
                delay(3_000)
                continue
            }
            tried += next.key
            val job = scope.launch { prepareAhead(next) }
            aheadJob = job
            job.join()
            // 被当前这首的活打断：下一轮再来
            if (job.isCancelled && !StemCache.has(appContext, next.key)) tried -= next.key
        }
    }

    private suspend fun prepareAhead(song: Song) {
        val prefs = KaraokePrefs.state.value
        val separating = engine.value is EngineState.Installed
        if (!prefs.preferInstrumental && !separating) return
        val factory = mediaSourceFactory ?: return
        val work = File(appContext.cacheDir, "karaoke/ahead").apply { mkdirs() }
        try {
            val url = urlOf(song) ?: return
            val decoded = PcmCapture(appContext, factory).decode(
                MediaItem.Builder().setUri(url).setMediaId(song.key).build(),
                File(work, "original.pcm"),
            ) {} ?: return
            coroutineContext.ensureActive()
            PcmFile(decoded.file, decoded.sampleRate).use { original ->
                if (prefs.preferInstrumental && fromInstrumental(song.key, song, original, work)) {
                    AppLog.i("Karaoke", "已点的《${song.name}》提前找到伴奏")
                    // 只跟得上时间线的伴奏没有人声轨：照样分离一遍拿人声
                    if (!separating || StemCache.hasAligned(appContext, song.key) || StemCache.hasSeparated(appContext, song.key)) return
                }
                if (separating) {
                    separate(song.key, song, original)
                    AppLog.i("Karaoke", "已点的《${song.name}》提前分离完")
                }
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLog.w("Karaoke", "已点的《${song.name}》提前准备失败：${error.message}")
        } finally {
            work.deleteRecursively()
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
        val mediaId = Karaoke.state.value.mediaId
        if (mediaId.isEmpty()) {
            val key = currentSong()?.key ?: return
            mutablePendingSeparation.value = key
            AppLog.i("Karaoke", "播放器还没装上这首，开始播放后再分离")
            return
        }
        mutablePendingSeparation.value = null
        prepare(mediaId, separate = true, force = force)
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

    /** 打开选伴奏面板：关键词预填「歌名 伴奏」并马上搜全网。 */
    fun openPicker(song: Song) {
        if (!::appContext.isInitialized) return
        val mediaId = song.key
        // 重启后还没点播放时播放器里还没有歌：照样能搜能挑，挑好的写进缓存，开始播放时从缓存换上
        val loaded = Karaoke.state.value.mediaId
        if (loaded.isNotEmpty() && mediaId != loaded) return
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

    /** 「全网 · 我的歌单」换档：按当前关键词重搜。 */
    fun setPickerTab(tab: PickerTab) {
        val opened = mutablePicker.value
        if (opened.mediaId.isEmpty() || opened.tab == tab) return
        mutablePicker.update { it.copy(tab = tab) }
        searchPicker(opened.query, force = true)
    }

    fun searchPicker(query: String, force: Boolean = false) {
        val opened = mutablePicker.value
        if (opened.mediaId.isEmpty()) return
        if (!force && query == opened.query && (opened.searching || opened.results.isNotEmpty())) return
        val song = currentSong()?.takeIf { it.key == opened.mediaId } ?: return
        searchJob?.cancel()
        val keyword = query.trim()
        val tab = opened.tab
        mutablePicker.update { it.copy(query = query, searching = keyword.isNotEmpty(), results = emptyList()) }
        if (keyword.isEmpty()) return
        fun publish(rows: List<PickerRow>) {
            val ranked = rank(song, rows)
            mutablePicker.update { if (it.mediaId == song.key && it.query == query && it.tab == tab) it.copy(results = ranked) else it }
        }
        searchJob = scope.launch {
            try {
                when (tab) {
                    PickerTab.Net -> withTimeoutOrNull(SEARCH_TIMEOUT_MS) {
                        searchNet(keyword).collect { groups -> publish(netRows(song, groups)) }
                    }
                    PickerTab.Mine -> publish(mineRows(song, searchMine(keyword)))
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "选伴奏搜索失败：${error.message}")
            } finally {
                mutablePicker.update { if (it.mediaId == song.key && it.query == query && it.tab == tab) it.copy(searching = false) else it }
            }
        }
    }

    /** 点一行：按平台顺序取地址、解码、和原曲对齐（偏移放宽到 15 秒）。点别的行时前一个取消。 */
    fun pick(row: PickerRow) {
        val opened = mutablePicker.value
        val mediaId = opened.mediaId
        if (mediaId.isEmpty() || row.has(opened.chosen)) return
        val song = currentSong()?.takeIf { it.key == mediaId } ?: return
        pickJob?.cancel()
        mutablePicker.update { it.copy(busy = row.key, failed = it.failed - row.key, mismatch = null) }
        pickJob = scope.launch {
            try {
                // 首选平台取不到（没版权、要会员）就换下一个平台；对得上或对不上都算有结果
                var outcome: Pair<Song, PickFailure?>? = null
                for (candidate in row.candidates.filter { it.key != song.key }) {
                    val result = alignManual(mediaId, song, candidate)
                    if (result == PickFailure.Unplayable) continue
                    outcome = candidate to result
                    break
                }
                val used = outcome
                mutablePicker.update { state ->
                    if (state.mediaId != mediaId) return@update state
                    when {
                        used == null -> state.copy(failed = state.failed + (row.key to PickFailure.Unplayable))
                        used.second == null -> state.copy(chosen = used.first.key, failed = state.failed - row.key)
                        else -> state.copy(failed = state.failed + (row.key to PickFailure.Mismatch), mismatch = used.first)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "手动选伴奏失败：${error.message}")
                mutablePicker.update {
                    if (it.mediaId == mediaId) it.copy(failed = it.failed + (row.key to PickFailure.Unplayable)) else it
                }
            } finally {
                mutablePicker.update { if (it.busy == row.key) it.copy(busy = null) else it }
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
        val rowKey = opened.results.firstOrNull { it.has(candidate.key) }?.key ?: candidate.key
        pickJob?.cancel()
        mutablePicker.update { it.copy(mismatch = null, busy = rowKey) }
        pickJob = scope.launch {
            try {
                val accompaniment = StemCache.writeDirect(appContext, mediaId, decoded.second, decoded.third, song, candidate.key)
                    ?: error("写伴奏版失败")
                mutableCache.value = StemCache.totalBytes(appContext)
                Karaoke.attachAccompaniment(accompaniment, AccompanimentSource.Instrumental)
                // 用户点的就是「放这一版伴奏」：人声原先在原唱那一档的话，切到伴奏档
                if (Karaoke.state.value.vocalPercent >= 50) Karaoke.setVocalPercent(Karaoke.PRESET_ACCOMPANIMENT)
                mutablePicker.update {
                    if (it.mediaId == mediaId) it.copy(chosen = candidate.key, failed = it.failed - rowKey) else it
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "直接放伴奏版失败：${error.message}")
            } finally {
                mutablePicker.update { if (it.busy == rowKey) it.copy(busy = null) else it }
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
            if (Karaoke.state.value.active == AccompanimentSource.Instrumental && Karaoke.currentAccompaniment?.mediaId == mediaId) {
                Karaoke.attachAccompaniment(null, AccompanimentSource.Instrumental)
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

    /** 手动挑的一版：成了返回 null 并已经换上；不成返回原因（对不上时解好的文件留给「直接放」）。 */
    private suspend fun alignManual(mediaId: String, song: Song, candidate: Song): PickFailure? {
        val factory = mediaSourceFactory ?: return PickFailure.Unplayable
        val work = File(appContext.cacheDir, "karaoke").apply { mkdirs() }
        val originalFile = File(work, "pick-original.pcm")
        val rate = pickOriginal?.takeIf { it.first == mediaId && originalFile.isFile }?.second
            ?: decodeOriginal(mediaId, song, originalFile) {}?.sampleRate?.also { pickOriginal = mediaId to it }
            ?: run {
                AppLog.w("Karaoke", "手动选伴奏：原曲已经换走，不解了")
                return PickFailure.Unplayable
            }
        coroutineContext.ensureActive()
        dropPickInstrumental()
        val url = urlOf(candidate) ?: return PickFailure.Unplayable
        val file = decodeInstrumental(factory, url, candidate.name, work, "pick-instrumental.pcm", rate) ?: return PickFailure.Unplayable
        val context = coroutineContext
        PcmFile(originalFile, rate).use { original ->
            PcmFile(file, rate).use { instrumental ->
                val result = InstrumentalAlign.align(original, instrumental, InstrumentalAlign.MANUAL_OFFSET_SECONDS) { !context.isActive }
                coroutineContext.ensureActive()
                if (result == null) {
                    pickInstrumental = Triple(candidate.key, file, rate)
                    return PickFailure.Mismatch
                }
                AppLog.i("Karaoke", "手动选的伴奏版对上：$result")
                val accompaniment = writeInstrumental(mediaId, song, original, instrumental, result, pick = candidate.key)
                    ?: return PickFailure.Unplayable
                Karaoke.attachAccompaniment(accompaniment, AccompanimentSource.Instrumental)
            }
        }
        file.delete()
        return null
    }

    // ---------- 自动 ----------

    private fun prepare(mediaId: String, separate: Boolean = false, instrumental: Boolean = false, force: Boolean = false) {
        if (mediaId.isEmpty() || !::appContext.isInitialized) return
        sourceJob?.cancel()
        // 当前这首优先：提前准备已点的歌让路（准备的正好是这首也一样，从头按当前这首来）
        aheadJob?.cancel()
        sourceJob = scope.launch {
            try {
                if (!force) {
                    StemCache.open(appContext, mediaId)?.let { (accompaniment, kind) ->
                        Karaoke.attachAccompaniment(accompaniment, kind)
                        if (!separate && !instrumental) return@launch
                        if (separate && kind == AccompanimentSource.Stem) return@launch
                        if (instrumental && kind == AccompanimentSource.Instrumental) return@launch
                    }
                }
                run(mediaId, separate, instrumental)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "准备伴奏轨失败：${error.message}")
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
                if (tryInstrumental && song != null && fromInstrumental(mediaId, song, original, work)) {
                    // 找到的伴奏只跟得上时间线、没有人声轨：装了分离组件就分离一遍，人声给它当参考音高
                    val loose = Karaoke.currentAccompaniment?.takeIf { it.mediaId == mediaId }?.let { !it.aligned && it.vocal == null } == true
                    if (trySeparate && loose && !StemCache.hasSeparated(appContext, mediaId)) {
                        separate(mediaId, song, original)
                    } else if (trySeparate) {
                        Karaoke.updateSource(AccompanimentSource.Stem, SourceStatus(SourceState.Idle), mediaId)
                    }
                    return
                }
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
        val factory = mediaSourceFactory ?: return null
        var playing = currentItem?.takeIf { it.mediaId == mediaId } ?: run {
            // 播放器还没装上任何歌（重启后还没点播放）：手动选伴奏照样按这首自己取地址解；已经是别的歌就不解了
            if (Karaoke.state.value.mediaId.isNotEmpty() || song?.key != mediaId) return null
            val url = runCatching { resolver(song) }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: error("取不到原曲的播放地址")
            return PcmCapture(appContext, factory).decode(MediaItem.Builder().setUri(url).setMediaId(mediaId).build(), file, progress)
        }
        if (playing.localConfiguration?.uri?.toString().isNullOrBlank()) {
            // 播放器解析完会把地址换进来（「解析换入」），先等它；等不到再自己取
            withTimeoutOrNull(RESOLVE_WAIT_MS) {
                while (currentItem?.let { it.mediaId == mediaId && it.localConfiguration?.uri?.toString().isNullOrBlank() } == true) delay(250)
            }
            playing = currentItem?.takeIf { it.mediaId == mediaId } ?: return null
        }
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
    private suspend fun decodeInstrumental(factory: MediaSource.Factory, url: String, label: String, work: File, name: String, rate: Int): File? {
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
                AppLog.w("Karaoke", "伴奏版解不出来《$label》：${error.message}")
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

    /**
     * 候选的播放地址：本地音乐、已经带地址的直接用，其余交给平台取。
     * 酷狗没登录时取歌曲信息时好时坏，伴奏版多半免费：取不到就按文件 hash 直接问下载地址。
     */
    private suspend fun urlOf(candidate: Song): String? {
        val direct = candidate.url.takeIf { url ->
            url.startsWith("file:") || url.startsWith("content:") || url.startsWith("/") ||
                (candidate.source == LOCAL_SOURCE && url.isNotBlank())
        }
        if (direct != null) return direct
        val resolved = try {
            resolver(candidate)?.takeIf { it.isNotBlank() }
                ?: null.also { AppLog.w("Karaoke", "《${candidate.name}》（${candidate.source}）取不到播放地址") }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            AppLog.w("Karaoke", "《${candidate.name}》（${candidate.source}）取播放地址失败：${error.message}")
            null
        }
        if (resolved != null || candidate.source != "kugou") return resolved
        val hash = listOf(candidate.extra["file_hash"], candidate.extra["hash"], candidate.id)
            .firstOrNull { it != null && it.length == 32 } ?: return null
        return KugouAccompany.url(hash)
            .also { AppLog.i("Karaoke", if (it != null) "按 hash 取到《${candidate.name}》" else "按 hash 也取不到《${candidate.name}》") }
    }

    private fun noteAuto(mediaId: String, state: SourceState) {
        // 提前准备已点的歌也走自动查找：只记当前这首
        if (mediaId != Karaoke.state.value.mediaId) return
        lastAuto = mediaId to state
        mutablePicker.update { if (it.mediaId == mediaId) it.copy(auto = state) else it }
    }

    // 认得出是伴奏版：伴奏、打分伴奏、和声伴奏、KTV 版伴奏、Instrumental、Inst.、Off Vocal
    private val accompanimentWord = Regex("""(?i)伴奏|伴唱|\binstrumental\b|\binst\.?(?=$|[\s)）\]】])|off\s*vocal|karaoke|\bktv\b|ktv\s*版""")

    // 改编居多，归「其它版本」：钢琴、Live、DJ、女声版、翻唱、合唱版、纯音乐等
    private val arrangementWord = Regex("""(?i)钢琴|吉他|piano|guitar|\blive\b|现场|演唱会|\bdj\b|remix|女声版|男声版|童声版|翻唱|\bcover\b|合唱版|对唱版|纯音乐|加速版|降调|升调|八音盒|music\s*box""")

    internal fun isAccompanimentTitle(title: String): Boolean =
        accompanimentWord.containsMatchIn(title) && !arrangementWord.containsMatchIn(title)

    /** 录音室版和没标版本的算一类；Live、混音这类要同一种才算同一首。 */
    private fun sameVersion(target: VersionKind, candidate: VersionKind): Boolean {
        val studio = setOf(VersionKind.Studio, VersionKind.Unknown)
        return if (target in studio) candidate in studio else candidate == target
    }

    /** 去掉「伴奏」「KTV 版」这类字样再比歌名：不带括号的「晴天 伴奏」归一化后还带着它。 */
    private fun titleKeyOf(candidate: Song): String =
        TrackNormalizer.normalize(candidate.copy(name = candidate.name.replace(accompanimentWord, " "))).titleKey

    /** 自动认得出的伴奏版：认得出是伴奏版、同名、同歌手、时长差 ≤ 2 秒。 */
    private fun autoMatch(song: Song, target: NormalizedTrack, candidate: Song): Boolean {
        if (candidate.key == song.key || !isAccompanimentTitle(candidate.name)) return false
        val normalized = TrackNormalizer.normalize(candidate)
        return titleKeyOf(candidate) == target.titleKey &&
            (normalized.primaryArtistKey == target.primaryArtistKey || normalized.artistKeys.any { it in target.artistKeys }) &&
            (song.duration <= 0 || candidate.duration <= 0 || abs(candidate.duration - song.duration) <= 2)
    }

    /** 伴奏版在前；同组里自动认得出的在前，再是同名的（「你若安好便是晴天」不算《晴天》），其余按和原曲的时长差排（时长未知的放最后）。 */
    internal fun rank(song: Song, rows: List<PickerRow>): List<PickerRow> {
        val target = TrackNormalizer.normalize(song)
        return rows.sortedWith(
            compareBy<PickerRow>(
                { !it.accompaniment },
                { row -> row.candidates.none { autoMatch(song, target, it) } },
                { row -> row.candidates.none { titleKeyOf(it) == target.titleKey } },
                { row -> if (song.duration <= 0 || row.duration <= 0) Int.MAX_VALUE else abs(row.duration - song.duration) },
            ),
        )
    }

    internal fun netRows(song: Song, groups: List<CanonicalTrack>): List<PickerRow> = groups.mapNotNull { track ->
        // 聚合成一组的就是这首本身（别的平台的同一录音），不能拿来当伴奏
        if (track.sources.any { it.song.key == song.key }) return@mapNotNull null
        val candidates = track.sources.map { it.song }
        if (candidates.isEmpty()) return@mapNotNull null
        PickerRow(
            key = "n:" + track.id,
            title = track.title,
            artist = track.artistLabel,
            cover = track.cover,
            duration = track.durationSec,
            candidates = candidates,
            accompaniment = isAccompanimentTitle(track.title),
            track = track,
        )
    }

    internal fun mineRows(song: Song, hits: List<PlaylistSongHit>): List<PickerRow> = hits.mapNotNull { hit ->
        val candidate = hit.song.takeIf { it.key != song.key } ?: return@mapNotNull null
        PickerRow(
            key = "m:" + candidate.key,
            title = candidate.name.ifBlank { "未命名歌曲" },
            artist = candidate.artist,
            cover = candidate.cover,
            duration = candidate.duration,
            candidates = listOf(candidate),
            accompaniment = isAccompanimentTitle(candidate.name),
            lists = hit.lists,
        )
    }

    /** 全网搜一次，等各平台回齐（或超时）拿最终结果。 */
    private suspend fun searchNetOnce(query: String): List<CanonicalTrack> {
        var last = emptyList<CanonicalTrack>()
        withTimeoutOrNull(SEARCH_TIMEOUT_MS) { searchNet(query).collect { last = it } }
        return last
    }

    /**
     * 自动查找平台伴奏版：① 酷狗官方伴奏 → ② 我的歌单和本地 → ③ 全网「歌名 伴奏」。
     * 对上了就写缓存、换上，返回 true。
     */
    private suspend fun fromInstrumental(mediaId: String, song: Song, original: PcmFile, work: File): Boolean {
        val factory = mediaSourceFactory ?: return false
        val context = coroutineContext
        suspend fun tryUrl(url: String, label: String, pick: String?): Boolean {
            coroutineContext.ensureActive()
            AppLog.i("Karaoke", "自动查找试《$label》")
            val file = decodeInstrumental(factory, url, label, work, "instrumental.pcm", original.sampleRate) ?: return false
            try {
                return PcmFile(file, original.sampleRate).use { instrumental ->
                    val result = InstrumentalAlign.align(original, instrumental) { !context.isActive } ?: return@use false
                    // 用户在面板里手动选过就不拿自动的盖掉
                    if (StemCache.pickedKey(appContext, mediaId) != null) return@use true
                    AppLog.i("Karaoke", "伴奏对上《$label》：$result")
                    val accompaniment = writeInstrumental(mediaId, song, original, instrumental, result, pick = pick)
                    Karaoke.attachAccompaniment(accompaniment, AccompanimentSource.Instrumental)
                    noteAuto(mediaId, SourceState.Ready)
                    true
                }
            } finally {
                file.delete()
            }
        }
        // ① 酷狗伴奏匹配：官方的打分伴奏 / 和声伴奏和原曲同一版，最可能对上
        val seconds = original.frames / original.sampleRate.toDouble()
        kugouOfficial(song, seconds)?.let { (match, url) ->
            if (tryUrl(url, "${match.name} ${match.remark}", pick = null)) return true
        }
        // ② 我的歌单和本地 → ③ 全网
        val target = TrackNormalizer.normalize(song)
        val tried = HashSet<String>()
        val mine = runCatching { searchMine(song.name) }.getOrDefault(emptyList()).map { it.song }
            .filter { autoMatch(song, target, it) }
        for (candidate in mine.take(AUTO_TRIES)) {
            tried += candidate.key
            val url = urlOf(candidate) ?: continue
            if (tryUrl(url, candidate.name, pick = null)) return true
        }
        val net = searchNetOnce(autoQuery(song))
            .filter { track -> track.sources.any { autoMatch(song, target, it.song) } }
            .take(AUTO_TRIES)
        for (track in net) {
            // 同一首在几个平台：按平台顺序，取得到地址的那个拿去对
            for (candidate in track.sources.map { it.song }.filter { autoMatch(song, target, it) && it.key !in tried }) {
                tried += candidate.key
                val url = urlOf(candidate) ?: continue
                if (tryUrl(url, candidate.name, pick = null)) return true
                break
            }
        }
        if (tried.isEmpty()) return false
        Karaoke.updateSource(AccompanimentSource.Instrumental, SourceStatus(SourceState.Failed), mediaId)
        noteAuto(mediaId, SourceState.Failed)
        return false
    }

    /**
     * 酷狗官方伴奏：先拿到这首在酷狗的原曲（酷狗的歌直接用，别的平台按歌名 + 歌手搜、同名同歌手时长差 ≤ 2 秒），
     * 再按原曲匹配伴奏。打分伴奏 / 和声伴奏要求时长差 ≤ 1 秒；KTV 版伴奏剪辑常不同，交给对齐判断。
     */
    private suspend fun kugouOfficial(song: Song, seconds: Double): Pair<KugouAccompany.Match, String>? {
        val original = if (song.source == "kugou") {
            song
        } else {
            val target = TrackNormalizer.normalize(song)
            // 聚合搜索已经认出来的酷狗版本最可靠；没有再按歌名 + 歌手去酷狗搜
            val known = runCatching { twins(song) }.getOrDefault(emptyList()).firstOrNull { it.source == "kugou" }
            known ?: runCatching { search("kugou", "${song.name} ${song.artist}") }.getOrDefault(emptyList()).firstOrNull { candidate ->
                val normalized = TrackNormalizer.normalize(candidate)
                sameVersion(target.version, normalized.version) &&
                    normalized.titleKey == target.titleKey &&
                    (normalized.primaryArtistKey == target.primaryArtistKey || normalized.artistKeys.any { it in target.artistKeys }) &&
                    (song.duration <= 0 || candidate.duration <= 0 || abs(candidate.duration - song.duration) <= 2)
            }
        } ?: run {
            AppLog.i("Karaoke", "酷狗没找到《${song.name}》的原曲")
            return null
        }
        // 伴奏匹配认标准音质的 hash（会员登录后搜索结果的 hash 可能是无损那一份）
        val hash = listOf(original.extra["file_hash"], original.extra["hash"], original.id)
            .firstOrNull { it != null && it.length == 32 } ?: run {
                AppLog.i("Karaoke", "酷狗《${original.name}》没有文件 hash")
                return null
            }
        val mixId = original.extra["album_audio_id"]?.toLongOrNull() ?: 0L
        val match = KugouAccompany.match(hash, mixId, "${original.artist} - ${original.name}") ?: run {
            AppLog.i("Karaoke", "酷狗没有《${original.name}》的伴奏")
            return null
        }
        if (match.scoring && match.durationMs > 0 && abs(match.durationMs / 1000.0 - seconds) > 1.0) {
            AppLog.i("Karaoke", "酷狗${match.remark}时长 ${match.durationMs}ms 和原曲 ${seconds}s 差太多，不用")
            return null
        }
        val url = KugouAccompany.url(match.hash) ?: run {
            AppLog.i("Karaoke", "酷狗${match.remark}《${match.name}》取不到下载地址")
            return null
        }
        AppLog.i("Karaoke", "酷狗伴奏匹配：${match.name} ${match.remark} ${match.durationMs}ms")
        return match to url
    }

    /**
     * 伴奏轨 = 增益 × 按对齐映射取出的伴奏版（立体声，原曲时间线）；人声参考 = 原曲 − 伴奏轨（单声道）。
     * 两条一起写进缓存。[pick] 是手动选的那一版（按歌记住）。
     */
    private suspend fun writeInstrumental(
        mediaId: String,
        song: Song,
        original: PcmFile,
        instrumental: PcmFile,
        result: InstrumentalAlign.Result,
        pick: String?,
    ): Accompaniment? {
        // 只跟得上时间线的另一版：按映射存成直接放的那份，不做减法、不出人声轨
        val writer = StemCache.writer(appContext, mediaId, AccompanimentSource.Instrumental, song, pick, direct = !result.exact)
        val reader = MappedReader(instrumental, result)
        val block = original.sampleRate * 4
        val oL = FloatArray(block)
        val oR = FloatArray(block)
        val aL = FloatArray(block)
        val aR = FloatArray(block)
        val vocal = FloatArray(block)
        var start = 0L
        try {
            while (start < original.frames) {
                coroutineContext.ensureActive()
                val n = minOf(block.toLong(), original.frames - start).toInt()
                original.readStereo(start, n, oL, oR)
                reader.readStereo(start, n, aL, aR)
                for (i in 0 until n) {
                    aL[i] *= result.gain
                    aR[i] *= result.gain
                    vocal[i] = (oL[i] + oR[i] - aL[i] - aR[i]) * 0.5f
                }
                writer.write(aL, aR, vocal, n)
                start += n
            }
        } catch (error: Throwable) {
            writer.abort()
            throw error
        }
        val accompaniment = writer.finish(original.sampleRate)
        mutableCache.value = StemCache.totalBytes(appContext)
        return accompaniment
    }

    /** 本机分离：立体声伴奏和单声道人声写进缓存，分离完淡到伴奏轨。 */
    private suspend fun separate(mediaId: String, song: Song?, original: PcmFile) {
        val writer = StemCache.writer(appContext, mediaId, AccompanimentSource.Stem, song)
        val context = coroutineContext
        val rate = try {
            SeparationEngine.separate(
                appContext,
                original,
                writer,
                progress = { fraction ->
                    val percent = DECODE_SHARE + ((100 - DECODE_SHARE) * fraction).toInt()
                    Karaoke.updateSource(AccompanimentSource.Stem, SourceStatus(SourceState.Working, percent.coerceIn(0, 99)), mediaId)
                },
                cancelled = { !context.isActive },
            )
        } catch (error: Throwable) {
            writer.abort()
            throw error
        }
        if (rate == null) {
            writer.abort()
            return
        }
        val accompaniment = writer.finish(rate)
        mutableCache.value = StemCache.totalBytes(appContext)
        if (Karaoke.currentAccompaniment?.mediaId == mediaId && Karaoke.state.value.active == AccompanimentSource.Instrumental) {
            accompaniment?.close()
            // 直接放的伴奏版没有人声轨：重开一次，配上刚分离出的人声（先配上再报就绪，K 歌页按状态变化去取人声）
            if (Karaoke.currentVocal == null) {
                StemCache.open(appContext, mediaId)?.let { (paired, kind) -> Karaoke.attachAccompaniment(paired, kind) }
            }
            Karaoke.updateSource(AccompanimentSource.Stem, SourceStatus(SourceState.Ready), mediaId)
            return
        }
        Karaoke.attachAccompaniment(accompaniment, AccompanimentSource.Stem)
    }

    private const val DECODE_SHARE = 10
}
