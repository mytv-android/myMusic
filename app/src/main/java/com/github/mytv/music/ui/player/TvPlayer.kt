package com.github.mytv.music.ui.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.MultiContentMeasurePolicy
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import androidx.compose.ui.util.lerp
import com.github.mytv.music.data.CoverShapeChoice
import com.github.mytv.music.data.CrossfadeAnimation
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.TvDockAction
import com.github.mytv.music.data.TvTransportAlign
import com.github.mytv.music.playback.SleepTimerState
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.ParsedLyrics
import com.github.mytv.music.ui.components.FocusSurface
import com.github.mytv.music.ui.components.WavySeekBar
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.player.stage.LyricStage
import com.github.mytv.music.ui.player.stage.StageBinding
import com.github.mytv.music.ui.player.stage.StageInsets
import com.github.mytv.music.ui.player.stage.CoverColumnStyle
import com.github.mytv.music.ui.player.stage.coverColumn
import com.github.mytv.music.ui.player.stage.coverColumnMetaWidth
import com.github.mytv.music.ui.player.stage.rememberLyricsFallback
import com.github.mytv.music.data.TvNowPlaying
import com.github.mytv.music.data.TvProgressStyle
import com.github.mytv.music.ui.CoverBox
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.formatTime
import com.github.mytv.music.ui.theme.LocalAppearance
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * 电视播放页（按 960×540dp 设计稿）：左边形状封面和音源胶囊，右边歌名和整栏歌词，底部一条浮动控制条。
 * 空闲 4 秒进入环境模式：控制条和胶囊淡出，封面放大一点，歌词向下扩展、当前行放大，底部只留一条细进度，
 * 右上角显示时钟（[ambientClock]，设置里可关）。
 *
 * 控制条分两行：上行按钮组 + 定时 / 收藏 / 加到歌单 / 队列 / 海报墙 / 音源，下行整宽的波浪进度。进度条要吃掉左右键快退快进，
 * 按设计稿把它夹在按钮组和四个按钮中间的话，焦点一到进度条就再也走不到右边的按钮；分两行后用上下键换行。
 * 控制条亮着时方向键照旧在按钮间走；淡出进入环境模式（全屏歌词页）后方向键直接控制播放：上下切歌、左右快退快进
 * （`wakeOnInput` 里接管，提示见 [TvSeekHint]），按确认键才调出控制条。
 *
 * 重组边界：环境模式只在进出时重组一次；过渡进度只在测量、摆放和图层里读，播放进度只在小组件和绘制阶段读。
 * 过渡中歌词栏逐帧变高、字号逐帧变大，只重新测量歌词列表，不重组（见 [LyricsList]）。
 * 环境模式里每帧在动的只有背景、封面旋转和当前行的逐字填色，三者共用 30 帧节拍（[TvFrameGate]）。
 */
