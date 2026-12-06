package com.github.mytv.music

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import com.github.mytv.music.data.AppSettings
import com.github.mytv.music.ui.player.DirectionalPress
import com.github.mytv.music.ui.player.DirectionalPressResult
import com.github.mytv.music.ui.player.PlayerLongPressAction
import com.github.mytv.music.ui.player.VisibleLongPressRepeatThreshold
import com.github.mytv.music.ui.player.playerLongPressActionOf
import com.github.mytv.music.ui.player.shouldConsumeVisibleDirectionalEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLongPressTest {
    @Test
    fun shortcutSettingDefaultsOn() {
        assertTrue(AppSettings().tvPlayerLongPressShortcuts)
    }

    @Test
    fun directionsMapToPlayerShortcuts() {
        assertEquals(PlayerLongPressAction.Queue, playerLongPressActionOf(Key.DirectionUp))
        assertEquals(PlayerLongPressAction.Quality, playerLongPressActionOf(Key.DirectionDown))
        assertEquals(PlayerLongPressAction.Comments, playerLongPressActionOf(Key.DirectionLeft))
        assertEquals(PlayerLongPressAction.Source, playerLongPressActionOf(Key.DirectionRight))
    }

    @Test
    fun nonDirectionKeysAreLeftAlone() {
        assertNull(playerLongPressActionOf(Key.Enter))
        assertNull(playerLongPressActionOf(Key.Back))
        assertNull(playerLongPressActionOf(Key.VolumeUp))
        assertNull(playerLongPressActionOf(Key.MediaPlayPause))
    }

    @Test
    fun visibleControlsLetShortPressAndOrdinaryRepeatsNavigate() {
        assertFalse(shouldConsumeVisibleDirectionalEvent(DirectionalPressResult.Consume, KeyEventType.KeyDown, longPressFired = false))
        assertFalse(shouldConsumeVisibleDirectionalEvent(DirectionalPressResult.Short, KeyEventType.KeyUp, longPressFired = false))
    }

    @Test
    fun visibleControlsConsumeLongPressAndItsRelease() {
        assertTrue(shouldConsumeVisibleDirectionalEvent(DirectionalPressResult.Long, KeyEventType.KeyDown, longPressFired = true))
        assertTrue(shouldConsumeVisibleDirectionalEvent(DirectionalPressResult.Consume, KeyEventType.KeyDown, longPressFired = true))
        assertTrue(shouldConsumeVisibleDirectionalEvent(DirectionalPressResult.Consume, KeyEventType.KeyUp, longPressFired = false))
    }

    @Test
    fun shortPressRunsOnlyOnRelease() {
        val press = DirectionalPress()

        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionUp, repeatCount = 0, longPress = false))
        assertTrue(press.isTracking(Key.DirectionUp))
        assertEquals(DirectionalPressResult.Short, press.onUp(Key.DirectionUp))
        assertFalse(press.isTracking(Key.DirectionUp))
    }

    @Test
    fun longPressRunsOnceAndSuppressesShortPress() {
        val press = DirectionalPress()

        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionLeft, repeatCount = 0, longPress = false))
        assertEquals(DirectionalPressResult.Long, press.onDown(Key.DirectionLeft, repeatCount = 1, longPress = true))
        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionLeft, repeatCount = 2, longPress = false))
        assertEquals(DirectionalPressResult.Consume, press.onUp(Key.DirectionLeft))
        assertFalse(press.isTracking(Key.DirectionLeft))
    }

    @Test
    fun repeatCountAlsoRecognizesRemotesWithoutLongPressFlag() {
        val press = DirectionalPress()

        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionRight, repeatCount = 0, longPress = false))
        assertEquals(DirectionalPressResult.Long, press.onDown(Key.DirectionRight, repeatCount = 1, longPress = false))
        assertEquals(DirectionalPressResult.Consume, press.onUp(Key.DirectionRight))
    }

    @Test
    fun ordinaryRepeatsAllowQuickNavigationBeforeFallbackLongPress() {
        val press = DirectionalPress()

        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionRight, repeatCount = 0, longPress = false, repeatLongPressThreshold = VisibleLongPressRepeatThreshold))
        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionRight, repeatCount = 1, longPress = false, repeatLongPressThreshold = VisibleLongPressRepeatThreshold))
        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionRight, repeatCount = 2, longPress = false, repeatLongPressThreshold = VisibleLongPressRepeatThreshold))
        assertFalse(press.isLongPressFired())
        assertEquals(DirectionalPressResult.Long, press.onDown(Key.DirectionRight, repeatCount = 3, longPress = false, repeatLongPressThreshold = VisibleLongPressRepeatThreshold))
        assertEquals(DirectionalPressResult.Consume, press.onUp(Key.DirectionRight))
    }

    @Test
    fun systemLongPressFlagDoesNotWaitForFallbackRepeat() {
        val press = DirectionalPress()

        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionDown, repeatCount = 0, longPress = false, repeatLongPressThreshold = VisibleLongPressRepeatThreshold))
        assertEquals(DirectionalPressResult.Long, press.onDown(Key.DirectionDown, repeatCount = 1, longPress = true, repeatLongPressThreshold = VisibleLongPressRepeatThreshold))
        assertEquals(DirectionalPressResult.Consume, press.onUp(Key.DirectionDown))
    }

    @Test
    fun newDownTimeRecoversAfterPanelTakesTheKeyUp() {
        val press = DirectionalPress()

        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionUp, repeatCount = 0, longPress = false, downTime = 100L))
        assertEquals(DirectionalPressResult.Long, press.onDown(Key.DirectionUp, repeatCount = 1, longPress = true, downTime = 100L))
        // 模拟面板窗口拿走 KeyUp：下一次全新按下换 downTime，必须重新开始
        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionUp, repeatCount = 0, longPress = false, downTime = 200L))
        assertFalse(press.isLongPressFired())
        assertEquals(DirectionalPressResult.Short, press.onUp(Key.DirectionUp))
    }

    @Test
    fun cancelledPressDoesNotFireLater() {
        val press = DirectionalPress()

        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionDown, repeatCount = 0, longPress = false))
        press.cancel()
        assertEquals(DirectionalPressResult.Ignore, press.onUp(Key.DirectionDown))
        assertFalse(press.isTracking(Key.DirectionDown))
    }

    @Test
    fun switchingDirectionStartsANewPress() {
        val press = DirectionalPress()

        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionUp, repeatCount = 0, longPress = false))
        assertEquals(DirectionalPressResult.Consume, press.onDown(Key.DirectionDown, repeatCount = 0, longPress = false))
        assertEquals(DirectionalPressResult.Ignore, press.onUp(Key.DirectionUp))
        assertEquals(DirectionalPressResult.Short, press.onUp(Key.DirectionDown))
    }
}
