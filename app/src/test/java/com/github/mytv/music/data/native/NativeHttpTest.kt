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
}
