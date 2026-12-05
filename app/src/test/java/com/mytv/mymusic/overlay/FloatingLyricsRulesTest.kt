package com.mytv.mymusic.overlay

import com.mytv.mymusic.data.FloatingLyricsStyle
import com.mytv.mymusic.data.Song
import com.mytv.mymusic.widget.PlaybackSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class FloatingLyricsRulesTest {
    private fun snapshot(
        lyrics: String = "",
        lyricsReady: Boolean = true,
        positionMs: Long = 1_500,
        playing: Boolean = false,
    ) = PlaybackSnapshot(
        song = Song(id = "1", name = "Song", artist = "Artist", source = "netease"),
        index = 0,
        queueSize = 1,
        playing = playing,
        live = true,
        positionMs = positionMs,
        anchorAt = 100,
        durationMs = 10_000,
        lyrics = lyrics,
        lyricsReady = lyricsReady,
    )

    @Test
    fun currentLinePrefersItsTranslation() {
        val content = floatingLyricsContent(
            snapshot("[00:01.00]Hello\n[00:01.00]你好\n[00:03.00]Next"),
            now = 100,
        )
        assertEquals("Hello", content.primary)
        assertEquals("你好", content.secondary)
        assertTrue(content.canControl)
        assertFalse(content.playing)
    }

    @Test
    fun withoutTranslationTheNextLineIsTheSubtitle() {
        val content = floatingLyricsContent(
            snapshot("[00:01.00]Hello\n[00:03.00]Next"),
            now = 100,
        )
        assertEquals("Hello", content.primary)
        assertEquals("Next", content.secondary)
    }

    @Test
    fun noPlaybackAndNoLyricsHaveDistinctPlaceholders() {
        val empty = floatingLyricsContent(null, now = 100)
        assertEquals("myMusic 悬浮歌词", empty.primary)
        assertFalse(empty.canControl)

        val noLyrics = floatingLyricsContent(snapshot(), now = 100)
        assertEquals("Song", noLyrics.primary)
        assertEquals("暂时没有歌词", noLyrics.secondary)

        val loading = floatingLyricsContent(snapshot(lyricsReady = false, playing = true), now = 100)
        assertEquals("正在取歌词…", loading.secondary)
        assertTrue(loading.playing)
    }

    @Test
    fun televisionCannotStartDesktopLyricsEvenFromAnOldEnabledConfiguration() {
        assertFalse(floatingLyricsServiceAllowed(television = true, enabled = true, hasPermission = true))
        assertFalse(floatingLyricsServiceAllowed(television = true, enabled = false, hasPermission = true))
    }

    @Test
    fun phonesNeedBothTheSwitchAndOverlayPermission() {
        assertTrue(floatingLyricsServiceAllowed(television = false, enabled = true, hasPermission = true))
        assertFalse(floatingLyricsServiceAllowed(television = false, enabled = true, hasPermission = false))
        assertFalse(floatingLyricsServiceAllowed(television = false, enabled = false, hasPermission = true))
    }

    @Test
    fun permissionLossStopsServiceAndClearsAttachedStateAndSavedSwitch() = runTest {
        val attached = MutableStateFlow(true)
        var enabled = true
        val stopped = stopFloatingLyricsForRevokedPermission(
            hasPermission = false,
            overlayAttached = attached,
            saveEnabled = { enabled = it },
        )

        assertTrue(stopped)
        assertFalse(attached.value)
        assertFalse(enabled)
    }

    @Test
    fun draggingIsClampedToEveryVisibleEdge() {
        assertEquals(
            FloatingLyricsPosition(0, 0),
            clampFloatingLyricsPosition(-20, -30, 200, 60, 1080, 1920),
        )
        assertEquals(
            FloatingLyricsPosition(880, 1860),
            clampFloatingLyricsPosition(2000, 3000, 200, 60, 1080, 1920),
        )
        assertEquals(
            FloatingLyricsPosition(100, 200),
            clampFloatingLyricsPosition(100, 200, 200, 60, 1080, 1920),
        )
    }

    @Test
    fun anOverlayLargerThanTheScreenStillGetsAUsableOrigin() {
        assertEquals(
            FloatingLyricsPosition(0, 0),
            clampFloatingLyricsPosition(500, 500, 1200, 2000, 1080, 1920),
        )
    }

    @Test
    fun fontScaleIsClampedToTheRangeTheSettingsSliderUses() {
        assertEquals(0.7f, clampFloatingLyricsFontScale(0.1f), 0.001f)
        assertEquals(1f, clampFloatingLyricsFontScale(1f), 0.001f)
        assertEquals(1.8f, clampFloatingLyricsFontScale(9f), 0.001f)
        // 夹紧后的值落在滑块范围里：设置页显示的字号和悬浮窗画出来的字号永远一致
        assertTrue(clampFloatingLyricsFontScale(1.35f) in FLOATING_LYRICS_FONT_SCALE_RANGE)
    }

    @Test
    fun coverSeedIsOnlyUsedWhenItBelongsToTheCurrentCover() {
        assertEquals(0x112233, floatingLyricsCoverSeed(true, 0x112233, "cover-a", "cover-a"))
        assertNull(floatingLyricsCoverSeed(false, 0x112233, "cover-a", "cover-a"))
        assertNull(floatingLyricsCoverSeed(true, 0, "cover-a", "cover-a"))
        assertNull(floatingLyricsCoverSeed(true, 0x112233, "", ""))
        assertNull(floatingLyricsCoverSeed(true, 0x112233, "cover-a", "cover-b"))
    }

    @Test
    fun coverTextColorLiftsDarkSeedsToReadableLuminance() {
        assertEquals(0xFFFFFFFF.toInt(), floatingLyricsCoverTextColor(0xFFFFFFFF.toInt()))
        assertEquals(0xFF, floatingLyricsCoverTextColor(0x3300FF00) ushr 24)
        assertTrue(relativeLuminance(floatingLyricsCoverTextColor(0x000000)) >= 0.34)
        assertTrue(relativeLuminance(floatingLyricsCoverTextColor(0xFF000080.toInt())) >= 0.34)
    }

    @Test
    fun followCoverColorDefaultsOffAndSurvivesSerialization() {
        assertFalse(FloatingLyricsStyle().followCoverColor)
        val style = FloatingLyricsStyle(textColor = 0xFF123456.toInt(), followCoverColor = true)
        assertEquals(style, Json.decodeFromString<FloatingLyricsStyle>(Json.encodeToString(style)))
    }

    private fun relativeLuminance(argb: Int): Double {
        fun channel(shift: Int): Double {
            val value = ((argb shr shift) and 0xFF) / 255.0
            return if (value <= 0.04045) value / 12.92 else ((value + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
    }

    @Test
    fun bothLinesScaleTogetherAndKeepTheirRatio() {
        assertEquals(20f, floatingLyricsPrimaryTextSize(1f), 0.001f)
        assertEquals(13f, floatingLyricsSecondaryTextSize(1f), 0.001f)
        assertEquals(28f, floatingLyricsPrimaryTextSize(1.4f), 0.001f)
        assertEquals(18.2f, floatingLyricsSecondaryTextSize(1.4f), 0.001f)
    }
}
