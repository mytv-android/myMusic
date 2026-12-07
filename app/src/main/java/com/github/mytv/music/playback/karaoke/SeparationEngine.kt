package com.github.mytv.music.playback.karaoke

import android.content.Context
import android.os.Build
import android.os.Process
import com.github.mytv.music.AppLog
import com.github.mytv.music.separation.OrtBridge
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.TimeUnit
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream

/** 本机分离组件的安装状态。 */
sealed interface EngineState {
    data object NotInstalled : EngineState
    data class Downloading(val done: Long, val total: Long) : EngineState {
        val percent: Int get() = if (total <= 0) 0 else (done * 100 / total).toInt().coerceIn(0, 100)
    }
    data class Installed(val bytes: Long) : EngineState
    data class Failed(val reason: String) : EngineState
}

/**
 * 本机分离组件：ONNX Runtime（从 Maven 上的 onnxruntime-android AAR 里只取本机 ABI 那一个 .so，
 * 用 HTTP Range 读 zip 目录和那一项，不下整包）+ sherpa-onnx 转好的 Spleeter 2stems fp16 两个模型。
 * 全部放在应用私有目录，删掉组件就是删这个目录。
 */
internal object SeparationEngine {
    private const val ORT_VERSION = "1.22.0"
    private val ortUrls = listOf(
        "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/$ORT_VERSION/onnxruntime-android-$ORT_VERSION.aar",
        "https://maven.aliyun.com/repository/central/com/microsoft/onnxruntime/onnxruntime-android/$ORT_VERSION/onnxruntime-android-$ORT_VERSION.aar",
    )
    private val modelBases = listOf(
        "https://hf-mirror.com/csukuangfj/sherpa-onnx-spleeter-2stems-fp16/resolve/main/",
        "https://huggingface.co/csukuangfj/sherpa-onnx-spleeter-2stems-fp16/resolve/main/",
    )
    private val models = mapOf(
        "vocals.fp16.onnx" to 19_681_017L,
        "accompaniment.fp16.onnx" to 19_681_024L,
    )
    private const val RUNTIME = "libonnxruntime.so"
    private const val MARKER = "engine.ok"

    /** 下载总量估计（字节）：运行时压缩后约 6–8 MB + 两个模型。 */
    val estimatedBytes: Long = 7_500_000L + models.values.sum()

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun dir(context: Context): File = File(context.filesDir, "karaoke/engine")

    fun installedBytes(context: Context): Long? {
        val dir = dir(context)
        if (!File(dir, MARKER).exists()) return null
        val runtime = File(dir, RUNTIME)
        if (!runtime.exists()) return null
        var total = runtime.length()
        for ((name, size) in models) {
            val file = File(dir, name)
            if (file.length() != size) return null
            total += size
        }
        return total
    }

    private fun abi(): String {
        val list = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
        return list.firstOrNull { it in setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86") }
            ?: throw IOException("不支持的处理器架构：${Build.SUPPORTED_ABIS.joinToString()}")
    }

    /** 下载安装；[progress] 报已下字节 / 估计总量。被取消时抛 [InterruptedException] 或 IOException。 */
    fun install(context: Context, progress: (Long, Long) -> Unit, cancelled: () -> Boolean) {
        val dir = dir(context)
        dir.mkdirs()
        File(dir, MARKER).delete()
        var done = 0L
        val total = estimatedBytes
        val report: (Long) -> Unit = { delta ->
            done += delta
            progress(done, maxOf(total, done))
        }
        val runtime = File(dir, RUNTIME)
        if (!runtime.exists()) {
            val tmp = File(dir, "$RUNTIME.part")
            val entry = "jni/${abi()}/$RUNTIME"
            firstSuccess(ortUrls) { url -> RemoteZip.extract(client, url, entry, tmp, report, cancelled) }
            if (!tmp.renameTo(runtime)) throw IOException("无法保存运行时")
            runtime.setReadOnly()
        }
        for ((name, size) in models) {
            val file = File(dir, name)
            if (file.length() == size) {
                report(size)
                continue
            }
            val tmp = File(dir, "$name.part")
            firstSuccess(modelBases) { base -> download(base + name, tmp, report, cancelled) }
            if (tmp.length() != size) throw IOException("$name 大小不对：${tmp.length()}")
            file.delete()
            if (!tmp.renameTo(file)) throw IOException("无法保存 $name")
        }
        File(dir, MARKER).writeText(ORT_VERSION)
    }

    fun delete(context: Context) {
        release()
        dir(context).deleteRecursively()
    }

    private fun <T> firstSuccess(urls: List<String>, block: (String) -> T): T {
        var last: Exception? = null
        for (url in urls) {
            try {
                return block(url)
            } catch (error: InterruptedException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "下载失败 $url：${error.message}")
                last = error
            }
        }
        throw last ?: IOException("没有可用的下载地址")
    }

