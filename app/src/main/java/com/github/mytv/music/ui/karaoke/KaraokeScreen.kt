package com.github.mytv.music.ui.karaoke

import android.Manifest
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import coil3.compose.AsyncImage
import com.github.mytv.music.data.Song
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.AudioRoutes
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.KaraokePrefs
import com.github.mytv.music.playback.karaoke.KaraokeState
import com.github.mytv.music.playback.karaoke.MicEngine
import com.github.mytv.music.playback.karaoke.OutputRoute
import com.github.mytv.music.playback.karaoke.PitchReference
import com.github.mytv.music.playback.karaoke.ScoreLevel
import com.github.mytv.music.playback.karaoke.Scorer
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.Posture
import com.github.mytv.music.ui.components.RequestKeepScreenOn
import com.github.mytv.music.ui.components.WavySeekBar
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.player.BackdropScrim
import com.github.mytv.music.ui.player.LyricsBackdrop
import com.github.mytv.music.ui.player.PlayerToolbar
import com.github.mytv.music.ui.player.ToolbarIconButton
import com.github.mytv.music.ui.player.TransportButtonGroup
import com.github.mytv.music.ui.player.TransportGroupSize
import com.github.mytv.music.ui.player.rememberBackdropPulse
import com.github.mytv.music.ui.player.rememberParsedLyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** 进度跳了这么多（拖进度、切歌）就当重新开始，之前的话筒帧不和新位置混在一起。 */
private const val SEEK_JUMP_MS = 2_000L

private enum class StageLayout { Phone, Landscape, Tablet, Book, Tabletop }

/**
 * K 歌整页：标题行（退出、歌名、总分圈、更多）→ 音准线 → KTV 双行歌词 → 下一首 → 进度 →
 * 原唱 / 导唱 / 伴奏 → 按钮组（重唱、播放、切歌）+ 工具栏（升降调、调音）。
 * 手机竖屏、横屏、平板、书本姿态、桌面姿态各有一种排法。没有人声轨（只有实时消人声）或没有话筒时
 * 不出音准线和分数，只放大双行歌词。
 */
