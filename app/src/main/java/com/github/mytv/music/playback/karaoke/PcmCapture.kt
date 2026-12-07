package com.github.mytv.music.playback.karaoke

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import androidx.media3.exoplayer.source.MediaSource
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 把一首歌解成 16 位立体声 PCM 文件：另起一个不出声的 ExoPlayer，用和播放同一个 MediaSource.Factory
 * （缓存、B 站防盗链、APE / FLAC 扩展解码都一样），音频接到 [CaptureSink]。
 * 它收到就写、位置报到已写的末尾，播放器于是不按真实时间等，能解多快就解多快。
 */
@UnstableApi
internal class PcmCapture(private val context: Context, private val factory: MediaSource.Factory) {
    class Result(val file: File, val sampleRate: Int, val frames: Long)

    suspend fun decode(item: MediaItem, target: File, progress: (Float) -> Unit): Result =
        suspendCancellableCoroutine { continuation ->
            val thread = HandlerThread("karaoke-decode").apply { start() }
            val handler = Handler(thread.looper)
            val out = BufferedOutputStream(FileOutputStream(target), 256 * 1024)
            val sink = CaptureSink(DefaultAudioSink.Builder(context).build(), out)
            var player: ExoPlayer? = null
            var finished = false
            fun finish(error: Throwable?) {
                if (finished) return
                finished = true
                handler.removeCallbacksAndMessages(null)
                player?.release()
                player = null
                runCatching { out.close() }
                // release 还会往这个线程补发几条事件，排在它们后面再停，免得刷「dead thread」
                handler.post { thread.quitSafely() }
                if (!continuation.isActive) return
                if (error != null) {
                    continuation.resumeWithException(error)
                } else {
                    continuation.resume(Result(target, sink.sampleRate, sink.frames))
                }
            }
            val poll = object : Runnable {
                override fun run() {
                    val exo = player ?: return
                    val duration = exo.duration
                    if (duration > 0) progress((exo.currentPosition.toFloat() / duration).coerceIn(0f, 1f))
                    handler.postDelayed(this, 500)
                }
            }
            handler.post {
                try {
                    val renderers = object : DefaultRenderersFactory(context) {
                        override fun buildAudioSink(
                            context: Context,
                            enableFloatOutput: Boolean,
                            enableAudioOutputPlaybackParams: Boolean,
                        ): AudioSink = sink
                    }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
                    val exo = ExoPlayer.Builder(context, renderers, factory)
                        .setLooper(thread.looper)
                        .setHandleAudioBecomingNoisy(false)
                        .build()
                    player = exo
                    exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, true)
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                        .build()
                    exo.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(playbackState: Int) {
                            if (playbackState == Player.STATE_ENDED) {
                                runCatching { out.flush() }
                                finish(if (sink.frames > 0) null else IOException("没有解出声音"))
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) = finish(IOException(error.errorCodeName, error))
                    })
                    exo.setMediaItem(item)
                    exo.prepare()
                    exo.play()
                    handler.postDelayed(poll, 500)
                } catch (error: Throwable) {
                    finish(error)
                }
            }
            continuation.invokeOnCancellation { handler.post { finish(null) } }
        }
}

/** 收 PCM 写文件，不出声。全部在解码线程上调用。 */
@UnstableApi
private class CaptureSink(base: AudioSink, private val out: BufferedOutputStream) : ForwardingAudioSink(base) {
    var sampleRate = 44_100
        private set
    var frames = 0L
        private set
    private var encoding = C.ENCODING_PCM_16BIT
    private var channels = 2
    private var endUs = C.TIME_UNSET
    private var ended = false
    private var scratch = ByteArray(0)

    override fun configure(config: AudioSink.AudioSinkConfig) {
        val inputFormat = config.format
        if (frames > 0 && inputFormat.sampleRate != sampleRate) throw AudioSink.ConfigurationException("采样率中途变了", inputFormat)
        encoding = inputFormat.pcmEncoding
        channels = inputFormat.channelCount.coerceAtLeast(1)
        sampleRate = inputFormat.sampleRate
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val bytes = when (encoding) {
            C.ENCODING_PCM_8BIT -> 1
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> throw AudioSink.WriteException(encoding, Format.Builder().build(), false)
        }
        val frameBytes = bytes * channels
        val count = buffer.remaining() / frameBytes
        if (scratch.size < count * 4) scratch = ByteArray(count * 4)
        val data = buffer.order(ByteOrder.LITTLE_ENDIAN)
        var o = 0
        for (i in 0 until count) {
            val base = buffer.position() + i * frameBytes
            val l = sample(data, base)
            val r = if (channels >= 2) sample(data, base + bytes) else l
            scratch[o++] = l.toByte()
            scratch[o++] = (l shr 8).toByte()
            scratch[o++] = r.toByte()
            scratch[o++] = (r shr 8).toByte()
        }
        out.write(scratch, 0, o)
        buffer.position(buffer.limit())
        frames += count
        endUs = presentationTimeUs + count * 1_000_000L / sampleRate
        return true
    }

    /** 取一个样本，统一成 16 位。 */
    private fun sample(data: ByteBuffer, at: Int): Int = when (encoding) {
        C.ENCODING_PCM_8BIT -> ((data.get(at).toInt() and 0xff) - 128) shl 8
        C.ENCODING_PCM_16BIT -> data.getShort(at).toInt()
        C.ENCODING_PCM_24BIT -> (data.get(at + 2).toInt() shl 8) or (data.get(at + 1).toInt() and 0xff)
        C.ENCODING_PCM_32BIT -> data.getInt(at) shr 16
        else -> (data.getFloat(at) * 32767f).toInt().coerceIn(-32768, 32767)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long =
        if (endUs == C.TIME_UNSET) AudioSink.CURRENT_POSITION_NOT_SET else endUs

    override fun playToEndOfStream() {
        ended = true
    }

    override fun isEnded(): Boolean = ended

    // Media3 1.11 的 DecoderAudioRenderer.isReady 只看这里：报 false 渲染器永远不就绪，
    // 读完的短文件退回独立时钟按真实时长走，长文件缓冲到 50 秒后位置不动、整个卡死。收完之前一直报有数据
    override fun hasPendingData(): Boolean = !ended

    override fun play() = Unit

    override fun pause() = Unit

    override fun flush() {
        ended = false
    }

    override fun reset() {
        ended = false
    }
}
