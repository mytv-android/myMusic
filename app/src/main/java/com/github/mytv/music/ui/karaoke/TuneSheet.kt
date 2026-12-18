package com.github.mytv.music.ui.karaoke

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.DuetPart
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.KaraokePrefs
import com.github.mytv.music.playback.karaoke.MicEngine
import com.github.mytv.music.playback.karaoke.OutputRoute
import com.github.mytv.music.playback.karaoke.ReverbPreset
import com.github.mytv.music.playback.karaoke.ScoreLevel
import com.github.mytv.music.ui.charts.TvDefaultFocus
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SegmentedGroup
import com.github.mytv.music.ui.components.SwitchRow
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.player.stage.tvSliderKeys
import kotlin.math.roundToInt

private const val ALIGN_STEP_MS = 10
private const val ALIGN_RANGE_MS = 300
private const val LYRIC_STEP_MS = 100
private const val LYRIC_RANGE_MS = 5_000
private val MIC_GAIN_RANGE = 0.5f..2f

/**
 * 调音面板：话筒音量（带电平）、耳返、混响、升降调、人声对齐（可自动测）、歌词时间、打分难度、对唱声部、录音、翻译、外放关导唱。
 * 各项只有标题和数值。人声对齐按输出设备记；歌词时间只对这首歌。耳返开不了时整行变淡，点了弹对话框说原因。
 * 电视 K 歌页没有「更多」：第一行多一个「伴奏来源」（行尾是正在用的来源），点进伴唱面板（[onSource]）。
 */
