package com.github.mytv.music.ui.library

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.github.mytv.music.data.local.DownloadExport
import com.github.mytv.music.data.local.LOCAL_SOURCE
import com.github.mytv.music.data.DOWNLOAD_DONE
import com.github.mytv.music.data.DOWNLOAD_FAILED
import com.github.mytv.music.data.DownloadRecord
import com.github.mytv.music.data.SavedSong
import com.github.mytv.music.data.Song
import com.github.mytv.music.ui.ConfirmDialog
import com.github.mytv.music.ui.EmptyState
import com.github.mytv.music.ui.LocalPlaylistSummary
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.PlaylistPickerSheet
import com.github.mytv.music.ui.TrackActionsSheet
import com.github.mytv.music.ui.adaptive.FoldRow
import com.github.mytv.music.ui.adaptive.LocalFoldPane
import com.github.mytv.music.ui.adaptive.bottom
import com.github.mytv.music.ui.adaptive.top
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.FilledTonalButton
import com.github.mytv.music.ui.components.FilterChip
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.PageScaffold
import com.github.mytv.music.ui.components.PinnedAboveList
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.components.SelectionBar
import com.github.mytv.music.ui.components.SelectionMenu
import com.github.mytv.music.ui.components.SelectionPredictiveBack
import com.github.mytv.music.ui.components.SelectionState
import com.github.mytv.music.ui.components.SkeletonRows
import com.github.mytv.music.ui.components.SongRow
import com.github.mytv.music.ui.components.SwipeDelete
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.rememberRowSwipe
import com.github.mytv.music.ui.components.selectionBackPreview
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.local.LocalSongBadge
import com.github.mytv.music.ui.local.LocalUnplayableSheets
import com.github.mytv.music.ui.local.localSubtitle
import com.github.mytv.music.ui.local.rememberLocalCopies
import com.github.mytv.music.ui.local.rememberLocalDisplay
import com.github.mytv.music.ui.local.rememberLocalUnplayableHost
import com.github.mytv.music.ui.formatBytes
import com.github.mytv.music.ui.relativeTime
import com.github.mytv.music.ui.song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// ======================= 喜欢 =======================

