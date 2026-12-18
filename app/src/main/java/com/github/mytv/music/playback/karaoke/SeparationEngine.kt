package com.github.mytv.music.playback.karaoke

import android.content.Context
import android.os.Build
import android.os.Process
import com.github.mytv.music.AppLog
import com.github.mytv.music.data.GithubMirror
import com.github.mytv.music.data.GithubMirrors
import com.github.mytv.music.separation.OrtBridge
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.Inflater
import java.util.zip.InflaterInputStream
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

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
 * 一个 UVR MDX-Net 模型文件。参数按 UVR 的参数表 `model_data_new.json` 填（键是模型文件最后 10,240,000 字节的
 * md5），文件和 UVR 下载中心用的 TRvlvr/model_repo `all_public_uvr_models` 里的原件逐字节相同（[sha256]）。
 */
internal class MdxModel(
    val file: String,
    val bytes: Long,
    val sha256: String,
    /** 主输出是人声、另一路是伴奏；false 时主输出就是伴奏。 */
    val primaryIsVocals: Boolean,
    val config: MdxDsp.Config,
)

/**
 * 本机分离组件：ONNX Runtime（从 Maven 上的 onnxruntime-android AAR 里只取本机 ABI 那一个 .so，
 * 用 HTTP Range 读 zip 目录和那一项，不下整包）+ 设置里选的那个 UVR MDX-Net 模型。
 * 全部放在应用私有目录，删掉组件就是删这个目录。只在用户点下载时下载。
 */
internal object SeparationEngine {
    private const val ORT_VERSION = "1.22.0"
    private val ortUrls = listOf(
        "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/$ORT_VERSION/onnxruntime-android-$ORT_VERSION.aar",
        "https://maven.aliyun.com/repository/central/com/microsoft/onnxruntime/onnxruntime-android/$ORT_VERSION/onnxruntime-android-$ORT_VERSION.aar",
    )

    /** 模型原件先走 Hugging Face（国内用 hf-mirror），再走 UVR 的 GitHub 发布页（加速镜像在前、直连在后）。 */
    private val modelBases = listOf(
        "https://hf-mirror.com/nomadkaraoke/public_uvr_models/resolve/main/",
        "https://huggingface.co/nomadkaraoke/public_uvr_models/resolve/main/",
    )
    private const val MODEL_RELEASE = "https://github.com/TRvlvr/model_repo/releases/download/all_public_uvr_models/"

    /** 标准：UVR_MDXNET_9482（主输出人声，n_fft 6144，dim_f 2048，补偿 1.035）。 */
    private val standard = MdxModel(
        file = "UVR_MDXNET_9482.onnx",
        bytes = 29_704_436L,
        sha256 = "f4f365207c56deb115bceedff3ad8fe98a751c745f9e370cecec6226b8b47184",
        primaryIsVocals = true,
        config = MdxDsp.Config(nFft = 6144, dimF = 2048, compensate = 1.035f),
    )

    /** 高质量：UVR-MDX-NET-Inst_HQ_4（主输出伴奏，n_fft 5120，dim_f 2560，补偿 1.019）。 */
    private val highQuality = MdxModel(
        file = "UVR-MDX-NET-Inst_HQ_4.onnx",
        bytes = 59_074_342L,
        sha256 = "3c4b5b9b05090fdf238f38ba5046813982d50e2a652e9cb3324ea79720c3c9c8",
        primaryIsVocals = false,
        config = MdxDsp.Config(nFft = 5120, dimF = 2560, compensate = 1.019f),
    )

    const val SAMPLE_RATE = 44_100
    private const val RUNTIME = "libonnxruntime.so"

    /** 运行时压缩后约 6–8 MB。 */
    private const val RUNTIME_ESTIMATE = 7_500_000L
    private const val MARKER = "engine.ok"

    /** 运行时已经下好了（换模型时不用再下）；读写文件的地方顺手更新，界面上只读这个标记。 */
    @Volatile
    private var runtimeReady = false

    fun model(choice: SeparationModel): MdxModel = when (choice) {
        SeparationModel.Standard -> standard
        SeparationModel.HighQuality -> highQuality
    }

    private fun selected(): MdxModel = model(KaraokePrefs.state.value.separationModel)

    /** 下载总量估计（字节）：运行时（还没下过时）+ 设置里选的模型。 */
    val estimatedBytes: Long get() = (if (runtimeReady) 0L else RUNTIME_ESTIMATE) + selected().bytes

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun dir(context: Context): File = File(context.filesDir, "karaoke/engine")

