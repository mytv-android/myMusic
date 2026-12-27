package com.github.mytv.music.data.native

import com.github.mytv.music.data.Song
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KugouProviderTest {

    @Test
    fun `union vip fields become a reusable cookie session`() {
        val data = Json.parseToJsonElement(
            """{"vip_type":6,"vip_token":"concept-vip-token"}""",
        ).jsonObject
        val session = KugouProvider().parseKugouVipSession(data)
        assertEquals(KugouVipSession("6", "concept-vip-token"), session)

        val merged = parseKugouCookie(
            mergeKugouVipCookie(
                "token=login-token; userid=123; KUGOU_API_MID=mid; vip_type=1; vip_token=old",
                requireNotNull(session),
            ),
        )
        assertEquals("6", merged["vip_type"])
        assertEquals("concept-vip-token", merged["vip_token"])
        assertEquals("login-token", merged["token"])
    }

    @Test
    fun `union vip cookie is recognized as a vip session`() {
        assertTrue(kugouCookieHasVipSession("vip_type=6; vip_token=concept-token"))
        assertTrue(kugouCookieHasVipSession("vip_token=concept-token"))
        assertFalse(kugouCookieHasVipSession("vip_type=0; vip_token=concept-token"))
        assertFalse(kugouCookieHasVipSession("vip_type=6"))
    }

    @Test
    fun `union vip parser keeps token-only responses and rejects empty data`() {
        val provider = KugouProvider()
        val tokenOnly = Json.parseToJsonElement("""{"vip_token":"token"}""").jsonObject
        assertEquals(KugouVipSession(vipToken = "token"), provider.parseKugouVipSession(tokenOnly))
        assertNull(provider.parseKugouVipSession(null))
        assertNull(provider.parseKugouVipSession(Json.parseToJsonElement("{}").jsonObject))
    }

    @Test
    fun `auto candidate hashes are ordered high to low and deduplicated`() {
        val res = "1".repeat(32)
        val sq = "2".repeat(32)
        val ogg320 = "3".repeat(32)
        val hq = "4".repeat(32)
        val file = "5".repeat(32)
        val ogg128 = "6".repeat(32)
        val song = Song(
            id = file,
            source = "kugou",
            ext = "mp3",
            bitrate = 128,
            extra = mapOf(
                "hash" to file,
                "file_hash" to file,
                "ogg_128_hash" to ogg128,
                "hq_hash" to hq,
                "ogg_320_hash" to ogg320,
                "sq_hash" to sq,
                "res_hash" to res,
            ),
        )

        assertEquals(
            listOf(res, sq, ogg320, hq, file, ogg128),
            kugouCandidateHashes(song),
        )
    }

    @Test
    fun `auto fallback picks the best actual stream instead of the first 128k`() {
        val standard = Song(url = "https://cdn/128.mp3", ext = "mp3", bitrate = 128)
        val high = Song(url = "https://cdn/320.mp3", ext = "mp3", bitrate = 320)
        val lossless = Song(url = "https://cdn/900.flac", ext = "flac", bitrate = 900)

        assertEquals("https://cdn/320.mp3", kugouBestStream(listOf(standard, high))?.url)
        assertEquals("https://cdn/900.flac", kugouBestStream(listOf(standard, high, lossless))?.url)
    }

    @Test
    fun `long 320k stream is not mistaken for lossless by file size`() {
        val song = Song(
            url = "https://cdn/long.mp3",
            ext = "mp3",
            bitrate = 320,
            size = 100L * 1024 * 1024,
            duration = 2_000,
        )
        assertEquals(AudioQuality.High, kugouSongQuality(song))
    }

    @Test
    fun `v5 quality parameter follows the requested tier`() {
        assertEquals("high", kugouV5Quality(AudioQuality.HiRes))
        assertEquals("flac", kugouV5Quality(AudioQuality.Lossless))
        assertEquals("320", kugouV5Quality(AudioQuality.High))
        assertEquals("320", kugouV5Quality(AudioQuality.Higher))
        assertEquals("128", kugouV5Quality(AudioQuality.Standard))
        assertEquals("128", kugouV5Quality(AudioQuality.Low))
    }

    @Test
    fun `url candidate picks the best tier not above the requested one`() {
        val provider = KugouProvider()
        val root = Json.parseToJsonElement(
            """
            {
              "status": 1,
              "data": {
                "flac": {"url": ["http://cdn/a_quflac_x.flac"], "bitrate": 900, "extname": "flac"},
                "high": {"url": ["http://cdn/b_quhigh_x.flac"], "bitrate": 2000, "extname": "flac"},
                "320": {"url": ["http://cdn/c_qu320_x.mp3"], "bitrate": 320, "extname": "mp3"},
                "cover": {"url": "http://img/cover.jpg"}
              }
            }
            """.trimIndent(),
        ).jsonObject

        assertEquals("http://cdn/b_quhigh_x.flac", provider.pickKugouUrlCandidate(root)?.url)
        assertEquals(
            "http://cdn/a_quflac_x.flac",
            provider.pickKugouUrlCandidate(root, AudioQuality.Lossless)?.url,
        )
        assertEquals("http://cdn/c_qu320_x.mp3", provider.pickKugouUrlCandidate(root, AudioQuality.High)?.url)
        assertEquals("http://cdn/c_qu320_x.mp3", provider.pickKugouUrlCandidate(root, AudioQuality.Standard)?.url)
        assertEquals("high", provider.pickKugouUrlCandidate(root)?.quality)
        assertEquals("mp3", provider.pickKugouUrlCandidate(root, AudioQuality.High)?.ext)
    }

    @Test
    fun `url candidate handles nested arrays and skips non-http links`() {
        val provider = KugouProvider()
        val root = Json.parseToJsonElement(
            """
            {
              "data": [
                {
                  "play_url": ["javascript:void(0)", "http:\\/\\/cdn\\/nested_qu128_x.mp3"],
                  "backup_url": ["https://cdn/backup_qu320_x.mp3"]
                }
              ]
            }
            """.trimIndent(),
        ).jsonObject

        val picked = provider.pickKugouUrlCandidate(root)
        assertEquals("https://cdn/backup_qu320_x.mp3", picked?.url)
        assertEquals(4, picked?.level)
    }

    @Test
    fun `relate response fills missing high quality hashes and options`() {
        val provider = KugouProvider()
        val root = Json.parseToJsonElement(
            """
            {
              "status": 1,
              "error_code": 0,
              "data": [{
                "album_audio_id": 590964610,
                "relate_goods": [
                  {"quality": "128", "hash": "11111111111111111111111111111111", "privilege": 0, "status": 0, "info": {"filesize": 1000, "bitrate": 128000, "extname": "mp3"}},
                  {"quality": "hq", "hash": "22222222222222222222222222222222", "privilege": 0, "status": 0, "info": {"filesize": 3000, "bitrate": 320, "extname": "mp3"}},
                  {"quality": "sq", "hash": "33333333333333333333333333333333", "privilege": 10, "status": 0, "info": {"filesize": 9000, "bitrate": 900, "extname": "flac"}},
                  {"quality": "hires", "hash": "44444444444444444444444444444444", "privilege": 10, "status": 0, "info": {"filesize": 20000, "bitrate": 1500, "extname": "flac"}},
                  {"quality": "320", "hash": "55555555555555555555555555555555", "privilege": 0, "status": 1, "info": {"filesize": 3000, "bitrate": 320, "extname": "mp3"}}
                ]
              }]
            }
            """.trimIndent(),
        ).jsonObject
        val relate = provider.parseKugouRelateResponse(root)
        assertEquals("590964610", relate.albumAudioId)
        assertEquals(listOf("128", "320", "flac", "high", "320"), relate.items.map { it.quality })
        assertEquals(128, relate.items.first().bitrate)
        assertEquals("mp3", relate.items.first().ext)

        val base = Song(
            id = "11111111111111111111111111111111",
            source = "kugou",
            extra = mapOf("hash" to "11111111111111111111111111111111"),
        )
        assertTrue(needsKugouRelate(base))
        val enriched = kugouSongWithRelate(base, relate)
        assertEquals("22222222222222222222222222222222", enriched.extra["hq_hash"])
        assertEquals("22222222222222222222222222222222", enriched.extra["ogg_320_hash"])
        assertEquals("33333333333333333333333333333333", enriched.extra["sq_hash"])
        assertEquals("44444444444444444444444444444444", enriched.extra["res_hash"])
        assertEquals("590964610", enriched.extra["album_audio_id"])
        assertFalse(needsKugouRelate(enriched))

        val vipOptions = kugouAvailableQualityOptions(relate, isVip = true)
        assertEquals(
            listOf(AudioQuality.HiRes, AudioQuality.Lossless, AudioQuality.High, AudioQuality.Standard),
            vipOptions.map { it.value },
        )
        assertEquals(listOf(AudioQuality.Standard), kugouAvailableQualityOptions(relate, isVip = false).map { it.value })
    }

    @Test
    fun `relate quality names accept aliases and numeric levels`() {
        assertEquals("320", kugouRelateQualityName("hq", 0))
        assertEquals("flac", kugouRelateQualityName("sq", 0))
        assertEquals("high", kugouRelateQualityName("hires", 0))
        assertEquals("super", kugouRelateQualityName("viper_tape", 0))
        assertEquals("128", kugouRelateQualityName("", 2))
        assertEquals("320", kugouRelateQualityName("", 4))
        assertEquals("flac", kugouRelateQualityName("", 5))
        assertEquals("high", kugouRelateQualityName("", 6))
        assertEquals("", kugouRelateQualityName("multitrack", 0))
    }

    @Test
    fun `song quality uses url markers and keeps kbps bitrates intact`() {
        val marked128 = Song(url = "http://cdn/x_qu128_y.mp3", ext = "mp3", bitrate = 320)
        assertEquals(AudioQuality.Standard, kugouSongQuality(marked128))

        val markedFlac = Song(url = "http://cdn/x_quflac_y.flac", ext = "flac", bitrate = 1035)
        assertEquals(AudioQuality.Lossless, kugouSongQuality(markedFlac))

        val hires = Song(url = "http://cdn/plain.flac", ext = "flac", bitrate = 1035)
        assertEquals(AudioQuality.HiRes, kugouSongQuality(hires))

        assertEquals(1035, kugouBitrateKbps(1035))
        assertEquals(128, kugouBitrateKbps(128000))
        assertEquals("flac", resolveKugouExt("", "high", "http://cdn/plain"))
        assertEquals("mp3", resolveKugouExt("", "320", "http://cdn/plain"))
        assertEquals("flac", resolveKugouExt("", "", "http://cdn/plain.flac"))
    }

    @Test
    fun `missing response bitrate uses actual size and original duration for level`() {
        val original = Song(url = "https://cdn/old.mp3", bitrate = 128, duration = 200)
        val actual = Song(
            url = "https://cdn/actual.mp3",
            bitrate = 0,
            size = 22_500_000L,
            duration = 0,
        )

        val stream = kugouPlayableStream(actual, original)
        assertEquals(900, stream.bitrate)
        assertEquals(AudioQuality.Lossless.id, stream.level)
    }

    @Test
    fun `playable stream reports actual format bitrate and level`() {
        val original = Song(url = "https://cdn/old.mp3", ext = "mp3", bitrate = 128, duration = 200)
        val actual = Song(
            url = "https://cdn/actual.flac",
            ext = "flac",
            bitrate = 900,
            duration = 200,
            extra = mapOf("hash" to "2".repeat(32)),
        )

        val stream = kugouPlayableStream(actual, original)
        assertEquals("flac", stream.ext)
        assertEquals(900, stream.bitrate)
        assertEquals(AudioQuality.Lossless.id, stream.level)
    }
}
