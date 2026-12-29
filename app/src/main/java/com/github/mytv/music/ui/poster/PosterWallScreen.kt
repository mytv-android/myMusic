package com.github.mytv.music.ui.poster

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.data.SavedSong
import com.github.mytv.music.data.Song
import com.github.mytv.music.ui.ListeningFeedUi
import com.github.mytv.music.ui.LocalPlaylistSummary
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.WallMenu
import com.github.mytv.music.ui.WallMenuItem
import com.github.mytv.music.ui.WallPageActions
import com.github.mytv.music.ui.adaptive.foldAnchor
import com.github.mytv.music.ui.charts.SongAction
import com.github.mytv.music.ui.charts.SongActionsSheet
import com.github.mytv.music.ui.components.FilledTonalButton
import com.github.mytv.music.ui.components.FocusSurface
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.LocalSharedTransitionScope
import com.github.mytv.music.ui.components.RequestKeepScreenOn
import com.github.mytv.music.ui.components.backGestureProgress
import com.github.mytv.music.ui.components.sharedNowPlayingCover
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.player.AmbientClock
import com.github.mytv.music.ui.player.rememberScreenReaderOn
import com.github.mytv.music.ui.providerName
import com.github.mytv.music.ui.theme.LocalAppearance
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.coroutines.cancellation.CancellationException

/**
 * 队列海报墙：播放队列铺成的墙（[PosterWall]）加上浮层——顶栏胶囊（返回 + 标题）、“定位”和设置。
 * 挂在 MyMusicApp 里主界面之上、播放页之下，外面套 PlayerTheme（深色，随当前封面取色、450ms 过渡）。
 *
 * - 手机 / 平板：胶囊在左上，“定位”48dp 圆钮和设置 56dp 钮在右下，都让开系统栏；右下这一排 4 秒不操作淡出，墙一动就回来；
 * - 电视：顶部 80dp 一排只有胶囊和时钟（“电视时钟”开着时），大卡放在它下面；空闲 6 秒浮层淡出，时钟留着。
 *   墙是无限的、方向键永远留在墙里，一排上没有任何能拿方向的按钮：返回靠遥控器的返回键，
 *   “回到正在播放”和“海报墙设置”都在长按 OK 的单曲操作面板末尾（焦点够得到的入口只放在那一处）；
 * - 返回：设置 / 歌曲操作面板自己先关 → 墙这一层（漂移唤醒、焦点交回墙、收起别的歌的大卡、清焦点）→ 离开海报墙；
 * - [active] 为 false（播放页盖在上面）时墙停下帧循环和跟拍、大卡里的动画也停，不拿焦点、不给读屏；
 *   墙的状态留在这里，关掉播放页回来镜头还在原处（期间切了歌就已经停在新歌上）；
 * - [focusReady] 播放页已经完全退场：电视上这时才把焦点交给墙（播放页的焦点组退场途中不放焦点出去）。
 *
 * 大卡“播放”走 seekTo（[MusicActions.playQueueIndex]），不换队列，听歌模式的续流不断；“下一首播放”只在队列里挪位置，
 * 挪过去的那首在新位置上接着放大。
 */
