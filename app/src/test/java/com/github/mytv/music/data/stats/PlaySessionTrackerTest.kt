package com.github.mytv.music.data.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset

class PlaySessionTrackerTest {
    private val zone = ZoneOffset.UTC
    private val startWall = Instant.parse("2026-12-09T10:00:00Z").toEpochMilli()

    private fun track(key: String = "song", durationMs: Long = 200_000) = PlayTrackInfo(
        key = key,
        source = "netease",
        title = "Test Song",
        artist = "Artist",
        album = "Album",
        albumId = "album",
        cover = "",
        durationMs = durationMs,
        payload = "{}",
    )

    private fun tracker() = PlaySessionTracker(zone = zone, idFactory = { "session-1" })

    @Test
    fun accumulatesOnlyPlayingProgress() {
        val tracker = tracker()
        val song = track()
        tracker.onFrame(song, playing = true, positionMs = 0, durationMs = 200_000, elapsedRealtime = 0, wallClock = startWall, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 100, durationMs = 200_000, elapsedRealtime = 100, wallClock = startWall + 100, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 200, durationMs = 200_000, elapsedRealtime = 200, wallClock = startWall + 200, ended = false)
        // 暂停期间进度从 200 跳到 5000：不算进收听时长
        tracker.onFrame(song, playing = false, positionMs = 5_000, durationMs = 200_000, elapsedRealtime = 300, wallClock = startWall + 300, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 5_100, durationMs = 200_000, elapsedRealtime = 400, wallClock = startWall + 400, ended = false)

        assertEquals(300L, tracker.currentPlayedMs)
        val snapshot = tracker.snapshot()!!
        assertEquals("session-1", snapshot.id)
        assertEquals(300L, snapshot.playedMs)
        assertEquals("2026-12-09", snapshot.day)
        assertEquals(10, snapshot.hour)
    }

    @Test
    fun capsEachFrameDeltaSoSeekingDoesNotCount() {
        val tracker = tracker()
        val song = track()
        tracker.onFrame(song, playing = true, positionMs = 0, durationMs = 600_000, elapsedRealtime = 0, wallClock = startWall, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 400, durationMs = 600_000, elapsedRealtime = 100, wallClock = startWall + 100, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 800, durationMs = 600_000, elapsedRealtime = 200, wallClock = startWall + 200, ended = false)
        // 拖到 60 秒：这一帧不算，但锚点跟过去
        tracker.onFrame(song, playing = true, positionMs = 60_000, durationMs = 600_000, elapsedRealtime = 300, wallClock = startWall + 300, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 60_400, durationMs = 600_000, elapsedRealtime = 400, wallClock = startWall + 400, ended = false)

        // 正常帧各 400ms，拖动那一帧不计
        assertEquals(1_200L, tracker.currentPlayedMs)
    }

    @Test
    fun longPauseEndsTheSessionWithoutCompletion() {
        val tracker = tracker()
        val song = track()
        tracker.onFrame(song, playing = true, positionMs = 0, durationMs = 200_000, elapsedRealtime = 0, wallClock = startWall, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 300, durationMs = 200_000, elapsedRealtime = 100, wallClock = startWall + 100, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 600, durationMs = 200_000, elapsedRealtime = 200, wallClock = startWall + 200, ended = false)
        tracker.onFrame(song, playing = false, positionMs = 600, durationMs = 200_000, elapsedRealtime = 300, wallClock = startWall + 300, ended = false)

        val finished = tracker.onFrame(
            song,
            playing = false,
            positionMs = 600,
            durationMs = 200_000,
            elapsedRealtime = 300 + 5 * 60_000,
            wallClock = startWall + 400,
            ended = false,
        ).finished
        assertNotNull(finished)
        assertEquals(600L, finished!!.playedMs)
        assertFalse(finished.completed)
        assertFalse(tracker.hasSession)
    }

    @Test
    fun repeatAtTheEndOfTheTrackCompletesIt() {
        val tracker = tracker()
        val song = track(durationMs = 200_000)
        tracker.onFrame(song, playing = true, positionMs = 0, durationMs = 200_000, elapsedRealtime = 0, wallClock = startWall, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 199_000, durationMs = 200_000, elapsedRealtime = 100, wallClock = startWall + 100, ended = false)
        val result = tracker.onFrame(song, playing = true, positionMs = 0, durationMs = 200_000, elapsedRealtime = 200, wallClock = startWall + 200, ended = false)

        assertNotNull(result.finished)
        assertTrue(result.finished!!.completed)
        assertNotNull(result.started)
        assertEquals(0L, result.started!!.playedMs)
    }

    @Test
    fun trackTransitionFinishesCurrentSession() {
        val tracker = tracker()
        val song = track()
        tracker.onFrame(song, playing = true, positionMs = 0, durationMs = 200_000, elapsedRealtime = 0, wallClock = startWall, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 500, durationMs = 200_000, elapsedRealtime = 100, wallClock = startWall + 100, ended = false)
        tracker.onFrame(song, playing = true, positionMs = 1_000, durationMs = 200_000, elapsedRealtime = 200, wallClock = startWall + 200, ended = false)

        val finished = tracker.onTrackTransition("next", completed = true)
        assertNotNull(finished)
        assertTrue(finished!!.completed)
        assertEquals(1_000L, finished.playedMs)
        assertFalse(tracker.hasSession)
    }

    @Test
    fun pauseTimeoutDoesNotFinishBeforeDeadline() {
        val tracker = tracker()
        val song = track()
        tracker.onFrame(song, playing = true, positionMs = 0, durationMs = 200_000, elapsedRealtime = 0, wallClock = startWall, ended = false)
        tracker.onFrame(song, playing = false, positionMs = 0, durationMs = 200_000, elapsedRealtime = 100, wallClock = startWall + 100, ended = false)
        val result = tracker.onFrame(
            song,
            playing = false,
            positionMs = 0,
            durationMs = 200_000,
            elapsedRealtime = 100 + 60_000,
            wallClock = startWall + 200,
            ended = false,
        )
        assertNull(result.finished)
        assertTrue(tracker.hasSession)
    }

    @Test
    fun endedFrameFinishesAsCompleted() {
        val tracker = tracker()
        val song = track()
        tracker.onFrame(song, playing = true, positionMs = 0, durationMs = 200_000, elapsedRealtime = 0, wallClock = startWall, ended = false)
        val finished = tracker.onFrame(song, playing = false, positionMs = 200_000, durationMs = 200_000, elapsedRealtime = 100, wallClock = startWall + 100, ended = true).finished
        assertNotNull(finished)
        assertTrue(finished!!.completed)
    }
}
