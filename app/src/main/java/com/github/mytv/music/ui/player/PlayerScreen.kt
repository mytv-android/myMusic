package com.github.mytv.music.ui.player

import android.os.Build
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import com.github.mytv.music.overlay.FloatingLyricsService
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.material3.IconToggleButtonShapes
import androidx.compose.material3.IconButtonDefaults
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistAddCheck
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material3.IconButtonShapes
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.unit.Dp
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.snap
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import com.github.mytv.music.ui.player.share.LocalLyricPickProbe
import com.github.mytv.music.ui.player.share.LyricPickProbe
import com.github.mytv.music.ui.player.share.ShareOverlay
import com.github.mytv.music.ui.player.share.ShareSession
import com.github.mytv.music.ui.player.share.initialPick
import com.github.mytv.music.ui.player.share.pickLines
import com.github.mytv.music.ui.player.share.shareLink
import com.github.mytv.music.ui.theme.LocalAppearance
import com.github.mytv.music.ui.theme.LocalSeedColor
import com.github.mytv.music.ui.theme.isTelevision
import com.github.mytv.music.ui.AddToPlaylistSheet
import com.github.mytv.music.ui.defaultPlaylistGroup
import com.github.mytv.music.ui.harness.rememberHarnessRuntime
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.Person
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.github.mytv.music.ui.artist.splitArtistNames
import com.github.mytv.music.ui.charts.CommentsSheet
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.AppDropdownMenu
import com.github.mytv.music.ui.components.DropdownMenuItem
import com.github.mytv.music.ui.components.FocusSurface
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.IconToggleButton
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.OutlinedButton
import com.github.mytv.music.ui.components.Posture
import com.github.mytv.music.ui.components.ProviderIcon
import com.github.mytv.music.ui.components.RequestKeepScreenOn
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.TvFocusFill
import com.github.mytv.music.ui.components.backGestureProgress
import com.github.mytv.music.ui.components.tvFocusRing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.data.LyricsBackgroundMode
import com.github.mytv.music.data.RhythmIntensity
import com.github.mytv.music.data.SavedSong
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.TabletopTop
import com.github.mytv.music.data.TvDockAction
import com.github.mytv.music.playback.PlaybackSpeed
import com.github.mytv.music.playback.SleepTimerState
import com.github.mytv.music.data.LyricTextPrefs
import com.github.mytv.music.ui.LyricPipeline
import com.github.mytv.music.ui.withSubline
import com.github.mytv.music.ui.player.stage.AnimationSheet
import com.github.mytv.music.ui.player.stage.LocalStageBackdrop
import com.github.mytv.music.ui.player.stage.LocalStageLatent
import com.github.mytv.music.ui.player.stage.SongDecision
import com.github.mytv.music.ui.player.stage.SongRowState
import com.github.mytv.music.ui.player.stage.StageBackdrop
import com.github.mytv.music.ui.player.stage.StageBinding
import com.github.mytv.music.ui.player.stage.StageLatentReport
import com.github.mytv.music.ui.player.stage.StageTag
import com.github.mytv.music.ui.player.stage.isDirty
import com.github.mytv.music.ui.player.stage.isKnown
import com.github.mytv.music.ui.player.stage.modeOf
import com.github.mytv.music.ui.player.stage.previewId
import com.github.mytv.music.ui.player.stage.withDraft
import com.github.mytv.music.ui.player.stage.pin
import com.github.mytv.music.ui.player.stage.rememberAnimationDraft
import com.github.mytv.music.ui.player.stage.rememberLyricDirector
import com.github.mytv.music.ui.LyricsParser
import com.github.mytv.music.ui.offsetBy
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicChip
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.isFavoriteForCurrentPlayback
import com.github.mytv.music.ui.ParsedLyrics
import com.github.mytv.music.ui.adaptive.modeLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlinx.coroutines.withContext
import kotlin.coroutines.cancellation.CancellationException

/**
 * 沉浸式播放页，固定深色 Vibrant 配色（由外层 PlayerTheme 提供），背景是流光场（[LyricsBackdrop]）。
 * 手机：形状封面、标题、两行歌词、波浪进度、连接按钮组和浮动工具栏竖排，歌词页里封面缩成左上角的小圆；
 * 平板横屏：左栏播放、右栏整栏歌词，可进专注歌词；电视：封面 + 整栏歌词 + 浮动控制条，空闲进入环境模式。
 * 折叠屏书本姿态、双竖：平板布局按折痕分成左右两页（竖着握的大折叠也走它）；桌面姿态、双横：上看下控的
 * [TabletopPlayer]，控件不自动隐藏。只在播放页本来就开着时换排法，半开不会自己打开播放页。
 *
 * @param sheetOpen 播放页上开着队列、定时或当前曲音质面板（换源面板从 [MusicUiState.sourcePickerTrack] 自己判断）：期间不进入空闲。
 * @param covered 上面盖着 K 歌整页：电视上平时封住的焦点出口要放开，否则那一页拿不到焦点、遥控器的键还落在播放页。
 */
