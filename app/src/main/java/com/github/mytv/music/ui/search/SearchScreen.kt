@file:OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)

package com.github.mytv.music.ui.search

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import com.github.mytv.music.ui.components.AppDropdownMenu
import com.github.mytv.music.ui.components.AppLoading
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.DropdownMenuItem
import com.github.mytv.music.ui.components.FilledTonalButton
import com.github.mytv.music.ui.components.FocusSurface
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.LocalOverlayPadding
import com.github.mytv.music.ui.components.PlatformBadges
import com.github.mytv.music.ui.components.PlayButtonSize
import com.github.mytv.music.ui.components.PlayPauseButton
import com.github.mytv.music.ui.components.Posture
import com.github.mytv.music.ui.components.ProviderIcon
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.components.SelectionBar
import com.github.mytv.music.ui.components.SelectionPredictiveBack
import com.github.mytv.music.ui.components.SelectionState
import com.github.mytv.music.ui.components.Skeleton
import com.github.mytv.music.ui.components.SkeletonRows
import com.github.mytv.music.ui.components.SongRow
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.TvFocusFill
import com.github.mytv.music.ui.components.backGestureProgress
import com.github.mytv.music.ui.components.rememberRowSwipe
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.segmentShape
import com.github.mytv.music.ui.components.selectionBackPreview
import com.github.mytv.music.ui.components.tvCardFocus
import com.github.mytv.music.ui.components.tvFieldFocusExit
import com.github.mytv.music.ui.components.tvFocusOutline
import com.github.mytv.music.ui.components.tvFocusRing
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.music.widget.SearchRequest
import com.github.mytv.music.aggregate.AggregationSettings
import com.github.mytv.music.aggregate.Availability
import com.github.mytv.music.aggregate.CanonicalCollection
import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.CollectionSource
import com.github.mytv.music.aggregate.ProviderSearchState
import com.github.mytv.music.aggregate.ProviderStatus
import com.github.mytv.music.aggregate.SearchStatus
import com.github.mytv.music.aggregate.availabilityOf
import com.github.mytv.music.data.INTERFACE_SCALE_DEFAULT
import com.github.mytv.music.data.INTERFACE_SCALE_RANGE
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.SavedSong
import com.github.mytv.music.data.SearchKind
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.playlist.FAVORITES_LIST_NAME
import com.github.mytv.music.data.playlist.PlaylistSongHit
import com.github.mytv.music.recognize.RecognitionPhase
import com.github.mytv.music.recognize.RecognitionUiState
import com.github.mytv.music.ui.Cover
import com.github.mytv.music.ui.CoverBox
import com.github.mytv.music.ui.LocalPlaylistSummary
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.PlaylistPickerSheet
import com.github.mytv.music.ui.SearchUiState
import com.github.mytv.music.ui.TrackActionsSheet
import com.github.mytv.music.ui.adaptive.FoldRow
import com.github.mytv.music.ui.adaptive.LocalFoldPane
import com.github.mytv.music.ui.adaptive.bottom
import com.github.mytv.music.ui.adaptive.foldAnchor
import com.github.mytv.music.ui.adaptive.rememberFoldAnchor
import com.github.mytv.music.ui.adaptive.rememberFoldSplit
import com.github.mytv.music.ui.formatDuration
import com.github.mytv.music.ui.linkProviderId
import com.github.mytv.music.ui.providerMark
import com.github.mytv.music.ui.providerName
import com.github.mytv.music.ui.theme.LocalAppearance
import com.github.mytv.music.ui.theme.unscaledDp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.coroutines.cancellation.CancellationException

private val FailedStatuses = setOf(ProviderStatus.Timeout, ProviderStatus.Error, ProviderStatus.Skipped)
private val SearchKinds = listOf(SearchKind.Song, SearchKind.Playlist, SearchKind.Album, SearchKind.Artist, SearchKind.MyPlaylists)
private val UrlPattern = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
private val TwoPaneLeft = 320.dp
private val TvLeft = 300.dp

/**
 * 搜索页共用的稳定依赖。每个字段单独用 State 暴露：输入、结果和播放行各自只订阅自己的字段，
 * 整包 SearchUiState/MusicUiState 变化不会让所有接收者失去跳过机会。
 */
private class SearchCtx(
    val query: State<String>,
    val submittedQuery: State<String>,
    val kind: State<SearchKind>,
    val groups: State<List<CanonicalTrack>>,
    val collections: State<List<CanonicalCollection>>,
    val providerStates: State<Map<String, ProviderSearchState>>,
    val collectionProviderStates: State<Map<String, ProviderSearchState>>,
    val aggregateStatus: State<SearchStatus>,
    val collectionStatus: State<SearchStatus>,
    val loading: State<Boolean>,
    val appLoading: State<Boolean>,
    val hasMore: State<Boolean>,
    val error: State<String>,
    val myHits: State<List<PlaylistSongHit>>,
    val history: State<List<String>>,
    val suggestions: State<List<String>>,
    val hotKeywords: State<List<String>>,
    val providers: State<List<ProviderInfo>>,
    val aggregation: State<AggregationSettings>,
    val cookies: State<Map<String, String>>,
    val playing: State<Boolean>,
    val currentTrackId: State<String?>,
    val favoriteKeys: State<Set<String>>,
    val currentKey: State<String?>,
    val playlists: State<List<LocalPlaylistSummary>>,
    val actions: MusicActions,
    val openSettings: () -> Unit,
    val submit: (String) -> Unit,
    val loadHotKeywords: () -> Unit,
    val removeHistory: (String) -> Unit,
    val clearHistory: () -> Unit,
    val openActions: (CanonicalTrack) -> Unit,
) {
    val landing: Boolean get() = submittedQuery.value.isBlank()
    val hasQuery: Boolean get() = submittedQuery.value.isNotBlank()

    /** 歌曲结果的多选状态，key 是聚合曲目 id；换关键词或换结果类型时退出。 */
    val selection = SelectionState()
    var pickerOpen: Boolean by mutableStateOf(false)

    fun play(track: CanonicalTrack) = actions.playTrack(track, groups.value)
    fun playNext(track: CanonicalTrack) = actions.playTracksNext(listOf(track))
    fun isCurrent(track: CanonicalTrack) = currentTrackId.value == track.id
    fun openSource(track: CanonicalTrack) = actions.openSource(track, groups.value)
}

/** 由稳定的 State 引用构造 SearchCtx；页面和 UI 测试入口共用，避免两套字段列表漂移。 */
private fun buildSearchCtx(
    actions: MusicActions,
    appState: State<MusicUiState>,
    searchState: State<SearchUiState>,
    favoritesState: State<List<SavedSong>>,
    playlistsState: State<List<LocalPlaylistSummary>>,
    openSettings: () -> Unit,
    submit: (String) -> Unit,
    removeHistory: (String) -> Unit,
    clearHistory: () -> Unit,
    openActions: (CanonicalTrack) -> Unit,
    loadHotKeywords: () -> Unit = {},
): SearchCtx = SearchCtx(
    query = derivedStateOf { searchState.value.query },
    submittedQuery = derivedStateOf { searchState.value.submittedQuery },
    kind = derivedStateOf { searchState.value.kind },
    groups = derivedStateOf { searchState.value.aggregateGroups },
    collections = derivedStateOf { searchState.value.aggregateCollections },
    providerStates = derivedStateOf { searchState.value.providerStates },
    collectionProviderStates = derivedStateOf { searchState.value.collectionProviderStates },
    aggregateStatus = derivedStateOf { searchState.value.aggregateStatus },
    collectionStatus = derivedStateOf { searchState.value.collectionStatus },
    loading = derivedStateOf { searchState.value.loading },
    appLoading = derivedStateOf { appState.value.loading },
    hasMore = derivedStateOf { searchState.value.hasMore },
    error = derivedStateOf { searchState.value.error },
    myHits = derivedStateOf { searchState.value.myPlaylistHits },
    history = derivedStateOf { appState.value.searchHistory },
    suggestions = derivedStateOf { searchState.value.suggestions },
    hotKeywords = derivedStateOf { searchState.value.hotKeywords },
    providers = derivedStateOf { appState.value.providers },
    aggregation = derivedStateOf { appState.value.aggregation },
    cookies = derivedStateOf { appState.value.cookies },
    playing = derivedStateOf { appState.value.playing },
    currentTrackId = derivedStateOf { appState.value.currentTrack?.id },
    favoriteKeys = derivedStateOf { favoritesState.value.mapTo(HashSet()) { it.key } },
    currentKey = derivedStateOf { appState.value.current?.key },
    playlists = derivedStateOf { playlistsState.value },
    actions = actions,
    openSettings = openSettings,
    submit = submit,
    loadHotKeywords = loadHotKeywords,
    removeHistory = removeHistory,
    clearHistory = clearHistory,
    openActions = openActions,
)

/**
 * 搜索：只在提交时请求。未提交或正在改关键词时显示“输入中”（最近搜索、链接解析、联想），
 * 提交后按类型显示聚合单曲或歌单 / 专辑结果。
 */
