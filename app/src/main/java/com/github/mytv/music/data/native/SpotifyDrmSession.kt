package com.github.mytv.music.data.native

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Spotify 整曲播放的授权参数：取流时写入，MediaDrm 回调按曲目读取。 */
internal data class SpotifyDrmCredentials(
    val accessToken: String,
    val clientToken: String,
)

/**
 * 登录态 Spotify 与本机 CDM 之间的桥。
 *
 * access token / client token 只在内存里：它们按小时过期，且会随授权请求被复用，
 * 不能写进 Song.extra（队列会落盘）。
 */
internal object SpotifyDrmSession {
    @Volatile
    private var credentials: SpotifyDrmCredentials? = null

    /** Widevine 的 service certificate：有它时授权请求走隐私模式，与网页播放器一致。 */
    @Volatile
    var serviceCertificate: ByteArray? = null

    /** 授权被 401 拒时换新 token；由 SpotifyProvider 在取流时挂上。 */
    @Volatile
    var refresher: (() -> SpotifyDrmCredentials?)? = null

    fun publish(value: SpotifyDrmCredentials) {
        credentials = value
    }

    fun credentials(): SpotifyDrmCredentials? = credentials

    fun refresh(): SpotifyDrmCredentials? =
        runCatching { refresher?.invoke() }.getOrNull()?.also { credentials = it }
}

/** `track-playback` 返回的一个音频文件：file_id 是 `sneaktables` 清单的路径段。 */
internal data class SpotifyPlaybackFile(val fileId: String, val bitrate: Int)

/**
 * 从 `track-playback/v1/media` 的响应里挑出音频文件。
 *
 * 响应按 URI 索引；地区重定向时键可能对不上，退而取第一个非视频条目。
 * `file_ids_mp4` 没有音频时再看 `file_ids_mp4_dual`——同一首歌的另一份封装，
 * 两者都是 cenc，Widevine 都能解。
 */
internal fun spotifyPlaybackFiles(root: JsonObject, trackUri: String): List<SpotifyPlaybackFile> {
    val media = root["media"]?.jsonObject ?: return emptyList()
    val entry = media[trackUri]?.jsonObject
        ?: media.values.firstOrNull { element ->
            val item = element.jsonObject["item"]?.jsonObject ?: return@firstOrNull false
            item["track_type"]?.jsonPrimitive?.contentOrNull != "VIDEO"
        }?.jsonObject
        ?: return emptyList()
    val manifests = entry["item"]?.jsonObject?.get("manifest")?.jsonObject ?: return emptyList()
    val files = mutableListOf<SpotifyPlaybackFile>()
    for (format in listOf("file_ids_mp4", "file_ids_mp4_dual")) {
        manifests[format]?.jsonArray?.forEach { element ->
            val obj = element.jsonObject
            val type = obj["track_type"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val fileId = obj["file_id"]?.jsonPrimitive?.contentOrNull.orEmpty().trim()
            val bitrate = obj["bitrate"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
            if (fileId.isNotBlank() && (type.isBlank() || type.equals("AUDIO", ignoreCase = true))) {
                files += SpotifyPlaybackFile(fileId, bitrate)
            }
        }
        if (files.isNotEmpty()) break
    }
    return files
}

/**
 * 按 init 段里 `schm` 盒声明的方案改写清单的 `METHOD`。
 *
 * Spotify 音频是 cenc（AES-CTR），Media3 却按 `METHOD` 选 cenc/cbcs：
 * `SAMPLE-AES` 会被当成 cbcs，样本解出来全是噪声。`schm` 读不到时按 cenc 处理，
 * 因为目前所有 `file_ids_mp4*` 文件都是 cenc。
 */
internal fun adaptSpotifyManifest(manifest: String, scheme: String?): String {
    val method = when (scheme?.trim()?.lowercase()) {
        "cbcs", "cbc1" -> "SAMPLE-AES"
        else -> "SAMPLE-AES-CTR"
    }
    val separator = if (manifest.contains("\r\n")) "\r\n" else "\n"
    return manifest.split("\r\n", "\n").joinToString(separator) { line ->
        if (!line.startsWith("#EXT-X-KEY:")) {
            line
        } else {
            line.replace(Regex("METHOD=SAMPLE-AES(?:-CTR|-CENC)?"), "METHOD=$method")
        }
    }
}

/**
 * 从 fMP4 的 init 段读加密方案：`schm` 盒的 scheme_type（盒子起点 +12）。
 *
 * 只扫类型字段——init 是一两 KB 的 moov，`schm` 这个四字符序列在 moov 里
 * 不会偶然出现在别处，和 MySpotify 的 cenc.go 用同一种取法。
 */
internal fun spotifyInitScheme(init: ByteArray): String? {
    if (init.size < 20) return null
    var i = 4
    while (i + 16 <= init.size) {
        if (init[i] == 's'.code.toByte() &&
            init[i + 1] == 'c'.code.toByte() &&
            init[i + 2] == 'h'.code.toByte() &&
            init[i + 3] == 'm'.code.toByte()
        ) {
            val scheme = String(init, i + 8, 4, Charsets.ISO_8859_1).trim('\u0000', ' ')
            if (scheme.all { it.isLetterOrDigit() }) return scheme
        }
        i++
    }
    return null
}
