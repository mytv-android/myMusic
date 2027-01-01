package com.github.mytv.music.overlay

import android.view.WindowManager.LayoutParams
import com.github.mytv.music.data.FloatingLyricsAlignment
import com.github.mytv.music.data.FloatingLyricsStyle
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.migrateFloatingLyricsStyle
import com.github.mytv.music.ui.LyricLine
import com.github.mytv.music.ui.LyricWord
import com.github.mytv.music.widget.PlaybackSnapshot
import com.github.mytv.music.widget.WidgetLyrics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class FloatingLyricsRulesTest {
    @Test
    fun lockingMakesTheWindowUntouchableAndKeepsOpacityWithinSystemLimit() {
        assertTrue(floatingLyricsWindowFlags(locked = true) and LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        assertFalse(floatingLyricsWindowFlags(locked = false) and LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        assertEquals(0.8f, floatingLyricsWindowAlpha(locked = true, maximumObscuringOpacity = 0.8f))
        assertEquals(1f, floatingLyricsWindowAlpha(locked = false, maximumObscuringOpacity = 0.8f))
        assertEquals(1f, floatingLyricsWindowAlpha(locked = true, maximumObscuringOpacity = null))
    }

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
    fun lyricPositionAndNextChangeFollowPlaybackSpeed() {
        val current = snapshot("[00:01.00]Hello\n[00:03.00]Next", playing = true)
        for ((speed, delay) in listOf(0.5f to 3000L, 1f to 1500L, 1.5f to 1000L, 2f to 750L)) {
            val atSpeed = current.copy(speed = speed)
            val next = atSpeed.anchorAt + delay
            assertEquals(next, WidgetLyrics.nextChangeAt(atSpeed, atSpeed.anchorAt))
            assertEquals("Hello", floatingLyricsContent(atSpeed, next - 1).primary)
            assertEquals("Next", floatingLyricsContent(atSpeed, next).primary)
        }
        val paused = current.copy(playing = false, speed = 2f)
        assertEquals(1500L, paused.positionAt(2000L))
        assertNull(WidgetLyrics.nextChangeAt(paused, 2000L))
    }

    @Test
    fun currentLinePrefersItsTranslation() {
        val content = floatingLyricsContent(
            snapshot("[00:01.00]Hello\n[00:01.00]你好\n[00:03.00]Next"),
            now = 100,
        )
        assertEquals("Hello", content.primary)
        assertEquals(listOf("你好"), content.sublines)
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
        assertEquals(listOf("Next"), content.sublines)
    }

    @Test
    fun doubleSublinesUseTheParsedTranslationAndRomanizationBeforeTheNextLyric() {
        val lyrics = "[00:01.00]原文\n[00:01.00]romanization\n[00:01.00]译文\n[00:03.00]下一句"
        val current = snapshot(lyrics)
        assertEquals(listOf("译文"), floatingLyricsContent(current, now = 100).sublines)
        // 直接构造的样式不会经过旧设置迁移，需要显式打开罗马音。
        assertEquals(
            listOf("译文", "romanization"),
            floatingLyricsContent(
                current,
                now = 100,
                FloatingLyricsStyle(twoSublines = true, showRomanization = true),
            ).sublines,
        )
        assertEquals(
            listOf("译文", "下一句"),
            floatingLyricsSublines("译文", " 译文 ", "下一句", showRomanization = true, twoLines = true),
        )
        assertEquals(listOf("下一句"), floatingLyricsSublines("", "", "下一句", twoLines = true))
        assertEquals(listOf("Artist"), floatingLyricsContent(snapshot(lyrics, positionMs = 4_000), now = 100).sublines)
    }

    @Test
    fun sublineSwitchesChooseWhichLayersAppear() {
        // 关掉翻译后，下一句接替成为唯一副行；单条上限仍由 twoSublines 控制。
        assertEquals(
            listOf("下一句"),
            floatingLyricsSublines("译文", "romanization", "下一句", showTranslation = false),
        )
        assertEquals(
            listOf("译文", "下一句"),
            floatingLyricsSublines(
                "译文",
                "romanization",
                "下一句",
                showTranslation = true,
                showRomanization = false,
                showNextLine = true,
                twoLines = true,
            ),
        )
        // 三个开关全关时不再自动补下一句，调用方回退歌手名。
        assertEquals(
            emptyList<String>(),
            floatingLyricsSublines(
                "译文",
                "romanization",
                "下一句",
                showTranslation = false,
                showRomanization = false,
                showNextLine = false,
            ),
        )
    }

    @Test
    fun preservesRealWordTimesAndOnlyClampsTheInvalidRange() {
        val line = LyricLine(1_000, "爱听歌", listOf(
            LyricWord(1_100, 1_300, " 爱"),
            LyricWord(1_400, 1_400, "听"),
            LyricWord(1_500, 1_750, "歌 "),
        ))
        val words = floatingLyricWords(line, endMs = 2_000)
        assertEquals(listOf(
            FloatingLyricWord(0, 1, 1_100, 1_300),
            FloatingLyricWord(1, 2, 1_400, 1_401),
            FloatingLyricWord(2, 3, 1_500, 1_750),
        ), words)
        assertEquals(0.5f, words.first().progress(1_200), 0.001f)
    }

    @Test
    fun missingOrMismatchedWordTimesSweepWithinTheCurrentLyric() {
        val playing = snapshot("[00:01.00]爱😀听歌\n[00:03.00]下一句", playing = true)
        val style = FloatingLyricsStyle(karaoke = true)
        val content = floatingLyricsContent(playing, now = 100, style)
        assertEquals(3_000L, content.nextStartMs)
        assertEquals(1_000L, content.words.first().startMs)
        assertTrue(content.words.last().endMs <= 3_000)
        assertEquals(listOf("爱", "😀", "听", "歌"), content.words.map { content.primary.substring(it.start, it.end) })
        val mismatched = LyricLine(1_000, content.primary, listOf(LyricWord(1_000, 1_200, "旧文")))
        assertEquals(content.words, floatingLyricWords(mismatched, endMs = 3_000))
        assertEquals(32L, floatingLyricsRefreshDelay(content, playing, now = 100))
        assertEquals(500L, floatingLyricsRefreshDelay(content, playing.copy(playing = false), now = 100))
    }

    @Test
    fun olderStyleJsonKeepsItsColorsAndFontAndUsesOriginalDefaults() {
        val style = Json.decodeFromString<FloatingLyricsStyle>(
            """{"textColor":-16777216,"secondaryColor":-65536,"fontScale":1.4}""",
        )
        assertEquals(FloatingLyricsStyle(textColor = -16777216, secondaryColor = -65536, fontScale = 1.4f), style)
        assertEquals(90, style.widthPercent)
        assertEquals(FloatingLyricsAlignment.Center, style.alignment)
        assertEquals(100, style.textAlpha)
        assertFalse(style.twoSublines)
        assertTrue(style.showTranslation)
        assertFalse(style.showRomanization)
        assertTrue(style.showNextLine)
        assertFalse(style.sublineSwitches)
        assertFalse(style.karaoke)
        assertFalse(style.animateLines)
        // 背景是新开关，旧样式默认保持原来的透明悬浮条。
        assertFalse(style.background)
        // 旧样式缺少 primaryMaxLines 时保持原来的两行上限，不会突然把长句截成一行。
        assertEquals(2, style.primaryMaxLines)
        assertEquals(1, clampFloatingLyricsPrimaryMaxLines(0))
        assertEquals(2, clampFloatingLyricsPrimaryMaxLines(3))
    }

    @Test
    fun oldSublineModesMigrateToIndependentSwitches() {
        // 旧单条模式：翻译优先，翻译为空时下一句接替；迁移后保持同样的候选和单条上限。
        val single = migrateFloatingLyricsStyle(FloatingLyricsStyle(twoSublines = false))
        assertTrue(single.sublineSwitches)
        assertTrue(single.showTranslation)
        assertFalse(single.showRomanization)
        assertTrue(single.showNextLine)
        assertFalse(single.twoSublines)

        // 旧双条模式：原本就包含音译，迁移后也打开罗马音。
        val double = migrateFloatingLyricsStyle(FloatingLyricsStyle(twoSublines = true))
        assertTrue(double.showRomanization)
        assertTrue(double.twoSublines)

        // 已迁移过的样式不再改写用户后来关掉的开关。
        val customized = FloatingLyricsStyle(
            showTranslation = false,
            showRomanization = false,
            showNextLine = true,
            sublineSwitches = true,
        )
        assertEquals(customized, migrateFloatingLyricsStyle(customized))
    }

    @Test
    fun widthKeepsRoomForControlsAndOpacityMultipliesExistingAlpha() {
        assertEquals(900, floatingLyricsWidth(1_000, 90, 110))
        assertEquals(110, floatingLyricsWidth(180, 20, 110))
        assertEquals(950, floatingLyricsWidth(1_000, 120, 110))
        assertEquals(0x40123456, floatingLyricsTextColor(0x80123456.toInt(), 50))
        assertEquals(0x0C123456, floatingLyricsTextColor(0x80123456.toInt(), 0))
    }

    @Test
    fun noPlaybackAndNoLyricsHaveDistinctPlaceholders() {
        val empty = floatingLyricsContent(null, now = 100)
        assertEquals("myMusic 悬浮歌词", empty.primary)
        assertFalse(empty.canControl)

        val noLyrics = floatingLyricsContent(snapshot(), now = 100)
        assertEquals("Song", noLyrics.primary)
        assertEquals(listOf("暂时没有歌词"), noLyrics.sublines)

        val loading = floatingLyricsContent(snapshot(lyricsReady = false, playing = true), now = 100)
        assertEquals(listOf("正在取歌词…"), loading.sublines)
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