@Composable
fun SearchScreen(
    state: MusicUiState,
    search: SearchUiState,
    favorites: List<SavedSong>,
    playlists: List<LocalPlaylistSummary>,
    actions: MusicActions,
    recognition: RecognitionUiState,
    onOpenSearchSettings: () -> Unit,
    widgetRequest: SearchRequest? = null,
    onWidgetRequestHandled: () -> Unit = {},
    /** 电视搜索首页右侧的一栏（手机点歌二维码），只在电视上给。 */
    tvSidePanel: (@Composable (Modifier) -> Unit)? = null,
) {
    val window = LocalAppWindow.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()
    val editing = rememberSaveable { mutableStateOf(false) }
    // 电视从结果按返回退到搜索首页（不是点搜索词进来改字）：这时再按返回是退出，不再回结果
    val leftResults = rememberSaveable { mutableStateOf(false) }
    val actionTrack = remember { mutableStateOf<CanonicalTrack?>(null) }
    val showHome = search.landing || editing.value

    // 状态参数每次重组都会换新对象；先转成稳定的 State，派生字段和 SearchCtx 只在 actions 变化时重建。
    val appState = rememberUpdatedState(state)
    val searchState = rememberUpdatedState(search)
    val favoritesState = rememberUpdatedState(favorites)
    val playlistsState = rememberUpdatedState(playlists)
    val settingsTarget = rememberUpdatedState(onOpenSearchSettings)
    val keyboardState = rememberUpdatedState(keyboard)
    val focusManagerState = rememberUpdatedState(focusManager)
    val snackbarState = rememberUpdatedState(snackbar)

    val ctx = remember(actions, scope) {
        // 清除 / 删除搜索记录可撤销：撤销时按原顺序写回快照
        fun undoable(message: String, apply: () -> Unit) {
            val snapshot = appState.value.searchHistory
            apply()
            scope.launch {
                val current = snackbarState.value
                current.currentSnackbarData?.dismiss()
                val result = current.showSnackbar(message, actionLabel = "撤销", duration = SnackbarDuration.Short)
                if (result == SnackbarResult.ActionPerformed) actions.restoreHistory(snapshot)
            }
        }
        buildSearchCtx(
            actions = actions,
            appState = appState,
            searchState = searchState,
            favoritesState = favoritesState,
            playlistsState = playlistsState,
            openSettings = { settingsTarget.value() },
            submit = { raw ->
                val text = raw.trim()
                if (text.isNotEmpty()) {
                    keyboardState.value?.hide()
                    focusManagerState.value.clearFocus()
                    if (actions.isLink(text)) {
                        // 链接直接解析成歌单 / 专辑 / 单曲，不进入搜索结果
                        actions.setSearchQuery(text)
                        actions.openLink(text)
                    } else {
                        actions.submitSearch(text)
                        editing.value = false
                        leftResults.value = false
                    }
                }
            },
            removeHistory = { item -> undoable("已删除“$item”") { actions.removeHistory(item) } },
            clearHistory = { undoable("已清除搜索记录") { actions.clearHistory() } },
            openActions = { actionTrack.value = it },
            loadHotKeywords = actions::loadHotSearchKeywords,
        )
    }
    val onEdit: (Boolean) -> Unit = remember(editing, leftResults) {
        {
            editing.value = it
            leftResults.value = false
        }
    }
    // 手机面板替电视提交的搜索不经过上面的 submit：停在输入首页时也要收起输入，否则只换了搜索词、看不到结果
    val seenSubmission = rememberSaveable { mutableIntStateOf(search.submission) }
    LaunchedEffect(search.submission) {
        if (search.submission == seenSubmission.intValue) return@LaunchedEffect
        seenSubmission.intValue = search.submission
        editing.value = false
        leftResults.value = false
    }

    val context = LocalContext.current
    val recognitionPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            actions.startRecognition()
        } else {
            scope.launch { snackbar.showSnackbar("需要麦克风权限才能听歌识曲") }
        }
    }
    // 电视通常没有麦克风，入口只在有麦克风的手机 / 平板上出现
    val recognitionEnabled = remember(window.isTv, context) {
        !window.isTv && context.packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE)
    }
    val onRecognize: (() -> Unit)? = if (recognitionEnabled) {
        {
            if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                actions.startRecognition()
            } else {
                recognitionPermission.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    } else {
        null
    }

    // 桌面小组件点进来：搜索条要聚焦输入框（可以直接粘贴分享链接），识曲按钮直接开始听
    var focusSignal by remember { mutableIntStateOf(0) }
    LaunchedEffect(widgetRequest) {
        val request = widgetRequest ?: return@LaunchedEffect
        onWidgetRequestHandled()
        when (request) {
            SearchRequest.Focus -> focusSignal++
            SearchRequest.Recognize -> onRecognize?.invoke()
        }
    }

    // 编辑态返回：手势过程中首页内容跟手淡出上移，松手才收起编辑、回到结果；电视在结果上返回则退到搜索首页
    var editingBack by remember { mutableFloatStateOf(0f) }
    val backTarget = searchBackTarget(window.isTv, search.landing, editing.value, leftResults.value)
    PredictiveBackHandler(enabled = backTarget != null) { events ->
        try {
            events.collect { event -> editingBack = backGestureProgress(event.progress) }
            if (backTarget == SearchBackTarget.Home) {
                leftResults.value = true
                editing.value = true
            } else {
                editing.value = false
                focusManager.clearFocus()
            }
        } catch (_: CancellationException) {
        } finally {
            editingBack = 0f
        }
    }
    // 换关键词或换结果类型后旧的选择没有意义；多选优先于收起键盘的返回行为
    LaunchedEffect(search.submittedQuery, search.kind) { ctx.selection.exit() }
    SelectionPredictiveBack(ctx.selection)

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .graphicsLayer {
                alpha = 1f - 0.7f * editingBack
                translationY = -16.dp.toPx() * editingBack
            },
    ) {
        if (window.isTv) {
            TvSearch(ctx, showHome, onEdit = onEdit, sidePanel = tvSidePanel)
        } else {
            TouchSearch(ctx, showHome, editing.value, onEdit = onEdit, onRecognize = onRecognize, focusSignal = focusSignal)
        }
    }

    actionTrack.value?.let { track ->
        val song = preferredSong(track, ctx.cookies.value) ?: return@let
        val favorite = favoriteSong(track, ctx.favoriteKeys.value)
        TrackActionsSheet(
            song = song,
            favorite = favorite != null,
            playlists = ctx.playlists.value,
            onToggleFavorite = { actions.favorite(favorite ?: song) },
            onPlayNext = { ctx.playNext(track) },
            onDownload = { actions.download(song) },
            onAddToPlaylist = { id -> actions.addSongToPlaylist(id, song) },
            onOpenSource = {
                actionTrack.value = null
                ctx.openSource(track)
            },
            onRemoveFromPlaylist = null,
            onDismiss = { actionTrack.value = null },
            onMerge = {
                actionTrack.value = null
                actions.openMerge(track)
            },
            onOpenArtist = { name -> actions.openArtistByName(name, song) },
            onOpenAlbum = { actions.openAlbumOf(song) },
            onCollect = { actions.collectOnPlatform(song) },
        )
    }
    if (ctx.pickerOpen) {
        // 多选加入歌单：每条聚合曲目取当前最优音源的那首存进本地歌单
        val pickedSongs = ctx.groups.value
            .filter { it.id in ctx.selection.selected }
            .mapNotNull { preferredSong(it, state.cookies) }
        PlaylistPickerSheet(
            playlists = playlists,
            onPick = { id ->
                actions.addSongsToPlaylist(id, pickedSongs)
                ctx.selection.exit()
            },
            onCreate = { name ->
                actions.addSongsToNewPlaylist(name, pickedSongs)
                ctx.selection.exit()
            },
            onDismiss = { ctx.pickerOpen = false },
        )
    }
    if (recognition.phase != RecognitionPhase.Idle) {
        RecognitionSheet(
            state = recognition,
            providerNames = state.providers.associate { it.id to it.name },
            onPlay = { song ->
                actions.play(song, listOf(song))
                actions.dismissRecognition()
            },
            onRetry = { actions.startRecognition() },
            onDismiss = { actions.dismissRecognition() },
        )
    }
}

/* ======================== 手机 / 平板 ======================== */

@Composable
private fun TouchSearch(
    ctx: SearchCtx,
    showHome: Boolean,
    editing: Boolean,
    onEdit: (Boolean) -> Unit,
    onRecognize: (() -> Unit)?,
    focusSignal: Int = 0,
) {
    val window = LocalAppWindow.current
    val landing = ctx.submittedQuery.value.isBlank()
    val focusManager = LocalFocusManager.current
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(focusSignal) {
        if (focusSignal == 0) return@LaunchedEffect
        withFrameNanos { }
        runCatching { fieldFocus.requestFocus() }
    }
    // 平板有结果时，输入中改成搜索框下方的 Docked search view，叠在结果上
    val docked = window.isTablet && editing && !landing
    val narrow = if (window.isPhone) Modifier.fillMaxWidth() else Modifier.widthIn(max = 640.dp).fillMaxWidth()

    LaunchedEffect(Unit) {
        if (landing) {
            withFrameNanos { }
            runCatching { fieldFocus.requestFocus() }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = window.gutter)
                .padding(top = 12.dp, bottom = 4.dp),
        ) {
            SearchField(
                value = ctx.query.value,
                onValueChange = ctx.actions::setSearchQuery,
                onSubmit = { ctx.submit(ctx.query.value) },
                onVoiceResult = { text -> ctx.submit(text) },
                onRecognize = onRecognize,
                onClear = if (ctx.query.value.isNotEmpty() || ctx.hasQuery) {
                    {
                        ctx.actions.clearSearch()
                        onEdit(false)
                        runCatching { fieldFocus.requestFocus() }
                    }
                } else {
                    null
                },
                onBack = if (editing && !landing) {
                    {
                        onEdit(false)
                        focusManager.clearFocus()
                    }
                } else {
                    null
                },
                focusRequester = fieldFocus,
                onFocused = { if (!landing) onEdit(true) },
                modifier = narrow,
            )
            if (!docked) {
                KindToggle(ctx, Modifier.padding(top = 10.dp).then(if (window.isPhone) Modifier.fillMaxWidth() else Modifier.widthIn(max = 420.dp).fillMaxWidth()))
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // 按内容区实际宽度分栏：≥1200dp 时右侧有播放窗格，内容区会比窗口窄很多。
            // 折叠屏书本姿态内容区不到 760dp（Pixel Fold 745dp），但折痕本来就分出了两页：最佳匹配放左页，结果放右页
            val twoPane = !window.isPhone && (maxWidth >= 760.dp || window.posture == Posture.Book)
            val listWidth = maxWidth - window.gutter * 2
            when {
                showHome && !docked -> HomePage(ctx, narrow)
                ctx.kind.value == SearchKind.Song && twoPane -> SongResultsTwoPane(ctx, listWidth - TwoPaneLeft - 24.dp)
                ctx.kind.value == SearchKind.MyPlaylists -> MyPlaylistResults(ctx, listWidth)
                else -> ResultsList(ctx, listWidth)
            }
            if (docked) {
                DockedPanel(ctx) {
                    onEdit(false)
                    focusManager.clearFocus()
                }
            }
        }
    }
}

