package com.github.mytv.music.harness

import android.util.Base64
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.UUID

/** 统一流式事件：适配器只往这里翻译，权限和工具执行只在内核里做。 */
sealed interface HarnessStreamEvent {
    data class TextDelta(val text: String) : HarnessStreamEvent
    data class ToolCallStarted(val key: String, val id: String = "", val name: String = "") : HarnessStreamEvent
    data class ToolArgumentDelta(val key: String, val delta: String) : HarnessStreamEvent
    data class ToolCallReady(val call: HarnessToolCall) : HarnessStreamEvent
    data class Usage(val inputTokens: Int? = null, val outputTokens: Int? = null) : HarnessStreamEvent
    /** [toolUse] 为 true 才允许把完整且校验通过的候选提交网关。 */
    data class Done(val toolUse: Boolean) : HarnessStreamEvent
    data class Failed(val code: String, val message: String) : HarnessStreamEvent
}

data class HarnessToolSpec(
    val name: String,
    val description: String,
    val parameters: JsonObject,
)

data class HarnessAttachmentPayload(
    val id: String,
    val kind: String, // IMAGE | AUDIO
    val mime: String,
    val bytes: ByteArray,
)

data class HarnessOutboundMessage(
    val role: String,
    val text: String = "",
    val toolCalls: List<HarnessToolCall> = emptyList(),
    val toolCallId: String = "",
    val toolName: String = "",
    val attachments: List<HarnessAttachmentPayload> = emptyList(),
)

data class HarnessRequest(
    val config: HarnessConfig,
    val system: String,
    val messages: List<HarnessOutboundMessage>,
    val tools: List<HarnessToolSpec>,
    val stream: Boolean,
    val nativeWebSearch: Boolean = false,
    /** 请求级温度；null 时不发送，避免把分类参数带给聊天 / 推理请求。 */
    val temperature: Double? = null,
)

/** 协议适配失败或上游错误时抛出的可读错误；[retryable] 表示稍后重试可能成功。 */
class HarnessWireException(
    val code: String,
    message: String,
    val retryable: Boolean = false,
) : Exception(message)

