package com.github.mytv.music.harness

import android.os.Build
import android.util.Base64
import com.github.mytv.music.AppLog
import com.github.mytv.music.CrashReportText
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.TrackSource
import com.github.mytv.music.aggregate.VersionKind
import com.github.mytv.music.data.LyricMemoryEntry
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.sync.PanelSettingsCatalog
import com.github.mytv.music.data.sync.PanelSettingsEndpoint
import com.github.mytv.music.data.sync.PanelSettingKind
import com.github.mytv.music.data.sync.SyncUiState
import com.github.mytv.music.playback.karaoke.KaraokePrefs
import com.github.mytv.music.ui.AppNav
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicViewModel
import com.github.mytv.music.ui.song
import com.github.mytv.music.ui.settings.PanelSettingsState
import com.github.mytv.music.ui.settings.PanelSettingsWriter
import com.github.mytv.music.ui.settings.panelSettingsCatalog
import com.github.mytv.music.ui.theme.isTelevision
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** 工具执行需要的最小宿主：模型只能通过它接触应用，不能直接读数据库、Cookie 或场外地址。 */
class HarnessHost(
    val app: MyMusicApp,
    val vm: MusicViewModel,
    val actions: MusicActions,
    val store: HarnessStore,
) {
    val state get() = vm.state.value
    fun positionMs(): Long = runCatching { vm.position.value }.getOrDefault(0L)
}

/** 一次会话内应用签发的引用表：模型拿到的 track_ref / entity_ref 都不能换成外部 URL。 */
class HarnessRegistry {
    private var counter = 0
    private val tracks = LinkedHashMap<String, CanonicalTrack>()
    private val songs = LinkedHashMap<String, Song>()
    private val collections = LinkedHashMap<String, CollectionDetails>()

    data class CollectionDetails(
        val title: String,
        val kind: String,
        val source: String,
        val songs: List<Song>,
    )

    fun register(track: CanonicalTrack): String {
        tracks.entries.firstOrNull { it.value.id == track.id }?.let { return it.key }
        val ref = "trk_${++counter}"
        tracks[ref] = track
        return ref
    }

    fun registerSong(song: Song): String {
        songs[song.key]?.let { _ -> }
        val existing = tracks.entries.firstOrNull { it.value.sources.any { s -> s.song.key == song.key } }
        if (existing != null) return existing.key
        val canonical = CanonicalTrack(
            id = song.key,
            title = song.title,
            artists = listOf(song.displayArtist).filter { it.isNotBlank() },
            album = song.album,
            durationSec = song.duration,
            version = VersionKind.Unknown,
            cover = song.cover,
            sources = listOf(
                TrackSource(
                    providerId = song.source,
                    providerName = song.source,
                    song = song,
                )
            ),
        )
        val ref = register(canonical)
        songs[song.key] = song
        return ref
    }

    fun registerCollection(title: String, kind: String, source: String, list: List<Song>): String {
        val ref = "col_${++counter}"
        collections[ref] = CollectionDetails(title, kind, source, list.take(200))
        return ref
    }

    fun track(ref: String): CanonicalTrack? = tracks[ref]

    fun song(ref: String): Song? = songFor(track(ref))

    fun songFor(track: CanonicalTrack?): Song? {
        val t = track ?: return null
        return t.primarySource?.song ?: t.sources.firstOrNull()?.song
    }

    fun collection(ref: String): CollectionDetails? = collections[ref]

    fun trackRefOfCurrent(track: CanonicalTrack?): String? = track?.let { t ->
        tracks.entries.firstOrNull { it.value.id == t.id }?.key ?: register(t)
    }

    fun clear() {
        counter = 0
        tracks.clear()
        songs.clear()
        collections.clear()
    }
}

/** 待确认提议的执行结果回执（只存在当前进程）。 */
data class HarnessReceiptItem(
    val settingId: String,
    val title: String,
    val oldRaw: String,
    val newRaw: String,
    val newDisplay: String = "",
)

data class HarnessReceipt(
    val id: String,
    val proposalId: String,
    val kind: String,
    val createdAt: Long,
    val items: List<HarnessReceiptItem>,
)

/** 工具执行面向运行时的钩子：权限询问、提议登记、导航和最近回执。 */
interface HarnessToolRuntime {
    val host: HarnessHost
    val registry: HarnessRegistry
    suspend fun ensureAccess(key: String, access: HarnessAccess, label: String): Boolean
    suspend fun addProposal(proposal: HarnessProposal)
    fun navigate(route: String)
    fun lastReceipt(): HarnessReceipt?
    fun context(): HarnessContext?
    fun currentAgent(): HarnessAgent
    suspend fun validateSetting(id: String, raw: JsonElement): SettingValidation
    suspend fun snapshotSettings(): JsonObject
    suspend fun currentSettingValues(ids: List<String>): Map<String, SettingValueInfo>
}

data class SettingValidation(
    val ok: Boolean,
    val title: String = "",
    val oldRaw: String = "",
    val oldDisplay: String = "",
    val newRaw: String = "",
    val newDisplay: String = "",
    val error: String = "",
)

data class SettingValueInfo(
    val title: String,
    val raw: String,
    val display: String,
)

object HarnessToolGateway {
    private val json = HarnessWire.json

    // ---------- 工具目录 ----------

    private fun str(description: String): JsonObject = buildJsonObject {
        put("type", "string"); put("description", description)
    }

    private fun int(description: String): JsonObject = buildJsonObject {
        put("type", "integer"); put("description", description)
    }

    private fun bool(description: String): JsonObject = buildJsonObject {
        put("type", "boolean"); put("description", description)
    }

    private fun strList(description: String): JsonObject = buildJsonObject {
        put("type", "array"); put("description", description)
        put("items", buildJsonObject { put("type", "string") })
    }

    private fun objSchema(properties: JsonObject = JsonObject(emptyMap()), required: List<String> = emptyList()): JsonObject = buildJsonObject {
        put("type", "object")
        put("properties", properties)
        if (required.isNotEmpty()) put("required", buildJsonArray { required.forEach { add(JsonPrimitive(it)) } })
        put("additionalProperties", false)
    }

    private fun spec(name: String, description: String, parameters: JsonObject = objSchema()) =
        HarnessToolSpec(name, description, parameters)

    private fun logSchema(logcat: Boolean): JsonObject {
        val levels = if (logcat) listOf("V", "D", "I", "W", "E", "F") else listOf("D", "I", "W", "E")
        return objSchema(buildJsonObject {
            put("limit", int(if (logcat) "最多返回条数，≤200" else "最多返回条数，≤100"))
            put("level", buildJsonObject {
                put("type", "string")
                put("enum", buildJsonArray { levels.forEach { add(JsonPrimitive(it)) } })
            })
            put("tag", str("可选 tag，精确匹配，不区分大小写"))
            put("contains", str("可选关键词，不区分大小写，最多 160 字"))
            put("within_minutes", int("只返回最近 N 分钟，1..1440"))
            put("include_header", bool("是否附带设备与应用版本信息，默认 true"))
        })
    }

    private val toolSelect = spec(
        "agent.select",
        "把本轮问题交给一个专业 Agent。只在你确认需要专业能力时调用；每轮最多一次，之后不能再次选择。",
        objSchema(
            buildJsonObject {
                put("agent_id", buildJsonObject {
                    put("type", "string")
                    put("enum", buildJsonArray {
                        listOf("PlaybackDoctor", "MusicScout", "ListeningAnalyst", "SettingsSteward").forEach { add(JsonPrimitive(it)) }
                    })
                })
                put("skill_id", str("对应的 Skill id，例如 playback.diagnose；可为空"))
                put("reason_code", str("固定枚举：PLAYBACK_FAILURE / MUSIC_SEARCH / LISTENING_STATS / SETTINGS_TASK / OTHER"))
            },
            required = listOf("agent_id", "reason_code"),
        ),
    )

