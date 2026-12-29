package com.github.mytv.music.ui.player

import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.mytv.music.aggregate.AggregateFeedMetadata
import com.github.mytv.music.data.RepeatMode
import com.github.mytv.music.data.Song
import com.github.mytv.music.playback.CrossfadeStatus
import com.github.mytv.music.playback.SleepTimerState
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.Cover
import com.github.mytv.music.ui.charts.TvDefaultFocus
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.FilledTonalButton
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.LocalSongSwipeEnv
import com.github.mytv.music.ui.components.LocalSwipeNotifier
import com.github.mytv.music.ui.components.SongRow
import com.github.mytv.music.ui.components.SwipeDelete
import com.github.mytv.music.ui.components.SwipeNotifier
import com.github.mytv.music.ui.components.SwitchRow
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.distinctKeys
import com.github.mytv.music.ui.components.rememberRowSwipe
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.local.LocalSongBadge
import com.github.mytv.music.ui.local.LocalUnplayableSheets
import com.github.mytv.music.ui.local.localSubtitle
import com.github.mytv.music.ui.local.rememberLocalCopies
import com.github.mytv.music.ui.local.rememberLocalUnplayableHost
import com.github.mytv.music.ui.formatTime
import com.github.mytv.music.ui.theme.LocalAppearance
import kotlinx.coroutines.delay
import java.util.Locale
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.nestedscroll.nestedScroll
import kotlinx.coroutines.launch

/** 剩余时间，每秒刷新。返回 State，让调用方只在真正显示倒计时的位置读值。 */
@Composable
fun rememberSleepRemaining(sleep: SleepTimerState): androidx.compose.runtime.State<Long> =
    produceState(sleep.remainingMs(), sleep) {
        while (sleep.active && !sleep.endOfTrack) {
            value = sleep.remainingMs()
            delay(1000)
        }
    }

fun sleepLabel(sleep: SleepTimerState): String = when {
    !sleep.active -> ""
    sleep.endOfTrack -> "本首结束"
    else -> formatClock(sleep.remainingMs())
}

fun formatClock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return if (total >= 3600) {
        String.format(Locale.ROOT, "%d:%02d:%02d", total / 3600, (total / 60) % 60, total % 60)
    } else {
        String.format(Locale.ROOT, "%02d:%02d", total / 60, total % 60)
    }
}

