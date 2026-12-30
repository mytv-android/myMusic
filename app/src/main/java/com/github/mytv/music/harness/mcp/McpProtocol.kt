package com.github.mytv.music.harness.mcp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put

internal data class McpToolDefinition(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
)

internal data class McpCallOutcome(
    val text: String,
    val structuredContent: JsonElement? = null,
    val isError: Boolean = false,
)

internal interface McpToolExecutor {
    fun listTools(): List<McpToolDefinition>
    suspend fun callTool(name: String, arguments: JsonObject): McpCallOutcome
}

internal data class McpHttpReply(
    val statusCode: Int,
    val body: String?,
)

/**
 * 无状态 MCP Streamable HTTP（JSON-RPC 2.0）协议处理器。
 *
 * 兼容 2025 握手流程（initialize / notifications/initialized / ping）与
 * 2026 无状态发现（server/discover），以及 tools/list、tools/call。
 */
internal class McpProtocolHandler(
    private val serverName: String = "myMusic",
    private val serverVersion: String = "1.0.0",
    private val executor: McpToolExecutor,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        explicitNulls = false
    }

    suspend fun handlePost(
        rawBody: String,
        headerMethod: String? = null,
        headerName: String? = null,
    ): McpHttpReply {
        val root = runCatching { json.parseToJsonElement(rawBody) }.getOrNull() as? JsonObject
            ?: return jsonRpcError(JsonNull, -32700, "Parse error: request body must be a JSON object")

        val jsonrpc = (root["jsonrpc"] as? JsonPrimitive)?.contentOrNull
        if (jsonrpc != "2.0") {
            return jsonRpcError(root["id"] ?: JsonNull, -32600, "Invalid Request: jsonrpc must be \"2.0\"")
        }

        val method = (root["method"] as? JsonPrimitive)?.contentOrNull
        if (method.isNullOrBlank()) {
            return jsonRpcError(root["id"] ?: JsonNull, -32600, "Invalid Request: missing method")
        }

        val idElement = root["id"]
        val isNotification = idElement == null

        if (!headerMethod.isNullOrBlank() && headerMethod.trim() != method) {
            return jsonRpcError(idElement ?: JsonNull, -32600, "Invalid Request: Mcp-Method header mismatch")
        }

        if (isNotification) {
            return McpHttpReply(statusCode = 202, body = null)
        }

        val params = root["params"] as? JsonObject ?: JsonObject(emptyMap())

        return when (method) {
            "initialize" -> handleInitialize(idElement, params)
            "ping" -> jsonRpcResult(idElement, buildJsonObject { put("resultType", "complete") })
            "server/discover" -> handleDiscover(idElement)
            "tools/list" -> handleToolsList(idElement)
            "tools/call" -> handleToolsCall(idElement, params, headerName)
            else -> jsonRpcError(idElement, -32601, "Method not found: $method")
        }
    }

    private fun handleInitialize(id: JsonElement, params: JsonObject): McpHttpReply {
        val requested = (params["protocolVersion"] as? JsonPrimitive)?.contentOrNull
        val negotiated = if (requested != null && requested in SUPPORTED_VERSIONS) requested else DEFAULT_VERSION
        val result = buildJsonObject {
            put("protocolVersion", negotiated)
            put("capabilities", buildJsonObject {
                put("tools", buildJsonObject { put("listChanged", false) })
            })
            put("serverInfo", buildJsonObject {
                put("name", serverName)
                put("version", serverVersion)
            })
            put("resultType", "complete")
        }
        return jsonRpcResult(id, result)
    }

    private fun handleDiscover(id: JsonElement): McpHttpReply {
        val result = buildJsonObject {
            put("supportedProtocolVersions", buildJsonArray {
                SUPPORTED_VERSIONS.forEach { add(JsonPrimitive(it)) }
            })
            put("capabilities", buildJsonObject {
                put("tools", buildJsonObject { put("listChanged", false) })
            })
            put("serverInfo", buildJsonObject {
                put("name", serverName)
                put("version", serverVersion)
            })
            put("resultType", "complete")
        }
        return jsonRpcResult(id, result)
    }

    private fun handleToolsList(id: JsonElement): McpHttpReply {
        val tools = executor.listTools()
        val result = buildJsonObject {
            put("tools", buildJsonArray {
                for (tool in tools) {
                    add(buildJsonObject {
                        put("name", tool.name)
                        put("description", tool.description)
                        put("inputSchema", tool.inputSchema)
                    })
                }
            })
            put("ttlMs", 60_000)
            put("cacheScope", "private")
            put("resultType", "complete")
        }
        return jsonRpcResult(id, result)
    }

    private suspend fun handleToolsCall(
        id: JsonElement,
        params: JsonObject,
        headerName: String?,
    ): McpHttpReply {
        val name = (params["name"] as? JsonPrimitive)?.contentOrNull
            ?: return jsonRpcError(id, -32602, "Invalid params: missing tool name")

        if (!headerName.isNullOrBlank() && headerName.trim() != name) {
            return jsonRpcError(id, -32600, "Invalid Request: Mcp-Name header mismatch")
        }

        val rawArgs = params["arguments"]
        val arguments = when (rawArgs) {
            null, JsonNull -> JsonObject(emptyMap())
            is JsonObject -> rawArgs
            else -> return jsonRpcError(id, -32602, "Invalid params: arguments must be a JSON object")
        }

        val outcome = try {
            executor.callTool(name, arguments)
        } catch (error: Exception) {
            McpCallOutcome(
                text = error.message?.takeIf { it.isNotBlank() } ?: "Tool execution failed",
                isError = true,
            )
        }

        val result = buildJsonObject {
            put("content", buildJsonArray {
                add(buildJsonObject {
                    put("type", "text")
                    put("text", outcome.text)
                })
            })
            if (outcome.structuredContent != null) {
                put("structuredContent", outcome.structuredContent)
            }
            put("isError", outcome.isError)
            put("resultType", "complete")
        }
        return jsonRpcResult(id, result)
    }

    private fun jsonRpcResult(id: JsonElement, result: JsonObject): McpHttpReply {
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("result", result)
        }
        return McpHttpReply(200, json.encodeToString(JsonObject.serializer(), payload))
    }

    private fun jsonRpcError(id: JsonElement, code: Int, message: String): McpHttpReply {
        val payload = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("error", buildJsonObject {
                put("code", code)
                put("message", message)
            })
        }
        return McpHttpReply(200, json.encodeToString(JsonObject.serializer(), payload))
    }

    companion object {
        const val DEFAULT_VERSION = "2025-11-25"
        val SUPPORTED_VERSIONS = listOf("2025-03-26", "2025-06-18", "2025-11-25", "2026-07-28")
    }
}
