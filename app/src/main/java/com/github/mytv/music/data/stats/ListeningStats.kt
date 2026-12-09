package com.github.mytv.music.data.stats

import com.github.mytv.music.data.PlayStatsDao
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

enum class StatsPeriod(val label: String) {
    Today("今天"),
    Week("本周"),
    Month("本月"),
    Year("今年"),
    All("全部"),
}

data class StatsRange(
    val from: Long,
    val to: Long,
    val label: String,
    val start: LocalDate?,
    val end: LocalDate,
)

data class StatsDay(val date: LocalDate, val playedMs: Long, val plays: Long)

data class StatsTrack(
    val key: String,
    val source: String,
    val title: String,
    val artist: String,
    val album: String,
    val cover: String,
    val payload: String,
    val playedMs: Long,
    val plays: Long,
)

data class StatsArtist(val name: String, val playedMs: Long, val plays: Long)

data class StatsAlbum(val artist: String, val album: String, val playedMs: Long, val plays: Long)

data class StatsSource(val source: String, val playedMs: Long, val plays: Long)

data class StatsNight(val title: String, val artist: String, val time: String, val dateLabel: String)

data class StatsData(
    val period: StatsPeriod,
    val range: StatsRange,
    val totalMs: Long = 0,
    val plays: Long = 0,
    val songs: Long = 0,
    val artists: Long = 0,
    val activeDays: Long = 0,
    val days: List<StatsDay> = emptyList(),
    /** 0..23 点各听多久，按时间顺序。 */
    val hours: List<Long> = List(24) { 0L },
    /** 周一到周日各听多久。 */
    val weekdays: List<Long> = List(7) { 0L },
    val tracks: List<StatsTrack> = emptyList(),
    val topArtists: List<StatsArtist> = emptyList(),
    val albums: List<StatsAlbum> = emptyList(),
    val sources: List<StatsSource> = emptyList(),
    val longestStreakDays: Int = 0,
    val firstTimeTracks: Long = 0,
    val latestNight: StatsNight? = null,
) {
    val hasData: Boolean get() = totalMs > 0

    fun tracksBy(sort: TrackSort): List<StatsTrack> =
        tracks.sortedWith(if (sort == TrackSort.Time) compareByDescending { it.playedMs } else compareByDescending { it.plays })
}

enum class TrackSort { Time, Plays }

data class StatsBrief(val todayMs: Long = 0, val weekMs: Long = 0)

data class ListeningStatsUi(
    val period: StatsPeriod = StatsPeriod.Week,
    val loading: Boolean = true,
    val data: StatsData? = null,
    val error: String = "",
)

fun StatsPeriod.range(zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): StatsRange {
    val start = when (this) {
        StatsPeriod.Today -> today
        StatsPeriod.Week -> today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        StatsPeriod.Month -> today.withDayOfMonth(1)
        StatsPeriod.Year -> today.withDayOfYear(1)
        StatsPeriod.All -> null
    }
    val endExclusive = when (this) {
        StatsPeriod.Today -> today.plusDays(1)
        StatsPeriod.Week -> start!!.plusWeeks(1)
        StatsPeriod.Month -> start!!.plusMonths(1)
        StatsPeriod.Year -> start!!.plusYears(1)
        StatsPeriod.All -> today.plusDays(1)
    }
    val from = start?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: 0L
    val to = endExclusive.atStartOfDay(zone).toInstant().toEpochMilli()
    val label = when (this) {
        StatsPeriod.Today -> "今天"
        StatsPeriod.Week -> "本周"
        StatsPeriod.Month -> "本月"
        StatsPeriod.Year -> "${today.year} 年"
        StatsPeriod.All -> "全部"
    }
    return StatsRange(from = from, to = to, label = label, start = start, end = today)
}