@Composable
fun KaraokeScreen(state: MusicUiState, position: State<Long>, actions: MusicActions) {
    val song = state.current
    if (song == null) {
        LaunchedEffect(Unit) { Karaoke.setStage(false) }
        return
    }
    val context = LocalContext.current
    val window = LocalAppWindow.current
    val karaoke by Karaoke.state.collectAsState()
    val prefs by KaraokePrefs.state.collectAsState()
    val exit: () -> Unit = { Karaoke.setStage(false) }
    BackHandler(onBack = exit)
    RequestKeepScreenOn(true)

    val clock = remember { SongClock() }
    val session = remember(song.key) { KaraokeSession(song.key) }
    val playing by rememberUpdatedState(state.playing)
    LaunchedEffect(clock, session) {
        snapshotFlow { position.value to playing }.collect { (ms, on) ->
            val predicted = clock.now()
            clock.update(ms, on)
            if (abs(ms - predicted) > SEEK_JUMP_MS) session.restart(ms)
        }
    }
    val now = rememberFrameTime(clock)

    // 歌词 → KTV 句子（对唱声部、歌词偏移变了重算）
    val lyricsReady = state.lyricsKey == song.key
    val parsed = rememberParsedLyrics(if (lyricsReady) state.lyrics else "", state.lyricText)
    LaunchedEffect(session, parsed.lyrics, state.duration, prefs.duet, session.lyricOffset) {
        session.lines = if (parsed.lyrics.synced) {
            KtvLines.build(parsed.lyrics.lines, state.duration, prefs.duet, session.lyricOffset.toLong())
        } else {
            emptyList()
        }
    }

    // 输出设备：外放时关导唱、人声对齐按设备记
    val initialRoute = remember { AudioRoutes.output(context) to AudioRoutes.input(context) }
    val routes by remember(context) { AudioRoutes.changes(context) }.collectAsState(initial = initialRoute)
    val route = routes.first
    var alignMs by remember(route) { mutableIntStateOf(KaraokePrefs.alignMs(route.key)) }

    // 参考音高：人声轨（平台伴奏版或本机分离）就绪才有；实时消人声的人声估计混着乐器，不拿来打分
    val stemKind = karaoke.active?.takeIf { it != AccompanimentSource.Live }
    LaunchedEffect(session, stemKind, karaoke.mediaId) {
        session.notes = emptyList()
        if (stemKind == null || karaoke.mediaId != song.key) return@LaunchedEffect
        val stem = Karaoke.currentStem?.takeIf { it.mediaId == song.key } ?: return@LaunchedEffect
        session.notes = withContext(Dispatchers.Default) {
            stem.file?.let(PitchReference::cached) ?: PitchReference.extract(stem, stem.file) { !isActive }
        }
    }
    LaunchedEffect(session, session.notes, session.lines, prefs.score) {
        session.scorer = if (session.notes.isNotEmpty() && session.lines.isNotEmpty() && prefs.score != ScoreLevel.Off) {
            Scorer(session.notes, KtvLines.scoreLines(session.lines), prefs.score)
        } else {
            null
        }
        session.restart(clock.now())
    }
    LaunchedEffect(session.scorer, karaoke.keyShift) { session.scorer?.keyShift = karaoke.keyShift }

    // 话筒：有音准线才开；第一次进来没权限就问，拒了就是伴唱模式
    val mic = remember { MicEngine(context.applicationContext) }
    var granted by remember { mutableStateOf(mic.hasPermission()) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) {
        if (!granted && routes.second != null) permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val wantMic = granted && session.hasLane
    LifecycleStartEffect(wantMic, session) {
        session.micOn = wantMic && mic.start()
        onStopOrDispose {
            mic.stop()
            session.micOn = false
        }
    }
    LaunchedEffect(prefs.micGain) { mic.gain = prefs.micGain }
    val align by rememberUpdatedState(alignMs)
    LaunchedEffect(mic, session) {
        mic.frames.collect { frame ->
            if (!clock.playing) return@collect
            val songMs = clock.at(frame.atNanos) - align
            session.trail.add(songMs, frame.midi)
            val scorer = session.scorer ?: return@collect
            scorer.addFrame(songMs, frame.midi)
            session.onScored(scorer.completeUpTo(songMs), SystemClock.uptimeMillis())
        }
    }

    // 对唱时对方的句子留原唱；外放开着话筒时自己的句子关导唱
    val guideOff = prefs.speakerGuideOff && route == OutputRoute.Speaker && session.micOn
    LaunchedEffect(session.lines, guideOff) { Karaoke.lines = KtvLines.vocalLines(session.lines, guideOff) }

    val index = state.queue.indexOfFirst { it.key == song.key }
    val next = if (index >= 0 && !state.shuffle) state.queue.getOrNull(index + 1) else null
    val queued = if (index >= 0) state.queue.size - index - 1 else 0

    var tuneOpen by remember { mutableStateOf(false) }
    var keyOpen by remember { mutableStateOf(false) }
    val controls = StageControls(
        song = song,
        karaoke = karaoke,
        session = session,
        playing = state.playing,
        next = next,
        queued = queued,
        onExit = exit,
        onRestart = {
            actions.seek(0)
            session.restart(0)
            if (!state.playing) actions.transport("play")
        },
        onPlayPause = { actions.transport("play") },
        onNext = { actions.transport("next") },
        onKey = { keyOpen = true },
        onTune = { tuneOpen = true },
    )
    val tolerance = prefs.score.toleranceCents.takeIf { it > 0f } ?: ScoreLevel.Standard.toleranceCents

    val tabletop = window.posture == Posture.Tabletop
    val book = window.posture == Posture.Book && window.widthDp >= 600
    val layout = when {
        tabletop -> StageLayout.Tabletop
        book -> StageLayout.Book
        window.widthDp >= 840 && window.heightDp >= 480 -> StageLayout.Tablet
        window.widthDp > window.heightDp -> StageLayout.Landscape
        else -> StageLayout.Phone
    }
    val wide = layout != StageLayout.Phone && layout != StageLayout.Tabletop
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            // 盖在播放页上：点空白处不漏到下面
            .pointerInput(Unit) { detectTapGestures { } }
            .then(if (window.isTv) Modifier.focusProperties { onExit = { cancelFocusChange() } }.focusGroup() else Modifier),
    ) {
        LyricsBackdrop(
            cover = song.cover,
            playing = state.playing,
            mode = state.lyricsBackground,
            intensity = state.rhythmIntensity,
            wide = wide,
            pulse = rememberBackdropPulse(),
            rhythmOffsetMs = state.rhythmOffsetMs,
            scrim = if (wide) BackdropScrim.WideFocus else BackdropScrim.PhoneLyrics,
        )
        val lane: @Composable ColumnScope.(Dp, TextUnit, TextUnit) -> Unit = { laneHeight, size, bigSize ->
            LaneAndLyrics(session, now, karaoke.keyShift, tolerance, laneHeight, size, bigSize, prefs.showTranslation, lyricsReady)
        }
        when (layout) {
            StageLayout.Phone -> PhoneStage(controls, position, state.duration, actions, lane)
            StageLayout.Landscape -> LandscapeStage(controls, lane)
            StageLayout.Tablet -> SideStage(controls, position, state.duration, actions, lane, cover = 128.dp, column = 384.dp, laneHeight = 236.dp, size = 44.sp, bigSize = 50.sp)
            StageLayout.Book -> SideStage(controls, position, state.duration, actions, lane, cover = 104.dp, column = 368.dp, laneHeight = 270.dp, size = 29.sp, bigSize = 32.sp)
            StageLayout.Tabletop -> TabletopStage(controls, position, state.duration, actions, lane)
        }
    }

    if (tuneOpen) {
        TuneSheet(
            session = session,
            mic = mic,
            route = route,
            alignMs = alignMs,
            onAlign = { value ->
                alignMs = value
                KaraokePrefs.setAlignMs(route.key, value)
            },
            onDismiss = { tuneOpen = false },
        )
    }
    if (keyOpen) {
        AdaptiveSheet(onDismiss = { keyOpen = false }, title = "升降调") {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                KeyRow(karaoke.keyShift)
            }
        }
    }
}

