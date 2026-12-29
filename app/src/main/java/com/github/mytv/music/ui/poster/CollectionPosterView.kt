package com.github.mytv.music.ui.poster

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.ui.theme.LocalTvFocusScheme
import com.github.mytv.music.ui.theme.rememberTvFocusScheme
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.material3.ktx.animateColorScheme
import com.materialkolor.material3.rememberDynamicColorScheme
import com.github.mytv.music.data.Song
import com.github.mytv.music.ui.CollectionKind
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.WallMenu
import com.github.mytv.music.ui.WallMenuItem
import com.github.mytv.music.ui.WallPageActions
import com.github.mytv.music.ui.adaptive.foldAnchor
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.DeviceKind
import com.github.mytv.music.ui.components.FocusSurface
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.LocalOverlayPadding
import com.github.mytv.music.ui.components.RequestDarkBars
import com.github.mytv.music.ui.components.ShareChromeScheme
import com.github.mytv.music.ui.components.backGestureProgress
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.player.AmbientClock
import com.github.mytv.music.ui.theme.LocalAppearance
import com.github.mytv.music.ui.theme.LocalSeedColor
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.coroutines.cancellation.CancellationException

/**
 * 详情页海报视图里的动作。播放类都不弹出播放页：队列换成这张歌单（和列表里点一行一样），
 * 开始播放的那首留在墙上长成正在播放的大卡。[playFrom] / [playNext] / [songActions] 的参数是这张歌单里的下标；
 * [songActions] 的 page 是电视上接在单曲操作下面的整页操作（手机、平板为 null，工具栏点得到）。
 */
internal class CollectionPosterOps(
    val playAll: () -> Unit,
    val shuffle: () -> Unit,
    val playFrom: (index: Int) -> Unit,
    val playNext: (index: Int) -> Unit,
    val songActions: (index: Int, page: WallPageActions?) -> Unit,
    val showList: () -> Unit,
    val back: () -> Unit,
)

/**
 * 工具栏“随机”后面那一格：在线歌单是“收藏”（存成本地歌单，[on] 时主色实心），自建歌单是“编辑”（先切回列表）。
 * 电视上它是整页操作里的一行，[on] 时 [stateDescription] 写在第二行。
 */
@Immutable
internal class PosterExtraAction(
    val icon: ImageVector,
    val description: String,
    val onClick: () -> Unit,
    val on: Boolean = false,
    val stateDescription: String? = null,
)

/**
 * 歌单 / 专辑 / 榜单 / 歌手 / 自建歌单详情的海报视图，和列表视图按 collection_view 切换。
 *
 * - 墙铺满整页，曲目就是这张歌单，序号是曲目序号；正在放的歌的 key 在这张歌单里就把它放大、跟着切歌走，
 *   不在（这张歌单没在放）就不放大任何格，镜头对准第一块；
 * - 原来的头部收成顶部胶囊（标题 +“歌单 · 网易云 · 30 首”）和底部浮动工具栏（播放全部 / 随机 / 收藏或编辑 / 定位 / 列表 / 设置）；
 *   手机 / 平板上工具栏 4 秒不操作淡出，和队列海报墙右下角那一排一样（见 PosterWallScreen），标题胶囊一直留着；
 * - 电视上不放工具栏：墙自己收方向键、而且是无限的，选中格子后上键永远在墙里走，顶上的按钮遥控器选不到。
 *   顶排和队列海报墙一样只有胶囊、一行按键提示和时钟，底部留给大卡；进页面焦点直接给墙（在放就落在大卡上，
 *   否则落在离中心最近的格），工具栏那几项接在长按 OK / 菜单键打开的单曲面板下面（[collectionWallMenu]）；
 * - 配色：这张歌单没在放时取歌单封面的种子色，在放时跟着全局（正在播放的封面）走；
 * - 返回：先交给墙（弹回、焦点从卡里交回墙、收起别的大卡、清焦点），墙这层没事可做了才离开页面；
 * - 加载中墙上是同样版式的骨架格（占位格走微光），失败 / 空的时候 [message] 盖在墙中间；
 * - 折叠屏书本 / 双竖：大卡、提示和底部工具栏在右页，胶囊收在左页；桌面 / 双横：大卡和提示在上半屏，工具栏留在下半屏。
 *
 * 多选和自建歌单的编辑只在列表视图里；长按格子、大卡的“更多”弹单曲操作（[CollectionPosterOps.songActions]）。
 * [resetKey] 换了一张歌单（首数一样也算）时变，整面墙重排、重新入场；[holdAwake] 是页面自己开着的面板（单曲操作等），
 * 开着时浮层不淡出、墙不起漂。
 * 设置面板开着与否由调用方持有（[settingsOpen] / [onSettingsOpenChange]）：电视上它从单曲面板里的整页操作打开。
 * 墙上没有歌（读取失败、空歌单）时电视没有格子可长按，[message] 里要给“切回列表视图”。
 */
