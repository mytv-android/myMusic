package com.github.mytv.music.ui.karaoke

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VerticalAlignTop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.sync.KaraokePanelHandlers
import com.github.mytv.music.data.sync.KaraokePanelServer
import com.github.mytv.music.data.sync.KaraokePanelSnapshot
import com.github.mytv.music.data.sync.LocalNetworkAccess
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.KaraokeState
import com.github.mytv.music.playback.karaoke.MicInput
import com.github.mytv.music.ui.Cover
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.formatTime
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.FocusSurface
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.WavySeekBar
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.library.LocalNetworkHint
import com.github.mytv.music.ui.player.TransportButtonGroup
import com.github.mytv.music.ui.player.TransportGroupSize
import com.github.mytv.music.ui.player.TvSeekStepMs
import com.github.mytv.music.ui.player.seekStepTarget
import com.github.mytv.music.ui.settings.QrCodeImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** 控制条多久没按键自己收起。 */
private const val DOCK_HIDE_MS = 8_000L

/** 环境态下遥控器操作的回执停留多久；连按时重新计时。 */
private const val HINT_MS = 1_200L

/** 环境态下按上键、左右键的回执：每按一次是一个新对象，提示据此重新计时。 */
private class StageHint(val icon: ImageVector, val text: String, val detail: String? = null)

/** 两次返回键算「再按一次退出」的间隔，和提示条露出的时间一样长。 */
internal const val BACK_AGAIN_MS = 4_000L

/** 电视 K 歌页的控制条状态；返回键在 [KaraokeScreen] 里也要看它。 */
@Stable
internal class TvStageState {
    var awake by mutableStateOf(false)
    var touchedAt by mutableLongStateOf(0L)
    var backArmedAt = 0L

    fun touch(now: Long) {
        touchedAt = now
    }
}

/** 原唱 ↔ 伴奏（遥控器上键、控制条第一项）：伴奏时切原唱，其余（原唱、导唱、别的比例）都切伴奏。 */
internal fun toggleAccompaniment(karaoke: KaraokeState) {
    if (!karaoke.enabled) Karaoke.setEnabled(true)
    val accompaniment = karaoke.enabled && karaoke.effectivePercent == Karaoke.PRESET_ACCOMPANIMENT
    Karaoke.setVocalPercent(if (accompaniment) Karaoke.PRESET_ORIGINAL else Karaoke.PRESET_ACCOMPANIMENT)
}

/** 人声比例对应的名字；不是三档之一时写百分比。 */
internal fun vocalName(karaoke: KaraokeState): String = when {
    !karaoke.enabled -> "原唱"
    else -> Preset.entries.firstOrNull { it.percent == karaoke.effectivePercent }?.labelFor(karaoke) ?: "人声 ${karaoke.vocalPercent}%"
}

/** 右下角的话筒状态。 */
internal fun micStatus(input: MicInput?, granted: Boolean): Pair<ImageVector, String> = when {
    input == null -> Icons.Filled.MicOff to "没接话筒 · 伴唱模式"
    !granted -> Icons.Filled.MicOff to "${input.label} · 没有授权"
    else -> when (input) {
        MicInput.Usb -> Icons.Filled.Usb
        MicInput.Bluetooth -> Icons.Filled.Bluetooth
        else -> Icons.Filled.Mic
    } to "${input.label} · 已连接"
}

/**
 * 电视 K 歌页：播放页「环境模式」换成 K 歌的内容。左上正在唱、右上总分和已点、中间音准线和大字双行歌词、
 * 左下扫码点歌、右下话筒状态、底边细进度。确认键唤出控制条（第一项原唱 / 伴奏），8 秒不按键自己收起。
 *
 * 遥控器（控制条收起时）：左右快退快进、上键原唱 ↔ 伴奏、下键已点、菜单键调音；返回键见 [KaraokeScreen]。
 * [covered] 时结算页、录音调整页盖在上面，焦点交给它们。
 */