    private val toolPing = spec("harness.ping", "能力探测用的空工具：不读取任何应用数据，只确认工具调用和流式输出可用。")
    private val toolRoutes = spec(
        "app.routes",
        "查询应用里可打开的功能页面。只返回路由 id 和说明，不接受任意地址。",
        objSchema(buildJsonObject { put("query", str("可选的搜索词")) }),
    )
    private val toolNavigate = spec(
        "app.navigate",
        "打开一个应用功能页面。只能用 app.routes 返回的 route_id。",
        objSchema(buildJsonObject { put("route_id", str("app.routes 返回的 route_id")) }, required = listOf("route_id")),
    )
    private val toolTransport = spec(
        "playback.transport",
        "控制当前播放：play、pause、next、previous、shuffle、repeat。只在用户明确要求时调用，并会读回真实状态。",
        objSchema(buildJsonObject { put("action", str("play | pause | next | previous | shuffle | repeat")) }, required = listOf("action")),
    )
    private val toolSnapshot = spec("player.snapshot", "读取当前播放现场：歌曲、状态、进度、来源、队列规模。不返回签名 URL 或 Cookie。")
    private val toolErrors = spec(
        "player.recent_errors",
        "读取最近播放错误、重连与换源记录。只有本次进程记录可用，没有持久化证据时会明确说明。",
        objSchema(buildJsonObject { put("limit", int("最多返回条数，≤10")) }),
    )
    private val toolSources = spec(
        "sources.inspect",
        "查看当前歌曲（或 track_ref）的候选来源、状态和音质，不含完整取流地址。",
        objSchema(buildJsonObject { put("track_ref", str("可选的歌曲引用；默认当前歌曲")) }),
    )
    private val toolAudio = spec("audio.snapshot", "读取音量、输出方式、实际解码格式、缓冲和播放进度等现场。")
    private val toolLyrics = spec("lyrics.snapshot", "读取当前歌曲的歌词来源标记和已有的逐曲 offset；不默认发送整首歌词。")
    private val toolLogs = spec(
        "logs.redacted",
        "读取应用内日志（AppLog 环形缓冲），可按级别、tag、关键词和时间范围筛选；只含本次进程，凭证会脱敏。",
        logSchema(logcat = false),
    )
    private val toolLogcat = spec(
        "logs.logcat",
        "读取本应用进程的 logcat，可按级别、tag、关键词和时间范围筛选；不读取其他应用，凭证会脱敏。",
        logSchema(logcat = true),
    )
    private val toolRecovery = spec(
        "playback.recovery.propose",
        "生成一次性的播放恢复提议：retry（原来源重试）或 cut_source（切换候选来源并重试）。不会直接执行。",
        objSchema(
            buildJsonObject {
                put("action", objSchema(buildJsonObject {
                    put("type", "string"); put("enum", buildJsonArray {
                        add(JsonPrimitive("retry")); add(JsonPrimitive("cut_source"))
                    })
                }))
                put("track_ref", str("当前歌曲引用，可空"))
                put("source_ref", str("候选来源 providerId，cut_source 时需要"))
            },
            required = listOf("action"),
        ),
    )
    private val toolLyricOffset = spec(
        "lyrics.offset.propose",
        "生成歌词 offset 调整提议（毫秒，-3000..3000）。需要用户确认后才写入。",
        objSchema(
            buildJsonObject {
                put("offset_ms", int("-3000 到 3000 之间的整数"))
                put("track_ref", str("歌曲引用，可空"))
            },
            required = listOf("offset_ms"),
        ),
    )
    private val toolSearch = spec(
        "music.search",
        "调用应用的真实聚合搜索。queries 最多 4 个，每个查询最多返回 10 条；搜索词会发给音乐平台。",
        objSchema(
            buildJsonObject {
                put("queries", strList("一个或多个搜索查询"))
                put("query", str("单条查询的简写"))
            },
        ),
    )
    private val toolSimilar = spec(
        "music.similar",
        "从当前歌曲或 track_ref 扩展候选：优先使用元数据关键词搜索，并明确标注 KEYWORD_EXPANSION。",
        objSchema(
            buildJsonObject {
                put("track_ref", str("歌曲引用；默认当前歌曲"))
                put("limit", int("最多返回条数，≤20"))
            },
        ),
    )
    private val toolLibrarySearch = spec(
        "library.search",
        "在用户自己的歌单、收藏和本地音乐里检索歌曲（不联网）。",
        objSchema(buildJsonObject { put("query", str("搜索词")) }, required = listOf("query")),
    )
    private val toolDetails = spec(
        "music.details",
        "读取歌曲、歌手、专辑、歌单或榜单的详情。集合内容按页读取，每次最多 50 首。",
        objSchema(buildJsonObject {
            put("track_ref", str("歌曲引用"))
            put("entity_ref", str("集合引用；来自当前场景上下文"))
            put("page", int("页号，从 1 开始"))
            put("limit", int("每页数量，≤50"))
        }),
    )
    private val toolCharts = spec(
        "charts.browse",
        "浏览榜单入口：返回当前可用榜单名称和来源，并可用 app.navigate 打开榜单页。",
        objSchema(buildJsonObject {
            put("provider_id", str("可选的平台 id"))
            put("chart_ref", str("可选的具体榜单 id"))
        }),
    )
    private val toolQueue = spec(
        "queue.preview",
        "生成一组队列预览，先不修改当前队列。确认后才会按顺序加入队列。",
        objSchema(
            buildJsonObject {
                put("track_refs", strList("要加入的歌曲 ref 列表，最多 50 首"))
                put("insert_mode", str("append（默认）或 next"))
            },
            required = listOf("track_refs"),
        ),
    )
    private val toolFavorite = spec(
        "library.favorite.propose",
        "生成收藏 / 取消收藏指定歌曲的提议，确认后调用原有收藏动作。",
        objSchema(buildJsonObject { put("track_ref", str("歌曲引用")) }, required = listOf("track_ref")),
    )
    private val toolPlaylistAdd = spec(
        "library.playlist_add.propose",
        "生成把歌曲加入本地 / 绑定歌单的提议。只允许添加，不删除、不解绑。",
        objSchema(
            buildJsonObject {
                put("playlist_ref", str("本地歌单 id"))
                put("track_refs", strList("歌曲引用列表，最多 50 首"))
            },
            required = listOf("playlist_ref", "track_refs"),
        ),
    )
    private val toolStats = spec(
        "stats.summary",
        "读取本机听歌统计：总时长、有效播放、歌曲数、艺人、每日 / 小时分布、Top 歌曲与歌手、首听数量。",
        objSchema(buildJsonObject { put("period", str("today | week | month | year | all，默认 week")) }),
    )
    private val toolRecent = spec(
        "history.recent",
        "读取最近播放（一首歌一行，只保留最后播放时间，不是完整播放流水）。",
        objSchema(buildJsonObject { put("limit", int("最多条数，≤50")) }),
    )
    private val toolSearchTerms = spec(
        "history.search_terms",
        "读取最近搜索词（最多 20 个，没有时间戳，不能用来构造趋势）。",
        objSchema(buildJsonObject { put("limit", int("最多条数，≤20")) }),
    )
    private val toolBrowse = spec(
        "browse.summary",
        "按页面类别汇总浏览记录。用户未开启浏览记录时返回 NOT_SUPPORTED。",
        objSchema(buildJsonObject {
            put("start_date", str("yyyy-MM-dd"))
            put("end_date", str("yyyy-MM-dd"))
        }),
    )
    private val toolRawEvents = spec(
        "history.playback_events",
        "读取指定区间的原始播放事件，每次最多 200 条。每次调用需要用户单独授权。",
        objSchema(
            buildJsonObject {
                put("start_date", str("yyyy-MM-dd"))
                put("end_date", str("yyyy-MM-dd"))
            },
            required = listOf("start_date", "end_date"),
        ),
    )
    private val toolCatalog = spec(
        "settings.catalog",
        "读取可见设置的目录：标题、类型、枚举选项、范围、步长、当前显示值。",
        objSchema(buildJsonObject { put("query", str("可选搜索词")) }),
    )
    private val toolCurrent = spec(
        "settings.current",
        "读取指定设置项的当前值和是否可改。",
        objSchema(buildJsonObject { put("ids", strList("设置 id 列表；空表示返回可见项概览")) }),
    )
    private val toolPropose = spec(
        "settings.propose",
        "生成设置差异提议：给出要改的设置 id 与值。不会立即写入；用户点确认后应用才重新校验并执行。",
        objSchema(
            buildJsonObject {
                put("changes", buildJsonObject {
                    put("type", "array")
                    put("items", objSchema(
                        buildJsonObject {
                            put("id", str("设置 id"))
                            put("value", buildJsonObject { put("description", "布尔 / 字符串 / 数字，按目录类型") })
                        },
                        required = listOf("id", "value"),
                    ))
                })
            },
            required = listOf("changes"),
        ),
    )
    private val toolSleep = spec(
        "sleep_timer.propose",
        "生成睡眠定时提议（1..120 分钟）。需要用户确认后才启动。",
        objSchema(
            buildJsonObject { put("minutes", int("1 到 120 之间的分钟数")) },
            required = listOf("minutes"),
        ),
    )
    private val toolUndo = spec(
        "settings.undo_preview",
        "生成撤销最近一次助手设置改动的提议：只恢复仍保持助手新值的项目，用户后来改过的值不会被覆盖。",
        objSchema(buildJsonObject { put("receipt_id", str("最近一次回执 id，可为空")) }),
    )

    private val allSpecs: Map<String, HarnessToolSpec> = listOf(
        toolSelect, toolPing, toolRoutes, toolNavigate, toolTransport, toolSnapshot, toolErrors, toolSources,
        toolAudio, toolLyrics, toolLogs, toolLogcat, toolRecovery, toolLyricOffset, toolSearch, toolSimilar, toolLibrarySearch,
        toolDetails, toolCharts, toolQueue, toolFavorite, toolPlaylistAdd, toolStats, toolRecent, toolSearchTerms,
        toolBrowse, toolRawEvents, toolCatalog, toolCurrent, toolPropose, toolSleep, toolUndo,
    ).associateBy { it.name }

    /** 连接测试只给一个空工具，用来确认模型能否走完工具调用。 */
    fun pingSpec(): HarnessToolSpec = toolPing

    /** 按 Agent 下发最小工具表；“自动”路由阶段的 Harness 额外拥有 agent.select。 */
    fun toolsFor(agent: HarnessAgent, autoRouting: Boolean = false): List<HarnessToolSpec> = when (agent) {
        HarnessAgent.HARNESS -> listOfNotNull(
            if (autoRouting) toolSelect else null,
            toolPing, toolRoutes, toolNavigate, toolTransport, toolSnapshot,
            if (!autoRouting) toolLogs else null,
            if (!autoRouting) toolLogcat else null,
        )
        HarnessAgent.PLAYBACK_DOCTOR -> listOf(
            toolSnapshot, toolErrors, toolSources, toolAudio, toolLyrics, toolLogs, toolLogcat, toolRecovery, toolLyricOffset,
        )
        HarnessAgent.MUSIC_SCOUT -> listOf(
            toolSnapshot, toolSearch, toolSimilar, toolLibrarySearch, toolDetails, toolCharts,
            toolQueue, toolFavorite, toolPlaylistAdd,
        )
        HarnessAgent.LISTENING_ANALYST -> listOf(toolStats, toolRecent, toolSearchTerms, toolBrowse, toolRawEvents)
        HarnessAgent.SETTINGS_STEWARD -> listOf(toolCatalog, toolCurrent, toolPropose, toolSleep, toolUndo)
    }