@Composable
internal fun CollectionPosterView(
    state: MusicUiState,
    actions: MusicActions,
    title: String,
    kindLabel: String,
    sourceLabel: String,
    cover: String,
    songs: List<Song>,
    loading: Boolean,
    playLabel: String,
    ops: CollectionPosterOps,
    sourceName: (Song) -> String,
    extra: PosterExtraAction? = null,
    sourceSettings: (() -> Unit)? = null,
    harness: (() -> Unit)? = null,
    message: (@Composable () -> Unit)? = null,
    resetKey: Any? = null,
    holdAwake: Boolean = false,
    settingsOpen: Boolean,
    onSettingsOpenChange: (Boolean) -> Unit,
) {
    val window = LocalAppWindow.current
    val chrome = posterChromeFor(window.kind)
    val wall = rememberPosterWallState()
    val cardFocus = remember { FocusRequester() }
    val currentKey = state.current?.key
    val track = state.currentTrack
    val currentIndex = remember(songs, currentKey, track) {
        posterCurrentIndex(songs, currentKey, track?.sources?.map { it.song.key }.orEmpty())
    }
    val subtitle = posterSubtitle(kindLabel, sourceLabel, songs.size, loading, currentIndex)
    // 播放页或队列海报墙盖在上面时：墙停帧循环、不跟拍，大卡按“没落定”处理（歌词不组合、进度条波浪和花瓣停下）
    val shown = !state.playerOpen && !state.posterOpen
    // 切歌后新歌词取回来之前 state.lyrics 还是上一首的
    val lyricsReady = state.lyricsKey == currentKey
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val overlay = LocalOverlayPadding.current.calculateBottomPadding()
    // 折叠屏书本 / 桌面姿态：大卡在右页 / 上半屏（墙自己处理），这里只把浮层挪开折痕
    val spec = rememberWallSpec(wall)
    val segment = spec.segment
    // 桌面姿态胶囊挪到下半屏顶上（spec.lowerTop），上半屏顶上只让状态栏，大卡才放得下
    val lowerTop = spec.lowerTop.takeUnless { chrome.topRow }
    val insetTop = if (lowerTop != null) chrome.insetTopWithoutRow(statusTop.value).dp else chrome.insetTop(statusTop.value).dp
    val insetBottom = chrome.insetBottom(overlay.value).dp
    // 进度只交给大卡在绘制阶段读，这里不读值
    val position = remember(actions) { actions.position }.collectAsState()
    val pulse = rememberPosterPulse(
        playing = state.playing,
        mode = state.lyricsBackground,
        intensity = state.rhythmIntensity,
        rhythmOffsetMs = state.rhythmOffsetMs,
        visible = shown && currentIndex >= 0,
    )
    val pulseScale: () -> Float = remember(pulse) { { pulse.coverScale } }

    // 先交给墙（弹回、交回焦点、收起别的大卡、清焦点），墙这层没事可做了才离开页面。
    // 预测性返回：手势过程中整页跟手缩小下移淡出，走到一半可以反悔
    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = shown) { events ->
        try {
            events.collect { event -> backProgress = backGestureProgress(event.progress) }
            if (!wall.handleBack()) ops.back()
        } catch (_: CancellationException) {
        } finally {
            backProgress = 0f
        }
    }

    val tv = window.isTv
    val hasSongs = songs.isNotEmpty()
    val hasMessage = message != null
    // 电视进页面焦点直接给墙：等墙按这份歌排好（换歌单时墙在应用阶段重排）再选中一格，在放就是大卡。
    // 有提示（失败、空）时提示里的按钮自己拿焦点；读取中墙上是占位格，焦点先放在墙上，歌到了再选格
    if (tv) {
        LaunchedEffect(wall, hasSongs, hasMessage, resetKey) {
            when {
                hasSongs -> {
                    snapshotFlow { wall.scene != null && wall.viewport != null }.first { it }
                    withFrameNanos { }
                    wall.takeFocus()
                }
                !hasMessage -> {
                    withFrameNanos { }
                    wall.requestWallFocus()
                }
            }
        }
    }
    // 整页操作：长按 / 菜单键打开面板时才取，取的是那一刻的状态（这张歌单在不在放、收没收藏）
    val playingHere = currentIndex >= 0
    val menuNow = rememberUpdatedState {
        collectionWallMenu(
            kindLabel = kindLabel,
            title = title,
            playLabel = playLabel,
            hasSongs = hasSongs,
            extra = extra,
            playingHere = playingHere,
            sourceSettings = sourceSettings,
            harness = harness,
            onPlayAll = ops.playAll,
            onShuffle = ops.shuffle,
            onLocate = wall::locate,
            onList = ops.showList,
            onSettings = { onSettingsOpenChange(true) },
        )
    }
    val page: (fromMenu: Boolean) -> WallPageActions? = remember(tv, menuNow) {
        { fromMenu -> if (tv) WallPageActions({ menuNow.value() }, fromMenu) else null }
    }
    val playing = state.playing
    val duration = state.duration
    val lyrics = if (lyricsReady) state.lyrics else ""
    val translation = state.poster.translation
    val lightsOut = state.poster.lightsOut
    val grown: @Composable BoxScope.(index: Int, current: Boolean, settled: Boolean) -> Unit = { index, current, settled ->
        val song = songs.getOrNull(index)
        if (song != null) {
            GrownPoster(
                song = song,
                number = index + 1,
                sourceName = sourceName(song),
                current = current,
                playing = playing,
                position = position,
                duration = duration,
                lyrics = if (current) lyrics else "",
                lyricsLoading = current && !lyricsReady,
                showTranslation = translation,
                lyricText = state.lyricText,
                settled = settled && shown,
                coverScale = if (current) pulseScale else NoPulse,
                onPlayPause = { actions.transport("play") },
                onPrevious = { actions.transport("previous") },
                onNext = { actions.transport("next") },
                onSeek = actions::seek,
                onOpenPlayer = actions::openPlayer,
                onPlay = {
                    ops.playFrom(index)
                    // 这张卡变成正在播放的大卡，“播放”钮没了：焦点交回墙，留在这格
                    if (tv) wall.requestWallFocus()
                },
                onPlayNext = { ops.playNext(index) },
                onMore = { ops.songActions(index, page(false)) },
                focused = wall.grownFocused,
                primaryFocusRequester = cardFocus,
                coverPlaceholderKey = wall.grownCoverKey,
                lightsOut = lightsOut,
            )
        }
    }

    CollectionPosterTheme(cover, actions, followPlaying = currentIndex >= 0) {
        Box(
            Modifier
                .fillMaxSize()
                // 墙铺满这一层，折痕按这里切；挂在下面预测性返回的缩放之前，返回手势时折痕位置不抖
                .foldAnchor(wall.foldAnchor)
                .posterWallWake(wall)
                .graphicsLayer {
                    val progress = backProgress
                    val scale = 1f - 0.05f * progress
                    scaleX = scale
                    scaleY = scale
                    translationY = 24.dp.toPx() * progress
                    alpha = 1f - 0.5f * progress
                },
        ) {
            PosterWall(
                state = wall,
                songs = songs,
                currentIndex = currentIndex,
                feed = if (loading && songs.isEmpty()) LoadingFeed else null,
                prefs = state.poster,
                // 双指捏合松手吸附的那一档写回这台设备那一份视角
                onZoomChange = { z -> actions.setPosterPrefs { it.copy(zoom = it.zoom.with(spec.metrics.kind.scope, z)) } },
                insetTop = insetTop,
                insetBottom = insetBottom,
                onLongPress = { index, fromMenu -> ops.songActions(index, page(fromMenu)) },
                grownContent = grown,
                onGrownConfirm = { _, _ ->
                    // 焦点交进卡里：正在播放的大卡落在播放键上，别的歌落在“播放”上；返回键回到墙上
                    runCatching { cardFocus.requestFocus() }
                },
                // 电视的焦点由上面按有没有歌来给
                autoFocus = false,
                active = shown,
                resetKey = resetKey,
                holdAwake = holdAwake || settingsOpen || state.sourcePickerTrack != null,
            )
            if (message != null) {
                // 有折痕时提示和大卡一样放进那一段：书本放右页；桌面放上半屏，底下的工具栏在下半屏，不用让
                val upper = segment != null && !segment.vertical && segment.start <= 0f
                val lower = segment != null && !segment.vertical && segment.start > 0f
                Box(
                    Modifier
                        .inWallSegment(segment)
                        .fillMaxSize()
                        .padding(top = if (lower) 0.dp else insetTop, bottom = if (upper) 0.dp else insetBottom),
                    contentAlignment = Alignment.Center,
                ) { message() }
            }
            // 电视空闲 6 秒整层浮层淡出（墙的 chromeVisible）；手机 / 平板 4 秒只淡底部工具栏，
            // 和队列海报墙右下角那一排一样（见 PosterWallScreen）——标题胶囊上的返回钮一直留着
            val chromeAlpha = rememberPosterChromeAlpha(wall)
            val fade = Modifier.graphicsLayer { alpha = if (tv) chromeAlpha.value else 1f }
            val toolbarShown = wall.chromeVisible
            val toolbarFade = Modifier.graphicsLayer { alpha = chromeAlpha.value }
            // 书本 / 双竖：工具栏收在右页里（约 356dp），平板的 48dp 图标钮会把“播放全部”挤成“播…”，换手机的 40dp
            val toolbarChrome = if (segment?.vertical == true) chrome.copy(itemWidth = minOf(chrome.itemWidth, 40f)) else chrome
            val toolbar: @Composable (Modifier) -> Unit = { modifier ->
                PosterToolbar(
                    chrome = toolbarChrome,
                    playLabel = playLabel,
                    shown = toolbarShown,
                    canShuffle = hasSongs,
                    extra = extra,
                    canLocate = currentIndex >= 0,
                    locateHot = currentIndex >= 0 && !wall.currentGrown,
                    onPlayAll = ops.playAll,
                    onShuffle = ops.shuffle,
                    onLocate = wall::locate,
                    onList = ops.showList,
                    onSettings = { onSettingsOpenChange(true) },
                    modifier = modifier,
                )
            }
            if (chrome.topRow) {
                // 电视顶排：胶囊 + 按键提示（都拿不到焦点，空闲时一起淡出）+ 时钟，一个按钮都不放
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = chrome.side.dp, end = chrome.side.dp, top = statusTop + chrome.top.dp)
                        .height(chrome.topRowHeight.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).then(fade),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        TitlePill(title, subtitle, onBack = null, modifier = Modifier.weight(1f, fill = false))
                        // 墙上没有歌时没有格子可长按，提示不出（提示卡里有“切回列表视图”）
                        if (hasSongs) TvWallHint(withMenu = true, then = "播放全部、随机、切回列表…")
                    }
                    // 时钟本来就是给空闲时看的，不跟着淡出
                    if (state.tvAmbientClock) {
                        Spacer(Modifier.width(20.dp))
                        AmbientClock(overImages = true)
                    }
                }
            } else {
                val leftPage = spec.leftPage
                TitlePill(
                    title,
                    subtitle,
                    onBack = if (chrome.showBack) ops.back else null,
                    onSourceSettings = sourceSettings,
                    onHarness = harness,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        // 书本 / 双竖：胶囊收在左页里，长标题省略，不压折痕
                        .then(if (leftPage != null) Modifier.widthIn(max = leftPage.dp) else Modifier)
                        // 桌面 / 双横：胶囊在下半屏顶上
                        .padding(
                            start = chrome.side.dp,
                            end = chrome.side.dp,
                            top = (lowerTop?.dp ?: statusTop) + chrome.top.dp,
                        )
                        .then(fade),
                )
                // 书本 / 双竖：工具栏跟大卡一起在右页里居中（整墙居中正好压在折痕上）；桌面姿态本来就在下半屏，不动
                val page = segment?.takeIf { it.vertical }
                toolbar(
                    Modifier
                        .align(if (page != null) Alignment.BottomStart else Alignment.BottomCenter)
                        .then(if (page != null) Modifier.inWallSegment(page).wrapContentWidth() else Modifier)
                        .padding(start = chrome.side.dp, end = chrome.side.dp, bottom = overlay + chrome.bottom.dp)
                        .then(toolbarFade)
                        // 淡出后整条不再接触摸、也不再进读屏：看不见的按钮不该还能点
                        .then(if (toolbarShown) Modifier else Modifier.clearAndSetSemantics {}),
                )
            }
        }
        if (settingsOpen) {
            PosterSettingsSheet(state.poster, spec.metrics.kind.scope, actions::setPosterPrefs) { onSettingsOpenChange(false) }
        }
    }
}

