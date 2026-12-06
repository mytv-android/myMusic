package com.github.mytv.music.data.native

import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NativeProviderStreamTest {
    private class FakeProvider : NativeProvider {
        override val info = ProviderInfo(id = "fake", name = "Fake")
        val requested = mutableListOf<AudioQuality>()

        override suspend fun downloadUrl(cookie: String, song: Song, quality: AudioQuality): String {
            requested += quality
            return "https://example.com/${quality.id}.mp3"
        }
    }

    @Test
    fun autoMayReuseResolvedSongUrl() = runBlocking {
        val provider = FakeProvider()
        val stream = provider.playableStream(
            cookie = "",
            song = Song(source = "fake", url = "https://example.com/cached.mp3"),
            workDir = File("."),
            quality = AudioQuality.Auto,
        )
        assertEquals("https://example.com/cached.mp3", stream.url)
        assertTrue(provider.requested.isEmpty())
    }

    @Test
    fun pinnedQualityMustNotReuseAnotherTiersUrl() = runBlocking {
        val provider = FakeProvider()
        val stream = provider.playableStream(
            cookie = "",
            song = Song(source = "fake", url = "https://example.com/preview.mp3"),
            workDir = File("."),
            quality = AudioQuality.Lossless,
        )
        assertEquals("https://example.com/lossless.mp3", stream.url)
        assertEquals(listOf(AudioQuality.Lossless), provider.requested)
        assertEquals(AudioQuality.Lossless.id, stream.level)
        assertFalse(stream.preview)
    }

    @Test
    fun previewTierIsMarkedAsPreview() = runBlocking {
        val provider = FakeProvider()
        val stream = provider.playableStream(
            cookie = "",
            song = Song(source = "fake", url = "https://example.com/old-preview.mp3"),
            workDir = File("."),
            quality = AudioQuality.Preview,
        )
        assertEquals("https://example.com/preview.mp3", stream.url)
        assertTrue(stream.preview)
        assertEquals(AudioQuality.Preview.id, stream.level)
    }
}
