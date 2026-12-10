package com.github.mytv.music.data.native

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.util.concurrent.TimeUnit

/** 一个播放地址实测出来的真实容器与平均码率。 */
data class MeasuredStream(
    val ext: String,
    /** kbps；拿不到文件总长度或歌曲时长时为 0。 */
    val bitrateKbps: Int,
    /** 容器里能认出来的编码（alac / aac / eac3 …），认不出来为空串。 */
    val codec: String = "",
)

/** 猜不出来的档位就不比较，绝不拿请求档冒充实测档。 */
internal fun MeasuredStream.toAudioQuality(): AudioQuality? {
    if (ext in LOSSLESS_CONTAINERS || codec == "alac") {
        return if (bitrateKbps >= 2_000) AudioQuality.HiRes else AudioQuality.Lossless
    }
    return when {
        bitrateKbps >= 280 -> AudioQuality.High
        bitrateKbps >= 160 -> AudioQuality.Higher
        bitrateKbps >= 96 -> AudioQuality.Standard
        bitrateKbps > 0 -> AudioQuality.Low
        else -> null
    }
}

internal val LOSSLESS_CONTAINERS = setOf("flac", "wav", "dsf", "dff", "ape", "tta", "wv", "aiff", "aif")

/**
 * 实测播放地址：取前 64 KB 看文件头，结合总长度和歌曲时长算平均码率。
 *
 * 只用于界面展示和「洛雪是否静默降档」的判断；测不出来返回 null，调用方沿用原值，
 * 不让探测失败影响播放。结果按 URL 缓存，同一首歌逐档探测时同一地址只取一次。
 */
interface StreamMeter {
    suspend fun measure(url: String, durationSeconds: Int): MeasuredStream?
}

object HttpStreamMeter : StreamMeter {
    private const val MAX_BYTES = 64 * 1024
    private const val CACHE_TTL_MS = 10 * 60_000L
    private const val CACHE_SIZE = 64

    private val client = OkHttpClient.Builder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    private data class Entry(val measured: MeasuredStream?, val at: Long)
    private val cache = object : LinkedHashMap<String, Entry>(16, 0.75f, true) {}
    private val lock = Any()

    override suspend fun measure(url: String, durationSeconds: Int): MeasuredStream? {
        if (url.isBlank()) return null
        synchronized(lock) {
            cache[url]?.takeIf { System.currentTimeMillis() - it.at < CACHE_TTL_MS }?.let { return it.measured }
        }
        val measured = try {
            withContext(Dispatchers.IO) { fetch(url, durationSeconds) }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            null
        }
        synchronized(lock) {
            while (cache.size >= CACHE_SIZE) cache.remove(cache.keys.first())
            cache[url] = Entry(measured, System.currentTimeMillis())
        }
        return measured
    }

    private fun fetch(url: String, durationSeconds: Int): MeasuredStream? {
        val request = Request.Builder()
            .url(url)
            .header("Range", "bytes=0-${MAX_BYTES - 1}")
            .header("Accept", "*/*")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val contentType = response.header("Content-Type").orEmpty()
            val totalBytes = response.header("Content-Range")
                ?.substringAfterLast('/', "")
                ?.toLongOrNull()
                ?: response.body.contentLength().takeIf { it > 0 && response.code == 200 }
            val head = readHead(response.body.byteStream())
            val ext = containerOf(head, contentType) ?: return null
            val bitrate = if (totalBytes != null && totalBytes > 0 && durationSeconds > 0) {
                (totalBytes * 8 / durationSeconds / 1_000).toInt()
            } else {
                0
            }
            return MeasuredStream(ext, bitrate.coerceAtLeast(0), codecHint(head))
        }
    }

    private fun readHead(stream: InputStream): ByteArray {
        val buffer = ByteArray(MAX_BYTES)
        var filled = 0
        while (filled < buffer.size) {
            val read = stream.read(buffer, filled, buffer.size - filled)
            if (read < 0) break
            filled += read
        }
        return if (filled == buffer.size) buffer else buffer.copyOf(filled)
    }
}

/** 文件头魔术字优先，其次看 Content-Type；播放列表、清单和网页一律返回 null。 */
private fun containerOf(head: ByteArray, contentType: String?): String? = when {
    head.asciiAt(0, "fLaC") -> "flac"
    head.asciiAt(0, "RIFF") && head.asciiAt(8, "WAVE") -> "wav"
    head.asciiAt(0, "OggS") -> "ogg"
    head.asciiAt(0, "DSD ") -> "dsf"
    head.asciiAt(0, "FRM8") -> "dff"
    head.asciiAt(0, "MAC ") -> "ape"
    head.asciiAt(0, "TTA1") -> "tta"
    head.asciiAt(0, "wvpk") -> "wv"
    head.asciiAt(0, "#!AMR") -> "amr"
    head.asciiAt(0, "#EXTM3U") || head.asciiAt(0, "<") -> null
    head.asciiAt(4, "ftyp") -> "m4a"
    head.asciiAt(0, "ID3") -> "mp3"
    head.size >= 2 && head[0].toInt() and 0xFF == 0xFF && head[1].toInt() and 0xE0 == 0xE0 -> "mp3"
    else -> when {
        contentType.isNullOrBlank() -> null
        contentType.contains("flac", true) -> "flac"
        contentType.contains("mpeg", true) || contentType.contains("mp3", true) -> "mp3"
        contentType.contains("mp4", true) || contentType.contains("m4a", true) || contentType.contains("aac", true) -> "m4a"
        contentType.contains("wav", true) -> "wav"
        contentType.contains("ogg", true) -> "ogg"
        contentType.contains("opus", true) -> "opus"
        contentType.contains("dsd", true) -> "dsf"
        else -> null
    }
}

private fun codecHint(head: ByteArray): String = when {
    head.containsAscii("alac") -> "alac"
    head.containsAscii("ec-3") -> "eac3"
    head.containsAscii("ac-3") -> "ac3"
    head.containsAscii("mp4a") -> "aac"
    head.containsAscii("OpusHead") -> "opus"
    head.containsAscii("vorbis") -> "vorbis"
    else -> ""
}

private fun ByteArray.asciiAt(offset: Int, text: String): Boolean {
    if (offset < 0 || offset + text.length > size) return false
    for (index in text.indices) {
        if (this[offset + index] != text[index].code.toByte()) return false
    }
    return true
}

private fun ByteArray.containsAscii(text: String): Boolean {
    if (text.isEmpty() || text.length > size) return false
    for (offset in 0..size - text.length) {
        if (asciiAt(offset, text)) return true
    }
    return false
}
