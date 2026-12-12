package com.github.mytv.music.ui

import com.github.mytv.music.playback.PlaybackOrigin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 电视收起播放页的返回落点：详见 [tvPlayerBackToOrigin]。 */
class TvPlayerBackTest {
    private val chartOrigin = PlaybackOrigin("collection", "Chart|qq|26", "飙升榜")

    @Test
    fun `首页直接起播的榜单回到来源详情页`() {
        assertTrue(tvPlayerBackToOrigin(isTv = true, atTabRoot = true, origin = chartOrigin, hasSong = true))
    }

    @Test
    fun `手机和平板照旧原地收起`() {
        assertFalse(tvPlayerBackToOrigin(isTv = false, atTabRoot = true, origin = chartOrigin, hasSong = true))
    }

    @Test
    fun `详情页上收起播放页不跳走`() {
        assertFalse(tvPlayerBackToOrigin(isTv = true, atTabRoot = false, origin = chartOrigin, hasSong = true))
    }

    @Test
    fun `听歌模式、单首播放和自建歌单没有平台详情页`() {
        assertFalse(tvPlayerBackToOrigin(isTv = true, atTabRoot = true, origin = null, hasSong = true))
        assertFalse(
            tvPlayerBackToOrigin(
                isTv = true,
                atTabRoot = true,
                origin = PlaybackOrigin("local", "7", "跑步"),
                hasSong = true,
            ),
        )
    }

    @Test
    fun `没有在播的歌时照常收起`() {
        assertFalse(tvPlayerBackToOrigin(isTv = true, atTabRoot = true, origin = chartOrigin, hasSong = false))
    }

    @Test
    fun `来源 key 为空时不跳转`() {
        assertFalse(
            tvPlayerBackToOrigin(
                isTv = true,
                atTabRoot = true,
                origin = PlaybackOrigin("collection", "", "飙升榜"),
                hasSong = true,
            ),
        )
    }
}