/** 浮层跟着 [PosterWallState.chromeVisible] 淡入淡出（电视空闲 6 秒整层，手机 / 平板 4 秒只淡工具栏）；在效果里收集，只改图层透明度，不重组。 */
@Composable
private fun rememberPosterChromeAlpha(wall: PosterWallState): State<Float> {
    val alpha = remember { Animatable(1f) }
    val spec = MaterialTheme.motionScheme.slowEffectsSpec<Float>()
    val reduceMotion = LocalAppearance.current.reduceMotion
    LaunchedEffect(wall, alpha, spec, reduceMotion) {
        snapshotFlow { wall.chromeVisible }.collectLatest { visible ->
            val target = if (visible) 1f else 0f
            if (reduceMotion) alpha.snapTo(target) else alpha.animateTo(target, spec)
        }
    }
    return alpha.asState()
}

/** 加载中：墙按带子排出一串占位格并走微光，和听歌模式续取时一个样子；歌到了换成循环墙，重新入场。 */
private val LoadingFeed = PosterFeed(appending = true)

private val NoPulse: () -> Float = { 1f }

private const val PILL_HEIGHT = 48f
private const val TV_TOP_ROW_HEIGHT = 56f
private const val INSET_GAP = 4f

/**
 * 海报视图浮层按设备的尺寸（dp）。手机、平板：左上胶囊 + 底部居中的浮动工具栏；电视（[topRow]）：顶上一排胶囊、
 * 按键提示和时钟，没有工具栏，底部留给大卡。
 * [side] 浮层离左右边，[top] 顶排离状态栏下沿，[bottom] 底部工具栏离底部浮层（迷你播放器、导航栏），
 * [itemWidth] 工具栏图标钮宽（手机 40，其余 48），钮高都是 48。
 */
