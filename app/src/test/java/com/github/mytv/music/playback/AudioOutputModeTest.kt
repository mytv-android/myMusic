package com.github.mytv.music.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import com.github.mytv.music.data.AudioOutputMode
import org.junit.Assert.assertEquals
import org.junit.Test

/** 音频输出档位对压缩环绕声的取舍：PCM 原样、直通一律、自动看设备、PCM 档一律解码。 */
@androidx.annotation.OptIn(UnstableApi::class)
class AudioOutputModeTest {

    @Test
    fun `pcm is not affected by output mode`() {
        for (mode in AudioOutputMode.entries) {
            assertEquals(
                AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
                resolveAudioFormatSupport(
                    mode = mode,
                    isPcm = true,
                    sinkSupport = AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
                    deviceSupportsPassthrough = false,
                ),
            )
        }
    }

    @Test
    fun `passthrough keeps compressed support even when device does not report it`() {
        assertEquals(
            AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
            resolveAudioFormatSupport(
                mode = AudioOutputMode.Passthrough,
                isPcm = false,
                sinkSupport = AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
                deviceSupportsPassthrough = false,
            ),
        )
    }

    @Test
    fun `auto follows device capabilities for compressed formats`() {
        val supported = resolveAudioFormatSupport(
            mode = AudioOutputMode.Auto,
            isPcm = false,
            sinkSupport = AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
            deviceSupportsPassthrough = true,
        )
        val unsupported = resolveAudioFormatSupport(
            mode = AudioOutputMode.Auto,
            isPcm = false,
            sinkSupport = AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
            deviceSupportsPassthrough = false,
        )
        assertEquals(AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY, supported)
        assertEquals(AudioSink.SINK_FORMAT_UNSUPPORTED, unsupported)
    }

    @Test
    fun `pcm mode decodes every compressed format`() {
        assertEquals(
            AudioSink.SINK_FORMAT_UNSUPPORTED,
            resolveAudioFormatSupport(
                mode = AudioOutputMode.Pcm,
                isPcm = false,
                sinkSupport = AudioSink.SINK_FORMAT_SUPPORTED_DIRECTLY,
                deviceSupportsPassthrough = true,
            ),
        )
    }

    @Test
    fun `formats the sink never supported stay unsupported`() {
        for (mode in AudioOutputMode.entries) {
            assertEquals(
                AudioSink.SINK_FORMAT_UNSUPPORTED,
                resolveAudioFormatSupport(
                    mode = mode,
                    isPcm = false,
                    sinkSupport = AudioSink.SINK_FORMAT_UNSUPPORTED,
                    deviceSupportsPassthrough = true,
                ),
            )
        }
    }
}
