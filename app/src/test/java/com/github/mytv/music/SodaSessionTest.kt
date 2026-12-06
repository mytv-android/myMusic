package com.github.mytv.music

import com.github.mytv.music.data.mergeCookieHeader
import com.github.mytv.music.data.native.sodaLoginExpiredHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SodaSessionTest {
    @Test
    fun cookieRotationReplacesOnlyReturnedFields() {
        val merged = mergeCookieHeader(
            "sessionid=old; sid_guard=keep; token=a=b=c",
            mapOf("sessionid" to "new", "odin_tt" to "odin"),
        )
        assertEquals("sessionid=new; sid_guard=keep; token=a=b=c; odin_tt=odin", merged)
    }

    @Test
    fun emptyCookieValueRemovesTheField() {
        assertEquals(
            "sessionid=keep",
            mergeCookieHeader("sessionid=keep; sid_tt=expired", mapOf("sid_tt" to "")),
        )
    }

    @Test
    fun onlyDefiniteAuthenticationFailuresAreLoginExpiry() {
        assertTrue(sodaLoginExpiredHttp("HTTP 401 Unauthorized"))
        assertTrue(sodaLoginExpiredHttp("HTTP 403 Forbidden: session expired"))
        assertFalse(sodaLoginExpiredHttp("HTTP 403 Forbidden"))
        assertFalse(sodaLoginExpiredHttp("HTTP 500 Internal Server Error"))
    }
}
