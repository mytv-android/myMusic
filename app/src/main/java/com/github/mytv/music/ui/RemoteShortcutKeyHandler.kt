package com.github.mytv.music.ui

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import com.github.mytv.music.data.RemoteShortcut
import com.github.mytv.music.data.RemoteShortcutAction

/** 按住遥控器按键多久算长按。 */
internal const val REMOTE_SHORTCUT_LONG_PRESS_MS = 500L

/**
 * 电视遥控器快捷指令的按键状态机，放在 Activity.dispatchKeyEvent 里、Compose 之前运行：
 * - 只有短按指令：按下立刻执行；
 * - 只有长按指令：按住到 [longPressMs] 执行，短按不响应（这个键已被占用）；
 * - 短按和长按都有：按住到点执行长按，之前松开执行短按。
 * 命中的按键按下、重复和抬起全部吃掉，不再传给界面；没绑定的键原样放行。
 */
internal class RemoteShortcutKeyHandler(
    private val longPressMs: Long = REMOTE_SHORTCUT_LONG_PRESS_MS,
    private val onAction: (RemoteShortcutAction) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var trackedKey = KeyEvent.KEYCODE_UNKNOWN
    private var downTime = 0L
    private var shortBinding: RemoteShortcut? = null
    private var longBinding: RemoteShortcut? = null
    private var longFired = false

    private val longPressRunnable = Runnable {
        val binding = longBinding ?: return@Runnable
        longFired = true
        onAction(binding.action)
    }

    fun handle(event: KeyEvent, bindings: List<RemoteShortcut>): Boolean {
        val code = event.keyCode
        if (trackedKey != KeyEvent.KEYCODE_UNKNOWN && code == trackedKey) {
            when (event.action) {
                KeyEvent.ACTION_UP -> {
                    handler.removeCallbacks(longPressRunnable)
                    val held = event.eventTime - downTime
                    if (!longFired) {
                        if (held < longPressMs) {
                            shortBinding?.let { onAction(it.action) }
                        } else {
                            // 主线程忙过长按计时没来得及跑，抬起时补执行长按
                            longBinding?.let { onAction(it.action) }
                        }
                    }
                    reset()
                }
                else -> Unit
            }
            return true
        }
        if (trackedKey != KeyEvent.KEYCODE_UNKNOWN) reset()
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) return false
        val short = bindings.firstOrNull { it.keyCode == code && !it.longPress }
        val long = bindings.firstOrNull { it.keyCode == code && it.longPress }
        if (short == null && long == null) return false
        trackedKey = code
        downTime = event.eventTime
        shortBinding = short
        longBinding = long
        longFired = false
        if (long != null) {
            handler.postDelayed(longPressRunnable, longPressMs)
        } else if (short != null) {
            shortBinding = null
            onAction(short.action)
        }
        return true
    }

    /** Activity 销毁时撤掉挂起的长按计时。 */
    fun cancel() = reset()

    private fun reset() {
        handler.removeCallbacks(longPressRunnable)
        trackedKey = KeyEvent.KEYCODE_UNKNOWN
        shortBinding = null
        longBinding = null
        longFired = false
    }
}