@Composable
fun PlayerScreen(
    state: MusicUiState,
    position: State<Long>,
    favorites: List<SavedSong>,
    sleep: SleepTimerState,
    actions: MusicActions,
    onClose: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenTimer: () -> Unit,
    sheetOpen: Boolean = false,
    covered: Boolean = false,
    lyricsRequest: Boolean = false,
    onLyricsRequestHandled: () -> Unit = {},
) {
    val song = state.current ?: return
    val window = LocalAppWindow.current
    val harnessRuntime = rememberHarnessRuntime()
    val harnessState by harnessRuntime.state.collectAsState()
    var lyricsMode by rememberSaveable { mutableStateOf(false) }
    // 桌面歌词组件点进来：直接进歌词视图
    LaunchedEffect(lyricsRequest) {
        if (!lyricsRequest) return@LaunchedEffect
        lyricsMode = true
        onLyricsRequestHandled()
    }
    var burst by remember { mutableIntStateOf(0) }
    // 预测性返回：手势过程中播放页缩小、下移、圆角变大，松手才真正收起
    var backProgress by remember { mutableFloatStateOf(0f) }
    // 桌面姿态、双横（电视的姿态总是 Normal）；书本姿态、双竖只在平板宽度上分页，竖着握的大折叠也走平板布局
    val tabletop = window.posture == Posture.Tabletop
    val book = window.posture == Posture.Book && window.widthDp >= 600
    val wideLayout = book || (window.widthDp >= 600 && window.widthDp > window.heightDp)
    // 暂停时也照样计时：控制栏几秒后淡出，按确认键或点按唤醒。桌面姿态下半屏是平放着用手点的那一面，不进入空闲
    var animationOpen by rememberSaveable { mutableStateOf(false) }
    // 电视控制条的速度按钮打开同一个播放速度对话框；状态提在这里，数字键快捷操作也能打开它
    var speedOpen by remember { mutableStateOf(false) }
    // 歌曲评论：更多菜单和遥控器长按左键共用，切歌后自动关掉上一首的面板
    var commentsOpen by remember(song.key) { mutableStateOf(false) }
    // 「加到歌单」面板：打开那一刻的这首。面板开着时切了歌，勾的还是打开时那首，不会悄悄改到下一首上
    var playlistSong by remember { mutableStateOf<Song?>(null) }
    // 歌词分享：全屏歌词长按任意一句进选句层，再进分享页；会话是长按那一刻的快照。电视不做分享
    val shareAllowed = !window.isTv
    var share by remember { mutableStateOf<ShareSession?>(null) }
    val pickProbe = remember { LyricPickProbe() }
    // 电视上开着歌词动画面板：直接进环境模式（舞台铺满，草稿画在上面）；其他设备开着面板时不进空闲
    val overlayOpen = sheetOpen || playlistSong != null || state.sourcePickerTrack != null || animationOpen || commentsOpen
    val idle = rememberIdleState(
        holdAwake = overlayOpen || tabletop,
        forceIdle = animationOpen && window.isTv,
    )
    // 电视环境模式（全屏歌词页）里快退快进的浮层提示：按左右方向键时显示，1.2 秒淡出
    val seekHint = remember { SeekHint() }
    PredictiveBackHandler { events ->
        // 电视上控制栏亮着时，返回键先收起控制栏；已经在环境模式下才退出播放页，和常见视频播放器一致
        val hideControls = window.isTv && !lyricsMode && idle.canAutoHide &&
            !idle.idle && state.sourcePickerTrack == null
        // 桌面姿态上半屏本来就放歌词时，歌词视图和平常一个样子，返回键直接收起播放页
        val lyricsView = lyricsMode && !(tabletop && state.tabletopTop == TabletopTop.Lyrics)
        try {
            events.collect { if (!lyricsView && !hideControls) backProgress = backGestureProgress(it.progress) }
            when {
                hideControls -> idle.sleep()
                lyricsView -> lyricsMode = false
                else -> onClose()
            }
        } catch (_: CancellationException) {
        } finally {
            backProgress = 0f
        }
    }
    val pulse = rememberBackdropPulse()
    val favoriteKeys = remember(favorites) { favorites.mapTo(HashSet()) { it.key } }
    val favorite = remember(favoriteKeys, song.key, state.current, state.currentTrack) {
        isFavoriteForCurrentPlayback(song, state.current, state.currentTrack?.primarySource?.song, favoriteKeys)
    }
    // 这首（含同一首的其他平台版本）已经在任一自建歌单里：「加到歌单」按钮换成打勾的图标、填上底色
    val inPlaylists by remember(song.key) { actions.playlistsContaining(song) }.collectAsState(initial = emptySet())
    val addedToPlaylist = inPlaylists.isNotEmpty()
    val onAddToPlaylist: () -> Unit = { playlistSong = song }
    // 切歌后新歌词取回来之前 state.lyrics 还是上一首的（解析失败跳过、取词慢时会一直挂着）：没对上这首就按“还在取”处理
    val lyricsReady = state.lyricsKey == song.key
    // 解析放在后台；状态不随原文重建，换歌词文字设置时先保留上一份结果，等新原文解析完成再替换。
    val lyricsState = rememberParsedLyrics(if (lyricsReady) state.lyrics else "", state.lyricText)
    // 这首歌记下的歌词延迟：换歌时先清空再读，避免拿上一首的偏移显示这一首
    val lyricOffsetState = remember(song.key) { mutableStateOf<Long?>(null) }
    LaunchedEffect(song.key) {
        lyricOffsetState.value = if (song.key.isBlank()) 0L else actions.lyricMemory(song.key)?.offsetMs ?: 0L
    }
    val lyricOffsetMs = lyricOffsetState.value ?: 0L
    // 延迟只作用在播放页显示的时间轴上，不改原文，也不写回歌词；逐字时间一起移，唱得对得上
    val stageLyrics = remember(lyricsState.lyrics, lyricOffsetMs) { lyricsState.lyrics.offsetBy(lyricOffsetMs) }
    // 经典列表、两行预览只认 translation：按“歌词下面那一行”换成罗马音或两行都要；动画舞台自己按设置取
    val lyrics = remember(stageLyrics, state.lyricStage.subline) { stageLyrics.withSubline(state.lyricStage.subline) }
    val lyricsLoading = lyricsState.loading || !lyricsReady
    // 歌词延迟调整面板：从更多菜单、电视控制条打开，只改当前这首歌
    var lyricOffsetOpen by remember(song.key) { mutableStateOf(false) }
    val offsetScope = rememberCoroutineScope()
    val adjustLyricOffset: (Long) -> Unit = { delta ->
        val key = song.key
        if (key.isNotBlank()) {
            val current = lyricOffsetState.value
            if (current == null) {
                // 记忆还没读回来：先读再改，别把已有的偏移当成 0 覆盖掉
                offsetScope.launch {
                    val stored = actions.lyricMemory(key)?.offsetMs ?: 0L
                    val next = (stored + delta).coerceIn(-LYRIC_OFFSET_LIMIT_MS, LYRIC_OFFSET_LIMIT_MS)
                    if (song.key == key) lyricOffsetState.value = next
                    actions.rememberLyric(key) { it.copy(offsetMs = next) }
                }
            } else {
                val next = (current + delta).coerceIn(-LYRIC_OFFSET_LIMIT_MS, LYRIC_OFFSET_LIMIT_MS)
                lyricOffsetState.value = next
                actions.rememberLyric(key) { it.copy(offsetMs = next) }
            }
        }
    }
    val director = rememberLyricDirector(song, state.lyricStage, stageLyrics, lyricsLoading, position, state.playing, actions)
    // 正在显示的模式（舞台不预览草稿时就画它）
    val shownMode = director.mode(state.lyricStage)
    // 动画面板的草稿：面板开着时才有，每次打开重新建
    val animationDraft = rememberAnimationDraft(animationOpen, state.lyricStage)
    // 桌面姿态上半屏此刻放什么：设置里选的，或者工具栏、更多菜单临时换成的歌词
    val tabletopShown = if (lyricsMode) TabletopTop.Lyrics else state.tabletopTop
    // 全屏看歌词、桌面姿态上半屏是歌词时常亮：屏幕超时不会在唱到一半时把画面熄掉，电视仍由设置里的开关决定
    RequestKeepScreenOn(!window.isTv && (lyricsMode || (tabletop && tabletopShown == TabletopTop.Lyrics)))
    // 舞台露在面板旁边：电视（开面板就进环境模式）、宽屏专注歌词（含书本姿态）、桌面姿态上半屏放歌词
    val stageBeside = window.isTv || (wideLayout && !tabletop && lyricsMode) || (tabletop && tabletopShown == TabletopTop.Lyrics)
    val pinnedId = state.lyricStage.pins[song.key]?.takeIf(state.lyricStage::isKnown)
    val memory = director.memory
    val rememberedMode = memory?.mode?.takeIf { it.isNotEmpty() }
    val knownBpm = memory?.bpm?.takeIf { it > 0f } ?: (director.decision as? SongDecision.Tempo)?.bpm
    // 舞台在旁边时草稿直接画在舞台上；点了保存、这首还没换上之前继续画预览的那个，不闪回旧模式
    val previewing = animationDraft != null && stageBeside &&
        (animationDraft.saving || isDirty(state.lyricStage, animationDraft.draft))
    val stagePrefs = if (previewing) state.lyricStage.withDraft(animationDraft!!.draft) else state.lyricStage
    val previewMode = if (previewing) {
        val draft = animationDraft!!
        stagePrefs.modeOf(previewId(draft.draft, state.lyricStage, pinnedId, rememberedMode, director.shown, knownBpm, draft.editTarget))
    } else {
        null
    }
    val stageMode = previewMode ?: shownMode
    val stageTag = when {
        previewing -> StageTag("预览：${stageMode.label} · 还没保存", preview = true)
        animationDraft != null && stageBeside -> StageTag("正在用：${shownMode.label}", preview = false)
        else -> null
    }
    // 面板（平板 400dp、电视 360dp）从右边盖住舞台的宽度，文字区让开；书本姿态面板在左页，不盖舞台
    val coverEnd = when {
        animationDraft == null || !stageBeside || book -> 0.dp
        window.isTv -> 400.dp
        window.widthDp < 900 -> 440.dp
        else -> 460.dp
    }
    val modeFade: FiniteAnimationSpec<Float>? = if (director.appliedSwitch) tween(APPLY_FADE_MS) else null
    // 旋转、折叠会换排法，绑定不跟着重建：打开面板时读这一刻的排法
    val focusFirst by rememberUpdatedState(wideLayout && !tabletop)
    val stage = remember(stageMode, stagePrefs, stageLyrics, stageTag, coverEnd, modeFade) {
        StageBinding(stageMode, stagePrefs, stageLyrics, stageTag, coverEnd, modeFade) {
            // 宽屏默认布局没有舞台：先进专注歌词，舞台在面板旁边才能预览
            if (focusFirst) lyricsMode = true
            animationOpen = true
        }
    }
    // 自己画背景的动画（动感波光）铺满歌词页时，底下的流光背景停掉；等歌词页淡入完再停，免得过渡中闪一下纯色。
    // 桌面姿态的舞台只占上半屏，下半屏的控件还要流光背景
    val stageCoversBackdrop = lyricsMode && !stageMode.hostBackground && !window.isTv && !tabletop
    // 舞台画着 Latent（Folia 七个模组的宿主背景）、又铺满整页时（手机歌词页、平板专注、电视环境模式），经典流光也停掉：
    // Latent 不透明，盖在上面看不见。舞台退回经典（没有同步歌词、文字区太矮）时它不报，流光照旧
    val latentReport = remember { StageLatentReport() }
    var backdropOff by remember { mutableStateOf(false) }
    LaunchedEffect(stageCoversBackdrop, lyricsMode, tabletop, window.isTv) {
        snapshotFlow { stageCoversBackdrop || (latentReport.shown && !tabletop && if (window.isTv) idle.idle else lyricsMode) }
            .collectLatest { covered ->
                if (covered) {
                    delay(BACKDROP_OFF_DELAY_MS)
                    backdropOff = true
                } else {
                    backdropOff = false
                }
            }
    }
    // 进度每 100ms 变一次；派生状态只记录依赖，不在这里读取，当前行由歌词 leaf 消费
    val active = remember(lyrics, position) {
        derivedStateOf {
            if (lyrics.synced) LyricsParser.activeLineIndex(lyrics.lines, position.value) else -1
        }
    }

    val haptics = LocalHapticFeedback.current
    val seedColor = LocalSeedColor.current
    SideEffect {
        // 只在全屏歌词页（桌面姿态是上半屏放歌词时）、有歌词且不在加载时能长按选句；平板非专注时右栏那列歌词不是入口
        pickProbe.enabled = shareAllowed && share == null && !lyricsLoading && lyrics.raw.isNotBlank() &&
            (if (tabletop) tabletopShown == TabletopTop.Lyrics else lyricsMode)
        pickProbe.onRequest = { hit ->
            val lines = pickLines(lyrics.displayLines())
            if (lines.isNotEmpty()) {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                share = ShareSession(
                    song = song,
                    link = shareLink(song, state.currentTrack),
                    lines = lines,
                    synced = lyrics.synced,
                    seed = seedColor,
                    initial = initialPick(lines, hit, active.value),
                )
                // 专注栏、标题、底部按钮在压暗层下面淡出
                idle.sleep()
            }
        }
    }

    // 播放页退出（含退场动画）时清掉上报的底部控件高度，更新胶囊不再为已经不存在的控件让位
    val bottomChrome = LocalPlayerBottomChrome.current
    DisposableEffect(bottomChrome) {
        onDispose { bottomChrome.clearAll() }
    }

    // 换源结果在音源 chip 下方停留 8 秒
    LaunchedEffect(state.playbackNotice) {
        if (state.playbackNotice.isNotBlank() && state.deepLink.isBlank()) {
            delay(8_000)
            actions.clearNotice()
        }
    }

    val source = state.currentSource
    val sourceProvider = source?.actualProviderName
    val sourceDetail = state.playbackQualityLabel
    val playbackMode = modeLabel(state.aggregation.playbackMode)
    val onSkip: (Int) -> Unit = { direction -> actions.transport(if (direction > 0) "next" else "previous") }
    // 电视全屏歌词页的快退快进：直播没有进度可拖，按了也不提示
    val onSeekBy: (Long) -> Unit = { delta ->
        if (!song.isLive) {
            seekHint.show(delta)
            actions.seek(seekStepTarget(position.value, delta, state.duration))
        }
    }
    val onOpenSource: () -> Unit = {
        state.currentTrack?.let { track -> actions.openSource(track, state.canonicalQueue.ifEmpty { listOf(track) }) }
    }
    val qualityEntry = if (state.canSwitchQuality) {
        PlayerQualityEntry { actions.openQuality() }
    } else null
    val commentsEntry = if (!song.isLive && actions.supportsComments(song)) {
        PlayerCommentsEntry { commentsOpen = true }
    } else null
    val lyricOffsetEntry = PlayerLyricOffsetEntry(lyricOffsetMs, adjustLyricOffset) { lyricOffsetOpen = true }
    val speedEntry = remember(state.playbackSpeed) {
        PlayerSpeedEntry(state.playbackSpeed) { actions.setPlaybackSpeed(it) }
    }
    val digitShortcuts = window.isTv && state.tvPlayerDigitShortcuts
    // 控制条按钮（设置里排的顺序，从左到右）是数字键 1、2… 的同一份顺序，隐藏的按钮不占号
    val tvDockItems = if (window.isTv) {
        val vocal by com.github.mytv.music.playback.karaoke.Karaoke.state.collectAsState()
        // 收起播放页，打开第一位歌手的歌手页（专辑在歌手页里点得到）
        val artist = if (song.isLive) "" else splitArtistNames(song.artist).firstOrNull().orEmpty()
        buildList {
            add(TvDockItem(
                Icons.Filled.Bedtime,
                if (sleep.active) "定时 ${sleepLabel(sleep)}" else "定时关闭",
                onOpenTimer,
                sleep.active,
                action = TvDockAction.Timer,
            ))
            add(TvDockItem(
                Icons.Filled.Speed,
                "播放速度 ${PlaybackSpeed.label(speedEntry.speed)}",
                { speedOpen = true },
                speedEntry.speed != PlaybackSpeed.DEFAULT,
                state = "当前 ${PlaybackSpeed.label(speedEntry.speed)}",
                action = TvDockAction.Speed,
            ))
            add(TvDockItem(
                if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                "收藏",
                { actions.favorite(song) },
                favorite,
                state = if (favorite) "已收藏" else "未收藏",
                action = TvDockAction.Favorite,
            ))
            // 确认键打开右侧的加到歌单面板，返回键关掉后焦点回到这里
            add(TvDockItem(
                if (addedToPlaylist) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd,
                "加到歌单",
                onAddToPlaylist,
                addedToPlaylist,
                state = if (addedToPlaylist) "已在歌单里" else "不在歌单里",
                focus = TvDockFocus.AddToPlaylist,
                action = TvDockAction.AddToPlaylist,
            ))
            add(TvDockItem(Icons.AutoMirrored.Filled.QueueMusic, "播放队列", onOpenQueue, action = TvDockAction.Queue))
            add(TvDockItem(Icons.Filled.GridView, "海报墙", actions::openPosterWall, action = TvDockAction.PosterWall))
            add(TvDockItem(Icons.Filled.SwapHoriz, "换音源", onOpenSource, action = TvDockAction.Source))
            add(TvDockItem(
                Icons.Filled.Mic,
                if (vocal.enabled) "伴唱：人声 ${vocal.vocalPercent}%" else "伴唱",
                com.github.mytv.music.ui.karaoke.KaraokeUi::openSheet,
                vocal.enabled,
                state = if (vocal.enabled) "已开启" else "未开启",
                action = TvDockAction.Karaoke,
            ))
            qualityEntry?.let {
                add(TvDockItem(Icons.Filled.HighQuality, "当前歌曲音质", it.open, action = TvDockAction.Quality))
            }
            add(TvDockItem(Icons.Filled.Timer, "歌词延迟", lyricOffsetEntry.open, action = TvDockAction.LyricOffset))
            if (artist.isNotBlank()) {
                add(TvDockItem(
                    Icons.Filled.Person,
                    "歌手：$artist",
                    { actions.openArtistByName(artist, song) },
                    action = TvDockAction.Artist,
                ))
            }
            add(TvDockItem(
                Icons.Filled.AutoAwesome,
                "歌词动画",
                stage.onOpenSheet,
                focus = TvDockFocus.Animation,
                action = TvDockAction.Animation,
            ))
            if (harnessState.connected && !idle.idle) {
                add(TvDockItem(
                    Icons.Filled.SmartToy,
                    "myHarness",
                    { com.github.mytv.music.harness.HarnessUi.open?.invoke(com.github.mytv.music.harness.HarnessSceneRequest(source = "player")) },
                    action = TvDockAction.Harness,
                ))
            }
        }.filter { state.tvDock.isVisible(it.action) }
            // 设置里排的顺序：控制条从左到右、数字快捷键编号都按它
            .sortedBy { state.tvDock.rank(it.action) }
    } else {
        emptyList()
    }
    val onPlayerShortcut: (Int) -> Unit = { index ->
        if (!overlayOpen && share == null) tvDockItems.getOrNull(index)?.onClick?.invoke()
    }
    val onFavoriteBurst: () -> Unit = {
        if (!favorite) actions.favorite(song)
        burst++
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                // Android 10 及以下先把播放页和子图层合成，再做整页透明度动画；高版本不常驻全屏离屏纹理
                compositingStrategy = if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
                    CompositingStrategy.Offscreen
                } else {
                    CompositingStrategy.Auto
                }
                val scale = 1f - 0.08f * backProgress
                scaleX = scale
                scaleY = scale
                translationY = backProgress * 48.dp.toPx()
                shape = RoundedCornerShape(32.dp * backProgress)
                clip = backProgress > 0f
            }
            .background(MaterialTheme.colorScheme.surface)
            // 电视上焦点不能跑到播放页下面的页面里；盖着 K 歌整页时让它走
            .then(if (window.isTv) Modifier.focusProperties { onExit = { if (!covered) cancelFocusChange() } }.focusGroup() else Modifier)
            .wakeOnInput(
                idle,
                consumeKeyWhenIdle = window.isTv,
                onSkip = onSkip,
                onSeekBy = onSeekBy,
                onShortcut = onPlayerShortcut.takeIf { digitShortcuts },
                onAnyKey = { com.github.mytv.music.playback.CrossfadeStatus.dismissActive() },
                // 选句层、分享页开着时下面的控件留在淡出状态，点按不唤醒
                suspended = { share != null },
            ),
    ) {
        val wideBackdrop = !tabletop && (window.isTv || wideLayout)
        // 手机歌词页、平板专注歌词整体压暗一些；电视底部额外加深，给控制条和细进度留对比度。
        // 桌面姿态上下排：上半屏是歌词或时钟时按手机歌词页压暗，是封面时按手机播放页
        val scrim = when {
            window.isTv -> BackdropScrim.Tv
            tabletop -> if (tabletopShown == TabletopTop.Cover) BackdropScrim.Phone else BackdropScrim.PhoneLyrics
            wideBackdrop -> if (lyricsMode) BackdropScrim.WideFocus else BackdropScrim.Wide
            lyricsMode -> BackdropScrim.PhoneLyrics
            else -> BackdropScrim.Phone
        }
        LyricsBackdrop(
            cover = song.cover,
            playing = state.playing,
            mode = if (backdropOff) LyricsBackgroundMode.Off else state.lyricsBackground,
            intensity = state.rhythmIntensity,
            wide = wideBackdrop,
            pulse = pulse,
            rhythmOffsetMs = state.rhythmOffsetMs,
            scrim = scrim,
        )
        // 自己画背景、又想用流光当背景的模式（AMLL 选“流光”）：宿主的流光停掉以后由模式按同样的参数再画一份
        val stagePulse = rememberBackdropPulse()
        val stageBackdrop = remember(
            stageCoversBackdrop, song.cover, state.playing, state.lyricsBackground, state.rhythmIntensity, wideBackdrop, state.rhythmOffsetMs, scrim,
        ) {
            StageBackdrop(hostVisible = !stageCoversBackdrop, scrim = scrim) { m ->
                LyricsBackdrop(
                    cover = song.cover,
                    playing = state.playing,
                    mode = state.lyricsBackground,
                    intensity = state.rhythmIntensity,
                    wide = wideBackdrop,
                    pulse = stagePulse,
                    modifier = m,
                    rhythmOffsetMs = state.rhythmOffsetMs,
                    scrim = scrim,
                )
            }
        }
        val shareFade = if (LocalAppearance.current.reduceMotion || rememberSystemAnimationsOff()) {
            snap()
        } else {
            MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        }
        // 选句层只有 0.6 的压暗，舞台、标题、按钮再一起淡到 0.2（稿子 .js-stage.picking .stl），不和列表叠字；背景不动。
        // 盖着的这层读屏也不该再读到
        val stageAlpha = animateFloatAsState(if (share != null) 0.2f else 1f, shareFade, label = "shareStageAlpha")
        val stageCover = if (share != null) Modifier.clearAndSetSemantics {} else Modifier
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = stageAlpha.value }.then(stageCover)) {
            CompositionLocalProvider(
                LocalPlayerQuality provides qualityEntry,
                LocalPlayerComments provides commentsEntry,
                LocalPlayerLyricOffset provides lyricOffsetEntry,
                LocalPlayerSpeed provides speedEntry,
                LocalFloatingLyricsLocked provides state.floatingLyricsLocked,
                LocalLyricPickProbe provides pickProbe.takeIf { shareAllowed },
                LocalStageBackdrop provides stageBackdrop,
                LocalStageLatent provides latentReport,
            ) {
            when {
                window.isTv -> TvPlayer(
                    song = song,
                    playing = state.playing,
                    duration = state.duration,
                    position = position,
                    favorite = favorite,
                    sleep = sleep,
                    lyrics = lyrics,
                    lyricsLoading = lyricsLoading,
                    active = active,
                    stage = stage,
                    sourceProvider = sourceProvider,
                    sourceDetail = sourceDetail,
                    playbackMode = playbackMode,
                    notice = state.playbackNotice,
                    actions = actions,
                    idle = idle,
                    pulse = pulse,
                    coverShape = state.coverShape,
                    transitionAnimation = state.crossfadeAnimation,
                    ambientClock = state.tvAmbientClock,
                    progressStyle = state.tvProgressStyle,
                    nowPlaying = state.tvNowPlaying,
                    seekHint = seekHint,
                    dockItems = tvDockItems,
                    dockTransport = state.tvDock.transport,
                    playlistSheetOpen = playlistSong != null,
                    overlayOpen = overlayOpen,
                    animationSheetOpen = animationOpen,
                    onOpenSource = onOpenSource,
                )
                tabletop -> TabletopPlayer(
                    song = song,
                    playing = state.playing,
                    duration = state.duration,
                    position = position,
                    favorite = favorite,
                    sleep = sleep,
                    lyrics = lyrics,
                    lyricsLoading = lyricsLoading,
                    active = active,
                    stage = stage,
                    sourceProvider = sourceProvider,
                    sourceDetail = sourceDetail,
                    playbackMode = playbackMode,
                    notice = state.playbackNotice,
                    deepLink = state.deepLink,
                    actions = actions,
                    floatingLyrics = state.floatingLyricsEnabled,
                    top = state.tabletopTop,
                    lyricsMode = lyricsMode,
                    onLyricsMode = { lyricsMode = it },
                    onClose = onClose,
                    onOpenQueue = onOpenQueue,
                    onOpenTimer = onOpenTimer,
                    onFavoriteBurst = onFavoriteBurst,
                    onOpenSource = onOpenSource,
                    onSkip = onSkip,
                    pulse = pulse,
                    coverShape = state.coverShape,
                    transitionAnimation = state.crossfadeAnimation,
                    addedToPlaylist = addedToPlaylist,
                    onAddToPlaylist = onAddToPlaylist,
                )
                wideLayout -> WidePlayer(
                    song = song,
                    playing = state.playing,
                    duration = state.duration,
                    position = position,
                    favorite = favorite,
                    sleep = sleep,
                    lyrics = lyrics,
                    lyricsLoading = lyricsLoading,
                    active = active,
                    stage = stage,
                    sourceProvider = sourceProvider,
                    sourceDetail = sourceDetail,
                    playbackMode = playbackMode,
                    notice = state.playbackNotice,
                    deepLink = state.deepLink,
                    actions = actions,
                    floatingLyrics = state.floatingLyricsEnabled,
                    idle = idle,
                    lyricsMode = lyricsMode,
                    onLyricsMode = { lyricsMode = it },
                    onClose = onClose,
                    onFavoriteBurst = onFavoriteBurst,
                    onOpenSource = onOpenSource,
                    onOpenQueue = onOpenQueue,
                    onOpenTimer = onOpenTimer,
                    onSkip = onSkip,
                    pulse = pulse,
                    coverShape = state.coverShape,
                    transitionAnimation = state.crossfadeAnimation,
                    addedToPlaylist = addedToPlaylist,
                    onAddToPlaylist = onAddToPlaylist,
                )
                else -> PhonePlayer(
                    song = song,
                    playing = state.playing,
                    duration = state.duration,
                    position = position,
                    favorite = favorite,
                    sleep = sleep,
                    lyrics = lyrics,
                    lyricsLoading = lyricsLoading,
                    active = active,
                    stage = stage,
                    sourceProvider = sourceProvider,
                    sourceDetail = sourceDetail,
                    playbackMode = playbackMode,
                    notice = state.playbackNotice,
                    deepLink = state.deepLink,
                    actions = actions,
                    floatingLyrics = state.floatingLyricsEnabled,
                    idle = idle,
                    lyricsMode = lyricsMode,
                    onLyricsMode = { lyricsMode = it },
                    onClose = onClose,
                    onOpenQueue = onOpenQueue,
                    onOpenTimer = onOpenTimer,
                    onFavoriteBurst = onFavoriteBurst,
                    onOpenSource = onOpenSource,
                    onSkip = onSkip,
                    pulse = pulse,
                    coverShape = state.coverShape,
                    transitionAnimation = state.crossfadeAnimation,
                    addedToPlaylist = addedToPlaylist,
                    onAddToPlaylist = onAddToPlaylist,
                )
            }
        } }
        HeartBurst(burst, heartBurstPlacement(window.fold, book, tabletop))
        // 记住最后一个会话，淡出时还画它
        val lastShare = remember { arrayOfNulls<ShareSession>(1) }
        share?.let { lastShare[0] = it }
        AnimatedVisibility(share != null, Modifier.fillMaxSize(), enter = fadeIn(shareFade), exit = fadeOut(shareFade)) {
            lastShare[0]?.let { session ->
                ShareOverlay(session, state, actions, active, currentKey = song.key) {
                    share = null
                    idle.poke()
                }
            }
        }
        if (animationDraft != null) {
            AnimationSheet(
                saved = state.lyricStage,
                draft = animationDraft,
                song = song,
                // 没有 key 的歌（个别电台）没法单独固定，不显示“这首歌”一行
                songRow = if (song.key.isBlank()) null else SongRowState(
                    shownId = shownMode.id,
                    decision = director.decision,
                    pinnedId = pinnedId,
                    remembered = rememberedMode,
                    bpm = knownBpm,
                    waitingFor = director.wanted?.takeIf { it != shownMode.id },
                    onPin = { id -> director.pin(song, id, actions) },
                ),
                stageBeside = stageBeside,
                actions = actions,
                onApplied = { hint -> director.applyNow(song.key, hint) },
                onDismiss = { animationOpen = false },
            )
        }
        if (commentsOpen) {
            CommentsSheet(song, actions, onDismiss = { commentsOpen = false })
        }
        playlistSong?.let { target ->
            AddToPlaylistSheet(
                song = target,
                providers = state.providers,
                actions = actions,
                // 默认停在当前音源的分组：普通换源跟随实际取流源，lx 取流时回到歌曲原本所属平台
                defaultGroup = defaultPlaylistGroup(
                    song = target,
                    currentSong = state.current,
                    currentSourceId = state.currentSource?.providerId,
                    primarySong = state.currentTrack?.sources?.firstOrNull()?.song,
                ),
                onDismiss = { playlistSong = null },
            )
        }
        if (state.rhythmDebug && rhythmDebugAvailable()) {
            RhythmDebugOverlay(pulse, state.rhythmOffsetMs, Modifier.align(Alignment.TopStart).statusBarsPadding().padding(8.dp))
        }
    }
    if (lyricOffsetOpen) {
        LyricOffsetDialog(lyricOffsetMs, adjustLyricOffset) { lyricOffsetOpen = false }
    }
    if (speedOpen) {
        PlaybackSpeedDialog(speedEntry, onDismiss = { speedOpen = false })
    }
}

