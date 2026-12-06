package com.github.mytv.music.data.native

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KuwoProviderTest {

    @Test
    fun `high tier requests reject low bitrate or wrong format responses`() {
        assertFalse(kuwoAudioMeetsQuality(128, "mp3", AudioQuality.High))
        assertFalse(kuwoAudioMeetsQuality(128, "mp3", AudioQuality.Lossless))
        assertFalse(kuwoAudioMeetsQuality(320, "mp3", AudioQuality.HiRes))
        assertFalse(kuwoAudioMeetsQuality(900, "flac", AudioQuality.HiRes))
    }

    @Test
    fun `equal or higher actual quality satisfies a locked tier`() {
        assertTrue(kuwoAudioMeetsQuality(320, "mp3", AudioQuality.High))
        assertTrue(kuwoAudioMeetsQuality(320, "mp3", AudioQuality.Standard))
        assertTrue(kuwoAudioMeetsQuality(900, "flac", AudioQuality.Lossless))
        assertTrue(kuwoAudioMeetsQuality(2000, "flac", AudioQuality.HiRes))
    }

    @Test
    fun `bitrate is normalized from bps and playable stream carries actual level`() {
        assertEquals(320, kuwoNormalizeBitrate(320_000))
        val stream = kuwoPlayableStream(KuwoProvider.KuwoAudioInfo("https://cdn/320.mp3", 320_000, "mp3"))
        assertEquals(320, stream.bitrate)
        assertEquals(AudioQuality.High.id, stream.level)
    }

    @Test
    fun `MINFO picks the highest available tier regardless of field order`() {
        val minfo = "format:mp3,bitrate:128,size:4.0mb;" +
            "format:flac,bitrate:2000,size:40.0mb;" +
            "format:mp3,bitrate:320,size:10.0mb"
        val best = KuwoProvider().bestKuwoMInfoFormat(minfo)

        assertEquals("flac", best?.format)
        assertEquals("2000", best?.bitrate)
        assertEquals(40L * 1024 * 1024, best?.size)
    }

    @Test
    fun `MINFO prefers lossless over a larger 320k file`() {
        val minfo = "format:mp3,bitrate:320,size:50.0mb;" +
            "format:flac,bitrate:900,size:30.0mb"
        val best = KuwoProvider().bestKuwoMInfoFormat(minfo)

        assertEquals("flac", best?.format)
        assertEquals("900", best?.bitrate)
    }

    @Test
    fun `empty MINFO does not invent a 128k tier`() {
        assertNull(KuwoProvider().bestKuwoMInfoFormat(""))
        assertNull(KuwoProvider().bestKuwoMInfoFormat("not-a-format"))
    }
}
