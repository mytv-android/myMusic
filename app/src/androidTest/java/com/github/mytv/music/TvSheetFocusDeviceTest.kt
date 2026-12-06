package com.github.mytv.music

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.AppWindow
import com.github.mytv.music.ui.components.DeviceKind
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.SongRow
import com.github.mytv.music.ui.theme.Appearance
import com.github.mytv.music.ui.theme.LocalAppearance
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class TvSheetFocusDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun fallbackFocusMovesIntoRowsAndSelects() {
        var selected = -1
        lateinit var inputMode: InputModeManager
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(1280.dp, 800.dp))) {
                CompositionLocalProvider(
                    LocalAppWindow provides AppWindow(DeviceKind.Tv, 1280, 800),
                    LocalAppearance provides Appearance(reduceMotion = true),
                ) {
                    MaterialTheme {
                        Box(Modifier.fillMaxSize()) {
                            AdaptiveSheet(onDismiss = {}, title = "播放队列") {
                                inputMode = LocalInputModeManager.current
                                SongRow(
                                    title = "第一首",
                                    subtitle = "歌手",
                                    cover = "",
                                    index = 0,
                                    count = 2,
                                    onClick = { selected = 0 },
                                )
                                SongRow(
                                    title = "第二首",
                                    subtitle = "歌手",
                                    cover = "",
                                    index = 1,
                                    count = 2,
                                    onClick = { selected = 1 },
                                )
                            }
                        }
                    }
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }

        // 没有 TvDefaultFocus 的面板先落到关闭按钮；外壳本身不能成为焦点终点。
        compose.waitUntil(3_000) {
            compose.onAllNodes(hasContentDescription("关闭") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("关闭").performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("第一首").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("第二首").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(1, selected) }
    }
}
