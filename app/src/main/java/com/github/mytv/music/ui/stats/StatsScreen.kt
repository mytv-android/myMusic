package com.github.mytv.music.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.stats.ListeningStatsUi
import com.github.mytv.music.data.stats.StatsArtist
import com.github.mytv.music.data.stats.StatsData
import com.github.mytv.music.data.stats.StatsDay
import com.github.mytv.music.data.stats.StatsPeriod
import com.github.mytv.music.data.stats.StatsSource
import com.github.mytv.music.data.stats.StatsTrack
import com.github.mytv.music.data.stats.TrackSort
import com.github.mytv.music.data.stats.formatListenCount
import com.github.mytv.music.data.stats.formatListenDuration
import com.github.mytv.music.data.stats.sourceDisplayName
import com.github.mytv.music.ui.AppNav
import com.github.mytv.music.ui.ConfirmDialog
import com.github.mytv.music.ui.Cover
import com.github.mytv.music.ui.EmptyState
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.FilterChip
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.PageScaffold
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.TvFocusFill
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.library.TvDefaultFocus
import com.github.mytv.music.ui.providerName
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
fun StatsScreen(app: AppNav) {
    val ui by app.model.listeningStats.collectAsState()
    val state by app.model.state.collectAsState()
    val window = LocalAppWindow.current
    var exportOpen by remember { mutableStateOf(false) }
    var clearOpen by remember { mutableStateOf(false) }
    var sort by remember { mutableStateOf(TrackSort.Time) }
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { app.model.loadListeningStats(ui.period) }
    LaunchedEffect(ui.error) {
        if (ui.error.isNotBlank()) snackbar.showSnackbar("统计加载失败：${ui.error}")
    }

    val onPeriod: (StatsPeriod) -> Unit = { app.model.loadListeningStats(it) }
    val onPlay: (StatsTrack) -> Unit = { track ->
        if (track.payload.isNotBlank()) app.actions.playStatsSong(track.key)
    }

    val content: @Composable (Modifier) -> Unit = { modifier ->
        when {
            window.isTv -> TvStats(
                modifier = modifier,
                ui = ui,
                state = state,
                sort = sort,
                onSort = { sort = it },
                onPeriod = onPeriod,
                onExport = { exportOpen = true },
                onRecap = { app.navigate("stats/recap/${ui.period.name}") },
                onPlay = onPlay,
                onToggleRecording = { app.actions.setListeningStatsEnabled(!state.listeningStatsEnabled) },
                onClear = { clearOpen = true },
                onBack = app::back,
            )
            window.widthDp >= 720f -> WideStats(
                modifier = modifier,
                ui = ui,
                state = state,
                sort = sort,
                onSort = { sort = it },
                onPeriod = onPeriod,
                onExport = { exportOpen = true },
                onRecap = { app.navigate("stats/recap/${ui.period.name}") },
                onPlay = onPlay,
                onToggleRecording = { app.actions.setListeningStatsEnabled(!state.listeningStatsEnabled) },
                onClear = { clearOpen = true },
                onBack = app::back,
            )
            else -> PhoneStats(
                modifier = modifier,
                ui = ui,
                state = state,
                sort = sort,
                onSort = { sort = it },
                onPeriod = onPeriod,
                onExport = { exportOpen = true },
                onRecap = { app.navigate("stats/recap/${ui.period.name}") },
                onPlay = onPlay,
                onToggleRecording = { app.actions.setListeningStatsEnabled(!state.listeningStatsEnabled) },
                onClear = { clearOpen = true },
                onBack = app::back,
            )
        }
    }
    content(Modifier.fillMaxSize())

    if (exportOpen) {
        StatsExportSheet(
            app = app,
            initialPeriod = ui.period,
            onDismiss = { exportOpen = false },
            onExported = { result ->
                if (result.isSuccess) exportOpen = false
                scope.launch {
                    snackbar.showSnackbar(result.getOrElse { "导出失败：${it.message ?: "未知错误"}" })
                }
            },
        )
    }
    if (clearOpen) {
        ConfirmDialog(
            title = "清空听歌统计？",
            message = "会删除本机全部播放记录，不影响最近播放、歌单和收藏。建议先导出。",
            confirmLabel = "清空",
            danger = true,
            onConfirm = {
                app.actions.clearListeningStats()
                app.model.loadListeningStats(ui.period)
            },
            onDismiss = { clearOpen = false },
        )
    }
}