    fun allowedFor(agent: HarnessAgent, autoRouting: Boolean, name: String): Boolean =
        toolsFor(agent, autoRouting).any { it.name == name } || name == "agent.select" && autoRouting && agent == HarnessAgent.HARNESS

    // ---------- 执行 ----------

    suspend fun execute(call: HarnessToolCall, agent: HarnessAgent, runtime: HarnessToolRuntime): HarnessToolResult {
        val host = runtime.host
        val args: JsonObject = runCatching { json.parseToJsonElement(call.arguments).jsonObject }.getOrElse {
            return fail(call, "INVALID_ARGUMENT", "工具参数不是合法的 JSON 对象", "参数解析失败")
        }
        val tool = allSpecs[call.name] ?: return fail(call, "NOT_SUPPORTED", "未注册的工具：${call.name}", "模型请求了未注册的工具")

        return when (call.name) {
            "harness.ping" -> success(call, buildJsonObject { put("pong", true) }, "工具通道正常", "ping")
            "app.routes" -> appRoutes(call, args)
            "app.navigate" -> appNavigate(call, args, runtime)
            "playback.transport" -> playbackTransport(call, args, runtime)
            "player.snapshot" -> playerSnapshot(call, runtime)
            "player.recent_errors" -> recentErrors(call, args, runtime)
            "sources.inspect" -> inspectSources(call, args, runtime)
            "audio.snapshot" -> audioSnapshot(call, runtime)
            "lyrics.snapshot" -> lyricsSnapshot(call, args, runtime)
            "logs.redacted" -> redactedLogs(call, args, runtime)
            "logs.logcat" -> logcatLogs(call, args, runtime)
            "playback.recovery.propose" -> recoveryProposal(call, args, runtime)
            "lyrics.offset.propose" -> lyricOffsetProposal(call, args, runtime)
            "music.search" -> musicSearch(call, args, runtime)
            "music.similar" -> musicSimilar(call, args, runtime)
            "library.search" -> librarySearch(call, args, runtime)
            "music.details" -> musicDetails(call, args, runtime)
            "charts.browse" -> chartsBrowse(call, args, runtime)
            "queue.preview" -> queuePreview(call, args, runtime)
            "library.favorite.propose" -> favoriteProposal(call, args, runtime)
            "library.playlist_add.propose" -> playlistAddProposal(call, args, runtime)
            "stats.summary" -> statsSummary(call, args, runtime)
            "history.recent" -> historyRecent(call, args, runtime)
            "history.search_terms" -> historySearchTerms(call, args, runtime)
            "browse.summary" -> browseSummary(call, args, runtime)
            "history.playback_events" -> rawPlaybackEvents(call, args, runtime)
            "settings.catalog" -> settingsCatalog(call, args, runtime)
            "settings.current" -> settingsCurrent(call, args, runtime)
            "settings.propose" -> settingsPropose(call, args, runtime)
            "sleep_timer.propose" -> sleepTimerProposal(call, args, runtime)
            "settings.undo_preview" -> settingsUndoPreview(call, args, runtime)
            else -> fail(call, "NOT_SUPPORTED", "当前 Agent 不能调用 ${tool.name}", "工具不可用")
        }
    }

    // ---------- 信封 ----------

