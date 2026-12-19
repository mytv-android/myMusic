package com.github.mytv.music.data.lx

import android.content.Context
import com.github.mytv.music.AppLog
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.native.AudioQuality
import com.github.mytv.music.data.native.HttpStreamMeter
import com.github.mytv.music.data.native.LOSSLESS_CONTAINERS
import com.github.mytv.music.data.native.PlayableStream
import com.github.mytv.music.data.native.extensionFromUrl
import com.github.mytv.music.data.native.toAudioQuality
import com.github.mytv.music.data.sync.LxSyncStore
import com.github.mytv.music.data.sync.SyncLxSource
import com.github.mytv.music.data.sync.SyncTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object LxSources : LxPlayback {
    private data class EngineEntry(val hash: String, val engine: LxScriptEngine)

    /** 同步层接这里；音源脚本随同步文件走，换设备也能直接播。 */
    fun syncStore(): LxSyncStore = SyncBridge

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .build()
    private val engines = ConcurrentHashMap<String, EngineEntry>()
    private val engineLocks = ConcurrentHashMap<String, Mutex>()
    private val importMutex = Mutex()
    private val notices = MutableStateFlow<List<LxUpdateNotice>>(emptyList())
    private val configurationGeneration = AtomicLong(0)
    private val failedLock = Any()
    private val failedScripts = LinkedHashMap<String, MutableSet<String>>()

    @Volatile
    private var store: LxSourceStore? = null
    @Volatile
    private var appContext: Context? = null

    val updateNotices: StateFlow<List<LxUpdateNotice>> = notices.asStateFlow()
    val records: StateFlow<List<LxSourceRecord>> get() = requireStore().records
    override val generation: Long get() = configurationGeneration.get()

    fun attach(context: Context) {
        if (store != null) return
        synchronized(this) {
            if (store == null) {
                appContext = context.applicationContext
                store = LxSourceStore(context.applicationContext)
            }
        }
    }

    override fun supports(providerId: String): Boolean {
        val source = LxPlatform.sourceKey(providerId) ?: return false
        return store?.records?.value.orEmpty().any {
            it.enabled && (it.desktop || it.capabilities[source]?.actions?.contains("musicUrl") == true)
        }
    }

    /**
     * 解析层多认识了平台（见 [LX_CAPABILITY_SCHEMA_VERSION]）时，把老记录的能力表重探一遍。
     * 脚本 hash 没变，导入和同步都不会再走探测，缺了这一步汽水的歌永远递不进脚本。
     * 探测失败保留旧能力表，等下次启动再试，不拿空表把已有平台能力抹掉。
     */
    suspend fun refreshStaleCapabilities() = importMutex.withLock {
        val sourceStore = store ?: return@withLock
        var changed = false
        for (record in sourceStore.records.value.filter { it.needsCapabilityRefresh() }) {
            val script = try {
                sourceStore.readScript(record.id)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                AppLog.w("LxSources", "重探能力表读不到脚本：${record.name}: ${error.readableMessage()}")
                continue
            }
            val capabilities = runCatching { probeCapabilities(record, script) }
                .onFailure { AppLog.w("LxSources", "重探能力表失败，保留旧表：${record.name}: ${it.readableMessage()}") }
                .getOrElse { record.capabilities }
            sourceStore.save(
                record.copy(capabilities = capabilities, capabilityVersion = LX_CAPABILITY_SCHEMA_VERSION),
                script,
            )
            closeEngine(record.id)
            changed = true
        }
        if (changed) bumpGeneration()
    }

    override suspend fun resolve(song: Song, quality: String): PlayableStream? =
        resolve(listOf(song), quality)?.stream

    override suspend fun resolve(songs: List<Song>, quality: String): LxPlaybackResult? {
        val sourceStore = store ?: return null
        val failures = synchronized(failedLock) { failedScripts.mapValues { it.value.toSet() } }
        pruneResolveFailures()
        val attempts = orderedLxAttempts(sourceStore.records.value, songs) { songKey, recordId ->
            failures[songKey]?.contains(recordId) == true || recentlyFailed(songKey, recordId)
        }
        if (attempts.isEmpty()) {
            lastFailure = "没有可尝试的脚本：已启用的脚本都不声明支持这个平台，或这首之前已失败过"
            return null
        }
        val finished = AtomicBoolean(false)
        // 整轮尝试加总时限：脚本可能一个接一个卡在网络请求上，不能让换源一直等
        val result = withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
            resolveScripts(attempts, quality).also { finished.set(true) }
        }
        if (result != null) return result
        if (!finished.get()) {
            lastFailure = "脚本取流超时"
            return null
        }
        val reason = lastResolveError?.readableMessage().orEmpty().ifBlank { "脚本没有返回播放地址" }
        lastFailure = "${attempts.first().first.name}：$reason"
        return null
    }

    /** 最近一次洛雪取流失败的原因，换源失败时给用户看的提示用。 */
    @Volatile
    var lastFailure: String = ""

    /** 最近一次单个脚本尝试失败的原因（并发抢跑时只用来拼提示）。 */
    @Volatile
    private var lastResolveError: Throwable? = null

    /** (歌曲, 脚本) → 失败时刻：刚超时/失败的组合短时间内不再试，避免预解析每 4 秒重来一遍。 */
    private val resolveFailures = ConcurrentHashMap<String, Long>()

    private fun failureKey(songKey: String, recordId: String) = "$recordId|$songKey"

    private fun recentlyFailed(songKey: String, recordId: String): Boolean {
        val at = resolveFailures[failureKey(songKey, recordId)] ?: return false
        return System.currentTimeMillis() - at < RESOLVE_FAILURE_TTL_MS
    }

    private fun rememberResolveFailure(songKey: String, recordId: String) {
        if (resolveFailures.size > 128) pruneResolveFailures()
        resolveFailures[failureKey(songKey, recordId)] = System.currentTimeMillis()
    }

    private fun pruneResolveFailures() {
        val cutoff = System.currentTimeMillis() - RESOLVE_FAILURE_TTL_MS
        for ((key, at) in resolveFailures) if (at < cutoff) resolveFailures.remove(key, at)
    }

    /**
     * 脚本之间并发抢跑：第一个脚本先起跑，超过 [HEDGE_DELAY_MS] 还没结果就把下一个也放出去，
     * 谁先给出地址用谁。之前的串行写法是一个脚本失败/超时之后才轮到下一个，几个卡住的脚本
     * 就能把一首歌拖到 30 秒。脚本顺序只作优先级：正常情况下第一个脚本快，行为不变。
     * 同一个脚本内的多首平台变体仍按顺序试——一个脚本只有一份 JS 运行时。
     */
    private suspend fun resolveScripts(
        attempts: List<Pair<LxSourceRecord, Song>>,
        quality: String,
    ): LxPlaybackResult? = coroutineScope {
        val groups = attempts.groupBy { it.first.id }.values.toList()
        val winner = CompletableDeferred<LxPlaybackResult?>()
        val remaining = AtomicInteger(groups.size)
        val jobs = groups.mapIndexed { index, pairs ->
            async {
                try {
                    if (index > 0) {
                        withTimeoutOrNull(index.toLong() * HEDGE_DELAY_MS) { winner.await() }
                        if (winner.isCompleted) return@async
                    }
                    firstPlayable(pairs, quality)?.let { winner.complete(it) }
                } finally {
                    if (remaining.decrementAndGet() == 0) winner.complete(null)
                }
            }
        }
        val result = winner.await()
        if (result != null) jobs.forEach { it.cancel() }
        result
    }

    /** 同一个脚本的几首平台变体按顺序试，单次给 [SCRIPT_ATTEMPT_TIMEOUT_MS]，失败就换下一首。 */
    private suspend fun firstPlayable(
        pairs: List<Pair<LxSourceRecord, Song>>,
        quality: String,
    ): LxPlaybackResult? {
        for ((record, song) in pairs) {
            var failure: Throwable? = null
            val resolved = try {
                withTimeoutOrNull(SCRIPT_ATTEMPT_TIMEOUT_MS) { resolveFrom(record, song, quality) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: Throwable) {
                failure = error
                null
            }
            if (resolved != null) return LxPlaybackResult(song, resolved.stream)
            lastResolveError = failure ?: IllegalStateException("${record.name}：脚本取流超时")
            rememberResolveFailure(song.key, record.id)
        }
        return null
    }

    /** 整轮脚本尝试的总时限：超时让 SourceResolver 继续下一个候选，而不是整首卡住。 */
    private const val RESOLVE_TIMEOUT_MS = 30_000L

    private val LOSSLESS_CLAIMS = setOf(AudioQuality.Lossless, AudioQuality.HiRes, AudioQuality.Master)

    private val IMMERSIVE_QUALITIES = setOf(
        AudioQuality.Spatial,
        AudioQuality.Vivid,
        AudioQuality.Atmos,
        AudioQuality.Atmos51,
    )

    /**
     * 单个脚本尝试的时限：卡住的脚本不能一直占着这一轮，换下一个并发起跑的。
     * 脚本自己发网络请求，正常一首要几秒；给到 15 秒再判超时，太短会把本来能成功的脚本也掐掉。
     */
    private const val SCRIPT_ATTEMPT_TIMEOUT_MS = 15_000L

    /** 前一个脚本超过这么久还没结果，就并发起跑下一个。 */
    private const val HEDGE_DELAY_MS = 1_500L

    /** 刚失败的（歌曲, 脚本）组合在这段时间内跳过，预解析重试不用每次重新等超时。 */
    private const val RESOLVE_FAILURE_TTL_MS = 60_000L

    suspend fun importOnline(url: String): LxSourceRecord {
        val normalized = normalizeUrl(url)
        val script = download(normalized)
        return importScript(script, normalized)
    }

    suspend fun importLocal(script: String, replaceId: String? = null): LxSourceRecord =
        importScript(script, "", replaceId)

    /**
     * 从外面「用 myMusic 打开」/「分享到 myMusic」进来的脚本文件：读完直接导入，和设置页里选 .js 同一套校验。
     * [LxScriptFiles] 管读，[importLocal] 管校验和落库。
     */
    suspend fun importLocalFile(uri: android.net.Uri): LxSourceRecord {
        val context = appContext ?: error("音源功能还没初始化")
        return importLocal(LxScriptFiles.read(context, uri), null)
    }

    suspend fun update(record: LxSourceRecord): LxSourceRecord {
        require(record.sourceUrl.isNotBlank()) { "本地导入的音源请用“替换”选择新脚本" }
        val script = download(record.sourceUrl)
        return importScript(script, record.sourceUrl, record.id)
    }

    suspend fun setEnabled(id: String, enabled: Boolean) = importMutex.withLock {
        requireStore().setEnabled(id, enabled)
        if (!enabled) closeEngine(id)
        bumpGeneration()
    }

    suspend fun move(id: String, delta: Int) = importMutex.withLock {
        requireStore().move(id, delta)
        bumpGeneration()
    }

    suspend fun delete(id: String) = importMutex.withLock {
        closeEngine(id)
        engineLocks.remove(id)
        requireStore().delete(id)
        bumpGeneration()
    }

    fun dismissUpdateNotice(sourceId: String) {
        notices.update { current -> current.filterNot { it.sourceId == sourceId } }
    }

    fun reportPlaybackFailure(song: Song) {
        val id = song.extra["lx_source_id"] ?: return
        synchronized(failedLock) {
            val failures = failedScripts.getOrPut(song.key) { mutableSetOf() }
            failures += id
            while (failedScripts.size > 64) failedScripts.remove(failedScripts.keys.first())
        }
    }

    fun clearPlaybackFailures(songKey: String) {
        synchronized(failedLock) { failedScripts.remove(songKey) }
    }

    /** 同步层用：把同步文件里的音源写成 [SyncLxSource]，[position] 保持本机顺序。 */
    private object SyncBridge : LxSyncStore {
        override suspend fun snapshot(): List<SyncLxSource> {
            val sourceStore = store ?: return emptyList()
            val live = sourceStore.records.value.mapIndexedNotNull { position, record ->
                val script = try {
                    sourceStore.readScript(record.id)
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Throwable) {
                    return@mapIndexedNotNull null
                }
                SyncLxSource(
                    id = record.id,
                    name = record.name,
                    description = record.description,
                    version = record.version,
                    author = record.author,
                    homepage = record.homepage,
                    sourceUrl = record.sourceUrl,
                    scriptHash = record.scriptHash,
                    script = script,
                    enabled = record.enabled,
                    position = position,
                    updatedAt = SyncTime.toIso(record.updatedAt),
                )
            }
            val gone = sourceStore.tombstones().map { (id, deletedAt) ->
                SyncLxSource(id = id, deletedAt = SyncTime.toIso(deletedAt))
            }
            return live + gone
        }

        override suspend fun apply(sources: List<SyncLxSource>, removeAbsent: Boolean) {
            val sourceStore = store ?: return
            importMutex.withLock {
                // 云端没有的音源、云端带墓碑的音源：都是「别处已经删了」，用 forget 不产生新的删除记录，
                // 否则本机会把这份删除再传回去
                if (removeAbsent) {
                    val keep = sources.map { it.id }.toSet()
                    sourceStore.records.value.filterNot { it.id in keep }.forEach {
                        closeEngine(it.id)
                        engineLocks.remove(it.id)
                        sourceStore.forget(it.id)
                    }
                }
                sources.filter { it.deletedAt != null }.forEach { gone ->
                    closeEngine(gone.id)
                    engineLocks.remove(gone.id)
                    sourceStore.forget(gone.id)
                }
                sources.filter { it.deletedAt == null && it.id.isNotBlank() }.forEachIndexed { index, source ->
                    val existing = sourceStore.get(source.id)
                    if (existing != null && existing.scriptHash == source.scriptHash) {
                        if (existing.enabled != source.enabled) sourceStore.setEnabled(source.id, source.enabled)
                        return@forEachIndexed
                    }
                    if (source.script.isBlank()) {
                        // 只同步到元数据：本机也没有这份脚本时没法用，跳过
                        if (existing == null) return@forEachIndexed
                        if (existing.enabled != source.enabled) sourceStore.setEnabled(source.id, source.enabled)
                        return@forEachIndexed
                    }
                    require(source.script.toByteArray(Charsets.UTF_8).size <= MAX_SCRIPT_BYTES) {
                        "同步文件里的脚本超过 2 MB，已跳过 ${source.name}"
                    }
                    val record = LxSourceRecord(
                        id = source.id,
                        name = source.name.ifBlank { existing?.name.orEmpty() },
                        description = source.description,
                        version = source.version,
                        author = source.author,
                        homepage = source.homepage,
                        sourceUrl = source.sourceUrl,
                        scriptHash = source.scriptHash,
                        enabled = source.enabled,
                        importedAt = existing?.importedAt ?: System.currentTimeMillis(),
                        updatedAt = System.currentTimeMillis(),
                        // 能力表就地重探过，记录里同步写上当前解析版本，启动时不用再补
                        capabilityVersion = LX_CAPABILITY_SCHEMA_VERSION,
                    )
                    // 能力表不进同步文件：写回后现场跑一遍脚本，换源时才知道它能给哪些平台取流；
                    // 探测失败保留上次的能力表，别用空表把已有平台能力永久抹掉
                    val capabilities = runCatching { probeCapabilities(record, source.script) }
                        .onFailure { error ->
                            AppLog.w("LxSources", "同步来的脚本探测失败：${source.name}: ${error.readableMessage()}")
                        }
                        .getOrElse { existing?.capabilities ?: emptyMap() }
                    sourceStore.save(record.copy(capabilities = capabilities), source.script)
                    closeEngine(record.id)
                }
                // 顺序按同步文件里的 position 重排
                val order = sources.filter { it.deletedAt == null }.sortedBy { it.position }.map { it.id }
                var current = sourceStore.records.value.map { it.id }
                if (current.filter { it in order } != order.filter { it in current }) {
                    for (id in order) {
                        val from = current.indexOf(id)
                        if (from < 0) continue
                        val to = order.indexOf(id)
                        if (from == to) continue
                        sourceStore.move(id, to - from)
                        current = sourceStore.records.value.map { it.id }
                    }
                }
                // 同步文件里认过的删除（墓碑）之后不必再传；本机还没传出去的（新删的）继续留着
                val acknowledged = sources.filter { it.deletedAt != null }.map { it.id }.toSet()
                if (acknowledged.isNotEmpty()) sourceStore.keepTombstones(acknowledged)
                bumpGeneration()
            }
        }
    }

    /** 设置页的“测试”会额外读取真实媒体，避免把 example.invalid 之类的字符串当成成功。 */
    suspend fun probeStream(stream: PlayableStream): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(stream.url)
            .header("Range", "bytes=0-2047")
            .header("Accept", "*/*")
            .build()
        val probeClient = client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
        probeClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("媒体地址返回 HTTP ${response.code}")
            val type = response.header("Content-Type").orEmpty()
            if (type.contains("text/html", true) || type.contains("json", true)) {
                throw IllegalStateException("媒体地址返回的是 ${type.substringBefore(';')}，不是音频")
            }
            if (response.body.byteStream().read() < 0) throw IllegalStateException("媒体地址返回了空内容")
            "HTTP ${response.code}" + (type.substringBefore(';').takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty())
        }
    }

    suspend fun resolveFrom(record: LxSourceRecord, song: Song, audioQuality: String = "auto"): LxResolvedStream {
        if (record.desktop) {
            val engine = engineFor(record)
            val url = runCatching { engine.musicUrl(song.source, audioQuality, song) }.getOrElse { error ->
                // 被取消（超时、换源那边不再等）要原样抛出去，包成普通异常会被当成这个脚本失败记一分钟
                if (error is CancellationException) throw error
                throw IllegalStateException("${record.name}：${error.readableMessage()}")
            }
            return measuredResolved(record, url, audioQuality, song.duration).resolved
        }
        val source = LxPlatform.sourceKey(song.source)
            ?: throw IllegalArgumentException("这个平台不能使用落雪音源")
        val capability = record.capabilities[source]
            ?: throw IllegalArgumentException("${record.name} 不支持 ${LxPlatform.labels[source] ?: song.source}")
        require("musicUrl" in capability.actions) { "${record.name} 没有声明取流能力" }
        val qualities = if (source == "local") listOf<String?>(null) else LxProtocol.attemptQualities(capability, audioQuality)
        val engine = engineFor(record)
        val errors = mutableListOf<String>()
        var fallback: LxAttempt? = null
        for (quality in qualities) {
            try {
                val url = engine.musicUrl(source, quality, song)
                val attempt = measuredResolved(record, url, quality.orEmpty(), song.duration)
                // 要的是无损档，脚本却回了有损文件：先记下最高的一条，继续问下一档
                if (!attempt.downgraded) return attempt.resolved
                if (fallback == null || attempt.resolved.stream.bitrate > fallback.resolved.stream.bitrate) {
                    fallback = attempt
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                errors += "${quality ?: "默认"}：${error.readableMessage()}"
                if (engine.isClosed) break
            }
        }
        fallback?.let { return it.resolved }
        throw IllegalStateException(errors.joinToString("；").take(800).ifBlank { "脚本没有返回播放地址" })
    }

    private class LxAttempt(val resolved: LxResolvedStream, val downgraded: Boolean)

    /**
     * 洛雪脚本只回地址，档名是请求值的回显。声称无损但地址不是 flac/wav 时实测一份：
     * 真降成有损就标记出来，外层会继续问下一档；测不出来（CDN 拒绝 Range 等）仍按原档放行。
     */
    private suspend fun measuredResolved(
        record: LxSourceRecord,
        url: String,
        quality: String,
        durationSeconds: Int,
    ): LxAttempt {
        val base = LxProtocol.stream(url, quality, record)
        val claimed = AudioQuality.normalize(quality)
        val losslessClaim = claimed != null && claimed in LOSSLESS_CLAIMS
        val needMeasure = losslessClaim && extensionFromUrl(url) !in LOSSLESS_CONTAINERS
        val measured = if (needMeasure) HttpStreamMeter.measure(url, durationSeconds) else null
        val actualQuality = measured?.takeUnless { claimed != null && claimed in IMMERSIVE_QUALITIES }?.toAudioQuality()
        val downgraded = losslessClaim && actualQuality != null && actualQuality !in LOSSLESS_CLAIMS
        val stream = if (measured == null) {
            base
        } else {
            base.copy(
                ext = measured.ext.ifBlank { base.ext },
                bitrate = measured.bitrateKbps.takeIf { it > 0 } ?: base.bitrate,
                level = actualQuality?.id ?: base.level,
            )
        }
        return LxAttempt(LxResolvedStream(record, quality, stream), downgraded)
    }

    private suspend fun importScript(script: String, sourceUrl: String, replaceId: String? = null): LxSourceRecord {
        val metadata = LxScriptHeaders.parse(script)
        val hash = script.sha256()
        return importMutex.withLock {
            val sourceStore = requireStore()
            if (replaceId != null) require(sourceStore.get(replaceId) != null) { "音源已删除，停止更新" }
            val existing = if (replaceId != null) {
                sourceStore.get(replaceId)
            } else {
                sourceUrl.takeIf { it.isNotBlank() }?.let(sourceStore::findByUrl)
                    ?: sourceStore.records.value.firstOrNull { it.scriptHash == hash }
            }
            if (existing != null && existing.scriptHash == hash && existing.sourceUrl == sourceUrl && replaceId == null) {
                return@withLock existing
            }
            val now = System.currentTimeMillis()
            val candidate = LxSourceRecord(
                id = existing?.id ?: "lx_${UUID.randomUUID().toString().replace("-", "")}",
                name = metadata.name,
                description = metadata.description,
                version = metadata.version,
                author = metadata.author,
                homepage = metadata.homepage,
                sourceUrl = sourceUrl,
                desktop = metadata.desktop,
                scriptHash = hash,
                enabled = existing?.enabled ?: true,
                importedAt = existing?.importedAt ?: now,
                updatedAt = now,
                capabilityVersion = LX_CAPABILITY_SCHEMA_VERSION,
            )
            val capabilities = probeCapabilities(candidate, script)
            val saved = candidate.copy(capabilities = capabilities)
            sourceStore.save(saved, script)
            closeEngine(saved.id)
            bumpGeneration()
            saved
        }
    }

    /** 跑一遍脚本拿到它声明支持的平台和音质；导入、替换和同步写回都要用。 */
    private suspend fun probeCapabilities(record: LxSourceRecord, script: String): Map<String, LxCapability> {
        val engine = newEngine(record, script)
        return try {
            engine.start()
        } finally {
            engine.close()
        }
    }

    private suspend fun engineFor(record: LxSourceRecord): LxScriptEngine {
        engines[record.id]?.takeIf { it.hash == record.scriptHash && !it.engine.isClosed }?.let { return it.engine }
        val mutex = engineLocks.getOrPut(record.id) { Mutex() }
        return mutex.withLock {
            engines[record.id]?.takeIf { it.hash == record.scriptHash && !it.engine.isClosed }?.let { return@withLock it.engine }
            val script = requireStore().readScript(record.id)
            val engine = newEngine(record, script)
            try {
                engine.start()
            } catch (error: Throwable) {
                engine.close()
                throw error
            }
            val current = requireStore().get(record.id)
            if (current == null || current.scriptHash != record.scriptHash || (!current.enabled && record.enabled)) {
                engine.close()
                throw IllegalStateException("音源已在初始化期间被更新或关闭")
            }
            engines.put(record.id, EngineEntry(record.scriptHash, engine))?.takeIf { it.engine != engine }?.engine?.close()
            engine
        }
    }

    private fun newEngine(record: LxSourceRecord, script: String): LxScriptEngine = LxScriptEngine(
        appContext = appContext ?: throw IllegalStateException("自定义音源尚未初始化"),
        sourceId = record.id,
        metadata = LxScriptMetadata(
            record.name,
            record.description,
            record.version,
            record.author,
            record.homepage,
            record.desktop,
        ),
        rawScript = script,
        desktop = record.desktop,
        desktopLibraries = { LxDesktopLibraries.ensure(appContext ?: throw IllegalStateException("自定义音源尚未初始化")) },
        client = client,
        onUpdateNotice = { notice ->
            notices.update { current -> current.filterNot { it.sourceId == notice.sourceId } + notice }
        },
    )

    private suspend fun closeEngine(id: String) {
        val lock = engineLocks[id]
        if (lock == null) {
            engines.remove(id)?.engine?.close()
        } else {
            lock.withLock { engines.remove(id)?.engine?.close() }
        }
    }

    private fun bumpGeneration() {
        configurationGeneration.incrementAndGet()
        synchronized(failedLock) { failedScripts.clear() }
    }

    private suspend fun download(url: String): String = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).header("Accept", "text/javascript,text/plain,*/*").build())
            .execute().use { response ->
                if (!response.isSuccessful) throw IllegalStateException("下载失败：HTTP ${response.code}")
                val body = response.body
                if (body.contentLength() > MAX_SCRIPT_BYTES) throw IllegalStateException("脚本超过 2 MB，无法导入")
                val bytes = body.byteStream().use { input ->
                    val output = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(16 * 1024)
                    var total = 0
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        total += count
                        if (total > MAX_SCRIPT_BYTES) throw IllegalStateException("脚本超过 2 MB，无法导入")
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
                decodeUtf8(bytes)
            }
    }

    private fun normalizeUrl(value: String): String {
        var url = value.trim()
        if (url.isNotBlank() && !url.contains("://")) url = "https://$url"
        require(url.startsWith("https://") || url.startsWith("http://")) { "请输入 HTTP/HTTPS 脚本地址" }
        require(url.length <= 8192) { "脚本地址过长" }
        return url.toHttpUrl().toString()
    }

    private fun requireStore(): LxSourceStore = store ?: throw IllegalStateException("自定义音源尚未初始化")
}

internal fun decodeUtf8(bytes: ByteArray): String = try {
    Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(bytes)).toString()
} catch (_: CharacterCodingException) {
    throw IllegalArgumentException("脚本必须使用 UTF-8 编码")
}

internal fun String.sha256(): String = MessageDigest.getInstance("SHA-256").digest(toByteArray(Charsets.UTF_8))
    .joinToString("") { "%02x".format(it) }
