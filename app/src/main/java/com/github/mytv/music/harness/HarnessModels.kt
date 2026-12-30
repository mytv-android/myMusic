package com.github.mytv.music.harness

import com.github.mytv.music.data.Song
import kotlinx.serialization.Serializable

/** 六类主流模型端点的协议形态。按协议适配，不按品牌名猜能力。 */
@Serializable
enum class HarnessProtocol(
    val label: String,
    val shortLabel: String,
    val defaultBaseUrl: String,
) {
    OPENAI_CHAT("OpenAI Chat Completions", "OpenAI Chat", "https://api.openai.com/v1"),
    OPENAI_RESPONSES("OpenAI Responses", "OpenAI Responses", "https://api.openai.com/v1"),
    ANTHROPIC_MESSAGES("Anthropic Messages", "Anthropic", "https://api.anthropic.com"),
    GEMINI("Gemini GenerateContent", "Gemini", "https://generativelanguage.googleapis.com"),
    OLLAMA("Ollama Chat", "Ollama", "http://127.0.0.1:11434"),
    AZURE_OPENAI("Azure OpenAI", "Azure OpenAI", "https://your-resource.openai.azure.com"),
    ;

    val needsKey: Boolean get() = this != OLLAMA
    val usesStreamingSse: Boolean get() = this != OLLAMA
    val supportsDefaultImageInput: Boolean get() = this != OLLAMA
}

@Serializable
data class HarnessConfig(
    val id: String,
    val name: String = "",
    val protocol: HarnessProtocol = HarnessProtocol.OPENAI_CHAT,
    val baseUrl: String = "",
    val model: String = "",
    val apiVersion: String = "2024-10-21",
    val deployment: String = "",
    val stream: Boolean = true,
    val allowLanHttp: Boolean = false,
    val azureResponses: Boolean = false,
    val supportsTools: Boolean = true,
    val supportsImage: Boolean = false,
    val supportsAudio: Boolean = false,
    val reasoning: HarnessReasoning = HarnessReasoning.DEFAULT,
    val maxTokens: Int = 2048,
    val verified: Boolean = false,
    val verifiedAt: Long = 0L,
) {
    val title: String get() = name.ifBlank { model.ifBlank { protocol.shortLabel } }
    val connected: Boolean get() = verified && baseUrl.isNotBlank() &&
        (model.isNotBlank() || (protocol == HarnessProtocol.AZURE_OPENAI && deployment.isNotBlank()))
}

/** 推理 / 思考级别；按协议映射到各自的请求字段，由端点决定是否支持。 */
@Serializable
enum class HarnessReasoning(val label: String, val wire: String, val summary: String) {
    DEFAULT("默认", "", "不发送推理参数，由模型端点决定"),
    OFF("关闭", "none", "请求关闭思考 / 推理；不支持的端点可能忽略或报错"),
    LOW("低", "low", "较少思考，通常响应更快"),
    MEDIUM("中", "medium", "平衡速度与回答质量"),
    HIGH("高", "high", "更多思考，通常更慢但更充分"),
}

@Serializable
enum class HarnessAccess {
    ALLOW,
    ASK,
    DENY;

    val label: String get() = when (this) {
        ALLOW -> "允许"
        ASK -> "每次询问"
        DENY -> "不允许"
    }
}

/** 数据范围与动作边界。账号 Cookie、密钥、签名器 Token 永远不提供，不在这里列出。 */
@Serializable
data class HarnessPermissions(
    val playbackSnapshot: HarnessAccess = HarnessAccess.ALLOW,
    val settingsValues: HarnessAccess = HarnessAccess.ALLOW,
    val statsSummary: HarnessAccess = HarnessAccess.ASK,
    val searchTerms: HarnessAccess = HarnessAccess.ASK,
    val recentHistory: HarnessAccess = HarnessAccess.ASK,
    val browseSummary: HarnessAccess = HarnessAccess.DENY,
    val rawPlayback: HarnessAccess = HarnessAccess.ASK,
    val diagnosticLogs: HarnessAccess = HarnessAccess.ASK,
    val playbackRecovery: Boolean = true,
    val temporaryPlaylists: Boolean = true,
    val settingsConfirm: Boolean = true,
    val browseRecordEnabled: Boolean = false,
    val browseRecordTitles: Boolean = false,
)

