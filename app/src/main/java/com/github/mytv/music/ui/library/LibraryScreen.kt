package com.github.mytv.music.ui.library

import androidx.compose.runtime.collectAsState
import com.github.mytv.music.playback.karaoke.TakeStore
import androidx.compose.material.icons.filled.Mic
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.SyncProblem
import androidx.compose.material.icons.outlined.Cloud
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.AppDropdownMenu
import com.github.mytv.music.ui.components.ConnectedFocusScale
import com.github.mytv.music.ui.components.DropdownMenuItem
import com.github.mytv.music.ui.components.FilledIconButton
import com.github.mytv.music.ui.components.FocusSurface
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.IconTone
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.LocalOverlayPadding
import com.github.mytv.music.ui.components.PageScaffold
import com.github.mytv.music.ui.components.PlaylistGroupTabs
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.components.Skeleton
import com.github.mytv.music.ui.components.SkeletonRows
import com.github.mytv.music.ui.components.SplitLeadingButton
import com.github.mytv.music.ui.components.SplitTrailingButton
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.TvFocusFill
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.splitLeadingFocusShape
import com.github.mytv.music.ui.components.splitTrailingFocusShape
import com.github.mytv.music.ui.components.tvCardFocus
import com.github.mytv.music.ui.components.tvFieldFocusExit
import com.github.mytv.music.ui.components.tvFocusRing
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SplitButtonDefaults
import androidx.compose.material3.SplitButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.DOWNLOAD_DONE
import com.github.mytv.music.data.DOWNLOAD_FAILED
import com.github.mytv.music.data.DownloadRecord
import com.github.mytv.music.data.ListenTaskState
import com.github.mytv.music.data.LibraryPlaylistSort
import com.github.mytv.music.data.native.KugouWelfare
import com.github.mytv.music.data.native.SodaProvider
import com.github.mytv.music.ui.KugouWelfareUi
import com.github.mytv.music.ui.SodaWelfareUi
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.SavedSong
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.stats.StatsBrief
import com.github.mytv.music.data.stats.formatListenDuration
import com.github.mytv.music.data.sync.SyncStatus
import com.github.mytv.music.data.sync.SyncUiState
import com.github.mytv.music.ui.Cover
import com.github.mytv.music.ui.EmptyState
import com.github.mytv.music.ui.InputDialog
import com.github.mytv.music.ui.LocalPlaylistSummary
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.providerName
import com.github.mytv.music.ui.playlistGroupOf
import com.github.mytv.music.ui.adaptive.DialogAvoidsFold
import com.github.mytv.music.ui.adaptive.FoldRow
import com.github.mytv.music.ui.adaptive.LocalFoldPane
import com.github.mytv.music.ui.adaptive.bottom
import com.github.mytv.music.ui.formatBytes
import com.github.mytv.music.ui.relativeTime
import com.github.mytv.music.ui.song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import com.github.mytv.music.ui.local.LocalMusicEntryRow
import com.github.mytv.music.ui.local.rememberCloudEntryShort
import com.github.mytv.music.ui.local.rememberCloudEntrySummary
import com.github.mytv.music.ui.local.rememberLocalEntrySummary
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

/** “我的”页面的跳转。设置入口只在手机上出现（平板和电视在导航栏底部）。 */
class LibraryNav(
    val openSettings: () -> Unit,
    val openSync: () -> Unit,
    val openPlaylist: (String) -> Unit,
    val openFavorites: () -> Unit,
    val openHistory: () -> Unit,
    val openDownloads: () -> Unit,
    val openCharts: () -> Unit,
    val openWelfare: () -> Unit,
    val openKugouWelfare: () -> Unit = {},
    val openLocalMusic: () -> Unit = {},
    val openCloudMusic: () -> Unit = {},
    val openKaraokeTakes: () -> Unit = {},
    val openStats: () -> Unit = {},
    val openHarness: () -> Unit = {},
)

/**
 * 新建菜单：新建歌单、导入歌单链接、从文件导入。三端只是外形不同。
 * [onPhoneFile] 只在电视上有：装了文件管理器时 [onFile] 会拉起它，手机扫码传文件要另给一个入口。
 */
private class NewMenu(
    val onCreate: () -> Unit,
    val onLink: () -> Unit,
    val onFile: () -> Unit,
    val onPhoneFile: (() -> Unit)? = null,
)

private class LibraryPlaylists(
    val groups: Map<String, List<LocalPlaylistSummary>>,
    val order: LibraryPlaylistOrder,
    source: String?,
    val listState: LazyListState,
    val selectSource: (String?) -> Unit,
) {
    val hasPlatformSources = groups.keys.any { it.isNotBlank() }
    val source = source?.takeIf { hasPlatformSources && (it.isBlank() || it in groups) }
    val visible = this.source?.let { mapOf(it to groups[it].orEmpty()) } ?: groups
}

@Composable
fun LibraryScreen(
    state: MusicUiState,
    favorites: List<SavedSong>,
    history: List<SavedSong>,
    downloads: List<DownloadRecord>,
    playlists: List<LocalPlaylistSummary>,
    order: LibraryPlaylistOrder = LibraryPlaylistOrder(),
    covers: Map<String, List<String>>,
    sync: SyncUiState,
    listen: ListenTaskState,
    soda: SodaWelfareUi,
    kugou: KugouWelfareUi,
    actions: MusicActions,
    nav: LibraryNav,
    detailPane: @Composable (playlistId: String, onClosed: () -> Unit) -> Unit,
    statsBrief: StatsBrief = StatsBrief(),
    harnessConnected: Boolean = false,
) {
    val window = LocalAppWindow.current
    val sodaLoggedIn = state.cookies[SodaProvider.SODA_PROVIDER_ID].orEmpty().isNotBlank()
    val kugouLoggedIn = state.cookies[KugouWelfare.KUGOU_PROVIDER_ID].orEmpty().isNotBlank()
    var createOpen by remember { mutableStateOf(false) }
    var linkOpen by remember { mutableStateOf(false) }
    var playlistSource by rememberSaveable { mutableStateOf<String?>(null) }
    val groups = remember(playlists, order) { libraryPlaylistGroups(sortLibraryPlaylists(playlists, order)) }
    val listState = rememberLazyListState()
    val libraryPlaylists = LibraryPlaylists(groups, order, playlistSource, listState) { source ->
        playlistSource = source
        // tab 只管下面的歌单：已经滚过 tab 时回到 tab 这一项（钉在顶上，下面紧接新分组的第一张），
        // 没滚过就不动，磁贴和入口留在原处
        val tabs = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == PlaylistSourcesKey }?.index
        if (tabs != null) {
            val first = listState.firstVisibleItemIndex
            if (first > tabs || (first == tabs && listState.firstVisibleItemScrollOffset > 0)) listState.requestScrollToItem(tabs)
        }
    }
    val importFile = rememberImportLauncher(actions)
    var phoneFileOpen by remember { mutableStateOf(false) }
    if (phoneFileOpen) TvFileUploadHost(actions, onDismiss = { phoneFileOpen = false })
    val menu = remember(importFile) {
        NewMenu({ createOpen = true }, { linkOpen = true }, importFile, { phoneFileOpen = true })
    }
    val stats = rememberLibraryStats(favorites, history, downloads)
    LaunchedEffect(Unit) {
        actions.syncIfStaleOnScreen()
        actions.syncBoundPlaylistsOnScreen()
    }

    when {
        window.isTv -> TvLibrary(state, history, libraryPlaylists, covers, sync, stats, listen, soda, kugou, sodaLoggedIn, kugouLoggedIn, actions, nav, menu, statsBrief, harnessConnected)
        window.isTablet && window.twoPane -> TabletLibrary(libraryPlaylists, covers, sync, stats, favorites, listen, soda, kugou, sodaLoggedIn, kugouLoggedIn, actions, nav, menu, detailPane, state.providers, statsBrief, harnessConnected)
        else -> PhoneLibrary(libraryPlaylists, covers, sync, stats, favorites, listen, soda, kugou, sodaLoggedIn, kugouLoggedIn, actions, nav, menu, state.providers, statsBrief, harnessConnected)
    }

    if (createOpen) {
        InputDialog(
            title = "新建歌单",
            label = "歌单名称",
            confirmLabel = "创建",
            onConfirm = { name ->
                actions.createPlaylist(name)
                if (libraryPlaylists.source?.isNotBlank() == true) libraryPlaylists.selectSource("")
            },
            onDismiss = { createOpen = false },
        )
    }
    if (linkOpen) {
        LinkImportDialog(
            isLink = actions::isLink,
            onImport = actions::importLink,
            onDismiss = { linkOpen = false },
        )
    }
}

