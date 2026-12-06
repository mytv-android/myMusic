package com.github.mytv.music.data.native

import com.github.mytv.music.data.Song
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** 第二组平台的取流回归：Auto 实选最高档、锁档允许更高档、回传真实元数据与会话 Cookie 轮换。 */
class SecondGroupProviderStreamTest {

    @Test
    fun `bilibili auto picks highest actual candidate and locked quality accepts better`() {
        val hiRes = BilibiliAudioCandidate(
            option = AudioQualityOption(AudioQuality.HiRes, "Hi-Res", "flac"),
            url = "https://example/hires.flac",
            id = 30251,
            ext = "flac",
            bitrate = 0,
        )
        val atmos = hiRes.copy(
            option = AudioQualityOption(AudioQuality.Atmos, "Atmos", "m4a"),
            url = "https://example/atmos.m4s",
            id = 30250,
            ext = "m4a",
        )
        val high = hiRes.copy(
            option = AudioQualityOption(AudioQuality.High, "High", "m4a", 192),
            url = "https://example/high.m4s",
            id = 30280,
            ext = "m4a",
            bitrate = 302,
        )
        val standard = high.copy(
            option = AudioQualityOption(AudioQuality.Standard, "Standard", "m4a", 132),
            url = "https://example/standard.m4s",
            id = 30232,
            bitrate = 132,
        )

        assertEquals(hiRes, bilibiliSelectAudioCandidate(listOf(standard, high, atmos, hiRes), AudioQuality.Auto))
        // 用户锁 High，接口回 HiRes 也算达标，不能因为 actual != requested 把地址丢掉。
        assertEquals(hiRes, bilibiliSelectAudioCandidate(listOf(standard, high, hiRes), AudioQuality.High))
        assertThrows(IllegalStateException::class.java) {
            bilibiliSelectAudioCandidate(listOf(standard), AudioQuality.High)
        }
        assertThrows(IllegalArgumentException::class.java) {
            bilibiliSelectAudioCandidate(listOf(hiRes), AudioQuality.Lossless)
        }

        val stream = bilibiliPlayableStream(high)
        assertEquals("m4a", stream.ext)
        assertEquals(302, stream.bitrate)
        assertEquals(AudioQuality.High.id, stream.level)
    }

    @Test
    fun `bilibili qr polling preserves and rotates cookies`() {
        assertEquals(
            "SESSDATA=new; bili_jct=kept",
            mergeBilibiliCookies(
                "SESSDATA=old; bili_jct=kept",
                mapOf("SESSDATA" to "new"),
            ),
        )
    }

    @Test
    fun `youtube auto uses real bitrate before itag preference`() {
        val player = Json.parseToJsonElement(
            """
            {"streamingData":{"adaptiveFormats":[
              {"itag":140,"mimeType":"audio/mp4","bitrate":128000,"url":"https://example/a.m4a"},
              {"itag":251,"mimeType":"audio/webm","bitrate":160000,"url":"https://example/b.webm"},
              {"itag":139,"mimeType":"audio/mp4","bitrate":48000,"url":"https://example/c.m4a"}
            ]}}
            """.trimIndent(),
        ).let { it as kotlinx.serialization.json.JsonObject }

        val format = youtubeAudioFormat(player)
        assertEquals("https://example/b.webm", format?.url)
        assertEquals("webm", format?.ext)
        assertEquals(160, format?.bitrate)
        assertEquals(AudioQuality.High, format?.quality)
    }

