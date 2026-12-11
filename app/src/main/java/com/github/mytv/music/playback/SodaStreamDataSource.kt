package com.github.mytv.music.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import com.github.mytv.music.data.native.SodaProvider
import com.github.mytv.music.data.native.SodaStreaming
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * 汽水边下边解生成的增长文件读取器：文件里已经写好的部分直接读，
 * 还没下到的部分等 [SodaStreaming.Stream] 推进；下载失败/卡死时抛 IOException，
 * 让播放器走换源重试（[com.github.mytv.music.ui.MusicViewModel] 会改回整首下载）。
 *
 * 其余地址原样交给 [fallback]，不影响本地歌、WebDAV、B 站等已有数据源。
 */
@UnstableApi
internal class SodaStreamDataSourceFactory(
    private val fallback: DataSource.Factory,
) : DataSource.Factory {
    override fun createDataSource(): DataSource = SodaStreamDataSource(fallback.createDataSource())
}

@UnstableApi
private class SodaStreamDataSource(
    private val fallback: DataSource,
) : DataSource {
    private var stream: SodaStreaming.Stream? = null
    private var file: RandomAccessFile? = null
    private var position = 0L
    private var remaining = C.LENGTH_UNSET.toLong()
    private var openedUri: Uri = Uri.EMPTY
    private var opened = false

    override fun addTransferListener(transferListener: TransferListener) {
        fallback.addTransferListener(transferListener)
    }

    override fun open(dataSpec: DataSpec): Long {
        if (opened) {
            runCatching { file?.close() }
            file = null
            stream = null
            opened = false
        }
        val path = dataSpec.uri.path.orEmpty()
        val sodaStream = dataSpec.uri.scheme == "file" &&
            path.contains("/${SodaProvider.SODA_CACHE_DIR}/soda-stream-")
        if (!sodaStream) {
            opened = false
            return fallback.open(dataSpec)
        }
        opened = true
        openedUri = dataSpec.uri
        val resolved = SodaStreaming.streamFor(path)
            ?: throw IOException("汽水在线解密缓存不完整：$path")
        stream = resolved
        position = dataSpec.position
        val expected = (resolved.expectedSize - position).coerceAtLeast(0)
        remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            minOf(dataSpec.length, expected)
        } else {
            expected
        }
        file = RandomAccessFile(File(path), "r")
        return remaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!opened) return fallback.read(buffer, offset, length)
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        val resolved = stream ?: return C.RESULT_END_OF_INPUT
        resolved.await(position)
        val end = resolved.readableEnd(position)
        val want = minOf(
            length.toLong(),
            end - position,
            remaining,
            resolved.expectedSize - position,
        ).toInt()
        if (want <= 0) return C.RESULT_END_OF_INPUT
        val input = file ?: throw IOException("汽水在线解密文件已关闭")
        input.seek(position)
        val read = input.read(buffer, offset, want)
        if (read <= 0) throw IOException("汽水在线解密读取失败")
        position += read
        remaining -= read
        return read
    }

    override fun getUri(): Uri =
        if (opened) openedUri else runCatching { fallback.uri }.getOrNull() ?: Uri.EMPTY

    override fun getResponseHeaders(): Map<String, List<String>> =
        if (opened) emptyMap() else runCatching { fallback.responseHeaders }.getOrDefault(emptyMap())

    override fun close() {
        if (opened) {
            runCatching { file?.close() }
            file = null
            stream = null
            opened = false
        } else {
            fallback.close()
        }
    }
}
