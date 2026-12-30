package com.github.mytv.music.harness.mcp

import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.data.Song
import com.github.mytv.music.harness.HarnessAccess
import com.github.mytv.music.harness.HarnessAgent
import com.github.mytv.music.harness.HarnessContext
import com.github.mytv.music.harness.HarnessDraftPlaylist
import com.github.mytv.music.harness.HarnessHost
import com.github.mytv.music.harness.HarnessProposal
import com.github.mytv.music.harness.HarnessReceipt
import com.github.mytv.music.harness.HarnessRegistry
import com.github.mytv.music.harness.HarnessToolCall
import com.github.mytv.music.harness.HarnessToolGateway
import com.github.mytv.music.harness.HarnessToolRuntime
import com.github.mytv.music.harness.McpPermissionLevel
import com.github.mytv.music.harness.SettingValidation
import com.github.mytv.music.harness.SettingValueInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.UUID

/**
 * 复用 [HarnessToolGateway] 的 MCP 工具桥接层。
 *
 * - 只读工具直接复用 HarnessToolGateway 既有实现；
 * - 播放控制工具（player.play_track / player.control）加串行互斥锁，防止并发切歌打架；
 * - logs.logcat 等敏感工具永不经 MCP 暴露。
 */
internal class HarnessMcpToolExecutor(
    private val app: MyMusicApp,
    private val permissionLevelProvider: () -> McpPermissionLevel,
) : McpToolExecutor {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val registry = HarnessRegistry()
    private val controlMutex = Mutex()

    override fun listTools(): List<McpToolDefinition> {
        val level = permissionLevelProvider()
        val result = mutableListOf<McpToolDefinition>()

        for (name in READ_ONLY_HARNESS_TOOLS) {
            HarnessToolGateway.specByName(name)?.let { spec ->
                result += McpToolDefinition(spec.name, spec.description, spec.parameters)
            }
        }
        if (level == McpPermissionLevel.CONTROL || level == McpPermissionLevel.ADMIN) {
            result += TOOL_PLAY_TRACK
            result += TOOL_PLAYER_CONTROL
        }
        if (level == McpPermissionLevel.ADMIN) {
            for (name in ADMIN_HARNESS_TOOLS) {
                HarnessToolGateway.specByName(name)?.let { spec ->
                    result += McpToolDefinition(spec.name, spec.description, spec.parameters)
                }
            }
        }
        return result
    }

    override suspend fun callTool(name: String, arguments: JsonObject): McpCallOutcome {
        if (name in FORBIDDEN_TOOLS) {
            return McpCallOutcome("工具 $name 不支持通过局域网 MCP 调用", isError = true)
        }

        val requiredLevel = requiredLevelFor(name)
            ?: return McpCallOutcome("未注册的 MCP 工具：$name", isError = true)

        val currentLevel = permissionLevelProvider()
        if (!isAllowed(currentLevel, requiredLevel)) {
            return McpCallOutcome(
                "当前 MCP 权限级别为「${currentLevel.label}」，工具 $name 需要「${requiredLevel.label}」权限。请在应用设置中调整 MCP 权限级别。",
                isError = true,
            )
        }

        return withTimeout(TOOL_TIMEOUT_MS) {
            when (name) {
                TOOL_PLAY_TRACK.name -> controlMutex.withLock { handlePlayTrack(arguments) }
                TOOL_PLAYER_CONTROL.name -> controlMutex.withLock { handlePlayerControl(arguments) }
                else -> executeHarnessTool(name, arguments)
            }
        }
    }

    private suspend fun getHostOnMain(): HarnessHost = withContext(Dispatchers.Main.immediate) {
        val vm = app.musicViewModel
        HarnessHost(app, vm, com.github.mytv.music.ui.MusicActions(vm), app.harnessStore)
    }

    private suspend fun executeHarnessTool(name: String, arguments: JsonObject): McpCallOutcome {
        val host = getHostOnMain()
        val runtime = McpHarnessRuntime(host, registry)
        val call = HarnessToolCall(
            id = "mcp_" + UUID.randomUUID().toString().take(8),
            name = name,
            arguments = json.encodeToString(JsonObject.serializer(), arguments),
        )
        val toolResult = HarnessToolGateway.execute(call, HarnessAgent.HARNESS, runtime)
        val parsed = runCatching { json.parseToJsonElement(toolResult.content) }.getOrNull()
        return McpCallOutcome(
            text = toolResult.content,
            structuredContent = parsed,
            isError = !toolResult.ok,
        )
    }

    private suspend fun handlePlayTrack(arguments: JsonObject): McpCallOutcome {
        val ref = (arguments["track_ref"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
        if (ref.isEmpty()) {
            return McpCallOutcome("缺少必填参数 track_ref（请先通过 music.search 或 library.search 获取）", isError = true)
        }
        val track = registry.track(ref)
        val song = registry.song(ref)
        if (track == null && song == null) {
            return McpCallOutcome("未找到 track_ref=$ref，请先调用 music.search 或 library.search 获取有效引用", isError = true)
        }

        val host = getHostOnMain()
        withContext(Dispatchers.Main.immediate) {
            if (track != null) {
                host.actions.playTrack(track, listOf(track))
            } else if (song != null) {
                host.actions.play(song, listOf(song), openPlayer = false)
            }
        }

        val title = track?.title ?: song?.title.orEmpty()
        val artist = track?.artists?.joinToString(" / ") ?: song?.displayArtist.orEmpty()
        val payload = buildJsonObject {
            put("ok", true)
            put("action", "play_track")
            put("track_ref", ref)
            put("title", title)
            put("artist", artist)
        }
        return McpCallOutcome(
            text = json.encodeToString(JsonObject.serializer(), payload),
            structuredContent = payload,
            isError = false,
        )
    }

    private suspend fun handlePlayerControl(arguments: JsonObject): McpCallOutcome {
        val action = (arguments["action"] as? JsonPrimitive)?.contentOrNull?.trim()?.lowercase().orEmpty()
        val positionSec = (arguments["position_sec"] as? JsonPrimitive)?.longOrNull

        if (action.isEmpty()) {
            return McpCallOutcome("缺少必填参数 action（支持 play / pause / toggle / next / previous / seek）", isError = true)
        }

        val host = getHostOnMain()
        val resultNote = withContext(Dispatchers.Main.immediate) {
            val isPlaying = host.state.playing
            when (action) {
                "play" -> {
                    if (!isPlaying) host.actions.transport("play")
                    "playing"
                }
                "pause" -> {
                    if (isPlaying) host.actions.transport("play")
                    "paused"
                }
                "toggle" -> {
                    host.actions.transport("play")
                    if (isPlaying) "paused" else "playing"
                }
                "next" -> {
                    host.actions.transport("next")
                    "next"
                }
                "previous", "prev" -> {
                    host.actions.transport("previous")
                    "previous"
                }
                "seek" -> {
                    val sec = positionSec ?: return@withContext null
                    if (sec < 0) return@withContext null
                    host.actions.seek(sec * 1000L)
                    "seek:${sec}s"
                }
                else -> "unsupported"
            }
        }

        if (resultNote == null) {
            return McpCallOutcome("seek 操作需要提供非负整数 position_sec", isError = true)
        }
        if (resultNote == "unsupported") {
            return McpCallOutcome("不支持的 action：$action（支持 play / pause / toggle / next / previous / seek）", isError = true)
        }

        val current = withContext(Dispatchers.Main.immediate) { host.state.current }
        val payload = buildJsonObject {
            put("ok", true)
            put("action", action)
            put("status", resultNote)
            if (current != null) {
                put("current_title", current.title)
                put("current_artist", current.displayArtist)
            }
        }
        return McpCallOutcome(
            text = json.encodeToString(JsonObject.serializer(), payload),
            structuredContent = payload,
            isError = false,
        )
    }

    private class McpHarnessRuntime(
        override val host: HarnessHost,
        override val registry: HarnessRegistry,
    ) : HarnessToolRuntime {
        override suspend fun ensureAccess(key: String, access: HarnessAccess, label: String): Boolean = true
        override val turnSong: Song? get() = host.state.current
        override fun requestRecommendation(song: Song): Boolean = false
        override suspend fun addProposal(proposal: HarnessProposal) = Unit
        override suspend fun addDraftPlaylist(playlist: HarnessDraftPlaylist) = Unit
        override fun navigate(route: String) = Unit
        override fun lastReceipt(): HarnessReceipt? = null
        override fun context(): HarnessContext? = null
        override fun currentAgent(): HarnessAgent = HarnessAgent.HARNESS
        override suspend fun validateSetting(id: String, raw: JsonElement): SettingValidation =
            SettingValidation(ok = false, error = "MCP 暂不支持修改设置")
        override suspend fun snapshotSettings(): JsonObject = JsonObject(emptyMap())
        override suspend fun currentSettingValues(ids: List<String>): Map<String, SettingValueInfo> = emptyMap()
    }

    companion object {
        private const val TOOL_TIMEOUT_MS = 15_000L

        val READ_ONLY_HARNESS_TOOLS: List<String> = listOf(
            "harness.ping",
            "player.snapshot",
            "player.recent_errors",
            "sources.inspect",
            "audio.snapshot",
            "lyrics.snapshot",
            "music.search",
            "music.similar",
            "library.search",
            "music.details",
            "charts.browse",
            "stats.summary",
            "history.recent",
            "settings.catalog",
            "settings.current",
        )

        val ADMIN_HARNESS_TOOLS: List<String> = listOf(
            "logs.redacted",
        )

        val FORBIDDEN_TOOLS: Set<String> = setOf(
            "logs.logcat",
            "agent.select",
            "app.navigate",
        )

        val TOOL_PLAY_TRACK = McpToolDefinition(
            name = "player.play_track",
            description = "按 track_ref 立即播放歌曲（track_ref 来自 music.search / library.search / music.similar 等工具返回结果）。",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("track_ref", buildJsonObject {
                        put("type", "string")
                        put("description", "歌曲引用 ID（trk_...）")
                    })
                })
                put("required", buildJsonArray { add(JsonPrimitive("track_ref")) })
                put("additionalProperties", false)
            },
        )

        val TOOL_PLAYER_CONTROL = McpToolDefinition(
            name = "player.control",
            description = "控制音乐播放：play（播放）、pause（暂停）、toggle（切换）、next（下一首）、previous（上一首）、seek（跳转进度）。",
            inputSchema = buildJsonObject {
                put("type", "object")
                put("properties", buildJsonObject {
                    put("action", buildJsonObject {
                        put("type", "string")
                        put("description", "控制动作：play | pause | toggle | next | previous | seek")
                    })
                    put("position_sec", buildJsonObject {
                        put("type", "integer")
                        put("description", "当 action=seek 时的目标位置（秒）")
                    })
                })
                put("required", buildJsonArray { add(JsonPrimitive("action")) })
                put("additionalProperties", false)
            },
        )

        internal fun requiredLevelFor(name: String): McpPermissionLevel? = when {
            name in READ_ONLY_HARNESS_TOOLS -> McpPermissionLevel.READ_ONLY
            name == TOOL_PLAY_TRACK.name || name == TOOL_PLAYER_CONTROL.name -> McpPermissionLevel.CONTROL
            name in ADMIN_HARNESS_TOOLS -> McpPermissionLevel.ADMIN
            else -> null
        }

        internal fun isAllowed(current: McpPermissionLevel, required: McpPermissionLevel): Boolean =
            current.ordinal >= required.ordinal
    }
}
