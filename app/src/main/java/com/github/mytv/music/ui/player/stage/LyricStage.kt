package com.github.mytv.music.ui.player.stage

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.data.LyricStagePrefs
import com.github.mytv.music.data.NomandBackdropPrefs
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.StageBackdropStyle
import com.github.mytv.music.playback.PlaybackClock
import com.github.mytv.music.playback.RhythmAnalyzer
import com.github.mytv.music.playback.RhythmTimeline
import com.github.mytv.music.ui.ParsedLyrics
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.player.BackdropScrim
import com.github.mytv.music.ui.player.LocalLyricFont
import com.github.mytv.music.ui.player.RhythmFeed
import com.github.mytv.music.ui.player.TvFrameGate
import com.github.mytv.music.ui.player.rememberSystemAnimationsOff
import com.github.mytv.music.ui.theme.LocalAppearance
import com.github.mytv.music.ui.player.share.LocalLyricPickProbe
import com.github.mytv.music.ui.player.share.pickShareAction
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 全屏歌词舞台的宿主：按 [mode] 画歌词动画，铺满整页，文字排在 [insets] 划出的安全区里。
 *
 * - 经典模式、没有同步歌词（加载中、未同步的纯文本、没有歌词且模式不画空场）、文字区（舞台扣掉 [insets] 上下边）
 *   矮过模式的 [LyricVisualizer.minTextHeight] 时，交给 [classic]（现有的 LyricsList，参数原样），画面和原来一个像素都不差。
 *   [classic] 是必传的：哪种排法退回经典都得有字，横屏手机曾经因为宽布局没传它而整页空白。
 * - 其他模式：一个帧循环（电视限 30 帧）推进 [StageClock]、当前句和律动；模式切换时交叉淡入淡出。
 *   页面不在组合里时循环自然停；暂停时只在跳转后更新一次时间；减少动态效果时不跑循环，只在换句时更新。
 * - 宿主副行（翻译或罗马音）画在安全区底部；开着频谱时往上让出底部全宽频谱舞台。
 * - 自己画背景的模式在等歌词时（加载中、换歌后新歌词还没到）留在模式里画空场，不退回经典：
 *   这时宿主流光背景已经停了，经典会落在一块素底上，等歌词到了又闪回模式背景。
 * - [seek] 接到播放器，只有 [LyricVisualizer.interactive] 的模式用它（点一句跳过去）。
 * - 动画面板开在旁边时（平板、横屏、书本姿态、电视）：[coverEnd] 是面板从右边盖住的宽度，文字区让开它（开关面板时平滑收放）；
 *   [tag] 在文字区左上角标“预览：… · 还没保存”（草稿）或“正在用：…”。[modeFade] 是换模式的淡入淡出（保存并应用时 0.4 秒）。
 */