/** 各排法共用的数据和动作。 */
private class StageControls(
    val song: Song,
    val karaoke: KaraokeState,
    val session: KaraokeSession,
    val playing: Boolean,
    val next: Song?,
    val queued: Int,
    val onExit: () -> Unit,
    val onRestart: () -> Unit,
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onKey: () -> Unit,
    val onTune: () -> Unit,
)

@Composable
private fun ColumnScope.LaneAndLyrics(
    session: KaraokeSession,
    now: State<Long>,
    keyShift: Int,
    tolerance: Float,
    laneHeight: Dp,
    size: TextUnit,
    bigSize: TextUnit,
    showTranslation: Boolean,
    lyricsReady: Boolean,
) {
    if (session.hasLane) {
        PitchLane(session, now, keyShift, tolerance, Modifier.fillMaxWidth().height(laneHeight))
    }
    if (session.lines.isEmpty()) {
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Text(
                if (lyricsReady) "这首没有歌词" else "正在取歌词",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    } else {
        KtvLyrics(
            session.lines,
            now,
            if (session.hasLane) size else bigSize,
            showTranslation,
            Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp),
        )
    }
}

@Composable
private fun PhoneStage(
    c: StageControls,
    position: State<Long>,
    duration: Long,
    actions: MusicActions,
    lane: @Composable ColumnScope.(Dp, TextUnit, TextUnit) -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        StageHeader(c, Modifier.padding(horizontal = 4.dp))
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            lane(150.dp, 27.sp, 31.sp)
        }
        NextChip(c.next, c.queued, Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
        WavySeekBar(position, duration, c.playing, actions::seek, Modifier.fillMaxWidth().padding(horizontal = 24.dp))
        VocalToggle(c.karaoke, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StageTransport(c, TransportGroupSize.Phone.copy(sideWidth = 44.dp, pressGrow = 12.dp))
            StageTools(c, height = 56.dp)
        }
    }
}

