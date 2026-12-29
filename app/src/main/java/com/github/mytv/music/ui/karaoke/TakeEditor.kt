package com.github.mytv.music.ui.karaoke

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.media3.common.util.UnstableApi
import com.github.mytv.music.playback.karaoke.ReverbPreset
import com.github.mytv.music.playback.karaoke.Take
import com.github.mytv.music.playback.karaoke.TakeMixer
import com.github.mytv.music.playback.karaoke.TakeStore
import com.github.mytv.music.ui.ConfirmDialog
import com.github.mytv.music.ui.Cover
import com.github.mytv.music.ui.EmptyState
import com.github.mytv.music.ui.charts.TvDefaultFocus
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.FilledTonalIconButton
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.PageScaffold
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.components.tvSliderFocus
import com.github.mytv.music.ui.library.Tag
import com.github.mytv.music.ui.player.stage.tvSliderKeys
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

private const val NUDGE_RANGE_MS = 300

/** 「我的 › K 歌录音」：按时间倒序，每条封面、歌名、歌手和日期，右边时长和分数。 */
@Composable
internal fun KaraokeTakesScreen(onBack: () -> Unit, onOpen: (Take) -> Unit) {
    val context = LocalContext.current
    val window = LocalAppWindow.current
    val takes by TakeStore.takes.collectAsState()
    var loaded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        TakeStore.refresh(context.applicationContext)
        loaded = true
    }
    val first = remember { FocusRequester() }
    TvDefaultFocus(first, takes.isEmpty())
    PageScaffold(title = "K 歌录音", onBack = onBack) { padding ->
        if (takes.isEmpty()) {
            if (loaded) {
                Box(Modifier.fillMaxSize().padding(padding)) {
                    EmptyState(icon = Icons.Filled.Mic, title = "还没有录音", message = "K 歌时打开录音，唱完的歌存在这里")
                }
            }
            return@PageScaffold
        }
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = window.gutter,
                end = window.gutter,
                top = padding.calculateTopPadding(),
                bottom = padding.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(SegmentGap),
        ) {
            itemsIndexed(takes, key = { _, take -> take.id }) { index, take ->
                ListRow(
                    title = take.song.name,
                    index = index,
                    count = takes.size,
                    onClick = { onOpen(take) },
                    modifier = if (index == 0) Modifier.focusRequester(first) else Modifier,
                    leading = { Cover(take.song.cover, take.song.key, 48.dp) },
                    summary = listOf(take.song.artist, takeDate(take.createdAt)).filter { it.isNotBlank() }.joinToString(" · "),
                    value = durationLabel(take.durationMs),
                    singleLine = true,
                    trailing = take.total?.let { total ->
                        { Tag(total.toString(), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer) }
                    },
                )
            }
        }
    }
}

/**
 * 一条录音调好再保存：干声波形（点、拖跳到那里）、试听 / 从头、保存到音乐；人声音量、伴奏音量、人声对齐、混响。
 * 改了马上在试听里生效，停手半秒存一次。[pauseMain] 在开始试听前把正在放的歌停下。
 */
