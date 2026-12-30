package com.github.mytv.music.harness.mcp

import com.github.mytv.music.harness.McpPermissionLevel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpServerTest {
    private val json = Json { ignoreUnknownKeys = true }

    private class FakeExecutor : McpToolExecutor {
        override fun listTools(): List<McpToolDefinition> = listOf(
            McpToolDefinition(
                name = "harness.ping",
                description = "ping test",
                inputSchema = buildJsonObject { put("type", "object") },
            ),
            McpToolDefinition(
                name = "music.search",
                description = "search music",
                inputSchema = buildJsonObject { put("type", "object") },
            ),
        )

        override suspend fun callTool(name: String, arguments: JsonObject): McpCallOutcome = when (name) {
            "harness.ping" -> McpCallOutcome(
                text = """{"pong":true}""",
                structuredContent = buildJsonObject { put("pong", true) },
                isError = false,
            )
            "music.search" -> {
                val q = (arguments["query"] as? JsonPrimitive)?.content.orEmpty()
                if (q.isBlank()) {
                    McpCallOutcome(text = "query is required", isError = true)
                } else {
                    val data = buildJsonObject { put("query", q); put("count", 1) }
                    McpCallOutcome(text = data.toString(), structuredContent = data, isError = false)
                }
            }
            else -> McpCallOutcome(text = "unknown tool: $name", isError = true)
        }
    }

    @Test
    fun protocolInitializeDiscoverAndNotifications() = runBlocking {
        val handler = McpProtocolHandler("myMusic", "1.2.0", FakeExecutor())

        // 1. initialize negotiates supported version
        val initReply = handler.handlePost(
            """{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}""",
        )
        assertEquals(200, initReply.statusCode)
        val initJson = json.parseToJsonElement(initReply.body!!).jsonObject
        val initResult = initJson["result"]!!.jsonObject
        assertEquals("2025-06-18", initResult["protocolVersion"]!!.jsonPrimitive.content)
        assertEquals("myMusic", initResult["serverInfo"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals("complete", initResult["resultType"]!!.jsonPrimitive.content)

        // 2. notifications/initialized returns 202 with no body
        val notifReply = handler.handlePost("""{"jsonrpc":"2.0","method":"notifications/initialized"}""")
        assertEquals(202, notifReply.statusCode)
        assertNull(notifReply.body)

        // 3. server/discover (2026 stateless)
        val discoverReply = handler.handlePost("""{"jsonrpc":"2.0","id":"d1","method":"server/discover"}""")
        assertEquals(200, discoverReply.statusCode)
        val versions = json.parseToJsonElement(discoverReply.body!!).jsonObject["result"]!!
            .jsonObject["supportedProtocolVersions"]!!.jsonArray.map { it.jsonPrimitive.content }
        assertTrue("2026-07-28" in versions)
        assertTrue("2025-11-25" in versions)
    }

    @Test
    fun protocolToolsListCallAndErrorSemantics() = runBlocking {
        val handler = McpProtocolHandler("myMusic", "1.2.0", FakeExecutor())

        val listReply = handler.handlePost("""{"jsonrpc":"2.0","id":2,"method":"tools/list"}""")
        val tools = json.parseToJsonElement(listReply.body!!).jsonObject["result"]!!
            .jsonObject["tools"]!!.jsonArray
        assertEquals(2, tools.size)
        assertEquals("harness.ping", tools[0].jsonObject["name"]!!.jsonPrimitive.content)

        // Business error returns isError=true instead of JSON-RPC error
        val bizErrReply = handler.handlePost(
            """{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"music.search","arguments":{}}}""",
        )
        val bizResult = json.parseToJsonElement(bizErrReply.body!!).jsonObject["result"]!!.jsonObject
        assertTrue(bizResult["isError"]!!.jsonPrimitive.boolean)

        // Valid tool call returns both text content and structuredContent
        val okReply = handler.handlePost(
            """{"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"music.search","arguments":{"query":"晴天"}}}""",
            headerMethod = "tools/call",
            headerName = "music.search",
        )
        val okResult = json.parseToJsonElement(okReply.body!!).jsonObject["result"]!!.jsonObject
        assertFalse(okResult["isError"]!!.jsonPrimitive.boolean)
        assertEquals("晴天", okResult["structuredContent"]!!.jsonObject["query"]!!.jsonPrimitive.content)

        // Header mismatch returns -32600
        val mismatchReply = handler.handlePost(
            """{"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"music.search","arguments":{}}}""",
            headerMethod = "tools/call",
            headerName = "harness.ping",
        )
        assertEquals(-32600, json.parseToJsonElement(mismatchReply.body!!).jsonObject["error"]!!.jsonObject["code"]!!.jsonPrimitive.int)

        // Unknown method returns -32601
        val unknownReply = handler.handlePost("""{"jsonrpc":"2.0","id":6,"method":"resources/list"}""")
        assertEquals(-32601, json.parseToJsonElement(unknownReply.body!!).jsonObject["error"]!!.jsonObject["code"]!!.jsonPrimitive.int)
    }

    @Test
    fun trustedLanAndTailscaleIpFiltering() {
        // Loopback & RFC1918 & Link-local
        assertTrue(McpHttpServer.isTrustedLanAddress("127.0.0.1"))
        assertTrue(McpHttpServer.isTrustedLanAddress("::1"))
        assertTrue(McpHttpServer.isTrustedLanAddress("192.168.50.10"))
        assertTrue(McpHttpServer.isTrustedLanAddress("10.0.0.15"))
        assertTrue(McpHttpServer.isTrustedLanAddress("172.16.10.2"))
        assertTrue(McpHttpServer.isTrustedLanAddress("169.254.1.1"))
        // Tailscale / CGNAT 100.64.0.0/10
        assertTrue(McpHttpServer.isTrustedLanAddress("100.64.0.1"))
        assertTrue(McpHttpServer.isTrustedLanAddress("100.100.10.20"))
        assertTrue(McpHttpServer.isTrustedLanAddress("100.127.255.254"))
        // Public IPs rejected
        assertFalse(McpHttpServer.isTrustedLanAddress("8.8.8.8"))
        assertFalse(McpHttpServer.isTrustedLanAddress("1.1.1.1"))
        assertFalse(McpHttpServer.isTrustedLanAddress("100.63.255.255"))
        assertFalse(McpHttpServer.isTrustedLanAddress("100.128.0.1"))
        assertFalse(McpHttpServer.isTrustedLanAddress(""))
    }

    @Test
    fun permissionLevelMatrixEnforcesBoundaries() {
        assertEquals(McpPermissionLevel.READ_ONLY, HarnessMcpToolExecutor.requiredLevelFor("player.snapshot"))
        assertEquals(McpPermissionLevel.CONTROL, HarnessMcpToolExecutor.requiredLevelFor("player.play_track"))
        assertEquals(McpPermissionLevel.CONTROL, HarnessMcpToolExecutor.requiredLevelFor("player.control"))
        assertEquals(McpPermissionLevel.ADMIN, HarnessMcpToolExecutor.requiredLevelFor("logs.redacted"))
        assertNull(HarnessMcpToolExecutor.requiredLevelFor("logs.logcat"))
        assertTrue("logs.logcat" in HarnessMcpToolExecutor.FORBIDDEN_TOOLS)

        assertTrue(HarnessMcpToolExecutor.isAllowed(McpPermissionLevel.READ_ONLY, McpPermissionLevel.READ_ONLY))
        assertFalse(HarnessMcpToolExecutor.isAllowed(McpPermissionLevel.READ_ONLY, McpPermissionLevel.CONTROL))
        assertTrue(HarnessMcpToolExecutor.isAllowed(McpPermissionLevel.CONTROL, McpPermissionLevel.CONTROL))
        assertFalse(HarnessMcpToolExecutor.isAllowed(McpPermissionLevel.CONTROL, McpPermissionLevel.ADMIN))
        assertTrue(HarnessMcpToolExecutor.isAllowed(McpPermissionLevel.ADMIN, McpPermissionLevel.ADMIN))
    }

    @Test
    fun httpServerAuthOriginAndMethodEnforcement() {
        val token = "0123456789abcdef0123456789abcdef"
        val handler = McpProtocolHandler("myMusic", "1.2.0", FakeExecutor())
        val server = McpHttpServer(
            bindHost = "127.0.0.1",
            port = 0,
            tokenProvider = { token },
            handler = handler,
        )
        server.start(5000, false)
        val client = OkHttpClient()
        val mediaType = "application/json; charset=utf-8".toMediaType()
        val baseUrl = "http://127.0.0.1:${server.listeningPort}/mcp"
        val pingBody = """{"jsonrpc":"2.0","id":1,"method":"ping"}"""

        try {
            // 1. Missing bearer token -> 401
            client.newCall(
                Request.Builder().url(baseUrl).post(pingBody.toRequestBody(mediaType)).build(),
            ).execute().use { resp ->
                assertEquals(401, resp.code)
            }

            // 2. Wrong bearer token -> 401
            client.newCall(
                Request.Builder()
                    .url(baseUrl)
                    .header("Authorization", "Bearer wrong-token")
                    .post(pingBody.toRequestBody(mediaType))
                    .build(),
            ).execute().use { resp ->
                assertEquals(401, resp.code)
            }

            // 3. Cross-site Origin -> 403
            client.newCall(
                Request.Builder()
                    .url(baseUrl)
                    .header("Authorization", "Bearer $token")
                    .header("Origin", "https://evil.example")
                    .post(pingBody.toRequestBody(mediaType))
                    .build(),
            ).execute().use { resp ->
                assertEquals(403, resp.code)
            }

            // 4. GET /mcp -> 405
            client.newCall(
                Request.Builder()
                    .url(baseUrl)
                    .header("Authorization", "Bearer $token")
                    .get()
                    .build(),
            ).execute().use { resp ->
                assertEquals(405, resp.code)
            }

            // 5. Valid POST /mcp -> 200
            client.newCall(
                Request.Builder()
                    .url(baseUrl)
                    .header("Authorization", "Bearer $token")
                    .post(pingBody.toRequestBody(mediaType))
                    .build(),
            ).execute().use { resp ->
                assertEquals(200, resp.code)
                val bodyStr = resp.body.string()
                assertNotNull(bodyStr)
                val parsed = json.parseToJsonElement(bodyStr).jsonObject
                assertEquals("complete", parsed["result"]!!.jsonObject["resultType"]!!.jsonPrimitive.content)
            }
        } finally {
            server.stop()
        }
    }
}