@Immutable
internal data class PosterChrome(
    val topRow: Boolean,
    val showBack: Boolean,
    val side: Float,
    val top: Float,
    val bottom: Float,
    val itemWidth: Float,
    val toolbarPadding: Float,
    val itemHeight: Float = 48f,
) {
    val toolbarHeight: Float get() = itemHeight + toolbarPadding * 2

    /** 顶排高度：电视按原来工具栏的 56dp 留，墙让出的高度和大卡位置都不变；手机、平板是胶囊高。 */
    val topRowHeight: Float get() = if (topRow) TV_TOP_ROW_HEIGHT else PILL_HEIGHT

    /** 墙的 insetTop：状态栏 + 顶排 + 4dp。电视 20 + 56 + 4 = 80，451dp 的大卡在 540dp 高里正好放下。 */
    fun insetTop(statusTop: Float): Float = statusTop + top + topRowHeight + INSET_GAP

    /** 顶排不在顶上时（桌面姿态胶囊挪到下半屏）的 insetTop：只让状态栏 + 4dp。 */
    fun insetTopWithoutRow(statusTop: Float): Float = statusTop + INSET_GAP

    /** 墙的 insetBottom：底部浮层 + 工具栏 + 4dp；电视没有工具栏，底下不让。 */
    fun insetBottom(overlayBottom: Float): Float =
        if (topRow) 0f else overlayBottom + bottom + toolbarHeight + INSET_GAP
}