@OptIn(UnstableApi::class)
@Composable
internal fun TakeEditor(initial: Take, onBack: () -> Unit, pauseMain: () -> Unit, autoPlay: Boolean = false) {
    val context = LocalContext.current
    val app = context.applicationContext
    val window = LocalAppWindow.current
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()
    val mixer = remember(initial.id) { TakeMixer(app, initial) }
    DisposableEffect(mixer) { onDispose { mixer.close() } }
    var take by remember(initial.id) { mutableStateOf(initial) }
    val phase by mixer.phase.collectAsState()
    val playing by mixer.playing.collectAsState()
    val position by mixer.position.collectAsState()
    val peaks by mixer.peaks.collectAsState()
    val pause by rememberUpdatedState(pauseMain)
    BackHandler(onBack = onBack)
    LaunchedEffect(mixer) {
        mixer.prepare()
        if (autoPlay && mixer.phase.value == TakeMixer.Phase.Ready) {
            pause()
            mixer.play()
        }
    }
    // 参数一改试听马上生效；停手半秒再写盘
    LaunchedEffect(take) {
        mixer.take = take
        if (take == initial) return@LaunchedEffect
        delay(500)
        TakeStore.save(app, take)
    }
    var exporting by remember { mutableStateOf<Int?>(null) }
    var deleting by remember { mutableStateOf(false) }
    val ready = phase == TakeMixer.Phase.Ready
    fun export() {
        if (exporting != null || !ready) return
        exporting = 0
        mixer.pause()
        scope.launch {
            try {
                var last = -1
                val name = mixer.export { percent ->
                    if (percent != last) {
                        last = percent
                        exporting = percent
                    }
                }
                take = take.copy(exported = name)
                TakeStore.save(app, take)
                snackbar.showSnackbar("已保存到 音乐/${TakeMixer.FOLDER}")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                snackbar.showSnackbar("保存失败：${error.message ?: "写不进去"}")
            } finally {
                exporting = null
            }
        }
    }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) export() }
    val requestExport = {
        val needs = Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
        if (needs) storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else export()
    }
    val first = remember { FocusRequester() }
    TvDefaultFocus(first)
    PageScaffold(
        title = take.song.name,
        subtitle = take.song.artist,
        onBack = onBack,
        large = false,
        actions = {
            take.total?.let { total ->
                Tag(total.toString(), MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.onPrimaryContainer)
            }
            IconButton(onClick = { deleting = true }, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Delete, "删除录音") }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(padding)
                .padding(horizontal = window.gutter),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().align(Alignment.CenterHorizontally), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WaveBox(phase, peaks, position, mixer.startMs, mixer.endMs, onSeek = mixer::seekTo)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalIconButton(
                        onClick = {
                            if (playing) {
                                mixer.pause()
                            } else {
                                pause()
                                mixer.play()
                            }
                        },
                        enabled = ready,
                        modifier = Modifier.size(48.dp).focusRequester(first).tvFocusRing(CircleShape),
                    ) {
                        Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "暂停试听" else "试听")
                    }
                    FilledTonalIconButton(
                        onClick = { mixer.seekTo(mixer.startMs) },
                        enabled = ready,
                        modifier = Modifier.size(48.dp).tvFocusRing(CircleShape),
                    ) {
                        Icon(Icons.Filled.Replay, "从头试听")
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = requestExport,
                        enabled = ready && exporting == null,
                        modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                    ) {
                        Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                        Text(exporting?.let { "保存中 $it%" } ?: "保存到音乐", Modifier.padding(start = 8.dp))
                    }
                }
                SliderCard(
                    icon = Icons.Filled.Mic,
                    title = "人声音量",
                    value = "${(take.voiceGain * 100).roundToInt()}%",
                    slider = take.voiceGain,
                    range = 0f..2f,
                    step = 0.05f,
                    onChange = { take = take.copy(voiceGain = (it * 20).roundToInt() / 20f) },
                )
                SliderCard(
                    icon = Icons.Filled.MusicNote,
                    title = "伴奏音量",
                    value = "${(take.musicGain * 100).roundToInt()}%",
                    slider = take.musicGain,
                    range = 0f..1.5f,
                    step = 0.05f,
                    onChange = { take = take.copy(musicGain = (it * 20).roundToInt() / 20f) },
                )
                SliderCard(
                    icon = Icons.Filled.Sync,
                    title = "人声对齐",
                    value = msLabel(take.nudgeMs),
                    slider = take.nudgeMs.toFloat(),
                    range = -NUDGE_RANGE_MS.toFloat()..NUDGE_RANGE_MS.toFloat(),
                    step = 10f,
                    onChange = { take = take.copy(nudgeMs = ((it / 10).roundToInt() * 10)) },
                )
                Column {
                    SectionLabel("混响", Modifier.padding(top = 4.dp))
                    ConnectedToggleGroup(
                        options = ReverbPreset.entries,
                        selected = take.reverb,
                        onSelect = { take = take.copy(reverb = it) },
                        label = { it.label },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
    if (deleting) {
        ConfirmDialog(
            title = "删除这条录音？",
            message = "删除后找不回来。已经保存到音乐的文件不受影响。",
            confirmLabel = "删除",
            danger = true,
            onConfirm = {
                mixer.pause()
                scope.launch {
                    TakeStore.delete(app, take)
                    onBack()
                }
            },
            onDismiss = { deleting = false },
        )
    }
}

/** 干声波形：已放过的部分是主色；准备中显示进度，失败写原因。点、横拖跳到那里。 */
@OptIn(UnstableApi::class)
@Composable
private fun WaveBox(
    phase: TakeMixer.Phase,
    peaks: FloatArray,
    position: Long,
    startMs: Long,
    endMs: Long,
    onSeek: (Long) -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(120.dp)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(16.dp),
        contentAlignment = Alignment.Center,
    ) {
        when (phase) {
            is TakeMixer.Phase.Preparing -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("正在准备 ${phase.percent}%", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(progress = { phase.percent / 100f }, modifier = Modifier.fillMaxWidth(0.6f), drawStopIndicator = {})
            }
            is TakeMixer.Phase.Failed -> Text(phase.reason, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.error)
            TakeMixer.Phase.Ready -> {
                val primary = MaterialTheme.colorScheme.primary
                val rest = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
                val span = (endMs - startMs).coerceAtLeast(1)
                val seek by rememberUpdatedState(onSeek)
                val toMs = { x: Float, width: Int -> startMs + (span * (x / width.coerceAtLeast(1)).coerceIn(0f, 1f)).toLong() }
                Canvas(
                    Modifier
                        .fillMaxSize()
                        .semantics { contentDescription = "录音波形" }
                        .pointerInput(startMs, endMs) { detectTapGestures { seek(toMs(it.x, size.width)) } }
                        .pointerInput(startMs, endMs) { detectHorizontalDragGestures { change, _ -> seek(toMs(change.position.x, size.width)) } },
                ) {
                    if (peaks.isEmpty()) return@Canvas
                    val played = ((position - startMs).toFloat() / span).coerceIn(0f, 1f)
                    val gap = 2.dp.toPx()
                    val bar = (size.width - gap * (peaks.size - 1)) / peaks.size
                    val radius = CornerRadius(bar / 2)
                    peaks.forEachIndexed { i, peak ->
                        val h = (size.height * peak).coerceAtLeast(bar)
                        val x = i * (bar + gap)
                        drawRoundRect(if (x / size.width < played) primary else rest, Offset(x, (size.height - h) / 2), Size(bar, h), radius)
                    }
                }
            }
        }
    }
}

