package com.github.mytv.music.data.ai

import com.github.mytv.music.harness.HarnessConfig
import com.github.mytv.music.harness.HarnessProtocol
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiSuggestionTest {
    private val json = Json

    @Test
    fun parsesPlainJson() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"p1","confidence":0.82,"reason":"适合"}"""))
            val result = AiClient().suggest(settings(server.url("/v1").toString()), song(), candidates())
            assertEquals("p1", result.playlistId)
            assertEquals(0.82, result.confidence, 0.001)
            assertEquals("适合", result.reason)
        }
    }

    @Test
    fun parsesMarkdownFenceAndEmptyMatch() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                chatResponse(
                    """
                    ```json
                    {"playlist_id":"p1","confidence":0.4,"reason":"fence"}
                    ```
                    """.trimIndent(),
                ),
            )
            assertEquals("p1", AiClient().suggest(settings(server.url("/v1").toString()), song(), candidates()).playlistId)

            server.enqueue(chatResponse("""{"playlist_id":"","confidence":0,"reason":"都不合适"}"""))
            val none = AiClient().suggest(settings(server.url("/v1").toString()), song(), candidates())
            assertEquals("", none.playlistId)
            assertEquals("都不合适", none.reason)
        }
    }

    @Test
    fun dropsUnknownPlaylist() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"p9","confidence":0.5,"reason":"x"}"""))
            val result = AiClient().suggest(settings(server.url("/v1").toString()), song(), candidates())
            // 模型只能从候选里选：编造的 id 按没有匹配处理，调用方只保留收藏
            assertEquals("", result.playlistId)
            assertEquals(0.0, result.confidence, 0.001)
        }
    }

    @Test
    fun emptyCandidatesSkipRequest() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val result = AiClient().suggest(settings(server.url("/v1").toString()), song(), emptyList())
            assertEquals("", result.playlistId)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun httpErrorPropagates() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse.Builder().code(500).body("boom").build())
            val error = runCatching {
                AiClient().suggest(settings(server.url("/v1").toString()), song(), candidates())
            }.exceptionOrNull()
            assertTrue(error is AiSuggestionException)
            assertFalse(error!!.message.orEmpty().contains("boom"))
            assertEquals(null, error.cause)
        }
    }

    @Test
    fun nativeWebSearchRetriesWithoutTools() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse.Builder()
                    .code(400)
                    .body("""{"error":"tools not supported"}""")
                    .build(),
            )
            val suggestion = """{"playlist_id":"p1","confidence":0.5,"reason":"ok"}"""
            server.enqueue(
                MockResponse.Builder()
                    .body(
                        """{"status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":${json.encodeToString(suggestion)}}]}]}""",
                    )
                    .build(),
            )
            val base = settings(server.url("/v1").toString())
            val config = base.resolvedConfig!!.copy(protocol = HarnessProtocol.OPENAI_RESPONSES)
            val settings = base.copy(resolvedConfig = config, webSearch = AiWebSearchMode.Native)
            val result = AiClient().suggest(settings, song(), candidates())
            assertEquals("p1", result.playlistId)

            val first = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
            val second = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
            assertTrue(first.contains("web_search"))
            assertFalse(second.contains("\"tools\""))
        }
    }

    @Test
    fun tavilyResultsAreInjected() = runBlocking {
        MockWebServer().use { tavily ->
            MockWebServer().use { chat ->
                tavily.start()
                chat.start()
                tavily.enqueue(
                    MockResponse.Builder()
                        .code(200)
                        .body(
                            """{"results":[{"title":"Song","url":"https://example.com","content":"genre: city pop"}]}""",
                        )
                        .build(),
                )
                chat.enqueue(chatResponse("""{"playlist_id":"p2","confidence":0.7,"reason":"city pop"}"""))
                val settings = settings(chat.url("/v1").toString()).copy(
                    webSearch = AiWebSearchMode.Tavily,
                    tavilyApiKey = "k",
                )
                val result = AiClient(tavilyEndpoint = tavily.url("/search").toString())
                    .suggest(settings, song(), candidates())
                assertEquals("p2", result.playlistId)

                val tavilyBody = requireNotNull(tavily.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
                val chatBody = requireNotNull(chat.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
                assertTrue(tavilyBody.contains("\"api_key\":\"k\""))
                assertTrue(chatBody.contains("genre: city pop"))
                assertTrue(chatBody.contains("untrusted"))
            }
        }
    }

    @Test
    fun anySearchResultsAreInjected() = runBlocking {
        MockWebServer().use { anySearch ->
            MockWebServer().use { chat ->
                anySearch.start()
                chat.start()
                anySearch.enqueue(
                    MockResponse.Builder()
                        .code(200)
                        .body(
                            """{"data":{"results":[{"title":"Song","url":"https://example.com","snippet":"genre: city pop"}]}}""",
                        )
                        .build(),
                )
                chat.enqueue(chatResponse("""{"playlist_id":"p2","confidence":0.7,"reason":"city pop"}"""))
                val settings = settings(chat.url("/v1").toString()).copy(
                    webSearch = AiWebSearchMode.AnySearch,
                    anySearchApiKey = "k",
                )
                val result = AiClient(anySearchEndpoint = anySearch.url("/v1/search").toString())
                    .suggest(settings, song(), candidates())
                assertEquals("p2", result.playlistId)

                val searchRequest = requireNotNull(anySearch.takeRequest(2, TimeUnit.SECONDS))
                assertEquals("Bearer k", searchRequest.headers["Authorization"])
                assertTrue(searchRequest.body!!.utf8().contains("her JVKE"))
                val chatBody = requireNotNull(chat.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
                assertTrue(chatBody.contains("genre: city pop"))
                assertTrue(chatBody.contains("untrusted"))
            }
        }
    }

    @Test
    fun anySearch402KeepsBodyOutOfError() = runBlocking {
        MockWebServer().use { anySearch ->
            anySearch.start()
            anySearch.enqueue(
                MockResponse.Builder()
                    .code(402)
                    .body("""{"password":"should-not-leak","request_id":"r1"}""")
                    .build(),
            )
            val settings = settings("http://127.0.0.1:1/v1").copy(
                webSearch = AiWebSearchMode.AnySearch,
                anySearchApiKey = "k",
            )
            val error = runCatching {
                AiClient(anySearchEndpoint = anySearch.url("/v1/search").toString())
                    .suggest(settings, song(), candidates())
            }.exceptionOrNull()
            assertTrue(error is AiSuggestionException)
            assertTrue(error!!.message.orEmpty().contains("402"))
            assertFalse(error!!.message.orEmpty().contains("should-not-leak"))
        }
    }

    @Test
    fun promptTemplateIsIncluded() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(chatResponse("""{"playlist_id":"p1","confidence":0.5,"reason":"ok"}"""))
            val settings = settings(server.url("/v1").toString()).copy(promptTemplate = "优先按语言分类")
            AiClient().suggest(settings, song(), candidates())
            val body = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
            assertTrue(body.contains("优先按语言分类"))
        }
    }

    @Test
    fun candidateBuilderCapsAndTruncates() {
        val inputs = (1..35).map { index ->
            AiPlaylistInput(
                id = "p$index",
                name = "歌单$index".padEnd(100, 'x'),
                trackCount = 10,
                tracks = (1..10).map { "track$it".padEnd(200, 'x') },
            )
        }
        val result = AiCandidates.build(inputs)
        assertEquals(AiCandidates.MAX_PLAYLISTS, result.size)
        assertEquals(AiCandidates.MAX_SAMPLES, result.first().samples.size)
        assertEquals(AiCandidates.MAX_NAME_CHARS, result.first().name.length)
        assertEquals(AiCandidates.MAX_SAMPLE_CHARS, result.first().samples.first().length)
    }

    private fun settings(baseUrl: String) =
        AiSettings(
            enabled = true, baseUrl = baseUrl, model = "test-model",
            resolvedConfig = HarnessConfig("test", baseUrl = baseUrl, model = "test-model", allowLanHttp = true),
        )

    private fun song() = AiSong("her", "JVKE", "her")

    private fun candidates() = listOf(AiCandidate("p1", "流行", 10), AiCandidate("p2", "睡前", 5))

    private fun chatResponse(content: String): MockResponse {
        val body = """{"choices":[{"message":{"content":${json.encodeToString(content)}}}]}"""
        return MockResponse.Builder().code(200).body(body).build()
    }
}