@Composable
private fun SearchField(
    value: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: (() -> Unit)?,
    onBack: (() -> Unit)?,
    focusRequester: FocusRequester,
    onFocused: () -> Unit,
    onVoiceResult: ((String) -> Unit)? = null,
    onRecognize: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val tv = LocalAppWindow.current.isTv
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    // 电视上避免遥控器翻菜单或路过搜索栏时 BasicTextField 获焦直接弹系统输入法造成卡顿；
    // 仅在用户主动按确认键激活编辑后才挂载可编辑输入框并唤起输入法，失焦或提交后自动退出。
    var tvImeActive by remember { mutableStateOf(false) }
    val imeFocus = remember { FocusRequester() }
    LaunchedEffect(tv, tvImeActive) {
        if (tv && tvImeActive) {
            withFrameNanos { }
            runCatching { imeFocus.requestFocus() }
            keyboard?.show()
        }
    }
    val voice = rememberVoiceSearchWithFeedback { text -> onVoiceResult?.invoke(text) }
    val shape = RoundedCornerShape(28.dp)
    Row(
        modifier
            .heightIn(min = 56.dp)
            .tvFocusRing(shape, scale = 1.02f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (focused && !tv) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, shape) else Modifier)
            .padding(start = if (onBack != null) 4.dp else 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回结果") }
        } else {
            Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
        }
        if (tv && !tvImeActive) {
            Box(
                Modifier
                    .weight(1f)
                    .padding(vertical = 14.dp)
                    .focusRequester(focusRequester)
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) onFocused()
                    }
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "打开系统输入法",
                    ) {
                        tvImeActive = true
                    },
            ) {
                Text(
                    text = value.ifEmpty { "歌曲、歌单、专辑、歌手，或粘贴链接" },
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (value.isEmpty()) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        } else {
            var imeHadFocus by remember { mutableStateOf(false) }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 14.dp)
                    .focusRequester(if (tv) imeFocus else focusRequester)
                    .tvFieldFocusExit()
                    .onFocusChanged {
                        focused = it.isFocused
                        if (it.isFocused) {
                            imeHadFocus = true
                            onFocused()
                        } else if (tv && imeHadFocus) {
                            imeHadFocus = false
                            tvImeActive = false
                            keyboard?.hide()
                        }
                    },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        if (tv) {
                            tvImeActive = false
                            keyboard?.hide()
                        }
                        onSubmit()
                    },
                ),
                decorationBox = { inner ->
                    Box {
                        if (value.isEmpty()) {
                            Text(
                                "歌曲、歌单、专辑、歌手，或粘贴链接",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
            )
        }
        if (onRecognize != null) {
            IconButton(onClick = onRecognize, modifier = Modifier.tvFocusRing(CircleShape)) {
                Icon(Icons.Filled.GraphicEq, "听歌识曲", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (onVoiceResult != null && voice.available) {
            IconButton(onClick = voice.start, modifier = Modifier.tvFocusRing(CircleShape)) {
                Icon(Icons.Filled.Mic, "语音搜索", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (onClear != null) {
            IconButton(onClick = onClear, modifier = Modifier.tvFocusRing(CircleShape)) {
                Icon(Icons.Filled.Close, "清除搜索", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun KindToggle(ctx: SearchCtx, modifier: Modifier = Modifier) {
    ConnectedToggleGroup(
        options = SearchKinds,
        selected = ctx.kind.value,
        onSelect = ctx.actions::setSearchKind,
        label = { it.label },
        modifier = modifier,
    )
}

@Composable
private fun HomePage(ctx: SearchCtx, narrow: Modifier) {
    val window = LocalAppWindow.current
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = window.gutter)
            .padding(top = 4.dp, bottom = LocalOverlayPadding.current.calculateBottomPadding() + 24.dp),
    ) {
        if (window.isPhone) {
            HomeContent(ctx, narrow, readClipboard = true)
        } else {
            // 平板：与 Docked search view 同样的面板，宽度跟搜索框一致
            Surface(narrow, shape = DockedShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                HomeContent(ctx, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), readClipboard = true)
            }
        }
    }
}

private val DockedShape = RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp, bottomStart = 28.dp, bottomEnd = 28.dp)

/** 平板：Docked search view，搜索框下的下拉面板；点外面收起。 */
@Composable
private fun DockedPanel(ctx: SearchCtx, onDismiss: () -> Unit) {
    val window = LocalAppWindow.current
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
        )
        Surface(
            modifier = Modifier
                .padding(horizontal = window.gutter)
                .widthIn(max = 640.dp)
                .fillMaxWidth()
                .heightIn(max = 560.dp),
            shape = DockedShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 3.dp,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp)) {
                KindToggle(ctx, Modifier.fillMaxWidth())
                HomeContent(ctx, Modifier.fillMaxWidth(), readClipboard = true)
            }
        }
    }
}

/** 输入中：链接解析建议、联想、最近搜索、参与聚合的平台。 */
@Composable
private fun HomeContent(ctx: SearchCtx, modifier: Modifier, readClipboard: Boolean, big: Boolean = false) {
    val clip = rememberClipboardLink(readClipboard, ctx.actions::isLink)
    var dismissedClip by rememberSaveable { mutableStateOf("") }
    val query = ctx.query.value.trim()
    val typedLink = query.takeIf { it.isNotEmpty() && ctx.actions.isLink(it) }
    LaunchedEffect(Unit) { ctx.loadHotKeywords() }
    Column(modifier) {
        when {
            typedLink != null -> LinkCard(
                title = linkPlatform(typedLink).let { if (it.isBlank()) "解析这个链接" else "解析$it 链接" },
                url = extractUrl(typedLink),
                busy = ctx.appLoading.value,
                onParse = { ctx.actions.openLink(typedLink) },
                onDismiss = null,
            )
            clip.isNotEmpty() && clip != dismissedClip -> LinkCard(
                title = linkPlatform(clip).let { if (it.isBlank()) "剪贴板里有一个平台链接" else "剪贴板里有一个$it 链接" },
                url = extractUrl(clip),
                busy = ctx.appLoading.value,
                onParse = {
                    ctx.actions.setSearchQuery(clip)
                    ctx.actions.openLink(clip)
                },
                onDismiss = { dismissedClip = clip },
            )
        }
        if (query.isNotEmpty() && typedLink == null) {
            Suggestions(ctx, query)
        }
        if (query.isEmpty()) HotSearchSection(ctx, big)
        HistorySection(ctx, big)
        PlatformsNote(ctx)
    }
}

@Composable
private fun rememberClipboardLink(enabled: Boolean, isLink: (String) -> Boolean): String {
    val clipboard = LocalClipboard.current
    var link by remember { mutableStateOf("") }
    LaunchedEffect(enabled) {
        if (!enabled) return@LaunchedEffect
        val text = runCatching {
            clipboard.getClipEntry()?.clipData?.let { data ->
                if (data.itemCount > 0) data.getItemAt(0).text?.toString() else null
            }
        }.getOrNull().orEmpty().trim()
        link = if (text.isNotEmpty() && isLink(text)) text else ""
    }
    return link
}

@Composable
private fun LinkCard(title: String, url: String, busy: Boolean, onParse: () -> Unit, onDismiss: (() -> Unit)?) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Filled.Link, null)
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(
                    url,
                    style = MaterialTheme.typography.bodySmall,
                    color = LocalContentColor.current.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (busy) {
                LoadingIndicator(Modifier.size(40.dp))
            } else {
                Button(onClick = onParse, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) { Text("解析") }
            }
            if (onDismiss != null) {
                IconButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Close, "忽略这个链接") }
            }
        }
    }
}