    /** 运行时和设置里选的模型都装好了时返回占用的字节数。 */
    fun installedBytes(context: Context): Long? {
        val dir = dir(context)
        val runtime = File(dir, RUNTIME)
        runtimeReady = runtime.exists()
        if (!File(dir, MARKER).exists() || !runtime.exists()) return null
        val model = selected()
        if (File(dir, model.file).length() != model.bytes) return null
        return runtime.length() + model.bytes
    }

    /** [choice] 要用的运行时和模型都已经在本机：换成它不用下载。 */
    fun isComplete(context: Context, choice: SeparationModel): Boolean {
        val dir = dir(context)
        val model = model(choice)
        return File(dir, RUNTIME).exists() && File(dir, model.file).length() == model.bytes
    }

    private fun abi(): String {
        val list = if (Process.is64Bit()) Build.SUPPORTED_64_BIT_ABIS else Build.SUPPORTED_32_BIT_ABIS
        return list.firstOrNull { it in setOf("arm64-v8a", "armeabi-v7a", "x86_64", "x86") }
            ?: throw IOException("不支持的处理器架构：${Build.SUPPORTED_ABIS.joinToString()}")
    }

    /**
     * 下载安装运行时和设置里选的模型；装好后别的模型文件（换模型前的、旧版 Spleeter 的）删掉。
     * [progress] 报已下字节 / 估计总量。被取消时抛 [InterruptedException] 或 IOException。
     */
    fun install(context: Context, progress: (Long, Long) -> Unit, cancelled: () -> Boolean) {
        val dir = dir(context)
        dir.mkdirs()
        File(dir, MARKER).delete()
        val model = selected()
        val runtime = File(dir, RUNTIME)
        val modelFile = File(dir, model.file)
        var done = 0L
        val total = (if (runtime.exists()) 0L else RUNTIME_ESTIMATE) + model.bytes
        val report: (Long) -> Unit = { delta ->
            done += delta
            progress(done, maxOf(total, done))
        }
        if (!runtime.exists()) {
            val tmp = File(dir, "$RUNTIME.part")
            val entry = "jni/${abi()}/$RUNTIME"
            firstSuccess(ortUrls, report) { url, counted -> RemoteZip.extract(client, url, entry, tmp, counted, cancelled) }
            if (!tmp.renameTo(runtime)) throw IOException("无法保存运行时")
            runtime.setReadOnly()
        }
        runtimeReady = true
        if (modelFile.length() == model.bytes) {
            report(model.bytes)
        } else {
            val tmp = File(dir, "${model.file}.part")
            firstSuccess(modelUrls(context, model.file), report) { url, counted ->
                download(url, tmp, model.sha256, counted, cancelled)
            }
            if (tmp.length() != model.bytes) throw IOException("${model.file} 大小不对：${tmp.length()}")
            modelFile.delete()
            if (!tmp.renameTo(modelFile)) throw IOException("无法保存 ${model.file}")
        }
        dir.listFiles()?.forEach { file ->
            if (file.name != RUNTIME && file.name != model.file) file.delete()
        }
        File(dir, MARKER).writeText(ORT_VERSION)
    }

    fun delete(context: Context) {
        release()
        dir(context).deleteRecursively()
        runtimeReady = false
    }

    private fun modelUrls(context: Context, name: String): List<String> {
        val github = MODEL_RELEASE + name
        val mirrors = GithubMirrors.candidates(context, github, GithubMirror.Auto).mapNotNull { it.urlFor(github) }
        return (modelBases.map { it + name } + mirrors).distinct()
    }

    /** 按顺序试各个地址；一个地址失败时把它报过的进度退回去，免得重下时进度超过 100%。 */
    private fun <T> firstSuccess(urls: List<String>, report: (Long) -> Unit, block: (String, (Long) -> Unit) -> T): T {
        var last: Exception? = null
        for (url in urls) {
            var attempt = 0L
            try {
                return block(url) { delta ->
                    attempt += delta
                    report(delta)
                }
            } catch (error: InterruptedException) {
                throw error
            } catch (error: Exception) {
                AppLog.w("Karaoke", "下载失败 $url：${error.message}")
                report(-attempt)
                last = error
            }
        }
        throw last ?: IOException("没有可用的下载地址")
    }

