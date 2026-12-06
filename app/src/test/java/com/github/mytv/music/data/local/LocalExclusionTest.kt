package com.github.mytv.music.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalExclusionTest {
    @Test
    fun normalizeKeepsOneTrailingSlashAndTrimsSpaces() {
        assertEquals("Music/有声书/", LocalExclusion.normalize(" /Music/有声书/ "))
    }

    @Test
    fun coversOnlyTheFolderAndItsChildren() {
        val excluded = listOf(LocalExclusion.normalize("Music/有声书"))
        assertTrue(LocalExclusion.covers("Music/有声书/", excluded))
        assertTrue(LocalExclusion.covers("Music/有声书/第一章/", excluded))
        assertFalse("同名前缀不能误伤", LocalExclusion.covers("Music/有声书 2/", excluded))
        assertFalse(LocalExclusion.covers("Music/", excluded))
    }

    @Test
    fun matchingIsCaseInsensitive() {
        val excluded = listOf(LocalExclusion.normalize("Music/AudioBooks"))
        assertTrue(LocalExclusion.covers("music/audiobooks/ch1/", excluded))
    }

    @Test
    fun emptyPathOrEmptyListNeverMatches() {
        assertFalse(LocalExclusion.covers("", listOf("Music/")))
        assertFalse(LocalExclusion.covers("Music/", emptyList()))
    }

    @Test
    fun missingTrailingSlashOnRowStillMatches() {
        val excluded = listOf(LocalExclusion.normalize("用 myMusic 打开"))
        assertTrue(LocalExclusion.covers("用 myMusic 打开", excluded))
    }
}
