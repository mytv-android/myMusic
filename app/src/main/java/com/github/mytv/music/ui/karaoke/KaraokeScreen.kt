package com.github.mytv.music.ui.karaoke

import android.Manifest
import android.os.Build
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import coil3.compose.AsyncImage
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.data.LyricStagePrefs
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.sync.KaraokePanelHandlers
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.AudioRoutes
import com.github.mytv.music.playback.karaoke.BleedGuard
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.KaraokePrefs
import com.github.mytv.music.playback.karaoke.KaraokeState
import com.github.mytv.music.playback.karaoke.MicCalibration
import com.github.mytv.music.playback.karaoke.MicEngine
import com.github.mytv.music.playback.karaoke.OutputReference
import com.github.mytv.music.playback.karaoke.OutputRoute
import com.github.mytv.music.playback.karaoke.PitchReference
import com.github.mytv.music.playback.karaoke.ScoreLevel
import com.github.mytv.music.playback.karaoke.Scorer
import com.github.mytv.music.playback.karaoke.Take
import com.github.mytv.music.playback.karaoke.VoiceMonitor
import com.github.mytv.music.ui.LyricLine
import com.github.mytv.music.ui.LyricWord
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.ParsedLyrics
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.AppDropdownMenu
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.DropdownMenuItem
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.Posture
import com.github.mytv.music.ui.components.RequestKeepScreenOn
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.WavySeekBar
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.library.currentSyncSetupTheme
import com.github.mytv.music.ui.player.BackdropScrim
import com.github.mytv.music.ui.player.LyricsBackdrop
import com.github.mytv.music.ui.player.PlayerToolbar
import com.github.mytv.music.ui.player.ToolbarIconButton
import com.github.mytv.music.ui.player.TransportGroupSize
import com.github.mytv.music.ui.player.rememberBackdropPulse
import com.github.mytv.music.ui.player.rememberParsedLyrics
import com.github.mytv.music.ui.player.stage.AnimationSheet
import com.github.mytv.music.ui.player.stage.AnimationSheetButton
import com.github.mytv.music.ui.player.stage.LyricVisualizer
import com.github.mytv.music.ui.player.stage.SongDecision
import com.github.mytv.music.ui.player.stage.SongRowState
import com.github.mytv.music.ui.player.stage.isKnown
import com.github.mytv.music.ui.player.stage.pin
import com.github.mytv.music.ui.player.stage.rememberAnimationDraft
import com.github.mytv.music.ui.player.stage.rememberLyricDirector
import com.github.mytv.music.ui.theme.LocalAppearance
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** 进度跳了这么多（拖进度、切歌）就当重新开始，之前的话筒帧不和新位置混在一起。 */
private const val SEEK_JUMP_MS = 2_000L

/** 离结尾这么近还在唱，就算唱完了（切歌过渡、尾奏都在这里面）。 */
private const val END_MARGIN_MS = 15_000L

/** 跳进度时录了这么久的就先存下来，再从新位置接着录；短的直接丢。 */
private const val KEEP_ON_JUMP_MS = 30_000L

private enum class StageLayout { Phone, Landscape, Tablet, Book, Tabletop }

/**
 * K 歌整页：标题行（退出、歌名、总分圈、更多）→ 音准线 → KTV 双行歌词 → 下一首 → 进度 →
 * 原唱 / 导唱 / 伴奏 → 按钮组（重唱、播放、切歌）+ 工具栏（升降调、录音、调音）。
 * 手机竖屏、横屏、平板、书本姿态、桌面姿态各有一种排法。没有人声轨（只有实时消人声）或没有话筒时
 * 不出音准线和分数，只放大双行歌词。唱完一首（或「更多 › 结束演唱」）出结算页；录音在结算页里试听、调好再保存。
 */