@Serializable
enum class HarnessAgent(val agentId: String, val label: String) {
    HARNESS("Harness", "总控助手"),
    PLAYBACK_DOCTOR("PlaybackDoctor", "播放医生"),
    MUSIC_SCOUT("MusicScout", "找歌向导"),
    LISTENING_ANALYST("ListeningAnalyst", "听歌分析"),
    SETTINGS_STEWARD("SettingsSteward", "设置管家"),
    ;

    companion object {
        fun byId(id: String?): HarnessAgent? = entries.firstOrNull { it.agentId == id || it.name == id }
    }
}

@Serializable
data class HarnessSkill(
    val id: String,
    val agent: HarnessAgent,
    val title: String,
    val example: String,
    val writable: Boolean,
    val enabled: Boolean = true,
)

/** 15 个内置 Skill，随 APK 内置，不支持从网络下载可执行脚本。 */
val HarnessSkills: List<HarnessSkill> = listOf(
    HarnessSkill("app.guide", HarnessAgent.HARNESS, "功能导航", "歌词延迟在哪调？", false),
    HarnessSkill("playback.guide", HarnessAgent.HARNESS, "播放界面指引", "播放 / 暂停按钮在哪？", false),
    HarnessSkill("playback.diagnose", HarnessAgent.PLAYBACK_DOCTOR, "播放失败诊断", "为什么这首歌播不了？", true),
    HarnessSkill("playback.audio", HarnessAgent.PLAYBACK_DOCTOR, "无声与卡顿排查", "有进度但没声音", true),
    HarnessSkill("lyrics.diagnose", HarnessAgent.PLAYBACK_DOCTOR, "歌词对轨", "歌词总比歌慢半拍", true),
    HarnessSkill("music.describe_search", HarnessAgent.MUSIC_SCOUT, "按描述找歌", "找些雨夜适合听的中文慢歌", true),
    HarnessSkill("music.similar", HarnessAgent.MUSIC_SCOUT, "从当前歌曲扩展", "再来点像这首的", true),
    HarnessSkill("music.build_draft", HarnessAgent.MUSIC_SCOUT, "整理临时歌单", "挑 15 首适合雨夜听的，先别播放", true),
    HarnessSkill("music.explore", HarnessAgent.MUSIC_SCOUT, "逛歌手与榜单", "看看这个歌手还有哪些专辑", false),
    HarnessSkill("stats.weekly", HarnessAgent.LISTENING_ANALYST, "周期总结", "总结我这周的音乐口味", false),
    HarnessSkill("history.patterns", HarnessAgent.LISTENING_ANALYST, "历史线索", "我最近总在找什么？", false),
    HarnessSkill("stats.discovery", HarnessAgent.LISTENING_ANALYST, "发现新内容", "最近有哪些第一次听的歌手？", false),
    HarnessSkill("settings.explain", HarnessAgent.SETTINGS_STEWARD, "设置问答", "严格匹配会不会让我少听到歌？", false),
    HarnessSkill("settings.scene", HarnessAgent.SETTINGS_STEWARD, "场景组合设置", "睡前听 / 省流量", true),
    HarnessSkill("settings.undo", HarnessAgent.SETTINGS_STEWARD, "撤销助手改动", "恢复刚才那组设置", true),
)

@Serializable
data class HarnessAttachmentMeta(
    val id: String,
    val kind: String, // IMAGE | AUDIO
    val mime: String,
    val source: String, // USER_PICKED | APP_SCREENSHOT | MICROPHONE
    val durationMs: Long = 0L,
    val label: String = "",
)

