package com.github.mytv.music.ui.karaoke

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.Song
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.EngineState
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.KaraokeSources
import com.github.mytv.music.playback.karaoke.KaraokeState
import com.github.mytv.music.playback.karaoke.KaraokePrefs
import com.github.mytv.music.playback.karaoke.SourceState
import com.github.mytv.music.ui.ConfirmDialog
import com.github.mytv.music.ui.charts.TvDefaultFocus
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.FilledTonalIconButton
import com.github.mytv.music.ui.components.FocusSurface
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SegmentedGroup
import com.github.mytv.music.ui.components.SwitchRow
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.components.tvSliderFocus
import com.github.mytv.music.ui.player.stage.tvSliderKeys
import com.github.mytv.music.ui.player.ToolbarIconButton

/** 面板开关：播放页工具栏、电视控制条、K 歌页都从这里打开同一个面板。 */
object KaraokeUi {
    var sheetOpen by mutableStateOf(false)

    /** 单曲菜单「K 歌」：导航层挂上（排到下一首、切过去、进 K 歌页），没挂时菜单里不出这一行。 */
    var singSong: ((Song) -> Unit)? = null

    fun openSheet() {
        sheetOpen = true
    }

    /** 导航层挂上：暂停着就接着放。 */
    var resume: (() -> Unit)? = null

    /** 进 K 歌整页：伴唱跟着打开，人声按设置里「进 K 歌时的人声」；退出时还原成进来前。 */
    fun openStage() {
        sheetOpen = false
        Karaoke.enterStage(KaraokePrefs.state.value.enterPercent)
    }

    /** 伴唱面板的「开始 K 歌」：进 K 歌页，暂停着就接着放。 */
    fun startSinging() {
        openStage()
        resume?.invoke()
    }
}

/**
 * 播放页工具栏的「伴唱」项：关着是话筒图标；开着展开成话筒 + 人声比例（primary 色），
 * 和定时项开着时显示剩余时间一个做法。[compact] 只染色不展开（歌词页一行放不下）。
 */
@Composable
fun ToolbarVocalButton(modifier: Modifier = Modifier, compact: Boolean = false) {
    val state by Karaoke.state.collectAsState()
    if (!state.enabled || compact) {
        ToolbarIconButton(Icons.Filled.Mic, "伴唱", KaraokeUi::openSheet, modifier, selected = state.enabled)
        return
    }
    FocusSurface(
        onClick = KaraokeUi::openSheet,
        modifier = modifier
            .height(48.dp)
            .widthIn(min = 48.dp)
            .animateContentSize(MaterialTheme.motionScheme.fastSpatialSpec())
            .tvFocusRing(CircleShape)
            .semantics {
                contentDescription = "伴唱：人声 ${state.effectivePercent}%"
                role = Role.Button
            },
        shape = CircleShape,
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.primary,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp).clearAndSetSemantics {},
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(Icons.Filled.Mic, null, Modifier.size(20.dp))
            Text("${state.effectivePercent}%", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        }
    }
}

internal enum class Preset(val label: String, val percent: Int) {
    Original("原唱", Karaoke.PRESET_ORIGINAL),
    Guide("导唱", Karaoke.PRESET_GUIDE),
    Accompaniment("伴奏", Karaoke.PRESET_ACCOMPANIMENT),
    ;

    /** 第三档写实：放的是真伴奏轨才叫「伴奏」，只是在原曲上消人声就叫「消人声」。 */
    fun labelFor(state: KaraokeState): String =
        if (this == Accompaniment && !state.realAccompaniment) "消人声" else label

    /** 本机分离还在跑：「消人声」前面画进度圈，分离完淡到真伴奏、字变回「伴奏」。 */
    fun progressFor(state: KaraokeState): Float? =
        if (this == Accompaniment && !state.realAccompaniment && state.stem.state == SourceState.Working) {
            state.stem.percent / 100f
        } else {
            null
        }
}

private enum class SourceDialog { Stem, Install, Live }

/**
 * 伴唱面板：首行开关，人声卡（比例 + 三档预设），伴奏来源三行（行尾是状态），升降调，进 K 歌。
 * 说明不写进行里：点来源行弹对话框；「平台伴奏版」点进选伴奏面板（[InstrumentalPicker]）。
 */