/** 歌词延迟调整的入口：更多菜单和电视控制条都从这里打开同一个面板。 */
internal class PlayerLyricOffsetEntry(val offsetMs: Long, val adjust: (Long) -> Unit, val open: () -> Unit)

internal val LocalPlayerLyricOffset = androidx.compose.runtime.compositionLocalOf<PlayerLyricOffsetEntry?> { null }

/**
 * 当前这首歌的歌词延迟：正值让歌词晚出现、负值提前，每按一下走 0.1 / 0.5 / 1 秒，写进这首歌的记忆里。
 * 只改播放页显示的时间轴，不换歌、不改原文。
 */
@Composable
private fun LyricOffsetDialog(offsetMs: Long, adjust: (Long) -> Unit, onDismiss: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("歌词延迟") },
        text = {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = formatLyricOffset(offsetMs),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "正值让歌词晚一点，负值让歌词早一点。只对这首歌生效。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
                OffsetButtons(listOf(-1000L, -500L, -100L), adjust)
                OffsetButtons(listOf(100L, 500L, 1000L), adjust)
                TextButton(onClick = { adjust(-offsetMs) }, modifier = Modifier.tvFocusRing(CircleShape), enabled = offsetMs != 0L) { Text("重置") }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text("完成") } },
    )
}

