package com.github.mytv.music.aggregate

import com.github.mytv.music.data.ListeningMode
import com.github.mytv.music.data.Song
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
    /** 固定交错顺序；权重只改变每个来源每轮取几首，不改变平台先后。 */
    private val providers = listOf("netease", "soda", "qq", "migu")

    /**
     * [weights] 与 [batches] 一一对应：权重 2 表示这一轮连续取 2 首。
     * 去重跳过的候选不占配额，尽量凑够权重对应的首数。
     */
    fun interleave(
        batches: List<List<Song>>,
        known: List<Song> = emptyList(),
        weights: List<Int> = emptyList(),
    ): List<Song> {
        val accepted = mutableListOf<Song>()
        val seenKeys = known.mapTo(mutableSetOf()) { it.key }
        // 长时间漫游时历史会增长，同一首只归一化一次，并只比较同标题候选。
        val recordings = mutableMapOf<String, MutableList<NormalizedTrack>>()
        fun normalized(song: Song) = song.takeIf { !it.isLive && it.name.isNotBlank() }?.let { TrackNormalizer.normalize(it) }
        fun remember(track: NormalizedTrack) { recordings.getOrPut(track.titleKey) { mutableListOf() }.add(track) }
        known.mapNotNull(::normalized).forEach(::remember)
        val cursors = IntArray(batches.size)
        var progressed = true
        while (progressed) {
            progressed = false
            for (index in batches.indices) {
                var taken = 0
                val quota = (weights.getOrNull(index) ?: 1).coerceIn(1, 3)
                while (taken < quota) {
                    val song = batches[index].getOrNull(cursors[index]) ?: break
                    cursors[index]++
                    if (!seenKeys.add(song.key)) continue
                    val track = normalized(song)
                    if (track != null && recordings[track.titleKey].orEmpty().any { TrackMatcher.sameRecording(it, track) }) continue
                    accepted += song
                    track?.let(::remember)
                    taken++
                    progressed = true
                }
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

    /** 默认勾选网易云默认私人漫游、汽水第一条推荐偏好和 QQ 随心听。 */
    fun defaultSelection(modes: Map<String, List<ListeningMode>>): Map<String, String> = buildMap {
        modes["netease"].orEmpty().firstOrNull { it.id == "fm:DEFAULT" }
            ?.let { put("netease", it.id) }
        modes["soda"].orEmpty().firstOrNull { it.group == "推荐" }
            ?.let { put("soda", it.id) }
        // QQ 电台目录没有固定 id；按名称找「随心听」，找不到时不默认启用 QQ。
        modes["qq"].orEmpty().firstOrNull { it.name.contains("随心听") }
            ?.let { put("qq", it.id) }
    }

    /** 固定平台顺序输出有效选择，空模式不参与启动。 */
    fun cleanSelection(selection: Map<String, String>): Map<String, String> = buildMap {
        providers.forEach { provider ->
            selection[provider]?.takeIf { it.isNotBlank() }?.let { put(provider, it) }
        }
    }

    /** 权重只保留已启用的来源，并限制在 1–3 档；旧配置没有权重时全部按普通处理。 */
    fun cleanWeights(weights: Map<String, Int>, selection: Map<String, String>): Map<String, Int> = buildMap {
        providers.forEach { provider ->
            if (provider in selection) put(provider, (weights[provider] ?: 1).coerceIn(1, 3))
        }
    }

    /** 按选择顺序展开权重，供交错时与各来源批次一一对应。 */
    fun weightList(selection: Map<String, String>, weights: Map<String, Int>): List<Int> =
        selection.keys.map { (weights[it] ?: 1).coerceIn(1, 3) }

    /** 从恢复的队列里找出聚合会话 id；复用原 id，旧尾部才能继续被识别和续取。 */
    fun feedIdIn(songs: List<Song>): String? =
        songs.firstNotNullOfOrNull { it.extra[AggregateFeedMetadata.SESSION]?.takeIf(String::isNotBlank) }
}
