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
        assertEquals("192", kugouV5Quality(AudioQuality.Higher))
        assertEquals("128", kugouV5Quality(AudioQuality.Standard))
        assertEquals("64", kugouV5Quality(AudioQuality.Low))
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