    private fun download(url: String, target: File, report: (Long) -> Unit, cancelled: () -> Boolean) {
        target.delete()
        val request = Request.Builder().url(url).header("User-Agent", "myMusic-Android").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("空响应")
            copy(body.byteStream(), target, report, cancelled)
        }
    }

    internal fun copy(input: InputStream, target: File, report: (Long) -> Unit, cancelled: () -> Boolean) {
        target.outputStream().buffered().use { out ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                if (cancelled()) throw InterruptedException("已取消")
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                report(read.toLong())
            }
        }
    }

    // ---- 推理 ----

    private var vocalsSession = 0L
    private var accompanimentSession = 0L

    /** 加载运行时和两个模型（只加载一次），返回分离器。 */
    @Synchronized
    fun open(context: Context): SpleeterDsp {
        val dir = dir(context)
        if (vocalsSession == 0L || accompanimentSession == 0L) {
            OrtBridge.load(File(dir, RUNTIME).absolutePath)?.let { throw IOException("加载运行时失败：$it") }
            val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
            val error = arrayOfNulls<String>(1)
            if (vocalsSession == 0L) {
                vocalsSession = OrtBridge.createSession(File(dir, "vocals.fp16.onnx").absolutePath, threads, error)
                if (vocalsSession == 0L) throw IOException("加载人声模型失败：${error[0]}")
            }
            if (accompanimentSession == 0L) {
                accompanimentSession = OrtBridge.createSession(File(dir, "accompaniment.fp16.onnx").absolutePath, threads, error)
                if (accompanimentSession == 0L) throw IOException("加载伴奏模型失败：${error[0]}")
            }
        }
        val vocals = vocalsSession
        val accompaniment = accompanimentSession
        return SpleeterDsp(
            vocals = { input, splits, output -> OrtBridge.run(vocals, input, splits, output)?.let { throw IOException(it) } },
            accompaniment = { input, splits, output ->
                OrtBridge.run(accompaniment, input, splits, output)?.let { throw IOException(it) }
            },
        )
    }

    @Synchronized
    fun release() {
        if (vocalsSession != 0L) OrtBridge.release(vocalsSession)
        if (accompanimentSession != 0L) OrtBridge.release(accompanimentSession)
        vocalsSession = 0L
        accompanimentSession = 0L
    }
}

/**
 * 只取远程 zip 里的一项：先用后缀 Range 取中央目录尾，再取中央目录、本地文件头和那一项的压缩数据。
 * 服务器不支持 Range 时退回整包流式读，找到那一项就停。
 */
internal object RemoteZip {
    private const val EOCD = 0x06054b50
    private const val CENTRAL = 0x02014b50

