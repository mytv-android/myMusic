package com.github.mytv.music.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class BackGestureProgressTest {
    @Test
    fun normalProgressPassesThrough() {
        assertEquals(0f, backGestureProgress(0f))
        assertEquals(0.42f, backGestureProgress(0.42f))
        assertEquals(1f, backGestureProgress(1f))
    }

    @Test
    fun nonFiniteAndOutOfRangeAreClamped() {
        assertEquals(0f, backGestureProgress(Float.NaN))
        assertEquals(0f, backGestureProgress(Float.NEGATIVE_INFINITY))
        assertEquals(0f, backGestureProgress(Float.POSITIVE_INFINITY))
        assertEquals(0f, backGestureProgress(-0.3f))
        assertEquals(1f, backGestureProgress(1.5f))
    }
}