internal fun posterChromeFor(kind: DeviceKind): PosterChrome = when (kind) {
    DeviceKind.Phone -> PosterChrome(topRow = false, showBack = true, side = 12f, top = 8f, bottom = 12f, itemWidth = 40f, toolbarPadding = 6f)
    DeviceKind.Tablet -> PosterChrome(topRow = false, showBack = true, side = 24f, top = 12f, bottom = 24f, itemWidth = 48f, toolbarPadding = 8f)
    // 电视没有返回钮（遥控器有返回键）；左边是导航栏，左右边距和队列海报墙的顶排一致
    DeviceKind.Tv -> PosterChrome(topRow = true, showBack = false, side = 32f, top = 20f, bottom = 0f, itemWidth = 48f, toolbarPadding = 4f)
}

/** 胶囊副标题里的类型名。 */
internal fun collectionKindLabel(kind: CollectionKind): String = when (kind) {
    CollectionKind.Chart -> "榜单"
    CollectionKind.Playlist -> "歌单"
    CollectionKind.Album -> "专辑"
    CollectionKind.Artist -> "歌手"
    CollectionKind.Similar -> "相似歌曲"
}

internal const val LOCAL_PLAYLIST_LABEL = "自建歌单"

/**
 * 顶部胶囊的副标题：“歌单 · 网易云音乐 · 30 首”；正在放的歌在这张歌单里时再接“正在播放第 3 首”。
 * 还没读到歌时写“正在读取…”；空的段跳过。
 */