// ---------------- 手机（以及 600–839dp 的平板） ----------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PhoneLibrary(
    playlists: LibraryPlaylists,
    covers: Map<String, List<String>>,
    sync: SyncUiState,
    stats: LibraryStats,
    favorites: List<SavedSong>,
    listen: ListenTaskState,
    soda: SodaWelfareUi,
    kugou: KugouWelfareUi,
    sodaLoggedIn: Boolean,
    kugouLoggedIn: Boolean,
    actions: MusicActions,
    nav: LibraryNav,
    menu: NewMenu,
    providers: List<ProviderInfo> = emptyList(),
    statsBrief: StatsBrief = StatsBrief(),
    harnessConnected: Boolean = false,
) {
    val karaokeTakes = TakeStore.takes.collectAsState().value.size
    val window = LocalAppWindow.current
    val settled = rememberSettled()
    val conflictIds = sync.conflicts.map { it.playlistId }.toSet()
    PageScaffold(
        title = "我的",
        subtitle = syncHeadline(sync),
        actions = {
            SyncCloudButton(sync, nav.openSync)
            if (window.isPhone) {
                IconButton(onClick = nav.openSettings, modifier = Modifier.tvFocusRing(CircleShape)) {
                    Icon(Icons.Filled.Settings, "设置")
                }
            }
        },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
            state = playlists.listState,
            contentPadding = PaddingValues(
                start = window.gutter,
                end = window.gutter,
                bottom = padding.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(SegmentGap),
        ) {
            syncAlertItem(sync, nav)
            item(key = "bento", contentType = "bento") {
                LibraryBento(
                    stats = stats,
                    onFavorites = nav.openFavorites,
                    // 解码和播放都交给 VM 的后台任务，回调里不做全量 JSON 解析
                    onPlayFavorites = favorites.takeIf { it.isNotEmpty() }?.let { list ->
                        { actions.playSavedSongs(list) }
                    },
                    onHistory = nav.openHistory,
                    onCloudMusic = nav.openCloudMusic,
                    onDownloads = nav.openDownloads,
                    tileHeight = if (window.isPhone) 100.dp else 112.dp,
                )
            }
            libraryEntryItems(soda, kugou, sodaLoggedIn, kugouLoggedIn, listen, sync, nav, karaokeTakes, statsBrief, harnessConnected)
            item(key = "plHead", contentType = "section") { PlaylistsHead(playlists, menu, actions) }
            playlistSourcesHeader(playlists, providers)
            playlistItems(playlists, covers, sync, conflictIds, settled, null, onOpen = nav.openPlaylist, onCreate = menu.onCreate, providers = providers)
        }
    }
}

internal fun libraryPlaylistGroups(playlists: List<LocalPlaylistSummary>): Map<String, List<LocalPlaylistSummary>> =
    playlists.groupBy { playlistGroupOf(it) }
        .entries.sortedBy { it.key.isNotEmpty() }.associate { it.key to it.value }

/** 分组 tab 的数量：null 是「全部」；歌单库的本地 tab 没有本地歌单时也保留，显示 0。 */
internal fun libraryPlaylistTabCounts(
    groups: Map<String, List<LocalPlaylistSummary>>,
    includeEmptyLocal: Boolean = false,
): Map<String?, Int> = buildMap {
    put(null, groups.values.sumOf { it.size })
    if (includeEmptyLocal || "" in groups) put("", groups[""]?.size ?: 0)
    groups.forEach { (id, playlists) -> if (id.isNotBlank()) put(id, playlists.size) }
}

private fun playlistGroupName(providerId: String, providers: List<ProviderInfo>): String =
    if (providerId.isBlank()) "本地歌单" else providerName(providers, providerId)

/** 「歌单」标题：右边是新建；排序单独一行，窄屏和大字体也不会把新建按钮挤没。 */
@Composable
private fun PlaylistsHead(playlists: LibraryPlaylists, menu: NewMenu, actions: MusicActions) {
    Column {
        SectionLabel(
            "歌单",
            trailing = {
                if (!playlists.hasPlatformSources) {
                    CountTag("${playlists.visible.values.sumOf { it.size }} 个")
                    Spacer(Modifier.width(8.dp))
                }
                NewPlaylistSplitButton(menu)
            },
        )
        PlaylistSortControls(
            order = playlists.order,
            onSort = actions::setLibraryPlaylistSort,
            onReverse = actions::toggleLibraryPlaylistReverse,
            modifier = Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp, bottom = 8.dp),
        )
    }
}

/** 两个独立控制：排序方式菜单，以及可长按的整体反序。两者都写入本机偏好。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlaylistSortControls(
    order: LibraryPlaylistOrder,
    onSort: (LibraryPlaylistSort) -> Unit,
    onReverse: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by remember { mutableStateOf(false) }
    val triggerFocus = remember { FocusRequester() }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
    ) {
        Box {
            TextButton(
                onClick = { expanded = true },
                modifier = Modifier.focusRequester(triggerFocus).tvFocusRing(RoundedCornerShape(50)),
            ) {
                Icon(Icons.AutoMirrored.Filled.Sort, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(order.sort.label, maxLines = 1)
                Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(18.dp))
            }
            AppDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false },
                restoreFocus = triggerFocus,
                shape = RoundedCornerShape(20.dp),
            ) {
                LibraryPlaylistSort.entries.forEach { sort ->
                    DropdownMenuItem(
                        text = { Text(sort.label) },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.Sort, null) },
                        trailingIcon = if (sort == order.sort) ({ Icon(Icons.Filled.Check, "当前排序") }) else null,
                        onClick = { expanded = false; onSort(sort) },
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                    )
                }
            }
        }
        val reverseLabel = if (order.reversed) "取消歌单反序" else "歌单反序"
        TvFocusFill { fill ->
            Box(
                Modifier
                    .size(48.dp)
                    .tvFocusRing(CircleShape)
                    .clip(CircleShape)
                    .background(if (order.reversed) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .then(fill.paint)
                    .combinedClickable(
                        onClickLabel = reverseLabel,
                        onLongClickLabel = reverseLabel,
                        onClick = onReverse,
                        onLongClick = onReverse,
                    )
                    .semantics {
                        contentDescription = reverseLabel
                        stateDescription = if (order.reversed) "已反序" else "正序"
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.SwapVert,
                    null,
                    tint = if (order.reversed) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** 分组 tab 那一项的 key：切换分组时按它找回 tab 的位置。 */
private const val PlaylistSourcesKey = "playlistSources"

