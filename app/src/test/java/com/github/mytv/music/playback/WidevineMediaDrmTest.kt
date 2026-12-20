package com.github.mytv.music.playback

import android.os.PersistableBundle
import androidx.media3.common.C
import androidx.media3.common.DrmInitData
import androidx.media3.decoder.CryptoConfig
import androidx.media3.exoplayer.drm.ExoMediaDrm
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class WidevineMediaDrmTest {

    @After
    fun reset() {
        WidevineMediaDrm.l1Unusable = false
    }

    @Test
    fun `falls back to L3 when L1 cannot build a provisioning request`() {
        // #141：一加 Android 17 的 L1 走 provisioning 4.0，getProvisionRequest 直接抛 cdm err 323
        val created = mutableListOf<FakeDrm>()
        val drm = WidevineMediaDrm(
            C.WIDEVINE_UUID,
            newDrm = { FakeDrm(l1Broken = true).also(created::add) },
            secureDecoderAvailable = { true },
        )
        val events = mutableListOf<ExoMediaDrm>()
        drm.setOnEventListener { mediaDrm, _, _, _, _ -> events += mediaDrm }

        val request = drm.getProvisionRequest()

        assertEquals(FakeDrm.PROVISION_URL, request.defaultUrl)
        WidevineMediaDrm.checkProvisionRequest(request)
        assertTrue(drm.isForcedL3)
        assertTrue(WidevineMediaDrm.l1Unusable)
        assertEquals(2, created.size)
        assertTrue("旧的 L1 实例要放掉", created[0].released)
        assertEquals("L3", created[1].level)
        // 监听器挪到新实例上，回调里报的仍是包装本身
        created[1].fireEvent()
        assertSame(drm, events.single())
        // 证书写进去以后会话开在 L3 上，L3 不走安全解码器
        drm.provideProvisionResponse(ByteArray(4))
        val session = drm.openSession()
        assertFalse(drm.requiresSecureDecoder(session, "audio/mp4a-latm"))
    }

    @Test
    fun `later instances start at L3 once L1 is known to be broken`() {
        WidevineMediaDrm.l1Unusable = true
        val created = mutableListOf<FakeDrm>()
        val drm = WidevineMediaDrm(C.WIDEVINE_UUID, newDrm = { FakeDrm(l1Broken = true).also(created::add) })
        assertTrue(drm.isForcedL3)
        assertEquals(1, created.size)
        assertEquals("L3", created[0].level)
        assertEquals(FakeDrm.PROVISION_URL, drm.getProvisionRequest().defaultUrl)
    }

    @Test
    fun `never throws from getProvisionRequest even when L3 fails too`() {
        val drm = WidevineMediaDrm(C.WIDEVINE_UUID, newDrm = { FakeDrm(l1Broken = true, l3Broken = true) })
        val request = drm.getProvisionRequest()
        val error = assertThrows(IllegalStateException::class.java) { WidevineMediaDrm.checkProvisionRequest(request) }
        assertTrue(error.message!!, error.message!!.contains("cdmError"))
    }

    @Test
    fun `keeps L1 when it provisions fine and prefers the secure decoder`() {
        val created = mutableListOf<FakeDrm>()
        val drm = WidevineMediaDrm(
            C.WIDEVINE_UUID,
            newDrm = { FakeDrm().also(created::add) },
            secureDecoderAvailable = { true },
        )
        val request = drm.getProvisionRequest()
        WidevineMediaDrm.checkProvisionRequest(request)
        assertFalse(drm.isForcedL3)
        assertFalse(WidevineMediaDrm.l1Unusable)
        assertEquals(1, created.size)
        assertTrue(drm.requiresSecureDecoder(drm.openSession(), "audio/mp4a-latm"))
    }

    @Test
    fun `does not switch level while a session is open on the old instance`() {
        val created = mutableListOf<FakeDrm>()
        val drm = WidevineMediaDrm(C.WIDEVINE_UUID, newDrm = { FakeDrm(l1Broken = true).also(created::add) })
        drm.openSession()
        val request = drm.getProvisionRequest()
        assertThrows(IllegalStateException::class.java) { WidevineMediaDrm.checkProvisionRequest(request) }
        assertFalse(drm.isForcedL3)
        assertEquals(1, created.size)
    }

    @Test
    fun `releases the underlying drm only after the last reference`() {
        val created = mutableListOf<FakeDrm>()
        val drm = WidevineMediaDrm(C.WIDEVINE_UUID, newDrm = { FakeDrm().also(created::add) })
        drm.acquire()
        drm.release()
        assertFalse(created[0].released)
        drm.release()
        assertTrue(created[0].released)
    }

    @Test
    fun `replays the setup on the L3 replacement`() {
        val created = mutableListOf<FakeDrm>()
        val drm = WidevineMediaDrm(
            C.WIDEVINE_UUID,
            newDrm = { FakeDrm(l1Broken = true).also(created::add) },
            configure = { it.setPropertyByteArray("serviceCertificate", byteArrayOf(1, 2, 3)) },
        )
        drm.setPropertyString("sessionSharing", "enable")
        drm.getProvisionRequest()
        val replacement = created[1]
        assertEquals(listOf<Byte>(1, 2, 3), replacement.bytes["serviceCertificate"]?.toList())
        assertEquals("enable", replacement.strings["sessionSharing"])
    }

    /** 只模拟用得到的那几件事：安全等级、证书请求、会话计数、事件回调。 */
    private class FakeDrm(
        private val l1Broken: Boolean = false,
        private val l3Broken: Boolean = false,
    ) : ExoMediaDrm {
        var level = "L1"
        var released = false
        val strings = HashMap<String, String>()
        val bytes = HashMap<String, ByteArray>()
        private var listener: ExoMediaDrm.OnEventListener? = null
        private var nextSession = 0

        fun fireEvent() {
            listener?.onEvent(this, byteArrayOf(1), 1, 0, null)
        }

        override fun getProvisionRequest(): ExoMediaDrm.ProvisionRequest {
            val broken = if (level == "L3") l3Broken else l1Broken
            if (broken) {
                // 真机是 MediaDrm.MediaDrmStateException，它就是 IllegalStateException 的子类
                throw IllegalStateException("{\"cdmError\":323,\"context\":14,\"oemError\":1}: ERROR_DRM_GENERIC_OEM\ncdm err: 323")
            }
            return ExoMediaDrm.ProvisionRequest(byteArrayOf(9), PROVISION_URL)
        }

        override fun provideProvisionResponse(response: ByteArray) = Unit

        override fun setPropertyString(propertyName: String, value: String) {
            if (propertyName == "securityLevel") level = value else strings[propertyName] = value
        }

        override fun getPropertyString(propertyName: String): String =
            if (propertyName == "securityLevel") level else strings[propertyName].orEmpty()

        override fun setPropertyByteArray(propertyName: String, value: ByteArray) {
            bytes[propertyName] = value
        }

        override fun getPropertyByteArray(propertyName: String): ByteArray = bytes[propertyName] ?: ByteArray(0)

        override fun setOnEventListener(listener: ExoMediaDrm.OnEventListener?) {
            this.listener = listener
        }

        override fun setOnKeyStatusChangeListener(listener: ExoMediaDrm.OnKeyStatusChangeListener?) = Unit

        override fun setOnExpirationUpdateListener(listener: ExoMediaDrm.OnExpirationUpdateListener?) = Unit

        override fun openSession(): ByteArray = byteArrayOf((++nextSession).toByte())

        override fun closeSession(sessionId: ByteArray) = Unit

        override fun getKeyRequest(
            scope: ByteArray,
            schemeDatas: List<DrmInitData.SchemeData>?,
            keyType: Int,
            optionalParameters: HashMap<String, String>?,
        ): ExoMediaDrm.KeyRequest = ExoMediaDrm.KeyRequest(ByteArray(0), "")

        override fun provideKeyResponse(scope: ByteArray, response: ByteArray): ByteArray? = null

        override fun queryKeyStatus(sessionId: ByteArray): Map<String, String> = emptyMap()

        override fun requiresSecureDecoder(sessionId: ByteArray, mimeType: String): Boolean = false

        override fun acquire() = Unit

        override fun release() {
            released = true
        }

        override fun restoreKeys(sessionId: ByteArray, keySetId: ByteArray) = Unit

        override fun getMetrics(): PersistableBundle? = null

        override fun createCryptoConfig(sessionId: ByteArray): CryptoConfig = throw UnsupportedOperationException()

        override fun getCryptoType(): Int = C.CRYPTO_TYPE_UNSUPPORTED

        companion object {
            const val PROVISION_URL = "https://www.googleapis.com/certificateprovisioning/v1/devicecertificates/create"
        }
    }
}
