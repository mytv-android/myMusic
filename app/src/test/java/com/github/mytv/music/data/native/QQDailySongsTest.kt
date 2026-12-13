package com.github.mytv.music.data.native

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class QQDailySongsTest {
    private val provider = QQProvider()

    @Test
    fun parsesDailySongList() {
        val songs = provider.parseDailySongs(
            """
            {
              "code": 0,
              "req_0": {
                "code": 0,
                "data": {
                  "code": 0,
                  "subcode": 0,
                  "songlist": [
                    {
                      "id": 900000007,
                      "mid": "000FixSong0007",
                      "name": "测试曲目七",
                      "title": "测试曲目七",
                      "interval": 296,
                      "type": 1,
                      "singer": [
                        {"id": 700000008, "mid": "000FixSinger08", "name": "测试歌手八", "title": "测试歌手八"},
                        {"id": 700000009, "mid": "000FixSinger09", "name": "测试歌手九", "title": "测试歌手九"}
                      ],
                      "album": {"id": 800000007, "mid": "000FixAlbum007", "name": "测试曲目七", "title": "测试曲目七"},
                      "file": {"media_mid": "000FixMedia07", "size_128mp3": 4000000, "size_320mp3": 8000000, "size_flac": 0}
                    },
                    {"id": 0, "mid": "", "name": "没有 mid 的歌"}
                  ]
                }
              }
            }
            """.trimIndent(),
        )

        assertEquals(1, songs.size)
        val song = songs.single()
        assertEquals("000FixSong0007", song.id)
        assertEquals("测试曲目七", song.name)
        assertEquals("测试歌手八, 测试歌手九", song.artist)
        assertEquals("测试曲目七", song.album)
        assertEquals("000FixAlbum007", song.albumId)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R300x300M000000FixAlbum007.jpg", song.cover)
        assertEquals(296, song.duration)
        assertEquals(8_000_000L, song.size)
        assertEquals(320, song.bitrate)
        assertEquals("900000007", song.extra["song_id"])
        assertEquals("1", song.extra["song_type"])
        assertEquals("000FixMedia07", song.extra["media_mid"])
    }

    @Test
    fun failsOnUpstreamErrorCode() {
        assertThrows(IllegalStateException::class.java) {
            provider.parseDailySongs("""{"code":0,"req_0":{"code":2001,"data":{"code":0}}}""")
        }
    }
}
