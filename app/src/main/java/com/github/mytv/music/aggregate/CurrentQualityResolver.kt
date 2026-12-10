package com.github.mytv.music.aggregate

import com.github.mytv.music.data.MusicRepository
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.lx.LxPlatform
import com.github.mytv.music.data.native.AudioQuality
import com.github.mytv.music.data.native.AudioQualityOption
import com.github.mytv.music.data.native.MeasuredStream
import com.github.mytv.music.data.native.PlayableStream
import com.github.mytv.music.data.native.StreamMeter
import com.github.mytv.music.data.native.inferAudioQuality
import com.github.mytv.music.data.native.toAudioQuality
import com.github.mytv.music.playback.ActualAudioFormat
import com.github.mytv.music.playback.inferQuality
import com.github.mytv.music.playback.qualityExt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.util.Collections

/** 当前来源里一条已经取到地址的流。探测地址只用于展示；选中后还会按同一来源和档位准备播放。 */
data class ResolvedStreamOption(
    val id: String,
    val requested: AudioQuality,
    val actual: AudioQuality,
    val label: String,
    val song: Song,
    val stream: PlayableStream,
    val resolvedAt: Long,
    val isDefault: Boolean = false,
)

/** 只在 ViewModel 内存里保存。open 只控制面板，不影响后台正在完成的切档。 */
data class QualityPickerState(
    val open: Boolean = false,
    val queueId: Int = 0,
    val index: Int = -1,
    val mediaId: String = "",
    val sourceKey: String = "",
    val track: CanonicalTrack? = null,
    val source: TrackSource? = null,
    val defaultOption: ResolvedStreamOption? = null,
    val options: List<ResolvedStreamOption> = emptyList(),
    val currentId: String = "",
    val loading: Boolean = false,
    val resolved: Boolean = false,
    val switchingId: String = "",
    val error: String = "",
    val generation: Int = 0,
) {
    val currentOption: ResolvedStreamOption?
        get() = options.firstOrNull { it.id == currentId } ?: defaultOption

    fun matches(queueId: Int, mediaId: String, sourceKey: String): Boolean =
        this.queueId == queueId && this.mediaId == mediaId && this.sourceKey == sourceKey
}

/**
 * 当前曲音质：平台能力表只提供候选，真正的列表必须逐曲取流成功后才保留。
 * 这里不调用 SourceResolver，因此没有自动匹配、锁档回 Auto 或跨平台故障转移。
 */
