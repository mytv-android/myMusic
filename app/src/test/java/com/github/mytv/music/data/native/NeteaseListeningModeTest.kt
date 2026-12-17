package com.github.mytv.music.data.native

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 网易云听歌模式：心动模式的入口与响应解析。
 *
 * 这里只覆盖不联网的部分（模式列表、未登录提示、样本 JSON 解析）；
 * 真实生成并播放队列要授权的登录环境，单测不碰网络。
 */
class NeteaseListeningModeTest {
    @Test
    fun includesHeartbeatAndRoamModes() = runBlocking {
        val modes = NetEaseProvider().listeningModes("")
        assertTrue(modes.any { it.id == "heartbeat" && it.name == "心动模式" })
        assertTrue(modes.any { it.id == "fm:DEFAULT" })
    }

    @Test
    fun dailyIsFirstAndHeartbeatKeepsSavedSongsMark() = runBlocking {
        // 每日推荐排最前当主推荐，需要登录；心动模式要靠「我喜欢的音乐」当种子
        val modes = NetEaseProvider().listeningModes("")
        assertEquals("daily", modes.first().id)
        assertEquals("推荐", modes.first().group)
        assertEquals("true", modes.first().extra["need_login"])
        assertEquals("true", modes.first { it.id == "heartbeat" }.extra["need_saved_songs"])
        // 私人漫游那几个不带这个标记，「自动」仍然会落到默认模式
        assertTrue(modes.filter { it.id.startsWith("fm:") }.none { it.extra["need_saved_songs"] == "true" })
    }

    @Test
    fun includesDailyMode() = runBlocking {
        val modes = NetEaseProvider().listeningModes("")
        assertTrue(modes.any { it.id == "daily" && it.name == "每日推荐" })
    }

    @Test
    fun dailyWithoutLoginAsksForLogin() = runBlocking {
        val provider = NetEaseProvider()
        val mode = provider.listeningModes("").first { it.id == "daily" }
        val error = runCatching { provider.listeningModeSongs("", mode) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("登录"))
    }

    @Test
    fun dailyParsesSongsAndDeduplicates() {
        val body = """
            {
              "code": 200,
              "data": {
                "dailySongs": [
                  {
                    "id": 1888197717,
                    "name": "每日样本",
                    "ar": [{"id": 1, "name": "歌手甲"}, {"id": 2, "name": "歌手乙"}],
                    "al": {"id": 9, "name": "每日专辑", "picUrl": "https://p1/daily.jpg"},
                    "dt": 215000,
                    "privilege": {"maxBrLevel": "exhigh", "plLevel": "higher"}
                  },
                  {
                    "id": 1888197717,
                    "name": "重复项",
                    "ar": [{"name": "歌手甲"}],
                    "al": {"id": 9, "name": "每日专辑", "picUrl": "https://p1/daily.jpg"},
                    "dt": 215000
                  },
                  {"id": 0, "name": "没有 id 的歌"}
                ]
              }
            }
        """.trimIndent()
        val songs = NetEaseProvider().parseDailySongs(body)
        assertEquals(1, songs.size)
        val first = songs.single()
        assertEquals("1888197717", first.id)
        assertEquals("每日样本", first.name)
        assertEquals("歌手甲、歌手乙", first.artist)
        assertEquals("每日专辑", first.album)
        assertEquals("9", first.albumId)
        assertEquals("https://p1/daily.jpg", first.cover)
        assertEquals(215, first.duration)
        assertEquals("netease", first.source)
        assertEquals("https://music.163.com/#/song?id=1888197717", first.link)
        assertEquals(mapOf("song_id" to "1888197717", "netease_level" to "exhigh"), first.extra)
    }

