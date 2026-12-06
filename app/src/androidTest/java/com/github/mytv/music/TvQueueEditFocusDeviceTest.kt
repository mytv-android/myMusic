package com.github.mytv.music

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material3.Icon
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
class TvQueueEditFocusDeviceTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun editRowsMoveVerticallyWithoutStealingHorizontalKeys() {
        var selected = -1
        lateinit var inputMode: InputModeManager
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(DpSize(1280.dp, 800.dp))) {
                CompositionLocalProvider(
                    LocalAppWindow provides AppWindow(DeviceKind.Tv, 1280, 800),
                    LocalAppearance provides Appearance(reduceMotion = true),
                ) {
                    MaterialTheme {
                        inputMode = LocalInputModeManager.current
                        Box(Modifier.fillMaxSize()) {
                            AdaptiveSheet(onDismiss = {}, title = "播放队列") {
                                LazyColumn {
                                    itemsIndexed(listOf("第一首", "第二首")) { index, title ->
                                        SongRow(
                                            title = title,
                                            subtitle = "歌手",
                                            cover = "",
                                            index = index,
                                            count = 2,
                                            onClick = { selected = index },
                                            trailing = {
                                                Icon(Icons.Filled.RemoveCircleOutline, "移出「$title」")
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        compose.waitUntil(3_000) {
            compose.onAllNodes(hasContentDescription("关闭") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("关闭").performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("第一首").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithText("第二首").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithText("第一首").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("第一首").assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithText("第一首").performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals(0, selected) }
    }
}
