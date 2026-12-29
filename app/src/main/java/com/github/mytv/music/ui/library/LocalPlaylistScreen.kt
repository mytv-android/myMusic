package com.github.mytv.music.ui.library

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.SyncProblem
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.AppDropdownMenu
import com.github.mytv.music.ui.components.AppLoading
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.CollectionSearchField
import com.github.mytv.music.ui.components.DropdownMenuItem
import com.github.mytv.music.ui.components.FilledTonalButton
import com.github.mytv.music.ui.components.FilledTonalIconButton
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.IconTone
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.LocalOverlayPadding
import com.github.mytv.music.ui.components.PageScaffold
import com.github.mytv.music.ui.components.PinnedAboveList
import com.github.mytv.music.ui.components.PlayAllSplitButton
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.components.SelectionBar
import com.github.mytv.music.ui.components.SelectionPredictiveBack
import com.github.mytv.music.ui.components.SelectionState
import com.github.mytv.music.ui.components.SkeletonRows
import com.github.mytv.music.ui.components.SongRow
import com.github.mytv.music.ui.components.SwipeDelete
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.backGestureProgress
import com.github.mytv.music.ui.components.distinctKeys
import com.github.mytv.music.ui.components.rememberRowSwipe
import com.github.mytv.music.ui.components.rememberSearchFocus
import com.github.mytv.music.ui.components.rememberSearchListState
import com.github.mytv.music.ui.components.segmentShape
import com.github.mytv.music.ui.components.selectionBackPreview
import com.github.mytv.music.ui.components.songMatchesCollectionQuery
import com.github.mytv.music.ui.components.tvFieldFocusExit
import com.github.mytv.music.ui.components.tvFocusRing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import com.github.mytv.music.data.local.LOCAL_SOURCE
import com.github.mytv.music.data.CollectionView
import com.github.mytv.music.data.canReorderBoundPlaylist
import com.github.mytv.music.data.PlaylistEntity
import com.github.mytv.music.data.PlaylistEntryEntity
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.SavedSong
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.sync.SyncUiState
import com.github.mytv.music.ui.BoundPlaylistAccess
import com.github.mytv.music.ui.ConfirmDialog
import com.github.mytv.music.ui.Cover
import com.github.mytv.music.ui.EmptyState
import com.github.mytv.music.ui.ErrorBlock
import com.github.mytv.music.ui.InputDialog
import com.github.mytv.music.ui.LibrarySearchUiState
import com.github.mytv.music.ui.LocalPlaylistDetail
import com.github.mytv.music.ui.LocalPlaylistSummary
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.PlaylistPickerSheet
import com.github.mytv.music.ui.InfoNote
import com.github.mytv.music.ui.TrackActionsSheet
import com.github.mytv.music.ui.WallPageActions
import com.github.mytv.music.ui.local.LocalSongBadge
import com.github.mytv.music.ui.local.LocalUnplayableSheets
import com.github.mytv.music.ui.local.localElsewhereNote
import com.github.mytv.music.ui.local.localSubtitle
import com.github.mytv.music.ui.local.rememberLocalCopies
import com.github.mytv.music.ui.local.rememberLocalDisplay
import com.github.mytv.music.ui.local.rememberLocalUnplayableHost
import com.github.mytv.music.ui.formatDuration
import com.github.mytv.music.ui.poster.CollectionPosterOps
import com.github.mytv.music.ui.poster.CollectionPosterView
import com.github.mytv.music.ui.poster.LOCAL_PLAYLIST_LABEL
import com.github.mytv.music.ui.poster.PosterExtraAction
import com.github.mytv.music.ui.providerName
import com.github.mytv.music.ui.relativeTime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.coroutines.cancellation.CancellationException

/** detailFlow 发出 null 表示歌单不存在；还没发出时是加载中。 */
private class Loaded(val detail: LocalPlaylistDetail?)

/**
 * 自建歌单详情 + 编辑。编辑是同一页的模式，不另开页面：
 * 手机是单栏；≥840dp 平板和电视左栏放拼贴和操作、右栏放曲目；embedded 时嵌在“我的”的右侧详情窗格里。
 * collection_view 选了海报时显示海报视图（CollectionPosterView）；编辑（排序、移除、添加）只在列表视图里，
 * 海报视图里点“编辑”就进列表的编辑模式，点“完成”回到海报。
 */
