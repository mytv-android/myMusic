package com.github.mytv.music

import androidx.compose.ui.input.key.Key
import com.github.mytv.music.data.AppSettings
import com.github.mytv.music.ui.player.PlayerShortcutAction
import com.github.mytv.music.ui.player.playerShortcutActionOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerShortcutTest {
    @Test
    fun shortcutSettingDefaultsOn() {
        assertTrue(AppSettings().tvPlayerDigitShortcuts)
    }

    @Test
    fun digitsMapToRightSidePanels() {
        assertEquals(PlayerShortcutAction.Queue, playerShortcutActionOf(Key.One))
        assertEquals(PlayerShortcutAction.Quality, playerShortcutActionOf(Key.Two))
        assertEquals(PlayerShortcutAction.Comments, playerShortcutActionOf(Key.Three))
        assertEquals(PlayerShortcutAction.Source, playerShortcutActionOf(Key.Four))
    }

    @Test
    fun numPadDigitsMapTheSameWay() {
        assertEquals(PlayerShortcutAction.Queue, playerShortcutActionOf(Key.NumPad1))
        assertEquals(PlayerShortcutAction.Quality, playerShortcutActionOf(Key.NumPad2))
        assertEquals(PlayerShortcutAction.Comments, playerShortcutActionOf(Key.NumPad3))
        assertEquals(PlayerShortcutAction.Source, playerShortcutActionOf(Key.NumPad4))
    }

    @Test
    fun otherKeysAreLeftAlone() {
        assertNull(playerShortcutActionOf(Key.Zero))
        assertNull(playerShortcutActionOf(Key.Five))
        assertNull(playerShortcutActionOf(Key.NumPad0))
        assertNull(playerShortcutActionOf(Key.DirectionUp))
        assertNull(playerShortcutActionOf(Key.DirectionRight))
        assertNull(playerShortcutActionOf(Key.Enter))
        assertNull(playerShortcutActionOf(Key.Back))
        assertNull(playerShortcutActionOf(Key.VolumeUp))
    }
}
