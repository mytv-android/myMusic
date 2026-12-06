package com.github.mytv.music.playback

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import com.github.mytv.music.data.native.AudioQuality
import com.github.mytv.music.data.native.inferAudioQuality
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * 播放器解出来的实际音频格式。平台列表给的码率/格式只是标称值——会员受限、换源回退时
 * 实际拿到的流经常不一样；开始播放后播放器报上来的是真正在解的那一路，界面用它替换标称音质。
 *
 * [mediaId] 是所属歌曲（Song.key）：切歌后新格式还没到时对不上正在放的这首，界面就退回元数据。
 */
data class ActualAudioFormat(
    val mediaId: String,
    val codec: String,
    /** kbps；播放器不知道时为 0。 */
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val channelCount: Int,
    /** 同一 mediaId 内切档时用来区分旧、新 URL，避免旧解码器事件污染新档。 */
    val streamUrl: String = "",
) {
    /** 音源胶囊上的一行，例如「320 kbps · AAC」「1411 kbps · FLAC」「FLAC · 96 kHz」。 */
    val label: String
        get() {
            val parts = mutableListOf<String>()
            if (bitrateKbps > 0) parts += "$bitrateKbps kbps"
            parts += codec
            if (bitrateKbps <= 0) sampleRateLabel()?.let(parts::add)
            if (channelCount > 2) parts += channelLabel()
            return parts.joinToString(" · ")
        }

    private fun sampleRateLabel(): String? = when {
        sampleRateHz <= 0 -> null
        sampleRateHz % 1000 == 0 -> "${sampleRateHz / 1000} kHz"
        else -> String.format(Locale.ROOT, "%.1f kHz", sampleRateHz / 1000f)
    }

    private fun channelLabel(): String = when (channelCount) {
        6 -> "5.1"
        8 -> "7.1"
        else -> "$channelCount 声道"
    }
}

/**
 * 按播放器真正解出的编码、码率和采样率推断档位；还没解码或推不出来时返回 null。
 * 无损按采样率区分普通无损和 Hi-Res：44.1/48 kHz 的 FLAC 是 CD 级无损，不能只看 flac 就判 Hi-Res。
 */
internal fun ActualAudioFormat.inferQuality(): AudioQuality? {
    val lossless = codec == "FLAC" || codec == "ALAC" || codec == "PCM" || codec == "DSD"
    if (lossless) {
        return if (sampleRateHz > 48_000 || bitrateKbps >= 2_000) AudioQuality.HiRes else AudioQuality.Lossless
    }
    if (bitrateKbps <= 0) return null
    return inferAudioQuality("", qualityExt, bitrateKbps, emptyMap())
}

/** [inferQuality] 用的容器格式名（只影响码率阈值分支）。 */
internal val ActualAudioFormat.qualityExt: String
    get() = when (codec) {
        "FLAC" -> "flac"
        "ALAC", "AAC", "HE-AAC" -> "m4a"
        "MP3" -> "mp3"
        "Opus" -> "opus"
        "Vorbis" -> "ogg"
        "PCM" -> "wav"
        "DSD" -> "dsf"
        else -> ""
    }

/** 播放服务写、界面读：当前正在播的那一路的真实格式；为 null 表示还没开始解或不知道。 */
object AudioFormatStatus {
    private val _current = MutableStateFlow<ActualAudioFormat?>(null)
    val current: StateFlow<ActualAudioFormat?> = _current.asStateFlow()

    fun publish(format: ActualAudioFormat?) {
        _current.value = format
    }
}

/** 把 ExoPlayer 的 [Format] 翻成界面上认得的编码名；认不出来时退回格式串本身。 */
internal fun actualAudioFormat(mediaId: String, format: Format, streamUrl: String = ""): ActualAudioFormat {
    val codecs = format.codecs?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val mime = format.sampleMimeType?.trim()?.lowercase(Locale.ROOT).orEmpty()
    val bitrate = (format.averageBitrate.takeIf { it > 0 } ?: format.bitrate).takeIf { it > 0 } ?: 0
    return ActualAudioFormat(
        mediaId = mediaId,
        codec = codecLabel(format, codecs, mime),
        bitrateKbps = if (bitrate > 0) (bitrate + 500) / 1000 else 0,
        sampleRateHz = format.sampleRate.coerceAtLeast(0),
        channelCount = format.channelCount.coerceAtLeast(0),
        streamUrl = streamUrl,
    )
}

private fun codecLabel(format: Format, codecs: String, mime: String): String = when {
    mime == MimeTypes.AUDIO_FLAC || codecs.contains("flac") -> "FLAC"
    mime == MimeTypes.AUDIO_ALAC || codecs.contains("alac") -> "ALAC"
    mime == MimeTypes.AUDIO_E_AC3_JOC -> "E-AC-3 JOC"
    mime == MimeTypes.AUDIO_E_AC3 || codecs.startsWith("ec-3") -> "E-AC-3"
    mime == MimeTypes.AUDIO_AC3 || codecs.startsWith("ac-3") -> "AC-3"
    mime == MimeTypes.AUDIO_AC4 || codecs.startsWith("ac-4") -> "AC-4"
    // HE-AAC 的 codecs 是 mp4a.40.5 / mp4a.40.29，比后面的 AAC 更具体，先认
    codecs.startsWith("mp4a.40.5") || codecs.startsWith("mp4a.40.29") -> "HE-AAC"
    mime == MimeTypes.AUDIO_AAC || codecs.startsWith("mp4a.40.") ||
        codecs.startsWith("mp4a.a5") || codecs.startsWith("mp4a.a6") -> "AAC"
    mime == MimeTypes.AUDIO_MPEG || codecs.startsWith("mp4a.40.34") -> "MP3"
    mime == MimeTypes.AUDIO_OPUS || codecs.contains("opus") -> "Opus"
    mime == MimeTypes.AUDIO_VORBIS || codecs.contains("vorbis") -> "Vorbis"
    mime == MimeTypes.AUDIO_RAW || mime == MimeTypes.AUDIO_WAV -> "PCM"
    mime == MimeTypes.AUDIO_DSD -> "DSD"
    codecs.startsWith("dts") || mime.startsWith("audio/vnd.dts") -> "DTS"
    mime == MimeTypes.AUDIO_TRUEHD -> "TrueHD"
    mime == MimeTypes.AUDIO_AMR_NB || mime == MimeTypes.AUDIO_AMR_WB || mime == MimeTypes.AUDIO_AMR -> "AMR"
    else -> format.codecs?.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)
        ?: mime.substringAfter('/', "").takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT)
        ?: "音频"
}