object ListeningStatsRepository {
    suspend fun load(
        dao: PlayStatsDao,
        period: StatsPeriod,
        zone: ZoneId = ZoneId.systemDefault(),
        today: LocalDate = LocalDate.now(zone),
    ): StatsData {
        val range = period.range(zone, today)
        val summary = dao.summary(range.from, range.to)
        if (summary.totalMs <= 0) return StatsData(period = period, range = range)
        val days = dao.dayAgg(range.from, range.to).map {
            StatsDay(LocalDate.parse(it.day), it.ms, it.plays)
        }
        val hours = LongArray(24)
        dao.hourAgg(range.from, range.to).forEach { if (it.hour in 0..23) hours[it.hour] = it.ms }
        val weekdays = LongArray(7)
        days.forEach { day -> weekdays[day.date.dayOfWeek.value - 1] += day.playedMs }
        val tracks = dao.trackAgg(range.from, range.to).map {
            StatsTrack(
                key = it.trackKey,
                source = it.source,
                title = it.title.ifBlank { "未命名歌曲" },
                artist = it.artist,
                album = it.album,
                cover = it.cover,
                payload = it.payload.orEmpty(),
                playedMs = it.ms,
                plays = it.plays,
            )
        }
        val firstTime = if (period == StatsPeriod.All) {
            0L
        } else {
            val inRange = dao.distinctTrackKeys(range.from, range.to).toSet()
            if (inRange.isEmpty()) {
                0L
            } else {
                val before = dao.distinctTrackKeysBefore(range.from).toSet()
                inRange.count { it !in before }.toLong()
            }
        }
        val night = dao.latestNight(range.from, range.to)?.let {
            val time = Instant.ofEpochMilli(it.startedAt).atZone(zone)
            StatsNight(
                title = it.title.ifBlank { "未命名歌曲" },
                artist = it.artist,
                time = time.format(DateTimeFormatter.ofPattern("HH:mm")),
                dateLabel = time.format(DateTimeFormatter.ofPattern("M 月 d 日")),
            )
        }
        return StatsData(
            period = period,
            range = range,
            totalMs = summary.totalMs,
            plays = summary.plays,
            songs = summary.songs,
            artists = summary.artists,
            activeDays = summary.activeDays,
            days = days,
            hours = hours.toList(),
            weekdays = weekdays.toList(),
            tracks = tracks,
            topArtists = dao.artistAgg(range.from, range.to, 20).map {
                StatsArtist(it.artist, it.ms, it.plays)
            },
            albums = dao.albumAgg(range.from, range.to, 20).map {
                StatsAlbum(it.artist, it.album, it.ms, it.plays)
            },
            sources = dao.sourceAgg(range.from, range.to).map {
                StatsSource(it.source, it.ms, it.plays)
            },
            longestStreakDays = longestStreak(days.map { it.date }),
            firstTimeTracks = firstTime,
            latestNight = night,
        )
    }

    private fun longestStreak(dates: List<LocalDate>): Int {
        if (dates.isEmpty()) return 0
        val sorted = dates.distinct().sorted()
        var best = 1
        var run = 1
        for (i in 1 until sorted.size) {
            run = if (sorted[i] == sorted[i - 1].plusDays(1)) run + 1 else 1
            if (run > best) best = run
        }
        return best
    }
}

fun formatListenDuration(ms: Long): String {
    if (ms < 60_000) return if (ms <= 0) "0 分钟" else "不到 1 分钟"
    val totalMinutes = ms / 60_000
    val hours = totalMinutes / 60
    val minutes = totalMinutes % 60
    return when {
        hours <= 0 -> "$minutes 分钟"
        minutes == 0L -> "$hours 小时"
        else -> "$hours 小时 $minutes 分"
    }
}

fun formatListenCount(value: Long): String =
    java.text.NumberFormat.getIntegerInstance(Locale.CHINA).format(value)

fun sourceDisplayName(source: String): String = when (source) {
    "" -> "未知来源"
    "local" -> "本地音乐"
    else -> source
}
