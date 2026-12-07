package com.github.mytv.music.data.native

import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QQProviderSearchTest {

    private val provider = QQProvider()

    @Test
    fun `search payload uses the desktop musicu contract`() {
        val payload = provider.qqMusicSearchPayload(
            keyword = "周杰伦",
            page = 2,
            limit = 20,
            searchType = 0,
            searchId = "0123456789ABCDEF0123456789ABCDEF00001",
        )

        val comm = payload["comm"]!!.jsonObject
        assertEquals("19", comm["ct"]!!.jsonPrimitive.content)
        assertEquals("2151", comm["cv"]!!.jsonPrimitive.content)

        val search = payload["music.search.SearchCgiService"]!!.jsonObject
        assertEquals("music.search.SearchCgiService", search["module"]!!.jsonPrimitive.content)
        assertEquals("DoSearchForQQMusicDesktop", search["method"]!!.jsonPrimitive.content)

        val param = search["param"]!!.jsonObject
        assertEquals("周杰伦", param["query"]!!.jsonPrimitive.content)
        assertEquals("2", param["page_num"]!!.jsonPrimitive.content)
        assertEquals("20", param["num_per_page"]!!.jsonPrimitive.content)
        assertEquals("0", param["search_type"]!!.jsonPrimitive.content)
        assertEquals("0123456789ABCDEF0123456789ABCDEF00001", param["searchid"]!!.jsonPrimitive.content)
    }

    @Test
    fun `song search parses desktop fields and keeps stream metadata`() {
        val songs = provider.parseQQMusicSearchSongs(
            """
            {
              "code": 0,
              "music.search.SearchCgiService": {
                "code": 0,
                "data": {
                  "body": {
                    "song": {
                      "list": [
                        {
                          "id": 123,
                          "mid": "0039MnYb0qxYhV",
                          "title": "七里香",
                          "interval": 269,
                          "album": {"mid": "0024bjiL2aocxT", "name": "七里香"},
                          "singer": [{"mid": "0025NhlN2yWrP4", "name": "周杰伦"}],
                          "file": {
                            "media_mid": "0039MnYb0qxYhV",
                            "size_128mp3": 100,
                            "size_320mp3": 200,
                            "size_flac": 300
                          },
                          "pay": {"payplay": 0}
                        }
                      ]
                    }
                  }
                }
              }
            }
            """.trimIndent(),
        )

        val song = songs.single()
        assertEquals("0039MnYb0qxYhV", song.id)
        assertEquals("七里香", song.name)
        assertEquals("周杰伦", song.artist)
        assertEquals("七里香", song.album)
        assertEquals(269, song.duration)
        assertEquals(300L, song.size)
        assertEquals("0039MnYb0qxYhV", song.extra["songmid"])
        assertEquals("123", song.extra["song_id"])
        assertEquals("0039MnYb0qxYhV", song.extra["media_mid"])
        assertTrue(song.cover.endsWith("0024bjiL2aocxT.jpg"))
    }

    @Test
    fun `album search parses desktop album fields`() {
        val albums = provider.parseQQMusicSearchAlbums(
            """
            {
              "code": 0,
              "music.search.SearchCgiService": {
                "code": 0,
                "data": {
                  "body": {
                    "album": {
                      "list": [
                        {
                          "albumID": 456,
                          "albumMID": "0024bjiL2aocxT",
                          "albumName": "七里香",
                          "publicTime": "2004-08",
                          "singerName": "周杰伦"
                        }
                      ]
                    }
                  }
                }
              }
            }
            """.trimIndent(),
        )

        val album = albums.single()
        assertEquals("0024bjiL2aocxT", album.id)
        assertEquals("七里香", album.name)
        assertEquals("周杰伦", album.creator)
        assertEquals("456", album.extra["album_id"])
        assertEquals("2004-08", album.extra["publish_time"])
    }
}
