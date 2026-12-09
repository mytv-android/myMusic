package com.github.mytv.music

import com.github.mytv.music.data.Song
import org.junit.Assert.assertEquals
import org.junit.Test

class SongDisplayArtistTest {
    @Test
    fun bilibiliPrefersUploaderWithoutChangingTheMatchingArtist() {
        val song = Song(
            id = "BV1|2",
            name = "晴天",
            artist = "周杰伦",
            album = "音乐合集",
            source = "bilibili",
            extra = mapOf("uploader" to "音乐投稿"),
        )

        assertEquals("周杰伦", song.artist)
        assertEquals("音乐投稿", song.uploader)
        assertEquals("音乐投稿", song.displayArtist)
        assertEquals("音乐投稿 · 音乐合集", song.subtitle)
    }

    @Test
    fun bilibiliFallsBackToArtistWhenUploaderIsMissing() {
        val song = Song(artist = "周杰伦", source = "bilibili")

        assertEquals("周杰伦", song.displayArtist)
    }

    @Test
    fun otherSourcesKeepArtistEvenIfExtraContainsUploader() {
        val song = Song(
            artist = "周杰伦",
            source = "netease",
            extra = mapOf("uploader" to "音乐投稿"),
        )

        assertEquals("周杰伦", song.displayArtist)
    }
}
