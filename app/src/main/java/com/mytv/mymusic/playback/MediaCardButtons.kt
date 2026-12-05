package com.mytv.mymusic.playback

import android.os.Bundle
import androidx.annotation.DrawableRes
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import com.mytv.mymusic.R
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

private const val FAVORITE_ACTION_PREFIX = "mymusic.favorite:"
internal val mediaCardLyricsCommand by lazy { SessionCommand("mymusic.floating_lyrics", Bundle.EMPTY) }

// Media3 比较 SessionCommand 时忽略 extras，曲目标识放进 action 才会触发旧卡片按钮更新。
internal fun mediaCardFavoriteAction(mediaId: String?): String? =
    mediaId?.takeIf { it.isNotBlank() }?.let { FAVORITE_ACTION_PREFIX + it }

internal fun isMediaCardFavoriteAction(action: String): Boolean = action.startsWith(FAVORITE_ACTION_PREFIX)

internal fun mediaCardFavoriteCommand(mediaId: String?): SessionCommand? =
    mediaCardFavoriteAction(mediaId)?.let { SessionCommand(it, Bundle.EMPTY) }

internal suspend fun <T : Any> applyMediaCardFavorite(
    action: String,
    currentMediaId: String?,
    toggle: suspend (String) -> T?,
): Boolean {
    val requestedMediaId = action.removePrefix(FAVORITE_ACTION_PREFIX)
    if (!isMediaCardFavoriteAction(action) || requestedMediaId.isBlank() || requestedMediaId != currentMediaId) return false
    // 事务返回变更记录就代表成功，取消收藏后的“未收藏”同样是成功结果。
    return toggle(requestedMediaId) != null
}

internal fun mediaCardLyricsState(attached: Boolean, hasPermission: Boolean, television: Boolean): Boolean =
    attached && hasPermission && !television

internal suspend fun applyMediaCardLyricsCommand(
    sessionActive: Boolean,
    television: Boolean,
    toggle: suspend () -> Boolean,
): Boolean {
    if (!sessionActive || television) return false
    // 权限交给统一状态同步处理，避免提前返回漏掉失败回写。
    return toggle()
}

internal suspend fun applyMediaCardLyrics(
    value: Boolean,
    overlayAttached: StateFlow<Boolean>,
    canEnable: () -> Boolean,
    saveEnabled: suspend (Boolean) -> Unit,
    sync: (Boolean) -> Boolean,
): Boolean {
    var applied = false
    try {
        if (value && !canEnable()) return false
        saveEnabled(value)
        applied = sync(value) &&
            withTimeoutOrNull(2_000) { overlayAttached.first { it == value } } == value &&
            overlayAttached.value == value && (!value || canEnable())
        return applied
    } finally {
        // 启停被拒、挂窗超时或命令取消都按真实窗口回写；不能仅恢复旧设置或取目标值的反值。
        if (!applied) withContext(NonCancellable) { saveEnabled(overlayAttached.value && canEnable()) }
    }
}

internal data class MediaCardButtonSpec(
    @DrawableRes val iconRes: Int,
    val label: String,
    val slot: Int,
)

// Media3 1.11.1 的系统布局与默认通知都消费按钮偏好；OVERFLOW 提供附加操作且不替换上一首/下一首。
internal fun mediaCardButtonSpecs(favorite: Boolean, floatingLyrics: Boolean, floatingLyricsLocked: Boolean = false): List<MediaCardButtonSpec> = listOf(
    MediaCardButtonSpec(
        iconRes = if (favorite) R.drawable.ic_w_fav else R.drawable.ic_w_fav_outline,
        label = if (favorite) "已收藏" else "收藏",
        slot = CommandButton.SLOT_OVERFLOW,
    ),
    MediaCardButtonSpec(
        iconRes = R.drawable.ic_w_note,
        label = when {
            floatingLyrics && floatingLyricsLocked -> "解锁桌面歌词"
            floatingLyrics -> "关闭桌面歌词"
            else -> "桌面歌词"
        },
        slot = CommandButton.SLOT_OVERFLOW,
    ),
)

internal fun mediaCardButtons(
    favoriteCommand: SessionCommand?,
    favorite: Boolean,
    floatingLyrics: Boolean,
    floatingLyricsLocked: Boolean = false,
    includeLyrics: Boolean = true,
): List<CommandButton> =
    mediaCardButtonSpecs(favorite, floatingLyrics, floatingLyricsLocked).mapIndexedNotNull { index, spec ->
        if (index == 1 && !includeLyrics) return@mapIndexedNotNull null
        val command = if (index == 0) favoriteCommand ?: return@mapIndexedNotNull null else mediaCardLyricsCommand
        CommandButton.Builder(CommandButton.ICON_UNDEFINED)
            .setCustomIconResId(spec.iconRes)
            .setSessionCommand(command)
            .setDisplayName(spec.label)
            .setSlots(spec.slot)
            .build()
    }