@Composable
fun VocalSheet(song: Song, onDismiss: () -> Unit, showStageButton: Boolean = true) {
    val state by Karaoke.state.collectAsState()
    val engine by KaraokeSources.engine.collectAsState()
    val pendingSeparation by KaraokeSources.pendingSeparation.collectAsState()
    var dialog by remember { mutableStateOf<SourceDialog?>(null) }
    var picking by remember { mutableStateOf(false) }
    val window = LocalAppWindow.current
    val sliderFocus = remember { FocusRequester() }
    AdaptiveSheet(
        onDismiss = onDismiss,
        title = "伴唱",
        subtitle = listOf(song.name, song.artist).filter { it.isNotBlank() }.joinToString(" · "),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SwitchRow(
                title = "开启伴唱",
                checked = state.enabled,
                onCheckedChange = Karaoke::setEnabled,
                index = 0,
                count = 1,
            )
            VocalCard(state, sliderFocus.takeIf { window.isTv })
            Column {
                SectionLabel("伴奏来源", Modifier.padding(top = 0.dp))
                SegmentedGroup {
                    ListRow(
                        title = "平台伴奏版",
                        index = 0,
                        count = 3,
                        onClick = { picking = true },
                        value = instrumentalLabel(state),
                        selected = state.active == AccompanimentSource.Instrumental,
                    )
                    ListRow(
                        title = "本机分离",
                        index = 1,
                        count = 3,
                        onClick = { dialog = if (engine is EngineState.Installed) SourceDialog.Stem else SourceDialog.Install },
                        value = stemLabel(state, engine, waiting = pendingSeparation != null && state.mediaId.isEmpty()),
                        selected = state.active == AccompanimentSource.Stem,
                        showChevron = false,
                    )
                    ListRow(
                        title = "实时消人声",
                        index = 2,
                        count = 3,
                        onClick = { dialog = SourceDialog.Live },
                        value = liveLabel(state),
                        selected = state.active == AccompanimentSource.Live && state.enabled,
                        showChevron = false,
                        modifier = Modifier.alpha(if (state.live.state == SourceState.Unavailable) 0.5f else 1f),
                    )
                }
            }
            KeyRow(state.keyShift)
            // 已经在 K 歌页里（从页里的「更多」打开）就不再给进 K 歌的按钮
            if (showStageButton && !state.stage) {
                Button(
                    onClick = KaraokeUi::startSinging,
                    modifier = Modifier.fillMaxWidth().height(56.dp).tvFocusRing(RoundedCornerShape(28.dp)),
                ) {
                    Icon(Icons.Filled.Mic, null)
                    Spacer(Modifier.width(8.dp))
                    Text("开始 K 歌", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (window.isTv) TvDefaultFocus(sliderFocus)
    }
    when (dialog) {
        SourceDialog.Install -> ConfirmDialog(
            title = "下载本机分离组件",
            message = "约 ${KaraokeSources.DOWNLOAD_MB} MB，只下载一次。之后每首歌在本机分离出人声，分离好的会缓存，再唱不用重来。",
            confirmLabel = "下载",
            onConfirm = { dialog = null; KaraokeSources.installEngine() },
            onDismiss = { dialog = null },
        )
        SourceDialog.Stem -> ConfirmDialog(
            title = "本机分离",
            message = "在本机把这首歌的人声分出来，一首歌大约要一两分钟，分好之前先用实时消人声。",
            confirmLabel = if (state.stem.state == SourceState.Ready) "重新分离" else "分离这首",
            onConfirm = { dialog = null; KaraokeSources.separateCurrent(force = state.stem.state == SourceState.Ready) },
            onDismiss = { dialog = null },
        )
        SourceDialog.Live -> ConfirmDialog(
            title = "实时消人声",
            message = if (state.live.state == SourceState.Unavailable) {
                "这首是单声道录音，左右声道完全一样，没法实时分出人声。可以用本机分离或平台伴奏版。"
            } else {
                "播放时直接减掉居中的人声，马上能用；低音和混响会残留一些，有更好的来源时自动换过去。"
            },
            confirmLabel = "知道了",
            onConfirm = { dialog = null },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
    if (picking) InstrumentalPicker(song) { picking = false }
}

/** 直接放平台伴奏版时没有人声轨：滑块和「导唱」变灰，只剩原唱（原曲）/ 伴奏（伴奏版）两档。 */
@Composable
private fun VocalCard(state: KaraokeState, focus: FocusRequester? = null) {
    val percent = state.effectivePercent
    val preset = Preset.entries.firstOrNull { it.percent == percent }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("人声", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text("$percent%", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val change = { value: Float ->
            if (!state.enabled) Karaoke.setEnabled(true)
            Karaoke.setVocalPercent(value.toInt())
        }
        Slider(
            value = percent.toFloat(),
            onValueChange = change,
            enabled = !state.direct,
            valueRange = 0f..100f,
            // 遥控器一下 ±5%，按住加速；M3 滑块自己一步只有 1%
            // 电视默认焦点：滑块；直接放时滑块不能动，落到选中的那一档
            modifier = Modifier
                .then(if (focus != null && !state.direct) Modifier.focusRequester(focus) else Modifier)
                .fillMaxWidth()
                .then(if (LocalAppWindow.current.isTv) Modifier.tvSliderKeys(state.vocalPercent.toFloat(), 5f, 0f..100f, change) else Modifier)
                .tvSliderFocus()
                .semantics { contentDescription = "人声比例" },
        )
        ConnectedToggleGroup(
            options = Preset.entries,
            selected = preset,
            onSelect = { choice ->
                if (!state.enabled) Karaoke.setEnabled(true)
                Karaoke.setVocalPercent(choice.percent)
            },
            label = { it.labelFor(state) },
            modifier = Modifier.fillMaxWidth(),
            selectedFocus = focus?.takeIf { state.direct },
            enabled = { !state.direct || it != Preset.Guide },
            progress = { it.progressFor(state) },
        )
    }
}

/** 升降调：标题在左，−/数值/+ 在行尾；数值 0 写「原调」。 */
@Composable
internal fun KeyRow(keyShift: Int, index: Int = 0, count: Int = 1) {
    StepRow(
        title = "升降调",
        value = keyLabel(keyShift),
        onMinus = { Karaoke.setKey(keyShift - 1) },
        onPlus = { Karaoke.setKey(keyShift + 1) },
        minusLabel = "降调",
        plusLabel = "升调",
        canMinus = keyShift > -Karaoke.KEY_RANGE,
        canPlus = keyShift < Karaoke.KEY_RANGE,
        index = index,
        count = count,
    )
}

/** 步进行：标题在左，−/数值/+ 在行尾。升降调、人声对齐、歌词时间共用。 */
@Composable
internal fun StepRow(
    title: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    minusLabel: String,
    plusLabel: String,
    index: Int,
    count: Int,
    canMinus: Boolean = true,
    canPlus: Boolean = true,
    modifier: Modifier = Modifier,
) {
    ListRow(
        title = title,
        index = index,
        count = count,
        onClick = null,
        modifier = modifier,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(
                    onClick = onMinus,
                    enabled = canMinus,
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) { Icon(Icons.Filled.Remove, minusLabel) }
                Text(
                    value,
                    Modifier.widthIn(min = 56.dp).heightIn(min = 24.dp),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
                FilledTonalIconButton(
                    onClick = onPlus,
                    enabled = canPlus,
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) { Icon(Icons.Filled.Add, plusLabel) }
            }
        },
    )
}

internal fun keyLabel(keyShift: Int): String = when {
    keyShift > 0 -> "+$keyShift"
    keyShift < 0 -> "$keyShift"
    else -> "原调"
}

private fun instrumentalLabel(state: KaraokeState): String = when (state.instrumental.state) {
    SourceState.Ready -> if (state.active == AccompanimentSource.Instrumental) "正在用" else "已找到"
    SourceState.Working -> "查找中"
    SourceState.Unavailable -> "没找到"
    SourceState.Failed -> "没对上"
    else -> "未查找"
}

private fun stemLabel(state: KaraokeState, engine: EngineState, waiting: Boolean): String = when (engine) {
    is EngineState.Downloading -> "下载 ${engine.percent}%"
    is EngineState.NotInstalled, is EngineState.Failed -> "未安装"
    is EngineState.Installed -> if (waiting) "排队中" else when (state.stem.state) {
        SourceState.Ready -> if (state.active == AccompanimentSource.Stem) "正在用" else "已分离"
        SourceState.Working -> if (state.stem.percent > 0) "${state.stem.percent}%" else "排队中"
        SourceState.Failed -> "失败"
        else -> "未分离"
    }
}

private fun liveLabel(state: KaraokeState): String = when {
    state.live.state == SourceState.Unavailable -> "不可用"
    state.active == AccompanimentSource.Live -> if (state.enabled) "正在用" else "可用"
    else -> "备用"
}
