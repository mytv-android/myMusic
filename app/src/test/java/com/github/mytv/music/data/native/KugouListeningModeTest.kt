package com.github.mytv.music.data.native

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 酷狗听歌模式：每日推荐与猜你喜欢的入口和响应解析。
 *
 * 这里只覆盖不联网的部分（模式列表、未登录提示、样本 JSON 解析）；
 * 真实出歌要登录态，单测不碰网络。
 */
class KugouListeningModeTest {
    @Test
    fun includesDailyAndGuessModes() = runBlocking {
        val modes = KugouProvider().listeningModes("")
        assertEquals("daily", modes.first().id)
        assertEquals("每日推荐", modes.first().name)
        assertTrue(modes.any { it.id == "guess" && it.name == "猜你喜欢" })
        assertTrue(modes.all { it.source == "kugou" && it.group == "推荐" })
        assertTrue(modes.all { it.extra["need_login"] == "true" })
    }

    @Test
    fun modesWithoutLoginAskForLogin() = runBlocking {
        val provider = KugouProvider()
        for (mode in provider.listeningModes("")) {
            val error = runCatching { provider.listeningModeSongs("", mode) }.exceptionOrNull()
            assertTrue(error is IllegalStateException)
            assertTrue(error?.message.orEmpty().contains("登录"))
        }
        val notLoggedIn = runCatching {
            provider.listeningModeSongs("token=abc; userid=0", provider.listeningModes("").first())
        }.exceptionOrNull()
        assertTrue(notLoggedIn?.message.orEmpty().contains("登录"))
    }

    @Test
    fun unknownModeIsRejected() = runBlocking {
        val provider = KugouProvider()
        val mode = provider.listeningModes("").first().copy(id = "unknown")
        val error = runCatching { provider.listeningModeSongs("", mode) }.exceptionOrNull()
        assertTrue(error is IllegalArgumentException)
    }

    @Test
    fun dailyParsesFlatShapeAndDropsDuplicatesAndBrokenEntries() {
        val body = """
            {
              "status": 1,
              "error_code": 0,
              "errcode": 0,
              "data": {
                "song_list": [
                  {
                    "hash": "abcdef0123456789abcdef0123456789",
                    "sqhash": "11111111111111111111111111111111",
                    "320hash": "22222222222222222222222222222222",
                    "songname": "每日样本",
                    "author_name": "歌手甲、歌手乙",
                    "album_name": "每日专辑",
                    "album_id": "9",
                    "audio_id": 12345,
                    "album_audio_id": 67890,
                    "duration": 215,
                    "filesize": 3456789,
                    "sizable_cover": "http://p1/daily_{size}.jpg",
                    "privilege": 8,
                    "trans_param": {
                      "ogg_320_hash": "33333333333333333333333333333333",
                      "ogg_128_hash": "44444444444444444444444444444444"
                    }
                  },
                  {
                    "hash": "abcdef0123456789abcdef0123456789",
                    "songname": "重复项",
                    "author_name": "歌手甲",
                    "duration": 100
                  },
                  {
                    "hash": "00000000000000000000000000000000",
                    "songname": "没有有效 hash"
                  }
                ]
              }
            }
        """.trimIndent()
        val songs = KugouProvider().parseListeningModeSongs(body, "每日推荐")
        assertEquals(1, songs.size)
        val song = songs.single()
        assertEquals("abcdef0123456789abcdef0123456789", song.id)
        assertEquals("每日样本", song.name)
        assertEquals("歌手甲、歌手乙", song.artist)
        assertEquals("每日专辑", song.album)
        assertEquals("9", song.albumId)
        assertEquals(215, song.duration)
        assertEquals(3456789L, song.size)
        assertEquals(128, song.bitrate)
        assertEquals("https://p1/daily_240.jpg", song.cover)
        assertEquals("kugou", song.source)
        assertEquals("https://www.kugou.com/song/#hash=abcdef0123456789abcdef0123456789", song.link)
        assertEquals(
            mapOf(
                "hash" to "abcdef0123456789abcdef0123456789",
                "file_hash" to "abcdef0123456789abcdef0123456789",
                "sq_hash" to "11111111111111111111111111111111",
                "hq_hash" to "22222222222222222222222222222222",
                "res_hash" to "",
                "high_hash" to "",
                "ogg_320_hash" to "33333333333333333333333333333333",
                "ogg_128_hash" to "44444444444444444444444444444444",
                "mv_hash" to "",
                "audio_id" to "12345",
                "album_audio_id" to "67890",
                "album_id" to "9",
                "privilege" to "8",
            ),
            song.extra,
        )
    }