@Composable
internal fun TuneSheet(
    session: KaraokeSession,
    mic: MicEngine,
    audio: StageAudio,
    route: OutputRoute,
    alignMs: Int,
    onAlign: (Int) -> Unit,
    monitorAvailable: Boolean,
    onMonitorUnavailable: () -> Unit,
    onMeasure: () -> Unit,
    onRecord: (Boolean) -> Unit,
    onSource: () -> Unit,
    onGuide: () -> Unit,
    onDismiss: () -> Unit,
) {
    val prefs by KaraokePrefs.state.collectAsState()
    val karaoke by Karaoke.state.collectAsState()
    val window = LocalAppWindow.current
    val first = remember { FocusRequester() }
    val duet = session.lines.any { it.voice != null }
    AdaptiveSheet(onDismiss = onDismiss, title = "调音") {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (window.isTv) {
                ListRow(
                    title = "伴奏来源",
                    index = 0,
                    count = 1,
                    onClick = onSource,
                    modifier = Modifier.focusRequester(first),
                    icon = Icons.Filled.MusicNote,
                    value = sourceName(karaoke.active),
                )
            }
            ListRow(
                title = "使用引导",
                index = 0,
                count = 1,
                onClick = onGuide,
                icon = Icons.Filled.Info,
            )
            MicCard(mic, session.micOn, prefs.micGain)
            MonitorRow(
                on = prefs.monitor && monitorAvailable,
                latencyMs = audio.monitorLatency.takeIf { it > 0 },
                available = monitorAvailable,
                onToggle = { on -> KaraokePrefs.update { it.copy(monitor = on) } },
                onUnavailable = onMonitorUnavailable,
            )
            Column {
                SectionLabel("混响", Modifier.padding(top = 0.dp))
                ConnectedToggleGroup(
                    options = ReverbPreset.entries,
                    selected = prefs.reverb,
                    onSelect = { preset -> KaraokePrefs.update { it.copy(reverb = preset) } },
                    label = { it.label },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            SegmentedGroup {
                KeyRow(karaoke.keyShift, index = 0, count = 4)
                StepRow(
                    title = "人声对齐",
                    value = msLabel(alignMs),
                    onMinus = { onAlign((alignMs - ALIGN_STEP_MS).coerceAtLeast(-ALIGN_RANGE_MS)) },
                    onPlus = { onAlign((alignMs + ALIGN_STEP_MS).coerceAtMost(ALIGN_RANGE_MS)) },
                    minusLabel = "人声提前",
                    plusLabel = "人声延后",
                    canMinus = alignMs > -ALIGN_RANGE_MS,
                    canPlus = alignMs < ALIGN_RANGE_MS,
                    index = 1,
                    count = 4,
                )
                ListRow(
                    title = if (route == OutputRoute.Speaker) "自动对齐" else "按耳机对齐",
                    index = 2,
                    count = 4,
                    onClick = onMeasure.takeIf { !audio.measuring },
                    icon = Icons.Filled.GraphicEq,
                    value = if (audio.measuring) "测量中" else "",
                    showChevron = false,
                )
                StepRow(
                    title = "歌词时间",
                    value = lyricLabel(session.lyricOffset),
                    onMinus = { session.changeLyricOffset((session.lyricOffset - LYRIC_STEP_MS).coerceAtLeast(-LYRIC_RANGE_MS)) },
                    onPlus = { session.changeLyricOffset((session.lyricOffset + LYRIC_STEP_MS).coerceAtMost(LYRIC_RANGE_MS)) },
                    minusLabel = "歌词提前",
                    plusLabel = "歌词延后",
                    index = 3,
                    count = 4,
                )
            }
            Column {
                SectionLabel("打分难度", Modifier.padding(top = 0.dp))
                ConnectedToggleGroup(
                    options = ScoreLevel.entries,
                    selected = prefs.score,
                    onSelect = { level -> KaraokePrefs.update { it.copy(score = level) } },
                    label = { it.label },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (duet) {
                Column {
                    SectionLabel("我唱", Modifier.padding(top = 0.dp))
                    ConnectedToggleGroup(
                        options = DuetPart.entries,
                        selected = prefs.duet,
                        onSelect = { part -> KaraokePrefs.update { it.copy(duet = part) } },
                        label = { it.label },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            SegmentedGroup {
                SwitchRow(
                    title = "录音",
                    checked = audio.recordOn,
                    onCheckedChange = onRecord,
                    index = 0,
                    count = 3,
                    icon = Icons.Filled.FiberManualRecord,
                )
                SwitchRow(
                    title = "显示翻译",
                    checked = prefs.showTranslation,
                    onCheckedChange = { on -> KaraokePrefs.update { it.copy(showTranslation = on) } },
                    index = 1,
                    count = 3,
                    icon = Icons.Filled.Translate,
                )
                SwitchRow(
                    title = "外放时关掉导唱",
                    checked = prefs.speakerGuideOff,
                    onCheckedChange = { on -> KaraokePrefs.update { it.copy(speakerGuideOff = on) } },
                    index = 2,
                    count = 3,
                    icon = Icons.Filled.Speaker,
                )
            }
        }
        if (window.isTv) TvDefaultFocus(first)
    }
}

/** 正在用的伴奏来源，和伴唱面板里三行的名字一样。 */
private fun sourceName(active: AccompanimentSource?): String = when (active) {
    AccompanimentSource.Instrumental -> "平台伴奏版"
    AccompanimentSource.Stem -> "本机分离"
    AccompanimentSource.Live -> "实时消人声"
    null -> "无"
}

/** 耳返：行尾是实测延迟和开关；开不了时整行变淡，点了说原因。 */
@Composable
private fun MonitorRow(on: Boolean, latencyMs: Int?, available: Boolean, onToggle: (Boolean) -> Unit, onUnavailable: () -> Unit) {
    ListRow(
        title = "耳返",
        index = 0,
        count = 1,
        onClick = { if (available) onToggle(!on) else onUnavailable() },
        modifier = Modifier
            .alpha(if (available) 1f else 0.45f)
            .semantics {
                role = Role.Switch
                toggleableState = ToggleableState(on)
            },
        icon = Icons.Filled.Headphones,
        value = if (on && latencyMs != null) "$latencyMs ms" else "",
        trailing = { Switch(checked = on, onCheckedChange = null, enabled = available) },
    )
}

/** 话筒卡：标题行是「话筒音量」和百分比，下面是电平条和音量滑块。没开话筒时只有滑块。 */
@Composable
private fun MicCard(mic: MicEngine, on: Boolean, gain: Float, modifier: Modifier = Modifier) {
    val level by mic.level.collectAsState()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("话筒音量", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text("${(gain * 100).roundToInt()}%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (on) {
            LinearProgressIndicator(
                progress = { level },
                modifier = Modifier.fillMaxWidth().height(6.dp).semantics { contentDescription = "话筒电平" },
                drawStopIndicator = {},
            )
        }
        val change = { value: Float ->
            val rounded = (value * 20).roundToInt() / 20f
            mic.gain = rounded
            KaraokePrefs.update { it.copy(micGain = rounded) }
        }
        Slider(
            value = gain,
            onValueChange = change,
            valueRange = MIC_GAIN_RANGE,
            // 遥控器一下 ±5%：M3 滑块自己的一步只有 1%，取整到 5% 后等于没动
            modifier = modifier
                .fillMaxWidth()
                .then(if (LocalAppWindow.current.isTv) Modifier.tvSliderKeys(gain, 0.05f, MIC_GAIN_RANGE, change) else Modifier)
                .tvFocusRing(RoundedCornerShape(12.dp))
                .semantics { contentDescription = "话筒音量" },
        )
    }
}

internal fun msLabel(ms: Int): String = when {
    ms > 0 -> "+$ms ms"
    ms < 0 -> "$ms ms"
    else -> "0 ms"
}

internal fun lyricLabel(ms: Int): String = when {
    ms == 0 -> "原样"
    ms > 0 -> "+%.1f 秒".format(ms / 1000f)
    else -> "%.1f 秒".format(ms / 1000f)
}
