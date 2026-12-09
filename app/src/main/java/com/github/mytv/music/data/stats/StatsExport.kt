package com.github.mytv.music.data.stats

import android.content.Context
import com.github.mytv.music.data.PlayEventEntity
import com.github.mytv.music.data.PlayStatsDao
import com.github.mytv.music.data.local.DownloadExport
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class StatsFormat { Json, Csv }

object StatsExport {
    const val PROMPT = """你是我的听歌数据可视化设计师。附件是我用 myMusic 导出的听歌数据（schema 1），
里面 summary 是汇总，plays 是每一次播放的原始记录。

请生成一个单文件动态 HTML 年度报告，要求：
1. 只使用附件里的数字，不要编造；没有的字段就不展示。
2. 1080×1920 竖屏，长滚动，适合手机打开和截图分享；中文。
3. 所有 CSS / JS 内联，不引用任何外部库、字体或图片；封面用 CSS 渐变。
4. 至少包含：总时长、播放次数、歌曲数、歌手数、活跃天数、连续天数、
   Top 10 歌曲、Top 10 歌手、月度趋势、24 小时分布、星期分布、
   最晚的一次播放、平台分布、第一次听的歌。
5. 有进入动画和滚动视差；数字用等宽字体；Top 列表用封面颜色块，不用网络图片。
6. 最后生成一个完整的 index.html，双击就能打开。

如果我要的是周报，把时间范围换成 range 里的区间，模块减到 6 个，
尺寸改成 1080×1350；其余规则不变。"""

    const val SCHEMA = """schema 1
app / schema / exported_at / timezone / range / summary / plays
summary: total_ms, plays(有效播放次数), sessions(起播会话数), songs, artists,
         active_days, longest_streak_days, first_time_tracks,
         top_songs[{key,title,artist,album,source,plays,ms}],
         top_artists[{name,plays,ms}], top_albums[{artist,album,plays,ms}],
         top_platforms[{source,plays,ms}], daily[{date,ms,plays}],
         hourly[24], weekday[7](周一在前), latest_night{time,date,title,artist}
plays: [{started_at(ISO-8601 带时区), day, hour, track{key,source,title,artist,album,duration_ms,cover},
         played_ms, completed, counted}]
counted = 实际播放 >= max(5 秒, min(30 秒, 时长的一半))；直播按 30 秒。"""

    suspend fun export(
        context: Context,
        dao: PlayStatsDao,
        period: StatsPeriod,
        format: StatsFormat,
        zone: ZoneId = ZoneId.systemDefault(),
    ): String {
        val today = LocalDate.now(zone)
        val data = ListeningStatsRepository.load(dao, period, zone, today)
        val events = dao.events(data.range.from, data.range.to)
        if (events.isEmpty()) error("这个区间还没有听歌记录")
        val stamp = today.toString()
        val suffix = period.name.lowercase(Locale.ROOT)
        return when (format) {
            StatsFormat.Json -> {
                val name = "myMusic-stats-$suffix-$stamp.json"
                DownloadExport.exportText(context, name, "application/json", buildJson(data, events, zone))
                "已导出到 Download/myMusic/$name"
            }
            StatsFormat.Csv -> {
                val name = "myMusic-stats-$suffix-$stamp.csv"
                DownloadExport.exportText(context, name, "text/csv", buildCsv(events, zone))
                "已导出到 Download/myMusic/$name"
            }
        }
    }

