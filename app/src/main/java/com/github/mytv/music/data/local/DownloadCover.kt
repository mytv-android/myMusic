package com.github.mytv.music.data.local

import com.github.mytv.music.data.cloud.await
import com.github.mytv.music.data.native.NativeHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

/**
 * 下载封面侧车：和 .lrc 同一个命名规则，把封面原图（不重编码）存成「音频基础名 + 原扩展名」。
 * 别的播放器按同名文件找封面，所以扩展名必须跟文件真实格式一致，不能一律改成 .jpg。
 * 只碰文件、不碰数据库；没有地址、请求失败、格式认不出都返回 false，调用方静默处理。
 */
object DownloadCover {
    /** 认得的图片扩展名。找侧车时按这个集合认，目录里的歌词、音频不会被误删。 */
    private val EXTENSIONS = setOf("jpg", "png", "webp", "gif", "bmp")

    /** 取封面原图写到 [audio] 旁边。成功返回 true；没有地址、请求失败或格式认不出都返回 false。 */
    suspend fun save(audio: File, coverUrl: String): Boolean = withContext(Dispatchers.IO) {
        if (coverUrl.isBlank() || !audio.isFile) return@withContext false
        val bytes = runCatching { fetch(coverUrl) }.getOrNull() ?: return@withContext false
        val extension = extensionOf(bytes) ?: return@withContext false
        val directory = audio.parentFile ?: return@withContext false
        val target = File(directory, "${LocalTags.baseName(audio.name)}.$extension")
        runCatching {
            // 格式换了（上次是 webp，这次是 jpg）先清掉旧的那张，同一首歌旁边只留一份
            sidecarsOf(audio).filter { it.name != target.name }.forEach { it.delete() }
            directory.mkdirs()
            target.writeBytes(bytes)
        }.isSuccess
    }

    /** 这首歌已有的侧车封面；导出时复制它。 */
    fun sidecarOf(audio: File): File? = sidecarsOf(audio).firstOrNull()

    /** 删除音频旁边的侧车封面：删除下载、重新起名时调用。 */
    fun deleteSidecar(audio: File) {
        sidecarsOf(audio).forEach { it.delete() }
    }

    private fun sidecarsOf(audio: File): List<File> {
        val base = LocalTags.baseName(audio.name)
        return audio.parentFile?.listFiles().orEmpty()
            .filter {
                it.isFile &&
                    it.extension.lowercase() in EXTENSIONS &&
                    LocalTags.baseName(it.name).equals(base, ignoreCase = true)
            }
    }

    /** 直接取原始字节：平台返回什么就存什么，避免解码再编码。 */
    /** 取封面原始字节：单独存相册时用，失败返回 null，调用方自己提示。 */
    internal suspend fun fetchBytes(coverUrl: String): ByteArray? =
        if (coverUrl.isBlank()) null else runCatching { fetch(coverUrl) }.getOrNull()

    private suspend fun fetch(url: String): ByteArray {
        val request = Request.Builder()
            .url(url)
            // 部分 CDN 对默认 UA 返回 403，和音源请求用同一个桌面 UA
            .header("User-Agent", NativeHttp.DEFAULT_USER_AGENT)
            .build()
        NativeHttp.client.await(request).use { response ->
            if (!response.isSuccessful) error("封面地址返回 ${response.code}")
            return response.body.bytes()
        }
    }

    /** 按文件头认格式，比 Content-Type 可靠：不少 CDN 统一返回 application/octet-stream。 */
    internal fun extensionOf(bytes: ByteArray): String? = when {
        bytes.startsWith("\u00FF\u00D8") -> "jpg"
        bytes.startsWith("\u0089PNG") -> "png"
        bytes.startsWith("GIF8") -> "gif"
        bytes.startsWith("BM") -> "bmp"
        bytes.startsWith("RIFF") && bytes.startsWith("WEBP", 8) -> "webp"
        else -> null
    }

    private fun ByteArray.startsWith(tag: String, at: Int = 0): Boolean =
        size >= at + tag.length && tag.indices.all { this[at + it] == tag[it].code.toByte() }
}
