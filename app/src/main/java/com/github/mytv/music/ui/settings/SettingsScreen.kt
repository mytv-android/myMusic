package com.github.mytv.music.ui.settings

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.music.aggregate.MatchStrictness
import com.github.mytv.music.aggregate.PlaybackMode
import com.github.mytv.music.data.INTERFACE_SCALE_DEFAULT
import com.github.mytv.music.data.LyricAutoSwitch
import com.github.mytv.music.data.sync.SyncUiState
import com.github.mytv.music.data.update.UpdateUiState
import com.github.mytv.music.playback.EqPresets
import com.github.mytv.music.playback.EqualizerUiState
import com.github.mytv.music.playback.PlaybackSpeed
import com.github.mytv.music.playback.PlayerVolumeState
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.adaptive.FoldRow
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.LocalOverlayPadding
import com.github.mytv.music.ui.components.PageScaffold
import com.github.mytv.music.ui.components.SegmentedGroup
import com.github.mytv.music.ui.components.backGestureProgress
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.formatBytes
import com.github.mytv.music.ui.player.label
import com.github.mytv.music.ui.player.stage.ClassicVisualizer
import com.github.mytv.music.ui.player.stage.modeOf
import com.github.mytv.music.ui.providerName
import com.github.mytv.music.ui.relativeTime
import com.github.mytv.music.ui.theme.FontScale
import com.github.mytv.music.ui.theme.LayoutMode
import kotlin.coroutines.cancellation.CancellationException

/** 设置列表每项下方显示的当前值，以及“关于”上的新版本标记。 */
@Immutable
internal data class SettingsOverview(
    val values: Map<SettingsSection, String>,
    val updateAvailable: Boolean,
)

internal fun settingsOverview(
    state: MusicUiState,
    sync: SyncUiState,
    update: UpdateUiState,
    equalizer: EqualizerUiState,
    cacheBytes: Long,
    downloadsBytes: Long,
    localMusic: String = "",
    rtl: Boolean = false,
    karaoke: String = "",
): SettingsOverview {
    val appearance = state.appearance
    val eqLabel = EqPresets.byId(equalizer.presetId)?.label ?: "自定义"
    val logged = state.providers.filter {
        !it.id.startsWith(com.github.mytv.music.data.subsonic.SUBSONIC_PROVIDER_PREFIX) && !state.cookies[it.id].isNullOrBlank()
    }
    val servers = com.github.mytv.music.data.subsonic.SubsonicAccount.fromCookies(state.cookies).size
    val account = sync.account
    val info = update.info
    val updateAvailable = info != null
    val version = "版本 ${update.currentVersionName.ifBlank { "1.0" }}（构建 ${update.currentVersionCode}）"
    return SettingsOverview(
        values = mapOf(
            SettingsSection.Appearance to buildString {
                append("${appearance.colorSource.label} · ${appearance.browseStyle.label} · ${themeLabel(appearance.theme)}")
                if (appearance.layout != LayoutMode.Auto) append(" · ${appearance.layout.label}")
                if (appearance.interfaceScale != INTERFACE_SCALE_DEFAULT) append(" · 页面 ${appearance.interfaceScale}%")
                if (appearance.fontScale != FontScale.Standard) append(" · ${appearance.fontScale.label}字号")
            },
            SettingsSection.Lyrics to buildString {
                append("封面${state.coverShape.label} · 背景${state.lyricsBackground.label}")
                lyricStageSummary(state)?.let { append(" · 动画$it") }
            },
            SettingsSection.Playback to buildString {
                append(playbackModeSummary(state.aggregation.playbackMode))
                if (state.aggregation.matchStrictness == MatchStrictness.Strict) append(" · 严格匹配")
                if (state.playerVolume != PlayerVolumeState.FULL) append(" · 音量 ${state.playerVolume}%")
                if (state.playbackSpeed != PlaybackSpeed.DEFAULT) append(" · 倍速 ${PlaybackSpeed.label(state.playbackSpeed)}")
            },
            SettingsSection.Report to if (state.playReportEnabled) "已开启" else "已关闭",
            SettingsSection.Equalizer to "$eqLabel · ${if (equalizer.enabled) "已开启" else "已关闭"}",
            SettingsSection.Karaoke to karaoke,
            SettingsSection.Sources to sourceSummary(state),
            SettingsSection.Search to "默认${providerName(state.providers, state.providerId)}",
            SettingsSection.Swipe to swipeSummary(state.swipe, rtl),
            SettingsSection.Accounts to when {
                logged.isEmpty() && servers == 0 -> "未登录任何平台"
                logged.size <= 2 -> (listOf("已登录 ${logged.joinToString("、") { it.name }}").takeIf { logged.isNotEmpty() }.orEmpty() +
                    listOf("$servers 台服务器").takeIf { servers > 0 }.orEmpty()).joinToString(" · ")
                else -> listOf("已登录 ${logged.size} 个平台", "$servers 台服务器".takeIf { servers > 0 })
                    .filterNotNull().joinToString(" · ")
            },
            SettingsSection.Sync to if (account != null) {
                "${sync.providerLabel} · ${relativeTime(account.lastSyncedAt).ifBlank { "尚未同步" }}"
            } else {
                "未连接 · 本机优先"
            },
            SettingsSection.LocalMusic to localMusic,
            SettingsSection.InputPanel to "扫码输入",
            SettingsSection.Storage to "缓存 ${formatBytes(cacheBytes)} · 下载 ${formatBytes(downloadsBytes)}",
            SettingsSection.About to if (updateAvailable) "$version · 发现新版本 ${info?.versionName.orEmpty()}（构建 ${info?.versionCode ?: 0}）" else version,
        ),
        updateAvailable = updateAvailable,
    )
}