class CurrentQualityResolver(
    private val repository: MusicRepository,
    private val cookies: () -> Map<String, String>,
    private val workDir: () -> File,
    private val timeoutMs: Long = 8_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    /** 面板每一行都按播放地址实测格式与码率；不注入时（单测）沿用平台声明值。 */
    private val meter: StreamMeter? = null,
) {
    fun defaultOption(
        source: TrackSource,
        currentSong: Song,
        requested: AudioQuality,
        preview: Boolean,
        decoded: ActualAudioFormat? = null,
    ): ResolvedStreamOption {
        val hasMetadata = currentSong.bitrate > 0 || currentSong.ext.equals("flac", true) || currentSong.ext.equals("wav", true)
        val inferred = inferAudioQuality("", currentSong.ext, currentSong.bitrate, emptyMap())
        val declared = AudioQuality.normalize(source.actualQuality)?.takeUnless { it == AudioQuality.Auto }
        // 播放器报上来的真实格式优先；歌曲元数据只是标称值，洛雪这类源经常标得比实际流高
        val measured = decoded?.inferQuality()
        val actual = when {
            preview -> AudioQuality.Preview
            measured != null -> measured
            declared != null -> declared
            hasMetadata -> inferred
            requested != AudioQuality.Auto -> requested
            else -> inferred
        }
        val stream = PlayableStream(
            url = currentSong.url,
            ext = decoded?.qualityExt.orEmpty().ifBlank { currentSong.ext },
            bitrate = decoded?.bitrateKbps?.takeIf { it > 0 } ?: currentSong.bitrate,
            level = actual.id,
            preview = preview,
            extra = currentSong.extra,
        )
        return ResolvedStreamOption(
            id = qualitySourceKey(source) + "|default",
            requested = requested,
            actual = actual,
            label = actual.displayLabel,
            song = currentSong,
            stream = stream,
            resolvedAt = clock(),
            isDefault = true,
        )
    }

    suspend fun resolve(
        track: CanonicalTrack,
        source: TrackSource,
        default: ResolvedStreamOption,
        allowPreview: Boolean,
    ): List<ResolvedStreamOption> {
        val startedAt = clock()
        val candidates = withTimeoutOrNull(timeoutMs) {
            runCatching { candidateOptions(track, source) }.getOrElse { error ->
                if (error is CancellationException) throw error
                emptyList()
            }
        }.orEmpty()
            .filter { it.value != AudioQuality.Auto }
            .filter { it.value != AudioQuality.Preview || allowPreview || default.actual == AudioQuality.Preview }
            .distinctBy { it.value }
        if (candidates.isEmpty()) return listOf(default)

        val ladder = runCatching { com.github.mytv.music.data.native.AudioQualityLadder.of(candidates) }.getOrNull()
        val found = Collections.synchronizedList(mutableListOf<ResolvedStreamOption>())
        val remaining = (timeoutMs - (clock() - startedAt)).coerceAtLeast(1L)
        val semaphore = Semaphore(2)
        withTimeoutOrNull(remaining) {
            coroutineScope {
                candidates.map { candidate ->
                    async {
                        semaphore.withPermit {
                            probe(track, source, candidate, allowPreview, ladder)?.let(found::add)
                        }
                    }
                }.awaitAll()
            }
        }
        return mergeOptions(default, candidates, found)
    }

    /** 点中后才做解密、清单落盘等完整准备；旧流在此期间继续播放。 */
    suspend fun prepare(
        track: CanonicalTrack,
        source: TrackSource,
        option: ResolvedStreamOption,
    ): ResolvedStreamOption {
        val custom = source.providerId == LxPlatform.PROVIDER_ID
        val cookie = cookies()[source.providerId].orEmpty()
        val resolvedSong: Song
        val stream: PlayableStream
        if (custom) {
            val result = repository.playableLxStream(customSongs(track, source), option.requested)
                ?: throw IllegalStateException("当前自定义音源没有返回这一档")
            resolvedSong = result.song
            stream = result.stream
        } else {
            resolvedSong = source.song
            // Auto 也不能让 NativeProvider 默认实现复用列表里的旧 URL；过期恢复必须重新取当前来源。
            stream = repository.playableStream(source.song.copy(url = ""), cookie, workDir(), option.requested)
        }
        if (stream.url.isBlank()) throw IllegalStateException("这一档没有返回播放地址")
        val actual = AudioQuality.normalize(stream.level)?.takeUnless { it == AudioQuality.Auto } ?: option.actual
        return option.copy(
            actual = actual,
            label = if (actual == option.actual) option.label else actual.displayLabel,
            song = resolvedSong,
            stream = stream.copy(level = actual.id),
            resolvedAt = clock(),
        )
    }

    private suspend fun candidateOptions(track: CanonicalTrack, source: TrackSource): List<AudioQualityOption> {
        if (source.providerId == LxPlatform.PROVIDER_ID) return LX_QUALITY_CANDIDATES
        return repository.availableQualityOptions(source.providerId, cookies()[source.providerId].orEmpty())
    }

    private suspend fun probe(
        track: CanonicalTrack,
        source: TrackSource,
        candidate: AudioQualityOption,
        allowPreview: Boolean,
        ladder: com.github.mytv.music.data.native.AudioQualityLadder?,
    ): ResolvedStreamOption? {
        val custom = source.providerId == LxPlatform.PROVIDER_ID
        val resolvedSong: Song
        val stream: PlayableStream
        try {
            if (custom) {
                val result = repository.playableLxStream(customSongs(track, source), candidate.value) ?: return null
                resolvedSong = result.song
                stream = result.stream
            } else {
                resolvedSong = source.song
                stream = repository.probeStream(
                    source.song,
                    cookies()[source.providerId].orEmpty(),
                    workDir(),
                    candidate.value,
                )
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            return null
        }
        if (stream.url.isBlank()) return null
        if (stream.preview && !allowPreview) return null
        val claimed = AudioQuality.normalize(stream.level)?.takeUnless { it == AudioQuality.Auto } ?: candidate.value
        // 平台/脚本给的档名只是它自己说的：逐档实测文件头和码率，实测优先
        val measured = if (meter != null && !stream.preview) {
            try {
                meter.measure(stream.url, resolvedSong.duration.takeIf { it > 0 } ?: source.song.duration)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                null
            }
        } else {
            null
        }
        val actual = measured?.measurementQuality(claimed) ?: claimed
        if (ladder?.atLeast(actual, candidate.value) == false) return null
        val label = if (actual == candidate.value) candidate.label else actual.displayLabel
        val resolvedStream = measured?.let {
            stream.copy(
                ext = it.ext.ifBlank { stream.ext },
                bitrate = it.bitrateKbps.takeIf { value -> value > 0 } ?: stream.bitrate,
            )
        } ?: stream
        return ResolvedStreamOption(
            id = qualitySourceKey(source) + "|" + candidate.value.id,
            requested = candidate.value,
            actual = actual,
            label = label,
            song = resolvedSong,
            stream = resolvedStream.copy(level = actual.id),
            resolvedAt = clock(),
        )
    }

    /** 杜比/全景声类档位本身就是有损容器，码率不能把它降成普通档；其余档位一律以实测为准。 */
    private fun MeasuredStream.measurementQuality(claimed: AudioQuality): AudioQuality? =
        if (claimed in IMMERSIVE_QUALITIES) null else toAudioQuality()

    private fun mergeOptions(
        default: ResolvedStreamOption,
        candidates: List<AudioQualityOption>,
        found: List<ResolvedStreamOption>,
    ): List<ResolvedStreamOption> {
        val merged = LinkedHashMap<AudioQuality, ResolvedStreamOption>()
        merged[default.actual] = default
        found.forEach { option ->
            val existing = merged[option.actual]
            when {
                existing == null -> merged[option.actual] = option
                existing.isDefault -> merged[option.actual] = existing.copy(label = option.label, requested = option.requested)
            }
        }
        val rank = candidates.mapIndexed { index, option -> option.value to index }.toMap()
        return merged.values.sortedWith(
            compareBy<ResolvedStreamOption> { rank[it.actual] ?: Int.MAX_VALUE - 1 }
                .thenByDescending { it.stream.bitrate },
        )
    }

    private fun customSongs(track: CanonicalTrack, source: TrackSource): List<Song> {
        val songs = track.sources.asSequence()
            .filter { repository.supportsCustomSource(it.providerId) }
            .sortedWith(compareByDescending<TrackSource> { it.matchScore }.thenByDescending { it.song.bitrate })
            .distinctBy { it.song.key }
            .map { it.song }
            .toList()
        return songs.ifEmpty { listOf(source.song) }
    }

    companion object {
        fun qualitySourceKey(source: TrackSource): String =
            source.providerId + ":" + source.resolutionKey.ifBlank { source.song.key }

        private val IMMERSIVE_QUALITIES = setOf(
            AudioQuality.Spatial,
            AudioQuality.Vivid,
            AudioQuality.Atmos,
            AudioQuality.Atmos51,
        )

        private val LX_QUALITY_CANDIDATES = listOf(
            AudioQualityOption(AudioQuality.Master, AudioQuality.Master.displayLabel),
            AudioQualityOption(AudioQuality.Atmos, AudioQuality.Atmos.displayLabel),
            AudioQualityOption(AudioQuality.HiRes, AudioQuality.HiRes.displayLabel),
            AudioQualityOption(AudioQuality.Lossless, AudioQuality.Lossless.displayLabel),
            AudioQualityOption(AudioQuality.High, AudioQuality.High.displayLabel),
            AudioQualityOption(AudioQuality.Higher, AudioQuality.Higher.displayLabel),
            AudioQualityOption(AudioQuality.Standard, AudioQuality.Standard.displayLabel),
        )
    }
}
