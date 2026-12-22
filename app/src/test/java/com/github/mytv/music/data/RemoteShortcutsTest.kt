package com.github.mytv.music.data

import android.app.Application
import android.view.KeyEvent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], manifest = Config.NONE, application = Application::class)
class RemoteShortcutsTest {
    @Test
    fun codecRoundTripsAndSortsShortBeforeLong() {
        val bindings = listOf(
            RemoteShortcut(KeyEvent.KEYCODE_MENU, true, RemoteShortcutAction.Exit),
            RemoteShortcut(KeyEvent.KEYCODE_INFO, false, RemoteShortcutAction.PosterWall),
            RemoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.PlayPause),
        )
        val raw = RemoteShortcutCodec.format(bindings)
        assertEquals("82:short:play_pause,82:long:exit,165:short:poster_wall", raw)
        assertEquals(
            listOf(
                RemoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.PlayPause),
                RemoteShortcut(KeyEvent.KEYCODE_MENU, true, RemoteShortcutAction.Exit),
                RemoteShortcut(KeyEvent.KEYCODE_INFO, false, RemoteShortcutAction.PosterWall),
            ),
            RemoteShortcutCodec.parse(raw),
        )
    }

    @Test
    fun laterBindingForSameKeyAndPressReplacesTheEarlierOne() {
        val parsed = RemoteShortcutCodec.parse("82:short:play_pause,82:short:poster_wall")
        assertEquals(listOf(RemoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.PosterWall)), parsed)
    }

    @Test
    fun parseDropsGarbageReservedKeysAndUnknownActions() {
        val raw = "bad,82:short:nope,82:medium:exit,4:short:exit,19:long:exit,82:short:exit"
        assertEquals(listOf(RemoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.Exit)), RemoteShortcutCodec.parse(raw))
        assertTrue(RemoteShortcutCodec.parse(null).isEmpty())
        assertTrue(RemoteShortcutCodec.parse("").isEmpty())
        assertEquals("", RemoteShortcutCodec.format(emptyList()))
    }

    @Test
    fun normalizeCapsTheNumberOfBindings() {
        val many = (0 until REMOTE_SHORTCUT_MAX + 5).map { index ->
            RemoteShortcut(KeyEvent.KEYCODE_F1 + index, false, RemoteShortcutAction.PlayPause)
        }
        assertEquals(REMOTE_SHORTCUT_MAX, RemoteShortcutCodec.normalize(many).size)
    }

    @Test
    fun navigationAndSystemKeysAreNotBindable() {
        listOf(
            KeyEvent.KEYCODE_BACK,
            KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_POWER,
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_ENTER,
        ).forEach { assertFalse(KeyEvent.keyCodeToString(it), isBindableRemoteShortcutKey(it)) }
        listOf(KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_RED, KeyEvent.KEYCODE_1).forEach {
            assertTrue(KeyEvent.keyCodeToString(it), isBindableRemoteShortcutKey(it))
        }
    }

    @Test
    fun labelsAreHumanReadable() {
        assertEquals("菜单键", remoteShortcutKeyLabel(KeyEvent.KEYCODE_MENU))
        assertEquals("信息键", remoteShortcutKeyLabel(KeyEvent.KEYCODE_INFO))
        assertEquals("红色键", remoteShortcutKeyLabel(KeyEvent.KEYCODE_PROG_RED))
        assertEquals("播放 / 暂停键", remoteShortcutKeyLabel(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
        assertEquals("数字键 3", remoteShortcutKeyLabel(KeyEvent.KEYCODE_3))
        assertTrue(remoteShortcutKeyLabel(KeyEvent.KEYCODE_F5).isNotBlank())
    }

    @Test
    fun settingsStorePersistsHiddenTabsAndRemoteShortcuts() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = SettingsStore(context)

        store.hiddenTabs(setOf("search", "charts", " charts ", "library"))
        store.remoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.PlayPause)
        store.remoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.PosterWall)
        store.remoteShortcut(KeyEvent.KEYCODE_MENU, true, RemoteShortcutAction.Exit)
        store.remoteShortcut(KeyEvent.KEYCODE_BACK, false, RemoteShortcutAction.Exit)
        store.removeRemoteShortcut(KeyEvent.KEYCODE_MENU, true)

        val restored = SettingsStore(context).state.first()
        // 「我的」是设置入口，存了也不算隐藏
        assertEquals(setOf("charts", "search"), restored.hiddenTabs)
        assertEquals(setOf("charts"), parseHiddenTabs("library, charts"))
        assertEquals(
            listOf(
                RemoteShortcut(KeyEvent.KEYCODE_MENU, false, RemoteShortcutAction.PosterWall),
            ),
            restored.remoteShortcuts,
        )
    }
}