// ---------------- 手机 / 平板单栏 ----------------

@Composable
private fun PhoneStats(
    modifier: Modifier,
    ui: ListeningStatsUi,
    state: MusicUiState,
    sort: TrackSort,
    onSort: (TrackSort) -> Unit,
    onPeriod: (StatsPeriod) -> Unit,
    onExport: () -> Unit,
    onRecap: () -> Unit,
    onPlay: (StatsTrack) -> Unit,
    onToggleRecording: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    val window = LocalAppWindow.current
    val listState = rememberLazyListState()
    PageScaffold(
        title = "听歌统计",
        subtitle = "只统计这台设备 · 不联网",
        onBack = onBack,
        actions = { ExportButton(onExport) },
    ) { padding ->
        LazyColumn(
            modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            state = listState,
            contentPadding = PaddingValues(
                start = window.gutter,
                end = window.gutter,
                bottom = padding.calculateBottomPadding() + 24.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item(key = "period") { StatsPeriodChips(ui.period, onPeriod, Modifier.padding(top = 8.dp, bottom = 4.dp)) }
            if (ui.loading) item(key = "loading") { LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp)) }
            val data = ui.data
            if (data == null || !data.hasData) {
                item(key = "empty") {
                    EmptyState(
                        icon = Icons.Filled.Insights,
                        title = emptyTitle(ui),
                        message = if (ui.loading) "正在读本机记录…" else "播放几首歌后，这里会出现今天、本周和今年的统计。",
                    )
                }
            } else {
                item(key = "hero") { StatsHero(data, Modifier.padding(top = 12.dp)) }
                item(key = "chart") { SectionBlock { StatsChartSection(data) } }
                item(key = "tracks") { SectionBlock { StatsTopTracks(data, sort, onSort, onPlay) } }
                item(key = "artists") { SectionBlock { StatsArtists(data) } }
                if (data.period != StatsPeriod.Today) {
                    item(key = "hours") { SectionBlock { StatsHoursSection(data) } }
                }
                if (data.period == StatsPeriod.Year) {
                    item(key = "heatmap") { SectionBlock { StatsHeatmapSection(data) } }
                }
                item(key = "platforms") { SectionBlock { StatsPlatforms(data, state.providers) } }
                item(key = "recap") { SectionBlock { StatsRecapCard(data, onRecap, onExport) } }
            }
            item(key = "footer") { StatsFooter(state.listeningStatsEnabled, onToggleRecording, onClear, Modifier.padding(top = 24.dp)) }
        }
    }
}

// ---------------- 平板 / 横屏两栏 ----------------

