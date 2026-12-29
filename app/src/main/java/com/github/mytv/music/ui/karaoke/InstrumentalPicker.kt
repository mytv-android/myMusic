package com.github.mytv.music.ui.karaoke

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.Song
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.KaraokeSources
import com.github.mytv.music.playback.karaoke.KaraokeState
import com.github.mytv.music.playback.karaoke.PickFailure
import com.github.mytv.music.playback.karaoke.PickerRow
import com.github.mytv.music.playback.karaoke.PickerState
import com.github.mytv.music.playback.karaoke.PickerTab
import com.github.mytv.music.playback.karaoke.SourceState
import com.github.mytv.music.ui.ConfirmDialog
import com.github.mytv.music.ui.charts.TvDefaultFocus
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.CollectionSearchField
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.PlatformBadges
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.components.SongRow
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.tvFieldFocusExit
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.formatDuration
import kotlinx.coroutines.delay

/** 改完关键词停这么久再搜：电视上语音输入、手机上打字都不会每个字搜一次。 */
private const val SEARCH_DEBOUNCE_MS = 600L

/**
 * 选伴奏：伴唱面板里「平台伴奏版」点进来，叠在伴唱面板上，关掉回到伴唱面板。
 *
 * 最上面「自动查找」（打勾 = 正在用自动找到的那版；点了清掉手动选择重新找），下面搜索框预填「歌名 伴奏」，
 * 再下面「全网 · 我的歌单」两档：全网和应用内搜索页同一个聚合搜索（同一首在几个平台都有就合成一行，
 * 歌手前面是平台标）；我的歌单在自建、导入 / 绑定的平台歌单、我的收藏和本地音乐里找，歌手后面接所在歌单。
 * 认得出是伴奏版的排在「伴奏版」下，其余在「其它版本」。点一行就取来对齐，行尾转圈；对上了打勾、换上，
 * 对不上弹框问换一个还是直接放这一版。
 */
@Composable
fun InstrumentalPicker(song: Song, onDismiss: () -> Unit) {
    val picker by KaraokeSources.picker.collectAsState()
    val karaoke by Karaoke.state.collectAsState()
    var query by rememberSaveable(song.key) { mutableStateOf(KaraokeSources.autoQuery(song)) }
    var opened by remember { mutableStateOf(false) }
    var autoDialog by remember { mutableStateOf(false) }
    var autoDialogQuery by remember { mutableStateOf("") }
    LaunchedEffect(song.key) {
        // 面板开着时换了歌：跟着关
        if (opened) {
            onDismiss()
        } else {
            KaraokeSources.openPicker(song)
            opened = true
        }
    }
    LaunchedEffect(opened, picker.mediaId) {
        // 读最新值：收集到的状态可能比 openPicker 晚一帧，拿它判断会一打开就关掉
        if (opened && KaraokeSources.picker.value.mediaId != song.key) onDismiss()
    }
    DisposableEffect(Unit) { onDispose { KaraokeSources.closePicker() } }
    LaunchedEffect(query) {
        delay(SEARCH_DEBOUNCE_MS)
        if (query != KaraokeSources.picker.value.query) KaraokeSources.searchPicker(query)
    }
    val firstResult = remember { FocusRequester() }
    val cookies = remember { KaraokeSources.cookies() }
    AdaptiveSheet(
        onDismiss = onDismiss,
        title = "选伴奏",
        subtitle = listOf(song.name, song.artist, formatDuration(song.duration)).filter { it.isNotBlank() }.joinToString(" · "),
    ) {
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f, fill = false),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            item(key = "auto") { AutoRow(picker, karaoke, song) }
            item(key = "autoQuery") {
                AutoQueryRow(picker) {
                    autoDialogQuery = picker.autoQuery
                    autoDialog = true
                }
            }
            item(key = "field") {
                CollectionSearchField(
                    query = query,
                    onQueryChange = { query = it },
                    modifier = Modifier.padding(top = 12.dp),
                    placeholder = "搜伴奏",
                )
            }
            item(key = "tabs") {
                ConnectedToggleGroup(
                    options = PickerTab.entries,
                    selected = picker.tab,
                    onSelect = KaraokeSources::setPickerTab,
                    label = { if (it == PickerTab.Net) "全网" else "我的歌单" },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
            }
            val accompaniments = picker.results.filter { it.accompaniment }
            val others = picker.results.filterNot { it.accompaniment }
            if (accompaniments.isNotEmpty() || picker.searching) {
                item(key = "label:acc") {
                    SectionLabel("伴奏版") {
                        if (picker.searching) LoadingIndicator(Modifier.size(24.dp))
                    }
                }
                resultRows(accompaniments, picker, cookies, firstResult, first = true)
            }
            if (others.isNotEmpty()) {
                item(key = "label:other") { SectionLabel("其它版本") }
                resultRows(others, picker, cookies, firstResult, first = accompaniments.isEmpty())
            }
            if (picker.results.isEmpty() && !picker.searching && query.isNotBlank()) {
                item(key = "empty") {
                    Text(
                        if (picker.tab == PickerTab.Mine) "歌单和本地音乐里没有" else "没有搜到",
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
        }
        // 电视：焦点落在第一条结果上（关键词已经预填并搜好，不用打字）；换关键词搜回来再落一次
        if (picker.results.isNotEmpty()) TvDefaultFocus(firstResult, key = picker.query + picker.tab)
    }
    picker.mismatch?.let {
        ConfirmDialog(
            title = "这版对不上原曲",
            message = "编曲或剪辑和原曲不一样，跟不上原曲的时间线。直接放的话人声只能原唱、伴奏两档切换，歌词也可能对不齐。",
            confirmLabel = "直接放这一版",
            onConfirm = KaraokeSources::playDirect,
            onDismiss = KaraokeSources::dismissMismatch,
            dismissLabel = "换一个",
        )
    }
    if (autoDialog) {
        AppAlertDialog(
            onDismissRequest = { autoDialog = false },
            title = { Text("自动查找关键词", style = MaterialTheme.typography.titleLarge) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "开启伴唱、进入 K 歌或换歌时自动找伴奏：先用酷狗的官方伴奏，再在我的歌单和本地音乐里找，最后按这个词全网搜索。歌单和全网找到的要同名、同歌手、时长差不超过 2 秒，对齐成功才会用。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = autoDialogQuery,
                        onValueChange = { autoDialogQuery = it },
                        modifier = Modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(4.dp)),
                        singleLine = true,
                        placeholder = { Text(KaraokeSources.defaultQuery(song), maxLines = 1) },
                        leadingIcon = { Icon(Icons.Filled.Search, null) },
                    )
                    if (picker.autoQueryCustom) {
                        TextButton(
                            onClick = {
                                query = KaraokeSources.defaultQuery(song)
                                KaraokeSources.saveAutoQuery(song, "")
                                autoDialog = false
                            },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                        ) { Text("恢复默认关键词") }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val next = autoDialogQuery.trim().ifBlank { KaraokeSources.defaultQuery(song) }
                        query = next
                        KaraokeSources.saveAutoQuery(song, next)
                        autoDialog = false
                    },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                ) { Text("保存并重新查找") }
            },
            dismissButton = {
                TextButton(
                    onClick = { autoDialog = false },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                ) { Text("取消") }
            },
        )
    }
}

