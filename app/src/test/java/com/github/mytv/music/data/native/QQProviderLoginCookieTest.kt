package com.github.mytv.music.data.native

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class QQProviderLoginCookieTest {

    private val provider = QQProvider()

    @Test
    fun `ptlogin keys are not treated as qq music keys`() {
        val cookies = mapOf(
            "p_skey" to "ptlogin-key",
            "skey" to "ptlogin-session",
            "p_uin" to "o123456",
        )

        assertEquals("", provider.qqMusicKey(cookies))
        val normalized = provider.normalizeQQMusicCookies(cookies)
        assertFalse(normalized.containsKey("qm_keyst"))
        assertFalse(normalized.containsKey("qqmusic_key"))
    }

    @Test
    fun `real music key is recognized before normalization`() {
        val cookies = mapOf(
            "p_skey" to "ptlogin-key",
            "qqmusic_key" to "real-music-key",
        )

        assertEquals("real-music-key", provider.qqMusicKey(cookies))
    }

    @Test
    fun `normalization aliases a real music key without using ptlogin fallback`() {
        val normalized = provider.normalizeQQMusicCookies(
            mapOf(
                "p_skey" to "ptlogin-key",
                "musickey" to "real-music-key",
            ),
        )

        assertEquals("real-music-key", normalized["qm_keyst"])
        assertEquals("real-music-key", normalized["qqmusic_key"])
        assertEquals("ptlogin-key", normalized["p_skey"])
    }
}