@Composable
internal fun PosterWallScreen(
    state: MusicUiState,
    position: State<Long>,
    favorites: List<SavedSong>,
    playlists: List<LocalPlaylistSummary>,
    actions: MusicActions,
    active: Boolean,
    focusReady: () -> Boolean,
    onOpenQueue: () -> Unit,
) {
    val current = state.current ?: return
    val window = LocalAppWindow.current
    val tv = window.isTv
    // 海报墙是慢慢逛的，手一直悬在屏幕前点来点去：开着时常亮，别逛到一半熄屏（电视走设置里的开关）
    RequestKeepScreenOn(!tv && active)
    val songs = state.queue
    val currentKey = current.key
    val currentIndex = remember(songs, currentKey) { songs.indexOfFirst { it.key == currentKey } }
    val feed = state.listeningFeed?.takeIf { it.owns(current) }
    val wall = rememberPosterWallState()
    val primaryFocus = remember { FocusRequester() }
    var settingsOpen by rememberSaveable { mutableStateOf(false) }
    var actionSong by remember { mutableStateOf<Song?>(null) }
    // 菜单键打开的单曲面板：焦点直接落在整页那一组（电视）
    var actionFromMenu by remember { mutableStateOf(false) }
    val screenReader = rememberScreenReaderOn()
    // 手机上正在播放的大卡封面和播放页的封面是同一个共享元素；减少动画时不飞
    val sharedScope = LocalSharedTransitionScope.current
    val coverShared = window.isPhone && sharedScope != null && !LocalAppearance.current.reduceMotion
    val pulse = rememberPosterPulse(
        playing = state.playing,
        mode = state.lyricsBackground,
        intensity = state.rhythmIntensity,
        rhythmOffsetMs = state.rhythmOffsetMs,
        visible = active,
    )
    val pulseScale = remember(pulse) { { pulse.coverScale } }
    // 切歌后新歌词取回来之前 state.lyrics 还是上一首的
    val lyricsReady = state.lyricsKey == currentKey
    // 和墙同一份版式：折叠屏上格距按大卡那一段选，浮层的让位、大卡圆角也跟着它
    val spec = rememberWallSpec(wall)
    val metrics = spec.metrics
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    val (insetTop, insetBottom) = wallInsets(metrics, insets.calculateTopPadding(), insets.calculateBottomPadding(), window.heightDp, pillOnTop = spec.lowerTop == null)

    // 先交给墙（弹回、交回焦点、收起别的大卡、清焦点），墙这层没事可做了才离开页面。
    // 预测性返回：手势过程中整页跟手缩小下移淡出，走到一半可以反悔
    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = active) { events ->
        try {
            events.collect { event -> backProgress = backGestureProgress(event.progress) }
            if (!wall.handleBack()) actions.closePosterWall()
        } catch (_: CancellationException) {
        } finally {
            backProgress = 0f
        }
    }
    if (tv) {
        LaunchedEffect(wall, active) {
            if (!active) return@LaunchedEffect
            snapshotFlow { focusReady() }.first { it }
            wall.requestWallFocus()
        }
    }

    val playNext: (Int) -> Unit = { index ->
        songs.getOrNull(index)?.let { song ->
            actions.moveQueueItemNext(index, song.key)?.let { target ->
                if (target != index) wall.growSong(target)
            }
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            // 墙铺满这一层，折痕按这里切；挂在下面预测性返回的缩放之前，返回手势时折痕位置不抖
            .foldAnchor(wall.foldAnchor)
            // 播放页盖在上面时，墙不让读屏读到、也不让遥控器焦点进入
            .then(if (active) Modifier else Modifier.clearAndSetSemantics {})
            .focusProperties { onEnter = { if (!active) cancelFocusChange() } }
            .focusGroup()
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
            feed = feed?.let { PosterFeed(it.appending) },
            prefs = state.poster,
            // 双指捏合松手吸附的那一档写回这台设备那一份视角
            onZoomChange = { z -> actions.setPosterPrefs { it.copy(zoom = it.zoom.with(metrics.kind.scope, z)) } },
            insetTop = insetTop,
            insetBottom = insetBottom,
            onLongPress = { index, fromMenu ->
                songs.getOrNull(index)?.let {
                    actionFromMenu = fromMenu
                    actionSong = it
                }
            },
            onGrownConfirm = { _, _ ->
                // 焦点交进卡里：正在播放的卡落在播放键上（再按 OK 播放 / 暂停，左右键到上一首、下一首、打开播放页和进度条），
                // 别的歌落在“播放”上，再选“播放 / 下一首播放 / 更多”；返回键回到墙上
                runCatching { primaryFocus.requestFocus() }
            },
            autoFocus = false,
            active = active,
            resetKey = state.queueId,
            currentKey = currentKey,
            holdAwake = settingsOpen || actionSong != null || state.sourcePickerTrack != null,
            grownContent = { index, isCurrent, settled ->
                val song = songs.getOrNull(index)
                if (song != null) {
                    GrownPoster(
                        song = song,
                        number = index + 1,
                        sourceName = providerName(state.providers, song.source),
                        current = isCurrent,
                        playing = state.playing,
                        position = position,
                        duration = state.duration,
                        lyrics = if (isCurrent && lyricsReady) state.lyrics else "",
                        showTranslation = state.poster.translation,
                        lyricText = state.lyricText,
                        // 被播放页盖着时当作没落定：歌词不组合，跳动的条、花瓣旋转和波浪都停
                        settled = settled && active,
                        coverScale = if (isCurrent) pulseScale else NoPulse,
                        onPlayPause = { actions.transport("play") },
                        onPrevious = { actions.transport("previous") },
                        onNext = { actions.transport("next") },
                        onSeek = actions::seek,
                        onOpenPlayer = actions::openPlayer,
                        onPlay = {
                            actions.playQueueIndex(index)
                            // 这张卡马上换成正在播放的样子，焦点所在的“播放”跟着没了：交回墙，焦点环留在这张卡上
                            if (tv) wall.requestWallFocus()
                        },
                        onPlayNext = { playNext(index) },
                        onMore = {
                            actionFromMenu = false
                            actionSong = song
                        },
                        focused = wall.grownFocused,
                        primaryFocusRequester = primaryFocus,
                        coverPlaceholderKey = wall.grownCoverKey,
                        // 手机上正在播放的大卡和播放页的封面是同一个共享元素：打开播放页飞过去，关上飞回来
                        coverModifier = if (isCurrent && window.isPhone) {
                            Modifier.sharedNowPlayingCover(RoundedCornerShape(metrics.radiusGrown.dp), visible = active)
                        } else {
                            Modifier
                        },
                        // 封面在播放页上或飞行途中：浮层里画清晰的封面，卡里的压层和文字等落地再淡入
                        coverFlying = isCurrent && coverShared && (!active || sharedScope?.isTransitionActive == true),
                        lyricsLoading = isCurrent && !lyricsReady,
                        lightsOut = state.poster.lightsOut,
                    )
                }
            },
        )
        val title = feed?.name ?: QUEUE_TITLE
        val subtitle = wallSubtitle(feed, songs.size, currentIndex)
        if (tv) {
            TvTopRow(
                wall = wall,
                title = title,
                subtitle = subtitle,
                showClock = state.tvAmbientClock,
                screenReader = screenReader,
                onOpenQueue = onOpenQueue,
            )
        } else {
            TouchChrome(
                wall = wall,
                metrics = metrics,
                leftPage = spec.leftPage,
                lowerTop = spec.lowerTop,
                title = title,
                subtitle = subtitle,
                screenReader = screenReader,
                onBack = actions::closePosterWall,
                onSettings = { settingsOpen = true },
                onOpenQueue = onOpenQueue,
            )
        }
    }

    if (settingsOpen) {
        PosterSettingsSheet(state.poster, metrics.kind.scope, actions::setPosterPrefs) { settingsOpen = false }
    }
    // 电视上墙里的方向键永远留在墙里，顶栏没有能拿焦点的按钮：回到正在播放、海报墙设置接在长按 OK / 菜单键的面板里
    val menuNow = rememberUpdatedState {
        queueWallMenu(feed?.name ?: QUEUE_TITLE, currentIndex >= 0, wall::locate) { settingsOpen = true }
    }
    actionSong?.let { song ->
        val wallPage = remember(song, actionFromMenu, tv) { if (tv) WallPageActions({ menuNow.value() }, actionFromMenu) else null }
        SongActionsSheet(
            SongAction(song, songs),
            favorites,
            playlists,
            actions,
            onDismiss = { actionSong = null },
            wallPage = wallPage,
        )
    }
}

