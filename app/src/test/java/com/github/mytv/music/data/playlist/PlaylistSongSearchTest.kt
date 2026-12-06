package com.github.mytv.music.data.playlist

import com.github.mytv.music.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistSongSearchTest {
    private fun song(id: String, name: String, artist: String = "", album: String = "", source: String = "netease") =
        Song(id = id, name = name, artist = artist, album = album, source = source)

    /** 同一首歌（同一个平台 id）被存进两个歌单，和真机上「收藏过又加进歌单」一样。 */
    private val playlists = listOf(
        OwnPlaylist("p1", "华语流行", listOf(song("1", "晴天", "周杰伦", "叶惠美"), song("2", "七里香", "周杰伦"))),
        OwnPlaylist("p2", "睡前", listOf(song("3", "Weightless", "Marconi Union"), song("1", "晴天", "周杰伦", "叶惠美"))),
    )

    @Test
    fun blankQueryFindsNothing() {
        assertTrue(searchOwnPlaylists(playlists, emptyList(), "   ").isEmpty())
        assertTrue(searchOwnPlaylists(playlists, emptyList(), "").isEmpty())
    }

    @Test
    fun sameSongInSeveralPlaylistsBecomesOneHit() {
        val hits = searchOwnPlaylists(playlists, emptyList(), "晴天")
        assertEquals(1, hits.size)
        assertEquals(listOf("华语流行", "睡前"), hits.first().lists)
        assertFalse(hits.first().inFavorites)
    }

    @Test
    fun favoritesArePartOfTheUnion() {
        val hits = searchOwnPlaylists(playlists, listOf(song("9", "夜曲", "周杰伦")), "夜曲")
        assertEquals(1, hits.size)
        assertEquals(listOf(FAVORITES_LIST_NAME), hits.first().lists)
        assertTrue(hits.first().inFavorites)
    }

    @Test
    fun favoriteAndPlaylistCopiesShareOneRow() {
        val hits = searchOwnPlaylists(playlists, listOf(song("1", "晴天", "周杰伦", "叶惠美")), "晴天")
        assertEquals(listOf("华语流行", "睡前", FAVORITES_LIST_NAME), hits.single().lists)
        assertTrue(hits.single().inFavorites)
    }

    @Test
    fun termsAreMatchedWithAndAgainstNameArtistAndAlbum() {
        assertEquals(1, searchOwnPlaylists(playlists, emptyList(), "周杰伦 七里香").size)
        assertEquals(2, searchOwnPlaylists(playlists, emptyList(), "周杰伦").size)
        assertEquals(1, searchOwnPlaylists(playlists, emptyList(), "叶惠美").size)
        assertTrue(searchOwnPlaylists(playlists, emptyList(), "周杰伦 weightless").isEmpty())
    }

    @Test
    fun caseAndPunctuationDoNotMatter() {
        assertEquals(1, searchOwnPlaylists(playlists, emptyList(), "WEIGHTLESS").size)
        assertEquals(1, searchOwnPlaylists(playlists, emptyList(), "weight-less").size)
    }

    @Test
    fun resultsKeepTheOrderTheyFirstAppearIn() {
        val hits = searchOwnPlaylists(playlists, listOf(song("5", "稻香", "周杰伦")), "周杰伦")
        assertEquals(listOf("1", "2", "5"), hits.map { it.song.id })
    }

    @Test
    fun unnamedPlaylistGetsALabel() {
        val hits = searchOwnPlaylists(listOf(OwnPlaylist("p", "  ", listOf(song("7", "平凡之路")))), emptyList(), "平凡之路")
        assertEquals(listOf("未命名歌单"), hits.single().lists)
    }

    @Test
    fun anotherPlatformsCopyOfTheSameSongStaysItsOwnRow() {
        val qq = OwnPlaylist("p3", "QQ 收藏", listOf(song("qq-1", "晴天", "周杰伦", "叶惠美", source = "qq")))
        val hits = searchOwnPlaylists(playlists + qq, emptyList(), "晴天")
        assertEquals(listOf("netease", "qq"), hits.map { it.song.source })
    }
}
