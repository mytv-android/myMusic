package com.github.mytv.music.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.IosShare
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.data.stats.StatsData
import com.github.mytv.music.data.stats.StatsPeriod
import com.github.mytv.music.data.stats.formatListenCount
import com.github.mytv.music.data.stats.formatListenDuration
import com.github.mytv.music.ui.AppNav
import com.github.mytv.music.ui.TvExitBackHandler
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.player.share.CardPixels
import com.github.mytv.music.ui.player.share.ScaledToFit
import com.github.mytv.music.ui.player.share.captureLayer
import com.github.mytv.music.ui.player.share.recordInto
import com.github.mytv.music.ui.player.share.shareImageIntent
import com.github.mytv.music.ui.player.share.writeShareCache
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.cos
import kotlin.math.sin

private val RecapTop = Color(0xFF0C1226)
private val RecapMid = Color(0xFF22123A)
private val RecapBottom = Color(0xFF081015)
private val RecapAccent = Color(0xFF9DB8FF)
private val RecapAccent2 = Color(0xFFC4A6FF)
private val RecapCard = Color.White.copy(alpha = 0.07f)

@Composable
fun StatsRecapScreen(app: AppNav, period: StatsPeriod) {
    val ui by app.model.listeningStats.collectAsState()
    val window = LocalAppWindow.current
    val context = LocalContext.current
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()
    val cardLayer = rememberGraphicsLayer()
    var sharing by remember { mutableStateOf(false) }

    LaunchedEffect(period) { app.model.loadListeningStats(period) }
    TvExitBackHandler(app.model)

    val data = ui.data?.takeIf { it.period == period }
    val gradient = Brush.verticalGradient(listOf(RecapTop, RecapMid, RecapBottom))

    Box(Modifier.fillMaxSize().background(gradient)) {
        Box(
            Modifier
                .size(340.dp)
                .align(Alignment.TopEnd)
                .background(Brush.radialGradient(listOf(RecapAccent.copy(alpha = 0.22f), Color.Transparent))),
        )
        Box(
            Modifier
                .size(300.dp)
                .align(Alignment.CenterStart)
                .background(Brush.radialGradient(listOf(RecapAccent2.copy(alpha = 0.13f), Color.Transparent))),
        )

        if (data == null || !data.hasData) {
            Column(
                Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                RecapTopBar(
                    title = "听歌回顾",
                    onBack = app::back,
                    sharing = false,
                    canShare = false,
                    onShare = {},
                )
                if (ui.loading) {
                    CircularProgressIndicator(Modifier.padding(top = 80.dp), color = Color.White)
                } else {
                    Text(
                        emptyRecapText(period),
                        Modifier.padding(top = 100.dp, start = 32.dp, end = 32.dp),
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 15.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }
            return@Box
        }

        LazyColumn(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            contentPadding = PaddingValues(
                start = window.gutter,
                end = window.gutter,
                bottom = 40.dp,
            ),
        ) {
            item(key = "bar") {
                RecapTopBar(
                    title = recapTitle(data),
                    onBack = app::back,
                    sharing = sharing,
                    canShare = true,
                    onShare = {
                        if (!sharing) {
                            sharing = true
                            scope.launch {
                                val result = runCatching {
                                    val bitmap = captureLayer(cardLayer) ?: error("分享图还没准备好")
                                    val file = writeShareCache(
                                        context,
                                        bitmap,
                                        "myMusic-recap-${data.period.name.lowercase()}-${LocalDate.now()}.png",
                                    )
                                    context.startActivity(shareImageIntent(context, file, shareText(data), "分享听歌回顾"))
                                }
                                sharing = false
                                result.exceptionOrNull()?.let { snackbar.showSnackbar("分享失败：${it.message ?: "未知错误"}") }
                            }
                        }
                    },
                )
            }
            item(key = "hero") { RecapHero(data) }
            item(key = "metrics") { RecapMetrics(data) }
            if (data.tracks.isNotEmpty()) item(key = "tracks") { RecapTopTracks(data) }
            if (data.topArtists.isNotEmpty()) item(key = "artists") { RecapArtists(data) }
            item(key = "chart") { RecapTrend(data) }
            item(key = "clock") { RecapHours(data) }
            data.latestNight?.let { night ->
                item(key = "night") {
                    RecapSection("最晚的一次") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                night.time,
                                fontSize = 34.sp,
                                fontWeight = FontWeight.Black,
                                color = RecapAccent,
                            )
                            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                                Text(
                                    night.title,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (night.artist.isNotBlank()) {
                                    Text(
                                        night.artist,
                                        fontSize = 13.sp,
                                        color = Color.White.copy(alpha = 0.65f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Text(
                                night.dateLabel,
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.6f),
                            )
                        }
                    }
                }
            }
            item(key = "footer") {
                Text(
                    "只统计这台设备 · myMusic",
                    Modifier.fillMaxWidth().padding(top = 28.dp),
                    color = Color.White.copy(alpha = 0.4f),
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }

        // 分享图离屏排版：720×1280 的卡片压在 1dp 的框里，只录进图层，不显示在页面上。
        // 不能放进 LazyColumn：滚到它之前不会组合，点分享时图层还是空的。
        Box(Modifier.size(1.dp).clipToBounds().align(Alignment.BottomStart)) {
            CardPixels {
                ScaledToFit(allowUpscale = false) {
                    RecapShareCard(
                        data,
                        Modifier
                            .requiredSize(720.dp, 1280.dp)
                            .recordInto(cardLayer),
                    )
                }
            }
        }
    }
}

@Composable
private fun RecapTopBar(
    title: String,
    onBack: () -> Unit,
    sharing: Boolean,
    canShare: Boolean,
    onShare: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.tvFocusRing(CircleShape)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回", tint = Color.White)
        }
        Text(
            title,
            Modifier.weight(1f).padding(start = 4.dp).semantics { heading() },
            color = Color.White.copy(alpha = 0.72f),
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (canShare) {
            IconButton(
                onClick = onShare,
                enabled = !sharing,
                modifier = Modifier.tvFocusRing(CircleShape),
            ) {
                if (sharing) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Filled.IosShare, "分享图片", tint = Color.White)
                }
            }
        }
    }
}

@Composable
private fun RecapHero(data: StatsData) {
    Column(Modifier.padding(top = 8.dp, bottom = 4.dp)) {
        Text(
            periodKicker(data),
            color = RecapAccent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
        )
        Text(
            formatListenDuration(data.totalMs),
            Modifier.padding(top = 6.dp),
            color = Color.White,
            fontSize = 48.sp,
            lineHeight = 54.sp,
            fontWeight = FontWeight.Black,
        )
        Text(
            "${formatListenCount(data.plays)} 次播放 · ${formatListenCount(data.songs)} 首歌 · ${formatListenCount(data.artists)} 位歌手",
            Modifier.padding(top = 6.dp),
            color = Color.White.copy(alpha = 0.66f),
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun RecapMetrics(data: StatsData) {
    val items = listOf(
        "活跃天数" to "${data.activeDays} 天",
        "最长连续" to "${data.longestStreakDays} 天",
        "新听到" to "${formatListenCount(data.firstTimeTracks)} 首",
        "单曲最多" to (data.tracks.maxByOrNull { it.plays }?.let { "${formatListenCount(it.plays)} 次" } ?: "—"),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 16.dp)) {
        items.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value) ->
                    Surface(
                        Modifier.weight(1f),
                        shape = RoundedCornerShape(20.dp),
                        color = RecapCard,
                    ) {
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            Text(label, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
                            Text(value, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RecapTopTracks(data: StatsData) {
    RecapSection("最常听") {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            data.tracks.sortedByDescending { it.playedMs }.take(5).forEachIndexed { index, track ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(RecapCard)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${index + 1}",
                        Modifier.padding(end = 12.dp),
                        color = if (index == 0) RecapAccent else Color.White.copy(alpha = 0.4f),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Black,
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            track.title,
                            color = Color.White,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            track.artist,
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            formatListenDuration(track.playedMs),
                            color = Color.White,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            "${formatListenCount(track.plays)} 次",
                            color = Color.White.copy(alpha = 0.5f),
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RecapArtists(data: StatsData) {
    RecapSection("常听的歌手") {
        val top = data.topArtists.take(6)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            top.forEach { artist ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(34.dp).clip(CircleShape)
                            .background(Brush.linearGradient(listOf(RecapAccent2, RecapAccent))),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            artist.name.trim().take(1).ifBlank { "?" },
                            color = Color(0xFF0C1226),
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Black,
                        )
                    }
                    Text(
                        artist.name,
                        Modifier.weight(1f).padding(start = 12.dp),
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        formatListenDuration(artist.playedMs),
                        color = Color.White.copy(alpha = 0.55f),
                        fontSize = 12.sp,
                    )
                }
            }
        }
    }
}

@Composable
private fun RecapTrend(data: StatsData) {
    val chart = recapChart(data)
    RecapSection(chart.first) {
        val max = chart.second.maxOrNull()?.coerceAtLeast(1) ?: 1
        Row(
            Modifier.fillMaxWidth().height(96.dp),
            horizontalArrangement = Arrangement.spacedBy(if (chart.second.size > 20) 2.dp else 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            chart.second.forEachIndexed { index, value ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight((value.toFloat() / max).coerceIn(0.03f, 1f))
                        .clip(RoundedCornerShape(5.dp))
                        .background(
                            if (index == chart.third) {
                                Brush.verticalGradient(listOf(RecapAccent, RecapAccent2))
                            } else {
                                Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.5f), Color.White.copy(alpha = 0.14f)),
                                )
                            },
                        ),
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            chart.fourth.forEach {
                Text(it, color = Color.White.copy(alpha = 0.4f), fontSize = 10.sp)
            }
        }
    }
}

/** 标题、数值、高亮下标、底部标签。 */
private fun recapChart(data: StatsData): Quadruple<String, List<Long>, Int, List<String>> {
    val today = LocalDate.now()
    return when (data.period) {
        StatsPeriod.Today -> {
            val peak = data.hours.indexOf(data.hours.maxOrNull() ?: 0L)
            Quadruple("今天每小时", data.hours, peak, listOf("0 点", "6 点", "12 点", "18 点", "23 点"))
        }
        StatsPeriod.Week -> {
            val values = (0..6).map { i ->
                data.days.firstOrNull { it.date.dayOfWeek.value == i + 1 }?.playedMs ?: 0
            }
            Quadruple("本周每日", values, today.dayOfWeek.value - 1, listOf("一", "二", "三", "四", "五", "六", "日"))
        }
        StatsPeriod.Month -> {
            val start = data.range.start ?: today.withDayOfMonth(1)
            val length = start.lengthOfMonth()
            val values = (1..length).map { day ->
                data.days.firstOrNull { it.date.dayOfMonth == day }?.playedMs ?: 0
            }
            Quadruple("本月每日", values, today.dayOfMonth - 1, listOf("1 日", "${length / 2} 日", "${length} 日"))
        }
        StatsPeriod.Year -> {
            val values = (1..12).map { month ->
                data.days.filter { it.date.monthValue == month }.sumOf { it.playedMs }
            }
            Quadruple("每月时长", values, today.monthValue - 1, listOf("1 月", "4 月", "7 月", "10 月", "12 月"))
        }
        StatsPeriod.All -> {
            val values = data.days.groupBy { it.date.withDayOfMonth(1) }.toSortedMap()
                .map { (_, days) -> days.sumOf { it.playedMs } }
            Quadruple("每月时长", values, -1, emptyList())
        }
    }
}

private data class Quadruple<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

@Composable
private fun RecapHours(data: StatsData) {
    val max = data.hours.maxOrNull()?.coerceAtLeast(1) ?: 1
    val peak = data.hours.indexOf(max).takeIf { it >= 0 } ?: 0
    RecapSection("听歌时钟") {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(132.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) { clock(data.hours, max) }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "$peak:00",
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Black,
                    )
                    Text("高峰", color = Color.White.copy(alpha = 0.45f), fontSize = 10.sp)
                }
            }
            Column(Modifier.padding(start = 20.dp).weight(1f)) {
                Text(
                    "最常在 ${peak}:00 – ${(peak + 1) % 24}:00 听歌",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    "夜里 ${nightShare(data.hours)}% 的时长发生在 22 点后",
                    Modifier.padding(top = 4.dp),
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 12.sp,
                )
            }
        }
    }
}

private fun DrawScope.clock(hours: List<Long>, max: Long) {
    val center = Offset(size.width / 2f, size.height / 2f)
    val radius = size.minDimension / 2f - 4.dp.toPx()
    val inner = radius * 0.34f
    for (h in 0 until 24) {
        val angle = Math.toRadians(h * 15.0 - 90.0)
        val v = (hours[h].toFloat() / max).coerceIn(0f, 1f)
        val start = center + Offset((cos(angle) * inner).toFloat(), (sin(angle) * inner).toFloat())
        val end = center + Offset((cos(angle) * radius).toFloat(), (sin(angle) * radius).toFloat())
        drawLine(
            color = if (h == hours.indexOf(max)) RecapAccent else Color.White.copy(alpha = 0.16f + 0.7f * v),
            start = start,
            end = end,
            strokeWidth = (2f + 3.5f * v).dp.toPx(),
            cap = StrokeCap.Round,
        )
    }
}

private fun nightShare(hours: List<Long>): Int {
    val total = hours.sum().coerceAtLeast(1)
    val night = hours[22] + hours[23] + hours[0] + hours[1]
    return ((night * 100) / total).toInt()
}

@Composable
private fun RecapSection(title: String, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 26.dp)) {
        Text(
            title,
            Modifier.semantics { heading() }.padding(bottom = 10.dp),
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.sp,
        )
        content()
    }
}

