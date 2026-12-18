package com.github.mytv.music.ui.karaoke

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.Song
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.KaraokeSources
import com.github.mytv.music.playback.karaoke.KaraokeState
import com.github.mytv.music.playback.karaoke.PickFailure
import com.github.mytv.music.playback.karaoke.PickerState
import com.github.mytv.music.playback.karaoke.SourceState
import com.github.mytv.music.ui.ConfirmDialog
import com.github.mytv.music.ui.charts.TvDefaultFocus
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.CollectionSearchField
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.ProviderIcon
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.formatDuration
import kotlinx.coroutines.delay

/** 改完关键词停这么久再搜：电视上语音输入、手机上打字都不会每个字搜一次。 */
private const val SEARCH_DEBOUNCE_MS = 600L

/**
 * 选伴奏：伴唱面板里「平台伴奏版」点进来，叠在伴唱面板上，关掉回到伴唱面板。
 *
 * 最上面「自动查找」（打勾 = 正在用自动找到的那版；点了清掉手动选择重新找），下面搜索框预填「歌名 伴奏」，
 * 结果是当前平台加全部能搜的平台：自动认得出的伴奏版在前，其余按和原曲的时长差排，行尾写时长。
 * 点一行就取来对齐，行尾转圈；对上了打勾、换上，对不上弹框问换一个还是直接放这一版。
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
            item(key = "label") {
                SectionLabel("搜索结果", Modifier.padding(top = 0.dp)) {
                    if (picker.searching) LoadingIndicator(Modifier.size(24.dp))
                }
            }
            if (picker.results.isEmpty() && !picker.searching && query.isNotBlank()) {
                item(key = "empty") {
                    Text(
                        "没有搜到",
                        Modifier.fillMaxWidth().padding(vertical = 24.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
                }
            }
            itemsIndexed(picker.results, key = { _, item -> "r:" + item.key }) { index, candidate ->
                ResultRow(
                    candidate = candidate,
                    picker = picker,
                    index = index,
                    count = picker.results.size,
                    modifier = Modifier
                        .padding(bottom = SegmentGap)
                        .then(if (index == 0) Modifier.focusRequester(firstResult) else Modifier),
                )
            }
        }
        // 电视：焦点落在第一条结果上（关键词已经预填并搜好，不用打字）；换关键词搜回来再落一次
        if (picker.results.isNotEmpty()) TvDefaultFocus(firstResult, key = picker.query)
    }
    picker.mismatch?.let {
        ConfirmDialog(
            title = "这版对不上原曲",
            message = "编曲或剪辑和原曲不一样，减不出干净的人声。直接放这一版的话，人声比例不能调，也没有音准线和打分。",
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
                        "开启伴唱、进入 K 歌或换歌时会自动查找平台伴奏版：按这个词在已启用的平台里搜索，最多试 3 个平台；要求同名、同歌手、时长差不超过 2 秒，对齐成功才会用。",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    OutlinedTextField(
                        value = autoDialogQuery,
                        onValueChange = { autoDialogQuery = it },
                        modifier = Modifier.fillMaxWidth().tvFocusRing(RoundedCornerShape(4.dp)),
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
        value = picker.autoQuery,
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

/** 一条结果：平台图标、歌名、歌手，行尾是时长 / 对齐中 / 打勾 / 对不上。 */
@Composable
private fun ResultRow(candidate: Song, picker: PickerState, index: Int, count: Int, modifier: Modifier = Modifier) {
    val busy = picker.busy == candidate.key
    val chosen = picker.chosen == candidate.key && !busy
    val failure = picker.failed[candidate.key]?.takeIf { !busy }
    ListRow(
        title = candidate.title,
        index = index,
        count = count,
        onClick = { KaraokeSources.pick(candidate) },
        modifier = modifier.alpha(if (failure != null) 0.5f else 1f),
        summary = candidate.artist,
        selected = chosen,
        singleLine = true,
        showChevron = false,
        leading = { ProviderIcon(id = candidate.source, size = 40.dp, active = chosen) },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    busy -> {
                        Text("对齐中", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LoadingIndicator(Modifier.size(32.dp))
                    }
                    chosen -> Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
                    failure != null -> Text(
                        if (failure == PickFailure.Mismatch) "对不上" else "取不到",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    else -> Text(
                        formatDuration(candidate.duration),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
    )
}
