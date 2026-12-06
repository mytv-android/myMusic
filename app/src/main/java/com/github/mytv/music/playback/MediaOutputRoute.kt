package com.github.mytv.music.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 当前媒体**实际**走哪一路输出。
 * Unknown 表示这台机器/系统版本拿不到可靠路由；调用方应按“不是蓝牙”处理，不能拿“蓝牙已连接”冒充“正在走蓝牙”。
 */
internal enum class MediaOutputRoute { BluetoothMedia, Other, Unknown }

/**
 * 媒体输出路由监测，供蓝牙歌词决定要不要覆盖媒体标题。
 *
 * - Android 13（API 33）起：`getAudioDevicesForAttributes` 直接给出媒体属性对应的真实路由。
 * - API 23–32：没有公开的“按音频属性查路由”接口；用一个静音、媒体属性的短 AudioTrack 读
 *   `getRoutedDevice()`。音轨走的是媒体属性，拿到的是实际混音路由，不是设备连接列表。
 * - 蓝牙只认 A2DP / BLE 音频；SCO 是通话通道，耳机仅连 SCO 时不算媒体输出。
 *
 * 路由变化由 AudioDeviceCallback 触发立即重查；手动切换输出时系统不一定发设备事件，
 * 所以进度 tick 里另有 1 秒一次的兜底重查。
 */
internal class MediaOutputRouteMonitor(context: Context) : AutoCloseable {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val _route = MutableStateFlow(MediaOutputRoute.Unknown)
    val route: StateFlow<MediaOutputRoute> = _route.asStateFlow()
    private var lastCheckAt = 0L
    // 查询会走 binder，低版本还要建探测音轨；放后台，避免每秒钟卡一下主线程
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val checking = AtomicBoolean(false)

    private val deviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = refresh(force = true)
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = refresh(force = true)
    }

    init {
        runCatching {
            audioManager?.registerAudioDeviceCallback(deviceCallback, Handler(Looper.getMainLooper()))
        }
        refresh(force = true)
    }

    /** 进度 tick 很密，这里只按 [CHECK_INTERVAL_MS] 兜底重查；设备插拔会强制立即重查。 */
    fun refresh(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastCheckAt < CHECK_INTERVAL_MS) return
        lastCheckAt = now
        // 上一次还没查完就不叠加：下一拍会再试
        if (!checking.compareAndSet(false, true)) return
        scope.launch {
            try {
                _route.value = readRoute()
            } finally {
                checking.set(false)
            }
        }
    }

    private fun readRoute(): MediaOutputRoute = runCatching {
        // 没连任何蓝牙媒体设备时不可能走蓝牙，直接判 Other，省掉探测音轨
        val connected = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS).orEmpty()
        if (connected.none { it.isBluetoothMediaOutput() }) return MediaOutputRoute.Other

        if (Build.VERSION.SDK_INT >= 33) {
            val routed = audioManager?.getAudioDevicesForAttributes(MEDIA_ATTRIBUTES).orEmpty()
            return if (routed.any { it.isBluetoothMediaOutput() }) {
                MediaOutputRoute.BluetoothMedia
            } else {
                MediaOutputRoute.Other
            }
        }

        // 低版本：探测音轨读不到设备时保持 Unknown，宁可显示原歌名也不误发歌词
        val device = probeRoutedDevice() ?: return MediaOutputRoute.Unknown
        if (device.isBluetoothMediaOutput()) MediaOutputRoute.BluetoothMedia else MediaOutputRoute.Other
    }.getOrDefault(MediaOutputRoute.Unknown)

    /**
     * 用一条静音、媒体属性的短音轨读取实际路由。零音量、写完立即停止并释放，
     * 不申请音频焦点，也不会出声。
     */
    private fun probeRoutedDevice(): AudioDeviceInfo? {
        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(PROBE_SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val minBuffer = AudioTrack.getMinBufferSize(
            PROBE_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        // getMinBufferSize 失败会返回负数；宁可退回一个小常量，交由 build 失败后走 Unknown
        val bufferBytes = if (minBuffer > 0) minBuffer else PROBE_FALLBACK_BUFFER_BYTES
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(MEDIA_ATTRIBUTES)
                .setAudioFormat(format)
                .setBufferSizeInBytes(bufferBytes)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        }.getOrNull() ?: return null
        return try {
            // 静音占位，保证路由已经解析；少数设备在未播放前 getRoutedDevice 返回 null
            track.setVolume(0f)
            track.write(ShortArray(bufferBytes / 2), 0, bufferBytes / 2)
            track.play()
            track.routedDevice
        } catch (_: Exception) {
            null
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    override fun close() {
        scope.cancel()
        runCatching { audioManager?.unregisterAudioDeviceCallback(deviceCallback) }
    }

    private companion object {
        const val CHECK_INTERVAL_MS = 1_000L
        const val PROBE_SAMPLE_RATE = 44_100
        const val PROBE_FALLBACK_BUFFER_BYTES = 4_096

        val MEDIA_ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        /** TYPE_BLE_* 是 API 31 常量，值编译期内联；低版本只会永远匹配不到。SCO 是通话通道，不算。 */
        fun AudioDeviceInfo.isBluetoothMediaOutput(): Boolean = isSink && isBluetoothMediaOutputType(type)
    }
}

/** 蓝牙媒体输出只认 A2DP / BLE 音频；SCO 只是通话通道，耳机仅连 SCO 时不算媒体输出。 */
internal fun isBluetoothMediaOutputType(type: Int): Boolean =
    type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
        type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
        type == AudioDeviceInfo.TYPE_BLE_SPEAKER
