package com.github.mytv.music.data.local

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.github.mytv.music.AppLog
import java.io.File

/**
 * 「用 myMusic 打开」从外部进来的音频文件：文件名、大小、复制到应用私有目录。
 *
 * 外部应用给的 content uri 多半带不了持久授权（文件管理器很少带
 * `FLAG_GRANT_PERSISTABLE_URI_PERMISSION`），扫描和播放都可能在下一次读时被拒，所以整份复制到
 * `files/opened` 再登记，和系统授权、文件搬没搬走都无关。内容指纹照旧按首尾 64KB 算，所以同一个文件
 * 从两个地方打开只会留一份。
 */
internal object LocalOpenedFiles {
    private const val DIR = "opened"

    /** 显示名拿不到时（个别内容提供方不给 DISPLAY_NAME）退回路径最后一段。 */
    fun displayName(context: Context, uri: Uri): String {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else "" }
        }.getOrNull().orEmpty()
        return queried.ifBlank { uri.lastPathSegment?.substringAfterLast('/').orEmpty() }
    }

    /** 大小：先问提供方，问不到就打开文件描述符看；都拿不到返回 0（调用方据此判失败）。 */
    fun size(context: Context, uri: Uri): Long {
        val queried = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getLong(0) else 0L }
        }.getOrNull() ?: 0L
        if (queried > 0L) return queried
        return runCatching {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize.takeIf { size -> size >= 0 } } ?: 0L
        }.getOrDefault(0L)
    }

    /** 记录里的副本还在、大小没变才算能直接用；文件被清掉就重新复制。 */
    fun usable(path: String, size: Long): Boolean =
        path.isNotBlank() && runCatching { val file = File(path); file.isFile && file.length() == size }.getOrDefault(false)

    /**
     * 复制 [uri] 到 `files/opened`，返回绝对路径。先写 `.tmp` 再改名：复制到一半被打断不会留下半个文件
     * 被当成能播的歌。
     */
    fun copy(context: Context, uri: Uri, localId: String, extension: String): String {
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        // 身份串只取十六进制字符：同步数据哪怕被带坏也拼不出跳出目录的路径（同 LocalMetadata.saveCover）
        val hex = localId.removePrefix(LocalIdentity.PREFIX).filter { it in '0'..'9' || it in 'a'..'f' }.take(32)
        val name = if (hex.isEmpty()) "opened-${System.currentTimeMillis()}" else hex
        val target = File(dir, "$name.$extension")
        if (target.isFile && target.length() > 0L) return target.absolutePath
        val partial = File(dir, "$name.$extension.tmp")
        runCatching { dir.listFiles { file -> file.name.endsWith(".tmp") }?.forEach(File::delete) }
        val bytes = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                partial.outputStream().use { output -> input.copyTo(output, DEFAULT_BUFFER_SIZE) }
                partial.length()
            }
        }.getOrNull() ?: 0L
        if (bytes <= 0L) {
            partial.delete()
            throw IllegalStateException("无法读取这个音频文件")
        }
        if (!partial.renameTo(target)) {
            partial.copyTo(target, overwrite = true)
            partial.delete()
        }
        AppLog.i("LocalMusic", "打开外部音频：${target.name}（${bytes / 1024} KB）")
        return target.absolutePath
    }

    /** 扩展名：先看文件名，没有就从标签里的 MIME 反推（`audio/mpeg` → `mp3`）。 */
    fun extensionOf(displayName: String, mimeType: String): String {
        val fromName = displayName.substringAfterLast('.', "").lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
        if (fromName.length in 1..5) return fromName
        return when (mimeType.lowercase()) {
            "audio/mpeg", "audio/mp3" -> "mp3"
            "audio/mp4", "audio/mp4a-latm", "audio/aac" -> "m4a"
            "audio/flac" -> "flac"
            "audio/ogg" -> "ogg"
            "audio/x-wav", "audio/vnd.wave", "audio/wav" -> "wav"
            "audio/webm" -> "weba"
            else -> "audio"
        }
    }

    /** MIME 拿不到时按扩展名补一个，本地音乐页和系统播放按它认格式。 */
    fun mimeOf(extension: String): String = when (extension) {
        "mp3" -> "audio/mpeg"
        "m4a", "aac" -> "audio/mp4"
        "flac" -> "audio/flac"
        "ogg", "oga" -> "audio/ogg"
        "wav" -> "audio/x-wav"
        "weba" -> "audio/webm"
        else -> "audio/*"
    }
}
