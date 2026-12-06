package com.github.mytv.music.playback

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import com.github.mytv.music.data.native.AudioQuality
import org.junit.Assert.assertEquals
import org.junit.Test

/** 播放器实际格式到界面文字的映射：标称音质不可信，开始播放后显示的就是这里算出来的那行。 */
class AudioFormatStatusTest {

    @Test
    fun `lossless prefers actual bitrate when available`() {
        val info = actualAudioFormat(
            "song",
            Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_FLAC)
                .setAverageBitrate(1_411_200)
                .setSampleRate(44_100)
                .setChannelCount(2)
                .build(),
        )
        assertEquals("FLAC", info.codec)
        assertEquals(1411, info.bitrateKbps)
        assertEquals(44_100, info.sampleRateHz)
        assertEquals("1411 kbps · FLAC", info.label)
    }

    @Test
    fun `hires flac keeps integer sample rate`() {
        val info = actualAudioFormat(
            "song",
            Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_FLAC)
                .setSampleRate(96_000)
                .setChannelCount(2)
                .build(),
        )
        assertEquals("FLAC · 96 kHz", info.label)
    }

    @Test
    fun `he-aac is not reported as plain aac`() {
        val info = actualAudioFormat(
            "song",
            Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_AAC)
                .setCodecs("mp4a.40.5")
                .setAverageBitrate(128_000)
                .setSampleRate(48_000)
                .setChannelCount(2)
                .build(),
        )
        assertEquals("128 kbps · HE-AAC", info.label)
    }

    @Test
    fun `surround codec appends channel layout`() {
        val info = actualAudioFormat(
            "song",
            Format.Builder()
                .setSampleMimeType(MimeTypes.AUDIO_E_AC3)
                .setAverageBitrate(640_000)
                .setSampleRate(48_000)
                .setChannelCount(6)
                .build(),
        )
        assertEquals("640 kbps · E-AC-3 · 5.1", info.label)
    }

    @Test
    fun `format keeps stream identity within the same media id`() {
        val info = actualAudioFormat(
            "song",
            Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).build(),
            "https://example.com/high.m4a",
        )
        assertEquals("https://example.com/high.m4a", info.streamUrl)
    }

    @Test
    fun `lossless tier follows real sample rate`() {
        // 44.1 kHz 的 FLAC 是 CD 级无损，96 kHz 才算 Hi-Res
        assertEquals(AudioQuality.Lossless, ActualAudioFormat("song", "FLAC", 1411, 44_100, 2).inferQuality())
        assertEquals(AudioQuality.HiRes, ActualAudioFormat("song", "FLAC", 1411, 96_000, 2).inferQuality())
    }

    @Test
    fun `lossy tier follows real bitrate`() {
        assertEquals(AudioQuality.Standard, ActualAudioFormat("song", "MP3", 128, 44_100, 2).inferQuality())
        assertEquals(AudioQuality.High, ActualAudioFormat("song", "MP3", 320, 44_100, 2).inferQuality())
        assertEquals(null, ActualAudioFormat("song", "MP3", 0, 44_100, 2).inferQuality())
    }

    @Test
    fun `unknown format falls back to declared codec`() {
        val info = actualAudioFormat(
            "song",
            Format.Builder()
                .setSampleMimeType("audio/x-ms-wma")
                .setSampleRate(44_100)
                .setChannelCount(2)
                .build(),
        )
        assertEquals("X-MS-WMA · 44.1 kHz", info.label)
    }
}