@Composable
fun LocalPlaylistScreen(
    playlistId: String,
    detailFlow: Flow<LocalPlaylistDetail?>,
    state: MusicUiState,
    sync: SyncUiState,
    librarySearch: LibrarySearchUiState,
    favorites: List<SavedSong>,
    playlists: List<LocalPlaylistSummary>,
    boundAccess: BoundPlaylistAccess? = null,
    actions: MusicActions,
    onBack: () -> Unit,
    onOpenSync: () -> Unit,
    embedded: Boolean = false,
) {
    val window = LocalAppWindow.current
    val load by remember(detailFlow) { detailFlow.map { Loaded(it) } }.collectAsStateWithLifecycle(initialValue = null)
    val detail = load?.detail
    val playlist = detail?.playlist
    val entries = detail?.entries.orEmpty()
    val songs = detail?.songs.orEmpty()
    var searchQuery by rememberSaveable(playlistId) { mutableStateOf("") }
    val visibleEntries = remember(entries, detail, searchQuery) {
        if (searchQuery.isBlank()) entries else entries.filter { entry ->
            detail?.songByPosition?.get(entry.position)?.let { songMatchesCollectionQuery(it, searchQuery) } == true
        }
    }
    val shownSongs = remember(visibleEntries, detail) { visibleEntries.mapNotNull { detail?.songByPosition?.get(it.position) } }
    val visibleRowKeys = remember(visibleEntries) { distinctKeys(visibleEntries) { it.songKey } }
    var searchOpen by rememberSaveable(playlistId) { mutableStateOf(false) }
    val searchFocus = rememberSearchFocus(searchOpen)
    val listState = rememberLazyListState()
    val conflict = sync.conflicts.any { it.playlistId == playlistId }
    val bound = playlist?.bound == true
    val readOnly = bound && boundAccess?.readOnly == true
    // 有写接口的平台看平台是否支持排序；没有写接口的仍按老行为在本地排序后解绑
    val canReorder = canReorderBoundPlaylist(
        bound = bound,
        writeSupported = boundAccess?.supported == true,
        reorderSupported = boundAccess?.reorder == true,
    )
    // 绑定歌单的“添加”直接在目标平台里搜，减少跨平台匹配误差
    val addProviderId = playlist?.linkProvider?.takeIf { bound && boundAccess?.supported == true }
    // 打开绑定歌单时后台拉一次平台最新内容（内部按 15 分钟节流，失败静默），并判断能不能改
    LaunchedEffect(playlistId, playlist?.linkId) {
        if (playlist?.bound == true) {
            actions.refreshBoundPlaylist(playlistId)
            actions.checkBoundPlaylistAccess(playlistId)
        }
    }
    val undo = rememberUndo()
    val playFocus = remember { FocusRequester() }
    val editFocus = remember { FocusRequester() }

    var editing by rememberSaveable(playlistId) { mutableStateOf(false) }
    LaunchedEffect(readOnly) {
        if (readOnly) editing = false
    }
    // 有关键词时列表只放结果，头部和提示让开：结果紧跟在搜索框下面，不会被键盘挡住
    val searching = !editing && searchQuery.isNotBlank()
    val shownState = rememberSearchListState(if (searching) searchQuery else "", listState)
    var nameDraft by rememberSaveable(playlistId, playlist?.name) { mutableStateOf(playlist?.name.orEmpty()) }
    var renameOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }
    var addOpen by remember { mutableStateOf(false) }
    var actionEntry by remember { mutableStateOf<Pair<Song, PlaylistEntryEntity>?>(null) }
    // 电视海报视图里长按 / 菜单键打开时接在单曲操作下面的整页操作；列表视图里为 null
    var actionPage by remember { mutableStateOf<WallPageActions?>(null) }
    // 海报视图的设置面板由这里持有：电视上墙外不放按钮，它从单曲面板里的整页操作打开
    var posterSettingsOpen by remember { mutableStateOf(false) }
    val selection = remember { SelectionState() }
    LaunchedEffect(searchQuery) { selection.exit() }
    var pickerOpen by remember { mutableStateOf(false) }
    SelectionPredictiveBack(selection)

    // 确认删除会返回，软删除写库后 deletedAt 变化又会返回一次（退场动画期间页面仍在组合中），只能返回一次
    var left by remember { mutableStateOf(false) }
    val leave = {
        if (!left) {
            left = true
            onBack()
        }
    }
    LaunchedEffect(playlist?.deletedAt) {
        if (playlist?.deletedAt != null) leave()
    }
    val finishEdit = {
        val name = nameDraft.trim()
        if (playlist != null && name.isNotBlank() && name != playlist.name) actions.renamePlaylist(playlistId, name)
        // 名称清空后没有保存，草稿恢复成原名，下次编辑不会是空的
        if (name.isBlank()) nameDraft = playlist?.name.orEmpty()
        editing = false
    }
    // 编辑模式返回：手势过程中编辑界面跟手淡出上移，松手才退出编辑
    var editingBack by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = editing) { events ->
        try {
            events.collect { event -> editingBack = backGestureProgress(event.progress) }
            finishEdit()
        } catch (_: CancellationException) {
        } finally {
            editingBack = 0f
        }
    }
    // 编辑中总是列表：海报视图里点“编辑”只打开编辑模式，不改记住的视图
    val posterView = state.collectionView == CollectionView.Poster && !editing
    val showPoster: () -> Unit = remember(actions, selection) {
        {
            selection.exit()
            actions.setCollectionView(CollectionView.Poster)
        }
    }
    // 电视：普通模式焦点在“播放全部”，编辑模式在第一行的“下移”（不默认落在移除上）；海报视图自己管焦点，切回列表时重新落一次
    TvDefaultFocus(if (editing) editFocus else playFocus, Triple(playlist?.id, editing, posterView))

    val remove: (PlaylistEntryEntity, Song) -> Unit = { entry, song ->
        actions.removeEntry(playlistId, entry.position)
        undo.show("已移除“${song.title}”") { actions.restoreEntry(entry) }
    }
    // 多选：移除一次重排，撤销按原位置逐条插回
    val removeSelected: () -> Unit = {
        val doomed = entries.filter { it.songKey in selection.selected }
        if (doomed.isNotEmpty()) {
            actions.removeEntries(playlistId, doomed.map { it.position })
            undo.show("已移除 ${doomed.size} 首") {
                doomed.sortedBy { it.position }.forEach { actions.restoreEntry(it) }
            }
            selection.exit()
        }
    }
    val rowContainer = if (embedded) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.surfaceContainerLow
    // 本地歌：显示换成本机音乐库现在的信息（内嵌封面、匹配后的标题），并标出这台设备上有没有文件
    val localDisplay = rememberLocalDisplay()
    val localCopies = rememberLocalCopies()
    // 哪里都放不了的本地歌：点了打开“只在 X 上”面板，不去播放（设计稿第 ⑧ 张）
    val unplayable = rememberLocalUnplayableHost()
    val elsewhereNote = remember(songs, localCopies) { localElsewhereNote(songs.mapNotNull(localCopies)) }
    val coverUrls = remember(songs) { songs.map { it.cover }.filter { it.isNotBlank() }.take(4) }
    // 以 songKey 作行 key，移动后焦点跟着这首歌走；重复的旧数据由 distinctKeys 追加序号
    val rowKeys = remember(entries) { distinctKeys(entries) { it.songKey } }
    val meta = remember(songs) { playlistMeta(songs) }

    val menu = PlaylistMenu(
        onEdit = if (readOnly) null else ({ editing = true }),
        onRename = { renameOpen = true },
        onDelete = { deleteOpen = true },
        onExport = { exportOpen = true },
        onSync = if (bound) ({ actions.syncBoundPlaylist(playlistId) }) else null,
        onUnbind = if (bound) ({ actions.unbindPlaylist(playlistId) }) else null,
    )

    // ---- 列表片段：普通模式 / 编辑模式 ----
    val trackList: LazyListScope.() -> Unit = {
        if (editing) {
            itemsIndexed(
                entries,
                key = { i, _ -> "edit:${rowKeys[i]}" },
                contentType = { _, _ -> "edit" },
            ) { index, entry ->
                val song = detail?.songByPosition?.get(entry.position) ?: Song()
                EditTrackRow(
                    song = song,
                    index = index,
                    count = entries.size,
                    container = rowContainer,
                    moveFocus = if (index == 0 && canReorder) editFocus else null,
                    canMove = canReorder,
                    onUp = { actions.moveEntry(playlistId, entry.position, -1) },
                    onDown = { actions.moveEntry(playlistId, entry.position, 1) },
                    onRemove = { remove(entry, song) },
                )
            }
        } else {
            itemsIndexed(
                visibleEntries,
                key = { i, _ -> "row:${visibleRowKeys[i]}" },
                contentType = { _, _ -> "song" },
            ) { index, entry ->
                val song = detail?.songByPosition?.get(entry.position) ?: Song()
                val picking = selection.active
                val isSelected = picking && song.key in selection.selected
                val rowMore: (() -> Unit)? = if (picking) {
                    null
                } else {
                    {
                        actionPage = null
                        actionEntry = song to entry
                    }
                }
                val rowLongPress: (() -> Unit)? = if (picking) {
                    null
                } else {
                    { selection.enter(song.key) }
                }
                val selectTrailing: (@Composable RowScope.() -> Unit)? = if (picking) {
                    {
                        Icon(
                            if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            contentDescription = if (isSelected) "取消选择“${song.title}”" else "选择“${song.title}”",
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                } else {
                    null
                }
                val durationTrailing: (@Composable RowScope.() -> Unit)? = if (song.duration > 0 && !window.isPhone) {
                    {
                        Text(formatDuration(song.duration), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                } else {
                    null
                }
                val shown = localDisplay(song)
                val local = localCopies(song)
                SongRow(
                    title = shown.title,
                    subtitle = localSubtitle(shown, local),
                    cover = shown.cover,
                    index = index,
                    count = visibleEntries.size,
                    onClick = {
                        when {
                            picking -> selection.tap(song.key, shownSongs.map { it.key })
                            unplayable.intercept(song, local) -> Unit
                            else -> actions.playLocalPlaylist(song, shownSongs, playlistId, playlist?.name.orEmpty())
                        }
                    },
                    playing = state.current?.key == song.key,
                    selection = selection,
                    selectionKey = song.key,
                    dimmed = local?.gone == true,
                    badges = local?.let { copy -> { LocalSongBadge(copy) } },
                    container = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else rowContainer,
                    trailing = selectTrailing ?: durationTrailing,
                    onMore = rowMore,
                    onLongClick = rowLongPress,
                    // 「删除」= 从歌单移出（绑定歌单照写回规则同步到平台，撤销按原位置插回）；收藏来的只读歌单没有
                    swipe = rememberRowSwipe(
                        song,
                        shownSongs,
                        delete = if (readOnly) null else SwipeDelete("移出", "从歌单移出") { remove(entry, song) },
                        enabled = !picking,
                    ),
                )
            }
        }
        if (entries.isNotEmpty() && visibleEntries.isEmpty()) {
            item(key = "searchEmpty", contentType = "empty") {
                EmptyState(
                    icon = Icons.Filled.SearchOff,
                    title = "没有找到匹配歌曲",
                    message = "换个歌名、歌手或专辑关键词试试。",
                )
            }
        }
        if (entries.isEmpty() && playlist != null) {
            item(key = "empty", contentType = "empty") {
                EmptyState(
                    icon = Icons.Filled.Search,
                    title = "歌单还是空的",
                    message = if (readOnly) "这个歌单是空的。" else "点“添加”搜索歌曲，或在任意歌曲的菜单里选择“加到歌单”。",
                    actionLabel = if (readOnly) null else "添加歌曲",
                    onAction = if (readOnly) null else ({ addOpen = true }),
                )
            }
        }
    }
    val headerExtras: LazyListScope.() -> Unit = {
        if (readOnly && !editing && !searching) {
            item(key = "readonly", contentType = "note") {
                Box(Modifier.padding(bottom = 8.dp)) {
                    InfoNote("这个歌单不能修改。仍可播放、下载，或解除绑定后存成本机歌单。", "red")
                }
            }
        }
        if (elsewhereNote.isNotBlank() && !editing && !searching) {
            item(key = "elsewhere", contentType = "note") {
                Box(Modifier.padding(bottom = 8.dp)) { InfoNote(elsewhereNote, "amber") }
            }
        }
        if (conflict && !searching) {
            item(key = "conflict", contentType = "card") {
                ListRow(
                    title = "这个歌单有同步冲突",
                    index = 0,
                    count = 1,
                    onClick = onOpenSync,
                    icon = Icons.Filled.SyncProblem,
                    iconTone = IconTone.Error,
                    summary = "本机和云端都改过，处理前不会上传",
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
        if (editing) {
            item(key = "editNote", contentType = "note") {
                Text(
                    buildString {
                        if (canReorder) {
                            append(
                                if (window.isTv) "用行尾的上移、下移按钮调整顺序，左侧按钮移除。"
                                else "用上下箭头调整顺序（键盘 Alt + ↑↓），点左侧按钮移除。"
                            )
                        } else {
                            append("点左侧按钮移除歌曲。")
                        }
                        if (bound) {
                            append("修改会同步到${providerName(state.providers, playlist?.linkProvider.orEmpty())}歌单。")
                            if (!canReorder) append("这个平台不支持在 App 内调整歌单顺序。")
                        } else {
                            append("修改自动保存到本机。")
                        }
                    },
                    Modifier.padding(start = 4.dp, top = 4.dp, bottom = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
    val nameField: @Composable () -> Unit = {
        OutlinedTextField(
            value = nameDraft,
            onValueChange = { nameDraft = it },
            label = { Text("歌单名称") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = {
                val name = nameDraft.trim()
                if (playlist != null && name.isNotBlank() && name != playlist.name) actions.renamePlaylist(playlistId, name)
            }),
            modifier = Modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(4.dp)),
        )
    }
    val deleteButton: @Composable () -> Unit = {
        TextButton(
            onClick = { deleteOpen = true },
            modifier = Modifier.padding(top = 12.dp).tvFocusRing(RoundedCornerShape(20.dp)),
        ) {
            Icon(Icons.Filled.Delete, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.error)
            Spacer(Modifier.width(8.dp))
            Text("删除歌单", color = MaterialTheme.colorScheme.error)
        }
    }
    val selectionBar: @Composable (Modifier) -> Unit = { modifier ->
        SelectionBar(
            selection = selection,
            orderedKeys = shownSongs.map { it.key },
            onPlay = {
                val picked = shownSongs.filter { it.key in selection.selected }
                if (picked.isNotEmpty()) actions.playLocalPlaylist(picked.first(), picked, playlistId, playlist?.name.orEmpty())
            },
            onPlayNext = { actions.playSongsNext(shownSongs.filter { it.key in selection.selected }) },
            onAddTo = { pickerOpen = true },
            onSaveCovers = { actions.saveCovers(shownSongs.filter { it.key in selection.selected }) },
            onExit = { selection.exit() },
            onRemove = removeSelected,
            modifier = modifier.selectionBackPreview(selection),
        )
    }
    // 固定在列表上方的搜索框，滑到哪里都能直接输入。嵌在“我的”里没有顶栏放搜索按钮，就一直摆着。
    // 单栏时头部的操作行在检索中收起来了，多选操作条跟着搜索框走；双栏的在左栏，一直看得到
    val searchPinned: (@Composable () -> Unit)? = if (editing || !(embedded || searchOpen)) null else ({
        CollectionSearchField(searchQuery, { searchQuery = it }, Modifier.padding(bottom = 8.dp).focusRequester(searchFocus))
        if (searching && selection.active && (embedded || !window.twoPane)) selectionBar(Modifier.padding(bottom = 8.dp))
    })
    val searchToggle: @Composable () -> Unit = {
        if (entries.isNotEmpty()) {
            IconButton(
                onClick = {
                    if (searchOpen) searchQuery = ""
                    searchOpen = !searchOpen
                },
                modifier = Modifier.tvFocusRing(CircleShape),
            ) {
                Icon(if (searchOpen) Icons.Filled.Close else Icons.Filled.Search, if (searchOpen) "关闭歌单内检索" else "歌单内检索")
            }
        }
    }
    // showEdit：编辑和“更多”放在操作行（嵌在“我的”时没有顶栏）
    val playActions: @Composable (showEdit: Boolean) -> Unit = { showEdit ->
        if (selection.active) {
            selectionBar(Modifier)
        } else {
            PlaylistActionRow(
                enabled = shownSongs.isNotEmpty(),
                onPlayAll = { if (shownSongs.isNotEmpty()) actions.playLocalPlaylist(shownSongs.first(), shownSongs, playlistId, playlist?.name.orEmpty()) },
                onShuffle = { val list = shownSongs.shuffled(); if (list.isNotEmpty()) actions.playLocalPlaylist(list.first(), list, playlistId, playlist?.name.orEmpty()) },
                onAdd = if (readOnly) null else ({ addOpen = true }),
                menu = if (showEdit) menu else null,
                playFocus = playFocus,
                onMultiSelect = if (shownSongs.isNotEmpty() && !readOnly) ({ selection.start() }) else null,
                // 嵌在“我的”里没有顶栏，入口放操作行；手机和双栏的左栏操作行已经排满，入口在顶栏
                onPosterView = if (embedded) showPoster else null,
            )
        }
    }

    LaunchedEffect(state.locateRequestId, entries, searchQuery, editing, posterView) {
        val target = state.locateSongKey
        if (target.isBlank()) return@LaunchedEffect
        if (editing) {
            editing = false
            return@LaunchedEffect
        }
        if (posterView) {
            actions.setCollectionView(CollectionView.List)
            return@LaunchedEffect
        }
        if (searchQuery.isNotBlank()) {
            searchQuery = ""
            return@LaunchedEffect
        }
        val keys = buildSet {
            add(target)
            state.currentTrack?.sources?.forEach { add(it.song.key) }
        }
        val index = entries.indexOfFirst { detail?.songByPosition?.get(it.position)?.key in keys }
        if (index < 0) {
            if (load != null) actions.consumePlaybackLocate()
            return@LaunchedEffect
        }
        val headerCount = (if (window.twoPane && !embedded) 0 else 1) +
            (if (readOnly) 1 else 0) + (if (elsewhereNote.isNotBlank()) 1 else 0) + (if (conflict) 1 else 0)
        listState.scrollToItem(headerCount + index)
        actions.consumePlaybackLocate()
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = 1f - 0.7f * editingBack
                translationY = -16.dp.toPx() * editingBack
            },
    ) {
        when {
            posterView && (load == null || playlist != null) -> LocalPlaylistPoster(
                state = state,
                actions = actions,
                playlistId = playlistId,
                title = playlist?.name.orEmpty(),
                detail = detail,
                cover = coverUrls.firstOrNull().orEmpty(),
                onEdit = { editing = true },
                onAddTracks = { addOpen = true },
                readOnly = readOnly,
                onSongActions = { song, entry, page ->
                    actionPage = page
                    actionEntry = song to entry
                },
                onBack = onBack,
                resetKey = playlistId,
                holdAwake = actionEntry != null || addOpen || renameOpen || deleteOpen || posterSettingsOpen,
                settingsOpen = posterSettingsOpen,
                onSettingsOpenChange = { posterSettingsOpen = it },
            )
            load == null -> PlaylistLoading(embedded)
            playlist == null -> MissingPlaylist(onBack)
            embedded -> {
                // 嵌在“我的”右栏：没有顶栏，头部是拼贴 + 标题
                val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                PinnedAboveList(top + 28.dp, searchPinned, horizontal = 28.dp) { listTop ->
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = shownState,
                        contentPadding = PaddingValues(
                            start = 28.dp,
                            end = 28.dp,
                            top = listTop,
                            bottom = LocalOverlayPadding.current.calculateBottomPadding() + 24.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(SegmentGap),
                    ) {
                        if (!searching) item(key = "head", contentType = "header") {
                            if (editing) {
                                Column(Modifier.padding(bottom = 8.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text("编辑歌单", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                                        DoneButton(finishEdit)
                                    }
                                    Spacer(Modifier.size(12.dp))
                                    nameField()
                                }
                            } else {
                                PlaylistHeader(
                                    playlist.name, meta, coverUrls, 180.dp, playlist.dirty, sync, conflict, showTitle = true,
                                    boundPlaylist = playlist.takeIf { it.bound },
                                    providers = state.providers,
                                )
                                Spacer(Modifier.size(16.dp))
                                playActions(true)
                                Spacer(Modifier.size(12.dp))
                            }
                        }
                        headerExtras()
                        trackList()
                        if (editing) item(key = "delete", contentType = "delete") { deleteButton() }
                    }
                }
            }
            window.twoPane -> PageScaffold(
                title = if (editing) "编辑歌单" else playlist.name,
                subtitle = if (editing) "" else meta,
                onBack = if (editing) finishEdit else onBack,
                actions = {
                    if (editing) {
                        DoneButton(finishEdit)
                    } else {
                        searchToggle()
                        IconButton(onClick = showPoster, modifier = Modifier.tvFocusRing(CircleShape)) {
                            Icon(Icons.Filled.GridView, "海报视图")
                        }
                        // 左栏操作行放不下编辑和“更多”，和手机一样放顶栏
                        if (!readOnly) {
                            IconButton(onClick = { editing = true }, modifier = Modifier.tvFocusRing(CircleShape)) {
                                Icon(Icons.Filled.Edit, "编辑歌单")
                            }
                        }
                        PlaylistMoreMenu(menu.copy(onEdit = null))
                    }
                },
            ) { padding ->
                TwoColumns(
                    padding,
                    if (window.isTv) 320.dp else 340.dp,
                    left = {
                        item(key = "left", contentType = "left") {
                            Column {
                                if (editing) {
                                    nameField()
                                    Text(
                                        "名称在这里修改，曲目在右栏调整。",
                                        Modifier.padding(start = 4.dp, top = 8.dp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    deleteButton()
                                } else {
                                    PlaylistMosaic(coverUrls, playlist.name, if (window.isTv) 220.dp else 240.dp, 28.dp)
                                    Spacer(Modifier.size(16.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        if (bound) BoundPlaylistTag(playlist.linkProvider, playlist.linkSyncedAt, state.providers)
                                        PlaylistSyncTag(playlist.dirty, sync, conflict, long = true)
                                    }
                                    Text(
                                        "${relativeTime(playlist.updatedAt).ifBlank { "刚刚" }}编辑",
                                        Modifier.padding(top = 8.dp, bottom = 16.dp),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    playActions(false)
                                }
                            }
                        }
                    },
                    right = {
                        headerExtras()
                        trackList()
                    },
                    rightState = shownState,
                    rightPinned = searchPinned,
                )
            }
            else -> PageScaffold(
                title = if (editing) "编辑歌单" else playlist.name,
                subtitle = if (editing) "" else meta,
                onBack = if (editing) finishEdit else onBack,
                actions = {
                    if (editing) {
                        DoneButton(finishEdit, Modifier.padding(end = 8.dp))
                    } else {
                        searchToggle()
                        IconButton(onClick = showPoster, modifier = Modifier.tvFocusRing(CircleShape)) {
                            Icon(Icons.Filled.GridView, "海报视图")
                        }
                        if (!readOnly) {
                            IconButton(onClick = { editing = true }, modifier = Modifier.tvFocusRing(CircleShape)) {
                                Icon(Icons.Filled.Edit, "编辑歌单")
                            }
                        }
                        PlaylistMoreMenu(menu.copy(onEdit = null))
                    }
                },
            ) { padding ->
                PinnedAboveList(padding.calculateTopPadding(), searchPinned, horizontal = window.gutter) { listTop ->
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = shownState,
                        contentPadding = PaddingValues(start = window.gutter, end = window.gutter, top = listTop, bottom = padding.calculateBottomPadding()),
                        verticalArrangement = Arrangement.spacedBy(SegmentGap),
                    ) {
                        if (!searching) item(key = "head", contentType = "header") {
                            if (editing) {
                                Column(Modifier.padding(bottom = 4.dp)) { nameField() }
                            } else {
                                PlaylistHeader(
                                    playlist.name, meta, coverUrls, 132.dp, playlist.dirty, sync, conflict, showTitle = false,
                                    boundPlaylist = playlist.takeIf { it.bound },
                                    providers = state.providers,
                                )
                                Spacer(Modifier.size(16.dp))
                                playActions(false)
                                Spacer(Modifier.size(12.dp))
                            }
                        }
                        headerExtras()
                        trackList()
                        if (editing) item(key = "delete", contentType = "delete") { deleteButton() }
                    }
                }
            }
        }
    }

    LocalUnplayableSheets(
        host = unplayable,
        removeLabel = "从歌单移除",
        removeSummary = "所有设备上都会移除",
        onRemove = if (readOnly) null else ({
            song -> entries.firstOrNull { it.songKey == song.key }?.let { entry -> remove(entry, song) }
        }),
    )
    actionEntry?.let { (song, entry) ->
        TrackActionsSheet(
            song = song,
            favorite = favorites.any { it.key == song.key },
            playlists = playlists.filterNot { it.id == playlistId },
            onToggleFavorite = { actions.favorite(song) },
            onPlayNext = { actions.playSongNext(song) },
            onDownload = { actions.download(song) },
            onAddToPlaylist = { id -> actions.addSongToPlaylist(id, song) },
            onOpenSource = {
                actionEntry = null
                actions.openSourceForSong(song, songs)
            },
            onRemoveFromPlaylist = if (readOnly) null else ({
                remove(entry, song)
                actionEntry = null
            }),
            onDismiss = { actionEntry = null },
            onOpenArtist = { name -> actions.openArtistByName(name, song) },
            onOpenAlbum = { actions.openAlbumOf(song) },
            onCollect = { actions.collectOnPlatform(song) },
            // 本地歌：这台设备没有文件、放的是匹配到的平台版本时，只有这里能换匹配（换好的会同步回有文件的设备）
            onRematch = if (song.source == LOCAL_SOURCE) ({ actionEntry = null; unplayable.rematch = song }) else null,
            wallPage = actionPage.takeIf { posterView },
        )
    }
    if (pickerOpen) {
        PlaylistPickerSheet(
            playlists = playlists.filterNot { it.id == playlistId },
            onPick = { id ->
                actions.addSongsToPlaylist(id, songs.filter { it.key in selection.selected })
                selection.exit()
            },
            onCreate = { name ->
                actions.addSongsToNewPlaylist(name, songs.filter { it.key in selection.selected })
                selection.exit()
            },
            onDismiss = { pickerOpen = false },
        )
    }
    if (addOpen) {
        AddTracksSheet(
            search = librarySearch,
            existing = remember(entries) { entries.map { it.songKey }.toSet() },
            sourceName = addProviderId?.let { providerName(state.providers, it) },
            onSearch = { query -> actions.searchLibrary(query, addProviderId) },
            onAdd = { song -> actions.addSongToPlaylist(playlistId, song) },
            onDismiss = {
                addOpen = false
                actions.clearLibrarySearch()
            },
        )
    }
    if (renameOpen && playlist != null) {
        InputDialog(
            title = "重命名歌单",
            label = "歌单名称",
            initial = playlist.name,
            confirmLabel = "保存",
            onConfirm = { name -> actions.renamePlaylist(playlistId, name) },
            onDismiss = { renameOpen = false },
        )
    }
    if (exportOpen && playlist != null) {
        ExportSheet(listOf(playlistId), actions, onDismiss = { exportOpen = false })
    }
    if (deleteOpen && playlist != null) {
        ConfirmDialog(
            title = "删除“${playlist.name}”？",
            message = "歌单和其中的 ${entries.size} 首歌会从本机移除。已连接同步时，下一次同步会把删除带到云端。",
            confirmLabel = "删除",
            danger = true,
            onConfirm = {
                editing = false
                actions.deletePlaylist(playlistId)
                leave()
            },
            onDismiss = { deleteOpen = false },
        )
    }
}

private data class PlaylistMenu(
    val onEdit: (() -> Unit)?,
    val onRename: () -> Unit,
    val onDelete: () -> Unit,
    /** 导出成 myMusic 歌单文件（设计稿 06 节 ⑪）。 */
    val onExport: () -> Unit,
    /** 绑定平台歌单的专属操作；未绑定为 null 不显示。 */
    val onSync: (() -> Unit)? = null,
    val onUnbind: (() -> Unit)? = null,
)

/**
 * 自建歌单的海报视图（[detail] 为 null 时是读取中，墙上是骨架格）。工具栏第三格是“编辑”：进列表的编辑模式。
 * 播放都不弹出播放页；长按格子、大卡的“更多”打开和列表同一个 TrackActionsSheet（带“从歌单移除”）。
 */
@Composable
private fun LocalPlaylistPoster(
    state: MusicUiState,
    actions: MusicActions,
    playlistId: String,
    title: String,
    detail: LocalPlaylistDetail?,
    cover: String,
    onEdit: () -> Unit,
    onAddTracks: () -> Unit,
    readOnly: Boolean = false,
    onSongActions: (Song, PlaylistEntryEntity, WallPageActions?) -> Unit,
    onBack: () -> Unit,
    resetKey: Any?,
    holdAwake: Boolean,
    settingsOpen: Boolean,
    onSettingsOpenChange: (Boolean) -> Unit,
) {
    val songs = detail?.songs.orEmpty()
    // 解不出来的条目不在 songs 里：按同样的过滤把条目和 songs 一一对齐，下标才对得上
    val songEntries = remember(detail) {
        detail?.let { d -> d.entries.filter { it.position in d.songByPosition } }.orEmpty()
    }
    val ops = remember(actions, songs, songEntries, onSongActions, onBack) {
        CollectionPosterOps(
            playAll = { if (songs.isNotEmpty()) actions.playLocalPlaylist(songs.first(), songs, playlistId, title, openPlayer = false) },
            shuffle = {
                val list = songs.shuffled()
                if (list.isNotEmpty()) actions.playLocalPlaylist(list.first(), list, playlistId, title, openPlayer = false)
            },
            playFrom = { index -> songs.getOrNull(index)?.let { actions.playLocalPlaylist(it, songs, playlistId, title, openPlayer = false) } },
            playNext = { index -> songs.getOrNull(index)?.let(actions::playSongNext) },
            songActions = { index, page ->
                val song = songs.getOrNull(index)
                val entry = songEntries.getOrNull(index)
                if (song != null && entry != null) onSongActions(song, entry, page)
            },
            showList = { actions.setCollectionView(CollectionView.List) },
            back = onBack,
        )
    }
    val edit = remember(onEdit, readOnly) {
        if (readOnly) null else PosterExtraAction(Icons.Filled.Edit, "编辑歌单", onEdit)
    }
    val providers = state.providers
    val sourceName: (Song) -> String = remember(providers) { { song -> providerName(providers, song.source) } }
    // 空歌单沿用列表的提示；“添加歌曲”是搜索面板，不用切回列表。
    // 电视上墙上没有格子可长按，整页操作够不到：旁边再给一个“切回列表视图”（只读的空歌单只有它）
    val tv = LocalAppWindow.current.isTv
    val toList: (() -> Unit)? = if (tv) ({ actions.setCollectionView(CollectionView.List) }) else null
    val message: (@Composable () -> Unit)? = when {
        detail == null || songs.isNotEmpty() -> null
        !readOnly -> ({
            EmptyState(
                icon = Icons.Filled.Search,
                title = "歌单还是空的",
                message = "点“添加歌曲”搜索歌曲，或在任意歌曲的菜单里选择“加到歌单”。",
                actionLabel = "添加歌曲",
                onAction = onAddTracks,
                secondaryLabel = toList?.let { "切回列表视图" },
                onSecondary = toList,
            )
        })
        toList != null -> ({
            EmptyState(
                icon = Icons.Filled.Search,
                title = "歌单还是空的",
                message = "这个歌单是空的。",
                secondaryLabel = "切回列表视图",
                onSecondary = toList,
            )
        })
        else -> null
    }
    CollectionPosterView(
        state = state,
        actions = actions,
        title = detail?.playlist?.name.orEmpty(),
        kindLabel = LOCAL_PLAYLIST_LABEL,
        sourceLabel = "",
        cover = cover,
        songs = songs,
        loading = detail == null,
        playLabel = "播放全部",
        ops = ops,
        sourceName = sourceName,
        extra = edit,
        message = message,
        resetKey = resetKey,
        holdAwake = holdAwake,
        settingsOpen = settingsOpen,
        onSettingsOpenChange = onSettingsOpenChange,
    )
}

@Composable
private fun PlaylistHeader(
    name: String,
    meta: String,
    covers: List<String>,
    coverSize: Dp,
    dirty: Boolean,
    sync: SyncUiState,
    conflict: Boolean,
    showTitle: Boolean,
    boundPlaylist: PlaylistEntity? = null,
    providers: List<ProviderInfo> = emptyList(),
) {
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        PlaylistMosaic(covers, name, coverSize, 28.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (showTitle) {
                Text(
                    name,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                boundPlaylist?.let {
                    BoundPlaylistTag(it.linkProvider, it.linkSyncedAt, providers)
                }
                PlaylistSyncTag(dirty, sync, conflict, long = true)
            }
        }
    }
}

/** 绑定平台歌单的标记：平台名 + 上次同步时间。 */
@Composable
private fun BoundPlaylistTag(providerId: String, syncedAt: Long, providers: List<ProviderInfo>) {
    val scheme = MaterialTheme.colorScheme
    val synced = relativeTime(syncedAt).ifBlank { "刚刚" }
    Tag("已绑定${providerName(providers, providerId)} · ${synced}同步", scheme.primaryContainer, scheme.onPrimaryContainer, Icons.Filled.Link)
}

/**
 * 播放全部（Split button，展开随机播放）+ 添加 + 多选；嵌在“我的”里再加海报视图、编辑和更多。
 *
 * 按实际宽度排：双栏左栏只有 296～316dp、折叠屏展开后“我的”右栏不到 280dp，全摆出来后面的按钮会被挤没
 * （“更多”里的重命名、导出、删除就进不去了）。先保证播放全部和“更多”，再依次摆添加、多选、海报视图，
 * 还有地方才把“添加”写全、摆编辑；放不下的进“更多”。没有“更多”（入口在顶栏）时多选和海报视图照摆，
 * 只把“添加”收成图标。
 */
@Composable
private fun PlaylistActionRow(
    enabled: Boolean,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onAdd: (() -> Unit)?,
    menu: PlaylistMenu?,
    playFocus: FocusRequester,
    onMultiSelect: (() -> Unit)? = null,
    onPosterView: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    // 播放全部量出来的宽度；第一次摆之前按字号估
    var playWidth by remember { mutableStateOf(Dp.Unspecified) }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val add = onAdd.takeIf { enabled }
        val multi = onMultiSelect.takeIf { enabled }
        val fit = fitActionRow(
            width = maxWidth,
            play = if (playWidth.isSpecified) playWidth else 100.dp + 66.dp * density.fontScale,
            addLabel = 72.dp + 36.dp * density.fontScale,
            hasMenu = menu != null,
            add = add != null,
            multi = multi != null,
            poster = onPosterView != null,
            edit = menu?.onEdit != null,
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(ActionGap)) {
                Box(
                    Modifier
                        .focusRequester(playFocus)
                        .onSizeChanged { playWidth = with(density) { it.width.toDp() } },
                ) {
                    if (enabled) {
                        PlayAllSplitButton(onPlayAll = onPlayAll, onShuffle = onShuffle)
                    } else if (onAdd != null) {
                        Button(onClick = onAdd, modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp))) {
                            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("添加歌曲")
                        }
                    }
                }
                if (add != null && fit.add) {
                    if (fit.addLabel) {
                        FilledTonalButton(onClick = add, modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp))) {
                            Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("添加")
                        }
                    } else {
                        FilledTonalIconButton(onClick = add, modifier = Modifier.tvFocusRing(CircleShape)) {
                            Icon(Icons.Filled.Add, contentDescription = "添加歌曲")
                        }
                    }
                }
                if (multi != null && fit.multi) {
                    FilledTonalIconButton(onClick = multi, modifier = Modifier.tvFocusRing(CircleShape)) {
                        Icon(Icons.Filled.DoneAll, contentDescription = "批量选择歌曲")
                    }
                }
                if (onPosterView != null && fit.poster) {
                    FilledTonalIconButton(onClick = onPosterView, modifier = Modifier.tvFocusRing(CircleShape)) {
                        Icon(Icons.Filled.GridView, contentDescription = "海报视图")
                    }
                }
            }
            if (menu != null) {
                Spacer(Modifier.weight(1f))
                val edit = menu.onEdit
                if (edit != null && fit.edit) {
                    IconButton(onClick = edit, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Edit, "编辑歌单") }
                }
                PlaylistMoreMenu(
                    menu.copy(onEdit = edit.takeUnless { fit.edit }),
                    onAdd = add.takeUnless { fit.add },
                    onMultiSelect = multi.takeUnless { fit.multi },
                    onPosterView = onPosterView.takeUnless { fit.poster },
                )
            }
        }
    }
}

private val ActionGap = 8.dp
private val ActionIcon = 48.dp

/** 操作行里哪些按钮摆得下；摆不下的进“更多”。 */
internal data class ActionRowFit(
    val add: Boolean,
    val addLabel: Boolean,
    val multi: Boolean,
    val poster: Boolean,
    val edit: Boolean,
)

/**
 * 从 [width] 里先扣掉播放全部和“更多”，再按添加（图标）→ 多选 → 海报视图 → “添加”写全 → 编辑的顺序往里放。
 * 没有“更多”时添加、多选、海报视图没地方收，照摆。
 */
internal fun fitActionRow(
    width: Dp,
    play: Dp,
    addLabel: Dp,
    hasMenu: Boolean,
    add: Boolean,
    multi: Boolean,
    poster: Boolean,
    edit: Boolean,
): ActionRowFit {
    val slot = ActionIcon + ActionGap
    var room = width - play
    if (hasMenu) room -= slot
    fun take(need: Dp, must: Boolean): Boolean {
        val ok = must || room >= need
        if (ok) room -= need
        return ok
    }
    val inlineAdd = add && take(slot, !hasMenu)
    val inlineMulti = multi && take(slot, !hasMenu)
    val inlinePoster = poster && take(slot, !hasMenu)
    val label = inlineAdd && take(addLabel - ActionIcon, false)
    val inlineEdit = edit && take(slot, false)
    return ActionRowFit(inlineAdd, label, inlineMulti, inlinePoster, inlineEdit)
}

@Composable
private fun PlaylistMoreMenu(
    menu: PlaylistMenu,
    onAdd: (() -> Unit)? = null,
    onMultiSelect: (() -> Unit)? = null,
    onPosterView: (() -> Unit)? = null,
) {
    var open by remember { mutableStateOf(false) }
    val triggerFocus = remember { FocusRequester() }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.focusRequester(triggerFocus).tvFocusRing(CircleShape)) {
            Icon(Icons.Filled.MoreVert, "歌单更多操作")
        }
        AppDropdownMenu(expanded = open, onDismissRequest = { open = false }, restoreFocus = triggerFocus, shape = RoundedCornerShape(20.dp)) {
            // 操作行放不下、收进来的
            onAdd?.let { add ->
                DropdownMenuItem(
                    text = { Text("添加歌曲") },
                    leadingIcon = { Icon(Icons.Filled.Add, null) },
                    onClick = { open = false; add() },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                )
            }
            onMultiSelect?.let { multi ->
                DropdownMenuItem(
                    text = { Text("批量选择") },
                    leadingIcon = { Icon(Icons.Filled.DoneAll, null) },
                    onClick = { open = false; multi() },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                )
            }
            onPosterView?.let { poster ->
                DropdownMenuItem(
                    text = { Text("海报视图") },
                    leadingIcon = { Icon(Icons.Filled.GridView, null) },
                    onClick = { open = false; poster() },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                )
            }
            menu.onEdit?.let { edit ->
                DropdownMenuItem(
                    text = { Text("编辑歌单") },
                    leadingIcon = { Icon(Icons.Filled.Edit, null) },
                    onClick = { open = false; edit() },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                )
            }
            menu.onSync?.let { sync ->
                DropdownMenuItem(
                    text = { Text("同步平台歌单") },
                    leadingIcon = { Icon(Icons.Filled.Sync, null) },
                    onClick = { open = false; sync() },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                )
            }
            menu.onUnbind?.let { unbind ->
                DropdownMenuItem(
                    text = { Text("解除绑定") },
                    leadingIcon = { Icon(Icons.Filled.LinkOff, null) },
                    onClick = { open = false; unbind() },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                )
            }
            DropdownMenuItem(
                text = { Text("重命名") },
                leadingIcon = { Icon(Icons.Filled.Edit, null) },
                onClick = { open = false; menu.onRename() },
                modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
            )
            DropdownMenuItem(
                text = { Text("导出歌单…") },
                leadingIcon = { Icon(Icons.Filled.SaveAlt, null) },
                onClick = { open = false; menu.onExport() },
                modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
            )
            DropdownMenuItem(
                text = { Text("删除歌单", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(Icons.Filled.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { open = false; menu.onDelete() },
                modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
            )
        }
    }
}

@Composable
private fun DoneButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(onClick = onClick, modifier = modifier.heightIn(min = 40.dp).tvFocusRing(RoundedCornerShape(20.dp))) {
        Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("完成")
    }
}

/**
 * 编辑行：左侧移除，右侧上移 / 下移。电视和键盘都能操作，不依赖拖动和长按；
 * 平板外接键盘时 Alt + ↑↓ 直接移动当前行。
 */
@Composable
private fun EditTrackRow(
    song: Song,
    index: Int,
    count: Int,
    container: Color,
    moveFocus: FocusRequester?,
    canMove: Boolean = true,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onRemove: () -> Unit,
) {
    val shape = segmentShape(index, count)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(shape)
            .background(container)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || !event.isAltPressed) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp -> { if (index > 0) onUp(); true }
                    Key.DirectionDown -> { if (index < count - 1) onDown(); true }
                    else -> false
                }
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onRemove, modifier = Modifier.tvFocusRing(CircleShape)) {
            Icon(Icons.Filled.RemoveCircleOutline, "移除“${song.title}”", tint = MaterialTheme.colorScheme.error)
        }
        Cover(song.cover, song.title, 48.dp, corner = 12.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(song.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.artist, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (canMove) {
            IconButton(onClick = onUp, enabled = index > 0, modifier = Modifier.tvFocusRing(CircleShape)) {
                Icon(Icons.Filled.ArrowUpward, "上移“${song.title}”")
            }
            IconButton(
                onClick = onDown,
                enabled = index < count - 1,
                modifier = (if (moveFocus != null) Modifier.focusRequester(moveFocus) else Modifier).tvFocusRing(CircleShape),
            ) {
                Icon(Icons.Filled.ArrowDownward, "下移“${song.title}”")
            }
        }
    }
}

/** 添加歌曲：在默认浏览来源（绑定歌单则在绑定平台）中搜索。手机是底部面板，平板 / 电视是侧边面板。 */
@Composable
internal fun AddTracksSheet(
    search: LibrarySearchUiState,
    existing: Set<String>,
    sourceName: String? = null,
    onSearch: (String) -> Unit,
    onAdd: (Song) -> Unit,
    onDismiss: () -> Unit,
) {
    var query by rememberSaveable { mutableStateOf(search.query) }
    val field = remember { FocusRequester() }
    // 平台搜索结果同一 key 可能重复，按出现顺序加序号；输入框留在惰性列表外层
    val resultKeys = remember(search.results) { distinctKeys(search.results) { it.key } }
    TvDefaultFocus(field)
    AdaptiveSheet(
        onDismiss = onDismiss,
        title = "添加歌曲",
        subtitle = if (sourceName.isNullOrBlank()) "在默认浏览来源中搜索" else "在${sourceName}中搜索",
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth().focusRequester(field).tvFieldFocusExit(),
                singleLine = true,
                placeholder = { Text("歌曲名或歌手") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = {
                    TextButton(onClick = { onSearch(query) }, enabled = query.isNotBlank(), modifier = Modifier.tvFocusRing(CircleShape)) { Text("搜索") }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch(query) }),
            )
            // 有界高度让 LazyColumn 可以在 ModalBottomSheet / 侧边面板里测量；
            // 不要依赖 intrinsic height（惰性布局不支持 intrinsic 测量）
            LazyColumn(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .padding(top = 12.dp),
                verticalArrangement = Arrangement.spacedBy(SegmentGap),
            ) {
                when {
                    search.loading -> item(key = "loading", contentType = "loading") {
                        Column(verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
                            AppLoading(text = "正在搜索…")
                            SkeletonRows(3)
                        }
                    }
                    search.error.isNotBlank() -> item(key = "error", contentType = "error") {
                        ErrorBlock(search.error) { onSearch(query) }
                    }
                    search.query.isNotBlank() && search.results.isEmpty() -> item(key = "empty", contentType = "empty") {
                        EmptyState(
                            icon = Icons.Filled.SearchOff,
                            title = "没有找到",
                            message = "试试歌曲名加歌手。",
                        )
                    }
                }
                itemsIndexed(
                    search.results,
                    key = { index, _ -> "result:${resultKeys[index]}" },
                    contentType = { _, _ -> "result" },
                ) { index, song ->
                    val added = song.key in existing
                    SongRow(
                        title = song.title,
                        subtitle = song.subtitle,
                        cover = song.cover,
                        index = index,
                        count = search.results.size,
                        onClick = { if (!added) onAdd(song) },
                        trailing = {
                            if (added) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 4.dp)) {
                                    Icon(Icons.Filled.Check, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                    Text("已添加", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                }
                            } else {
                                Icon(
                                    Icons.AutoMirrored.Filled.PlaylistAdd,
                                    "添加“${song.title}”",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(end = 4.dp),
                                )
                            }
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaylistLoading(embedded: Boolean) {
    val window = LocalAppWindow.current
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    Column(
        Modifier.fillMaxSize().padding(start = if (embedded) 28.dp else window.gutter, end = if (embedded) 28.dp else window.gutter, top = top + 72.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        HeaderSkeleton(if (embedded) 180.dp else 132.dp)
        SkeletonRows(6)
    }
}

@Composable
private fun MissingPlaylist(onBack: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EmptyState(
            icon = Icons.AutoMirrored.Filled.PlaylistAdd,
            title = "找不到这个歌单",
            message = "它可能已被删除，或者在同步时被云端版本替换。",
            actionLabel = "返回",
            onAction = onBack,
        )
    }
}

private fun playlistMeta(songs: List<Song>): String {
    val seconds = songs.sumOf { it.duration.coerceAtLeast(0) }
    val hours = seconds / 3600
    val minutes = (seconds % 3600) / 60
    val length = when {
        seconds <= 0 -> ""
        hours > 0 -> "$hours 小时 $minutes 分"
        else -> "$minutes 分钟"
    }
    return listOf("${songs.size} 首", length).filter { it.isNotBlank() }.joinToString(" · ")
}