@Composable
fun QueueSheet(state: MusicUiState, actions: MusicActions, onDismiss: () -> Unit) {
    val currentIndex = state.queue.indexOfFirst { it.key == state.current?.key }
    val queueKeys = remember(state.queue) { distinctKeys(state.queue) { it.key } }
    val tv = LocalAppWindow.current.isTv
    var editing by remember { mutableStateOf(false) }
    val canEdit = state.queue.indices.any { it != currentIndex }
    val editDoneFocus = remember { FocusRequester() }
    val editRowFocus = remember { mutableMapOf<String, FocusRequester>() }
    var pendingEditFocus by remember { mutableStateOf<String?>(null) }
    val reduceMotion = LocalAppearance.current.reduceMotion || rememberSystemAnimationsOff()
    val providerNames = remember(state.providers) { state.providers.associate { it.id to it.name } }
    val list = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 1).coerceAtLeast(0))
    val currentFocus = remember { FocusRequester() }
    if (!editing && currentIndex >= 0) TvDefaultFocus(currentFocus, editing)
    LaunchedEffect(editing) {
        if (!editing) return@LaunchedEffect
        delay(350)
        if (!canEdit) {
            editDoneFocus.requestFocusWithRetry()
            return@LaunchedEffect
        }
        repeat(60) {
            val focus = editRowFocus.values.firstOrNull()
            if (focus != null) {
                focus.requestFocusWithRetry()
                return@LaunchedEffect
            }
            delay(16)
        }
        editDoneFocus.requestFocusWithRetry()
    }
    LaunchedEffect(pendingEditFocus) {
        val key = pendingEditFocus ?: return@LaunchedEffect
        val index = queueKeys.indexOf(key)
        if (index >= 0) {
            list.animateScrollToItem(index)
            repeat(60) {
                val focus = editRowFocus[key]
                if (focus != null) {
                    focus.requestFocusWithRetry()
                    pendingEditFocus = null
                    return@LaunchedEffect
                }
                delay(16)
            }
        }
        editDoneFocus.requestFocusWithRetry()
        pendingEditFocus = null
    }
    // 本地歌标出会放哪份（本机 / 云端副本 / 平台版本）；哪里都放不了的点了打开“只在 X 上”面板
    val localCopies = rememberLocalCopies()
    val unplayable = rememberLocalUnplayableHost()
    // 左滑「移出」的撤销条：面板是单独的窗口，外壳的 Snackbar 被它盖着，提示放在面板里
    val sheetSnackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val sheetNotifier = remember(sheetSnackbar, scope) {
        SwipeNotifier { message, undo ->
            scope.launch {
                sheetSnackbar.currentSnackbarData?.dismiss()
                val result = sheetSnackbar.showSnackbar(message, actionLabel = if (undo != null) "撤销" else null, duration = SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) undo?.invoke()
            }
        }
    }
    val removeQueueEntry: (Int, Song) -> Unit = { index, song ->
        val nextIndex = queueEditFocusIndex(state.queue.size, index, currentIndex)
        actions.removeQueueIndex(index, song.key)?.let { removal ->
            sheetNotifier.show("已移出「${song.title}」") { actions.restoreQueueItem(removal) }
            if (editing) {
                val nextKey = nextIndex?.let { queueKeys.getOrNull(it) }
                if (nextKey != null) {
                    pendingEditFocus = nextKey
                } else {
                    scope.launch { editDoneFocus.requestFocusWithRetry() }
                }
            }
        }
    }
    val swipeScroll = LocalSongSwipeEnv.current?.coordinator?.scrollConnection
    AdaptiveSheet(
        onDismiss = onDismiss,
        title = "播放队列",
        subtitle = if (state.queue.isEmpty()) "队列是空的" else "${state.queue.size} 首 · 正在播放第 ${currentIndex + 1} 首",
    ) {
        if (tv && editing) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = { editing = false },
                    modifier = Modifier.focusRequester(editDoneFocus).tvFocusRing(CircleShape),
                ) {
                    Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("完成")
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val repeat = state.repeat
                // 一行要放下两个模式键、海报墙和清空：电视侧边面板和窄手机上只有三百来 dp，模式键收紧内边距，
                // 随机开没开看填充色（读屏读状态），文字不跟着变长
                FilledTonalButton(
                    onClick = { actions.transport("shuffle") },
                    modifier = Modifier.tvFocusRing(CircleShape).semantics { stateDescription = if (state.shuffle) "已开" else "已关" },
                    colors = if (state.shuffle) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                    contentPadding = QueueModePadding,
                ) {
                    Icon(Icons.Filled.Shuffle, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("随机", maxLines = 1)
                }
                FilledTonalButton(
                    onClick = { actions.transport("repeat") },
                    modifier = Modifier.tvFocusRing(CircleShape),
                    colors = if (repeat != RepeatMode.Off) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                    contentPadding = QueueModePadding,
                ) {
                    Icon(if (repeat == RepeatMode.One) Icons.Filled.RepeatOne else Icons.Filled.Repeat, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when (repeat) {
                            RepeatMode.Off -> "顺序播放"
                            RepeatMode.All -> "列表循环"
                            RepeatMode.One -> "单曲循环"
                        },
                        maxLines = 1,
                    )
                }
                Spacer(Modifier.weight(1f))
                // 海报墙的主入口：收起面板，把队列铺成墙
                IconButton(
                    onClick = { onDismiss(); actions.openPosterWall() },
                    modifier = Modifier.tvFocusRing(CircleShape),
                    enabled = state.queue.isNotEmpty(),
                ) {
                    Icon(Icons.Filled.GridView, "海报墙")
                }
                IconButton(
                    onClick = { actions.clearQueue(); onDismiss() },
                    modifier = Modifier.tvFocusRing(CircleShape),
                    enabled = state.queue.isNotEmpty(),
                ) {
                    Icon(Icons.Filled.DeleteSweep, "清空播放队列")
                }
            }
            if (tv) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { editing = true },
                        modifier = Modifier.tvFocusRing(CircleShape),
                        enabled = canEdit,
                    ) {
                        Icon(Icons.Filled.Edit, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("编辑队列")
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 正在放的这首下面一行「切歌过渡」：开关就是总开关，下面一行写这次会怎么接（下一首预载好之前写方式本身）。
        // 顶上那排按钮已经放满，不往里塞；这一行和队列连成一组，后面的歌往后挪一格
        val upcoming by CrossfadeStatus.upcoming.collectAsState()
        val mixLine = CrossfadeStatus.queueLine(
            enabled = state.crossfadeEnabled,
            mode = state.crossfadeMode,
            seconds = state.crossfadeSeconds,
            upcoming = upcoming?.takeIf { it.fromKey == state.current?.key },
        )
        val showMix = currentIndex >= 0 && !editing
        val head = if (showMix) currentIndex + 1 else state.queue.size
        val rowCount = state.queue.size + if (showMix) 1 else 0
        val queueEntry: @Composable (Int, Song, Modifier) -> Unit = { index, song, rowModifier ->
            val playing = index == currentIndex
            val local = localCopies(song)
            val recommendedBy = song.extra[AggregateFeedMetadata.PROVIDER]?.let { id ->
                val provider = providerNames[id] ?: id
                val mode = song.extra[AggregateFeedMetadata.NAME].orEmpty()
                listOf(provider, mode).filter { it.isNotBlank() }.joinToString(" · ")
            }
            val subtitle = listOfNotNull(
                recommendedBy?.let { "推荐：$it" },
                (if (local != null) localSubtitle(song, local) else song.displayArtist).takeIf { it.isNotBlank() },
            ).joinToString(" · ")
            if (editing) {
                val removable = !playing
                val key = queueKeys[index]
                val focus = remember(key) { FocusRequester() }
                if (removable) {
                    DisposableEffect(key) {
                        editRowFocus[key] = focus
                        onDispose { editRowFocus.remove(key) }
                    }
                }
                if (removable) {
                    SongRow(
                        title = song.title,
                        subtitle = subtitle,
                        cover = song.cover,
                        index = index,
                        count = state.queue.size,
                        onClick = { removeQueueEntry(index, song) },
                        modifier = rowModifier.focusRequester(focus),
                        dimmed = local?.gone == true,
                        badges = local?.let { copy -> { LocalSongBadge(copy) } },
                        trailing = {
                            Icon(
                                Icons.Filled.RemoveCircleOutline,
                                "移出「${song.title}」",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                    )
                } else {
                    ListRow(
                        title = song.title,
                        summary = subtitle,
                        index = index,
                        count = state.queue.size,
                        onClick = null,
                        modifier = rowModifier.then(Modifier.semantics { stateDescription = "正在播放" }),
                        leading = { Cover(song.cover, song.title, 48.dp, corner = 12.dp) },
                        trailing = {
                            if (song.duration > 0) {
                                Text(formatTime(song.duration * 1000L), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        },
                        selected = true,
                        showChevron = false,
                    )
                }
            } else {
                SongRow(
                    title = song.title,
                    subtitle = subtitle,
                    modifier = rowModifier.then(if (playing) Modifier.focusRequester(currentFocus) else Modifier),
                    cover = song.cover,
                    index = if (showMix && index > currentIndex) index + 1 else index,
                    count = rowCount,
                    onClick = { if (!unplayable.intercept(song, local)) actions.playQueueIndex(index) },
                    playing = playing,
                    dimmed = local?.gone == true,
                    badges = local?.let { copy -> { LocalSongBadge(copy) } },
                    trailing = {
                        if (playing) {
                            // “正在播放”由 SongRow 的状态读出，这里只是装饰
                            Icon(Icons.Filled.Equalizer, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                        } else if (song.duration > 0) {
                            Text(formatTime(song.duration * 1000L), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    // 左滑「移出」= 移出播放队列，撤销插回原位置；正在放的这首不能移
                    swipe = rememberRowSwipe(
                        song,
                        state.queue,
                        delete = if (playing) {
                            null
                        } else {
                            SwipeDelete("移出", "移出播放队列") { removeQueueEntry(index, song) }
                        },
                    ),
                )
            }
        }
        CompositionLocalProvider(LocalSwipeNotifier provides sheetNotifier) {
        Box {
        LazyColumn(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                // 面板是单独窗口，外壳 NavHost 上那个收不到：这里再挂一次，一滚就收起开着的行
                .then(if (swipeScroll != null) Modifier.nestedScroll(swipeScroll) else Modifier),
            state = list,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(
                state.queue.subList(0, head),
                key = { index, _ -> queueKeys[index] },
                contentType = { _, _ -> "queue" },
            ) { index, song -> queueEntry(index, song, Modifier) }
            if (showMix) {
                item(key = QUEUE_CROSSFADE_KEY, contentType = "crossfade") {
                    // 电视上遥控器上下键停到这一行，确认键切换开关（整行可点，焦点描边和歌曲行一样）
                    SwitchRow(
                        title = mixLine.title,
                        checked = mixLine.on,
                        onCheckedChange = { actions.setCrossfadeFromQueue(it) },
                        index = currentIndex + 1,
                        count = rowCount,
                        summary = mixLine.summary,
                        icon = Icons.Filled.AutoAwesome,
                    )
                }
            }
            itemsIndexed(
                state.queue.subList(head, state.queue.size),
                key = { index, _ -> queueKeys[head + index] },
                contentType = { _, _ -> "queue" },
            ) { index, song ->
                // 只让推荐尾部进出时淡变，不移动正在播放或手动排好的歌曲。
                val animation = if (!reduceMotion && AggregateFeedMetadata.SESSION in song.extra) {
                    Modifier.animateItem(fadeInSpec = tween(220), placementSpec = null, fadeOutSpec = tween(140))
                } else Modifier
                queueEntry(head + index, song, animation)
            }
        }
        SnackbarHost(sheetSnackbar, Modifier.align(Alignment.BottomCenter))
        }
        }
    }
    // 放不了的本地歌：面板只给“找一首平台版本”（移出队列在电视编辑模式或行上左滑）
    LocalUnplayableSheets(host = unplayable)
}

/** 播放队列里「切歌过渡」那一行的列表 key：和歌曲 key（来源:id）不会撞。 */
private const val QUEUE_CROSSFADE_KEY = "#crossfade"

/**
 * 定时关闭：15 / 30 / 45 / 60 分钟，或播完当前歌曲再停；结束前 30 秒淡出。
 * 计时在 PlaybackService 里，后台和锁屏都有效。
 */
@Composable
fun SleepTimerSheet(state: MusicUiState, sleep: SleepTimerState, actions: MusicActions, onDismiss: () -> Unit) {
    val options = listOf(15, 30, 45, 60)
    var minutes by rememberSaveable { mutableIntStateOf(30) }
    var afterCurrent by rememberSaveable { mutableIntStateOf(if (sleep.endOfTrack) 1 else 0) }
    val remaining = rememberSleepRemaining(sleep)
    // 倒计时每秒变一次：交给标题的 provider，只有标题文字重组
    val active = sleep.active
    AdaptiveSheet(
        onDismiss = onDismiss,
        title = "定时关闭",
        subtitle = if (active) "" else "到点前 30 秒音量逐渐变小，然后暂停",
        subtitleProvider = if (active) {
            { if (sleep.endOfTrack) "当前歌曲播完后暂停" else "还剩 ${formatClock(remaining.value)}，到点前 30 秒音量逐渐变小" }
        } else {
            null
        },
    ) {
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ConnectedToggleGroup(
                options = options,
                selected = if (afterCurrent == 1) null else minutes,
                onSelect = { minutes = it; afterCurrent = 0 },
                label = { "$it 分钟" },
                modifier = Modifier.fillMaxWidth(),
            )
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                SwitchRow(
                    title = "播完当前歌曲再停止",
                    checked = afterCurrent == 1,
                    onCheckedChange = { afterCurrent = if (it) 1 else 0 },
                    index = 0,
                    count = 2,
                )
                SwitchRow(
                    title = "结束时淡出",
                    summary = "最后 30 秒逐渐降低音量",
                    checked = state.sleepFade,
                    onCheckedChange = actions::setSleepFade,
                    index = 1,
                    count = 2,
                    enabled = afterCurrent == 0,
                )
            }
            Button(
                onClick = {
                    if (afterCurrent == 1) actions.sleepAfterCurrent() else actions.startSleepTimer(minutes)
                    onDismiss()
                },
                modifier = Modifier.fillMaxWidth().height(56.dp).tvFocusRing(RoundedCornerShape(28.dp)),
            ) {
                Icon(Icons.Filled.Bedtime, null)
                Spacer(Modifier.width(8.dp))
                Text(
                    when {
                        afterCurrent == 1 -> "播完这首后停止"
                        sleep.active -> "重新定时 $minutes 分钟"
                        else -> "开始定时"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (sleep.active) {
                TextButton(
                    onClick = { actions.cancelSleepTimer(); onDismiss() },
                    modifier = Modifier.fillMaxWidth().tvFocusRing(CircleShape),
                ) { Text("取消定时") }
            }
        }
    }
}

/** 播放队列顶上两个模式键的内边距：比默认的 24dp 收紧，一行放得下海报墙和清空。 */
private val QueueModePadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
