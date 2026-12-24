package com.github.mytv.music.playback

import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaNotification
import androidx.media3.session.MediaSession
import com.github.mytv.music.AppLog
import com.github.mytv.music.R
import com.google.common.collect.ImmutableList

/** Flyme 扩展标志只在支持状态栏歌词的系统上存在；普通 Android 不改动通知。 */
internal data class FlymeTickerFlags(val alwaysShow: Int, val onlyUpdate: Int) {
    val supported: Boolean get() = alwaysShow > 0 && onlyUpdate > 0
}

private fun reflectedFlymeTickerFlags(): FlymeTickerFlags {
    fun flag(name: String): Int = runCatching {
        Notification::class.java.getDeclaredField(name).run {
            isAccessible = true
            getInt(null)
        }
    }.getOrDefault(0)
    return FlymeTickerFlags(flag("FLAG_ALWAYS_SHOW_TICKER"), flag("FLAG_ONLY_UPDATE_TICKER"))
}

private val flymeTickerFlags by lazy { reflectedFlymeTickerFlags() }

/**
 * 把当前歌词写进 Media3 已经建好的媒体通知，不另发一条歌词通知。
 * 换句只更新同一个通知 ID；清场时恢复 Media3 原来的 flags、ticker 和图标。
 */
@Suppress("DEPRECATION")
@androidx.annotation.OptIn(UnstableApi::class)
internal class FlymeStatusBarLyrics(
    context: Context,
    private val flags: FlymeTickerFlags = flymeTickerFlags,
    private val publish: (Int, Notification) -> Unit = { id, notification ->
        context.getSystemService(NotificationManager::class.java)?.notify(id, notification)
    },
) {
    val supported: Boolean get() = flags.supported

    private val lock = Any()
    private var line = ""
    private var current: HeldNotification? = null
    private var publishFailed = false

    fun wrap(delegate: DefaultMediaNotificationProvider): MediaNotification.Provider {
        if (!supported) return delegate
        return object : MediaNotification.Provider by delegate {
            override fun createNotification(
                session: MediaSession,
                mediaButtons: ImmutableList<CommandButton>,
                actionFactory: MediaNotification.ActionFactory,
                onNotificationChangedCallback: MediaNotification.Provider.Callback,
            ): MediaNotification = decorate(
                delegate.createNotification(
                    session,
                    mediaButtons,
                    actionFactory,
                    onNotificationChangedCallback,
                ),
            )
        }
    }

    /** 通知重建时也补上当前句，防止 Media3 的播放状态更新把 Flyme 标志覆盖掉。 */
    fun decorate(source: MediaNotification): MediaNotification {
        if (!supported) return source
        synchronized(lock) {
            val previous = current
            val held = if (previous?.media?.notification === source.notification &&
                previous.media.notificationId == source.notificationId
            ) {
                previous.copy(media = source)
            } else {
                HeldNotification(
                    media = source,
                    baseFlags = source.notification.flags,
                    baseTicker = source.notification.tickerText,
                    baseIcon = source.notification.icon,
                    basePriority = source.notification.priority,
                )
            }
            current = held
            return apply(held)
        }
    }

    /**
     * [deferToMedia3] 表示本次元数据替换必然触发 Media3 重建通知：只记录新句，
     * 由 [decorate] 随那次通知发布，避免主动 notify 与 Media3 各刷新一次。
     */
    fun update(text: String?, deferToMedia3: Boolean = false) {
        if (!supported) return
        val next = text?.trim().orEmpty()
        synchronized(lock) {
            if (next == line) return
            line = next
            if (deferToMedia3) return
            val held = current ?: return
            val media = apply(held)
            runCatching { publish(media.notificationId, media.notification) }
                .onSuccess { publishFailed = false }
                .onFailure {
                    if (!publishFailed) {
                        AppLog.w("FlymeLyrics", "更新状态栏歌词失败：${it.javaClass.simpleName}: ${it.message}")
                    }
                    publishFailed = true
                }
        }
    }

    /** 服务销毁后只忘掉旧通知，不再通过 notify 把已经撤掉的媒体卡片发回来。 */
    fun detach() {
        synchronized(lock) {
            current = null
            line = ""
            publishFailed = false
        }
    }

    private fun apply(held: HeldNotification): MediaNotification {
        val notification = held.media.notification
        notification.flags = held.baseFlags
        notification.tickerText = held.baseTicker
        notification.icon = held.baseIcon
        notification.priority = held.basePriority
        notification.extras.remove(EXTRA_TICKER_ICON_SWITCH)
        notification.extras.remove(EXTRA_TICKER_ICON)
        if (line.isNotEmpty()) {
            notification.tickerText = line
            notification.icon = R.drawable.ic_stat_flyme_lyric
            notification.priority = Notification.PRIORITY_MAX
            notification.flags = notification.flags or Notification.FLAG_NO_CLEAR or
                flags.alwaysShow or flags.onlyUpdate
            notification.extras.putBoolean(EXTRA_TICKER_ICON_SWITCH, false)
            notification.extras.putInt(EXTRA_TICKER_ICON, R.drawable.ic_stat_flyme_lyric)
        }
        return held.media
    }

    private data class HeldNotification(
        val media: MediaNotification,
        val baseFlags: Int,
        val baseTicker: CharSequence?,
        val baseIcon: Int,
        val basePriority: Int,
    )

    private companion object {
        const val EXTRA_TICKER_ICON_SWITCH = "ticker_icon_switch"
        const val EXTRA_TICKER_ICON = "ticker_icon"
    }
}