@Composable
internal fun TvKaraokeStage(
    c: StageControls,
    tv: TvStageState,
    position: State<Long>,
    duration: Long,
    actions: MusicActions,
    lane: @Composable ColumnScope.(Dp, TextUnit, TextUnit) -> Unit,
    panelUrl: String?,
    mic: Pair<ImageVector, String>,
    covered: Boolean,
    onOpenQueue: () -> Unit,
    onOpenQr: () -> Unit,
) {
    val idleFocus = remember { FocusRequester() }
    val chipFocus = remember { FocusRequester() }
    var swallowUp by remember { mutableStateOf(false) }
    // 控制条收起时按键没有别的地方能看出结果：切到了原唱还是伴奏、跳到了哪
    var hint by remember { mutableStateOf<StageHint?>(null) }
    LaunchedEffect(tv.awake, covered) {
        if (covered) return@LaunchedEffect
        if (tv.awake) chipFocus.requestFocusWithRetry() else idleFocus.requestFocusWithRetry()
    }
    LaunchedEffect(tv.awake, tv.touchedAt) {
        if (!tv.awake) return@LaunchedEffect
        delay(DOCK_HIDE_MS)
        tv.awake = false
    }
    val latestDuration by rememberUpdatedState(duration)
    Box(
        Modifier
            .fillMaxSize()
            .onPreviewKeyEvent { event ->
                val center = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (event.type == KeyEventType.KeyUp) {
                    // 唤出控制条那一下的抬起不能落到刚拿到焦点的「伴奏」上
                    if (center && swallowUp) {
                        swallowUp = false
                        return@onPreviewKeyEvent true
                    }
                    return@onPreviewKeyEvent false
                }
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                if (swallowUp) {
                    // 唤出那一下按住不放：后面的重复按下也不给刚拿到焦点的按钮
                    if (center && event.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent true
                    // 新的一次按下：那下抬起常常送不到这里（焦点正从空闲点交给控制条），
                    // 留着不清就会吞掉这次的抬起，控制条上第一次按哪个都没反应
                    swallowUp = false
                }
                tv.touch(System.currentTimeMillis())
                if (event.key == Key.Menu) {
                    c.onTune()
                    return@onPreviewKeyEvent true
                }
                if (tv.awake) return@onPreviewKeyEvent false
                when {
                    center -> {
                        swallowUp = true
                        tv.awake = true
                    }
                    event.key == Key.DirectionLeft || event.key == Key.DirectionRight -> {
                        val step = if (event.key == Key.DirectionRight) TvSeekStepMs else -TvSeekStepMs
                        val target = seekStepTarget(position.value, step, latestDuration)
                        actions.seek(target)
                        hint = StageHint(
                            if (step > 0) Icons.Filled.FastForward else Icons.Filled.FastRewind,
                            "${abs(step) / 1_000} 秒",
                            if (latestDuration > 0) "${formatTime(target)} / ${formatTime(latestDuration)}" else formatTime(target),
                        )
                    }
                    event.key == Key.DirectionUp -> {
                        toggleAccompaniment(c.karaoke)
                        hint = StageHint(Icons.Filled.Mic, vocalName(Karaoke.state.value))
                    }
                    event.key == Key.DirectionDown -> onOpenQueue()
                    else -> return@onPreviewKeyEvent false
                }
                true
            },
    ) {
        // 控制条收起时焦点停在这里，方向键交给上面的映射
        Box(Modifier.size(1.dp).focusRequester(idleFocus).focusProperties { canFocus = !tv.awake }.focusable())

        val laneHeight = if (tv.awake) 118.dp else 150.dp
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 56.dp, end = 56.dp, top = 112.dp, bottom = if (tv.awake) 176.dp else 112.dp),
        ) {
            if (tv.awake) lane(laneHeight, 38.sp, 42.sp) else lane(laneHeight, 42.sp, 50.sp)
        }

        NowSinging(c, Modifier.align(Alignment.TopStart).padding(start = 56.dp, top = 36.dp))
        Row(
            Modifier.align(Alignment.TopEnd).padding(end = 56.dp, top = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (c.session.scoring) ScoreRing(c.session.total, ring = 48.dp)
            QueuedPill(c.queued, c.next)
        }

        AnimatedVisibility(!tv.awake, Modifier.fillMaxSize(), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                if (panelUrl != null) {
                    OrderQr(panelUrl, Modifier.align(Alignment.BottomStart).padding(start = 56.dp, bottom = 22.dp))
                }
                MicPill(mic, Modifier.align(Alignment.BottomEnd).padding(end = 56.dp, bottom = 30.dp))
                ThinProgress(position, duration, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp))
                StageHintChip(hint, Modifier.align(Alignment.BottomCenter).padding(bottom = 40.dp))
            }
        }
        AnimatedVisibility(
            tv.awake,
            Modifier.align(Alignment.BottomCenter).padding(start = 48.dp, end = 48.dp, bottom = 24.dp),
            enter = slideInVertically { it / 2 } + fadeIn(),
            exit = slideOutVertically { it / 2 } + fadeOut(),
        ) {
            StageDock(c, position, duration, actions, chipFocus, qr = panelUrl != null, onOpenQueue = onOpenQueue, onOpenQr = onOpenQr)
        }
    }
}

