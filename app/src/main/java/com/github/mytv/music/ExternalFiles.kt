package com.github.mytv.music

import android.content.Intent
import android.net.Uri

/**
 * 「用 myMusic 打开」/「分享到 myMusic」进来的文件分三种，各自接应用里已有的那条路：
 * 音频 → 复制进应用私有目录当本地歌起播；歌单文件 → 文件导入面板；音源脚本 → 自定义音源导入。
 *
 * 文件管理器和别的应用给的 MIME 常常是 `application/octet-stream`，所以一律按扩展名 + MIME 双重认；
 * 认不出的返回 null，交给系统的「打开方式」列表，不弹错误。
 */
sealed interface ExternalOpen {
    /** 一个或多个音频文件：第一个起播，其余排进队列。 */
    data class Audio(val uris: List<Uri>) : ExternalOpen

    /** 歌单文件（本应用歌单、整库备份、洛雪 .lxmc / .json），走文件导入。 */
    data class Playlist(val uri: Uri) : ExternalOpen

    /** 自定义音源脚本（.js），直接导入。 */
    data class Source(val uri: Uri) : ExternalOpen
}

object ExternalFiles {
    /** 认得的音频扩展名：文件管理器按内容猜 MIME 猜错时按扩展名兜。 */
    private val AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "aac", "flac", "wav", "ogg", "oga", "opus", "weba", "webm",
        "wma", "ape", "dff", "dsf", "aiff", "aif", "amr", "ac3", "mka", "mp2", "mpga",
    )
    private val PLAYLIST_EXTENSIONS = setOf("lxmc", "json")
    private val SOURCE_EXTENSIONS = setOf("js")

    /** 从 Intent 里认出文件；不是能处理的类型返回 null。 */
    fun read(intent: Intent?): ExternalOpen? {
        val uris = urisOf(intent) ?: return null
        if (uris.isEmpty()) return null
        val type = intent?.type.orEmpty().lowercase()
        val kinds = uris.map { kindOf(it, type) }
        // 混着不同类型时只按第一种处理：分享面板一次选多种类很少见，安静处理比报错好
        val kind = kinds.firstOrNull() ?: return null
        return when (kind) {
            ExternalKind.Audio -> ExternalOpen.Audio(uris.take(MAX_AUDIO_FILES))
            ExternalKind.Playlist -> ExternalOpen.Playlist(uris.first())
            ExternalKind.Source -> ExternalOpen.Source(uris.first())
            ExternalKind.Unknown -> null
        }
    }

    /** VIEW 的 data、SEND / SEND_MULTIPLE 的 EXTRA_STREAM。 */
    private fun urisOf(intent: Intent?): List<Uri>? = when (intent?.action) {
        Intent.ACTION_VIEW -> listOfNotNull(intent.data)
        Intent.ACTION_SEND -> listOfNotNull(extrasUri(intent))
        Intent.ACTION_SEND_MULTIPLE -> extrasUris(intent)
        else -> null
    }

    private fun extrasUri(intent: Intent): Uri? =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM) as? Uri
        }

    private fun extrasUris(intent: Intent): List<Uri> =
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            @Suppress("DEPRECATION") intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }

    private fun kindOf(uri: Uri, type: String): ExternalKind {
        val name = uri.lastPathSegment.orEmpty().lowercase()
        val extension = name.substringAfterLast('.', "").lowercase()
        return when {
            type.startsWith("audio/") -> ExternalKind.Audio
            extension in AUDIO_EXTENSIONS -> ExternalKind.Audio
            extension in PLAYLIST_EXTENSIONS -> ExternalKind.Playlist
            extension in SOURCE_EXTENSIONS -> ExternalKind.Source
            else -> ExternalKind.Unknown
        }
    }

    /** 一次最多起播这么多：一次分享上百首要把队列和通知都撑爆。 */
    private const val MAX_AUDIO_FILES = 50
}

private enum class ExternalKind { Audio, Playlist, Source, Unknown }
