package com.github.mytv.music.ui.local

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.local.LOCAL_ORIGIN_MEDIA
import com.github.mytv.music.data.local.LocalUploadRules
import com.github.mytv.music.aggregate.Availability
import com.github.mytv.music.data.local.LocalCopyKind
import com.github.mytv.music.data.local.LocalCopyRules
import com.github.mytv.music.data.local.LocalIndex
import com.github.mytv.music.data.local.LocalItem
import com.github.mytv.music.data.local.LocalLibrary
import com.github.mytv.music.data.local.LocalMatchProgress
import com.github.mytv.music.data.local.LocalMusicSettings
import com.github.mytv.music.data.local.LocalScanState
import com.github.mytv.music.ui.ConfirmDialog
import com.github.mytv.music.ui.EmptyState
import com.github.mytv.music.ui.LocalPlaylistSummary
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.PlaylistPickerSheet
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.PageScaffold
import com.github.mytv.music.ui.components.PinnedAboveList
import com.github.mytv.music.ui.components.PlatformBadge
import com.github.mytv.music.ui.components.PlayAllSplitButton
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.components.SelectionBar
import com.github.mytv.music.ui.components.SelectionPredictiveBack
import com.github.mytv.music.ui.components.SelectionState
import com.github.mytv.music.ui.components.SongRow
import com.github.mytv.music.ui.components.SwipeDelete
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.rememberRowSwipe
import com.github.mytv.music.ui.components.rememberSearchFocus
import com.github.mytv.music.ui.components.rememberSearchListState
import com.github.mytv.music.ui.components.selectionBackPreview
import com.github.mytv.music.ui.components.tvFieldFocusExit
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.formatBytes
import com.github.mytv.music.ui.formatDuration
import com.github.mytv.music.ui.library.CenteredEmpty
import com.github.mytv.music.ui.library.FilterRow
import com.github.mytv.music.ui.library.Tag
import com.github.mytv.music.ui.library.TvDefaultFocus
import com.github.mytv.music.ui.library.TwoColumns
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/** 本地音乐页的筛选：全部、没匹配、没上传（哪个云端都还没有能播的一份）、按文件夹分组。 */
internal enum class LocalFilter(val label: String) { All("全部"), Unmatched("没匹配"), NotUploaded("没上传"), Folders("文件夹") }

/**
 * 本地音乐页（设计稿第 ② 张）：只列本机的歌，云端入口移到「我的 › 云端音乐」单独一页。
 *
 * 本机视图结构照「下载」页：顶上一张占用卡片（分段条：已上传 / 已匹配 / 没匹配），再往下是播放全部、
 * “上传…”、筛选、正在上传的那一段和歌曲列表。第一次进来没有权限也没有文件夹时是空状态，
 * 主按钮“允许读取音乐”，拒绝后换成“改为选择文件夹”（系统文件夹选择器，不要权限）。
 */
