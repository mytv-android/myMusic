package com.github.mytv.music.data.ai

import kotlinx.serialization.Serializable

/** 网页搜索来源：关闭 / 聊天服务自带 / Tavily / AnySearch / Keenable。 */
@Serializable
enum class AiWebSearchMode { Off, Native, Tavily, AnySearch, Keenable }

/** AI 歌单分类的独立选择与规则；连接和模型密钥由共享模型列表管理。 */
@Serializable
data class AiSettings(
    val enabled: Boolean = false,
    val baseUrl: String = "",
    val model: String = "",
    val apiKey: String = "",
    /** 用户可编辑的分类规则/样板；固定的 JSON 输出契约不在这里。 */
    val promptTemplate: String = "",
    /** 收藏后自动交给 AI，从当前账号已有的云歌单里选一张归入；没有合适的就只保留收藏。 */
    val autoClassifyOnFavorite: Boolean = false,
    val webSearch: AiWebSearchMode = AiWebSearchMode.Off,
    val tavilyApiKey: String = "",
    val anySearchApiKey: String = "",
    val keenableApiKey: String = "",
    /** 固定分类用途，聊天切换和连接测试均不修改它。 */
    val configId: String = "",
    /** 只在发起分类前解析，禁止把带密钥的快照重新序列化。 */
    @kotlinx.serialization.Transient val resolvedConfig: com.github.mytv.music.harness.HarnessConfig? = null,
) {
    val configured: Boolean get() = configId.isNotBlank() || (baseUrl.isNotBlank() && model.isNotBlank())
}

data class AiSong(
    val name: String,
    val artist: String = "",
    val album: String = "",
)

/** 送给模型的歌单候选；samples 是少量曲目，方便模型判断风格。 */
data class AiCandidate(
    val id: String,
    val name: String,
    val trackCount: Int = 0,
    val samples: List<String> = emptyList(),
)

data class AiSuggestion(
    val playlistId: String,
    val confidence: Double,
    val reason: String,
)

data class AiWebResult(
    val title: String,
    val url: String = "",
    val snippet: String = "",
)

/** 构建候选前的本地歌单输入：由 ViewModel 从本地歌单和曲目条目映射。 */
data class AiPlaylistInput(
    val id: String,
    val name: String,
    val trackCount: Int = 0,
    /** 形如「歌名 - 歌手」的样本，构建候选时统一裁剪。 */
    val tracks: List<String> = emptyList(),
)

class AiSuggestionException(message: String, cause: Throwable? = null) : IllegalStateException(message, cause)
