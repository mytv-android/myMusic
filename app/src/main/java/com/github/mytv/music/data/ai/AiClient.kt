package com.github.mytv.music.data.ai

import com.github.mytv.music.data.cloud.await
import com.github.mytv.music.data.native.NativeHttp
import com.github.mytv.music.data.native.NativeResponse
import com.github.mytv.music.harness.HarnessConfig
import com.github.mytv.music.harness.HarnessHttpClient
import com.github.mytv.music.harness.HarnessOutboundMessage
import com.github.mytv.music.harness.HarnessRequest
import com.github.mytv.music.harness.HarnessStreamEvent
import com.github.mytv.music.harness.HarnessWire
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.IOException

/** 单曲分类复用 Harness 的协议和网络限制，候选与响应只交给本次分类调用方。 */
class AiClient(
    private val tavilyEndpoint: String = "https://api.tavily.com/search",
    private val anySearchEndpoint: String = "https://api.anysearch.com/v1/search",
    private val keenableEndpoint: String = "https://api.keenable.ai/v1/search",
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val http = HarnessHttpClient("myMusic-classification")
    private val searchHttp = NativeHttp.client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()

    suspend fun suggest(
        settings: AiSettings,
        song: AiSong,
        candidates: List<AiCandidate>,
        canSend: suspend () -> Boolean = { true },
    ): AiSuggestion {
        if (!settings.enabled) throw AiSuggestionException("AI 推荐未开启")
        if (!settings.configured) throw AiSuggestionException("请先在设置中选择分类模型")
        if (candidates.isEmpty()) return AiSuggestion("", 0.0, "")
        val config = connectionConfig(settings)
        try {
            if (settings.webSearch == AiWebSearchMode.Tavily || settings.webSearch == AiWebSearchMode.AnySearch || settings.webSearch == AiWebSearchMode.Keenable) {
                if (!canSend()) throw AiSuggestionException("分类授权或设置已变化，请重试")
            }
            val web = webResults(settings, song)
            val system = buildList {
                add(AiPrompt.systemPrompt(settings.promptTemplate))
                if (web.isNotEmpty()) {
                    add(AiPrompt.webGuard())
                    add(AiPrompt.webContext(web))
                }
            }.joinToString("\n\n")
            val request = HarnessRequest(
                config = config,
                system = system,
                messages = listOf(HarnessOutboundMessage("user", AiPrompt.userPrompt(song, candidates))),
                tools = emptyList(),
                stream = false,
                nativeWebSearch = settings.webSearch == AiWebSearchMode.Native,
                temperature = 0.2,
            )
            return AiPrompt.parse(complete(settings.apiKey, request, canSend), candidates)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: AiSuggestionException) {
            // 解析异常的 cause 可能包含原始歌单或上游响应，不传给日志或聊天回执。
            throw AiSuggestionException(error.message ?: "分类失败，请重试")
        } catch (_: Exception) {
            throw AiSuggestionException("分类结果无法验证，请重试或检查模型设置")
        }
    }

    /** 只发送固定样本，无保存、切换选择或真实歌单读取等副作用。 */
    suspend fun testConnection(settings: AiSettings): AiSuggestion = suggest(
        settings.copy(enabled = true, webSearch = AiWebSearchMode.Off),
        AiSong("分类连接测试", "测试艺人"),
        listOf(AiCandidate("test", "测试歌单", samples = listOf("测试歌曲"))),
    )

    private fun connectionConfig(settings: AiSettings): HarnessConfig {
        val config = settings.resolvedConfig ?: if (settings.configId.isBlank()) {
            HarnessConfig(
                id = "legacy-classification",
                baseUrl = settings.baseUrl,
                model = settings.model,
                stream = false,
                supportsTools = false,
                maxTokens = 0,
            )
        } else {
            throw AiSuggestionException("分类模型尚未解析，请重新读取设置后重试")
        }
        if (settings.configId.isNotBlank() && config.id != settings.configId) {
            throw AiSuggestionException("分类模型已变化，请重试")
        }
        if (HarnessWire.validateConfig(config) != null) {
            throw AiSuggestionException("分类模型的连接设置无效，请检查地址和模型后重试")
        }
        return config
    }

    private suspend fun webResults(settings: AiSettings, song: AiSong): List<AiWebResult> =
        when (settings.webSearch) {
            AiWebSearchMode.Tavily -> searchTavily(settings.tavilyApiKey, song)
            AiWebSearchMode.AnySearch -> searchAnySearch(settings.anySearchApiKey, song)
            AiWebSearchMode.Keenable -> searchKeenable(settings.keenableApiKey, song)
            else -> emptyList()
        }

    private suspend fun complete(apiKey: String, request: HarnessRequest, canSend: suspend () -> Boolean): String {
        // 外部搜索和原生搜索回退之间用户可能撤权，发下一次请求前再核对。
        if (!canSend()) throw AiSuggestionException("分类授权或设置已变化，请重试")
        val text = StringBuilder()
        var failure: HarnessStreamEvent.Failed? = null
        var done = false
        var toolUse = false
        http.stream(request.config, apiKey, request) { event ->
            when (event) {
                is HarnessStreamEvent.TextDelta -> text.append(event.text)
                is HarnessStreamEvent.Failed -> failure = event
                is HarnessStreamEvent.Done -> {
                    done = true
                    toolUse = toolUse || event.toolUse
                }
                is HarnessStreamEvent.ToolCallReady -> toolUse = true
                else -> Unit
            }
        }
        if (failure?.code == "SEARCH_UNSUPPORTED" && request.nativeWebSearch) {
            // 服务明确不支持联网时仅重试一次普通分类，保留用户的搜索偏好。
            return complete(apiKey, request.copy(nativeWebSearch = false), canSend)
        }
        failure?.let { error ->
            val message = when (error.code) {
                "AUTH_FAILED" -> "分类模型鉴权失败，请检查 API Key"
                "RATE_LIMITED" -> "分类模型请求过于频繁，请稍后重试"
                "ENDPOINT_NOT_FOUND", "INVALID_CONFIG" -> "分类模型地址或模型无效，请检查设置"
                "NETWORK_ERROR" -> "无法连接分类模型，请检查网络后重试"
                else -> "分类模型请求失败，请重试或检查设置"
            }
            throw AiSuggestionException(message)
        }
        if (!done || toolUse || text.isBlank()) throw AiSuggestionException("分类模型未返回有效分类结果，请重试")
        return text.toString()
    }

    private suspend fun searchTavily(key: String, song: AiSong): List<AiWebResult> {
        if (key.isBlank()) throw AiSuggestionException("请先在设置中填写 Tavily API Key")
        val query = listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" ")
        val body = buildJsonObject {
            put("api_key", key)
            put("query", query)
            put("max_results", 3)
            put("search_depth", "basic")
            put("include_answer", false)
        }.toString()
        val response = postSearch(
            tavilyEndpoint,
            body,
            mapOf("Content-Type" to "application/json; charset=utf-8"),
        )
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }
            .getOrElse { throw AiSuggestionException("网页搜索结果无法解析") }
        val results = root["results"] as? JsonArray ?: return emptyList()
        return results.take(3).mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val url = item["url"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val snippet = (item["content"]?.jsonPrimitive?.contentOrNull
                ?: item["snippet"]?.jsonPrimitive?.contentOrNull).orEmpty().trim()
            if (title.isEmpty() && snippet.isEmpty()) null
            else AiWebResult(title = title.ifEmpty { url }, url = url, snippet = snippet.take(300))
        }
    }

    private suspend fun searchAnySearch(key: String, song: AiSong): List<AiWebResult> {
        if (key.isBlank()) throw AiSuggestionException("请先在设置中填写 AnySearch API Key")
        val query = listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" ")
        val body = buildJsonObject {
            put("query", query)
            put("max_results", 3)
        }.toString()
        val response = postSearch(
            anySearchEndpoint,
            body,
            mapOf(
                "Content-Type" to "application/json; charset=utf-8",
                "Authorization" to "Bearer $key",
            ),
        )
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }
            .getOrElse { throw AiSuggestionException("AnySearch 结果无法解析") }
        val data = root["data"] as? JsonObject ?: return emptyList()
        val results = data["results"] as? JsonArray ?: return emptyList()
        return results.take(3).mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val url = item["url"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val snippet = (item["snippet"]?.jsonPrimitive?.contentOrNull
                ?: item["content"]?.jsonPrimitive?.contentOrNull).orEmpty().trim()
            if (title.isEmpty() && snippet.isEmpty()) null
            else AiWebResult(title = title.ifEmpty { url }, url = url, snippet = snippet.take(300))
        }
    }

    private suspend fun searchKeenable(key: String, song: AiSong): List<AiWebResult> {
        if (key.isBlank()) throw AiSuggestionException("请先在设置中填写 Keenable API Key")
        val query = listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" ")
        val body = buildJsonObject {
            put("query", query)
            put("max_results", 3)
        }.toString()
        val response = postSearch(
            keenableEndpoint,
            body,
            mapOf(
                "Content-Type" to "application/json; charset=utf-8",
                "X-API-Key" to key,
            ),
        )
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }
            .getOrElse { throw AiSuggestionException("Keenable 搜索结果无法解析") }
        val results = root["results"] as? JsonArray ?: return emptyList()
        return results.take(3).mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val title = item["title"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val url = item["url"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val snippet = item["snippet"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            if (title.isEmpty() && snippet.isEmpty()) null
            else AiWebResult(title = title.ifEmpty { url }, url = url, snippet = snippet.take(300))
        }
    }

    private suspend fun postSearch(url: String, body: String, headers: Map<String, String>): NativeResponse =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url(url)
                .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", "myMusic")
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .build()
            val response = try {
                searchHttp.await(request)
            } catch (_: IOException) {
                throw AiSuggestionException("网页搜索连接失败，请检查网络后重试")
            }
            response.use {
                if (!it.isSuccessful) {
                    // 搜索服务的错误体可能包含账号信息，且跳转不能转发歌名或请求体里的密钥。
                    throw AiSuggestionException("网页搜索失败：HTTP ${it.code}")
                }
                NativeResponse(it.body?.string().orEmpty(), emptyMap(), it.code)
            }
        }

}
