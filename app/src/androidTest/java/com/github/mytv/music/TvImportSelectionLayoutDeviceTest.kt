package com.github.mytv.music

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.github.mytv.music.ui.components.AppWindow
import com.github.mytv.music.ui.components.CollectionSearchField
import com.github.mytv.music.ui.components.DeviceKind
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.library.ImportSelectionHeader
import org.junit.Rule
import org.junit.Test

class TvImportSelectionLayoutDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun imeStaysAutomaticAndLayoutLeadsFromSearchToSelectAll() {
        lateinit var inputMode: InputModeManager
        compose.setContent {
            CompositionLocalProvider(LocalAppWindow provides AppWindow(DeviceKind.Tv, 1920, 1080)) {
                MaterialTheme {
                    inputMode = LocalInputModeManager.current
                    var query by remember { mutableStateOf("") }
                    Column(Modifier.width(360.dp).padding(16.dp)) {
                        CollectionSearchField(
                            query = query,
                            onQueryChange = { query = it },
                            placeholder = "搜索歌单名",
                            modifier = Modifier.testTag("search").padding(horizontal = 4.dp),
                        )
                        Spacer(Modifier.size(8.dp))
                        ImportSelectionHeader(
                            summary = if (query.isBlank()) "文件里的 9 个歌单" else "筛出 1 / 9 个歌单",
                            actionLabel = "全不选",
                            onAction = {},
                            enabled = true,
                            tv = true,
                            modifier = Modifier.testTag("selectAll"),
                        )
                        TextButton(onClick = {}, modifier = Modifier.fillMaxWidth().testTag("firstRow")) {
                            Text("焦点测试 01")
                        }
                    }
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithTag("search").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithTag("search").assertIsFocused()
        compose.waitUntil(3_000) { imeVisible() }
        compose.onNodeWithTag("search").performTextInput("01")
        compose.onNodeWithTag("selectAll").assertTextEquals("筛出 1 / 9 个歌单", "全不选")

        sendKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(3_000) { !imeVisible() }
        SystemClock.sleep(500)
        compose.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("selectAll")
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("firstRow")
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("selectAll")
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("search")
        compose.waitUntil(3_000) { imeVisible() }
    }

    private fun sendKey(keyCode: Int) {
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(keyCode)
        compose.waitForIdle()
    }

    private fun waitForFocus(tag: String) {
        compose.waitUntil(3_000) {
            compose.onAllNodes(hasTestTag(tag) and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun imeVisible(): Boolean = compose.runOnIdle {
        ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }
}