/** 底部正中的回执：和电视播放页快进快退的提示同一个样子，停 [HINT_MS] 后淡掉。 */
@Composable
private fun StageHintChip(hint: StageHint?, modifier: Modifier = Modifier) {
    val alpha = remember { Animatable(0f) }
    var shown by remember { mutableStateOf<StageHint?>(null) }
    LaunchedEffect(hint) {
        if (hint == null) return@LaunchedEffect
        shown = hint
        alpha.snapTo(1f)
        delay(HINT_MS)
        alpha.animateTo(0f, tween(400))
        shown = null
    }
    val current = shown ?: return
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
            Icon(current.icon, null, Modifier.size(26.dp), tint = MaterialTheme.colorScheme.primary)
            Text(current.text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            current.detail?.let {
                Text(it, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** 左上：圆封面 + 歌名 + 歌手 · 升降调 · 录音中。 */
@Composable
private fun NowSinging(c: StageControls, modifier: Modifier = Modifier) {
    Row(
        modifier
            .widthIn(max = 380.dp)
            .height(64.dp)
            .clip(RoundedCornerShape(32.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
            .padding(start = 8.dp, end = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Cover(c.song.cover, c.song.title, 48.dp, shape = CircleShape)
        Column(Modifier.weight(1f, fill = false)) {
            Text(c.song.title, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                stageSubtitle(c.song, c.karaoke.keyShift, c.recording),
                fontSize = 14.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 右上：「3 已点 · 下一首 夜航星」。随机播放时不知道下一首，只写已点。 */
@Composable
private fun QueuedPill(queued: Int, next: Song?) {
    if (queued <= 0) return
    Row(
        Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
            .padding(start = 8.dp, end = 20.dp)
            .widthIn(max = 320.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            Modifier.heightIn(min = 32.dp).widthIn(min = 32.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary).padding(horizontal = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("$queued", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
        }
        Text(
            buildString {
                append("已点")
                if (next != null) append(" · 下一首 ")
            },
            fontSize = 16.sp,
            maxLines = 1,
        )
        if (next != null) {
            Text(next.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 左下：点歌二维码。二维码要浅底深码，扫码器才认。 */
@Composable
private fun OrderQr(url: String, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
            .padding(start = 10.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(72.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(4.dp)) {
            QrCodeImage(url, Modifier.fillMaxSize(), description = "点歌二维码")
        }
        Text("扫码点歌", fontSize = 17.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun MicPill(mic: Pair<ImageVector, String>, modifier: Modifier = Modifier) {
    Row(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f))
            .padding(start = 12.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(mic.first, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
        Text(mic.second, fontSize = 15.sp, maxLines = 1)
    }
}

/** 底边 3dp 细进度，只在绘制阶段读进度。 */
@Composable
private fun ThinProgress(position: State<Long>, duration: Long, modifier: Modifier = Modifier) {
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.18f)
    val fill = MaterialTheme.colorScheme.primary
    Spacer(
        modifier.drawBehind {
            drawRect(track)
            val fraction = if (duration > 0) (position.value.toFloat() / duration).coerceIn(0f, 1f) else 0f
            drawRect(fill, size = Size(size.width * fraction, size.height))
        },
    )
}

/**
 * 控制条：左边按钮组（重唱、播放、切歌），右边原唱 / 伴奏、升降调、录音、调音、已点、扫码点歌、退出；
 * 下面一行进度。焦点默认落在原唱 / 伴奏。
 */
@Composable
private fun StageDock(
    c: StageControls,
    position: State<Long>,
    duration: Long,
    actions: MusicActions,
    chipFocus: FocusRequester,
    qr: Boolean,
    onOpenQueue: () -> Unit,
    onOpenQr: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.9f), RoundedCornerShape(28.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth().focusGroup()) {
            val actionCount = if (qr) 7 else 6
            val gap = if (maxWidth < 760.dp) 8.dp else 12.dp
            val chipWidth = 116.dp
            val button = ((maxWidth - TransportGroupSize.Tv.width - 12.dp - chipWidth - gap * actionCount).value / actionCount)
                .coerceIn(24f, 48f).dp
            val icon = button * 0.5f
            val actionWidth = chipWidth + gap * actionCount + button * actionCount
            val transport = scaledTransportSize(
                TransportGroupSize.Tv,
                (maxWidth - 12.dp - actionWidth).coerceIn(120.dp, TransportGroupSize.Tv.width),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TransportButtonGroup(
                    playing = c.playing,
                    onPrevious = c.onRestart,
                    onPlayPause = c.onPlayPause,
                    onNext = c.onNext,
                    size = transport,
                    leadIcon = Icons.Filled.Replay,
                    leadLabel = "重唱",
                    trailIcon = Icons.Filled.SkipNext,
                    trailLabel = "切歌",
                )
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
                    VocalChip(c.karaoke, Modifier.focusRequester(chipFocus))
                    StageDockAction(Icons.Filled.Piano, "升降调", c.onKey, on = c.karaoke.keyShift != 0, size = button, iconSize = icon)
                    StageDockAction(
                        Icons.Filled.FiberManualRecord,
                        if (c.recording) "停止录音" else "录音",
                        c.onRecord,
                        tint = if (c.recording) MaterialTheme.colorScheme.error else null,
                        size = button,
                        iconSize = icon,
                    )
                    StageDockAction(Icons.Filled.Tune, "调音", c.onTune, size = button, iconSize = icon)
                    StageDockAction(Icons.Filled.AutoAwesome, "歌词动效", c.onAnimation, size = button, iconSize = icon)
                    StageDockAction(Icons.AutoMirrored.Filled.QueueMusic, "已点", onOpenQueue, size = button, iconSize = icon)
                    if (qr) StageDockAction(Icons.Filled.QrCode2, "扫码点歌", onOpenQr, size = button, iconSize = icon)
                    StageDockAction(Icons.Filled.Close, "退出 K 歌", c.onExit, size = button, iconSize = icon)
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ElapsedTime(position)
            WavySeekBar(
                position = position,
                duration = duration,
                playing = c.playing,
                onSeek = actions::seek,
                modifier = Modifier.weight(1f).tvFocusRing(RoundedCornerShape(16.dp), scale = 1f),
                showTimes = false,
            )
            Text(formatTime(duration), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ElapsedTime(position: State<Long>) {
    val seconds by remember(position) { derivedStateOf { position.value / 1_000L } }
    Text(formatTime(seconds * 1_000L), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** 原唱 / 伴奏切换：写着现在是哪个，伴奏时 primaryContainer 底；按一下和遥控器上键同一个动作。 */
@Composable
private fun VocalChip(karaoke: KaraokeState, modifier: Modifier = Modifier) {
    val accompaniment = karaoke.enabled && karaoke.effectivePercent == Karaoke.PRESET_ACCOMPANIMENT
    FocusSurface(
        onClick = { toggleAccompaniment(karaoke) },
        modifier = modifier.height(48.dp).tvFocusRing(CircleShape).semantics { role = Role.Button },
        shape = CircleShape,
        color = if (accompaniment) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        contentColor = if (accompaniment) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(Modifier.padding(start = 14.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Filled.Mic, null, Modifier.size(20.dp))
            Text(vocalName(karaoke), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** 控制条上的 48dp 圆钮：12% onSurface 底，开着时图标染主色（和播放页控制条一个规则）。 */
@Composable
private fun StageDockAction(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    on: Boolean = false,
    tint: Color? = null,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
) {
    FocusSurface(
        onClick = onClick,
        modifier = Modifier
            .size(size)
            .tvFocusRing(CircleShape)
            .semantics {
                role = Role.Button
                if (on) stateDescription = "已开启"
            },
        shape = CircleShape,
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
        contentColor = tint ?: if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
    ) {
        Box(contentAlignment = Alignment.Center) { Icon(icon, label, Modifier.size(iconSize)) }
    }
}

/** 顶歌、删歌后焦点回到第 [index] 位；队列还没刷新时那一位还是点的那首（[from]），换成别的歌再拿。 */
private class Refocus(val index: Int, val from: String, val button: Boolean)

/**
 * 已点：正在唱的一首在最上面，后面是队列。点一行马上唱这首；右边顶歌（插到下一首）、删除。
 * 点歌人的称呼来自手机点歌台。
 */
@Composable
internal fun KaraokeQueueSheet(queue: List<Song>, current: Song?, actions: MusicActions, onDismiss: () -> Unit) {
    val index = queue.indexOfFirst { it.key == current?.key }
    val upcoming = if (index >= 0) queue.withIndex().drop(index + 1) else emptyList()
    val count = upcoming.size + if (current != null) 1 else 0
    val firstFocus = remember { FocusRequester() }
    // 行的 key 带下标，顶歌、删歌后焦点所在的行会重建，焦点就跑到右上角的关闭键；电视上连着顶几首要一路按回来
    var refocus by remember { mutableStateOf<Refocus?>(null) }
    // 随机播放时顶歌可能不改列表顺序，那一位一直等不到新歌；过一会儿作废，免得之后换歌时焦点被拽走
    LaunchedEffect(refocus) {
        if (refocus != null) {
            delay(3_000)
            refocus = null
        }
    }
    AdaptiveSheet(onDismiss = onDismiss, title = "已点", subtitle = if (upcoming.isEmpty()) "" else "${upcoming.size} 首") {
        LazyColumn(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            if (current != null) {
                item(key = "current") {
                    ListRow(
                        title = current.title,
                        index = 0,
                        count = count,
                        onClick = null,
                        icon = Icons.Filled.GraphicEq,
                        iconTone = com.github.mytv.music.ui.components.IconTone.Primary,
                        summary = listOf(current.artist, "正在唱").filter { it.isNotBlank() }.joinToString(" · "),
                        singleLine = true,
                    )
                }
            }
            itemsIndexed(upcoming, key = { _, item -> "q${item.index}:${item.value.key}" }) { i, (at, song) ->
                val by = KaraokeRequests.by(song.key)
                // 顶 / 删在可点的整行里面：方向键的二维搜索跳不进子项，电视上只能靠这里指路——
                // 行上按右进第一个按钮，第一个按钮上按左回到行
                val rowFocus = remember { FocusRequester() }
                val buttonFocus = remember { FocusRequester() }
                val backToRow = Modifier.focusRequester(buttonFocus).focusProperties { left = rowFocus }
                LaunchedEffect(refocus, i, song.key) {
                    val pending = refocus ?: return@LaunchedEffect
                    if (pending.index != i || pending.from == song.key) return@LaunchedEffect
                    // 顶歌后留在这一位的「顶」上；第一位没有「顶」，落在行上。
                    // 拿到焦点再清 refocus：它是这个 effect 的 key，先清会把还在等帧的请求取消掉
                    (if (pending.button && i > 0) buttonFocus else rowFocus).requestFocusWithRetry()
                    refocus = null
                }
                ListRow(
                    title = song.title,
                    index = i + if (current != null) 1 else 0,
                    count = count,
                    onClick = {
                        actions.playQueueIndex(at)
                        onDismiss()
                    },
                    modifier = (if (i == 0) Modifier.focusRequester(firstFocus) else Modifier)
                        .focusRequester(rowFocus)
                        .focusProperties { right = buttonFocus },
                    summary = listOf(song.artist, by.takeIf { it.isNotBlank() }?.let { "$it 点的" }).filter { !it.isNullOrBlank() }.joinToString(" · "),
                    showChevron = false,
                    leading = { Cover(song.cover, song.title, 40.dp, corner = 8.dp) },
                    trailing = {
                        if (i > 0) {
                            IconButton(
                                onClick = {
                                    refocus = Refocus(i, song.key, button = true)
                                    if (actions.moveQueueItemNext(at, song.key) == null) refocus = null
                                },
                                modifier = backToRow.tvFocusRing(CircleShape),
                            ) {
                                Icon(Icons.Filled.VerticalAlignTop, "顶歌")
                            }
                        }
                        IconButton(
                            onClick = {
                                // 删的是最后一首就落到上一首
                                val stay = if (i < upcoming.lastIndex) i else i - 1
                                refocus = if (stay >= 0) Refocus(stay, song.key, button = false) else null
                                if (actions.removeQueueIndex(at, song.key) == null) refocus = null
                            },
                            modifier = (if (i == 0) backToRow else Modifier).tvFocusRing(CircleShape),
                        ) {
                            Icon(Icons.Filled.Delete, "删除")
                        }
                    },
                )
            }
            if (upcoming.isEmpty()) {
                item(key = "empty") {
                    Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                        Text("还没有人点歌", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (upcoming.isNotEmpty()) com.github.mytv.music.ui.library.TvDefaultFocus(firstFocus)
}

/** 控制条「扫码点歌」：大二维码；Android 17 没给局域网权限时提示去设置。 */
@Composable
internal fun KaraokeQrSheet(url: String, onDismiss: () -> Unit) {
    AdaptiveSheet(onDismiss = onDismiss, title = "扫码点歌") {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Box(Modifier.size(240.dp).clip(RoundedCornerShape(20.dp)).background(Color.White).padding(12.dp)) {
                QrCodeImage(url, Modifier.fillMaxSize(), description = "点歌二维码")
            }
            LocalNetworkHint()
        }
    }
}

/** 进程内只申请一次局域网权限：Android 17 起没有它，手机扫了码也打不开点歌台。 */
private var localNetworkAsked = false

@Composable
internal fun RequestLocalNetworkOnce() {
    val context = LocalContext.current
    if (!LocalNetworkAccess.isRequired(context)) return
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (localNetworkAsked || LocalNetworkAccess.isGranted(context)) return@LaunchedEffect
        localNetworkAsked = true
        launcher.launch(LocalNetworkAccess.PERMISSION)
    }
}

internal sealed interface KaraokePanelUi {
    data object Starting : KaraokePanelUi
    data class Ready(val url: String) : KaraokePanelUi
    data class Failed(val message: String) : KaraokePanelUi
}

/**
 * 点歌台服务：电视 K 歌页在前台时开着，退到后台关掉；过期（[KaraokePanelServer] 的会话时长）后换一个新的，
 * 开不起来（没连网）30 秒后再试。
 */
@Composable
internal fun rememberKaraokePanel(snapshot: () -> KaraokePanelSnapshot, handlers: KaraokePanelHandlers): KaraokePanelUi {
    val context = LocalContext.current.applicationContext
    val lifecycleOwner = LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) {
        mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
    }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val currentSnapshot = rememberUpdatedState(snapshot)
    val currentHandlers = rememberUpdatedState(handlers)
    var generation by remember { mutableIntStateOf(0) }
    return produceState<KaraokePanelUi>(KaraokePanelUi.Starting, generation, resumed) {
        value = KaraokePanelUi.Starting
        if (!resumed) return@produceState
        var server: KaraokePanelServer? = null
        try {
            val started = withContext(Dispatchers.IO) {
                KaraokePanelServer(
                    assets = { name ->
                        runCatching { context.assets.open("karaoke-panel/$name").use { it.readBytes() } }.getOrNull()
                    },
                    snapshot = { currentSnapshot.value() },
                    handlers = KaraokePanelHandlers(
                        search = { query -> currentHandlers.value.search(query) },
                        command = { command -> currentHandlers.value.command(command) },
                    ),
                ).also { server = it }.startPanel()
            }
            value = KaraokePanelUi.Ready(started.url)
            delay((started.expiresAt - System.currentTimeMillis()).coerceAtLeast(1_000L))
            generation++
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            value = KaraokePanelUi.Failed(error.message ?: "点歌台开不起来")
            delay(30_000L)
            generation++
        } finally {
            server?.stop()
        }
    }.value
}
