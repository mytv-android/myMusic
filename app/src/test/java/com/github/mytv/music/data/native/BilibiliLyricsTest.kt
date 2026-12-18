package com.github.mytv.music.data.native

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BilibiliLyricsTest {
    @Test
    fun `wbi signature matches the documented golden vector`() {
        val query = BilibiliLyrics.signedQuery(
            mapOf("foo" to "114", "bar" to "514", "zab" to "1919810"),
            imgKey = "7cd084941338484aae1ad9425b84077c",
            subKey = "4932caff0ff746eab6f01bf08b70ac45",
            wts = 1702204169L,
        )
        assertEquals("bar=514&foo=114&wts=1702204169&zab=1919810&w_rid=8f6f2b5b3d485fe1886cec6a0be8c5d4", query)
    }

    @Test
    fun `wbi keys come from the nav image urls`() {
        val body = """
            {"code":-101,"data":{"wbi_img":{
              "img_url":"https://i0.hdslb.com/bfs/wbi/7cd084941338484aae1ad9425b84077c.png",
              "sub_url":"https://i0.hdslb.com/bfs/wbi/4932caff0ff746eab6f01bf08b70ac45.png"}}}
        """.trimIndent()
        assertEquals(
            "7cd084941338484aae1ad9425b84077c" to "4932caff0ff746eab6f01bf08b70ac45",
            BilibiliLyrics.parseWbiKeys(body),
        )
        assertNull(BilibiliLyrics.parseWbiKeys("{}"))
    }

    @Test
    fun `prefers chinese cc subtitles over ai and foreign tracks`() {
        val subs = listOf(
            BilibiliSubtitle(id = 1, lan = "en-US", subtitleUrl = "//aisubtitle.hdslb.com/en.json"),
            BilibiliSubtitle(id = 2, lan = "ai-zh", subtitleUrl = "//aisubtitle.hdslb.com/ai.json"),
            BilibiliSubtitle(id = 3, lan = "zh-CN", subtitleUrl = "//aisubtitle.hdslb.com/zh.json"),
            BilibiliSubtitle(id = 4, lan = "zh-Hant", subtitleUrl = "//aisubtitle.hdslb.com/hant.json"),
        )
        assertEquals(3L, BilibiliLyrics.pickSubtitle(subs)?.id)
        assertEquals(4L, BilibiliLyrics.pickSubtitle(subs.drop(3) + subs[1])?.id)
        assertEquals(2L, BilibiliLyrics.pickSubtitle(listOf(subs[0], subs[1]))?.id)
        assertNull(BilibiliLyrics.pickSubtitle(emptyList()))
    }

    @Test
    fun `subtitle json becomes timestamped lrc`() {
        val body = """
            {"body":[
              {"from":0.0,"to":2.575,"content":"不能走太快"},
              {"from":2.826744,"to":7.826744,"content":"Just tell me"},
              {"from":62.9,"to":64.1,"content":"换行\n也拼成一行"}
            ]}
        """.trimIndent()
        assertEquals(
            "[00:00.00]不能走太快\n[00:02.83]Just tell me\n[01:02.90]换行 也拼成一行",
            BilibiliLyrics.subtitleToLrc(body),
        )
        assertEquals("https://aisubtitle.hdslb.com/a.json", BilibiliLyrics.normalizeSubtitleUrl("//aisubtitle.hdslb.com/a.json"))
    }

    @Test
    fun `player response exposes subtitle code and tracks`() {
        val body = """
            {"code":0,"data":{"subtitle":{"subtitles":[
              {"id":12,"lan":"zh-CN","lan_doc":"中文","subtitle_url":"//aisubtitle.hdslb.com/zh.json"}
            ]}}}
        """.trimIndent()
        val page = BilibiliLyrics.parseSubtitlePage(body)
        assertEquals(0, page.code)
        assertEquals(listOf("zh.json"), page.subtitles.map { it.subtitleUrl.substringAfterLast('/') })
        assertEquals(-403, BilibiliLyrics.parseSubtitlePage("{\"code\":-403}").code)
    }
}
