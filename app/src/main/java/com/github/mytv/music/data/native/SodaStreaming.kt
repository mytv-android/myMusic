package com.github.mytv.music.data.native

import android.net.Uri
import com.github.mytv.music.AppLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.min

/**
 * 汽水加密整曲的边下边解边播。
 *
 * Media3 1.11 的 progressive MP4 extractor 不解析 `senc`（只有 fragmented MP4 解析），
 * 没法把 CENC 样本直接交给 DRM/MediaCodec 在线解；这里按原文件布局边下边解：
 * - 用 Range 只读几个顶层盒头，拿到 moov 与 mdat 的位置；
 * - 预读 moov 解析 stsz/senc 并修补 stsd（enca -> frma 原始编码）；
 * - 后台顺序下载，mdat 逐样本 AES-CTR 解密后写回同一偏移；
 * - 播放器通过 [com.github.mytv.music.playback.SodaStreamDataSource] 读取这个增长中的文件，
 *   读不到的区域阻塞等待，下载完就是普通明文 m4a。
 *
 * 任何结构不符合预期都抛异常，由 [SodaProvider.playableStream] 退回整首下载 + 解密。
 */
internal object SodaStreaming {
    private const val TAG = "Soda"
    private const val MAX_MOOV_BYTES = 16 * 1024 * 1024
    private const val MAX_BOXES = 128
    private const val CHUNK_BYTES = 64 * 1024

    /** 下载线程多久没有推进就认为卡死；播放侧等待读时按这个失败，触发整首下载兜底。 */
    private const val STALL_TIMEOUT_MS = 30_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val startLock = Mutex()
    private val entries = ConcurrentHashMap<String, Stream>()
    private val failedTracks = ConcurrentHashMap.newKeySet<String>()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            // 无损整曲顺序下载可能超过接口的 45/180 秒总超时；这里不设总超时
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** 探测盒头只读十几字节，不能让 CDN 卡住整次起播；长下载仍然走 [client]。 */
    private val probeClient: OkHttpClient by lazy {
        client.newBuilder().callTimeout(15, TimeUnit.SECONDS).build()
    }

    internal fun isFailed(trackId: String): Boolean =
        trackId.isNotBlank() && failedTracks.contains(trackId)

    internal fun markFailed(trackId: String) {
        if (trackId.isNotBlank()) failedTracks.add(trackId)
    }

    /**
     * 增长中的明文文件在播放线程与下载线程之间的协调器。
     * [contiguous] 是从文件头连续写完的字节数；[tailStart]/[tailEnd] 是 moov 在尾部时提前写好的区间。
     */
    internal class Stream(
        val file: File,
        val expectedSize: Long,
        tailStart: Long = Long.MAX_VALUE,
        tailEnd: Long = Long.MAX_VALUE,
        completed: Boolean = false,
    ) {
        private val lock = Object()
        @Volatile private var contiguous = if (completed) expectedSize else 0L
        @Volatile private var done = completed
        @Volatile private var failure: Throwable? = null
        @Volatile private var lastProgressNanos = System.nanoTime()
        @Volatile private var tailStart = tailStart
        @Volatile private var tailEnd = tailEnd

        val uri: String get() = Uri.fromFile(file).toString()

        fun advance(bytes: Long) {
            synchronized(lock) {
                if (bytes > contiguous) contiguous = min(bytes, expectedSize)
                lastProgressNanos = System.nanoTime()
                if (contiguous >= expectedSize) done = true
                lock.notifyAll()
            }
        }

        fun complete() {
            synchronized(lock) {
                contiguous = expectedSize
                done = true
                lastProgressNanos = System.nanoTime()
                lock.notifyAll()
            }
        }

        fun fail(error: Throwable) {
            synchronized(lock) {
                failure = error
                lock.notifyAll()
            }
        }

        fun isDone(): Boolean = done

        fun isFailed(): Boolean = failure != null

        /** 读到 [position] 是否有字节可读；没有就等下载推进，长时间没进展按失败处理。 */
        fun await(position: Long) {
            synchronized(lock) {
                while (true) {
                    failure?.let { throw IOException("汽水在线解密失败：${it.message}", it) }
                    if (position < contiguous || inTail(position) || position >= expectedSize || done) return
                    val idleMs = (System.nanoTime() - lastProgressNanos) / 1_000_000
                    if (idleMs > STALL_TIMEOUT_MS) {
                        throw IOException("汽水在线解密超时：${position}/${expectedSize}B")
                    }
                    lock.wait(200)
                }
            }
        }

        fun readableEnd(position: Long): Long = when {
            position < contiguous -> contiguous
            inTail(position) -> tailEnd
            else -> contiguous
        }

        private fun inTail(position: Long): Boolean =
            tailEnd > tailStart && position >= tailStart && position < tailEnd
    }