@Composable
fun LocalMusicScreen(
    state: MusicUiState,
    playlists: List<LocalPlaylistSummary>,
    actions: MusicActions,
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val library = rememberLocalLibrary() ?: return
    val uploads = rememberLocalUploads() ?: return
    val window = LocalAppWindow.current
    val context = LocalContext.current
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()
    val index by library.index.collectAsStateWithLifecycle()
    val scan by library.scan.collectAsStateWithLifecycle()
    val matching by library.matching.collectAsStateWithLifecycle()
    val prefs by library.prefs.collectAsStateWithLifecycle()
    val uploadState by uploads.state.collectAsStateWithLifecycle()
    // 没有系统文件夹选择器时（电视上常见）用应用内浏览器选目录
    var folderPicker by remember { mutableStateOf(false) }
    val access = rememberLocalAccess(library, prefs, onPickInApp = { folderPicker = true })

    var filter by rememberSaveable { mutableStateOf(LocalFilter.All) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchFocus = rememberSearchFocus(searching)
    val listState = rememberLazyListState()
    val shownState = rememberSearchListState(query, listState)
    // 单栏检索时占用卡片和操作行让开，结果紧跟在搜索框下面；双栏的在左栏，不用让
    val resultsOnly = query.isNotBlank() && !window.twoPane
    // 「文件夹」视图里点进去的那个文件夹；空表示还在文件夹列表
    var openFolder by rememberSaveable { mutableStateOf<String?>(null) }
    var excludeFor by remember { mutableStateOf<FolderTarget?>(null) }
    var infoFor by remember { mutableStateOf<String?>(null) }
    var rematchFor by remember { mutableStateOf<String?>(null) }
    var pickerSongs by remember { mutableStateOf<List<Song>?>(null) }
    // 文件不在、也没有云端副本和平台版本的歌：点了打开“放不了”面板（第 ⑧ 张）
    val unplayable = rememberLocalUnplayableHost()
    val selection = remember { SelectionState() }
    SelectionPredictiveBack(selection)
    val firstFocus = remember { FocusRequester() }

    // 删除：确认框里点“删除”后开始；媒体库里的歌要系统再确认一次（Android 11 起整批一次，Android 10 逐首）
    var deleteTarget by remember { mutableStateOf<List<LocalItem>?>(null) }
    var pendingDelete by remember { mutableStateOf<List<String>?>(null) }
    var deleteConfirm by remember { mutableStateOf<CompletableDeferred<Boolean>?>(null) }
    val deleteConfirmLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        deleteConfirm?.complete(result.resultCode == Activity.RESULT_OK)
        deleteConfirm = null
    }
    val confirmSystemDelete: suspend (IntentSender) -> Boolean = { sender ->
        withContext(Dispatchers.Main) {
            val deferred = CompletableDeferred<Boolean>()
            deleteConfirm = deferred
            val launched = runCatching { deleteConfirmLauncher.launch(IntentSenderRequest.Builder(sender).build()) }.isSuccess
            if (!launched) {
                deleteConfirm = null
                deferred.complete(false)
            }
            deferred.await()
        }
    }
    val performDelete: (List<String>) -> Unit = { ids ->
        scope.launch {
            val result = library.deleteSongs(ids, confirmSystemDelete)
            val text = when {
                result.canceled && result.deleted == 0 -> "已取消删除"
                result.deleted > 0 && result.failed == 0 -> "已删除 ${result.deleted} 首"
                result.deleted > 0 -> "已删除 ${result.deleted} 首，${result.failed} 首没删掉：${result.reason}"
                result.failed > 0 -> "${result.failed} 首没删掉：${result.reason}"
                else -> ""
            }
            if (text.isNotEmpty()) snackbar.showSnackbar(text)
        }
    }
    val storagePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val ids = pendingDelete
        pendingDelete = null
        when {
            ids == null -> Unit
            granted -> performDelete(ids)
            else -> scope.launch { snackbar.showSnackbar("没有存储权限，删不了文件") }
        }
    }
    val startDelete: (List<LocalItem>) -> Unit = { items ->
        val ids = items.map { it.localId }
        // Android 9 及以下删媒体库文件要写存储权限，点删除时再申请
        val needsWrite = Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
            items.any { it.onDevice && it.row.origin == LOCAL_ORIGIN_MEDIA }
        if (needsWrite && ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            pendingDelete = ids
            storagePermission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            performDelete(ids)
        }
    }

    // 打开页面时：上次扫描超过 10 分钟就增量扫一遍（没变的文件不会再打开）
    LaunchedEffect(Unit) { library.scanIfStale() }
    // 换筛选回到文件夹列表；正在看的文件夹从列表里消失（全排除了、文件删了）也回去
    LaunchedEffect(filter) { openFolder = null }
    val browsingFolders = filter == LocalFilter.Folders && openFolder == null
    BackHandler(enabled = filter == LocalFilter.Folders && openFolder != null) { openFolder = null }

    val folders = remember(index, filter, query) {
        if (filter == LocalFilter.Folders) folderGroups(filterItems(index, LocalFilter.All, query)) else emptyList()
    }
    val shown = remember(index, filter, query, openFolder, folders) {
        when {
            filter != LocalFilter.Folders -> filterItems(index, filter, query)
            openFolder == null -> emptyList()
            else -> folders.firstOrNull { it.path == openFolder }?.items.orEmpty()
        }
    }
    val songs = remember(shown) { shown.map { it.song } }
    val playable = remember(shown) { shown.filter { it.onDevice }.map { it.song } }
    // “上传…”：这一屏里这台设备上有文件、哪个云端都还没有能播的一份的
    val uploadable = remember(shown) {
        shown.filter { it.onDevice && !LocalUploadRules.hasAnyReadyCopy(index.remotes[it.localId].orEmpty()) }.map { it.localId }
    }
    val empty = index.items.isEmpty()
    val sourcesReady = library.canScan(prefs)
    TvDefaultFocus(firstFocus, empty)
    // 只在 Wi-Fi 下上传时，“等 Wi-Fi”那句要知道现在是不是移动网络；进度一变重查一次就够
    val metered = remember(uploadState.running, uploadState.pendingCount) { LocalUploadNetwork.metered(context) }

    val selectionBar: @Composable (Modifier) -> Unit = { modifier ->
        SelectionBar(
            selection = selection,
            orderedKeys = songs.map { it.key },
            onPlay = {
                val picked = songs.filter { it.key in selection.selected }
                if (picked.isNotEmpty()) actions.play(picked.first(), picked)
            },
            onPlayNext = { actions.playSongsNext(songs.filter { it.key in selection.selected }) },
            onAddTo = { pickerSongs = songs.filter { it.key in selection.selected } },
            onFavorite = {
                val picked = songs.filter { it.key in selection.selected }
                if (picked.isNotEmpty()) actions.addFavorites(picked)
                selection.exit()
            },
            onSaveCovers = { actions.saveCovers(songs.filter { it.key in selection.selected }) },
            onRemove = {
                val picked = shown.filter { it.song.key in selection.selected }
                if (picked.isNotEmpty()) deleteTarget = picked
            },
            removeLabel = "删除",
            onExit = { selection.exit() },
            modifier = modifier.selectionBackPreview(selection),
            onUpload = {
                val picked = shown.filter { it.song.key in selection.selected }
                val ids = picked.filter { it.onDevice }.map { it.localId }
                if (ids.isEmpty()) {
                    scope.launch { snackbar.showSnackbar("选中的歌这台设备上都没有文件，传不了") }
                } else {
                    uploads.openSheet(ids)
                    selection.exit()
                }
            },
        )
    }
    val header: LazyListScope.() -> Unit = {
        if (!resultsOnly) item(key = "card", contentType = "card") {
            LocalStorageCard(index, scan, matching, onCleanMissing = { library.launch { removeMissing() } })
        }
        // 文件夹列表这一屏没有“播放全部”：先点进一个文件夹
        if (!browsingFolders && !resultsOnly) {
            item(key = "actions", contentType = "actions") {
                if (selection.active) {
                    selectionBar(Modifier.padding(top = 12.dp))
                } else {
                    Row(
                        Modifier.fillMaxWidth().padding(top = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PlayAllSplitButton(
                            onPlayAll = { playable.firstOrNull()?.let { actions.play(it, playable) } },
                            modifier = Modifier.focusRequester(firstFocus),
                            onShuffle = {
                                val list = playable.shuffled()
                                list.firstOrNull()?.let { actions.play(it, list) }
                            },
                        )
                        // 设计稿第 ② 张：播放全部旁边的“上传…”，传这一屏里还没上传的
                        if (uploadable.isNotEmpty()) {
                            TextButton(
                                onClick = { uploads.openSheet(uploadable) },
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                            ) { Text("上传…") }
                        }
                        // “其他位置”“用 myMusic 打开”不是真目录，排除不了
                        if (filter == LocalFilter.Folders) {
                            openFolder?.takeIf { it.endsWith("/") }?.let { path ->
                                TextButton(
                                    onClick = { excludeFor = FolderTarget(path, shown.size) },
                                    modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                                ) { Text("不扫描") }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        if (songs.isNotEmpty()) {
                            IconButton(onClick = { selection.start() }, modifier = Modifier.tvFocusRing(CircleShape)) {
                                Icon(Icons.Filled.Checklist, "多选")
                            }
                        }
                    }
                }
            }
        }
        item(key = "filters", contentType = "filters") {
            FilterRow(LocalFilter.entries, filter, { it.label }) { filter = it }
        }
    }
    // 固定在歌曲列表上方，不放进列表：滑到哪里点搜索都能直接输入
    val searchPinned: (@Composable () -> Unit)? = if (!searching) null else ({
        val keyboard = LocalSoftwareKeyboardController.current
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).focusRequester(searchFocus).tvFieldFocusExit(),
            singleLine = true,
            label = { Text("搜索本地音乐") },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = {
                IconButton(onClick = { query = ""; searching = false }, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Close, "关闭搜索") }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            // 边输边筛，回车只收起键盘
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
        )
        if (resultsOnly && selection.active) selectionBar(Modifier.padding(bottom = 8.dp))
    })
    val list: LazyListScope.() -> Unit = {
        localUploadSection(uploadState, index, prefs.uploadWifiOnly, metered, uploads)
        if (browsingFolders) {
            if (folders.isEmpty()) {
                item(key = "none", contentType = "empty") {
                    Text(
                        if (query.isNotBlank()) "没有找到“$query”。" else "还没有扫到歌。",
                        Modifier.padding(start = 4.dp, top = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                itemsIndexed(
                    folders,
                    key = { _, group -> "folder:${group.path}" },
                    contentType = { _, _ -> "folder" },
                ) { position, group ->
                    LocalFolderRow(
                        group = group,
                        index = position,
                        count = folders.size,
                        onOpen = { openFolder = group.path },
                        onExclude = { excludeFor = FolderTarget(group.path, group.items.size) },
                    )
                }
            }
        } else {
            if (filter == LocalFilter.Folders) {
                item(key = "folderBack", contentType = "row") {
                    FolderBackRow(openFolder.orEmpty(), shown.size, onBack = { openFolder = null })
                }
            }
            if (shown.isEmpty()) {
                item(key = "none", contentType = "empty") {
                    Text(
                        when {
                            query.isNotBlank() -> "没有找到“$query”。"
                            filter == LocalFilter.Unmatched -> "所有歌都匹配上了。"
                            filter == LocalFilter.NotUploaded -> "所有歌都上传过了。"
                            filter == LocalFilter.Folders -> "这个文件夹里没有歌。"
                            else -> "还没有扫到歌。"
                        },
                        Modifier.padding(start = 4.dp, top = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            itemsIndexed(shown, key = { _, item -> "song:${item.localId}" }, contentType = { _, _ -> "song" }) { position, item ->
                LocalSongRow(
                    item = item,
                    index = index,
                    position = position,
                    count = shown.size,
                    playing = state.current?.key == item.song.key,
                    selection = selection,
                    selectionOrder = songs,
                    onPlay = {
                        when {
                            item.onDevice -> actions.play(item.song, playable)
                            // 文件不在了，但云端副本或平台版本能放：只放这一首
                            !index.copyState(item.localId).blocked -> actions.play(item.song, listOf(item.song))
                            else -> unplayable.intercept(item.song, index.copyState(item.localId))
                        }
                    },
                    onMore = { infoFor = item.localId },
                    onDelete = { deleteTarget = listOf(item) },
                    queue = playable,
                )
            }
        }
    }

    PageScaffold(
        title = "本地音乐",
        subtitle = localPageSubtitle(index, scan, prefs.lastScanAt),
        onBack = onBack,
        actions = {
            if (!empty) {
                IconButton(
                    onClick = {
                        // 收起搜索框时关键词一起清掉，不然列表还筛着却看不到原因
                        if (searching) query = ""
                        searching = !searching
                    },
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) {
                    Icon(Icons.Filled.Search, "搜索本地音乐")
                }
            }
            if (sourcesReady) {
                IconButton(
                    onClick = { if (scan.running) library.cancelScan() else library.scan(retryFailed = true) },
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) {
                    Icon(if (scan.running) Icons.Filled.Close else Icons.Filled.Refresh, if (scan.running) "停止扫描" else "重新扫描")
                }
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.tvFocusRing(CircleShape)) {
                Icon(Icons.Filled.Settings, "本地音乐设置")
            }
        },
    ) { padding ->
        when {
            empty && !sourcesReady -> CenteredEmpty(padding, firstFocus) { LocalAccessEmpty(access) }
            empty && !index.loaded -> Box(Modifier.padding(padding))
            empty && !scan.running && scan.error.isEmpty() && prefs.lastScanAt > 0 -> CenteredEmpty(padding, firstFocus) {
                EmptyState(
                    icon = Icons.Filled.AudioFile,
                    title = "没有找到音乐",
                    message = "媒体库里没有歌，或者歌不在扫描范围里。可以把放歌的文件夹加进来。",
                    actionLabel = "添加文件夹",
                    onAction = access.pickFolder,
                )
            }
            window.twoPane -> TwoColumns(padding, if (window.isTv) 360.dp else 380.dp, header, list, shownState, searchPinned)
            else -> PinnedAboveList(padding.calculateTopPadding(), searchPinned, horizontal = window.gutter) { top ->
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = shownState,
                    contentPadding = PaddingValues(start = window.gutter, end = window.gutter, top = top, bottom = padding.calculateBottomPadding()),
                    verticalArrangement = Arrangement.spacedBy(SegmentGap),
                ) {
                    header()
                    list()
                }
            }
        }
    }

    infoFor?.let { id ->
        val item = index.byId[id]
        if (item == null) {
            infoFor = null
        } else {
            LocalTrackInfoSheet(
                item = item,
                library = library,
                preferLrc = prefs.preferLrc,
                onRematch = { rematchFor = id },
                // 先收起歌曲信息再选歌单：加完的提示（只在本机的歌带“上传”）在底部，被这张面板盖住就看不到了
                onAddToPlaylist = {
                    infoFor = null
                    pickerSongs = listOf(item.song)
                },
                onPlayNext = {
                    actions.playSongNext(item.song)
                    infoFor = null
                },
                onDelete = if (item.onDevice) ({ infoFor = null; deleteTarget = listOf(item) }) else null,
                onDismiss = { infoFor = null },
                cloudCopies = localCloudCopiesSection(
                    id,
                    index.remotes[id].orEmpty(),
                    library,
                    // 这台设备上有文件才传得了；先收起歌曲信息，上传面板不叠在它上面
                    onUpload = if (item.onDevice) ({ provider, force ->
                        infoFor = null
                        uploads.openSheet(listOf(id), force, provider)
                    }) else null,
                ),
            )
        }
    }
    LocalUnplayableSheets(
        host = unplayable,
        removeLabel = "从本地音乐移除",
        removeSummary = "只清这台设备上的记录，歌单里的这首不受影响",
        onRemove = { song -> library.launch { forget(song.id) } },
    )
    if (folderPicker) {
        LocalFolderPickerDialog(
            library = library,
            onRequestPermission = access.requestPermission,
            onDismiss = { folderPicker = false },
        )
    }
    rematchFor?.let { id ->
        val item = index.byId[id]
        if (item == null) {
            rematchFor = null
        } else {
            LocalRematchSheet(item = item, library = library, onDismiss = { rematchFor = null })
        }
    }
    excludeFor?.let { target ->
        AppAlertDialog(
            onDismissRequest = { excludeFor = null },
            title = { Text("不扫描“${folderTitle(target.path)}”？") },
            text = {
                Text(
                    "这个文件夹里的 ${target.count} 首不再扫描，也不在本地音乐里显示。" +
                        "歌单、收藏、匹配和上传记录都保留，之后可以在设置里恢复。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (openFolder == target.path) openFolder = null
                        library.launch { excludeFolder(target.path) }
                        excludeFor = null
                    },
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) { Text("不扫描") }
            },
            dismissButton = {
                TextButton(onClick = { excludeFor = null }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") }
            },
        )
    }
    deleteTarget?.let { items ->
        val count = items.size
        val anyOnDevice = items.any { it.onDevice }
        ConfirmDialog(
            title = if (count == 1) "删除「${items.first().song.title}」？" else "删除这 $count 首音乐？",
            message = when {
                count == 1 && anyOnDevice -> "会从这台设备上删除音频文件，歌单、收藏和云端副本都不受影响。"
                count == 1 -> "文件已经不在这台设备上，只从本地音乐移除这条记录，歌单和收藏不受影响。"
                anyOnDevice -> "会从这台设备上删除选中的音频文件，歌单、收藏和云端副本都不受影响。"
                else -> "这些歌的文件已经不在这台设备上，只从本地音乐移除记录，歌单和收藏不受影响。"
            },
            confirmLabel = "删除",
            danger = true,
            onConfirm = {
                startDelete(items)
                selection.exit()
            },
            onDismiss = { deleteTarget = null },
        )
    }
    pickerSongs?.let { picked ->
        PlaylistPickerSheet(
            playlists = playlists,
            onPick = { playlistId ->
                if (picked.size == 1) actions.addSongToPlaylist(playlistId, picked.first()) else actions.addSongsToPlaylist(playlistId, picked)
                pickerSongs = null
                selection.exit()
            },
            onCreate = { name ->
                actions.addSongsToNewPlaylist(name, picked)
                pickerSongs = null
                selection.exit()
            },
            onDismiss = { pickerSongs = null },
        )
    }
}

private fun filterItems(index: LocalIndex, filter: LocalFilter, query: String): List<LocalItem> {
    val text = query.trim()
    return index.items.filter { item ->
        (filter != LocalFilter.Unmatched || index.isUnmatched(item)) &&
            (filter != LocalFilter.NotUploaded || !LocalUploadRules.hasAnyReadyCopy(index.remotes[item.localId].orEmpty())) &&
            (text.isEmpty() || item.song.name.contains(text, ignoreCase = true) ||
                item.song.artist.contains(text, ignoreCase = true) ||
                item.row.displayName.contains(text, ignoreCase = true))
    }
}

private data class LocalFolderGroup(val path: String, val items: List<LocalItem>)

private data class FolderTarget(val path: String, val count: Int)

/** 按文件所在的目录分组；“用 myMusic 打开”和没有位置记录的歌各成一组。 */
private fun folderGroups(items: List<LocalItem>): List<LocalFolderGroup> {
    val collator = Collator.getInstance(Locale.CHINA)
    return items.groupBy { it.row.relativePath.ifBlank { "其他位置" } }
        .map { (path, list) -> LocalFolderGroup(path, list) }
        .sortedWith(compareBy(collator) { folderTitle(it.path) })
}

/** 文件夹行上显示的名字：路径最后一段。 */
private fun folderTitle(path: String): String =
    path.trimEnd('/').substringAfterLast('/').ifBlank { path.trimEnd('/').ifBlank { "其他位置" } }

/** 「文件夹」视图的列表行：封面取这个文件夹里的第一张，点进去看这个文件夹的歌。 */
@Composable
private fun LocalFolderRow(
    group: LocalFolderGroup,
    index: Int,
    count: Int,
    onOpen: () -> Unit,
    onExclude: () -> Unit,
) {
    val cover = group.items.firstNotNullOfOrNull { item -> item.song.cover.takeIf { it.isNotBlank() } }.orEmpty()
    val path = group.path.trimEnd('/')
    val title = folderTitle(group.path)
    SongRow(
        title = title,
        subtitle = if (path == title) "${group.items.size} 首" else "${group.items.size} 首 · $path",
        cover = cover,
        index = index,
        count = count,
        onClick = onOpen,
        // “其他位置”“用 myMusic 打开”不是真目录，排除不了
        onMore = onExclude.takeIf { group.path.endsWith("/") },
    )
}

/** 进了某个文件夹时最上面那一行：返回文件夹列表，右边写这个文件夹有几首。 */
@Composable
private fun FolderBackRow(path: String, count: Int, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TextButton(onClick = onBack, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null, Modifier.size(18.dp))
            Text("全部文件夹", Modifier.padding(start = 6.dp))
        }
        Spacer(Modifier.weight(1f))
        Text(
            "${folderTitle(path)} · $count 首",
            Modifier.padding(end = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun LocalSongRow(
    item: LocalItem,
    index: LocalIndex,
    position: Int,
    count: Int,
    playing: Boolean,
    selection: SelectionState,
    selectionOrder: List<Song>,
    onPlay: () -> Unit,
    onMore: () -> Unit,
    onDelete: () -> Unit,
    queue: List<Song>,
) {
    val window = LocalAppWindow.current
    val scheme = MaterialTheme.colorScheme
    val picking = selection.active
    val selected = item.song.key in selection.selected
    val unmatched = index.isUnmatched(item)
    val song = item.song
    val copy = index.copyState(item.localId)
    val subtitle = listOf(
        song.artist,
        when {
            // 文件不在时写现在会放哪份（云端副本照常写歌手）或为什么放不了
            !item.onDevice && copy.kind != LocalCopyKind.Cloud -> localSubtitle(song, copy)
            window.isPhone && song.duration > 0 -> formatDuration(song.duration)
            else -> ""
        },
    ).filter { it.isNotBlank() }.distinct().joinToString(" · ")
    SongRow(
        title = song.title,
        subtitle = subtitle,
        cover = song.cover,
        index = position,
        count = count,
        onClick = { if (picking) selection.tap(song.key, selectionOrder.map { it.key }) else onPlay() },
        selection = selection,
        selectionKey = song.key,
        playing = playing,
        container = if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow,
        dimmed = copy.gone,
        badges = {
            LocalSongBadge(copy)
            // 已经传到云端的歌在本机行里也标出来（设计稿第 ② 张：本机 + 网易云盘）
            if (item.onDevice) {
                index.remotes[item.localId].orEmpty()
                    .filter { it.ready }
                    .mapNotNull { it.cloudProvider }
                    .sortedBy { LocalCopyRules.CLOUD_ORDER.indexOf(it) }
                    .forEach { provider -> PlatformBadge(provider.label, Availability.Playable) }
            }
            if (unmatched) Tag("没匹配", scheme.surfaceContainerHighest, scheme.onSurfaceVariant)
        },
        trailing = when {
            picking -> {
                {
                    Icon(
                        if (selected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                        contentDescription = if (selected) "取消选择“${song.title}”" else "选择“${song.title}”",
                        tint = scheme.primary,
                    )
                }
            }
            !window.isPhone && song.duration > 0 -> {
                { Text(formatDuration(song.duration), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant) }
            }
            else -> null
        },
        onMore = if (picking) null else onMore,
        onLongClick = if (picking) null else ({ selection.enter(song.key) }),
        // 本地歌没有「下载」；左滑可以删除（删文件前先确认），收藏过的还能取消收藏
        swipe = rememberRowSwipe(
            song,
            queue,
            delete = SwipeDelete("删除", "删除本地音乐") { onDelete() },
            enabled = !picking,
        ),
    )
}

/**
 * 顶上的占用卡片：总数和大小，分段条按已上传 / 已匹配（只匹配没上传）/ 没匹配 / 等待匹配分（设计稿第 ② 张）；
 * 扫描时换成进度。有“文件不在了”的歌时给一个清理入口——只清本地音乐里的记录，歌单不受影响。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LocalStorageCard(
    index: LocalIndex,
    scan: LocalScanState,
    matching: LocalMatchProgress,
    onCleanMissing: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    // 四类互不重叠：传上去了的先算，剩下的再按匹配分
    val uploaded = index.items.filter { LocalUploadRules.isUploaded(index.remotes[it.localId].orEmpty()) }.map { it.localId }.toSet()
    val rest = index.items.filter { it.localId !in uploaded }
    val matched = rest.count { it.row.matched }
    val unmatched = rest.count { index.isUnmatched(it) }
    val pending = (rest.size - matched - unmatched).coerceAtLeast(0)
    val segments = listOf(
        Triple("已上传", uploaded.size, scheme.primary),
        Triple("已匹配", matched, scheme.tertiary),
        Triple("没匹配", unmatched, scheme.surfaceContainerHighest),
        Triple(if (matching.running) "正在匹配" else "等待匹配", pending, scheme.secondary),
    ).filter { it.second > 0 }
    val total = segments.sumOf { it.second }.coerceAtLeast(1)
    Surface(
        shape = RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
    ) {
        Column(Modifier.padding(18.dp)) {
            Text(
                "${index.items.size} 首 · ${formatBytes(index.totalBytes)}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
            )
            Text(
                if (scan.running) scanProgressLabel(scan) else "封面和歌词自动匹配，原文件不改。",
                Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (scan.running) {
                val progress = if (scan.total > 0) scan.done.toFloat() / scan.total else 0f
                if (scan.total > 0) {
                    LinearProgressIndicator(
                        progress = { progress.coerceIn(0f, 1f) },
                        modifier = Modifier.padding(top = 14.dp).fillMaxWidth(),
                    )
                } else {
                    LinearProgressIndicator(Modifier.padding(top = 14.dp).fillMaxWidth())
                }
            } else if (segments.isNotEmpty()) {
                Row(
                    Modifier
                        .padding(top = 14.dp)
                        .fillMaxWidth()
                        .height(14.dp)
                        .semantics { contentDescription = segments.joinToString("，") { "${it.first} ${it.second} 首" } },
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    segments.forEachIndexed { at, (_, value, color) ->
                        Box(
                            Modifier
                                .weight((value.toFloat() / total).coerceAtLeast(0.01f))
                                .fillMaxHeight()
                                .background(
                                    color,
                                    RoundedCornerShape(
                                        topStart = if (at == 0) 7.dp else 3.dp,
                                        bottomStart = if (at == 0) 7.dp else 3.dp,
                                        topEnd = if (at == segments.lastIndex) 7.dp else 3.dp,
                                        bottomEnd = if (at == segments.lastIndex) 7.dp else 3.dp,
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
                    segments.forEach { (label, value, color) ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(Modifier.size(10.dp).background(color, CircleShape))
                            Text("$label $value", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
                        }
                    }
                }
            }
            if (scan.error.isNotBlank() && !scan.running) {
                Text(
                    "上次扫描出错：${scan.error}",
                    Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.error,
                )
            }
            if (index.missingCount > 0 && !scan.running) {
                TextButton(
                    onClick = onCleanMissing,
                    modifier = Modifier.padding(top = 4.dp).tvFocusRing(RoundedCornerShape(20.dp)),
                ) {
                    Text("清理 ${index.missingCount} 首不在了的文件")
                }
            }
        }
    }
}

/** 权限和文件夹两条路，空状态和设置页共用。 */
internal class LocalAccess(
    val hasPermission: Boolean,
    val denied: Boolean,
    val requestPermission: () -> Unit,
    val pickFolder: () -> Unit,
)

/**
 * [onPickInApp] 是没有系统文件夹选择器时（电视上常见）走应用内浏览器的入口；
 * 没给就退回 Snackbar 说明。
 */
@Composable
internal fun rememberLocalAccess(
    library: LocalLibrary,
    prefs: LocalMusicSettings,
    onPickInApp: (() -> Unit)? = null,
): LocalAccess {
    val context = LocalContext.current
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()
    val canPickFolder = rememberCanPickFolder()
    val pickInApp = rememberUpdatedState(onPickInApp)
    var granted by remember { mutableStateOf(library.hasAudioPermission()) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        val changed = ok != granted
        granted = ok
        // 拒绝也要记下来（空状态换成“改为选择文件夹”）；允许时回到前台那次检查可能已经处理过，别重复扫描
        if (changed || !ok) library.onPermissionChanged(ok)
    }
    // 权限状态不能只记在界面里：用户可能从应用设置里打开或收回，回到前台时重新查一次
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val now = library.hasAudioPermission()
        if (now != granted) {
            granted = now
            library.onPermissionChanged(now)
        }
    }
    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scope.launch {
                if (!library.addFolder(uri)) snackbar.showSnackbar("这个文件夹读不了，换一个试试")
            }
        }
    }
    return LocalAccess(
        hasPermission = granted,
        denied = prefs.permissionDenied && !granted,
        requestPermission = {
            val activity = context.findActivity()
            val permission = library.audioPermission()
            // 拒绝过两次后系统不再弹框，只能去应用设置里打开
            val blocked = prefs.permissionDenied && activity != null &&
                !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
            if (blocked) openAppSettings(context) else permissionLauncher.launch(permission)
        },
        pickFolder = {
            val fallback = pickInApp.value
            if (!canPickFolder) {
                if (fallback != null) fallback()
                else scope.launch { snackbar.showSnackbar("这台设备没有文件夹选择器") }
            } else {
                runCatching { folderLauncher.launch(null) }.onFailure {
                    if (fallback != null) fallback()
                    else scope.launch { snackbar.showSnackbar("这台设备没有文件夹选择器") }
                }
            }
        },
    )
}

@Composable
private fun LocalAccessEmpty(access: LocalAccess) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        when {
            !access.denied -> EmptyState(
                icon = Icons.Filled.AudioFile,
                title = "扫描手机里的歌",
                message = "只读取音乐文件的信息和标签，不改文件，也不会自己上传。封面和歌词会自动补上。",
                actionLabel = "允许读取音乐",
                onAction = access.requestPermission,
            )
            else -> EmptyState(
                icon = Icons.Filled.Folder,
                title = "改为选择文件夹",
                message = "没有读取音乐的权限也能用：选一个放歌的文件夹，连子文件夹一起只读里面的歌。",
                actionLabel = "改为选择文件夹",
                onAction = access.pickFolder,
            )
        }
        // 两条路都给：拒绝后仍能回头允许权限；没拒绝时也能只选文件夹
        if (access.denied) {
            TextButton(onClick = access.requestPermission, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) {
                Text("仍然允许读取整个媒体库")
            }
        } else {
            TextButton(onClick = access.pickFolder, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) {
                Text("只选择文件夹")
            }
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun openAppSettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