@Composable
private fun PlaylistSourceTabs(
    playlists: LibraryPlaylists,
    providers: List<ProviderInfo>,
    modifier: Modifier = Modifier,
) {
    if (!playlists.hasPlatformSources) return
    // 歌单库的「本地」固定出现（哪怕暂时没有本地歌单），平台分组只在有绑定歌单时才有 tab
    PlaylistGroupTabs(
        groups = listOf("") + playlists.groups.keys.filter { it.isNotBlank() },
        selected = playlists.source,
        providers = providers,
        onSelect = playlists.selectSource,
        modifier = modifier,
        counts = libraryPlaylistTabCounts(playlists.groups, includeEmptyLocal = true),
    )
}

/** 手机、平板：分组 tab 接在「歌单」标题后面，往下滚时钉在顶上。它只筛歌单，上面的磁贴和入口不跟着变。 */
@OptIn(ExperimentalFoundationApi::class)
private fun LazyListScope.playlistSourcesHeader(playlists: LibraryPlaylists, providers: List<ProviderInfo>) {
    if (!playlists.hasPlatformSources) return
    stickyHeader(key = PlaylistSourcesKey, contentType = PlaylistSourcesKey) {
        PlaylistSourceTabs(playlists, providers)
    }
}

/** 冲突、失败要处理，放在列表最上面；同步中只看页头副标题和云朵，不出卡片，免得进页面时歌单上下跳。 */
private fun syncNeedsAttention(sync: SyncUiState): Boolean =
    sync.conflicts.isNotEmpty() || (sync.account != null && sync.error.isNotBlank())

private fun LazyListScope.syncAlertItem(sync: SyncUiState, nav: LibraryNav) {
    if (!syncNeedsAttention(sync)) return
    item(key = "syncAlert", contentType = "card") {
        SyncStatusCard(sync, nav.openSync, Modifier.padding(bottom = 12.dp))
    }
}

private fun LazyListScope.libraryEntryItems(
    soda: SodaWelfareUi,
    kugou: KugouWelfareUi,
    sodaLoggedIn: Boolean,
    kugouLoggedIn: Boolean,
    listen: ListenTaskState,
    sync: SyncUiState,
    nav: LibraryNav,
    karaokeTakes: Int,
    statsBrief: StatsBrief,
    harnessConnected: Boolean,
) {
    item(key = "harness", contentType = "card") {
        ListRow(
            title = "myHarness",
            index = 0,
            count = 2,
            onClick = nav.openHarness,
            icon = Icons.Filled.AutoAwesome,
            iconTone = IconTone.Primary,
            summary = "用你接入的模型排查播放、分析收听、整理设置",
            value = if (harnessConnected) "已连接" else "接入模型",
            modifier = Modifier.padding(top = 12.dp),
        )
    }
    item(key = "listeningStats", contentType = "card") {
        ListRow(
            title = "听歌统计",
            index = 1,
            count = 2,
            onClick = nav.openStats,
            icon = Icons.Filled.Insights,
            iconTone = IconTone.Primary,
            summary = if (statsBrief.todayMs > 0) {
                "今天 ${formatListenDuration(statsBrief.todayMs)} · 本周 ${formatListenDuration(statsBrief.weekMs)}"
            } else {
                "今天还没听 · 本周 ${formatListenDuration(statsBrief.weekMs)}"
            },
            value = if (statsBrief.weekMs > 0) formatListenDuration(statsBrief.weekMs) else "查看",
        )
    }
    // 本地音乐是音乐库，单独一行（有 K 歌录音时和它一组）；已登录平台的会员入口另成一组
    val localCount = if (karaokeTakes > 0) 2 else 1
    item(key = "localMusic", contentType = "card") {
        LocalMusicEntryRow(nav.openLocalMusic, index = 0, count = localCount, modifier = Modifier.padding(top = 12.dp))
    }
    if (karaokeTakes > 0) {
        item(key = "karaokeTakes", contentType = "card") {
            ListRow(
                title = "K 歌录音",
                index = 1,
                count = 2,
                onClick = nav.openKaraokeTakes,
                icon = Icons.Filled.Mic,
                iconTone = IconTone.Secondary,
                value = "$karaokeTakes 条",
            )
        }
    }
    val welfareCount = listOf(sodaLoggedIn, kugouLoggedIn).count { it }
    if (sodaLoggedIn) {
        item(key = "welfare", contentType = "card") {
            WelfareEntryCard(soda, listen.todayMinutes, nav.openWelfare, index = 0, count = welfareCount, modifier = Modifier.padding(top = 12.dp))
        }
    }
    if (kugouLoggedIn) {
        item(key = "kugouWelfare", contentType = "card") {
            KugouWelfareEntryCard(
                kugou,
                nav.openKugouWelfare,
                index = if (sodaLoggedIn) 1 else 0,
                count = welfareCount,
                modifier = if (sodaLoggedIn) Modifier else Modifier.padding(top = 12.dp),
            )
        }
    }
    // 没连接同步：仍在会员入口后面、歌单前面
    if (sync.account == null && !syncNeedsAttention(sync)) {
        item(key = "sync", contentType = "card") { SyncStatusCard(sync, nav.openSync, Modifier.padding(top = 12.dp)) }
    }
}

/** 歌单列表：手机、平板共用。selectedId 非空时用于平板的列表 + 详情。 */
private fun LazyListScope.playlistItems(
    playlists: LibraryPlaylists,
    covers: Map<String, List<String>>,
    sync: SyncUiState,
    conflictIds: Set<String>,
    settled: Boolean,
    selectedId: String?,
    onOpen: (String) -> Unit,
    onCreate: () -> Unit,
    providers: List<ProviderInfo> = emptyList(),
) {
    if (playlists.visible.values.all { it.isEmpty() }) {
        item(key = "plEmpty", contentType = "empty") {
            if (!settled) {
                SkeletonRows(3)
            } else {
                EmptyState(
                    icon = Icons.AutoMirrored.Filled.PlaylistAdd,
                    title = "还没有自建歌单",
                    message = "新建歌单后可以添加歌曲、调整顺序，并同步到 GitHub Gist、Gitee 或 WebDAV。",
                    actionLabel = "新建歌单",
                    onAction = onCreate,
                )
            }
        }
        return
    }
    playlists.visible.forEach { (providerId, group) ->
        // 「全部」下按组插小标题；数量已经写在 tab 上。没有 tab（只有本地歌单）时不分组，「歌单」旁边挂总数
        if (playlists.source == null && playlists.hasPlatformSources) {
            item(key = "plGroup:$providerId", contentType = "section") {
                SectionLabel(playlistGroupName(providerId, providers))
            }
        }
        itemsIndexed(
            group,
            key = { _, it -> "pl:${it.id}" },
            contentType = { _, _ -> "playlist" },
        ) { index, playlist ->
            val conflict = playlist.id in conflictIds
            ListRow(
                title = playlist.name,
                index = index,
                count = group.size,
                onClick = { onOpen(playlist.id) },
                selected = playlist.id == selectedId,
                summary = playlistRowSummary(playlist),
                leading = { PlaylistMosaic(covers[playlist.id].orEmpty(), playlist.name, 52.dp, 14.dp) },
                // 没连接同步时页头已经写了「本机音乐库」，每行不再挂「仅本机」，行尾回到箭头
                trailing = if (sync.account != null || conflict) ({ PlaylistSyncTag(playlist, sync, conflict) }) else null,
            )
        }
    }
}

/** 绑定歌单本来就排在它的平台分组里，摘要不再写「已绑定X」。 */
internal fun playlistRowSummary(playlist: LocalPlaylistSummary): String {
    val time = relativeTime(playlist.updatedAt).ifBlank { "刚创建" }
    return "${playlist.trackCount} 首 · $time"
}