private fun recapTitle(data: StatsData): String = when (data.period) {
    StatsPeriod.Year -> "${data.range.end.year} 年度回顾"
    StatsPeriod.Month -> "本月回顾"
    StatsPeriod.Week -> "本周回顾"
    StatsPeriod.Today -> "今天回顾"
    StatsPeriod.All -> "听歌回顾"
}

private fun periodKicker(data: StatsData): String = when (data.period) {
    StatsPeriod.Year -> "${data.range.end.year} YEAR IN MUSIC"
    StatsPeriod.Month -> "MONTH IN MUSIC"
    StatsPeriod.Week -> "WEEK IN MUSIC"
    StatsPeriod.Today -> "TODAY IN MUSIC"
    StatsPeriod.All -> "MY MUSIC"
}

private fun emptyRecapText(period: StatsPeriod): String = when (period) {
    StatsPeriod.Year -> "今年还没有足够的听歌记录，播放几首歌再看看。"
    StatsPeriod.Month -> "本月还没有足够的听歌记录。"
    StatsPeriod.Week -> "本周还没有足够的听歌记录。"
    StatsPeriod.Today -> "今天还没有听歌。"
    StatsPeriod.All -> "还没有听歌记录。"
}

private fun shareText(data: StatsData): String {
    val top = data.tracks.maxByOrNull { it.playedMs }?.title
    return buildString {
        append("我的")
        append(if (data.period == StatsPeriod.Year) "${data.range.end.year} 年度听歌回顾" else "${data.period.label}听歌回顾")
        append("：共 ")
        append(formatListenDuration(data.totalMs))
        append("，")
        append(formatListenCount(data.plays))
        append(" 次播放")
        if (top != null) {
            append("，最常听《")
            append(top)
            append("》")
        }
        append("。")
    }
}