/** 一张卡：图标、标题、行尾数值，下面滑块。 */
@Composable
private fun SliderCard(
    icon: ImageVector,
    title: String,
    value: String,
    slider: Float,
    range: ClosedFloatingPointRange<Float>,
    step: Float,
    onChange: (Float) -> Unit,
) {
    val tv = LocalAppWindow.current.isTv
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = slider,
            onValueChange = onChange,
            valueRange = range,
            // 遥控器一下走 [step]：M3 滑块自己的一步只有 1%，取整后等于没动
            modifier = Modifier
                .fillMaxWidth()
                .then(if (tv) Modifier.tvSliderKeys(slider, step, range, onChange) else Modifier)
                .tvSliderFocus()
                .semantics { contentDescription = title },
        )
    }
}

internal fun durationLabel(ms: Long): String {
    val seconds = ms / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}

/** 今天写「今天 21:40」，今年写「12月5日」，更早写年份。 */
private fun takeDate(at: Long): String {
    val now = Calendar.getInstance()
    val then = Calendar.getInstance().apply { timeInMillis = at }
    val pattern = when {
        now.get(Calendar.YEAR) != then.get(Calendar.YEAR) -> "yyyy年M月d日"
        now.get(Calendar.DAY_OF_YEAR) == then.get(Calendar.DAY_OF_YEAR) -> "今天 HH:mm"
        else -> "M月d日"
    }
    return SimpleDateFormat(pattern, Locale.CHINA).format(Date(at))
}