@Composable
fun KaraokeScreen(state: MusicUiState, position: State<Long>, actions: MusicActions) {
    val song = state.current
    if (song == null) {
        LaunchedEffect(Unit) { Karaoke.setStage(false) }
        return
    }
    val context = LocalContext.current
    val app = context.applicationContext
    val window = LocalAppWindow.current
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()
    val karaoke by Karaoke.state.collectAsState()
    val prefs by KaraokePrefs.state.collectAsState()
    RequestKeepScreenOn(true)

    // 歌曲时间取音频输出端（AudioSink 报的位置，已扣输出延迟），不再只靠播放页 100ms 报一次的进度外推
    val clock = remember { SongClock((app as? MyMusicApp)?.rhythmAnalyzer?.clock) }
    val audio = remember { StageAudio(app, clock) }
    val session = remember(song.key) { KaraokeSession(song.key) }
    val playing by rememberUpdatedState(state.playing)
    val duration by rememberUpdatedState(state.duration)
    val latestSong by rememberUpdatedState(song)
    val latestPrefs by rememberUpdatedState(prefs)

    // 输出设备：外放时关导唱、人声对齐按设备记
    val initialRoute = remember { AudioRoutes.output(context) to AudioRoutes.input(context) }
    val routes by remember(context) { AudioRoutes.changes(context) }.collectAsState(initial = initialRoute)
    val route = routes.first
    var alignMs by remember(route) { mutableIntStateOf(KaraokePrefs.alignMs(route.key)) }
    LaunchedEffect(alignMs) { audio.alignMs = alignMs }
    val setAlign: (Int) -> Unit = { value ->
        alignMs = value
        KaraokePrefs.setAlignMs(route.key, value)
    }
    // 串音增益也按输出设备记（校准时测）
    var couplingDb by remember(route) { mutableFloatStateOf(KaraokePrefs.couplingDb(route.key)) }
    val setCoupling: (Float) -> Unit = { value ->
        couplingDb = value
        KaraokePrefs.setCouplingDb(route.key, value)
    }

    /** 这首的录音收尾、重开：跳进度时长的存下来，[keepLong] 为 false（重唱）时直接丢。 */
    fun restartRecorder(keepLong: Boolean) {
        val old = audio.detach()
        if (old != null) {
            if (keepLong && old.recordedMs >= KEEP_ON_JUMP_MS) {
                val info = session.takeInfo(song, audio.alignMs, prefs.reverb)
                TakeSaver.launch { saveTake(app, old, info) }
            } else {
                old.release()
            }
        }
        if (audio.recordOn && session.micOn) audio.startRecorder()
    }
    val onJump by rememberUpdatedState { restartRecorder(keepLong = true) }

    LaunchedEffect(clock, session) {
        // 换了一首：渲染器时间轴上的偏移跟着换，重新估
        clock.resetOffset()
        snapshotFlow { position.value to playing }.collect { (ms, on) ->
            val predicted = clock.now()
            clock.update(ms, on)
            if (abs(ms - predicted) > SEEK_JUMP_MS) {
                session.restart(ms)
                onJump()
            }
            if (on && duration > 0 && ms >= duration - END_MARGIN_MS && !session.skipped) session.reachedEnd = true
        }
    }
    val now = rememberFrameTime(clock)

    // 换歌那一刻 Karaoke 的状态已经归零：这首的升降调、伴奏来源随时记在会话里
    LaunchedEffect(session, karaoke.keyShift, karaoke.active, karaoke.mediaId) {
        if (karaoke.mediaId == song.key) {
            session.keyShift = karaoke.keyShift
            session.accompaniment = karaoke.active
        }
    }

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

    // 歌词动画：和全屏歌词页同一份设置。句子用 KTV 这边已经应用过偏移、剔除了间奏的版本，逐字时间原样带过去
    val stageLyrics = remember(session.lines) {
        val lines = session.lines
        if (lines.isEmpty()) {
            ParsedLyrics(emptyList(), "", false)
        } else {
            ParsedLyrics(
                lines = lines.map { line ->
                    LyricLine(
                        timeMs = line.startMs,
                        text = line.text,
                        words = line.words.map { LyricWord(it.startMs, it.endMs, it.text) },
                        translation = line.translation,
                    )
                },
                raw = lines.joinToString("\n") { it.text },
                synced = true,
            )
        }
    }
    val stageLoading = parsed.loading || !lyricsReady
    val lyricDirector = rememberLyricDirector(song, state.lyricStage, stageLyrics, stageLoading, position, state.playing, actions)
    val lyricMode = lyricDirector.mode(state.lyricStage)
    var animationOpen by remember { mutableStateOf(false) }
    val animationDraft = rememberAnimationDraft(animationOpen, state.lyricStage)
    var guideOpen by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!KaraokePrefs.state.value.guideSeen) {
            KaraokePrefs.update { it.copy(guideSeen = true) }
            guideOpen = true
        }
    }

    // 参考音高：干净人声轨（对上了的平台伴奏版做差、本机分离的人声）就绪才有；实时消人声没有干净人声不出线、不打分；
    // 直接放的伴奏版自己没有人声轨，本机分离过就借分离的人声。逐帧音高离线提一次、按歌缓存；伴奏换了一版（来源状态变了）重提
    val stemKind = karaoke.active?.takeIf { it != AccompanimentSource.Live && (!karaoke.direct || Karaoke.currentVocal != null) }
    LaunchedEffect(session, stemKind, karaoke.mediaId, karaoke.instrumental.state, karaoke.stem.state) {
        session.contour = null
        if (stemKind == null || karaoke.mediaId != song.key) return@LaunchedEffect
        val vocal = Karaoke.currentVocal?.takeIf { it.mediaId == song.key } ?: return@LaunchedEffect
        session.contour = withContext(Dispatchers.Default) { PitchReference.contour(vocal) { !isActive } }
    }
    // 切音符：有逐字歌词按字切，没有按有声段 + 半音变化切；歌词偏移、对唱声部变了只重切
    LaunchedEffect(session, session.contour, session.lines) {
        val contour = session.contour
        val cuts = syllableCuts(session.lines)
        session.notes = if (contour == null) emptyList() else withContext(Dispatchers.Default) { PitchReference.notes(contour, cuts) }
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

    // 话筒：有音准线、录音、耳返或在测对齐时才开；第一次进来没权限就问，拒了就是伴唱模式
    val mic = remember { MicEngine(app) }
    var granted by remember { mutableStateOf(mic.hasPermission()) }
    var pendingRecord by remember { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        granted = ok
        if (ok && pendingRecord) audio.recordOn = true
        pendingRecord = false
    }
    LaunchedEffect(Unit) {
        if (!granted && routes.second != null) permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    val monitorAvailable = (route == OutputRoute.Wired || route == OutputRoute.Usb) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
    val monitorWanted = granted && prefs.monitor && monitorAvailable
    val wantMic = granted && (session.hasLane || audio.recordOn || monitorWanted || audio.measuring)
    DisposableEffect(mic, audio) {
        mic.listener = audio.listener
        onDispose { mic.listener = null }
    }
    LifecycleStartEffect(wantMic, session) {
        session.micOn = wantMic && mic.start()
        onStopOrDispose {
            mic.stop()
            session.micOn = false
        }
    }
    LaunchedEffect(prefs.micGain) { mic.gain = prefs.micGain }

    // 串音判定：K 歌页开着时接上伴唱处理器送出去的声音当参考，关页时摘掉
    val reference = remember { OutputReference() }
    val guard = remember(reference) { BleedGuard(reference) }
    DisposableEffect(reference) {
        Karaoke.outputTap = reference
        onDispose { if (Karaoke.outputTap === reference) Karaoke.outputTap = null }
    }
    LaunchedEffect(guard, couplingDb) { guard.couplingDb = couplingDb }
    LaunchedEffect(guard, karaoke.keyShift) { guard.keyShift = karaoke.keyShift }
    LaunchedEffect(guard, session.lines) {
        val own = session.lines.filter { it.own }
        guard.setSinging(LongArray(own.size) { own[it].startMs }, LongArray(own.size) { own[it].endMs })
    }
    // 话筒帧在分析线程上按采集时刻换成歌曲时间（输出端时钟），只扣校准剩下的人声对齐
    DisposableEffect(mic, clock, guard) {
        mic.songTime = MicEngine.SongTime { nanos -> if (clock.playing) clock.at(nanos) - audio.alignMs else Long.MIN_VALUE }
        mic.bleed = guard
        onDispose {
            mic.songTime = null
            mic.bleed = null
        }
    }
    LaunchedEffect(mic, session) {
        mic.frames.collect { frame ->
            val songMs = frame.songMs
            if (!clock.playing || songMs == Long.MIN_VALUE) return@collect
            // 串音帧不画、不计分
            val midi = if (frame.bleed) Float.NaN else frame.midi
            session.trail.add(songMs, midi)
            val scorer = session.scorer ?: return@collect
            scorer.addFrame(songMs, midi)
            session.onScored(scorer.completeUpTo(songMs), SystemClock.uptimeMillis())
        }
    }

    // 耳返：有线 / USB 耳机上开；实测延迟超标自动关掉并说明
    LaunchedEffect(monitorWanted, session.micOn) {
        if (!monitorWanted || !session.micOn) {
            audio.monitor.stop()
            audio.monitorLatency = 0
            return@LaunchedEffect
        }
        if (!audio.monitor.start()) {
            KaraokePrefs.update { it.copy(monitor = false) }
            audio.notice = MonitorNotice.Unsupported
            return@LaunchedEffect
        }
        val latency = audio.monitor.latencyMs
        if (latency > VoiceMonitor.MAX_LATENCY_MS) {
            audio.monitor.stop()
            KaraokePrefs.update { it.copy(monitor = false) }
            audio.noticeLatency = latency
            audio.notice = MonitorNotice.TooSlow
        } else {
            audio.monitorLatency = latency
        }
    }
    LaunchedEffect(prefs.reverb) { audio.monitor.setReverb(prefs.reverb) }

    // 录音：开着时每首歌一个录音，话筒开了就开始收（只收播放中的样本）
    LaunchedEffect(session, audio.recordOn, session.micOn) {
        if (audio.recordOn && session.micOn && !audio.startRecorder()) {
            audio.recordOn = false
            snackbar.showSnackbar("录音打不开")
        }
    }
    val setRecording: (Boolean) -> Unit = { on ->
        when {
            on && !granted -> {
                pendingRecord = true
                permission.launch(Manifest.permission.RECORD_AUDIO)
            }
            on -> audio.recordOn = true
            else -> {
                audio.recordOn = false
                val recorder = audio.detach()
                if (recorder != null) {
                    val info = session.takeInfo(song, audio.alignMs, prefs.reverb)
                    scope.launch {
                        if (saveTake(app, recorder, info) != null) snackbar.showSnackbar("录音已存到「我的 › K 歌录音」")
                    }
                }
            }
        }
    }

    // 对唱时对方的句子留原唱；外放开着话筒时自己的句子关导唱
    val guideOff = prefs.speakerGuideOff && route == OutputRoute.Speaker && session.micOn
    LaunchedEffect(session.lines, guideOff) { Karaoke.lines = KtvLines.vocalLines(session.lines, guideOff) }

    // ---------- 结算 ----------
    var result by remember { mutableStateOf<StageResult?>(null) }
    var editing by remember { mutableStateOf<Pair<Take, Boolean>?>(null) }
    val alive = remember { AliveFlag() }
    DisposableEffect(Unit) {
        onDispose {
            alive.value = false
            audio.monitor.stop()
        }
    }
    // 换歌（或离开页面）：这首的录音收尾；唱到了结尾就出结算，新的那首先停着
    DisposableEffect(session) {
        onDispose {
            val recorder = audio.detach()
            if (session.reachedEnd) KaraokeRequests.markSung(song)
            val wanted = session.reachedEnd && !session.skipped && !session.settled
            session.settled = true
            val info = session.takeInfo(song, audio.alignMs, latestPrefs.reverb)
            val next = latestSong.takeIf { it.key != session.songKey }
            // 录音收尾要几秒：有分数先出结算，录音存好再补上「保存录音」「试听」
            val early = if (wanted) StageResult.of(info.song, session, null, next) else null
            if (early != null) result = early
            if (recorder == null) return@onDispose
            TakeSaver.launch(Dispatchers.Main.immediate) {
                val take = saveTake(app, recorder, info)
                if (!alive.value) return@launch
                if (wanted) {
                    // 先出的结算已经被关掉或换掉了就不再弹回来
                    if (take != null && result === early) StageResult.of(info.song, session, take, next)?.let { result = it }
                } else if (take != null) {
                    snackbar.showSnackbar("录音已存到「我的 › K 歌录音」")
                }
            }
        }
    }
    /** 这首就地结算（播完队列停下、提前结束）。 */
    fun settleHere() {
        if (session.settled) return
        session.settled = true
        KaraokeRequests.markSung(song)
        val recorder = audio.detach()
        // 就地结算等于这次唱完了：录音键跟着复位，否则关掉结算页后还亮着「录音中」却什么都没在录
        audio.recordOn = false
        val info = session.takeInfo(song, audio.alignMs, prefs.reverb)
        // 有分数先出结算，录音存好再补上
        val early = StageResult.of(song, session, null, null)
        if (early != null) result = early
        if (recorder == null) return
        scope.launch {
            val take = saveTake(app, recorder, info) ?: return@launch
            if (result === early) StageResult.of(song, session, take, null)?.let { result = it }
        }
    }
    // 队列放完停在结尾：等一会儿确认没有下一首接上，再就地结算
    val atEnd by remember { derivedStateOf { duration > 0 && position.value >= duration - 1_500 } }
    LaunchedEffect(session, state.playing, atEnd) {
        if (state.playing || !atEnd || !session.reachedEnd || session.settled) return@LaunchedEffect
        delay(1_500)
        settleHere()
    }
    // 换歌出的结算：下一首开始放了就停下，等用户点「唱下一首」
    LaunchedEffect(result) {
        if (result?.next == null) return@LaunchedEffect
        withTimeoutOrNull(3_000) { snapshotFlow { playing }.first { it } }
        if (playing) actions.transport("play")
    }

    // ---------- 自动对齐 ----------
    var measureFailed by remember { mutableStateOf(false) }
    val measure: () -> Unit = measure@{
        if (audio.measuring) return@measure
        if (route != OutputRoute.Speaker) {
            // 耳机：输入输出两头都按系统给的时延算，残差归零；也不会串音
            setAlign(0)
            setCoupling(KaraokePrefs.NO_COUPLING_DB)
            return@measure
        }
        if (!granted) {
            permission.launch(Manifest.permission.RECORD_AUDIO)
            return@measure
        }
        audio.measuring = true
        scope.launch {
            try {
                withTimeoutOrNull(2_000) { snapshotFlow { session.micOn }.first { it } } ?: run {
                    measureFailed = true
                    return@launch
                }
                val wasPlaying = playing
                if (wasPlaying) actions.transport("play")
                delay(400)
                // 外放：放 440 Hz 校准音量剩余延迟，再放一段伴奏样声量串音耦合
                val measured = MicCalibration.run(mic)
                if (wasPlaying) actions.transport("play")
                val latency = measured?.latencyMs
                if (latency != null) setAlign(latency) else measureFailed = true
                measured?.couplingDb?.let(setCoupling)
            } finally {
                audio.measuring = false
            }
        }
    }

    // ---------- 退出 ----------
    var confirmExit by remember { mutableStateOf(false) }
    val exit: () -> Unit = {
        if (audio.recordedMs >= MIN_TAKE_MS) {
            confirmExit = true
        } else {
            audio.detach()?.release()
            Karaoke.setStage(false)
        }
    }
    val tv = remember { TvStageState() }
    val tvBack: () -> Unit = {
        val now = SystemClock.uptimeMillis()
        when {
            tv.awake -> tv.awake = false
            // 录音开着：直接问存不存
            audio.recordedMs >= MIN_TAKE_MS -> exit()
            now - tv.backArmedAt < BACK_AGAIN_MS -> exit()
            else -> {
                tv.backArmedAt = now
                scope.launch { snackbar.showSnackbar("再按一次退出 K 歌") }
            }
        }
    }
    BackHandler(enabled = result == null && editing == null && !guideOpen, onBack = if (window.isTv) tvBack else exit)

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
        recording = audio.recordOn,
        next = next,
        queued = queued,
        onGuide = { guideOpen = true },
        onExit = exit,
        onRestart = {
            actions.seek(0)
            session.restart(0)
            restartRecorder(keepLong = false)
            if (!state.playing) actions.transport("play")
        },
        onPlayPause = { actions.transport("play") },
        onNext = {
            // 已经唱到结尾附近（尾奏里切走）照样结算
            if (!session.reachedEnd) session.skipped = true
            actions.transport("next")
        },
        onKey = { keyOpen = true },
        onRecord = { setRecording(!audio.recordOn) },
        onTune = { tuneOpen = true },
        onAnimation = { animationOpen = true },
        animationHint = !state.lyricStage.hintSeen,
        onFinish = {
            if (state.playing) actions.transport("play")
            session.reachedEnd = true
            settleHere()
        },
    )
    val tolerance = prefs.score.toleranceCents.takeIf { it > 0f } ?: ScoreLevel.Standard.toleranceCents

    // ---------- 电视：手机扫码点歌 ----------
    var queueOpen by remember { mutableStateOf(false) }
    var qrOpen by remember { mutableStateOf(false) }
    val panelUrl = if (window.isTv) {
        RequestLocalNetworkOnce()
        val theme = currentSyncSetupTheme()
        val device = remember(app) { (app as MyMusicApp).localLibrary.deviceName }
        val latestState by rememberUpdatedState(state)
        val latestKaraoke by rememberUpdatedState(karaoke)
        val latestControls by rememberUpdatedState(controls)
        val latestTheme by rememberUpdatedState(theme)
        val panel = rememberKaraokePanel(
            snapshot = { panelSnapshot(device, latestTheme, latestState, position.value, latestKaraoke) },
            handlers = remember(actions) {
                KaraokePanelHandlers(
                    search = { query -> withContext(Dispatchers.Main.immediate) { actions.searchForKaraoke(query) } },
                    command = { command ->
                        withContext(Dispatchers.Main.immediate) {
                            runPanelCommand(command, latestState, latestKaraoke, latestControls, actions)
                        }
                    },
                )
            },
        )
        (panel as? KaraokePanelUi.Ready)?.url
    } else {
        null
    }

    val appearance = LocalAppearance.current
    val effWidth = window.widthDp * 100f / appearance.interfaceScale.coerceAtLeast(50)
    val effHeight = window.heightDp * 100f / appearance.interfaceScale.coerceAtLeast(50)
    val tabletop = window.posture == Posture.Tabletop
    val book = window.posture == Posture.Book && window.widthDp >= 600 && effWidth >= 600f
    val layout = when {
        tabletop -> StageLayout.Tabletop
        book -> StageLayout.Book
        effWidth >= 840f && effHeight >= 480f -> StageLayout.Tablet
        effWidth > effHeight -> StageLayout.Landscape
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
            LaneAndLyrics(
                session = session,
                now = now,
                keyShift = karaoke.keyShift,
                tolerance = tolerance,
                laneHeight = laneHeight,
                size = size,
                bigSize = bigSize,
                showTranslation = prefs.showTranslation,
                lyricsReady = lyricsReady,
                mode = lyricMode,
                stageLyrics = stageLyrics,
                stageLoading = stageLoading,
                stagePrefs = state.lyricStage,
                position = position,
                playing = state.playing,
                song = song,
            )
        }
        if (window.isTv) {
            TvKaraokeStage(
                c = controls,
                tv = tv,
                position = position,
                duration = state.duration,
                actions = actions,
                lane = lane,
                panelUrl = panelUrl,
                mic = micStatus(routes.second, granted),
                covered = result != null || editing != null,
                onOpenQueue = { queueOpen = true },
                onOpenQr = { qrOpen = true },
            )
        } else when (layout) {
            StageLayout.Phone -> PhoneStage(controls, position, state.duration, actions, lane)
            StageLayout.Landscape -> LandscapeStage(controls, lane)
            StageLayout.Tablet -> SideStage(controls, position, state.duration, actions, lane, cover = 128.dp, column = 384.dp, laneHeight = 236.dp, size = 44.sp, bigSize = 50.sp)
            StageLayout.Book -> SideStage(controls, position, state.duration, actions, lane, cover = 104.dp, column = 368.dp, laneHeight = 270.dp, size = 29.sp, bigSize = 32.sp)
            StageLayout.Tabletop -> TabletopStage(controls, position, state.duration, actions, lane)
        }
        result?.let { shown ->
            KaraokeResultPage(
                result = shown,
                onClose = { result = null },
                onAgain = {
                    result = null
                    if (shown.next == null) {
                        actions.seek(0)
                        session.restart(0)
                        // 上一遍录了音，再唱一次也接着录
                        if (shown.take != null) audio.recordOn = true
                        restartRecorder(keepLong = false)
                        if (!state.playing) actions.transport("play")
                    } else {
                        val again = state.queue.indexOfFirst { it.key == shown.song.key }
                        if (again >= 0) actions.playQueueIndex(again) else actions.singNow(shown.song)
                    }
                },
                onNext = {
                    result = null
                    actions.seek(0)
                    session.restart(0)
                    restartRecorder(keepLong = false)
                    if (!state.playing) actions.transport("play")
                },
                onOpenTake = { play -> shown.take?.let { editing = it to play } },
            )
        }
        editing?.let { (take, play) ->
            Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                TakeEditor(
                    initial = take,
                    onBack = { editing = null },
                    pauseMain = { if (playing) actions.transport("play") },
                    autoPlay = play,
                )
            }
        }
        if (guideOpen) KaraokeGuideOverlay { guideOpen = false }
    }

    if (tuneOpen) {
        TuneSheet(
            session = session,
            mic = mic,
            audio = audio,
            route = route,
            alignMs = alignMs,
            onAlign = setAlign,
            monitorAvailable = monitorAvailable,
            onMonitorUnavailable = {
                audio.notice = when {
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.O -> MonitorNotice.Unsupported
                    route == OutputRoute.Bluetooth -> MonitorNotice.Bluetooth
                    else -> MonitorNotice.Speaker
                }
            },
            onMeasure = measure,
            onRecord = setRecording,
            onSource = {
                tuneOpen = false
                KaraokeUi.openSheet()
            },
            onGuide = {
                tuneOpen = false
                guideOpen = true
            },
            onDismiss = { tuneOpen = false },
        )
    }
    if (animationDraft != null) {
        val memory = lyricDirector.memory
        AnimationSheet(
            saved = state.lyricStage,
            draft = animationDraft,
            song = song,
            songRow = if (song.key.isBlank()) null else SongRowState(
                shownId = lyricMode.id,
                decision = lyricDirector.decision,
                pinnedId = state.lyricStage.pins[song.key]?.takeIf(state.lyricStage::isKnown),
                remembered = memory?.mode?.takeIf { it.isNotEmpty() },
                bpm = memory?.bpm?.takeIf { it > 0f } ?: (lyricDirector.decision as? SongDecision.Tempo)?.bpm,
                waitingFor = lyricDirector.wanted?.takeIf { it != lyricMode.id },
                onPin = { id -> lyricDirector.pin(song, id, actions) },
            ),
            stageBeside = false,
            actions = actions,
            onApplied = { hint -> lyricDirector.applyNow(song.key, hint) },
            onDismiss = { animationOpen = false },
        )
    }
    if (keyOpen) {
        AdaptiveSheet(onDismiss = { keyOpen = false }, title = "升降调") {
            Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                KeyRow(karaoke.keyShift)
            }
        }
    }
    audio.notice?.let { notice ->
        val (title, message) = when (notice) {
            MonitorNotice.Bluetooth -> "耳返用不了" to "蓝牙耳机延迟太大，唱的和听到的会错开。戴有线或 USB 耳机才能开耳返；录音不受影响。"
            MonitorNotice.Speaker -> "耳返用不了" to "外放时开耳返会啸叫。戴有线或 USB 耳机才能开耳返。"
            MonitorNotice.Unsupported -> "耳返用不了" to "这台设备没有低延迟输出，开了耳返会明显慢半拍。"
            MonitorNotice.TooSlow -> "耳返已关" to "这台设备的耳返延迟有 ${audio.noticeLatency} ms，唱的和听到的会错开，已经关掉。录音和打分不受影响。"
        }
        InfoDialog(title, message) { audio.notice = null }
    }
    if (queueOpen) {
        KaraokeQueueSheet(state.queue, state.current, actions) { queueOpen = false }
    }
    if (qrOpen && panelUrl != null) {
        KaraokeQrSheet(panelUrl) { qrOpen = false }
    }
    if (measureFailed) {
        InfoDialog("没测出来", "话筒没听清提示音。把音量调大、话筒靠近喇叭，再测一次。") { measureFailed = false }
    }
    if (confirmExit) {
        AppAlertDialog(
            onDismissRequest = { confirmExit = false },
            title = { Text("保存这段录音？", style = MaterialTheme.typography.titleLarge) },
            text = { Text("录了 ${durationLabel(audio.recordedMs)}，存到「我的 › K 歌录音」，之后可以试听、调好再保存到音乐。", style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                TextButton(onClick = {
                    confirmExit = false
                    // 录音留着，离开页面时在后台写完存下
                    Karaoke.setStage(false)
                }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmExit = false
                    audio.detach()?.release()
                    Karaoke.setStage(false)
                }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("不保存") }
            },
        )
    }
}

