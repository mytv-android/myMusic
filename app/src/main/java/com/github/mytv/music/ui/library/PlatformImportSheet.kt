package com.github.mytv.music.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.AppLoading
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.CollectionSearchField
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.ProviderIcon
import com.github.mytv.music.ui.components.SheetDismissGuard
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.TvFocusFill
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.segmentShape
import com.github.mytv.music.ui.components.tvFocusRing
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.music.data.Playlist
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.PlatformImportUi
import com.github.mytv.music.ui.adaptive.DialogAvoidsFold

/**
 * 登录成功后「把这些歌单导入成绑定歌单」（设计稿 docs/platform-import.html）。
 *
 * 外壳挂在 [com.github.mytv.music.ui.AppNavigation]，从哪一页登录都盖在上面。导入的每一条都走
 * [MusicActions] 的绑定流程，所以之后平台增删歌会跟着更新，和从链接导入一致。
 *
 * 歌单超过 [IMPORT_LIST_SEARCH_THRESHOLD] 个时才给搜索框：有人一个账号存了上百个歌单，
 * 逐个翻不现实；「全选 / 全不选」只作用于当前筛出来的这些，被筛掉的勾选不动。
 *
 * 全都绑定过时没有可勾的：「全选」的位置写「已全部导入」，底部按钮变成「完成」。
 */
@Composable
fun PlatformImportSheet(state: PlatformImportUi, actions: MusicActions) {
    if (!state.open) return
    val tv = LocalAppWindow.current.isTv
    val tagline = if (state.providerName.isBlank()) "" else "已登录${state.providerName}"
    var confirmLeave by remember { mutableStateOf(false) }
    // 导入中下滑、点外面、按返回都先问一句：已经写进去的照留，剩下的取消
    val guard = remember(state.applying) {
        if (state.applying == null) null else SheetDismissGuard(
            blocked = { true },
            onBlocked = { confirmLeave = true },
        )
    }
    AdaptiveSheet(
        onDismiss = { actions.dismissPlatformImport() },
        title = "导入你的歌单",
        subtitle = if (tagline.isBlank()) "选中的会变成跟随平台更新的歌单" else "$tagline · 选中的会变成跟随平台更新的歌单",
        dismissGuard = guard,
    ) {
        when {
            state.loading -> Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) { AppLoading(text = "正在读取歌单…") }
            state.error.isNotBlank() -> Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                Spacer(Modifier.size(8.dp))
                TextButton(
                    onClick = { actions.openPlatformImport(state.provider) },
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                ) { Text("重试") }
            }
            state.playlists.isEmpty() -> Column(
                Modifier.fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "这个账号没有可导入的歌单。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> PlatformImportBody(state, actions, tv)
        }
    }
    if (confirmLeave) {
        AppAlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { DialogAvoidsFold(); Text("导入还在进行") },
            text = {
                Text(
                    "离开后已经导入的歌单会保留，剩下的会取消。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        actions.dismissPlatformImport()
                    },
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) { Text("离开") }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("继续导入") } },
        )
    }
}