    fun extract(
        client: OkHttpClient,
        url: String,
        entry: String,
        target: File,
        report: (Long) -> Unit,
        cancelled: () -> Boolean,
    ) {
        val tail = range(client, url, "bytes=-65557")
        if (tail == null) {
            streamWhole(client, url, entry, target, report, cancelled)
            return
        }
        val (tailBytes, total) = tail
        val tailBuffer = ByteBuffer.wrap(tailBytes).order(ByteOrder.LITTLE_ENDIAN)
        var eocd = -1
        for (i in tailBytes.size - 22 downTo 0) {
            if (tailBuffer.getInt(i) == EOCD) {
                eocd = i
                break
            }
        }
        if (eocd < 0) throw IOException("不是 zip")
        val cdSize = tailBuffer.getInt(eocd + 12).toLong() and 0xffffffffL
        val cdOffset = tailBuffer.getInt(eocd + 16).toLong() and 0xffffffffL
        val tailStart = total - tailBytes.size
        val central = if (cdOffset >= tailStart) {
            tailBytes.copyOfRange((cdOffset - tailStart).toInt(), (cdOffset - tailStart + cdSize).toInt())
        } else {
            range(client, url, "bytes=$cdOffset-${cdOffset + cdSize - 1}")?.first ?: throw IOException("读不到目录")
        }
        val cd = ByteBuffer.wrap(central).order(ByteOrder.LITTLE_ENDIAN)
        var p = 0
        while (p + 46 <= central.size && cd.getInt(p) == CENTRAL) {
            val method = cd.getShort(p + 10).toInt() and 0xffff
            val compressed = cd.getInt(p + 20).toLong() and 0xffffffffL
            val nameLength = cd.getShort(p + 28).toInt() and 0xffff
            val extraLength = cd.getShort(p + 30).toInt() and 0xffff
            val commentLength = cd.getShort(p + 32).toInt() and 0xffff
            val localOffset = cd.getInt(p + 42).toLong() and 0xffffffffL
            val name = String(central, p + 46, nameLength, Charsets.UTF_8)
            if (name == entry) {
                val local = range(client, url, "bytes=$localOffset-${localOffset + 29}")?.first
                    ?: throw IOException("读不到文件头")
                val lb = ByteBuffer.wrap(local).order(ByteOrder.LITTLE_ENDIAN)
                val dataStart = localOffset + 30 + (lb.getShort(26).toInt() and 0xffff) + (lb.getShort(28).toInt() and 0xffff)
                val request = Request.Builder().url(url)
                    .header("Range", "bytes=$dataStart-${dataStart + compressed - 1}")
                    .header("User-Agent", "myMusic-Android")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (response.code != 206) throw IOException("HTTP ${response.code}")
                    val raw = response.body?.byteStream() ?: throw IOException("空响应")
                    // 进度按压缩后的字节报（和估计总量同口径）
                    val counting = object : java.io.FilterInputStream(raw) {
                        override fun read(): Int = super.read().also { if (it >= 0) report(1) }
                        override fun read(b: ByteArray, off: Int, len: Int): Int =
                            super.read(b, off, len).also { if (it > 0) report(it.toLong()) }
                    }
                    val stream = if (method == 8) InflaterInputStream(counting, Inflater(true), 64 * 1024) else counting
                    SeparationEngine.copy(stream, target, {}, cancelled)
                }
                return
            }
            p += 46 + nameLength + extraLength + commentLength
        }
        throw IOException("包里没有 $entry")
    }

    /** 返回 (内容, 文件总长)；服务器不支持 Range 时返回 null。 */
    private fun range(client: OkHttpClient, url: String, range: String): Pair<ByteArray, Long>? {
        val request = Request.Builder().url(url).header("Range", range).header("User-Agent", "myMusic-Android").build()
        client.newCall(request).execute().use { response ->
            if (response.code == 200) return null
            if (response.code != 206) throw IOException("HTTP ${response.code}")
            val total = response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
                ?: throw IOException("没有 Content-Range")
            return (response.body?.bytes() ?: ByteArray(0)) to total
        }
    }

    private fun streamWhole(
        client: OkHttpClient,
        url: String,
        entry: String,
        target: File,
        report: (Long) -> Unit,
        cancelled: () -> Boolean,
    ) {
        val request = Request.Builder().url(url).header("User-Agent", "myMusic-Android").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            ZipInputStream(response.body?.byteStream() ?: throw IOException("空响应")).use { zip ->
                while (true) {
                    if (cancelled()) throw InterruptedException("已取消")
                    val next = zip.nextEntry ?: break
                    if (next.name == entry) {
                        SeparationEngine.copy(zip, target, report, cancelled)
                        return
                    }
                }
            }
        }
        throw IOException("包里没有 $entry")
    }
}