@Composable
internal fun TvPlayer(
    song: Song,
    playing: Boolean,
    duration: Long,
    position: State<Long>,
    favorite: Boolean,
    sleep: SleepTimerState,
    lyrics: ParsedLyrics,
    lyricsLoading: Boolean,
    active: State<Int>,
    stage: StageBinding,
    sourceProvider: String?,
    sourceDetail: String,
    playbackMode: String,
    notice: String,
    actions: MusicActions,
    idle: IdleState,
    pulse: BackdropPulse,
    coverShape: CoverShapeChoice,
    transitionAnimation: CrossfadeAnimation,
    ambientClock: Boolean,
    progressStyle: TvProgressStyle,
    nowPlaying: TvNowPlaying,
    seekHint: SeekHint,
    dockItems: List<TvDockItem>,
    dockTransport: TvTransportAlign = TvTransportAlign.Start,
    onOpenSource: () -> Unit,
    playlistSheetOpen: Boolean,
    overlayOpen: Boolean,
    animationSheetOpen: Boolean = false,
) {
    val motion = MaterialTheme.motionScheme
    val reduceMotion = LocalAppearance.current.reduceMotion
    val playFocus = remember { FocusRequester() }
    val idleFocus = remember { FocusRequester() }
    val dockRow = remember { FocusRequester() }
    val addFocus = remember { FocusRequester() }
    val sparkFocus = remember { FocusRequester() }
    val wasPlaylistOpen = remember { booleanArrayOf(false) }
    val wasAnimationOpen = remember { booleanArrayOf(false) }
    val ambient = idle.idle
    // 浮层是独立窗口：主窗口这时不能抢焦点。关闭后优先回到触发浮层的按钮，其它情况才回播放键或环境占位。
    LaunchedEffect(ambient, overlayOpen, playlistSheetOpen, animationSheetOpen) {
        val playlistClosed = wasPlaylistOpen[0] && !playlistSheetOpen
        val animationClosed = wasAnimationOpen[0] && !animationSheetOpen
        wasPlaylistOpen[0] = playlistSheetOpen
        wasAnimationOpen[0] = animationSheetOpen
        if (overlayOpen) return@LaunchedEffect
        when {
            playlistClosed -> addFocus.requestFocusWithRetry()
            animationClosed -> sparkFocus.requestFocusWithRetry()
            ambient -> idleFocus.requestFocusWithRetry()
            else -> playFocus.requestFocusWithRetry()
        }
    }
    // 只在环境模式下可聚焦，否则在最左侧控件或歌词上按左键，焦点会跳到这个看不见的节点
    Box(Modifier.size(1.dp).focusRequester(idleFocus).focusProperties { canFocus = ambient && !overlayOpen }.focusable())

    // 位置和大小走慢速空间弹簧，淡入淡出走默认效果弹簧；减少动画时位置直接到位，只保留淡入淡出
    val progress = animateFloatAsState(if (ambient) 1f else 0f, if (reduceMotion) snap() else motion.slowSpatialSpec(), label = "tvStage")
    val fade = animateFloatAsState(if (ambient) 1f else 0f, if (reduceMotion) snap() else motion.defaultEffectsSpec(), label = "tvFade")
    val chromeAlpha = remember(fade) { { 1f - fade.value } }
    // 选了经典以外的歌词动画：环境模式整屏给舞台，歌词栏跟控制条一起淡出，完全进入后歌词栏不再组合。
    // 封面和歌名：模式要封面一栏（经典、Rush、AMLL）时飞到那一栏，否则一起淡出，左上换成「正在播放」胶囊；
    // 选的模式因为歌词退回经典（只有纯文本、没有歌词）时照经典摆，不然黑胶退回后整页没有封面
    val custom = stage.custom
    val fallback = stage.rememberLyricsFallback(lyricsLoading, song.key)
    val column = if (custom && !fallback) stage.mode.coverColumn else CoverColumnStyle.Centered
    val pageAlpha = remember(fade, custom) { if (custom) ({ 1f - fade.value }) else ({ 1f }) }
    val coverAlpha = if (column == null) pageAlpha else ({ 1f })
    val nowPlayingShown = custom && column == null && !stage.mode.drawsCover && nowPlaying != TvNowPlaying.Never
    val stageShown by remember(fade) { derivedStateOf { fade.value > 0.001f } }
    val listHidden by remember(fade) { derivedStateOf { fade.value >= 0.999f } }
    val stageInsets = remember { StageInsets() }
    val bottomChrome = LocalPlayerBottomChrome.current
    DisposableEffect(bottomChrome) { onDispose { bottomChrome.clear(PlayerBottomChrome.Tv) } }
    val waveScale = remember(pulse) { { pulseWaveScale(pulse) } }
    val waveBpm = remember(pulse) { { pulseWaveBpm(pulse) } }
    // 面板盖住右边时时钟跟着左移，不被面板挡住；经典模式环境里歌名还在上面，左移会压到歌名，留在面板下面
    val clockEnd = animateDpAsState(if (custom) stage.coverEnd else 0.dp, if (reduceMotion) snap() else motion.defaultSpatialSpec(), label = "tvClockEnd")
    // 动画面板盖住右边时封面一栏连同文字区一起往左收（和舞台让开面板同一条弹簧），不然歌词被挤成一列
    val panelEnd = animateDpAsState(stage.coverEnd, if (reduceMotion) snap() else motion.defaultSpatialSpec(), label = "tvPanelEnd")
    val policy = remember(progress, ambient, ambientClock, stageInsets, bottomChrome, clockEnd, progressStyle, column, nowPlayingShown, panelEnd) {
        TvStagePolicy(progress, ambient, ambientClock, stageInsets, bottomChrome, clockEnd, progressStyle, column, nowPlayingShown, panelEnd)
    }

    Box(Modifier.fillMaxSize()) {
        Layout(
            contents = listOf<@Composable () -> Unit>(
                {
                    CoverStage(
                        cover = song.cover,
                        title = song.title,
                        trackKey = song.key,
                        playing = playing,
                        shapeChoice = coverShape,
                        pulse = pulse,
                        squared = ambient && column?.squared == true,
                        transitionAnimation = transitionAnimation,
                        modifier = if (column == null) Modifier.graphicsLayer { alpha = coverAlpha() } else Modifier,
                    )
                },
                { TvMeta(song, progress, ambient, coverAlpha, center = column?.centerMeta == true) },
                {
                    // 左半换源、右半切当前曲音质，遥控器可以直接选中；环境模式下随控制条淡出，也就不再可聚焦
                    SourcePill(
                        song,
                        sourceProvider,
                        sourceDetail,
                        playbackMode,
                        onOpenSource,
                        Modifier.graphicsLayer { alpha = chromeAlpha() }.focusProperties { canFocus = !ambient },
                    )
                },
                {
                    if (!(custom && listHidden)) LyricsList(
                        lyrics,
                        active,
                        actions::seek,
                        modifier = Modifier
                            .graphicsLayer { alpha = pageAlpha() }
                            // 歌词行能聚焦（确认键从这一句播放），上下键在行间走，往下要走完整首才回到控制条；
                            // 左边没有别的焦点位，按左键直接回控制条上刚才那个按钮
                            .onPreviewKeyEvent { event ->
                                if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionLeft) return@onPreviewKeyEvent false
                                if (!dockRow.restoreFocusedChild()) playFocus.requestFocus()
                                true
                            },
                        loading = lyricsLoading,
                        position = position,
                        playing = playing,
                        sizing = if (ambient && !custom) LyricsSizing.TvAmbient else LyricsSizing.Tv,
                        songKey = song.key,
                    )
                },
                { TvNotice(notice, chromeAlpha) },
                {
                    TvDock(
                        song = song,
                        playing = playing,
                        ambient = ambient,
                        duration = duration,
                        position = position,
                        actions = actions,
                        playFocus = playFocus,
                        rowFocus = dockRow,
                        addFocus = addFocus,
                        sparkFocus = sparkFocus,
                        items = dockItems,
                        transport = dockTransport,
                        waveScale = waveScale,
                        waveBpm = waveBpm,
                        alpha = chromeAlpha,
                    )
                },
                {
                    if (progressStyle != TvProgressStyle.Hidden) {
                        TvThinProgress(position, duration, fade, song.isLive, rounded = progressStyle == TvProgressStyle.Float)
                    }
                },
                { if (ambientClock) TvClock(fade) },
                {
                    // 环境模式的歌词动画舞台：整屏，文字排在时钟下面、细进度上面（安全区由摆放策略写）。
                    // 完全进入后歌词栏不再组合，舞台退回经典（纯文本歌词、没有歌词）时要自己画列表，
                    // 字号用经典模式环境模式的那一档，和选“经典”时一样
                    if (custom && stageShown) {
                        LyricStage(
                            mode = stage.mode,
                            lyrics = stage.lyrics,
                            loading = lyricsLoading,
                            position = position,
                            playing = playing,
                            song = song,
                            prefs = stage.prefs,
                            textSp = TV_STAGE_SP,
                            insets = stageInsets,
                            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = fade.value },
                            seek = actions::seek,
                            tag = stage.tag,
                            coverEnd = stage.coverEnd,
                            modeFade = stage.modeFade,
                        ) { modifier ->
                            LyricsList(
                                lyrics,
                                active,
                                actions::seek,
                                modifier,
                                loading = lyricsLoading,
                                position = position,
                                playing = playing,
                                sizing = LyricsSizing.TvAmbient,
                                songKey = song.key,
                            )
                        }
                    }
                },
            ),
            modifier = Modifier.fillMaxSize(),
            measurePolicy = policy,
        )
        // 快退快进的提示是浮层，不参与舞台摆放：放在 Layout 外面，免得给 measurables 添一个位置槽位
        // （槽位下标对不上就会拿错误的约束去量别的槽位，环境模式进舞台时直接崩）
        TvSeekHint(
            hint = seekHint,
            position = position,
            duration = duration,
            live = song.isLive,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = TvSeekHintBottom),
        )
        // 「正在播放」也是浮层：位置固定在左上（和右上时钟同一高度），舞台顶上本来就让出了这一条
        if (nowPlayingShown) {
            TvNowPlayingPill(
                song = song,
                ambient = ambient,
                fade = fade,
                auto = nowPlaying == TvNowPlaying.Auto,
                modifier = Modifier.padding(start = TvDp.NowPlayingStart.dp, top = TvDp.NowPlayingTop.dp),
            )
        }
    }
}

