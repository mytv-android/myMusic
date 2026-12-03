package com.mytv.mymusic.ui.playlists

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mytv.mymusic.ui.ErrorBlock
import com.mytv.mymusic.ui.InfoNote
import com.mytv.mymusic.ui.ListenSourceUi
import com.mytv.mymusic.ui.MusicActions
import com.mytv.mymusic.ui.MusicChip
import com.mytv.mymusic.ui.MusicUiState
import com.mytv.mymusic.ui.PlaylistsUiState
import com.mytv.mymusic.ui.charts.TvDefaultFocus
import com.mytv.mymusic.ui.components.AdaptiveSheet
import com.mytv.mymusic.ui.components.LocalSheetClose
import com.mytv.mymusic.ui.components.ProviderIcon
import com.mytv.mymusic.ui.components.tvFocusRing
import com.mytv.mymusic.ui.player.rememberSystemAnimationsOff
import com.mytv.mymusic.ui.theme.LocalAppearance

/** 可参与聚合的平台；QQ 的独立电台入口仍然保留。 */
private val aggregateProviders = setOf("netease", "soda", "qq", "migu")

private fun aggregateWeightLabel(weight: Int): String = when (weight) {
    2 -> "较多"
    3 -> "更多"
    else -> "普通"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AggregateListenCard(
    state: MusicUiState,
    playlists: PlaylistsUiState,
    actions: MusicActions,
    modifier: Modifier = Modifier,
) {
    val listen = playlists.aggregateListen
    val sources = playlists.listenSources.filter { it.providerId in aggregateProviders }.map { source ->
        source.copy(modes = source.modes.filter { mode ->
            when (source.providerId) {
                // 网易云：心动 + 私人漫游三种口味 + 场景电台（fm:SCENE_RCMD:*）。
                "netease" -> mode.id == "heartbeat" || mode.id.startsWith("fm:")
                // 汽水：推荐偏好和全部场景音乐都可作为来源。
                else -> true
            }
        })
    }
    val selection = listen.selectedModes.filterKeys { it in aggregateProviders }
    // 首轮目录就绪前不能把空的临时状态写回，避免覆盖 VM 尚在恢复的来源配置。
    val catalogLoading = !listen.settingsReady || sources.any { it.loading }
    val configurationReady = listen.settingsReady && sources.isNotEmpty()
    val busy = listen.starting || listen.appending
    val reduceMotion = LocalAppearance.current.reduceMotion || rememberSystemAnimationsOff()
    var configure by rememberSaveable { mutableStateOf(false) }
    val summary = selection.entries.joinToString(" · ") { (id, modeId) ->
        val source = sources.find { it.providerId == id }
        val name = source?.providerName ?: state.providers.find { it.id == id }?.name ?: id
        // 配置保存的是精确 mode.id；同组模式不能互相冒充，也不在 UI 补默认值。
        val mode = source?.modes?.find { it.id == modeId }
        val weight = listen.weights[id] ?: 1
        val suffix = if (weight > 1) "（${aggregateWeightLabel(weight)}）" else ""
        "$name · ${mode?.name ?: "所选模式待确认"}$suffix"
    }.ifBlank {
        if (catalogLoading) "正在读取推荐来源…" else "还没有启用推荐来源，选择一个或多个平台开始。"
    }
    val status = when {
        listen.starting -> "正在获取推荐…"
        listen.appending -> "正在衔接新推荐…"
        listen.active -> "聚合漫游中"
        else -> "多平台推荐，交错接着听"
    }
    val canStart = selection.isNotEmpty() && !busy && configurationReady
    val blocked = !listen.active && selection.isNotEmpty() && busy
    val actionLabel = when {
        listen.active -> "查看播放"
        selection.isEmpty() -> "选择推荐来源"
        listen.starting -> "正在准备…"
        !configurationReady && catalogLoading -> "正在读取来源…"
        !configurationReady -> "检查推荐来源"
        else -> "开始漫游"
    }
    Surface(
        modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(Icons.Filled.Headphones, null, Modifier.size(32.dp))
                Column(Modifier.weight(1f)) {
                    Text("聚合漫游", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.ExtraBold)
                    Text(status, style = MaterialTheme.typography.bodyMedium)
                }
                if (busy && !reduceMotion) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimaryContainer)
                } else if (listen.active) {
                    Icon(Icons.Filled.GraphicEq, null, Modifier.size(24.dp))
                }
            }
            // 只淡入淡出非交互摘要，遥控器焦点不会跟着 AnimatedContent 被重建。
            if (reduceMotion) {
                Text(summary, style = MaterialTheme.typography.bodyMedium)
            } else {
                val fade = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
                AnimatedContent(
                    targetState = summary,
                    transitionSpec = { (fadeIn(fade) togetherWith fadeOut(fade)).using(null) },
                    label = "aggregateListenSources",
                ) { shown -> Text(shown, style = MaterialTheme.typography.bodyMedium) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(
                    onClick = {
                        when {
                            listen.active -> actions.openPlayer()
                            blocked -> Unit
                            selection.isEmpty() || !configurationReady -> configure = true
                            canStart -> actions.startAggregateListen()
                        }
                    },
                    // 忙时忽略点击但保留焦点，电视不会因按钮突然 disabled 而丢失焦点。
                    modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)).semantics {
                        stateDescription = status
                        if (blocked) disabled()
                    },
                ) {
                    Icon(Icons.Filled.PlayArrow, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(actionLabel)
                }
                FilledTonalButton(
                    onClick = { configure = true },
                    modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                ) {
                    Icon(Icons.Filled.Tune, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("配置来源")
                }
                if (listen.active) {
                    // 保持当前来源，只重新取一批替换未播部分。
                    FilledTonalButton(
                        onClick = { if (!busy) actions.refreshAggregateListen() },
                        modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)).semantics {
                            if (busy) disabled()
                        },
                    ) {
                        Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("换一批")
                    }
                }
            }
            if (listen.message.isNotBlank()) {
                Text(listen.message, style = MaterialTheme.typography.bodyMedium)
            }
            if (listen.sourceErrors.isNotEmpty()) {
                InfoNote(
                    listen.sourceErrors.entries.joinToString("\n") { (id, error) ->
                        val name = sources.find { it.providerId == id }?.providerName ?: state.providers.find { it.id == id }?.name ?: id
                        "$name：$error"
                    },
                    tone = "amber",
                )
            }
            if (listen.sourceErrors.isNotEmpty() || listen.retryable) {
                TextButton(
                    onClick = { if (canStart) actions.retryAggregateListen() },
                    modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)).semantics {
                        if (!canStart) disabled()
                    },
                ) { Text(if (busy) "正在获取推荐…" else "重试推荐") }
            }
        }
    }
    if (configure) {
        AggregateListenSheet(state, playlists, sources, configurationReady, actions, onDismiss = { configure = false })
    }
}

