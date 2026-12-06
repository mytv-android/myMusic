package com.github.mytv.music.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.provider.Settings
import java.util.Locale

internal enum class NativeIslandKind(val label: String) {
    None(""),
    Xiaomi("小米超级岛"),
    Honor("荣耀媒体胶囊"),
}

internal data class NativeIslandCapability(
    val kind: NativeIslandKind,
) {
    val supported: Boolean get() = kind != NativeIslandKind.None
}

internal object PlaybackIslandSupport {
    fun detect(context: Context): NativeIslandCapability {
        val identity = listOf(Build.MANUFACTURER, Build.BRAND, Build.DEVICE)
            .joinToString(" ")
            .lowercase(Locale.ROOT)
        return when {
            identity.contains("xiaomi") || identity.contains("redmi") || identity.contains("poco") ->
                if (xiaomiSupported(context)) NativeIslandCapability(NativeIslandKind.Xiaomi) else NativeIslandCapability(NativeIslandKind.None)
            identity.contains("honor") ->
                if (honorSupported()) NativeIslandCapability(NativeIslandKind.Honor) else NativeIslandCapability(NativeIslandKind.None)
            else -> NativeIslandCapability(NativeIslandKind.None)
        }
    }

    private fun honorSupported(): Boolean {
        val magicSdk = runCatching {
            val version = Class.forName("com.hihonor.android.os.Build\$VERSION")
            version.getDeclaredField("MAGIC_SDK_INT").getInt(null)
        }.getOrDefault(0)
        return honorNativeIslandSupported(magicSdk)
    }

    private fun xiaomiSupported(context: Context): Boolean {
        val protocol = runCatching {
            Settings.System.getInt(context.contentResolver, "notification_focus_protocol", 0)
        }.getOrDefault(0)
        val island = systemBooleanProperty("persist.sys.feature.island", false)
        return xiaomiNativeIslandSupported(protocol, island)
    }

    @SuppressLint("PrivateApi", "SoonBlockedPrivateApi")
    private fun systemBooleanProperty(key: String, defaultValue: Boolean): Boolean = runCatching {
        val properties = Class.forName("android.os.SystemProperties")
        val getter = properties.getDeclaredMethod("getBoolean", String::class.java, Boolean::class.javaPrimitiveType)
        getter.invoke(null, key, defaultValue) as? Boolean ?: defaultValue
    }.getOrDefault(defaultValue)
}

internal fun xiaomiNativeIslandSupported(focusProtocolVersion: Int, islandFeature: Boolean): Boolean =
    focusProtocolVersion == 3 && islandFeature

/** MAGIC_SDK_INT 38 是官方 MagicOS 8.0 版本值；它是版本判断，不是实际展示回调。 */
internal fun honorNativeIslandSupported(magicSdkInt: Int): Boolean = magicSdkInt >= 38