/** 页面还在不在：离开页面后后台存完录音就不再往页面上放结算。 */
private class AliveFlag {
    @Volatile
    var value = true
}

/** 录音短于这个不问保存（TakeRecorder 也会丢掉）。 */
private const val MIN_TAKE_MS = 5_000L

@Composable
private fun InfoDialog(title: String, message: String, onDismiss: () -> Unit) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text("知道了") } },
    )
}

/** 各排法共用的数据和动作。 */
internal class StageControls(
    val song: Song,
    val karaoke: KaraokeState,
    val session: KaraokeSession,
    val playing: Boolean,
    val recording: Boolean,
    val next: Song?,
    val queued: Int,
    val onGuide: () -> Unit,
    val onExit: () -> Unit,
    val onRestart: () -> Unit,
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onKey: () -> Unit,
    val onRecord: () -> Unit,
    val onTune: () -> Unit,
    val onAnimation: () -> Unit,
    val animationHint: Boolean,
    val onFinish: () -> Unit,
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
    mode: LyricVisualizer,
    stageLyrics: ParsedLyrics,
    stageLoading: Boolean,
    stagePrefs: LyricStagePrefs,
    position: State<Long>,
    playing: Boolean,
    song: Song,
) {
    if (session.hasLane) {
        PitchLane(session, now, keyShift, tolerance, Modifier.fillMaxWidth().height(laneHeight))
    }
    val fontSize = if (session.hasLane) size else bigSize
    KaraokeLyrics(
        mode = mode,
        lyrics = stageLyrics,
        loading = stageLoading,
        position = position,
        playing = playing,
        song = song,
        prefs = stagePrefs,
        textSp = fontSize.value,
        session = session,
        now = now,
        fontSize = fontSize,
        showTranslation = showTranslation,
        lyricsReady = lyricsReady,
        modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 8.dp),
    )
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
        StageControlBar(
            c,
            TransportGroupSize.Phone.copy(sideWidth = 44.dp, pressGrow = 12.dp),
            Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(bottom = 12.dp),
            gap = 8.dp,
        )
    }
}