@Composable
private fun ColumnScope.PlatformImportBody(state: PlatformImportUi, actions: MusicActions, tv: Boolean) {
    val selectable = remember(state.playlists, state.boundIds) {
        state.playlists.filter { it.id !in state.boundIds }
    }
    var selected by remember(state.playlists, state.boundIds) {
        mutableStateOf(selectable.map { it.id }.toSet())
    }
    // 账号下歌单多的时候（有人存了上百个）按名字筛一下；「全选」只作用于当前筛出来的这些
    var filter by remember(state.playlists) { mutableStateOf("") }
    val shown = remember(state.playlists, filter) {
        if (filter.isBlank()) state.playlists
        else state.playlists.filter { it.name.contains(filter.trim(), ignoreCase = true) }
    }
    val shownSelectable = remember(shown, state.boundIds) { shown.filter { it.id !in state.boundIds } }
    val allShownSelected = shownSelectable.isNotEmpty() && shownSelectable.all { it.id in selected }
    val chosen = state.playlists.filter { it.id in selected }
    val applying = state.applying
    val allBound = selectable.isEmpty()
    // 打开时焦点落在第一个能勾的，全都绑过就落在第一行。只放这一次：跟着筛选结果走会把焦点从搜索框抢走
    val defaultFocusId = remember(state.playlists, state.boundIds) {
        (selectable.firstOrNull() ?: state.playlists.first()).id
    }
    val defaultFocus = remember { FocusRequester() }
    if (tv) {
        LaunchedEffect(Unit) { defaultFocus.requestFocusWithRetry(timeoutMs = 1_000L) }
    }
    val hasSearch = state.playlists.size > IMPORT_LIST_SEARCH_THRESHOLD
    Column(
        Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(
                Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    Icons.Filled.Info,
                    null,
                    Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                    "勾上的会变成跟随平台更新的歌单：平台那边增删歌，这里会自动跟上。已经绑过的会跳过。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.size(12.dp))
        if (hasSearch) {
            CollectionSearchField(
                query = filter,
                onQueryChange = { filter = it },
                placeholder = "搜索歌单名",
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.size(8.dp))
        }
        ImportSelectionHeader(
            summary = when {
                filter.isBlank() -> "${state.providerName.ifBlank { "平台" }} · ${state.playlists.size} 个歌单"
                shown.isEmpty() -> "没有名字带「${filter.trim()}」的歌单"
                else -> "${state.providerName.ifBlank { "平台" }} · 筛出 ${shown.size} / ${state.playlists.size} 个歌单"
            },
            actionLabel = when {
                shown.isNotEmpty() && shownSelectable.isEmpty() -> "已全部导入"
                allShownSelected -> "全不选"
                else -> "全选"
            },
            onAction = {
                val ids = shownSelectable.map { it.id }.toSet()
                selected = if (allShownSelected) selected - ids else selected + ids
            },
            enabled = applying == null && shownSelectable.isNotEmpty(),
            tv = tv,
        )
        if (shown.isEmpty()) {
            Text(
                "换个名字试试，或者清空搜索框看全部 ${state.playlists.size} 个歌单。",
                Modifier.padding(horizontal = 8.dp, vertical = 12.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            shown.forEachIndexed { index, playlist ->
                val bound = playlist.id in state.boundIds
                val checked = playlist.id in selected
                PlatformImportRow(
                    playlist = playlist,
                    checked = checked,
                    bound = bound,
                    dimmed = applying != null,
                    merges = playlist.id in state.mergeableNames,
                    provider = state.provider,
                    index = index,
                    count = shown.size,
                    enabled = applying == null && !bound,
                    tv = tv,
                    modifier = if (playlist.id == defaultFocusId) Modifier.focusRequester(defaultFocus) else Modifier,
                    onToggle = {
                        selected = if (checked) selected - playlist.id else selected + playlist.id
                    },
                )
            }
        }
        Spacer(Modifier.size(8.dp))
    }
    Button(
        onClick = {
            if (allBound) actions.dismissPlatformImport() else actions.applyPlatformImport(chosen.map { it.id })
        },
        enabled = allBound || (applying == null && chosen.isNotEmpty()),
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 12.dp)
            .heightIn(min = 52.dp)
            .tvFocusRing(RoundedCornerShape(26.dp)),
    ) {
        Text(
            when {
                applying != null -> "正在导入 ${applying.first + 1}/${applying.second}…"
                allBound -> "完成"
                chosen.isEmpty() -> "没有勾选歌单"
                else -> "导入 ${chosen.size} 个歌单 · ${chosen.sumOf { it.trackCount }} 首"
            },
            style = MaterialTheme.typography.titleSmall,
        )
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        TextButton(
            onClick = { actions.dismissPlatformImport() },
            modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
        ) { Text("以后再说") }
        TextButton(
            onClick = { actions.dismissPlatformImport(forever = true) },
            modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
        ) { Text("这个平台不再询问") }
    }
}

/** 一行歌单：勾选框 + 名字 + 首数；已绑定的是灰色的勾并标「已绑定」。整行点一下切换勾选。 */
@Composable
private fun PlatformImportRow(
    playlist: Playlist,
    checked: Boolean,
    bound: Boolean,
    /** 导入中整行压暗、不可点。 */
    dimmed: Boolean,
    merges: Boolean,
    provider: String,
    index: Int,
    count: Int,
    enabled: Boolean,
    tv: Boolean,
    modifier: Modifier = Modifier,
    onToggle: () -> Unit,
) {
    TvFocusFill { fill ->
        val shape = segmentShape(index, count, selected = fill.focused)
        val on = checked || bound
        Row(
            modifier
                .fillMaxWidth()
                // 已绑定的只是勾不了，字要照常读得清；整屏压暗只在导入中
                .then(if (dimmed) Modifier.alpha(0.5f) else Modifier)
                .tvFocusRing(shape, scale = 1.02f)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .then(fill.paint)
                .then(
                    when {
                        enabled -> Modifier.clickable(onClick = onToggle)
                        // 电视靠焦点滚动列表：勾不了的行也要能停，不然整片被跳过，下面的歌单也滚不出来
                        tv -> Modifier.focusable()
                        else -> Modifier
                    },
                )
                .semantics {
                    if (!enabled) disabled()
                    role = Role.Checkbox
                    toggleableState = ToggleableState(on)
                }
                .padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Checkbox(checked = on, onCheckedChange = null, enabled = enabled && !dimmed)
            }
            Column(Modifier.weight(1f).padding(top = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        playlist.name,
                        Modifier.weight(1f, fill = false),
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "${playlist.trackCount} 首",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (bound) {
                        Spacer(Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    Icons.Filled.Check,
                                    null,
                                    Modifier.size(14.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    "已绑定",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }
                Text(
                    when {
                        bound -> "已经在这里了，不会重复导入"
                        merges -> "会合并进同名歌单"
                        else -> "导入后跟随平台更新"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    Modifier
                        .padding(top = 6.dp)
                        .clearAndSetSemantics { contentDescription = platformLabel(provider) },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ProviderIcon(id = provider, name = platformLabel(provider), size = 22.dp, corner = 7.dp)
                    Text(
                        shortPlatform(provider),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

/**
 * 歌单多到多少个才值得给搜索框：少于这个数一屏就看完了，多一个输入框只是挡路。
 * 从文件导入的面板用同一条线（见 TransferSheets）。
 */
internal const val IMPORT_LIST_SEARCH_THRESHOLD = 8
