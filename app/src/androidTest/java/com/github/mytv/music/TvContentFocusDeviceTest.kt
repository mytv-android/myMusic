package com.github.mytv.music

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.TopTab
import com.github.mytv.music.ui.components.AppWindow
import com.github.mytv.music.ui.components.DeviceKind
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.theme.Appearance
import com.github.mytv.music.ui.theme.LocalAppearance
import com.github.mytv.music.ui.tv.TvContentFocus
import com.github.mytv.music.ui.tv.TvContentFocusAnchor
import com.github.mytv.music.ui.tv.TvNavRail
import com.github.mytv.music.ui.tv.tvContentFocus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** 电视：按确定后手上的控件没了或被禁用，焦点要留在内容区，导航抽屉不能弹出来。 */
@OptIn(ExperimentalTestApi::class)
class TvContentFocusDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var focus: TvContentFocus
    private lateinit var inputMode: InputModeManager
    private var selected by mutableStateOf("settings")
    private var railEntered = false

    private var showGone by mutableStateOf(true)
    private var clearEnabled by mutableStateOf(true)

    private fun setShell() {
        compose.setContent {
            focus = remember { TvContentFocus { "page" } }
            inputMode = LocalInputModeManager.current
            CompositionLocalProvider(
                LocalAppWindow provides AppWindow(DeviceKind.Tv, 960, 540),
                LocalAppearance provides Appearance(reduceMotion = true),
            ) {
                MaterialTheme {
                    Row(Modifier.fillMaxSize().focusGroup()) {
                        TvNavRail(
                            selected = selected,
                            current = null,
                            tabs = TopTab.entries,
                            playing = false,
                            duration = 0L,
                            position = remember { mutableLongStateOf(0L) },
                            onSelect = { selected = it },
                            onSettings = { selected = "settings" },
                            onOpenNowPlaying = {},
                            divertFocus = { direction -> focus.divertFromRail(direction).also { if (!it) railEntered = true } },
                        )
                        Box(Modifier.weight(1f).fillMaxHeight().tvContentFocus(focus)) {
                            TvContentFocusAnchor(focus) { false }
                            LazyColumn(Modifier.fillMaxSize().padding(48.dp)) {
                                item { Entry("first") {} }
                                if (showGone) item(key = "gone") { Entry("gone") { showGone = false } }
                                item(key = "clear") { Entry("clear", clearEnabled) { clearEnabled = false } }
                                item(key = "last") { Entry("last") {} }
                            }
                        }
                    }
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
    }

    @androidx.compose.runtime.Composable
    private fun Entry(tag: String, enabled: Boolean = true, onClick: () -> Unit) {
        Column { TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.tvFocusRing().testTag(tag)) { Text(tag) } }
    }

    private fun focusOn(tag: String) {
        compose.onNodeWithTag(tag).requestFocus()
        compose.onNodeWithTag(tag).assertIsFocused()
        railEntered = false
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    /** 就近挪焦点要等页面自己的安排先走完（200ms），不能按完就断言。 */
    private fun awaitFocus(tag: String) {
        compose.waitUntil(3_000) { compose.onAllNodes(hasTestTag(tag) and isFocused()).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(focus.focused)
        assertFalse(focus.parked)
    }

    @Test
    fun removedControlHandsFocusToTheOneBelow() {
        setShell()
        focusOn("gone")
        press(Key.DirectionCenter)
        assertFalse("按确定后抽屉不能拿到焦点", railEntered)
        awaitFocus("clear")
    }

    @Test
    fun disabledControlKeepsFocusInContent() {
        setShell()
        focusOn("clear")
        press(Key.DirectionCenter)
        assertFalse("按确定后抽屉不能拿到焦点", railEntered)
        awaitFocus("last")
    }

    @Test
    fun leftStillOpensTheRail() {
        setShell()
        focusOn("first")
        press(Key.DirectionLeft)
        assertTrue("按左键照旧进抽屉", railEntered)
        assertFalse(focus.focused)
        assertEquals("settings", selected)
    }
}
