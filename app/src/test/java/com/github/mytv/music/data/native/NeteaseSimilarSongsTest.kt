package com.github.mytv.music.data.native

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 网易云相似歌曲：只覆盖响应映射，不联网。 */
class NeteaseSimilarSongsTest {
    @Test
    fun mapsLegacySongShape() {
        val songs = NetEaseProvider().similarSongsOf(
            root(
                """{"code":200,"songs":[
                   {"id":11,"name":"样本甲","artists":[{"name":"歌手甲"},{"name":"歌手乙"}],
                    "album":{"id":9,"name":"专辑","picUrl":"https://p1/cover.jpg"},"duration":215000},
                   {"id":12,"name":"样本乙","artists":[{"name":"歌手丙"}],
                    "album":{"id":10,"name":"专辑二"},"duration":180500}
                ]}""",
            ),
            seed = "1",
        )
        assertEquals(listOf("11", "12"), songs.map { it.id })
        assertEquals("样本甲", songs[0].name)
        assertEquals("歌手甲、歌手乙", songs[0].artist)
        assertEquals("专辑", songs[0].album)
        assertEquals("9", songs[0].albumId)
        assertEquals(215, songs[0].duration)
        assertEquals("netease", songs[0].source)
        assertEquals("https://p1/cover.jpg", songs[0].cover)
        assertEquals(mapOf("song_id" to "11"), songs[0].extra)
    }

    @Test
    fun removesSeedAndDuplicates() {
        val songs = NetEaseProvider().similarSongsOf(
            root(
                """{"code":200,"songs":[
                   {"id":1,"name":"种子","artists":[],"album":{},"duration":1000},
                   {"id":2,"name":"A","artists":[],"album":{},"duration":1000},
                   {"id":2,"name":"A 重复","artists":[],"album":{},"duration":1000}
                ]}""",
            ),
            seed = "1",
        )
        assertEquals(listOf("2"), songs.map { it.id })
    }

    @Test
    fun skipsBrokenEntries() {
        val songs = NetEaseProvider().similarSongsOf(
            root(
                """{"code":200,"songs":[
                   {"name":"没有 id"},
                   {"id":3},
                   {"id":4,"name":"正常","artists":[],"album":{},"duration":1000}
                ]}""",
            ),
            seed = "99",
        )
        assertEquals(listOf("4"), songs.map { it.id })
    }

    @Test
    fun emptySongsIsNotAnError() {
        val songs = NetEaseProvider().similarSongsOf(root("""{"code":200,"songs":[]}"""), seed = "1")
        assertTrue(songs.isEmpty())
    }

    private fun root(raw: String) = Json.parseToJsonElement(raw).jsonObject
}
