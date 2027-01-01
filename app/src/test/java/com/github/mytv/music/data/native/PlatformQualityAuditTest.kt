package com.github.mytv.music.data.native

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlatformQualityAuditTest {

    @Test
    fun `qq uses the returned stream tier instead of the requested filename tier`() {
        val requested = requireNotNull(qqQualityCandidateFor(AudioQuality.Master))
        val downgraded = requireNotNull(
            qqAudioInfo("AI00midmid.flac", "M800midmid.mp3", requested),
        )

        assertEquals(AudioQuality.High, downgraded.quality)
        assertFalse(qqAudioMeetsQuality(downgraded, AudioQuality.Master))
        assertTrue(qqAudioMeetsQuality(downgraded, AudioQuality.Standard))

        val stream = qqPlayableStream(downgraded)
        assertEquals("mp3", stream.ext)
        assertEquals(320, stream.bitrate)
        assertEquals(AudioQuality.High.id, stream.level)
    }

    @Test
    fun `qq accepts a higher actual tier for a locked request`() {
        val requested = requireNotNull(qqQualityCandidateFor(AudioQuality.Lossless))
        val upgraded = requireNotNull(
            qqAudioInfo("F000midmid.flac", "AI00midmid.flac", requested),
        )

        assertTrue(qqAudioMeetsQuality(upgraded, AudioQuality.Lossless))
        assertTrue(qqAudioInfoBetter(upgraded, requireNotNull(qqAudioInfo("F000midmid.flac", "F000midmid.flac", requested))))
    }

    @Test
    fun `qq selects the highest available tier instead of falling back to 128k`() {
        val standard = QQAudioInfo("https://cdn/M500mid.mp3", AudioQuality.Standard, "mp3", 128)
        val high = QQAudioInfo("https://cdn/M800mid.mp3", AudioQuality.High, "mp3", 320)
        val lossless = QQAudioInfo("https://cdn/F000mid.flac", AudioQuality.Lossless, "flac", 0)
        val master = QQAudioInfo("https://cdn/AI00mid.flac", AudioQuality.Master, "flac", 0)
        val unknown = QQAudioInfo("https://cdn/unknown.mp3", AudioQuality.Low, "mp3", 64)

        assertEquals(lossless, selectBestQQAudioInfo(listOf(standard, high, lossless)))
        assertEquals(lossless, selectBestQQAudioInfo(listOf(lossless, high, standard)))
        assertEquals(master, selectBestQQAudioInfo(listOf(standard, lossless, master, unknown)))
        assertEquals(standard, selectBestQQAudioInfo(listOf(unknown, standard)))
    }

    @Test
    fun `migu validates tone and carries actual preview metadata`() {
        val lossless = requireNotNull(miguAudioInfo("https://cdn/歌曲下载/flac/song.flac", "SQ", 900_000))
        assertEquals(AudioQuality.Lossless, lossless.quality)
        assertEquals(900, lossless.bitrate)
        assertTrue(miguAudioMeetsQuality(lossless, AudioQuality.High))
        assertFalse(miguAudioMeetsQuality(lossless, AudioQuality.HiRes))

        val master = requireNotNull(miguAudioInfo("https://cdn/歌曲下载/wav_32bit/song.wav", "ZQ32"))
        assertTrue(miguAudioMeetsQuality(master, AudioQuality.HiRes))
        assertEquals(AudioQuality.Master.id, miguPlayableStream(master).level)

        val trial = requireNotNull(miguAudioInfo("https://cdn/wav_3d_60s/song.mp3", "PQ", 128))
        assertTrue(miguPlayableStream(trial).preview)
    }

    @Test
    fun `qianqian measures bitrate and never hides a trial as a full stream`() {
        val candidate = requireNotNull(qianqianQualityCandidateFor(AudioQuality.High))
        val info = qianqianAudioInfo(
            url = "https://cdn/song.mp3",
            format = "mp3",
            size = 7_200_000L,
            duration = 180,
            requested = candidate,
            preview = false,
        )

        assertEquals(320, info.bitrate)
        assertEquals(AudioQuality.High, info.quality)
        assertTrue(qianqianAudioMeetsQuality(info, AudioQuality.Standard))
        assertFalse(qianqianAudioMeetsQuality(info, AudioQuality.Lossless))

        val trial = info.copy(preview = true)
        val stream = qianqianPlayableStream(trial)
        assertTrue(stream.preview)
        assertEquals(AudioQuality.High.id, stream.level)
    }

    @Test
    fun `netease does not trust an echoed level when bitrate proves a downgrade`() {
        val downgraded = NetEaseProvider.NeteaseStream(
            url = "https://cdn/song.mp3",
            level = "lossless",
            ext = "mp3",
            bitrate = 128,
        )

        assertEquals(AudioQuality.Standard, neteaseActualQuality(downgraded.level, downgraded.ext, downgraded.bitrate))
        assertFalse(neteaseAudioMeetsQuality(downgraded, AudioQuality.Lossless))
        assertEquals(AudioQuality.Standard.id, neteasePlayableStream(downgraded).level)

        val master = downgraded.copy(level = "jymaster", ext = "wav", bitrate = 2500)
        assertTrue(neteaseAudioMeetsQuality(master, AudioQuality.HiRes))
        assertTrue(neteaseStreamBetter(master, downgraded))
    }

    @Test
    fun `netease locked hi-res accepts flac vbr and pinned lossless succeeds`() {
        val hiRes = NetEaseProvider.NeteaseStream(
            url = "https://cdn/song.flac",
            level = "hires",
            ext = "flac",
            bitrate = 900,
        )
        assertEquals(AudioQuality.HiRes, neteaseActualQuality(hiRes.level, hiRes.ext, hiRes.bitrate))
        assertTrue(neteaseAudioMeetsQuality(hiRes, AudioQuality.HiRes))

        val lossless = hiRes.copy(level = "lossless")
        assertTrue(neteaseAudioMeetsQuality(lossless, AudioQuality.Lossless))
    }

    @Test
    fun `joox derives the actual tier from the stream url`() {
        assertEquals(AudioQuality.High, jooxQualityFromStreamUrl("https://cdn/M800/song.mp3"))
        val info = jooxAudioInfo("https://cdn/M800/song.mp3", AudioQuality.High)

        assertTrue(jooxAudioMeetsQuality(info, AudioQuality.Standard))
        assertFalse(jooxAudioMeetsQuality(info, AudioQuality.Lossless))
        val stream = jooxPlayableStream(info)
        assertEquals("mp3", stream.ext)
        assertEquals(320, stream.bitrate)
        assertEquals(AudioQuality.High.id, stream.level)
    }

    @Test
    fun `fivesing auto picks the highest non-empty tier and returns its real level`() {
        val links = FivesingAudioLinks(
            sq = "",
            hq = "https://cdn/hq.mp3",
            lq = "https://cdn/lq.mp3",
        )
        val info = requireNotNull(links.bestStream())

        assertEquals(AudioQuality.Higher, info.quality)
        assertTrue(fivesingAudioMeetsQuality(info, AudioQuality.Standard))
        val stream = fivesingPlayableStream(info)
        assertEquals(192, stream.bitrate)
        assertEquals(AudioQuality.Higher.id, stream.level)
    }

    @Test
    fun `jamendo returns the selected tier instead of stale song metadata`() {
        val info = jamendoAudioInfo("https://cdn/song.mp3", AudioQuality.High)

        assertTrue(jamendoAudioMeetsQuality(info, AudioQuality.Standard))
        assertFalse(jamendoAudioMeetsQuality(info, AudioQuality.Lossless))
        val stream = jamendoPlayableStream(info)
        assertEquals("mp3", stream.ext)
        assertEquals(320, stream.bitrate)
        assertEquals(AudioQuality.High.id, stream.level)
    }
}
