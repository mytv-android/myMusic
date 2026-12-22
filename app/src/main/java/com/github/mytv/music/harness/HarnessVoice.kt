package com.github.mytv.music.harness

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/** 系统语音识别：只把转写文本写进输入框，录音文件不落盘、不直接发送。 */
class HarnessSpeechRecognizer(private val context: Context) {
    var onPartial: ((String) -> Unit)? = null
    var onFinal: ((String) -> Unit)? = null
    var onError: ((String) -> Unit)? = null
    var onEnd: (() -> Unit)? = null

    private var recognizer: SpeechRecognizer? = null
    private var listening = false

    val available: Boolean get() = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false)

    fun start() {
        if (listening) return
        if (!available) {
            onError?.invoke("这台设备没有系统语音识别，请直接打字")
            onEnd?.invoke()
            return
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            onError?.invoke("需要麦克风权限才能语音输入")
            onEnd?.invoke()
            return
        }
        val created = recognizer ?: runCatching { SpeechRecognizer.createSpeechRecognizer(context) }.getOrNull()
        if (created == null) {
            onError?.invoke("语音识别启动失败")
            onEnd?.invoke()
            return
        }
        recognizer = created
        created.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {
                val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotBlank()) onPartial?.invoke(text)
            }
            override fun onResults(results: Bundle?) {
                listening = false
                val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()?.trim().orEmpty()
                if (text.isNotBlank()) onFinal?.invoke(text) else onError?.invoke("没有识别到内容")
                onEnd?.invoke()
            }
            override fun onError(error: Int) {
                listening = false
                onError?.invoke(speechErrorText(error))
                onEnd?.invoke()
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
        }
        runCatching { created.startListening(intent) }
            .onFailure { onError?.invoke("语音识别启动失败"); onEnd?.invoke() }
            .onSuccess { listening = true }
    }

    fun stop() {
        runCatching { recognizer?.stopListening() }
    }

    fun cancel() {
        listening = false
        runCatching { recognizer?.cancel() }
    }

    fun destroy() {
        listening = false
        runCatching { recognizer?.destroy() }
        recognizer = null
    }

    private fun speechErrorText(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH -> "没有听清，再说一次试试"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没有听到说话"
        SpeechRecognizer.ERROR_AUDIO -> "录音出错"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "需要麦克风权限"
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
        SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "系统语音识别服务暂时不可用"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "识别还没结束，请稍等"
        SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "请求太频繁，请稍后再试"
        else -> "语音识别未完成"
    }
}

data class WavRecording(val bytes: ByteArray, val durationMs: Long)

/** 给支持原生音频的模型用的本机录音：16kHz 单声道 PCM16，最长 60 秒，只留在内存。 */
class HarnessAudioRecorder(
    private val onLevel: (Float) -> Unit,
    private val onAutoStop: () -> Unit,
) {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    private val pcm = ByteArrayOutputStream()
    private var startedAt = 0L

    fun start(): Boolean {
        if (running) return true
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val bufferSize = maxOf(min * 2, SAMPLE_RATE / 5 * 2)
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.MIC, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufferSize)
        }.getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { rec.release() }
            return false
        }
        record = rec
        pcm.reset()
        startedAt = SystemClock.elapsedRealtime()
        running = true
        runCatching { rec.startRecording() }.onFailure {
            running = false
            runCatching { rec.release() }
            record = null
            return false
        }
        thread = Thread {
            val buf = ShortArray(bufferSize / 2)
            try {
                while (running) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    var sum = 0.0
                    val out = ByteArray(n * 2)
                    for (i in 0 until n) {
                        val s = buf[i]
                        sum += s.toDouble() * s.toDouble()
                        out[i * 2] = (s.toInt() and 0xff).toByte()
                        out[i * 2 + 1] = ((s.toInt() shr 8) and 0xff).toByte()
                    }
                    synchronized(pcm) { pcm.write(out) }
                    val rms = sqrt(sum / n.coerceAtLeast(1)) / 32768.0
                    onLevel((rms * 8.0).toFloat().coerceIn(0f, 1f))
                    if (SystemClock.elapsedRealtime() - startedAt >= MAX_DURATION_MS) {
                        running = false
                        onAutoStop()
                        break
                    }
                }
            } catch (_: Exception) {
            }
        }.apply { name = "harness-audio"; start() }
        return true
    }

    fun stop(): WavRecording? {
        if (record == null) return null
        running = false
        val duration = (SystemClock.elapsedRealtime() - startedAt).coerceAtLeast(0L)
        runCatching { thread?.join(400) }
        val rec = record
        record = null
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        val data = synchronized(pcm) { pcm.toByteArray() }
        if (data.isEmpty()) return null
        return WavRecording(buildWav(data), duration.coerceAtMost(MAX_DURATION_MS))
    }

    fun cancel() {
        running = false
        val rec = record
        record = null
        runCatching { rec?.stop() }
        runCatching { rec?.release() }
        synchronized(pcm) { pcm.reset() }
    }

    private fun buildWav(pcmData: ByteArray): ByteArray {
        val out = ByteBuffer.allocate(44 + pcmData.size).order(ByteOrder.LITTLE_ENDIAN)
        out.put("RIFF".toByteArray())
        out.putInt(36 + pcmData.size)
        out.put("WAVE".toByteArray())
        out.put("fmt ".toByteArray())
        out.putInt(16)
        out.putShort(1)
        out.putShort(1)
        out.putInt(SAMPLE_RATE)
        out.putInt(SAMPLE_RATE * 2)
        out.putShort(2)
        out.putShort(16)
        out.put("data".toByteArray())
        out.putInt(pcmData.size)
        out.put(pcmData)
        return out.array()
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val MAX_DURATION_MS = 60_000L
    }
}

/** 图片附件与应用截图：重新编码后去掉 EXIF 和原路径。 */
object HarnessMedia {
    /** 从相册 / 文件选择器读图：按最长边 [maxDim] 降采样，重编码为 JPEG。 */
    fun decodeImage(context: Context, uri: Uri, maxDim: Int = 1024): ByteArray? = runCatching {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return@runCatching null
        val bitmap = scaleToMax(decoded, maxDim)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 86, out)
        if (bitmap !== decoded) decoded.recycle()
        bitmap.recycle()
        out.toByteArray()
    }.getOrNull()

    /** 截取当前界面：把根视图重画到缩放到 720px 宽的位图上，PNG 输出。 */
    fun captureView(view: android.view.View): ByteArray? = runCatching {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) return@runCatching null
        val scale = (720f / w).coerceAtMost(1f)
        val bw = (w * scale).toInt().coerceAtLeast(1)
        val bh = (h * scale).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(bw.toFloat() / w, bh.toFloat() / h)
        view.draw(canvas)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        out.toByteArray()
    }.getOrNull()

    private fun scaleToMax(src: Bitmap, maxDim: Int): Bitmap {
        val longest = maxOf(src.width, src.height)
        if (longest <= maxDim) return src
        val ratio = maxDim.toFloat() / longest
        return Bitmap.createScaledBitmap(src, (src.width * ratio).toInt().coerceAtLeast(1), (src.height * ratio).toInt().coerceAtLeast(1), true)
    }
}