    /**
     * 准备一个增长中的明文文件并开始后台下载。返回可直接交给播放器的 file URI。
     * [playAuth] 只在这个进程内使用，不写入 Song.extra / 数据库。
     */
    internal suspend fun start(
        url: String,
        playAuth: String,
        trackId: String,
        format: String,
        bitrate: Int,
        sizeHint: Long,
        preview: Boolean,
        workDir: File,
        userAgent: String,
    ): String = startLock.withLock {
        val extension = format.trim().lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "m4a" }
        val probe = withContext(Dispatchers.IO) { probeStream(url, userAgent) }
        val total = probe.total.takeIf { it > 0 } ?: sizeHint
        if (total <= 0) throw IllegalStateException("汽水流长度未知")

        val dir = File(workDir, SodaProvider.SODA_CACHE_DIR).apply { mkdirs() }
        val marker = if (preview) "preview-" else ""
        val name = "soda-stream-$trackId-$marker$total-$bitrate.$extension"
        val file = File(dir, name)
        val path = file.absolutePath

        entries[path]?.let { existing ->
            if (!existing.isFailed() || existing.isDone()) return existing.uri
            entries.remove(path)
            file.delete()
        }
        if (file.isFile && file.length() == total) {
            file.setLastModified(System.currentTimeMillis())
            val completed = Stream(file, total, completed = true)
            entries[path] = completed
            pruneCache(dir, file)
            return completed.uri
        }
        if (file.exists()) file.delete()

        val boxes = withContext(Dispatchers.IO) { findTopLevelBoxes(url, userAgent, total, probe.head) }
        val moov = boxes.moov ?: throw IllegalStateException("汽水流没有 moov")
        val mdat = boxes.mdat ?: throw IllegalStateException("汽水流没有 mdat")
        if (moov.size <= 8 || moov.size > MAX_MOOV_BYTES) {
            throw IllegalStateException("汽水 moov 大小异常 ${moov.size}")
        }
        if (mdat.headerSize >= mdat.size) throw IllegalStateException("汽水 mdat 大小异常 ${mdat.size}")

        val moovBytes = withContext(Dispatchers.IO) {
            fetchRange(url, userAgent, moov.offset, moov.size.toInt())
        }
        val header = SodaDecrypt.parseCencHeader(moovBytes, playAuth)
        val scheme = header.scheme
        if (scheme.isNotEmpty() && scheme != "cenc") {
            throw IllegalStateException("汽水加密方案 $scheme 暂不支持在线解密")
        }
        val payloadStart = mdat.offset + mdat.headerSize
        val payloadEnd = min(mdat.offset + mdat.size, total)
        val payloadSize = payloadEnd - payloadStart
        if (payloadSize <= 0) throw IllegalStateException("汽水 mdat 长度异常")
        val sampleSizeSum = header.sampleSizes.sumOf { it.toLong() }
        if (sampleSizeSum != payloadSize) {
            throw IllegalStateException("汽水样本长度与 mdat 不一致 $sampleSizeSum/$payloadSize")
        }

        val patchOffset = header.stsdPatch?.let { (offset, _) -> moov.offset + offset }
        val patchBytes = header.stsdPatch?.second
        val tailStart = if (moov.offset > 0) moov.offset else Long.MAX_VALUE
        val tailEnd = if (tailStart == Long.MAX_VALUE) Long.MAX_VALUE else min(moov.offset + moov.size, total)
        // 播放器可能马上来 open，文件必须先存在；即使 moov 在头部、还没开始下载也不能是空的
        if (!file.exists()) file.createNewFile()
        val stream = Stream(file, total, tailStart, tailEnd)
        entries[path] = stream
        pruneCache(dir, file)

