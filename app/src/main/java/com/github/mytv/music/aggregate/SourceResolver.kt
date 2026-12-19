package com.github.mytv.music.aggregate

import com.github.mytv.music.AppLog
import com.github.mytv.music.data.MusicRepository
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.local.LOCAL_SOURCE
import com.github.mytv.music.data.lx.LxPlatform
import com.github.mytv.music.data.native.AudioQuality
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.LinkedHashMap

class SourceResolver(
    private val repository: MusicRepository,
    private val cookies: () -> Map<String, String>,
    private val settings: () -> AggregationSettings,
    private val workDir: () -> File,
    /** 播放音质偏好；换源解析和播放取流都要按它取，选了无损就不能偷偷给 128k。 */
    private val quality: () -> AudioQuality = { AudioQuality.Auto },
) {
    private data class CachedUrl(
        val url: String,
        val preview: Boolean,
        val at: Long,
        val ext: String = "",
        val bitrate: Int = 0,
        val extra: Map<String, String> = emptyMap(),
        /** 这条地址实际对应的档位；锁档失败回退 Auto 后不能继续记成用户请求的高档。 */
        val quality: String = AudioQuality.Auto.id,
        val actualQuality: String = "",
        val generation: Long = 0,
        /** 洛雪实际命中的歌曲可能与列表展示用的锚点歌曲不同。 */
        val song: Song? = null,
    )

    private data class CachedFailure(val at: Long, val generation: Long)

    private val urlCache = object : LinkedHashMap<String, CachedUrl>(32, 0.75f, true) {}
    private val negativeCache = object : LinkedHashMap<String, CachedFailure>(32, 0.75f, true) {}
    private val lock = Any()

    fun buildPolicy(track: CanonicalTrack, pinnedProvider: String? = null): SourcePolicy {
        val current = settings()
        val available = buildList {
            track.sources.mapTo(this) { it.providerId }
            if (lxCandidates(track).isNotEmpty()) add(LxPlatform.PROVIDER_ID)
        }.distinct()
        val pinned = pinnedProvider
            ?: current.pinnedProvider.takeIf { current.playbackMode == PlaybackMode.Pinned }
        // 自动播放只允许已启用的音乐源；用户显式固定的平台和本地源永远允许
        val allowed = (available.filter { it in current.enabledProviders } + listOfNotNull(pinned) + LOCAL_SOURCE).toSet()
        return SourcePolicy(
            mode = current.playbackMode,
            priority = current.playbackOrder(available, track.sources.firstOrNull()?.providerId, pinned),
            pinnedProvider = pinned,
            allowPreview = current.allowPreview,
            allowedProviders = allowed,
        )
    }

    fun orderCandidates(
        track: CanonicalTrack,
        pinnedProvider: String?,
        excludeProviders: Set<String>,
        policy: SourcePolicy,
    ): List<TrackSource> {
        val cookieMap = cookies()
        val pinned = pinnedProvider ?: policy.pinnedProvider
        val allowed = policy.allowedProviders
        val nativeSources = track.sources
            .filterNot { it.providerId in excludeProviders }
            .filter { allowed == null || it.providerId in allowed || it.providerId == pinned }
        // 洛雪伪源只有被允许（或用户显式固定）时才合成：有候选不等于能用
        val lxAllowed = allowed == null || LxPlatform.PROVIDER_ID in allowed || pinned == LxPlatform.PROVIDER_ID
        val sources = nativeSources + listOfNotNull(unifiedLxSource(track, excludeProviders).takeIf { lxAllowed })
        val statuses = sources.associateWith { availabilityOf(it, cookieMap[it.providerId].orEmpty()) }
        // 手写策略没给顺序时沿用 sources 顺序；buildPolicy 生成的策略不这样回落，免得把未启用的平台带回来
        val priority = if (policy.priority.isEmpty() && allowed == null) {
            sources.map { it.providerId }.distinct()
        } else {
            policy.priority
        }
        fun priorityIndex(source: TrackSource): Int {
            val index = priority.indexOf(source.providerId)
            return if (index < 0) Int.MAX_VALUE else index
        }

        val pinnedSources = sources.filter { source ->
            source.providerId == pinned && statuses[source] != Availability.Unavailable
        }
        // 「按音质」和「首选平台」的备选排序：已启用的平台里挑码率最高的。没报码率的平台不参与比大小，
        // 按用户排的顺序跟在已知码率的候选后面——既不能把「未知」当成最差，也不能让它插到已知码率前面。
        // 「按顺序」模式相反：严格按用户排的顺序走，码率不参与跨平台比较。
        val byQuality = compareBy<TrackSource> { if (it.song.bitrate > 0) 0 else 1 }
            .thenByDescending { it.song.bitrate.coerceAtLeast(0) }
            .thenByDescending { it.matchScore }
            .thenBy { priorityIndex(it) }
        val byOrder = compareBy<TrackSource> { priorityIndex(it) }.thenByDescending { it.matchScore }
        val full = sources.filter { source ->
            val status = statuses.getValue(source)
            val custom = source.providerId == LxPlatform.PROVIDER_ID
            source.providerId != pinned &&
                status != Availability.Unavailable &&
                !(status == Availability.VipOnly && cookieMap[source.providerId].isNullOrBlank() && !custom) &&
                (status != Availability.PreviewOnly || custom)
        }.sortedWith(if (policy.mode == PlaybackMode.Priority) byOrder else byQuality)
        val preview = sources.filter { source ->
            source.providerId != pinned &&
                statuses.getValue(source) == Availability.PreviewOnly &&
                source.providerId != LxPlatform.PROVIDER_ID &&
                policy.allowPreview
        }.sortedWith(if (policy.mode == PlaybackMode.Priority) byOrder else byQuality)
        return (pinnedSources + full + preview).distinctBy { it.resolutionKey.ifBlank { it.song.key } }
    }

    /** 一个洛雪候选代表整个脚本集合；锚点只用于列表展示，实际歌曲由脚本解析结果决定。 */
    private fun unifiedLxSource(track: CanonicalTrack, excludeProviders: Set<String>): TrackSource? {
        if (LxPlatform.PROVIDER_ID in excludeProviders) return null
        val candidates = lxCandidates(track)
        val anchor = candidates.firstOrNull() ?: return null
        return anchor.copy(
            providerId = LxPlatform.PROVIDER_ID,
            providerName = LxPlatform.PROVIDER_NAME,
            availability = Availability.Playable,
            isPreview = false,
            // 候选指纹进缓存键：expand 补配出新平台变体后要能重新尝试洛雪，别被旧负缓存挡住
            resolutionKey = "${LxPlatform.PROVIDER_ID}:${track.id}:" +
                candidates.map { it.song.key }.sorted().joinToString(","),
        )
    }

    /** 能交给洛雪脚本处理的平台变体；脚本能不能播与原生源当前的可用性无关，不在这里过滤。 */
    private fun lxCandidates(track: CanonicalTrack): List<TrackSource> =
        track.sources.asSequence()
            .filter { repository.supportsCustomSource(it.providerId) }
            .sortedWith(compareByDescending<TrackSource> { it.matchScore }.thenByDescending { it.song.bitrate })
            .distinctBy { it.song.key }
            .toList()

    suspend fun resolve(
        track: CanonicalTrack,
        pinnedProvider: String? = null,
        excludeProviders: Set<String> = emptySet(),
        policy: SourcePolicy = buildPolicy(track, pinnedProvider),
    ): Resolution {
        val ordered = orderCandidates(track, pinnedProvider, excludeProviders, policy)
        val attempts = mutableListOf<Attempt>()
        val cookieMap = cookies()
        val explicitProvider = pinnedProvider ?: policy.pinnedProvider
        val customGeneration = repository.customSourceGeneration()
        // Lazy：串行路径一个候选都不走洛雪时不该白算一遍
        val customSongs = lazy { lxCandidates(track).map { it.song } }

        // 「按音质」要的是所有平台里码率最高的那个：串行会把第一个能响的当结果，
        // 哪怕后面的平台能给更高音质，所以并发问遍所有候选再挑
        if (policy.mode == PlaybackMode.Auto) {
            return resolveByQuality(track, ordered, policy, explicitProvider, cookieMap, customGeneration, customSongs)
        }
        // 「按顺序」「首选平台」顺序敏感：第一个能响的就用，提前返回也最快
        for (source in ordered) {
            when (val probe = probeSource(track, source, policy, explicitProvider, cookieMap, customGeneration, customSongs)) {
                is Probe.Ready -> return Resolution.Ready(probe.source, probe.url, probe.preview, probe.resolvedAt)
                is Probe.Skipped -> attempts += Attempt(source, probe.reason)
            }
        }

        val deepLink = track.sources.firstOrNull { it.song.link.isNotBlank() }?.song?.link.orEmpty()
        return Resolution.None(attempts, deepLink)
    }

    /**
     * 「按音质」：并发问遍所有候选，拿实际码率挑最高的。串行会把第一个能响的当结果，
     * 哪怕后面的平台能给更高音质。缓存命中的不重复发请求，按已知码率参与竞争；
     * 显式指定的平台仍然优先，码率竞争只在不指定时才有意义。洛雪伪源同样参与——
     * 脚本能给更高码率时没理由不用它，并发也不会让总耗时超过最慢的那个。
     */
    private suspend fun resolveByQuality(
        track: CanonicalTrack,
        ordered: List<TrackSource>,
        policy: SourcePolicy,
        explicitProvider: String?,
        cookieMap: Map<String, String>,
        customGeneration: Long,
        customSongs: Lazy<List<Song>>,
    ): Resolution = coroutineScope {
        val startedAt = System.currentTimeMillis()
        val probes = ordered.map { source ->
            source to async { probeSource(track, source, policy, explicitProvider, cookieMap, customGeneration, customSongs) }
        }
        // 洛雪伪源跑的是脚本，单个脚本 15 秒、整轮 30 秒才判超时。原生候选已经有能放的地址时，
        // 不能让每首歌都陪着慢脚本干等（#138：开着洛雪「播放全部」半天不响）——脚本从起跑算最多
        // 再给 CUSTOM_QUALITY_WAIT_MS 去抢更高码率，过时不候；原生全都不行时脚本是唯一指望，照常等完。
        // 用户点名要洛雪的（换源面板里选了它）不在此列，等多久都是他要的
        val (custom, native) = probes.partition { it.first.providerId == LxPlatform.PROVIDER_ID }
        native.map { it.second }.awaitAll()
        val nativeReady = native.any { (_, probe) -> probe.await() is Probe.Ready }
        if (nativeReady && custom.isNotEmpty() && explicitProvider != LxPlatform.PROVIDER_ID) {
            val remaining = CUSTOM_QUALITY_WAIT_MS - (System.currentTimeMillis() - startedAt)
            if (remaining > 0) withTimeoutOrNull(remaining) { custom.map { it.second }.awaitAll() }
            custom.forEach { (_, probe) -> if (!probe.isCompleted) probe.cancel() }
        }
        val attempts = mutableListOf<Attempt>()
        val ready = mutableListOf<Probe.Ready>()
        for ((source, deferred) in probes) {
            if (deferred.isCancelled) {
                AppLog.d("SourceResolver", "洛雪取流较慢《${track.title}》：已有其他平台可播，不再等脚本")
                attempts += Attempt(source, "脚本取流较慢，已先用其他平台")
                continue
            }
            when (val probe = deferred.await()) {
                is Probe.Skipped -> attempts += Attempt(source, probe.reason)
                is Probe.Ready -> ready += probe
            }
        }
        val deepLink = track.sources.firstOrNull { it.song.link.isNotBlank() }?.song?.link.orEmpty()
        // 码率相同看匹配度，还相同就沿用候选顺序——并发前的排列顺序就是排好的顺序
        val best = ready.firstOrNull { it.source.providerId == explicitProvider }
            ?: ready.maxWithOrNull(compareBy({ it.source.song.bitrate }, { it.source.matchScore }))
        best?.let { Resolution.Ready(it.source, it.url, it.preview, it.resolvedAt) }
            ?: Resolution.None(attempts, deepLink)
    }

    /** 单个候选探一次的结果：拿到了可用地址，或者因为某个原因跳过。 */
    private sealed class Probe {
        data class Ready(
            val source: TrackSource,
            val url: String,
            val preview: Boolean,
            val resolvedAt: Long,
        ) : Probe()

        data class Skipped(val reason: String) : Probe()
    }

    /**
     * 对单个候选探一次：可用性、地址缓存、负缓存、取流、锁档回退、试听判定都在这里。
     * 串行路径命中即返回；并发路径收集全部结果后挑码率最高的。
     */
    private suspend fun probeSource(
        track: CanonicalTrack,
        source: TrackSource,
        policy: SourcePolicy,
        explicitProvider: String?,
        cookieMap: Map<String, String>,
        customGeneration: Long,
        customSongs: Lazy<List<Song>>,
    ): Probe {
        val cookie = cookieMap[source.providerId].orEmpty()
        val custom = source.providerId == LxPlatform.PROVIDER_ID
        val status = availabilityOf(source, cookie)
        if (status == Availability.Unavailable) return Probe.Skipped("不可用")
        if (status == Availability.VipOnly && cookie.isBlank() && !custom) return Probe.Skipped("需要登录或会员")
        val explicit = source.providerId == explicitProvider
        if ((status == Availability.PreviewOnly || source.isPreview) && !policy.allowPreview && !explicit && !custom) {
            return Probe.Skipped("仅提供试听")
        }

        val now = System.currentTimeMillis()
        val cacheKey = source.resolutionKey.ifBlank { source.song.key }
        val cached = synchronized(lock) { urlCache[cacheKey] }
        // 换过音质偏好就不能复用旧地址：用户选了无损，缓存里那条 128k 必须作废
        val qualityId = quality().id
        if (cached != null && cached.quality == qualityId && cached.generation == customGeneration && now - cached.at < URL_TTL_MS) {
            // 汽水这类取流后才知道是试听的源，缓存里带着试听标记：同样受「允许试听」约束
            if (cached.preview && !policy.allowPreview && !explicit) {
                AppLog.d("SourceResolver", "跳过试听《${track.title}》：${source.providerName}（缓存）")
                return Probe.Skipped("仅提供试听")
            }
            val cachedSource = source.copy(song = if (custom) cached.song ?: source.song else source.song, isPreview = cached.preview)
                .withQuality(cached.ext, cached.bitrate, cached.extra, cached.actualQuality)
            return Probe.Ready(cachedSource, cached.url, cached.preview, cached.at)
        }
        if (cached != null) synchronized(lock) { urlCache.remove(cacheKey) }

        val cachedFailure = synchronized(lock) { negativeCache[cacheKey] }
        // 洛雪脚本失败多半是临时性风控/上游抖动：负缓存短一些，兜底能尽快重试
        val negativeTtl = if (custom) CUSTOM_NEGATIVE_TTL_MS else NEGATIVE_TTL_MS
        if (cachedFailure != null && cachedFailure.generation == customGeneration && now - cachedFailure.at < negativeTtl) {
            return Probe.Skipped("近期解析失败")
        }

        var failure: Throwable? = null
        var resolvedSong = source.song
        var fellBackToAuto = false
        var stream = runCatching {
            if (custom) {
                val result = repository.playableLxStream(customSongs.value, quality())
                resolvedSong = result?.song ?: source.song
                result?.stream
            } else {
                repository.playableStream(source.song, cookie, workDir(), quality())
            }
        }.onFailure {
            if (it is CancellationException) throw it
            failure = it
        }.getOrNull()
        if (stream?.url.isNullOrBlank() && quality() != AudioQuality.Auto) {
            // 用户锁了音质而这个平台给不了（没上架无损、账号没会员）：退回自动档再取一次，
            // 宁可降档也要让这首歌响，不能因为一个音质偏好就整首播不出来。
            fellBackToAuto = true
            stream = runCatching {
                if (custom) {
                    val result = repository.playableLxStream(customSongs.value, AudioQuality.Auto)
                    resolvedSong = result?.song ?: source.song
                    result?.stream
                } else {
                    repository.playableStream(source.song, cookie, workDir(), AudioQuality.Auto)
                }
            }.onFailure {
                if (it is CancellationException) throw it
            }.getOrNull()
        }
        val url = stream?.url.orEmpty()
        if (url.isBlank()) {
            // 洛雪是「换源点了却回退」的主要出处，失败原因要进应用内日志，用户导日志时能看见
            if (custom) {
                val reason = repository.customSourceFailure().ifBlank { failure?.message.orEmpty() }
                AppLog.w("SourceResolver", "洛雪取流失败《${track.title}》：${reason.take(300)}")
            }
            synchronized(lock) {
                negativeCache[cacheKey] = CachedFailure(System.currentTimeMillis(), customGeneration)
            }
            val reason = failure?.message
                ?.takeIf { source.providerId == "soda" && it.contains("签名器") }
                ?.substringBefore("\n")
                ?: "没有返回播放地址"
            return Probe.Skipped(reason)
        }
        val fromCustom = custom || stream?.extra?.containsKey("lx_source") == true
        val preview = if (fromCustom) stream?.preview == true else {
            source.isPreview || stream?.preview == true || isPreviewSource(source.providerId, source.song)
        }
        val actualQuality = stream?.level?.let { AudioQuality.normalize(it) }
        val cachedQuality = when {
            fellBackToAuto -> AudioQuality.Auto.id
            qualityId != AudioQuality.Auto.id && actualQuality != null && actualQuality != AudioQuality.Auto ->
                actualQuality.id
            else -> qualityId
        }
        val resolvedSource = source.copy(song = resolvedSong, isPreview = preview).withQuality(
            stream?.ext.orEmpty(),
            stream?.bitrate ?: 0,
            stream?.extra.orEmpty(),
            stream?.level.orEmpty().ifBlank { actualQuality?.id.orEmpty() },
        )
        synchronized(lock) {
            urlCache[cacheKey] = CachedUrl(
                url = url,
                preview = preview,
                at = System.currentTimeMillis(),
                ext = resolvedSource.song.ext,
                bitrate = resolvedSource.song.bitrate,
                extra = stream?.extra.orEmpty(),
                quality = cachedQuality,
                actualQuality = resolvedSource.actualQuality,
                generation = customGeneration,
                song = resolvedSong,
            )
        }
        // 地址拿到了但只是片段，而设置里不允许试听：当没有可用地址，继续试下一个平台；
        // 缓存里留着这份试听地址，用户打开「允许试听」后可以直接复用
        if (preview && !policy.allowPreview && !explicit) {
            AppLog.d("SourceResolver", "跳过试听《${track.title}》：${source.providerName}")
            return Probe.Skipped("仅提供试听")
        }
        if (custom) {
            AppLog.d("SourceResolver", "洛雪取流成功《${track.title}》：${stream?.extra?.get("lx_source").orEmpty()}")
        }
        return Probe.Ready(resolvedSource, url, preview, System.currentTimeMillis())
    }

    private fun TrackSource.withQuality(
        ext: String,
        bitrate: Int,
        extra: Map<String, String> = emptyMap(),
        actualQuality: String = "",
    ): TrackSource = copy(
        song = song.withQuality(ext, bitrate, extra),
        actualQuality = actualQuality.ifBlank { this.actualQuality },
    )

    private fun Song.withQuality(ext: String, bitrate: Int, extra: Map<String, String> = emptyMap()): Song {
        val resolvedExt = ext.ifBlank { this.ext }
        val resolvedBitrate = bitrate.takeIf { it > 0 } ?: this.bitrate
        val resolvedExtra = this.extra.filterKeys { !it.startsWith("lx_") } + extra
        return if (resolvedExt == this.ext && resolvedBitrate == this.bitrate && resolvedExtra == this.extra) this
        else copy(ext = resolvedExt, bitrate = resolvedBitrate, extra = resolvedExtra)
    }

    fun invalidate(source: TrackSource) {
        val cacheKey = source.resolutionKey.ifBlank { source.song.key }
        synchronized(lock) {
            urlCache.remove(cacheKey)
            negativeCache.remove(cacheKey)
        }
    }

    fun clearCache() {
        synchronized(lock) {
            urlCache.clear()
            negativeCache.clear()
        }
    }

    private companion object {
        const val URL_TTL_MS = 3 * 60_000L
        const val NEGATIVE_TTL_MS = 10 * 60_000L
        const val CUSTOM_NEGATIVE_TTL_MS = 60_000L

        /** 「按音质」时原生已有可播地址，洛雪脚本从起跑算最多再等这么久；正常脚本几秒就回。 */
        const val CUSTOM_QUALITY_WAIT_MS = 5_000L
    }
}