    fun buildJson(data: StatsData, events: List<PlayEventEntity>, zone: ZoneId = ZoneId.systemDefault()): String {
        val json = buildJsonObject {
            put("app", "myMusic")
            put("schema", 1)
            put("exported_at", Instant.now().atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            put("timezone", zone.id)
            putJsonObject("range") {
                put("label", data.range.label)
                put("from", data.range.start?.toString() ?: events.firstOrNull()?.day.orEmpty())
                put("to", data.range.end.toString())
            }
            putJsonObject("summary") {
                put("total_ms", data.totalMs)
                put("plays", data.plays)
                put("sessions", events.size)
                put("songs", data.songs)
                put("artists", data.artists)
                put("active_days", data.activeDays)
                put("longest_streak_days", data.longestStreakDays)
                put("first_time_tracks", data.firstTimeTracks)
                putJsonArray("top_songs") {
                    data.tracksBy(TrackSort.Time).take(10).forEach { track ->
                        add(buildJsonObject {
                            put("key", track.key)
                            put("title", track.title)
                            put("artist", track.artist)
                            put("album", track.album)
                            put("source", track.source)
                            put("plays", track.plays)
                            put("ms", track.playedMs)
                        })
                    }
                }
                putJsonArray("top_artists") {
                    data.topArtists.take(10).forEach { artist ->
                        add(buildJsonObject {
                            put("name", artist.name)
                            put("plays", artist.plays)
                            put("ms", artist.playedMs)
                        })
                    }
                }
                putJsonArray("top_albums") {
                    data.albums.take(10).forEach { album ->
                        add(buildJsonObject {
                            put("artist", album.artist)
                            put("album", album.album)
                            put("plays", album.plays)
                            put("ms", album.playedMs)
                        })
                    }
                }
                putJsonArray("top_platforms") {
                    data.sources.take(10).forEach { source ->
                        add(buildJsonObject {
                            put("source", source.source)
                            put("plays", source.plays)
                            put("ms", source.playedMs)
                        })
                    }
                }
                putJsonArray("daily") {
                    data.days.forEach { day ->
                        add(buildJsonObject {
                            put("date", day.date.toString())
                            put("ms", day.playedMs)
                            put("plays", day.plays)
                        })
                    }
                }
                putJsonArray("hourly") { data.hours.forEach { add(JsonPrimitive(it)) } }
                putJsonArray("weekday") { data.weekdays.forEach { add(JsonPrimitive(it)) } }
                data.latestNight?.let { night ->
                    putJsonObject("latest_night") {
                        put("time", night.time)
                        put("date", night.dateLabel)
                        put("title", night.title)
                        put("artist", night.artist)
                    }
                }
            }
            putJsonArray("plays") {
                events.forEach { event ->
                    add(buildJsonObject {
                        put("started_at", Instant.ofEpochMilli(event.startedAt).atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
                        put("day", event.day)
                        put("hour", event.hour)
                        putJsonObject("track") {
                            put("key", event.trackKey)
                            put("source", event.source)
                            put("title", event.title)
                            put("artist", event.artist)
                            put("album", event.album)
                            put("duration_ms", event.durationMs)
                            put("cover", event.cover)
                        }
                        put("played_ms", event.playedMs)
                        put("completed", event.completed)
                        put("counted", event.counted())
                    })
                }
            }
        }
        return Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), json)
    }

    fun buildCsv(events: List<PlayEventEntity>, zone: ZoneId = ZoneId.systemDefault()): String {
        val header = "started_at,day,hour,track_key,source,title,artist,album,duration_ms,played_ms,completed,counted"
        return buildString {
            append(0xFEFF.toChar())
            appendLine(header)
            events.forEach { event ->
                append(csv(Instant.ofEpochMilli(event.startedAt).atZone(zone).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))).append(',')
                append(csv(event.day)).append(',')
                append(event.hour).append(',')
                append(csv(event.trackKey)).append(',')
                append(csv(event.source)).append(',')
                append(csv(event.title)).append(',')
                append(csv(event.artist)).append(',')
                append(csv(event.album)).append(',')
                append(event.durationMs).append(',')
                append(event.playedMs).append(',')
                append(event.completed).append(',')
                append(event.counted())
                append('\n')
            }
        }
    }

    private fun PlayEventEntity.counted(): Boolean {
        val threshold = if (durationMs > 0) minOf(30_000L, durationMs / 2) else 30_000L
        return playedMs >= 5_000L && playedMs >= threshold
    }

    private fun csv(value: String): String = "\"" + value.replace("\"", "\"\"") + "\""
}