/** 自动查找关键词：行上显示当前用的词和是否自定义，点了弹框改，按歌记住。 */
@Composable
private fun AutoQueryRow(picker: PickerState, onEdit: () -> Unit) {
    ListRow(
        title = "自动查找关键词",
        index = 0,
        count = 1,
        onClick = onEdit,
        icon = Icons.Filled.Search,
        // 关键词跟着歌名走，可能很长：不限宽会先把标题挤成一字一行，所以最多分到标题一半的宽度、单行省略
        trailing = {
            Text(
                picker.autoQuery,
                modifier = Modifier.weight(0.5f, fill = false),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
            )
            Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        },
    )
}

/** 「自动查找」：正在用自动找到的那版时打勾，否则行尾写自动查找的结果。 */
@Composable
private fun AutoRow(picker: PickerState, karaoke: KaraokeState, song: Song) {
    val current = karaoke.mediaId == song.key
    // 没手动选过时，平台伴奏版的状态就是自动查找的状态
    val state = if (picker.chosen == null && current && karaoke.instrumental.state != SourceState.Idle) {
        karaoke.instrumental.state
    } else {
        picker.auto
    }
    val inUse = picker.chosen == null && current && state == SourceState.Ready &&
        karaoke.active == AccompanimentSource.Instrumental
    ListRow(
        title = "自动查找",
        index = 0,
        count = 1,
        onClick = KaraokeSources::useAuto,
        icon = Icons.Filled.Sync,
        selected = inUse,
        value = if (inUse) {
            ""
        } else {
            when (state) {
                SourceState.Working -> "查找中"
                SourceState.Ready -> "已找到"
                SourceState.Unavailable -> "没找到"
                SourceState.Failed -> "没对上"
                else -> ""
            }
        },
        showChevron = false,
        trailing = if (inUse) ({ Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary) }) else null,
    )
}

/** 一组结果行；[first] 的第一行挂电视默认焦点。 */
private fun LazyListScope.resultRows(
    rows: List<PickerRow>,
    picker: PickerState,
    cookies: Map<String, String>,
    firstResult: FocusRequester,
    first: Boolean,
) {
    itemsIndexed(rows, key = { _, row -> "r:" + row.key }) { index, row ->
        ResultRow(
            row = row,
            picker = picker,
            cookies = cookies,
            index = index,
            count = rows.size,
            modifier = if (first && index == 0) Modifier.focusRequester(firstResult) else Modifier,
        )
    }
}

/**
 * 一条结果，照搜索页的歌曲行：封面、歌名，第二行全网是平台标 + 歌手，我的歌单是「歌手 · 所在歌单」；
 * 行尾是时长 / 对齐中 / 打勾 / 对不上 / 取不到。
 */
@Composable
private fun ResultRow(
    row: PickerRow,
    picker: PickerState,
    cookies: Map<String, String>,
    index: Int,
    count: Int,
    modifier: Modifier = Modifier,
) {
    val busy = picker.busy == row.key
    val chosen = row.has(picker.chosen) && !busy
    val failure = picker.failed[row.key]?.takeIf { !busy }
    val track = row.track
    val badges: (@Composable RowScope.() -> Unit)? = track?.let { { PlatformBadges(it, cookies, max = 3) } }
    SongRow(
        title = row.title,
        subtitle = if (track != null) {
            row.artist
        } else {
            listOf(row.artist, row.lists.joinToString("、")).filter { it.isNotBlank() }.joinToString(" · ")
        },
        cover = row.cover,
        index = index,
        count = count,
        onClick = { KaraokeSources.pick(row) },
        modifier = modifier.padding(bottom = SegmentGap).alpha(if (failure != null) 0.5f else 1f),
        badges = badges,
        container = if (chosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    busy -> {
                        Text("对齐中", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LoadingIndicator(Modifier.size(32.dp))
                    }
                    chosen -> Icon(Icons.Filled.Check, "正在用", tint = MaterialTheme.colorScheme.primary)
                    failure != null -> Text(
                        if (failure == PickFailure.Mismatch) "对不上" else "取不到",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Text(
                        formatDuration(row.duration),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
}