/** 手机横屏：顶上一条浮动工具栏放全部按钮，旁边歌名、原唱 / 伴奏、总分；下面音准线和歌词。 */
@Composable
private fun LandscapeStage(c: StageControls, lane: @Composable ColumnScope.(Dp, TextUnit, TextUnit) -> Unit) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PlayerToolbar(height = 56.dp) {
                ToolbarIconButton(Icons.Filled.Close, "退出 K 歌", c.onExit)
                ToolbarIconButton(Icons.Filled.Replay, "重唱", c.onRestart)
                ToolbarIconButton(if (c.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (c.playing) "暂停" else "播放", c.onPlayPause, selected = true)
                ToolbarIconButton(Icons.Filled.SkipNext, "切歌", c.onNext)
                VerticalDivider(Modifier.height(24.dp).padding(horizontal = 4.dp))
                ToolbarIconButton(Icons.Filled.Piano, "升降调", c.onKey, selected = c.karaoke.keyShift != 0)
                ToolbarIconButton(Icons.Filled.Tune, "调音", c.onTune)
            }
            Text(
                buildTitle(c.song),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            VocalToggle(c.karaoke, Modifier.width(228.dp), compact = true)
            if (c.session.scoring) ScoreRing(c.session.total)
        }
        Column(Modifier.weight(1f).padding(top = 8.dp)) {
            lane(116.dp, 28.sp, 32.sp)
        }
    }
}

/** 平板横屏、书本姿态：左栏封面、成绩卡和控件，右边音准线和歌词。 */
@Composable
private fun SideStage(
    c: StageControls,
    position: State<Long>,
    duration: Long,
    actions: MusicActions,
    lane: @Composable ColumnScope.(Dp, TextUnit, TextUnit) -> Unit,
    cover: Dp,
    column: Dp,
    laneHeight: Dp,
    size: TextUnit,
    bigSize: TextUnit,
) {
    Row(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 32.dp, vertical = 16.dp), horizontalArrangement = Arrangement.spacedBy(40.dp)) {
        Column(Modifier.width(column).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = c.onExit, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Close, "退出 K 歌") }
                Spacer(Modifier.weight(1f))
                StageMore()
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                AsyncImage(
                    model = c.song.cover,
                    contentDescription = null,
                    modifier = Modifier.size(cover).clip(RoundedCornerShape(cover * 0.22f)),
                    contentScale = ContentScale.Crop,
                )
                Column(Modifier.weight(1f)) {
                    Text(c.song.name, style = if (cover > 110.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(subtitle(c.song, c.karaoke.keyShift), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (c.session.scoring) ScoreCard(c.session)
            Spacer(Modifier.weight(1f))
            WavySeekBar(position, duration, c.playing, actions::seek, Modifier.fillMaxWidth())
            VocalToggle(c.karaoke, Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StageTransport(c, TransportGroupSize.Tablet.copy(sideWidth = 64.dp, pressGrow = 14.dp))
                StageTools(c, height = 56.dp)
            }
            NextChip(c.next, c.queued)
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(top = 40.dp)) {
            lane(laneHeight, size, bigSize)
        }
    }
}

/** 桌面姿态：上半屏音准线和歌词，下半屏平放着用手点的控件。 */
@Composable
private fun TabletopStage(
    c: StageControls,
    position: State<Long>,
    duration: Long,
    actions: MusicActions,
    lane: @Composable ColumnScope.(Dp, TextUnit, TextUnit) -> Unit,
) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            StageHeader(c)
            lane(134.dp, 31.sp, 36.sp)
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically),
        ) {
            WavySeekBar(position, duration, c.playing, actions::seek, Modifier.widthIn(max = 560.dp).fillMaxWidth())
            VocalToggle(c.karaoke, Modifier.widthIn(max = 560.dp).fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                StageTransport(c, TransportGroupSize.Tablet.copy(sideWidth = 64.dp, pressGrow = 14.dp))
                StageTools(c, height = 56.dp)
            }
            NextChip(c.next, c.queued)
        }
    }
}