private val NoPulse: () -> Float = { 1f }

private const val QUEUE_TITLE = "播放队列"

/** 队列海报墙的整页操作（电视）：正在放的那首在队列里才给“回到正在播放”，再加海报墙设置；小标题是胶囊上的标题。 */
internal fun queueWallMenu(title: String, playingHere: Boolean, onLocate: () -> Unit, onSettings: () -> Unit): WallMenu = WallMenu(
    title = title,
    items = listOfNotNull(
        if (playingHere) WallMenuItem(Icons.Filled.MyLocation, "回到正在播放", onLocate) else null,
        WallMenuItem(Icons.Filled.Tune, "海报墙设置", onSettings),
    ),
)

/**
 * 胶囊副标题。队列：“30 首 · 正在播放第 3 首”。听歌模式不写总首数（一直在变）：
 * “听歌模式 · 网易云音乐 · 已听 12 首 · 后面还有 5 首”，续取中再加“正在续取…”。
 */
internal fun wallSubtitle(feed: ListeningFeedUi?, count: Int, currentIndex: Int): String {
    if (feed == null) return if (currentIndex >= 0) "$count 首 · 正在播放第 ${currentIndex + 1} 首" else "$count 首"
    val heard = currentIndex.coerceAtLeast(0)
    val left = (count - heard - 1).coerceAtLeast(0)
    return buildString {
        append("听歌模式")
        if (feed.providerName.isNotBlank()) append(" · ").append(feed.providerName)
        append(" · 已听 ").append(heard).append(" 首 · 后面还有 ").append(left).append(" 首")
        if (feed.appending) append(" · 正在续取…")
    }
}

