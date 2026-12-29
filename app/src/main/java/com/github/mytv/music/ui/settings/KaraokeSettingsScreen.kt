package com.github.mytv.music.ui.settings

import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.github.mytv.music.playback.karaoke.AccompanimentSource
import com.github.mytv.music.playback.karaoke.EngineState
import com.github.mytv.music.playback.karaoke.KaraokePrefs
import com.github.mytv.music.playback.karaoke.KaraokeSources
import com.github.mytv.music.playback.karaoke.ScoreLevel
import com.github.mytv.music.playback.karaoke.SeparationEngine
import com.github.mytv.music.playback.karaoke.SeparationModel
import com.github.mytv.music.playback.karaoke.StemCache
import com.github.mytv.music.playback.karaoke.TakeMixer
import com.github.mytv.music.ui.ConfirmDialog
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.OutlinedButton
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SwitchRow
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.formatBytes
import com.github.mytv.music.ui.karaoke.Preset
import com.github.mytv.music.ui.library.TvDefaultFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

private enum class KaraokeDialog { DeleteEngine, Model, Stems, ClearStems, Enter, Score }

/** 设置 › K 歌：伴奏（分离组件、分离模型、分离缓存、平台伴奏版）、演唱（进 K 歌时的人声、外放关导唱、打分难度）、录音位置。 */
@OptIn(UnstableApi::class)
@Composable
internal fun KaraokeSettingsScreen(onBack: () -> Unit, embedded: Boolean) {
    val context = LocalContext.current
    val prefs by KaraokePrefs.state.collectAsState()
    val engine by KaraokeSources.engine.collectAsState()
    val cacheBytes by KaraokeSources.cacheBytes.collectAsState()
    var dialog by remember { mutableStateOf<KaraokeDialog?>(null) }
    // 组件装好后换成一个还没下载的模型：先确认再下载
    var pendingModel by remember { mutableStateOf<SeparationModel?>(null) }
    val chooseModel: (SeparationModel) -> Unit = { choice ->
        if (choice != prefs.separationModel) {
            when {
                // 本机已经有这个模型：直接换，装一遍只是核对文件、刷新状态，不联网
                SeparationEngine.isComplete(context, choice) -> {
                    KaraokePrefs.update { it.copy(separationModel = choice) }
                    KaraokeSources.installEngine()
                }
                engine is EngineState.Installed -> pendingModel = choice
                // 还没装组件：只记下选择，下载时下这个
                else -> KaraokePrefs.update { it.copy(separationModel = choice) }
            }
        }
    }
    SettingsPage(SettingsSection.Karaoke, embedded, onBack) {
        item(key = "accHead", contentType = "sectionHeader") { SectionLabel("伴奏") }
        item(key = "acc", contentType = "rows") {
            Column {
                EngineRow(
                    engine,
                    downloadMb = KaraokeSources.DOWNLOAD_MB,
                    index = 0,
                    count = 4,
                    onDelete = { dialog = KaraokeDialog.DeleteEngine },
                )
                ListRow(
                    title = "分离模型",
                    index = 1,
                    count = 4,
                    // 下载中不能换，免得下到一半的和设置对不上
                    onClick = if (engine is EngineState.Downloading) null else ({ dialog = KaraokeDialog.Model }),
                    icon = Icons.Filled.GraphicEq,
                    value = prefs.separationModel.label,
                )
                ListRow(
                    title = "分离好的伴奏",
                    index = 2,
                    count = 4,
                    onClick = { dialog = KaraokeDialog.Stems },
                    icon = Icons.Filled.FolderOpen,
                    value = formatBytes(cacheBytes),
                )
                SwitchRow(
                    title = "优先用平台伴奏版",
                    checked = prefs.preferInstrumental,
                    onCheckedChange = { on -> KaraokePrefs.update { it.copy(preferInstrumental = on) } },
                    index = 3,
                    count = 4,
                    icon = Icons.Filled.MusicNote,
                )
            }
        }
        item(key = "singHead", contentType = "sectionHeader") { SectionLabel("演唱") }
        item(key = "sing", contentType = "rows") {
            Column {
                ListRow(
                    title = "进 K 歌时的人声",
                    index = 0,
                    count = 3,
                    onClick = { dialog = KaraokeDialog.Enter },
                    icon = Icons.Filled.Mic,
                    value = enterLabel(prefs.enterPercent),
                )
                SwitchRow(
                    title = "外放时关掉导唱",
                    checked = prefs.speakerGuideOff,
                    onCheckedChange = { on -> KaraokePrefs.update { it.copy(speakerGuideOff = on) } },
                    index = 1,
                    count = 3,
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                )
                ListRow(
                    title = "打分难度",
                    index = 2,
                    count = 3,
                    onClick = { dialog = KaraokeDialog.Score },
                    icon = Icons.Filled.Star,
                    value = prefs.score.label,
                )
            }
        }
        item(key = "recHead", contentType = "sectionHeader") { SectionLabel("录音") }
        item(key = "rec", contentType = "rows") {
            ListRow(
                title = "保存位置",
                index = 0,
                count = 1,
                onClick = null,
                icon = Icons.Filled.Folder,
                value = "音乐/${TakeMixer.FOLDER}",
                showChevron = false,
            )
        }
    }

    when (dialog) {
        KaraokeDialog.DeleteEngine -> ConfirmDialog(
            title = "删除本机分离组件？",
            message = "删掉后「本机分离」用不了，已经分离好的伴奏照常能用。要用时再下载。",
            confirmLabel = "删除",
            danger = true,
            onConfirm = KaraokeSources::deleteEngine,
            onDismiss = { dialog = null },
        )
        KaraokeDialog.Model -> ChoiceSheet(
            title = "分离模型",
            options = SeparationModel.entries,
            selected = prefs.separationModel,
            label = { it.label },
            value = { "${megabytes(SeparationEngine.model(it).bytes)} MB" },
            onSelect = chooseModel,
            onDismiss = { dialog = null },
        )
        KaraokeDialog.Stems -> StemsSheet(
            onClearAll = { dialog = KaraokeDialog.ClearStems },
            onDismiss = { dialog = null },
        )
        KaraokeDialog.ClearStems -> ConfirmDialog(
            title = "清空分离好的伴奏？",
            message = "再唱这些歌时要重新分离或重新找伴奏版。",
            confirmLabel = "清空",
            danger = true,
            onConfirm = KaraokeSources::clearCache,
            onDismiss = { dialog = null },
        )
        KaraokeDialog.Enter -> ChoiceSheet(
            title = "进 K 歌时的人声",
            options = Preset.entries,
            selected = Preset.entries.firstOrNull { it.percent == prefs.enterPercent },
            label = { it.label },
            onSelect = { choice -> KaraokePrefs.update { it.copy(enterPercent = choice.percent) } },
            onDismiss = { dialog = null },
        )
        KaraokeDialog.Score -> ChoiceSheet(
            title = "打分难度",
            options = ScoreLevel.entries,
            selected = prefs.score,
            label = { it.label },
            onSelect = { choice -> KaraokePrefs.update { it.copy(score = choice) } },
            onDismiss = { dialog = null },
        )
        null -> Unit
    }
    pendingModel?.let { choice ->
        ConfirmDialog(
            title = "换成${choice.label}模型？",
            message = "要下载 ${megabytes(SeparationEngine.model(choice).bytes)} MB。下载好以后本机分离改用这个模型，" +
                "已经分离好的伴奏不受影响。",
            confirmLabel = "下载",
            onConfirm = {
                KaraokePrefs.update { it.copy(separationModel = choice) }
                KaraokeSources.installEngine()
            },
            onDismiss = { pendingModel = null },
        )
    }
}

