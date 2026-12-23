package com.github.mytv.music.harness

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessWireTest {
    private val chatCfg = HarnessConfig(
        id = "cfg_test",
        protocol = HarnessProtocol.OPENAI_CHAT,
        baseUrl = "https://api.example.com/v1/",
        model = "test-model",
    )

    // ---------- 端点与协议头 ----------

    @Test
    fun `endpoint paths follow each protocol`() {
        assertEquals("https://api.example.com/v1/chat/completions", HarnessWire.endpoint(chatCfg, true))
        assertEquals(
            "https://api.example.com/v1/responses",
            HarnessWire.endpoint(chatCfg.copy(protocol = HarnessProtocol.OPENAI_RESPONSES), false),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            HarnessWire.endpoint(chatCfg.copy(protocol = HarnessProtocol.ANTHROPIC_MESSAGES, baseUrl = "https://api.anthropic.com"), true),
        )
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            HarnessWire.endpoint(chatCfg.copy(protocol = HarnessProtocol.ANTHROPIC_MESSAGES, baseUrl = "https://api.anthropic.com/v1"), true),
        )
        val gemini = chatCfg.copy(protocol = HarnessProtocol.GEMINI, baseUrl = "https://generativelanguage.googleapis.com", model = "models/gemini-2.5-flash")
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:streamGenerateContent?alt=sse",
            HarnessWire.endpoint(gemini, true),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            HarnessWire.endpoint(gemini, false),
        )
        assertEquals(
            "http://127.0.0.1:11434/api/chat",
            HarnessWire.endpoint(chatCfg.copy(protocol = HarnessProtocol.OLLAMA, baseUrl = "http://127.0.0.1:11434"), true),
        )
        val azure = chatCfg.copy(
            protocol = HarnessProtocol.AZURE_OPENAI,
            baseUrl = "https://res.openai.azure.com",
            model = "",
            deployment = "my-dep",
            apiVersion = "2024-10-21",
        )
        assertEquals(
            "https://res.openai.azure.com/openai/deployments/my-dep/chat/completions?api-version=2024-10-21",
            HarnessWire.endpoint(azure, true),
        )
        assertEquals(
            "https://res.openai.azure.com/openai/responses?api-version=2024-10-21",
            HarnessWire.endpoint(azure.copy(azureResponses = true), true),
        )
    }

    @Test
    fun `api key stays in headers and never in endpoint`() {
        val key = "sk-secret-value"
        assertEquals("Bearer $key", HarnessWire.authHeaders(chatCfg, key)["Authorization"])
        val anthropic = HarnessWire.authHeaders(chatCfg.copy(protocol = HarnessProtocol.ANTHROPIC_MESSAGES), key)
        assertEquals(key, anthropic["x-api-key"])
        assertEquals("2023-06-01", anthropic["anthropic-version"])
        assertEquals(key, HarnessWire.authHeaders(chatCfg.copy(protocol = HarnessProtocol.GEMINI), key)["x-goog-api-key"])
        assertEquals(key, HarnessWire.authHeaders(chatCfg.copy(protocol = HarnessProtocol.AZURE_OPENAI), key)["api-key"])
        HarnessProtocol.entries.forEach { p ->
            val url = HarnessWire.endpoint(
                HarnessConfig(id = "x", protocol = p, baseUrl = p.defaultBaseUrl, model = "m", deployment = "d"),
                true,
            )
            assertFalse("key leaked into url for $p", url.contains(key))
        }
    }

    @Test
    fun `http is only allowed for private hosts with explicit opt in`() {
        assertTrue(HarnessEndpointPolicy.isPrivateOrLoopback("127.0.0.1"))
        assertTrue(HarnessEndpointPolicy.isPrivateOrLoopback("localhost"))
        assertTrue(HarnessEndpointPolicy.isPrivateOrLoopback("192.168.1.20"))
        assertTrue(HarnessEndpointPolicy.isPrivateOrLoopback("10.0.0.5"))
        assertTrue(HarnessEndpointPolicy.isPrivateOrLoopback("172.16.3.4"))
        assertTrue(HarnessEndpointPolicy.isPrivateOrLoopback("::1"))
        assertFalse(HarnessEndpointPolicy.isPrivateOrLoopback("8.8.8.8"))
        assertFalse(HarnessEndpointPolicy.isPrivateOrLoopback("api.example.com"))

        assertNull(HarnessWire.validateConfig(chatCfg))
        val localHttp = chatCfg.copy(baseUrl = "http://192.168.1.5:11434", allowLanHttp = true)
        assertNull(HarnessWire.validateConfig(localHttp))
        assertNotNull(HarnessWire.validateConfig(localHttp.copy(allowLanHttp = false)))
        assertNotNull(HarnessWire.validateConfig(chatCfg.copy(baseUrl = "http://8.8.8.8/v1", allowLanHttp = true)))
        assertNotNull(HarnessWire.validateConfig(chatCfg.copy(baseUrl = "ftp://example.com")))
        assertNotNull(HarnessWire.validateConfig(chatCfg.copy(baseUrl = "")))
        assertNotNull(HarnessWire.validateConfig(chatCfg.copy(model = "")))
        assertNull(HarnessWire.validateConfig(chatCfg.copy(model = "", protocol = HarnessProtocol.AZURE_OPENAI, deployment = "dep")))
        val azureQuery = HarnessWire.validateConfig(
            chatCfg.copy(
                protocol = HarnessProtocol.AZURE_OPENAI,
                baseUrl = "https://res.openai.azure.com?api-version=2024-10-21",
                model = "",
                deployment = "dep",
            ),
        )
        assertTrue(azureQuery.orEmpty().contains("API 版本"))
        assertTrue(chatCfg.copy(model = "", protocol = HarnessProtocol.AZURE_OPENAI, deployment = "dep", verified = true).connected)
        assertFalse(chatCfg.copy(model = "", deployment = "dep", verified = true).connected)
    }

    // ---------- 请求体 ----------

    @Test
    fun `anthropic body keeps alternating roles and puts tool results in user turn`() {
        val cfg = chatCfg.copy(protocol = HarnessProtocol.ANTHROPIC_MESSAGES)
        val request = HarnessRequest(
            config = cfg,
            system = "sys",
            messages = listOf(
                HarnessOutboundMessage("user", "hi"),
                HarnessOutboundMessage(
                    "assistant", "",
                    toolCalls = listOf(HarnessToolCall("c1", "harness.ping", "{}")),
                ),
                HarnessOutboundMessage("tool", "{\"ok\":true}", toolCallId = "c1", toolName = "harness.ping"),
                HarnessOutboundMessage("user", "again"),
            ),
            tools = listOf(HarnessToolSpec("harness.ping", "ping", kotlinx.serialization.json.JsonObject(emptyMap()))),
            stream = true,
        )
        val body = HarnessWire.buildBody(request)
        assertEquals("sys", body["system"]?.jsonPrimitive?.content)
        val messages = body["messages"]?.jsonArray!!
        // user, assistant(tool_use), user(tool_result + text)
        assertEquals(3, messages.size)
        assertEquals("assistant", messages[1].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals("tool_use", messages[1].jsonObject["content"]?.jsonArray!![0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("user", messages[2].jsonObject["role"]?.jsonPrimitive?.content)
        val blocks = messages[2].jsonObject["content"]?.jsonArray!!
        assertEquals("tool_result", blocks[0].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("c1", blocks[0].jsonObject["tool_use_id"]?.jsonPrimitive?.content)
        assertEquals("text", blocks[1].jsonObject["type"]?.jsonPrimitive?.content)
        assertEquals("input_schema", body["tools"]?.jsonArray!![0].jsonObject["input_schema"]?.let { "input_schema" })
    }

    @Test
    fun `chat body carries tools and conversation tool messages`() {
        val request = HarnessRequest(
            config = chatCfg,
            system = "sys",
            messages = listOf(
                HarnessOutboundMessage("user", "hi"),
                HarnessOutboundMessage("assistant", "", toolCalls = listOf(HarnessToolCall("c1", "harness.ping", "{}"))),
                HarnessOutboundMessage("tool", "{\"ok\":true}", toolCallId = "c1", toolName = "harness.ping"),
            ),
            tools = listOf(HarnessToolSpec("harness.ping", "ping", kotlinx.serialization.json.JsonObject(emptyMap()))),
            stream = true,
        )
        val body = HarnessWire.buildBody(request)
        assertTrue(body["stream"]!!.jsonPrimitive.boolean)
        val messages = body["messages"]?.jsonArray!!
        assertEquals("system", messages[0].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals("tool", messages[3].jsonObject["role"]?.jsonPrimitive?.content)
        assertEquals("c1", messages[3].jsonObject["tool_call_id"]?.jsonPrimitive?.content)
        assertEquals("function", body["tools"]?.jsonArray!![0].jsonObject["type"]?.jsonPrimitive?.content)
    }

    @Test
    fun `request temperature is omitted unless set and mapped per protocol`() {
        val messages = listOf(HarnessOutboundMessage("user", "hi"))
        fun build(protocol: HarnessProtocol, temperature: Double?) = HarnessWire.buildBody(
            HarnessRequest(chatCfg.copy(protocol = protocol), "", messages, emptyList(), false, temperature = temperature),
        )
        HarnessProtocol.entries.forEach { protocol ->
            assertFalse("temperature leaked for $protocol", build(protocol, null).toString().contains("temperature"))
            val body = build(protocol, 0.2)
            val value = when (protocol) {
                HarnessProtocol.GEMINI -> body["generationConfig"]!!.jsonObject["temperature"]!!.jsonPrimitive.content.toDouble()
                HarnessProtocol.OLLAMA -> body["options"]!!.jsonObject["temperature"]!!.jsonPrimitive.content.toDouble()
                else -> body["temperature"]!!.jsonPrimitive.content.toDouble()
            }
            assertEquals(0.2, value, 0.001)
        }
    }

    @Test
    fun `native web search rejects chat completions and supports responses protocols`() {
        val messages = listOf(HarnessOutboundMessage("user", "hi"))
        fun build(config: HarnessConfig) = HarnessWire.buildBody(
            HarnessRequest(config, "", messages, emptyList(), false, nativeWebSearch = true),
        )
        val azure = chatCfg.copy(protocol = HarnessProtocol.AZURE_OPENAI, baseUrl = "https://res.openai.azure.com", model = "", deployment = "dep")
        listOf(chatCfg, azure).forEach { config ->
            val error = runCatching { build(config) }.exceptionOrNull()
            assertTrue(error is HarnessWireException)
            assertEquals("SEARCH_UNSUPPORTED", (error as HarnessWireException).code)
        }
        assertTrue(build(chatCfg.copy(protocol = HarnessProtocol.OPENAI_RESPONSES)).toString().contains("web_search"))
        assertTrue(build(azure.copy(azureResponses = true)).toString().contains("web_search"))
        assertTrue(build(chatCfg.copy(protocol = HarnessProtocol.ANTHROPIC_MESSAGES)).toString().contains("web_search_20250305"))
        assertTrue(build(chatCfg.copy(protocol = HarnessProtocol.GEMINI)).toString().contains("google_search"))
    }

    @Test
    fun `legacy persisted temperature field is ignored`() {
        val decoded = HarnessWire.json.decodeFromString(HarnessConfig.serializer(), """{"id":"c","temperature":0.2}""")
        assertEquals("c", decoded.id)
    }

    // ---------- 流式翻译 ----------

    private fun collectChat(lines: List<String>): List<HarnessStreamEvent> {
        val translator = HarnessWire.StreamTranslator(HarnessProtocol.OPENAI_CHAT)
        val out = mutableListOf<HarnessStreamEvent>()
        val decoder = HarnessWire.SseDecoder { name, data -> out += translator.translate(name, data) }
        lines.forEach { decoder.feed(it) }
        decoder.end()
        out += translator.onEof()
        return out
    }

    @Test
    fun `openai chat stream accumulates text and tool arguments until done`() {
        val events = collectChat(
            listOf(
                "data: {\"choices\":[{\"delta\":{\"content\":\"你\"}}]}",
                "",
                "data: {\"choices\":[{\"delta\":{\"content\":\"好\"}}]}",
                "",
                "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"call_abc\",\"type\":\"function\",\"function\":{\"name\":\"harness.ping\",\"arguments\":\"{\\\"a\\\"\"}}]}}]}",
                "",
                "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"function\":{\"arguments\":\":1}\"}}]}}]}",
                "",
                "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"tool_calls\"}]}",
                "",
                "data: [DONE]",
                "",
            ),
        )
        assertEquals(listOf("你", "好"), events.filterIsInstance<HarnessStreamEvent.TextDelta>().map { it.text })
        val ready = events.filterIsInstance<HarnessStreamEvent.ToolCallReady>().single()
        assertEquals("call_abc", ready.call.id)
        assertEquals("harness.ping", ready.call.name)
        assertEquals("{\"a\":1}", ready.call.arguments)
        assertEquals(true, events.filterIsInstance<HarnessStreamEvent.Done>().single().toolUse)
        assertTrue(events.none { it is HarnessStreamEvent.Failed })
    }

    @Test
    fun `chat stream without finish or DONE fails as incomplete`() {
        val events = collectChat(listOf("data: {\"choices\":[{\"delta\":{\"content\":\"半句\"}}]}", ""))
        assertTrue(events.any { it is HarnessStreamEvent.Failed && it.code == "INCOMPLETE" })
        assertTrue(events.none { it is HarnessStreamEvent.Done })
    }

    @Test
    fun `chat length finish fails without executing tools`() {
        val events = collectChat(
            listOf(
                "data: {\"choices\":[{\"delta\":{\"tool_calls\":[{\"index\":0,\"id\":\"c1\",\"function\":{\"name\":\"harness.ping\",\"arguments\":\"{\"}}]}}]}",
                "",
                "data: {\"choices\":[{\"delta\":{},\"finish_reason\":\"length\"}]}",
                "",
            ),
        )
        assertTrue(events.any { it is HarnessStreamEvent.Failed && it.code == "OUTPUT_TRUNCATED" })
        assertTrue(events.none { it is HarnessStreamEvent.Done })
    }

    @Test
    fun `anthropic stream emits tool_use once after content block stop`() {
        val translator = HarnessWire.StreamTranslator(HarnessProtocol.ANTHROPIC_MESSAGES)
        val out = mutableListOf<HarnessStreamEvent>()
        fun feed(payload: String) { out += translator.translate(null, payload) }
        feed("""{"type":"message_start","message":{"id":"m1"}}""")
        feed("""{"type":"content_block_delta","index":0,"delta":{"type":"text_delta","text":"先查一下"}}""")
        feed("""{"type":"content_block_start","index":1,"content_block":{"type":"tool_use","id":"toolu_1","name":"player.snapshot","input":{}}}""")
        feed("""{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"{\"x\":"}}""")
        feed("""{"type":"content_block_delta","index":1,"delta":{"type":"input_json_delta","partial_json":"1}"}}""")
        feed("""{"type":"content_block_stop","index":1}""")
        feed("""{"type":"message_delta","delta":{"stop_reason":"tool_use"}}""")
        feed("""{"type":"message_stop"}""")
        out += translator.onEof()
        assertEquals("先查一下", out.filterIsInstance<HarnessStreamEvent.TextDelta>().joinToString("") { it.text })
        val ready = out.filterIsInstance<HarnessStreamEvent.ToolCallReady>().single()
        assertEquals("toolu_1", ready.call.id)
        assertEquals("player.snapshot", ready.call.name)
        assertEquals("{\"x\":1}", ready.call.arguments)
        assertEquals(true, out.filterIsInstance<HarnessStreamEvent.Done>().single().toolUse)
    }

    @Test
    fun `responses stream tracks function call by item id`() {
        val translator = HarnessWire.StreamTranslator(HarnessProtocol.OPENAI_RESPONSES)
        val out = mutableListOf<HarnessStreamEvent>()
        fun feed(name: String, payload: String) { out += translator.translate(name, payload) }
        feed("response.output_text.delta", """{"type":"response.output_text.delta","delta":"好的"}""")
        feed("response.output_item.added", """{"type":"response.output_item.added","item":{"id":"item_1","type":"function_call","call_id":"call_1","name":"harness.ping"}}""")
        feed("response.function_call_arguments.delta", """{"type":"response.function_call_arguments.delta","item_id":"item_1","delta":"{\"k\":true}"}""")
        feed("response.output_item.done", """{"type":"response.output_item.done","item":{"id":"item_1","type":"function_call","call_id":"call_1","name":"harness.ping","arguments":"{\"k\":true}"}}""")
        feed("response.completed", """{"type":"response.completed","response":{"id":"r1"}}""")
        out += translator.onEof()
        val ready = out.filterIsInstance<HarnessStreamEvent.ToolCallReady>().single()
        assertEquals("call_1", ready.call.id)
        assertEquals("{\"k\":true}", ready.call.arguments)
        assertEquals(true, out.filterIsInstance<HarnessStreamEvent.Done>().single().toolUse)
    }

    @Test
    fun `gemini stream remembers tool calls across chunks`() {
        val translator = HarnessWire.StreamTranslator(HarnessProtocol.GEMINI)
        val out = mutableListOf<HarnessStreamEvent>()
        out += translator.translate(null, """{"candidates":[{"content":{"parts":[{"functionCall":{"name":"harness.ping","args":{}}}]},"finishReason":"STOP"}]}""")
        out += translator.translate(null, """{"candidates":[{"content":{"parts":[]},"finishReason":"STOP"}],"usageMetadata":{"promptTokenCount":3,"candidatesTokenCount":4}}""")
        out += translator.onEof()
        assertEquals(1, out.count { it is HarnessStreamEvent.Done })
        assertTrue(out.filterIsInstance<HarnessStreamEvent.Done>().last().toolUse)
        assertEquals("harness.ping", out.filterIsInstance<HarnessStreamEvent.ToolCallReady>().single().call.name)
    }

    @Test
    fun `ollama ndjson reports done and eof without done fails`() {
        val translator = HarnessWire.StreamTranslator(HarnessProtocol.OLLAMA)
        val out = mutableListOf<HarnessStreamEvent>()
        out += translator.translate(null, """{"message":{"role":"assistant","content":"hi"},"done":false}""")
        out += translator.translate(null, """{"message":{"role":"assistant","content":""},"done":true}""")
        out += translator.onEof()
        assertTrue(out.filterIsInstance<HarnessStreamEvent.TextDelta>().any { it.text == "hi" })
        assertTrue(out.filterIsInstance<HarnessStreamEvent.Done>().any { !it.toolUse })
        assertTrue(out.none { it is HarnessStreamEvent.Failed })

        val broken = HarnessWire.StreamTranslator(HarnessProtocol.OLLAMA)
        broken.translate(null, """{"message":{"role":"assistant","content":"x"},"done":false}""")
        assertTrue(broken.onEof().any { it is HarnessStreamEvent.Failed && it.code == "INCOMPLETE" })
    }

    // ---------- Agent / Skill / 工具表 ----------

    @Test
    fun `agent and skill catalogue matches design`() {
        assertEquals(5, HarnessAgent.entries.size)
        assertEquals(15, HarnessSkills.size)
        assertEquals(HarnessAgent.PLAYBACK_DOCTOR, HarnessAgent.byId("PlaybackDoctor"))
        assertNull(HarnessAgent.byId("agent.select"))
        assertTrue(HarnessSkills.any { it.id == "playback.guide" })
        assertTrue(HarnessSkills.any { it.id == "music.build_draft" })
        assertFalse(HarnessSkills.any { it.id == "playback.control" })
        assertFalse(HarnessSkills.any { it.id == "music.build_queue" })
    }

    @Test
    fun `assistant tools never control playback or write queues directly`() {
        val forbidden = setOf("playback.transport", "queue.preview", "library.playlist_add.propose")
        HarnessAgent.entries.forEach { agent ->
            listOf(false, true).forEach { autoRouting ->
                val names = HarnessToolGateway.toolsFor(agent, autoRouting).map { it.name }.toSet()
                assertTrue("$agent exposed direct playback tools", names.none { it in forbidden })
            }
        }
        assertTrue(HarnessToolGateway.toolsFor(HarnessAgent.MUSIC_SCOUT).any { it.name == "music.shortlist" })
        assertFalse(HarnessToolGateway.allowedFor(HarnessAgent.MUSIC_SCOUT, false, "queue.preview"))
        assertFalse(HarnessToolGateway.allowedFor(HarnessAgent.HARNESS, false, "playback.transport"))
    }

    @Test
    fun `agent select is only offered during auto routing`() {
        assertTrue(HarnessToolGateway.toolsFor(HarnessAgent.HARNESS, autoRouting = true).any { it.name == "agent.select" })
        assertFalse(HarnessToolGateway.toolsFor(HarnessAgent.HARNESS, autoRouting = false).any { it.name == "agent.select" })
        assertFalse(HarnessToolGateway.toolsFor(HarnessAgent.SETTINGS_STEWARD, autoRouting = false).any { it.name == "playback.transport" })
        assertTrue(HarnessToolGateway.allowedFor(HarnessAgent.HARNESS, autoRouting = true, "agent.select"))
        assertFalse(HarnessToolGateway.allowedFor(HarnessAgent.HARNESS, autoRouting = false, "agent.select"))
        assertTrue(HarnessToolGateway.toolsFor(HarnessAgent.PLAYBACK_DOCTOR).any { it.name == "logs.redacted" })
        assertTrue(HarnessToolGateway.toolsFor(HarnessAgent.PLAYBACK_DOCTOR).any { it.name == "logs.logcat" })
        assertTrue(HarnessToolGateway.toolsFor(HarnessAgent.HARNESS, autoRouting = false).any { it.name == "logs.logcat" })
        assertFalse(HarnessToolGateway.toolsFor(HarnessAgent.HARNESS, autoRouting = true).any { it.name == "logs.logcat" })
    }

    @Test
    fun `default permissions keep stats and logs behind ask`() {
        val p = HarnessPermissions()
        assertEquals(HarnessAccess.ALLOW, p.playbackSnapshot)
        assertEquals(HarnessAccess.ALLOW, p.settingsValues)
        assertEquals(HarnessAccess.ASK, p.statsSummary)
        assertEquals(HarnessAccess.ASK, p.diagnosticLogs)
        assertEquals(HarnessAccess.DENY, p.browseSummary)
        assertTrue(p.playbackRecovery)
        assertTrue(p.temporaryPlaylists)
        assertFalse(p.browseRecordEnabled)
    }

    @Test
    fun `legacy playback permissions migrate without enabling disabled actions`() {
        val migrated = decodeHarnessSettings(
            """{"permissions":{"playbackControl":false,"queuePreview":false}}""",
            HarnessWire.json,
        )

        assertFalse(migrated.permissions.playbackRecovery)
        assertFalse(migrated.permissions.temporaryPlaylists)
    }

    @Test
    fun `new draft permissions take precedence over legacy fields`() {
        val migrated = decodeHarnessSettings(
            """{"permissions":{"playbackControl":false,"queuePreview":false,"playbackRecovery":true,"temporaryPlaylists":true}}""",
            HarnessWire.json,
        )

        assertTrue(migrated.permissions.playbackRecovery)
        assertTrue(migrated.permissions.temporaryPlaylists)
    }

    @Test
    fun `models without tools still produce plain text body`() {
        val request = HarnessRequest(
            config = chatCfg.copy(supportsTools = false),
            system = "s",
            messages = listOf(HarnessOutboundMessage("user", "hello", attachments = listOf(HarnessAttachmentPayload("a", "AUDIO", "audio/wav", byteArrayOf(1))))),
            tools = emptyList(),
            stream = true,
        )
        val body = HarnessWire.buildBody(request)
        val content = body["messages"]!!.jsonArray[1].jsonObject["content"]!!
        // 模型没声明支持原生音频时，音频附件不会混进 content
        assertTrue(content is JsonPrimitive)
        assertEquals("hello", content.jsonPrimitive.content)
    }

    @Test
    fun `reasoning level maps to protocol specific request fields`() {
        val messages = listOf(HarnessOutboundMessage("user", "hi"))
        fun body(protocol: HarnessProtocol, reasoning: HarnessReasoning) = HarnessWire.buildBody(
            HarnessRequest(
                config = chatCfg.copy(protocol = protocol, reasoning = reasoning),
                system = "",
                messages = messages,
                tools = emptyList(),
                stream = true,
            )
        )
        assertEquals("high", body(HarnessProtocol.OPENAI_CHAT, HarnessReasoning.HIGH)["reasoning_effort"]!!.jsonPrimitive.content)
        assertEquals("none", body(HarnessProtocol.OPENAI_CHAT, HarnessReasoning.OFF)["reasoning_effort"]!!.jsonPrimitive.content)
        assertNull(body(HarnessProtocol.OPENAI_CHAT, HarnessReasoning.DEFAULT)["reasoning_effort"])
        assertEquals("low", body(HarnessProtocol.OPENAI_RESPONSES, HarnessReasoning.LOW)["reasoning"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals("high", body(HarnessProtocol.AZURE_OPENAI, HarnessReasoning.HIGH)["reasoning_effort"]!!.jsonPrimitive.content)

        val anthropic = body(HarnessProtocol.ANTHROPIC_MESSAGES, HarnessReasoning.MEDIUM)
        assertEquals("adaptive", anthropic["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertEquals("medium", anthropic["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals("disabled", body(HarnessProtocol.ANTHROPIC_MESSAGES, HarnessReasoning.OFF)["thinking"]!!.jsonObject["type"]!!.jsonPrimitive.content)
        assertNull(body(HarnessProtocol.ANTHROPIC_MESSAGES, HarnessReasoning.DEFAULT)["thinking"])

        fun geminiBudget(reasoning: HarnessReasoning) =
            body(HarnessProtocol.GEMINI, reasoning)["generationConfig"]!!.jsonObject["thinkingConfig"]!!.jsonObject["thinkingBudget"]!!.jsonPrimitive.content.toInt()
        assertEquals(0, geminiBudget(HarnessReasoning.OFF))
        assertEquals(1024, geminiBudget(HarnessReasoning.LOW))
        assertEquals(8192, geminiBudget(HarnessReasoning.MEDIUM))
        assertEquals(24576, geminiBudget(HarnessReasoning.HIGH))
        assertNull(body(HarnessProtocol.GEMINI, HarnessReasoning.DEFAULT)["generationConfig"])

        assertEquals("low", body(HarnessProtocol.OLLAMA, HarnessReasoning.LOW)["think"]!!.jsonPrimitive.content)
        assertFalse(body(HarnessProtocol.OLLAMA, HarnessReasoning.OFF)["think"]!!.jsonPrimitive.boolean)
        assertNull(body(HarnessProtocol.OLLAMA, HarnessReasoning.DEFAULT)["think"])
    }

    @Test
    fun `harness user agent follows myHarness version app name format`() {
        assertEquals("myHarness/1.2(myMusic)", harnessUserAgent("1.2", "myMusic"))
        assertEquals("myHarness/unknown(myMusic)", harnessUserAgent("", "myMusic"))
    }
}