internal fun themeLabel(theme: String): String = when (theme) {
    "light" -> "浅色"
    "dark" -> "深色"
    else -> "跟随系统"
}

private fun playbackModeSummary(mode: PlaybackMode): String = when (mode) {
    PlaybackMode.Auto -> "按音质"
    PlaybackMode.Priority -> "按顺序"
    PlaybackMode.Pinned -> "首选平台"
}

/** 音乐源的当前值：启用几个、第一个是谁。顺序就是用户排的顺序。 */
private fun sourceSummary(state: MusicUiState): String {
    val searchable = state.providers.filter { it.search }
    val enabled = state.aggregation.enabledOrDefault(searchable.map { it.id })
    val first = enabled.firstOrNull()?.let { id -> providerName(state.providers, id) }
    return when {
        enabled.isEmpty() -> "全部关闭"
        first.isNullOrBlank() -> "${enabled.size} 个平台"
        else -> "${enabled.size} 个平台 · 先$first"
    }
}

/** 手机（和 <840dp 平板）的设置首页：三组分段列表，每项下方是当前值，点进各自的子页。 */
@Composable
internal fun SettingsHomeScreen(
    overview: SettingsOverview,
    onOpen: (SettingsSection) -> Unit,
    onBack: (() -> Unit)?,
) {
    val gutter = LocalAppWindow.current.gutter
    PageScaffold(title = "设置", subtitle = "设置即改即存，不需要保存按钮", onBack = onBack) { padding ->
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = gutter,
                end = gutter,
                top = padding.calculateTopPadding() + 8.dp,
                bottom = padding.calculateBottomPadding(),
            ),
        ) {
            item(key = "groups", contentType = "settingsGroups") { SettingsGroups(overview, selected = null, twoPane = false, onOpen = onOpen) }
            item(key = "note", contentType = "note") {
                SettingsNote("开启同步后，平台 Cookie 和音乐服务器凭据会写入私密同步文件；同步令牌、WebDAV 密码与服务器证书指纹只保存在本机，不会进入日志或同步文件。", Modifier.padding(top = 8.dp))
            }
        }
    }
}