/** 手机横屏：顶上浮动工具栏放全部按钮；宽屏一行放歌名、原唱 / 伴奏、总分，窄屏（大字号）拆成两行；下面音准线和歌词。 */
@Composable
private fun LandscapeStage(c: StageControls, lane: @Composable ColumnScope.(Dp, TextUnit, TextUnit) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 16.dp)) {
        val compact = maxHeight < 460.dp
        val singleRow = maxWidth >= 880.dp
        val button = if (singleRow) 48.dp else ((maxWidth.value - 52f) / 8f).coerceIn(24f, 48f).dp
        Column(Modifier.fillMaxSize()) {
            if (singleRow) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    LandscapeToolbar(c, 48.dp, 56.dp)
                    Text(buildTitle(c.song), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    VocalToggle(c.karaoke, Modifier.width(228.dp), compact = true)
                    if (c.session.scoring) ScoreRing(c.session.total)
                }
            } else {
                Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LandscapeToolbar(c, button, toolBarHeight(button))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(buildTitle(c.song), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        VocalToggle(c.karaoke, Modifier.weight(1.2f, fill = false).widthIn(max = 228.dp), compact = true)
                        if (c.session.scoring) ScoreRing(c.session.total)
                    }
                }
            }
            Column(Modifier.weight(1f).padding(top = if (compact) 4.dp else 8.dp)) {
                if (compact) lane(84.dp, 22.sp, 26.sp) else lane(116.dp, 28.sp, 32.sp)
            }
        }
    }
}

