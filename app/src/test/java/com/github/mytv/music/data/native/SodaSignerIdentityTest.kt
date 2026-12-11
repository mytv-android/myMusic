package com.github.mytv.music.data.native

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/**
 * 签名器设备身份（issue #114）：URL 里的 device_id 必须是签名器自己那份。
 * 本地兜底指纹（32 位十六进制）拿去签名会被服务端按陌生设备拒绝，会员曲只剩试听。
 */
class SodaSignerIdentityTest {

    private val server = MockWebServer()

    @Before
    fun setUp() {
        server.start()
    }

    @After
    fun tearDown() {
        // 恢复出厂默认（别的用例可能共享同一个 JVM 的静态状态）
        SodaProvider.configureSigner("", "", enabled = true)
        SodaProvider.configureLoginDevice("", "")
        server.close()
    }

    @Test
    fun businessFallbackPrefersLoginDeviceOverReportFingerprint() {
        // 带 Cookie 的私有接口校验设备指纹：16 位登录设备号优先于 32 位上报指纹
        SodaProvider.configureFallbackDeviceId("b6605b3ff12a4d5b9e3c7a1d2e8f4a9b")
        SodaProvider.configureLoginDevice("6693956536572985", "309239544211609")
        assertEquals("6693956536572985", SodaProvider.businessFallbackDeviceId())
    }

    private fun signerResponse(deviceId: String = ""): MockResponse {
        val extra = if (deviceId.isEmpty()) "" else ""","device_id":"$deviceId""""
        return MockResponse.Builder()
            .addHeader("Content-Type", "application/json")
            .body("""{"ok":true$extra,"headers":{"X-Helios":"h","X-Medusa":"m"}}""")
            .build()
    }

    private fun configure() {
        SodaProvider.configureLoginDevice("", "")
        SodaProvider.configureFallbackDeviceId("b6605b3ff12a4d5b9e3c7a1d2e8f4a9b")
        SodaProvider.configureSigner(server.url("/sign").toString(), "")
    }

    @Test
    fun deviceIdComesFromSignerNotLocalFingerprint() = runBlocking {
        server.enqueue(signerResponse("1022300354942847"))
        configure()
        val deviceId = SodaProvider().resolveSignerDeviceId()
        assertEquals("1022300354942847", deviceId)

        val body = Json.parseToJsonElement(server.takeRequest().body!!.toByteArray().decodeToString()).jsonObject
        val url = body["url"]!!.jsonPrimitive.content
        assertFalse("探测请求不能点名设备号：$url", url.contains("device_id"))
        assertFalse(url.contains("fp="))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun discoveredDeviceIdIsCached() = runBlocking {
        server.enqueue(signerResponse("1022300354942847"))
        configure()
        val provider = SodaProvider()
        assertEquals("1022300354942847", provider.resolveSignerDeviceId())
        assertEquals("1022300354942847", provider.resolveSignerDeviceId())
        assertEquals(1, server.requestCount)
    }

    @Test
    fun oldSignerWithoutDeviceIdFallsBackToLocalFingerprint() = runBlocking {
        server.enqueue(signerResponse())
        configure()
        assertEquals("b6605b3ff12a4d5b9e3c7a1d2e8f4a9b", SodaProvider().resolveSignerDeviceId())
    }

    @Test
    fun unreachableSignerStillReturnsLocalFingerprint() = runBlocking {
        // 探测失败只降级、不抛：播放上报这类非强制签名的路径还要能用
        SodaProvider.configureLoginDevice("", "")
        SodaProvider.configureFallbackDeviceId("b6605b3ff12a4d5b9e3c7a1d2e8f4a9b")
        SodaProvider.configureSigner("http://127.0.0.1:1/sign", "")
        assertEquals("b6605b3ff12a4d5b9e3c7a1d2e8f4a9b", SodaProvider().resolveSignerDeviceId())
    }
}