@Composable
private fun OffsetButtons(deltas: List<Long>, adjust: (Long) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (delta in deltas) {
            OutlinedButton(
                onClick = { adjust(delta) },
                modifier = Modifier.tvFocusRing(CircleShape),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(formatLyricDelta(delta))
            }
        }
    }
}

private fun formatLyricOffset(offsetMs: Long): String {
    val sign = if (offsetMs > 0L) "+" else if (offsetMs < 0L) "−" else ""
    return "$sign${String.format(Locale.ROOT, "%.1f", kotlin.math.abs(offsetMs) / 1000.0)} s"
}

private fun formatLyricDelta(deltaMs: Long): String {
    val sign = if (deltaMs > 0L) "+" else "−"
    return "$sign${String.format(Locale.ROOT, "%.1f", kotlin.math.abs(deltaMs) / 1000.0)}s"
}

/** 偏移最多调到 ±30 秒，再大基本不是时间轴对不上，而是歌词本来就不对。 */
private const val LYRIC_OFFSET_LIMIT_MS = 30_000L

/**
 * [rememberParsedLyrics] 返回的状态持有器：已解析歌词和当前原文是否仍在解析。
 * [loading] 在原文尚未解析完时立即为 true（包括解析任务刚切换的那一帧），不会闪过
 * “没有歌词”或把未同步原文里的时间戳当歌词显示。
 */
