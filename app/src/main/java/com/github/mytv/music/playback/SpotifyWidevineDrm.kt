package com.github.mytv.music.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.drm.ExoMediaDrm
import androidx.media3.exoplayer.drm.FrameworkMediaDrm
import androidx.media3.exoplayer.drm.HttpMediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallback
import androidx.media3.exoplayer.drm.MediaDrmCallbackException
import com.github.mytv.music.AppLog
import com.github.mytv.music.data.native.NativeHttp
import com.github.mytv.music.data.native.SpotifyDrmCredentials
import com.github.mytv.music.data.native.SpotifyDrmSession
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID

/**
 * Spotify 整曲的 Widevine 授权。
 *
 * 网页播放器拿到加密 HLS 后，由浏览器的 CDM 生成授权 challenge，原样 POST 到
 * `spclient` 的 `/widevine-license/v1/audio/license`，请求带网页播放器的
 * `Authorization` 与 `client-token`；响应就是裸的 Widevine license。
 * 安卓这边把 challenge 交给设备自带的 CDM（Media3 的 Widevine 实现），
 * 密钥和明文都不经过应用——和 Apple 整曲走 [AppleWidevineDrmCallback] 是同一套机制。
 *
 * 播放凭据（access token / client token）由 [SpotifyDrmSession] 在取流时写入，
 * 只在内存里；授权被 401 拒时通过 `refresher` 换一次新 token 再重试。
 */
@UnstableApi
class SpotifyWidevineDrmCallback(
    private val trackId: String,
) : MediaDrmCallback {

    override fun executeKeyRequest(uuid: UUID, request: ExoMediaDrm.KeyRequest): MediaDrmCallback.Response {
        if (uuid != C.WIDEVINE_UUID) {
            throw failure(uuid, IllegalStateException("只接了 Widevine，收到 $uuid"))
        }
        var credentials = SpotifyDrmSession.credentials()
            ?: throw failure(uuid, IllegalStateException("spotify 播放凭据缺失，请重新点一次播放"))
        AppLog.d(TAG, "授权请求 track=$trackId challenge=${request.data.size}B")
        var response = postLicense(request.data, credentials)
        if (response.code == 401) {
            // token 过期：换一份新的再发一次；403 是账号没有这一档（免费账号的 256k），不重试
            runCatching { response.close() }
            val refreshed = SpotifyDrmSession.refresh()
            if (refreshed != null) {
                credentials = refreshed
                response = postLicense(request.data, credentials)
            }
        }
        val body = runCatching { response.use { it.body?.bytes() ?: ByteArray(0) } }
            .getOrElse { throw failure(uuid, it) }
        if (response.code !in 200..299) {
            val message = "spotify 授权 HTTP ${response.code}: ${String(body, Charsets.UTF_8).take(200)}"
            AppLog.w(TAG, message)
            throw failure(uuid, IllegalStateException(message))
        }
        if (body.isEmpty()) {
            throw failure(uuid, IllegalStateException("spotify 授权响应为空"))
        }
        AppLog.i(TAG, "授权成功 track=$trackId license=${body.size}B")
        return MediaDrmCallback.Response(body)
    }

    private fun postLicense(challenge: ByteArray, credentials: SpotifyDrmCredentials): okhttp3.Response =
        runCatching {
            NativeHttp.client.newCall(
                Request.Builder()
                    .url(LICENSE_URL)
                    .post(challenge.toRequestBody("application/octet-stream".toMediaType()))
                    .header("Authorization", "Bearer ${credentials.accessToken}")
                    .header("client-token", credentials.clientToken)
                    .header("app-platform", "WebPlayer")
                    .header("Origin", APP_ORIGIN)
                    .header("Referer", "$APP_ORIGIN/")
                    .header("User-Agent", USER_AGENT)
                    .build(),
            ).execute()
        }.getOrElse { throw MediaDrmCallbackException(
            DataSpec.Builder().setUri(LICENSE_URL).build(), Uri.EMPTY, emptyMap(), 0L, it,
        ) }

    private fun failure(uuid: UUID, cause: Throwable): MediaDrmCallbackException {
        AppLog.e(TAG, "授权失败 track=$trackId", cause)
        val dataSpec = DataSpec.Builder().setUri(LICENSE_URL).build()
        return MediaDrmCallbackException(dataSpec, Uri.EMPTY, emptyMap(), 0L, cause)
    }

    /** 新系统的 Widevine 走远程 provisioning，交给 Media3 的 Http 实现（Google 的证书端点）。 */
    override fun executeProvisionRequest(uuid: UUID, request: ExoMediaDrm.ProvisionRequest): MediaDrmCallback.Response =
        provisionDelegate.executeProvisionRequest(uuid, request)

    private val provisionDelegate by lazy {
        HttpMediaDrmCallback(LICENSE_URL, DefaultHttpDataSource.Factory())
    }

    companion object {
        private const val TAG = "SpotifyDrm"
        private const val APP_ORIGIN = "https://open.spotify.com"
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/145.0.0.0 Safari/537.36"
        const val LICENSE_URL = "https://spclient.wg.spotify.com/widevine-license/v1/audio/license"

        /** `Song.extra` 里的曲目 id：provider 取流后写，`MusicViewModel.mediaItem` 读出来挂 DRM。 */
        const val EXTRA_DRM_SPOTIFY_TRACK = "drm_spotify_track"

        private const val LICENSE_SCHEME = "spotify-widevine"

        /** licenseUri 不是真的请求地址，只是把曲目 id 送到播放侧的载体（回调里忽略它）。 */
        fun licenseUri(trackId: String): String = "$LICENSE_SCHEME://track/${Uri.encode(trackId)}"

        fun isSpotifyLicenseUri(uri: String): Boolean = uri.startsWith("$LICENSE_SCHEME://")

        fun trackIdFrom(uri: String): String =
            uri.removePrefix("$LICENSE_SCHEME://track/").substringBefore('?')

        /**
         * Spotify 的 CDM 会话：设备上有安全解码器就用（L1 设备的明文只交给安全解码器），
         * 并把网页播放器的 service certificate 设进去，让授权请求走隐私模式。
         */
        val MEDIA_DRM_PROVIDER: ExoMediaDrm.Provider = object : ExoMediaDrm.Provider {
            override fun acquireExoMediaDrm(uuid: UUID): ExoMediaDrm {
                val delegate = FrameworkMediaDrm.newInstance(uuid)
                SpotifyDrmSession.serviceCertificate?.let { certificate ->
                    runCatching { delegate.setPropertyByteArray("serviceCertificate", certificate) }
                        .onFailure { AppLog.w(TAG, "serviceCertificate 设置失败: ${it.message}") }
                }
                return SecurePreferringMediaDrm(delegate)
            }
        }
    }
}
