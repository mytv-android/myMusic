package com.github.mytv.music.playback.karaoke

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

/** 声音从哪出：外放（含电视的 HDMI）时话筒会收进导唱，K 歌页按它关导唱；人声对齐按它分开记。 */
enum class OutputRoute(val key: String, val label: String) {
    Speaker("speaker", "扬声器"),
    Wired("wired", "有线耳机"),
    Usb("usb", "USB 耳机"),
    Bluetooth("bluetooth", "蓝牙耳机"),
}

/** 接着的话筒：电视右下角的状态、没有话筒时进伴唱模式。 */
enum class MicInput(val label: String) {
    Usb("USB 话筒"),
    Bluetooth("蓝牙话筒"),
    Wired("有线话筒"),
    BuiltIn("本机话筒"),
}

object AudioRoutes {
    fun output(context: Context): OutputRoute {
        val manager = context.getSystemService(AudioManager::class.java) ?: return OutputRoute.Speaker
        val types = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.toSet()
        return when {
            types.any { it in bluetoothOutputs } -> OutputRoute.Bluetooth
            types.any { it in usbOutputs } -> OutputRoute.Usb
            AudioDeviceInfo.TYPE_WIRED_HEADSET in types || AudioDeviceInfo.TYPE_WIRED_HEADPHONES in types -> OutputRoute.Wired
            else -> OutputRoute.Speaker
        }
    }

    /** 话筒：外接的优先；一个都没有（多数电视盒子）返回 null。 */
    fun input(context: Context): MicInput? {
        val manager = context.getSystemService(AudioManager::class.java) ?: return null
        val types = manager.getDevices(AudioManager.GET_DEVICES_INPUTS).map { it.type }.toSet()
        return when {
            types.any { it == AudioDeviceInfo.TYPE_USB_DEVICE || it == AudioDeviceInfo.TYPE_USB_HEADSET || it == AudioDeviceInfo.TYPE_USB_ACCESSORY } -> MicInput.Usb
            types.any { it == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it == AudioDeviceInfo.TYPE_BLE_HEADSET) } -> MicInput.Bluetooth
            AudioDeviceInfo.TYPE_WIRED_HEADSET in types -> MicInput.Wired
            AudioDeviceInfo.TYPE_BUILTIN_MIC in types -> MicInput.BuiltIn
            else -> null
        }
    }

    /** 插拔耳机、连上蓝牙时重新发一次 (输出, 话筒)。 */
    fun changes(context: Context): Flow<Pair<OutputRoute, MicInput?>> = callbackFlow {
        val manager = context.getSystemService(AudioManager::class.java)
        trySend(output(context) to input(context))
        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                trySend(output(context) to input(context))
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                trySend(output(context) to input(context))
            }
        }
        manager?.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        awaitClose { manager?.unregisterAudioDeviceCallback(callback) }
    }.distinctUntilChanged()

    private val bluetoothOutputs: Set<Int> = buildSet {
        add(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(AudioDeviceInfo.TYPE_BLE_HEADSET)
    }

    private val usbOutputs: Set<Int> = buildSet {
        add(AudioDeviceInfo.TYPE_USB_DEVICE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) add(AudioDeviceInfo.TYPE_USB_HEADSET)
    }
}