/** 联想：本机搜索记录 + 已启用平台返回的候选词；记不全歌名时点一条直接搜。 */
@Composable
private fun Suggestions(ctx: SearchCtx, query: String) {
    val matches = ctx.history.value
        .filter { it != query && it.contains(query, ignoreCase = true) }
        .take(5)
    val known = matches.mapTo(mutableSetOf()) { it.lowercase() }
    known += query.lowercase()
    val remote = ctx.suggestions.value
        .map { it.trim() }
        .filter { it.isNotEmpty() && known.add(it.lowercase()) }
        .take(8)
    val rows = listOf(query) + matches + remote
    SectionLabel("联想")
    Column(verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
        rows.forEachIndexed { index, text ->
            TvFocusFill { fill ->
                val shape = segmentShape(index, rows.size, selected = fill.focused)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .tvFocusRing(shape, scale = 1.02f)
                        .clip(shape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLow)
                        .then(fill.paint)
                        .clickable { ctx.submit(text) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        if (index in 1..matches.size) Icons.Filled.History else Icons.Filled.Search,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        if (index == 0) "搜索“$text”" else text,
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (index == 0) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun HotSearchSection(ctx: SearchCtx, big: Boolean) {
    val hot = ctx.hotKeywords.value
    if (hot.isEmpty()) return
    SectionLabel("热门搜索")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        hot.forEachIndexed { index, word ->
            HotKeywordChip(rank = index + 1, text = word, big = big, onClick = { ctx.submit(word) })
        }
    }
}

@Composable
private fun HotKeywordChip(rank: Int, text: String, big: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (big) 16.dp else 12.dp)
    TvFocusFill { fill ->
        Row(
            Modifier
                .heightIn(min = if (big) 56.dp else 40.dp)
                .tvFocusRing(shape)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .then(fill.paint)
                .clickable(onClick = onClick)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                rank.toString(),
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = if (rank <= 3) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text,
                Modifier.widthIn(max = 220.dp),
                style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun HistorySection(ctx: SearchCtx, big: Boolean) {
    val history = ctx.history.value
    SectionLabel("最近搜索") {
        if (history.isNotEmpty()) {
            TextButton(onClick = ctx.clearHistory, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) {
                Text("清除", Modifier.semantics { contentDescription = "清除搜索记录" })
            }
        }
    }
    if (history.isEmpty()) {
        Text(
            "搜索记录只保存在本机，不上传，也不参与歌单同步。",
            Modifier.padding(start = 4.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            history.forEach { item ->
                HistoryChip(item, big, onClick = { ctx.submit(item) }, onRemove = { ctx.removeHistory(item) })
            }
        }
    }
}

@Composable
private fun HistoryChip(text: String, big: Boolean, onClick: () -> Unit, onRemove: (() -> Unit)?) {
    val shape = RoundedCornerShape(if (big) 16.dp else 12.dp)
    TvFocusFill { fill ->
        Row(
            Modifier
                .heightIn(min = if (big) 56.dp else 40.dp)
                .tvFocusRing(shape)
                .clip(shape)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
                .then(fill.paint)
                .clickable(onClick = onClick)
                .padding(start = 12.dp, end = if (onRemove != null) 0.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.History, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Text(
                text,
                Modifier.widthIn(max = 220.dp),
                style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onRemove != null) {
                IconButton(onClick = onRemove, modifier = Modifier.size(40.dp).tvFocusRing(CircleShape)) {
                    Icon(Icons.Filled.Close, "删除搜索记录“$text”", Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun PlatformsNote(ctx: SearchCtx) {
    val providers = kindProviders(ctx.providers.value, ctx.aggregation.value, SearchKind.Song)
    Row(Modifier.fillMaxWidth().padding(top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                if (providers.isEmpty()) "还没有启用参与聚合的平台" else "同时搜索 ${providers.size} 个平台",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                providers.joinToString("、") { it.name }.ifBlank { "到“搜索与浏览”里打开至少一个平台。" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        TextButton(onClick = ctx.openSettings, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) {
            Text("调整", Modifier.semantics { contentDescription = "调整聚合平台" })
        }
    }
    Text(
        "粘贴网易云、QQ 音乐等平台的分享链接，可以直接打开歌单、专辑或单曲。试听、VIP 和没有版权会逐条标出。",
        Modifier.padding(start = 4.dp, top = 8.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/* ---------------- 结果 ---------------- */

/**
 * 歌曲结果的多选：未激活时是右对齐的小“多选”按钮（电视也靠它进入，长按在电视上被菜单占用），
 * 激活后换成批量操作条。选择只作用于结果行（最佳匹配卡不参与）。
 */
@Composable
private fun SearchSelectionHeader(ctx: SearchCtx, modifier: Modifier = Modifier) {
    val window = LocalAppWindow.current
    val groups = ctx.groups.value
    if (groups.size < 2) return
    val selection = ctx.selection
    val rowIds = groups.drop(1).map { it.id }
    if (!selection.active) {
        Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(
                onClick = selection::start,
                modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
            ) {
                Icon(Icons.Filled.DoneAll, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("多选", Modifier.semantics { contentDescription = "批量选择歌曲" })
            }
        }
        return
    }
    SelectionBar(
        selection = selection,
        orderedKeys = rowIds,
        showDock = !window.isTv,
        sidePanel = window.isTv,
        onPlay = {
            val picked = groups.filter { it.id in selection.selected }
            if (picked.isNotEmpty()) ctx.actions.playTrack(picked.first(), picked)
        },
        onPlayNext = { ctx.actions.playTracksNext(groups.filter { it.id in selection.selected }) },
        onAddTo = { ctx.pickerOpen = true },
        onSaveCovers = { ctx.actions.saveTrackCovers(groups.filter { it.id in selection.selected }) },
        onExit = { selection.exit() },
        modifier = modifier.selectionBackPreview(selection),
    )
}

@Composable
private fun ResultsList(ctx: SearchCtx, rowWidth: Dp) {
    val window = LocalAppWindow.current
    // 在调用惰性 DSL 的组合层按结果缓存，列表内容重建时不再重复 drop / 去重。
    val groups = ctx.groups.value
    val songResults = remember(groups) { buildSongResultsCache(groups) }
    var altExpanded by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = window.gutter,
            end = window.gutter,
            top = 4.dp,
            bottom = LocalOverlayPadding.current.calculateBottomPadding() + 24.dp,
        ),
    ) {
        if (ctx.kind.value == SearchKind.Song) {
            item("selheader", contentType = "selheader") { SearchSelectionHeader(ctx, Modifier.padding(bottom = 8.dp)) }
            songItems(ctx, songResults, rowWidth, bestInline = true, altExpanded = altExpanded, onToggleAlt = { altExpanded = !altExpanded })
            if (window.isPhone && !ctx.loading.value && ctx.history.value.isNotEmpty()) {
                item("history", contentType = "history") { Column { HistorySection(ctx, big = false) } }
            }
        } else {
            collectionItems(ctx)
        }
    }
}

/**
 * 全歌单找歌的结果：本地自建歌单、绑定的平台歌单和收藏的并集，一首歌一行，副行写它在哪几个歌单里。
 * 不联网，所以没有分页、也没有平台状态；整份结果就是队列，点哪首从哪首放起。
 */
@Composable
private fun MyPlaylistResults(ctx: SearchCtx, rowWidth: Dp) {
    val window = LocalAppWindow.current
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = window.gutter,
            end = window.gutter,
            top = 4.dp,
            bottom = LocalOverlayPadding.current.calculateBottomPadding() + 24.dp,
        ),
    ) {
        item("summary", contentType = "summary") { MyPlaylistSummary(ctx, Modifier.padding(bottom = 8.dp)) }
        myPlaylistItems(ctx, rowWidth)
    }
}

private fun LazyListScope.myPlaylistItems(ctx: SearchCtx, rowWidth: Dp, firstFocus: FocusRequester? = null) {
    val hits = ctx.myHits.value
    if (ctx.loading.value && hits.isEmpty()) {
        item("skeleton", contentType = "skeleton") { LoadingSkeleton(withBest = false) }
        return
    }
    if (hits.isEmpty()) {
        item("empty", contentType = "empty") { MyPlaylistEmptyState(ctx, firstFocus) }
        return
    }
    itemsIndexed(
        hits,
        key = { _, hit -> hit.song.key },
        contentType = { _, _ -> "song" },
    ) { index, hit ->
        MyPlaylistSongRow(
            ctx,
            hit,
            index,
            hits.size,
            rowWidth,
            Modifier
                .padding(top = if (index == 0) 0.dp else SegmentGap)
                .then(if (index == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier),
        )
    }
}

/** 「在自己的歌单里找到 N 首」加一句说明；没有结果时这句也留着，空状态块接在后面。 */
@Composable
private fun MyPlaylistSummary(ctx: SearchCtx, modifier: Modifier = Modifier) {
    val hits = ctx.myHits.value
    // 「我的收藏」不算歌单：数的是自建和绑定的那些
    val lists = remember(hits) {
        hits.flatMap { it.lists }.filter { it != FAVORITES_LIST_NAME }.distinct().size
    }
    Column(modifier) {
        Text(
            if (ctx.loading.value && hits.isEmpty()) {
                "正在本机歌单里找“${ctx.submittedQuery.value}”…"
            } else {
                "在自己的歌单里找到 ${hits.size} 首"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            "只在本地歌单、绑定歌单和收藏里找，不联网；点哪首就从哪首放起。",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (lists > 0) {
            Text(
                "覆盖 $lists 个歌单",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 空 / 读失败。和全网搜索的空状态区分开：给的操作是「换回全网搜索」。 */
@Composable
private fun MyPlaylistEmptyState(ctx: SearchCtx, focus: FocusRequester? = null) {
    val error = ctx.error.value
    if (error.isNotBlank()) {
        StateBlock(
            icon = Icons.Filled.CloudOff,
            title = "没能读取本机歌单",
            message = error,
            error = true,
            primary = "重试" to { ctx.actions.submitSearch(ctx.submittedQuery.value) },
            secondary = null,
            focus = focus,
        )
        return
    }
    StateBlock(
        icon = Icons.Filled.SearchOff,
        title = "歌单里没有这首歌",
        message = "在自己的歌单和收藏里没找到匹配的歌曲。试试歌名加歌手，或者换成全网搜索。",
        error = false,
        primary = "换回全网搜索" to { ctx.actions.setSearchKind(SearchKind.Song) },
        secondary = null,
        focus = focus,
    )
}

/** 一行结果：歌名 + 歌手 + 时长，副行是它所在的歌单；左右滑照常用收藏、下载、加歌单、下一首。 */
@Composable
private fun MyPlaylistSongRow(
    ctx: SearchCtx,
    hit: PlaylistSongHit,
    index: Int,
    count: Int,
    rowWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val song = hit.song
    val window = LocalAppWindow.current
    val playing = ctx.currentKey.value == song.key
    val queue = ctx.myHits.value.map { it.song }
    // 窄行（手机）不放时长，位置留给歌单名
    val subtitle = listOfNotNull(
        song.artist.takeIf { it.isNotBlank() },
        formatDuration(song.duration).takeIf { it.isNotBlank() && rowWidth >= 420.dp },
        hit.lists.joinToString("、").takeIf { it.isNotBlank() },
    ).joinToString(" · ")
    SongRow(
        title = song.name.ifBlank { "未命名歌曲" },
        subtitle = subtitle,
        cover = song.cover,
        index = index,
        count = count,
        onClick = { ctx.actions.play(song, queue) },
        playing = playing,
        onMore = null,
        modifier = modifier,
        swipe = rememberRowSwipe(
            song = song,
            queue = queue,
            favoriteKeys = listOf(song.key),
        ),
        hoverReplacesTrailing = !window.isTablet,
    )
}

/** 电视全歌单找歌：左栏搜索词和统计，右栏结果；默认焦点在第一条结果。 */
@Composable
private fun TvMyPlaylistResults(ctx: SearchCtx, onEdit: (Boolean) -> Unit, rowWidth: Dp) {
    val hits = ctx.myHits.value
    val submittedQuery = ctx.submittedQuery.value
    val target = remember { FocusRequester() }
    var focusedQuery by rememberSaveable { mutableStateOf("") }
    var contentFocused by remember { mutableStateOf(false) }
    val ready = !ctx.loading.value
    LaunchedEffect(submittedQuery, ready) {
        // 重新搜索会先清空结果，焦点跟着没了，加载完要重新给
        if (!ready) focusedQuery = ""
        if (ready && focusedQuery != submittedQuery) {
            target.requestFocusWithRetry()
            focusedQuery = submittedQuery
        }
    }
    LaunchedEffect(submittedQuery, ready, hits) {
        // 多平台结果逐步合并时行会被替换，已经落在结果区的焦点也会跟着丢；结束后补回来
        if (ready && !ctx.selection.active && focusedQuery == submittedQuery && !contentFocused) {
            target.requestFocusWithRetry()
        }
    }
    Row(Modifier.fillMaxSize().onFocusChanged { contentFocused = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        FixedSearchScale {
            Column(
                Modifier
                    .width(TvLeft)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 48.dp),
            ) {
                TvQueryBar(submittedQuery, onClick = { onEdit(true) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                MyPlaylistSummary(ctx)
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxHeight(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 48.dp, start = 4.dp, end = 4.dp),
        ) {
            item("kinds", contentType = "kinds") {
                KindToggle(ctx, Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(bottom = 12.dp))
            }
            myPlaylistItems(ctx, rowWidth, firstFocus = target)
        }
    }
}

/** 平板内容区 ≥760dp：最佳匹配占左栏，结果列表占右栏。 */
@Composable
private fun SongResultsTwoPane(ctx: SearchCtx, rowWidth: Dp) {
    val window = LocalAppWindow.current
    val bottom = LocalOverlayPadding.current.calculateBottomPadding() + 24.dp
    val groups = ctx.groups.value
    val results = remember(groups) { buildSongResultsCache(groups) }
    var altExpanded by rememberSaveable { mutableStateOf(false) }
    val showSkeleton = rememberDelayed(groups.isEmpty() && ctx.loading.value)
    val left = groups.isNotEmpty() || showSkeleton
    // 和 FoldRow 量同一块区域，算出右栏被折痕切过后的实际宽度，结果行按它排。
    // 没有折痕时不读 anchor，免得首次摆放后整块结果多重组一次
    val anchor = rememberFoldAnchor()
    val split = if (window.fold != null) {
        rememberFoldSplit(anchor, minSegment = 160.dp)?.takeIf { it.vertical || it.occluding }
    } else {
        null
    }
    val density = LocalDensity.current
    val listWidth = when {
        split == null -> rowWidth
        split.vertical -> with(density) { split.secondSize.toDp() }
        // 双横：结果在下屏，占满整行
        else -> rowWidth + TwoPaneLeft + 24.dp
    }
    // 没有左栏时左栏宽度和间距都是 0，结果列表占满（和原来一样）；有折痕时列表仍从折痕另一侧开始。
    // 一直用同一个 FoldRow，左栏出现、消失时右栏不重建
    FoldRow(
        startWidth = if (left) TwoPaneLeft else 0.dp,
        modifier = Modifier.fillMaxSize().padding(horizontal = window.gutter).foldAnchor(anchor),
        spacing = if (left) 24.dp else 0.dp,
        start = {
            if (left) {
                Column(
                    Modifier
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = LocalFoldPane.current.bottom(bottom)),
                ) {
                    if (groups.isNotEmpty()) BestMatchCard(ctx, groups.first(), vertical = true) else BestSkeleton(vertical = true)
                }
            }
        },
        end = {
            Column(Modifier.fillMaxHeight()) {
                SearchSelectionHeader(ctx, Modifier.padding(bottom = 8.dp))
                LazyColumn(
                    Modifier.weight(1f).fillMaxHeight(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = bottom),
                ) {
                    songItems(ctx, results, listWidth, bestInline = false, altExpanded = altExpanded, onToggleAlt = { altExpanded = !altExpanded })
                }
            }
        },
    )
}

/**
 * 聚合单曲结果。bestInline 为真时最佳匹配放在列表里（手机、窄平板）；否则由调用方放在左栏。
 * 列表从第二条开始，第一条总是最佳匹配。
 */
private fun LazyListScope.songItems(
    ctx: SearchCtx,
    results: SongResultsCache,
    rowWidth: Dp,
    bestInline: Boolean,
    altExpanded: Boolean,
    onToggleAlt: () -> Unit,
    statusInList: Boolean = true,
    firstFocus: FocusRequester? = null,
    stateFocus: FocusRequester? = null,
) {
    val groups = results.groups
    if (statusInList) item("status", contentType = "status") { StatusArea(ctx) }
    if (groups.isEmpty()) {
        if (ctx.loading.value) {
            item("skeleton", contentType = "skeleton") { LoadingSkeleton(withBest = bestInline) }
        } else {
            item("empty", contentType = "empty") { SongEmptyState(ctx, stateFocus) }
        }
        return
    }
    if (bestInline) {
        item("best", contentType = "best") {
            BestMatchCard(ctx, groups.first(), vertical = false, modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
        }
    }
    itemsIndexed(
        results.rows,
        key = { index, _ -> results.rowKeys[index] },
        contentType = { _, _ -> "song" },
    ) { index, track ->
        SearchSongRow(
            ctx,
            track,
            index,
            results.rows.size,
            rowWidth,
            Modifier
                .padding(top = if (index == 0) 0.dp else SegmentGap)
                .then(if (index == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier),
        )
    }
    if (ctx.hasMore.value) item("more", contentType = "more") { LoadMore(ctx) }
    val alternatives = results.alternatives
    if (alternatives.isNotEmpty()) {
        item("alt-head", contentType = "altHead") { AlternativesHeader(alternatives.size, altExpanded, onToggleAlt) }
        if (altExpanded) {
            itemsIndexed(
                alternatives,
                key = { index, _ -> results.alternativeKeys[index] },
                contentType = { _, _ -> "alt" },
            ) { index, row ->
                SongRow(
                    title = row.source.song.title,
                    subtitle = listOf(row.source.song.artist, row.source.providerName, row.source.qualityLabel)
                        .filter { it.isNotBlank() }
                        .joinToString(" · "),
                    cover = row.source.song.cover,
                    index = index,
                    count = alternatives.size,
                    onClick = { ctx.actions.playAlternative(row.track, row.source) },
                    modifier = Modifier.padding(top = if (index == 0) 0.dp else SegmentGap),
                    trailing = {
                        TextButton(
                            onClick = { ctx.actions.mergeAlternative(row.track, row.source) },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                        ) { Text("合并") }
                    },
                    onLongClick = null,
                )
            }
        }
    }
}

@Composable
private fun AlternativesHeader(count: Int, expanded: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    TvFocusFill { fill ->
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, bottom = 6.dp)
                .heightIn(min = 48.dp)
                .tvFocusRing(shape, scale = 1.02f)
                .clip(shape)
                .then(fill.paint)
                .clickable(onClick = onToggle)
                .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
                .padding(horizontal = if (LocalAppWindow.current.isTv) 12.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("其他版本 · $count", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "Live、伴奏、重制版不会自动合并",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/**
 * 结果行。列表够宽（≥560dp）时平台徽标放在行尾，否则放在第二行歌手名前面，避免挤掉歌名。
 * 平板的“更多”是锚定菜单，手机和电视打开操作面板。
 */
@Composable
private fun SearchSongRow(
    ctx: SearchCtx,
    track: CanonicalTrack,
    index: Int,
    count: Int,
    rowWidth: Dp,
    modifier: Modifier = Modifier,
) {
    val window = LocalAppWindow.current
    val cookies = ctx.cookies.value
    var menuOpen by remember { mutableStateOf(false) }
    val picking = ctx.selection.active
    val isSelected = picking && track.id in ctx.selection.selected
    val wide = rowWidth >= 560.dp
    val inlineMax = if (rowWidth >= 420.dp) 4 else 3
    val badges: (@Composable RowScope.() -> Unit)? = if (wide || picking) {
        null
    } else {
        { PlatformBadges(track, cookies, max = inlineMax) }
    }
    val selectTrailing: (@Composable RowScope.() -> Unit) = {
        Icon(
            if (isSelected) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            contentDescription = if (isSelected) "取消选择“${track.title}”" else "选择“${track.title}”",
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(end = 4.dp),
        )
    }
    val trailing: (@Composable RowScope.() -> Unit)? = when {
        picking -> selectTrailing
        !wide && !window.isTablet -> null
        else -> {
            {
                if (wide) PlatformBadges(track, cookies, max = 5, modifier = Modifier.padding(end = 4.dp))
                if (window.isTablet) MoreActionButton(ctx, track, menuOpen, { menuOpen = it })
            }
        }
    }
    val rowMore: (() -> Unit)? = if (picking || window.isTablet) null else ({ ctx.openActions(track) })
    // 滑动的收藏、下载、加歌单都用最优音源那一首（和 ⋮ 面板一样）；任一平台的版本收藏过就算已收藏
    val swipeSong = remember(track, cookies) { preferredSong(track, cookies) }
    val sourceKeys = remember(track) { track.sources.map { it.song.key } }
    val rowLongPress: (() -> Unit)? = when {
        picking -> null
        window.isTablet -> ({ menuOpen = true })
        else -> ({ ctx.openActions(track) })
    }
    SongRow(
        title = track.title,
        subtitle = if (wide) {
            listOf(track.subtitle, track.durationLabel).filter { it.isNotBlank() }.joinToString(" · ")
        } else {
            track.artistLabel
        },
        cover = track.cover,
        index = index,
        count = count,
        onClick = {
            if (picking) ctx.selection.tap(track.id, ctx.groups.value.drop(1).map { it.id }) else ctx.play(track)
        },
        selection = ctx.selection,
        selectionKey = track.id,
        container = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.onMenuKey {
            if (ctx.selection.active) ctx.selection.tap(track.id, ctx.groups.value.drop(1).map { it.id }) else ctx.openActions(track)
        },
        playing = ctx.isCurrent(track),
        badges = badges,
        trailing = trailing,
        onMore = rowMore,
        onLongClick = rowLongPress,
        swipe = rememberRowSwipe(
            swipeSong,
            emptyList(),
            enabled = !picking,
            favoriteKeys = sourceKeys,
            onChooseSource = { ctx.openSource(track) },
            onPlayNext = { ctx.playNext(track) },
        ),
        // 平板行尾有「更多」菜单按钮：悬停按钮插在它前面
        hoverReplacesTrailing = !window.isTablet,
    )
}

/** “更多”：平板是锚定在按钮旁的菜单，手机和电视打开歌曲操作面板。 */
@Composable
private fun MoreActionButton(
    ctx: SearchCtx,
    track: CanonicalTrack,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    val tablet = LocalAppWindow.current.isTablet
    val triggerFocus = remember { FocusRequester() }
    Box {
        IconButton(
            onClick = { if (tablet) onExpandedChange(true) else ctx.openActions(track) },
            modifier = Modifier.focusRequester(triggerFocus).tvFocusRing(CircleShape),
        ) {
            Icon(Icons.Filled.MoreVert, "更多操作：${track.title}")
        }
        if (tablet) TrackMenu(ctx, track, expanded, triggerFocus) { onExpandedChange(false) }
    }
}

@Composable
private fun TrackMenu(
    ctx: SearchCtx,
    track: CanonicalTrack,
    expanded: Boolean,
    restoreFocus: FocusRequester? = null,
    onDismiss: () -> Unit,
) {
    val song = preferredSong(track, ctx.cookies.value) ?: return
    val favorite = favoriteSong(track, ctx.favoriteKeys.value)
    var pickPlaylist by remember(expanded) { mutableStateOf(false) }
    AppDropdownMenu(expanded = expanded, onDismissRequest = onDismiss, restoreFocus = restoreFocus, shape = RoundedCornerShape(20.dp)) {
        if (!pickPlaylist) {
            MenuItem("播放", Icons.Filled.PlayArrow) { onDismiss(); ctx.play(track) }
            MenuItem("下一首播放", Icons.Filled.QueuePlayNext) { onDismiss(); ctx.playNext(track) }
            MenuItem(if (favorite != null) "取消收藏" else "收藏", if (favorite != null) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder) {
                onDismiss()
                ctx.actions.favorite(favorite ?: song)
            }
            DropdownMenuItem(
                text = { Text("加入歌单") },
                leadingIcon = { Icon(Icons.Filled.LibraryAdd, null) },
                trailingIcon = { Icon(Icons.Filled.ChevronRight, null) },
                enabled = ctx.playlists.value.isNotEmpty(),
                onClick = { pickPlaylist = true },
                modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
            )
            MenuItem("下载", Icons.Filled.Download) { onDismiss(); ctx.actions.download(song) }
            HorizontalDivider()
            MenuItem("换源", Icons.Filled.SwapHoriz) { onDismiss(); ctx.openSource(track) }
            MenuItem("合并到…", Icons.Filled.Merge) { onDismiss(); ctx.actions.openMerge(track) }
        } else {
            MenuItem("返回", Icons.AutoMirrored.Filled.ArrowBack) { pickPlaylist = false }
            HorizontalDivider()
            ctx.playlists.value.forEach { playlist ->
                DropdownMenuItem(
                    text = { Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingIcon = { Text("${playlist.trackCount} 首", style = MaterialTheme.typography.labelMedium) },
                    onClick = {
                        onDismiss()
                        ctx.actions.addSongToPlaylist(playlist.id, song)
                    },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                )
            }
        }
    }
}

@Composable
private fun MenuItem(label: String, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(icon, null) },
        onClick = onClick,
        modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
    )
}

/** 最佳匹配：primary 容器。手机横排（封面 96dp），平板 / 电视左栏竖排。 */
@Composable
private fun BestMatchCard(
    ctx: SearchCtx,
    track: CanonicalTrack,
    vertical: Boolean,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val window = LocalAppWindow.current
    val shape = RoundedCornerShape(32.dp)
    val isCurrent = ctx.isCurrent(track)
    var menuOpen by remember { mutableStateOf(false) }
    val play: () -> Unit = {
        if (isCurrent) ctx.actions.transport("play") else ctx.play(track)
    }
    Box(
        modifier
            .fillMaxWidth()
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .tvFocusRing(shape, scale = 1.02f)
            .clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer)
            .combinedClickable(
                onClickLabel = "播放",
                onClick = { ctx.play(track) },
                onLongClickLabel = "更多操作",
                onLongClick = { if (window.isTablet) menuOpen = true else ctx.openActions(track) },
            )
            .onMenuKey { ctx.openActions(track) },
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onPrimaryContainer) {
            val playButton = @Composable {
                PlayPauseButton(
                    playing = isCurrent && ctx.playing.value,
                    onClick = play,
                    size = if (vertical) PlayButtonSize.Medium else PlayButtonSize.Small,
                )
            }
            if (vertical) {
                Column(Modifier.padding(16.dp)) {
                    CoverBox(
                        track.cover,
                        track.title,
                        Modifier
                            .then(if (window.isTv) Modifier.size(180.dp) else Modifier.fillMaxWidth().aspectRatio(1f)),
                        RoundedCornerShape(28.dp),
                        fontSize = 56f,
                    )
                    Spacer(Modifier.height(14.dp))
                    BestText(track, large = true)
                    PlatformBadges(track, ctx.cookies.value, max = 5, modifier = Modifier.padding(top = 10.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MoreActionButton(ctx, track, menuOpen) { menuOpen = it }
                        playButton()
                    }
                }
            } else {
                Row(
                    Modifier.padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(track.cover, track.title, 96.dp, corner = 28.dp)
                    Column(Modifier.weight(1f)) {
                        BestText(track, large = false)
                        PlatformBadges(track, ctx.cookies.value, max = 3, modifier = Modifier.padding(top = 8.dp))
                    }
                    Column(
                        Modifier.height(96.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MoreActionButton(ctx, track, menuOpen) { menuOpen = it }
                        playButton()
                    }
                }
            }
        }
    }
}

@Composable
private fun BestText(track: CanonicalTrack, large: Boolean) {
    val color = LocalContentColor.current
    Text("最佳匹配", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = color.copy(alpha = 0.8f))
    Text(
        track.title,
        style = if (large) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Black,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    Text(
        listOf(track.subtitle, track.durationLabel).filter { it.isNotBlank() }.joinToString(" · "),
        style = MaterialTheme.typography.bodyMedium,
        color = color.copy(alpha = 0.8f),
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun LoadMore(ctx: SearchCtx) {
    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
        // 电视加载中也保留按钮（searchMore 自己会忽略重复点按）：换成指示器会把遥控器焦点一起移除
        if (ctx.loading.value && !LocalAppWindow.current.isTv) {
            LoadingIndicator(Modifier.size(48.dp))
        } else {
            FilledTonalButton(
                onClick = ctx.actions::searchMore,
                modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
            ) { Text(if (ctx.loading.value) "正在加载…" else "加载更多") }
        }
    }
}

/* ---------------- 平台状态 ---------------- */

private class ProviderLine(val name: String, val state: ProviderSearchState?, val id: String? = null)

private class ProviderSummary(val lines: List<ProviderLine>) {
    val total get() = lines.size
    val returned get() = lines.count { it.state != null && it.state.status != ProviderStatus.Loading }
    val failed get() = lines.mapNotNull { it.state }.filter { it.status in FailedStatuses }
}

private fun kindProviders(
    providers: List<ProviderInfo>,
    aggregation: AggregationSettings,
    kind: SearchKind,
): List<ProviderInfo> {
    val supports = providers.filter {
        when (kind) {
            SearchKind.Album -> it.searchAlbum
            SearchKind.Artist -> it.searchArtist
            SearchKind.Playlist -> it.searchPlaylist
            else -> it.search
        }
    }
    val enabled = aggregation.enabledOrDefault(supports.map { it.id })
    return supports.filter { it.id in enabled }
}

private fun summarize(
    kind: SearchKind,
    states: Map<String, ProviderSearchState>,
    providers: List<ProviderInfo>,
    aggregation: AggregationSettings,
): ProviderSummary {
    val enabledProviders = kindProviders(providers, aggregation, kind)
    val lines = enabledProviders.map { ProviderLine(it.name, states[it.id], it.id) } +
        states.values.filter { s -> enabledProviders.none { it.id == s.providerId } }
            .map { ProviderLine(it.providerName, it, it.providerId) }
    return ProviderSummary(lines)
}

private fun statusLabel(state: ProviderSearchState?, kind: SearchKind): String = when (state?.status) {
    null, ProviderStatus.Loading -> "搜索中"
    ProviderStatus.Success -> {
        val count = state?.count ?: 0
        if (count == 0) "无结果" else "$count ${if (kind == SearchKind.Song) "首" else "个"}"
    }
    ProviderStatus.Timeout -> "超时"
    ProviderStatus.Error -> "出错"
    ProviderStatus.Skipped -> "暂时跳过"
    ProviderStatus.Unsupported -> "不支持"
}

private fun failedText(failed: List<ProviderSearchState>, kind: SearchKind): String =
    failed.joinToString("，") { it.providerName + statusLabel(it, kind) }

/** 结果上方：进行中 / 全部返回时是状态条；有平台失败且已结束时换成“只重试失败的”提示。 */
@Composable
private fun StatusArea(ctx: SearchCtx, retryFocus: FocusRequester? = null, beforeRetry: () -> Unit = {}) {
    val kind = ctx.kind.value
    val loading = ctx.loading.value
    val states = if (kind == SearchKind.Song) ctx.providerStates.value else ctx.collectionProviderStates.value
    val summary = summarize(kind, states, ctx.providers.value, ctx.aggregation.value)
    if (summary.total == 0 && !loading) return
    val song = kind == SearchKind.Song
    val hasResults = if (song) ctx.groups.value.isNotEmpty() else ctx.collections.value.isNotEmpty()
    val allFailed = summary.failed.isNotEmpty() && summary.failed.size >= summary.lines.count { it.state != null }
    if (!loading && summary.failed.isNotEmpty() && (hasResults || !allFailed)) {
        PartialFailureCard(ctx, summary.failed, retryFocus, beforeRetry)
    } else {
        StatusStrip(summary, loading, kind)
    }
}

@Composable
private fun StatusStrip(summary: ProviderSummary, loading: Boolean, kind: SearchKind) {
    val window = LocalAppWindow.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val showDetails = !window.isPhone || expanded
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .then(if (window.isPhone) Modifier.clip(RoundedCornerShape(12.dp)).clickable { expanded = !expanded } else Modifier)
                .semantics { if (window.isPhone) stateDescription = if (expanded) "已展开各平台状态" else "已收起各平台状态" },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (loading) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSecondaryContainer)
                } else {
                    Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                }
                Text(
                    if (loading) "正在搜索 · ${summary.returned}/${summary.total} 个平台已返回"
                    else "${summary.total} 个平台 · ${if (summary.returned >= summary.total) "全部" else "${summary.returned} 个"}返回",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
            Text(
                failedText(summary.failed, kind),
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (window.isPhone) {
                Icon(
                    if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                    null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (showDetails) {
            FlowRow(
                Modifier.padding(top = 6.dp, bottom = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                summary.lines.forEach { line -> ProviderStateChip(line, kind) }
            }
        }
    }
}

/** 单个平台的状态：图标 + 文字，不只靠颜色。 */
@Composable
private fun ProviderStateChip(line: ProviderLine, kind: SearchKind) {
    val status = line.state?.status
    val failed = status != null && status in FailedStatuses
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (failed) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        ProviderIcon(id = line.id, name = line.name, size = 18.dp, corner = 5.dp)
        val tint = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.primary
        when (status) {
            null, ProviderStatus.Loading -> CircularProgressIndicator(Modifier.size(12.dp), strokeWidth = 1.5.dp)
            ProviderStatus.Success -> Icon(Icons.Filled.Check, null, Modifier.size(14.dp), tint = tint)
            ProviderStatus.Timeout -> Icon(Icons.Filled.Schedule, null, Modifier.size(14.dp), tint = tint)
            ProviderStatus.Error -> Icon(Icons.Filled.ErrorOutline, null, Modifier.size(14.dp), tint = tint)
            ProviderStatus.Skipped, ProviderStatus.Unsupported -> Icon(Icons.Filled.Block, null, Modifier.size(14.dp), tint = tint)
        }
        Text(
            "${line.name} · ${statusLabel(line.state, kind)}",
            style = MaterialTheme.typography.labelMedium,
            color = if (failed) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun PartialFailureCard(
    ctx: SearchCtx,
    failed: List<ProviderSearchState>,
    retryFocus: FocusRequester?,
    beforeRetry: () -> Unit,
) {
    val song = ctx.kind.value == SearchKind.Song
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("${failed.size} 个平台没有返回结果", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "${failedText(failed, ctx.kind.value)}。空结果不代表全网没有。",
                Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodyMedium,
            )
            FlowRow(
                Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Button(
                    onClick = {
                        beforeRetry()
                        ctx.actions.retryFailedSearch()
                    },
                    enabled = !ctx.loading.value,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .then(if (retryFocus != null) Modifier.focusRequester(retryFocus) else Modifier)
                        .tvFocusRing(RoundedCornerShape(24.dp)),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (song) "重试这 ${failed.size} 个" else "重新搜索")
                }
                TextButton(
                    onClick = ctx.openSettings,
                    modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onErrorContainer),
                ) { Text("检查聚合平台") }
            }
        }
    }
}

/* ---------------- 加载 / 空 / 失败 ---------------- */

/** 超过 200ms 才显示加载，避免一闪而过。 */
@Composable
private fun rememberDelayed(active: Boolean, delayMs: Long = 200): Boolean {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(active) {
        if (active) {
            delay(delayMs)
            visible = true
        } else {
            visible = false
        }
    }
    return active && visible
}

@Composable
private fun LoadingSkeleton(withBest: Boolean) {
    if (!rememberDelayed(true)) {
        Spacer(Modifier.height(1.dp))
        return
    }
    Column(Modifier.fillMaxWidth()) {
        if (withBest) BestSkeleton(vertical = false)
        AppLoading(contained = true)
        SkeletonRows(6)
    }
}

@Composable
private fun BestSkeleton(vertical: Boolean) {
    val shape = RoundedCornerShape(32.dp)
    if (vertical) {
        Column(
            Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Skeleton(Modifier.fillMaxWidth().aspectRatio(1f), RoundedCornerShape(28.dp))
            Skeleton(Modifier.fillMaxWidth(0.3f).height(12.dp), CircleShape)
            Skeleton(Modifier.fillMaxWidth(0.7f).height(24.dp), CircleShape)
            Skeleton(Modifier.fillMaxWidth(0.5f).height(14.dp), CircleShape)
        }
    } else {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp, bottom = 12.dp)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Skeleton(Modifier.size(96.dp), RoundedCornerShape(28.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Skeleton(Modifier.fillMaxWidth(0.3f).height(12.dp), CircleShape)
                Skeleton(Modifier.fillMaxWidth(0.7f).height(22.dp), CircleShape)
                Skeleton(Modifier.fillMaxWidth(0.5f).height(14.dp), CircleShape)
            }
        }
    }
}

@Composable
private fun SongEmptyState(ctx: SearchCtx, focus: FocusRequester?) {
    val failed = summarize(
        SearchKind.Song,
        ctx.providerStates.value,
        ctx.providers.value,
        ctx.aggregation.value,
    ).failed
    val retry = { ctx.actions.submitSearch(ctx.submittedQuery.value) }
    val error = ctx.error.value
    when {
        error.isNotBlank() -> StateBlock(
            icon = Icons.Filled.CloudOff,
            title = "这次没能搜索",
            message = error,
            error = true,
            primary = "检查聚合平台" to ctx.openSettings,
            secondary = "重试" to retry,
            focus = focus,
        )
        ctx.aggregateStatus.value == SearchStatus.Failed -> StateBlock(
            icon = Icons.Filled.WifiOff,
            title = "平台都没有返回结果",
            message = buildString {
                if (failed.isNotEmpty()) append("${failedText(failed, SearchKind.Song)}。")
                append("可能是网络问题，也可能是平台接口暂时不可用。")
            },
            error = true,
            primary = "重试" to retry,
            secondary = "检查聚合平台" to ctx.openSettings,
            focus = focus,
        )
        ctx.aggregateStatus.value == SearchStatus.Empty -> StateBlock(
            icon = Icons.Filled.SearchOff,
            title = "没有找到这首歌",
            message = if (failed.isNotEmpty()) {
                "已返回的平台里没有匹配结果，另外${failedText(failed, SearchKind.Song)}，可以单独重试。"
            } else {
                "试试歌曲名加歌手，或换一个关键词。"
            },
            error = false,
            primary = "检查聚合平台" to ctx.openSettings,
            secondary = null,
            focus = focus,
        )
    }
}

@Composable
private fun CollectionEmptyState(ctx: SearchCtx, focus: FocusRequester?) {
    val kind = ctx.kind.value
    val label = when (kind) {
        SearchKind.Album -> "专辑"
        SearchKind.Artist -> "歌手"
        else -> "歌单"
    }
    val retry = { ctx.actions.submitSearch(ctx.submittedQuery.value) }
    val error = ctx.error.value
    when {
        error.isNotBlank() -> StateBlock(
            icon = Icons.Filled.CloudOff,
            title = "这次没能搜索$label",
            message = error,
            error = true,
            primary = "检查聚合平台" to ctx.openSettings,
            secondary = "重试" to retry,
            focus = focus,
        )
        ctx.collectionStatus.value == SearchStatus.Failed -> StateBlock(
            icon = Icons.Filled.WifiOff,
            title = "平台都没有返回$label",
            message = "可能是网络问题，也可能是平台接口暂时不可用。",
            error = true,
            primary = "重试" to retry,
            secondary = "检查聚合平台" to ctx.openSettings,
            focus = focus,
        )
        ctx.collectionStatus.value == SearchStatus.Empty -> StateBlock(
            icon = Icons.Filled.SearchOff,
            title = "没有找到相关$label",
            message = "换一个关键词，或检查参与聚合的平台。",
            error = false,
            primary = "检查聚合平台" to ctx.openSettings,
            secondary = null,
            focus = focus,
        )
    }
}

/** 空 / 失败：装饰形状 + 一句说明 + 明确的下一步。失败用 error 容器色，并配图标和文字。 */
@Composable
private fun StateBlock(
    icon: ImageVector,
    title: String,
    message: String,
    error: Boolean,
    primary: Pair<String, () -> Unit>,
    secondary: Pair<String, () -> Unit>?,
    focus: FocusRequester?,
) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 32.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(132.dp)
                .clip(MaterialShapes.Cookie9Sided.toShape())
                .background(if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                icon,
                null,
                Modifier.size(52.dp),
                tint = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Text(
            title,
            Modifier.padding(top = 20.dp),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
        Text(
            message,
            Modifier.padding(top = 8.dp).widthIn(max = 420.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        FlowRow(
            Modifier.padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = primary.second,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .then(if (focus != null) Modifier.focusRequester(focus) else Modifier)
                    .tvFocusRing(RoundedCornerShape(24.dp)),
            ) {
                if (primary.first == "重试") {
                    Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(primary.first)
            }
            if (secondary != null) {
                FilledTonalButton(
                    onClick = secondary.second,
                    modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                ) { Text(secondary.first) }
            }
        }
    }
}

/* ---------------- 歌单 / 专辑结果 ---------------- */

private fun LazyListScope.collectionItems(ctx: SearchCtx, stateFocus: FocusRequester? = null) {
    val items = ctx.collections.value
    // key 必须和 items 同一拍计算：外面缓存的 key 表会在切分类清空结果时落后一拍，
    // 列表按新的空数据取旧 key 表的第 0 项直接越界崩溃
    val keys = collectionRowKeys(items)
    item("status", contentType = "status") { StatusArea(ctx) }
    if (items.isEmpty()) {
        if (ctx.loading.value) {
            item("skeleton", contentType = "skeleton") {
                if (rememberDelayed(true)) SkeletonRows(6) else Spacer(Modifier.height(1.dp))
            }
        } else {
            item("empty", contentType = "empty") { CollectionEmptyState(ctx, stateFocus) }
        }
        return
    }
    itemsIndexed(
        items,
        key = { index, _ -> keys[index] },
        contentType = { _, _ -> "collection" },
    ) { index, item ->
        CollectionRow(ctx, item, index, items.size, Modifier.padding(top = if (index == 0) 4.dp else SegmentGap))
    }
    item("note", contentType = "note") { CollectionNote(ctx.kind.value) }
}

@Composable
private fun CollectionNote(kind: SearchKind) {
    Text(
        when (kind) {
            SearchKind.Album -> "按名称、歌手和曲目数把各平台的同一张专辑放在一起，点平台名打开对应版本。"
            SearchKind.Artist -> "按姓名把各平台的同一个歌手放在一起，点平台名打开这个歌手的歌曲。"
            else -> "歌单只按同名推荐，不合并不同平台的歌单内容。"
        },
        Modifier.padding(start = 4.dp, top = 12.dp),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** 专辑 / 歌单分组：手机平台按钮在第二行，平板与名称同一行。 */
@Composable
private fun CollectionRow(ctx: SearchCtx, item: CanonicalCollection, index: Int, count: Int, modifier: Modifier = Modifier) {
    val window = LocalAppWindow.current
    val kind = ctx.kind.value
    TvFocusFill { fill ->
        val shape = segmentShape(index, count, selected = fill.focused)
        val first = item.sources.firstOrNull()
        Row(
            modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp)
                .tvFocusRing(shape, scale = 1.02f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .then(fill.paint)
                .clickable(enabled = first != null) { first?.let { ctx.openCollection(it.playlist, kind) } }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Cover(item.cover, item.name, 60.dp, corner = 12.dp)
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
                Text(
                    item.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    collectionSubtitle(item),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (window.isPhone) CollectionSources(ctx, item, Modifier.padding(top = 8.dp))
            }
            if (!window.isPhone) CollectionSources(ctx, item, Modifier.widthIn(max = 360.dp))
        }
    }
}

/** 歌单 / 专辑走 openPlaylist，歌手走 openArtist，详情页按类型加载歌曲。 */
private fun SearchCtx.openCollection(playlist: com.github.mytv.music.data.Playlist, kind: SearchKind) {
    if (kind == SearchKind.Artist) actions.openArtist(playlist) else actions.openPlaylist(playlist, kind == SearchKind.Album)
}

private fun collectionSubtitle(item: CanonicalCollection): String = listOf(
    item.creator,
    if (item.trackCount > 0) "${item.trackCount} 首" else "",
    "${item.sources.map { it.providerId }.distinct().size} 个平台",
).filter { it.isNotBlank() }.joinToString(" · ")

@Composable
private fun CollectionSources(ctx: SearchCtx, item: CanonicalCollection, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item.sources.forEach { source -> SourcePill(ctx, source) }
    }
}

/** 平台按钮：平台名 + 该平台版本的曲目数，点按打开这个平台的版本。 */
@Composable
private fun SourcePill(ctx: SearchCtx, source: CollectionSource, focusRequester: FocusRequester? = null) {
    val kind = ctx.kind.value
    val shape = RoundedCornerShape(8.dp)
    val count = source.playlist.trackCount
    FocusSurface(
        onClick = { ctx.openCollection(source.playlist, kind) },
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .tvFocusRing(shape)
            .semantics { contentDescription = "在${source.providerName}打开" + if (count > 0) "，$count 首" else "" },
    ) {
        // 按钮已有完整描述，里面的简称和曲目数不再单独读
        Row(
            Modifier.heightIn(min = 32.dp).padding(horizontal = 10.dp).clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            ProviderIcon(id = source.providerId, name = source.providerName, size = 22.dp, corner = 6.dp)
            Text(providerMark(source.providerName), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            if (count > 0) {
                Text("$count 首", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/* ======================== 电视 ======================== */

@Composable
private fun TvSearch(
    ctx: SearchCtx,
    showHome: Boolean,
    onEdit: (Boolean) -> Unit,
    sidePanel: (@Composable (Modifier) -> Unit)? = null,
) {
    val window = LocalAppWindow.current
    val interfaceScale = LocalAppearance.current.interfaceScale
    BoxWithConstraints(Modifier.fillMaxSize().padding(start = 28.dp, end = window.gutter, top = 32.dp)) {
        when {
            showHome -> TvSearchHome(ctx, sidePanel)
            ctx.kind.value == SearchKind.Song -> TvSongResults(
                ctx,
                onEdit,
                rowWidth = maxWidth - unscaledDp(TvLeft, interfaceScale) - 32.dp,
            )
            ctx.kind.value == SearchKind.MyPlaylists -> TvMyPlaylistResults(
                ctx,
                onEdit,
                rowWidth = maxWidth - unscaledDp(TvLeft, interfaceScale) - 32.dp,
            )
            else -> TvCollectionResults(ctx, onEdit)
        }
    }
}

/**
 * 电视搜索输入区不跟着「页面缩放」变：输入框、屏幕键盘和查询条的物理大小固定，
 * 比例调大调小都按原始字号清晰渲染，不会出现文字缩小、按钮大小对不上的情况。
 */
@Composable
private fun FixedSearchScale(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val interfaceScale = LocalAppearance.current.interfaceScale
    val fixed = remember(density, interfaceScale) {
        val scale = interfaceScale.coerceIn(INTERFACE_SCALE_RANGE).toFloat() / INTERFACE_SCALE_DEFAULT
        if (scale == 1f) density else Density(density.density / scale, density.fontScale)
    }
    CompositionLocalProvider(LocalDensity provides fixed, content = content)
}

/**
 * 电视输入：左侧输入框 + 6 列屏幕键盘（焦点在键上），中间最近搜索大 chip；[sidePanel] 是最右边
 * 单独一栏（手机点歌二维码），自成一栏而不是盖在中间栏上，「清除」「调整」照旧贴在中间栏右缘。
 */
@Composable
private fun TvSearchHome(ctx: SearchCtx, sidePanel: (@Composable (Modifier) -> Unit)? = null) {
    val firstKey = remember { FocusRequester() }
    val fieldFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        firstKey.requestFocusWithRetry()
    }
    val query = ctx.query.value
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        FixedSearchScale {
            Column(
                Modifier
                    .width(320.dp)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 48.dp),
            ) {
                SearchField(
                    value = query,
                    onValueChange = ctx.actions::setSearchQuery,
                    onSubmit = { ctx.submit(query) },
                    onVoiceResult = { text -> ctx.submit(text) },
                    onClear = null,
                    onBack = null,
                    focusRequester = fieldFocus,
                    onFocused = {},
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(14.dp))
                TvKeyboard(
                    query = query,
                    onQueryChange = ctx.actions::setSearchQuery,
                    onSubmit = { ctx.submit(query) },
                    onVoiceResult = { text -> ctx.submit(text) },
                    firstKey = firstKey,
                )
            }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 48.dp),
        ) {
            Text("搜索", style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
            KindToggle(ctx, Modifier.padding(top = 12.dp).widthIn(max = 420.dp).fillMaxWidth())
            HomeContent(ctx, Modifier.fillMaxWidth(), readClipboard = false, big = true)
            Text(
                "选中输入框按确认键，可以用系统键盘、遥控器语音，或手机上的 Google TV 应用输入中文。",
                Modifier.padding(start = 4.dp, top = 16.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        sidePanel?.invoke(Modifier.width(unscaledDp(TvSidePanelWidth, LocalAppearance.current.interfaceScale)))
    }
}

private val TvSidePanelWidth = 232.dp

@Composable
private fun TvKeyboard(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onVoiceResult: ((String) -> Unit)?,
    firstKey: FocusRequester,
) {
    val keys = remember { "abcdefghijklmnopqrstuvwxyz0123456789".toList() }
    val voice = rememberVoiceSearchWithFeedback { text -> onVoiceResult?.invoke(text) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        keys.chunked(6).forEachIndexed { row, chars ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                chars.forEachIndexed { column, char ->
                    TvKey(
                        label = char.toString(),
                        modifier = Modifier
                            .weight(1f)
                            .then(if (row == 0 && column == 0) Modifier.focusRequester(firstKey) else Modifier),
                    ) { onQueryChange(query + char) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TvKey(label = "空格", modifier = Modifier.weight(2f)) { onQueryChange("$query ") }
            TvKey(icon = Icons.AutoMirrored.Filled.Backspace, description = "退格", modifier = Modifier.weight(1f)) {
                onQueryChange(query.dropLast(1))
            }
            TvKey(icon = Icons.Filled.Close, description = "清空", modifier = Modifier.weight(1f)) { onQueryChange("") }
            if (onVoiceResult != null && voice.available) {
                TvKey(icon = Icons.Filled.Mic, description = "语音搜索", modifier = Modifier.weight(1f)) { voice.start() }
            }
        }
        Button(
            onClick = onSubmit,
            enabled = query.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
        ) {
            Icon(Icons.Filled.Search, null, Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("搜索")
        }
    }
}

@Composable
private fun TvKey(
    modifier: Modifier = Modifier,
    label: String? = null,
    icon: ImageVector? = null,
    description: String? = null,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    FocusSurface(
        onClick = onClick,
        modifier = modifier.height(44.dp).tvFocusRing(shape, scale = 1.1f),
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (icon != null) {
                Icon(icon, description, Modifier.size(20.dp))
            } else if (label != null) {
                Text(label, style = MaterialTheme.typography.titleMedium)
            }
        }
    }
}

/** 电视上的搜索词：按确认键回到输入。 */
@Composable
private fun TvQueryBar(query: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(28.dp)
    FocusSurface(
        onClick = onClick,
        shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier.heightIn(min = 56.dp).tvFocusRing(shape, scale = 1.02f).semantics { contentDescription = "修改搜索词：$query" },
    ) {
        Row(Modifier.padding(horizontal = 16.dp).clearAndSetSemantics {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Filled.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(query, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Filled.Edit, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 电视单曲结果：左栏搜索词和最佳匹配，右栏结果；默认焦点在第一条结果。 */
@Composable
private fun TvSongResults(ctx: SearchCtx, onEdit: (Boolean) -> Unit, rowWidth: Dp) {
    val groups = ctx.groups.value
    val results = remember(groups) { buildSongResultsCache(groups) }
    val submittedQuery = ctx.submittedQuery.value
    val target = remember { FocusRequester() }
    val bestFocus = remember { FocusRequester() }
    var altExpanded by rememberSaveable { mutableStateOf(false) }
    var focusedQuery by rememberSaveable { mutableStateOf("") }
    var contentFocused by remember { mutableStateOf(false) }
    val loading = ctx.loading.value
    val ready = !loading
    LaunchedEffect(submittedQuery, ready) {
        // 重试 / 重新搜索时结果整块换成骨架，原来的焦点跟着没了，加载完要重新给
        if (!ready) focusedQuery = ""
        if (ready && focusedQuery != submittedQuery) {
            target.requestFocusWithRetry()
            focusedQuery = submittedQuery
        }
    }
    LaunchedEffect(submittedQuery, ready, groups) {
        // 多平台结果逐步合并时首行会被替换，已经落在结果区的焦点也会跟着丢；结束后补回来
        if (ready && !ctx.selection.active && focusedQuery == submittedQuery && !contentFocused) {
            target.requestFocusWithRetry()
        }
    }
    val showSkeleton = rememberDelayed(groups.isEmpty() && ctx.loading.value)
    Row(Modifier.fillMaxSize().onFocusChanged { contentFocused = it.hasFocus }, horizontalArrangement = Arrangement.spacedBy(32.dp)) {
        FixedSearchScale {
            Column(
                Modifier
                    .width(TvLeft)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 48.dp),
            ) {
                TvQueryBar(submittedQuery, onClick = { onEdit(true) }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(16.dp))
                when {
                    groups.isNotEmpty() -> BestMatchCard(
                        ctx,
                        groups.first(),
                        vertical = true,
                        modifier = Modifier.focusRequester(bestFocus),
                        focusRequester = if (groups.size == 1) target else null,
                    )
                    showSkeleton -> BestSkeleton(vertical = true)
                }
                // 重试后失败卡片会被状态条替换，先把焦点交给上面的最佳匹配，免得跟着卡片一起丢
                StatusArea(ctx, beforeRetry = { runCatching { bestFocus.requestFocus() } })
            }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxHeight(),
            contentPadding = PaddingValues(top = 4.dp, bottom = 48.dp, start = 4.dp, end = 4.dp),
        ) {
            item("kinds", contentType = "kinds") { KindToggle(ctx, Modifier.widthIn(max = 420.dp).fillMaxWidth().padding(bottom = 12.dp)) }
            // 电视进入多选后退出键（返回）已经由 BackHandler 接管，操作条放在列表最上面
            if (ctx.kind.value == SearchKind.Song) {
                item("selheader", contentType = "selheader") { SearchSelectionHeader(ctx, Modifier.padding(bottom = 8.dp)) }
            }
            songItems(
                ctx,
                results,
                rowWidth,
                bestInline = false,
                altExpanded = altExpanded,
                onToggleAlt = { altExpanded = !altExpanded },
                statusInList = false,
                firstFocus = if (groups.size > 1 && !ctx.selection.active) target else null,
                stateFocus = if (groups.isEmpty()) target else null,
            )
        }
    }
}

/** 电视专辑 / 歌单结果：横向卡片行，焦点所在卡片的平台显示在下方。 */
@Composable
private fun TvCollectionResults(ctx: SearchCtx, onEdit: (Boolean) -> Unit) {
    val items = ctx.collections.value
    // 焦点 ID 只保存 key，详情由独立的子组合读取，焦点移动不重建列表。
    // key 直接由当前结果计算，不能用 remember 缓存：切分类清空结果时缓存会落后一拍，
    // 列表按空结果取旧 key 表越界。
    val keys = collectionRowKeys(items)
    val target = remember { FocusRequester() }
    var focusedQuery by rememberSaveable { mutableStateOf("") }
    val focusedId = remember { mutableStateOf("") }
    val submittedQuery = ctx.submittedQuery.value
    val kind = ctx.kind.value
    val loading = ctx.loading.value
    val ready = !loading
    var contentFocused by remember { mutableStateOf(false) }
    LaunchedEffect(submittedQuery, kind, ready) {
        val key = "$kind:$submittedQuery"
        // 重新搜索会先清空结果，焦点跟着没了，加载完要重新给
        if (!ready) focusedQuery = ""
        if (ready && focusedQuery != key) {
            target.requestFocusWithRetry()
            focusedQuery = key
        }
    }
    LaunchedEffect(submittedQuery, kind, ready, items) {
        // 多平台结果逐步合并时卡片会被替换，已经落在结果区的焦点也会跟着丢；结束后补回来
        if (ready && !ctx.selection.active && focusedQuery == "$kind:$submittedQuery" && !contentFocused) {
            target.requestFocusWithRetry()
        }
    }
    Column(
        Modifier
            .fillMaxSize()
            .onFocusChanged { contentFocused = it.hasFocus }
            .verticalScroll(rememberScrollState())
            .padding(bottom = 48.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Box(Modifier.weight(1f)) {
                FixedSearchScale {
                    TvQueryBar(submittedQuery, onClick = { onEdit(true) }, modifier = Modifier.fillMaxWidth())
                }
            }
            KindToggle(ctx, Modifier.width(360.dp))
        }
        Spacer(Modifier.height(8.dp))
        StatusArea(ctx)
        when {
            items.isEmpty() && loading -> if (rememberDelayed(true)) {
                Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    repeat(6) { Skeleton(Modifier.size(160.dp), RoundedCornerShape(20.dp)) }
                }
            }
            items.isEmpty() -> CollectionEmptyState(ctx, target)
            else -> {
                LazyRow(
                    contentPadding = PaddingValues(vertical = 20.dp, horizontal = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    itemsIndexed(
                        items,
                        key = { index, _ -> keys[index] },
                        contentType = { _, _ -> "collection" },
                    ) { index, item ->
                        TvCollectionCard(
                            item,
                            kind,
                            onFocused = { focusedId.value = item.id },
                            onOpen = { item.sources.firstOrNull()?.let { ctx.openCollection(it.playlist, kind) } },
                            modifier = if (index == 0) Modifier.focusRequester(target) else Modifier,
                        )
                    }
                }
                TvFocusedCollection(ctx, items, focusedId)
                CollectionNote(kind)
            }
        }
    }
}

/** 焦点详情单独组合：只订阅 focusedId，焦点移动不重建外层列表和 key 表。 */
@Composable
private fun TvFocusedCollection(
    ctx: SearchCtx,
    items: List<CanonicalCollection>,
    focusedId: State<String>,
) {
    val focused = remember(items, focusedId.value) {
        items.firstOrNull { it.id == focusedId.value } ?: items.first()
    }
    Text(
        "${focused.name} · ${collectionSubtitle(focused)}，可在这些平台打开：",
        Modifier.padding(start = 4.dp, bottom = 8.dp),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        focused.sources.forEach { source -> SourcePill(ctx, source) }
    }
}

@Composable
private fun TvCollectionCard(
    item: CanonicalCollection,
    kind: SearchKind,
    onFocused: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val coverShape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .width(176.dp)
            .tvCardFocus(shape = null, onFocused)
            // 焦点只看封面的描边和整张放大，不给封面加标题整块盖状态层
            .clickable(interactionSource = interaction, indication = null, onClick = onOpen)
            // 放在 clickable 之后：保留点击，同时不再把下面的标题、作者重复读一遍
            .clearAndSetSemantics {
                contentDescription = "${kind.label}：${item.name}，${collectionSubtitle(item)}"
            }
            .padding(8.dp),
    ) {
        CoverBox(item.cover, item.name, Modifier.size(160.dp).tvFocusOutline(focused, coverShape), coverShape, fontSize = 48f)
        Text(
            item.name,
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            item.creator.ifBlank { "${item.trackCount} 首" },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/* ======================== UI 测试入口 ======================== */

/**
 * 仅用于 androidTest 的隔离结果区：不依赖导航、输入框、键盘和 Snackbar。
 * 测试可在外部更新 [search] / [state] 来验证结果刷新时稳定 key、其他版本展开状态与焦点保持。
 */
@Composable
internal fun SearchResultsTestHost(
    state: MusicUiState,
    search: SearchUiState,
    actions: MusicActions,
    favorites: List<SavedSong> = emptyList(),
    playlists: List<LocalPlaylistSummary> = emptyList(),
    rowWidth: Dp = 640.dp,
) {
    val appState = rememberUpdatedState(state)
    val searchState = rememberUpdatedState(search)
    val favoritesState = rememberUpdatedState(favorites)
    val playlistsState = rememberUpdatedState(playlists)
    val ctx = remember(actions) {
        buildSearchCtx(
            actions = actions,
            appState = appState,
            searchState = searchState,
            favoritesState = favoritesState,
            playlistsState = playlistsState,
            openSettings = {},
            submit = {},
            removeHistory = {},
            clearHistory = {},
            openActions = {},
        )
    }
    ResultsList(ctx, rowWidth)
}

/* ======================== 工具 ======================== */

internal enum class SearchBackTarget { Results, Home }

/**
 * 搜索页里返回键去哪：点搜索词进来改字的回到结果；电视在结果上先退到搜索首页（#169），
 * 退到首页后再按一次才轮到入口的退出框。返回 null 表示搜索页自己不处理。
 */
internal fun searchBackTarget(isTv: Boolean, landing: Boolean, editing: Boolean, leftResults: Boolean): SearchBackTarget? = when {
    landing -> null
    editing -> if (leftResults) null else SearchBackTarget.Results
    else -> if (isTv) SearchBackTarget.Home else null
}

/** 电视遥控器菜单键打开歌曲操作。 */
private fun Modifier.onMenuKey(action: () -> Unit): Modifier = onPreviewKeyEvent { event ->
    if (event.key == Key.Menu && event.type == KeyEventType.KeyUp) {
        action()
        true
    } else {
        false
    }
}

/** 收藏、下载、加歌单用的那一个音源：优先完整可播的平台。 */
private fun preferredSong(track: CanonicalTrack, cookies: Map<String, String>): Song? =
    track.sources.firstOrNull { availabilityOf(it, cookies[it.providerId].orEmpty()) == Availability.Playable }?.song
        ?: track.sources.firstOrNull()?.song

/** 已收藏的那个音源；取消收藏时要用它的 key。 */
private fun favoriteSong(track: CanonicalTrack, favoriteKeys: Set<String>): Song? =
    track.sources.firstOrNull { it.song.key in favoriteKeys }?.song

private fun extractUrl(text: String): String = UrlPattern.find(text)?.value ?: text

/** 展示用：链接域名翻译成平台显示名，认不出返回空串。 */
private fun linkPlatform(text: String): String {
    val id = linkProviderId(text)
    return if (id.isBlank()) "" else providerName(emptyList(), id)
}