internal fun posterSubtitle(kind: String, source: String, count: Int, loading: Boolean, playingIndex: Int): String {
    val parts = mutableListOf(kind, source)
    when {
        count > 0 -> parts += "$count 首"
        loading -> parts += "正在读取…"
    }
    if (playingIndex in 0 until count) parts += "正在播放第 ${playingIndex + 1} 首"
    return parts.filter { it.isNotBlank() }.joinToString(" · ")
}

/**
 * 正在放的歌是这张歌单的第几首（墙的 currentIndex），不在这张歌单里返回 -1。按歌曲 key 找，不要求队列就是这张歌单；
 * 找不到再按当前曲目各平台音源的 key（[sourceKeys]）找：自动换源后正在放的是另一个平台的版本，仍算这一首。
 */
internal fun posterCurrentIndex(songs: List<Song>, currentKey: String?, sourceKeys: List<String>): Int {
    if (currentKey == null || songs.isEmpty()) return -1
    val direct = songs.indexOfFirst { it.key == currentKey }
    if (direct >= 0 || sourceKeys.isEmpty()) return direct
    return songs.indexOfFirst { it.key in sourceKeys }
}

/**
 * 海报视图的配色：和队列海报墙、播放页一样固定深色（播放页风格，参数同 PlayerTheme），不跟浅色主题走——
 * 浅色 surface 盖在封面上整面墙会发白。这张歌单没在放时用歌单封面的种子色，在放时跟正在播放的封面走；
 * 两者之间走全局同样的 450ms 过渡，墙在绘制阶段读，过渡期间不重组格子。系统栏图标同时变浅（[RequestDarkBars]），
 * 外壳的底栏、导航栏、播放条也换成这套配色（[ShareChromeScheme]）。
 */
@Composable
private fun CollectionPosterTheme(
    cover: String,
    actions: MusicActions,
    followPlaying: Boolean,
    content: @Composable () -> Unit,
) {
    var seed by remember(cover) { mutableStateOf<Int?>(null) }
    LaunchedEffect(cover) { seed = if (cover.isBlank()) null else actions.coverSeed(cover) }
    val appearance = LocalAppearance.current
    val coverSeed = seed
    RequestDarkBars(true)
    val seedColor = coverSeed?.takeUnless { followPlaying }?.let(::Color) ?: LocalSeedColor.current
    val target = rememberDynamicColorScheme(
        seedColor = seedColor,
        isDark = true,
        isAmoled = false,
        style = appearance.playerStyle.palette,
        contrastLevel = appearance.contrast.toDouble(),
        specVersion = ColorSpec.SpecVersion.SPEC_2025,
    )
    val scheme = if (appearance.reduceMotion) target else animateColorScheme(target, animationSpec = { tween(COLOR_TRANSITION_MS) })
    // 手机底栏、平板导航栏和底部播放条跟着用这套深色
    ShareChromeScheme(scheme)
    MaterialExpressiveTheme(colorScheme = scheme) {
        CompositionLocalProvider(
            LocalContentColor provides scheme.onSurface,
            LocalTvFocusScheme provides rememberTvFocusScheme(seedColor, appearance.playerStyle.palette, appearance.contrast.toDouble()),
            content = content,
        )
    }
}

