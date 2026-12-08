package com.github.mytv.music.playback

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import com.github.mytv.music.AppLog
import com.github.mytv.music.data.AudioOutputMode
import java.nio.ByteBuffer

/**
 * 包住 DefaultAudioSink，把律动分析需要的时间信息交给 [RhythmAnalyzer]，声音本身一点不动：
 * - handleBuffer：报上这个缓冲的 pts，分析器据此给分析帧定时刻；
 * - getCurrentPositionUs：记下此刻听到的位置（已经扣掉 AudioTrack 缓冲和设备延迟），界面按它取帧；
 * - play / pause / flush / setPlaybackParameters：让推算冻结、继续或换倍速；
 * - setOutputStreamOffsetUs：输出换到了播放列表的下一项（无缝衔接时不会清空处理链），分析器在下一个缓冲处记分界。
 * 全部在音频渲染线程上调用。
 *
 * 另外按 [AudioOutputMode] 决定压缩环绕声能不能直通：底层 sink 的音频能力里带着直通编码，
 * 这里在格式协商时再按设置和电视实时能力收口（见 [resolveAudioFormatSupport]）。
 */
@UnstableApi
internal class RhythmAudioSink(
    sink: AudioSink,
    private val analyzer: RhythmAnalyzer,
    private val source: Int,
    private val vocal: VocalMixAudioProcessor? = null,
    private val context: Context? = null,
    private val modeProvider: () -> AudioOutputMode = { AudioOutputMode.Auto },
) : ForwardingAudioSink(sink) {
    private val clock = analyzer.clock
    private var audioAttributes: AudioAttributes = AudioAttributes.DEFAULT
    /** 设备能力查询不便宜（要问 AudioManager），格式协商却会连着问很多次；短暂缓存一下。 */
    private var cachedCapabilities: AudioCapabilities? = null
    private var cachedCapabilitiesAtMs = 0L

    override fun setAudioAttributes(audioAttributes: AudioAttributes) {
        this.audioAttributes = audioAttributes
        cachedCapabilities = null
        super.setAudioAttributes(audioAttributes)
    }

    // supportsFormat 在 ForwardingAudioSink 里直接问了底层 sink，不经过下面的 getFormatSupport；
    // 渲染器判断「要不要绕过解码器」用的就是它，所以这里必须一起改。
    override fun supportsFormat(format: Format): Boolean =
        getFormatSupport(format) != AudioSink.SINK_FORMAT_UNSUPPORTED

    override fun getFormatSupport(format: Format): Int {
        val pcm = format.sampleMimeType == MimeTypes.AUDIO_RAW
        return resolveAudioFormatSupport(
            mode = modeProvider(),
            isPcm = pcm,
            sinkSupport = super.getFormatSupport(format),
            deviceSupportsPassthrough = !pcm && deviceSupportsPassthrough(format),
        )
    }

    override fun configure(audioSinkConfig: AudioSink.AudioSinkConfig) {
        super.configure(audioSinkConfig)
        val format = audioSinkConfig.format
        if (format.sampleMimeType != MimeTypes.AUDIO_RAW) {
            AppLog.i(
                "AudioOutput",
                "直通 ${format.sampleMimeType} ${format.sampleRate}Hz ${format.channelCount}ch",
            )
        }
    }

    /** 电视 / 音响此刻上报的能力；Auto 档位只看这个，不强行直通。 */
    private fun deviceSupportsPassthrough(format: Format): Boolean {
        val capabilities = deviceCapabilities() ?: return false
        return capabilities.isPassthroughPlaybackSupported(format, audioAttributes)
    }

    private fun deviceCapabilities(): AudioCapabilities? {
        val context = context ?: return null
        val now = SystemClock.elapsedRealtime()
        val cached = cachedCapabilities
        if (cached != null && now - cachedCapabilitiesAtMs < CAPABILITIES_TTL_MS) return cached
        val fresh = runCatching {
            AudioCapabilities.getCapabilities(
                context,
                audioAttributes,
                /* routedDevice= */ null,
                emptyList(),
            )
        }.getOrNull()
        if (fresh != null) {
            cachedCapabilities = fresh
            cachedCapabilitiesAtMs = now
            return fresh
        }
        return cached
    }

    private companion object {
        const val CAPABILITIES_TTL_MS = 5_000L
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        if (analyzer.isActiveSource(source)) analyzer.onSinkInput(presentationTimeUs, source)
        // 伴唱按 pts 对齐人声轨；两路各管各的，不看是不是主播放器
        vocal?.onSinkInput(presentationTimeUs)
        return super.handleBuffer(buffer, presentationTimeUs, encodedAccessUnitCount)
    }

    override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
        val position = super.getCurrentPositionUs(sourceEnded)
        // 预载的那一路也在报位置；不是主播放器就只出声，不碰界面的进度时钟
        if (analyzer.isActiveSource(source)) clock.onPosition(position, System.nanoTime())
        return position
    }

    override fun play() {
        super.play()
        if (analyzer.isActiveSource(source)) clock.setRunning(true, System.nanoTime())
    }

    override fun pause() {
        super.pause()
        if (analyzer.isActiveSource(source)) clock.setRunning(false, System.nanoTime())
    }

    override fun flush() {
        super.flush()
        if (analyzer.isActiveSource(source)) clock.clear()
    }

    override fun reset() {
        super.reset()
        if (analyzer.isActiveSource(source)) clock.clear()
    }

    override fun setPlaybackParameters(playbackParameters: PlaybackParameters) {
        super.setPlaybackParameters(playbackParameters)
        if (analyzer.isActiveSource(source)) clock.setSpeed(playbackParameters.speed, System.nanoTime())
    }

    override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
        super.setOutputStreamOffsetUs(outputStreamOffsetUs)
        vocal?.onOutputStreamOffset(outputStreamOffsetUs)
        if (analyzer.isActiveSource(source)) analyzer.onOutputStreamOffset(outputStreamOffsetUs, source)
    }
}

/**
 * 压缩格式的格式协商结果：
 * - 底层 sink 本来就不支持（比如 AAC、MP3），原样返回，交给解码器；
 * - PCM 不受设置影响；
 * - [AudioOutputMode.Passthrough] 一律直通，[AudioOutputMode.Auto] 只在设备上报支持时直通，
 *   [AudioOutputMode.Pcm] 一律解码。
 */
@UnstableApi
internal fun resolveAudioFormatSupport(
    mode: AudioOutputMode,
    isPcm: Boolean,
    sinkSupport: Int,
    deviceSupportsPassthrough: Boolean,
): Int {
    if (sinkSupport == AudioSink.SINK_FORMAT_UNSUPPORTED || isPcm) return sinkSupport
    return when (mode) {
        AudioOutputMode.Passthrough -> sinkSupport
        AudioOutputMode.Auto ->
            if (deviceSupportsPassthrough) sinkSupport else AudioSink.SINK_FORMAT_UNSUPPORTED
        AudioOutputMode.Pcm -> AudioSink.SINK_FORMAT_UNSUPPORTED
    }
}
