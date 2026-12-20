package com.github.mytv.music.data.native

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun `qr data url must be a real image payload`() {
        val image = "data:image/png;base64," + "A".repeat(256)
        assertTrue(isUsableQrDataUrl(image))
        assertFalse(isUsableQrDataUrl(""))
        // 部分 WebView 画布编码失败时返回非空但解不出图的串，不能当成二维码
        assertFalse(isUsableQrDataUrl("data:,"))
        assertFalse(isUsableQrDataUrl("data:image/png;base64,"))
        assertFalse(isUsableQrDataUrl("https://xui.ptlogin2.qq.com/ssl/ptqrshow?$image"))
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
    @Test
    fun `login cookie needs a non empty p_skey under its exact name`() {
        assertEquals("abc", cookieHeaderValue("uin=o1; p_skey=abc; skey=@x", "p_skey"))
        // #143：以前按子串找 `p_skey=`，空值和别的名字都会被当成扫码成功
        assertEquals("", cookieHeaderValue("uin=o1; p_skey=; skey=@x", "p_skey"))
        assertEquals("", cookieHeaderValue("pt_p_skey=abc; uin=o1", "p_skey"))
        assertEquals("", cookieHeaderValue("", "p_skey"))
    }

    @Test
    fun `merged cookies keep the first non empty value so graph wins`() {
        val merged = mergeCookieHeaders(
            listOf(
                "p_skey=graph-key; uin=o0123; p_uin=o0123",
                "qrsig=q; p_skey=; pt_login_sig=s",
                "p_skey=stale-y-key; uin=o9999",
                "",
            ),
        )
        assertEquals("graph-key", merged["p_skey"])
        assertEquals("o0123", merged["uin"])
        assertEquals("q", merged["qrsig"])
        assertEquals("s", merged["pt_login_sig"])
    }

    @Test
    fun `cookie domains cover the host and every parent above the top level`() {
        assertEquals(listOf("xui.ptlogin2.qq.com", "ptlogin2.qq.com", "qq.com"), cookieDomainsOf("xui.ptlogin2.qq.com"))
        assertEquals(listOf("graph.qq.com", "qq.com"), cookieDomainsOf("graph.qq.com"))
        assertEquals(listOf("qq.com"), cookieDomainsOf("qq.com"))
    }
}