private const val COLOR_TRANSITION_MS = 450

/** 顶部胶囊：返回钮（电视没有）+ 标题和副标题 + 榜单的换源设置，surfaceContainerHigh 86%。 */
@Composable
private fun TitlePill(
    title: String,
    subtitle: String,
    onBack: (() -> Unit)?,
    modifier: Modifier = Modifier,
    onSourceSettings: (() -> Unit)? = null,
    onHarness: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier.heightIn(min = PILL_HEIGHT.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.86f),
        shadowElevation = 3.dp,
    ) {
        Row(
            Modifier.padding(start = if (onBack != null) 4.dp else 20.dp, end = if (onSourceSettings != null || onHarness != null) 4.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回")
                }
                Spacer(Modifier.width(4.dp))
            }
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .padding(vertical = 6.dp)
                    .semantics(mergeDescendants = true) { heading() },
            ) {
                Text(
                    title.ifBlank { "详情" },
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onHarness != null) {
                Spacer(Modifier.width(8.dp))
                IconButton(onClick = onHarness, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.AutoAwesome, "问问 myHarness")
                }
            }
            if (onSourceSettings != null) {
                Spacer(Modifier.width(8.dp))
                // 底部工具栏的调节钮是“海报墙设置”，这里用换源的图标区分
                IconButton(onClick = onSourceSettings, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Filled.SwapHoriz, "换源设置")
                }
            }
        }
    }
}

/**
 * 电视海报视图的整页操作，就是手机工具栏上那几项，一项不少；用不上的不出：没有歌不给随机，
 * 这张歌单没在放不给“回到正在播放”，只有榜单有换源设置。小标题是“类型 · 标题”。
 */
internal fun collectionWallMenu(
    kindLabel: String,
    title: String,
    playLabel: String,
    hasSongs: Boolean,
    extra: PosterExtraAction?,
    playingHere: Boolean,
    sourceSettings: (() -> Unit)?,
    harness: (() -> Unit)? = null,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onLocate: () -> Unit,
    onList: () -> Unit,
    onSettings: () -> Unit,
): WallMenu = WallMenu(
    title = listOf(kindLabel, title.ifBlank { "详情" }).filter { it.isNotBlank() }.joinToString(" · "),
    items = listOfNotNull(
        WallMenuItem(Icons.Filled.PlayArrow, playLabel, onPlayAll),
        if (hasSongs) WallMenuItem(Icons.Filled.Shuffle, "随机播放", onShuffle) else null,
        extra?.let { WallMenuItem(it.icon, it.description, it.onClick, summary = if (it.on) it.stateDescription.orEmpty() else "") },
        if (playingHere) WallMenuItem(Icons.Filled.MyLocation, "回到正在播放", onLocate) else null,
        sourceSettings?.let { WallMenuItem(Icons.Filled.SwapHoriz, "换源设置", it) },
        harness?.let { WallMenuItem(Icons.Filled.AutoAwesome, "问问 myHarness", it) },
        WallMenuItem(Icons.AutoMirrored.Filled.ViewList, "切回列表视图", onList),
        WallMenuItem(Icons.Filled.Tune, "海报墙设置", onSettings),
    ),
)

/**
 * 电视顶排的按键提示：「长按 OK 或 菜单：…」，36dp 高、黑 38% 底的圆角条，按键名画成描边小键帽。
 * 纯文字、拿不到焦点，跟胶囊一起淡出；墙外不放按钮（遥控器选不到），靠它告诉用户整页操作在哪。
 * 读屏整条读一句。
 */
@Composable
internal fun TvWallHint(withMenu: Boolean, then: String, modifier: Modifier = Modifier) {
    val spoken = if (withMenu) "长按 OK 或菜单：$then" else "长按 OK：$then"
    Row(
        modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black.copy(alpha = 0.38f))
            .padding(horizontal = 14.dp)
            .clearAndSetSemantics { contentDescription = spoken },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        HintText("长按")
        KeyCap("OK")
        if (withMenu) {
            HintText("或")
            KeyCap("菜单")
        }
        HintText("：$then")
    }
}

@Composable
private fun HintText(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp, maxLines = 1, softWrap = false)
}

