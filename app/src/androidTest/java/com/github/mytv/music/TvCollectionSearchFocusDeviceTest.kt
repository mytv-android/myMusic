package com.github.mytv.music

import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import com.github.mytv.music.ui.components.AppBasicTextField
import com.github.mytv.music.ui.components.AppOutlinedTextField
import com.github.mytv.music.ui.components.AppWindow
import com.github.mytv.music.ui.components.CollectionSearchField
import com.github.mytv.music.ui.components.DeviceKind
import com.github.mytv.music.ui.components.LocalAppWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class TvCollectionSearchFocusDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun dpadLeavesSearchBeforeOpeningImeAndCenterOpensIt() {
        lateinit var inputMode: InputModeManager
        compose.setContent {
            CompositionLocalProvider(LocalAppWindow provides AppWindow(DeviceKind.Tv, 1920, 1080)) {
                MaterialTheme {
                    inputMode = LocalInputModeManager.current
                    val keyboard = LocalSoftwareKeyboardController.current
                    // 系统没有把返回交给输入法时，测试宿主也只收键盘，不能直接结束 Activity。
                    BackHandler { keyboard?.hide() }
                    var query by remember { mutableStateOf("") }
                    val searchFocus = remember { FocusRequester() }
                    val selectAllFocus = remember { FocusRequester() }
                    Column(Modifier.padding(24.dp)) {
                        CollectionSearchField(
                            query = query,
                            onQueryChange = { query = it },
                            placeholder = "搜索歌单名",
                            modifier = Modifier
                                .testTag("search")
                                .focusRequester(searchFocus)
                                .focusProperties { down = selectAllFocus },
                        )
                        TextButton(
                            onClick = {},
                            modifier = Modifier
                                .testTag("selectAll")
                                .focusRequester(selectAllFocus)
                                .focusProperties { up = searchFocus },
                        ) { Text("全选") }
                    }
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithTag("search").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        compose.onNodeWithTag("search").assertIsFocused()

        // 输入法属于另一个系统窗口，等它完成聚焦后的显示调度再断言；修复前这里会占住后续方向键。
        SystemClock.sleep(500)
        compose.waitForIdle()
        assertFalse("电视搜索框只获得焦点时不应弹出系统输入法", imeVisible())

        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("selectAll")
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("search")
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(3_000) { imeVisible() }

        sendKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(3_000) { !imeVisible() }
        SystemClock.sleep(500)
        compose.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("selectAll")
        sendKey(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("search")
        SystemClock.sleep(500)
        assertFalse("离开输入态再回到搜索框时不应重新弹出系统输入法", imeVisible())
    }

    @Test
    fun clickOpensPasswordMultilineFieldAndTextStaysSynchronized() {
        lateinit var inputMode: InputModeManager
        val value = mutableStateOf("")
        compose.setContent {
            CompositionLocalProvider(LocalAppWindow provides AppWindow(DeviceKind.Tv, 1920, 1080)) {
                MaterialTheme {
                    inputMode = LocalInputModeManager.current
                    val keyboard = LocalSoftwareKeyboardController.current
                    BackHandler { keyboard?.hide() }
                    Column(Modifier.padding(24.dp)) {
                        AppOutlinedTextField(
                            value = value.value,
                            onValueChange = { value.value = it },
                            modifier = Modifier.testTag("password"),
                            minLines = 2,
                            visualTransformation = PasswordVisualTransformation(),
                        )
                        TextButton(onClick = {}, modifier = Modifier.testTag("afterPassword")) { Text("后续按钮") }
                    }
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithTag("password").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        SystemClock.sleep(500)
        compose.waitForIdle()
        assertFalse("密码多行框聚焦时不应弹出系统输入法", imeVisible())

        compose.onNodeWithTag("password").performClick()
        compose.waitUntil(3_000) { imeVisible() }
        compose.onNodeWithTag("password").performTextInput("secret")
        compose.runOnIdle { assertEquals("secret", value.value) }

        sendKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(3_000) { !imeVisible() }
        SystemClock.sleep(500)
        compose.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("afterPassword")
    }

    @Test
    fun basicFieldUsesTvInputPolicyAndPreservesImeAction() {
        lateinit var inputMode: InputModeManager
        val value = mutableStateOf("")
        val done = mutableStateOf(false)
        compose.setContent {
            CompositionLocalProvider(LocalAppWindow provides AppWindow(DeviceKind.Tv, 1920, 1080)) {
                MaterialTheme {
                    inputMode = LocalInputModeManager.current
                    val keyboard = LocalSoftwareKeyboardController.current
                    BackHandler { keyboard?.hide() }
                    Column(Modifier.padding(24.dp)) {
                        AppBasicTextField(
                            value = value.value,
                            onValueChange = { value.value = it },
                            modifier = Modifier.testTag("basic"),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { done.value = true }),
                        )
                        TextButton(onClick = {}, modifier = Modifier.testTag("afterBasic")) { Text("后续按钮") }
                    }
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithTag("basic").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        SystemClock.sleep(500)
        compose.waitForIdle()
        assertFalse("基础文本框聚焦时不应弹出系统输入法", imeVisible())

        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(3_000) { imeVisible() }
        compose.onNodeWithTag("basic").performTextInput("ok")
        compose.runOnIdle { assertEquals("ok", value.value) }
        compose.onNodeWithTag("basic").performImeAction()
        compose.runOnIdle { assertTrue("状态版输入链路必须保留原 Done 回调", done.value) }

        sendKey(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(3_000) { !imeVisible() }
        SystemClock.sleep(500)
        compose.waitForIdle()
        sendKey(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("afterBasic")
    }

    @Test
    fun rejectedTextFieldValueEditRollsBackDisplayedText() {
        lateinit var inputMode: InputModeManager
        val value = mutableStateOf(TextFieldValue(""))
        compose.setContent {
            CompositionLocalProvider(LocalAppWindow provides AppWindow(DeviceKind.Tv, 1920, 1080)) {
                MaterialTheme {
                    inputMode = LocalInputModeManager.current
                    AppOutlinedTextField(
                        value = value.value,
                        onValueChange = { if (it.text.length <= 2) value.value = it },
                        modifier = Modifier.testTag("limited"),
                        singleLine = true,
                    )
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.onNodeWithTag("limited").performSemanticsAction(SemanticsActions.RequestFocus) { it() }
        sendKey(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(3_000) { imeVisible() }
        compose.onNodeWithTag("limited").performTextInput("ab")
        compose.onNodeWithTag("limited").performTextInput("c")

        compose.waitUntil(3_000) {
            runCatching {
                compose.onNodeWithTag("limited").assertTextEquals("ab")
            }.isSuccess
        }
        compose.runOnIdle { assertEquals("ab", value.value.text) }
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