        // moov 在尾部时先写好，播放器才能在 mdat 还没下完时解析轨道表
        if (tailStart != Long.MAX_VALUE && patchBytes != null) {
            withContext(Dispatchers.IO) {
                val copied = moovBytes.copyOf()
                val (offset, replacement) = header.stsdPatch!!
                if (offset >= 0 && offset + replacement.size <= copied.size) {
                    replacement.copyInto(copied, offset)
                }
                RandomAccessFile(file, "rw").use { out ->
                    out.seek(moov.offset)
                    out.write(copied)
                }
            }
        } else if (tailStart != Long.MAX_VALUE) {
            withContext(Dispatchers.IO) {
                RandomAccessFile(file, "rw").use { out ->
                    out.seek(moov.offset)
                    out.write(moovBytes)
                }
            }
        }

        scope.launch {
            downloadAndDecrypt(
                url = url,
                userAgent = userAgent,
                file = file,
                stream = stream,
                header = header,
                payloadStart = payloadStart,
                payloadEnd = payloadEnd,
                expectedSize = total,
                patchOffset = patchOffset,
                patchBytes = patchBytes,
            )
        }
        AppLog.i(
            TAG,
            "在线解密开始 track=$trackId 大小=${total}B 样本=${header.sampleSizes.size} " +
                "方案=${scheme.ifEmpty { "cenc" }} moov=${moov.offset}" +
                if (tailStart != Long.MAX_VALUE) "(尾部)" else "",
        )
        stream.uri
    }

    /** 边下边解文件同样算进汽水缓存预算；正在下载的和最新两份不删（通常是正在播/预载的）。 */
    private fun pruneCache(dir: File?, current: File) {
        if (dir == null) return
        val protectedPaths = entries.values.filter { !it.isDone() }
            .mapTo(mutableSetOf()) { it.file.absolutePath }
        protectedPaths += current.absolutePath
        dir.listFiles()?.filter { it.isFile }
            ?.sortedByDescending { it.lastModified() }
            ?.take(2)
            ?.forEach { protectedPaths += it.absolutePath }
        SodaProvider.pruneSodaCache(dir, protectedPaths)
    }

    internal fun streamFor(path: String): Stream? {
        entries[path]?.let { return it }
        val file = File(path)
        if (!file.isFile) return null
        val expected = expectedSizeFromName(file.name) ?: return null
        if (file.length() != expected) return null
        return Stream(file, expected, completed = true).also { entries[path] = it }
    }

    /** 从缓存文件名读原始（加密）字节数；与 findCachedFile 的完整性判断共用同一套命名。 */
    internal fun expectedSizeFromName(name: String): Long? {
        val parts = name.substringBeforeLast('.').split('-')
        if (parts.size < 4) return null
        return parts[parts.size - 2].toLongOrNull()?.takeIf { it > 0 }
    }

    private fun downloadAndDecrypt(
        url: String,
        userAgent: String,
        file: File,
        stream: Stream,
        header: SodaDecrypt.SodaCencHeader,
        payloadStart: Long,
        payloadEnd: Long,
        expectedSize: Long,
        patchOffset: Long?,
        patchBytes: ByteArray?,
    ) {
        var out: RandomAccessFile? = null
        try {
            val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
            client.newCall(request).execute().use { response ->
                if (response.code != 200 && response.code != 206) {
                    throw IOException("汽水流下载 HTTP ${response.code}")
                }
                val input = response.body?.byteStream() ?: throw IOException("汽水流下载响应为空")
                out = RandomAccessFile(file, "rw")
                val writer = Writer(
                    out = out,
                    header = header,
                    payloadStart = payloadStart,
                    payloadEnd = payloadEnd,
                    expectedSize = expectedSize,
                    patchOffset = patchOffset,
                    patchBytes = patchBytes,
                    onProgress = stream::advance,
                )
                val chunk = ByteArray(CHUNK_BYTES)
                while (true) {
                    val read = input.read(chunk)
                    if (read < 0) break
                    if (read == 0) continue
                    writer.write(chunk, 0, read)
                }
                writer.finish()
                stream.complete()
                file.setLastModified(System.currentTimeMillis())
                pruneCache(file.parentFile, file)
                AppLog.i(TAG, "在线解密完成 ${file.name} 大小=$expectedSize")
            }
        } catch (error: Throwable) {
            if (error is CancellationException) throw error
            AppLog.w(TAG, "在线解密失败 ${file.name}：${error.message}")
            stream.fail(error)
            runCatching { file.delete() }
        } finally {
            runCatching { out?.close() }
        }
    }

    /**
     * 顺序写入增长中的明文文件：头部原样（stsd 的 enca 换成原始编码），mdat 逐样本解密。
     * 抽出来是为了能用合成 MP4 在单测里逐字节对照 [SodaDecrypt.decryptAudio]。
     */
    internal class Writer(
        private val out: RandomAccessFile,
        private val header: SodaDecrypt.SodaCencHeader,
        private val payloadStart: Long,
        private val payloadEnd: Long,
        private val expectedSize: Long,
        private val patchOffset: Long?,
        private val patchBytes: ByteArray?,
        private val onProgress: (Long) -> Unit,
    ) {
        private val sampleSizes = header.sampleSizes
        private var sampleIndex = 0
        private var sampleStart = payloadStart
        private var sampleFilled = 0
        private var sampleBuffer = ByteArray(sampleSizes.getOrElse(0) { 0 })
        private var cursor = 0L

        fun write(chunk: ByteArray, offset: Int, length: Int) {
            var index = offset
            val end = offset + length
            while (index < end) {
                when {
                    cursor < payloadStart -> {
                        val take = min(end - index, (payloadStart - cursor).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                        writePatched(cursor, chunk, index, take)
                        index += take
                        cursor += take
                        onProgress(cursor)
                    }

                    cursor < payloadEnd -> {
                        while (sampleIndex < sampleSizes.size && sampleSizes[sampleIndex] <= 0) {
                            sampleIndex++
                        }
                        val size = sampleSizes.getOrNull(sampleIndex)
                        if (size == null) {
                            // 样本表已走完：剩下的按尾部字节原样写（正常不会出现）
                            val take = min(end - index, (payloadEnd - cursor).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                            writePatched(cursor, chunk, index, take)
                            index += take
                            cursor += take
                            onProgress(cursor)
                        } else {
                            if (sampleFilled == 0) sampleStart = cursor
                            val need = size - sampleFilled
                            val take = min(end - index, need)
                            chunk.copyInto(sampleBuffer, sampleFilled, index, index + take)
                            sampleFilled += take
                            index += take
                            cursor += take
                            if (sampleFilled == size) {
                                val sample = header.sencSamples.getOrNull(sampleIndex)
                                val plain = if (sample != null) {
                                    SodaDecrypt.decryptCencSample(header.key, sampleBuffer, sample)
                                } else {
                                    sampleBuffer
                                }
                                out.seek(sampleStart)
                                out.write(plain)
                                sampleStart += size
                                sampleIndex++
                                sampleFilled = 0
                                sampleBuffer = ByteArray(sampleSizes.getOrElse(sampleIndex) { 0 })
                                onProgress(sampleStart)
                            }
                        }
                    }

                    else -> {
                        val take = min(end - index, (expectedSize - cursor).coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                        if (take <= 0) {
                            index = end
                            continue
                        }
                        writePatched(cursor, chunk, index, take)
                        index += take
                        cursor += take
                        onProgress(cursor)
                    }
                }
            }
        }

        fun finish() {
            if (cursor < expectedSize) {
                throw IOException("汽水流下载不完整：$cursor/$expectedSize")
            }
            if (sampleIndex != sampleSizes.size || sampleStart != payloadEnd) {
                throw IOException("汽水流样本不完整：$sampleIndex/${sampleSizes.size}")
            }
        }

        /** 写一段原样字节；`stsd` 的 enca 补丁落在这一段里时按原始编码替换。 */
        private fun writePatched(
            fileOffset: Long,
            source: ByteArray,
            sourceOffset: Int,
            length: Int,
        ) {
            if (length <= 0) return
            out.seek(fileOffset)
            if (patchOffset == null || patchBytes == null) {
                out.write(source, sourceOffset, length)
                return
            }
            val writeStart = fileOffset
            val writeEnd = fileOffset + length
            val patchStart = patchOffset
            val patchEnd = patchOffset + patchBytes.size
            if (patchEnd <= writeStart || patchStart >= writeEnd) {
                out.write(source, sourceOffset, length)
                return
            }
            var position = writeStart
            var index = sourceOffset
            val beforeEnd = min(writeEnd, maxOf(writeStart, patchStart))
            if (beforeEnd > position) {
                val count = (beforeEnd - position).toInt()
                out.write(source, index, count)
                index += count
                position += count
            }
            val overlapEnd = min(writeEnd, patchEnd)
            if (overlapEnd > position) {
                val patchFrom = (position - patchStart).toInt()
                val count = (overlapEnd - position).toInt()
                out.write(patchBytes, patchFrom, count)
                index += count
                position += count
            }
            if (writeEnd > position) {
                out.write(source, index, (writeEnd - position).toInt())
            }
        }
    }

    private data class Probe(val total: Long, val head: ByteArray)

    private fun probeStream(url: String, userAgent: String): Probe {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Range", "bytes=0-15")
            .build()
        probeClient.newCall(request).execute().use { response ->
            if (response.code != 200 && response.code != 206) {
                throw IOException("汽水流读取 HTTP ${response.code}")
            }
            val total = responseTotal(response) ?: -1L
            val input = response.body?.byteStream()
            val head = input?.let { readAtMost(it, 16) } ?: ByteArray(0)
            return Probe(total, head)
        }
    }

    private fun responseTotal(response: Response): Long? {
        response.header("Content-Range")?.let { header ->
            header.substringAfterLast('/', "").trim().toLongOrNull()?.let { return it }
        }
        if (response.code == 200) return response.header("Content-Length")?.toLongOrNull()
        return null
    }

    private data class BoxInfo(val offset: Long, val size: Long, val headerSize: Int, val type: String)

    private data class Boxes(val moov: BoxInfo?, val mdat: BoxInfo?)

    /** 只读盒头，不用下载 mdat；普通汽水文件通常 3–4 个小请求就能定位 moov。 */
    private fun findTopLevelBoxes(url: String, userAgent: String, total: Long, head: ByteArray): Boxes {
        var offset = 0L
        var moov: BoxInfo? = null
        var mdat: BoxInfo? = null
        repeat(MAX_BOXES) {
            if (offset >= total) return Boxes(moov, mdat)
            val want = minOf(16L, total - offset).toInt()
            val header = if (offset == 0L && head.size >= want) {
                head.copyOf(want)
            } else {
                fetchRange(url, userAgent, offset, want)
            }
            if (header.size < 8) return Boxes(moov, mdat)
            val size32 = readU32(header, 0)
            var size = size32
            var headerSize = 8
            when {
                size32 == 1L -> {
                    if (header.size < 16) throw IOException("汽水流盒头不完整")
                    size = readU64(header, 8)
                    headerSize = 16
                }
                size32 == 0L -> size = total - offset
            }
            if (size < headerSize || size <= 0 || offset + size > total) {
                throw IllegalStateException("汽水流盒结构异常 offset=$offset size=$size total=$total")
            }
            val type = String(header, 4, 4, Charsets.ISO_8859_1)
            val info = BoxInfo(offset, size, headerSize, type)
            if (type == "moov" && moov == null) moov = info
            if (type == "mdat" && mdat == null) mdat = info
            if (moov != null && mdat != null) return Boxes(moov, mdat)
            offset += size
        }
        return Boxes(moov, mdat)
    }

    private fun fetchRange(url: String, userAgent: String, start: Long, length: Int): ByteArray {
        val end = start + length - 1
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent)
            .header("Range", "bytes=$start-$end")
            .build()
        probeClient.newCall(request).execute().use { response ->
            if (response.code == 200 && start > 0) {
                throw IllegalStateException("汽水 CDN 不支持 Range，无法在线解密")
            }
            if (response.code != 200 && response.code != 206) {
                throw IOException("汽水流读取 HTTP ${response.code}")
            }
            val input = response.body?.byteStream() ?: throw IOException("汽水流读取为空")
            val bytes = readAtMost(input, length)
            if (bytes.size < length) throw IOException("汽水流读取不完整 ${bytes.size}/$length")
            return bytes
        }
    }

    private fun readAtMost(input: InputStream, length: Int): ByteArray {
        val out = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = input.read(out, read, length - read)
            if (count < 0) break
            read += count
        }
        return if (read == length) out else out.copyOf(read)
    }

    private fun readU32(data: ByteArray, offset: Int): Long =
        ((data[offset].toLong() and 0xff) shl 24) or
            ((data[offset + 1].toLong() and 0xff) shl 16) or
            ((data[offset + 2].toLong() and 0xff) shl 8) or
            (data[offset + 3].toLong() and 0xff)

    private fun readU64(data: ByteArray, offset: Int): Long {
        var value = 0L
        for (index in 0 until 8) {
            value = (value shl 8) or (data[offset + index].toLong() and 0xff)
        }
        return value
    }
}