internal class ParsedLyricsState(val lyrics: ParsedLyrics, val loading: Boolean)

/**
 * 切歌时保留上一份解析结果，取消旧任务后只发布当前原文的结果。解析走 [LyricPipeline]（拆单行双语、简转繁、补罗马音），
 * 改了这几项开关原文不变，不算加载中，结果出来直接替换。
 */
@Composable
internal fun rememberParsedLyrics(raw: String, text: LyricTextPrefs = LyricTextPrefs()): ParsedLyricsState {
    val lyrics by androidx.compose.runtime.produceState(ParsedLyrics(emptyList(), "", false), raw, text) {
        val parsed = withContext(Dispatchers.Default) { LyricPipeline.prepare(raw, text) }
        ensureActive()
        value = parsed
    }
    // 纯派生值在本帧就反映新请求，不在组合中修改普通对象或快照状态。
    return ParsedLyricsState(lyrics, loading = raw.isNotBlank() && lyrics.raw != raw)
}

// ---------- 共用片段 ----------

/** 自己画背景的动画铺满歌词页后，等这么久（歌词页淡入完）再停流光背景。 */
private const val BACKDROP_OFF_DELAY_MS = 700L

/** “保存并应用”换模式时的淡入淡出。 */
private const val APPLY_FADE_MS = 400