@Composable
private fun AggregateListenSheet(
    state: MusicUiState,
    playlists: PlaylistsUiState,
    sources: List<ListenSourceUi>,
    configurationReady: Boolean,
    actions: MusicActions,
    onDismiss: () -> Unit,
) {
    AdaptiveSheet(onDismiss = onDismiss, title = "聚合漫游来源", subtitle = "每个平台选一个模式，选好立即保存") {
        val close = LocalSheetClose.current
        val firstFocus = remember { FocusRequester() }
        // 在面板窗口内请求焦点；关闭 / 选模式不会重建这一行或抢回焦点。
        TvDefaultFocus(firstFocus)
        Column(
            Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FilledTonalButton(
                onClick = close,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).focusRequester(firstFocus).tvFocusRing(RoundedCornerShape(24.dp)),
            ) { Text("完成") }
            InfoNote("个性化推荐需要该平台的有效账号。启用来源不代表已经登录，请先在「设置 → 平台账号」完成登录；暂不可用的来源会跳过，其他来源仍可继续。")
            if (playlists.aggregateListen.active) {
                InfoNote("修改来源不打断当前歌曲，只更新后续未播放的推荐；新来源暂时无歌时保留当前队列。")
            }
            if (!configurationReady) {
                Text(
                    if (playlists.listenSourcesLoading || sources.any { it.loading }) "正在读取来源目录，完成后可修改配置。"
                    else "尚未取得可用模式，请重试目录后再修改来源。",
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else if (playlists.aggregateListen.selectedModes.keys.none { it in aggregateProviders }) {
                Text("所有来源已关闭，不会自动恢复默认选择。", style = MaterialTheme.typography.bodyMedium)
            }
            if (sources.isEmpty()) {
                Text(
                    if (playlists.listenSourcesLoading) "正在读取各平台听歌模式…" else "暂时没有可配置的推荐来源。",
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(
                    onClick = actions::refreshListeningModes,
                    modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                ) { Text("重新读取模式") }
            }
            sources.forEach { source ->
                AggregateSourceOptions(state, playlists, source, configurationReady, actions)
            }
            Text(
                "QQ 电台也可以作为聚合来源；原有 QQ 独立入口继续保留。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AggregateSourceOptions(
    state: MusicUiState,
    playlists: PlaylistsUiState,
    source: ListenSourceUi,
    configurationReady: Boolean,
    actions: MusicActions,
) {
    val selection = playlists.aggregateListen.selectedModes
    val selectedId = selection[source.providerId]
    val selected = source.modes.find { it.id == selectedId }
    val groupedModes = source.modes.groupBy { it.group }
    val selectedGroup = selected?.group
    // 场景模式很多，默认只展开已选模式所在组；之后由用户自己开合。
    var expandedGroups by rememberSaveable(source.providerId) {
        mutableStateOf(setOfNotNull(selectedGroup ?: groupedModes.keys.firstOrNull()))
    }
    LaunchedEffect(selectedGroup) {
        if (selectedGroup != null && selectedGroup !in expandedGroups) {
            expandedGroups = expandedGroups + selectedGroup
        }
    }
    val accountHint = when {
        source.providerId in state.loginExpiredProviders -> "登录已过期，请到设置重新登录"
        state.cookies[source.providerId].isNullOrBlank() -> "尚未配置账号，需有效账号提供推荐"
        else -> "已保存登录信息，有效性以平台返回为准"
    }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ProviderIcon(id = source.providerId, name = source.providerName)
                Column(Modifier.weight(1f)) {
                    Text(source.providerName, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            selectedId == null -> "未启用"
                            selected != null -> "已启用 · ${selected.name}"
                            else -> "已启用"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Text(accountHint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // “关闭”和具体模式构成同一单选组：不替用户挑默认模式，也允许全关。
            if (configurationReady) {
                Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    MusicChip("关闭", selectedId == null, description = "关闭${source.providerName}聚合推荐") {
                        actions.setAggregateListenSelection(selection - source.providerId)
                    }
                    groupedModes.forEach { (group, modes) ->
                        val expanded = group in expandedGroups
                        TextButton(
                            onClick = {
                                expandedGroups = if (expanded) expandedGroups - group else expandedGroups + group
                            },
                            modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                        ) {
                            Text(
                                "${group.ifBlank { "其他" }}（${modes.size}）${if (expanded) " ▾" else " ▸"}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (expanded) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                modes.forEach { mode ->
                                    MusicChip(mode.name, selectedId == mode.id, description = "${source.providerName} · ${group.ifBlank { "其他" }} · ${mode.name}") {
                                        actions.setAggregateListenSelection(selection + (source.providerId to mode.id))
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (selected?.subtitle?.isNotBlank() == true) {
                Text(selected.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (selectedId != null) {
                val weight = playlists.aggregateListen.weights[source.providerId] ?: 1
                Text("推荐频率", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(1, 2, 3).forEach { value ->
                        MusicChip(
                            aggregateWeightLabel(value),
                            weight == value,
                            description = "${source.providerName} 推荐频率${aggregateWeightLabel(value)}",
                        ) { actions.setAggregateListenWeight(source.providerId, value) }
                    }
                }
            }
            if (source.loading) {
                Text("正在读取模式…", style = MaterialTheme.typography.bodyMedium)
            }
            if (source.error.isNotBlank()) {
                ErrorBlock("模式目录读取失败：${source.error}") { actions.retryListenSource(source.providerId) }
            } else if (!source.loading && source.modes.isEmpty()) {
                Text("这个平台暂时没有可用模式。", style = MaterialTheme.typography.bodyMedium)
                TextButton(
                    onClick = { actions.retryListenSource(source.providerId) },
                    modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                ) { Text("重新读取${source.providerName}模式") }
            }
            if (selectedId != null && selected == null && source.modes.isNotEmpty()) {
                Text("原选模式未出现在当前目录，请重新选择或关闭此来源。", style = MaterialTheme.typography.bodySmall)
            }
            playlists.aggregateListen.sourceErrors[source.providerId]?.takeIf { it.isNotBlank() }?.let { error ->
                Text("推荐暂不可用：$error", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
