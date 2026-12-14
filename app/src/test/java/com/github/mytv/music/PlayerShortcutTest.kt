package com.github.mytv.music

import androidx.compose.ui.input.key.Key
import com.github.mytv.music.data.AppSettings
import com.github.mytv.music.ui.player.tvDockShortcutIndex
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
    fun digitsMapToRightDockOrder() {
        assertEquals(0, tvDockShortcutIndex(Key.One))
        assertEquals(1, tvDockShortcutIndex(Key.Two))
        assertEquals(2, tvDockShortcutIndex(Key.Three))
        assertEquals(3, tvDockShortcutIndex(Key.Four))
        assertEquals(4, tvDockShortcutIndex(Key.Five))
        assertEquals(5, tvDockShortcutIndex(Key.Six))
        assertEquals(6, tvDockShortcutIndex(Key.Seven))
        assertEquals(7, tvDockShortcutIndex(Key.Eight))
        assertEquals(8, tvDockShortcutIndex(Key.Nine))
    }

    @Test
    fun zeroAndSymbolKeysCoverTheRestOfTheDock() {
        assertEquals(9, tvDockShortcutIndex(Key.Zero))
        assertEquals(10, tvDockShortcutIndex(Key.Multiply))
        assertEquals(11, tvDockShortcutIndex(Key.Pound))
    }

    @Test
    fun numPadKeysMapTheSameWay() {
        assertEquals(0, tvDockShortcutIndex(Key.NumPad1))
        assertEquals(4, tvDockShortcutIndex(Key.NumPad5))
        assertEquals(8, tvDockShortcutIndex(Key.NumPad9))
        assertEquals(9, tvDockShortcutIndex(Key.NumPad0))
    }

    @Test
    fun otherKeysAreLeftAlone() {
        assertNull(tvDockShortcutIndex(Key.DirectionUp))
        assertNull(tvDockShortcutIndex(Key.DirectionRight))
        assertNull(tvDockShortcutIndex(Key.Enter))
        assertNull(tvDockShortcutIndex(Key.Back))
        assertNull(tvDockShortcutIndex(Key.VolumeUp))
    }
}
