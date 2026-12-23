package com.github.mytv.music.data.ai

import com.github.mytv.music.data.Playlist
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.Song
import com.github.mytv.music.harness.HarnessConfig
import com.github.mytv.music.data.favoriteSyncPlaylists
import com.github.mytv.music.data.native.BaseNativeProvider
import com.github.mytv.music.data.native.QQProvider
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * QQ「我喜欢」有两种账号表示：合成的 profile:favorites，以及真实目录条目（目录号 201）。
 * 两种都不能成为 AI 分类候选；这只影响 AI 筛选，不改收藏联动和通用歌单列表。
 */
class QqFavoritePlaylistClassifyTest {
    private val song = Song(id = "song-1", name = "晴天", artist = "歌手", source = "qq")
    private val cookie = "uin=123456; qm_keyst=fake"

    @Test
    fun bothFavoriteRepresentationsAreFixedButNameIsNotUsed() {
        val qq = QQProvider()
        // 合成 id 可能配任何显示名，仍算固定歌单
        assertTrue(qq.isFixedPlaylist(Playlist("profile:favorites", "我喜欢的歌曲", source = "qq")))
        // 真实账号条目的 id 可能是 dissid/tid/profile:dir:201，目录号 201 才是稳定标记
        assertTrue(
            qq.isFixedPlaylist(
                Playlist("9300000001", "我的最爱", source = "qq", extra = mapOf("dirid" to "201", "tid" to "9300000001")),
            ),
        )
        assertTrue(
            qq.isFixedPlaylist(
                Playlist("profile:dir:201", "我喜欢", source = "qq", extra = mapOf("dirid" to "201")),
            ),
        )
        // 恰好叫「我喜欢」的普通自建歌单不能被名字误伤
        assertFalse(
            qq.isFixedPlaylist(
                Playlist("profile:dir:24", "我喜欢", source = "qq", extra = mapOf("dirid" to "24")),
            ),
        )
        assertFalse(qq.isFixedPlaylist(Playlist("12345", "通勤", source = "qq")))
    }

    @Test
    fun onlyDefaultFavoriteLeavesNoCandidateAndSkipsAi() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val provider = QqAccountProvider(listOf(syntheticFavorite(), realFavorite()))

            val result = AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()))
                .classify(song) { true }

            assertEquals(AiCloudClassifyResult.NoMatch, result)
            // 只剩默认喜欢时不请求 AI，也不把「我喜欢」当回退写进去
            assertEquals(0, server.requestCount)
            assertTrue(provider.writes.isEmpty())
        }
    }

    @Test
    fun favoritesAreFilteredButNormalPlaylistStillGetsClassified() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"profile:dir:23","confidence":0.8,"reason":"通勤"}"""))
            val provider = QqAccountProvider(
                listOf(syntheticFavorite(), realFavorite(), normalPlaylist()),
            )

            val candidates = AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()))
                .candidates()
            assertEquals(listOf("profile:dir:23"), candidates.map { it.id })

            val result = AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()))
                .classify(song) { true }
            assertTrue(result is AiCloudClassifyResult.Added)
            assertEquals("profile:dir:23", (result as AiCloudClassifyResult.Added).playlist.id)
            assertEquals(listOf("add:profile:dir:23:song-1"), provider.writes)
        }
    }

    @Test
    fun favoriteSyncSelectionKeepsTheDefaultFavorite() = runBlocking {
        val provider = QqAccountProvider(listOf(syntheticFavorite(), realFavorite(), normalPlaylist()))

        // 收藏联动用的列表不受 AI 固定歌单筛选影响，默认喜欢仍然可选
        val ids = provider.favoriteSyncPlaylists(cookie).map { it.id }
        assertTrue("profile:favorites" in ids)
        assertTrue("9300000001" in ids)
        assertTrue("profile:dir:23" in ids)
    }

    /** 与 QQProvider.userPlaylists 实际构造的条目一致：合成喜欢只有 virtual 标记。 */
    private fun syntheticFavorite() = Playlist(
        id = "profile:favorites",
        name = "我喜欢的歌曲",
        trackCount = 5,
        creator = "123456",
        source = "qq",
        extra = mapOf("uin" to "123456", "virtual" to "favorite_songs"),
    )

    /** 真实账号里的「我喜欢」：id 取 tid，目录号 201。 */
    private fun realFavorite() = Playlist(
        id = "9300000001",
        name = "我喜欢",
        trackCount = 5,
        creator = "123456",
        source = "qq",
        extra = mapOf("uin" to "123456", "dirid" to "201", "tid" to "9300000001", "commit_time" to "0"),
    )

    private fun normalPlaylist() = Playlist(
        id = "profile:dir:23",
        name = "通勤",
        trackCount = 12,
        creator = "123456",
        source = "qq",
        extra = mapOf("uin" to "123456", "dirid" to "23", "tid" to "9811000002", "commit_time" to "0"),
    )

    private fun settings(baseUrl: String) =
        AiSettings(
            enabled = true, baseUrl = baseUrl, model = "test-model", autoClassifyOnFavorite = true,
            resolvedConfig = HarnessConfig("test", baseUrl = baseUrl, model = "test-model", allowLanHttp = true),
        )

    private fun chatResponse(content: String): MockResponse {
        val body = """{"choices":[{"message":{"content":${Json.encodeToString(content)}}}]}"""
        return MockResponse.Builder().code(200).body(body).build()
    }

    /**
     * 只替换账号歌单来源，固定歌单与可写判断复用真实 QQProvider，
     * 这样测的是仓库里实际生效的「我喜欢」识别规则。
     */
    private class QqAccountProvider(
        private val accountPlaylists: List<Playlist>,
    ) : BaseNativeProvider(
        ProviderInfo("qq", "QQ音乐", userPlaylists = true, playlistWrite = true),
    ) {
        private val qq = QQProvider()
        val writes = mutableListOf<String>()

        override suspend fun userPlaylists(cookie: String, page: Int, limit: Int): List<Playlist> =
            if (page == 1) accountPlaylists else emptyList()

        override fun playlistWritableFromAccountList(playlist: Playlist): Boolean =
            qq.playlistWritableFromAccountList(playlist)

        override fun isFixedPlaylist(playlist: Playlist): Boolean = qq.isFixedPlaylist(playlist)

        override suspend fun playlistSongs(cookie: String, id: String): List<Song> = emptyList()

        override suspend fun addPlaylistTracks(cookie: String, playlistId: String, songs: List<Song>) {
            writes += "add:$playlistId:${songs.single().id}"
        }

        override suspend fun removePlaylistTracks(cookie: String, playlistId: String, songs: List<Song>) {
            writes += "remove:$playlistId:${songs.single().id}"
        }
    }
}
