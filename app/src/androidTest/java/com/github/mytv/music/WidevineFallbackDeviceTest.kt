package com.github.mytv.music

import android.media.MediaDrm
import android.media.NotProvisionedException
import android.os.Handler
import android.os.HandlerThread
import android.os.PersistableBundle
import androidx.media3.common.C
import androidx.media3.common.DrmInitData
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.decoder.CryptoConfig
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.drm.DefaultDrmSessionManager
import androidx.media3.exoplayer.drm.DrmSession
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.mytv.music.playback.WidevineMediaDrm
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * #141：L1 拿不到设备证书时（一加 OPD2415 / Android 17，`getProvisionRequest` 抛 cdm err 323）
 * 不能闪退，要退到 L3 继续放。模拟器只有 L3，L1 的故障用包装在真 CDM 前面模拟；
 * 退下来以后的 L3 是设备上真的 Widevine，证书请求真的发到 Google 的证书端点。
 */
@OptIn(UnstableApi::class)
@RunWith(AndroidJUnit4::class)
class WidevineFallbackDeviceTest {

    @After
    fun reset() {
        WidevineMediaDrm.l1Unusable = false
    }

    @Test
    fun fallsBackToTheRealL3CdmAndProvisionsIt() {
        assumeTrue("设备没有 Widevine", MediaDrm.isCryptoSchemeSupported(C.WIDEVINE_UUID))
        val instances = mutableListOf<ExoMediaDrm>()
        val drm = WidevineMediaDrm(C.WIDEVINE_UUID, newDrm = { uuid ->
            val real = FrameworkMediaDrm.newInstance(uuid)
            (if (instances.isEmpty()) L1ProvisioningBroken(real) else real).also { instances += it }
        })

        val request = drm.getProvisionRequest()

        assertTrue(drm.isForcedL3)
        assertEquals(2, instances.size)
        assertEquals("L3", drm.getPropertyString("securityLevel"))
        WidevineMediaDrm.checkProvisionRequest(request)
        assertTrue(request.data.isNotEmpty())
        val response = HttpMediaDrmCallback(null, DefaultHttpDataSource.Factory())
            .executeProvisionRequest(C.WIDEVINE_UUID, request)
        drm.provideProvisionResponse(response.data)
        val session = drm.openSession()
        assertNotNull(drm.createCryptoConfig(session))
        assertFalse(drm.requiresSecureDecoder(session, MimeTypes.AUDIO_AAC))
        drm.closeSession(session)
        drm.release()
    }