/**
 * 空闲时控件淡出的透明度，只在图层里读。空闲状态在效果协程里收集：返回值的函数不是独立的重组作用域，
 * 在这里直接读 idle 会让调用它的整个播放页跟着空闲状态重组。
 */
@Composable
internal fun rememberIdleAlpha(idle: IdleState, spec: AnimationSpec<Float> = spring()): State<Float> {
    val alpha = remember { Animatable(1f) }
    // 减少动画时控件显隐直接到位，不再起弹簧
    val reduceMotion = LocalAppearance.current.reduceMotion || rememberSystemAnimationsOff()
    val currentSpec by rememberUpdatedState(if (reduceMotion) snap() else spec)
    LaunchedEffect(idle, alpha) {
        snapshotFlow { idle.idle }.collectLatest { alpha.animateTo(if (it) 0f else 1f, currentSpec) }
    }
    return alpha.asState()
}

internal data class PlayerQualityEntry(val open: () -> Unit)

/** 同一播放页里的胶囊、更多菜单和电视控制条共用一个当前曲音质入口。 */
internal val LocalPlayerQuality = androidx.compose.runtime.staticCompositionLocalOf<PlayerQualityEntry?> { null }

internal class PlayerSpeedEntry(val speed: Float, val onSelect: (Float) -> Unit)

/** 更多菜单和电视控制条共用的播放速度入口；不在播放页里时为 null。 */
internal val LocalPlayerSpeed = androidx.compose.runtime.staticCompositionLocalOf<PlayerSpeedEntry?> { null }

internal data class PlayerCommentsEntry(val open: () -> Unit)

/** 更多菜单与遥控器长按左键共用同一个评论面板。 */
internal val LocalPlayerComments = androidx.compose.runtime.staticCompositionLocalOf<PlayerCommentsEntry?> { null }

internal val LocalFloatingLyricsLocked = androidx.compose.runtime.staticCompositionLocalOf { false }

