package com.mytv.mymusic.aggregate

import com.mytv.mymusic.data.ListeningMode
import com.mytv.mymusic.data.Song
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

object AggregateFeedMetadata {
    const val SESSION = "aggregate_listening_mode"
    const val PROVIDER = "recommendation_provider"
    const val MODE = "recommendation_mode"
    const val NAME = "recommendation_name"

    private val preservedKeys = setOf(SESSION, PROVIDER, MODE, NAME, "listening_mode")

    /** 换播放音源时只带上推荐流归属，避免把旧音源的地址或凭据泄漏到新歌曲。 */
    fun preserve(original: Song, resolved: Song): Song = resolved.copy(
        extra = resolved.extra + original.extra.filterKeys { it in preservedKeys },
    )
}

internal data class AggregateSourceBatch(
    val providerId: String,
    val songs: List<Song> = emptyList(),
    val error: String = "",
)

/** 各源并发且独立超时；先到的可以用于起播，取消会话时不把取消误写成来源失败。 */
internal fun aggregateSourceBatches(
    selection: Map<String, String>,
    timeoutMs: Long = 12_000L,
    fetch: suspend (providerId: String, modeId: String) -> List<Song>,
) = channelFlow {
    for ((providerId, modeId) in selection) launch {
        val batch = try {
            val songs = withTimeoutOrNull(timeoutMs) { fetch(providerId, modeId) }
            when {
                songs == null -> AggregateSourceBatch(providerId, error = "请求超时")
                songs.isEmpty() -> AggregateSourceBatch(providerId, error = "暂时没有推荐歌曲")
                else -> AggregateSourceBatch(providerId, songs)
            }
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            AggregateSourceBatch(providerId, error = error.message ?: "推荐暂不可用")
        }
        send(batch)
    }
}

/** 多来源轮询时保留各自顺序，并只删除有充分证据确认相同的录音。 */
object AggregateFeedMixer {
    private val providers = listOf("netease", "soda", "migu")

    fun interleave(
        batches: List<List<Song>>,
        known: List<Song> = emptyList(),
    ): List<Song> {
        val accepted = mutableListOf<Song>()
        val seenKeys = known.mapTo(mutableSetOf()) { it.key }
        // 长时间漫游时历史会增长，同一首只归一化一次，并只比较同标题候选。
        val recordings = mutableMapOf<String, MutableList<NormalizedTrack>>()
        fun normalized(song: Song) = song.takeIf { !it.isLive && it.name.isNotBlank() }?.let { TrackNormalizer.normalize(it) }
        fun remember(track: NormalizedTrack) { recordings.getOrPut(track.titleKey) { mutableListOf() }.add(track) }
        known.mapNotNull(::normalized).forEach(::remember)
        val depth = batches.maxOfOrNull { it.size } ?: 0
        for (index in 0 until depth) {
            for (batch in batches) {
                val song = batch.getOrNull(index) ?: continue
                if (!seenKeys.add(song.key)) continue
                val track = normalized(song)
                if (track != null && recordings[track.titleKey].orEmpty().any { TrackMatcher.sameRecording(it, track) }) continue
                accepted += song
                track?.let(::remember)
            }
        }
        return accepted
    }

    /** 只清理当前曲目之后尚未播放的本聚合流曲目，其他队列项由调用方原样保留。 */
    fun tailRemovalIndices(
        queue: List<Song>,
        currentIndex: Int,
        replace: Boolean,
        shuffled: Boolean,
        playedKeys: Set<String>,
        feedId: String,
    ): List<Int> {
        if (!replace || shuffled || currentIndex !in queue.indices) return emptyList()
        return queue.indices.drop(currentIndex + 1).filter { index ->
            val song = queue[index]
            song.extra[AggregateFeedMetadata.SESSION] == feedId && song.key !in playedKeys
        }
    }

    /** 默认只勾选网易云默认私人漫游和汽水的第一项推荐偏好。 */
    fun defaultSelection(modes: Map<String, List<ListeningMode>>): Map<String, String> = buildMap {
        modes["netease"].orEmpty().firstOrNull { it.id == "fm:DEFAULT" }
            ?.let { put("netease", it.id) }
        modes["soda"].orEmpty().firstOrNull { it.group == "推荐" }
            ?.let { put("soda", it.id) }
    }

    /** 固定平台顺序输出有效选择，空模式不参与启动。 */
    fun cleanSelection(selection: Map<String, String>): Map<String, String> = buildMap {
        providers.forEach { provider ->
            selection[provider]?.takeIf { it.isNotBlank() }?.let { put(provider, it) }
        }
    }
}
