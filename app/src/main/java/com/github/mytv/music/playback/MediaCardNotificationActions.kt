package com.github.mytv.music.playback

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CustomCommandPendingIntentBuilder
import androidx.media3.session.SessionCommand
import java.util.UUID

/** 导出服务收到的通知 Intent 会被 Media3 以自身控制器转发，须在转发前验证。 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class MediaCardNotificationActions(private val context: Context) {
    private val token = UUID.randomUUID().toString()
    private val notificationAction = CustomCommandPendingIntentBuilder.createCustomCommandIntent(
        context, mediaCardLyricsCommand, "", PlaybackService::class.java,
    ).action

    fun pendingIntent(sessionId: String, command: SessionCommand): PendingIntent {
        val intent = CustomCommandPendingIntentBuilder.createCustomCommandIntent(
            context, command, sessionId, PlaybackService::class.java,
        ).putExtra(TOKEN, token).addCategory(command.customAction)
        // 命令加入 PendingIntent 身份，避免刷新 B 歌按钮时覆盖 A 歌的旧 Intent。
        return PendingIntent.getService(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    fun accepts(intent: Intent?): Boolean =
        intent?.action != notificationAction || intent?.getStringExtra(TOKEN) == token

    private companion object {
        const val TOKEN = "com.github.mytv.music.MEDIA_CARD_TOKEN"
    }
}