/**
 * ≥840dp 平板和电视：左边设置列表、右边当前分区，不跳页。
 * 电视上焦点在左栏移动时右栏跟着换；在右栏按返回键先回到左栏。
 */
@Composable
internal fun SettingsTwoPane(
    overview: SettingsOverview,
    initial: SettingsSection,
    detail: @Composable (section: SettingsSection, open: (SettingsSection) -> Unit) -> Unit,
) {
    val window = LocalAppWindow.current
    val tv = window.isTv
    var selected by rememberSaveable(initial) { mutableStateOf(initial) }
    val listed = selected.parent ?: selected
    val requesters = remember { SettingsSection.groups.flatten().associateWith { FocusRequester() } }
    val backFocus = remember { FocusRequester() }
    val detailFocus = remember { FocusRequester() }
    var detailFocused by remember { mutableStateOf(false) }
    // 右栏里点了去别的分区的入口（「搜索与浏览」里的「音乐源」之类），焦点要跟到那个分区里去
    var openedFromDetail by remember { mutableStateOf(false) }
    val bottom = LocalOverlayPadding.current.calculateBottomPadding()

    fun focusList(section: SettingsSection) {
        if (tv) runCatching { requesters.getValue(section).requestFocus() }
    }

    // 电视：进来时焦点落在选中项上（直接打开设置时就是第一项“外观”）
    if (tv) {
        LaunchedEffect(Unit) {
            withFrameNanos { }
            focusList(listed)
        }
    }
    // 打开“开源许可 / 隐私说明”后原来获得焦点的行已经不在了，把焦点交给右栏的返回键
    LaunchedEffect(selected) {
        if (tv && selected.parent != null) {
            withFrameNanos { }
            runCatching { backFocus.requestFocus() }
        } else if (tv && openedFromDetail) {
            // 点的那一行随旧分区一起没了：落到新分区的第一项，没有可聚焦的内容就落到左栏对应的一项
            detailFocus.requestFocusWithRetry(maxFrames = 20)
            if (!detailFocused) focusList(listed)
        }
        openedFromDetail = false
    }
    // 预测性返回：在“开源许可 / 隐私说明”这类子分区上，手势过程中右栏内容跟手右移淡出，松手才退回上一级
    var backProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = selected.parent != null) { events ->
        try {
            events.collect { event -> backProgress = backGestureProgress(event.progress) }
            selected.parent?.let { parent ->
                selected = parent
                focusList(parent)
            }
        } catch (_: CancellationException) {
        } finally {
            backProgress = 0f
        }
    }
    // 电视：焦点在右栏时返回先回到左栏列表，没有手势，按键返回直接完成
    PredictiveBackHandler(enabled = tv && detailFocused && selected.parent == null) { events ->
        try {
            events.collect { }
            focusList(listed)
        } catch (_: CancellationException) {
        }
    }

    // 书本姿态、双竖：设置列表收到折痕为止，分区内容在折痕另一侧；双横：列表在上屏、内容在下屏
    FoldRow(
        // 电视窗口也可能窄于双栏舒适宽度（640dp 里强开电视布局）：固定 320dp 只给右栏留 176dp，预览卡的字被挤成一列
        startWidth = if (tv) 320.dp.coerceAtMost((window.widthDp * 0.4f).dp) else 380.dp,
        modifier = Modifier.fillMaxSize().then(if (tv) Modifier else Modifier.statusBarsPadding()),
        start = {
            Column(
                Modifier
                    .fillMaxHeight()
                    // 从右栏按左键回来时回到刚才的选中项，而不是同一高度的别的项（电视上那会切走右栏）
                    .focusRestorer()
                    .verticalScroll(rememberScrollState())
                    .padding(
                        start = if (tv) 28.dp else 24.dp,
                        end = 16.dp,
                        top = if (tv) 36.dp else 24.dp,
                        bottom = bottom + 24.dp,
                    ),
            ) {
                Text(
                    "设置",
                    Modifier.padding(start = 4.dp, bottom = 16.dp),
                    style = if (tv) MaterialTheme.typography.headlineLarge else MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Black,
                )
                SettingsGroups(
                    overview = overview,
                    selected = listed,
                    twoPane = true,
                    onOpen = { selected = it },
                    itemModifier = { section ->
                        Modifier
                            .focusRequester(requesters.getValue(section))
                            .onFocusChanged { if (tv && it.isFocused && listed != section) selected = section }
                    },
                )
            }
        },
        end = {
            Column(
                Modifier
                    .fillMaxHeight()
                    .then(
                        if (tv) {
                            Modifier.padding(start = 8.dp, end = 48.dp, top = 36.dp)
                        } else {
                            Modifier
                                .clip(RoundedCornerShape(topStart = 28.dp, bottomStart = 28.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                .padding(start = 32.dp, end = 32.dp, top = 24.dp)
                        },
                    )
                    .onFocusChanged { detailFocused = it.hasFocus }
                    // 右侧内容跟着手势右移淡出，面板底色不动；进度只重绘图层，不触发重组
                    .graphicsLayer {
                        alpha = 1f - backProgress
                        translationX = size.width * 0.2f * backProgress
                    },
            ) {
                DetailHeader(
                    section = selected,
                    onBack = selected.parent?.let { parent -> { selected = parent; focusList(parent) } },
                    backFocus = backFocus,
                )
                Box(Modifier.weight(1f).fillMaxWidth().focusRequester(detailFocus).focusGroup()) {
                    key(selected) {
                        detail(selected) {
                            openedFromDetail = true
                            selected = it
                        }
                    }
                }
            }
        },
    )
}

@Composable
private fun DetailHeader(section: SettingsSection, onBack: (() -> Unit)?, backFocus: FocusRequester) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.focusRequester(backFocus).tvFocusRing(CircleShape),
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回${section.parent?.title.orEmpty()}")
            }
        }
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(
                section.title,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                section.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 三组分段列表。双栏时选中项高亮、不显示箭头。 */
@Composable
private fun SettingsGroups(
    overview: SettingsOverview,
    selected: SettingsSection?,
    twoPane: Boolean,
    onOpen: (SettingsSection) -> Unit,
    itemModifier: (SettingsSection) -> Modifier = { Modifier },
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SettingsSection.groupsFor(LocalAppWindow.current.isTv).forEach { group ->
            SegmentedGroup {
                group.forEachIndexed { index, section ->
                    val badge = section == SettingsSection.About && overview.updateAvailable
                    ListRow(
                        title = section.title,
                        index = index,
                        count = group.size,
                        onClick = { onOpen(section) },
                        modifier = itemModifier(section),
                        icon = section.icon,
                        iconTone = section.tone,
                        summary = overview.values[section].orEmpty(),
                        selected = section == selected,
                        showChevron = !twoPane,
                        trailing = if (badge) {
                            {
                                NewBadge()
                                if (!twoPane) Icon(Icons.Filled.ChevronRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        } else {
                            null
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NewBadge() {
    Box(
        Modifier
            .heightIn(min = 20.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.error)
            .padding(horizontal = 7.dp, vertical = 1.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text("新", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onError)
    }
}

/** 总览里“播放页”一行的歌词动画部分：固定用经典时不写，固定其他模式写模式名，自动换时写“随机”“按速度”。 */
private fun lyricStageSummary(state: MusicUiState): String? = when (state.lyricStage.auto) {
    LyricAutoSwitch.Fixed -> state.lyricStage.modeOf(state.lyricStage.visualizer).takeIf { it.id != ClassicVisualizer.id }?.label
    LyricAutoSwitch.Random -> "随机"
    LyricAutoSwitch.Tempo -> "按速度"
}