@Composable
internal fun LyricStage(
    mode: LyricVisualizer,
    lyrics: ParsedLyrics,
    loading: Boolean,
    position: State<Long>,
    playing: Boolean,
    song: Song,
    prefs: LyricStagePrefs,
    textSp: Float,
    insets: StageInsets,
    modifier: Modifier = Modifier,
    edgeFade: Dp = 0.dp,
    seek: (Long) -> Unit = {},
    tag: StageTag? = null,
    coverEnd: Dp = 0.dp,
    modeFade: FiniteAnimationSpec<Float>? = null,
    classic: @Composable (Modifier) -> Unit,
) {
    // 设备档位（模糊默认开不开）要在读任何模式设置之前定下来
    ResolveStageDevice()
    // 换歌后头一两帧，解析器还拿着上一首的结果（新原文是空串，解析还没回来）：记下这份歌词是哪首歌时到的，对不上就是旧词。
    // 空歌词不算：两首都没词时解析结果不会换，按“没有歌词”走
    val lyricsSong = remember(lyrics) { song.key }
    val stale = lyricsSong != song.key && lyrics.raw.isNotBlank()
    val density = LocalDensity.current
    val reduceMotion = LocalAppearance.current.reduceMotion || rememberSystemAnimationsOff()
    // 排法写的安全区再让开面板：面板盖住的右边那一截不排字；有标签时文字区顶上让出标签那一条
    // （专注歌词的标题行紧贴在文字区上面，标签放不进中间的空隙）。判断太矮退回经典仍按排法的安全区，开面板不会换成经典
    val spatial = if (reduceMotion) snap<Dp>() else MaterialTheme.motionScheme.defaultSpatialSpec<Dp>()
    val coverEndPx = animateDpAsState(coverEnd, spatial, label = "stageCoverEnd")
    val tagReserve = animateDpAsState(if (tag != null) StageTagReserve else 0.dp, spatial, label = "stageTagReserve")
    val adjusted = remember { StageInsets() }
    val fade = if (reduceMotion) snap<Float>() else modeFade ?: MaterialTheme.motionScheme.defaultEffectsSpec()
    BoxWithConstraints(
        modifier.layout { measurable, constraints ->
            adjusted.set(insets.top + tagReserve.value.toPx(), insets.bottom, insets.start, max(insets.end, coverEndPx.value.toPx()))
            adjusted.setOuter(insets.outerTop, insets.outerBottom)
            // 面板盖住的那一截也不算可用区：黑胶按可用区分两半，面板开着时唱片和歌词一起往左收
            val areaEnd = if (insets.areaEnd >= 0f) max(insets.areaEnd, coverEndPx.value.toPx()) else -1f
            adjusted.setArea(insets.areaStart, areaEnd)
            adjusted.coverSlot = insets.coverSlot
            val placeable = measurable.measure(constraints)
            layout(placeable.width, placeable.height) { placeable.place(0, 0) }
        },
    ) {
        val noLyrics = lyrics.raw.isBlank() && !loading
        // 安全区由排法在测量阶段写好、再量舞台，这里（舞台的测量阶段）读到的已经是这一帧的值
        val textHeight = maxHeight - with(density) { (insets.top + insets.bottom).toDp() }
        val waiting = stale || (loading && (lyrics.raw.isBlank() || !lyrics.synced))
        val spectrumHeight = spectrumStageHeight(maxHeight.value.roundToInt(), LocalAppWindow.current.isTv)
        // 画 Latent 的模式等歌词时也留在模式里：不然每次换歌都要在 Latent 和经典流光之间闪一下
        val holdInMode = waiting && (!mode.hostBackground || mode.paintsLatent)
        val usesClassic = stageUsesClassic(mode, textHeight, noLyrics, lyrics.synced, holdInMode)
        StageLatent(!usesClassic && mode.paintsLatent, prefs.backdrop, prefs.nomand, song.cover, song.key, playing, edgeFade, fade)
        if (usesClassic) {
            classic(Modifier.fillMaxSize().stageSafePadding(adjusted))
        } else {
            Crossfade(mode, Modifier.fillMaxSize(), fade, label = "lyricStageMode") { shown ->
                StageHost(shown, lyrics, waiting, position, playing, song, prefs, textSp, adjusted, spectrumHeight, edgeFade, seek)
            }
        }
        if (tag != null) StageTagChip(tag, insets)
    }
}

/**
 * 播放页的流光背景，给想直接用它当背景的模式（AMLL 的“流光”）：[draw] 按播放页当前的参数画一份 LyricsBackdrop。
 * [hostVisible] 时宿主自己的流光还铺在舞台下面（电视、桌面姿态），模式什么都不画、让它透出来就行；
 * 手机歌词页、平板专注里宿主背景会停掉，这时模式在自己的 Background 里画这一份。缩略图、预览里没有（null）。
 * [scrim] 是播放页此刻的遮罩样式，模式自己画的背景（AMLL 的网格）上叠同样一层。
 */
@androidx.compose.runtime.Stable
internal class StageBackdrop(val hostVisible: Boolean, val scrim: BackdropScrim, val draw: @Composable (Modifier) -> Unit)

internal val LocalStageBackdrop = compositionLocalOf<StageBackdrop?> { null }

/**
 * 舞台这会儿画不画 Latent（[LyricVisualizer.paintsLatent] 的模式、没有退回经典）。宿主据此在 Latent 盖满整页时停掉经典流光；
 * 同一时间可能有两个舞台（过渡中），按舞台分别记。
 */
@androidx.compose.runtime.Stable
internal class StageLatentReport {
    private val owners = mutableStateListOf<Any>()

    val shown: Boolean get() = owners.isNotEmpty()

