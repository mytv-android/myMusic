package com.github.mytv.music.data.local

import android.annotation.TargetApi
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
import java.io.OutputStream

/**
 * 把已下载的音频（连同同名 .lrc）复制一份到公共 Download/myMusic，给别的播放器或电脑拷走用。
 * 应用内那份照旧留在私有目录，离线播放和占用统计不受影响。
 * Android 10 起走 MediaStore，不要任何权限；更早的系统写公共目录，调用方先申请 WRITE_EXTERNAL_STORAGE。
 */
object DownloadExport {
    /** 公共目录里的文件夹名（Download/myMusic）。 */
    const val FOLDER = "myMusic"

    /** 导出文本（听歌统计的 JSON / CSV）到 Download/myMusic，同名文件直接替换。 */
    fun exportText(context: Context, name: String, mime: String, text: String) {
        putFile(context, name, mime) { output -> output.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** 同名文件直接替换，重复导出不会叠出“文件 (1)”；音频文件已不在时抛异常。 */
    fun export(context: Context, audio: File) {
        if (!audio.isFile) error("本地文件已不存在")
        putFile(context, audio.name, mimeOf(audio.name)) { output -> audio.inputStream().use { it.copyTo(output, 256 * 1024) } }
        // 封面和歌词各存各的：缺哪一样都不拦着另一样，封面文件名跟音频基础名一致
        DownloadCover.sidecarOf(audio)?.let { cover ->
            putFile(context, cover.name, mimeOf(cover.name)) { output -> cover.inputStream().use { it.copyTo(output, 256 * 1024) } }
        }
        LocalLrc.readSidecar(audio)?.let { lyric ->
            putFile(context, LocalLrc.sidecarName(audio.name), "application/octet-stream") { output -> output.write(lyric.toByteArray(Charsets.UTF_8)) }
        }
    }

    /**
     * 封面单独存进相册 Pictures/myMusic：跟音频下载完全无关，没下过的歌也能只存封面。
     * Android 10 起走 MediaStore，不要权限；更早的系统写公共目录，调用方先申请 WRITE_EXTERNAL_STORAGE。
     */
    fun exportImage(context: Context, name: String, bytes: ByteArray) {
        val mime = mimeOf(name)
        if (Build.VERSION.SDK_INT >= 29) {
            putMedia(context, MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), "${Environment.DIRECTORY_PICTURES}/$FOLDER", name, mime) { it.write(bytes) }
            return
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), FOLDER).apply { mkdirs() }
        val file = File(dir, name)
        file.outputStream().use { it.write(bytes) }
        MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(mime), null)
    }

    private fun putFile(context: Context, name: String, mime: String, write: (OutputStream) -> Unit) {
        if (Build.VERSION.SDK_INT >= 29) {
            putMedia(context, MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), "${Environment.DIRECTORY_DOWNLOADS}/$FOLDER", name, mime, write)
            return
        }
        @Suppress("DEPRECATION")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER).apply { mkdirs() }
        val file = File(dir, name)
        file.outputStream().use(write)
        MediaScannerConnection.scanFile(context, arrayOf(file.path), arrayOf(mime), null)
    }

    @TargetApi(29)
    private fun putMedia(context: Context, collection: Uri, relative: String, name: String, mime: String, write: (OutputStream) -> Unit) {
        val resolver = context.contentResolver
        // 先删同名旧文件：只删得掉自己导出过的，删不掉（换过设备/重装后归属丢失）就让系统另起名字
        runCatching {
            resolver.query(
                collection,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND ${MediaStore.MediaColumns.DISPLAY_NAME} = ?",
                arrayOf("$relative/", name),
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) {
                    resolver.delete(ContentUris.withAppendedId(collection, cursor.getLong(0)), null, null)
                }
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("无法写入 $relative")
        try {
            resolver.openOutputStream(uri)?.use(write) ?: error("无法写入 $relative")
        } catch (error: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
    }

    private fun mimeOf(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
    }
}
