package com.github.mytv.music.data.native

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import java.util.Locale
import kotlin.math.roundToInt

/**
 * B 站歌词：取视频的 CC / AI 字幕（`x/player/wbi/v2` 的 `data.subtitle.subtitles`），
 * 再下载字幕 JSON 转成普通 LRC。B 站没有独立的歌曲歌词接口，这是 azusa-player-mobile
 * 等播放器用的同一条路；接口要 WBI 签名（img_key + sub_key 打乱后拼在参数后面算 w_rid）。
 */
internal object BilibiliLyrics {
    private val MIXIN_KEY_ENC_TAB = intArrayOf(
        46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35,
        27, 43, 5, 49, 33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13,
        37, 48, 7, 16, 24, 55, 40, 61, 26, 17, 0, 1, 60, 51, 30, 4,
        22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36, 20, 34, 44, 52,
    )

    fun mixinKey(imgKey: String, subKey: String): String {
        val joined = imgKey + subKey
        val out = StringBuilder(32)
        for (index in MIXIN_KEY_ENC_TAB) {
            if (index < joined.length) out.append(joined[index])
            if (out.length == 32) break
        }
        return out.toString()
    }

    /**
     * WBI 签名后的查询串：键按字典序排，值去掉 `!'()*` 后做 URI 编码，末尾拼 w_rid=md5(查询串 + mixinKey)。
     * 照 bilibili-API-collect 的算法和 azusa-player-mobile 的 encWbi。
     */
    fun signedQuery(params: Map<String, String>, imgKey: String, subKey: String, wts: Long): String {
        val all = params.toMutableMap() + ("wts" to wts.toString())
        val query = all.keys.sorted().joinToString("&") { key ->
            val value = all.getValue(key).filterNot { it == '!' || it == '\'' || it == '(' || it == ')' || it == '*' }
            "$key=${percentEncode(value)}"
        }
        val rid = NativeCrypto.md5Hex(query + mixinKey(imgKey, subKey))
        return "$query&w_rid=$rid"
    }

    private fun percentEncode(value: String): String {
        val out = StringBuilder(value.length)
        for (byte in value.toByteArray(Charsets.UTF_8)) {
            val c = byte.toInt() and 0xff
            val ch = c.toChar()
            if (ch.isLetterOrDigit() && ch.code < 128 || ch == '-' || ch == '_' || ch == '.' || ch == '~') {
                out.append(ch)
            } else {
                out.append('%').append(String.format(Locale.ROOT, "%02X", c))
            }
        }
        return out.toString()
    }

    /** 从 nav 响应里取 WBI 的 img_key / sub_key（URL 文件名去掉扩展名）。 */
    fun parseWbiKeys(body: String): Pair<String, String>? {
        val data = runCatching {
            NativeHttp.json.decodeFromString<BilibiliWbiNavResponse>(body)
        }.getOrNull()?.data?.wbiImg ?: return null
        val img = keyFromUrl(data.imgUrl)
        val sub = keyFromUrl(data.subUrl)
        return if (img.isNotEmpty() && sub.isNotEmpty()) img to sub else null
    }

    private fun keyFromUrl(url: String): String =
        url.trim().substringAfterLast('/').substringBefore('.').takeIf { it.length == 32 }.orEmpty()

    /** 解析 `x/player/wbi/v2` 的响应；[code] 不为 0 时调用方要刷新 WBI 密钥重试一次。 */
    fun parseSubtitlePage(body: String): BilibiliSubtitlePage {
        val response = runCatching {
            NativeHttp.json.decodeFromString<BilibiliPlayerResponse>(body)
        }.getOrNull() ?: return BilibiliSubtitlePage(code = -1)
        return BilibiliSubtitlePage(
            code = response.code,
            subtitles = response.data?.subtitle?.subtitles.orEmpty(),
        )
    }

    /**
     * 多轨字幕挑一条：优先中文 CC（zh-CN / zh-Hans / zh），其次中文 AI 字幕和其他中文轨，最后才用外语轨。
     * 同一档里 `is_lock` 的不优先，保持接口返回顺序。
     */
    fun pickSubtitle(subtitles: List<BilibiliSubtitle>): BilibiliSubtitle? {
        if (subtitles.isEmpty()) return null
        return subtitles.filter { it.subtitleUrl.isNotBlank() }.minByOrNull { subtitle ->
            val lan = subtitle.lan.lowercase(Locale.ROOT)
            val ai = lan.startsWith("ai-")
            when {
                !ai && (lan == "zh-cn" || lan == "zh-hans" || lan == "zh" || lan == "zh-hant" || lan == "zh-tw") -> 0
                !ai && lan.startsWith("zh") -> 1
                lan == "ai-zh" -> 2
                lan.startsWith("zh") -> 3
                else -> 4
            }
        }?.takeIf { it.subtitleUrl.isNotBlank() }
    }

    /** 字幕地址在接口里是 `//aisubtitle.hdslb.com/...` 这种协议相对 URL。 */
    fun normalizeSubtitleUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.isEmpty() -> ""
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://") -> "https://" + trimmed.removePrefix("http://")
            else -> trimmed
        }
    }

    /** B 站字幕 JSON：`body` 里每项是 from / to（秒）和 content，转成带厘秒时间戳的 LRC。 */
    fun subtitleToLrc(body: String): String {
        val parsed = runCatching {
            NativeHttp.json.decodeFromString<BilibiliSubtitleDocument>(body)
        }.getOrNull() ?: return ""
        val out = StringBuilder()
        for (entry in parsed.body.sortedBy { it.from }) {
            val text = entry.content.replace('\n', ' ').replace('\r', ' ').trim()
            if (text.isEmpty()) continue
            val centiseconds = (entry.from * 100).roundToInt().coerceAtLeast(0)
            val minutes = centiseconds / 6000
            val seconds = (centiseconds % 6000) / 100
            val fraction = centiseconds % 100
            out.append(String.format(Locale.ROOT, "[%02d:%02d.%02d]%s\n", minutes, seconds, fraction, text))
        }
        return out.toString().trimEnd()
    }
}

internal data class BilibiliSubtitlePage(
    val code: Int,
    val subtitles: List<BilibiliSubtitle> = emptyList(),
)

@Serializable
internal data class BilibiliSubtitle(
    val id: Long = 0,
    val lan: String = "",
    @SerialName("lan_doc") val lanDoc: String = "",
    @SerialName("subtitle_url") val subtitleUrl: String = "",
)

@Serializable
private data class BilibiliWbiNavResponse(val data: BilibiliWbiNavData? = null)

@Serializable
private data class BilibiliWbiNavData(@SerialName("wbi_img") val wbiImg: BilibiliWbiImg? = null)

@Serializable
private data class BilibiliWbiImg(
    @SerialName("img_url") val imgUrl: String = "",
    @SerialName("sub_url") val subUrl: String = "",
)

@Serializable
private data class BilibiliPlayerResponse(
    val code: Int = 0,
    val data: BilibiliPlayerData? = null,
)

@Serializable
private data class BilibiliPlayerData(val subtitle: BilibiliPlayerSubtitle? = null)

@Serializable
private data class BilibiliPlayerSubtitle(val subtitles: List<BilibiliSubtitle> = emptyList())

@Serializable
private data class BilibiliSubtitleDocument(val body: List<BilibiliSubtitleEntry> = emptyList())

@Serializable
private data class BilibiliSubtitleEntry(
    val from: Double = 0.0,
    val to: Double = 0.0,
    val content: String = "",
)
