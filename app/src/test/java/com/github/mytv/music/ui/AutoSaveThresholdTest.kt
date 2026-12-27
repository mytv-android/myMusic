package com.github.mytv.music.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoSaveThresholdTest {
    @Test
    fun thresholdIsTwentySecondsOrHalfOfShortSongs() {
        assertEquals(20_000L, autoSaveThresholdMs(0))
        assertEquals(20_000L, autoSaveThresholdMs(240_000))
        assertEquals(15_000L, autoSaveThresholdMs(30_000))
        assertEquals(20_000L, autoSaveThresholdMs(40_000))
        assertEquals(10_000L, autoSaveThresholdMs(20_000))
    }
}
