package com.github.mytv.music.ui.player.stage

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpectrumLayerTest {
    @Test
    fun resamplingKeepsIdentityAndEndpoints() {
        val source = FloatArray(48) { it / 47f }
        val identity = FloatArray(48)
        resampleSpectrum(source, identity, live = true)
        assertArrayEquals(source, identity, 0f)

        val denser = FloatArray(96)
        resampleSpectrum(source, denser, live = true)
        assertEquals(0f, denser.first(), 0f)
        assertEquals(1f, denser.last(), 0f)
        for (i in 1 until denser.size) assertTrue(denser[i] >= denser[i - 1])
    }

    @Test
    fun resamplingInterpolatesBetweenBands() {
        val target = FloatArray(5)
        resampleSpectrum(floatArrayOf(0f, 1f), target, live = true)
        assertArrayEquals(floatArrayOf(0f, 0.25f, 0.5f, 0.75f, 1f), target, 1e-6f)
    }

    @Test
    fun resamplingClampsAndSilencesMissingSignal() {
        val target = FloatArray(4) { 1f }
        resampleSpectrum(floatArrayOf(-1f, 2f), target, live = true)
        assertEquals(0f, target.first(), 0f)
        assertEquals(1f, target.last(), 0f)
        resampleSpectrum(floatArrayOf(1f), target, live = false)
        assertArrayEquals(FloatArray(4), target, 0f)
        resampleSpectrum(FloatArray(0), target, live = true)
        assertArrayEquals(FloatArray(4), target, 0f)
    }

    @Test
    fun stageHeightLeavesCompactLandscapeMoreRoomForLyrics() {
        assertEquals(84.dp, spectrumStageHeight(360, tv = false))
        assertEquals(112.dp, spectrumStageHeight(500, tv = false))
        assertEquals(132.dp, spectrumStageHeight(800, tv = false))
        assertEquals(148.dp, spectrumStageHeight(800, tv = true))
    }
}