@Composable
private fun LandscapeToolbar(c: StageControls, button: Dp, height: Dp) {
    val icon = button * 0.5f
    PlayerToolbar(height = height) {
        ToolbarIconButton(Icons.Filled.Close, "退出 K 歌", c.onExit, size = button, iconSize = icon)
        ToolbarIconButton(Icons.Filled.Replay, "重唱", c.onRestart, size = button, iconSize = icon)
        ToolbarIconButton(
            if (c.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
            if (c.playing) "暂停" else "播放",
            c.onPlayPause,
            selected = true,
            size = button,
            iconSize = icon,
        )
        ToolbarIconButton(Icons.Filled.SkipNext, "切歌", c.onNext, size = button, iconSize = icon)
        VerticalDivider(Modifier.height((button * 0.5f).coerceAtLeast(16.dp)).padding(horizontal = 4.dp))
        ToolbarIconButton(Icons.Filled.Piano, "升降调", c.onKey, selected = c.karaoke.keyShift != 0, size = button, iconSize = icon)
        RecordButton(c, button, icon)
        ToolbarIconButton(Icons.Filled.Tune, "调音", c.onTune, size = button, iconSize = icon)
        AnimationSheetButton(hint = c.animationHint, onClick = c.onAnimation, size = button, iconSize = icon)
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
                AnimationSheetButton(hint = c.animationHint, onClick = c.onAnimation)
                StageMore(c)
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
                    Text(stageSubtitle(c.song, c.karaoke.keyShift, c.recording), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (c.session.scoring) ScoreCard(c.session)
            Spacer(Modifier.weight(1f))
            WavySeekBar(position, duration, c.playing, actions::seek, Modifier.fillMaxWidth())
            VocalToggle(c.karaoke, Modifier.fillMaxWidth())
            StageControlBar(
                c,
                TransportGroupSize.Tablet.copy(sideWidth = 64.dp, pressGrow = 14.dp),
                Modifier.fillMaxWidth(),
                gap = 12.dp,
            )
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
            StageControlBar(
                c,
                TransportGroupSize.Tablet.copy(sideWidth = 64.dp, pressGrow = 14.dp),
                Modifier.widthIn(max = 560.dp).fillMaxWidth(),
                gap = 24.dp,
            )
            NextChip(c.next, c.queued)
        }
    }
}

/** 标题行：退出、歌名 + 歌手（升降调写在歌手后面）、总分圈、更多。 */
@Composable
private fun StageHeader(c: StageControls, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = c.onExit, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Close, "退出 K 歌") }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text(c.song.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(stageSubtitle(c.song, c.karaoke.keyShift, c.recording), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        AnimationSheetButton(hint = c.animationHint, onClick = c.onAnimation)
        if (c.session.scoring) ScoreRing(c.session.total, Modifier.padding(horizontal = 4.dp))
        StageMore(c)
    }
}

