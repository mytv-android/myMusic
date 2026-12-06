package com.github.mytv.music.ui.components

import android.os.Build
import android.view.HapticFeedbackConstants
import com.github.mytv.music.data.HapticStrength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HapticFeedbackMappingTest {
    @Test
    fun `off never maps to a system feedback constant`() {
        assertNull(HapticStrength.Off.hapticFeedbackConstant(Build.VERSION_CODES.R))
        assertNull(HapticStrength.Off.fallbackHapticFeedbackConstant())
    }

    @Test
    fun `light uses the subtle clock tick`() {
        assertEquals(
            HapticFeedbackConstants.CLOCK_TICK,
            HapticStrength.Light.hapticFeedbackConstant(Build.VERSION_CODES.M),
        )
    }

    @Test
    fun `standard uses confirm on new android and virtual key on old android`() {
        assertEquals(
            HapticFeedbackConstants.CONFIRM,
            HapticStrength.Standard.hapticFeedbackConstant(Build.VERSION_CODES.R),
        )
        assertEquals(
            HapticFeedbackConstants.VIRTUAL_KEY,
            HapticStrength.Standard.hapticFeedbackConstant(Build.VERSION_CODES.Q),
        )
    }

    @Test
    fun `strong uses long press`() {
        assertEquals(
            HapticFeedbackConstants.LONG_PRESS,
            HapticStrength.Strong.hapticFeedbackConstant(Build.VERSION_CODES.M),
        )
    }

    @Test
    fun `unsupported primary feedback falls back to virtual key`() {
        HapticStrength.entries.filter { it != HapticStrength.Off }.forEach { strength ->
            assertEquals(HapticFeedbackConstants.VIRTUAL_KEY, strength.fallbackHapticFeedbackConstant())
        }
    }
}