@Serializable
data class HarnessTraceStep(
    val label: String,
    val value: String = "",
    val state: String = "done", // running | done | locked | error
)

@Serializable
data class HarnessToolCall(
    val id: String,
    val name: String,
    val arguments: String,
)

@Serializable
data class HarnessToolResult(
    val callId: String,
    val name: String,
    val ok: Boolean,
    val content: String,
    val ui: String = "",
    val uiTitle: String = "",
    val uiPayload: String = "",
)

@Serializable
data class HarnessChatMessage(
    val id: String,
    val role: String, // user | assistant | tool
    val text: String = "",
    val agent: String = "",
    val toolCalls: List<HarnessToolCall> = emptyList(),
    val toolResults: List<HarnessToolResult> = emptyList(),
    val attachments: List<HarnessAttachmentMeta> = emptyList(),
    val toolCallId: String = "",
    val toolName: String = "",
    val trace: List<HarnessTraceStep> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val interrupted: Boolean = false,
)

@Serializable
data class HarnessSessionData(
    val id: String,
    val title: String = "新对话",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val agentMode: String = "auto",
    val messages: List<HarnessChatMessage> = emptyList(),
    val draftPlaylists: List<HarnessDraftPlaylist> = emptyList(),
)

/** 助手筛选出的临时歌单：只存在当前会话，用户点播放或保存前不写播放队列、不写音乐库。 */
@Serializable
data class HarnessDraftPlaylist(
    val id: String,
    val title: String,
    val note: String = "",
    val tracks: List<HarnessDraftTrack> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val savedPlaylistName: String = "",
)

@Serializable
data class HarnessDraftTrack(
    val trackRef: String = "",
    val song: Song,
)

@Serializable
data class HarnessProposalItem(
    val settingId: String = "",
    val title: String = "",
    val oldDisplay: String = "",
    val newDisplay: String = "",
    val oldRaw: String = "",
    val newRaw: String = "",
    val trackRef: String = "",
    val trackTitle: String = "",
    val trackArtist: String = "",
    val status: String = "pending", // pending | applied | failed | skipped
)

@Serializable
data class HarnessProposal(
    val id: String,
    val kind: String, // SETTINGS | SLEEP_TIMER | PLAYBACK_RECOVERY | LYRICS_OFFSET | FAVORITE | UNDO
    val title: String,
    val summary: String = "",
    val items: List<HarnessProposalItem> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val expiresAt: Long = System.currentTimeMillis() + 10 * 60_000L,
    val stateVersion: Long = 0L,
    val payload: String = "",
)

@Serializable
data class HarnessContext(
    val source: String = "library", // library | player | collection | artist | stats
    val trackRef: String = "",
    val entityRef: String = "",
    val title: String = "",
    val subtitle: String = "",
    val statsPeriod: String = "",
)

@Serializable
data class HarnessBrowseEvent(
    val at: Long,
    val page: String,
    val source: String = "",
)

@Serializable
enum class McpPermissionLevel(val label: String, val summary: String) {
    READ_ONLY("只读", "查看播放状态、搜索歌曲、榜单、音源与统计"),
    CONTROL("播放控制", "包含只读，外加点歌播放、暂停/切歌与进度跳转"),
    ADMIN("管理", "包含播放控制，外加查看脱敏应用日志"),
}

@Serializable
data class HarnessMcpSettings(
    val enabled: Boolean = false,
    val port: Int = DEFAULT_PORT,
    val permissionLevel: McpPermissionLevel = McpPermissionLevel.CONTROL,
) {
    companion object {
        const val DEFAULT_PORT = 10592
        const val MIN_PORT = 1024
        const val MAX_PORT = 65535
    }
}

@Serializable
data class HarnessStoredSettings(
    val configs: List<HarnessConfig> = emptyList(),
    val activeConfigId: String = "",
    val permissions: HarnessPermissions = HarnessPermissions(),
    val lastSessionId: String = "",
    val mcp: HarnessMcpSettings = HarnessMcpSettings(),
)