object HarnessWire {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; explicitNulls = false }

    // ---------- 端点与请求头 ----------

    fun endpoint(config: HarnessConfig, stream: Boolean): String {
        val base = config.baseUrl.trim().trimEnd('/')
        if (base.isBlank()) throw HarnessWireException("INVALID_CONFIG", "服务地址还是空的")
        return when (config.protocol) {
            HarnessProtocol.OPENAI_CHAT -> if (base.endsWith("/chat/completions")) base else "$base/chat/completions"
            HarnessProtocol.OPENAI_RESPONSES -> "$base/responses"
            HarnessProtocol.ANTHROPIC_MESSAGES ->
                if (base.endsWith("/v1")) "$base/messages" else "$base/v1/messages"
            HarnessProtocol.GEMINI -> {
                val root = if (base.contains("/v1beta")) base else "$base/v1beta"
                val model = config.model.trim().removePrefix("models/").removePrefix("models/")
                if (model.isBlank()) throw HarnessWireException("INVALID_CONFIG", "Gemini 需要填写模型名")
                val suffix = if (stream) ":streamGenerateContent?alt=sse" else ":generateContent"
                "$root/models/$model$suffix"
            }
            HarnessProtocol.OLLAMA -> "$base/api/chat"
            HarnessProtocol.AZURE_OPENAI -> {
                if (config.azureResponses) {
                    "$base/openai/responses?api-version=${config.apiVersion.ifBlank { "2025-04-01-preview" }}"
                } else {
                    val deployment = config.deployment.trim().ifBlank { config.model.trim() }
                    if (deployment.isBlank()) throw HarnessWireException("INVALID_CONFIG", "Azure 需要填写部署名")
                    "$base/openai/deployments/$deployment/chat/completions?api-version=${config.apiVersion.ifBlank { "2024-10-21" }}"
                }
            }
        }
    }

    /** 按协议生成认证头；密钥只进请求头，不进 URL、日志或二维码。 */
    fun authHeaders(config: HarnessConfig, apiKey: String): Map<String, String> {
        val key = apiKey.trim()
        return when (config.protocol) {
            HarnessProtocol.OPENAI_CHAT, HarnessProtocol.OPENAI_RESPONSES ->
                if (key.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $key")
            HarnessProtocol.ANTHROPIC_MESSAGES -> buildMap {
                if (key.isNotBlank()) put("x-api-key", key)
                put("anthropic-version", "2023-06-01")
            }
            HarnessProtocol.GEMINI -> if (key.isBlank()) emptyMap() else mapOf("x-goog-api-key" to key)
            HarnessProtocol.OLLAMA -> if (key.isBlank()) emptyMap() else mapOf("Authorization" to "Bearer $key")
            HarnessProtocol.AZURE_OPENAI -> if (key.isBlank()) emptyMap() else mapOf("api-key" to key)
        }
    }

    /** 默认协议要求的路径是否与用户填写的 Base URL 一致；只用于连接测试前的提示。 */
    fun validateConfig(config: HarnessConfig): String? {
        if (config.baseUrl.isBlank()) return "请填写服务地址"
        if (config.model.isBlank() && !(config.protocol == HarnessProtocol.AZURE_OPENAI && config.deployment.isNotBlank())) {
            return "请填写模型名"
        }
        val uri = runCatching { java.net.URI(config.baseUrl.trim()) }.getOrNull()
            ?: return "服务地址格式不正确，请填写完整地址（例如 https://api.example.com/v1）"
        if (uri.host.isNullOrBlank()) return "服务地址必须是完整地址（例如 https://api.example.com/v1）"
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) {
            return if (config.protocol == HarnessProtocol.AZURE_OPENAI) {
                "服务地址不能带账号、查询参数或片段；Azure 的 api-version 请填到「API 版本」栏"
            } else {
                "服务地址不能带账号、查询参数或片段"
            }
        }
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme != "https" && scheme != "http") return "服务地址必须以 https:// 或 http:// 开头"
        if (scheme == "http") {
            val host = uri.host?.lowercase().orEmpty()
            val isLocal = HarnessEndpointPolicy.isPrivateOrLoopback(host)
            if (!isLocal) return "公网地址必须使用 HTTPS"
            if (!config.allowLanHttp) return "局域网 HTTP 请打开「允许局域网 HTTP」"
        }
        return null
    }

    // ---------- 请求体 ----------

    fun buildBody(request: HarnessRequest): JsonObject {
        val body = when (request.config.protocol) {
            HarnessProtocol.OPENAI_CHAT -> chatBody(request, azure = false)
            HarnessProtocol.OPENAI_RESPONSES -> responsesBody(request, azure = false)
            HarnessProtocol.ANTHROPIC_MESSAGES -> anthropicBody(request)
            HarnessProtocol.GEMINI -> geminiBody(request)
            HarnessProtocol.OLLAMA -> ollamaBody(request)
            HarnessProtocol.AZURE_OPENAI -> if (request.config.azureResponses) {
                responsesBody(request, azure = true)
            } else {
                chatBody(request, azure = true)
            }
        }.toMutableMap()
        request.temperature?.let { temperature ->
            when (request.config.protocol) {
                HarnessProtocol.GEMINI -> {
                    val generation = (body["generationConfig"] as? JsonObject).orEmpty()
                    body["generationConfig"] = JsonObject(generation + ("temperature" to JsonPrimitive(temperature)))
                }
                HarnessProtocol.OLLAMA -> body["options"] = buildJsonObject { put("temperature", temperature) }
                else -> body["temperature"] = JsonPrimitive(temperature)
            }
        }
        if (request.nativeWebSearch) {
            val searchTool = when (request.config.protocol) {
                HarnessProtocol.OPENAI_CHAT ->
                    throw HarnessWireException("SEARCH_UNSUPPORTED", "Chat Completions 协议不支持原生网页搜索，请改用 Responses 或外部搜索")
                HarnessProtocol.OPENAI_RESPONSES ->
                    buildJsonObject { put("type", "web_search") }
                HarnessProtocol.ANTHROPIC_MESSAGES -> buildJsonObject {
                    put("type", "web_search_20250305")
                    put("name", "web_search")
                    put("max_uses", 3)
                }
                HarnessProtocol.GEMINI -> buildJsonObject { put("google_search", buildJsonObject {}) }
                HarnessProtocol.OLLAMA -> throw HarnessWireException("SEARCH_UNSUPPORTED", "当前协议不提供原生网页搜索")
                HarnessProtocol.AZURE_OPENAI -> if (request.config.azureResponses) {
                    buildJsonObject { put("type", "web_search") }
                } else {
                    throw HarnessWireException("SEARCH_UNSUPPORTED", "Azure Chat Completions 不支持原生网页搜索，请改用 Azure Responses")
                }
            }
            body["tools"] = JsonArray((body["tools"] as? JsonArray).orEmpty() + searchTool)
        }
        return JsonObject(body)
    }

    private fun chatBody(request: HarnessRequest, azure: Boolean): JsonObject = buildJsonObject {
        if (!azure) put("model", request.config.model.trim())
        put("stream", request.stream)
        if (request.config.maxTokens > 0) put("max_tokens", request.config.maxTokens)
        val effort = request.config.reasoning.wire
        if (effort.isNotBlank()) put("reasoning_effort", effort)
        put("messages", buildJsonArray {
            if (request.system.isNotBlank()) {
                add(buildJsonObject { put("role", "system"); put("content", request.system) })
            }
            request.messages.forEach { msg ->
                when (msg.role) {
                    "user" -> add(buildJsonObject {
                        put("role", "user")
                        val media = msg.attachments.filter { it.kind == "IMAGE" || (it.kind == "AUDIO" && request.config.supportsAudio) }
                        if (media.isEmpty()) {
                            put("content", msg.text)
                        } else {
                            put("content", buildJsonArray {
                                media.forEach { att ->
                                    when (att.kind) {
                                        "IMAGE" -> add(buildJsonObject {
                                            put("type", "image_url")
                                            put("image_url", buildJsonObject {
                                                put("url", "data:${att.mime};base64,${b64(att.bytes)}")
                                            })
                                        })
                                        "AUDIO" -> add(buildJsonObject {
                                            put("type", "input_audio")
                                            put("input_audio", buildJsonObject {
                                                put("data", b64(att.bytes))
                                                put("format", "wav")
                                            })
                                        })
                                    }
                                }
                                if (msg.text.isNotBlank()) add(buildJsonObject { put("type", "text"); put("text", msg.text) })
                            })
                        }
                    })
                    "assistant" -> add(buildJsonObject {
                        put("role", "assistant")
                        put("content", if (msg.text.isBlank()) JsonNull else JsonPrimitive(msg.text))
                        if (msg.toolCalls.isNotEmpty()) {
                            put("tool_calls", buildJsonArray {
                                msg.toolCalls.forEach { call ->
                                    add(buildJsonObject {
                                        put("id", call.id)
                                        put("type", "function")
                                        put("function", buildJsonObject {
                                            put("name", call.name)
                                            put("arguments", call.arguments)
                                        })
                                    })
                                }
                            })
                        }
                    })
                    "tool" -> add(buildJsonObject {
                        put("role", "tool")
                        put("tool_call_id", msg.toolCallId)
                        put("content", msg.text)
                    })
                }
            }
        })
        if (request.tools.isNotEmpty()) {
            put("tools", buildJsonArray {
                request.tools.forEach { tool ->
                    add(buildJsonObject {
                        put("type", "function")
                        put("function", buildJsonObject {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("parameters", tool.parameters)
                        })
                    })
                }
            })
            put("tool_choice", "auto")
        }
    }

    private fun responsesBody(request: HarnessRequest, azure: Boolean): JsonObject = buildJsonObject {
        if (!azure) put("model", request.config.model.trim()) else put("model", request.config.model.trim().ifBlank { request.config.deployment.trim() })
        put("stream", request.stream)
        val effort = request.config.reasoning.wire
        if (effort.isNotBlank()) put("reasoning", buildJsonObject { put("effort", effort) })
        if (request.system.isNotBlank()) put("instructions", request.system)
        if (request.config.maxTokens > 0) put("max_output_tokens", request.config.maxTokens)
        put("input", buildJsonArray {
            request.messages.forEach { msg ->
                when (msg.role) {
                    "user" -> add(buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            msg.attachments.forEach { att ->
                                when (att.kind) {
                                    "IMAGE" -> add(buildJsonObject {
                                        put("type", "input_image")
                                        put("image_url", "data:${att.mime};base64,${b64(att.bytes)}")
                                    })
                                    "AUDIO" -> if (request.config.supportsAudio) add(buildJsonObject {
                                        put("type", "input_audio")
                                        put("input_audio", buildJsonObject {
                                            put("data", b64(att.bytes))
                                            put("format", "wav")
                                        })
                                    })
                                }
                            }
                            if (msg.text.isNotBlank() || msg.attachments.isEmpty()) {
                                add(buildJsonObject { put("type", "input_text"); put("text", msg.text) })
                            }
                        })
                    })
                    "assistant" -> {
                        if (msg.text.isNotBlank()) add(buildJsonObject {
                            put("type", "message")
                            put("role", "assistant")
                            put("content", buildJsonArray {
                                add(buildJsonObject { put("type", "output_text"); put("text", msg.text) })
                            })
                        })
                        msg.toolCalls.forEach { call ->
                            add(buildJsonObject {
                                put("type", "function_call")
                                put("call_id", call.id)
                                put("name", call.name)
                                put("arguments", call.arguments)
                            })
                        }
                    }
                    "tool" -> add(buildJsonObject {
                        put("type", "function_call_output")
                        put("call_id", msg.toolCallId)
                        put("output", msg.text)
                    })
                }
            }
        })
        if (request.tools.isNotEmpty()) {
            put("tools", buildJsonArray {
                request.tools.forEach { tool ->
                    add(buildJsonObject {
                        put("type", "function")
                        put("name", tool.name)
                        put("description", tool.description)
                        put("parameters", tool.parameters)
                    })
                }
            })
            put("tool_choice", "auto")
        }
    }

    private fun anthropicBody(request: HarnessRequest): JsonObject = buildJsonObject {
        put("model", request.config.model.trim())
        put("max_tokens", request.config.maxTokens.coerceAtLeast(256))
        if (request.system.isNotBlank()) put("system", request.system)
        put("stream", request.stream)
        when (request.config.reasoning) {
            HarnessReasoning.DEFAULT -> Unit
            HarnessReasoning.OFF -> put("thinking", buildJsonObject { put("type", "disabled") })
            else -> {
                put("thinking", buildJsonObject { put("type", "adaptive") })
                put("output_config", buildJsonObject { put("effort", request.config.reasoning.wire) })
            }
        }
        put("messages", buildJsonArray {
            // Anthropic 要求 user / assistant 严格交替；连续同角色合并。
            data class Turn(val role: String, val blocks: MutableList<JsonElement>)
            val turns = mutableListOf<Turn>()
            fun push(role: String, vararg blocks: JsonElement) {
                if (blocks.isEmpty()) return
                val last = turns.lastOrNull()
                if (last != null && last.role == role) last.blocks.addAll(blocks) else turns.add(Turn(role, blocks.toMutableList()))
            }
            request.messages.forEach { msg ->
                when (msg.role) {
                    "user" -> push("user", *buildUserBlocks(msg, request.config).toTypedArray())
                    "assistant" -> {
                        val blocks = mutableListOf<JsonElement>()
                        if (msg.text.isNotBlank()) blocks += buildJsonObject {
                            put("type", "text"); put("text", msg.text)
                        }
                        msg.toolCalls.forEach { call ->
                            val input = runCatching { json.parseToJsonElement(call.arguments).jsonObject }.getOrElse { JsonObject(emptyMap()) }
                            blocks += buildJsonObject {
                                put("type", "tool_use")
                                put("id", call.id)
                                put("name", call.name)
                                put("input", input)
                            }
                        }
                        push("assistant", *blocks.toTypedArray())
                    }
                    "tool" -> push("user", buildJsonObject {
                        put("type", "tool_result")
                        put("tool_use_id", msg.toolCallId)
                        put("content", msg.text)
                    })
                }
            }
            turns.forEach { turn ->
                add(buildJsonObject {
                    put("role", turn.role)
                    put("content", JsonArray(turn.blocks))
                })
            }
        })
        if (request.tools.isNotEmpty()) {
            put("tools", buildJsonArray {
                request.tools.forEach { tool ->
                    add(buildJsonObject {
                        put("name", tool.name)
                        put("description", tool.description)
                        put("input_schema", tool.parameters)
                    })
                }
            })
        }
    }

    private fun buildUserBlocks(msg: HarnessOutboundMessage, config: HarnessConfig): List<JsonElement> {
        val blocks = mutableListOf<JsonElement>()
        msg.attachments.forEach { att ->
            if (att.kind == "IMAGE") blocks += buildJsonObject {
                put("type", "image")
                put("source", buildJsonObject {
                    put("type", "base64")
                    put("media_type", att.mime)
                    put("data", b64(att.bytes))
                })
            }
        }
        if (msg.text.isNotBlank()) blocks += buildJsonObject { put("type", "text"); put("text", msg.text) }
        return blocks
    }

    private fun geminiBody(request: HarnessRequest): JsonObject = buildJsonObject {
        if (request.system.isNotBlank()) put("systemInstruction", buildJsonObject {
            put("parts", buildJsonArray { add(buildJsonObject { put("text", request.system) }) })
        })
        put("contents", buildJsonArray {
            data class Turn(val role: String, val parts: MutableList<JsonElement>)
            val turns = mutableListOf<Turn>()
            fun push(role: String, parts: List<JsonElement>) {
                if (parts.isEmpty()) return
                val last = turns.lastOrNull()
                // Gemini 的 tool 结果也是 user 角色，需要与紧邻的 user 合并
                if (last != null && last.role == role) last.parts.addAll(parts) else turns.add(Turn(role, parts.toMutableList()))
            }
            request.messages.forEach { msg ->
                when (msg.role) {
                    "user" -> {
                        val parts = mutableListOf<JsonElement>()
                        msg.attachments.forEach { att ->
                            if (att.kind == "IMAGE" || (att.kind == "AUDIO" && request.config.supportsAudio)) parts += buildJsonObject {
                                put("inlineData", buildJsonObject {
                                    put("mimeType", att.mime)
                                    put("data", b64(att.bytes))
                                })
                            }
                        }
                        if (msg.text.isNotBlank()) parts += buildJsonObject { put("text", msg.text) }
                        push("user", parts)
                    }
                    "assistant" -> {
                        val parts = mutableListOf<JsonElement>()
                        if (msg.text.isNotBlank()) parts += buildJsonObject { put("text", msg.text) }
                        msg.toolCalls.forEach { call ->
                            val args = runCatching { json.parseToJsonElement(call.arguments).jsonObject }.getOrElse { JsonObject(emptyMap()) }
                            parts += buildJsonObject {
                                put("functionCall", buildJsonObject {
                                    put("name", call.name)
                                    put("args", args)
                                })
                            }
                        }
                        push("model", parts)
                    }
                    "tool" -> {
                        val content = runCatching { json.parseToJsonElement(msg.text) }.getOrNull()
                        val response = when (content) {
                            is JsonObject -> content
                            null -> JsonObject(emptyMap())
                            else -> buildJsonObject { put("result", msg.text) }
                        }
                        push("user", listOf(buildJsonObject {
                            put("functionResponse", buildJsonObject {
                                put("name", msg.toolName.ifBlank { "tool" })
                                put("response", response)
                            })
                        }))
                    }
                }
            }
            turns.forEach { turn ->
                add(buildJsonObject {
                    put("role", turn.role)
                    put("parts", JsonArray(turn.parts))
                })
            }
        })
        if (request.tools.isNotEmpty()) {
            put("tools", buildJsonArray {
                add(buildJsonObject {
                    put("functionDeclarations", buildJsonArray {
                        request.tools.forEach { tool ->
                            add(buildJsonObject {
                                put("name", tool.name)
                                put("description", tool.description)
                                put("parameters", tool.parameters)
                            })
                        }
                    })
                })
            })
        }
        when (request.config.reasoning) {
            HarnessReasoning.DEFAULT -> Unit
            else -> {
                val budget = when (request.config.reasoning) {
                    HarnessReasoning.OFF -> 0
                    HarnessReasoning.LOW -> 1024
                    HarnessReasoning.MEDIUM -> 8192
                    HarnessReasoning.HIGH -> 24576
                    HarnessReasoning.DEFAULT -> 0
                }
                put("generationConfig", buildJsonObject {
                    put("thinkingConfig", buildJsonObject { put("thinkingBudget", budget) })
                })
            }
        }
    }

    private fun ollamaBody(request: HarnessRequest): JsonObject = buildJsonObject {
        put("model", request.config.model.trim())
        put("stream", request.stream)
        when (request.config.reasoning) {
            HarnessReasoning.DEFAULT -> Unit
            HarnessReasoning.OFF -> put("think", false)
            else -> put("think", request.config.reasoning.wire)
        }
        put("messages", buildJsonArray {
            if (request.system.isNotBlank()) add(buildJsonObject { put("role", "system"); put("content", request.system) })
            request.messages.forEach { msg ->
                when (msg.role) {
                    "user" -> add(buildJsonObject {
                        put("role", "user")
                        put("content", msg.text)
                        val images = msg.attachments.filter { it.kind == "IMAGE" }.map { b64(it.bytes) }
                        if (images.isNotEmpty()) put("images", buildJsonArray { images.forEach { add(JsonPrimitive(it)) } })
                    })
                    "assistant" -> add(buildJsonObject {
                        put("role", "assistant")
                        put("content", msg.text)
                        if (msg.toolCalls.isNotEmpty()) {
                            put("tool_calls", buildJsonArray {
                                msg.toolCalls.forEach { call ->
                                    val args = runCatching { json.parseToJsonElement(call.arguments) }.getOrElse { JsonObject(emptyMap()) }
                                    add(buildJsonObject {
                                        put("function", buildJsonObject {
                                            put("name", call.name)
                                            put("arguments", args)
                                        })
                                    })
                                }
                            })
                        }
                    })
                    "tool" -> add(buildJsonObject {
                        put("role", "tool")
                        put("content", msg.text)
                        put("tool_name", msg.toolName)
                    })
                }
            }
        })
        if (request.tools.isNotEmpty()) {
            put("tools", buildJsonArray {
                request.tools.forEach { tool ->
                    add(buildJsonObject {
                        put("type", "function")
                        put("function", buildJsonObject {
                            put("name", tool.name)
                            put("description", tool.description)
                            put("parameters", tool.parameters)
                        })
                    })
                }
            })
        }
    }

    private fun b64(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.NO_WRAP)

    // ---------- 流式解析 ----------

    /** SSE 增量解析：多行 data 合并、注释心跳忽略、CRLF / LF / CR 都接受。 */
    class SseDecoder(private val onEvent: (eventName: String?, data: String) -> Unit) {
        private val data = StringBuilder()
        private var eventName: String? = null
        private var hasData = false

        fun feed(line: String) {
            if (line.isEmpty()) {
                dispatch()
                return
            }
            if (line.startsWith(":")) return
            val idx = line.indexOf(':')
            val field = if (idx < 0) line else line.substring(0, idx)
            var value = if (idx < 0) "" else line.substring(idx + 1)
            if (value.startsWith(" ")) value = value.substring(1)
            when (field) {
                "data" -> {
                    if (hasData) data.append('\n')
                    data.append(value)
                    hasData = true
                }
                "event" -> eventName = value
                else -> Unit // id / retry 不用于自动重连
            }
        }

        fun end() {
            dispatch()
        }

        private fun dispatch() {
            if (hasData) {
                onEvent(eventName, data.toString())
                hasData = false
                data.clear()
            }
            eventName = null
        }
    }

    /** 把流式 payload 翻译成统一事件；同一实例处理整条响应。 */
    class StreamTranslator(private val protocol: HarnessProtocol) {
        // Chat Completions：按 index 累积
        private data class PartialCall(val key: String, var id: String = "", var name: String = "", val args: StringBuilder = StringBuilder())
        private val chatCalls = linkedMapOf<Int, PartialCall>()
        // Anthropic：按 content block index 累积
        private val anthropicBlocks = linkedMapOf<Int, PartialCall>()
        private val anthropicToolIndices = mutableSetOf<Int>()
        private var anthropicStopReason: String? = null
        // Responses：按 item id / call id 累积
        private val responseCalls = linkedMapOf<String, PartialCall>()
        private var geminiHasTools = false
        private val readyKeys = mutableSetOf<String>()
        private var doneEmitted = false
        private var failed = false

        fun translate(eventName: String?, payload: String): List<HarnessStreamEvent> {
            if (failed) return emptyList()
            if (payload.trim() == "[DONE]") {
                if (protocol == HarnessProtocol.OPENAI_CHAT || protocol == HarnessProtocol.AZURE_OPENAI) {
                    return finishChat()
                }
                return emptyList()
            }
            val element = runCatching { json.parseToJsonElement(payload) }.getOrElse {
                failed = true
                return listOf(HarnessStreamEvent.Failed("INVALID_STREAM", "流式响应不是合法 JSON"))
            }
            val obj = element as? JsonObject ?: return emptyList()
            return when (protocol) {
                HarnessProtocol.OPENAI_CHAT, HarnessProtocol.AZURE_OPENAI -> chatChunk(obj)
                HarnessProtocol.OPENAI_RESPONSES -> responsesEvent(obj, eventName)
                HarnessProtocol.ANTHROPIC_MESSAGES -> anthropicEvent(obj, eventName)
                HarnessProtocol.GEMINI -> geminiChunk(obj)
                HarnessProtocol.OLLAMA -> ollamaLine(obj)
            }
        }

        /** 流在终态前结束（EOF）时调用；未收到合法 Done 一律视为不完整。 */
        fun onEof(): List<HarnessStreamEvent> {
            if (failed || doneEmitted) return emptyList()
            failed = true
            return listOf(HarnessStreamEvent.Failed("INCOMPLETE", "连接在响应结束前中断"))
        }

        // ----- Chat Completions -----
        private fun chatChunk(obj: JsonObject): List<HarnessStreamEvent> {
            if (obj["error"] != null) return failFromError(obj["error"])
            val events = mutableListOf<HarnessStreamEvent>()
            obj["usage"]?.let { usageEvents(it, events) }
            val choices = obj["choices"] as? JsonArray ?: return events
            choices.forEach { choiceEl ->
                val choice = choiceEl as? JsonObject ?: return@forEach
                val delta = choice["delta"] as? JsonObject
                delta?.get("content")?.let { c ->
                    val text = (c as? JsonPrimitive)?.contentOrNull
                    if (!text.isNullOrEmpty()) events += HarnessStreamEvent.TextDelta(text)
                }
                (delta?.get("tool_calls") as? JsonArray)?.forEach { callEl ->
                    val call = callEl as? JsonObject ?: return@forEach
                    val index = call["index"]?.jsonPrimitive?.intOrNull ?: 0
                    val partial = chatCalls.getOrPut(index) { PartialCall(key = "chat:$index") }
                    if (partial.id.isEmpty()) partial.id = call["id"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val fn = call["function"] as? JsonObject
                    val name = fn?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (partial.name.isEmpty() && name.isNotEmpty()) {
                        partial.name = name
                        events += HarnessStreamEvent.ToolCallStarted(partial.key, partial.id.ifBlank { "call_$index" }, partial.name)
                    } else if (partial.id.isNotEmpty() && partial.id != "call_$index" && events.none { it is HarnessStreamEvent.ToolCallStarted && it.key == partial.key }) {
                        events += HarnessStreamEvent.ToolCallStarted(partial.key, partial.id, partial.name)
                    }
                    fn?.get("arguments")?.let { argsEl ->
                        val deltaText = (argsEl as? JsonPrimitive)?.contentOrNull.orEmpty()
                        if (deltaText.isNotEmpty()) {
                            partial.args.append(deltaText)
                            events += HarnessStreamEvent.ToolArgumentDelta(partial.key, deltaText)
                        }
                    }
                }
                val finish = choice["finish_reason"]?.jsonPrimitive?.contentOrNull
                if (!finish.isNullOrBlank()) {
                    when (finish) {
                        "tool_calls", "function_call" -> events += finishChat(forceToolUse = true, finishReason = finish)
                        "length", "max_tokens" -> events += fail("OUTPUT_TRUNCATED", "模型输出被长度上限截断")
                        "content_filter" -> events += fail("REFUSED", "模型因内容过滤拒绝回答")
                        else -> events += finishChat(forceToolUse = null, finishReason = finish)
                    }
                }
            }
            return events
        }

        private fun finishChat(forceToolUse: Boolean? = null, finishReason: String? = null): List<HarnessStreamEvent> {
            if (doneEmitted) return emptyList()
            if (failed) return emptyList()
            val events = mutableListOf<HarnessStreamEvent>()
            chatCalls.values.forEach { partial ->
                if (partial.name.isNotBlank() && readyKeys.add(partial.key)) {
                    events += HarnessStreamEvent.ToolCallReady(HarnessToolCall(
                        id = partial.id.ifBlank { partial.key },
                        name = partial.name,
                        arguments = partial.args.toString().ifBlank { "{}" },
                    ))
                }
            }
            val hasTools = chatCalls.values.any { it.name.isNotBlank() }
            val toolUse = forceToolUse ?: hasTools
            doneEmitted = true
            events += HarnessStreamEvent.Done(toolUse)
            return events
        }

        // ----- Responses -----
        private fun responsesEvent(obj: JsonObject, eventName: String?): List<HarnessStreamEvent> {
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: eventName.orEmpty()
            val events = mutableListOf<HarnessStreamEvent>()
            when (type) {
                "response.output_text.delta", "response.refusal.delta" -> {
                    val delta = obj["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (delta.isNotEmpty()) events += HarnessStreamEvent.TextDelta(delta)
                }
                "response.output_item.added" -> {
                    val item = obj["item"] as? JsonObject ?: return events
                    if (item["type"]?.jsonPrimitive?.contentOrNull == "function_call") {
                        val key = item["id"]?.jsonPrimitive?.contentOrNull ?: item["call_id"]?.jsonPrimitive?.contentOrNull ?: return events
                        val partial = PartialCall(
                            key = key,
                            id = item["call_id"]?.jsonPrimitive?.contentOrNull ?: key,
                            name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                        )
                        responseCalls[key] = partial
                        events += HarnessStreamEvent.ToolCallStarted(key, partial.id, partial.name)
                    }
                }
                "response.function_call_arguments.delta" -> {
                    val key = (obj["item_id"] ?: obj["call_id"])?.jsonPrimitive?.contentOrNull ?: return events
                    val partial = responseCalls[key] ?: PartialCall(key).also { responseCalls[key] = it }
                    val delta = obj["delta"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (delta.isNotEmpty()) {
                        partial.args.append(delta)
                        events += HarnessStreamEvent.ToolArgumentDelta(key, delta)
                    }
                }
                "response.function_call_arguments.done" -> {
                    val key = (obj["item_id"] ?: obj["call_id"])?.jsonPrimitive?.contentOrNull ?: return events
                    val partial = responseCalls.getOrPut(key) { PartialCall(key) }
                    val args = obj["arguments"]?.jsonPrimitive?.contentOrNull
                    if (!args.isNullOrBlank() && partial.args.isEmpty()) partial.args.append(args)
                }
                "response.output_item.done" -> {
                    val item = obj["item"] as? JsonObject ?: return events
                    if (item["type"]?.jsonPrimitive?.contentOrNull == "function_call") {
                        val key = item["id"]?.jsonPrimitive?.contentOrNull ?: item["call_id"]?.jsonPrimitive?.contentOrNull ?: return events
                        val partial = responseCalls.getOrPut(key) { PartialCall(key) }
                        if (partial.name.isBlank()) partial.name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (partial.id.isBlank() || partial.id == key) partial.id = item["call_id"]?.jsonPrimitive?.contentOrNull ?: partial.id
                        val args = item["arguments"]?.jsonPrimitive?.contentOrNull
                        if (!args.isNullOrBlank()) {
                            partial.args.clear(); partial.args.append(args)
                        }
                        if (partial.name.isNotBlank() && partial.id.isNotBlank() && readyKeys.add(key)) {
                            events += HarnessStreamEvent.ToolCallReady(HarnessToolCall(partial.id, partial.name, partial.args.toString().ifBlank { "{}" }))
                        }
                    }
                }
                "response.completed", "response.incomplete", "response.failed" -> {
                    val response = obj["response"] as? JsonObject
                    response?.get("usage")?.let { usageEvents(it, events) }
                    if (!doneEmitted) {
                        if (type == "response.failed") {
                            failed = true
                            events += HarnessStreamEvent.Failed("UPSTREAM_ERROR", "模型服务返回失败")
                        } else if (type == "response.incomplete") {
                            val reason = response?.get("incomplete_details")?.let { (it as? JsonObject)?.get("reason")?.jsonPrimitive?.contentOrNull }
                            failed = true
                            events += HarnessStreamEvent.Failed("OUTPUT_TRUNCATED", "响应不完整：${reason ?: "incomplete"}")
                        } else {
                            doneEmitted = true
                            events += HarnessStreamEvent.Done(responseCalls.values.any { it.name.isNotBlank() })
                        }
                    }
                }
                "error", "response.error" -> {
                    failed = true
                    events += HarnessStreamEvent.Failed("UPSTREAM_ERROR", errorMessage(obj))
                }
            }
            return events
        }

        // ----- Anthropic -----
        private fun anthropicEvent(obj: JsonObject, eventName: String?): List<HarnessStreamEvent> {
            val type = obj["type"]?.jsonPrimitive?.contentOrNull ?: eventName.orEmpty()
            val events = mutableListOf<HarnessStreamEvent>()
            when (type) {
                "message_start" -> {
                    val message = obj["message"] as? JsonObject
                    message?.get("usage")?.let { usageEvents(it, events) }
                }
                "content_block_start" -> {
                    val index = obj["index"]?.jsonPrimitive?.intOrNull ?: 0
                    val block = obj["content_block"] as? JsonObject ?: return events
                    when (block["type"]?.jsonPrimitive?.contentOrNull) {
                        "tool_use" -> {
                            val partial = PartialCall(
                                key = "anthropic:$index",
                                id = block["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                name = block["name"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                            )
                            val initial = block["input"] as? JsonObject
                            if (initial != null && initial.isNotEmpty()) partial.args.append(initial.toString())
                            anthropicBlocks[index] = partial
                            anthropicToolIndices += index
                            events += HarnessStreamEvent.ToolCallStarted(partial.key, partial.id, partial.name)
                        }
                        "text" -> {
                            val text = block["text"]?.jsonPrimitive?.contentOrNull
                            if (!text.isNullOrEmpty()) events += HarnessStreamEvent.TextDelta(text)
                        }
                    }
                }
                "content_block_delta" -> {
                    val index = obj["index"]?.jsonPrimitive?.intOrNull ?: 0
                    val delta = obj["delta"] as? JsonObject ?: return events
                    when (delta["type"]?.jsonPrimitive?.contentOrNull) {
                        "text_delta" -> {
                            val text = delta["text"]?.jsonPrimitive?.contentOrNull
                            if (!text.isNullOrEmpty()) events += HarnessStreamEvent.TextDelta(text)
                        }
                        "input_json_delta" -> {
                            val partial = anthropicBlocks[index] ?: return events
                            val piece = delta["partial_json"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            if (piece.isNotEmpty()) {
                                partial.args.append(piece)
                                events += HarnessStreamEvent.ToolArgumentDelta(partial.key, piece)
                            }
                        }
                    }
                }
                "content_block_stop" -> {
                    val index = obj["index"]?.jsonPrimitive?.intOrNull ?: return events
                    if (index in anthropicToolIndices) {
                        val partial = anthropicBlocks[index] ?: return events
                        if (readyKeys.add(partial.key)) {
                            events += HarnessStreamEvent.ToolCallReady(HarnessToolCall(
                                id = partial.id.ifBlank { partial.key },
                                name = partial.name,
                                arguments = partial.args.toString().ifBlank { "{}" },
                            ))
                        }
                    }
                }
                "message_delta" -> {
                    val delta = obj["delta"] as? JsonObject
                    delta?.get("stop_reason")?.let { el ->
                        val reason = (el as? JsonPrimitive)?.contentOrNull
                        if (!reason.isNullOrBlank()) anthropicStopReason = reason
                    }
                    obj["usage"]?.let { usageEvents(it, events) }
                }
                "message_stop" -> {
                    if (!doneEmitted) {
                        doneEmitted = true
                        val reason = anthropicStopReason
                        if (reason == "max_tokens" || reason == "model_context_window_exceeded") {
                            failed = true
                            events += HarnessStreamEvent.Failed("OUTPUT_TRUNCATED", "模型输出被长度上限截断")
                        } else if (reason == "refusal") {
                            failed = true
                            events += HarnessStreamEvent.Failed("REFUSED", "模型拒绝回答")
                        } else {
                            events += HarnessStreamEvent.Done(reason == "tool_use" && readyKeys.isNotEmpty())
                        }
                    }
                }
                "error" -> {
                    failed = true
                    events += HarnessStreamEvent.Failed("UPSTREAM_ERROR", errorMessage(obj))
                }
            }
            return events
        }

        // ----- Gemini -----
        private fun geminiChunk(obj: JsonObject): List<HarnessStreamEvent> {
            val events = mutableListOf<HarnessStreamEvent>()
            obj["promptFeedback"]?.let { fb ->
                val block = (fb as? JsonObject)?.get("blockReason")?.jsonPrimitive?.contentOrNull
                if (!block.isNullOrBlank()) {
                    failed = true
                    return listOf(HarnessStreamEvent.Failed("REFUSED", "Gemini 因 $block 拒绝回答"))
                }
            }
            obj["usageMetadata"]?.let { usageEvents(it, events) }
            val candidates = obj["candidates"] as? JsonArray ?: return events
            candidates.forEach { cEl ->
                val candidate = cEl as? JsonObject ?: return@forEach
                val content = candidate["content"] as? JsonObject
                (content?.get("parts") as? JsonArray)?.forEach { pEl ->
                    val part = pEl as? JsonObject ?: return@forEach
                    val text = part["text"]?.jsonPrimitive?.contentOrNull
                    if (!text.isNullOrEmpty()) events += HarnessStreamEvent.TextDelta(text)
                    val call = part["functionCall"] as? JsonObject
                    if (call != null) {
                        val name = call["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val args = call["args"] as? JsonObject ?: JsonObject(emptyMap())
                        val id = "gemini_" + UUID.randomUUID().toString().take(8)
                        geminiHasTools = true
                        events += HarnessStreamEvent.ToolCallStarted(id, id, name)
                        events += HarnessStreamEvent.ToolCallReady(HarnessToolCall(id, name, args.toString()))
                    }
                }
                val finish = candidate["finishReason"]?.jsonPrimitive?.contentOrNull
                if (!finish.isNullOrBlank() && !doneEmitted) {
                    when (finish) {
                        "MAX_TOKENS" -> {
                            failed = true
                            events += HarnessStreamEvent.Failed("OUTPUT_TRUNCATED", "Gemini 输出被长度上限截断")
                        }
                        "SAFETY", "RECITATION", "BLOCKLIST", "PROHIBITED_CONTENT", "SPII" -> {
                            failed = true
                            events += HarnessStreamEvent.Failed("REFUSED", "Gemini 因 $finish 停止回答")
                        }
                        else -> {
                            doneEmitted = true
                            // 工具候选可能在更早的流式分片里已经 ready
                            events += HarnessStreamEvent.Done(geminiHasTools)
                        }
                    }
                }
            }
            return events
        }

        // ----- Ollama -----
        private fun ollamaLine(obj: JsonObject): List<HarnessStreamEvent> {
            if (obj["error"] != null) return failFromError(obj["error"])
            val events = mutableListOf<HarnessStreamEvent>()
            val message = obj["message"] as? JsonObject
            message?.get("content")?.let { el ->
                val text = (el as? JsonPrimitive)?.contentOrNull
                if (!text.isNullOrEmpty()) events += HarnessStreamEvent.TextDelta(text)
            }
            var hasTools = false
            (message?.get("tool_calls") as? JsonArray)?.forEach { tcEl ->
                val call = tcEl as? JsonObject ?: return@forEach
                val fn = call["function"] as? JsonObject ?: return@forEach
                val name = fn["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (name.isBlank()) return@forEach
                val argsEl = fn["arguments"]
                val argsStr = when (argsEl) {
                    is JsonObject -> argsEl.toString()
                    is JsonPrimitive -> argsEl.contentOrNull.orEmpty().ifBlank { "{}" }
                    else -> "{}"
                }
                val id = call["id"]?.jsonPrimitive?.contentOrNull ?: ("ollama_" + UUID.randomUUID().toString().take(8))
                events += HarnessStreamEvent.ToolCallStarted(id, id, name)
                events += HarnessStreamEvent.ToolCallReady(HarnessToolCall(id, name, argsStr))
                hasTools = true
            }
            val promptEval = obj["prompt_eval_count"]?.jsonPrimitive?.intOrNull
            val evalCount = obj["eval_count"]?.jsonPrimitive?.intOrNull
            if (promptEval != null || evalCount != null) events += HarnessStreamEvent.Usage(promptEval, evalCount)
            if (obj["done"]?.jsonPrimitive?.booleanOrNull == true && !doneEmitted) {
                doneEmitted = true
                val reason = obj["done_reason"]?.jsonPrimitive?.contentOrNull
                if (reason == "length") {
                    failed = true
                    return events + HarnessStreamEvent.Failed("OUTPUT_TRUNCATED", "Ollama 输出达到长度上限")
                }
                events += HarnessStreamEvent.Done(hasTools)
            }
            return events
        }

        private fun usageEvents(usageEl: JsonElement, events: MutableList<HarnessStreamEvent>) {
            val usage = usageEl as? JsonObject ?: return
            val input = usage["prompt_tokens"]?.jsonPrimitive?.intOrNull
                ?: usage["input_tokens"]?.jsonPrimitive?.intOrNull
                ?: usage["prompt_eval_count"]?.jsonPrimitive?.intOrNull
            val output = usage["completion_tokens"]?.jsonPrimitive?.intOrNull
                ?: usage["output_tokens"]?.jsonPrimitive?.intOrNull
                ?: usage["eval_count"]?.jsonPrimitive?.intOrNull
            val cached = usage["input_tokens_details"]?.let { (it as? JsonObject)?.get("cached_tokens")?.jsonPrimitive?.intOrNull }
            val total = usage["total_tokens"]?.jsonPrimitive?.intOrNull
            if (input != null || output != null || total != null) {
                events += HarnessStreamEvent.Usage(input ?: total?.let { t -> output?.let { t - it } }, output)
            }
            if (cached != null && input == null && output == null && total == null) {
                events += HarnessStreamEvent.Usage(null, null)
            }
        }

        private fun errorMessage(obj: JsonObject): String {
            val err = obj["error"]
            return when (err) {
                is JsonObject -> err["message"]?.jsonPrimitive?.contentOrNull ?: err.toString().take(200)
                is JsonPrimitive -> err.contentOrNull ?: "上游错误"
                else -> obj["message"]?.jsonPrimitive?.contentOrNull ?: "上游错误"
            }.take(300)
        }

        private fun failFromError(err: JsonElement?): List<HarnessStreamEvent> {
            failed = true
            val msg = when (err) {
                is JsonObject -> err["message"]?.jsonPrimitive?.contentOrNull ?: err.toString()
                is JsonPrimitive -> err.contentOrNull
                else -> null
            } ?: "上游错误"
            return listOf(HarnessStreamEvent.Failed("UPSTREAM_ERROR", msg.take(300)))
        }

        private fun fail(code: String, message: String): List<HarnessStreamEvent> {
            failed = true
            return listOf(HarnessStreamEvent.Failed(code, message))
        }
    }

    // ---------- 非流式响应换算成同一套事件 ----------

    fun parseNonStream(protocol: HarnessProtocol, payload: String): List<HarnessStreamEvent> {
        val obj = runCatching { json.parseToJsonElement(payload).jsonObject }.getOrElse {
            return listOf(HarnessStreamEvent.Failed("INVALID_JSON", "模型返回的不是合法 JSON"))
        }
        if (obj["error"] != null) {
            val err = obj["error"]
            val msg = when (err) {
                is JsonObject -> err["message"]?.jsonPrimitive?.contentOrNull ?: err.toString()
                else -> (err as? JsonPrimitive)?.contentOrNull
            } ?: "上游错误"
            return listOf(HarnessStreamEvent.Failed("UPSTREAM_ERROR", msg.take(300)))
        }
        val events = mutableListOf<HarnessStreamEvent>()
        when (protocol) {
            HarnessProtocol.OPENAI_CHAT, HarnessProtocol.AZURE_OPENAI -> {
                obj["usage"]?.let { addUsage(it, events) }
                val choice = (obj["choices"] as? JsonArray)?.firstOrNull() as? JsonObject
                val message = choice?.get("message") as? JsonObject
                val text = message?.get("content")?.let { (it as? JsonPrimitive)?.contentOrNull } ?: choice?.get("text")?.jsonPrimitive?.contentOrNull
                if (!text.isNullOrEmpty()) events += HarnessStreamEvent.TextDelta(text)
                var hasTools = false
                (message?.get("tool_calls") as? JsonArray)?.forEach { el ->
                    val call = el as? JsonObject ?: return@forEach
                    val fn = call["function"] as? JsonObject ?: return@forEach
                    val name = fn["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (name.isBlank()) return@forEach
                    val id = call["id"]?.jsonPrimitive?.contentOrNull ?: ("call_" + UUID.randomUUID().toString().take(8))
                    val args = fn["arguments"]?.let { (it as? JsonPrimitive)?.contentOrNull ?: it.toString() } ?: "{}"
                    events += HarnessStreamEvent.ToolCallStarted(id, id, name)
                    events += HarnessStreamEvent.ToolCallReady(HarnessToolCall(id, name, args))
                    hasTools = true
                }
                val finish = choice?.get("finish_reason")?.jsonPrimitive?.contentOrNull
                if (finish == "length" || finish == "max_tokens") {
                    events += HarnessStreamEvent.Failed("OUTPUT_TRUNCATED", "模型输出被长度上限截断")
                } else if (finish == "content_filter") {
                    events += HarnessStreamEvent.Failed("REFUSED", "模型因内容过滤拒绝回答")
                } else {
                    events += HarnessStreamEvent.Done(hasTools)
                }
            }
            HarnessProtocol.OPENAI_RESPONSES -> {
                obj["usage"]?.let { addUsage(it, events) }
                var hasTools = false
                var sawText = false
                (obj["output"] as? JsonArray)?.forEach { el ->
                    val item = el as? JsonObject ?: return@forEach
                    when (item["type"]?.jsonPrimitive?.contentOrNull) {
                        "message" -> (item["content"] as? JsonArray)?.forEach { partEl ->
                            val part = partEl as? JsonObject ?: return@forEach
                            if (part["type"]?.jsonPrimitive?.contentOrNull == "output_text") {
                                val t = part["text"]?.jsonPrimitive?.contentOrNull
                                if (!t.isNullOrEmpty()) { events += HarnessStreamEvent.TextDelta(t); sawText = true }
                            } else if (part["type"]?.jsonPrimitive?.contentOrNull == "refusal") {
                                val t = part["refusal"]?.jsonPrimitive?.contentOrNull
                                if (!t.isNullOrEmpty()) { events += HarnessStreamEvent.TextDelta(t); sawText = true }
                            }
                        }
                        "function_call" -> {
                            val name = item["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val id = item["call_id"]?.jsonPrimitive?.contentOrNull ?: item["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                            if (name.isBlank()) return@forEach
                            val args = item["arguments"]?.jsonPrimitive?.contentOrNull ?: "{}"
                            events += HarnessStreamEvent.ToolCallStarted(id, id, name)
                            events += HarnessStreamEvent.ToolCallReady(HarnessToolCall(id, name, args))
                            hasTools = true
                        }
                    }
                }
                val status = obj["status"]?.jsonPrimitive?.contentOrNull
                if (status == "incomplete") {
                    events += HarnessStreamEvent.Failed("OUTPUT_TRUNCATED", "响应不完整")
                } else if (status == "failed") {
                    events += HarnessStreamEvent.Failed("UPSTREAM_ERROR", "模型服务返回失败")
                } else {
                    if (!sawText && events.none { it is HarnessStreamEvent.ToolCallReady }) {
                        // 没有文本也没有工具：仍然给出空回答的完成状态
                    }
                    events += HarnessStreamEvent.Done(hasTools)
                }
            }
            HarnessProtocol.ANTHROPIC_MESSAGES -> {
                obj["usage"]?.let { addUsage(it, events) }
                (obj["content"] as? JsonArray)?.forEach { el ->
                    val block = el as? JsonObject ?: return@forEach
                    when (block["type"]?.jsonPrimitive?.contentOrNull) {
                        "text" -> block["text"]?.jsonPrimitive?.contentOrNull?.let { t -> if (t.isNotEmpty()) events += HarnessStreamEvent.TextDelta(t) }
                        "tool_use" -> {
                            val name = block["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                            val id = block["id"]?.jsonPrimitive?.contentOrNull ?: "toolu_" + UUID.randomUUID().toString().take(8)
                            if (name.isNotBlank()) {
                                val input = block["input"] as? JsonObject ?: JsonObject(emptyMap())
                                events += HarnessStreamEvent.ToolCallStarted(id, id, name)
                                events += HarnessStreamEvent.ToolCallReady(HarnessToolCall(id, name, input.toString()))
                            }
                        }
                    }
                }
                val stop = obj["stop_reason"]?.jsonPrimitive?.contentOrNull
                if (stop == "max_tokens") {
                    events += HarnessStreamEvent.Failed("OUTPUT_TRUNCATED", "模型输出被长度上限截断")
                } else if (stop == "refusal") {
                    events += HarnessStreamEvent.Failed("REFUSED", "模型拒绝回答")
                } else {
                    events += HarnessStreamEvent.Done(events.any { it is HarnessStreamEvent.ToolCallReady })
                }
            }
            HarnessProtocol.GEMINI -> {
                obj["usageMetadata"]?.let { addUsage(it, events) }
                val candidate = (obj["candidates"] as? JsonArray)?.firstOrNull() as? JsonObject
                (candidate?.get("content") as? JsonObject)?.get("parts")?.let { it as? JsonArray }?.forEach { pEl ->
                    val part = pEl as? JsonObject ?: return@forEach
                    val text = part["text"]?.jsonPrimitive?.contentOrNull
                    if (!text.isNullOrEmpty()) events += HarnessStreamEvent.TextDelta(text)
                    val call = part["functionCall"] as? JsonObject
                    if (call != null) {
                        val name = call["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val args = call["args"] as? JsonObject ?: JsonObject(emptyMap())
                        val id = "gemini_" + UUID.randomUUID().toString().take(8)
                        events += HarnessStreamEvent.ToolCallStarted(id, id, name)
                        events += HarnessStreamEvent.ToolCallReady(HarnessToolCall(id, name, args.toString()))
                    }
                }
                val finish = candidate?.get("finishReason")?.jsonPrimitive?.contentOrNull
                if (finish == "MAX_TOKENS") {
                    events += HarnessStreamEvent.Failed("OUTPUT_TRUNCATED", "Gemini 输出被长度上限截断")
                } else {
                    events += HarnessStreamEvent.Done(events.any { it is HarnessStreamEvent.ToolCallReady })
                }
            }
            HarnessProtocol.OLLAMA -> {
                val message = obj["message"] as? JsonObject
                message?.get("content")?.let { el ->
                    val text = (el as? JsonPrimitive)?.contentOrNull
                    if (!text.isNullOrEmpty()) events += HarnessStreamEvent.TextDelta(text)
                }
                var hasTools = false
                (message?.get("tool_calls") as? JsonArray)?.forEach { tcEl ->
                    val call = tcEl as? JsonObject ?: return@forEach
                    val fn = call["function"] as? JsonObject ?: return@forEach
                    val name = fn["name"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (name.isBlank()) return@forEach
                    val argsStr = when (val a = fn["arguments"]) {
                        is JsonObject -> a.toString()
                        is JsonPrimitive -> a.contentOrNull.orEmpty().ifBlank { "{}" }
                        else -> "{}"
                    }
                    val id = call["id"]?.jsonPrimitive?.contentOrNull ?: ("ollama_" + UUID.randomUUID().toString().take(8))
                    events += HarnessStreamEvent.ToolCallStarted(id, id, name)
                    events += HarnessStreamEvent.ToolCallReady(HarnessToolCall(id, name, argsStr))
                    hasTools = true
                }
                events += HarnessStreamEvent.Usage(
                    obj["prompt_eval_count"]?.jsonPrimitive?.intOrNull,
                    obj["eval_count"]?.jsonPrimitive?.intOrNull,
                )
                if (obj["done_reason"]?.jsonPrimitive?.contentOrNull == "length") {
                    events += HarnessStreamEvent.Failed("OUTPUT_TRUNCATED", "Ollama 输出达到长度上限")
                } else {
                    events += HarnessStreamEvent.Done(hasTools)
                }
            }
        }
        return events
    }

    private fun addUsage(usageEl: JsonElement, events: MutableList<HarnessStreamEvent>) {
        val usage = usageEl as? JsonObject ?: return
        val input = usage["prompt_tokens"]?.jsonPrimitive?.intOrNull
            ?: usage["input_tokens"]?.jsonPrimitive?.intOrNull
            ?: usage["prompt_eval_count"]?.jsonPrimitive?.intOrNull
        val output = usage["completion_tokens"]?.jsonPrimitive?.intOrNull
            ?: usage["output_tokens"]?.jsonPrimitive?.intOrNull
            ?: usage["eval_count"]?.jsonPrimitive?.intOrNull
        events += HarnessStreamEvent.Usage(input, output)
    }
}

/** myHarness 专用的网络策略：默认 HTTPS；HTTP 仅限用户显式开启的私网 / 本机地址。 */
object HarnessEndpointPolicy {
    fun isPrivateOrLoopback(host: String): Boolean {
        val h = host.lowercase().trim('[', ']')
        if (h == "localhost" || h == "127.0.0.1" || h == "::1" || h == "0.0.0.0" || h.endsWith(".local")) return true
        val octets = h.split('.').mapNotNull { it.toIntOrNull() }
        if (octets.size != 4 || octets.any { it !in 0..255 }) return false
        return when {
            octets[0] == 10 -> true
            octets[0] == 127 -> true
            octets[0] == 172 && octets[1] in 16..31 -> true
            octets[0] == 192 && octets[1] == 168 -> true
            octets[0] == 169 && octets[1] == 254 -> true
            else -> false
        }
    }
}
