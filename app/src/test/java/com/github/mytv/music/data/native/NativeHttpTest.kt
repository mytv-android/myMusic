package com.github.mytv.music.data.native

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NativeHttpTest {
    @Test
    fun blankCookieHeaderIsOmitted() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(body = "ok"))
            NativeHttp.getResponse(
                server.url("/").toString(),
                headers = mapOf("Cookie" to ""),
                cookie = "",
            )
            assertNull(server.takeRequest().headers["Cookie"])
        }
    }

    @Test
    fun blankHeaderDoesNotEraseRealCookie() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(MockResponse(body = "ok"))
            NativeHttp.getResponse(
                server.url("/").toString(),
                headers = mapOf("Cookie" to "  "),
                cookie = "sessionid=keep",
            )
            assertEquals("sessionid=keep", server.takeRequest().headers["Cookie"])
        }
    }

    @Test
    fun setCookieValuesAreReturnedWithoutAttributes() = runBlocking {
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse.Builder()
                    .body("ok")
                    .addHeader("Set-Cookie", "sessionid=new; Path=/; HttpOnly")
                    .addHeader("Set-Cookie", "sid_tt=; Max-Age=0; Path=/")
                    .build(),
            )
            val response = NativeHttp.getResponse(server.url("/").toString())
            assertEquals("new", response.cookies["sessionid"])
            assertEquals("", response.cookies["sid_tt"])
            assertEquals(2, response.cookies.size)
        }
    }
    @Test
    fun clearingCookieForAnotherDomainDoesNotEraseTheValueSetInTheSameResponse() = runBlocking {
        // #143：check_sig 的 302 先种 graph.qq.com 的 p_skey、再删 qq.com 的同名 cookie
        MockWebServer().use { server ->
            server.start()
            server.enqueue(
                MockResponse.Builder()
                    .code(302)
                    .addHeader("Location", "https://graph.qq.com/oauth2.0/login_jump")
                    .addHeader("Set-Cookie", "p_skey=real-key;Path=/;Domain=graph.qq.com;Secure;HttpOnly;SameSite=None;")
                    .addHeader("Set-Cookie", "p_skey=; Path=/; Domain=qq.com; Expires=Thu, 01 Jan 1970 00:00:00 GMT")
                    .addHeader("Set-Cookie", "p_uin=o0123456;Path=/;Domain=graph.qq.com;Secure;")
                    .build(),
            )
            val response = NativeHttp.getResponse(server.url("/check_sig").toString(), followRedirects = false)
            assertEquals("real-key", response.cookies["p_skey"])
            assertEquals("o0123456", response.cookies["p_uin"])
            assertEquals("https://graph.qq.com/oauth2.0/login_jump", response.location)
        }
    }

    @Test
    fun removalsAreRecognizedByEmptyValueMaxAgeOrPastExpiry() {
        val now = 1_766_000_000_000L // 2025-12
        val cookies = parseSetCookies(
            listOf(
                "a=1; Path=/",
                "a=deleted; EXPIRES=Thu, 01-Jan-1970 00:00:00 GMT; PATH=/; DOMAIN=qq.com;",
                "b=; Path=/",
                "c=2; Max-Age=0",
                "d=3; EXPIRES=Wed, 17-Dec-2036 06:28:38 GMT; PATH=/; DOMAIN=ui.ptlogin2.qq.com",
                "e=4; Max-Age=3600",
                "f=; Max-Age=0",
                "f=5; Domain=graph.qq.com",
                "g=6",
                "g=7",
            ),
            nowMs = now,
        )
        assertEquals("1", cookies["a"])
        assertEquals("", cookies["b"])
        assertEquals("", cookies["c"])
        assertEquals("3", cookies["d"])
        assertEquals("4", cookies["e"])
        assertEquals("5", cookies["f"])
        // 两个真值：和以前一样后来的为准
        assertEquals("7", cookies["g"])
    }
}
