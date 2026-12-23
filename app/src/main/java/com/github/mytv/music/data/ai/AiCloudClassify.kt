package com.github.mytv.music.data.ai

import com.github.mytv.music.data.Playlist
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.favoriteSyncPlaylists
import com.github.mytv.music.data.native.NativeProvider
import kotlinx.coroutines.CancellationException

/**
 * 收藏后把歌曲归入平台已有云歌单。
 *
 * 候选只来自当前账号在这个平台的个人歌单：平台接口先按可写过滤，这里再排除
 * 「我喜欢的音乐」这类固定歌单。模型只能从候选 id 里选；返回后还会回查候选和
 * 歌单现状，避免编造的 id、请求期间账号切换，或歌单里本来就有这首歌时重复添加。
 */
class AiCloudClassifier(
    private val provider: NativeProvider,
    private val cookie: String,
    private val settings: AiSettings,
    private val client: AiClient = AiClient(),
    private val maxCandidates: Int = MAX_CANDIDATES,
    private val maxSamples: Int = MAX_SAMPLES,
    /** 收藏联动会写入的歌单不能同时当分类目标。 */
    private val excludedPlaylistIds: Set<String> = emptySet(),
) {
    private data class Candidate(val playlist: Playlist, val prompt: AiCandidate)

    /** 当前账号可写的云歌单；读不到或平台没实现时为空，调用方只保留收藏。 */
    suspend fun candidates(): List<AiCandidate> = if (settings.enabled) loadCandidates().map { it.prompt } else emptyList()

    /**
     * 让模型从候选里选一张歌单并写入。
     *
     * [canWrite] 在写入前后各确认一次：收藏可能刚被取消，账号也可能在请求期间切换。
     * 任一条件不成立都当作没有匹配，不写平台。
     */
    suspend fun classify(song: Song, canWrite: suspend () -> Boolean): AiCloudClassifyResult {
        require(song.source == provider.info.id) { "song source does not match provider" }
        if (song.id.isBlank() || song.isLive) return AiCloudClassifyResult.NoMatch
        if (!settings.enabled) return AiCloudClassifyResult.NoMatch
        val candidates = loadCandidates()
        if (candidates.isEmpty()) return AiCloudClassifyResult.NoMatch
        if (!canWrite()) return AiCloudClassifyResult.NoMatch

        val suggestion = client.suggest(
            settings,
            AiSong(song.name, song.artist, song.album),
            candidates.map { it.prompt },
            canSend = canWrite,
        )
        if (suggestion.playlistId.isBlank()) return AiCloudClassifyResult.NoMatch
        val target = candidates.firstOrNull { it.playlist.id == suggestion.playlistId }?.playlist
            ?: return AiCloudClassifyResult.NoMatch
        if (!canWrite()) return AiCloudClassifyResult.NoMatch

        // 每次写入前重新读歌单：请求期间用户可能已在别处加过同一首，不能凭旧候选去重。
        val songs = provider.playlistSongs(cookie, target.id)
        if (songs.any { it.key == song.key }) return AiCloudClassifyResult.AlreadyPresent(target)
        if (!canWrite()) return AiCloudClassifyResult.NoMatch
        provider.addPlaylistTracks(cookie, target.id, listOf(song))
        return AiCloudClassifyResult.Added(target)
    }

    private suspend fun loadCandidates(): List<Candidate> {
        val playlists = provider.favoriteSyncPlaylists(cookie)
            .asSequence()
            .filter { it.source == provider.info.id && it.id.isNotBlank() && it.name.isNotBlank() }
            .filterNot { provider.isFixedPlaylist(it) }
            .distinctBy { it.id }
            .filterNot { it.id in excludedPlaylistIds }
            .take(maxCandidates.coerceAtLeast(0))
            .toList()
        if (playlists.isEmpty()) return emptyList()

        val sampleLimit = maxSamples.coerceAtLeast(0)
        val inputs = playlists.map { playlist ->
            // 样本只用来帮模型判断风格；某张歌单读失败时保留候选，不因此整次分类失败。
            // 取消收藏会取消整个分类任务，CancellationException 必须继续抛，不能被样本兜底吞掉。
            val samples = try {
                provider.playlistSamples(cookie, playlist.id, sampleLimit)
                    .asSequence()
                    .take(sampleLimit)
                    .map { song -> listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" - ") }
                    .toList()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
            AiPlaylistInput(playlist.id, playlist.name, playlist.trackCount, samples)
        }
        val prompts = AiCandidates.build(inputs).associateBy { it.id }
        return playlists.mapNotNull { playlist -> prompts[playlist.id]?.let { Candidate(playlist, it) } }
    }

    companion object {
        /** 候选和样本都要控制 token 与网络请求数，后台分类不能为了完整而无限翻页。 */
        const val MAX_CANDIDATES = 10
        const val MAX_SAMPLES = 3
    }
}

sealed interface AiCloudClassifyResult {
    /** 这次真的往云歌单新增了一条，可以撤销。 */
    data class Added(val playlist: Playlist) : AiCloudClassifyResult

    /** 歌单里原来就有这首歌，没有重复添加，也不应该撤销。 */
    data class AlreadyPresent(val playlist: Playlist) : AiCloudClassifyResult

    /** 没候选、模型没选、选了候选之外或账号/收藏已变化：只保留收藏。 */
    data object NoMatch : AiCloudClassifyResult
}

/**
 * 撤销本次 AI 新增的云歌单条目。
 *
 * 只删调用方确认由本次分类加进去的那一首；歌单里原有条目不会经过这里。
 */
internal suspend fun undoAiCloudTrack(
    provider: NativeProvider,
    cookie: String,
    playlistId: String,
    song: Song,
) {
    if (cookie.isBlank()) throw AiSuggestionException("请先登录${provider.info.name}")
    provider.removePlaylistTracks(cookie, playlistId, listOf(song))
}
