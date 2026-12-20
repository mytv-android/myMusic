package com.github.mytv.music.playback

import android.os.PersistableBundle
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.CryptoConfig
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import com.github.mytv.music.AppLog
import java.util.UUID

/**
 * Apple / Spotify 整曲共用的 Widevine [ExoMediaDrm]。在 `FrameworkMediaDrm` 外面多做三件事：
 *
 * 1. 设备上有安全解码器就要求用它：L1（硬件 TEE）解出来的明文只肯交给安全解码器，Media3 选了
 *    普通解码器时真机报 `ERROR_DRM_NO_LICENSE`（6006）/ `Decoder failed`（4003）。
 * 2. L1 拿不到设备证书就退到 L3 重来：一加 OPD2415 / Android 17 的 L1 走 provisioning 4.0，
 *    `getProvisionRequest` 直接抛 `MediaDrmStateException`（cdm err 323，#141），同一台机器的
 *    L3 一切正常。音频授权 L3 就够，Apple 和 Spotify 都认。
 * 3. 退到 L3 也拿不到时不往外抛：Media3 会在 Handler 回调里直接调 [getProvisionRequest]
 *    （会话释放时让排队的下一个会话接着 provisioning），异常没人接住就是整个应用闪退。
 *    这里改成交出一份做了标记的请求，[checkProvisionRequest] 在授权回调里把它变成
 *    provisioning 失败，播放器按正常的播放错误换源。
 *
 * 换 L3 只能在这个 CDM 实例还没开任何会话时做（安全等级要在开会话之前定），会话都是先
 * provisioning 才开得出来，所以需要 provisioning 的时候恰好没有会话。
 */
