package com.github.mytv.music

import com.github.mytv.music.data.native.NeteaseDownloadData
import com.github.mytv.music.data.native.neteaseLevelCandidates
import com.github.mytv.music.data.native.neteaseMembershipLabel
import com.github.mytv.music.data.native.neteaseVipLabel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NeteaseQualityTest {

    private val allLevels = listOf("jymaster", "sky", "jyeffect", "hires", "lossless", "exhigh")

    @Test
    fun `unknown level descends through every level`() {
        assertEquals(allLevels, neteaseLevelCandidates(""))
        assertEquals(allLevels, neteaseLevelCandidates("whatever"))
    }

    @Test
    fun `hires song falls through lossless before exhigh`() {
        assertEquals(listOf("hires", "lossless", "exhigh"), neteaseLevelCandidates("hires"))
    }

    @Test
    fun `master song keeps the full chain`() {
        assertEquals(allLevels, neteaseLevelCandidates("jymaster"))
    }

    @Test
    fun `vip-only master song still reaches lossless`() {
        assertEquals(
            listOf("jyeffect", "hires", "lossless", "exhigh"),
            neteaseLevelCandidates("jyeffect"),
        )
    }

    @Test
    fun `lossless song asks lossless before exhigh`() {
        assertEquals(listOf("lossless", "exhigh"), neteaseLevelCandidates("lossless"))
    }

    @Test
    fun `exhigh and standard songs only ask for exhigh`() {
        assertEquals(listOf("exhigh"), neteaseLevelCandidates("exhigh"))
        assertEquals(listOf("exhigh"), neteaseLevelCandidates("standard"))
        assertEquals(listOf("exhigh"), neteaseLevelCandidates("higher"))
    }

    @Test
    fun `level matching is case insensitive`() {
        assertEquals(neteaseLevelCandidates("hires"), neteaseLevelCandidates("HIRES"))
    }

    @Test
    fun `vip labels use decimal vipType flags`() {
        assertEquals("黑胶VIP", neteaseVipLabel(10))
        assertEquals("黑胶VIP", neteaseVipLabel(11))
        assertEquals("黑胶SVIP", neteaseVipLabel(110))
        assertEquals("会员", neteaseVipLabel(1))
        assertNull(neteaseVipLabel(0))
    }

    @Test
    fun `membership label reads product and level from vip info`() {
        val now = 1_000_000L
        val svip = json(
            """
            {"redVipLevel":7,"redplus":{"vipCode":300,"vipLevel":7,"expireTime":2000000},
             "associator":{"vipCode":100,"vipLevel":6,"expireTime":2000000}}
            """,
        )
        assertEquals("黑胶SVIP V7", neteaseMembershipLabel(svip, now))

        val vip = json(
            """
            {"redVipLevel":5,"redplus":null,
             "associator":{"vipCode":100,"vipLevel":5,"expireTime":2000000}}
            """,
        )
        assertEquals("黑胶VIP V5", neteaseMembershipLabel(vip, now))

        val musicPackage = json(
            """
            {"redVipLevel":0,"musicPackage":{"vipCode":220,"vipLevel":3,"expireTime":2000000}}
            """,
        )
        assertEquals("音乐包 V3", neteaseMembershipLabel(musicPackage, now))

        val expired = json(
            """
            {"redVipLevel":3,"associator":{"vipCode":100,"vipLevel":3,"expireTime":999}}
            """,
        )
        assertNull(neteaseMembershipLabel(expired, now))
        assertNull(neteaseMembershipLabel(null, now))
    }

    @Test
    fun `freeTrialInfo marks trial streams`() {
        val json = Json { ignoreUnknownKeys = true }
        val trial = json.decodeFromString<NeteaseDownloadData>(
            """
            {"url":"https://m704.music.126.net/xxx.mp3","code":200,"br":128000,"type":"mp3",
             "freeTrialInfo":{"start":0,"end":30000}}
            """.trimIndent(),
        )
        assertTrue(trial.preview)

        val full = json.decodeFromString<NeteaseDownloadData>(
            """{"url":"https://m704.music.126.net/xxx.mp3","br":320000,"type":"mp3","freeTrialInfo":null}""",
        )
        assertFalse(full.preview)

        val absent = json.decodeFromString<NeteaseDownloadData>(
            """{"url":"https://m704.music.126.net/xxx.flac","br":900000,"type":"flac","level":"lossless"}""",
        )
        assertFalse(absent.preview)
    }

    private fun json(text: String) = Json.parseToJsonElement(text.trimIndent()).jsonObject
}
