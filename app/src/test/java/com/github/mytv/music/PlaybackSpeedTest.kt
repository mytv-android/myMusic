package com.github.mytv.music

import com.github.mytv.music.playback.PlaybackSpeed
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackSpeedTest {
    @Test
    fun normalizeSnapsToNearestOption() {
        assertEquals(1f, PlaybackSpeed.normalize(0.9f), 0f)
        assertEquals(1.25f, PlaybackSpeed.normalize(1.2f), 0f)
        assertEquals(0.5f, PlaybackSpeed.normalize(0f), 0f)
        assertEquals(2f, PlaybackSpeed.normalize(5f), 0f)
        assertEquals(PlaybackSpeed.DEFAULT, PlaybackSpeed.normalize(Float.NaN), 0f)
    }

    @Test
    fun labelUsesShortForm() {
        assertEquals("0.5×", PlaybackSpeed.label(0.5f))
        assertEquals("0.75×", PlaybackSpeed.label(0.75f))
        assertEquals("1×", PlaybackSpeed.label(1f))
        assertEquals("1.25×", PlaybackSpeed.label(1.25f))
        assertEquals("1.5×", PlaybackSpeed.label(1.5f))
        assertEquals("2×", PlaybackSpeed.label(2f))
    }
}