/**
 * 墙的浮层让出多少高度（大卡居中在两者之间），对照原型：手机顶上让到胶囊下沿（状态栏 + 8 + 48），底下让到按钮上沿再留 6dp；
 * 平板一块约一屏，浮层压在墙的四角，不让；电视让出顶部 80dp 一排。
 * 横屏手机这样让完放不下 332dp 的大卡，就都不让（浮层在角上，压不到居中的大卡）。
 */
internal fun wallInsets(
    metrics: WallMetrics,
    safeTop: Dp,
    safeBottom: Dp,
    heightDp: Int,
    pillOnTop: Boolean = true,
): Pair<Dp, Dp> = when (metrics.kind) {
    WallKind.Tv -> TvTopRowHeight to 0.dp
    WallKind.Tablet, WallKind.ShortTablet -> 0.dp to 0.dp
    WallKind.Phone -> {
        // 桌面姿态胶囊挪到下半屏（WallSpec.lowerTop），上半屏顶上只让状态栏
        val top = safeTop + PhonePillTop + if (pillOnTop) PillHeight else 0.dp
        val bottom = safeBottom + PosterWallBottomChrome
        // 按倍数 1 的大卡判断：视角远近不改浮层让位，换倍数时镜头不会因为让位变了再跳一次
        if (heightDp.dp - top - bottom >= metrics.kind.baseGrownSize.dp) top to bottom else 0.dp to 0.dp
    }
}

/** 电视顶部一排的高度，大卡在它下面。 */
internal val TvTopRowHeight = 80.dp

/** 手机 / 平板右下角按钮占的高度（按钮离底 30dp + 56dp FAB + 6dp），提示条要让开它。 */
internal val PosterWallBottomChrome = 92.dp

private val PillHeight = 48.dp
private val PhonePillTop = 8.dp
private val PillShape = RoundedCornerShape(24.dp)
private val ChromeShadow = 6.dp
private const val ChromeFadeMs = 500
private const val ChromeScrimAlpha = 0.86f

/**
 * 手机 / 平板：胶囊在左上，定位和设置在右下（平板留得更宽）。读屏开着时胶囊下面多一个“以列表浏览”。
 * 书本 / 双竖时胶囊收在左页里（[leftPage]，dp），长标题省略，不压折痕；右下的按钮本来就在右页。
 * 桌面 / 双横时胶囊挪到下半屏顶上（[lowerTop]，墙本地 dp），上半屏整块留给大卡。
 *
 * 右下角那一排 4 秒不操作就淡出（[PosterWallState.chromeVisible]），墙在动、或者碰一下屏幕就回来；
 * 淡出后两个按钮一起置为不可点、也不再进读屏——看不见的按钮不该还能点。
 */
@Composable
private fun TouchChrome(
    wall: PosterWallState,
    metrics: WallMetrics,
    leftPage: Float?,
    lowerTop: Float?,
    title: String,
    subtitle: String,
    screenReader: Boolean,
    onBack: () -> Unit,
    onSettings: () -> Unit,
    onOpenQueue: () -> Unit,
) {
    val phone = metrics.kind == WallKind.Phone
    val pillTop = if (phone) PhonePillTop else 20.dp
    // 这一层按安全区内缩过，墙本地的 lowerTop 要先扣掉顶上的安全区
    val safeTop = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    // 标题胶囊一直留着（返回钮在那儿，读屏的入口也在那儿），只有右下角这一排跟着空闲计时淡出
    val buttonsShown = wall.chromeVisible
    val alpha = rememberChromeAlpha(wall)
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(
            Modifier
                .align(Alignment.TopStart)
                .then(if (leftPage != null) Modifier.widthIn(max = leftPage.dp) else Modifier)
                .padding(
                    start = if (phone) 12.dp else 24.dp,
                    top = if (lowerTop != null) (lowerTop.dp - safeTop).coerceAtLeast(0.dp) + pillTop else pillTop,
                    end = 12.dp,
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WallTitlePill(title, subtitle, onBack)
            if (screenReader) ListEntry(onOpenQueue)
        }
        Row(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(end = if (phone) 16.dp else 36.dp, bottom = if (phone) 30.dp else 28.dp)
                .graphicsLayer { this.alpha = alpha.value }
                .then(if (buttonsShown) Modifier else Modifier.clearAndSetSemantics {}),
            horizontalArrangement = Arrangement.spacedBy(if (phone) 12.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LocateButton(wall, enabled = buttonsShown)
            SettingsButton(onSettings, enabled = buttonsShown)
        }
    }
}

/** 海报墙设置：56dp FAB 的样子，[enabled] 跟着浮层的淡出——看不见的时候点不到。 */
@Composable
private fun SettingsButton(onSettings: () -> Unit, enabled: Boolean) {
    FocusSurface(
        onClick = onSettings,
        enabled = enabled,
        modifier = Modifier.size(56.dp).tvFocusRing(RoundedCornerShape(16.dp)),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        shadowElevation = ChromeShadow,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.Tune, "海报墙设置") }
    }
}