    @Test
    fun guessParsesNestedShapeWithMillisDurationAndFilenameFallback() {
        val body = """
            {
              "status": 1,
              "data": {
                "song_list": [
                  {
                    "audio_info": {
                      "hash": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                      "duration": 198000,
                      "filesize": 3000000
                    },
                    "base": {
                      "audio_name": "电台样本",
                      "author_name": "歌手丙",
                      "album_name": "电台专辑",
                      "album_id": 42,
                      "album_audio_id": 777
                    },
                    "sizable_cover": "http://p2/guess_{size}.jpg"
                  },
                  {
                    "audio_info": {"hash": "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"},
                    "filename": "歌手丁 - 文件名拆出的歌",
                    "duration": 180000,
                    "trans_param": {"union_cover": "https://p3/union_{size}.jpg"}
                  }
                ]
              }
            }
        """.trimIndent()
        val songs = KugouProvider().parseListeningModeSongs(body, "猜你喜欢")
        assertEquals(2, songs.size)

        val first = songs[0]
        assertEquals("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", first.id)
        assertEquals("电台样本", first.name)
        assertEquals("歌手丙", first.artist)
        assertEquals("电台专辑", first.album)
        assertEquals("42", first.albumId)
        assertEquals(198, first.duration)
        assertEquals(3000000L, first.size)
        assertEquals("https://p2/guess_240.jpg", first.cover)
        assertEquals("777", first.extra["album_audio_id"])
        assertEquals("", first.extra["audio_id"])

        val second = songs[1]
        assertEquals("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", second.id)
        assertEquals("文件名拆出的歌", second.name)
        assertEquals("歌手丁", second.artist)
        assertEquals(180, second.duration)
        assertEquals("https://p3/union_240.jpg", second.cover)
    }

    @Test
    fun parserFailsOnUpstreamErrorAndEmptyList() {
        val provider = KugouProvider()
        val statusError = runCatching {
            provider.parseListeningModeSongs(
                """{"status":0,"error_code":20010,"error":"need login"}""",
                "每日推荐",
            )
        }.exceptionOrNull()
        assertTrue(statusError is IllegalStateException)
        assertTrue(statusError?.message.orEmpty().contains("20010"))
        assertTrue(statusError?.message.orEmpty().contains("need login"))

        val codeError = runCatching {
            provider.parseListeningModeSongs("""{"status":1,"error_code":1}""", "猜你喜欢")
        }.exceptionOrNull()
        assertTrue(codeError is IllegalStateException)
        assertTrue(codeError?.message.orEmpty().contains("error_code"))

        val empty = runCatching {
            provider.parseListeningModeSongs("""{"status":1,"data":{"song_list":[]}}""", "每日推荐")
        }.exceptionOrNull()
        assertTrue(empty is IllegalStateException)
        assertTrue(empty?.message.orEmpty().contains("暂时没有歌曲"))

        val invalid = runCatching {
            provider.parseListeningModeSongs("not json", "每日推荐")
        }.exceptionOrNull()
        assertTrue(invalid is IllegalStateException)
        assertTrue(invalid?.message.orEmpty().contains("not json"))
    }
}