private fun enterLabel(percent: Int): String =
    Preset.entries.firstOrNull { it.percent == percent }?.label ?: "人声 $percent%"

private fun megabytes(bytes: Long): Long = (bytes + 512 * 1024) / (1024 * 1024)

/** 本机分离组件：没装时点了下载（[downloadMb] 随选的模型变）；下载中这一行里画进度、右边能取消；装好了右边是删除。 */
@OptIn(UnstableApi::class)
@Composable
private fun EngineRow(engine: EngineState, downloadMb: Int, index: Int, count: Int, onDelete: () -> Unit) {
    when (engine) {
        is EngineState.Installed -> ListRow(
            title = "本机分离组件",
            index = index,
            count = count,
            onClick = null,
            icon = Icons.Filled.Download,
            value = formatBytes(engine.bytes),
            trailing = {
                IconButton(onClick = onDelete, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Delete, "删除组件") }
            },
        )
        is EngineState.Downloading -> ListRow(
            title = "本机分离组件",
            index = index,
            count = count,
            onClick = null,
            icon = Icons.Filled.Download,
            value = String.format(Locale.ROOT, "%d / %d MB", megabytes(engine.done), megabytes(engine.total)),
            below = {
                LinearProgressIndicator(
                    progress = { if (engine.total > 0) (engine.done.toFloat() / engine.total).coerceIn(0f, 1f) else 0f },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                )
            },
            trailing = {
                IconButton(onClick = KaraokeSources::cancelInstall, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Close, "取消下载") }
            },
        )
        is EngineState.Failed -> ListRow(
            title = "本机分离组件",
            index = index,
            count = count,
            onClick = KaraokeSources::installEngine,
            icon = Icons.Filled.Download,
            value = "下载失败",
            trailing = { Icon(Icons.Filled.Refresh, "重试", tint = MaterialTheme.colorScheme.primary) },
        )
        EngineState.NotInstalled -> ListRow(
            title = "本机分离组件",
            index = index,
            count = count,
            onClick = KaraokeSources::installEngine,
            icon = Icons.Filled.Download,
            value = "$downloadMb MB",
            trailing = { Icon(Icons.Filled.Download, "下载", tint = MaterialTheme.colorScheme.primary) },
        )
    }
}

