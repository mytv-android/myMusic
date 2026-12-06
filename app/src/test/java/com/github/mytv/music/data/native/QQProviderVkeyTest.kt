package com.github.mytv.music.data.native

import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class QQProviderVkeyTest {

    @Test
    fun `vkey request carries the account uin and music key signature`() {
        val candidate = requireNotNull(qqQualityCandidateFor(AudioQuality.Lossless))
        val body = QQProvider().qqVkeyBody(
            cookie = "uin=o123456; qm_keyst=music-key; qqmusic_key=ignored",
            songMid = "0039MnYb0qxYhV",
            candidates = listOf(candidate),
        )

        val comm = body["comm"]!!.jsonObject
        assertEquals("123456", comm["uin"]!!.jsonPrimitive.content)
        assertEquals("24", comm["ct"]!!.jsonPrimitive.content)
        assertEquals(hash33("music-key").toString(), comm["g_tk"]!!.jsonPrimitive.content)
        assertEquals(comm["g_tk"], comm["g_tk_new_20200303"])

        val param = body["req_1"]!!.jsonObject["param"]!!.jsonObject
        assertEquals("123456", param["uin"]!!.jsonPrimitive.content)
        assertEquals("0", param["ctx"]!!.jsonPrimitive.content)
        assertFalse(param.containsKey("loginflag"))
        assertFalse(param.containsKey("platform"))
        assertEquals(
            "F0000039MnYb0qxYhV0039MnYb0qxYhV.flac",
            param["filename"]!!.jsonArray.single().jsonPrimitive.content,
        )
    }

    @Test
    fun `vkey request keeps anonymous defaults without a music key`() {
        val candidate = requireNotNull(qqQualityCandidateFor(AudioQuality.Standard))
        val body = QQProvider().qqVkeyBody("", "mid", listOf(candidate))

        val comm = body["comm"]!!.jsonObject
        assertEquals("0", comm["uin"]!!.jsonPrimitive.content)
        assertEquals("5381", comm["g_tk"]!!.jsonPrimitive.content)
        assertEquals("0", body["req_1"]!!.jsonObject["param"]!!.jsonObject["uin"]!!.jsonPrimitive.content)
    }

    @Test
    fun `account identity prefers the music id returned by login`() {
        val (uin, _) = QQProvider().qqLogin("uin=o111111; qm_str_musicid=o222222; qm_keyst=music-key")
        assertEquals("222222", uin)
    }

    private fun hash33(value: String): Int {
        var hash = 5381
        for (char in value) {
            hash += (hash shl 5) + char.code
        }
        return hash and 0x7fffffff
    }
}
