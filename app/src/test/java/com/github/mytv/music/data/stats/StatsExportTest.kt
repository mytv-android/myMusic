package com.github.mytv.music.data.stats

import com.github.mytv.music.data.PlayEventEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

class StatsExportTest {
    private val zone = ZoneOffset.UTC

    private fun event(
        id: String = "e1",
        startedAt: Long = Instant.parse("2026-12-09T10:00:00Z").toEpochMilli(),
        title: String = "Song, \"One\"",
        durationMs: Long = 200_000,
        playedMs: Long = 120_000,
        completed: Boolean = false,
    ) = PlayEventEntity(
        id = id,
        trackKey = "netease:1",
        source = "netease",
        title = title,
        artist = "Artist",
        album = "Album",
        albumId = "album-1",
        cover = "",
        durationMs = durationMs,
        startedAt = startedAt,
        day = "2026-12-09",
        hour = 10,
        playedMs = playedMs,
        completed = completed,
    )

    private fun data(totalMs: Long = 300_000) = StatsData(
        period = StatsPeriod.Year,
        range = StatsRange(
            from = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli(),
            to = Instant.parse("2027-01-01T00:00:00Z").toEpochMilli(),
            label = "2026 年",
            start = LocalDate.of(2026, 1, 1),
            end = LocalDate.of(2026, 12, 9),
        ),
        totalMs = totalMs,
        plays = 3,
        songs = 2,
        artists = 1,
        activeDays = 1,
        days = listOf(StatsDay(LocalDate.of(2026, 12, 9), totalMs, 3)),
        hours = List(24) { if (it == 10) totalMs else 0L },
        tracks = listOf(
            StatsTrack("netease:1", "netease", "Song, \"One\"", "Artist", "Album", "", "", 200_000, 2),
            StatsTrack("netease:2", "netease", "Song Two", "Artist", "Album", "", "", 100_000, 1),
        ),
        topArtists = listOf(StatsArtist("Artist", totalMs, 3)),
        sources = listOf(StatsSource("netease", totalMs, 3)),
    )

    @Test
    fun jsonContainsSummaryAndRawPlays() {
        val json = StatsExport.buildJson(data(), listOf(event()), zone)
        assertTrue(json.contains("\"schema\": 1"))
        assertTrue(json.contains("\"total_ms\": 300000"))
        assertTrue(json.contains("\"plays\": ["))
        assertTrue(json.contains("\"counted\": true"))
        assertTrue(json.contains("\"hourly\": ["))
        assertTrue(json.contains("\"top_songs\": ["))
        // 每首歌只存一份快照，播放记录里不放 payload
        assertFalse(json.contains("\"payload\""))
    }

    @Test
    fun countedUsesFiveSecondsAndHalfDurationThreshold() {
        val json = StatsExport.buildJson(
            data(),
            listOf(
                event(id = "ok", playedMs = 30_000),
                event(id = "short", playedMs = 4_999),
                event(id = "live", playedMs = 29_000, durationMs = 0),
                event(id = "live-ok", playedMs = 30_000, durationMs = 0),
            ),
            zone,
        )
        val flags = Json.parseToJsonElement(json).jsonObject["plays"]!!.jsonArray
            .map { it.jsonObject["counted"]!!.jsonPrimitive.boolean }
        // 普通歌按 30 秒门槛；直播按 30 秒，29 秒不算、30 秒算
        assertEquals(listOf(true, false, false, true), flags)
    }

    @Test
    fun csvHasBomHeaderAndEscapedFields() {
        val csv = StatsExport.buildCsv(listOf(event()), zone)
        assertEquals('﻿', csv.first())
        assertTrue(csv.drop(1).startsWith("started_at,day,hour,track_key,source,title,artist,album,duration_ms,played_ms,completed,counted"))
        assertTrue(csv.contains("\"Song, \"\"One\"\"\""))
        assertTrue(csv.trimEnd().endsWith(",120000,false,true"))
        assertEquals(2, csv.lines().count { it.isNotBlank() })
    }

    @Test
    fun durationFormatsInChinese() {
        assertEquals("0 分钟", formatListenDuration(0))
        assertEquals("不到 1 分钟", formatListenDuration(59_000))
        assertEquals("12 分钟", formatListenDuration(12 * 60_000L))
        assertEquals("2 小时", formatListenDuration(2 * 3_600_000L))
        assertEquals("2 小时 5 分", formatListenDuration(2 * 3_600_000L + 5 * 60_000L))
    }

    @Test
    fun periodRangesStartOnMondayAndLocalMidnight() {
        val today = LocalDate.of(2026, 12, 9) // 周三
        val week = StatsPeriod.Week.range(zone, today)
        assertEquals(LocalDate.of(2026, 12, 7), week.start)
        assertEquals(Instant.parse("2026-12-07T00:00:00Z").toEpochMilli(), week.from)
        assertEquals(Instant.parse("2026-12-14T00:00:00Z").toEpochMilli(), week.to)
    }
}
