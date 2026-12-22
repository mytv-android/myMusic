package com.github.mytv.music.harness

import com.github.mytv.music.data.Song
import com.github.mytv.music.data.local.forStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessDraftPlaylistTest {
    @Test
    fun `draft playlists round trip with their session`() {
        val draft = HarnessDraftPlaylist(
            id = "draft_test",
            title = "雨夜慢歌",
            note = "筛掉现场版",
            tracks = listOf(
                HarnessDraftTrack(
                    trackRef = "trk_1",
                    song = Song(
                        id = "1",
                        name = "夜车",
                        artist = "歌手",
                        source = "netease",
                        url = "https://example.com/signed-stream",
                    ).forStorage(),
                ),
            ),
        )
        val session = HarnessSessionData(id = "s_test", draftPlaylists = listOf(draft))

        val restored = HarnessWire.json.decodeFromString(HarnessSessionData.serializer(), HarnessWire.json.encodeToString(HarnessSessionData.serializer(), session))

        assertEquals(draft, restored.draftPlaylists.single())
        assertFalse(restored.draftPlaylists.single().tracks.single().song.url.contains("signed-stream"))
    }

    @Test
    fun `saved draft can be edited without losing its tracks`() {
        val draft = HarnessDraftPlaylist(
            id = "draft_test",
            title = "雨夜慢歌",
            savedPlaylistName = "雨夜慢歌",
            tracks = listOf(
                HarnessDraftTrack(song = Song(id = "1", name = "夜车", source = "netease")),
                HarnessDraftTrack(song = Song(id = "2", name = "夜航", source = "netease")),
            ),
        )

        val edited = draft.copy(
            tracks = draft.tracks.filterNot { it.song.name == "夜航" },
            savedPlaylistName = "",
        )

        assertEquals(1, edited.tracks.size)
        assertTrue(edited.savedPlaylistName.isEmpty())
        assertEquals("夜车", edited.tracks.single().song.title)
    }
}