    private fun envelope(call: HarnessToolCall, ok: Boolean, data: JsonElement?, error: String? = null, redactions: List<String> = emptyList(), truncated: Boolean = false): String {
        val obj = buildJsonObject {
            put("schema_version", 1)
            put("call_id", call.id)
            put("name", call.name)
            put("ok", ok)
            if (ok) put("data", data ?: JsonObject(emptyMap())) else put("data", kotlinx.serialization.json.JsonNull)
            if (!ok) put("error", buildJsonObject {
                put("code", error ?: "UPSTREAM_ERROR")
                put("retryable", false)
                put("user_message", data?.let { (it as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull } ?: error ?: "工具执行失败")
            })
            put("redactions", buildJsonArray { redactions.forEach { add(JsonPrimitive(it)) } })
            put("truncated", truncated)
        }
        val text = obj.toString()
        return if (text.length <= MAX_RESULT_CHARS) text else buildJsonObject {
            put("schema_version", 1); put("call_id", call.id); put("name", call.name); put("ok", ok)
            put("truncated", true)
            put("data", buildJsonObject { put("note", "结果过长，已截断；请缩小查询范围") })
        }.toString()
    }

    private fun success(call: HarnessToolCall, data: JsonElement, uiTitle: String = "", ui: String = "", uiPayload: String = "", truncated: Boolean = false): HarnessToolResult {
        val content = envelope(call, true, data, truncated = truncated)
        return HarnessToolResult(call.id, call.name, true, content, ui, uiTitle, uiPayload)
    }

    private fun fail(call: HarnessToolCall, code: String, message: String, uiTitle: String = ""): HarnessToolResult {
        val data = buildJsonObject { put("message", message) }
        return HarnessToolResult(call.id, call.name, false, envelope(call, false, data, error = code), "error", uiTitle, data.toString())
    }

    private suspend fun accessOk(runtime: HarnessToolRuntime, key: String, access: HarnessAccess, label: String): Boolean =
        runtime.ensureAccess(key, access, label)

    // ---------- 应用导航 ----------

    private fun appRoutes(call: HarnessToolCall, args: JsonObject): HarnessToolResult {
        val query = args["query"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val routes = listOf(
            Triple("settings", "设置首页", "外观、播放、音源、存储、关于"),
            Triple("settings/playback", "播放设置", "切歌过渡、输出、音量均衡"),
            Triple("settings/lyrics", "歌词设置", "歌词延迟、逐字、字体"),
            Triple("stats", "听歌统计", "听歌时长、Top 歌曲与歌手"),
            Triple("library", "我的", "音乐库与功能入口"),
            Triple("favorites", "喜欢的歌", "收藏列表"),
            Triple("history", "最近播放", "最近听过的歌"),
            Triple("downloads", "下载", "本机下载"),
            Triple("search", "搜索", "搜索歌曲、歌单、歌手"),
            Triple("charts", "榜单", "平台榜单"),
            Triple("playlists", "歌单", "推荐与我的歌单"),
            Triple("syncCenter", "同步与备份", "同步中心"),
        ).filter { query.isBlank() || it.second.contains(query, ignoreCase = true) || it.third.contains(query, ignoreCase = true) }
        val payload = buildJsonObject {
            put("routes", buildJsonArray {
                routes.forEach { (id, title, desc) ->
                    add(buildJsonObject { put("route_id", id); put("title", title); put("description", desc) })
                }
            })
        }
        return success(call, payload, "可打开的功能页", "routes", payload.toString())
    }

    private fun appNavigate(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val id = args["route_id"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val allowed = setOf("settings", "settings/playback", "settings/lyrics", "stats", "library", "favorites", "history", "downloads", "search", "charts", "playlists", "syncCenter", "localMusic", "cloudMusic")
        if (id !in allowed) return fail(call, "INVALID_ARGUMENT", "不允许的 route_id")
        runtime.navigate(id)
        return success(call, buildJsonObject { put("route_id", id); put("navigated", true) }, "正在打开", "route", buildJsonObject { put("route_id", id) }.toString())
    }

    // ---------- 播放 ----------

    private suspend fun playbackTransport(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val action = args["action"]?.jsonPrimitive?.contentOrNull.orEmpty().trim().lowercase()
        if (action !in setOf("play", "pause", "resume", "next", "previous", "shuffle", "repeat")) {
            return fail(call, "INVALID_ARGUMENT", "不支持的播放动作：$action")
        }
        if (!runtime.host.store.settings.value.permissions.playbackControl) {
            return fail(call, "PERMISSION_REQUIRED", "用户关闭了播放控制")
        }
        val mapped = when (action) { "resume" -> "play"; else -> action }
        runtime.host.actions.transport(mapped)
        kotlinx.coroutines.delay(250)
        val state = runtime.host.state
        val data = buildJsonObject {
            put("action", action)
            put("playing", state.playing)
            put("title", state.current?.title.orEmpty())
            put("artist", state.current?.displayArtist.orEmpty())
        }
        return success(call, data, "已${when (action) {
            "play", "resume" -> "开始播放"
            "pause" -> "暂停"
            "next" -> "切到下一首"
            "previous" -> "切到上一首"
            "shuffle" -> "切换随机播放"
            else -> "切换循环方式"
        }}", "playback", data.toString())
    }

    private suspend fun playerSnapshot(call: HarnessToolCall, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "playbackSnapshot", runtime.host.store.settings.value.permissions.playbackSnapshot, "读取当前播放状态")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许发送当前播放状态")
        val host = runtime.host
        val state = host.state
        val track = state.currentTrack
        val current = state.current
        val ref = runtime.registry.trackRefOfCurrent(track) ?: current?.let { runtime.registry.registerSong(it) }.orEmpty()
        val source = state.currentSource
        val rows = buildJsonArray {
            add(buildJsonObject { put("label", "当前歌曲"); put("value", current?.let { "${it.title} · ${it.displayArtist}" } ?: "未播放"); put("state", if (current != null) "ok" else "locked") })
            add(buildJsonObject { put("label", "播放状态"); put("value", when {
                state.current == null -> "没有歌曲"
                state.playing -> "正在播放"
                else -> "已暂停"
            }); put("state", "ok") })
            add(buildJsonObject { put("label", "当前来源"); put("value", source?.actualProviderName ?: current?.source ?: "未知"); put("state", "ok") })
            add(buildJsonObject { put("label", "播放进度"); put("value", "${host.positionMs() / 1000}s / ${state.duration / 1000}s"); put("state", "ok") })
            add(buildJsonObject { put("label", "队列"); put("value", "${state.queue.size} 首"); put("state", "ok") })
        }
        val data = buildJsonObject {
            put("track_ref", ref)
            put("title", current?.title.orEmpty())
            put("artist", current?.displayArtist.orEmpty())
            put("album", current?.album.orEmpty())
            put("source", source?.actualProviderName ?: current?.source.orEmpty())
            put("source_provider_id", source?.providerId ?: current?.source.orEmpty())
            put("playing", state.playing)
            put("has_song", current != null)
            put("position_ms", host.positionMs())
            put("duration_ms", state.duration)
            put("queue_size", state.queue.size)
            put("queue_revision", state.queueId)
            put("shuffle", state.shuffle)
            put("repeat", state.repeat.name)
            put("session_key", state.current?.key.orEmpty().take(24))
            put("playback_notice", state.playbackNotice)
        }
        val uiPayload = buildJsonObject {
            put("title", "当前播放现场")
            put("rows", rows)
        }
        return success(call, data, "当前播放现场", "evidence", uiPayload.toString())
    }

    private suspend fun recentErrors(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "diagnosticLogs", runtime.host.store.settings.value.permissions.diagnosticLogs, "读取近期播放错误记录")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许读取诊断记录")
        val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 10).coerceIn(1, 10)
        val state = runtime.host.state
        val entries = com.github.mytv.music.AppLog.snapshot()
            .filter { it.level == "E" || it.level == "W" || it.tag == "Player" || it.tag == "SourceResolver" || it.tag == "LxSources" }
            .takeLast(limit)
        val errors = buildJsonArray {
            entries.forEach { e ->
                add(buildJsonObject {
                    put("time", com.github.mytv.music.AppLog.timeOf(e))
                    put("level", e.level)
                    put("tag", e.tag)
                    put("message", e.message)
                })
            }
        }
        val rows = buildJsonArray {
            add(buildJsonObject { put("label", "错误条目"); put("value", "${entries.count { it.level == "E" }} 条"); put("state", if (entries.any { it.level == "E" }) "warn" else "ok") })
            add(buildJsonObject { put("label", "告警条目"); put("value", "${entries.count { it.level == "W" }} 条"); put("state", "ok") })
            if (state.playbackNotice.isNotBlank()) add(buildJsonObject { put("label", "播放提示"); put("value", state.playbackNotice); put("state", "warn") })
            if (entries.isEmpty()) add(buildJsonObject { put("label", "日志"); put("value", "本次进程没有相关错误记录"); put("state", "ok") })
        }
        val data = buildJsonObject {
            put("entries", errors)
            put("note", "只含本次进程的日志，不是完整的持久诊断")
            put("count", entries.size)
        }
        val uiPayload = buildJsonObject { put("title", "最近错误记录"); put("rows", rows) }
        return success(call, data, "最近错误记录", "evidence", uiPayload.toString())
    }

    private suspend fun inspectSources(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "playbackSnapshot", runtime.host.store.settings.value.permissions.playbackSnapshot, "查看当前歌曲的候选来源")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许查看来源信息")
        val ref = args["track_ref"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val track = ref.takeIf { it.isNotBlank() }?.let { runtime.registry.track(it) } ?: runtime.host.state.currentTrack
        if (track == null) return fail(call, "STALE_STATE", "当前没有可检查的歌曲")
        val sources = buildJsonArray {
            (track.sources + track.alternatives).distinctBy { it.providerId + it.song.key }.forEach { src ->
                add(buildJsonObject {
                    put("provider_id", src.providerId)
                    put("provider", src.actualProviderName)
                    put("quality", src.qualityLabel)
                    put("availability", src.availability.name)
                    put("preview", src.isPreview)
                })
            }
        }
        val rows = buildJsonArray {
            (track.sources + track.alternatives).distinctBy { it.providerId + it.song.key }.take(8).forEach { src ->
                add(buildJsonObject {
                    put("label", src.actualProviderName)
                    put("value", listOf(src.qualityLabel, src.availability.name).joinToString(" · "))
                    put("state", if (src.availability.name == "Playable" || src.availability.name == "Unknown") "ok" else "warn")
                })
            }
            if (track.sources.isEmpty() && track.alternatives.isEmpty()) {
                add(buildJsonObject { put("label", "候选来源"); put("value", "没有候选来源数据"); put("state", "warn") })
            }
        }
        val data = buildJsonObject {
            put("track_ref", ref.ifBlank { runtime.registry.trackRefOfCurrent(track).orEmpty() })
            put("title", track.title)
            put("sources", sources)
        }
        val uiPayload = buildJsonObject { put("title", "候选来源"); put("rows", rows) }
        return success(call, data, "候选来源", "evidence", uiPayload.toString())
    }

    private suspend fun audioSnapshot(call: HarnessToolCall, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "playbackSnapshot", runtime.host.store.settings.value.permissions.playbackSnapshot, "读取音频输出与音量状态")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许读取音频现场")
        val state = runtime.host.state
        val actual = state.actualAudio
        val data = buildJsonObject {
            put("player_volume", state.playerVolume)
            put("volume_normalization", state.volumeNormalization)
            put("audio_output_mode", state.audioOutputMode.name)
            put("exclusive_playback", state.exclusivePlayback)
            put("playback_speed", state.playbackSpeed.toDouble())
            put("playing", state.playing)
            put("codec", actual?.codec.orEmpty())
            put("bitrate_kbps", actual?.bitrateKbps ?: 0)
            put("sample_rate_hz", actual?.sampleRateHz ?: 0)
            put("decoded_audio", actual?.label ?: "尚未解码")
        }
        val rows = buildJsonArray {
            add(buildJsonObject { put("label", "播放器音量"); put("value", "${state.playerVolume}%"); put("state", "ok") })
            add(buildJsonObject { put("label", "实际解码"); put("value", actual?.label ?: "尚未解码"); put("state", if (actual == null) "warn" else "ok") })
            add(buildJsonObject { put("label", "输出方式"); put("value", state.audioOutputMode.name); put("state", "ok") })
            add(buildJsonObject { put("label", "音量均衡"); put("value", if (state.volumeNormalization) "开启" else "关闭"); put("state", "ok") })
            add(buildJsonObject { put("label", "独占播放"); put("value", if (state.exclusivePlayback) "开启" else "关闭"); put("state", "ok") })
        }
        val uiPayload = buildJsonObject { put("title", "音频现场"); put("rows", rows) }
        return success(call, data, "音频现场", "evidence", uiPayload.toString())
    }

    private suspend fun lyricsSnapshot(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val state = runtime.host.state
        val song = state.current
        if (song == null) return fail(call, "STALE_STATE", "当前没有正在播放的歌曲")
        val memory = runCatching { runtime.host.vm.lyricMemory(song.key) }.getOrNull()
        val data = buildJsonObject {
            put("song_key_present", song.key.isNotBlank())
            put("title", song.title)
            put("lyrics_key_matches", state.lyricsKey == song.key)
            put("has_lyrics", state.lyrics.isNotBlank())
            put("offset_ms", memory?.offsetMs ?: 0L)
            put("lyrics_mode", memory?.mode.orEmpty())
        }
        val rows = buildJsonArray {
            add(buildJsonObject { put("label", "歌词"); put("value", if (state.lyrics.isNotBlank()) "已有歌词" else "歌词还没加载"); put("state", if (state.lyrics.isNotBlank()) "ok" else "warn") })
            add(buildJsonObject { put("label", "歌词对应"); put("value", if (state.lyricsKey == song.key) "与当前歌曲一致" else "可能还是上一首"); put("state", if (state.lyricsKey == song.key) "ok" else "warn") })
            add(buildJsonObject { put("label", "偏移量"); put("value", "${memory?.offsetMs ?: 0L} ms"); put("state", "ok") })
        }
        val uiPayload = buildJsonObject { put("title", "歌词对轨"); put("rows", rows) }
        return success(call, data, "歌词对轨", "evidence", uiPayload.toString())
    }

    private fun parseLogFilter(args: JsonObject, maxLimit: Int, allowVerbose: Boolean): HarnessLogFilter? {
        val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 40).coerceIn(1, maxLimit)
        val level = args["level"]?.jsonPrimitive?.contentOrNull?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        val allowedLevels = if (allowVerbose) setOf("V", "D", "I", "W", "E", "F") else setOf("D", "I", "W", "E")
        if (level != null && level !in allowedLevels) return null
        val tag = args["tag"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        if (tag != null && tag.length > 64) return null
        val contains = args["contains"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        if (contains != null && contains.length > 160) return null
        val withinMinutes = args["within_minutes"]?.jsonPrimitive?.intOrNull
        if (withinMinutes != null && withinMinutes !in 1..1440) return null
        val includeHeader = args["include_header"]?.jsonPrimitive?.booleanOrNull ?: true
        return HarnessLogFilter(limit, level, tag, contains, withinMinutes, includeHeader)
    }

    private fun logEntriesJson(entries: List<HarnessLogEntry>): Pair<JsonArray, Boolean> {
        val output = mutableListOf<JsonElement>()
        var usedChars = 0
        var truncated = false
        for (entry in entries) {
            val message = entry.message.take(1_200)
            val item = buildJsonObject {
                put("time", entry.time)
                put("timestamp_ms", entry.timestampMs)
                put("level", entry.level)
                put("tag", entry.tag)
                put("message", message)
                if (entry.message.length > message.length) put("message_truncated", true)
                entry.pid?.let { put("pid", it) }
                entry.tid?.let { put("tid", it) }
            }
            val size = item.toString().length
            if (usedChars + size > LOG_RESULT_BUDGET) {
                truncated = true
                break
            }
            output += item
            usedChars += size
        }
        return JsonArray(output) to truncated
    }

    private fun logFilterSummary(filter: HarnessLogFilter): String = listOfNotNull(
        filter.level?.let { "级别 $it" },
        filter.tag?.let { "tag $it" },
        filter.contains?.let { "关键词 $it" },
        filter.withinMinutes?.let { "最近 ${it} 分钟" },
    ).joinToString(" · ").ifBlank { "不限筛选" }

    private fun logHeader(): String = AppLog.header.let { if (it.isBlank()) "" else CrashReportText.sanitize(it) }

    private suspend fun redactedLogs(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val filter = parseLogFilter(args, maxLimit = 100, allowVerbose = false)
            ?: return fail(call, "INVALID_ARGUMENT", "日志筛选参数不合法")
        val allowed = accessOk(runtime, "diagnosticLogs", runtime.host.store.settings.value.permissions.diagnosticLogs, "读取应用内诊断日志")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许发送诊断日志")
        val allEntries = HarnessLogs.appEntries(filter)
        val (entries, budgetTruncated) = logEntriesJson(allEntries)
        val header = logHeader()
        val data = buildJsonObject {
            put("source", "app")
            put("scope", "current_process")
            put("entries", entries)
            put("count", entries.size)
            put("truncated", budgetTruncated)
            put("note", "应用内日志只保留本次进程最近 800 条；已脱敏")
            if (filter.includeHeader && header.isNotBlank()) put("header", header)
        }
        val uiPayload = buildJsonObject {
            put("title", "应用日志")
            put("rows", buildJsonArray {
                add(buildJsonObject { put("label", "已读取日志"); put("value", "${entries.size} 条 · 已脱敏"); put("state", "ok") })
                add(buildJsonObject { put("label", "范围"); put("value", "本次进程"); put("state", "ok") })
                add(buildJsonObject { put("label", "筛选"); put("value", logFilterSummary(filter)); put("state", "ok") })
                if (budgetTruncated) add(buildJsonObject { put("label", "结果"); put("value", "已截断"); put("state", "warn") })
            })
        }
        return success(call, data, "应用日志", "evidence", uiPayload.toString(), truncated = budgetTruncated)
    }

    private suspend fun logcatLogs(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val filter = parseLogFilter(args, maxLimit = 200, allowVerbose = true)
            ?: return fail(call, "INVALID_ARGUMENT", "logcat 筛选参数不合法")
        val allowed = accessOk(runtime, "diagnosticLogs", runtime.host.store.settings.value.permissions.diagnosticLogs, "读取本应用进程 logcat")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许发送 logcat")
        val result = HarnessLogcatReader.read(filter)
        if (result.error != null) return fail(call, "LOG_CAT_UNAVAILABLE", result.error, "logcat 不可用")
        val (entries, budgetTruncated) = logEntriesJson(result.entries)
        val truncated = result.truncated || budgetTruncated
        val header = logHeader()
        val data = buildJsonObject {
            put("source", "logcat")
            put("scope", "own_process")
            put("entries", entries)
            put("count", entries.size)
            put("truncated", truncated)
            put("note", "Android 普通应用只能读取自身进程的 logcat；不是系统或其他应用日志")
            if (filter.includeHeader && header.isNotBlank()) put("header", header)
        }
        val uiPayload = buildJsonObject {
            put("title", "本应用 logcat")
            put("rows", buildJsonArray {
                add(buildJsonObject { put("label", "已读取日志"); put("value", "${entries.size} 条 · 已脱敏"); put("state", "ok") })
                add(buildJsonObject { put("label", "范围"); put("value", "本应用进程"); put("state", "ok") })
                add(buildJsonObject { put("label", "筛选"); put("value", logFilterSummary(filter)); put("state", "ok") })
                if (truncated) add(buildJsonObject { put("label", "结果"); put("value", "已截断"); put("state", "warn") })
            })
        }
        return success(call, data, "本应用 logcat", "evidence", uiPayload.toString(), truncated = truncated)
    }

    private suspend fun recoveryProposal(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        if (!runtime.host.store.settings.value.permissions.playbackControl) return fail(call, "PERMISSION_REQUIRED", "用户关闭了播放控制")
        val action = args["action"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (action !in setOf("retry", "cut_source")) return fail(call, "INVALID_ARGUMENT", "不支持的恢复动作")
        val sourceRef = args["source_ref"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val ref = args["track_ref"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val state = runtime.host.state
        val track = ref.takeIf { it.isNotBlank() }?.let { runtime.registry.track(it) } ?: state.currentTrack
        val song = runtime.registry.songFor(track) ?: state.current
        if (song == null) return fail(call, "STALE_STATE", "当前没有可恢复的歌曲")
        if (action == "cut_source" && sourceRef.isBlank()) return fail(call, "INVALID_ARGUMENT", "cut_source 需要提供 source_ref")
        val title = if (action == "retry") "重试当前来源" else "切换到 $sourceRef 并重试"
        val proposal = HarnessProposal(
            id = "p_" + UUID.randomUUID().toString().take(10),
            kind = "PLAYBACK_RECOVERY",
            title = title,
            summary = "只影响这一次播放，不改长期换源设置",
            items = listOf(HarnessProposalItem(
                title = song.title,
                oldDisplay = state.currentSource?.actualProviderName ?: state.current?.source.orEmpty(),
                newDisplay = if (action == "retry") "原来源重试" else sourceRef,
                trackRef = ref,
                newRaw = action,
                trackTitle = song.key,
                trackArtist = sourceRef,
            )),
            stateVersion = state.queueId.toLong(),
        )
        runtime.addProposal(proposal)
        return success(call, buildJsonObject { put("proposal_id", proposal.id); put("requires_confirmation", true) }, "播放恢复提议", "proposal", proposal.id)
    }

    private suspend fun lyricOffsetProposal(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val offset = args["offset_ms"]?.jsonPrimitive?.intOrNull ?: return fail(call, "INVALID_ARGUMENT", "需要整数 offset_ms")
        if (offset !in -3000..3000) return fail(call, "INVALID_ARGUMENT", "offset 超出范围（-3000..3000）")
        val state = runtime.host.state
        val song = state.current ?: return fail(call, "STALE_STATE", "当前没有歌曲")
        val current = runCatching { runtime.host.vm.lyricMemory(song.key) }.getOrNull()?.offsetMs ?: 0L
        val proposal = HarnessProposal(
            id = "p_" + UUID.randomUUID().toString().take(10),
            kind = "LYRICS_OFFSET",
            title = "调整歌词延迟",
            summary = "只调整当前歌曲的歌词偏移",
            items = listOf(HarnessProposalItem(
                title = song.title,
                oldDisplay = "$current ms",
                newDisplay = "$offset ms",
                oldRaw = current.toString(),
                newRaw = offset.toString(),
                trackTitle = song.key,
            )),
            stateVersion = state.queueId.toLong(),
        )
        runtime.addProposal(proposal)
        return success(call, buildJsonObject { put("proposal_id", proposal.id); put("requires_confirmation", true) }, "歌词偏移提议", "proposal", proposal.id)
    }

    // ---------- 音乐 ----------

    private fun trackJson(ref: String, track: CanonicalTrack): JsonObject = buildJsonObject {
        put("track_ref", ref)
        put("title", track.title)
        put("artist", track.artistLabel)
        put("album", track.album)
        put("duration_sec", track.durationSec)
        put("source", track.primarySource?.actualProviderName.orEmpty())
        put("cover", track.cover)
    }

    private suspend fun musicSearch(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val queries = buildList {
            args["queries"]?.let { el -> runCatching { el.jsonArray }.getOrNull()?.forEach { (it as? JsonPrimitive)?.contentOrNull?.takeIf { s -> s.isNotBlank() }?.let { add(it.trim()) } } }
            args["query"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }?.let { add(it.trim()) }
        }.distinct().take(4)
        if (queries.isEmpty()) return fail(call, "INVALID_ARGUMENT", "至少需要一个搜索词")
        if (queries.any { it.length > 80 }) return fail(call, "INVALID_ARGUMENT", "搜索词过长")
        val grouped = LinkedHashMap<String, CanonicalTrack>()
        val notes = mutableListOf<JsonObject>()
        queries.forEach { q ->
            val result = runCatching { runtime.host.vm.searchForKaraoke(q) }.getOrElse { emptyList() }
            notes += buildJsonObject { put("query", q); put("count", result.size) }
            result.forEach { track -> grouped.putIfAbsent(track.id, track) }
        }
        val queryNotes = JsonArray(notes)
        val list = grouped.values.take(40)
        val tracks = buildJsonArray {
            list.forEach { t ->
                val ref = runtime.registry.register(t)
                add(trackJson(ref, t))
            }
        }
        val data = buildJsonObject {
            put("tracks", tracks)
            put("queries", queryNotes)
            put("total", list.size)
            put("method", "AGGREGATE_SEARCH")
        }
        val ui = buildJsonObject {
            put("title", "找到的歌曲")
            put("tracks", tracks)
            put("note", if (list.isEmpty()) "没有找到结果，可以换个描述再试" else "点加号先进入队列预览，不会自动播放")
        }
        return success(call, data, "找到的歌曲", "tracks", ui.toString())
    }

    private suspend fun musicSimilar(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val ref = args["track_ref"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val seed = ref.takeIf { it.isNotBlank() }?.let { runtime.registry.track(it) }
            ?: runtime.host.state.currentTrack
            ?: runtime.host.state.current?.let { song ->
                val r = runtime.registry.registerSong(song)
                runtime.registry.track(r)
            }
        if (seed == null) return fail(call, "STALE_STATE", "当前没有可作为种子歌曲的内容")
        val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 10).coerceIn(1, 20)
        val query = listOf(seed.title, seed.artistLabel).joinToString(" ").trim()
        val result = runCatching { runtime.host.vm.searchForKaraoke(query) }.getOrElse { emptyList() }
        val filtered = result.filterNot { it.id == seed.id }.take(limit)
        val tracks = buildJsonArray {
            filtered.forEach { t -> add(trackJson(runtime.registry.register(t), t)) }
        }
        val data = buildJsonObject {
            put("seed", seed.title)
            put("method", "KEYWORD_EXPANSION")
            put("note", "这是基于歌曲与歌手的关键词扩展，不是平台的官方相似推荐")
            put("tracks", tracks)
        }
        val ui = buildJsonObject { put("title", "相似候选"); put("tracks", tracks); put("note", "按关键词扩展整理，点加号可预览加入队列") }
        return success(call, data, "相似候选", "tracks", ui.toString())
    }

    private suspend fun librarySearch(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val query = args["query"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (query.isBlank()) return fail(call, "INVALID_ARGUMENT", "需要搜索词")
        val hits = runCatching { runtime.host.vm.searchMineForAccompaniment(query) }.getOrElse { emptyList() }.take(20)
        val tracks = buildJsonArray {
            hits.forEach { hit ->
                val ref = runtime.registry.registerSong(hit.song)
                add(buildJsonObject {
                    put("track_ref", ref)
                    put("title", hit.song.title)
                    put("artist", hit.song.displayArtist)
                    put("album", hit.song.album)
                    put("source", hit.song.source)
                    put("in_lists", buildJsonArray { hit.lists.forEach { add(JsonPrimitive(it)) } })
                })
            }
        }
        val data = buildJsonObject { put("query", query); put("tracks", tracks); put("count", hits.size) }
        val ui = buildJsonObject { put("title", "从我的歌单里找到"); put("tracks", tracks) }
        return success(call, data, "我的歌单", "tracks", ui.toString())
    }

    private fun musicDetails(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val entityRef = args["entity_ref"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        if (entityRef.isNotBlank()) {
            val col = runtime.registry.collection(entityRef) ?: return fail(call, "STALE_STATE", "这个集合引用已失效，请重新从集合页呼出")
            val page = (args["page"]?.jsonPrimitive?.intOrNull ?: 1).coerceAtLeast(1)
            val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 20).coerceIn(1, 50)
            val start = (page - 1) * limit
            val slice = col.songs.drop(start).take(limit)
            val tracks = buildJsonArray {
                slice.forEach { song -> add(trackJson(runtime.registry.registerSong(song), CanonicalTrack(
                    id = song.key, title = song.title, artists = listOf(song.displayArtist),
                    album = song.album, durationSec = song.duration, version = VersionKind.Unknown,
                    cover = song.cover, sources = listOf(TrackSource(song.source, song.source, song)),
                ))) }
            }
            val data = buildJsonObject {
                put("entity_ref", entityRef)
                put("title", col.title)
                put("kind", col.kind)
                put("source", col.source)
                put("total", col.songs.size)
                put("page", page)
                put("limit", limit)
                put("has_more", start + slice.size < col.songs.size)
                put("tracks", tracks)
            }
            val ui = buildJsonObject { put("title", "${col.title} · ${col.kind}"); put("tracks", tracks) }
            return success(call, data, col.title, "tracks", ui.toString())
        }
        val ref = args["track_ref"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val track = ref.takeIf { it.isNotBlank() }?.let { runtime.registry.track(it) } ?: runtime.host.state.currentTrack
        if (track == null) return fail(call, "INVALID_ARGUMENT", "需要有效的 track_ref 或 entity_ref")
        val data = buildJsonObject {
            put("title", track.title)
            put("artist", track.artistLabel)
            put("album", track.album)
            put("duration_sec", track.durationSec)
            put("sources", buildJsonArray { track.sources.forEach { s -> add(buildJsonObject { put("provider", s.actualProviderName); put("quality", s.qualityLabel) }) } })
        }
        return success(call, data, "歌曲详情", "evidence", buildJsonObject {
            put("title", "歌曲详情")
            put("rows", buildJsonArray {
                add(buildJsonObject { put("label", "歌手"); put("value", track.artistLabel); put("state", "ok") })
                add(buildJsonObject { put("label", "专辑"); put("value", track.album.ifBlank { "未知" }); put("state", "ok") })
                add(buildJsonObject { put("label", "来源"); put("value", "${track.sources.size} 个"); put("state", "ok") })
            })
        }.toString())
    }

    private suspend fun chartsBrowse(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val charts = runCatching { runtime.host.vm.chartsState.value }.getOrNull()
        val names = buildJsonArray {
            val list = charts?.charts?.take(20) ?: emptyList()
            list.forEach { c ->
                add(buildJsonObject { put("chart_ref", c.id); put("name", c.name); put("source", c.source) })
            }
        }
        if (names.isEmpty()) {
            return fail(call, "UPSTREAM_ERROR", "榜单还没有加载，可以先打开榜单页再试")
        }
        val data = buildJsonObject { put("charts", names); put("note", "可以用 app.navigate 的 charts 打开榜单页") }
        return success(call, data, "可用榜单", "routes", data.toString())
    }

    private suspend fun queuePreview(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        if (!runtime.host.store.settings.value.permissions.queuePreview) return fail(call, "PERMISSION_REQUIRED", "用户关闭了队列预览")
        val refs = args["track_refs"]?.let { runCatching { it.jsonArray }.getOrNull() }
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty().distinct()
        if (refs.isEmpty()) return fail(call, "INVALID_ARGUMENT", "track_refs 不能为空")
        if (refs.size > 50) return fail(call, "INVALID_ARGUMENT", "一次最多 50 首")
        val unknown = refs.firstOrNull { runtime.registry.track(it) == null }
        if (unknown != null) return fail(call, "INVALID_ARGUMENT", "未知的 track_ref：$unknown")
        val mode = args["insert_mode"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty().ifBlank { "append" }
        if (mode !in setOf("append", "next")) return fail(call, "INVALID_ARGUMENT", "不支持的 insert_mode")
        val items = refs.map { ref ->
            val t = runtime.registry.track(ref)!!
            HarnessProposalItem(
                title = t.title,
                oldDisplay = t.artistLabel,
                newDisplay = if (mode == "next") "下一首" else "队尾",
                trackRef = ref,
                trackTitle = t.title,
                trackArtist = t.artistLabel,
                newRaw = mode,
            )
        }
        val proposal = HarnessProposal(
            id = "p_" + UUID.randomUUID().toString().take(10),
            kind = "QUEUE_PREVIEW",
            title = "预览加入队列（${items.size} 首）",
            summary = "确认前不会改动当前队列，也不会自动播放",
            items = items,
            stateVersion = runtime.host.state.queueId.toLong(),
        )
        runtime.addProposal(proposal)
        return success(call, buildJsonObject {
            put("proposal_id", proposal.id)
            put("requires_confirmation", true)
            put("tracks", buildJsonArray { items.forEach { add(buildJsonObject { put("track_ref", it.trackRef); put("title", it.trackTitle); put("artist", it.trackArtist) }) } })
        }, "队列预览", "proposal", proposal.id)
    }

    private suspend fun favoriteProposal(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val ref = args["track_ref"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val track = runtime.registry.track(ref) ?: return fail(call, "INVALID_ARGUMENT", "未知的 track_ref")
        val song = runtime.registry.songFor(track) ?: return fail(call, "INVALID_ARGUMENT", "歌曲缺少可播放来源")
        val isFav = runCatching { runtime.host.vm.favorites.value.any { it.key == song.key } }.getOrDefault(false)
        val proposal = HarnessProposal(
            id = "p_" + UUID.randomUUID().toString().take(10),
            kind = "FAVORITE",
            title = if (isFav) "取消收藏" else "加入收藏",
            summary = "确认后调用应用原有的收藏动作",
            items = listOf(HarnessProposalItem(
                title = song.title,
                oldDisplay = if (isFav) "已收藏" else "未收藏",
                newDisplay = if (isFav) "未收藏" else "已收藏",
                oldRaw = song.key,
                newRaw = if (isFav) "remove" else "add",
                trackRef = ref,
                trackTitle = song.title,
                trackArtist = song.displayArtist,
            )),
        )
        runtime.addProposal(proposal)
        return success(call, buildJsonObject { put("proposal_id", proposal.id); put("requires_confirmation", true) }, "收藏提议", "proposal", proposal.id)
    }

    private suspend fun playlistAddProposal(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val playlistId = args["playlist_ref"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
        val refs = args["track_refs"]?.let { runCatching { it.jsonArray }.getOrNull() }
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty().distinct()
        if (playlistId.isBlank()) return fail(call, "INVALID_ARGUMENT", "需要 playlist_ref")
        if (refs.isEmpty() || refs.size > 50) return fail(call, "INVALID_ARGUMENT", "track_refs 需要 1 到 50 首")
        val playlist = runCatching { runtime.host.vm.localPlaylists.value }.getOrDefault(emptyList()).firstOrNull { it.id == playlistId }
            ?: return fail(call, "INVALID_ARGUMENT", "找不到这个本地歌单")
        if (playlist.bound) {
            // 绑定平台歌单只允许在原有平台写入能力范围内添加；保守起见本地要求用户自己确认后由原页面处理
        }
        val items = refs.mapNotNull { ref ->
            val t = runtime.registry.track(ref) ?: return@mapNotNull null
            HarnessProposalItem(
                title = t.title,
                oldDisplay = playlist.name,
                newDisplay = "加入",
                trackRef = ref,
                trackTitle = t.title,
                trackArtist = t.artistLabel,
                newRaw = playlist.id,
            )
        }
        if (items.isEmpty()) return fail(call, "INVALID_ARGUMENT", "没有可加入的歌曲")
        val proposal = HarnessProposal(
            id = "p_" + UUID.randomUUID().toString().take(10),
            kind = "PLAYLIST_ADD",
            title = "加入歌单「${playlist.name}」",
            summary = "确认后逐首添加并显示回执",
            items = items,
            payload = playlist.id,
        )
        runtime.addProposal(proposal)
        return success(call, buildJsonObject { put("proposal_id", proposal.id); put("requires_confirmation", true) }, "加入歌单", "proposal", proposal.id)
    }

    // ---------- 听歌分析 ----------

    private suspend fun statsSummary(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "statsSummary", runtime.host.store.settings.value.permissions.statsSummary, "发送听歌统计汇总")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许发送听歌统计汇总")
        val periodName = args["period"]?.jsonPrimitive?.contentOrNull?.trim()?.lowercase().orEmpty().ifBlank { "week" }
        val period = when (periodName) {
            "today" -> com.github.mytv.music.data.stats.StatsPeriod.Today
            "week" -> com.github.mytv.music.data.stats.StatsPeriod.Week
            "month" -> com.github.mytv.music.data.stats.StatsPeriod.Month
            "year" -> com.github.mytv.music.data.stats.StatsPeriod.Year
            "all" -> com.github.mytv.music.data.stats.StatsPeriod.All
            else -> return fail(call, "INVALID_ARGUMENT", "不支持的 period：$periodName")
        }
        val stats = withContext(Dispatchers.IO) {
            runCatching {
                com.github.mytv.music.data.stats.ListeningStatsRepository.load(runtime.host.app.database.playStats(), period)
            }.getOrNull()
        } ?: return fail(call, "UPSTREAM_ERROR", "读取听歌统计失败")
        if (!stats.hasData) {
            val data = buildJsonObject { put("has_data", false); put("period", period.name); put("note", "这个区间还没有听歌记录") }
            val ui = buildJsonObject { put("kind", "empty"); put("title", "听歌统计"); put("note", "这个区间还没有听歌记录") }
            return success(call, data, "听歌统计", "stats", ui.toString())
        }
        val days = buildJsonArray {
            stats.days.forEach { d ->
                add(buildJsonObject {
                    put("date", d.date.toString())
                    put("weekday", d.date.dayOfWeek.value)
                    put("played_ms", d.playedMs)
                    put("plays", d.plays)
                })
            }
        }
        val topArtists = buildJsonArray {
            stats.topArtists.take(10).forEach { a ->
                add(buildJsonObject { put("name", a.name); put("played_ms", a.playedMs); put("plays", a.plays) })
            }
        }
        val topTracks = buildJsonArray {
            stats.tracks.sortedByDescending { it.playedMs }.take(10).forEach { t ->
                add(buildJsonObject { put("title", t.title); put("artist", t.artist); put("played_ms", t.playedMs); put("plays", t.plays) })
            }
        }
        val data = buildJsonObject {
            put("has_data", true)
            put("period", period.name)
            put("total_ms", stats.totalMs)
            put("plays", stats.plays)
            put("songs", stats.songs)
            put("artists", stats.artists)
            put("active_days", stats.activeDays)
            put("first_time_tracks", stats.firstTimeTracks)
            put("longest_streak_days", stats.longestStreakDays)
            put("days", days)
            put("hours", buildJsonArray { stats.hours.forEach { add(JsonPrimitive(it)) } })
            put("top_artists", topArtists)
            put("top_tracks", topTracks)
        }
        val ui = buildJsonObject {
            put("kind", "stats")
            put("period", stats.range.label)
            put("total_ms", stats.totalMs)
            put("plays", stats.plays)
            put("songs", stats.songs)
            put("active_days", stats.activeDays)
            put("days", days)
            put("top_artists", topArtists)
        }
        return success(call, data, "听歌统计", "stats", ui.toString())
    }

    private suspend fun historyRecent(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "recentHistory", runtime.host.store.settings.value.permissions.recentHistory, "发送最近播放列表")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许发送最近播放")
        val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 20).coerceIn(1, 50)
        val list = runtime.host.vm.history.value.take(limit).mapNotNull { rec ->
            runCatching { rec to rec.song() }.getOrNull()
        }
        val data = buildJsonObject {
            put("note", "一首歌一行，只保留最后播放时间；不是完整播放流水")
            put("entries", buildJsonArray {
                list.forEach { (rec, song) ->
                    add(buildJsonObject {
                        put("title", song.title)
                        put("artist", song.displayArtist)
                        put("source", song.source)
                        put("last_played_at", rec.updatedAt)
                    })
                }
            })
        }
        val ui = buildJsonObject {
            put("title", "最近播放")
            put("rows", buildJsonArray {
                list.take(6).forEach { (_, song) ->
                    add(buildJsonObject { put("label", song.title); put("value", song.displayArtist); put("state", "ok") })
                }
                if (list.isEmpty()) add(buildJsonObject { put("label", "最近播放"); put("value", "还没有记录"); put("state", "locked") })
            })
        }
        return success(call, data, "最近播放", "evidence", ui.toString())
    }

    private suspend fun historySearchTerms(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "searchTerms", runtime.host.store.settings.value.permissions.searchTerms, "发送最近搜索词")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许发送搜索词")
        val limit = (args["limit"]?.jsonPrimitive?.intOrNull ?: 20).coerceIn(1, 20)
        val terms = runtime.host.state.searchHistory.take(limit)
        val data = buildJsonObject {
            put("note", "最多 20 个，没有时间戳，不能用来生成时间趋势")
            put("terms", buildJsonArray { terms.forEach { add(JsonPrimitive(it)) } })
        }
        return success(call, data, "最近搜索词", "evidence", buildJsonObject {
            put("title", "最近搜索词")
            put("rows", buildJsonArray {
                if (terms.isEmpty()) add(buildJsonObject { put("label", "搜索词"); put("value", "还没有记录"); put("state", "locked") })
                terms.take(8).forEach { term -> add(buildJsonObject { put("label", term); put("value", "无时间"); put("state", "ok") }) }
            })
        }.toString())
    }

    private suspend fun browseSummary(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val permissions = runtime.host.store.settings.value.permissions
        if (!permissions.browseRecordEnabled) {
            return fail(call, "NOT_SUPPORTED", "浏览记录还没有开启：需要用户在权限设置里显式开启")
        }
        val allowed = accessOk(runtime, "browseSummary", permissions.browseSummary, "发送浏览记录汇总")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许发送浏览记录汇总")
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val start = runCatching { LocalDate.parse(args["start_date"]?.jsonPrimitive?.contentOrNull.orEmpty()) }.getOrDefault(today.minusDays(6))
        val end = runCatching { LocalDate.parse(args["end_date"]?.jsonPrimitive?.contentOrNull.orEmpty()) }.getOrDefault(today)
        val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val events = runtime.host.store.browseEvents(from, to)
        val byPage = events.groupingBy { it.page }.eachCount().entries.sortedByDescending { it.value }.take(20)
        val data = buildJsonObject {
            put("start_date", start.toString())
            put("end_date", end.toString())
            put("total", events.size)
            put("pages", buildJsonArray {
                byPage.forEach { (page, count) -> add(buildJsonObject { put("page", page); put("count", count) }) }
            })
        }
        return success(call, data, "浏览汇总", "evidence", buildJsonObject {
            put("title", "浏览记录汇总")
            put("rows", buildJsonArray {
                if (events.isEmpty()) add(buildJsonObject { put("label", "浏览记录"); put("value", "这段时间没有记录"); put("state", "locked") })
                byPage.take(6).forEach { (page, count) -> add(buildJsonObject { put("label", page); put("value", "$count 次"); put("state", "ok") }) }
            })
        }.toString())
    }

    private suspend fun rawPlaybackEvents(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "rawPlayback", runtime.host.store.settings.value.permissions.rawPlayback, "发送指定区间的原始播放事件")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许发送原始播放事件")
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val start = runCatching { LocalDate.parse(args["start_date"]?.jsonPrimitive?.contentOrNull.orEmpty()) }.getOrDefault(today.minusDays(6))
        val end = runCatching { LocalDate.parse(args["end_date"]?.jsonPrimitive?.contentOrNull.orEmpty()) }.getOrDefault(today)
        if (end.isBefore(start) || start.plusDays(366).isBefore(end)) return fail(call, "INVALID_ARGUMENT", "时间范围不合法（最长 366 天）")
        val from = start.atStartOfDay(zone).toInstant().toEpochMilli()
        val to = end.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val dao = runtime.host.app.database.playStats()
        val events = withContext(Dispatchers.IO) { runCatching { dao.events(from, to) }.getOrElse { emptyList() } }
        val truncated = events.size > 200
        val list = events.take(200)
        val data = buildJsonObject {
            put("truncated", truncated)
            put("count", list.size)
            put("total", events.size)
            put("events", buildJsonArray {
                list.forEach { e ->
                    add(buildJsonObject {
                        put("started_at", e.startedAt)
                        put("track_key", e.trackKey)
                        put("played_ms", e.playedMs)
                        put("completed", e.completed)
                    })
                }
            })
        }
        return success(call, data, "原始播放事件", "evidence", buildJsonObject {
            put("title", "原始播放事件")
            put("rows", buildJsonArray {
                add(buildJsonObject { put("label", "区间内记录"); put("value", "${events.size} 条${if (truncated) "（仅发送前 200 条）" else ""}"); put("state", "ok") })
            })
        }.toString())
    }

    // ---------- 设置 ----------

    private suspend fun settingsCatalog(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "settingsValues", runtime.host.store.settings.value.permissions.settingsValues, "发送可见设置项列表")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许读取设置项")
        val query = args["query"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        val snapshot = runtime.snapshotSettings()
        val sections = snapshot["sections"] as? JsonArray
        val filtered = if (query.isBlank() || sections == null) snapshot else filterSettingsSnapshot(sections, query)
        val count = countSettingItems(filtered)
        return success(call, buildJsonObject { put("catalog", filtered); put("item_count", count) }, "设置目录", "settings", filtered.toString())
    }

    private suspend fun settingsCurrent(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "settingsValues", runtime.host.store.settings.value.permissions.settingsValues, "读取设置当前值")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许读取设置当前值")
        val ids = args["ids"]?.let { runCatching { it.jsonArray }.getOrNull() }
            ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty().distinct().take(60)
        val values = runtime.currentSettingValues(ids)
        val data = buildJsonObject {
            put("items", buildJsonArray {
                values.forEach { (id, info) ->
                    add(buildJsonObject { put("id", id); put("title", info.title); put("value", info.display); put("raw", info.raw) })
                }
            })
        }
        return success(call, data, "设置当前值", "settings", data.toString())
    }

    private suspend fun settingsPropose(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val allowed = accessOk(runtime, "settingsValues", runtime.host.store.settings.value.permissions.settingsValues, "读取要修改的设置当前值")
        if (!allowed) return fail(call, "PERMISSION_REQUIRED", "用户没有允许读取设置当前值")
        val changes = args["changes"]?.let { runCatching { it.jsonArray }.getOrNull() }
            ?.mapNotNull { (it as? JsonObject) } ?: emptyList()
        if (changes.isEmpty()) return fail(call, "INVALID_ARGUMENT", "changes 不能为空")
        if (changes.size > 12) return fail(call, "INVALID_ARGUMENT", "一次最多提议 12 项改动")
        if (changes.any { it["id"] == null || it["value"] == null }) return fail(call, "INVALID_ARGUMENT", "每一项都需要 id 和 value")
        val items = mutableListOf<HarnessProposalItem>()
        val errors = mutableListOf<String>()
        changes.forEach { change ->
            val id = change["id"]!!.jsonPrimitive.contentOrNull.orEmpty()
            val raw = change["value"]!!
            val v = runtime.validateSetting(id, raw)
            if (!v.ok) {
                errors += "${id.ifBlank { "?" }}：${v.error}"
            } else {
                items += HarnessProposalItem(
                    settingId = id,
                    title = v.title,
                    oldDisplay = v.oldDisplay,
                    newDisplay = v.newDisplay,
                    oldRaw = v.oldRaw,
                    newRaw = v.newRaw,
                )
            }
        }
        if (errors.isNotEmpty()) {
            return fail(call, "INVALID_ARGUMENT", "部分设置无法提议：" + errors.joinToString("；"))
        }
        val proposal = HarnessProposal(
            id = "p_" + UUID.randomUUID().toString().take(10),
            kind = "SETTINGS",
            title = "应用这 ${items.size} 项设置改动？",
            summary = "完成后可以撤销本次助手改动",
            items = items,
            stateVersion = Runtime.getRuntime().freeMemory(),
        )
        runtime.addProposal(proposal)
        return success(call, buildJsonObject {
            put("proposal_id", proposal.id)
            put("requires_confirmation", true)
            put("changes", buildJsonArray {
                items.forEach { item ->
                    add(buildJsonObject {
                        put("id", item.settingId); put("title", item.title)
                        put("old", item.oldDisplay); put("new", item.newDisplay)
                    })
                }
            })
        }, "设置差异", "proposal", proposal.id)
    }

    private suspend fun sleepTimerProposal(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val minutes = args["minutes"]?.jsonPrimitive?.intOrNull ?: return fail(call, "INVALID_ARGUMENT", "需要整数 minutes")
        if (minutes !in 1..120) return fail(call, "INVALID_ARGUMENT", "minutes 需要在 1 到 120 之间")
        val sleep = runCatching { runtime.host.vm.sleepTimer.value }.getOrNull()
        val old = if (sleep?.active == true) "已开启" else "未开启"
        val proposal = HarnessProposal(
            id = "p_" + UUID.randomUUID().toString().take(10),
            kind = "SLEEP_TIMER",
            title = "启动睡眠定时",
            summary = "确认后开始倒计时",
            items = listOf(HarnessProposalItem(
                settingId = "sleepTimer",
                title = "睡眠定时",
                oldDisplay = old,
                newDisplay = "$minutes 分钟后停止",
                oldRaw = if (sleep?.active == true) "${((sleep.endAt - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0)}" else "0",
                newRaw = minutes.toString(),
            )),
        )
        runtime.addProposal(proposal)
        return success(call, buildJsonObject { put("proposal_id", proposal.id); put("requires_confirmation", true) }, "睡眠定时", "proposal", proposal.id)
    }

    private suspend fun settingsUndoPreview(call: HarnessToolCall, args: JsonObject, runtime: HarnessToolRuntime): HarnessToolResult {
        val receipt = runtime.lastReceipt()
        val requested = args["receipt_id"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
        if (receipt == null || (requested.isNotBlank() && requested != receipt.id)) {
            return fail(call, "STALE_STATE", "没有可以撤销的助手设置改动")
        }
        if (receipt.items.isEmpty()) return fail(call, "STALE_STATE", "刚才的改动没有可撤销的设置项")
        val items = receipt.items.map { item ->
            HarnessProposalItem(
                settingId = item.settingId,
                title = item.title,
                oldDisplay = item.newDisplay.ifBlank { item.newRaw },
                newDisplay = item.oldRaw,
                oldRaw = item.newRaw,
                newRaw = item.oldRaw,
            )
        }
        val proposal = HarnessProposal(
            id = "p_" + UUID.randomUUID().toString().take(10),
            kind = "UNDO",
            title = "撤销刚才的设置改动？",
            summary = "只恢复仍保持助手新值的项目；你后来改过的值会保留",
            items = items,
            payload = receipt.id,
        )
        runtime.addProposal(proposal)
        return success(call, buildJsonObject { put("proposal_id", proposal.id); put("requires_confirmation", true) }, "撤销预览", "proposal", proposal.id)
    }

    // ---------- 估算与过滤辅助 ----------

    private const val MAX_RESULT_CHARS = 24 * 1024
    private const val LOG_RESULT_BUDGET = 16 * 1024

    private fun filterSettingsSnapshot(sections: JsonArray, query: String): JsonObject {
        val needle = query.lowercase()
        val out = buildJsonArray {
            sections.forEach { sEl ->
                val s = sEl as? JsonObject ?: return@forEach
                val groups = buildJsonArray {
                    (s["groups"] as? JsonArray)?.forEach { gEl ->
                        val g = gEl as? JsonObject ?: return@forEach
                        val items = buildJsonArray {
                            (g["items"] as? JsonArray)?.forEach { iEl ->
                                val i = iEl as? JsonObject ?: return@forEach
                                val hay = listOf(
                                    i["id"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                    i["title"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                    i["display"]?.jsonPrimitive?.contentOrNull.orEmpty(),
                                ).joinToString(" ").lowercase()
                                if (hay.contains(needle)) add(i)
                            }
                        }
                        if (items.isNotEmpty()) add(buildJsonObject {
                            put("title", g["title"]?.jsonPrimitive?.contentOrNull ?: "")
                            put("items", items)
                        })
                    }
                }
                if (groups.isNotEmpty()) add(buildJsonObject {
                    put("title", s["title"]?.jsonPrimitive?.contentOrNull ?: "")
                    put("groups", groups)
                })
            }
        }
        return buildJsonObject { put("sections", out) }
    }

    private fun countSettingItems(snapshot: JsonObject): Int {
        var count = 0
        (snapshot["sections"] as? JsonArray)?.forEach { sEl ->
            val s = sEl as? JsonObject ?: return@forEach
            (s["groups"] as? JsonArray)?.forEach { gEl ->
                val g = gEl as? JsonObject ?: return@forEach
                count += (g["items"] as? JsonArray)?.size ?: 0
            }
        }
        return count
    }
}

/** 设置目录桥接：复用现有 PanelSettingsCatalog 的类型、范围、枚举和可见性校验，不另写一套。 */
internal suspend fun harnessPanelState(host: HarnessHost): PanelSettingsState {
    return withContext(Dispatchers.Main.immediate) {
        PanelSettingsState(
            ui = host.vm.state.value,
            equalizer = host.vm.equalizerState.value,
            karaoke = KaraokePrefs.state.value,
            local = host.app.localLibrary.prefs.value,
            sync = host.vm.syncState.value,
            tv = runCatching { host.app.isTelevision() }.getOrDefault(false),
            lxAvailable = runCatching { com.github.mytv.music.data.lx.LxSources.records.value.isNotEmpty() }.getOrDefault(false),
            sdk = Build.VERSION.SDK_INT,
        )
    }
}

internal suspend fun harnessSettingsEndpoint(host: HarnessHost): PanelSettingsEndpoint<PanelSettingsState, PanelSettingsWriter> {
    val state = harnessPanelState(host)
    return PanelSettingsEndpoint(
        catalog = ::panelSettingsCatalog,
        state = { state },
        target = { PanelSettingsWriter(host.actions, host.app.localLibrary) },
        onTv = { block -> withContext(Dispatchers.Main.immediate) { block() } },
    )
}
