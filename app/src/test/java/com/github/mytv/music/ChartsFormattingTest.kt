package com.github.mytv.music

import com.github.mytv.music.ui.charts.formatPlayCount
import org.junit.Assert.assertEquals
import org.junit.Test

class ChartsFormattingTest {
    @Test
    fun playCountFormatsWanAndYiRanges() {
        assertEquals("9999", formatPlayCount(9_999L))
        assertEquals("1 万", formatPlayCount(10_000L))
        assertEquals("12 万", formatPlayCount(123_456L))
        assertEquals("9999 万", formatPlayCount(99_999_999L))
        assertEquals("1 亿", formatPlayCount(100_000_000L))
        assertEquals("1.2 亿", formatPlayCount(123_000_000L))
    }

    @Test
    fun playCountOmitsNonPositiveCounts() {
        assertEquals("", formatPlayCount(0L))
        assertEquals("", formatPlayCount(-1L))
    }
}