    @Test
    fun `youtube equal bitrate prefers m4a and quality ladder accepts higher`() {
        val player = Json.parseToJsonElement(
            """
            {"streamingData":{"adaptiveFormats":[
              {"itag":251,"mimeType":"audio/webm","bitrate":128000,"url":"https://example/a.webm"},
              {"itag":140,"mimeType":"audio/mp4","bitrate":128000,"url":"https://example/b.m4a"}
            ]}}
            """.trimIndent(),
        ).let { it as kotlinx.serialization.json.JsonObject }

        val format = youtubeAudioFormat(player)
        assertEquals("https://example/b.m4a", format?.url)
        assertEquals("m4a", format?.ext)
        assertTrue(YOUTUBE_MUSIC_QUALITY_LADDER.atLeast(AudioQuality.High, AudioQuality.Standard))
        assertFalse(YOUTUBE_MUSIC_QUALITY_LADDER.atLeast(AudioQuality.Low, AudioQuality.High))
    }

    @Test
    fun `mhub normalizes bitrate and never guesses an unknown tier`() {
        assertEquals(320, mhubNormalizeBitrate(320_000))
        assertEquals(320, mhubNormalizeBitrate(320))
        assertEquals(AudioQuality.HiRes, mhubAudioQuality("flac", 1_200))
        assertEquals(AudioQuality.Lossless, mhubAudioQuality("flac", 0))
        assertEquals(AudioQuality.High, mhubAudioQuality("m4a", 320))
        assertNull(mhubAudioQuality("m4a", 0))

        assertTrue(mhubPreparedMeetsQuality("flac", 0, AudioQuality.High))
        assertFalse(mhubPreparedMeetsQuality("m4a", 128, AudioQuality.Lossless))
        assertFalse(mhubPreparedMeetsQuality("m4a", 0, AudioQuality.High))
    }

    @Test
    fun `spotify preview is always marked and uses refreshed url metadata`() {
        val stream = spotifyPreviewStream("https://example/preview.mp3")
        assertTrue(stream.preview)
        assertEquals(AudioQuality.Preview.id, stream.level)
        assertEquals("mp3", stream.ext)
        assertEquals(0, stream.bitrate)
        assertEquals("mp3", spotifyPreviewStream("https://example/preview").ext)
    }

    @Test
    fun `spotify locked full quality fails instead of returning cached preview`() {
        val provider = SpotifyProvider()
        val song = Song(
            id = "2sFepQNyl1WjpROruP8bJ0",
            source = "spotify",
            url = "https://example/old-preview.mp3",
        )
        assertThrows(IllegalStateException::class.java) {
            runBlocking { provider.playableStream("", song, java.io.File("."), AudioQuality.High) }
        }
    }

    @Test
    fun `spotify refresh uses rotated token and preserves rotated cookies`() {
        assertEquals("rotated", spotifyRefreshToken("original", "rotated"))
        assertEquals("original", spotifyRefreshToken("original", ""))
        assertEquals(
            "sp_t=new; session=kept",
            mergeSpotifyCookies("sp_t=old; session=kept", mapOf("sp_t" to "new")),
        )
    }

    @Test
    fun `apple retry replaces stale authorization and previews carry their level`() {
        val headers = appleBearerHeaders(
            "new-token",
            mapOf("Authorization" to "Bearer old-token", "Origin" to "https://music.apple.com"),
        )
        assertEquals("Bearer new-token", headers["Authorization"])
        assertEquals("https://music.apple.com", headers["Origin"])

        val preview = applePreviewStream("https://example/preview.m4a")
        assertTrue(preview.preview)
        assertEquals(AudioQuality.Preview.id, preview.level)
        assertEquals(AudioQuality.High, appleAudioQuality("audio-stereo-256", 269))
        assertEquals(AudioQuality.Standard, appleAudioQuality("audio-stereo-128", 150))
        assertEquals(AudioQuality.Low, appleAudioQuality("audio-HE-stereo-64", 80))
    }

    @Test
    fun `yunting replay prefers fresh high url then low`() {
        assertEquals("https://example/high.m4a", yuntingPreferredReplayUrl("https://example/high.m4a", "https://example/low.m4a"))
        assertEquals("https://example/low.m4a", yuntingPreferredReplayUrl(null, "https://example/low.m4a"))
        assertEquals("", yuntingPreferredReplayUrl(" ", null))
    }
}
