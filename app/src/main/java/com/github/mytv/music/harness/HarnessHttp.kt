package com.github.mytv.music.harness

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.contentOrNull
import okhttp3.MediaType.Companion.toMediaType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * myHarness 的模型 HTTP 客户端。默认只走 HTTPS（配置里显式允许的私网 HTTP 除外），不跳过证书校验；
 * 不自动重试 POST，避免断流后无用户动作地重放请求。
 */
class HarnessHttpClient(private val userAgent: String = "myHarness/unknown(myMusic)") {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /**
     * 发送一次模型请求并把响应翻译成统一事件。阻塞式 OkHttp 调用在 IO 线程执行；
     * 协程取消时立即取消 HTTP call。调用方负责在收到 Done / Failed 后决定是否执行工具。
     */
    suspend fun stream(
        config: HarnessConfig,
        apiKey: String,
        request: HarnessRequest,
        onEvent: (HarnessStreamEvent) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val validation = HarnessWire.validateConfig(config)
        if (validation != null) {
            onEvent(HarnessStreamEvent.Failed("INVALID_CONFIG", validation))
            return@withContext
        }
        val stream = request.stream
        val url: String
        val bodyJson: String
        try {
            url = HarnessWire.endpoint(config, stream)
            bodyJson = HarnessWire.buildBody(request).toString()
        } catch (e: HarnessWireException) {
            onEvent(HarnessStreamEvent.Failed(e.code, e.message ?: "端点地址不合法"))
            return@withContext
        }
        val responseProtocol = if (config.protocol == HarnessProtocol.AZURE_OPENAI && config.azureResponses) {
            HarnessProtocol.OPENAI_RESPONSES
        } else {
            config.protocol
        }
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val builder = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody(mediaType))
            .header("Content-Type", "application/json")
            .header("User-Agent", userAgent)
            .header("Accept", if (stream) {
                if (config.protocol == HarnessProtocol.OLLAMA) "application/x-ndjson" else "text/event-stream"
            } else "application/json")
        HarnessWire.authHeaders(config, apiKey).forEach { (k, v) -> builder.header(k, v) }

        val call = client.newCall(builder.build())
        val job = currentCoroutineContext()[Job]
        val cancelHandle = job?.invokeOnCompletion { cause ->
            if (cause is CancellationException) runCatching { call.cancel() }
        }
        try {
            val response = call.execute()
            response.use { resp ->
                if (!resp.isSuccessful) {
                    val errBody = runCatching { resp.body?.string().orEmpty().take(2048) }.getOrDefault("")
                    val detail = runCatching {
                        HarnessWire.json.parseToJsonElement(errBody).let { el ->
                            val obj = el as? kotlinx.serialization.json.JsonObject
                            val err = obj?.get("error")
                            when (err) {
                                is kotlinx.serialization.json.JsonObject -> err["message"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
                                is kotlinx.serialization.json.JsonPrimitive -> err.contentOrNull
                                else -> obj?.get("message")?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
                            }
                        }
                    }.getOrNull().orEmpty().ifBlank { friendlyHttpError(resp.code) }
                    val searchUnsupported = request.nativeWebSearch && resp.code in listOf(400, 422) &&
                        errBody.contains(Regex("tool|web.?search|google_search", RegexOption.IGNORE_CASE)) &&
                        errBody.contains(
                            Regex(
                                "unsupported|not supported|unknown|unrecognized|not available|supported values|invalid value|not allowed|not permitted",
                                RegexOption.IGNORE_CASE,
                            ),
                        )
                    val code = if (searchUnsupported) "SEARCH_UNSUPPORTED" else when (resp.code) {
                        401, 403 -> "AUTH_FAILED"
                        404 -> "ENDPOINT_NOT_FOUND"
                        429 -> "RATE_LIMITED"
                        else -> "HTTP_ERROR"
                    }
                    onEvent(HarnessStreamEvent.Failed(code, detail.take(300)))
                    return@withContext
                }
                val source = resp.body?.source()
                if (source == null) {
                    onEvent(HarnessStreamEvent.Failed("EMPTY_RESPONSE", "模型服务返回了空响应"))
                    return@withContext
                }
                if (!stream) {
                    val text = source.readUtf8()
                    HarnessWire.parseNonStream(responseProtocol, text).forEach(onEvent)
                    return@withContext
                }
                val translator = HarnessWire.StreamTranslator(responseProtocol)
                fun emit(events: List<HarnessStreamEvent>) {
                    events.forEach(onEvent)
                }
                if (config.protocol == HarnessProtocol.OLLAMA) {
                    var sawDone = false
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = source.readUtf8Line() ?: break
                        if (line.isBlank()) continue
                        val events = translator.translate(null, line)
                        if (events.any { it is HarnessStreamEvent.Done || it is HarnessStreamEvent.Failed }) sawDone = true
                        emit(events)
                    }
                    if (!sawDone) emit(translator.onEof())
                } else {
                    val decoder = HarnessWire.SseDecoder { eventName, data ->
                        val events = translator.translate(eventName, data)
                        emit(events)
                    }
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val line = source.readUtf8Line() ?: break
                        decoder.feed(line)
                    }
                    decoder.end()
                    emit(translator.onEof())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            onEvent(HarnessStreamEvent.Failed("NETWORK_ERROR", friendlyNetworkError(e)))
        } catch (e: Exception) {
            onEvent(HarnessStreamEvent.Failed("UPSTREAM_ERROR", (e.message ?: e.javaClass.simpleName).take(200)))
        } finally {
            cancelHandle?.dispose()
        }
    }

    private fun friendlyHttpError(code: Int): String = when (code) {
        400 -> "请求被拒绝（HTTP 400），请检查协议和参数"
        401 -> "鉴权失败（HTTP 401），请检查 API Key"
        403 -> "没有访问权限（HTTP 403）"
        404 -> "找不到端点（HTTP 404），请检查服务地址、模型名或部署名"
        408 -> "模型服务请求超时（HTTP 408）"
        429 -> "模型服务限流（HTTP 429），请稍后再试"
        in 300..399 -> "服务地址发生了跳转（HTTP $code），应用不跟随跳转，请直接填写跳转后的最终地址"
        in 500..599 -> "模型服务暂时不可用（HTTP $code）"
        else -> "模型服务返回 HTTP $code"
    }

    private fun friendlyNetworkError(e: IOException): String = when {
        e.message?.contains("timeout", ignoreCase = true) == true -> "连接模型服务超时"
        e.message?.contains("Unable to resolve host", ignoreCase = true) == true -> "无法解析服务地址"
        e.message?.contains("Failed to connect", ignoreCase = true) == true -> "无法连接模型服务"
        else -> "网络错误：${e.message?.take(120) ?: "连接失败"}"
    }
}