// ---------------- 分享图（720 × 1280，1dp = 1px） ----------------

@Composable
private fun RecapShareCard(data: StatsData, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(Brush.verticalGradient(listOf(RecapTop, RecapMid, RecapBottom)))
            .padding(horizontal = 52.dp, vertical = 56.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(30.dp).clip(CircleShape)
                    .background(Brush.linearGradient(listOf(RecapAccent, RecapAccent2))),
                contentAlignment = Alignment.Center,
            ) {
                Text("音", color = Color(0xFF0C1226), fontSize = 15.sp, fontWeight = FontWeight.Black)
            }
            Text(
                "myMusic",
                Modifier.padding(start = 10.dp),
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(
            if (data.period == StatsPeriod.Year) "${data.range.end.year} 年度回顾" else "${data.period.label}回顾",
            Modifier.padding(top = 40.dp),
            color = RecapAccent,
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
        )
        Text(
            formatListenDuration(data.totalMs),
            Modifier.padding(top = 8.dp),
            color = Color.White,
            fontSize = 76.sp,
            lineHeight = 84.sp,
            fontWeight = FontWeight.Black,
        )
        Text(
            "${formatListenCount(data.plays)} 次播放 · ${formatListenCount(data.songs)} 首歌",
            Modifier.padding(top = 4.dp),
            color = Color.White.copy(alpha = 0.62f),
            fontSize = 19.sp,
        )

        Row(Modifier.fillMaxWidth().padding(top = 38.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ShareMetric("活跃", "${data.activeDays} 天", Modifier.weight(1f))
            ShareMetric("连续", "${data.longestStreakDays} 天", Modifier.weight(1f))
            ShareMetric("新听到", "${formatListenCount(data.firstTimeTracks)} 首", Modifier.weight(1f))
        }

        Box(Modifier.fillMaxWidth().padding(vertical = 30.dp).height(1.dp).background(Color.White.copy(alpha = 0.14f)))

        Text("最常听", color = Color.White.copy(alpha = 0.5f), fontSize = 15.sp, fontWeight = FontWeight.Bold)
        data.tracks.maxByOrNull { it.playedMs }?.let { track ->
            Text(
                track.title,
                Modifier.padding(top = 6.dp),
                color = Color.White,
                fontSize = 32.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                listOf(track.artist, "${formatListenCount(track.plays)} 次").filter { it.isNotBlank() }.joinToString(" · "),
                Modifier.padding(top = 2.dp),
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 17.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } ?: Text("—", Modifier.padding(top = 6.dp), color = Color.White, fontSize = 30.sp)

        data.topArtists.firstOrNull()?.let { artist ->
            Text("常听的歌手", Modifier.padding(top = 30.dp), color = Color.White.copy(alpha = 0.5f), fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                artist.name,
                Modifier.padding(top = 4.dp),
                color = Color.White,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.weight(1f))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
            Column {
                Text("听歌高峰", color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp)
                Text(
                    "${data.hours.indexOf(data.hours.maxOrNull() ?: 0L).coerceAtLeast(0)}:00",
                    color = RecapAccent,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Black,
                )
            }
            data.latestNight?.let { night ->
                Column(horizontalAlignment = Alignment.End) {
                    Text("最晚 ${night.time}", color = Color.White.copy(alpha = 0.7f), fontSize = 15.sp)
                    Text(night.title, color = Color.White.copy(alpha = 0.45f), fontSize = 13.sp, maxLines = 1)
                }
            }
        }
        Text(
            "只统计这台设备 · 数据由 myMusic 生成",
            Modifier.fillMaxWidth().padding(top = 18.dp),
            color = Color.White.copy(alpha = 0.36f),
            fontSize = 12.sp,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun ShareMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier.clip(RoundedCornerShape(18.dp)).background(RecapCard).padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Text(label, color = Color.White.copy(alpha = 0.5f), fontSize = 13.sp)
        Text(value, Modifier.padding(top = 2.dp), color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)
    }
}