@Composable
private fun KeyCap(label: String) {
    val color = MaterialTheme.colorScheme.onSurface
    Text(
        label,
        Modifier
            .border(1.5.dp, color, RoundedCornerShape(6.dp))
            .padding(horizontal = 6.dp, vertical = 1.dp),
        color = color,
        fontSize = 11.sp,
        fontWeight = FontWeight.ExtraBold,
        maxLines = 1,
        softWrap = false,
    )
}

/**
 * M3E 浮动工具栏（只在手机、平板上）：48dp 高的“播放全部”主按钮（primary），右边随机 / 收藏或编辑 / 定位 / 列表 / 设置。
 * “定位”在这张歌单没在放时置灰，正在放的那首没放大时高亮（primaryContainer 底）。榜单的换源设置在胶囊右端。
 * [shown] 是浮层的淡出状态（[PosterWallState.chromeVisible]）：4 秒不操作整条淡出，这一下按钮一起停用——
 * 看不见的钮不该还能点；淡入回来（拖动、点按、按键都算）后又都能点。墙让出的底部高度不变，大卡不挪位。
 */
@Composable
private fun PosterToolbar(
    chrome: PosterChrome,
    playLabel: String,
    shown: Boolean,
    canShuffle: Boolean,
    extra: PosterExtraAction?,
    canLocate: Boolean,
    locateHot: Boolean,
    onPlayAll: () -> Unit,
    onShuffle: () -> Unit,
    onLocate: () -> Unit,
    onList: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val width = chrome.itemWidth.dp
    val height = chrome.itemHeight.dp
    HorizontalFloatingToolbar(
        expanded = true,
        modifier = modifier.height(chrome.toolbarHeight.dp),
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
            toolbarContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.9f),
            toolbarContentColor = MaterialTheme.colorScheme.onSurface,
        ),
        contentPadding = PaddingValues(horizontal = chrome.toolbarPadding.dp),
    ) {
        // 和列表视图一样不置灰（歌还没到时点了不做事）。
        // 360dp 的手机上整条约 328dp，放大字体放不下时主按钮的字省略，图标钮不被挤掉
        Button(
            onClick = onPlayAll,
            enabled = shown,
            shapes = ButtonDefaults.shapes(),
            modifier = Modifier
                .weight(1f, fill = false)
                .height(height)
                .tvFocusRing(CircleShape),
            contentPadding = PaddingValues(start = 14.dp, end = 18.dp),
        ) {
            Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(playLabel, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(if (chrome.itemWidth < 48f) 2.dp else 6.dp))
        ToolButton(Icons.Filled.Shuffle, "随机播放", onShuffle, width, height, enabled = canShuffle && shown)
        if (extra != null) {
            ToolButton(
                extra.icon,
                extra.description,
                extra.onClick,
                width,
                height,
                enabled = shown,
                on = extra.on,
                state = extra.stateDescription,
            )
        }
        ToolButton(Icons.Filled.MyLocation, "定位正在播放", onLocate, width, height, enabled = canLocate && shown, selected = locateHot)
        ToolButton(Icons.AutoMirrored.Filled.ViewList, "切回列表视图", onList, width, height, enabled = shown)
        ToolButton(Icons.Filled.Tune, "海报墙设置", onSettings, width, height, enabled = shown)
    }
}

/** 工具栏图标钮：[on] 时图标主色（已收藏），[selected] 时 primaryContainer 底、16dp 圆角（“定位”高亮），停用时 38%。 */
@Composable
private fun ToolButton(
    icon: ImageVector,
    description: String,
    onClick: () -> Unit,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    on: Boolean = false,
    selected: Boolean = false,
    state: String? = null,
) {
    val shape = if (selected) RoundedCornerShape(16.dp) else CircleShape
    val scheme = MaterialTheme.colorScheme
    FocusSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .size(width, height)
            .tvFocusRing(shape)
            .semantics {
                contentDescription = description
                role = Role.Button
                if (state != null) stateDescription = state
            },
        shape = shape,
        color = if (selected) scheme.primaryContainer else Color.Transparent,
        contentColor = when {
            selected -> scheme.onPrimaryContainer
            on -> scheme.primary
            else -> scheme.onSurface
        },
    ) {
        Box(Modifier.alpha(if (enabled) 1f else 0.38f), contentAlignment = Alignment.Center) { Icon(icon, null) }
    }
}