    fun set(owner: Any, on: Boolean) {
        if (on && owner !in owners) owners.add(owner) else if (!on) owners.remove(owner)
    }
}

internal val LocalStageLatent = compositionLocalOf<StageLatentReport?> { null }

/**
 * Folia 七个模组的宿主背景（[style] 选隐现、隐现静止、封面渐变、几何或纯色）。画在换模式的 Crossfade 外面：
 * 换成同样用宿主背景的模式时背景不重来（上游也是背景留着、只换样式）；和经典、自己画背景的模式之间按换模式的 [spec]
 * 淡入淡出。不叠播放页遮罩（背景自己带底色），和自己画背景的模式一样往外铺到窗口边缘、在桌面姿态上下边渐隐。
 */
@Composable
private fun StageLatent(
    show: Boolean,
    style: StageBackdropStyle,
    nomand: NomandBackdropPrefs,
    cover: String,
    seed: String,
    playing: Boolean,
    edgeFade: Dp,
    spec: FiniteAnimationSpec<Float>,
) {
    val report = LocalStageLatent.current
    val owner = remember { Any() }
    SideEffect { report?.set(owner, show) }
    DisposableEffect(report) { onDispose { report?.set(owner, false) } }
    val alpha = animateFloatAsState(if (show) 1f else 0f, spec, label = "stageLatent")
    val visible by remember { derivedStateOf { alpha.value > 0f } }
    if (!show && !visible) return
    FoliaBackdrop(
        style = style,
        cover = cover,
        seed = seed,
        playing = playing,
        nomand = nomand,
        modifier = Modifier
            .fillMaxSize()
            // 只画一张图，逐次乘透明度就够，不用离屏（离屏会把铺到系统栏下面的那一截裁掉）
            .graphicsLayer {
                this.alpha = alpha.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .stageEdgeFade(edgeFade)
            .bleedToWindowEdges(),
    )
}

/** 舞台左上角的标签：[preview] 时是草稿预览（黄底），否则是“正在用”（半透明黑底）。 */
@androidx.compose.runtime.Immutable
internal data class StageTag(val text: String, val preview: Boolean)

/** 标签摆在排法给的文字区左上角，文字往下让出 [StageTagReserve]。 */
@Composable
private fun StageTagChip(tag: StageTag, insets: StageInsets) {
    val background = if (tag.preview) Color(0xFFFFD54F) else Color.Black.copy(alpha = 0.45f)
    val content = if (tag.preview) Color(0xFF3A2A00) else Color.White
    Row(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val x = insets.start.roundToInt()
                val y = insets.top.roundToInt()
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(IntOffset(x, y)) }
            }
            .clip(RoundedCornerShape(12.dp))
            .background(background)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Filled.AutoAwesome, null, Modifier.size(16.dp), tint = content)
        Text(tag.text, color = content, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * 舞台退不退回经典列表：选的就是经典；文字区 [textHeight] 矮过模式要的高度（[stageTooShort]）；
 * 或者没有同步歌词——没有歌词且模式不画空场、只有未同步的纯文本。自己画背景的模式等歌词时（[holdInMode]）留在模式里。
 */
internal fun stageUsesClassic(
    mode: LyricVisualizer,
    textHeight: Dp,
    noLyrics: Boolean,
    synced: Boolean,
    holdInMode: Boolean,
): Boolean = mode.id == ClassicVisualizer.id || stageTooShort(mode, textHeight) ||
    (!holdInMode && ((noLyrics && !mode.drawsWithoutLyrics) || (!noLyrics && !synced)))

/**
 * 舞台因为歌词退回经典：[stageUsesClassic] 里歌词那两条（[blank] 没有歌词且模式不画空场，有歌词但没同步）。
 * 宿主拿它摆封面（[rememberLyricsFallback]）。
 */
internal fun lyricsFallBack(mode: LyricVisualizer, blank: Boolean, synced: Boolean): Boolean =
    mode.id != ClassicVisualizer.id && if (blank) !mode.drawsWithoutLyrics else !synced

/**
 * 选的模式这会儿是不是因为歌词退回了经典（[lyricsFallBack]），给宿主摆封面用：退回经典时宿主照经典放封面一栏，
 * 不然黑胶这类自己画封面、或者不要封面一栏的模式退回经典后整页一张封面都没有。
 * 加载中、换歌后旧词还没换掉时沿用上一次的结论，免得每次换歌封面在两种摆法之间来回飞；文字区太矮那一条在测量阶段才知道，不管。
 */
@Composable
internal fun StageBinding.rememberLyricsFallback(loading: Boolean, songKey: String): Boolean {
    val lyricsSong = remember(lyrics) { songKey }
    val last = remember { booleanArrayOf(false) }
    if (!loading && (lyricsSong == songKey || lyrics.raw.isBlank())) {
        last[0] = lyricsFallBack(mode, lyrics.raw.isBlank(), lyrics.synced)
    }
    return last[0]
}

/**
 * 文字区放不下 [mode]。量的是扣掉安全区后的文字区，不是整窗：横屏手机整窗常常不到 320dp，
 * 文字区却还有 220dp 上下，按整窗判会把所有动画都关掉。
 */
internal fun stageTooShort(mode: LyricVisualizer, textHeight: Dp): Boolean = textHeight < mode.minTextHeight

/**
 * 播放页传给各排法的舞台参数：正在显示的模式、动画设置、没按“歌词下面那一行”改写过的歌词（舞台自己按设置取副行），
 * 和打开动画面板。动画面板开在舞台旁边时，[mode]、[prefs] 是草稿（预览），[tag] 是左上角的标签，
 * [coverEnd] 是面板盖住的右边宽度；[modeFade] 是换模式的过渡（保存并应用时 0.4 秒，平常 null 用默认）。
 */
@androidx.compose.runtime.Immutable
internal class StageBinding(
    val mode: LyricVisualizer,
    val prefs: LyricStagePrefs,
    val lyrics: ParsedLyrics,
    val tag: StageTag? = null,
    val coverEnd: Dp = 0.dp,
    val modeFade: FiniteAnimationSpec<Float>? = null,
    val onOpenSheet: () -> Unit,
) {
    /** 不是经典：舞台接管整页（手机歌词页、平板专注、电视环境模式）。 */
    val custom: Boolean get() = mode.id != ClassicVisualizer.id
}

/** 经典列表放进安全区：按安全区留边，安全区在测量阶段才知道，这里只在布局阶段读。 */
internal fun Modifier.stageSafePadding(insets: StageInsets): Modifier = layout { measurable, constraints ->
    val left = insets.start.toInt()
    val top = insets.top.toInt()
    val horizontal = left + insets.end.toInt()
    val vertical = top + insets.bottom.toInt()
    val width = if (constraints.hasBoundedWidth) (constraints.maxWidth - horizontal).coerceAtLeast(0) else Constraints.Infinity
    val height = if (constraints.hasBoundedHeight) (constraints.maxHeight - vertical).coerceAtLeast(0) else Constraints.Infinity
    val placeable = measurable.measure(
        Constraints(
            minWidth = width.takeIf { constraints.hasBoundedWidth && constraints.minWidth > 0 } ?: 0,
            maxWidth = width,
            minHeight = height.takeIf { constraints.hasBoundedHeight && constraints.minHeight > 0 } ?: 0,
            maxHeight = height,
        ),
    )
    layout(constraints.maxWidth.takeIf { constraints.hasBoundedWidth } ?: placeable.width + horizontal,
        constraints.maxHeight.takeIf { constraints.hasBoundedHeight } ?: placeable.height + vertical) {
        placeable.place(left, top)
    }
}

/**
 * 舞台上下边缘渐隐 [edge]（最多各占四分之一高）。桌面姿态的上半屏夹在顶栏和折痕之间，年轮、波光这类铺开的效果
 * 在两条边上硬切很显眼；整块离屏合成一次再用竖向遮罩擦。调用方要把文字安全区让出这两条带。
 */
private fun Modifier.stageEdgeFade(edge: Dp): Modifier {
    if (edge <= 0.dp) return this
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithCache {
            val band = if (size.height > 0f) (edge.toPx() / size.height).coerceAtMost(0.25f) else 0f
            val mask = Brush.verticalGradient(
                0f to Color.Transparent,
                band to Color.Black,
                1f - band to Color.Black,
                1f to Color.Transparent,
            )
            onDrawWithContent {
                drawContent()
                if (band > 0f) drawRect(mask, blendMode = BlendMode.DstIn)
            }
        }
}

@Composable
private fun StageHost(
    mode: LyricVisualizer,
    lyrics: ParsedLyrics,
    waiting: Boolean,
    position: State<Long>,
    playing: Boolean,
    song: Song,
    prefs: LyricStagePrefs,
    textSp: Float,
    insets: StageInsets,
    spectrumHeight: Dp,
    edgeFade: Dp,
    seek: (Long) -> Unit,
) {
    val context = LocalContext.current
    val window = LocalAppWindow.current
    val reduceMotion = LocalAppearance.current.reduceMotion || rememberSystemAnimationsOff()
    val tv = window.isTv
    // 等歌词时不给句子：模式画空场，不会把上一首的词再演一遍
    val lines = remember(lyrics, waiting) { if (waiting) emptyList() else stageLines(lyrics) }
    val clock = remember { StageClock() }
    val lineIndex = remember { mutableIntStateOf(-1) }
    val paused = rememberUpdatedState(!playing)
    val analyzer = remember(context) { (context.applicationContext as? MyMusicApp)?.rhythmAnalyzer }
    val raw = prefs.settingsFor(mode.id)
    val settings = remember(mode, raw) { SettingValues(mode.settings, raw) }
    // 要不要律动按设置问模式：Rush 只有背景选“律动”时才要，换成别的背景就不再白跑分析
    val modeAudio = mode.wantsAudio(settings)
    val wantsAudio = analyzer != null && !reduceMotion && (modeAudio || prefs.spectrum)
    val audio = remember(wantsAudio) { if (wantsAudio) StageAudio() else null }
    if (wantsAudio) RhythmFeed(analyzer, playing)

    val colors = rememberStageColors(song.cover)
    // 频谱从安全区底部向上铺，文字和宿主副行让出整个舞台高度及一小段间距
    val reserve = if (prefs.spectrum && audio != null) with(LocalDensity.current) { (spectrumHeight + SpectrumGap).toPx() } else 0f
    val touch = mode.interactive && !tv
    val display = remember(textSp, reduceMotion, tv, window.widthDp, window.heightDp, insets, reserve, touch) {
        StageDisplay(
            textSp,
            reduceMotion,
            tv,
            wide = tv || window.widthDp > window.heightDp,
            insets = insets,
            reserveBottom = reserve,
            touch = touch,
        )
    }
    val seekState = rememberUpdatedState(seek)
    val seekToLine = remember { { ms: Long -> seekState.value(ms) } }
    val font = LocalLyricFont.current
    val ctx = remember(lines, song.key, colors, display, settings, audio, prefs.subline, mode, modeAudio, font) {
        LyricStageContext(
            lines = lines,
            song = song,
            seed = stableHash(song.key.ifBlank { song.title + song.artist }),
            clock = clock,
            lineIndex = lineIndex,
            paused = paused,
            colors = colors,
            display = display,
            settings = settings,
            audio = audio.takeIf { modeAudio },
            subline = prefs.subline,
            seek = seekToLine,
            font = font,
        )
    }

    StageFrames(lines, clock, lineIndex, position, playing, reduceMotion, tv, audio, analyzer)

    Box(Modifier.fillMaxSize().stageEdgeFade(edgeFade)) {
        if (!mode.hostBackground) mode.Background(ctx, Modifier.fillMaxSize().bleedToWindowEdges())
        mode.Stage(ctx, Modifier.fillMaxSize())
        if (mode.hostSubtitles) HostSubtitle(ctx, mode)
        if (prefs.spectrum && audio != null) SpectrumLayer(audio, clock, insets, colors, prefs.spectrumStyle, spectrumHeight)
        StageSemantics(ctx)
    }
}

/** 背景往外多铺的四边（像素）。 */
private data class Bleed(val left: Int, val top: Int, val right: Int, val bottom: Int)

/**
 * 自己画背景的模式（动感波光）：舞台和窗口边缘之间只隔着系统栏的留白时，背景往外铺到窗口边缘，
 * 免得状态栏、导航栏那一条露出底下的纯色（流光背景这时已经停了）。隔着别的内容（分栏、边距）的那几边不铺。
 * 背景只按自己的尺寸画，不读安全区，铺大一点不影响文字位置。
 */
@Composable
private fun Modifier.bleedToWindowEdges(): Modifier {
    val bars = WindowInsets.safeDrawing
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    var bleed by remember { mutableStateOf(Bleed(0, 0, 0, 0)) }
    return this
        .onPlaced { coords ->
            val root = coords.findRootCoordinates()
            val at = root.localPositionOf(coords, Offset.Zero)
            val left = at.x.roundToInt()
            val top = at.y.roundToInt()
            val right = root.size.width - left - coords.size.width
            val bottom = root.size.height - top - coords.size.height
            fun pick(gap: Int, bar: Int) = if (gap in 1..bar + 1) gap else 0
            val next = Bleed(
                pick(left, bars.getLeft(density, direction)),
                pick(top, bars.getTop(density)),
                pick(right, bars.getRight(density, direction)),
                pick(bottom, bars.getBottom(density)),
            )
            if (next != bleed) bleed = next
        }
        .layout { measurable, constraints ->
            val b = bleed
            val width = constraints.maxWidth
            val height = constraints.maxHeight
            if (b == Bleed(0, 0, 0, 0) || !constraints.hasBoundedWidth || !constraints.hasBoundedHeight) {
                val placeable = measurable.measure(constraints)
                return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            val placeable = measurable.measure(Constraints.fixed(width + b.left + b.right, height + b.top + b.bottom))
            layout(width, height) { placeable.place(-b.left, -b.top) }
        }
}

/**
 * 舞台的帧循环。播放中每帧：歌词时间 = 最近一次进度 + 帧间隔外推（不往回跳 120ms 以内的抖动），
 * 算当前句，取律动帧，再发布时钟。暂停时不跑循环，只在进度变化（跳转）时发布一次；减少动态效果时只在换句时发布。
 */
@Composable
private fun StageFrames(
    lines: List<StageLine>,
    clock: StageClock,
    lineIndex: androidx.compose.runtime.MutableIntState,
    position: State<Long>,
    playing: Boolean,
    reduceMotion: Boolean,
    tv: Boolean,
    audio: StageAudio?,
    analyzer: RhythmAnalyzer?,
) {
    val feed = remember(analyzer, audio) { if (analyzer != null && audio != null) StageAudioFeed(analyzer, audio) else null }
    if (reduceMotion || !playing) {
        LaunchedEffect(lines, reduceMotion, playing) {
            var anim = 0L
            snapshotFlow { position.value }.collect { ms ->
                val index = stageLineIndex(lines, ms, lineIndex.intValue)
                // 减少动态效果：只在换句时更新一次画面；暂停：跳转后更新到新位置
                if (reduceMotion && index == lineIndex.intValue && clock.ms != 0L) return@collect
                lineIndex.intValue = index
                if (!reduceMotion) anim = (clock.seconds * 1e9).toLong()
                feed?.clear()
                clock.publish(ms, anim, 0f)
            }
        }
        return
    }
    LaunchedEffect(lines, tv, feed) {
        var basePos = position.value
        var baseNanos = withFrameNanos { it }
        var lastMs = basePos
        var lastNanos = baseNanos
        var anim = (clock.seconds * 1e9).toLong()
        while (true) {
            withFrameNanos { now ->
                if (tv && !TvFrameGate.due(now)) return@withFrameNanos
                val pos = position.value
                if (pos != basePos) {
                    basePos = pos
                    baseNanos = now
                }
                val estimate = basePos + (now - baseNanos) / 1_000_000
                // 进度每 100ms 校准一次，外推会略超前；小幅回拉不往回走，跳转（大幅往回）照跳
                val ms = if (estimate < lastMs && lastMs - estimate < JITTER_MS) lastMs else estimate
                val dt = ((now - lastNanos) / 1e9f).coerceIn(0f, 0.1f)
                anim += (dt * 1e9).toLong()
                lastNanos = now
                lastMs = ms
                val index = stageLineIndex(lines, ms, lineIndex.intValue)
                if (index != lineIndex.intValue) lineIndex.intValue = index
                feed?.advance(now, dt)
                clock.publish(ms, anim, dt)
            }
        }
    }
}

/**
 * 按“此刻听到的位置”从分析器取帧，写进 [StageAudio]：响度、三段电平平滑，48 段频谱取最新一帧，低频起拍记数并做包络。
 * 和律动背景各用各的游标，互不影响。
 */
internal class StageAudioFeed(private val analyzer: RhythmAnalyzer, private val audio: StageAudio) {
    private val cursor = RhythmTimeline.Cursor()
    private var lastKickCount = NO_KICK
    private var targetPower = 0f
    private var targetBass = 0f
    private var targetMid = 0f
    private var targetTreble = 0f
    private var quietS = 0f

    fun clear() {
        audio.power = 0f
        audio.bass = 0f
        audio.mid = 0f
        audio.treble = 0f
        audio.kick = 0f
        audio.bands.fill(0f)
        audio.live = false
    }

    fun advance(frameNanos: Long, dt: Float) {
        val audible = analyzer.clock.audibleUs(frameNanos)
        var latest: com.github.mytv.music.playback.RhythmFrame? = null
        if (audible != PlaybackClock.UNSET) {
            analyzer.timeline.drain(cursor, audible) { frame ->
                if (lastKickCount != NO_KICK && frame.kickCount > lastKickCount) {
                    audio.kickCount += frame.kickCount - lastKickCount
                    audio.kick = 1f
                }
                lastKickCount = frame.kickCount
                latest = frame
            }
            val grid = analyzer.beats.gridAt(audible / 1e6)
            audio.bpm = if (grid.confidence >= 0.5f && grid.periodS > 0.0) grid.bpm.toFloat() else 0f
        }
        latest?.let { frame ->
            targetPower = frame.loudness
            targetBass = frame.bass
            targetMid = frame.mid
            targetTreble = frame.treble
            if (frame.bands.size == audio.bands.size) frame.bands.copyInto(audio.bands)
            audio.peakHz = frame.peakHz
            quietS = 0f
        } ?: run { quietS += dt }
        // 半秒没有新帧（暂停、缓冲、没声音）：电平落回 0
        if (quietS > 0.5f) {
            targetPower = 0f
            targetBass = 0f
            targetMid = 0f
            targetTreble = 0f
            for (i in audio.bands.indices) audio.bands[i] *= 0.85f
        }
        audio.live = quietS <= 0.5f && audible != PlaybackClock.UNSET
        audio.power = smooth(audio.power, targetPower, dt, 0.06f, 0.25f)
        audio.bass = smooth(audio.bass, targetBass, dt, 0.05f, 0.2f)
        audio.mid = smooth(audio.mid, targetMid, dt, 0.05f, 0.2f)
        audio.treble = smooth(audio.treble, targetTreble, dt, 0.05f, 0.2f)
        audio.kick = (audio.kick * exp(-dt / KICK_DECAY_S)).let { if (it < 0.01f) 0f else it }
    }

    private fun smooth(current: Float, target: Float, dt: Float, up: Float, down: Float): Float {
        val tau = if (target > current) up else down
        return current + (target - current) * (1f - exp(-dt / tau))
    }

    private companion object {
        const val NO_KICK = -1
        const val KICK_DECAY_S = 0.12f
    }
}

/**
 * 读屏：舞台对外是一个文本节点，内容是当前整句加翻译，不逐字播报。
 * 全屏歌词页能分享时多一个自定义操作「选这一句分享」（当前句，句间按最近唱过的那句）。
 */
@Composable
private fun StageSemantics(ctx: LyricStageContext) {
    val line = ctx.currentLine
    val description = line?.let { listOf(it.text, it.subtitle(ctx.subline)).filter { s -> s.isNotBlank() }.joinToString("，") }.orEmpty()
    val pick = LocalLyricPickProbe.current?.takeIf { it.enabled }
    Spacer(
        Modifier.fillMaxSize().clearAndSetSemantics {
            if (description.isNotEmpty()) contentDescription = description
            if (pick != null) customActions = listOf(pickShareAction(pick, line?.index))
        },
    )
}

/** 舞台标签（约 32dp 高）加和文字的间距。 */
private val StageTagReserve = 42.dp

/** 频谱舞台和歌词之间的留白。 */
private val SpectrumGap = 14.dp
private const val JITTER_MS = 120L
