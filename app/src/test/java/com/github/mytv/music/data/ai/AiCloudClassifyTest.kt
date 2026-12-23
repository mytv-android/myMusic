package com.github.mytv.music.data.ai

import com.github.mytv.music.data.Playlist
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.harness.HarnessConfig
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.native.BaseNativeProvider
import com.github.mytv.music.data.native.PlaylistWriteException
import com.github.mytv.music.data.native.PlaylistWriteFailure
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AiCloudClassifyTest {
    private val song = Song(id = "song-1", name = "晴天", artist = "歌手", source = "test-cloud")
    private val cookie = "auth=fake-account"

    @Test
    fun filtersFixedReadonlyAndForeignPlaylists() = runBlocking {
        val provider = FakeProvider().apply {
            fixedIds += "favorites"
            pages[1] = listOf(
                Playlist("p1", "通勤", source = "test-cloud", trackCount = 12),
                Playlist("favorites", "我喜欢的音乐", source = "test-cloud"),
                Playlist("readonly", "别人分享的", source = "test-cloud"),
                Playlist("other", "别的平台", source = "qq"),
                Playlist("blank", "", source = "test-cloud"),
            )
            songs = mutableListOf(
                Song(id = "s1", name = "歌一", artist = "歌手一"),
                Song(id = "s2", name = "歌二", artist = "歌手二"),
                Song(id = "s3", name = "歌三", artist = "歌手三"),
                Song(id = "s4", name = "歌四", artist = "歌手四"),
            )
        }

        val candidates = AiCloudClassifier(provider, cookie, settings("http://127.0.0.1:1/v1")).candidates()

        // 固定歌单、只读歌单、别的平台和空名字都不进候选
        assertEquals(listOf("p1"), candidates.map { it.id })
        assertEquals("通勤", candidates.single().name)
        assertEquals(12, candidates.single().trackCount)
        // 样本只取少量，且带上歌手
        assertEquals(listOf("歌一 - 歌手一", "歌二 - 歌手二", "歌三 - 歌手三"), candidates.single().samples)
        assertEquals(listOf(AiCloudClassifier.MAX_SAMPLES), provider.sampleLimits)
    }

    @Test
    fun sampleLimitIsPassedToProvider() = runBlocking {
        val provider = providerWithPlaylist().apply {
            songs = mutableListOf(
                Song(id = "s1", name = "歌一", artist = "歌手一"),
                Song(id = "s2", name = "歌二", artist = "歌手二"),
                Song(id = "s3", name = "歌三", artist = "歌手三"),
            )
        }

        val candidates = AiCloudClassifier(
            provider, cookie, settings("http://127.0.0.1:1/v1"), maxSamples = 2,
        ).candidates()

        assertEquals(listOf(2), provider.sampleLimits)
        assertEquals(listOf("歌一 - 歌手一", "歌二 - 歌手二"), candidates.single().samples)
    }

    @Test
    fun excludedPlaylistIsNeitherCandidateNorWritten() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"p2","confidence":0.8,"reason":"通勤"}"""))
            val provider = FakeProvider().apply {
                pages[1] = listOf(
                    Playlist("p1", "通勤", source = "test-cloud", trackCount = 12),
                    Playlist("p2", "收藏联动", source = "test-cloud", trackCount = 8),
                )
            }
            val classifier = AiCloudClassifier(
                provider, cookie, settings(server.url("/v1").toString()),
                excludedPlaylistIds = setOf("p2"),
            )

            assertEquals(listOf("p1"), classifier.candidates().map { it.id })
            // 即使模型点名被排除的收藏联动歌单，也不能写进去
            assertEquals(AiCloudClassifyResult.NoMatch, classifier.classify(song) { true })
            assertTrue(provider.writes.isEmpty())
        }
    }

    @Test
    fun addsOnlyTheCandidateTheModelPicked() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"p1","confidence":0.8,"reason":"通勤"}"""))
            val provider = providerWithPlaylist()

            val result = AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()))
                .classify(song) { true }

            assertTrue(result is AiCloudClassifyResult.Added)
            assertEquals("p1", (result as AiCloudClassifyResult.Added).playlist.id)
            assertEquals(listOf("add:p1:song-1"), provider.writes)
        }
    }

    @Test
    fun unknownPlaylistIdWritesNothing() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"not-a-candidate","confidence":0.9,"reason":"编的"}"""))
            val provider = providerWithPlaylist()

            val result = AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()))
                .classify(song) { true }

            assertEquals(AiCloudClassifyResult.NoMatch, result)
            assertTrue(provider.writes.isEmpty())
        }
    }

    @Test
    fun songAlreadyInPlaylistIsNotAddedAgain() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"p1","confidence":0.9,"reason":"已经在"}"""))
            val provider = providerWithPlaylist().apply { songs = mutableListOf(song) }

            val result = AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()))
                .classify(song) { true }

            assertTrue(result is AiCloudClassifyResult.AlreadyPresent)
            // 没有新增，就不能给撤销；否则会把歌单里原有的条目删掉
            assertTrue(provider.writes.isEmpty())
        }
    }

    @Test
    fun undoRemovesOnlyWhatTheClassificationAdded() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"p1","confidence":0.8,"reason":"通勤"}"""))
            val provider = providerWithPlaylist()
            val classifier = AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()))

            assertTrue(classifier.classify(song) { true } is AiCloudClassifyResult.Added)
            undoAiCloudTrack(provider, cookie, "p1", song)

            assertEquals(listOf("add:p1:song-1", "remove:p1:song-1"), provider.writes)
        }
    }

    @Test
    fun writeFailureIsReportedInsteadOfSuccess() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"p1","confidence":0.8,"reason":"通勤"}"""))
            val provider = providerWithPlaylist().apply { failAdd = true }

            val error = runCatching {
                AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()))
                    .classify(song) { true }
            }.exceptionOrNull()

            assertTrue(error is PlaylistWriteException)
            assertTrue(provider.writes.isEmpty())
        }
    }

    @Test
    fun accountChangedOrUnfavoritedBeforeWriteSkipsThePlatform() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"p1","confidence":0.8,"reason":"通勤"}"""))
            val provider = providerWithPlaylist()

            val result = AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()))
                .classify(song) { false }

            assertEquals(AiCloudClassifyResult.NoMatch, result)
            assertTrue(provider.writes.isEmpty())
        }
    }

    @Test
    fun noCandidatesSkipsTheAiRequest() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val provider = FakeProvider()

            val result = AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()))
                .classify(song) { true }

            assertEquals(AiCloudClassifyResult.NoMatch, result)
            assertEquals(0, server.requestCount)
            assertTrue(provider.writes.isEmpty())
        }
    }

    @Test
    fun disabledClassificationSkipsAccountReadsAndModelRequests() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val provider = providerWithPlaylist()
            val result = AiCloudClassifier(provider, cookie, settings(server.url("/v1").toString()).copy(enabled = false))
                .classify(song) { true }
            assertEquals(AiCloudClassifyResult.NoMatch, result)
            assertEquals(0, provider.accountReads)
            assertEquals(0, server.requestCount)
            assertTrue(provider.writes.isEmpty())
        }
    }

    private fun providerWithPlaylist() = FakeProvider().apply {
        pages[1] = listOf(Playlist("p1", "通勤", source = "test-cloud", trackCount = 12))
    }

    private fun settings(baseUrl: String) =
        AiSettings(
            enabled = true, baseUrl = baseUrl, model = "test-model", autoClassifyOnFavorite = true,
            resolvedConfig = HarnessConfig("test", baseUrl = baseUrl, model = "test-model", allowLanHttp = true),
        )

    private fun chatResponse(content: String): MockResponse {
        val body = """{"choices":[{"message":{"content":${Json.encodeToString(content)}}}]}"""
        return MockResponse.Builder().code(200).body(body).build()
    }

    private class FakeProvider : BaseNativeProvider(
        ProviderInfo("test-cloud", "测试云", userPlaylists = true, playlistWrite = true),
    ) {
        val writes = mutableListOf<String>()
        val pages = mutableMapOf<Int, List<Playlist>>()
        val fixedIds = mutableSetOf<String>()
        val sampleLimits = mutableListOf<Int>()
        var songs: List<Song> = emptyList()
        var failAdd = false
        var accountReads = 0

        override suspend fun userPlaylists(cookie: String, page: Int, limit: Int): List<Playlist> {
            accountReads++
            return pages[page].orEmpty()
        }

        override fun playlistWritableFromAccountList(playlist: Playlist): Boolean =
            playlist.id != "readonly"

        override fun isFixedPlaylist(playlist: Playlist): Boolean = playlist.id in fixedIds

        override suspend fun playlistSongs(cookie: String, id: String): List<Song> = songs

        override suspend fun playlistSamples(cookie: String, id: String, limit: Int): List<Song> {
            sampleLimits += limit
            return songs.take(limit)
        }

        override suspend fun addPlaylistTracks(cookie: String, playlistId: String, songs: List<Song>) {
            if (failAdd) throw PlaylistWriteException("平台写入失败", PlaylistWriteFailure.Other)
            writes += "add:$playlistId:${songs.single().id}"
        }

        override suspend fun removePlaylistTracks(cookie: String, playlistId: String, songs: List<Song>) {
            writes += "remove:$playlistId:${songs.single().id}"
        }
    }
}
