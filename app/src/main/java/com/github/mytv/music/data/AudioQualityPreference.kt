package com.github.mytv.music.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.github.mytv.music.data.native.AudioQuality

/** 音质偏好按网络分开：只有蜂窝算「移动网络」，Wi-Fi、有线、VPN 和无法识别都归到 Wi-Fi 偏好。 */
enum class AudioQualityNetwork { Wifi, Mobile }

/**
 * 当前活动网络算不算「移动网络」。拿不到网络或没有权限时按 Wi-Fi 处理：
 * 宁可沿用用户原来的单一偏好，也不要因为识别失败把移动网络的档位套到 Wi-Fi 上。
 */
fun Context.audioQualityNetwork(): AudioQualityNetwork = runCatching {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return@runCatching AudioQualityNetwork.Wifi
    val capabilities = manager.getNetworkCapabilities(manager.activeNetwork ?: return@runCatching AudioQualityNetwork.Wifi)
        ?: return@runCatching AudioQualityNetwork.Wifi
    if (capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
        AudioQualityNetwork.Mobile
    } else {
        AudioQualityNetwork.Wifi
    }
}.getOrDefault(AudioQualityNetwork.Wifi)

/**
 * 当前网络下真正生效的音质偏好：
 * - 移动网络：单独设过就用它，空串表示「跟随 Wi-Fi」；
 * - Wi-Fi / 其他网络：一律用 Wi-Fi 偏好，保持旧版本单一偏好的行为。
 */
fun resolveAudioQualityPreference(
    wifi: String,
    mobile: String,
    network: AudioQualityNetwork,
): AudioQuality {
    val fallback = AudioQuality.normalize(wifi) ?: AudioQuality.Auto
    if (network != AudioQualityNetwork.Mobile) return fallback
    return mobile.takeIf { it.isNotBlank() }?.let { AudioQuality.normalize(it) ?: fallback } ?: fallback
}

/**
 * 明确质量档位的高低序号。只用于「实际是否低于偏好」的界面提示，不参与跨平台选源——
 * 各平台的档位阶梯不同，选源仍以平台能力表为准。自动、试听没有明确档位，返回 null。
 */
private val AudioQuality.comparisonRank: Int?
    get() = when (this) {
        AudioQuality.Auto, AudioQuality.Preview -> null
        AudioQuality.Low -> 0
        AudioQuality.Standard -> 1
        AudioQuality.Higher -> 2
        AudioQuality.High -> 3
        AudioQuality.Lossless -> 4
        AudioQuality.HiRes -> 5
        AudioQuality.Ultra -> 6
        AudioQuality.Spatial -> 7
        AudioQuality.Vivid -> 8
        AudioQuality.Atmos -> 9
        AudioQuality.Atmos51 -> 10
        AudioQuality.Master -> 11
    }

/**
 * 实际档位是否低于请求档位。任一方没有明确档位（自动、试听、还没解码）时返回 null，
 * 调用方应显示「未知」，不要拿偏好档冒充实际、也不要误报降档。
 */
internal fun isAudioQualityDowngrade(actual: AudioQuality?, requested: AudioQuality?): Boolean? {
    val actualRank = actual?.comparisonRank ?: return null
    val requestedRank = requested?.comparisonRank ?: return null
    return actualRank < requestedRank
}

/**
 * 跟踪当前生效的音质偏好，用来判断网络/偏好变化是否真的需要作废待播地址。
 * 设置加载完成时先 [sync] 建立基线，避免拿启动默认值比较；之后 [changed] 只有
 * 生效档位真的变了才返回 true。
 */
internal class EffectiveQualityTracker(private val current: () -> AudioQuality) {
    private var last: AudioQuality? = null

    /** 用已加载的设置建立/刷新基线；返回这次是否与上次不同。 */
    fun sync(quality: AudioQuality = current()): Boolean = update(quality)

    /** 网络或偏好变化后调用；返回生效档位是否真的变了。 */
    fun changed(quality: AudioQuality = current()): Boolean = update(quality)

    private fun update(quality: AudioQuality): Boolean {
        val previous = last
        last = quality
        return quality != previous
    }
}