    @Test
    fun provisioningThatCannotStartEndsAsASessionErrorInsteadOfACrash() {
        val playback = PlaybackThread()
        val provisionCalls = CountDownLatch(1)
        val release = CountDownLatch(1)
        val manager = DefaultDrmSessionManager.Builder()
            .setMultiSession(true)
            .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID) { uuid ->
                WidevineMediaDrm(uuid, newDrm = { NeverProvisionedDrm() })
            }
            .build(object : MediaDrmCallback {
                override fun executeProvisionRequest(uuid: UUID, request: ExoMediaDrm.ProvisionRequest): MediaDrmCallback.Response {
                    provisionCalls.countDown()
                    // 卡住第一份请求，让第二个会话排队等 provisioning
                    release.await(10, TimeUnit.SECONDS)
                    WidevineMediaDrm.checkProvisionRequest(request)
                    error("标记过的失败请求不该走到这里")
                }

                override fun executeKeyRequest(uuid: UUID, request: ExoMediaDrm.KeyRequest): MediaDrmCallback.Response =
                    error("没开出会话就不会要授权")
            })
        val sessions = arrayOfNulls<DrmSession>(2)
        playback.run {
            manager.setPlayer(playback.looper, PlayerId.UNSET)
            manager.prepare()
            sessions[0] = manager.acquireSession(null, format(1))
            sessions[1] = manager.acquireSession(null, format(2))
        }
        assertTrue(provisionCalls.await(10, TimeUnit.SECONDS))
        // 崩溃的那条路：正在 provisioning 的会话先放掉，Media3 让排队的下一个会话直接调 getProvisionRequest
        playback.run { sessions[0]!!.release(null) }
        release.countDown()
        val error = playback.waitFor { sessions[1]!!.state == DrmSession.STATE_ERROR }
        assertTrue("第二个会话没有进入错误状态", error)
        assertEquals(PlaybackException.ERROR_CODE_DRM_PROVISIONING_FAILED, playback.run { sessions[1]!!.error!!.errorCode })
        playback.run {
            sessions[1]!!.release(null)
            manager.release()
        }
        assertNull("播放线程上有没接住的异常", playback.uncaught.get())
        playback.quit()
    }

    @Test
    fun withoutTheWrapperTheSameFailureEscapesFromMedia3() {
        // 对照组：直接用会抛的 CDM，就是 #141 的闪退
        val playback = PlaybackThread()
        val manager = DefaultDrmSessionManager.Builder()
            .setUuidAndExoMediaDrmProvider(C.WIDEVINE_UUID) { NeverProvisionedDrm() }
            .build(object : MediaDrmCallback {
                override fun executeProvisionRequest(uuid: UUID, request: ExoMediaDrm.ProvisionRequest) = error("unused")
                override fun executeKeyRequest(uuid: UUID, request: ExoMediaDrm.KeyRequest) = error("unused")
            })
        val thrown = AtomicReference<Throwable?>()
        playback.run {
            manager.setPlayer(playback.looper, PlayerId.UNSET)
            manager.prepare()
            try {
                manager.acquireSession(null, format(1))
            } catch (error: IllegalStateException) {
                thrown.set(error)
            }
        }
        assertNotNull("没包装时 getProvisionRequest 的异常应该直接冒出来", thrown.get())
        playback.quit()
    }

    private fun format(id: Int): Format =
        Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_AAC)
            .setDrmInitData(DrmInitData(DrmInitData.SchemeData(C.WIDEVINE_UUID, MimeTypes.AUDIO_MP4, byteArrayOf(id.toByte()))))
            .build()

    /** 播放线程：Media3 的 DRM 会话都要在同一个 Looper 上操作，没接住的异常记下来而不是把测试进程带走。 */
    private class PlaybackThread {
        val uncaught = AtomicReference<Throwable?>()
        private val thread = HandlerThread("drm-playback").apply {
            setUncaughtExceptionHandler { _, error -> uncaught.set(error) }
            start()
        }
        val looper = thread.looper
        private val handler = Handler(looper)

        fun <T> run(block: () -> T): T {
            val result = AtomicReference<Result<T>>()
            val done = CountDownLatch(1)
            handler.post {
                result.set(runCatching(block))
                done.countDown()
            }
            check(done.await(10, TimeUnit.SECONDS)) { "播放线程卡住了" }
            return result.get().getOrThrow()
        }

        fun waitFor(condition: () -> Boolean): Boolean {
            repeat(100) {
                if (run(condition)) return true
                Thread.sleep(100)
            }
            return false
        }

        fun quit() {
            thread.quitSafely()
        }
    }

    /** 真 CDM 前面挡一层：证书请求一律失败，和一加那台的 L1 一样。 */
    private class L1ProvisioningBroken(private val real: ExoMediaDrm) : ExoMediaDrm by real {
        override fun getProvisionRequest(): ExoMediaDrm.ProvisionRequest =
            throw IllegalStateException("{\"cdmError\":323,\"context\":14,\"oemError\":1}: ERROR_DRM_GENERIC_OEM")
    }

    /** 永远要 provisioning、又永远生成不出证书请求的 CDM（L1、L3 都坏）。 */
    private class NeverProvisionedDrm : ExoMediaDrm {
        private var level = "L1"

        override fun openSession(): ByteArray = throw NotProvisionedException("需要设备证书")

        override fun getProvisionRequest(): ExoMediaDrm.ProvisionRequest =
            throw IllegalStateException("{\"cdmError\":323}: ERROR_DRM_GENERIC_OEM ($level)")

        override fun setPropertyString(propertyName: String, value: String) {
            if (propertyName == "securityLevel") level = value
        }

        override fun getPropertyString(propertyName: String): String = if (propertyName == "securityLevel") level else ""
        override fun setOnEventListener(listener: ExoMediaDrm.OnEventListener?) = Unit
        override fun setOnKeyStatusChangeListener(listener: ExoMediaDrm.OnKeyStatusChangeListener?) = Unit
        override fun setOnExpirationUpdateListener(listener: ExoMediaDrm.OnExpirationUpdateListener?) = Unit
        override fun closeSession(sessionId: ByteArray) = Unit
        override fun getKeyRequest(
            scope: ByteArray,
            schemeDatas: List<DrmInitData.SchemeData>?,
            keyType: Int,
            optionalParameters: HashMap<String, String>?,
        ): ExoMediaDrm.KeyRequest = throw NotProvisionedException("需要设备证书")
        override fun provideKeyResponse(scope: ByteArray, response: ByteArray): ByteArray? = null
        override fun provideProvisionResponse(response: ByteArray) = Unit
        override fun queryKeyStatus(sessionId: ByteArray): Map<String, String> = emptyMap()
        override fun requiresSecureDecoder(sessionId: ByteArray, mimeType: String): Boolean = false
        override fun acquire() = Unit
        override fun release() = Unit
        override fun restoreKeys(sessionId: ByteArray, keySetId: ByteArray) = Unit
        override fun getMetrics(): PersistableBundle? = null
        override fun getPropertyByteArray(propertyName: String): ByteArray = ByteArray(0)
        override fun setPropertyByteArray(propertyName: String, value: ByteArray) = Unit
        override fun createCryptoConfig(sessionId: ByteArray): CryptoConfig = throw UnsupportedOperationException()
        override fun getCryptoType(): Int = C.CRYPTO_TYPE_FRAMEWORK
    }
}
