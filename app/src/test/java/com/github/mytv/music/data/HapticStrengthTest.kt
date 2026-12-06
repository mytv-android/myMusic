package com.github.mytv.music.data

import com.github.mytv.music.ui.toAppearance
import org.junit.Assert.assertEquals
import org.junit.Test

class HapticStrengthTest {
    @Test
    fun `missing value defaults to standard`() {
        assertEquals(HapticStrength.Standard, null.toHapticStrength())
        assertEquals(HapticStrength.Standard, AppSettings().hapticStrength)
    }

    @Test
    fun `every stored name round trips`() {
        HapticStrength.entries.forEach { strength ->
            assertEquals(strength, strength.name.toHapticStrength())
        }
    }

    @Test
    fun `unknown value falls back to standard`() {
        assertEquals(HapticStrength.Standard, "future-mode".toHapticStrength())
        assertEquals(HapticStrength.Standard, "".toHapticStrength())
    }

    @Test
    fun `appearance receives the persisted strength`() {
        HapticStrength.entries.forEach { strength ->
            assertEquals(strength, AppSettings(hapticStrength = strength).toAppearance().hapticStrength)
        }
    }
}
