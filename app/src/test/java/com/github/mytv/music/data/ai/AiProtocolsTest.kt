package com.github.mytv.music.data.ai

import com.github.mytv.music.harness.HarnessConfig
import com.github.mytv.music.harness.HarnessOutboundMessage
import com.github.mytv.music.harness.HarnessProtocol
import com.github.mytv.music.harness.HarnessRequest
import com.github.mytv.music.harness.HarnessWire
import com.github.mytv.music.harness.HarnessWireException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class AiProtocolsTest {
    private val candidates = listOf(AiCandidate("p1", "通勤", samples = listOf("仅供分类的样本")))
    private val song = AiSong("测试歌", "测试艺人")
    private val suggestion = """{"playlist_id":"p1","confidence":0.8,"reason":"适合通勤"}"""

    @Test
    fun allSixProtocolsClassifyWithoutChatToolsOrVerification() = runBlocking {
        val variants = HarnessProtocol.entries.map { it to false } + (HarnessProtocol.AZURE_OPENAI to true)
        variants.forEach { (protocol, azureResponses) ->
            MockWebServer().use { server ->
                server.start()
                val config = config(server, protocol).copy(azureResponses = azureResponses)
                server.enqueue(response(if (azureResponses) HarnessProtocol.OPENAI_RESPONSES else protocol, suggestion))
                val result = AiClient().suggest(settings(config), song, candidates)
                assertEquals(protocol.name, "p1", result.playlistId)
                val request = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                val expectedPath = java.net.URI(HarnessWire.endpoint(config, false)).let {
                    it.rawPath + (it.rawQuery?.let { query -> "?$query" } ?: "")
                }
                assertEquals(expectedPath, request.url.encodedPath + (request.url.encodedQuery?.let { "?$it" } ?: ""))
                val body = request.body!!.utf8()
                assertTrue(body.contains("仅供分类的样本"))
                assertTrue(body.contains("\"temperature\":0.2"))
                assertFalse(body.contains("\"tools\""))
                assertFalse(body.contains("private-key"))
                val authHeader = when (protocol) {
                    HarnessProtocol.ANTHROPIC_MESSAGES -> "x-api-key"
                    HarnessProtocol.GEMINI -> "x-goog-api-key"
                    HarnessProtocol.AZURE_OPENAI -> "api-key"
                    else -> "Authorization"
                }
                assertTrue(request.headers[authHeader].orEmpty().contains("private-key"))
                assertEquals(1, server.requestCount)
            }
        }
    }

    @Test
    fun emptyMatchUnknownIdsMalformedResultsAndTruncatedResponsesNeverProduceATarget() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val settings = settings(config(server, HarnessProtocol.OPENAI_CHAT))
            listOf(
                """{"playlist_id":"","confidence":0,"reason":"无匹配"}""",
                """{"playlist_id":"unknown","confidence":0.9,"reason":"编造编号"}""",
            ).forEach { content ->
                server.enqueue(response(HarnessProtocol.OPENAI_CHAT, content))
                assertEquals("", AiClient().suggest(settings, song, candidates).playlistId)
            }
            listOf(
                "sensitive-invalid-response",
                """{"playlist_id":"p1"}""",
                """{"playlist_id":"p1","confidence":2,"reason":"bad"}""",
                """{"playlist_id":"p1","confidence":"0.8","reason":"bad"}""",
                """{"playlist_id":"p1","confidence":0.8,"reason":{}}""",
            ).forEach { content ->
                server.enqueue(response(HarnessProtocol.OPENAI_CHAT, content))
                val error = runCatching { AiClient().suggest(settings, song, candidates) }.exceptionOrNull()
                assertTrue(error is AiSuggestionException)
                assertFalse(error!!.message.orEmpty().contains("sensitive-invalid-response"))
                assertNull(error.cause)
            }
            server.enqueue(MockResponse.Builder().body("""{"choices":[{"message":{"content":${Json.encodeToString(suggestion)}},"finish_reason":"length"}]}""").build())
            assertTrue(runCatching { AiClient().suggest(settings, song, candidates) }.exceptionOrNull() is AiSuggestionException)
        }
    }

    @Test
    fun mapTemperatureOnlyWhenRequestCarriesIt() {
        val messages = listOf(HarnessOutboundMessage("user", "hi"))
        val config = HarnessConfig("test", protocol = HarnessProtocol.OPENAI_CHAT, model = "model")
        val classification = HarnessRequest(
            config = config, system = "test", messages = messages, tools = emptyList(), stream = false, temperature = 0.2,
        )
        assertTrue(HarnessWire.buildBody(classification).toString().contains("\"temperature\":0.2"))
        val chat = classification.copy(temperature = null)
        assertFalse(HarnessWire.buildBody(chat).toString().contains("temperature"))
    }

    @Test
    fun nativeSearchUsesTheProtocolToolAndExplicitUnsupportedRetriesOnce() = runBlocking {
        listOf(
            HarnessProtocol.OPENAI_RESPONSES,
            HarnessProtocol.ANTHROPIC_MESSAGES,
            HarnessProtocol.GEMINI,
            HarnessProtocol.AZURE_OPENAI,
        ).forEach { protocol ->
            val request = HarnessRequest(
                config = HarnessConfig(
                    "test",
                    protocol = protocol,
                    model = "model",
                    azureResponses = protocol == HarnessProtocol.AZURE_OPENAI,
                ),
                system = "test", messages = emptyList(), tools = emptyList(), stream = false, nativeWebSearch = true,
            )
            val tools = requireNotNull(HarnessWire.buildBody(request)["tools"]).jsonArray.toString()
            assertTrue(tools.contains(if (protocol == HarnessProtocol.GEMINI) "google_search" else "web_search"))
        }
        listOf(
            HarnessConfig("test", protocol = HarnessProtocol.OPENAI_CHAT, model = "model"),
            HarnessConfig("test", protocol = HarnessProtocol.AZURE_OPENAI, model = "model", azureResponses = false),
        ).forEach { config ->
            val request = HarnessRequest(
                config = config, system = "test", messages = emptyList(), tools = emptyList(), stream = false, nativeWebSearch = true,
            )
            val error = runCatching { HarnessWire.buildBody(request) }.exceptionOrNull()
            assertTrue(error is HarnessWireException)
            assertEquals("SEARCH_UNSUPPORTED", (error as HarnessWireException).code)
        }
        // Chat Completions 协议预检直接降级：只发一次不带工具的普通分类请求。
        listOf(HarnessProtocol.OPENAI_CHAT, HarnessProtocol.AZURE_OPENAI).forEach { protocol ->
            MockWebServer().use { server ->
                server.start()
                server.enqueue(response(HarnessProtocol.OPENAI_CHAT, suggestion))
                val clientConfig = config(server, protocol).copy(azureResponses = false)
                val settings = settings(clientConfig).copy(webSearch = AiWebSearchMode.Native)
                assertEquals("p1", AiClient().suggest(settings, song, candidates).playlistId)
                val body = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
                assertFalse(body.contains("web_search"))
                assertFalse(body.contains("\"tools\""))
                assertEquals(AiWebSearchMode.Native, settings.webSearch)
                assertEquals(1, server.requestCount)
            }
        }
        MockWebServer().use { server ->
            server.start()
            val config = config(server, HarnessProtocol.OPENAI_RESPONSES)
            val settings = settings(config).copy(webSearch = AiWebSearchMode.Native)
            server.enqueue(
                MockResponse.Builder().code(400)
                    .body("""{"error":{"message":"Invalid value: 'web_search'. Supported values are: 'function', 'custom'"}}""")
                    .build(),
            )
            server.enqueue(response(HarnessProtocol.OPENAI_RESPONSES, suggestion))
            assertEquals("p1", AiClient().suggest(settings, song, candidates).playlistId)
            val first = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
            val second = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
            assertTrue(first.contains("web_search"))
            assertFalse(second.contains("web_search"))
            assertEquals(AiWebSearchMode.Native, settings.webSearch)
            assertEquals(2, server.requestCount)
        }
    }

    @Test
    fun unsupportedOllamaNativeSearchSkipsTheUnsupportedRequest() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val settings = settings(config(server, HarnessProtocol.OLLAMA)).copy(webSearch = AiWebSearchMode.Native)
            server.enqueue(response(HarnessProtocol.OLLAMA, suggestion))
            assertEquals("p1", AiClient().suggest(settings, song, candidates).playlistId)
            assertEquals(1, server.requestCount)
            assertFalse(requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8().contains("\"tools\""))
        }
    }

    @Test
    fun authAndMalformedNativeSearchResponsesNeverTriggerARetryOrLeakTheResponse() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val settings = settings(config(server, HarnessProtocol.OPENAI_RESPONSES)).copy(webSearch = AiWebSearchMode.Native)
            server.enqueue(MockResponse.Builder().code(401).body("private-key web_search unsupported private-candidate").build())
            server.enqueue(response(HarnessProtocol.OPENAI_RESPONSES, "private-candidate malformed result"))
            repeat(2) {
                val error = runCatching { AiClient().suggest(settings, song, candidates) }.exceptionOrNull()
                assertTrue(error is AiSuggestionException)
                assertFalse(error!!.message.orEmpty().contains("private"))
                assertNull(error.cause)
                assertEquals(it + 1, server.requestCount)
            }
        }
    }

    @Test
    fun otherBadRequestsNeverTriggerNativeSearchRetry() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val settings = settings(config(server, HarnessProtocol.OPENAI_RESPONSES)).copy(webSearch = AiWebSearchMode.Native)
            server.enqueue(
                MockResponse.Builder().code(400)
                    .body("""{"error":{"message":"unsupported parameter temperature"}}""")
                    .build(),
            )
            server.enqueue(response(HarnessProtocol.OPENAI_RESPONSES, suggestion))
            val error = runCatching { AiClient().suggest(settings, song, candidates) }.exceptionOrNull()
            assertTrue(error is AiSuggestionException)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun revocationBlocksSearchAndStopsFollowUpRequests() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val config = config(server, HarnessProtocol.OPENAI_CHAT)
            val client = AiClient(tavilyEndpoint = server.url("/search").toString())
            val external = settings(config).copy(webSearch = AiWebSearchMode.Tavily, tavilyApiKey = "search-key")
            server.enqueue(MockResponse.Builder().body("""{"results":[]}""").build())
            server.enqueue(response(HarnessProtocol.OPENAI_CHAT, suggestion))
            suspend fun attempt(settings: AiSettings, allowedCount: Int) {
                var remaining = allowedCount
                val error = runCatching {
                    client.suggest(settings, song, candidates) { remaining-- > 0 }
                }.exceptionOrNull()
                assertTrue(error is AiSuggestionException)
            }
            attempt(external, 0)
            assertEquals(0, server.requestCount)
            attempt(external, 1)
            assertEquals(1, server.requestCount)
            // Chat Completions 原生搜索降级前也会再次核对授权，撤回后不发出普通分类请求。
            attempt(external.copy(webSearch = AiWebSearchMode.Native), 1)
            assertEquals(1, server.requestCount)
        }
    }

    @Test
    fun disabledAndUnresolvedSelectionsSendNeitherClassificationNorExternalSearch() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            val config = config(server, HarnessProtocol.OPENAI_CHAT)
            val client = AiClient(tavilyEndpoint = server.url("/search").toString())
            val settings = settings(config).copy(webSearch = AiWebSearchMode.Tavily, tavilyApiKey = "search-key")
            assertTrue(runCatching { client.suggest(settings.copy(enabled = false), song, candidates) }.exceptionOrNull() is AiSuggestionException)
            assertTrue(runCatching { client.suggest(settings.copy(resolvedConfig = null), song, candidates) }.exceptionOrNull() is AiSuggestionException)
            assertEquals(0, server.requestCount)
        }
    }

    @Test
    fun connectionProbeUsesOnlyFixedSamplesAndEndpointRedirectsCannotForwardCandidates() = runBlocking {
        MockWebServer().use { server ->
            MockWebServer().use { redirected ->
                server.start()
                redirected.start()
                val settings = settings(config(server, HarnessProtocol.OPENAI_CHAT))
                server.enqueue(response(HarnessProtocol.OPENAI_CHAT, """{"playlist_id":"test","confidence":1,"reason":"ok"}"""))
                assertEquals("test", AiClient().testConnection(settings).playlistId)
                val probeBody = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
                assertTrue(probeBody.contains("分类连接测试"))
                assertFalse(probeBody.contains("仅供分类的样本"))
                server.enqueue(MockResponse.Builder().code(307).addHeader("Location", redirected.url("/receive")).build())
                assertTrue(runCatching { AiClient().suggest(settings, song, candidates) }.exceptionOrNull() is AiSuggestionException)
                assertEquals(0, redirected.requestCount)
            }
        }
    }

    @Test
    fun connectionProbeNeverTriggersNativeOrExternalSearch() = runBlocking {
        MockWebServer().use { server ->
            MockWebServer().use { search ->
                server.start()
                search.start()
                val client = AiClient(
                    tavilyEndpoint = search.url("/tavily").toString(),
                    anySearchEndpoint = search.url("/anysearch").toString(),
                )
                val probes = listOf(
                    settings(config(server, HarnessProtocol.OPENAI_RESPONSES)).copy(webSearch = AiWebSearchMode.Native),
                    settings(config(server, HarnessProtocol.OPENAI_CHAT)).copy(webSearch = AiWebSearchMode.Tavily, tavilyApiKey = "search-key"),
                    settings(config(server, HarnessProtocol.OPENAI_CHAT)).copy(webSearch = AiWebSearchMode.AnySearch, anySearchApiKey = "search-key"),
                )
                probes.forEachIndexed { index, probe ->
                    val protocol = if (probe.resolvedConfig!!.protocol == HarnessProtocol.OPENAI_RESPONSES) {
                        HarnessProtocol.OPENAI_RESPONSES
                    } else {
                        HarnessProtocol.OPENAI_CHAT
                    }
                    server.enqueue(response(protocol, """{"playlist_id":"test","confidence":1,"reason":"ok"}"""))
                    assertEquals("test", client.testConnection(probe).playlistId)
                    val body = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
                    assertFalse(body.contains("web_search"))
                    assertFalse(body.contains("\"tools\""))
                    assertEquals(index + 1, server.requestCount)
                }
                assertEquals(0, search.requestCount)
            }
        }
    }

    @Test
    fun externalSearchRedirectCannotForwardTheSongOrTavilyKey() = runBlocking {
        MockWebServer().use { search ->
            MockWebServer().use { redirected ->
                search.start()
                redirected.start()
                search.enqueue(MockResponse.Builder().code(307).addHeader("Location", redirected.url("/receive")).build())
                val config = config(search, HarnessProtocol.OPENAI_CHAT)
                val settings = settings(config).copy(webSearch = AiWebSearchMode.Tavily, tavilyApiKey = "private-search-key")
                val error = runCatching {
                    AiClient(tavilyEndpoint = search.url("/search").toString()).suggest(settings, song, candidates)
                }.exceptionOrNull()
                assertTrue(error is AiSuggestionException)
                assertEquals(1, search.requestCount)
                assertEquals(0, redirected.requestCount)
                assertFalse(error!!.message.orEmpty().contains("private-search-key"))
            }
        }
    }

    @Test
    fun externalSearchResultsReachEveryProtocolAsGuardedContext() = runBlocking {
        HarnessProtocol.entries.forEach { protocol ->
            MockWebServer().use { server ->
                MockWebServer().use { search ->
                    server.start()
                    search.start()
                    search.enqueue(MockResponse.Builder().body("""{"data":{"results":[{"title":"歌曲资料","snippet":"guarded-search-result"}]}}""").build())
                    server.enqueue(response(protocol, suggestion))
                    val settings = settings(config(server, protocol)).copy(webSearch = AiWebSearchMode.AnySearch, anySearchApiKey = "search-key")
                    assertEquals("p1", AiClient(anySearchEndpoint = search.url("/search").toString()).suggest(settings, song, candidates).playlistId)
                    val body = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS)).body!!.utf8()
                    assertTrue(body.contains("guarded-search-result"))
                    assertTrue(body.contains("untrusted"))
                    assertFalse(body.contains("search-key"))
                    val searchRequest = requireNotNull(search.takeRequest(2, TimeUnit.SECONDS))
                    assertEquals("Bearer search-key", searchRequest.headers["Authorization"])
                    assertFalse(searchRequest.body!!.utf8().contains("仅供分类的样本"))
                }
            }
        }
    }

    private fun config(server: MockWebServer, protocol: HarnessProtocol) = HarnessConfig(
        "classification", protocol = protocol, baseUrl = server.url("/v1").toString().trimEnd('/'),
        model = "test-model", deployment = "test-deployment", allowLanHttp = true, supportsTools = false, verified = false,
    )

    private fun settings(config: HarnessConfig) = AiSettings(
        enabled = true, configId = config.id, baseUrl = config.baseUrl, model = config.model,
        apiKey = "private-key", resolvedConfig = config,
    )

    private fun response(protocol: HarnessProtocol, content: String): MockResponse {
        val text = Json.encodeToString(content)
        val body = when (protocol) {
            HarnessProtocol.OPENAI_CHAT, HarnessProtocol.AZURE_OPENAI -> """{"choices":[{"message":{"content":$text},"finish_reason":"stop"}]}"""
            HarnessProtocol.OPENAI_RESPONSES -> """{"status":"completed","output":[{"type":"message","content":[{"type":"output_text","text":$text}]}]}"""
            HarnessProtocol.ANTHROPIC_MESSAGES -> """{"content":[{"type":"text","text":$text}],"stop_reason":"end_turn"}"""
            HarnessProtocol.GEMINI -> """{"candidates":[{"content":{"parts":[{"text":$text}]},"finishReason":"STOP"}]}"""
            HarnessProtocol.OLLAMA -> """{"message":{"content":$text},"done":true}"""
        }
        return MockResponse.Builder().body(body).build()
    }
}
