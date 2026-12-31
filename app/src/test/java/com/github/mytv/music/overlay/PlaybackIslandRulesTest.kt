package com.github.mytv.music.overlay

import com.github.mytv.music.data.PlaybackIslandMode
import com.github.mytv.music.data.Song
import com.github.mytv.music.widget.PlaybackSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackIslandRulesTest {
    private fun snapshot(
        playing: Boolean = false,
        positionMs: Long = 1_500L,
        durationMs: Long = 10_000L,
    ) = PlaybackSnapshot(
        song = Song(id = "1", name = "Song", artist = "Artist", cover = "cover", source = "netease"),
        index = 0,
        queueSize = 3,
        playing = playing,
        live = true,
        positionMs = positionMs,
        anchorAt = 100L,
        durationMs = durationMs,
        hasPrevious = true,
        hasNext = true,
    )

    @Test
    fun automaticModeOnlyRequestsFallbackWithoutNativeSupport() {
        assertFalse(floatingIslandRequested(PlaybackIslandMode.Auto, nativeSupported = true, television = false))
        assertTrue(floatingIslandRequested(PlaybackIslandMode.Auto, nativeSupported = false, television = false))
        assertTrue(floatingIslandRequested(PlaybackIslandMode.AlwaysFloating, nativeSupported = true, television = false))
        assertFalse(floatingIslandRequested(PlaybackIslandMode.Off, nativeSupported = false, television = false))
    }

    @Test
    fun televisionAndMissingPermissionNeverShowAnOverlay() {
        assertFalse(floatingIslandRequested(PlaybackIslandMode.AlwaysFloating, nativeSupported = false, television = true))
        assertFalse(
            floatingIslandAllowed(
                PlaybackIslandMode.Auto,
                nativeSupported = false,
                television = false,
                hasPermission = false,
            ),
        )
        assertTrue(
            floatingIslandAllowed(
                PlaybackIslandMode.Auto,
                nativeSupported = false,
                television = false,
                hasPermission = true,
            ),
        )
    }

    @Test
    fun xiaomiNeedsBothHyperOs3AndTheIslandFeature() {
        assertTrue(xiaomiNativeIslandSupported(3, islandFeature = true))
        assertFalse(xiaomiNativeIslandSupported(2, islandFeature = true))
        assertFalse(xiaomiNativeIslandSupported(3, islandFeature = false))
        assertFalse(xiaomiNativeIslandSupported(0, islandFeature = false))
    }

    @Test
    fun honorUsesTheOfficialMagicOs8VersionBoundary() {
        assertFalse(honorNativeIslandSupported(0))
        assertFalse(honorNativeIslandSupported(37))
        assertTrue(honorNativeIslandSupported(38))
        assertTrue(honorNativeIslandSupported(42))
    }

    @Test
    fun contentUsesTheCurrentSongAndQueueControls() {
        val content = playbackIslandContent(snapshot(playing = true))
        assertEquals("netease:1", content.songKey)
        assertEquals("Song", content.title)
        assertEquals("Artist", content.artist)
        assertEquals("cover", content.cover)
        assertTrue(content.playing)
        assertTrue(content.hasPrevious)
        assertTrue(content.hasNext)
    }

    @Test
    fun progressUsesThePlaybackAnchorAndClampsAtTheEnd() {
        assertEquals(150, playbackIslandProgress(snapshot(), now = 900L))
        assertEquals(250, playbackIslandProgress(snapshot(playing = true), now = 1_100L))
        assertEquals(1000, playbackIslandProgress(snapshot(playing = true), now = 99_000L))
    }

    @Test
    fun liveOrUnknownDurationHasNoFakeProgress() {
        assertNull(playbackIslandProgress(snapshot(durationMs = 0L), now = 1_000L))
    }

    @Test
    fun widthLeavesPhoneMarginsAndCapsTabletWidth() {
        assertEquals(984, playbackIslandWidth(screenWidth = 1080, density = 3f))
        assertEquals(1200, playbackIslandWidth(screenWidth = 2400, density = 3f))
        assertEquals(48, playbackIslandWidth(screenWidth = 80, density = 1f))
        assertEquals(0, playbackIslandWidth(screenWidth = 20, density = 1f))
    }

    @Test
    fun topMarginLeavesSixDpBelowTheStatusBar() {
        assertEquals(107, playbackIslandTop(statusBarHeight = 91, density = 2.75f))
        assertEquals(30, playbackIslandTop(statusBarHeight = 24, density = 1f))
        assertEquals(6, playbackIslandTop(statusBarHeight = 0, density = 1f))
    }
}
