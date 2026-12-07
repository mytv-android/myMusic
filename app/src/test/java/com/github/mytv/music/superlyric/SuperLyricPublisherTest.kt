package com.github.mytv.music.superlyric

import com.github.mytv.music.data.LyricSubline
import com.github.mytv.music.data.LyricTextPrefs
import com.github.mytv.music.data.Song
import com.hchen.superlyricapi.Publisher
import com.hchen.superlyricapi.model.Lyric
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class SuperLyricPublisherTest {
    @Test
    fun `disabled publisher does not call backend`() = runBlocking {
        val backend = FakeBackend()
        val publisher = SuperLyricPublisher(backend)

        publisher.update(input(enabled = false))

        assertEquals(0, backend.publishCount)
        assertEquals(0, backend.clearCount)
    }

    @Test
    fun `disable clears published lyric`() = runBlocking {
        val backend = FakeBackend()
        val publisher = SuperLyricPublisher(backend)

        publisher.update(input())
        publisher.update(input(enabled = false))

        assertEquals(1, backend.publishCount)
        assertEquals(1, backend.clearCount)
    }

    @Test
    fun `missing lyrics clear previous song`() = runBlocking {
        val backend = FakeBackend()
        val publisher = SuperLyricPublisher(backend)

        publisher.update(input(songId = "1"))
        publisher.update(input(songId = "2").copy(lyricsReady = false))

        assertEquals(1, backend.publishCount)
        assertEquals(1, backend.clearCount)
    }

    @Test
    fun `failed publish clears previous lyric`() = runBlocking {
        val backend = FakeBackend(
            listOf(Publisher.PublishResult.OK, Publisher.PublishResult.SERVICE_UNAVAILABLE),
        )
        val publisher = SuperLyricPublisher(backend)

        publisher.update(input(songId = "1"))
        publisher.update(input(songId = "2"))

        assertEquals(2, backend.publishCount)
        assertEquals(1, backend.clearCount)
    }

    private class FakeBackend(
        private val results: List<Publisher.PublishResult> = listOf(Publisher.PublishResult.OK),
    ) : SuperLyricBackend {
        var publishCount = 0
            private set
        var clearCount = 0
            private set

        override fun publish(lyric: Lyric): Publisher.PublishResult {
            val result = results[publishCount.coerceAtMost(results.lastIndex)]
            publishCount++
            return result
        }

        override fun clear() {
            clearCount++
        }
    }

    private fun input(enabled: Boolean = true, songId: String = "42") = SuperLyricTrackInput(
        song = Song(
            id = songId,
            name = "Song",
            artist = "Artist",
            album = "Album",
            duration = 200,
            source = "netease",
        ),
        durationMs = 10_000,
        lyricsRaw = "[00:01.00]hello",
        lyricsReady = true,
        lyricText = LyricTextPrefs(),
        subline = LyricSubline.Both,
        enabled = enabled,
    )
}