/**
 * 播放速度：几档常用值横排，选中立即生效（对话框不关，方便边听边换），点「完成」收起。
 * 设置页里同一组档位；这里改的和设置页是同一个持久化值。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackSpeedDialog(entry: PlayerSpeedEntry, onDismiss: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("播放速度") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlaybackSpeed.OPTIONS.forEach { speed ->
                        MusicChip(
                            PlaybackSpeed.label(speed),
                            entry.speed == speed,
                            description = "播放速度 ${PlaybackSpeed.label(speed)}",
                        ) { entry.onSelect(speed) }
                    }
                }
                Text(
                    "所有歌曲都按这个速度播放，声音不变调；切歌后保持。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text("完成") } },
    )
}

@Composable
internal fun MoreMenu(
    song: Song,
    deepLink: String,
    actions: MusicActions,
    floatingLyrics: Boolean,
    floatingLyricsLocked: Boolean,
    onOpenSource: () -> Unit,
    onLyricsMode: (Boolean) -> Unit,
    onAddToPlaylist: () -> Unit,
    showHarness: Boolean = true,
) {
    val context = LocalContext.current
    val harnessRuntime = rememberHarnessRuntime()
    val harnessState by harnessRuntime.state.collectAsState()
    val quality = LocalPlayerQuality.current
    val comments = LocalPlayerComments.current
    val lyricOffset = LocalPlayerLyricOffset.current
    val speedEntry = LocalPlayerSpeed.current
    // 开桌面歌词要先有悬浮窗权限：没有就跳系统授权页，回来再开
    val overlayPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (FloatingLyricsService.hasPermission(context)) actions.setFloatingLyricsEnabled(true)
    }
    var open by remember { mutableStateOf(false) }
    val triggerFocus = remember { FocusRequester() }
    var commentsOpen by remember(song.key) { mutableStateOf(false) }
    var speedOpen by remember { mutableStateOf(false) }
    if (commentsOpen) CommentsSheet(song, actions, onDismiss = { commentsOpen = false })
    if (speedOpen && speedEntry != null) PlaybackSpeedDialog(speedEntry, onDismiss = { speedOpen = false })
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.focusRequester(triggerFocus).tvFocusRing(CircleShape)) { Icon(Icons.Filled.MoreVert, "更多", tint = MaterialTheme.colorScheme.onSurface) }
        val itemModifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp))
        AppDropdownMenu(open, onDismissRequest = { open = false }, restoreFocus = triggerFocus, shape = RoundedCornerShape(20.dp)) {
            DropdownMenuItem(text = { Text("全屏歌词") }, leadingIcon = { Icon(Icons.Filled.Lyrics, null) }, onClick = { open = false; onLyricsMode(true) }, modifier = itemModifier)
            if (showHarness && harnessState.connected) {
                DropdownMenuItem(
                    text = { Text("myHarness") },
                    leadingIcon = { Icon(Icons.Filled.SmartToy, null) },
                    onClick = {
                        open = false
                        com.github.mytv.music.harness.HarnessUi.open?.invoke(com.github.mytv.music.harness.HarnessSceneRequest(source = "player"))
                    },
                    modifier = itemModifier,
                )
            }
            if (speedEntry != null) {
                DropdownMenuItem(
                    text = { Text("播放速度") },
                    leadingIcon = { Icon(Icons.Filled.Speed, null) },
                    trailingIcon = {
                        Text(
                            PlaybackSpeed.label(speedEntry.speed),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (speedEntry.speed == PlaybackSpeed.DEFAULT) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    },
                    onClick = { open = false; speedOpen = true },
                    modifier = itemModifier,
                )
            }
            if (lyricOffset != null) {
                DropdownMenuItem(
                    text = { Text("歌词延迟") },
                    leadingIcon = { Icon(Icons.Filled.Timer, null) },
                    onClick = { open = false; lyricOffset.open() },
                    modifier = itemModifier,
                )
            }
            if (!context.isTelevision()) {
                DropdownMenuItem(
                    text = { Text(if (floatingLyricsLocked) "解锁桌面歌词" else if (floatingLyrics) "关闭桌面歌词" else "开启桌面歌词") },
                    leadingIcon = { Icon(Icons.Filled.Lyrics, null) },
                    onClick = {
                        open = false
                        when {
                            floatingLyricsLocked -> actions.setFloatingLyricsLocked(false)
                            floatingLyrics -> actions.setFloatingLyricsEnabled(false)
                            FloatingLyricsService.hasPermission(context) -> actions.setFloatingLyricsEnabled(true)
                            else -> runCatching { overlayPicker.launch(FloatingLyricsService.permissionIntent(context)) }
                                .onFailure { actions.setFloatingLyricsEnabled(true) }
                        }
                    },
                    modifier = itemModifier,
                )
            }
            // 收起播放页，露出队列海报墙
            DropdownMenuItem(text = { Text("海报墙") }, leadingIcon = { Icon(Icons.Filled.GridView, null) }, onClick = { open = false; actions.openPosterWall() }, modifier = itemModifier)
            DropdownMenuItem(text = { Text("选择音源") }, leadingIcon = { Icon(Icons.Filled.SwapHoriz, null) }, onClick = { open = false; onOpenSource() }, modifier = itemModifier)
            if (quality != null) {
                DropdownMenuItem(
                    text = { Text("当前歌曲音质") },
                    leadingIcon = { Icon(Icons.Filled.HighQuality, null) },
                    onClick = { open = false; quality.open() },
                    modifier = itemModifier,
                )
            }
            if (comments != null) {
                DropdownMenuItem(
                    text = { Text("查看评论") },
                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.Comment, null) },
                    onClick = { open = false; comments.open() },
                    modifier = itemModifier,
                )
            }
            // 只有平台真的实现了相似接口才显示：点开后作为只读临时歌单详情页，不直接改动当前队列
            if (actions.supportsSimilarSongs(song)) {
                DropdownMenuItem(
                    text = { Text("相似歌曲") },
                    leadingIcon = { Icon(Icons.Filled.AutoAwesome, null) },
                    onClick = { open = false; actions.openSimilarSongs(song) },
                    modifier = itemModifier,
                )
            }
            // 和歌名行的「加到歌单」按钮是同一个面板；控件淡出、矮窗口里也总能在这里找到
            DropdownMenuItem(
                text = { Text("加到歌单…") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, null) },
                onClick = { open = false; onAddToPlaylist() },
                modifier = itemModifier,
            )
            // 收起播放页，打开歌手页 / 专辑页；直播（电台）没有这两项
            if (!song.isLive) {
                splitArtistNames(song.artist).take(3).forEach { name ->
                    DropdownMenuItem(
                        text = { Text("歌手：$name", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Filled.Person, null) },
                        onClick = { open = false; actions.openArtistByName(name, song) },
                        modifier = itemModifier,
                    )
                }
                if (song.album.isNotBlank()) {
                    DropdownMenuItem(
                        text = { Text("专辑：${song.album}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        leadingIcon = { Icon(Icons.Filled.Album, null) },
                        onClick = { open = false; actions.openAlbumOf(song) },
                        modifier = itemModifier,
                    )
                }
            }
            DropdownMenuItem(text = { Text("下载到本机") }, leadingIcon = { Icon(Icons.Filled.Download, null) }, onClick = { open = false; actions.download(song) }, modifier = itemModifier)
            // 补封面：只给有封面地址的歌显示，没下载时点了会提示先下载
            com.github.mytv.music.ui.CoverExportUi.save?.takeIf { song.cover.isNotBlank() }?.let { save ->
                DropdownMenuItem(
                    text = { Text("保存封面到相册") },
                    leadingIcon = { Icon(Icons.Filled.Image, null) },
                    onClick = { open = false; save(song) },
                    modifier = itemModifier,
                )
            }
            if (deepLink.isNotBlank()) {
                DropdownMenuItem(text = { Text("在平台打开") }, onClick = { open = false; actions.openDeepLink() }, modifier = itemModifier)
            }
        }
    }
}

/**
 * 进度条波幅倍数：只在律动“标准”“强烈”档下随低频强弱“呼吸”，其余情况固定 1；设计稿规定最大 1 倍。
 * 跟的是低频慢包络 [BackdropPulse.swell]（0.3s 起、1s 落），不是逐帧低频：指示器把波幅变化做成 500ms 补间，
 * 补间进行中不接新值，逐帧低频交给它只会变成每半秒随机抽一个样，和节拍对不上；慢包络本身就比 500ms 慢，抽样也跟得住。
 * 繁忙段落的包络在 0.5–0.7，加上 0.3 后接近满幅，安静段落落到一半左右。只在绘制阶段调用（WavySeekBar 的 amplitudeScale）。
 */
internal fun pulseWaveScale(pulse: BackdropPulse): Float =
    if (pulse.reactive && pulse.intensity != RhythmIntensity.Soft) (0.3f + pulse.swell).coerceAtMost(1f) else 1f

/**
 * 进度条的波速跟拍子：“标准”“强烈”档锁上拍子后每拍走一个波长，其余情况 0（用指示器默认的每秒一个波长）。
 * [BackdropPulse.bpm] 只在变化超过 2% 时更新，可以在组合阶段读（WavySeekBar 的 waveBpm）。
 */