/**
 * 环境模式左上角的「正在播放」：48dp 圆封面 + 18sp 歌名、14sp 歌手，surfaceContainerHigh 72% 底、32dp 圆角，照 Folia 的歌曲卡片。
 * [auto] 时进环境模式和换歌后各露 [TvNowPlayingAutoMs] 再淡出；不在环境模式时不组合。
 */
@Composable
private fun TvNowPlayingPill(song: Song, ambient: Boolean, fade: State<Float>, auto: Boolean, modifier: Modifier = Modifier) {
    val shown by remember(fade) { derivedStateOf { fade.value > 0.001f } }
    var awake by remember { mutableStateOf(true) }
    LaunchedEffect(auto, ambient, song.key) {
        awake = true
        if (auto && ambient) {
            delay(TvNowPlayingAutoMs)
            awake = false
        }
    }
    val wake = animateFloatAsState(if (awake) 1f else 0f, MaterialTheme.motionScheme.slowEffectsSpec(), label = "tvNowPlaying")
    if (!shown) return
    Row(
        modifier
            .graphicsLayer { alpha = fade.value * wake.value }
            .widthIn(max = 380.dp)
            .height(64.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
            .padding(start = 8.dp, end = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverBox(url = song.cover, key = song.title, modifier = Modifier.size(48.dp), shape = CircleShape, fontSize = 20f)
        Column(Modifier.weight(1f, fill = false)) {
            Text(
                song.title,
                style = NowPlayingTitleStyle,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                song.displayArtist,
                style = NowPlayingArtistStyle,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 「正在播放」选「自动」时每次露多久，照 Folia 歌曲卡片的默认值。 */
private const val TvNowPlayingAutoMs = 10_000L
private val NowPlayingTitleStyle = TextStyle(fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold)
private val NowPlayingArtistStyle = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)

/**
 * 歌名 34sp 粗体、歌手 20sp primary；环境模式缩到 30 / 19sp（图层缩放，过渡中不重新排版）。切歌时整块淡出淡入。
 * [center]：环境模式里歌名歌手居中在封面下面（经典的封面一栏），两行随过渡从左对齐挪到居中，整块宽度取约束宽。
 */
@Composable
private fun TvMeta(song: Song, stage: State<Float>, ambient: Boolean, alpha: () -> Float, center: Boolean = false) {
    val fade = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val titleStyle = MaterialTheme.typography.displaySmall.merge(TitleStyle)
    val artistStyle = MaterialTheme.typography.titleLarge.merge(ArtistStyle)
    AnimatedContent(
        targetState = song,
        modifier = Modifier.graphicsLayer { this.alpha = alpha() },
        transitionSpec = { (fadeIn(fade) togetherWith fadeOut(fade)).using(null) },
        contentKey = { it.key },
        label = "tvTitle",
    ) { shown ->
        Layout(
            content = {
                Text(
                    shown.title,
                    style = titleStyle,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    shown.displayArtist,
                    style = artistStyle,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            },
        ) { measurables, constraints ->
            // 排版宽度按目标模式定（只在进出环境模式时变一次），过渡中只改缩放和摆放
            val titleTarget = if (ambient) TitleAmbientScale else 1f
            val artistTarget = if (ambient) ArtistAmbientScale else 1f
            val title = measurables[0].measure(Constraints(maxWidth = (constraints.maxWidth / titleTarget).roundToInt()))
            val artist = measurables[1].measure(Constraints(maxWidth = (constraints.maxWidth / artistTarget).roundToInt()))
            val p = stage.value
            val titleScale = lerp(1f, TitleAmbientScale, p)
            val artistScale = lerp(1f, ArtistAmbientScale, p)
            val artistY = (title.height * titleScale + 4.dp.toPx()).roundToInt()
            val natural = max(title.width * titleScale, artist.width * artistScale).roundToInt()
            val width = if (center && constraints.hasBoundedWidth) constraints.maxWidth else natural
            // 居中时按过渡进度从左边挪到正中：退出环境模式时一路回到左对齐
            fun shift(lineWidth: Float): Int = if (center) ((width - lineWidth) / 2f * p).roundToInt() else 0
            layout(width, artistY + (artist.height * artistScale).roundToInt()) {
                title.placeWithLayer(shift(title.width * titleScale), 0) {
                    scaleX = titleScale
                    scaleY = titleScale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
                artist.placeWithLayer(shift(artist.width * artistScale), artistY) {
                    scaleX = artistScale
                    scaleY = artistScale
                    transformOrigin = TransformOrigin(0f, 0f)
                }
            }
        }
    }
}

/** 电视控制条上的一个圆形按钮；列表顺序就是设置里排的、从左到右的编号顺序。 */
internal data class TvDockItem(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
    val on: Boolean = false,
    val state: String? = null,
    val focus: TvDockFocus = TvDockFocus.None,
    val action: TvDockAction,
)

internal enum class TvDockFocus { None, AddToPlaylist, Animation }

/**
 * 浮动控制条：surfaceContainerHighest 90%、38dp 圆角。上行传输键和可选动作按钮，下行进度条和时间。
 * 环境模式下只是淡出（[alpha]），不移出组合：焦点占位和唤醒逻辑依赖播放键一直在。
 */
@Composable
private fun TvDock(
    song: Song,
    playing: Boolean,
    ambient: Boolean,
    duration: Long,
    position: State<Long>,
    actions: MusicActions,
    playFocus: FocusRequester,
    rowFocus: FocusRequester,
    addFocus: FocusRequester,
    sparkFocus: FocusRequester,
    items: List<TvDockItem>,
    transport: TvTransportAlign,
    waveScale: () -> Float,
    waveBpm: () -> Float,
    alpha: () -> Float,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { this.alpha = alpha() }
            .blockTouchesWhen(ambient)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f), RoundedCornerShape(DockCorner))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val metrics = tvDockMetrics(maxWidth, items.size, transport)
            val transportKeys: @Composable () -> Unit = {
                TransportButtonGroup(
                    playing = playing,
                    onPrevious = { actions.transport("previous") },
                    onPlayPause = { actions.transport("play") },
                    onNext = { actions.transport("next") },
                    size = TransportGroupSize.Tv,
                    playFocusRequester = playFocus,
                )
            }
            val buttons: @Composable (List<TvDockItem>) -> Unit = { group ->
                Row(horizontalArrangement = Arrangement.spacedBy(metrics.spacing)) {
                    for (item in group) {
                        DockAction(
                            item.icon,
                            item.label,
                            item.onClick,
                            item.on,
                            state = item.state,
                            ambient = ambient,
                            size = metrics.button,
                            modifier = when (item.focus) {
                                TvDockFocus.AddToPlaylist -> Modifier.focusRequester(addFocus)
                                TvDockFocus.Animation -> Modifier.focusRequester(sparkFocus)
                                TvDockFocus.None -> Modifier
                            },
                        )
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .focusRequester(rowFocus)
                    .focusProperties {
                        // 从进度条按上键回到刚才离开的那个按钮，而不是按几何位置挑一个；
                        // 程序请求（初始焦点、唤醒回到播放键）方向是 Enter，不改道
                        onEnter = { if (requestedFocusDirection != FocusDirection.Enter) rowFocus.restoreFocusedChild() }
                        onExit = { rowFocus.saveFocusedChild() }
                    }
                    .focusGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 按钮的先后（数字快捷键编号）始终是从左到右：居中时前一半在左、后一半在右
                when (transport) {
                    TvTransportAlign.Start -> {
                        transportKeys()
                        Spacer(Modifier.weight(1f))
                        buttons(items)
                    }
                    TvTransportAlign.End -> {
                        buttons(items)
                        Spacer(Modifier.weight(1f))
                        transportKeys()
                    }
                    TvTransportAlign.Center -> {
                        val split = tvDockCenterSplit(items.size)
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { buttons(items.take(split)) }
                        transportKeys()
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { buttons(items.drop(split)) }
                    }
                }
            }
        }
        // 时间放在进度条两侧而不是下方：两行的控制条已经比设计稿高，再多一行会压到封面下的音源胶囊
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ElapsedTime(position)
            WavySeekBar(
                position = position,
                duration = duration,
                // 环境模式下控制条看不见，波浪不再起伏
                playing = playing && !ambient,
                onSeek = actions::seek,
                modifier = Modifier.weight(1f).tvFocusRing(RoundedCornerShape(16.dp), scale = 1f),
                showTimes = false,
                live = song.isLive,
                amplitudeScale = waveScale,
                waveBpm = waveBpm,
            )
            Text(formatTime(duration), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 已播放时间：按秒重组，只有这个小组件读进度。 */
@Composable
private fun ElapsedTime(position: State<Long>) {
    val seconds by remember(position) { derivedStateOf { position.value / 1_000L } }
    Text(formatTime(seconds * 1_000L), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** 控制条上的圆形按钮：48dp，未开是 12% onSurface 底，开着（定时中、已收藏、已在歌单里）是 primaryContainer。 */
@Composable
private fun DockAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    on: Boolean = false,
    state: String? = null,
    ambient: Boolean = false,
    size: Dp = TvDockButton,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val tooltipText = when {
        label.isBlank() -> ""
        !state.isNullOrBlank() && state != label -> "$label · $state"
        else -> label
    }
    Box(contentAlignment = Alignment.Center) {
        FocusSurface(
            onClick = onClick,
            modifier = modifier
                .size(size)
                .tvFocusRing(CircleShape)
                .semantics {
                    role = Role.Button
                    state?.let { stateDescription = it }
                },
            shape = CircleShape,
            // 开着只把图标染主色，不换底色：电视 dock 一排圆钮，哪块变色都抢焦点
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
            contentColor = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            interactionSource = interaction,
        ) {
            Box(contentAlignment = Alignment.Center) { Icon(icon, label) }
        }
        if (focused && !ambient && tooltipText.isNotBlank()) {
            TvDockFocusTooltip(text = tooltipText)
        }
    }
}

@Composable
private fun TvDockFocusTooltip(text: String) {
    val density = LocalDensity.current
    val positionProvider = remember(density) {
        val gapPx = with(density) { 10.dp.roundToPx() }
        val marginPx = with(density) { 16.dp.roundToPx() }
        AboveDockButtonPositionProvider(gapPx = gapPx, marginPx = marginPx)
    }
    Popup(
        popupPositionProvider = positionProvider,
        properties = PopupProperties(
            focusable = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.94f),
            contentColor = MaterialTheme.colorScheme.inverseOnSurface,
            shadowElevation = 6.dp,
        ) {
            Text(
                text = text,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

private class AboveDockButtonPositionProvider(
    private val gapPx: Int,
    private val marginPx: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ): IntOffset {
        val centerX = anchorBounds.left + (anchorBounds.width - popupContentSize.width) / 2
        val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
        val x = centerX.coerceIn(marginPx, maxX)
        val y = (anchorBounds.top - popupContentSize.height - gapPx).coerceAtLeast(marginPx)
        return IntOffset(x, y)
    }
}

/** 控制条圆钮的标准直径和间距；按钮多、屏幕窄时由 [tvDockMetrics] 收紧。 */
internal val TvDockButton = 48.dp
internal val TvDockSpacing = 12.dp
private val TvDockMinSpacing = 4.dp
private val TvDockMinButton = 36.dp

/** 传输键组最宽的时候：播放中两段间距拉开（[TransportGroupSize.playingGap]）。 */
private val TvTransportMaxWidth = TransportGroupSize.Tv.sideWidth * 2 + TransportGroupSize.Tv.playWidth +
    TransportGroupSize.Tv.playingGap * 2

/** 传输键组和旁边按钮之间至少留这么宽。 */
private val TvDockGroupGap = 16.dp

internal data class TvDockMetrics(val button: Dp, val spacing: Dp)

/** 居中时左边放几个：前一半在左（单数时右边多一个）。 */
internal fun tvDockCenterSplit(count: Int): Int = count / 2

/**
 * 按控制条这一行的宽度 [width] 算圆钮直径和间距：12 个全开时标准尺寸放不下（尤其传输键居中、两边各一半），
 * 先把间距从 12 收到 4，还放不下再把按钮从 48 缩到最小 36。
 */
internal fun tvDockMetrics(width: Dp, count: Int, transport: TvTransportAlign): TvDockMetrics {
    if (count <= 0) return TvDockMetrics(TvDockButton, TvDockSpacing)
    // 每一段（居中时是较多的那半边）能用的宽度和按钮个数
    val (room, n) = when (transport) {
        TvTransportAlign.Center -> {
            val side = (width - TvTransportMaxWidth) / 2 - TvDockGroupGap
            side to (count - tvDockCenterSplit(count))
        }
        else -> (width - TvTransportMaxWidth - TvDockGroupGap) to count
    }
    if (n <= 1) return TvDockMetrics(TvDockButton.coerceAtMost(room.coerceAtLeast(TvDockMinButton)), TvDockSpacing)
    val spacing = ((room - TvDockButton * n) / (n - 1)).coerceIn(TvDockMinSpacing, TvDockSpacing)
    val button = ((room - spacing * (n - 1)) / n).coerceIn(TvDockMinButton, TvDockButton)
    return TvDockMetrics(button, spacing)
}

/** 换源结果：浮在控制条上方 8 秒，不挤动歌词；环境模式下随控制条淡出。 */
@Composable
private fun TvNotice(notice: String, alpha: () -> Float) {
    if (notice.isBlank()) return
    Surface(
        Modifier.graphicsLayer { this.alpha = alpha() },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
    ) {
        Text(
            notice,
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * 环境模式底部的细进度线（3dp）。只在环境模式（含淡入淡出途中）组合，进度只在绘制阶段读。
 * [rounded] 是悬浮那一档（两头圆角）；贴底那一档全宽直线、没有圆角。
 */
@Composable
private fun TvThinProgress(position: State<Long>, duration: Long, fade: State<Float>, live: Boolean = false, rounded: Boolean = true) {
    val shown by remember(fade) { derivedStateOf { fade.value > 0.001f } }
    if (!shown) return
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val fill = MaterialTheme.colorScheme.primary
    Spacer(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = fade.value }
            .drawBehind {
                val radius = if (rounded) CornerRadius(size.height / 2f) else CornerRadius.Zero
                drawRoundRect(track, cornerRadius = radius)
                val fraction = if (!live && duration > 0) (position.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
                drawRoundRect(fill, size = Size(size.width * fraction, size.height), cornerRadius = radius)
            },
    )
}

/** 环境模式右上角的时钟，随环境模式淡入淡出；不在环境模式时不组合，不挂系统时间广播。 */
@Composable
private fun TvClock(fade: State<Float>) {
    val shown by remember(fade) { derivedStateOf { fade.value > 0.001f } }
    if (shown) AmbientClock(Modifier.graphicsLayer { alpha = fade.value })
}

/**
 * 全屏歌词页里快退快进的浮层提示：图标 + 步长 + 当前位置，压在细进度上面 1.2 秒后淡出。
 * 直播没有进度可拖，[live] 为 true 时什么都不显示。连按时每次重新开始计时；
 * 透明度只在图层里读，进出各重组一次，淡出过程不重组。
 */
@Composable
private fun TvSeekHint(hint: SeekHint, position: State<Long>, duration: Long, live: Boolean, modifier: Modifier = Modifier) {
    val tick = hint.tick
    val alpha = remember { Animatable(0f) }
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(tick) {
        if (tick == 0L) return@LaunchedEffect
        alpha.snapTo(1f)
        shown = true
        delay(TvSeekHintMs)
        alpha.animateTo(0f, tween(400))
        shown = false
    }
    if (live || !shown) return
    val forward = hint.deltaMs > 0
    val step = abs(hint.deltaMs / 1_000L)
    val elapsed = formatTime(position.value)
    Surface(
        modifier.graphicsLayer { this.alpha = alpha.value },
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.92f),
    ) {
        Row(
            Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                if (forward) Icons.Filled.FastForward else Icons.Filled.FastRewind,
                null,
                Modifier.size(26.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text("$step 秒", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            // 时长未知（在线流没有 Content-Length）时报不出总长度，只报当前位置
            Text(
                if (duration > 0) "$elapsed / ${formatTime(duration)}" else elapsed,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 快退快进提示停留时长：连按时每次重新开始计时。 */
private const val TvSeekHintMs = 1_200L

/** 快退快进提示离屏幕底边的距离：细进度上面 [TvDp.HintGap]。 */
private val TvSeekHintBottom = (TvDp.DockBottom + TvDp.ThinHeight + TvDp.HintGap).dp

/**
 * 电视播放页的摆放：过渡进度 [stage]（0 控制条显示，1 环境模式）只在测量和摆放阶段读，逐帧不重组。
 * 封面按环境模式的大小测量一次，默认模式用图层缩小，过渡中不重新排版封面；歌词栏逐帧改高度（只重新测量列表）。
 * [column] 不为 null 时环境模式按封面一栏摆（[coverColumn]）：封面飞到左半屏，歌名歌手挪到封面下面，歌词（或舞台的文字区）在右边。
 * [nowPlaying]：左上放「正在播放」，舞台顶上和开时钟时一样让出那一条。
 * [panelEnd] 是动画面板从右边盖住的宽度：封面一栏按面板左边那一块算。
 */
private class TvStagePolicy(
    private val stage: State<Float>,
    private val ambient: Boolean,
    private val clock: Boolean,
    private val stageInsets: StageInsets,
    private val bottomChrome: PlayerBottomChrome,
    private val clockEnd: State<Dp>,
    private val progressStyle: TvProgressStyle,
    private val column: CoverColumnStyle?,
    private val nowPlaying: Boolean,
    private val panelEnd: State<Dp>,
) : MultiContentMeasurePolicy {
    override fun MeasureScope.measure(measurables: List<List<Measurable>>, constraints: Constraints): MeasureResult {
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val p = stage.value
        val unit = density
        val side = (TvDp.SideInset * unit).roundToInt()
        val dock = measurables[SlotDock].first().measure(Constraints.fixedWidth((width - side * 2).coerceAtLeast(0)))
        val dockTop = height - (TvDp.DockBottom * unit).roundToInt() - dock.height
        // 控制条占的那一截（含它离底边的让位）；环境模式下控制条淡出，只剩细进度，仍按控制条让开，免得胶囊在唤醒前后跳一下
        bottomChrome.report(PlayerBottomChrome.Tv, height - dockTop)
        val pill = measurables[SlotPill].firstOrNull()?.measure(Constraints(maxWidth = width))
        val flush = progressStyle != TvProgressStyle.Float
        val frame = tvStageFrame(width.toFloat(), height.toFloat(), dockTop.toFloat(), (pill?.height ?: 0).toFloat(), clock, unit, flush)

        // 环境模式的文字区（舞台安全区）：左右按封面左边距留边，顶上让开时钟或「正在播放」，底下让开细进度（贴底、隐藏时只留 32dp）
        val edge = TvDp.CoverStart * unit
        val stageTop = (if (clock || nowPlaying) TvDp.StageTopClock else TvDp.StageTop) * unit
        val stageBottom = (if (flush) TvDp.StageBottomFlush else TvDp.StageBottom) * unit
        val panel = if (column != null) panelEnd.value.toPx() else 0f
        val right = (width - maxOf(edge, panel)).coerceAtLeast(edge)
        val safe = Rect(edge, stageTop, right, height - stageBottom)
        val area = Rect(0f, stageTop, width - panel, height - stageBottom)

        val coverSide = frame.coverAmbient.roundToInt()
        val cover = measurables[SlotCover].first().measure(Constraints.fixed(coverSide, coverSide))
        // 封面一栏：歌名歌手先按栏宽量，再拿量到的高定封面大小和位置
        val metaWidth = if (ambient && column != null) {
            coverColumnMetaWidth(column, safe, area, unit, tv = true)
        } else {
            frame.titleWidth(ambient)
        }
        val meta = measurables[SlotMeta].firstOrNull()?.measure(Constraints(maxWidth = metaWidth.roundToInt().coerceAtLeast(0)))
        val col = column?.let { coverColumn(it, safe, area, (meta?.height ?: 0).toFloat(), unit, tv = true) }
        val metaY = TvDp.MetaTop * unit
        val textX = if (col != null) lerp(frame.textX(0f), col.text.left, p) else frame.textX(p)
        val metaBottom = metaY + (meta?.height ?: 0)
        val lyricsTop = if (col != null) lerp(frame.lyricsTop(0f, metaBottom), col.text.top, p) else frame.lyricsTop(p, metaBottom)
        val lyricsHeight = (frame.lyricsBottom(p) - lyricsTop).roundToInt().coerceAtLeast(0)
        // 歌词栏宽只在进出环境模式时变一次（封面一栏时右边那一块更窄），过渡中不重新折行
        val lyricsWidth = if (ambient && col != null) col.text.width else frame.lyricsWidth
        // 歌词行自带 8dp 横向内边距，整栏往左挪 8dp，字和歌名左对齐
        val rowPadding = (8 * unit).roundToInt()
        val lyrics = measurables[SlotLyrics].firstOrNull()
            ?.measure(Constraints.fixed((lyricsWidth.roundToInt() + rowPadding * 2).coerceAtLeast(0), lyricsHeight))
        val notice = measurables[SlotNotice].firstOrNull()?.measure(Constraints(maxWidth = frame.lyricsWidth.roundToInt().coerceAtLeast(0)))
        val thinHeight = (TvDp.ThinHeight * unit).roundToInt()
        val thin = measurables[SlotThin].firstOrNull()
            ?.measure(Constraints.fixed(if (flush) width else (width - side * 2).coerceAtLeast(0), thinHeight))
        val clockText = measurables[SlotClock].firstOrNull()?.measure(Constraints())
        // 歌词动画舞台整屏；可用区是整屏（黑胶按半屏摆），要封面一栏时文字区从栏右边起
        val stagePlaceable = measurables[SlotStage].firstOrNull()?.let {
            stageInsets.set(top = stageTop, bottom = stageBottom, start = col?.text?.left ?: edge, end = edge)
            stageInsets.setArea(0f, 0f)
            it.measure(Constraints.fixed(width, height))
        }

        return layout(width, height) {
            // 封面一栏时封面和歌名要压在舞台上面（AMLL、Rush 自己画整屏背景），舞台先摆；
            // 否则封面随环境模式淡出，舞台照旧盖在它上面
            if (col != null) stagePlaceable?.place(0, 0)
            val coverSize = if (col != null) lerp(frame.coverDefault, col.cover.width, p) else frame.coverSize(p)
            val coverX = if (col != null) lerp(edge, col.cover.left, p) else edge
            val coverY = if (col != null) lerp(TvDp.CoverTop * unit, col.cover.top, p) else frame.coverY(p)
            val coverScale = coverSize / coverSide.coerceAtLeast(1)
            cover.placeWithLayer(coverX.roundToInt(), coverY.roundToInt()) {
                scaleX = coverScale
                scaleY = coverScale
                transformOrigin = TransformOrigin(0f, 0f)
            }
            if (col != null) {
                meta?.place(lerp(frame.textX(0f), col.metaX, p).roundToInt(), lerp(metaY, col.metaY, p).roundToInt())
            } else {
                meta?.place(textX.roundToInt(), metaY.roundToInt())
            }
            pill?.place((TvDp.CoverStart * unit).roundToInt(), frame.pillY.roundToInt())
            if (col == null) stagePlaceable?.place(0, 0)
            lyrics?.place(textX.roundToInt() - rowPadding, lyricsTop.roundToInt())
            if (flush) thin?.place(0, height - thinHeight) else thin?.place(side, height - (TvDp.DockBottom * unit).roundToInt())
            val clockRight = maxOf(TvDp.ClockEnd * unit, clockEnd.value.toPx())
            clockText?.place(width - clockRight.roundToInt() - clockText.width, (TvDp.ClockTop * unit).roundToInt())
            notice?.place(frame.textX(0f).roundToInt(), dockTop - (TvDp.NoticeGap * unit).roundToInt() - notice.height)
            // 最后摆放：控制条盖在歌词栏和光晕上面
            dock.place(side, dockTop)
        }
    }
}

/**
 * [tvStageFrame] 的结果（px）。默认模式和环境模式的端点在这里定好，过渡中的值按进度 p 插值。
 * 位置按设计稿从左上（封面、文字）、右上（时钟）、底边（控制条、细进度）量；屏幕更大时歌词栏变宽变高。
 */
internal class TvStageFrame(
    /** 默认模式封面边长：设计稿 280，屏幕矮时缩小，保证音源胶囊不压到控制条。 */
    val coverDefault: Float,
    /** 环境模式封面边长：比默认大 20dp（设计稿 300）。 */
    val coverAmbient: Float,
    /** 歌词栏可见文字宽度：两种模式相同，进出环境模式不重新折行。 */
    val lyricsWidth: Float,
    val pillY: Float,
    private val titleDefaultWidth: Float,
    private val titleAmbientWidth: Float,
    private val lyricsDefaultBottom: Float,
    private val lyricsAmbientBottom: Float,
    private val unit: Float,
) {
    fun coverSize(p: Float): Float = lerp(coverDefault, coverAmbient, p)

    fun coverY(p: Float): Float = lerp(TvDp.CoverTop, TvDp.CoverTopAmbient, p) * unit

    /** 歌名和歌词栏的左边：紧跟封面右边 48dp，封面放大时一起右移。 */
    fun textX(p: Float): Float = TvDp.CoverStart * unit + coverSize(p) + TvDp.TextGap * unit

    /** 歌名区的视觉宽度上限；环境模式右边给时钟留位（时钟关了就不留）。 */
    fun titleWidth(ambient: Boolean): Float = if (ambient) titleAmbientWidth else titleDefaultWidth

    /** 歌词栏顶边：设计稿位置，歌名折成两行时往下让。 */
    fun lyricsTop(p: Float, metaBottom: Float): Float =
        max(lerp(TvDp.LyricsTop, TvDp.LyricsTopAmbient, p) * unit, metaBottom + TvDp.MetaGap * unit)

    fun lyricsBottom(p: Float): Float = lerp(lyricsDefaultBottom, lyricsAmbientBottom, p)
}

/**
 * 纯函数，便于测试：[width] × [height] 是屏幕，[dockTop] 是控制条顶边，[pillHeight] 是音源胶囊高度，[unit] 是每 dp 的像素数。
 */
internal fun tvStageFrame(
    width: Float,
    height: Float,
    dockTop: Float,
    pillHeight: Float,
    clock: Boolean,
    unit: Float,
    flush: Boolean = false,
): TvStageFrame {
    val room = dockTop - TvDp.PillDockGap * unit - pillHeight - TvDp.PillGap * unit - TvDp.CoverTop * unit
    val coverDefault = room.coerceIn(TvDp.CoverMin * unit, TvDp.CoverMax * unit)
    val coverAmbient = coverDefault + TvDp.CoverGrow * unit
    val textDefault = TvDp.CoverStart * unit + coverDefault + TvDp.TextGap * unit
    val textAmbient = TvDp.CoverStart * unit + coverAmbient + TvDp.TextGap * unit
    val titleAmbientEnd = if (clock) TvDp.TitleClockEnd else TvDp.TitleEnd
    return TvStageFrame(
        coverDefault = coverDefault,
        coverAmbient = coverAmbient,
        lyricsWidth = (width - textDefault - TvDp.LyricsEnd * unit).coerceAtLeast(0f),
        pillY = TvDp.CoverTop * unit + coverDefault + TvDp.PillGap * unit,
        titleDefaultWidth = (width - textDefault - TvDp.TitleEnd * unit).coerceAtLeast(0f),
        titleAmbientWidth = (width - textAmbient - titleAmbientEnd * unit).coerceAtLeast(0f),
        lyricsDefaultBottom = dockTop - TvDp.LyricsDockGap * unit,
        // 细进度贴底或隐藏时底下少一条横带，歌词往下多排 24dp
        lyricsAmbientBottom = height - (if (flush) TvDp.LyricsAmbientBottomFlush else TvDp.LyricsAmbientBottom) * unit,
        unit = unit,
    )
}

/** 设计稿（960×540dp）里的尺寸，单位 dp。 */
internal object TvDp {
    const val SideInset = 48f
    const val DockBottom = 24f
    const val CoverStart = 72f
    const val CoverTop = 50f
    const val CoverTopAmbient = 60f
    const val CoverMax = 280f
    const val CoverMin = 160f
    const val CoverGrow = 20f
    const val TextGap = 48f
    const val MetaTop = 46f
    const val MetaGap = 12f
    const val TitleEnd = 56f
    const val TitleClockEnd = 150f
    const val LyricsTop = 136f
    const val LyricsTopAmbient = 128f
    const val LyricsEnd = 60f
    const val LyricsDockGap = 12f
    const val LyricsAmbientBottom = 42f
    const val LyricsAmbientBottomFlush = 18f
    const val PillGap = 20f
    const val PillDockGap = 16f
    const val NoticeGap = 10f
    const val ThinHeight = 3f
    /** 快退快进提示离细进度的间距。 */
    const val HintGap = 20f
    const val ClockEnd = 56f
    const val ClockTop = 40f

    /** 环境模式歌词动画的安全区：顶边（开着时钟时让到时钟下面）、底边。 */
    const val StageTop = 48f
    const val StageTopClock = 104f
    const val StageBottom = 56f

    /** 细进度贴底或隐藏时舞台底边只留 32dp。 */
    const val StageBottomFlush = 32f

    /** 「正在播放」胶囊的左上角：左边和时钟右边对称，顶边比时钟高 4dp（胶囊 64dp 高，和时钟两行对齐）。 */
    const val NowPlayingStart = 56f
    const val NowPlayingTop = 36f
}

private const val SlotCover = 0
private const val SlotMeta = 1
private const val SlotPill = 2
private const val SlotLyrics = 3
private const val SlotNotice = 4
private const val SlotDock = 5
private const val SlotThin = 6
private const val SlotClock = 7
private const val SlotStage = 8

/** 电视环境模式舞台的正文字号（sp）。 */
private const val TV_STAGE_SP = 40f

private val DockCorner = 38.dp
private const val TitleAmbientScale = 30f / 34f
private const val ArtistAmbientScale = 19f / 20f
private val TitleStyle = TextStyle(fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.Black)
private val ArtistStyle = TextStyle(fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium)