private enum class FavFilter(val label: String) { All("全部"), Downloaded("已下载"), Playable("可播放"), Recent("最近添加") }

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FavoritesScreen(
    state: MusicUiState,
    favorites: List<SavedSong>,
    downloads: List<DownloadRecord>,
    playlists: List<LocalPlaylistSummary>,
    actions: MusicActions,
    onBack: () -> Unit,
    onBrowse: () -> Unit,
) {
    val window = LocalAppWindow.current
    // 本地歌：显示本机音乐库现在的信息，并标出这台设备上有没有文件
    val localDisplay = rememberLocalDisplay()
    val localCopies = rememberLocalCopies()
    // 哪里都放不了的本地歌：点了打开“只在 X 上”面板（设计稿第 ⑧ 张）
    val unplayable = rememberLocalUnplayableHost()
    val undo = rememberUndo()
    val settled = rememberSettled()
    val playFocus = remember { FocusRequester() }
    var filter by rememberSaveable { mutableStateOf(FavFilter.All) }
    var actionSong by remember { mutableStateOf<Song?>(null) }
    // 收藏列表的 payload 是 JSON；解码放后台，别在组合里逐条 parse
    val all by produceState(initialValue = emptyList<Pair<SavedSong, Song>>(), favorites) {
        value = withContext(Dispatchers.IO) { favorites.map { it to it.song() } }
    }
    val downloaded = remember(downloads) { downloads.filter { it.state == DOWNLOAD_DONE }.map { it.key }.toSet() }
    val shown = remember(all, filter, downloaded) {
        val weekAgo = System.currentTimeMillis() - 7L * 24 * 60 * 60 * 1000
        when (filter) {
            FavFilter.All -> all
            FavFilter.Downloaded -> all.filter { it.second.key in downloaded }
            FavFilter.Playable -> all.filter { !it.second.isInvalid && !it.second.isVip }
            FavFilter.Recent -> all.filter { it.first.updatedAt >= weekAgo }
        }
    }
    val songs = remember(shown) { shown.map { it.second } }
    val order = remember(songs) { songs.map { it.key } }
    // 摘要按输入缓存：不在每次重组时重新遍历收藏或计算已下载数量
    val latest = remember(favorites) { favorites.maxOfOrNull { it.updatedAt } ?: 0L }
    val downloadedCount = remember(all, downloaded) { all.count { it.second.key in downloaded } }
    val unfavorite: (Song) -> Unit = { song ->
        val removal = actions.removeFavorite(song)
        undo.show("已取消收藏“${song.title}”") { actions.undoFavorite(removal) }
    }
    TvDefaultFocus(playFocus, favorites.isEmpty())

    val selection = remember { SelectionState() }
    LaunchedEffect(filter) { selection.exit() }
    SelectionPredictiveBack(selection)
    var pickerOpen by remember { mutableStateOf(false) }
    val selectedPairs = { shown.filter { it.second.key in selection.selected } }
    val selectedSongs = { selectedPairs().map { it.second } }

    val head: LazyListScope.() -> Unit = {
        item(key = "hero", contentType = "hero") {
            FavoritesHero(favorites.size, latest, downloadedCount)
        }
        if (selection.active) {
            stickyHeader(key = "selection", contentType = "actions") {
                SelectionBar(
                    selection = selection,
                    orderedKeys = order,
                    onPlay = {
                        val picked = selectedSongs()
                        if (picked.isNotEmpty()) actions.play(picked.first(), picked)
                    },
                    onPlayNext = { actions.playSongsNext(selectedSongs()) },
                    onAddTo = { pickerOpen = true },
                    onSaveCovers = { actions.saveCovers(selectedSongs()) },
                    onRemove = {
                        val pairs = selectedPairs()
                        pairs.forEach { (_, song) -> actions.favorite(song) }
                        undo.show("已取消收藏 ${pairs.size} 首") { actions.restoreSaved(pairs.map { it.first }) }
                        selection.exit()
                    },
                    removeLabel = "取消收藏",
                    onExit = { selection.exit() },
                    modifier = Modifier.selectionBackPreview(selection),
                )
            }
        } else {
            item(key = "buttons", contentType = "actions") {
                PlayShuffleRow(
                    enabled = songs.isNotEmpty(),
                    onPlay = { actions.play(songs.first(), songs) },
                    onShuffle = { val list = songs.shuffled(); actions.play(list.first(), list) },
                    playModifier = Modifier.focusRequester(playFocus),
                )
            }
            item(key = "filters", contentType = "filters") {
                FilterRow(FavFilter.entries, filter, { it.label }) { filter = it }
            }
        }
    }
    val list: LazyListScope.() -> Unit = {
        if (shown.isEmpty() && favorites.isNotEmpty()) {
            item(key = "noMatch", contentType = "empty") {
                Text(
                    "没有符合“${filter.label}”的歌曲",
                    Modifier.padding(vertical = 24.dp, horizontal = 4.dp),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        itemsIndexed(
            shown,
            key = { _, it -> "fav:${it.first.key}" },
            contentType = { _, _ -> "song" },
        ) { index, (_, song) ->
            val picking = selection.active
            val isSelected = picking && song.key in selection.selected
            val display = localDisplay(song)
            val local = localCopies(song)
            val rowSwipe = rememberRowSwipe(
                song,
                songs,
                delete = SwipeDelete("取消收藏", "取消收藏", sameAsUnfavorite = true) { unfavorite(song) },
            )
            SongRow(
                title = display.title,
                subtitle = if (local != null) localSubtitle(display, local) else listOf(song.artist, sourceLabel(song)).filter { it.isNotBlank() }.joinToString(" · "),
                cover = display.cover,
                index = index,
                count = shown.size,
                onClick = {
                    if (picking) selection.tap(song.key, order)
                    else if (!unplayable.intercept(song, local)) actions.play(song, songs)
                },
                selection = selection,
                selectionKey = song.key,
                container = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                playing = state.current?.key == song.key,
                dimmed = local?.gone == true,
                badges = local?.let { copy -> { LocalSongBadge(copy) } },
                trailing = when {
                    picking -> ({
                        Icon(
                            if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            contentDescription = if (isSelected) "取消选择“${song.title}”" else "选择“${song.title}”",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    })
                    else -> ({
                        IconButton(onClick = { unfavorite(song) }, modifier = Modifier.tvFocusRing(CircleShape)) {
                            Icon(Icons.Filled.Favorite, "取消收藏“${song.title}”", tint = MaterialTheme.colorScheme.primary)
                        }
                    })
                },
                onMore = if (picking) null else ({ actionSong = song }),
                onLongClick = if (picking) null else ({ selection.enter(song.key) }),
                // 收藏里「删除」就是取消收藏（和行尾的心一样带撤销）；两个都露出来时只留一个
                swipe = if (picking) null else rowSwipe,
                // 行尾的心本身是按钮：悬停按钮插在它前面，不替换
                hoverReplacesTrailing = false,
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
        PageScaffold(
            title = "喜欢",
            subtitle = if (window.isTv) "${all.size} 首 · 只保存在本机" else "",
            onBack = onBack,
            actions = {
                if (!selection.active && songs.isNotEmpty()) SelectionMenu { selection.start() }
            },
        ) { padding ->
            when {
                favorites.isEmpty() && !settled -> SkeletonRows(6, Modifier.padding(padding).padding(horizontal = window.gutter))
                favorites.isEmpty() -> CenteredEmpty(padding, playFocus) {
                    EmptyState(
                        icon = Icons.Filled.Favorite,
                        title = "还没有收藏的歌曲",
                        message = "在播放页点亮爱心，或在歌曲菜单里收藏。收藏只保存在本机。",
                        actionLabel = "去榜单看看",
                        onAction = onBrowse,
                    )
                }
                window.twoPane -> TwoColumns(padding, if (window.isTv) 300.dp else 320.dp, head, list)
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = padding.withGutter(window.gutter),
                    verticalArrangement = Arrangement.spacedBy(SegmentGap),
                ) {
                    head()
                    item(key = "gap", contentType = "spacer") { Spacer(Modifier.height(8.dp)) }
                    list()
                }
            }
        }
    }

    LocalUnplayableSheets(
        host = unplayable,
        removeLabel = "取消收藏",
        removeSummary = "所有设备上都会取消",
        onRemove = unfavorite,
    )
    if (pickerOpen) {
        PlaylistPickerSheet(
            playlists = playlists,
            onPick = { id ->
                actions.addSongsToPlaylist(id, selectedSongs())
                selection.exit()
            },
            onCreate = { name ->
                actions.addSongsToNewPlaylist(name, selectedSongs())
                selection.exit()
            },
            onDismiss = { pickerOpen = false },
        )
    }
    actionSong?.let { song ->
        TrackActionsSheet(
            song = song,
            favorite = true,
            playlists = playlists,
            onToggleFavorite = { unfavorite(song); actionSong = null },
            onPlayNext = { actions.playSongNext(song) },
            onDownload = { actions.download(song) },
            onAddToPlaylist = { id -> actions.addSongToPlaylist(id, song) },
            onOpenSource = {
                actionSong = null
                actions.openSourceForSong(song, songs)
            },
            onRemoveFromPlaylist = null,
            onDismiss = { actionSong = null },
            onRematch = if (song.source == LOCAL_SOURCE) ({ actionSong = null; unplayable.rematch = song }) else null,
            onOpenArtist = { name -> actions.openArtistByName(name, song) },
            onOpenAlbum = { actions.openAlbumOf(song) },
            onCollect = { actions.collectOnPlatform(song) },
        )
    }
}

@Composable
private fun FavoritesHero(count: Int, latest: Long, downloaded: Int) {
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            HeartBadge(72.dp)
            Column {
                Text("$count 首", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold)
                Text(
                    listOfNotNull(
                        relativeTime(latest).takeIf { it.isNotBlank() }?.let { "最近一首：$it" },
                        "$downloaded 首已下载",
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

// ======================= 最近播放 =======================

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(
    state: MusicUiState,
    history: List<SavedSong>,
    favorites: List<SavedSong>,
    playlists: List<LocalPlaylistSummary>,
    actions: MusicActions,
    onBack: () -> Unit,
) {
    val window = LocalAppWindow.current
    // 本地歌：显示本机音乐库现在的信息，并标出这台设备上有没有文件
    val localDisplay = rememberLocalDisplay()
    val localCopies = rememberLocalCopies()
    // 哪里都放不了的本地歌：点了打开“只在 X 上”面板（设计稿第 ⑧ 张）
    val unplayable = rememberLocalUnplayableHost()
    val undo = rememberUndo()
    val settled = rememberSettled()
    val firstRow = remember { FocusRequester() }
    val headerBackFocus = remember { FocusRequester() }
    var actionItem by remember { mutableStateOf<Pair<SavedSong, Song>?>(null) }
    // 解码、日期分组和 today 计算都在既有后台流程里完成；列表重组不再重新分组
    val prepared by produceState(initialValue = HistoryPrepared.Empty, history) {
        value = withContext(Dispatchers.IO) { prepareHistory(history) }
    }
    val groups = prepared.groups
    val queue = prepared.queue
    val historyEmpty = history.isEmpty()
    TvDefaultFocus(if (historyEmpty) headerBackFocus else firstRow, historyEmpty)
    // 电视：删掉一条后焦点落到下一行，撤销后落回恢复的那条（first 是要等它从列表里消失的那条，为空就不用等；
    // second 是要落的那行）。面板关上时焦点先回到被删的那行，等列表刷新、那行没了再交过去，不然焦点跟着那行一起丢；
    // 按了“撤销”，提示条连同它的按钮一起消失，焦点会掉到导航栏上，等那条写回列表再拉回来
    var refocus by remember { mutableStateOf<Pair<String, String>?>(null) }
    val refocusRow = remember { FocusRequester() }
    if (window.isTv) {
        LaunchedEffect(refocus, prepared) {
            val (gone, target) = refocus ?: return@LaunchedEffect
            val keys = prepared.groups.flatMap { group -> group.items.map { it.first.key } }
            if (gone.isNotEmpty()) {
                if (gone in keys) return@LaunchedEffect
            } else if (target !in keys) {
                return@LaunchedEffect
            }
            if (target in keys) {
                // 等一帧让那一行挂上请求器再要焦点
                withFrameNanos { }
                runCatching { refocusRow.requestFocus() }
            }
            refocus = null
        }
    }
    val removeOne: (SavedSong, Song) -> Unit = { saved, song ->
        prepared.keyAfterRemoving(saved.key)?.let { next -> if (window.isTv) refocus = saved.key to next }
        actions.removePlayHistory(saved.key)
        undo.show("已从最近播放删除「${song.title}」") {
            actions.restoreSaved(listOf(saved))
            if (window.isTv) refocus = "" to saved.key
        }
    }

    val selection = remember { SelectionState() }
    SelectionPredictiveBack(selection)
    var pickerOpen by remember { mutableStateOf(false) }
    val order = remember(queue) { queue.map { it.key } }
    val selectedSongs = { queue.filter { it.key in selection.selected } }
    val selectedSaved = { selectedSongs().mapNotNull { song -> history.firstOrNull { it.key == song.key } } }
    val selectionHead: LazyListScope.() -> Unit = {
        if (selection.active) {
            stickyHeader(key = "selection", contentType = "actions") {
                SelectionBar(
                    selection = selection,
                    orderedKeys = order,
                    onPlay = {
                        val picked = selectedSongs()
                        if (picked.isNotEmpty()) actions.play(picked.first(), picked)
                    },
                    onPlayNext = { actions.playSongsNext(selectedSongs()) },
                    onAddTo = { pickerOpen = true },
                    onSaveCovers = { actions.saveCovers(selectedSongs()) },
                    onRemove = {
                        val saved = selectedSaved()
                        saved.forEach { actions.removePlayHistory(it.key) }
                        undo.show("已从最近播放删除 ${saved.size} 条") { actions.restoreSaved(saved) }
                        selection.exit()
                    },
                    removeLabel = "删除",
                    onExit = { selection.exit() },
                    modifier = Modifier.selectionBackPreview(selection),
                )
            }
        }
    }

    fun LazyListScope.group(label: String, items: List<Pair<SavedSong, Song>>, focusFirst: Boolean) {
        item(key = "day:$label", contentType = "header") { DayLabel(label) }
        itemsIndexed(
            items,
            key = { _, it -> "hist:${it.first.key}" },
            contentType = { _, _ -> "song" },
        ) { index, (saved, song) ->
            val picking = selection.active
            val isSelected = picking && saved.key in selection.selected
            val display = localDisplay(song)
            val local = localCopies(song)
            // 左滑「删除」= 删这条记录，和 ⋮ 面板里的「从最近播放删除」同一份（撤销按原时间写回）
            val rowSwipe = rememberRowSwipe(song, queue, delete = SwipeDelete("删除", "从最近播放删除") { removeOne(saved, song) })
            SongRow(
                title = display.title,
                subtitle = if (local != null) localSubtitle(display, local) else song.artist.ifBlank { song.album },
                cover = display.cover,
                index = index,
                count = items.size,
                onClick = {
                    if (picking) selection.tap(saved.key, order)
                    else if (!unplayable.intercept(song, local)) actions.play(song, queue)
                },
                selection = selection,
                selectionKey = saved.key,
                container = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .then(if (focusFirst && index == 0) Modifier.focusRequester(firstRow) else Modifier)
                    .then(if (refocus?.second == saved.key) Modifier.focusRequester(refocusRow) else Modifier),
                playing = state.current?.key == song.key,
                dimmed = local?.gone == true,
                badges = local?.let { copy -> { LocalSongBadge(copy) } },
                trailing = when {
                    picking -> ({
                        Icon(
                            if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            contentDescription = if (isSelected) "取消选择“${song.title}”" else "选择“${song.title}”",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    })
                    else -> ({
                        Text(
                            timeLabel(saved.updatedAt),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    })
                },
                onMore = if (picking) null else ({ actionItem = saved to song }),
                onLongClick = if (picking) null else ({ selection.enter(saved.key) }),
                swipe = if (picking) null else rowSwipe,
            )
        }
    }
    val note: LazyListScope.() -> Unit = {
        item(key = "note", contentType = "note") {
            Text(
                "只保存在本机，不会上传或同步。",
                Modifier.padding(start = 4.dp, bottom = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    Box(Modifier.fillMaxSize()) {
        PageScaffold(
            title = "最近播放",
            subtitle = if (window.isTv) "只保存在本机" else "",
            onBack = onBack,
            backFocus = if (historyEmpty) headerBackFocus else null,
            actions = {
                if (history.isNotEmpty() && !selection.active) {
                    TextButton(
                        onClick = {
                            val snapshot = history
                            actions.clearPlayHistory()
                            undo.show("已清除 ${snapshot.size} 条播放记录") { actions.restoreSaved(snapshot) }
                        },
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                    ) { Text("清除") }
                    SelectionMenu { selection.start() }
                }
            },
        ) { padding ->
            when {
                history.isEmpty() && !settled -> SkeletonRows(6, Modifier.padding(padding).padding(horizontal = window.gutter))
                history.isEmpty() -> CenteredEmpty(padding) {
                    EmptyState(
                        icon = Icons.Filled.History,
                        title = "还没有播放记录",
                        message = "播放过的歌曲会按日期保存在本机，不会上传到云端。",
                    )
                }
                // 两栏：今天（或最近的一天）在左，更早的在右
                window.twoPane -> TwoColumns(
                    padding,
                    if (window.isTv) 420.dp else 400.dp,
                    left = {
                        selectionHead()
                        note()
                        groups.firstOrNull()?.let { group(it.label, it.items, focusFirst = true) }
                    },
                    right = {
                        if (groups.size <= 1) {
                            item(key = "older", contentType = "header") { DayLabel("更早") }
                            item(key = "olderEmpty", contentType = "empty") {
                                Text(
                                    "更早的记录会显示在这里。",
                                    Modifier.padding(start = 4.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        groups.drop(1).forEach { group(it.label, it.items, focusFirst = false) }
                    },
                )
                else -> LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = padding.withGutter(window.gutter),
                    verticalArrangement = Arrangement.spacedBy(SegmentGap),
                ) {
                    selectionHead()
                    note()
                    groups.forEachIndexed { index, day -> group(day.label, day.items, focusFirst = index == 0) }
                }
            }
        }
    }

    if (pickerOpen) {
        PlaylistPickerSheet(
            playlists = playlists,
            onPick = { id ->
                actions.addSongsToPlaylist(id, selectedSongs())
                selection.exit()
            },
            onCreate = { name ->
                actions.addSongsToNewPlaylist(name, selectedSongs())
                selection.exit()
            },
            onDismiss = { pickerOpen = false },
        )
    }
    // 放不了的本地歌：面板里除了“找一首平台版本”，也能删掉这条记录
    LocalUnplayableSheets(
        host = unplayable,
        removeLabel = "从最近播放删除",
        removeSummary = "只删这台设备上的这条记录",
        onRemove = { song -> history.firstOrNull { it.key == song.key }?.let { removeOne(it, song) } },
    )
    actionItem?.let { (saved, song) ->
        TrackActionsSheet(
            song = song,
            favorite = favorites.any { it.key == song.key },
            playlists = playlists,
            onToggleFavorite = { actions.favorite(song) },
            onPlayNext = { actions.playSongNext(song) },
            onDownload = { actions.download(song) },
            onAddToPlaylist = { id -> actions.addSongToPlaylist(id, song) },
            onOpenSource = {
                actionItem = null
                actions.openSourceForSong(song, queue)
            },
            onRemoveFromPlaylist = null,
            onDismiss = { actionItem = null },
            onRematch = if (song.source == LOCAL_SOURCE) ({ actionItem = null; unplayable.rematch = song }) else null,
            onOpenArtist = { name -> actions.openArtistByName(name, song) },
            onOpenAlbum = { actions.openAlbumOf(song) },
            onCollect = { actions.collectOnPlatform(song) },
            // 删后底部出撤销条（按原时间写回），不弹确认
            onRemoveFromHistory = { removeOne(saved, song) },
        )
    }
}

// ======================= 下载 =======================

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(
    state: MusicUiState,
    downloads: List<DownloadRecord>,
    cacheBytes: Long,
    playlists: List<LocalPlaylistSummary>,
    actions: MusicActions,
    onBack: () -> Unit,
) {
    val window = LocalAppWindow.current
    val context = LocalContext.current
    val settled = rememberSettled()
    val firstRow = remember { FocusRequester() }
    val headerBackFocus = remember { FocusRequester() }
    var deleting by remember { mutableStateOf<DownloadRecord?>(null) }
    // 后台一次发布完整快照，避免新文件统计和旧解码列表交叉组合。
    // 已完成路径不变时复用文件探测；每次下载记录变化仍刷新剩余空间。
    val prepared by produceState(DownloadSnapshot(), downloads, context) {
        val previous = value
        value = withContext(Dispatchers.IO) {
            prepareDownloads(
                downloads,
                previous,
                readDisk = { path ->
                    val file = File(path)
                    DownloadDiskStat(file.length(), file.exists())
                },
                readFreeBytes = {
                    runCatching { (context.getExternalFilesDir("music") ?: context.filesDir).usableSpace }.getOrDefault(0L)
                },
            )
        }
    }
    val done = prepared.sections.done
    val doneSongs = remember(done) { done.map { it.song } }
    val active = prepared.sections.active
    val failed = prepared.sections.failed
    val freeBytes = prepared.freeBytes
    val doneBytes = prepared.sections.doneBytes
    val downloadsEmpty = downloads.isEmpty()
    TvDefaultFocus(if (downloadsEmpty) headerBackFocus else firstRow, downloadsEmpty)

    val selection = remember { SelectionState() }
    SelectionPredictiveBack(selection)
    var pickerOpen by remember { mutableStateOf(false) }
    var bulkDeleting by remember { mutableStateOf<List<DownloadRecord>?>(null) }
    val order = remember(doneSongs) { doneSongs.map { it.key } }
    val selectedItems = { done.filter { it.record.key in selection.selected } }
    val exportable = remember(done) { done.filter { !it.missing }.map { it.record } }
    var exportingAll by remember { mutableStateOf(false) }
    // 导出到公共 Download/myMusic：Android 10 起走 MediaStore 不要权限，9 及以下点导出时才申请
    var pendingExport by remember { mutableStateOf<List<DownloadRecord>?>(null) }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val pending = pendingExport
        pendingExport = null
        if (granted && pending != null) actions.exportDownloads(pending)
    }
    val export: (List<DownloadRecord>) -> Unit = { records ->
        if (Build.VERSION.SDK_INT >= 29 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        ) {
            actions.exportDownloads(records)
        } else {
            pendingExport = records
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    val summary: LazyListScope.() -> Unit = {
        if (selection.active) {
            stickyHeader(key = "selection", contentType = "actions") {
                SelectionBar(
                    selection = selection,
                    orderedKeys = order,
                    onPlay = { actions.playDownloads(selectedItems().map { it.record }) },
                    onPlayNext = { actions.playSongsNext(selectedItems().map { it.song }) },
                    onAddTo = { pickerOpen = true },
                    onSaveCovers = { actions.saveCovers(selectedItems().map { it.song }) },
                    onRemove = { bulkDeleting = selectedItems().map { it.record } },
                    removeLabel = "删除",
                    onExport = {
                        export(selectedItems().filter { !it.missing }.map { it.record })
                        selection.exit()
                    },
                    onExit = { selection.exit() },
                    modifier = Modifier.selectionBackPreview(selection),
                )
            }
        }
        item(key = "usage", contentType = "usage") { StorageCard(done.size, doneBytes, cacheBytes, freeBytes) }
        if (active.isNotEmpty()) {
            item(key = "activeHead", contentType = "header") { DayLabel("正在下载") }
            itemsIndexed(active, key = { _, it -> "active:${it.record.key}" }, contentType = { _, _ -> "download" }) { index, item ->
                SongRow(
                    title = item.song.title,
                    subtitle = "${item.song.artist.ifBlank { "未知歌手" }} · 正在下载",
                    cover = item.song.cover,
                    index = index,
                    count = active.size,
                    onClick = {},
                    trailing = { CircularProgressIndicator(Modifier.padding(end = 4.dp).size(24.dp), strokeWidth = 3.dp) },
                )
            }
        }
        if (failed.isNotEmpty()) {
            item(key = "failedHead", contentType = "header") { DayLabel("下载失败") }
            itemsIndexed(failed, key = { _, it -> "failed:${it.record.key}" }, contentType = { _, _ -> "download" }) { index, item ->
                SongRow(
                    title = item.song.title,
                    subtitle = listOf(
                        item.song.artist.ifBlank { "未知歌手" },
                        item.record.error.ifBlank { "下载失败" },
                        "点按重试",
                    ).joinToString(" · "),
                    cover = item.song.cover,
                    index = index,
                    count = failed.size,
                    // 失败记录点按直接重下；电视菜单键或行尾按钮删除这条记录
                    onClick = { if (!selection.active) actions.download(item.song) },
                    modifier = Modifier
                        .then(if (index == 0) Modifier.focusRequester(firstRow) else Modifier)
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown && event.key == Key.Menu) {
                                deleting = item.record
                                true
                            } else {
                                false
                            }
                        },
                    trailing = {
                        IconButton(onClick = { deleting = item.record }, modifier = Modifier.tvFocusRing(CircleShape)) {
                            Icon(Icons.Outlined.Delete, "删除“${item.song.title}”的下载记录", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                )
            }
        }
    }
    val doneList: LazyListScope.() -> Unit = {
        item(key = "doneHead", contentType = "header") { DayLabel("已下载") }
        if (done.isEmpty()) {
            item(key = "doneEmpty", contentType = "empty") {
                Text(
                    "下载完成的歌曲会出现在这里。",
                    Modifier.padding(start = 4.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        itemsIndexed(done, key = { _, it -> "done:${it.record.key}" }, contentType = { _, _ -> "download" }) { index, item ->
            val picking = selection.active
            val isSelected = picking && item.record.key in selection.selected
            // 显示磁盘上文件的真实后缀：记录里的 Song 可能是下载前的搜索元数据，
            // 平台标称无损、账号实际只拿到 mp3 时，两者会对不上。
            val fileExt = File(item.record.path).extension.uppercase().ifBlank { item.song.ext.uppercase() }
            val detail = if (item.missing) "文件已不存在" else listOf(fileExt, formatBytes(item.size))
                .filter { it.isNotBlank() }.joinToString(" · ")
            val rowSwipe = rememberRowSwipe(
                item.song,
                doneSongs,
                delete = SwipeDelete("删文件", "删除下载文件", icon = Icons.Outlined.Delete) { deleting = item.record },
            )
            SongRow(
                title = item.song.title,
                subtitle = listOf(item.song.artist, detail).filter { it.isNotBlank() }.joinToString(" · "),
                cover = item.song.cover,
                index = index,
                count = done.size,
                onClick = {
                    if (picking) selection.tap(item.record.key, order) else actions.playDownload(item.record)
                },
                selection = selection,
                selectionKey = item.record.key,
                container = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                // 电视：菜单键删除文件；其余设备用行尾的删除按钮
                modifier = Modifier
                    .then(if (index == 0 && failed.isEmpty()) Modifier.focusRequester(firstRow) else Modifier)
                    .onPreviewKeyEvent { event ->
                        if (!picking && event.type == KeyEventType.KeyDown && event.key == Key.Menu) {
                            deleting = item.record
                            true
                        } else {
                            false
                        }
                    },
                playing = state.current?.key == item.song.key,
                trailing = when {
                    picking -> ({
                        Icon(
                            if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            contentDescription = if (isSelected) "取消选择“${item.song.title}”" else "选择“${item.song.title}”",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    })
                    else -> ({
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (!item.missing) {
                                IconButton(onClick = { export(listOf(item.record)) }, modifier = Modifier.tvFocusRing(CircleShape)) {
                                    Icon(
                                        Icons.Filled.SaveAlt,
                                        "导出“${item.song.title}”到 Download/${DownloadExport.FOLDER}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            IconButton(onClick = { deleting = item.record }, modifier = Modifier.tvFocusRing(CircleShape)) {
                                Icon(Icons.Outlined.Delete, "删除“${item.song.title}”的下载文件", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    })
                },
                onLongClick = if (picking) null else ({ selection.enter(item.record.key) }),
                // 「删除」在下载里是删文件：和行尾按钮一样先弹确认框
                swipe = if (picking) null else rowSwipe,
                hoverReplacesTrailing = false,
            )
        }
    }

    PageScaffold(
        title = "下载",
        subtitle = if (window.isTv) "失败项点按重试，菜单键删除" else "",
        onBack = onBack,
        backFocus = if (downloadsEmpty) headerBackFocus else null,
        actions = {
            if (!selection.active && done.isNotEmpty()) {
                if (exportable.isNotEmpty()) {
                    IconButton(onClick = { exportingAll = true }, modifier = Modifier.tvFocusRing(CircleShape)) {
                        Icon(Icons.Filled.SaveAlt, "导出全部到 Download/${DownloadExport.FOLDER}")
                    }
                }
                SelectionMenu { selection.start() }
            }
        },
    ) { padding ->
        when {
            downloads.isEmpty() && !settled -> SkeletonRows(6, Modifier.padding(padding).padding(horizontal = window.gutter))
            downloads.isEmpty() -> CenteredEmpty(padding) {
                EmptyState(
                    icon = Icons.Filled.Download,
                    title = "还没有下载",
                    message = "在歌曲菜单里选择下载。下载的歌曲会优先作为本地音源，没网也能播放。",
                )
            }
            window.twoPane -> TwoColumns(padding, if (window.isTv) 340.dp else 360.dp, summary, doneList)
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = padding.withGutter(window.gutter),
                verticalArrangement = Arrangement.spacedBy(SegmentGap),
            ) {
                summary()
                doneList()
            }
        }
    }

    deleting?.let { record ->
        ConfirmDialog(
            title = if (record.state == DOWNLOAD_FAILED) "移除下载记录" else "删除下载文件",
            message = if (record.state == DOWNLOAD_FAILED) {
                "只移除这条失败记录，不影响收藏和歌单。"
            } else {
                "会删除本机上的音频、歌词和封面，不影响收藏和歌单。"
            },
            confirmLabel = "删除",
            danger = true,
            onConfirm = { actions.deleteDownload(record) },
            onDismiss = { deleting = null },
        )
    }
    bulkDeleting?.let { records ->
        ConfirmDialog(
            title = "删除下载文件",
            message = "会删除这 ${records.size} 首的音频文件和歌词，不影响收藏和歌单。",
            confirmLabel = "删除",
            danger = true,
            onConfirm = {
                records.forEach(actions::deleteDownload)
                selection.exit()
                bulkDeleting = null
            },
            onDismiss = { bulkDeleting = null },
        )
    }
    if (exportingAll) {
        ConfirmDialog(
            title = "导出到公共下载目录",
            message = "把这 ${exportable.size} 首（${formatBytes(doneBytes)}）复制一份到 Download/${DownloadExport.FOLDER}，" +
                "连同歌词和封面一起，方便别的播放器或电脑取用。会多占一份存储空间，应用内的下载保留。",
            confirmLabel = "导出",
            onConfirm = {
                export(exportable)
                exportingAll = false
            },
            onDismiss = { exportingAll = false },
        )
    }
    if (pickerOpen) {
        PlaylistPickerSheet(
            playlists = playlists,
            onPick = { id ->
                actions.addSongsToPlaylist(id, selectedItems().map { it.song })
                selection.exit()
            },
            onCreate = { name ->
                actions.addSongsToNewPlaylist(name, selectedItems().map { it.song })
                selection.exit()
            },
            onDismiss = { pickerOpen = false },
        )
    }
}

internal class DownloadSnapshot(
    val donePaths: List<String> = emptyList(),
    val disk: Map<String, DownloadDiskStat> = emptyMap(),
    val sections: DownloadSections = DownloadSections(emptyList(), emptyList()),
    val freeBytes: Long = 0L,
)

/** 在后台准备同一批记录的解码、磁盘与分组结果，整体发布给界面。 */
internal fun prepareDownloads(
    records: List<DownloadRecord>,
    previous: DownloadSnapshot,
    readDisk: (String) -> DownloadDiskStat,
    readFreeBytes: () -> Long,
): DownloadSnapshot {
    val decoded = records.map { it to it.song() }
    val paths = records.filter { it.state == DOWNLOAD_DONE }.map { it.path }
    val disk = if (paths == previous.donePaths) previous.disk else paths.associateWith(readDisk)
    return DownloadSnapshot(paths, disk, prepareDownloadSections(decoded, disk), readFreeBytes())
}

/** 已完成下载文件的一次磁盘探测结果。 */
internal class DownloadDiskStat(val size: Long, val exists: Boolean)

internal class DownloadItem(val record: DownloadRecord, val song: Song, val size: Long, val missing: Boolean)

internal class DownloadSections(
    val done: List<DownloadItem>,
    val active: List<DownloadItem>,
    val failed: List<DownloadItem> = emptyList(),
) {
    val doneBytes: Long = done.sumOf { it.size }
}

/**
 * 下载页的展示数据。解码列表和磁盘结果分开传入：磁盘结果只随已完成路径变化，
 * 纯 payload 变化不会触发文件重读。纯函数，便于单元测试。
 */
internal fun prepareDownloadSections(
    decoded: List<Pair<DownloadRecord, Song>>,
    disk: Map<String, DownloadDiskStat>,
): DownloadSections {
    val done = ArrayList<DownloadItem>()
    val active = ArrayList<DownloadItem>()
    val failed = ArrayList<DownloadItem>()
    decoded.forEach { (record, song) ->
        when (record.state) {
            DOWNLOAD_DONE -> {
                val stat = disk[record.path]
                done += DownloadItem(record, song, stat?.size ?: 0L, stat?.exists == false)
            }
            DOWNLOAD_FAILED -> failed += DownloadItem(record, song, 0L, false)
            else -> active += DownloadItem(record, song, 0L, false)
        }
    }
    return DownloadSections(done, active, failed)
}

/** 占用条：下载、播放缓存、剩余空间三段，图例用文字标出数值。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageCard(count: Int, downloadBytes: Long, cacheBytes: Long, freeBytes: Long) {
    val scheme = MaterialTheme.colorScheme
    val segments = listOf(
        Triple("下载", downloadBytes, scheme.primary),
        Triple("缓存", cacheBytes, scheme.tertiary),
        Triple("可用", freeBytes, scheme.surfaceContainerHighest),
    )
    val total = segments.sumOf { it.second }.coerceAtLeast(1L)
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
    ) {
        Column(Modifier.padding(18.dp)) {
            Text("$count 首 · ${formatBytes(downloadBytes)}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
            Text(
                "下载的歌曲会优先作为本地音源，没网也能播放。",
                Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
            )
            Row(
                Modifier
                    .padding(top = 14.dp)
                    .fillMaxWidth()
                    .height(14.dp)
                    .semantics {
                        contentDescription = segments.joinToString("，") { "${it.first} ${formatBytes(it.second)}" }
                    },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                segments.forEachIndexed { index, (_, bytes, color) ->
                    val weight = (bytes.toFloat() / total).coerceAtLeast(0.01f)
                    Box(
                        Modifier
                            .weight(weight)
                            .fillMaxHeight()
                            .background(
                                color,
                                RoundedCornerShape(
                                    topStart = if (index == 0) 7.dp else 3.dp,
                                    bottomStart = if (index == 0) 7.dp else 3.dp,
                                    topEnd = if (index == segments.lastIndex) 7.dp else 3.dp,
                                    bottomEnd = if (index == segments.lastIndex) 7.dp else 3.dp,
                                ),
                            ),
                    )
                }
            }
            FlowRow(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                segments.forEach { (label, bytes, color) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Box(Modifier.size(10.dp).background(color, CircleShape))
                        Text("$label ${formatBytes(bytes)}", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

// ======================= 共用 =======================

/**
 * 列表 + 详情的两栏：左栏固定宽度，右栏占满；两栏各自滚动。
 * 书本姿态、双竖时左栏收到折痕为止，右栏从折痕另一侧开始；双横时左栏在上屏、右栏在下屏（见 [FoldRow]）。
 * [rightPinned] 固定在右栏列表上方，不跟着滚（检索框）。
 */
@Composable
internal fun TwoColumns(
    padding: PaddingValues,
    leftWidth: Dp,
    left: LazyListScope.() -> Unit,
    right: LazyListScope.() -> Unit,
    rightState: LazyListState? = null,
    rightPinned: (@Composable () -> Unit)? = null,
) {
    val window = LocalAppWindow.current
    val vertical = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding())
    // 留白放在 FoldRow 的 modifier 上：它按自己（扣掉留白后）的位置找折痕
    FoldRow(
        startWidth = leftWidth,
        modifier = Modifier.fillMaxSize().padding(horizontal = window.gutter),
        spacing = if (window.isTv) 32.dp else 24.dp,
        start = {
            val pane = LocalFoldPane.current
            LazyColumn(
                Modifier.fillMaxHeight(),
                contentPadding = PaddingValues(top = pane.top(vertical.calculateTopPadding()), bottom = pane.bottom(vertical.calculateBottomPadding())),
                verticalArrangement = Arrangement.spacedBy(SegmentGap),
                content = left,
            )
        },
        end = {
            val pane = LocalFoldPane.current
            PinnedAboveList(pane.top(vertical.calculateTopPadding()), rightPinned) { top ->
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = top, bottom = pane.bottom(vertical.calculateBottomPadding())),
                    verticalArrangement = Arrangement.spacedBy(SegmentGap),
                    state = rightState ?: androidx.compose.foundation.lazy.rememberLazyListState(),
                    content = right,
                )
            }
        },
    )
}

@Composable
internal fun CenteredEmpty(padding: PaddingValues, focus: FocusRequester? = null, content: @Composable () -> Unit) {
    // focus 挂在容器上：电视 requestFocus 时会落到里面第一个可聚焦的按钮
    Box(
        Modifier.fillMaxSize().padding(padding).then(if (focus != null) Modifier.focusRequester(focus) else Modifier),
        contentAlignment = if (LocalAppWindow.current.isPhone) Alignment.TopCenter else Alignment.Center,
    ) {
        content()
    }
}

/** 日期 / 小节分隔：比 SectionLabel 轻，用在列表中间。 */
@Composable
internal fun DayLabel(text: String) {
    Text(
        text,
        Modifier.padding(start = 4.dp, top = 16.dp, bottom = 6.dp),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 播放 + 随机播放并排；电视默认焦点在“播放”。 */
@Composable
internal fun PlayShuffleRow(
    enabled: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    playModifier: Modifier = Modifier,
) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(
            onClick = onPlay,
            enabled = enabled,
            modifier = playModifier.weight(1f).heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
        ) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("播放")
        }
        FilledTonalButton(
            onClick = onShuffle,
            enabled = enabled,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
        ) {
            Icon(Icons.Filled.Shuffle, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("随机播放")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun <T> FilterRow(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { option ->
            val on = option == selected
            FilterChip(
                selected = on,
                onClick = { onSelect(option) },
                label = { Text(label(option)) },
                leadingIcon = if (on) ({ Icon(Icons.Filled.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }) else null,
                // 单选筛选，FilterChip 默认读成“复选框”
                modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(8.dp)).semantics { role = Role.RadioButton },
            )
        }
    }
}

private fun sourceLabel(song: Song): String = when {
    song.isInvalid -> "无可用音源"
    song.isVip -> "需要会员"
    else -> ""
}
