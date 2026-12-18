package com.github.mytv.music.data.native

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLEncoder

/**
 * 酷狗的官方伴奏：K 歌那边「按原曲匹配最佳伴奏」的接口（`optimal_matching_accompany_2_listen`），
 * 给一首酷狗原曲（hash + mixId）返回它的伴奏 hash、时长和类别（打分伴奏 / 和声伴奏 / KTV版伴奏）。
 * 伴奏的音频和普通歌一样走 trackercdn 匿名取 128k 地址。不需要登录。
 *
 * 接口和签名照 KuGouMusicApi 的 `module/audio_accompany_matching.js`（MIT）：参数按 key 排序拼成
 * `k=v&k=v`，末尾加盐取 md5 的第 8–24 位。
 */
object KugouAccompany {
    data class Match(
        val hash: String,
        val durationMs: Long,
        /** 「打分伴奏」「和声伴奏」「KTV版伴奏」等。 */
        val remark: String,
        val name: String,
        val singer: String,
    ) {
        /** 打分伴奏、和声伴奏是按原曲做的，时长和原曲一致；KTV 版常常剪辑不同。 */
        val scoring: Boolean get() = "打分" in remark || "和声" in remark
    }

    private const val APPID = 1005
    private const val VERSION = 12375
    private const val SALT = "*s&iN#G70*"
    private const val MATCH_URL =
        "https://nsongacsing.kugou.com/sing7/accompanywan/json/v2/cdn/optimal_matching_accompany_2_listen.do"
    private const val ANDROID_USER_AGENT = "Android13-AndroidPhone-11451-376-0-FeeCacheModule-wifi"

    private val json = Json { ignoreUnknownKeys = true }

    internal fun signedQuery(hash: String, mixId: Long, fileName: String): String {
        val params = sortedMapOf<String, String>(
            "isteen" to "0",
            "mixId" to mixId.toString(),
            "usemkv" to "1",
            "platform" to "2",
            "fileName" to fileName,
            "hash" to hash,
            "version" to VERSION.toString(),
            "appid" to APPID.toString(),
        )
        val plain = params.entries.joinToString("&") { "${it.key}=${it.value}" }
        val sign = NativeCrypto.md5Hex(plain + SALT).substring(8, 24)
        return (params + ("sign" to sign)).entries.joinToString("&") { "${it.key}=${encode(it.value)}" }
    }

    /** 酷狗原曲的最佳伴奏；没有伴奏或接口出错返回 null。[fileName] 照客户端写「歌手 - 歌名」。 */
    suspend fun match(hash: String, mixId: Long, fileName: String): Match? {
        val body = runCatching {
            NativeHttp.get("$MATCH_URL?${signedQuery(hash.lowercase(), mixId, fileName)}", userAgent = ANDROID_USER_AGENT, randomIp = true)
        }.getOrNull() ?: return null
        return parseMatch(body)
    }

    internal fun parseMatch(body: String): Match? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        if (root.string("status") != "1") return null
        val data = root["data"] as? JsonObject ?: return null
        val hash = data.string("hash")?.takeIf { it.length == 32 } ?: return null
        return Match(
            hash = hash.lowercase(),
            durationMs = data.string("duration")?.toLongOrNull() ?: 0L,
            remark = data.string("remark").orEmpty(),
            name = data.string("songname").orEmpty().trim(),
            singer = data.string("singername").orEmpty().trim(),
        )
    }

    /** 伴奏的播放地址（trackercdn 匿名取，128k mp3）。 */
    suspend fun url(hash: String): String? {
        val lower = hash.lowercase()
        val key = NativeCrypto.md5Hex(lower + "kgcloudv2")
        val urls = listOf(
            "http://trackercdnbj.kugou.com/i/v2/?cmd=23&pid=1&behavior=download&hash=$lower&key=$key",
            "https://trackercdn.kugou.com/i/v2/?cdnBackup=1&behavior=download&pid=1&cmd=21&appid=1001&hash=$lower&key=$key",
        )
        for (url in urls) {
            val body = runCatching {
                NativeHttp.get(url, headers = mapOf("Referer" to "https://www.kugou.com/"), randomIp = true)
            }.getOrNull() ?: continue
            parseTrackerUrl(body)?.let { return it }
        }
        return null
    }

    internal fun parseTrackerUrl(body: String): String? {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        if (root.string("status") != "1") return null
        for (field in listOf("url", "mp3Url", "backupUrl", "backup_url")) {
            when (val value = root[field]) {
                is JsonPrimitive -> value.contentOrNull?.takeIf { it.startsWith("http") }?.let { return it }
                is JsonArray -> value.firstNotNullOfOrNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf { url -> url.startsWith("http") } }
                    ?.let { return it }
                else -> Unit
            }
        }
        return null
    }

    private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}