// ---------------- 平板 ≥840dp：列表 + 详情 ----------------

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun TabletLibrary(
    playlists: LibraryPlaylists,
    covers: Map<String, List<String>>,
    sync: SyncUiState,
    stats: LibraryStats,
    favorites: List<SavedSong>,
    listen: ListenTaskState,
    soda: SodaWelfareUi,
    kugou: KugouWelfareUi,
    sodaLoggedIn: Boolean,
    kugouLoggedIn: Boolean,
    actions: MusicActions,
    nav: LibraryNav,
    menu: NewMenu,
    detailPane: @Composable (playlistId: String, onClosed: () -> Unit) -> Unit,
    providers: List<ProviderInfo> = emptyList(),
    statsBrief: StatsBrief = StatsBrief(),
    harnessConnected: Boolean = false,
) {
    val karaokeTakes = TakeStore.takes.collectAsState().value.size
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val visible = playlists.visible.values
    val selected = selectedId?.takeIf { id -> visible.any { group -> group.any { it.id == id } } }
        ?: visible.firstOrNull()?.firstOrNull()?.id
    // 默认选中的第一项要记住：排序或播放时间变化时，右栏不该跟着跳到另一张歌单。
    // 这只是同步的状态修正，没有挂起或绘制时序依赖，用带 key 的 SideEffect。
    SideEffect(selected) { if (selected != null && selected != selectedId) selectedId = selected }
    val settled = rememberSettled()
    val conflictIds = sync.conflicts.map { it.playlistId }.toSet()
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = LocalOverlayPadding.current.calculateBottomPadding()
    // 书本姿态、双竖：列表收到折痕为止，详情在折痕另一侧；双横：列表在上屏、详情在下屏
    FoldRow(
        startWidth = 380.dp,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
        start = {
            LazyColumn(
                Modifier.fillMaxHeight().padding(top = top),
                state = playlists.listState,
                contentPadding = PaddingValues(start = 24.dp, end = 16.dp, top = 28.dp, bottom = LocalFoldPane.current.bottom(bottom + 24.dp)),
                verticalArrangement = Arrangement.spacedBy(SegmentGap),
            ) {
                item(key = "head", contentType = "header") {
                    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("我的", Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold)
                            Text(
                                syncHeadline(sync),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        SyncCloudButton(sync, nav.openSync)
                    }
                }
                syncAlertItem(sync, nav)
                item(key = "bento", contentType = "bento") {
                    val onPlayFavorites: (() -> Unit)? = favorites.takeIf { it.isNotEmpty() }?.let { list ->
                        { actions.playSavedSongs(list) }
                    }
                    // 按列表实际宽度选排法：平常 380dp 的列表放得下“左大右二”；
                    // 书本姿态下列表收到折痕为止（Pixel Fold 不到 300dp），改成一行三张小卡
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        if (maxWidth < LibraryBentoRowWidth) {
                            LibraryBentoRow(
                                stats = stats,
                                onFavorites = nav.openFavorites,
                                onPlayFavorites = onPlayFavorites,
                                onHistory = nav.openHistory,
                                onCloudMusic = nav.openCloudMusic,
                                onDownloads = nav.openDownloads,
                            )
                        } else {
                            LibraryBento(
                                stats = stats,
                                onFavorites = nav.openFavorites,
                                onPlayFavorites = onPlayFavorites,
                                onHistory = nav.openHistory,
                                onCloudMusic = nav.openCloudMusic,
                                onDownloads = nav.openDownloads,
                                tileHeight = 84.dp,
                                compact = true,
                            )
                        }
                    }
                }
                libraryEntryItems(soda, kugou, sodaLoggedIn, kugouLoggedIn, listen, sync, nav, karaokeTakes, statsBrief, harnessConnected)
                item(key = "plHead", contentType = "section") { PlaylistsHead(playlists, menu, actions) }
                playlistSourcesHeader(playlists, providers)
                playlistItems(playlists, covers, sync, conflictIds, settled, selected, onOpen = { selectedId = it }, onCreate = menu.onCreate, providers = providers)
            }
        },
        end = {
            Surface(
                modifier = Modifier.fillMaxHeight(),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                // 双横叠在下屏时圆角朝上，平常朝左贴着列表
                shape = if (LocalFoldPane.current?.stacked == true) {
                    RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
                } else {
                    RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp)
                },
            ) {
                if (selected != null) {
                    androidx.compose.runtime.key(selected) {
                        detailPane(selected) { selectedId = null }
                    }
                } else if (settled) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        EmptyState(
                            icon = Icons.Filled.LibraryMusic,
                            title = "选择或新建一个歌单",
                            message = "歌单内容会显示在这里，不用跳页。",
                            actionLabel = "新建歌单",
                            onAction = menu.onCreate,
                        )
                    }
                }
            }
        },
    )
}

// ---------------- 电视：磁贴行 + 自建歌单行 + 最近播放行 ----------------