internal fun pulseWaveBpm(pulse: BackdropPulse): Float =
    if (pulse.reactive && pulse.intensity != RhythmIntensity.Soft) pulse.bpm else 0f

/**
 * 收藏切换按钮（M3E）：48dp（专注歌词标题行是 40dp），未收藏是透明底的圆，收藏后变成 14dp 圆角的 primaryContainer 方块，
 * 圆角随快速空间弹簧过渡。读屏文案与原来的收藏按钮一致。
 * [onLongClick]：长按打开「加到歌单」面板（和旁边那个按钮同一个面板），读屏用户走长按操作。
 */
@Composable
internal fun FavoriteToggle(
    song: Song,
    favorite: Boolean,
    actions: MusicActions,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    onLongClick: (() -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    // 选中态只换图标（实心 / 空心）并染主色，不铺底色：播放页是整幅封面，一块色底贴在歌名旁边很脏
    IconToggleButton(
        checked = favorite,
        onCheckedChange = { actions.favorite(song) },
        shapes = IconToggleButtonShapes(
            shape = CircleShape,
            pressedShape = RoundedCornerShape(12.dp),
            checkedShape = CircleShape,
        ),
        modifier = modifier
            .size(size)
            .tvFocusRing(CircleShape)
            .then(
                if (onLongClick == null) {
                    Modifier
                } else {
                    Modifier
                        .longPressFirst {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onLongClick()
                        }
                        .semantics { onLongClick(label = "加到歌单") { onLongClick(); true } }
                },
            )
            .semantics { stateDescription = if (favorite) "已收藏" else "未收藏" },
        colors = IconButtonDefaults.iconToggleButtonColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface,
            checkedContainerColor = Color.Transparent,
            checkedContentColor = MaterialTheme.colorScheme.primary,
        ),
    ) {
        Icon(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, "收藏")
    }
}

/**
 * 「加到歌单」按钮：和收藏同尺寸，排在收藏左边，点了打开加到歌单面板（[AddToPlaylistSheet]）。
 * 这首已经在任一自建歌单里（[added]）时图标换成 PlaylistAddCheck 并染主色，不铺底色，和收藏按钮一个路子。
 * 不是开关：点它不会直接加或移出，读屏读“加到歌单”加上现在在不在歌单里。
 */
@Composable
internal fun AddToPlaylistButton(added: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 48.dp) {
    IconButton(
        onClick = onClick,
        shapes = IconButtonShapes(shape = CircleShape, pressedShape = RoundedCornerShape(12.dp)),
        modifier = modifier
            .size(size)
            .tvFocusRing(CircleShape)
            .semantics { stateDescription = if (added) "已在歌单里" else "不在歌单里" },
        colors = IconButtonDefaults.iconButtonColors(
            containerColor = Color.Transparent,
            contentColor = if (added) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        ),
    ) {
        Icon(if (added) Icons.AutoMirrored.Filled.PlaylistAddCheck else Icons.AutoMirrored.Filled.PlaylistAdd, "加到歌单")
    }
}

/**
 * 长按：在 Initial 阶段抢在按钮自己的点按之前看。按满长按时长就触发，并吃掉这一下后面的事件，按钮不会再当成一次点按；
 * 没到时长就松手、或者手指移出触摸容差，事件原样交给按钮。
 */
private fun Modifier.longPressFirst(onLongPress: () -> Unit): Modifier = pointerInput(onLongPress) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val ended = withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
            var done = false
            while (!done) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id }
                done = change == null || !change.pressed ||
                    (change.position - down.position).getDistance() > viewConfiguration.touchSlop
            }
            true
        }
        if (ended != null) return@awaitEachGesture
        onLongPress()
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

/**
 * 音源胶囊：视觉 32dp 高；有当前曲音质入口时左侧换源、右侧切音质，各有 48dp 高触摸热区。
 * 本地音乐 / 直播没有多档入口，保留原来的单一换源胶囊。电视上两半都是遥控器焦点位，
 * 控制条上另有同样的「换音源」「当前歌曲音质」按钮。
 */
@Composable
internal fun SourcePill(
    song: Song,
    sourceProvider: String?,
    sourceDetail: String,
    playbackMode: String,
    onOpenSource: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val provider = sourceProvider ?: if (song.url.startsWith("file:")) "本机" else song.source
    val quality = LocalPlayerQuality.current
    if (quality == null) {
        FocusSurface(
            onClick = onOpenSource,
            modifier = modifier
                .height(32.dp)
                .tvFocusRing(RoundedCornerShape(16.dp))
                .semantics { contentDescription = "音源：$provider $sourceDetail，换源模式：$playbackMode。点按切换音源" },
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.13f),
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Row(
                Modifier.padding(start = 10.dp, end = 8.dp).clearAndSetSemantics {},
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                ProviderIcon(id = song.source, name = provider, size = 18.dp, corner = 5.dp)
                Text(provider, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
                if (sourceDetail.isNotBlank()) {
                    Text(
                        "· $sourceDetail",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(16.dp))
            }
        }
        return
    }

    val container = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.13f)
    val leftShape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
    val rightShape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
    // 只显示播放器实际解出的码率；档位名只出现在音质面板里
    val qualityText = sourceDetail.ifBlank { "音质" }
    Row(modifier.height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        TvFocusFill { fill ->
            Surface(
                onClick = onOpenSource,
                modifier = Modifier.height(48.dp).tvFocusRing(leftShape).then(fill.observe)
                    .semantics { contentDescription = "音源：$provider $sourceDetail，换源模式：$playbackMode。点按切换音源" },
                shape = leftShape,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Box(
                    Modifier.fillMaxHeight().padding(vertical = 8.dp).background(if (fill.focused) MaterialTheme.colorScheme.surface else container, leftShape)
                        .padding(start = 10.dp, end = 8.dp).clearAndSetSemantics {},
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                        ProviderIcon(id = song.source, name = provider, size = 18.dp, corner = 5.dp)
                        Text(
                            provider,
                            Modifier.widthIn(max = 96.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).height(32.dp).background(container), contentAlignment = Alignment.Center) {
            Box(Modifier.width(1.dp).height(16.dp).background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f)))
        }
        TvFocusFill { fill ->
            Surface(
                onClick = quality.open,
                modifier = Modifier.height(48.dp).tvFocusRing(rightShape).then(fill.observe)
                    .semantics { contentDescription = "当前音质：$qualityText。点按切换当前歌曲音质" },
                shape = rightShape,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
            ) {
                Box(
                    Modifier.fillMaxHeight().padding(vertical = 8.dp).background(if (fill.focused) MaterialTheme.colorScheme.surface else container, rightShape)
                        .padding(start = 8.dp, end = 8.dp).clearAndSetSemantics {},
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        // 小屏空间不够时先缩字号，缩短码率文字的占宽，保留下拉箭头和完整的格式名
                        Text(
                            qualityText,
                            Modifier.widthIn(max = 110.dp),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = 14.sp, stepSize = 1.sp),
                        )
                        Icon(Icons.Filled.KeyboardArrowDown, null, Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

/** 控件淡出后不响应点按：唤醒的那一下只用来显示控件，不会误触看不见的按钮。 */
internal fun Modifier.blockTouchesWhen(block: Boolean): Modifier = if (!block) this else pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}