/** 分离好的伴奏：按歌列出、逐首删，最下面清空。 */
@OptIn(UnstableApi::class)
@Composable
private fun StemsSheet(onClearAll: () -> Unit, onDismiss: () -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    val entries by produceState<List<StemCache.Entry>?>(null, tick) {
        value = withContext(Dispatchers.IO) { KaraokeSources.cachedEntries() }
    }
    val first = remember { FocusRequester() }
    AdaptiveSheet(onDismiss = onDismiss, title = "分离好的伴奏") {
        val list = entries
        when {
            list == null -> Unit
            list.isEmpty() -> Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                Text("还没有分离好的伴奏", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            else -> {
                LazyColumn(
                    Modifier.fillMaxWidth().heightIn(max = 520.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
                ) {
                    itemsIndexed(list, key = { _, entry -> entry.file.path }) { i, entry ->
                        ListRow(
                            title = entry.title.ifBlank { entry.file.nameWithoutExtension },
                            index = i,
                            count = list.size,
                            onClick = null,
                            summary = listOf(entry.artist, if (entry.kind == AccompanimentSource.Instrumental) "平台伴奏版" else "本机分离")
                                .filter { it.isNotBlank() }.joinToString(" · "),
                            value = formatBytes(entry.bytes),
                            singleLine = true,
                            trailing = {
                                IconButton(
                                    onClick = {
                                        KaraokeSources.deleteCached(entry)
                                        tick++
                                    },
                                    modifier = Modifier.tvFocusRing(CircleShape).then(if (i == 0) Modifier.focusRequester(first) else Modifier),
                                ) { Icon(Icons.Filled.Delete, "删除") }
                            },
                        )
                    }
                }
                Column(
                    Modifier.fillMaxWidth().padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedButton(onClick = onClearAll, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) { Text("全部清空") }
                }
                TvDefaultFocus(first)
            }
        }
    }
}

/** 单选面板：选了就关；[value] 给了时每行右边显示它（如下载大小）。 */
@Composable
private fun <T> ChoiceSheet(
    title: String,
    options: List<T>,
    selected: T?,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    value: ((T) -> String)? = null,
) {
    val focus = remember { FocusRequester() }
    AdaptiveSheet(onDismiss = onDismiss, title = title) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            options.forEachIndexed { i, option ->
                val on = option == selected
                ListRow(
                    title = label(option),
                    index = i,
                    count = options.size,
                    onClick = {
                        onSelect(option)
                        onDismiss()
                    },
                    // 行内 RadioButton 不带语义，单选状态由整行提供
                    modifier = Modifier
                        .semantics {
                            role = Role.RadioButton
                            this.selected = on
                        }
                        .then(if (on || (selected == null && i == 0)) Modifier.focusRequester(focus) else Modifier),
                    selected = on,
                    value = value?.invoke(option).orEmpty(),
                    showChevron = false,
                    leading = { RadioButton(selected = on, onClick = null) },
                )
            }
        }
    }
    TvDefaultFocus(focus)
}

/** 设置列表里「K 歌」下面的一行：分离组件的状态 · 打分难度。 */
@OptIn(UnstableApi::class)
@Composable
internal fun rememberKaraokeSettingsSummary(): String {
    val engine by KaraokeSources.engine.collectAsState()
    val prefs by KaraokePrefs.state.collectAsState()
    val component = when (val state = engine) {
        is EngineState.Installed -> "分离组件已装"
        is EngineState.Downloading -> "分离组件下载中 ${state.percent}%"
        is EngineState.Failed -> "分离组件下载失败"
        EngineState.NotInstalled -> "分离组件未装"
    }
    return "$component · " + if (prefs.score == ScoreLevel.Off) "不打分" else "打分${prefs.score.label}"
}