    private fun download(url: String, target: File, sha256: String, report: (Long) -> Unit, cancelled: () -> Boolean) {
        target.delete()
        val request = Request.Builder().url(url).header("User-Agent", "myMusic-Android").build()
        val digest = MessageDigest.getInstance("SHA-256")
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body ?: throw IOException("空响应")
            copy(body.byteStream(), target, report, cancelled, digest)
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(sha256, ignoreCase = true)) {
            target.delete()
            throw IOException("校验不符：$actual")
        }
    }

    internal fun copy(
        input: InputStream,
        target: File,
        report: (Long) -> Unit,
        cancelled: () -> Boolean,
        digest: MessageDigest? = null,
    ) {
        target.outputStream().buffered().use { out ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                if (cancelled()) throw InterruptedException("已取消")
                val read = input.read(buffer)
                if (read < 0) break
                out.write(buffer, 0, read)
                digest?.update(buffer, 0, read)
                report(read.toLong())
            }
        }
    }

    // ---- 推理 ----

    /** 分离期间一直持有；释放会话要等它。先拿它再拿 [sessionLock]。 */
    private val runLock = Any()
    private val sessionLock = Any()
    private var session = 0L
    private var sessionFile = ""

    /** 删组件时置上：正在跑的分离尽快停，新的不再开始。 */
    @Volatile
    private var stopping = false

    /** 能用的模型：设置里选的；刚换了还没下载时先用本机已有的那个。 */
    private fun usable(context: Context): MdxModel {
        val dir = dir(context)
        return (listOf(selected()) + SeparationModel.entries.map(::model))
            .firstOrNull { File(dir, it.file).length() == it.bytes }
            ?: throw IOException("分离模型没装好")
    }

    /** 加载运行时和 [model] 的会话（换了模型才重建）。只在持有 [runLock] 时调。 */
    private fun session(context: Context, model: MdxModel): Long = synchronized(sessionLock) {
        if (session != 0L && sessionFile == model.file) return@synchronized session
        if (session != 0L) OrtBridge.release(session)
        session = 0L
        sessionFile = ""
        val dir = dir(context)
        OrtBridge.load(File(dir, RUNTIME).absolutePath)?.let { throw IOException("加载运行时失败：$it") }
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val error = arrayOfNulls<String>(1)
        val created = OrtBridge.createSession(File(dir, model.file).absolutePath, threads, error)
        if (created == 0L) throw IOException("加载分离模型失败：${error[0]}")
        session = created
        sessionFile = model.file
        created
    }

    /**
     * 分离整首：立体声伴奏和单声道人声按原曲的时间线（重采样到 44.1kHz）一路写进 [writer]，
     * 返回写进去的采样率；取消时返回 null（[writer] 由调用方收尾）。[progress] 报 0..1。
     * 同一时间只跑一首，后来的等前一首停下。
     */
    fun separate(
        context: Context,
        original: PcmFile,
        writer: StemCache.Writer,
        progress: (Float) -> Unit,
        cancelled: () -> Boolean,
    ): Int? = synchronized(runLock) {
        val stop = { stopping || cancelled() }
        if (stop()) return@synchronized null
        val model = usable(context)
        val handle = session(context, model)
        val config = model.config
        val shape = longArrayOf(1, 4, config.dimF.toLong(), config.dimT.toLong())
        val dsp = MdxDsp(config) { input, output ->
            OrtBridge.run(handle, input, shape, output, shape)?.let { throw IOException("分离推理失败：$it") }
        }
        val source = ResampledReader(original, SAMPLE_RATE)
        val vocal = FloatArray(config.chunk)
        // 一段推理要好几秒：另起线程盯着取消，取消了就让 ORT 当场停下（下一次推理开始时会清标记，所以一直置）
        val watcher = thread(name = "mdx-cancel", isDaemon = true) {
            try {
                while (true) {
                    if (stop()) OrtBridge.terminate(handle)
                    Thread.sleep(100)
                }
            } catch (_: InterruptedException) {
            }
        }
        try {
            val ok = dsp.separate(
                totalSamples = source.frames,
                reader = { start, count, left, right -> source.read(start, count, left, right) },
                writer = { primaryL, primaryR, secondaryL, secondaryR, count ->
                    if (model.primaryIsVocals) {
                        for (i in 0 until count) vocal[i] = (primaryL[i] + primaryR[i]) * 0.5f
                        writer.write(secondaryL, secondaryR, vocal, count)
                    } else {
                        for (i in 0 until count) vocal[i] = (secondaryL[i] + secondaryR[i]) * 0.5f
                        writer.write(primaryL, primaryR, vocal, count)
                    }
                },
                progress = { done, chunks -> progress(done.toFloat() / chunks) },
                cancelled = stop,
            )
            if (ok) SAMPLE_RATE else null
        } catch (error: IOException) {
            if (stop()) null else throw error
        } finally {
            watcher.interrupt()
            watcher.join()
        }
    }

    /** 停下正在跑的分离并释放会话。 */
    fun release() {
        stopping = true
        try {
            synchronized(sessionLock) { if (session != 0L) OrtBridge.terminate(session) }
            synchronized(runLock) {
                synchronized(sessionLock) {
                    if (session != 0L) OrtBridge.release(session)
                    session = 0L
                    sessionFile = ""
                }
            }
        } finally {
            stopping = false
        }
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
