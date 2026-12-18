package com.github.mytv.music.playback

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomixAnalysisScheduleTest {
    @Test
    fun `long track waits until the ninety second window`() {
        assertFalse(shouldAnalyzeForAutomix(positionMs = 0L, durationMs = 300_000L))
        assertFalse(shouldAnalyzeForAutomix(positionMs = 209_999L, durationMs = 300_000L))
        assertTrue(shouldAnalyzeForAutomix(positionMs = 210_000L, durationMs = 300_000L))
        assertTrue(shouldAnalyzeForAutomix(positionMs = 299_000L, durationMs = 300_000L))
    }

    @Test
    fun `short track starts immediately`() {
        assertTrue(shouldAnalyzeForAutomix(positionMs = 0L, durationMs = 60_000L))
        assertTrue(shouldAnalyzeForAutomix(positionMs = 0L, durationMs = AUTOMIX_ANALYSIS_REMAINING_MS))
    }

    @Test
    fun `unknown ended or invalid positions do not schedule analysis`() {
        assertFalse(shouldAnalyzeForAutomix(positionMs = 0L, durationMs = -1L))
        assertFalse(shouldAnalyzeForAutomix(positionMs = 60_000L, durationMs = 60_000L))
        assertFalse(shouldAnalyzeForAutomix(positionMs = 61_000L, durationMs = 60_000L))
        assertFalse(shouldAnalyzeForAutomix(positionMs = -1L, durationMs = 60_000L))
    }
}
