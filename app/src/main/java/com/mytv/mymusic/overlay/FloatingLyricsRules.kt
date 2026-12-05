package com.mytv.mymusic.overlay

import android.view.WindowManager.LayoutParams
import com.mytv.mymusic.widget.PlaybackSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import com.mytv.mymusic.widget.WidgetLyrics

internal fun floatingLyricsWindowFlags(locked: Boolean): Int =
    LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        (if (locked) LayoutParams.FLAG_NOT_TOUCHABLE else 0)

// Android 12 起，不降低不可信悬浮窗的不透明度时，系统会拦截穿透到下层应用的触摸。
internal fun floatingLyricsWindowAlpha(locked: Boolean, maximumObscuringOpacity: Float?): Float =
    if (locked && maximumObscuringOpacity != null) maximumObscuringOpacity.coerceIn(0f, 1f) else 1f

internal data class FloatingLyricsContent(
    val primary: String,
    val secondary: String,
    val playing: Boolean,
    val canControl: Boolean,
)

internal fun floatingLyricsContent(snapshot: PlaybackSnapshot?, now: Long): FloatingLyricsContent {
    if (snapshot == null) {
        return FloatingLyricsContent("myMusic 悬浮歌词", "还没有播放歌曲", playing = false, canControl = false)
    }
    val window = WidgetLyrics.window(snapshot, now)
    val primary = window?.current?.takeIf { it.isNotBlank() }
        ?: snapshot.song.title.ifBlank { "未命名歌曲" }
    val secondary = when {
        window == null -> WidgetLyrics.placeholder(snapshot)
        window.translation.isNotBlank() -> window.translation
        window.next.isNotBlank() -> window.next
        else -> snapshot.song.artist
    }
    return FloatingLyricsContent(primary, secondary, snapshot.playing, canControl = true)
}

internal fun floatingLyricsServiceAllowed(television: Boolean, enabled: Boolean, hasPermission: Boolean): Boolean =
    !television && enabled && hasPermission

/** 权限失效时立即清除共享挂窗状态；调用方只需同步关闭持久开关并停止服务。 */
internal suspend fun stopFloatingLyricsForRevokedPermission(
    hasPermission: Boolean,
    overlayAttached: MutableStateFlow<Boolean>,
    saveEnabled: suspend (Boolean) -> Unit,
): Boolean {
    if (hasPermission) return false
    overlayAttached.value = false
    saveEnabled(false)
    return true
}

internal data class FloatingLyricsPosition(val x: Int, val y: Int)

/** 整根悬浮条都留在屏幕里；悬浮条比屏幕还宽 / 高时贴左上，不出现负的可拖范围。 */
internal fun clampFloatingLyricsPosition(
    x: Int,
    y: Int,
    viewWidth: Int,
    viewHeight: Int,
    screenWidth: Int,
    screenHeight: Int,
): FloatingLyricsPosition {
    val maxX = (screenWidth - viewWidth).coerceAtLeast(0)
    val maxY = (screenHeight - viewHeight).coerceAtLeast(0)
    return FloatingLyricsPosition(x.coerceIn(0, maxX), y.coerceIn(0, maxY))
}

/**
 * 桌面歌词字号倍率的取值范围：设置里的滑块、写进设置时的夹紧、悬浮窗读数时都用它，
 * 所以设置页显示的字号和悬浮窗实际画出来的字号永远一致。
 */
val FLOATING_LYRICS_FONT_SCALE_RANGE = 0.7f..1.8f

fun clampFloatingLyricsFontScale(value: Float): Float =
    value.coerceIn(FLOATING_LYRICS_FONT_SCALE_RANGE.start, FLOATING_LYRICS_FONT_SCALE_RANGE.endInclusive)

/** 当前句的字号（sp）：基准 20sp 乘倍率。 */
fun floatingLyricsPrimaryTextSize(fontScale: Float): Float = 20f * clampFloatingLyricsFontScale(fontScale)

/** 下面那行（翻译 / 下一句 / 歌手）的字号（sp）：基准 13sp 乘同一个倍率，比例不变。 */
fun floatingLyricsSecondaryTextSize(fontScale: Float): Float = 13f * clampFloatingLyricsFontScale(fontScale)
