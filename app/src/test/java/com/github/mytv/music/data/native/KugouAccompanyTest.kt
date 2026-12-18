package com.github.mytv.music.data.native

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class KugouAccompanyTest {
    @Test
    fun `sign matches the golden vector of the matching api`() {
        // 和 KuGouMusicApi 同一算法用 Python 算的；同一组参数实测接口返回 status=1（《晴天》的打分伴奏）
        val query = KugouAccompany.signedQuery("b3a52a7a958bf0aed0ebfba2e9a818b7", 32100650, "周杰伦 - 晴天")
        val params = query.split("&").associate { part ->
            val (key, value) = part.split("=", limit = 2)
            key to URLDecoder.decode(value, "UTF-8")
        }
        assertEquals("00fa9b7af910ba1e", params["sign"])
        assertEquals("周杰伦 - 晴天", params["fileName"])
        assertEquals(listOf("appid", "fileName", "hash", "isteen", "mixId", "platform", "usemkv", "version", "sign"), params.keys.toList())
        // 空格编成 %20，不能是 +（签名按原文算，服务端按 %20 解）
        assertTrue("fileName=%E5%91%A8%E6%9D%B0%E4%BC%A6%20-%20%E6%99%B4%E5%A4%A9" in query)
    }

    @Test
    fun `parses the matched accompaniment`() {
        val body = """{"status":1,"error_code":0,"data":{"hash":"E8B9ACDAA9F62838FFB1B6D0AA01C7DB","remark":"打分伴奏",
            "duration":"269000","songname":" 晴天 ","singername":"周杰伦","accompany_id":123}}"""
        val match = KugouAccompany.parseMatch(body)!!
        assertEquals("e8b9acdaa9f62838ffb1b6d0aa01c7db", match.hash)
        assertEquals(269_000L, match.durationMs)
        assertEquals("晴天", match.name)
        assertTrue(match.scoring)
        assertFalse(KugouAccompany.Match("a".repeat(32), 0, "KTV版伴奏", "", "").scoring)
        assertTrue(KugouAccompany.Match("a".repeat(32), 0, "和声伴奏", "", "").scoring)
    }

    @Test
    fun `no accompaniment or a broken body gives null`() {
        assertNull(KugouAccompany.parseMatch("""{"status":0,"error_code":20001,"data":null}"""))
        assertNull(KugouAccompany.parseMatch("""{"status":1,"data":{"hash":""}}"""))
        assertNull(KugouAccompany.parseMatch(""))
    }

    @Test
    fun `tracker url comes as a string or an array`() {
        assertEquals(
            "https://a.example/x.mp3",
            KugouAccompany.parseTrackerUrl("""{"status":1,"url":"https://a.example/x.mp3"}"""),
        )
        assertEquals(
            "http://b.example/y.mp3",
            KugouAccompany.parseTrackerUrl("""{"status":1,"url":"","mp3Url":["http://b.example/y.mp3","http://c.example/z.mp3"]}"""),
        )
        assertNull(KugouAccompany.parseTrackerUrl("""{"status":2,"error":"需要付费"}"""))
    }
}