/** 标题行：退出、歌名 + 歌手（升降调写在歌手后面）、总分圈、更多。 */
@Composable
private fun StageHeader(c: StageControls, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = c.onExit, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Close, "退出 K 歌") }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(c.song.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle(c.song, c.karaoke.keyShift), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (c.session.scoring) ScoreRing(c.session.total, Modifier.padding(horizontal = 4.dp))
        StageMore()
    }
}

/** 更多：伴奏来源（伴唱面板）。 */
@Composable
private fun StageMore() {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.MoreVert, "更多") }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("伴奏来源") }, onClick = {
                open = false
                KaraokeUi.openSheet()
            })
        }
    }
}

/** 原唱 / 导唱 / 伴奏三档；人声比例不是三档之一时都不选中。 */
@Composable
private fun VocalToggle(karaoke: KaraokeState, modifier: Modifier = Modifier, compact: Boolean = false) {
    ConnectedToggleGroup(
        options = Preset.entries,
        selected = Preset.entries.firstOrNull { it.percent == karaoke.vocalPercent }.takeIf { karaoke.enabled },
        onSelect = { choice ->
            if (!karaoke.enabled) Karaoke.setEnabled(true)
            Karaoke.setVocalPercent(choice.percent)
        },
        label = { it.label },
        modifier = modifier,
        compact = compact,
    )
}

/** 按钮组：左右换成「重唱」「切歌」，K 歌里上一首没意义。 */
@Composable
private fun StageTransport(c: StageControls, size: TransportGroupSize) {
    val window = LocalAppWindow.current
    val focus = remember { FocusRequester() }
    TransportButtonGroup(
        playing = c.playing,
        onPrevious = c.onRestart,
        onPlayPause = c.onPlayPause,
        onNext = c.onNext,
        size = size,
        playFocusRequester = focus.takeIf { window.isTv },
        leadIcon = Icons.Filled.Replay,
        leadLabel = "重唱",
        trailIcon = Icons.Filled.SkipNext,
        trailLabel = "切歌",
    )
    if (window.isTv) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

/** 工具栏：升降调（不是原调时染主色）、调音。 */
@Composable
private fun StageTools(c: StageControls, height: Dp) {
    PlayerToolbar(height = height) {
        ToolbarIconButton(Icons.Filled.Piano, "升降调", c.onKey, selected = c.karaoke.keyShift != 0)
        ToolbarIconButton(Icons.Filled.Tune, "调音", c.onTune)
    }
}

/** 下一首：小封面、歌名、已点几首。 */
@Composable
private fun NextChip(next: Song?, queued: Int, modifier: Modifier = Modifier) {
    if (next == null) return
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AsyncImage(
            model = next.cover,
            contentDescription = null,
            modifier = Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)),
            contentScale = ContentScale.Crop,
        )
        Text(
            "下一首 ${next.name} · 已点 $queued 首",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun subtitle(song: Song, keyShift: Int): String =
    listOfNotNull(song.artist.takeIf { it.isNotBlank() }, keyShift.takeIf { it != 0 }?.let(::keyName)).joinToString(" · ")

private fun buildTitle(song: Song): String = listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" · ")

/** 「升 2 调」「降 1 调」。 */
internal fun keyName(keyShift: Int): String = if (keyShift > 0) "升 $keyShift 调" else "降 ${-keyShift} 调"
