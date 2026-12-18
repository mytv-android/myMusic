package com.github.mytv.music.playback.karaoke

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 退出 K 歌页一律回原唱：伴唱关、原调，人声比例回到进来前。 */
class KaraokeStageTest {
    @Before
    fun start() {
        Karaoke.setStage(false)
        Karaoke.setEnabled(false)
        Karaoke.setVocalPercent(Karaoke.PRESET_GUIDE)
        Karaoke.onCurrentMedia("song-a")
    }

    @After
    fun reset() {
        Karaoke.setStage(false)
        Karaoke.setEnabled(false)
        Karaoke.setVocalPercent(Karaoke.PRESET_GUIDE)
        Karaoke.setKey(0)
        Karaoke.onCurrentMedia("")
    }

    @Test
    fun `off before stage turns off again on exit`() {
        Karaoke.enterStage(Karaoke.PRESET_ACCOMPANIMENT)
        assertTrue(Karaoke.state.value.enabled)
        assertTrue(Karaoke.armed)
        assertEquals(Karaoke.PRESET_ACCOMPANIMENT, Karaoke.state.value.vocalPercent)

        Karaoke.setStage(false)
        assertFalse(Karaoke.state.value.enabled)
        assertFalse(Karaoke.armed)
        assertEquals(Karaoke.PRESET_GUIDE, Karaoke.state.value.vocalPercent)
    }

    @Test
    fun `picking accompaniment in the panel before entering still exits to the original`() {
        // 伴唱面板里点了「伴奏」：伴唱先被打开、比例 0，再点「开始 K 歌」
        Karaoke.setEnabled(true)
        Karaoke.setVocalPercent(Karaoke.PRESET_ACCOMPANIMENT)
        Karaoke.enterStage(Karaoke.PRESET_ACCOMPANIMENT)

        Karaoke.setStage(false)
        assertFalse(Karaoke.state.value.enabled)
        assertFalse(Karaoke.armed)
    }

    @Test
    fun `guide on before stage exits to the original but keeps its percent`() {
        Karaoke.setVocalPercent(45)
        Karaoke.setEnabled(true)
        Karaoke.enterStage(Karaoke.PRESET_ACCOMPANIMENT)
        // 伴唱开着进来不改比例
        assertEquals(45, Karaoke.state.value.vocalPercent)
        Karaoke.setVocalPercent(0)

        Karaoke.setStage(false)
        assertFalse(Karaoke.state.value.enabled)
        assertEquals(45, Karaoke.state.value.vocalPercent)
    }

    @Test
    fun `key goes back to the original key`() {
        Karaoke.setKey(2)
        Karaoke.enterStage(Karaoke.PRESET_ACCOMPANIMENT)
        Karaoke.setKey(-3)

        Karaoke.setStage(false)
        assertEquals(0, Karaoke.state.value.keyShift)
    }

    @Test
    fun `song changed inside stage is not an exit`() {
        Karaoke.enterStage(Karaoke.PRESET_ACCOMPANIMENT)
        Karaoke.onCurrentMedia("song-b")
        Karaoke.setKey(4)
        // 页里换歌、重复进页不算退出，也不重记
        Karaoke.enterStage(Karaoke.PRESET_ORIGINAL)
        assertTrue(Karaoke.state.value.enabled)
        assertEquals(Karaoke.PRESET_ACCOMPANIMENT, Karaoke.state.value.vocalPercent)

        Karaoke.setStage(false)
        assertEquals(0, Karaoke.state.value.keyShift)
        assertFalse(Karaoke.state.value.enabled)
        assertEquals(Karaoke.PRESET_GUIDE, Karaoke.state.value.vocalPercent)
    }

    @Test
    fun `closing again does nothing`() {
        Karaoke.enterStage(Karaoke.PRESET_ACCOMPANIMENT)
        Karaoke.setStage(false)
        Karaoke.setVocalPercent(60)
        Karaoke.setEnabled(true)

        Karaoke.setStage(false)
        assertTrue(Karaoke.state.value.enabled)
        assertEquals(60, Karaoke.state.value.vocalPercent)
    }
}