/**
 * 电视顶部一排：左边胶囊，最右是时钟，中间没有按钮——墙里的方向键永远留在墙里，这一排上的钮根本拿不到焦点，
 * 所以不画：返回用遥控器的返回键，“回到正在播放”和“海报墙设置”在长按 OK 的单曲操作面板里。
 * 空闲时胶囊淡出，时钟留着（时钟本来就是给空闲时看的）。读屏开着时胶囊旁边多一个“以列表浏览”。
 */
@Composable
private fun TvTopRow(
    wall: PosterWallState,
    title: String,
    subtitle: String,
    showClock: Boolean,
    screenReader: Boolean,
    onOpenQueue: () -> Unit,
) {
    val alpha = rememberChromeAlpha(wall)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 32.dp, end = 36.dp, top = 24.dp)
            .heightIn(min = PillHeight),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).graphicsLayer { this.alpha = alpha.value },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 电视没有返回钮（遥控器有返回键）；这一排也不放定位 / 设置（选不到），只用一行提示告诉用户它们在哪
            WallTitlePill(title, subtitle, onBack = null, Modifier.weight(1f, fill = false))
            TvWallHint(withMenu = false, then = "回到正在播放、海报墙设置")
            if (screenReader) ListEntry(onOpenQueue)
        }
        if (showClock) {
            Spacer(Modifier.width(20.dp))
            AmbientClock(overImages = true)
        }
    }
}

/** 浮层跟着 [PosterWallState.chromeVisible] 淡入淡出（电视空闲 6 秒、手机 / 平板 4 秒）；在效果里收集，只改图层透明度，不重组。 */
@Composable
private fun rememberChromeAlpha(wall: PosterWallState): State<Float> {
    val alpha = remember { Animatable(1f) }
    LaunchedEffect(wall, alpha) {
        snapshotFlow { wall.chromeVisible }.collectLatest { alpha.animateTo(if (it) 1f else 0f, tween(ChromeFadeMs)) }
    }
    return alpha.asState()
}

/**
 * 顶栏胶囊：48dp 高（大字号时跟着字长高，不裁字）、surfaceContainerHigh 86%，左边返回（离开海报墙），右边标题和一行说明。
 * [onBack] 为 null 时（电视）只画标题——返回钮够不到，不放。
 */
@Composable
private fun WallTitlePill(title: String, subtitle: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.heightIn(min = PillHeight),
        shape = PillShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = ChromeScrimAlpha),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = ChromeShadow,
    ) {
        Row(
            Modifier.padding(start = if (onBack != null) 4.dp else 18.dp, end = 18.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp).tvFocusRing(CircleShape)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, "关闭海报墙")
                }
            }
            Column {
                Text(
                    title,
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.ExtraBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 手机 / 平板的“定位正在播放”：正在播放的那首没放大时高亮成主色。高亮只在这个小组件里读墙的状态。 */
@Composable
private fun LocateButton(wall: PosterWallState, enabled: Boolean) {
    val hot = wall.hasCurrent && !wall.currentGrown
    val scheme = MaterialTheme.colorScheme
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<androidx.compose.ui.graphics.Color>()
    val container by animateColorAsState(
        if (hot) scheme.primary else scheme.surfaceContainerHigh.copy(alpha = ChromeScrimAlpha),
        effects,
        label = "posterLocate",
    )
    val content by animateColorAsState(if (hot) scheme.onPrimary else scheme.onSurface, effects, label = "posterLocateIcon")
    FocusSurface(
        onClick = wall::locate,
        enabled = enabled,
        modifier = Modifier.size(48.dp).tvFocusRing(CircleShape),
        shape = CircleShape,
        color = container,
        contentColor = content,
        shadowElevation = ChromeShadow,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(Icons.Filled.MyLocation, "定位正在播放") }
    }
}

/** 读屏开着时的“以列表浏览”：直接打开原来的队列面板。 */
@Composable
private fun ListEntry(onOpenQueue: () -> Unit) {
    FilledTonalButton(onClick = onOpenQueue, modifier = Modifier.tvFocusRing(CircleShape)) {
        Icon(Icons.AutoMirrored.Filled.ViewList, null, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("以列表浏览")
    }
}
