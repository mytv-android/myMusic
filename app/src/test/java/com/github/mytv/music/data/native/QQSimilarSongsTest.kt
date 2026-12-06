package com.github.mytv.music.data.native

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** QQ 音乐相似歌曲：只覆盖响应映射，不联网。 */
class QQSimilarSongsTest {
    @Test
    fun mapsTrackShape() {
        val songs = QQProvider().parseSimilarSongs(
            """{"req_0":{"code":0,"data":{"retcode":0,"vecSong":[
               {"track":{"id":95272,"type":0,"mid":"002gcuPM3LQpCi","name":"样本甲","interval":227,
                "singer":[{"name":"歌手甲"},{"name":"歌手乙"}],
                "album":{"mid":"001HwwNH1inlz9","name":"专辑"},
                "file":{"size_128mp3":3642720,"size_320mp3":9106491,"size_flac":25563556}}}
            ]}}}""",
            seedId = 5105986,
        )
        assertEquals(listOf("002gcuPM3LQpCi"), songs.map { it.id })
        assertEquals("样本甲", songs[0].name)
        assertEquals("歌手甲、歌手乙", songs[0].artist)
        assertEquals("专辑", songs[0].album)
        assertEquals(227, songs[0].duration)
        assertEquals("qq", songs[0].source)
        assertEquals("https://y.gtimg.cn/music/photo_new/T002R300x300M000001HwwNH1inlz9.jpg", songs[0].cover)
        assertEquals("95272", songs[0].extra["song_id"])
        assertEquals("002gcuPM3LQpCi", songs[0].extra["songmid"])
        assertEquals(25563556L, songs[0].size)
        assertEquals(900, songs[0].bitrate)
    }

    @Test
    fun removesSeedAndDuplicates() {
        val songs = QQProvider().parseSimilarSongs(
            """{"req_0":{"code":0,"data":{"retcode":0,"vecSong":[
               {"track":{"id":1,"mid":"seed","name":"种子","interval":100,"singer":[],"album":{},"file":{}}},
               {"track":{"id":2,"mid":"a","name":"A","interval":100,"singer":[],"album":{},"file":{}}},
               {"track":{"id":2,"mid":"a","name":"A 重复","interval":100,"singer":[],"album":{},"file":{}}}
            ]}}}""",
            seedId = 1,
        )
        assertEquals(listOf("a"), songs.map { it.id })
    }

    @Test
    fun skipsBrokenEntries() {
        val songs = QQProvider().parseSimilarSongs(
            """{"req_0":{"code":0,"data":{"retcode":0,"vecSong":[
               {"track":{"id":3,"name":"没有 mid"}},
               {"track":{"id":4,"mid":"ok","name":""}},
               {"track":{"id":5,"mid":"good","name":"正常","interval":100,"singer":[],"album":{},"file":{}}}
            ]}}}""",
            seedId = 99,
        )
        assertEquals(listOf("good"), songs.map { it.id })
    }

    @Test
    fun emptyListIsNotAnError() {
        val songs = QQProvider().parseSimilarSongs(
            """{"req_0":{"code":0,"data":{"retcode":0,"vecSong":[]}}}""",
            seedId = 1,
        )
        assertTrue(songs.isEmpty())
    }

    @Test(expected = IllegalStateException::class)
    fun nonZeroCodeThrows() {
        QQProvider().parseSimilarSongs("""{"req_0":{"code":1000}}""", seedId = 1)
    }

    @Test(expected = IllegalStateException::class)
    fun nonZeroRetcodeThrows() {
        QQProvider().parseSimilarSongs(
            """{"req_0":{"code":0,"data":{"retcode":-1,"msg":"no"}}}""",
            seedId = 1,
        )
    }

    @Test
    fun seedIdPrefersNumericFields() {
        val provider = QQProvider()
        // 正常搜索/歌单曲目都带 extra.song_id
        assertEquals(
            5105986L,
            provider.qqSeedSongId(
                com.github.mytv.music.data.Song(
                    id = "002gcuPM3LQpCi",
                    extra = mapOf("song_id" to "5105986"),
                ),
            ),
        )
        // 没有 extra 时，纯数字 id 也能直接用
        assertEquals(42L, provider.qqSeedSongId(com.github.mytv.music.data.Song(id = "42")))
        // 只有 MID：交给调用方查详情补，不拿 MID 冒充数字 id
        assertNull(provider.qqSeedSongId(com.github.mytv.music.data.Song(id = "002gcuPM3LQpCi")))
    }
}