    @Test
    fun dailyParsesLegacyShapeAndFailsOnUpstreamError() {
        val legacy = NetEaseProvider().parseDailySongs(
            """
            {
              "code": 200,
              "recommend": [
                {"id": 7, "name": "旧接口样本", "artists": [{"name": "歌手丁"}],
                 "album": {"name": "专辑", "blurPicUrl": "https://p2/blur.jpg"}, "duration": 180000}
              ]
            }
            """.trimIndent(),
        )
        assertEquals(1, legacy.size)
        assertEquals("7", legacy.single().id)
        assertEquals("歌手丁", legacy.single().artist)
        assertEquals("https://p2/blur.jpg", legacy.single().cover)

        val login = runCatching {
            NetEaseProvider().parseDailySongs("""{"code":301}""")
        }.exceptionOrNull()
        assertTrue(login is IllegalStateException)
        assertTrue(login?.message.orEmpty().contains("登录"))
        val failed = runCatching {
            NetEaseProvider().parseDailySongs("""{"code":500}""")
        }.exceptionOrNull()
        assertTrue(failed is IllegalStateException)
        assertTrue(failed?.message.orEmpty().contains("500"))
        val empty = runCatching {
            NetEaseProvider().parseDailySongs("""{"code":200,"data":{"dailySongs":[]}}""")
        }.exceptionOrNull()
        assertTrue(empty is IllegalStateException)
        assertTrue(empty?.message.orEmpty().contains("没有歌曲"))
    }

    @Test
    fun heartbeatWithoutLoginAsksForLogin() = runBlocking {
        // 未登录时先给出可读提示，不去打接口
        val provider = NetEaseProvider()
        val mode = provider.listeningModes("").first { it.id == "heartbeat" }
        val error = runCatching { provider.listeningModeSongs("", mode) }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("登录"))
    }

    @Test
    fun heartbeatSongAcceptsNewFieldShape() {
        // 新版接口字段：ar / al / dt
        val song = songOf(
            """{"id":123,"name":"样本","ar":[{"name":"歌手甲"},{"name":"歌手乙"}],
               "al":{"id":9,"name":"专辑","picUrl":"https://p1/cover.jpg"},"dt":215000}""",
        )!!
        assertEquals("123", song.id)
        assertEquals("样本", song.name)
        assertEquals("歌手甲、歌手乙", song.artist)
        assertEquals("专辑", song.album)
        assertEquals("9", song.albumId)
        assertEquals(215, song.duration)
        assertEquals("netease", song.source)
        assertEquals("https://p1/cover.jpg", song.cover)
        assertEquals(mapOf("song_id" to "123"), song.extra)
    }

    @Test
    fun heartbeatSongAcceptsLegacyFieldShape() {
        // 旧版接口字段：artists / album / duration，没有高清封面时退回模糊封面
        val song = songOf(
            """{"id":456,"name":"旧样本","artists":[{"name":"歌手丙"}],
               "album":{"name":"旧专辑","blurPicUrl":"https://p2/blur.jpg"},"duration":180500}""",
        )!!
        assertEquals("歌手丙", song.artist)
        assertEquals("旧专辑", song.album)
        assertEquals("https://p2/blur.jpg", song.cover)
        assertEquals(180, song.duration)
    }

    @Test
    fun heartbeatSongAcceptsSongInfoWrapper() {
        // 真实接口把歌曲放在 songInfo 里，外层只是候选条目；字段仍沿用新版 ar/al/dt
        val song = songOf(
            """{"songInfo":{"id":789,"name":"包裹样本","ar":[{"name":"歌手丁"}],
               "al":{"id":10,"name":"包裹专辑","picUrl":"https://p3/wrapped.jpg"},"dt":200500}}""",
        )!!
        assertEquals("789", song.id)
        assertEquals("包裹样本", song.name)
        assertEquals("歌手丁", song.artist)
        assertEquals("包裹专辑", song.album)
        assertEquals("10", song.albumId)
        assertEquals(200, song.duration)
        assertEquals("https://p3/wrapped.jpg", song.cover)
    }

    @Test
    fun heartbeatSongSkipsBrokenWrappedEntries() {
        // 包裹项里没有 songInfo、songInfo 为空或缺少 id/name 时跳过，不让整批失败
        assertNull(songOf("""{"songInfo":null}"""))
        assertNull(songOf("""{"songInfo":{}}"""))
        assertNull(songOf("""{"songInfo":{"name":"没有 id"}}"""))
        assertNull(songOf("""{"songInfo":{"id":2}}"""))
    }

    @Test
    fun heartbeatSongSkipsEntriesWithoutIdOrName() {
        // 队列里混进残缺项时跳过这一首，不让整批失败
        assertNull(songOf("""{"name":"没有 id"}"""))
        assertNull(songOf("""{"id":1}"""))
    }

    private fun songOf(raw: String) =
        NetEaseProvider().heartbeatSong(Json.parseToJsonElement(raw).jsonObject)
}