@UnstableApi
internal class WidevineMediaDrm(
    private val uuid: UUID,
    private val newDrm: (UUID) -> ExoMediaDrm = { FrameworkMediaDrm.newInstance(it) },
    private val secureDecoderAvailable: (String) -> Boolean = AppleWidevineDrmCallback::hasSecureDecoder,
    /** 每个底层 CDM 实例建好后都要做的设置（Spotify 的 service certificate），换 L3 后重做一遍。 */
    private val configure: (ExoMediaDrm) -> Unit = {},
) : ExoMediaDrm {
    private var delegate: ExoMediaDrm
    private var forcedL3 = false
    private var openSessions = 0
    private var referenceCount = 1
    private var logged = false

    private var eventListener: ExoMediaDrm.OnEventListener? = null
    private var keyStatusListener: ExoMediaDrm.OnKeyStatusChangeListener? = null
    private var expirationListener: ExoMediaDrm.OnExpirationUpdateListener? = null
    private val stringProperties = LinkedHashMap<String, String>()
    private val byteProperties = LinkedHashMap<String, ByteArray>()

    init {
        val l3 = if (!l1Unusable) {
            null
        } else {
            runCatching { create(l3 = true) }
                .onFailure { AppLog.w(TAG, "强制 L3 失败，仍用默认安全等级: ${it.firstLine()}") }
                .getOrNull()
        }
        forcedL3 = l3 != null
        delegate = l3 ?: create(l3 = false)
    }

    /** 现在用的是不是退过的 L3（测试和日志用）。 */
    val isForcedL3: Boolean
        @Synchronized get() = forcedL3

    private fun create(l3: Boolean): ExoMediaDrm {
        val drm = newDrm(uuid)
        try {
            if (l3) drm.setPropertyString(SECURITY_LEVEL, LEVEL_L3)
            configure(drm)
        } catch (error: Exception) {
            drm.release()
            throw error
        }
        return drm
    }

    @Synchronized
    override fun getProvisionRequest(): ExoMediaDrm.ProvisionRequest {
        val failure = try {
            return delegate.getProvisionRequest()
        } catch (error: Exception) {
            error
        }
        AppLog.w(TAG, "设备证书请求生成失败 level=${levelName()}: ${failure.firstLine()}")
        if (fallBackToL3("provisioning 请求生成失败")) {
            try {
                return delegate.getProvisionRequest()
            } catch (error: Exception) {
                AppLog.w(TAG, "退到 L3 后设备证书请求仍生成失败: ${error.firstLine()}")
                return failedRequest(error)
            }
        }
        return failedRequest(failure)
    }

    @Synchronized
    override fun provideProvisionResponse(response: ByteArray) {
        try {
            delegate.provideProvisionResponse(response)
        } catch (error: Exception) {
            // 证书服务器不收这台机器 L1 的请求：这次照样报错，换成 L3 后再放同一首就能过
            AppLog.w(TAG, "设备证书写入失败 level=${levelName()}: ${error.firstLine()}")
            fallBackToL3("provisioning 响应写入失败")
            throw error
        }
    }

    /** 换成 L3 的新实例；已经是 L3、或者已经有会话开着（绑在旧实例上）时不换。 */
    private fun fallBackToL3(reason: String): Boolean {
        if (forcedL3 || openSessions > 0) return false
        val replacement = try {
            create(l3 = true)
        } catch (error: Exception) {
            AppLog.w(TAG, "$reason，但强制 L3 也失败: ${error.firstLine()}")
            return false
        }
        l1Unusable = true
        val previous = delegate
        delegate = replacement
        forcedL3 = true
        installListeners(replacement)
        for ((name, value) in stringProperties) runCatching { replacement.setPropertyString(name, value) }
        for ((name, value) in byteProperties) runCatching { replacement.setPropertyByteArray(name, value) }
        runCatching { previous.release() }
        AppLog.w(TAG, "$reason，Widevine 退到 L3 (${levelName()})")
        return true
    }

    private fun failedRequest(error: Exception): ExoMediaDrm.ProvisionRequest =
        ExoMediaDrm.ProvisionRequest(ByteArray(0), FAILED_PROVISION_PREFIX + UriCompat.encode(error.firstLine()))

    private fun levelName(): String =
        runCatching { delegate.getPropertyString(SECURITY_LEVEL) }.getOrNull() ?: "?"

    @Synchronized
    override fun requiresSecureDecoder(sessionId: ByteArray, mimeType: String): Boolean {
        val cdmWants = runCatching { delegate.requiresSecureDecoder(sessionId, mimeType) }.getOrDefault(false)
        // 退到 L3 的会话把明文放在普通内存里，安全解码器反而接不上
        val secureAvailable = !forcedL3 && secureDecoderAvailable(mimeType)
        val wanted = cdmWants || secureAvailable
        if (!logged) {
            logged = true
            AppLog.i(
                TAG,
                "解码器选择 mime=$mimeType CDM要求安全=$cdmWants 设备有安全解码器=$secureAvailable " +
                    "安全等级=${levelName()}${if (forcedL3) "（退到 L3）" else ""} → 用安全解码器=$wanted",
            )
        }
        return wanted
    }

    @Synchronized
    override fun setOnEventListener(listener: ExoMediaDrm.OnEventListener?) {
        eventListener = listener
        installListeners(delegate)
    }

    @Synchronized
    override fun setOnKeyStatusChangeListener(listener: ExoMediaDrm.OnKeyStatusChangeListener?) {
        keyStatusListener = listener
        installListeners(delegate)
    }

    @Synchronized
    override fun setOnExpirationUpdateListener(listener: ExoMediaDrm.OnExpirationUpdateListener?) {
        expirationListener = listener
        installListeners(delegate)
    }

    /** 监听器回调里报的是包装本身，Media3 拿到的始终是同一个对象。 */
    private fun installListeners(drm: ExoMediaDrm) {
        drm.setOnEventListener(
            eventListener?.let { listener ->
                ExoMediaDrm.OnEventListener { _, sessionId, event, extra, data ->
                    listener.onEvent(this, sessionId, event, extra, data)
                }
            },
        )
        drm.setOnKeyStatusChangeListener(
            keyStatusListener?.let { listener ->
                ExoMediaDrm.OnKeyStatusChangeListener { _, sessionId, keys, hasNewUsableKey ->
                    listener.onKeyStatusChange(this, sessionId, keys, hasNewUsableKey)
                }
            },
        )
        drm.setOnExpirationUpdateListener(
            expirationListener?.let { listener ->
                ExoMediaDrm.OnExpirationUpdateListener { _, sessionId, expirationTimeMs ->
                    listener.onExpirationUpdate(this, sessionId, expirationTimeMs)
                }
            },
        )
    }

    @Synchronized
    override fun openSession(): ByteArray {
        val sessionId = delegate.openSession()
        openSessions++
        return sessionId
    }

    @Synchronized
    override fun closeSession(sessionId: ByteArray) {
        try {
            delegate.closeSession(sessionId)
        } finally {
            if (openSessions > 0) openSessions--
        }
    }

    @Synchronized
    override fun setPlayerIdForSession(sessionId: ByteArray, playerId: PlayerId) =
        delegate.setPlayerIdForSession(sessionId, playerId)

    @Synchronized
    override fun getKeyRequest(
        scope: ByteArray,
        schemeDatas: List<androidx.media3.common.DrmInitData.SchemeData>?,
        keyType: Int,
        optionalParameters: HashMap<String, String>?,
    ): ExoMediaDrm.KeyRequest = delegate.getKeyRequest(scope, schemeDatas, keyType, optionalParameters)

    @Synchronized
    override fun provideKeyResponse(scope: ByteArray, response: ByteArray): ByteArray? =
        delegate.provideKeyResponse(scope, response)

    @Synchronized
    override fun queryKeyStatus(sessionId: ByteArray): Map<String, String> = delegate.queryKeyStatus(sessionId)

    @Synchronized
    override fun acquire() {
        check(referenceCount > 0)
        referenceCount++
    }

    @Synchronized
    override fun release() {
        if (--referenceCount == 0) delegate.release()
    }

    @Synchronized
    override fun restoreKeys(sessionId: ByteArray, keySetId: ByteArray) = delegate.restoreKeys(sessionId, keySetId)

    @Synchronized
    override fun removeOfflineLicense(keySetId: ByteArray) = delegate.removeOfflineLicense(keySetId)

    @Synchronized
    override fun getOfflineLicenseKeySetIds(): List<ByteArray> = delegate.offlineLicenseKeySetIds

    @Synchronized
    override fun getMetrics(): PersistableBundle? = delegate.metrics

    @Synchronized
    override fun getPropertyString(propertyName: String): String = delegate.getPropertyString(propertyName)

    @Synchronized
    override fun getPropertyByteArray(propertyName: String): ByteArray = delegate.getPropertyByteArray(propertyName)

    @Synchronized
    override fun setPropertyString(propertyName: String, value: String) {
        delegate.setPropertyString(propertyName, value)
        if (propertyName != SECURITY_LEVEL) stringProperties[propertyName] = value
    }

    @Synchronized
    override fun setPropertyByteArray(propertyName: String, value: ByteArray) {
        delegate.setPropertyByteArray(propertyName, value)
        byteProperties[propertyName] = value
    }

    @Synchronized
    override fun createCryptoConfig(sessionId: ByteArray): CryptoConfig = delegate.createCryptoConfig(sessionId)

    @Synchronized
    override fun getCryptoType(): Int = delegate.cryptoType

    companion object {
        private const val TAG = "WidevineDrm"
        private const val SECURITY_LEVEL = "securityLevel"
        private const val LEVEL_L3 = "L3"
        private const val FAILED_PROVISION_PREFIX = "mymusic-widevine://provision-failed?reason="

        /** 这台机器的 L1 拿不到证书：本进程后面新建的 CDM 直接从 L3 起。 */
        @Volatile
        internal var l1Unusable = false

        /**
         * 授权回调的 `executeProvisionRequest` 先过一遍：是 [getProvisionRequest] 标记过的失败请求就
         * 直接抛。抛的不是 `MediaDrmCallbackException`，DefaultDrmSession 不会重试，直接按
         * provisioning 失败（`ERROR_CODE_DRM_PROVISIONING_FAILED`）报给播放器。
         */
        fun checkProvisionRequest(request: ExoMediaDrm.ProvisionRequest) {
            val url = request.defaultUrl
            if (url.startsWith(FAILED_PROVISION_PREFIX)) {
                throw IllegalStateException(
                    "Widevine 设备证书请求生成失败: " + UriCompat.decode(url.removePrefix(FAILED_PROVISION_PREFIX)),
                )
            }
        }

        val PROVIDER: ExoMediaDrm.Provider = ExoMediaDrm.Provider { uuid -> WidevineMediaDrm(uuid) }

        private fun Throwable.firstLine(): String =
            (message ?: javaClass.simpleName).lineSequence().firstOrNull().orEmpty().take(200)
    }
}
