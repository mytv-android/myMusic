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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.mytv.music.playback.karaoke.DuetPart
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.KaraokePrefs
import com.github.mytv.music.playback.karaoke.MicEngine
import com.github.mytv.music.playback.karaoke.OutputRoute
import com.github.mytv.music.playback.karaoke.ScoreLevel
import com.github.mytv.music.ui.charts.TvDefaultFocus
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SegmentedGroup
import com.github.mytv.music.ui.components.SwitchRow
import kotlin.math.roundToInt

private const val ALIGN_STEP_MS = 10
private const val ALIGN_RANGE_MS = 300
private const val LYRIC_STEP_MS = 100
private const val LYRIC_RANGE_MS = 5_000

/**
 * 调音面板：话筒音量（带电平）、升降调、人声对齐、歌词时间、打分难度、对唱声部、翻译、外放关导唱。
 * 各项只有标题和数值。人声对齐按输出设备记；歌词时间只对这首歌。
 */
@Composable
internal fun TuneSheet(
    session: KaraokeSession,
    mic: MicEngine,
    route: OutputRoute,
    alignMs: Int,
    onAlign: (Int) -> Unit,
    onDismiss: () -> Unit,
    extra: @Composable () -> Unit = {},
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
            MicCard(mic, session.micOn, prefs.micGain, Modifier.then(if (window.isTv) Modifier.focusRequester(first) else Modifier))
            extra()
            SegmentedGroup {
                KeyRow(karaoke.keyShift, index = 0, count = 3)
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
                    count = 3,
                )
                StepRow(
                    title = "歌词时间",
                    value = lyricLabel(session.lyricOffset),
                    onMinus = { session.changeLyricOffset((session.lyricOffset - LYRIC_STEP_MS).coerceAtLeast(-LYRIC_RANGE_MS)) },
                    onPlus = { session.changeLyricOffset((session.lyricOffset + LYRIC_STEP_MS).coerceAtMost(LYRIC_RANGE_MS)) },
                    minusLabel = "歌词提前",
                    plusLabel = "歌词延后",
                    index = 2,
                    count = 3,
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
                    title = "显示翻译",
                    checked = prefs.showTranslation,
                    onCheckedChange = { on -> KaraokePrefs.update { it.copy(showTranslation = on) } },
                    index = 0,
                    count = 2,
                )
                SwitchRow(
                    title = "外放时关掉导唱",
                    checked = prefs.speakerGuideOff,
                    onCheckedChange = { on -> KaraokePrefs.update { it.copy(speakerGuideOff = on) } },
                    index = 1,
                    count = 2,
                )
            }
        }
        if (window.isTv) TvDefaultFocus(first)
    }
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
        Slider(
            value = gain,
            onValueChange = { value ->
                val rounded = (value * 20).roundToInt() / 20f
                mic.gain = rounded
                KaraokePrefs.update { it.copy(micGain = rounded) }
            },
            valueRange = 0.5f..2f,
            modifier = modifier.fillMaxWidth().semantics { contentDescription = "话筒音量" },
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
