package com.github.mytv.music.ui

import android.app.Application
import android.os.Looper
import android.view.KeyEvent
import com.github.mytv.music.data.RemoteShortcut
import com.github.mytv.music.data.RemoteShortcutAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], manifest = Config.NONE, application = Application::class)
class RemoteShortcutKeyHandlerTest {
    private val fired = mutableListOf<RemoteShortcutAction>()
    private val handler = RemoteShortcutKeyHandler { action -> fired += action }

    private fun event(code: Int, action: Int, time: Long, repeat: Int = 0) =
        KeyEvent(time, time, action, code, repeat)

    private fun idle(ms: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))

    @Test
    fun unboundKeysPassThrough() {
        val bindings = listOf(RemoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.PosterWall))
        assertFalse(handler.handle(event(KeyEvent.KEYCODE_INFO, KeyEvent.ACTION_DOWN, 0), bindings))
        assertTrue(fired.isEmpty())
        assertTrue("绑定的键要吃掉", handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 0), bindings))
        assertTrue(handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_UP, 100), bindings))
        assertEquals(listOf(RemoteShortcutAction.PosterWall), fired)
    }

    @Test
    fun shortOnlyFiresOnDownOnceAndSwallowsRepeats() {
        val bindings = listOf(RemoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.PlayPause))
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 0), bindings)
        assertTrue(handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 50, repeat = 1), bindings))
        idle(1_000)
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_UP, 900), bindings)
        assertEquals(listOf(RemoteShortcutAction.PlayPause), fired)
    }

    @Test
    fun longOnlyFiresAfterThresholdAndShortPressDoesNothing() {
        val bindings = listOf(RemoteShortcut(KeyEvent.KEYCODE_MENU, true, RemoteShortcutAction.Exit))
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 0), bindings)
        idle(REMOTE_SHORTCUT_LONG_PRESS_MS - 1)
        assertTrue(fired.isEmpty())
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_UP, 100), bindings)
        assertTrue(fired.isEmpty())

        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 1_000), bindings)
        idle(REMOTE_SHORTCUT_LONG_PRESS_MS)
        assertEquals(listOf(RemoteShortcutAction.Exit), fired)
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_UP, 1_600), bindings)
        assertEquals("长按只执行一次", listOf(RemoteShortcutAction.Exit), fired)
    }

    @Test
    fun shortAndLongOnSameKeyFireWhicheverMatches() {
        val bindings = listOf(
            RemoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.PosterWall),
            RemoteShortcut(KeyEvent.KEYCODE_MENU, true, RemoteShortcutAction.Exit),
        )
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 0), bindings)
        idle(200)
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_UP, 120), bindings)
        assertTrue(handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 500), bindings))
        idle(REMOTE_SHORTCUT_LONG_PRESS_MS)
        assertEquals(listOf(RemoteShortcutAction.PosterWall, RemoteShortcutAction.Exit), fired)
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_UP, 1_100), bindings)
        assertEquals(listOf(RemoteShortcutAction.PosterWall, RemoteShortcutAction.Exit), fired)
    }

    @Test
    fun heldPastThresholdWithoutTimerFiresLongOnRelease() {
        val bindings = listOf(
            RemoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.PosterWall),
            RemoteShortcut(KeyEvent.KEYCODE_MENU, true, RemoteShortcutAction.Exit),
        )
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 0), bindings)
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_UP, 800), bindings)
        assertEquals(listOf(RemoteShortcutAction.Exit), fired)
    }

    @Test
    fun switchingToAnotherKeyCancelsPendingLongPress() {
        val bindings = listOf(RemoteShortcut(KeyEvent.KEYCODE_MENU, true, RemoteShortcutAction.Exit))
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 0), bindings)
        assertFalse(handler.handle(event(KeyEvent.KEYCODE_INFO, KeyEvent.ACTION_DOWN, 100), bindings))
        idle(1_000)
        assertTrue(fired.isEmpty())
    }

    @Test
    fun cancelDropsScheduledLongPressAndAllowsNewPress() {
        val bindings = listOf(RemoteShortcut(KeyEvent.KEYCODE_MENU, true, RemoteShortcutAction.Exit))
        handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 0), bindings)
        handler.cancel()
        idle(1_000)
        assertTrue(fired.isEmpty())
        assertTrue(handler.handle(event(KeyEvent.KEYCODE_MENU, KeyEvent.ACTION_DOWN, 2_000), bindings))
        idle(REMOTE_SHORTCUT_LONG_PRESS_MS)
        assertEquals(listOf(RemoteShortcutAction.Exit), fired)
    }
}