/** 更多：伴奏来源（伴唱面板）、结束演唱（有分数或在录音时，提前出结算）。 */
@Composable
private fun StageMore(c: StageControls) {
    var open by remember { mutableStateOf(false) }
    val triggerFocus = remember { FocusRequester() }
    Box {
        IconButton(onClick = { open = true }, modifier = Modifier.focusRequester(triggerFocus).tvFocusRing(CircleShape)) { Icon(Icons.Filled.MoreVert, "更多") }
        AppDropdownMenu(expanded = open, onDismissRequest = { open = false }, restoreFocus = triggerFocus) {
            DropdownMenuItem(
                text = { Text("伴奏来源") },
                onClick = {
                    open = false
                    KaraokeUi.openSheet()
                },
                modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
            )
            DropdownMenuItem(
                text = { Text("使用引导") },
                onClick = {
                    open = false
                    c.onGuide()
                },
                modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
            )
            if (c.session.scores.isNotEmpty() || c.recording) {
                DropdownMenuItem(
                    text = { Text("结束演唱") },
                    onClick = {
                        open = false
                        c.onFinish()
                    },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                )
            }
        }
    }
}

/** 原唱 / 导唱 / 伴奏（没有真伴奏轨时叫「消人声」）三档；人声比例不是三档之一时都不选中。直接放伴奏版时导唱变灰。 */
@Composable
private fun VocalToggle(karaoke: KaraokeState, modifier: Modifier = Modifier, compact: Boolean = false) {
    ConnectedToggleGroup(
        options = Preset.entries,
        selected = Preset.entries.firstOrNull { it.percent == karaoke.effectivePercent }.takeIf { karaoke.enabled },
        onSelect = { choice ->
            if (!karaoke.enabled) Karaoke.setEnabled(true)
            Karaoke.setVocalPercent(choice.percent)
        },
        label = { it.labelFor(karaoke) },
        modifier = modifier,
        compact = compact,
        enabled = { !karaoke.direct || it != Preset.Guide },
        progress = { it.progressFor(karaoke) },
    )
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

/** 歌手 · 升降调 · 录音中（红字）。 */
@Composable
internal fun stageSubtitle(song: Song, keyShift: Int, recording: Boolean): AnnotatedString {
    val error = MaterialTheme.colorScheme.error
    return buildAnnotatedString {
        append(listOfNotNull(song.artist.takeIf { it.isNotBlank() }, keyShift.takeIf { it != 0 }?.let(::keyName)).joinToString(" · "))
        if (recording) {
            if (length > 0) append(" · ")
            withStyle(SpanStyle(color = error)) { append("录音中") }
        }
    }
}

private fun buildTitle(song: Song): String = listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" · ")

/** 「升 2 调」「降 1 调」。 */
internal fun keyName(keyShift: Int): String = if (keyShift > 0) "升 $keyShift 调" else "降 ${-keyShift} 调"