@Composable
private fun TvLibrary(
    state: MusicUiState,
    history: List<SavedSong>,
    playlists: LibraryPlaylists,
    covers: Map<String, List<String>>,
    sync: SyncUiState,
    stats: LibraryStats,
    listen: ListenTaskState,
    soda: SodaWelfareUi,
    kugou: KugouWelfareUi,
    sodaLoggedIn: Boolean,
    kugouLoggedIn: Boolean,
    actions: MusicActions,
    nav: LibraryNav,
    menu: NewMenu,
    statsBrief: StatsBrief = StatsBrief(),
    harnessConnected: Boolean = false,
) {
    val karaokeTakes = TakeStore.takes.collectAsState().value.size
    val window = LocalAppWindow.current
    val first = remember { FocusRequester() }
    var newOpen by remember { mutableStateOf(false) }
    val conflictIds = sync.conflicts.map { it.playlistId }.toSet()
    // 最近播放的 payload 解码放在页面层：惰性项被回收再进入时不会重做
    val recent by produceState(initialValue = emptyList<Song>(), history) {
        value = withContext(Dispatchers.IO) { history.take(24).map { it.song() } }
    }
    TvDefaultFocus(first)
    PageScaffold(
        title = "我的",
        subtitle = syncHeadline(sync),
        actions = { SyncCloudButton(sync, nav.openSync) },
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            state = playlists.listState,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            item(key = "tiles", contentType = "bento") {
                // 磁贴加起来比屏宽：不横向滚动的话 Row 把后面几块压成一条缝，方向键也走不过去。
                // 横向滚动后焦点移到哪块，哪块自己滚进来。
                // 喜欢、最近播放、下载、本地音乐在前：宽 220 + 170 + 170 + 190，加间距和左边距 48 正好一屏（960dp 的电视去掉导航 872dp）；
                // 已登录平台的会员往右走才看得到，颜色也压低一级
                Row(
                    Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = window.gutter, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    TvTile(
                        modifier = Modifier.width(220.dp).focusRequester(first),
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = nav.openFavorites,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            HeartBadge(48.dp)
                            // 大数字和“首喜欢的歌”分开读会变成“0，首喜欢的歌”
                            Column(Modifier.clearAndSetSemantics { contentDescription = "喜欢的歌，${stats.favorites} 首" }) {
                                Text(stats.favorites.toString(), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.ExtraBold)
                                Text("首喜欢的歌", style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                    TvTile(
                        modifier = Modifier.width(170.dp),
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        content = MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = nav.openHistory,
                    ) {
                        Text("最近播放", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(stats.historyLabel, style = MaterialTheme.typography.bodyMedium)
                    }
                    TvTile(
                        modifier = Modifier.width(170.dp),
                        container = MaterialTheme.colorScheme.surfaceContainerHigh,
                        content = MaterialTheme.colorScheme.onSurface,
                        onClick = nav.openCloudMusic,
                    ) {
                        Text("云端音乐", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(rememberCloudEntrySummary(), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    }
                    TvTile(
                        modifier = Modifier.width(170.dp),
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = nav.openDownloads,
                    ) {
                        Text("下载", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(stats.downloadLabel, style = MaterialTheme.typography.bodyMedium)
                    }
                    TvTile(
                        modifier = Modifier.width(190.dp),
                        container = MaterialTheme.colorScheme.primaryContainer,
                        content = MaterialTheme.colorScheme.onPrimaryContainer,
                        onClick = nav.openStats,
                    ) {
                        Text("听歌统计", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            if (statsBrief.weekMs > 0) "本周 ${formatListenDuration(statsBrief.weekMs)}" else "看看听了什么",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                        )
                    }
                    TvTile(
                        modifier = Modifier.width(190.dp),
                        container = MaterialTheme.colorScheme.secondaryContainer,
                        content = MaterialTheme.colorScheme.onSecondaryContainer,
                        onClick = nav.openLocalMusic,
                    ) {
                        Text("本地音乐", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(rememberLocalEntrySummary(), style = MaterialTheme.typography.bodyMedium, maxLines = 2)
                    }
                    TvTile(
                        modifier = Modifier.width(190.dp),
                        container = MaterialTheme.colorScheme.tertiaryContainer,
                        content = MaterialTheme.colorScheme.onTertiaryContainer,
                        onClick = nav.openHarness,
                    ) {
                        Text("myHarness", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text(
                            if (harnessConnected) "已连接 · 问模型" else "接入模型",
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 2,
                        )
                    }
                    if (karaokeTakes > 0) {
                        TvTile(
                            modifier = Modifier.width(170.dp),
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer,
                            onClick = nav.openKaraokeTakes,
                        ) {
                            Text("K 歌录音", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text("$karaokeTakes 条", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (sodaLoggedIn) {
                        TvTile(
                            modifier = Modifier.width(220.dp),
                            container = MaterialTheme.colorScheme.surfaceContainerHigh,
                            content = MaterialTheme.colorScheme.onSurface,
                            onClick = nav.openWelfare,
                        ) {
                            Text("汽水天天送会员", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(welfareHeadline(soda, listen.todayMinutes), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (kugouLoggedIn) {
                        TvTile(
                            modifier = Modifier.width(240.dp),
                            container = MaterialTheme.colorScheme.surfaceContainerHigh,
                            content = MaterialTheme.colorScheme.onSurface,
                            onClick = nav.openKugouWelfare,
                        ) {
                            Text("酷狗概念版领会员", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(kugouWelfareHeadline(kugou), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            // 排序控制只影响下面的歌单；分组 tab 仍只负责筛选，默认焦点留在「喜欢」。
            item(key = PlaylistSourcesKey, contentType = PlaylistSourcesKey) {
                Column {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = window.gutter),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "歌单",
                            Modifier.weight(1f).padding(bottom = 4.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        PlaylistSortControls(
                            order = playlists.order,
                            onSort = actions::setLibraryPlaylistSort,
                            onReverse = actions::toggleLibraryPlaylistReverse,
                        )
                    }
                    if (playlists.hasPlatformSources) {
                        PlaylistSourceTabs(playlists, state.providers, Modifier.padding(horizontal = window.gutter))
                    }
                }
            }
            val sources = if (playlists.source == null) listOf("") + playlists.visible.keys.filter { it.isNotEmpty() }
            else playlists.visible.keys
            sources.forEach { providerId ->
                val group = playlists.visible[providerId].orEmpty()
                val name = playlistGroupName(providerId, state.providers)
                item(key = "playlists:$providerId", contentType = "row") {
                    // 有 tab 时数量写在 tab 上
                    TvRow(if (playlists.hasPlatformSources) name else "$name · ${group.size} 个") {
                        if (providerId == sources.firstOrNull()) {
                            item(key = "new", contentType = "card") {
                                TvNewCard(onClick = { newOpen = true })
                            }
                        }
                        items(group, key = { it.id }, contentType = { "playlist" }) { playlist ->
                            val conflict = playlist.id in conflictIds
                            TvCard(
                                title = playlist.name,
                                onClick = { nav.openPlaylist(playlist.id) },
                                art = { PlaylistMosaic(covers[playlist.id].orEmpty(), playlist.name, 150.dp, 20.dp) },
                                // 没连接同步时页头已经写了「本机音乐库」，卡片下不再挂「仅本机」
                                footer = if (sync.account != null || conflict) ({ PlaylistSyncTag(playlist, sync, conflict) }) else null,
                            )
                        }
                    }
                }
            }
            // 「最近播放」不是歌单，不跟着分组 tab 显示或隐藏
            if (history.isNotEmpty()) {
                item(key = "recent", contentType = "row") {
                    TvRow("最近播放") {
                        items(recent, key = { "recent:${it.key}" }, contentType = { "song" }) { song ->
                            TvCard(
                                title = song.title,
                                subtitle = song.artist,
                                playing = state.current?.key == song.key,
                                onClick = { actions.play(song, recent) },
                                art = { Cover(song.cover, song.title, 150.dp, corner = 20.dp) },
                            )
                        }
                    }
                }
            }
        }
    }
    if (newOpen) {
        val focus = remember { FocusRequester() }
        TvDefaultFocus(focus)
        AdaptiveSheet(onDismiss = { newOpen = false }, title = "新建", subtitle = "选择创建方式") {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
                val context = LocalContext.current
                // 有文件管理器（例如 MT 管理器）时「从文件导入」直接拉起它；另给一条扫码从手机传的路，
                // 它的选择器打不开或一选就闪退时还能换这条
                val canPickLocal = remember(context) {
                    hasRealActivity(context, Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"))
                }
                val rows = buildList {
                    add(Triple(Icons.AutoMirrored.Filled.PlaylistAdd, "新建歌单", menu.onCreate))
                    add(Triple(Icons.Filled.Link, "导入歌单链接", menu.onLink))
                    add(Triple(Icons.Filled.FileOpen, "从文件导入", menu.onFile))
                    menu.onPhoneFile?.takeIf { canPickLocal }?.let {
                        add(Triple(Icons.Filled.PhoneAndroid, "用手机传文件", it))
                    }
                }
                rows.forEachIndexed { index, (icon, label, action) ->
                    ListRow(
                        title = label,
                        index = index,
                        count = rows.size,
                        onClick = { newOpen = false; action() },
                        modifier = if (index == 0) Modifier.focusRequester(focus) else Modifier,
                        icon = icon,
                        showChevron = false,
                    )
                }
                Text(
                    "“从文件导入”认得本应用歌单、整库备份和洛雪 .lxmc；电视上的文件管理器打不开时，用“用手机传文件”扫码从手机上传。",
                    Modifier.padding(start = 4.dp, top = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun TvTile(
    modifier: Modifier,
    container: Color,
    content: Color,
    onClick: () -> Unit,
    body: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(28.dp)
    FocusSurface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 140.dp).tvCardFocus(shape),
        shape = shape,
        color = container,
        contentColor = content,
    ) {
        Column(
            Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
            content = body,
        )
    }
}

@Composable
private fun TvRow(title: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    val window = LocalAppWindow.current
    Column {
        Text(
            title,
            Modifier.padding(start = window.gutter, bottom = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = window.gutter, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            content = content,
        )
    }
}

@Composable
private fun TvNewCard(onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.width(150.dp)) {
        FocusSurface(
            onClick = onClick,
            modifier = Modifier.size(150.dp).tvCardFocus(shape),
            shape = shape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.primary,
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, "新建", Modifier.size(48.dp)) }
        }
        Text("新建", Modifier.padding(top = 10.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun TvCard(
    title: String,
    onClick: () -> Unit,
    art: @Composable () -> Unit,
    subtitle: String = "",
    playing: Boolean = false,
    footer: (@Composable () -> Unit)? = null,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.width(150.dp)) {
        Box(
            Modifier
                .size(150.dp)
                .tvCardFocus(shape)
                .clip(shape)
                // 标题在可点区域外面，读屏要靠这里读出是哪张卡片
                .semantics {
                    contentDescription = listOf(title, subtitle).filter { it.isNotBlank() }.joinToString("，")
                    if (playing) stateDescription = "正在播放"
                }
                // 焦点只看描边和放大，封面上不再盖一层状态色
                .clickable(interactionSource = null, indication = null, onClick = onClick),
        ) { art() }
        Text(
            title,
            Modifier.padding(top = 10.dp),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = if (playing) FontWeight.Bold else FontWeight.SemiBold,
            color = if (playing) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (subtitle.isNotBlank()) {
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        footer?.let { Box(Modifier.padding(top = 6.dp)) { it() } }
    }
}

// ---------------- 磁贴 ----------------

internal class LibraryStats(
    val favorites: Int,
    val favoriteLatest: Long,
    val historyToday: Int,
    val historyTotal: Int,
    val downloadsDone: Int,
    val downloadsActive: Int,
    val downloadsFailed: Int,
    val downloadBytes: Long,
) {
    val historyLabel: String get() = when {
        historyToday > 0 -> "今天 $historyToday 首"
        historyTotal > 0 -> "共 $historyTotal 首"
        else -> "还没有记录"
    }
    val downloadLabel: String get() = when {
        downloadsActive > 0 -> "$downloadsActive 首下载中"
        downloadsFailed > 0 -> "$downloadsFailed 首下载失败"
        downloadsDone > 0 -> "$downloadsDone 首 · ${formatBytes(downloadBytes)}"
        else -> "还没有下载"
    }
}

@Composable
internal fun rememberLibraryStats(
    favorites: List<SavedSong>,
    history: List<SavedSong>,
    downloads: List<DownloadRecord>,
): LibraryStats {
    // 文件大小要走磁盘；放在组合里同步做会让下载进度每次更新都卡主线程。
    // 只以“已完成记录的路径”为 key：其他字段变化不重读磁盘，完成状态变化才重读。
    val donePaths = remember(downloads) {
        downloads.filter { it.state == DOWNLOAD_DONE }.map { it.path }
    }
    val downloadBytes by produceState(initialValue = 0L, donePaths) {
        value = withContext(Dispatchers.IO) {
            donePaths.sumOf { path -> runCatching { File(path).length() }.getOrDefault(0L) }
        }
    }
    return remember(favorites, history, downloads, downloadBytes) {
        val today = startOfToday()
        val done = downloads.filter { it.state == DOWNLOAD_DONE }
        LibraryStats(
            favorites = favorites.size,
            favoriteLatest = favorites.maxOfOrNull { it.updatedAt } ?: 0L,
            historyToday = history.count { it.updatedAt >= today },
            historyTotal = history.size,
            downloadsDone = done.size,
            downloadsActive = downloads.count { it.state != DOWNLOAD_DONE && it.state != DOWNLOAD_FAILED },
            downloadsFailed = downloads.count { it.state == DOWNLOAD_FAILED },
            downloadBytes = downloadBytes,
        )
    }
}

@Composable
private fun LibraryBento(
    stats: LibraryStats,
    onFavorites: () -> Unit,
    onPlayFavorites: (() -> Unit)?,
    onHistory: () -> Unit,
    onCloudMusic: () -> Unit,
    onDownloads: () -> Unit,
    tileHeight: Dp,
    compact: Boolean = false,
) {
    // 顶行并排最近播放和云端音乐；下面一行喜欢占左边，下载在右边。
    // 高度用 heightIn，字号放大时磁贴跟着长高
    val shape = RoundedCornerShape(28.dp)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SmallTile(
                title = if (compact) "最近" else "最近播放",
                detail = stats.historyLabel,
                container = MaterialTheme.colorScheme.tertiaryContainer,
                content = MaterialTheme.colorScheme.onTertiaryContainer,
                onClick = onHistory,
                modifier = Modifier.weight(1f).heightIn(min = tileHeight),
            )
            SmallTile(
                title = if (compact) "云端" else "云端音乐",
                detail = rememberCloudEntrySummary(),
                container = MaterialTheme.colorScheme.surfaceContainerHigh,
                content = MaterialTheme.colorScheme.onSurface,
                onClick = onCloudMusic,
                modifier = Modifier.weight(1f).heightIn(min = tileHeight),
            )
        }
        Row(
            Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FocusSurface(
                onClick = onFavorites,
                modifier = Modifier
                    .weight(1.2f)
                    .fillMaxHeight()
                    .heightIn(min = tileHeight)
                    .tvFocusRing(shape),
                shape = shape,
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            ) {
                Box {
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        HeartBadge(if (compact) 44.dp else 56.dp)
                        // 大数字和“首喜欢的歌”分开读会变成“0，首喜欢的歌”
                        Column(
                            Modifier
                                .padding(end = if (onPlayFavorites != null) 44.dp else 0.dp)
                                .clearAndSetSemantics { contentDescription = "喜欢的歌，${stats.favorites} 首" },
                        ) {
                            Text(
                                stats.favorites.toString(),
                                style = if (compact) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.displaySmall,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            Text("首喜欢的歌", style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    if (onPlayFavorites != null) {
                        FilledIconButton(
                            onClick = onPlayFavorites,
                            modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp).tvFocusRing(CircleShape),
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) { Icon(Icons.Filled.PlayArrow, "播放喜欢的歌") }
                    }
                }
            }
            SmallTile(
                title = "下载",
                detail = stats.downloadLabel,
                container = MaterialTheme.colorScheme.secondaryContainer,
                content = MaterialTheme.colorScheme.onSecondaryContainer,
                onClick = onDownloads,
                modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = tileHeight),
            )
        }
    }
}

@Composable
private fun SmallTile(title: String, detail: String, container: Color, content: Color, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(28.dp)
    FocusSurface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().tvFocusRing(shape),
        shape = shape,
        color = container,
        contentColor = content,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            // 0.8 透明度在 tertiary / secondaryContainer 上只有约 4:1，14sp 正文要 4.5:1
            Text(detail, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/** 列表比这窄时，顶上的卡片改成一行小卡（[LibraryBentoRow]）。平板平常的列表内容宽 340dp，不会触发。 */
internal val LibraryBentoRowWidth = 300.dp

/**
 * 窄列表（书本姿态下收到折痕为止的左页）的一行四张小卡：喜欢、最近、云端、下载。
 * 小卡放不下长文案，最近、云端和下载只写数量。
 */
@Composable
private fun LibraryBentoRow(
    stats: LibraryStats,
    onFavorites: () -> Unit,
    onPlayFavorites: (() -> Unit)?,
    onHistory: () -> Unit,
    onCloudMusic: () -> Unit,
    onDownloads: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 喜欢那张要放播放键，比另外两张宽一点
        FocusSurface(
            onClick = onFavorites,
            modifier = Modifier.weight(1.3f).fillMaxHeight().heightIn(min = 96.dp).tvFocusRing(shape),
            shape = shape,
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ) {
            Box {
                Column(
                    Modifier.fillMaxSize().padding(12.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    HeartBadge(28.dp)
                    // 大数字和“首喜欢的歌”分开读会变成“0，首喜欢的歌”
                    Column(Modifier.clearAndSetSemantics { contentDescription = "喜欢的歌，${stats.favorites} 首" }) {
                        Text(stats.favorites.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                        Text("首喜欢的歌", style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (onPlayFavorites != null) {
                    FilledIconButton(
                        onClick = onPlayFavorites,
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).tvFocusRing(CircleShape),
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) { Icon(Icons.Filled.PlayArrow, "播放喜欢的歌") }
                }
            }
        }
        MiniTile(
            title = "最近",
            detail = when {
                stats.historyToday > 0 -> "今天 ${stats.historyToday} 首"
                stats.historyTotal > 0 -> "共 ${stats.historyTotal} 首"
                else -> "暂无记录"
            },
            container = MaterialTheme.colorScheme.tertiaryContainer,
            content = MaterialTheme.colorScheme.onTertiaryContainer,
            onClick = onHistory,
            shape = shape,
        )
        MiniTile(
            title = "云端",
            detail = rememberCloudEntryShort(),
            container = MaterialTheme.colorScheme.surfaceContainerHigh,
            content = MaterialTheme.colorScheme.onSurface,
            onClick = onCloudMusic,
            shape = shape,
        )
        MiniTile(
            title = "下载",
            detail = when {
                stats.downloadsActive > 0 -> "${stats.downloadsActive} 首下载中"
                stats.downloadsFailed > 0 -> "${stats.downloadsFailed} 首下载失败"
                stats.downloadsDone > 0 -> "${stats.downloadsDone} 首"
                else -> "暂无下载"
            },
            container = MaterialTheme.colorScheme.secondaryContainer,
            content = MaterialTheme.colorScheme.onSecondaryContainer,
            onClick = onDownloads,
            shape = shape,
        )
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.MiniTile(
    title: String,
    detail: String,
    container: Color,
    content: Color,
    onClick: () -> Unit,
    shape: androidx.compose.ui.graphics.Shape,
) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 96.dp).tvFocusRing(shape),
        shape = shape,
        color = container,
        contentColor = content,
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 10.dp, vertical = 12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Text(detail, style = MaterialTheme.typography.labelMedium)
        }
    }
}

/** 爱心放在 Cookie 形状里：形状只是装饰。 */
@Composable
internal fun HeartBadge(size: Dp) {
    Box(
        Modifier
            .size(size)
            .clip(MaterialShapes.Cookie9Sided.toShape())
            .background(MaterialTheme.colorScheme.primary),
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Filled.Favorite, null, Modifier.size(size * 0.5f), tint = MaterialTheme.colorScheme.onPrimary)
    }
}

// ---------------- 同步状态 ----------------

internal fun syncHeadline(sync: SyncUiState): String {
    val account = sync.account ?: return "本机音乐库 · 未连接同步"
    return when {
        sync.status == SyncStatus.Syncing -> "正在同步到 ${sync.providerLabel}…"
        sync.conflicts.isNotEmpty() -> "${sync.providerLabel} · ${sync.conflicts.size} 个冲突待处理"
        sync.error.isNotBlank() -> "${sync.providerLabel} · 上次同步失败"
        account.lastSyncedAt <= 0 -> "已连接 ${sync.providerLabel} · 尚未同步"
        else -> "已同步到 ${sync.providerLabel} · ${relativeTime(account.lastSyncedAt)}"
    }
}

private fun syncIcon(sync: SyncUiState): ImageVector = when {
    sync.account == null -> Icons.Filled.CloudOff
    sync.status == SyncStatus.Syncing -> Icons.Filled.CloudSync
    sync.conflicts.isNotEmpty() || sync.error.isNotBlank() -> Icons.Filled.SyncProblem
    else -> Icons.Filled.CloudDone
}

/** 右上角的云朵：图标形状区分状态，冲突时再加一个小红点，读屏读出完整状态。 */
@Composable
private fun SyncCloudButton(sync: SyncUiState, onClick: () -> Unit) {
    val attention = sync.conflicts.isNotEmpty() || (sync.account != null && sync.error.isNotBlank())
    IconButton(
        onClick = onClick,
        modifier = Modifier
            .tvFocusRing(CircleShape)
            .semantics { contentDescription = "音乐库同步：${syncHeadline(sync)}" },
    ) {
        BadgedBox(badge = { if (attention) Badge() }) {
            Icon(if (sync.account == null) Icons.Outlined.Cloud else syncIcon(sync), null)
        }
    }
}

/**
 * 只在需要用户动手时出现：冲突、失败放在列表最上面（[syncAlertItem]），未连接放在会员入口后面。
 * 同步中、同步正常时状态只写在标题下面和右上角的云朵上。
 */
@Composable
private fun SyncStatusCard(sync: SyncUiState, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val (title, summary, tone) = when {
        sync.conflicts.isNotEmpty() -> Triple(
            "${sync.conflicts.size} 个歌单有冲突",
            "本机和云端都改过，处理前不会上传",
            IconTone.Error,
        )
        sync.account != null && sync.error.isNotBlank() -> Triple("同步失败", sync.error, IconTone.Error)
        sync.account == null -> Triple("把音乐库同步到云端", "连接 GitHub Gist、Gitee 或 WebDAV，同步歌单、收藏和平台账号", IconTone.Secondary)
        else -> return
    }
    ListRow(
        title = title,
        index = 0,
        count = 1,
        onClick = onOpen,
        modifier = modifier,
        icon = if (sync.account == null) Icons.Filled.CloudUpload else syncIcon(sync),
        iconTone = tone,
        summary = summary,
    )
}

/** 歌单的同步状态：文字 + 图标，不只靠颜色。 */
@Composable
internal fun PlaylistSyncTag(playlist: LocalPlaylistSummary, sync: SyncUiState, conflict: Boolean) {
    PlaylistSyncTag(dirty = playlist.dirty, sync = sync, conflict = conflict)
}

@Composable
internal fun PlaylistSyncTag(dirty: Boolean, sync: SyncUiState, conflict: Boolean, long: Boolean = false) {
    val scheme = MaterialTheme.colorScheme
    val (label, colors) = when {
        conflict -> "有冲突" to (scheme.errorContainer to scheme.onErrorContainer)
        sync.account == null -> "仅本机" to (scheme.surfaceContainerHighest to scheme.onSurfaceVariant)
        dirty -> "待同步" to (scheme.tertiaryContainer to scheme.onTertiaryContainer)
        else -> (if (long) "已同步到 ${sync.providerLabel}" else "已同步") to (scheme.secondaryContainer to scheme.onSecondaryContainer)
    }
    val icon = when {
        conflict -> Icons.Filled.SyncProblem
        sync.account == null -> Icons.Filled.CloudOff
        dirty -> Icons.Filled.CloudUpload
        else -> Icons.Filled.CloudDone
    }
    Tag(label, colors.first, colors.second, icon)
}

@Composable
internal fun Tag(text: String, container: Color, content: Color, icon: ImageVector? = null) {
    Row(
        Modifier
            .heightIn(min = 24.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(container)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(14.dp), tint = content)
        Text(text, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = content, maxLines = 1)
    }
}

@Composable
internal fun CountTag(text: String) {
    Tag(text, MaterialTheme.colorScheme.secondaryContainer, MaterialTheme.colorScheme.onSecondaryContainer)
}

// ---------------- 新建菜单 ----------------

/** 新建：「歌单」标题右边的 Split button，手机、平板、两栏都用这一个；电视用 [TvNewCard] 打开同样三项。 */
@Composable
private fun NewPlaylistSplitButton(menu: NewMenu, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val triggerFocus = remember { FocusRequester() }
    SplitButton(
        modifier = modifier,
        leadingButton = {
            SplitLeadingButton(onClick = menu.onCreate, modifier = Modifier.tvFocusRing(splitLeadingFocusShape(), ConnectedFocusScale)) {
                Icon(Icons.Filled.Add, null, Modifier.size(SplitButtonDefaults.LeadingIconSize))
                Spacer(Modifier.width(8.dp))
                Text("新建歌单", maxLines = 1)
            }
        },
        trailingButton = {
            Box {
                SplitTrailingButton(
                    checked = expanded,
                    onCheckedChange = { expanded = it },
                    modifier = Modifier.focusRequester(triggerFocus).tvFocusRing(splitTrailingFocusShape(expanded), ConnectedFocusScale).semantics {
                        contentDescription = "更多新建方式"
                        stateDescription = if (expanded) "已展开" else "已收起"
                    },
                ) {
                    Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(SplitButtonDefaults.TrailingIconSize))
                }
                AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, restoreFocus = triggerFocus, shape = RoundedCornerShape(20.dp)) {
                    DropdownMenuItem(
                        text = { Text("导入歌单链接") },
                        leadingIcon = { Icon(Icons.Filled.Link, null) },
                        onClick = { expanded = false; menu.onLink() },
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                    )
                    DropdownMenuItem(
                        text = { Text("从文件导入") },
                        leadingIcon = { Icon(Icons.Filled.FileOpen, null) },
                        onClick = { expanded = false; menu.onFile() },
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                    )
                }
            }
        },
    )
}

/** 导入歌单链接：识别后打开歌单详情，在那里可以“存到本地歌单”。 */
@Composable
private fun LinkImportDialog(isLink: (String) -> Boolean, onImport: (String) -> Unit, onDismiss: () -> Unit) {
    var value by remember { mutableStateOf("") }
    val valid = value.isNotBlank() && isLink(value)
    val submit = {
        if (valid) {
            onImport(value.trim())
            onDismiss()
        }
    }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            DialogAvoidsFold()
            Text("导入歌单链接")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "粘贴平台歌单或专辑的分享链接。识别后打开详情，点“存到本地歌单”保存。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    label = { Text("链接") },
                    singleLine = true,
                    isError = value.isNotBlank() && !valid,
                    supportingText = if (value.isNotBlank() && !valid) ({ Text("没有识别到平台链接") }) else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { submit() }),
                    modifier = Modifier.fillMaxWidth().tvFieldFocusExit(),
                )
            }
        },
        confirmButton = { TextButton(onClick = submit, enabled = valid, modifier = Modifier.tvFocusRing(CircleShape)) { Text("识别") } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") } },
    )
}

/**
 * 从文件导入：系统文件选择器（SAF）。按内容认：本应用歌单文件、洛雪 .lxmc / .json 先出预览，整库备份照旧合并。
 * 类型放开成 any——.lxmc 没有登记的 MIME（gzip 报 application/gzip 或 octet-stream），限定类型就选不到。
 * 没有选择器（不少电视盒子）时出二维码，手机扫码把文件传过来（[TvFileUploadHost]）。
 */
@Composable
internal fun rememberImportLauncher(actions: MusicActions): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(actions::openImport)
    }
    var phoneUpload by remember { mutableStateOf(false) }
    if (phoneUpload) TvFileUploadHost(actions, onDismiss = { phoneUpload = false })
    val context = LocalContext.current
    return remember(launcher, context) {
        {
            // 电视的占位应用也能解析 OPEN_DOCUMENT，launch 不抛异常、只弹「没有应用」，所以先查
            if (!hasRealActivity(context, Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*"))) {
                phoneUpload = true
            } else {
                try {
                    launcher.launch(arrayOf("*/*"))
                } catch (error: ActivityNotFoundException) {
                    phoneUpload = true
                }
            }
        }
    }
}

@Composable
internal fun rememberExportLauncher(actions: MusicActions): () -> Unit {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(actions::exportLibrary)
    }
    val onMissing = rememberMissingPicker()
    return remember(launcher, onMissing) {
        {
            try {
                launcher.launch("mymusic-library.json")
            } catch (error: ActivityNotFoundException) {
                onMissing()
            }
        }
    }
}

/** 不少电视盒子没有系统文件选择器，launch 会抛 ActivityNotFoundException；用 Snackbar 说明而不是崩溃。 */
@Composable
private fun rememberMissingPicker(): () -> Unit {
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()
    return remember(snackbar, scope) {
        { scope.launch { snackbar.showSnackbar("这台设备没有系统文件选择器，无法选择文件") } }
    }
}

// ---------------- 封面拼贴 ----------------

/** 自建歌单封面：前 4 首歌的封面拼成 2×2；不够 4 张时用首字占位，一张都没有就是单个首字封面。 */
@Composable
internal fun PlaylistMosaic(covers: List<String>, name: String, size: Dp, corner: Dp) {
    if (covers.isEmpty()) {
        Cover("", name, size, corner = corner)
        return
    }
    val tile = (size - 1.dp) / 2
    Column(
        Modifier.size(size).clip(RoundedCornerShape(corner)),
        verticalArrangement = Arrangement.spacedBy(1.dp),
    ) {
        for (row in 0 until 2) {
            Row(horizontalArrangement = Arrangement.spacedBy(1.dp)) {
                for (col in 0 until 2) {
                    val url = covers.getOrNull(row * 2 + col).orEmpty()
                    Cover(url, name, tile, corner = 0.dp, fontSize = tile.value * 0.4f)
                }
            }
        }
    }
}

// ---------------- 通用：撤销、加载、电视焦点 ----------------

/** 页面自己的撤销 Snackbar：外壳的 SnackbarHost 不对页面开放，这里就近显示在浮层上方。 */
@Stable
internal class UndoController(val host: SnackbarHostState, private val scope: CoroutineScope, private val long: Boolean) {
    fun show(message: String, undo: () -> Unit) {
        scope.launch {
            host.currentSnackbarData?.dismiss()
            val result = host.showSnackbar(
                message = message,
                actionLabel = "撤销",
                duration = if (long) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) undo()
        }
    }
}

@Composable
internal fun rememberUndo(): UndoController {
    val host = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()
    val tv = LocalAppWindow.current.isTv
    return remember(host, scope, tv) { UndoController(host, scope, tv) }
}

/** Room 的列表初始值是空列表；300ms 内先显示骨架，避免一闪而过的空状态。 */
@Composable
internal fun rememberSettled(delayMs: Long = 300): Boolean {
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(delayMs)
        settled = true
    }
    return settled
}

/** 电视：进入页面后把焦点放到默认元素上。等布局挂上，未就绪时在 2 秒内继续重试。 */
@Composable
internal fun TvDefaultFocus(requester: FocusRequester, key: Any? = Unit) {
    if (!LocalAppWindow.current.isTv) return
    LaunchedEffect(key) {
        delay(120)
        requester.requestFocusWithRetry()
    }
}

@Composable
internal fun HeaderSkeleton(cover: Dp) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Skeleton(Modifier.size(cover), RoundedCornerShape(28.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Skeleton(Modifier.fillMaxWidth(0.7f).height(24.dp), CircleShape)
            Skeleton(Modifier.fillMaxWidth(0.4f).height(14.dp), CircleShape)
        }
    }
}

internal fun PaddingValues.withGutter(horizontal: Dp, extraBottom: Dp = 0.dp): PaddingValues = PaddingValues(
    start = horizontal,
    end = horizontal,
    top = calculateTopPadding(),
    bottom = calculateBottomPadding() + extraBottom,
)

internal fun startOfToday(): Long {
    val zone = ZoneId.systemDefault()
    return LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
}

/** 单条记录的日期文案；批量分组请用 [prepareHistory]，那里 today 只算一次。 */
internal fun dayLabel(millis: Long): String =
    LibraryDates.dayLabel(millis, LibraryDates.today())

/** 时间标签使用线程安全的 DateTimeFormatter，可在后台与主线程共用。 */
internal fun timeLabel(millis: Long): String = LibraryDates.timeLabel(millis)
