package com.github.mytv.music.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import com.github.mytv.music.data.HapticStrength
import kotlinx.coroutines.withTimeoutOrNull

/** 当前强度下的应用内主动触觉反馈；弹窗也会继承同一个 [LocalHapticFeedback]。 */
internal val LocalAppHapticFeedback = staticCompositionLocalOf<AppHapticFeedback?> { null }

/**
 * 用系统触觉入口而不是直接开震动器：设备没有马达、用户在系统里关闭触感时都会自然无操作，
 * 也不需要 VIBRATE 权限。不同档位选不同的系统反馈常量，实际强弱由设备决定。
 */
@Stable
internal class AppHapticFeedback(
    private val view: View,
    private val strength: () -> HapticStrength,
) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) = perform()

    fun perform() {
        val current = strength()
        val primary = current.hapticFeedbackConstant(Build.VERSION.SDK_INT) ?: return
        if (view.performHapticFeedback(primary)) return
        val fallback = current.fallbackHapticFeedbackConstant() ?: return
        if (fallback != primary) view.performHapticFeedback(fallback)
    }
}

internal fun HapticStrength.hapticFeedbackConstant(apiLevel: Int): Int? = when (this) {
    HapticStrength.Off -> null
    HapticStrength.Light -> HapticFeedbackConstants.CLOCK_TICK
    HapticStrength.Standard ->
        if (apiLevel >= Build.VERSION_CODES.R) HapticFeedbackConstants.CONFIRM
        else HapticFeedbackConstants.VIRTUAL_KEY
    HapticStrength.Strong -> HapticFeedbackConstants.LONG_PRESS
}

internal fun HapticStrength.fallbackHapticFeedbackConstant(): Int? = when (this) {
    HapticStrength.Off -> null
    else -> HapticFeedbackConstants.VIRTUAL_KEY
}

/** 给整个应用窗口一层统一的点按反馈，并接管所有 Compose 主动触觉调用的强度。 */
@Composable
internal fun ProvideAppHaptics(strength: HapticStrength, content: @Composable () -> Unit) {
    val view = LocalView.current
    val currentStrength = rememberUpdatedState(strength)
    val feedback = remember(view) { AppHapticFeedback(view) { currentStrength.value } }
    CompositionLocalProvider(
        LocalHapticFeedback provides feedback,
        LocalAppHapticFeedback provides feedback,
    ) {
        Box(Modifier.fillMaxSize().appTapHaptics()) { content() }
    }
}

/**
 * 普通 clickable / Material 按钮本身不会调用 HapticFeedback，所以在窗口根节点只识别“短点按”：
 * 抬手且没移动、没长按、没多指时才反馈。滚动、拖动、长按分别由原来的手势节点处理，不会一起震。
 */
@Composable
internal fun Modifier.appTapHaptics(): Modifier {
    val feedback = LocalAppHapticFeedback.current ?: return this
    return pointerInput(feedback) { detectTapHaptics { feedback.perform() } }
}

private suspend fun PointerInputScope.detectTapHaptics(onTap: () -> Unit) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (down.type == PointerType.Mouse) return@awaitEachGesture
        var up: PointerInputChange? = null
        var canceled = false
        withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } > 1) {
                    canceled = true
                    break
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) {
                    up = change
                    break
                }
                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    canceled = true
                    break
                }
            }
        }
        if (!canceled && up != null) onTap()
    }
}
