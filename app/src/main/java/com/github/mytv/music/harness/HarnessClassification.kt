package com.github.mytv.music.harness

import com.github.mytv.music.data.Song
import com.github.mytv.music.data.ai.AiSettings
import com.github.mytv.music.data.ai.AiWebSearchMode
import com.github.mytv.music.ui.PlaylistRecommendation
import java.net.URI
import java.security.MessageDigest
import java.util.UUID

/** 故意不加入 HarnessSessionData。分类内容仅供本机渲染，不参加下一轮对话。 */
data class HarnessRecommendation(
    val id: String = UUID.randomUUID().toString(),
    val song: String,
    val playlist: String = "",
    val source: String = "",
    val reason: String = "",
    val busy: Boolean = false,
    val status: String = "",
    val canAdd: Boolean = false,
    val canRetry: Boolean = false,
    val needsSettings: Boolean = false,
    val manual: Boolean = false,
)

/** 工具可能分多轮、任意顺序提出收藏和推荐。整轮收齐后才决定是否另发分类请求。 */
internal class ClassificationTurn {
    private var requested: Song? = null
    private val automatic = mutableSetOf<String>()

    fun request(song: Song): Boolean {
        if (song.isLive || song.id.isBlank()) return false
        if (requested != null && requested?.key != song.key) return false
        requested = song
        return true
    }

    fun onAutoFavorite(key: String) { automatic += key }
    fun manualSong(): Song? = requested?.takeUnless { it.key in automatic }
}

internal class RecommendationRequest(val song: Song) {
    val shown = mutableSetOf<String>()
    var target: PlaylistRecommendation? = null
    fun loading() = HarnessRecommendation(song = "${song.title} · ${song.displayArtist}", busy = true, status = "正在推荐歌单…")
}

internal class ClassificationService private constructor(val key: String, val disclosure: String) {
    companion object {
        fun from(ai: AiSettings, config: HarnessConfig?): ClassificationService? {
            if (!ai.enabled || !ai.configured) return null
            if (ai.configId.isNotBlank() && config?.id != ai.configId) return null
            val address = (config?.baseUrl ?: ai.baseUrl).trim().trimEnd('/')
            val endpoint = runCatching { URI(address) }.getOrNull() ?: return null
            val host = endpoint.host ?: return null
            val label = if (endpoint.port == -1) host else "$host:${endpoint.port}"
            val search = when (ai.webSearch) {
                AiWebSearchMode.Off -> ""
                AiWebSearchMode.Native -> "，服务自带搜索会收到歌名和艺人"
                else -> "，${ai.webSearch.name} 搜索会收到歌名和艺人"
            }
            // 只保存本次目的地的摘要，避免把地址中的私有路径带进授权记录或界面。
            val scope = listOf(config?.protocol, address, ai.webSearch).joinToString("\n")
            val key = MessageDigest.getInstance("SHA-256").digest(scope.toByteArray()).joinToString("") { "%02x".format(it) }
            return ClassificationService(key, "向 $label 发送歌曲信息、歌单名和少量曲目样本$search")
        }
    }
}
