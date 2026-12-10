package com.github.mytv.music.data.native

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class StreamMeterTest {
    private val server = MockWebServer()

    @Before fun setUp() { server.start() }
    @After fun tearDown() { server.close() }

    private fun media(head: String, totalBytes: Long, contentType: String = "application/octet-stream") =
        MockResponse.Builder()
            .code(206)
            .addHeader("Content-Type", contentType)
            .addHeader("Content-Range", "bytes 0-65535/$totalBytes")
            .body(head)
            .build()

    @Test
    fun readsFlacHeaderAndAverageBitrate() = runBlocking {
        server.enqueue(media("fLaC" + "0".repeat(200), totalBytes = 1_200_000))

        val measured = HttpStreamMeter.measure(server.url("/a.flac").toString(), durationSeconds = 60)

        assertEquals("flac", measured?.ext)
        assertEquals(160, measured?.bitrateKbps)
        assertEquals(AudioQuality.Lossless, measured?.toAudioQuality())
    }

    @Test
    fun readsMp4MagicAndTreatsLossyBitrateCorrectly() = runBlocking {
        server.enqueue(media("0000ftypM4A " + "0".repeat(200), totalBytes = 1_920_000))

        val measured = HttpStreamMeter.measure(server.url("/b.m4a").toString(), durationSeconds = 60)

        assertEquals("m4a", measured?.ext)
        assertEquals(256, measured?.bitrateKbps)
        assertEquals(AudioQuality.Higher, measured?.toAudioQuality())
    }

    @Test
    fun alacInsideMp4StaysLossless() = runBlocking {
        server.enqueue(media("0000ftypM4A " + "alac" + "0".repeat(200), totalBytes = 1_920_000))

        val measured = HttpStreamMeter.measure(server.url("/c.m4a").toString(), durationSeconds = 60)

        assertEquals("alac", measured?.codec)
        assertEquals(AudioQuality.Lossless, measured?.toAudioQuality())
    }

    @Test
    fun playlistIsNotMeasurable() = runBlocking {
        server.enqueue(
            MockResponse.Builder()
                .code(200)
                .addHeader("Content-Type", "application/vnd.apple.mpegurl")
                .body("#EXTM3U\n#EXT-X-VERSION:3\n")
                .build(),
        )

        assertNull(HttpStreamMeter.measure(server.url("/d.m3u8").toString(), durationSeconds = 60))
    }

    @Test
    fun forbiddenUrlIsNotMeasurable() = runBlocking {
        server.enqueue(MockResponse.Builder().code(403).build())

        assertNull(HttpStreamMeter.measure(server.url("/e.mp3").toString(), durationSeconds = 60))
    }
}