@Composable
private fun WideStats(
    modifier: Modifier,
    ui: ListeningStatsUi,
    state: MusicUiState,
    sort: TrackSort,
    onSort: (TrackSort) -> Unit,
    onPeriod: (StatsPeriod) -> Unit,
    onExport: () -> Unit,
    onRecap: () -> Unit,
    onPlay: (StatsTrack) -> Unit,
    onToggleRecording: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    val window = LocalAppWindow.current
    PageScaffold(
        title = "听歌统计",
        subtitle = "只统计这台设备 · 不联网",
        onBack = onBack,
        actions = { ExportButton(onExport) },
    ) { padding ->
        val data = ui.data
        Row(
            modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column(
                Modifier
                    .weight(1.2f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(start = window.gutter, bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                StatsPeriodChips(ui.period, onPeriod, Modifier.padding(top = 8.dp))
                if (ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                if (data == null || !data.hasData) {
                    EmptyState(Icons.Filled.Insights, emptyTitle(ui), "播放几首歌后，这里会出现今天、本周和今年的统计。")
                } else {
                    StatsHero(data, Modifier.padding(top = 12.dp))
                    StatsChartSection(data, Modifier.padding(top = 20.dp))
                    if (data.period != StatsPeriod.Today) StatsHoursSection(data, Modifier.padding(top = 20.dp))
                    StatsFooter(state.listeningStatsEnabled, onToggleRecording, onClear, Modifier.padding(top = 20.dp))
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(end = window.gutter, bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                if (data != null && data.hasData) {
                    StatsTopTracks(data, sort, onSort, onPlay, Modifier.padding(top = 8.dp))
                    StatsArtists(data, Modifier.padding(top = 20.dp))
                    if (data.period == StatsPeriod.Year) {
                        StatsHeatmapSection(data, Modifier.padding(top = 20.dp))
                    }
                    StatsPlatforms(data, state.providers, Modifier.padding(top = 20.dp))
                    StatsRecapCard(data, onRecap, onExport, Modifier.padding(top = 20.dp))
                }
            }
        }
    }
}

// ---------------- 电视 ----------------

@Composable
private fun TvStats(
    modifier: Modifier,
    ui: ListeningStatsUi,
    state: MusicUiState,
    sort: TrackSort,
    onSort: (TrackSort) -> Unit,
    onPeriod: (StatsPeriod) -> Unit,
    onExport: () -> Unit,
    onRecap: () -> Unit,
    onPlay: (StatsTrack) -> Unit,
    onToggleRecording: () -> Unit,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    val window = LocalAppWindow.current
    val periodFocus = remember { FocusRequester() }
    TvDefaultFocus(periodFocus)
    PageScaffold(
        title = "听歌统计",
        subtitle = "只统计这台设备 · 不联网",
        onBack = onBack,
        actions = { ExportButton(onExport) },
    ) { padding ->
        val data = ui.data
        Row(
            modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            horizontalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            Column(
                Modifier
                    .weight(1.15f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(start = window.gutter, bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                StatsPeriodChips(ui.period, onPeriod, Modifier.padding(top = 8.dp), large = true, focus = periodFocus)
                if (ui.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
                if (data == null || !data.hasData) {
                    EmptyState(Icons.Filled.Insights, emptyTitle(ui), "播放几首歌后，这里会出现今天、本周和今年的统计。", focusAction = false)
                } else {
                    StatsHero(data, Modifier.padding(top = 14.dp), large = true)
                    StatsChartSection(data, Modifier.padding(top = 22.dp), large = true)
                    if (data.period != StatsPeriod.Today) StatsHoursSection(data, Modifier.padding(top = 22.dp), large = true)
                    StatsFooter(state.listeningStatsEnabled, onToggleRecording, onClear, Modifier.padding(top = 22.dp))
                }
            }
            Column(
                Modifier
                    .weight(.85f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(end = window.gutter, bottom = padding.calculateBottomPadding() + 24.dp),
            ) {
                if (data != null && data.hasData) {
                    StatsTopTracks(data, sort, onSort, onPlay, Modifier.padding(top = 8.dp), large = true)
                    StatsArtists(data, Modifier.padding(top = 22.dp), large = true)
                    if (data.period == StatsPeriod.Year) {
                        StatsHeatmapSection(data, Modifier.padding(top = 22.dp), large = true)
                    }
                    StatsPlatforms(data, state.providers, Modifier.padding(top = 22.dp), large = true)
                    StatsRecapCard(data, onRecap, onExport, Modifier.padding(top = 22.dp), large = true)
                }
            }
        }
    }
}

// ---------------- 通用块 ----------------

@Composable
private fun ExportButton(onExport: () -> Unit) {
    IconButton(onClick = onExport, modifier = Modifier.tvFocusRing(CircleShape)) {
        Icon(Icons.Filled.Download, "导出听歌数据")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StatsPeriodChips(
    selected: StatsPeriod,
    onSelect: (StatsPeriod) -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    options: List<StatsPeriod> = listOf(StatsPeriod.Today, StatsPeriod.Week, StatsPeriod.Month, StatsPeriod.Year),
    focus: FocusRequester? = null,
) {
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { period ->
            val on = period == selected
            FilterChip(
                selected = on,
                onClick = { onSelect(period) },
                label = { Text(period.label, fontSize = if (large) 17.sp else 14.sp) },
                leadingIcon = if (on) ({ Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null,
                modifier = Modifier
                    .heightIn(min = if (large) 52.dp else 48.dp)
                    .then(if (on && focus != null) Modifier.focusRequester(focus) else Modifier)
                    .tvFocusRing(RoundedCornerShape(8.dp))
                    .semantics { role = Role.RadioButton },
            )
        }
    }
}

@Composable
private fun SectionBlock(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) { content() }
}

@Composable
private fun StatsHero(data: StatsData, modifier: Modifier = Modifier, large: Boolean = false) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Column(Modifier.padding(if (large) 24.dp else 18.dp)) {
            Text("听歌时长", fontSize = if (large) 15.sp else 13.sp, fontWeight = FontWeight.Bold)
            Text(
                formatListenDuration(data.totalMs),
                fontSize = if (large) 52.sp else 38.sp,
                lineHeight = if (large) 56.sp else 42.sp,
                fontWeight = FontWeight.Black,
            )
            Text(
                "${formatListenCount(data.plays)} 次播放 · ${formatListenCount(data.songs)} 首歌",
                fontSize = if (large) 16.sp else 13.5.sp,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(if (large) 28.dp else 18.dp),
            ) {
                val avg = if (data.activeDays > 0) data.totalMs / data.activeDays else 0
                val maxDay = data.days.maxOfOrNull { it.playedMs } ?: 0
                HeroMetric("活跃", "${data.activeDays} 天", large)
                HeroMetric("日均", formatListenDuration(avg), large)
                HeroMetric("单日最长", formatListenDuration(maxDay), large)
            }
        }
    }
}

@Composable
private fun HeroMetric(label: String, value: String, large: Boolean) {
    Column {
        Text(label, fontSize = if (large) 12.sp else 11.sp)
        Text(value, fontSize = if (large) 18.sp else 14.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun StatsChartSection(data: StatsData, modifier: Modifier = Modifier, large: Boolean = false) {
    val chart = chartData(data)
    Column(modifier.fillMaxWidth()) {
        SectionLabel(chart.title)
        StatsBars(chart.values, chart.labels, chart.highlight, if (large) 140.dp else 112.dp)
    }
}

private data class ChartData(
    val title: String,
    val values: List<Long>,
    val labels: List<String?>,
    val highlight: Int,
)

private fun chartData(data: StatsData): ChartData {
    val today = LocalDate.now()
    return when (data.period) {
        StatsPeriod.Today -> {
            val labels = MutableList<String?>(24) { null }
            listOf(0, 6, 12, 18, 23).forEach { labels[it] = "$it" }
            ChartData("今天每小时", data.hours, labels, LocalTime.now().hour)
        }
        StatsPeriod.Week -> {
            val start = data.range.start ?: today.with(java.time.DayOfWeek.MONDAY)
            val values = (0..6).map { i ->
                data.days.firstOrNull { it.date == start.plusDays(i.toLong()) }?.playedMs ?: 0
            }
            val index = if (!today.isBefore(start) && today.isBefore(start.plusDays(7))) today.dayOfWeek.value - 1 else -1
            ChartData("本周每日", values, listOf("一", "二", "三", "四", "五", "六", "日"), index)
        }
        StatsPeriod.Month -> {
            val start = data.range.start ?: today.withDayOfMonth(1)
            val length = start.lengthOfMonth()
            val values = (1..length).map { day ->
                data.days.firstOrNull { it.date == start.withDayOfMonth(day) }?.playedMs ?: 0
            }
            val labels = MutableList<String?>(length) { null }
            listOf(1, 5, 10, 15, 20, 25).filter { it <= length }.forEach { labels[it - 1] = "$it" }
            labels[length - 1] = "$length"
            val index = if (today.year == start.year && today.month == start.month) today.dayOfMonth - 1 else -1
            ChartData("本月每日", values, labels, index)
        }
        StatsPeriod.Year -> {
            val year = data.range.end.year
            val values = (1..12).map { month ->
                data.days.filter { it.date.monthValue == month }.sumOf { it.playedMs }
            }
            val index = if (today.year == year) today.monthValue - 1 else -1
            ChartData("每月时长", values, (1..12).map { "$it" }, index)
        }
        StatsPeriod.All -> {
            val values = data.days.groupBy { it.date.withDayOfMonth(1) }.toSortedMap()
                .map { (_, days) -> days.sumOf { it.playedMs } }
            ChartData("每月时长", values, List(values.size) { null }, -1)
        }
    }
}

@Composable
private fun StatsBars(
    values: List<Long>,
    labels: List<String?>,
    highlight: Int,
    height: Dp,
) {
    val max = values.maxOrNull()?.coerceAtLeast(1) ?: 1
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val normal = MaterialTheme.colorScheme.primaryContainer
    val hot = MaterialTheme.colorScheme.primary
    Row(
        Modifier.fillMaxWidth().height(height),
        horizontalArrangement = Arrangement.spacedBy(if (values.size > 20) 2.dp else 5.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        values.forEachIndexed { index, value ->
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom,
            ) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .fillMaxWidth(0.68f)
                            .fillMaxHeight((value.toFloat() / max).coerceIn(0.03f, 1f))
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (index == highlight) hot else if (value > 0) normal else empty),
                    )
                }
                Text(
                    labels.getOrElse(index) { null } ?: "",
                    fontSize = if (values.size > 20) 9.sp else 10.sp,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun StatsTopTracks(
    data: StatsData,
    sort: TrackSort,
    onSort: (TrackSort) -> Unit,
    onPlay: (StatsTrack) -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
) {
    val tracks = data.tracksBy(sort).take(10)
    if (tracks.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        SectionLabel(
            "最常听",
            trailing = {
                SortChip("按时长", sort == TrackSort.Time) { onSort(TrackSort.Time) }
                Spacer(Modifier.width(8.dp))
                SortChip("按次数", sort == TrackSort.Plays) { onSort(TrackSort.Plays) }
            },
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            tracks.forEachIndexed { index, track ->
                StatsTrackRow(track, index, onPlay, large)
            }
        }
    }
}

@Composable
private fun SortChip(label: String, on: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = on,
        onClick = onClick,
        label = { Text(label, fontSize = 12.sp) },
        modifier = Modifier.heightIn(min = 36.dp).tvFocusRing(RoundedCornerShape(8.dp)),
    )
}

@Composable
private fun StatsTrackRow(track: StatsTrack, index: Int, onPlay: (StatsTrack) -> Unit, large: Boolean) {
    val shape = RoundedCornerShape(14.dp)
    TvFocusFill { fill ->
        Row(
            Modifier
                .fillMaxWidth()
                .tvFocusRing(shape, scale = 1.02f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .then(fill.paint)
                .then(
                    if (track.payload.isNotBlank()) {
                        Modifier.clickable { onPlay(track) }
                    } else {
                        Modifier
                    }
                )
                .padding(horizontal = if (large) 14.dp else 10.dp, vertical = if (large) 10.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                "${index + 1}",
                Modifier.width(if (large) 26.dp else 18.dp),
                textAlign = TextAlign.Center,
                fontSize = if (large) 15.sp else 13.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Cover(track.cover, track.title, if (large) 52.dp else 44.dp, corner = 10.dp)
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    fontSize = if (large) 17.sp else 15.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · "),
                    fontSize = if (large) 13.sp else 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    formatListenDuration(track.playedMs),
                    fontSize = if (large) 14.sp else 12.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    "${formatListenCount(track.plays)} 次",
                    fontSize = if (large) 12.sp else 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatsArtists(data: StatsData, modifier: Modifier = Modifier, large: Boolean = false) {
    if (data.topArtists.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        SectionLabel("常听的歌手")
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(if (large) 18.dp else 12.dp),
        ) {
            data.topArtists.take(10).forEach { artist ->
                StatsArtistCard(artist, large)
            }
        }
    }
}

@Composable
private fun StatsArtistCard(artist: StatsArtist, large: Boolean) {
    val size = if (large) 84.dp else 68.dp
    Column(Modifier.width(if (large) 104.dp else 88.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                artist.name.trim().take(1).ifBlank { "?" },
                fontSize = if (large) 30.sp else 24.sp,
                fontWeight = FontWeight.Black,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Text(
            artist.name,
            Modifier.padding(top = 6.dp),
            fontSize = if (large) 14.sp else 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            formatListenDuration(artist.playedMs),
            fontSize = if (large) 12.sp else 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatsHoursSection(data: StatsData, modifier: Modifier = Modifier, large: Boolean = false) {
    val max = data.hours.maxOrNull()?.coerceAtLeast(1) ?: 1
    val peak = data.hours.indexOf(max).takeIf { it >= 0 }
    Column(modifier.fillMaxWidth()) {
        SectionLabel("听歌时段", trailing = {
            if (peak != null && data.hasData) Text("高峰 $peak:00", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        })
        val empty = MaterialTheme.colorScheme.surfaceContainerHighest
        val normal = MaterialTheme.colorScheme.tertiaryContainer
        val hot = MaterialTheme.colorScheme.tertiary
        Row(
            Modifier.fillMaxWidth().height(if (large) 90.dp else 64.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            data.hours.forEachIndexed { hour, value ->
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight((value.toFloat() / max).coerceIn(0.04f, 1f))
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (hour == peak) hot else if (value > 0) normal else empty),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf("0 点", "6 点", "12 点", "18 点", "23 点").forEach {
                Text(it, fontSize = if (large) 12.sp else 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun StatsHeatmapSection(data: StatsData, modifier: Modifier = Modifier, large: Boolean = false) {
    val year = data.range.end.year
    Column(modifier.fillMaxWidth()) {
        SectionLabel("听歌日历", trailing = {
            Text("$year 年", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        })
        Heatmap(data, year, if (large) 86.dp else 64.dp)
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("少", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(4.dp))
            listOf(.12f, .32f, .58f, 1f).forEach { alpha ->
                Box(
                    Modifier.padding(horizontal = 1.5.dp).size(9.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = alpha)),
                )
            }
            Spacer(Modifier.width(4.dp))
            Text("多", fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Heatmap(data: StatsData, year: Int, height: Dp) {
    val start = LocalDate.of(year, 1, 1)
    // 周一在前：把列对齐到包含 1 月 1 日的那一周的周一。
    val firstMonday = start.minusDays(((start.dayOfWeek.value + 6) % 7).toLong())
    val end = LocalDate.of(year, 12, 31)
    val days = (end.toEpochDay() - firstMonday.toEpochDay() + 1).toInt()
    val columns = ceil(days / 7.0).toInt()
    val values = data.days.associate { it.date to it.playedMs }
    val max = values.values.maxOrNull()?.coerceAtLeast(1) ?: 1
    val empty = MaterialTheme.colorScheme.surfaceContainerHighest
    val primary = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val gap = 1.5.dp.toPx()
        val cellW = (size.width - gap * (columns - 1)) / columns
        val cellH = (size.height - gap * 6) / 7
        for (i in 0 until days) {
            val date = firstMonday.plusDays(i.toLong())
            if (date.year != year) continue
            val value = values[date] ?: 0L
            val color = when {
                value <= 0 -> empty
                value >= max * .75f -> primary
                value >= max * .5f -> primary.copy(alpha = .72f)
                value >= max * .25f -> primary.copy(alpha = .46f)
                else -> primary.copy(alpha = .24f)
            }
            drawRoundRect(
                color = color,
                topLeft = Offset((i / 7) * (cellW + gap), (i % 7) * (cellH + gap)),
                size = Size(cellW, cellH),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
        }
    }
}

@Composable
private fun StatsPlatforms(
    data: StatsData,
    providers: List<ProviderInfo>,
    modifier: Modifier = Modifier,
    large: Boolean = false,
) {
    if (data.sources.isEmpty()) return
    Column(modifier.fillMaxWidth()) {
        SectionLabel("平台分布")
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            data.sources.take(6).forEach { source ->
                StatsPlatformRow(source, data.totalMs, providers, large)
            }
        }
    }
}

@Composable
private fun StatsPlatformRow(
    source: StatsSource,
    totalMs: Long,
    providers: List<ProviderInfo>,
    large: Boolean,
) {
    val fraction = if (totalMs > 0) (source.playedMs.toFloat() / totalMs).coerceIn(0f, 1f) else 0f
    val name = if (source.source == "local") "本地音乐" else providerName(providers, source.source).ifBlank { sourceDisplayName(source.source) }
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), fontSize = if (large) 15.sp else 13.5.sp, fontWeight = FontWeight.Medium)
            Text(
                "${(fraction * 100).roundToInt()}% · ${formatListenDuration(source.playedMs)}",
                fontSize = if (large) 13.sp else 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box(
            Modifier.fillMaxWidth().padding(top = 5.dp).height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        ) {
            Box(
                Modifier.fillMaxWidth(fraction).fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.primary),
            )
        }
    }
}

@Composable
private fun StatsRecapCard(
    data: StatsData,
    onRecap: () -> Unit,
    onExport: () -> Unit,
    modifier: Modifier = Modifier,
    large: Boolean = false,
) {
    val title = if (data.period == StatsPeriod.Year) "你的 ${data.range.end.year} 年度回顾" else "${data.period.label}回顾"
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
    ) {
        Column(Modifier.padding(if (large) 20.dp else 16.dp)) {
            Text(title, fontSize = if (large) 21.sp else 17.sp, fontWeight = FontWeight.Black)
            Text(
                "用一组大数字看看这段时间听了什么，也可以导出数据让 AI 生成动态年报。",
                fontSize = if (large) 14.sp else 12.5.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onRecap, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) {
                    Text("打开回顾")
                }
                TextButton(onClick = onExport, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) {
                    Text("导出数据")
                }
            }
        }
    }
}

@Composable
private fun StatsFooter(
    recording: Boolean,
    onToggleRecording: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onToggleRecording, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) {
                Text(if (recording) "停止记录听歌统计" else "开始记录听歌统计")
            }
            TextButton(onClick = onClear, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) {
                Text("清空统计…", color = MaterialTheme.colorScheme.error)
            }
        }
        Text(
            "统计只保存在本机，不上传；导出文件不含账号或设备信息。",
            fontSize = 11.5.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private fun emptyTitle(ui: ListeningStatsUi): String = when (ui.period) {
    StatsPeriod.Today -> "今天还没有听歌"
    StatsPeriod.Week -> "本周还没有听歌"
    StatsPeriod.Month -> "本月还没有听歌"
    StatsPeriod.Year -> "今年还没有听歌"
    StatsPeriod.All -> "还没有听歌记录"
}
