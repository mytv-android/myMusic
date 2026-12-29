package com.github.mytv.music.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Animation
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Devices
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SaveAlt
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.AppDialog
import com.github.mytv.music.ui.components.AppDropdownMenu
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.DropdownMenuItem
import com.github.mytv.music.ui.components.FilledTonalButton
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.IconTone
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.PlayButtonSize
import com.github.mytv.music.ui.components.PlayPauseButton
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.components.SegmentedGroup
import com.github.mytv.music.ui.components.SkeletonRows
import com.github.mytv.music.ui.components.SwitchRow
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.TvFocusFill
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.segmentShape
import com.github.mytv.music.ui.components.tvFieldFocusExit
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.components.tvSliderFocus
import com.github.mytv.music.ui.library.hasRealActivity
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.Stable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.github.mytv.music.aggregate.MatchStrictness
import com.github.mytv.music.aggregate.PlaybackMode
import com.github.mytv.music.data.CrossfadeAnimation
import com.github.mytv.music.data.SettingsBackup
import com.github.mytv.music.data.CrossfadeMode
import com.github.mytv.music.data.HapticStrength
import com.github.mytv.music.data.INTERFACE_SCALE_RANGE
import com.github.mytv.music.data.PlaybackIslandMode
import com.github.mytv.music.data.TvQrCorner
import com.github.mytv.music.data.AudioOutputMode
import com.github.mytv.music.data.AudioQualityNetwork
import com.github.mytv.music.data.native.AudioQuality
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.lx.LxPlatform
import com.github.mytv.music.data.lx.LxSources
import com.github.mytv.music.data.playreport.PlayReportHub
import com.github.mytv.music.playback.AutomixPlanner
import com.github.mytv.music.playback.PlaybackSpeed
import com.github.mytv.music.playback.PlayerVolumeState
import com.github.mytv.music.overlay.PlaybackIslandService
import com.github.mytv.music.overlay.PlaybackIslandSupport
import com.github.mytv.music.overlay.floatingIslandRequested
import com.github.mytv.music.ui.AccountProfile
import com.github.mytv.music.ui.Cover
import com.github.mytv.music.ui.adaptive.DialogAvoidsFold
import com.github.mytv.music.ui.CoverBox
import com.github.mytv.music.ui.InfoNote
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicChip
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.TopTab
import com.github.mytv.music.ui.StartupPage
import com.github.mytv.music.ui.formatBytes
import com.github.mytv.music.ui.providerName
import com.github.mytv.music.ui.player.stage.tvSliderKeys
import com.github.mytv.music.ui.theme.BlurMode
import com.github.mytv.music.ui.theme.isTelevision
import com.github.mytv.music.ui.theme.BrandSeed
import com.github.mytv.music.ui.theme.ColorSource
import com.github.mytv.music.ui.theme.CustomSeedSwatches
import com.github.mytv.music.ui.theme.FontScale
import com.github.mytv.music.ui.theme.LayoutMode
import com.github.mytv.music.ui.theme.LocalAppearance
import com.github.mytv.music.ui.theme.SchemeStyle
import com.github.mytv.music.ui.theme.label
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

// ======================= 外观 =======================

private val CONTRAST_LEVELS = listOf(0f, 0.5f, 1f)

private fun contrastLabel(value: Float): String = when {
    value >= 0.75f -> "高"
    value >= 0.25f -> "中"
    else -> "标准"
}

/**
 * 外观：预览卡片 + 主题 + 配色来源 + 风格 + 对比度 + 显示。
 * 配色来源手机两列、双栏一行四个；电视不提供纯黑背景（设计里电视固定深色）。
 */
@Composable
fun AppearanceSettingsScreen(
    state: MusicUiState,
    actions: MusicActions,
    onBack: () -> Unit,
    embedded: Boolean = false,
) {
    val window = LocalAppWindow.current
    val tv = window.isTv
    val appearance = state.appearance
    val groupWidth = Modifier.widthIn(max = 480.dp).fillMaxWidth()
    SettingsPage(SettingsSection.Appearance, embedded, onBack) {
        item(key = "preview", contentType = "appearancePreview") { AppearancePreview(state, actions) }
        item(key = "layoutHead", contentType = "sectionHeader") { SectionLabel("布局模式") }
        item(key = "layout", contentType = "layoutOptions") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LayoutModeChips(appearance.layout) { actions.setLayoutMode(it) }
                SettingsNote(layoutModeHint(appearance.layout))
            }
        }
        item(key = "startupHead", contentType = "sectionHeader") { SectionLabel("启动页") }
        item(key = "startup", contentType = "startupOptions") {
            StartupPageOptions(state.startupTab) { actions.setStartupTab(it) }
        }
        if (tv) {
            item(key = "tvQrCorner", contentType = "tvQrCorner") {
                StartupQrCornerOptions(state.tvQrCorner) { actions.setTvQrCorner(it) }
            }
        }
        item(key = "navHead", contentType = "sectionHeader") { SectionLabel("导航入口") }
        item(key = "navTabs", contentType = "navTabs") {
            val hidden = state.hiddenTabs
            SegmentedGroup {
                TopTab.entries.forEachIndexed { index, tab ->
                    val pinned = tab == TopTab.Library
                    SwitchRow(
                        title = tab.label,
                        checked = pinned || tab.route !in hidden,
                        onCheckedChange = { visible -> actions.setTabHidden(tab.route, !visible) },
                        index = index,
                        count = TopTab.entries.size,
                        icon = tab.icon,
                        enabled = !pinned,
                    )
                }
            }
        }
        item(key = "navNote", contentType = "note") {
            SettingsNote("隐藏入口只影响底部导航栏、侧边栏和电视导航抽屉；「我的」里有设置入口，固定显示不能隐藏。启动页选中的入口被隐藏时，启动改用第一个可见入口。")
        }
        item(key = "interfaceScaleHead", contentType = "sectionHeader") { SectionLabel("显示比例") }
        item(key = "interfaceScale", contentType = "interfaceScale") {
            SliderCard(
                icon = Icons.Filled.Devices,
                title = "页面缩放",
                summary = "按比例调整页面、图标和文字，100% 为系统默认；文字大小仍可单独调整",
                valueText = "${appearance.interfaceScale}%",
                valueColor = MaterialTheme.colorScheme.primary,
                value = appearance.interfaceScale,
                range = INTERFACE_SCALE_RANGE,
                tvStep = 5,
                onChange = actions::setInterfaceScale,
            )
        }
        item(key = "fontHead", contentType = "sectionHeader") { SectionLabel("文字大小") }
        item(key = "fontScale", contentType = "fontScaleOptions") {
            Column {
                ConnectedToggleGroup(
                    options = FontScale.entries,
                    selected = appearance.fontScale,
                    onSelect = { actions.setFontScale(it) },
                    label = { it.label },
                    modifier = groupWidth,
                )
                SettingsNote(
                    if (tv) "电视三米开外看着调，调到看得清为止。只调整文字大小，卡片和列表会跟着变化。"
                    else "只调整界面文字和歌词大小，间距、图标尺寸不变。",
                )
            }
        }
        // 电视固定深色，不提供浅色主题
        if (!tv) item(key = "themeHead", contentType = "sectionHeader") { SectionLabel("主题") }
        if (!tv) item(key = "theme", contentType = "toggleGroup") {
            ConnectedToggleGroup(
                options = listOf("system", "light", "dark"),
                selected = appearance.theme,
                onSelect = { actions.setTheme(it) },
                label = ::themeLabel,
                modifier = groupWidth,
                icon = {
                    when (it) {
                        "light" -> Icons.Filled.LightMode
                        "dark" -> Icons.Filled.DarkMode
                        else -> Icons.Filled.BrightnessAuto
                    }
                },
            )
        }
        item(key = "sourceHead", contentType = "sectionHeader") { SectionLabel("配色来源") }
        item(key = "source", contentType = "colorOptions") { ColorSourceOptions(state, actions, perRow = if (window.twoPane) 4 else 2) }
        if (appearance.colorSource == ColorSource.Custom) {
            item(key = "swatches", contentType = "swatches") {
                SeedSwatches(appearance.customSeed) { actions.setCustomSeed(it) }
            }
        }
        item(key = "styleHead", contentType = "sectionHeader") { SectionLabel("配色风格") }
        item(key = "browseStyle", contentType = "styleChips") { StyleChips("浏览页", appearance.browseStyle) { actions.setBrowseStyle(it) } }
        item(key = "playerStyle", contentType = "styleChips") { StyleChips("播放页（固定深色）", appearance.playerStyle) { actions.setPlayerStyle(it) } }
        item(key = "contrastHead", contentType = "sectionHeader") { SectionLabel("对比度") }
        item(key = "contrast", contentType = "toggleGroup") {
            ConnectedToggleGroup(
                options = CONTRAST_LEVELS,
                selected = CONTRAST_LEVELS.minBy { abs(it - appearance.contrast) },
                onSelect = { actions.setContrast(it) },
                label = ::contrastLabel,
                modifier = groupWidth,
            )
        }
        item(key = "displayHead", contentType = "sectionHeader") { SectionLabel("显示") }
        if (!tv) {
            item(key = "amoled", contentType = "switch") {
                SwitchRow(
                    title = "纯黑背景",
                    checked = appearance.amoled,
                    onCheckedChange = { actions.setAmoled(it) },
                    index = 0,
                    count = 2,
                    summary = "深色模式下使用纯黑，适合 OLED 屏幕",
                    icon = Icons.Filled.Contrast,
                )
            }
        }
        item(key = "motion", contentType = "switch") {
            SwitchRow(
                title = "减少动画",
                checked = appearance.reduceMotion,
                onCheckedChange = { actions.setReduceMotion(it) },
                index = if (tv) 0 else 1,
                count = if (tv) 1 else 2,
                summary = "关闭形变、波浪和页面转场；低内存设备自动开启",
                icon = Icons.Filled.Animation,
            )
        }
        item(key = "hapticHead", contentType = "sectionHeader") { SectionLabel("触控反馈") }
        item(key = "haptic", contentType = "toggleGroup") {
            ConnectedToggleGroup(
                options = HapticStrength.entries,
                selected = appearance.hapticStrength,
                onSelect = actions::setHapticStrength,
                label = { it.label },
                modifier = groupWidth,
            )
        }
        item(key = "blurHead", contentType = "sectionHeader") { SectionLabel("模糊效果") }
        item(key = "blur", contentType = "toggleGroup") {
            ConnectedToggleGroup(
                options = BlurMode.entries,
                selected = appearance.blur,
                onSelect = { actions.setBlurMode(it) },
                label = { it.label },
                modifier = groupWidth,
            )
        }
        item(key = "blurNote", contentType = "note") {
            SettingsNote(
                if (tv) "电视在“自动”下不做实时模糊，迷你播放器和导航栏改用不透明底色，滑动更流畅。"
                else "自动：Android 12 以上且内存充足时，迷你播放器和导航栏用磨砂底；关闭后改用不透明底色。",
            )
        }
    }
}

private fun layoutModeHint(mode: LayoutMode): String = when (mode) {
    LayoutMode.Auto -> "跟随设备：按窗口宽度和电视识别切换，屏幕方向保持系统默认。"
    LayoutMode.Phone -> "固定竖屏，使用底部导航和迷你播放器。"
    LayoutMode.Tablet -> "固定横屏，使用侧边导航；窗口够宽时内容分成两栏，并显示底部播放条或常驻播放窗格。"
    LayoutMode.Tv -> "固定横屏，使用遥控器焦点导航和大留白，配色固定深色。"
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LayoutModeChips(selected: LayoutMode, onSelect: (LayoutMode) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        LayoutMode.entries.forEach { mode ->
            MusicChip(mode.label, mode == selected, description = "布局模式：${mode.label}") { onSelect(mode) }
        }
    }
}

/** 启动页：冷打开应用时停在哪个顶层入口，或者直接打开播放页 / 海报墙。设置里存的是 id，认不出来的回默认「榜单」。 */
@Composable
private fun StartupPageOptions(selectedRoute: String, onSelect: (String) -> Unit) {
    val selected = StartupPage.byId(selectedRoute) ?: StartupPage.Charts
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StartupPage.entries.forEach { page ->
                MusicChip(page.label, page == selected, description = "启动页：${page.label}") { onSelect(page.id) }
            }
        }
        SettingsNote("从桌面图标、最近任务打开时停在这一页；选播放页或海报墙时，有上次的队列就启动后直接打开。桌面小组件点开仍然去它指定的页面。")
    }
}

/** 启动页角落的手机点歌二维码：电视上常驻在选中角落，或收起不展示。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StartupQrCornerOptions(selected: TvQrCorner, onSelect: (TvQrCorner) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("启动页二维码", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TvQrCorner.entries.forEach { corner ->
                MusicChip(
                    text = corner.label,
                    selected = corner == selected,
                    description = "启动页二维码：${corner.label}",
                ) { onSelect(corner) }
            }
        }
    }
}

/** 预览卡片：直接用当前配色角色画，有歌在放时显示它的封面和播放键。 */
@Composable
private fun AppearancePreview(state: MusicUiState, actions: MusicActions) {
    val scheme = MaterialTheme.colorScheme
    val song = state.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(scheme.surfaceContainerHigh)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (song != null) {
            Cover(song.cover, song.title, 56.dp, corner = 16.dp)
        } else {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(16.dp)).background(scheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Palette, null, tint = scheme.onPrimaryContainer)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                song?.title ?: "myMusic",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text("当前配色预览", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(scheme.primary, scheme.secondary, scheme.tertiary, scheme.primaryContainer).forEach { color ->
                    Box(Modifier.size(20.dp).clip(CircleShape).background(color))
                }
            }
        }
        if (song != null) {
            PlayPauseButton(playing = state.playing, onClick = { actions.transport("play") }, size = PlayButtonSize.Small)
        }
    }
}

@Composable
private fun ColorSourceOptions(state: MusicUiState, actions: MusicActions, perRow: Int) {
    val appearance = state.appearance
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ColorSource.entries.chunked(perRow).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { source ->
                    ColorSourceCard(
                        source = source,
                        selected = appearance.colorSource == source,
                        // 系统壁纸取色需要 Android 8.1（API 27）的 WallpaperColors
                        enabled = source != ColorSource.Wallpaper || Build.VERSION.SDK_INT >= 27,
                        hint = colorSourceHint(source),
                        onClick = { actions.setColorSource(source) },
                        modifier = Modifier.weight(1f),
                    ) { sampleModifier -> ColorSourceSample(source, state, sampleModifier) }
                }
                repeat(perRow - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

private fun colorSourceHint(source: ColorSource): String = when {
    source != ColorSource.Wallpaper -> source.hint
    Build.VERSION.SDK_INT >= 31 -> "系统强调色"
    Build.VERSION.SDK_INT >= 27 -> "壁纸主色"
    else -> "需要 Android 8.1+"
}

@Composable
private fun ColorSourceCard(
    source: ColorSource,
    selected: Boolean,
    enabled: Boolean,
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sample: @Composable (Modifier) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val reduceMotion = LocalAppearance.current.reduceMotion
    val corner = animateDpAsState(
        if (selected) 24.dp else 20.dp,
        if (reduceMotion) snap() else MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "sourceCorner",
    )
    val ringShape = RoundedCornerShape(24.dp)
    Column(
        modifier
            .tvFocusRing(ringShape)
            .graphicsLayer {
                shape = RoundedCornerShape(corner.value)
                clip = true
            }
            .background(if (selected) scheme.surfaceContainerHigh else scheme.surfaceContainer)
            .drawWithContent {
                drawContent()
                if (selected) {
                    drawOutline(
                        RoundedCornerShape(corner.value).createOutline(size, layoutDirection, this),
                        scheme.primary,
                        style = Stroke(width = 2.dp.toPx()),
                    )
                }
            }
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .alpha(if (enabled) 1f else 0.48f)
            .padding(10.dp),
    ) {
        sample(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(12.dp)))
        Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                source.label,
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            if (selected) Icon(Icons.Filled.CheckCircle, null, Modifier.size(18.dp), tint = scheme.primary)
        }
        // 色值（#006B5F）对读屏没有意义，名字已经说明是哪种颜色
        Text(
            hint,
            if (hint.startsWith("#")) Modifier.clearAndSetSemantics {} else Modifier,
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ColorSourceSample(source: ColorSource, state: MusicUiState, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    when (source) {
        ColorSource.Cover -> {
            val song = state.current
            if (song != null && song.cover.isNotBlank()) {
                CoverBox(song.cover, song.title, modifier, RoundedCornerShape(12.dp))
            } else {
                Box(modifier.background(Brush.linearGradient(listOf(scheme.primaryContainer, scheme.secondaryContainer))), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MusicNote, null, tint = scheme.onPrimaryContainer)
                }
            }
        }
        ColorSource.Wallpaper -> Box(modifier.background(Brush.linearGradient(listOf(scheme.tertiaryContainer, scheme.secondaryContainer))))
        // 样本就是种子色本身
        ColorSource.Brand -> Box(modifier.background(BrandSeed))
        ColorSource.Custom -> Box(modifier.background(Brush.horizontalGradient(CustomSeedSwatches)))
    }
}

/** 自选颜色的色板。选中项色块缩小并加一圈描边，不只靠颜色区分。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SeedSwatches(selected: Int, onSelect: (Int) -> Unit) {
    val ring = MaterialTheme.colorScheme.onSurface
    FlowRow(
        Modifier.fillMaxWidth().padding(top = 12.dp).selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        CustomSeedSwatches.forEachIndexed { index, color ->
            val argb = color.toArgb()
            val isSelected = argb == selected
            Box(
                Modifier
                    .size(48.dp)
                    .tvFocusRing(CircleShape)
                    .clip(CircleShape)
                    .selectable(selected = isSelected, role = Role.RadioButton, onClick = { onSelect(argb) })
                    .semantics { contentDescription = "色板 ${index + 1}" },
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.size(if (isSelected) 30.dp else 38.dp).clip(CircleShape).background(color))
                if (isSelected) Box(Modifier.size(42.dp).border(3.dp, ring, CircleShape))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StyleChips(label: String, selected: SchemeStyle, onSelect: (SchemeStyle) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            label,
            Modifier.padding(start = 4.dp, top = 4.dp),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SchemeStyle.entries.forEach { style ->
                MusicChip(style.label, style == selected, description = "${label.substringBefore("（")}风格：${style.label}") { onSelect(style) }
            }
        }
    }
}

// ======================= 播放与换源 =======================

/**
 * 播放器音量：应用内的增益，和系统音量相乘——调小它不影响系统音量，系统音量变了也不会覆盖它。
 * 滑块只停在整数百分点上；电视遥控器左右键每次 ±5，按住不放越按越快（见 [tvSliderKeys]）。
 */
@Composable
private fun PlayerVolumeCard(percent: Int, onChange: (Int) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    SliderCard(
        icon = Icons.AutoMirrored.Filled.VolumeUp,
        title = "播放器音量",
        summary = "只改应用内的音量，和系统音量相乘；系统音量怎么动都不影响这一档",
        valueText = if (percent == 0) "静音" else "$percent%",
        valueColor = if (percent == 0) scheme.error else scheme.primary,
        value = percent,
        range = 0..PlayerVolumeState.FULL,
        tvStep = 5,
        onChange = onChange,
    )
}

/**
 * 交叉淡化时长：1–12 秒、每格 1 秒，和播放器音量同一种滑块卡片；电视遥控器左右键一格 1 秒。
 * 智能过渡不用它，自己按 4–10 秒挑。
 */
@Composable
private fun CrossfadeLengthCard(seconds: Int, onChange: (Int) -> Unit) {
    SliderCard(
        icon = Icons.Filled.Timer,
        title = "交叉淡化时长",
        summary = "上一首最后几秒和下一首开头叠在一起",
        valueText = "$seconds 秒",
        valueColor = MaterialTheme.colorScheme.primary,
        value = seconds,
        range = AutomixPlanner.FADE_MIN_SECONDS..AutomixPlanner.FADE_MAX_SECONDS,
        tvStep = 1,
        onChange = onChange,
    )
}

/**
 * 设置页的整格滑块卡片：图标、标题和说明、右边写当前值，下面一条滑块，只停在整数上。
 * 电视遥控器左右键每次走 [tvStep]，按住不放越按越快（见 [tvSliderKeys]）。
 */
@Composable
private fun SliderCard(
    icon: ImageVector,
    title: String,
    summary: String,
    valueText: String,
    valueColor: Color,
    value: Int,
    range: IntRange,
    tvStep: Int,
    onChange: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val tv = LocalAppWindow.current.isTv
    val bounds = range.first.toFloat()..range.last.toFloat()
    Column(
        Modifier
            .fillMaxWidth()
            .clip(segmentShape(0, 1))
            .background(scheme.surfaceContainer)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                null,
                Modifier.size(24.dp),
                tint = scheme.primary,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
            }
            Text(
                valueText,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = valueColor,
            )
        }
        Spacer(Modifier.height(6.dp))
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt().coerceIn(range.first, range.last)) },
            valueRange = bounds,
            steps = range.last - range.first - 1,
            modifier = Modifier
                .fillMaxWidth()
                .then(if (tv) Modifier.tvSliderKeys(value.toFloat(), tvStep.toFloat(), bounds) { onChange(it.roundToInt()) } else Modifier)
                .semantics { contentDescription = title }
                .tvSliderFocus(),
        )
    }
}

/** 音质偏好：常用档 + 洛雪源普遍声明的全景声/母带；锁了档取不到时换源层会自动退回自动档。 */
private val QUALITY_PREFERENCE_OPTIONS = listOf(
    AudioQuality.Auto,
    AudioQuality.Standard,
    AudioQuality.High,
    AudioQuality.Lossless,
    AudioQuality.HiRes,
    AudioQuality.Atmos,
    AudioQuality.Master,
)

/**
 * 一组网络音质偏好。[selected] 存原始字符串：移动网络空串表示「跟随 Wi-Fi」，
 * 这时不选中任何具体档位，避免和显式选「自动」混在一起。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QualityPreferenceGroup(
    title: String,
    selected: String,
    followWifi: Boolean,
    onSelect: (String) -> Unit,
) {
    val normalized = AudioQuality.normalize(selected)?.takeIf { selected.isNotBlank() }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        // 七档塞不进一行连接按钮组，窄屏每格只剩几十 dp、字全被省略；chip 自动换行，宽度跟着文字走
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (followWifi) {
                MusicChip("跟随 Wi-Fi", selected.isBlank()) { onSelect("") }
            }
            QUALITY_PREFERENCE_OPTIONS.forEach { quality ->
                MusicChip(quality.preferenceLabel, normalized == quality) { onSelect(quality.id) }
            }
        }
    }
}

/** 播放与换源：播放岛、换源模式按钮组、平台顺序入口、匹配选项。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlaybackSettingsScreen(
    state: MusicUiState,
    actions: MusicActions,
    onBack: () -> Unit,
    embedded: Boolean = false,
    onOpen: (SettingsSection) -> Unit = {},
) {
    val aggregation = state.aggregation
    val searchable = state.providers.filter { it.search }
    val lxRecords by LxSources.records.collectAsState()
    val lxProvider = ProviderInfo(id = LxPlatform.PROVIDER_ID, name = LxPlatform.PROVIDER_NAME)
    val pinnable = searchable + listOfNotNull(lxProvider.takeIf { lxRecords.isNotEmpty() })
    val priority = aggregation.priorityFor(searchable.map { it.id } + LxPlatform.PROVIDER_ID)
    val context = LocalContext.current
    val television = remember(context) { context.isTelevision() }
    val nativeIsland = remember(context) { PlaybackIslandSupport.detect(context) }
    var islandOverlayGranted by remember { mutableStateOf(PlaybackIslandService.hasPermission(context)) }
    var pendingIslandModeName by rememberSaveable { mutableStateOf("") }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        islandOverlayGranted = PlaybackIslandService.hasPermission(context)
    }
    val islandPermissionPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        islandOverlayGranted = PlaybackIslandService.hasPermission(context)
        val pending = PlaybackIslandMode.entries.firstOrNull { it.name == pendingIslandModeName }
        pendingIslandModeName = ""
        if (pending != null) actions.setPlaybackIslandMode(pending)
    }
    val selectIslandMode: (PlaybackIslandMode) -> Unit = { mode ->
        val needsPermission = floatingIslandRequested(mode, nativeIsland.supported, television) && !islandOverlayGranted
        if (needsPermission) {
            pendingIslandModeName = mode.name
            runCatching { islandPermissionPicker.launch(PlaybackIslandService.permissionIntent(context)) }
                .onFailure {
                    pendingIslandModeName = ""
                    actions.setPlaybackIslandMode(mode)
                }
        } else {
            actions.setPlaybackIslandMode(mode)
        }
    }
    val islandNeedsPermission = floatingIslandRequested(state.playbackIslandMode, nativeIsland.supported, television) &&
        !islandOverlayGranted
    SettingsPage(SettingsSection.Playback, embedded, onBack) {
        item(key = "volumeHead", contentType = "sectionHeader") { SectionLabel("播放音量") }
        item(key = "volume", contentType = "slider") {
            PlayerVolumeCard(state.playerVolume) { actions.setPlayerVolume(it) }
        }
        item(key = "speedHead", contentType = "sectionHeader") { SectionLabel("播放速度") }
        item(key = "speed", contentType = "toggleGroup") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PlaybackSpeed.OPTIONS.forEach { speed ->
                        MusicChip(
                            PlaybackSpeed.label(speed),
                            state.playbackSpeed == speed,
                            description = "播放速度 ${PlaybackSpeed.label(speed)}",
                        ) { actions.setPlaybackSpeed(speed) }
                    }
                }
                SettingsNote("所有歌曲都按这个速度播放，声音不变调；切歌后保持。播放页的更多菜单和电视控制条也能直接改。")
            }
        }
        item(key = "audioOutHead", contentType = "sectionHeader") { SectionLabel("音频输出") }
        item(key = "audioOutMode", contentType = "toggleGroup") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ConnectedToggleGroup(
                    options = AudioOutputMode.entries,
                    selected = state.audioOutputMode,
                    onSelect = { actions.setAudioOutputMode(it) },
                    label = { it.label },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
                SettingsNote(
                    "自动：按电视和音响上报的能力决定是否直通。直通：杜比全景声（E-AC-3）、AC-3、DTS 等压缩音轨" +
                        "原样送给音响解码，需要电视的数字音频输出设为「自动 / 透传」；如果音响没有声音，说明电视或" +
                        "连接不支持，退回自动即可。直通只对 HDMI（ARC / eARC）、光纤这类能送压缩码流的连接有用；" +
                        "3.5mm、蓝牙、USB 音箱只能收 PCM，请用自动或 PCM。无损 FLAC 不在 HDMI 的压缩格式里，" +
                        "任何档位都只能解码成 PCM。PCM：全部在电视上解码，可以继续用电视的音效。" +
                        "切换后从下一首开始生效。",
                )
            }
        }
        item(key = "exclusiveHead", contentType = "sectionHeader") { SectionLabel("播放控制") }
        item(key = "exclusive", contentType = "switch") {
            SwitchRow(
                title = "独占播放",
                checked = state.exclusivePlayback,
                onCheckedChange = { actions.setExclusivePlayback(it) },
                index = 0,
                count = 1,
                summary = "开启时遵从系统音频焦点，别的应用出声会暂停本应用；关闭后不抢音频焦点，玩游戏、刷短视频时继续播放",
                icon = Icons.Filled.Headphones,
            )
        }
        item(key = "autoPlayLast", contentType = "switch") {
            SwitchRow(
                title = "启动时自动播放",
                checked = state.autoPlayLast,
                onCheckedChange = { actions.setAutoPlayLast(it) },
                index = 1,
                count = 1,
                summary = "打开 App 后自动接着放上次听到的位置；关闭时队列和进度仍会恢复，按播放再开始",
                icon = Icons.Filled.History,
            )
        }
        item(key = "saveWhileListening", contentType = "switch") {
            SwitchRow(
                title = "边听边存",
                checked = state.saveWhileListening,
                onCheckedChange = { actions.setSaveWhileListening(it) },
                index = 2,
                count = 1,
                summary = "在线播放满 20 秒（短歌播到一半）后自动存到「下载」，下次断网也能听；可在「下载」里删除",
                icon = Icons.Filled.SaveAlt,
            )
        }
        if (!television) {
            item(key = "islandHead", contentType = "sectionHeader") { SectionLabel("播放岛") }
            item(key = "islandMode", contentType = "toggleGroup") {
                ConnectedToggleGroup(
                    options = PlaybackIslandMode.entries,
                    selected = state.playbackIslandMode,
                    onSelect = selectIslandMode,
                    label = {
                        when (it) {
                            PlaybackIslandMode.Off -> "关闭"
                            PlaybackIslandMode.Auto -> "自动"
                            PlaybackIslandMode.AlwaysFloating -> "始终悬浮"
                        }
                    },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
            }
            item(key = "islandStatus", contentType = "settingRow") {
                ListRow(
                    title = "当前显示方式",
                    index = 0,
                    count = 1,
                    onClick = if (islandNeedsPermission) {
                        { selectIslandMode(state.playbackIslandMode) }
                    } else null,
                    icon = Icons.Filled.MusicNote,
                    value = when {
                        state.playbackIslandMode == PlaybackIslandMode.Off -> "悬浮岛关闭"
                        nativeIsland.supported && state.playbackIslandMode == PlaybackIslandMode.Auto -> nativeIsland.kind.label
                        islandNeedsPermission -> "待授权"
                        else -> "悬浮岛"
                    },
                    summary = when {
                        state.playbackIslandMode == PlaybackIslandMode.Off ->
                            "支持原生岛的设备仍会通过系统媒体通知自动上岛"
                        nativeIsland.supported && state.playbackIslandMode == PlaybackIslandMode.Auto ->
                            "已检测到${nativeIsland.kind.label}；若系统没有显示，可切换为始终悬浮"
                        islandNeedsPermission ->
                            "需要“显示在其他应用上层”权限，点按这里打开系统授权页面"
                        else ->
                            "在状态栏下方显示封面、歌曲和进度；点一下展开控制，再点歌曲返回播放页"
                    },
                    showChevron = islandNeedsPermission,
                )
            }
        }
        item(key = "crossHead", contentType = "sectionHeader") { SectionLabel("切歌过渡") }
        item(key = "crossSwitch", contentType = "switch") {
            SwitchRow(
                title = "切歌过渡",
                checked = state.crossfadeEnabled,
                onCheckedChange = { actions.setCrossfadeEnabled(it) },
                index = 0,
                count = 1,
                summary = "上一首还没收完就把下一首接进来；关掉则整首播完再切",
                icon = Icons.Filled.AutoAwesome,
            )
        }
        if (state.crossfadeEnabled) {
            item(key = "crossModeHead", contentType = "sectionHeader") { SectionLabel("方式") }
            item(key = "crossMode", contentType = "toggleGroup") {
                ConnectedToggleGroup(
                    options = CrossfadeMode.entries,
                    selected = state.crossfadeMode,
                    onSelect = { actions.setCrossfadeMode(it) },
                    label = { it.label },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
            }
            when (state.crossfadeMode) {
                CrossfadeMode.Fade -> {
                    item(key = "crossLengthHead", contentType = "sectionHeader") { SectionLabel("过渡时长") }
                    item(key = "crossLength", contentType = "slider") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            CrossfadeLengthCard(state.crossfadeSeconds) { actions.setCrossfadeSeconds(it) }
                            SettingsNote("淡化发生在这首歌结尾的最后几秒。手动切歌、直播和带版权的整曲仍然直接切。")
                        }
                    }
                }
                CrossfadeMode.Automix -> {
                    item(key = "crossAnimHead", contentType = "sectionHeader") { SectionLabel("过渡动画") }
                    item(key = "crossAnim", contentType = "toggleGroup") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            ConnectedToggleGroup(
                                options = CrossfadeAnimation.entries,
                                selected = state.crossfadeAnimation,
                                onSelect = { actions.setCrossfadeAnimation(it) },
                                label = { it.label },
                                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                            )
                            SettingsNote("短于 5 秒的过渡不画动画；播放页点一下圆环就消失。")
                        }
                    }
                    item(key = "crossCache", contentType = "settingRow") {
                        ListRow(
                            title = "播放缓存 " + when {
                                state.cacheLimitMb == 0 -> "已关闭"
                                state.cacheLimitMb >= 1024 -> "${state.cacheLimitMb / 1024} GB"
                                else -> "${state.cacheLimitMb} MB"
                            },
                            index = 0,
                            count = 1,
                            onClick = { onOpen(SettingsSection.Storage) },
                            icon = Icons.Filled.History,
                            summary = "分析要完整读完两首歌；缓存不够时会退回交叉淡化",
                        )
                    }
                }
                CrossfadeMode.None -> {
                    item(key = "crossNone", contentType = "infoNote") {
                        SettingsNote("整首播完再直接切到下一首，不叠音；下一首仍会提前解析、预载好。")
                    }
                }
            }
            state.crossfadeReport?.takeIf { state.crossfadeMode != CrossfadeMode.None }?.let { report ->
                item(key = "crossLast", contentType = "settingRow") {
                    ListRow(
                        title = report.headline,
                        index = 0,
                        count = 1,
                        onClick = null,
                        icon = Icons.Filled.AutoAwesome,
                        summary = report.detail,
                        showChevron = false,
                    )
                }
            }
        }
        item(key = "qualityHead", contentType = "sectionHeader") { SectionLabel("播放音质") }
        item(key = "quality", contentType = "chips") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // Wi-Fi 和移动网络各自记住偏好：移动网络选「跟随 Wi-Fi」时两份设置一致。
                QualityPreferenceGroup(
                    title = "Wi-Fi / 有线",
                    selected = state.audioQuality,
                    followWifi = false,
                    onSelect = { actions.setAudioQuality(AudioQualityNetwork.Wifi, it) },
                )
                QualityPreferenceGroup(
                    title = "移动网络",
                    selected = state.audioQualityMobile,
                    followWifi = true,
                    onSelect = { actions.setAudioQuality(AudioQualityNetwork.Mobile, it) },
                )
                SettingsNote(
                    "锁了档位就只取那一档；平台给不了（没上架、账号没有会员）时先换平台，仍不行才退回自动档。" +
                        "切网络只影响下一次取流，正在播的歌不会中断。" +
                        "各平台能选哪些档取决于当前账号和使用的播放方式；Spotify 未登录时只有试听片段，登录后可听整曲。",
                )
            }
        }
        item(key = "modeHead", contentType = "sectionHeader") { SectionLabel("换源模式") }
        item(key = "mode", contentType = "toggleGroup") {
            ConnectedToggleGroup(
                options = PlaybackMode.entries,
                selected = aggregation.playbackMode,
                onSelect = { actions.setPlaybackMode(it) },
                label = {
                    when (it) {
                        PlaybackMode.Auto -> "按音质"
                        PlaybackMode.Priority -> "按顺序"
                        PlaybackMode.Pinned -> "首选平台"
                    }
                },
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            )
        }
        item(key = "modeNote", contentType = "note") {
            SettingsNote(
                when (aggregation.playbackMode) {
                    PlaybackMode.Auto -> "按码率从高到低选择播放平台。"
                    PlaybackMode.Priority -> "歌曲来源平台已启用时优先尝试，其余平台按「音乐源」页排好的顺序选择。"
                    PlaybackMode.Pinned -> "选定平台排最前，平台不可用时按「音乐源」页排好的顺序选择。"
                },
            )
        }
        if (aggregation.playbackMode == PlaybackMode.Pinned) {
            item(key = "pinHead", contentType = "sectionHeader") { SectionLabel("首选平台") }
            item(key = "pin", contentType = "chips") {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pinnable.forEach { provider ->
                        MusicChip(provider.name, aggregation.pinnedProvider == provider.id) { actions.setPinnedProvider(provider.id) }
                    }
                }
            }
        }
        // 顺序只在「按顺序」模式下决定播放平台：按音质按码率挑、首选平台认准一个，
        // 这两种模式下摆出来只会让人以为排了就能影响结果
        if (aggregation.playbackMode == PlaybackMode.Priority) {
            item(key = "priorityHead", contentType = "sectionHeader") {
                SectionLabel("音源顺序") {
                    Text("越靠前越先尝试", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            item(key = "priority", contentType = "settingRow") {
                ListRow(
                    // 顺序全应用只有一份，就在「音乐源」里排；这里只说明现在是什么顺序
                    title = priority.take(3).joinToString(" → ") { providerName(state.providers, it) }
                        .ifBlank { "还没有平台" },
                    index = 0,
                    count = 1,
                    onClick = { onOpen(SettingsSection.Sources) },
                    icon = Icons.Filled.Tune,
                    summary = "按这个顺序选择播放平台。去「音乐源」里调整",
                )
            }
        }
        item(key = "matchHead", contentType = "sectionHeader") { SectionLabel("匹配") }
        item(key = "strict", contentType = "switch") {
            SwitchRow(
                title = "严格匹配",
                checked = aggregation.matchStrictness == MatchStrictness.Strict,
                onCheckedChange = { actions.setStrictMatch(it) },
                index = 0,
                count = 3,
                summary = "降低 Live、伴奏、重制版被误合并的概率",
                icon = Icons.Filled.Shield,
            )
        }
        item(key = "preview", contentType = "switch") {
            SwitchRow(
                title = "允许试听片段",
                checked = aggregation.allowPreview,
                onCheckedChange = { actions.setAllowPreview(it) },
                index = 1,
                count = 3,
                summary = "没有完整音源时，播放平台返回的试听片段",
                icon = Icons.Filled.MusicNote,
            )
        }
        item(key = "clearMatch", contentType = "settingRow") {
            ListRow(
                title = "清除匹配缓存",
                index = 2,
                count = 3,
                onClick = null,
                icon = Icons.Filled.CleaningServices,
                summary = "下次换源重新检索同一录音；拆分与手动合并不受影响",
                showChevron = false,
                trailing = {
                    TextButton(onClick = actions::clearMatchCache, modifier = Modifier.tvFocusRing(CircleShape)) { Text("清除") }
                },
            )
        }
    }
}

// ======================= 音乐源 =======================

internal fun orderedEnabledSources(providers: List<ProviderInfo>, enabledIds: List<String>): List<ProviderInfo> {
    val byId = providers.associateBy { it.id }
    return enabledIds.distinct().mapNotNull(byId::get)
}

/**
 * 音乐源：启用哪些平台、按什么顺序。顺序全应用只有这一份——聚合搜索、榜单和歌单的来源条、
 * 换源面板、播放换源都按它排。关掉的平台不参与这些；换源时碰上仍会排在最后试着用。
 */
@Composable
internal fun SourcesSettingsScreen(
    state: MusicUiState,
    actions: MusicActions,
    onBack: () -> Unit,
    embedded: Boolean = false,
    onOpen: (SettingsSection) -> Unit,
) {
    val tv = LocalAppWindow.current.isTv
    val searchable = state.providers.filter { it.search }
    val lxRecords by LxSources.records.collectAsState()
    val orderable = searchable + ProviderInfo(
        id = LxPlatform.PROVIDER_ID,
        name = LxPlatform.PROVIDER_NAME,
        note = if (lxRecords.isEmpty()) "尚未添加脚本" else "${lxRecords.count { it.enabled }} 个启用脚本 · 内部顺序在自定义音源中调整",
    )
    val enabledIds = state.aggregation.enabledOrDefault(orderable.map { it.id })
    val enabled = orderedEnabledSources(orderable, enabledIds)
    val disabled = orderable.filterNot { it.id in enabledIds }
    val rowFocus = remember(orderable.map { it.id }) { orderable.associate { it.id to FocusRequester() } }
    var pendingFocusId by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    fun toggleSource(id: String) {
        if (tv) pendingFocusId = id
        actions.toggleAggregateProvider(id)
    }

    // 开关会把整行移到另一个 Lazy item；电视上要把焦点交给新组里的同一平台，否则会落到导航抽屉
    LaunchedEffect(tv, enabledIds, rowFocus) {
        val id = pendingFocusId ?: return@LaunchedEffect
        if (!tv) return@LaunchedEffect
        // 平台多的时候另一组整段在屏幕外，那一行根本没有组合，等多久都拿不到焦点：先滚过去
        withFrameNanos { }
        val group = if (id in enabledIds) "enabled" else "disabled"
        if (listState.layoutInfo.visibleItemsInfo.none { it.key == group }) {
            listState.scrollToItem(if (id in enabledIds) SOURCES_ENABLED_INDEX else SOURCES_DISABLED_INDEX)
        }
        rowFocus[id]?.requestFocusWithRetry()
        if (pendingFocusId == id) pendingFocusId = null
    }

    SettingsPage(SettingsSection.Sources, embedded, onBack, listState = listState) {
        item(key = "enabledHead", contentType = "sectionHeader") {
            SectionLabel("已启用") {
                Text(
                    "${enabled.size} 个 · 越靠前越优先",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        when {
            searchable.isEmpty() -> item(key = "loading", contentType = "skeleton") { SkeletonRows(6) }
            enabled.isEmpty() -> item(key = "enabledEmpty", contentType = "note") {
                SettingsNote("还没有启用任何平台：聚合搜索和换源都不会有结果，榜单、歌单的来源条也只剩没启用的。")
            }
            else -> item(key = "enabled", contentType = "sourceList") {
                SourceOrderList(
                    enabled = enabled,
                    tv = tv,
                    onMove = actions::moveSource,
                    onToggle = ::toggleSource,
                    rowFocus = rowFocus,
                )
            }
        }
        item(key = "disabledHead", contentType = "sectionHeader") { SectionLabel("已关闭") }
        if (disabled.isNotEmpty()) {
            item(key = "disabled", contentType = "sourceList") {
                SegmentedGroup {
                    disabled.forEachIndexed { index, provider ->
                        key(provider.id) {
                            ListRow(
                                title = provider.name,
                                index = index,
                                count = disabled.size,
                                onClick = { toggleSource(provider.id) },
                                modifier = Modifier
                                    .focusRequester(rowFocus.getValue(provider.id))
                                    .semantics {
                                        role = Role.Switch
                                        stateDescription = "已关闭"
                                    },
                                leading = { ProviderMark(provider.name, 36.dp, id = provider.id) },
                                summary = capabilities(provider),
                                showChevron = false,
                                trailing = { Switch(checked = false, onCheckedChange = null) },
                            )
                        }
                    }
                }
            }
        }
        item(key = "note", contentType = "note") {
            SettingsNote("顺序决定聚合搜索、榜单和歌单来源条、换源面板的先后；「按顺序」和「首选平台」下的播放换源也按它排。")
        }
        item(key = "lxSources", contentType = "settingRow") {
            Box(Modifier.padding(top = 16.dp)) {
                LxSourcesSettingsEntry { onOpen(SettingsSection.LxSources) }
            }
        }
        item(key = "reset", contentType = "settingRow") {
            ListRow(
                title = "恢复默认平台与顺序",
                index = 0,
                count = 1,
                onClick = actions::resetSources,
                icon = Icons.Filled.Refresh,
                summary = "只动内置音乐源；自定义脚本、换源模式和匹配严格度不受影响",
            )
        }
    }
}

// 「已启用」「已关闭」两组在音乐源列表里的位置，标题各占前一项
private const val SOURCES_ENABLED_INDEX = 1
private const val SOURCES_DISABLED_INDEX = 3

/** 已启用平台的排序列表：每行行尾的上移 / 下移按钮，电话、平板和电视都能用。 */
@Composable
private fun SourceOrderList(
    enabled: List<ProviderInfo>,
    tv: Boolean,
    onMove: (String, Int) -> Unit,
    onToggle: (String) -> Unit,
    rowFocus: Map<String, FocusRequester>,
) {
    SegmentedGroup {
        enabled.forEachIndexed { index, provider ->
            // key 保证移动后还是同一个节点，电视上焦点跟着这一行走
            key(provider.id) {
                SourceRow(
                    rank = index + 1,
                    provider = provider,
                    index = index,
                    count = enabled.size,
                    tv = tv,
                    onMove = { delta -> onMove(provider.id, delta) },
                    onToggle = { onToggle(provider.id) },
                    modifier = Modifier.focusRequester(rowFocus.getValue(provider.id)),
                )
            }
        }
    }
}

@Composable
private fun SourceRow(
    rank: Int,
    provider: ProviderInfo,
    index: Int,
    count: Int,
    tv: Boolean,
    onMove: (Int) -> Unit,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val name = provider.name
    // 整段已启用列表是外层 LazyColumn 的一个 item，行换位后列表不会自己滚；
    // 每挪一次把这一行拉回可视区，否则挪到上方就看不见它去哪了
    val bringIntoView = remember { BringIntoViewRequester() }
    var scrollOnNextIndex by remember { mutableStateOf(false) }
    LaunchedEffect(index) {
        if (scrollOnNextIndex) {
            withFrameNanos { }
            bringIntoView.bringIntoView()
            scrollOnNextIndex = false
        }
    }
    fun move(delta: Int) {
        scrollOnNextIndex = true
        onMove(delta)
    }
    val focus = remember { OrderRowFocus() }
    TvFocusFill { fill ->
        val scheme = MaterialTheme.colorScheme
        val shape = segmentShape(index, count, selected = fill.focused)
        Row(
            modifier
                .fillMaxWidth()
                .bringIntoViewRequester(bringIntoView)
                .heightIn(min = 64.dp)
                .tvFocusRing(shape, scale = 1.02f)
                .clip(shape)
                .background(scheme.surfaceContainerLow)
                .then(fill.paint)
                .orderRowFocus(focus, index)
                // 整行可点就是开关（读屏角色和 Switch 都由整行给出）
                .clickable(onClickLabel = "关闭$name", onClick = onToggle)
                .semantics {
                    role = Role.Switch
                    stateDescription = "第 $rank 位，已启用"
                }
                .padding(start = 8.dp, end = if (tv) 12.dp else 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "$rank",
                // 电视上名次已由整行的“第 N 位”读出
                Modifier.width(28.dp).then(if (tv) Modifier.clearAndSetSemantics {} else Modifier),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = scheme.onSurfaceVariant,
            )
            ProviderMark(name, 36.dp, id = provider.id)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = scheme.onSurface,
                )
                Text(
                    capabilities(provider),
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // Switch 只作显示：开关由整行点，和别的设置行一致
            Switch(checked = true, onCheckedChange = null)
            OrderMoveButtons(name, index, count, tv, focus, ::move)
        }
    }
}

/**
 * 排序行（整行可点）里行尾两个箭头的焦点：箭头在整行这个焦点目标里面，遥控器按方向找焦点只在同级之间找，
 * 不会从整行走进它自己的子节点，所以由整行把右键指给箭头、上移箭头把左键指回整行。
 */
@Stable
internal class OrderRowFocus {
    val row = FocusRequester()
    val up = FocusRequester()
    val down = FocusRequester()
}

/** 放在整行的 clickable 前面。排第一时上移不可用，右键直接到下移。 */
internal fun Modifier.orderRowFocus(focus: OrderRowFocus, index: Int): Modifier =
    focusRequester(focus.row).focusProperties { right = if (index > 0) focus.up else focus.down }

/**
 * 行尾的上移 / 下移。电视上到头了按钮不禁用、只变灰（同跟拍校准）：禁用会把手上的焦点弄丢，
 * 挪到第一位后焦点就不知道去哪了。
 */
@Composable
internal fun OrderMoveButtons(
    label: String,
    index: Int,
    count: Int,
    tv: Boolean,
    focus: OrderRowFocus,
    onMove: (Int) -> Unit,
) {
    OrderMoveButton(
        Icons.Filled.KeyboardArrowUp, "上移$label", active = index > 0, tv = tv,
        modifier = Modifier.focusRequester(focus.up).focusProperties { left = focus.row },
    ) { onMove(-1) }
    OrderMoveButton(
        Icons.Filled.KeyboardArrowDown, "下移$label", active = index < count - 1, tv = tv,
        modifier = Modifier.focusRequester(focus.down),
    ) { onMove(1) }
}

@Composable
private fun OrderMoveButton(
    icon: ImageVector,
    description: String,
    active: Boolean,
    tv: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
) {
    IconButton(
        onClick = { if (active) onClick() },
        enabled = active || tv,
        modifier = modifier.tvFocusRing(CircleShape),
    ) {
        val color = LocalContentColor.current
        Icon(icon, description, tint = if (active) color else color.copy(alpha = 0.38f))
    }
}

// ======================= 搜索与浏览 =======================

/** 搜索与浏览：默认浏览来源（点开选择）+ 跳到音乐源管理平台的启停与顺序。 */
@Composable
internal fun SearchBrowseSettingsScreen(
    state: MusicUiState,
    actions: MusicActions,
    onBack: () -> Unit,
    embedded: Boolean = false,
    onOpen: (SettingsSection) -> Unit = {},
) {
    var pickerOpen by rememberSaveable { mutableStateOf(false) }
    val currentName = providerName(state.providers, state.providerId)
    val searchable = state.providers.filter { it.search }
    val enabled = state.aggregation.enabledOrDefault(searchable.map { it.id }).size
    SettingsPage(SettingsSection.Search, embedded, onBack) {
        item(key = "browseHead", contentType = "sectionHeader") { SectionLabel("默认浏览来源") }
        item(key = "browse", contentType = "settingRow") {
            ListRow(
                title = currentName,
                index = 0,
                count = 2,
                onClick = { pickerOpen = true },
                leading = { ProviderMark(currentName, 40.dp, active = true, id = state.providerId) },
                summary = "榜单、歌单页打开时的来源；不影响播放换源",
            )
        }
        item(key = "sources", contentType = "settingRow") {
            ListRow(
                title = "音乐源",
                index = 1,
                count = 2,
                onClick = { onOpen(SettingsSection.Sources) },
                icon = Icons.Filled.Tune,
                summary = "已启用 $enabled 个平台 · 启停与顺序",
            )
        }
        item(key = "note", contentType = "note") {
            SettingsNote("平台越多结果越全，搜索和匹配也可能更慢。在「音乐源」里可以关掉不用的平台、调整先后。")
        }
    }
    if (pickerOpen) {
        BrowseSourceSheet(state, actions, onDismiss = { pickerOpen = false })
    }
}

private fun capabilities(provider: ProviderInfo): String {
    val caps = listOfNotNull(
        "单曲".takeIf { provider.search },
        "歌单".takeIf { provider.searchPlaylist },
        "专辑".takeIf { provider.searchAlbum },
        "歌手".takeIf { provider.searchArtist },
        "榜单".takeIf { provider.topLists },
        "歌词".takeIf { provider.lyrics },
    ).joinToString(" · ")
    return listOf(caps, provider.note).filter { it.isNotBlank() }.joinToString(" · ")
}

@Composable
private fun BrowseSourceSheet(state: MusicUiState, actions: MusicActions, onDismiss: () -> Unit) {
    val focus = remember { FocusRequester() }
    SettingsTvFocus(focus)
    AdaptiveSheet(onDismiss = onDismiss, title = "默认浏览来源", subtitle = "榜单、歌单页打开时先显示这个平台") {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(SegmentGap),
        ) {
            state.providers.forEachIndexed { index, provider ->
                val selected = provider.id == state.providerId
                ListRow(
                    title = provider.name,
                    index = index,
                    count = state.providers.size,
                    onClick = {
                        actions.selectProvider(provider.id)
                        onDismiss()
                    },
                    // 单选列表：每行都读出选中 / 未选中
                    modifier = (if (selected) Modifier.focusRequester(focus) else Modifier).semantics {
                        role = Role.RadioButton
                        this.selected = selected
                    },
                    leading = { ProviderMark(provider.name, 36.dp, active = selected, id = provider.id) },
                    selected = selected,
                    showChevron = false,
                    trailing = if (selected) {
                        { Icon(Icons.Filled.Check, null) }
                    } else {
                        null
                    },
                )
            }
        }
    }
}

// ======================= 平台账号 =======================

/**
 * 平台账号：每个平台一行，已登录用 primary 标出，未登录给出登录按钮。
 * 电视上只提供扫码登录，不让用户在电视上输入 Cookie。
 */
@Composable
internal fun AccountsSettingsScreen(
    state: MusicUiState,
    actions: MusicActions,
    onBack: () -> Unit,
    embedded: Boolean = false,
    onOpen: (SettingsSection) -> Unit = {},
) {
    val tv = LocalAppWindow.current.isTv
    LaunchedEffect(Unit) { actions.syncIfStaleOnScreen() }
    // 头像、昵称、会员等级只在冷启动拉过一次；进这个页面就重拉，失败也有上次缓存兜着
    LaunchedEffect(Unit) { actions.refreshAccountProfiles() }
    var cookieFor by remember { mutableStateOf<ProviderInfo?>(null) }
    var qrFor by remember { mutableStateOf<ProviderInfo?>(null) }
    var passwordFor by remember { mutableStateOf<ProviderInfo?>(null) }
    var signerOpen by remember { mutableStateOf(false) }
    var resetDeviceOpen by remember { mutableStateOf(false) }
    val providers = state.providers.filterNot { it.id.startsWith(com.github.mytv.music.data.subsonic.SUBSONIC_PROVIDER_PREFIX) }
    val loggedCount = providers.count { !state.cookies[it.id].isNullOrBlank() }
    SettingsPage(
        SettingsSection.Accounts,
        embedded,
        onBack,
        subtitle = if (loggedCount > 0) "已登录 $loggedCount 个平台" else SettingsSection.Accounts.subtitle,
    ) {
        item(key = "intro", contentType = "note") {
            SettingsNote(
                if (tv) "各平台账号相互独立。电视上用手机扫码登录，Cookie 保存在本机；连接同步后会以明文写入私密同步文件。"
                else "各平台账号相互独立。Cookie 用于换源和 VIP 检测；连接同步后会以明文写入私密同步文件，请勿公开文件链接。点按平台可以粘贴或更新 Cookie。",
                Modifier.padding(bottom = 8.dp),
            )
        }
        item(key = "favorite_sync", contentType = "setting") {
            ListRow(
                title = SettingsSection.FavoriteSync.title,
                summary = SettingsSection.FavoriteSync.subtitle,
                index = 0,
                count = 1,
                onClick = { onOpen(SettingsSection.FavoriteSync) },
                icon = SettingsSection.FavoriteSync.icon,
                iconTone = SettingsSection.FavoriteSync.tone,
            )
        }
        if (providers.isEmpty()) {
            item(key = "loading", contentType = "skeleton") { SkeletonRows(5) }
        } else {
            itemsIndexed(
                providers,
                key = { _, provider -> "account:${provider.id}" },
                contentType = { _, _ -> "provider" },
            ) { index, provider ->
                AccountRow(
                    provider = provider,
                    loggedIn = !state.cookies[provider.id].isNullOrBlank(),
                    loginExpired = provider.id in state.loginExpiredProviders,
                    profile = state.accountProfiles[provider.id],
                    index = index,
                    count = providers.size,
                    tv = tv,
                    onQr = { qrFor = provider },
                    onCookie = { cookieFor = provider },
                    onPassword = { passwordFor = provider },
                    onLogout = { actions.logout(provider.id) },
                    onImport = { actions.openPlatformImport(provider.id) },
                    onResetPrompt = { actions.resetPlatformImportPrompt(provider.id) },
                )
            }
        }
        item(key = "subsonic_servers", contentType = "serverGroup") {
            val count = com.github.mytv.music.data.subsonic.SubsonicAccount.fromCookies(state.cookies).size
            Column(Modifier.padding(top = 12.dp)) {
                SectionLabel("自建曲库")
                ListRow(
                    title = "音乐服务器",
                    index = 0,
                    count = 1,
                    onClick = { onOpen(SettingsSection.Subsonic) },
                    leading = {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Filled.Dns, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                        }
                    },
                    summary = if (count == 0) "Navidrome、Airsonic、Subsonic" else "$count 台服务器",
                )
            }
        }
        if (providers.any { it.id == "soda" }) {
            item(key = "soda_signer", contentType = "signerGroup") {
                Column(Modifier.padding(top = 12.dp)) {
                    SectionLabel("汽水播放")
                    ListRow(
                        title = "汽水播放签名器",
                        index = 0,
                        count = 2,
                        onClick = { signerOpen = true },
                        // 图标用 SodaM 官方 logo：默认连的就是它的公共签名服务
                        leading = {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.secondaryContainer),
                                contentAlignment = Alignment.Center,
                            ) { SodamLogo(40.dp, Modifier.clip(CircleShape)) }
                        },
                        summary = signerSummary(state),
                    )
                    ListRow(
                        title = "重置登录设备",
                        index = 1,
                        count = 2,
                        onClick = { resetDeviceOpen = true },
                        icon = Icons.Filled.Devices,
                        summary = "扫码总被限制、或登录几天就失效时换一份新设备身份",
                    )
                }
            }
        }
        item(key = "note", contentType = "note") {
            Box(Modifier.padding(top = 16.dp)) {
                InfoNote(
                    if (tv) "电视上可扫码登录；支持账号密码的平台直接用遥控器输入即可。"
                    else "能否扫码以平台接口为准；支持账号密码的平台点“登录”输入用户名和密码。",
                )
            }
        }
    }
    if (signerOpen) {
        SodaSignerDialog(
            initialUrl = state.sodaSignerUrl,
            initialToken = state.sodaSignerToken,
            initialEnabled = state.sodaSignerEnabled,
            onSave = { url, token, enabled ->
                actions.saveSodaSigner(url, token, enabled)
                signerOpen = false
            },
            onDismiss = { signerOpen = false },
        )
    }
    if (resetDeviceOpen) {
        AppAlertDialog(
            onDismissRequest = { resetDeviceOpen = false },
            title = { Text("重置汽水登录设备") },
            text = {
                Text(
                    "汽水按设备身份做风控：同一个身份用久了服务端才会认。重置后下次扫码用新的身份，" +
                        "当前的登录状态可能随之失效，需要重新扫码。只在扫码总是失败或登录几天就过期时用。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    actions.resetSodaLoginDevice()
                    resetDeviceOpen = false
                }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("重置") }
            },
            dismissButton = {
                TextButton(onClick = { resetDeviceOpen = false }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") }
            },
        )
    }
    qrFor?.let { provider ->
        QrLoginPanel(
            provider = provider,
            state = state,
            actions = actions,
            onCookie = if (tv) null else ({
                actions.cancelLogin()
                qrFor = null
                cookieFor = provider
            }),
            onDismiss = {
                actions.cancelLogin()
                qrFor = null
            },
        )
    }
    cookieFor?.let { provider ->
        CookieDialog(
            provider = provider,
            initial = state.cookies[provider.id].orEmpty(),
            onSave = { value ->
                actions.saveCookie(provider.id, value)
                cookieFor = null
            },
            onDismiss = { cookieFor = null },
        )
    }
    passwordFor?.let { provider ->
        PasswordLoginDialog(
            provider = provider,
            state = state,
            onDismiss = {
                actions.cancelLogin()
                passwordFor = null
            },
            onSubmit = { username, password ->
                actions.loginWithPassword(provider.id, username, password)
            },
        )
    }
}

@Composable
private fun AccountRow(
    provider: ProviderInfo,
    loggedIn: Boolean,
    loginExpired: Boolean = false,
    profile: AccountProfile?,
    index: Int,
    count: Int,
    tv: Boolean,
    onQr: () -> Unit,
    onCookie: () -> Unit,
    onPassword: () -> Unit,
    onLogout: () -> Unit,
    onImport: () -> Unit,
    onResetPrompt: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    val triggerFocus = remember { FocusRequester() }
    // 已登录且拿到资料时展示账号卡片：头像、昵称、会员/等级；拿不到资料就保持原来的平台行
    val avatar = profile?.avatar.orEmpty()
    val summary = when {
        // 扫码会话几天后就会过期：接口确认失效时直接说该重新扫码，别挂着一行「已登录」
        loggedIn && loginExpired -> "登录已过期 · 请重新扫码"
        loggedIn -> {
            val info = profile?.let { p -> listOf(p.nickname, p.detail).filter { it.isNotBlank() }.joinToString(" · ") }.orEmpty()
            info.ifBlank { "已登录" }
        }
        !provider.loginRequired -> "无需登录"
        provider.passwordLogin -> "未登录 · 用户名密码"
        provider.qrLogin -> "未登录"
        tv -> "未登录 · 请在手机上登录"
        else -> "未登录 · 仅支持 Cookie"
    }
    ListRow(
        title = provider.name,
        index = index,
        count = count,
        onClick = when {
            provider.passwordLogin -> onPassword
            tv || !provider.loginRequired -> null
            else -> onCookie
        },
        leading = {
            if (loggedIn && avatar.isNotBlank()) {
                AsyncImage(
                    model = avatar,
                    contentDescription = null,
                    contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                    modifier = Modifier.size(40.dp).clip(CircleShape),
                )
            } else {
                ProviderMark(provider.name, 40.dp, active = loggedIn, id = provider.id)
            }
        },
        summary = summary,
        showChevron = false,
        trailing = {
            when {
                loggedIn -> {
                    TextButton(onClick = onLogout, modifier = Modifier.tvFocusRing(CircleShape)) {
                        Text("退出", Modifier.semantics { contentDescription = "退出${provider.name}" }, color = MaterialTheme.colorScheme.error)
                    }
                    // 登录后引导导入的平台歌单：随时能再打开
                    Box {
                        IconButton(
                            onClick = { menuOpen = true },
                            modifier = Modifier.focusRequester(triggerFocus).tvFocusRing(CircleShape),
                        ) {
                            Icon(
                                Icons.Filled.MoreVert,
                                "更多操作：${provider.name}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        AppDropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, restoreFocus = triggerFocus) {
                            DropdownMenuItem(
                                text = { Text("导入我的歌单…") },
                                onClick = {
                                    menuOpen = false
                                    onImport()
                                },
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                            )
                            DropdownMenuItem(
                                text = { Text("下次登录再问一次") },
                                onClick = {
                                    menuOpen = false
                                    onResetPrompt()
                                },
                                modifier = Modifier.tvFocusRing(RoundedCornerShape(4.dp)),
                            )
                        }
                    }
                }
                provider.passwordLogin -> FilledTonalButton(onClick = onPassword, modifier = Modifier.tvFocusRing(CircleShape)) {
                    Text("登录", Modifier.semantics { contentDescription = "登录${provider.name}" })
                }
                provider.qrLogin -> FilledTonalButton(onClick = onQr, modifier = Modifier.tvFocusRing(CircleShape)) {
                    Icon(Icons.Filled.QrCode2, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("登录", Modifier.semantics { contentDescription = "扫码登录${provider.name}" })
                }
                provider.loginRequired && !tv -> FilledTonalButton(onClick = onCookie, modifier = Modifier.tvFocusRing(CircleShape)) { Text("Cookie", Modifier.semantics { contentDescription = "用 Cookie 登录${provider.name}" }) }
            }
        },
    )
}

/**
 * 一条扫码通道：[type] 传给平台层（QQ 的 "" 是 QQ 扫码、"wx" 是微信扫码），其余给界面。
 */
private data class QrChannel(val type: String, val label: String, val subtitle: String)

/**
 * QQ 的会员可能挂在 QQ 号、也可能挂在微信号上（同一个 QQ 音乐账号两种登录方式都认），
 * 所以这里给两条扫码通道；其他平台只有默认一条。
 *
 * 微信放第一位：QQ 那条走 ptlogin2 三方登录，现在上游拿不到有效的设备风控参数，
 * 二维码扫了也确认不了（ptqrlogin 直接 403），默认给一条能用的。
 */
private fun qrLoginChannels(provider: ProviderInfo): List<QrChannel> = when (provider.id) {
    "qq" -> listOf(
        QrChannel("wx", "微信 扫码", "用微信扫描二维码，并在手机上确认登录"),
        QrChannel("", "QQ 扫码", "用 QQ 扫描二维码，并在手机上确认登录"),
    )
    else -> listOf(QrChannel("", "扫码登录", "用${provider.name} App 扫描二维码，并在手机上确认登录"))
}

/** 扫码登录：手机是底部面板，平板和电视是居中对话框（电视二维码放大，方便在沙发上扫）。 */
@Composable
private fun QrLoginPanel(
    provider: ProviderInfo,
    state: MusicUiState,
    actions: MusicActions,
    onCookie: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val window = LocalAppWindow.current
    val channels = remember(provider.id) { qrLoginChannels(provider) }
    var type by remember(provider.id) { mutableStateOf(channels.first().type) }
    SideEffect(provider.id, type, actions) { actions.startQrLogin(provider.id, type) }
    // 面板不经 onDismiss 离开组合时（旋转屏幕、窗口尺寸变化，qrFor 不会保存）也要停掉轮询
    DisposableEffect(provider.id) { onDispose { actions.cancelLogin() } }
    // 登录成功后 Cookie 会变，变了就关闭
    val initialCookie = remember(provider.id) { state.cookies[provider.id].orEmpty() }
    val cookie = state.cookies[provider.id].orEmpty()
    SideEffect(provider.id, cookie, initialCookie) {
        if (cookie.isNotBlank() && cookie != initialCookie) onDismiss()
    }
    val title = "扫码登录${provider.name}"
    val subtitle = channels.firstOrNull { it.type == type }?.subtitle
        ?: "用${provider.name} App 扫描二维码，并在手机上确认登录"
    val refresh = { actions.startQrLogin(provider.id, type) }
    if (window.isPhone) {
        AdaptiveSheet(onDismiss = onDismiss, title = title, subtitle = subtitle) {
            QrLoginBody(provider, state, channels, type, { type = it }, refresh, onCookie)
        }
        return
    }
    AppDialog(onDismissRequest = onDismiss) {
        DialogAvoidsFold()
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.widthIn(max = if (window.isTv) 520.dp else 440.dp),
        ) {
            Column(Modifier.padding(vertical = 24.dp)) {
                Text(
                    title,
                    Modifier.padding(horizontal = 24.dp),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    subtitle,
                    Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                QrLoginBody(provider, state, channels, type, { type = it }, refresh, onCookie)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QrLoginBody(
    provider: ProviderInfo,
    state: MusicUiState,
    channels: List<QrChannel>,
    type: String,
    onTypeChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onCookie: (() -> Unit)?,
) {
    val window = LocalAppWindow.current
    val active = state.loginProviderId == provider.id
    val login = if (active) state.login else null
    val status = if (active) state.loginStatus else ""
    val ended = status == "二维码已过期" || status.contains("失败")
    val qrSize = when {
        window.isTv -> 300.dp
        window.isPhone -> 220.dp
        else -> 240.dp
    }
    val refreshFocus = remember { FocusRequester() }
    SettingsTvFocus(refreshFocus, ended)
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        // 通道不止一条时才给选择；切通道会重新取码，微信那条要用微信扫
        if (channels.size > 1) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                channels.forEach { channel ->
                    MusicChip(
                        channel.label,
                        type == channel.type,
                        description = "扫码登录${provider.name}：${channel.label}",
                    ) { onTypeChange(channel.type) }
                }
            }
        }
        Box(
            Modifier
                .size(qrSize)
                .clip(RoundedCornerShape(24.dp))
                // 二维码需要浅底深码，扫码器才认，不跟随主题
                .background(Color.White)
                .padding(10.dp),
            contentAlignment = Alignment.Center,
        ) {
            val image = login?.session?.imageUrl.orEmpty()
            val url = login?.session?.url.orEmpty()
            when {
                image.startsWith("data:") -> {
                    // 平台直接返回的二维码图片：解码放后台线程，放大时用最近邻，保持边缘清晰。
                    // 解不出来（坏 data URL）不能让方框一直空着，给个错误图标让用户去刷新
                    val decoded by produceState<Pair<Boolean, ImageBitmap?>>(false to null, image) {
                        value = withContext(Dispatchers.Default) {
                            val bitmap = runCatching {
                                val bytes = android.util.Base64.decode(image.substringAfter(','), android.util.Base64.DEFAULT)
                                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                            }.getOrNull()
                            true to bitmap
                        }
                    }
                    val (done, bitmap) = decoded
                    when {
                        bitmap != null -> androidx.compose.foundation.Image(
                            bitmap,
                            "登录二维码",
                            Modifier.fillMaxSize(),
                            filterQuality = androidx.compose.ui.graphics.FilterQuality.None,
                        )
                        done -> Icon(
                            Icons.Filled.ErrorOutline,
                            "没有二维码",
                            Modifier.size(48.dp),
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                image.isNotBlank() -> AsyncImage(model = image, contentDescription = "登录二维码", modifier = Modifier.fillMaxSize())
                url.isNotBlank() -> QrCodeImage(url, Modifier.fillMaxSize())
                login == null && !ended -> LoadingIndicator(Modifier.size(56.dp))
                else -> Icon(Icons.Filled.ErrorOutline, "没有二维码", Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
            }
            if (ended && login != null) {
                // 过期或失败后盖住旧二维码，免得被误扫
                Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (status == "二维码已过期") "已过期" else "已失效",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Row(
            Modifier.padding(top = 12.dp).heightIn(min = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (!ended) LoadingIndicator(Modifier.size(28.dp))
            Text(
                status.ifBlank { "正在获取二维码…" },
                style = MaterialTheme.typography.bodyMedium,
                color = if (ended) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        ) {
            if (onCookie != null) {
                TextButton(onClick = onCookie, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) { Text("改用 Cookie 登录") }
            }
            if (ended) {
                Button(
                    onClick = onRefresh,
                    modifier = Modifier.focusRequester(refreshFocus).heightIn(min = 48.dp).tvFocusRing(CircleShape),
                ) {
                    Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("刷新二维码")
                }
            } else {
                TextButton(
                    onClick = onRefresh,
                    modifier = Modifier.focusRequester(refreshFocus).heightIn(min = 48.dp).tvFocusRing(CircleShape),
                ) { Text("刷新二维码") }
            }
        }
        Text(
            "登录后会问一次要不要把这个账号的歌单导入成跟随平台更新的歌单，可以先关掉。",
            Modifier.padding(top = 12.dp, start = 8.dp, end = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CookieDialog(provider: ProviderInfo, initial: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var value by remember(provider.id) { mutableStateOf(initial) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            DialogAvoidsFold()
            Text("${provider.name} Cookie")
        },
        text = {
            Column {
                Text(
                    cookieHint(provider),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 100.dp),
                    placeholder = { Text("粘贴 Cookie") },
                    visualTransformation = PasswordVisualTransformation(),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSave(value) }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") } },
    )
}

/** 用户名 + 密码登录；成功后 Cookie 变化，面板自动关闭。 */
@Composable
private fun PasswordLoginDialog(
    provider: ProviderInfo,
    state: MusicUiState,
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> Unit,
) {
    var username by remember(provider.id) { mutableStateOf("") }
    var password by remember(provider.id) { mutableStateOf("") }
    val cookie = state.cookies[provider.id].orEmpty()
    val initialCookie = remember(provider.id) { cookie }
    SideEffect(provider.id, cookie, initialCookie) {
        if (cookie.isNotBlank() && cookie != initialCookie) onDismiss()
    }
    val active = state.loginProviderId == provider.id
    val status = if (active) state.loginStatus else ""
    val busy = status == "登录中…"
    val error = status.takeIf { it.startsWith("登录失败") }.orEmpty()
    AppAlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = {
            DialogAvoidsFold()
            Text("登录${provider.name}")
        },
        text = {
            Column {
                Text(
                    "使用 music.op.wiki 的账号；没有账号请先在网站上注册。登录后可以同步、播放和修改自己的歌单；新建歌单仍在网站操作。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp).tvFieldFocusExit(),
                    label = { Text("用户名") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp).tvFieldFocusExit(),
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        keyboardType = androidx.compose.ui.text.input.KeyboardType.Password,
                    ),
                )
                if (error.isNotBlank()) {
                    Text(
                        error.removePrefix("登录失败："),
                        modifier = Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSubmit(username, password) },
                enabled = username.isNotBlank() && password.isNotBlank() && !busy,
                modifier = Modifier.tvFocusRing(CircleShape),
            ) { Text(if (busy) "登录中…" else "登录") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") }
        },
    )
}

/** 个别平台的 Cookie 有固定格式，按平台给提示；没有特殊要求的用通用说明。 */
private fun cookieHint(provider: ProviderInfo): String = when (provider.id) {
    // 整曲走网页播放器那条链路，登录态由 sp_dc 决定；没有它只能放 30 秒试听。
    "spotify" -> "粘贴 open.spotify.com 登录后的网页 Cookie（从浏览器开发者工具复制整条即可，至少要有 sp_dc）。" +
        "不登录也能搜索、看歌单和播放 30 秒试听；登录后整曲经本机 Widevine 授权播放。" +
        "走的是网页播放器的非公开接口，只用自己的账号，存在被 Spotify 限制的风险。"
    // Apple 的歌词在 /songs/{id}/lyrics 子资源上，只有带 media-user-token 才返回；
    // 商店还要和歌曲所属目录一致，中国区账号需要显式声明 storefront。
    "apple" -> "粘贴 Apple Music 网页版的 Cookie，必须包含 media-user-token，否则拿不到歌词。" +
        "多个字段用分号隔开；账号是中国区的话再加 storefront=cn，否则按美区目录检索和取歌词。"
    // 私人歌单和账号资料靠 SAPISIDHASH 鉴权，缺 SAPISID 就只剩公开内容。
    "youtubemusic" -> "粘贴 music.youtube.com 的完整 Cookie，必须包含 SAPISID 或 __Secure-3PAPISID。" +
        "不登录也能搜索、播放和看公开歌单；登录后才会出现你的私人歌单。"
    "mhub" -> "建议用用户名密码登录；这里也可以粘贴 mhub_session=... 的会话 Cookie。"
    else -> "只保存在本机，换源与 VIP 检测会使用它。留空保存等于退出登录。"
}

/** 签名器行的副标题：默认连 SodaM 公共服务，自填地址或关掉都要说清楚。 */
private fun signerSummary(state: MusicUiState): String = when {
    !state.sodaSignerEnabled -> "已关闭 · 会员整曲只会返回试听片段"
    state.sodaSignerUrl.isBlank() -> "SodaM 公共签名服务 · 会员整曲可用"
    else -> "自定义 · ${signerLabel(state.sodaSignerUrl)}"
}

private fun signerLabel(url: String): String {
    val parsed = runCatching { java.net.URI(url.trim()) }.getOrNull() ?: return url
    val host = parsed.host ?: return url
    return if (parsed.port > 0) "$host:${parsed.port}" else host
}

/**
 * 汽水签名器：协议与 sodam / libresoda / libmssdk 的 POST /sign 一致，
 * 签名器需要看到即将发出的 URL、body 和全部请求头。
 * 默认用 SodaM 的公共签名服务，也可以换成自建实例。
 */
@Composable
private fun SodaSignerDialog(
    initialUrl: String,
    initialToken: String,
    initialEnabled: Boolean,
    onSave: (String, String, Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    var enabled by remember { mutableStateOf(initialEnabled) }
    var custom by remember { mutableStateOf(initialUrl.isNotBlank()) }
    var url by remember { mutableStateOf(initialUrl) }
    var token by remember { mutableStateOf(initialToken) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            DialogAvoidsFold()
            Text("汽水播放签名器")
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SodamCredit(note = "会员整曲的逐请求签名由 SodaM 提供，点按查看项目")
                Row(
                    Modifier.fillMaxWidth().padding(top = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("启用签名器", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            if (enabled) "会员账号可播放整曲与无损音质" else "关闭后会员曲目只有公开试听片段",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = { enabled = it },
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                    )
                }
                if (enabled) {
                    Text(
                        "签名服务",
                        Modifier.padding(top = 14.dp),
                        style = MaterialTheme.typography.labelLarge,
                    )
                    ConnectedToggleGroup(
                        options = listOf(false, true),
                        selected = custom,
                        onSelect = { custom = it },
                        label = { if (it) "自定义服务" else "SodaM 公共" },
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                    if (custom) {
                        OutlinedTextField(
                            value = url,
                            onValueChange = { url = it },
                            modifier = Modifier.fillMaxWidth().padding(top = 10.dp).tvFieldFocusExit(),
                            label = { Text("签名服务地址") },
                            placeholder = { Text("http://192.168.1.10:8899/sign") },
                            singleLine = true,
                        )
                        OutlinedTextField(
                            value = token,
                            onValueChange = { token = it },
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).tvFieldFocusExit(),
                            label = { Text("Token（可选）") },
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true,
                        )
                    } else {
                        Text(
                            "SodaM 作者提供的公共实例，桌面版默认就连这一个。签名请求会带着 Cookie " +
                                "和完整请求头发过去，只在自己信任的网络环境下使用。",
                            Modifier.padding(top = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                // 选公共服务时清掉自填地址，回落到内置的 SodaM 公共签名服务
                onClick = {
                    onSave(if (custom) url else "", if (custom) token else "", enabled)
                },
                modifier = Modifier.tvFocusRing(CircleShape),
            ) { Text("保存") }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") } },
    )
}

// ======================= 存储 =======================

/** 存储：总占用大字 + 分段占用条 + 分项清除。清除缓存不影响歌单、收藏和下载，不需要二次确认。 */
@Composable
fun StorageSettingsScreen(
    cacheBytes: Long,
    downloadsBytes: Long,
    downloadsCount: Int,
    onClearCache: () -> Unit,
    onClearMatch: () -> Unit,
    cacheLimitMb: Int,
    onCacheLimit: (Int) -> Unit,
    onOpenDownloads: () -> Unit,
    actions: MusicActions,
    onBack: () -> Unit,
    embedded: Boolean = false,
) {
    val context = LocalContext.current
    var pendingImport by remember { mutableStateOf<Uri?>(null) }
    var pickerError by remember { mutableStateOf<String?>(null) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(SettingsBackup.MIME)) { uri ->
        if (uri != null) actions.exportSettingsBackup(uri)
    }
    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) pendingImport = uri
    }
    val exportSettings: () -> Unit = {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).setType(SettingsBackup.MIME)
        if (hasRealActivity(context, intent)) {
            try {
                exportPicker.launch(SettingsBackup.fileName())
            } catch (_: ActivityNotFoundException) {
                actions.exportSettingsBackupToDownload()
            }
        } else {
            // 电视盒子多半没有文件选择器：直接写到公共 Download/myMusic，和听歌统计导出一致
            actions.exportSettingsBackupToDownload()
        }
    }
    val importSettings: () -> Unit = {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
        if (!hasRealActivity(context, intent)) {
            pickerError = "这台设备没有系统文件选择器，无法导入设置备份。"
        } else {
            try {
                importPicker.launch(arrayOf("*/*"))
            } catch (_: ActivityNotFoundException) {
                pickerError = "这台设备没有系统文件选择器，无法导入设置备份。"
            }
        }
    }
    SettingsPage(SettingsSection.Storage, embedded, onBack, subtitle = "应用共占用 ${formatBytes(cacheBytes + downloadsBytes)}") {
        item(key = "usage", contentType = "storageUsage") { StorageUsageCard(cacheBytes, downloadsBytes) }
        item(key = "limitHead", contentType = "sectionHeader") { SectionLabel("播放缓存上限") }
        item(key = "limit", contentType = "cacheLimit") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ConnectedToggleGroup(
                    options = listOf(0, 128, 256, 512, 1024),
                    selected = cacheLimitMb,
                    onSelect = onCacheLimit,
                    label = { when {
                        it == 0 -> "关闭"
                        it >= 1024 -> "${it / 1024} GB"
                        else -> "$it MB"
                    } },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
                SettingsNote(
                    if (LocalAppWindow.current.isTv) "电视盒子存储空间小，默认 256 MB。超过上限时先删最久没播放的缓存；选「关闭」只在线播放。"
                    else "默认 512 MB。超过上限时先删最久没播放的缓存；调低或关闭后立即生效。",
                )
            }
        }
        item(key = "rows", contentType = "settingsGroup") {
            SegmentedGroup(Modifier.padding(top = 12.dp)) {
                ListRow(
                    title = "播放缓存",
                    index = 0,
                    count = 3,
                    onClick = null,
                    icon = Icons.Filled.History,
                    iconTone = IconTone.Tertiary,
                    summary = if (cacheLimitMb == 0) "已关闭 · 只在线播放，不写入缓存"
                    else "${formatBytes(cacheBytes)} · 清除后播放时会重新缓存",
                    showChevron = false,
                    trailing = {
                        TextButton(onClick = onClearCache, enabled = cacheBytes > 0, modifier = Modifier.tvFocusRing(CircleShape)) { Text("清除") }
                    },
                )
                ListRow(
                    title = "下载文件",
                    index = 1,
                    count = 3,
                    onClick = onOpenDownloads,
                    icon = Icons.Filled.Download,
                    iconTone = IconTone.Primary,
                    summary = "$downloadsCount 首 · ${formatBytes(downloadsBytes)}",
                    value = "管理",
                )
                ListRow(
                    title = "匹配缓存",
                    index = 2,
                    count = 3,
                    onClick = null,
                    icon = Icons.Filled.CleaningServices,
                    summary = "清除后下次换源重新匹配；拆分与手动合并不受影响",
                    showChevron = false,
                    trailing = {
                        TextButton(onClick = onClearMatch, modifier = Modifier.tvFocusRing(CircleShape)) { Text("清除") }
                    },
                )
            }
        }
        item(key = "note", contentType = "note") { SettingsNote("清除缓存不会影响歌单、收藏和下载文件。下载文件是唯一的离线音源，请在“下载”里管理。") }
        item(key = "backupHead", contentType = "sectionHeader") { SectionLabel("设置备份") }
        item(key = "backup", contentType = "settingsGroup") {
            SegmentedGroup {
                ListRow(
                    title = "导出设置",
                    index = 0,
                    count = 2,
                    onClick = exportSettings,
                    icon = Icons.Filled.FileUpload,
                    iconTone = IconTone.Tertiary,
                    summary = "把外观、播放、歌词、音源和账号登录状态等设置存成备份文件",
                    value = "导出",
                )
                ListRow(
                    title = "导入设置",
                    index = 1,
                    count = 2,
                    onClick = importSettings,
                    icon = Icons.Filled.FileDownload,
                    iconTone = IconTone.Tertiary,
                    summary = "用之前导出的备份覆盖当前设置，歌单、收藏和下载不受影响",
                    value = "导入",
                )
            }
        }
        item(key = "backupNote", contentType = "note") {
            SettingsNote("备份包含平台登录状态（Cookie），请像保管账号一样保管备份文件。同步令牌、WebDAV 密码和 AI 搜索密钥等加密凭据不在备份里。")
        }
    }
    pendingImport?.let { uri ->
        AppAlertDialog(
            onDismissRequest = { pendingImport = null },
            title = {
                DialogAvoidsFold()
                Text("导入设置备份")
            },
            text = { Text("当前设置会被备份文件整份覆盖，歌单、收藏、下载文件和本地音乐不受影响。确定导入吗？") },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingImport = null
                        actions.importSettingsBackup(uri)
                    },
                    modifier = Modifier.tvFocusRing(CircleShape),
                ) { Text("导入") }
            },
            dismissButton = {
                TextButton(onClick = { pendingImport = null }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") }
            },
        )
    }
    pickerError?.let { text ->
        AppAlertDialog(
            onDismissRequest = { pickerError = null },
            title = { Text("无法选择文件") },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = { pickerError = null }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("知道了") }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StorageUsageCard(cacheBytes: Long, downloadsBytes: Long) {
    val scheme = MaterialTheme.colorScheme
    val total = cacheBytes + downloadsBytes
    val parts = listOf(
        Triple("下载", downloadsBytes, scheme.primary),
        Triple("播放缓存", cacheBytes, scheme.tertiary),
    )
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(28.dp))
            .background(scheme.surfaceContainerHigh)
            .padding(20.dp),
    ) {
        Text("应用共占用", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        Text(formatBytes(total), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Black)
        Row(
            Modifier
                .widthIn(max = 620.dp)
                .fillMaxWidth()
                .padding(top = 12.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(8.dp)),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val visible = parts.filter { it.second > 0 }
            if (visible.isEmpty()) {
                Box(Modifier.fillMaxSize().background(scheme.surfaceVariant))
            } else {
                visible.forEach { (_, bytes, color) ->
                    // 很小的一项也留出能看见的宽度
                    Box(
                        Modifier
                            .weight(maxOf(bytes.toFloat(), total * 0.02f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(3.dp))
                            .background(color),
                    )
                }
            }
        }
        FlowRow(
            Modifier.padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            parts.forEach { (label, bytes, color) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(color))
                    Text("$label ${formatBytes(bytes)}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

// ======================= 播放上报 =======================

/**
 * 播放上报：把「听了什么、听了多久、听完了没有」回传给平台。
 * 汽水的推荐流、每日推荐、听歌模式都靠这个才有个人口味，关掉之后首页推荐会一直是通用内容。
 */
@Composable
fun ReportSettingsScreen(state: MusicUiState, actions: MusicActions, onBack: () -> Unit, embedded: Boolean = false) {
    val providers = remember { PlayReportHub.reportingProviders() }
    SettingsPage(SettingsSection.Report, embedded, onBack) {
        item(key = "switch", contentType = "switch") {
            SwitchRow(
                title = "播放上报",
                checked = state.playReportEnabled,
                onCheckedChange = actions::setPlayReportEnabled,
                index = 0,
                count = 1,
                summary = if (state.playReportEnabled) {
                    "听歌记录会回传给对应平台，推荐跟着口味走"
                } else {
                    "已关闭：不发任何播放记录，推荐只按热门内容给"
                },
                icon = Icons.Filled.Analytics,
            )
        }
        item(key = "platformsHead", contentType = "sectionHeader") { SectionLabel("会上报的平台") }
        item(key = "platforms", contentType = "platformRows") {
            Column {
                providers.forEachIndexed { index, id ->
                    ListRow(
                        title = PlayReportHub.displayName(id),
                        index = index,
                        count = providers.size,
                        onClick = null,
                        icon = Icons.Filled.CheckCircle,
                        summary = platformReportSummary(id, state),
                        showChevron = false,
                    )
                }
            }
        }
        item(key = "what", contentType = "note") {
            SettingsNote(
                "上报内容包括曲目 ID、实际播放时长（暂停不计）、是否播完，以及切歌 / 暂停 / 换队列的原因。" +
                    "汽水还会把最近听过的曲目连时长一起带在推荐请求里，服务端据此调整推荐。" +
                    "不上报用户名、Cookie、播放地址或文件内容。",
            )
        }
        item(key = "note", contentType = "note") {
            Box(Modifier.padding(top = 4.dp)) {
                InfoNote("开关只影响播放上报；搜索、取流、歌词和下载不受影响。关掉后已经发出去的记录不会撤回。")
            }
        }
    }
}

/** 平台上报的当前状态：各平台自己的说明 + 有没有登录态。 */
private fun platformReportSummary(providerId: String, state: MusicUiState): String {
    val reporter = PlayReportHub.reporter(providerId) ?: return ""
    val detail = reporter.reportSummary().ifBlank { "正在上报" }
    val login = when {
        !state.playReportEnabled -> "总开关已关闭"
        state.cookies[providerId].isNullOrBlank() -> "未登录：只按设备记录"
        else -> "已登录"
    }
    return "$detail\n$login"
}

// ======================= 开源许可 / 隐私说明 =======================

private const val LICENSE_URL = "https://github.com/mytv-android/myMusic/blob/main/LICENSE"
private const val NOTICES_URL = "https://github.com/mytv-android/myMusic/blob/main/THIRD_PARTY_NOTICES.md"
private const val GPL3_URL = "https://www.gnu.org/licenses/gpl-3.0.html"

/** MIT 许可的条款正文（版权行之后的部分）。 */
private const val MIT_PERMISSION =
    "Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated " +
        "documentation files (the \"Software\"), to deal in the Software without restriction, including without limitation " +
        "the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to " +
        "permit persons to whom the Software is furnished to do so, subject to the following conditions:\n\n" +
        "The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.\n\n" +
        "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO " +
        "THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE " +
        "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, " +
        "TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE."

/** 移植的 MIT 歌词动画模组：MIT 要求随副本附上版权行和许可原文，这里原样给出。 */
private const val FOLIA_MIT_NOTICE =
    "Copyright (c) 2026 baiyangmuzz（miside-drop）\n" +
        "Copyright (c) 2026 pomepii（wave-light、vinyl-disc）\n" +
        "Copyright (c) 2026 w0w1w2（stardrift）\n" +
        "Copyright (c) 2026 LingShiQwQ（bpm-style-director）\n\n" + MIT_PERMISSION



@Composable
fun LicensesScreen(onBack: () -> Unit, embedded: Boolean = false) {
    val openUri = rememberOpenUri()
    val thirdParty = listOf(
        "music-lib" to "平台能力来源。当前纳入 commit 90b2942，保留 Go 源码用于移植参考与许可证说明。",
        "music-lib / Kotlin 移植" to "使用 OkHttp、原生加密工具与 Kotlin 实现，不引入 GoMobile、AAR 或额外后端。",
        "music-lib / Spotify" to "Spotify 平台的匿名 Web Player 检索、公开嵌入与榜单镜像兜底、Web API 客户端凭据流程均移植自 music-lib 的 spotify 包（AGPL-3.0）。",
        "MySpotify / Spotify 整曲" to "登录态 Web Player 取加密 HLS、Widevine 授权端点与请求头、按 init 段判定 cenc/cbcs 均对照 MySpotify 的 media.go / account.go 实现（AGPL-3.0）；解码与密钥始终由设备自带的 CDM 处理。",
        "music-lib / 音质阶梯" to "各平台的可选音质档位、码率标签与「不静默降档」判定移植自 music-lib 的 model/quality.go 与各平台 quality.go（AGPL-3.0）。",
        "SodaM / libresoda" to "汽水签名服务协议（POST /sign、GET /config、x-helios / x-medusa）、取流链路与加密流解密逻辑的来源（AGPL-3.0）。应用默认连接 SodaM 的公共签名服务，可在设置里换成自建实例。",
        "MHub / music.op.wiki" to "YouTube Music 的音频准备接口来源：MHub 公开实例（AGPL-3.0）。应用只调用它的 HTTP API，不打包其代码；音频由服务端逐首准备，客户端按它的限流要求串行请求。",
        "AndroidX、Media3、Coil、Room、WorkManager" to "均按其 Apache-2.0 或对应开源许可使用；完整列表随应用和仓库提供。",
        "二维码生成" to "扫码登录的二维码按 Nayuki QR Code generator（MIT）的算法在本机生成。",
        "LX Music / QuickJS" to "自定义音源使用落雪音乐移动版的自定义源协议适配层（Apache-2.0）与 QuickJS Wrapper 2.4.0（Apache-2.0）。pdone 音源合集仅作为导入入口，应用不内置其中的脚本。",
        "MaterialKolor、Haze" to "动态配色（MIT）与模糊效果（Apache-2.0）。",
        "Lyricon / 词幕" to "使用官方 Provider / Subscriber SDK 0.1.70 与本机词幕服务互通歌曲、歌词和播放状态（Apache-2.0）。",
        "SuperLyric" to "使用官方 SuperLyricApi 4.0 将当前歌曲、逐行 / 逐字歌词、翻译和罗马音发布到本机 SuperLyric 服务（LGPL-2.1-or-later）。",
        "YesPlayMusic" to "歌词背景“律动”的分频段自适应增益与频谱通量鼓点检测参考其 MIT 实现；音频分析改由本机 ExoPlayer PCM 完成。",
        "Roboto Flex 字体" to "拉丁字母和数字使用 Roboto Flex（SIL Open Font License 1.1），应用内为只含字重轴和拉丁字符的子集。",
        "folia-major（Folia）" to "全屏歌词动画的模式接口照 Folium v1.x 文档设计；虹光、52Hz 移植自它的官方样例模组；队列和歌单的海报墙参考它的 Lattice 版块布局。均为 AGPL-3.0。",
        "Folia 社区歌词动画模组" to "巨幕、跳一跳移植自 tumuyan 的 cinerama 1.0.0、visualizer-jump 1.2.0（AGPL-3.0）；" +
            "MiSide 掉落、动感波光、黑胶唱片、星潮·银河分别移植自 miside-drop、wave-light、vinyl-disc、stardrift（MIT），" +
            "“按速度”换动画的思路来自 bpm-style-director（MIT）。全部用 Kotlin 原生重写，不运行、也不打包原模组的代码和素材。",
        "Rush（shub39）" to "歌词动画“Rush”照 Rush 7.5.3 的歌词页用 Kotlin 改写：封面取色底、左对齐大字、景深模糊、逐字羽化扫光、间奏三点、六种背景（流光是网格渐变）和横屏的封面栏。" +
            "GPL-3.0-or-later，与本应用的 AGPL-3.0 代码按两份许可的第 13 条组合分发。不打包它的字体和图标。",
        "AMLL（amll-dev）" to "歌词动画“AMLL”照 AMLL core 0.7.2 的歌词播放器和网格背景用 Kotlin 改写：一句推一句的错峰、景深模糊、逐字扫光和上浮、" +
            "长音强调、和声与对唱、间奏三点和封面网格；换句的时机、曲线和位置按 Apple Music 实测调过。AGPL-3.0。不运行、也不打包它的脚本、着色器和素材。",
    )
    SettingsPage(SettingsSection.Licenses, embedded, onBack) {
        item(key = "app", contentType = "licenseCard") {
            TextCard(
                title = "GNU Affero General Public License v3.0",
                body = "myMusic 的应用代码与移植的平台层均以 AGPL-3.0 发布。",
                index = 0,
                count = 1,
                footer = {
                    TextButton(onClick = { openUri(LICENSE_URL) }, modifier = Modifier.tvFocusRing(CircleShape)) {
                        Text("查看完整文本")
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                    }
                },
            )
        }
        item(key = "thirdHead", contentType = "sectionHeader") { SectionLabel("上游与第三方") }
        itemsIndexed(
            thirdParty,
            key = { _, item -> "license:${item.first}" },
            contentType = { _, _ -> "license" },
        ) { index, (title, body) ->
            TextCard(title, body, index, thirdParty.size)
        }
        item(key = "gplHead", contentType = "sectionHeader") { SectionLabel("GPL-3.0 许可") }
        item(key = "gpl", contentType = "licenseCard") {
            TextCard(
                title = "GNU General Public License v3.0（Rush 歌词样式）",
                body = "Copyright (C) 2026 Shubham Gorai。改写的文件保留原文件头和版权行，注明修改内容和日期，按 GPL 第 3 版或更新版本分发。",
                index = 0,
                count = 1,
                footer = {
                    TextButton(onClick = { openUri(GPL3_URL) }, modifier = Modifier.tvFocusRing(CircleShape)) {
                        Text("查看完整文本")
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                    }
                },
            )
        }
        item(key = "mitHead", contentType = "sectionHeader") { SectionLabel("MIT 许可原文") }
        item(key = "mit", contentType = "licenseCard") {
            TextCard(
                title = "MIT License（MiSide 掉落、动感波光、黑胶唱片、星潮·银河、按速度）",
                body = FOLIA_MIT_NOTICE,
                index = 0,
                count = 1,
                footer = {
                    TextButton(onClick = { openUri(NOTICES_URL) }, modifier = Modifier.tvFocusRing(CircleShape)) {
                        Text("查看完整第三方声明")
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, null, Modifier.size(18.dp))
                    }
                },
            )
        }
        item(key = "note", contentType = "note") {
            Box(Modifier.padding(top = 16.dp)) {
                InfoNote("如果二次分发，请保留许可证、版权声明与修改说明，并遵守 AGPL-3.0 的源码提供义务。")
            }
        }
    }
}

@Composable
fun PrivacyScreen(onBack: () -> Unit, embedded: Boolean = false) {
    val blocks = listOf(
        "留在本机" to "最近播放、下载文件、播放进度和匹配缓存只保存在设备上。同步令牌和 WebDAV 密码使用 Android Keystore 加密，只保存在本机。",
        "本地音乐" to "扫描只读音频文件，不读图片和视频，也不改动文件本身；封面缓存和扫描记录只存在本机，匹配结果也只存在本机，除非这首歌加进了已同步的歌单或喜欢（见下）。自动匹配时，有标签的歌把歌名和歌手发给已启用平台的搜索；没有标签的截取 3 秒、降到 8 kHz 单声道算成指纹，只把指纹发给网易云音乐的听歌识曲，音频本身不离开设备。加进已同步歌单或喜欢的本地歌，同步文件里只有这些：歌名、歌手、专辑、时长、文件名、文件指纹、文件所在设备的名字、云端副本的位置和匹配结果（匹配到哪个平台的哪首歌）。不包含文件路径、音频、歌词和封面图片，也不包含播放地址和 WebDAV 密码。音频文件只在你点了上传时才会传出去：选网易云盘就传到你自己的网易云盘，选 WebDAV 就传到你自己的服务器；传的是原文件，默认只在 Wi-Fi 下传。把只在本机的歌加进已同步的歌单时只会提醒一句，从不自动上传。QQ 音乐云盘只读取列表、播放已匹配的歌，不会往里上传。",
        "歌词背景音频分析" to "“律动”只分析 ExoPlayer 已解码、正在输出的 PCM，不读取麦克风，不申请录音权限，也不保存或上传音频及频谱。暂停或离开播放页后停止分析。",
        "词幕歌词互通" to "“发送歌词到词幕”默认开启，把当前歌曲名、歌手、歌词和播放进度通过本机的词幕核心服务提供给其他应用；不包含音频、Cookie、令牌或播放地址。“接收其他播放器歌词”默认关闭，开启后只在本机显示词幕收到的歌曲和歌词。两项均可在设置 › 播放页关闭，数据不经 myMusic 服务器。",
        "写入你选择的云端" to "启用同步后，自建歌单、收藏、平台账号 Cookie 和音乐服务器凭据会写入你的 GitHub Gist、Gitee 代码片段或 WebDAV 目录。这些内容以明文保存，请勿公开文件链接或共享该目录；同步文件不包含同步令牌、WebDAV 密码、服务器证书指纹、播放地址和下载文件。选 WebDAV 时，同步文件写在你的 WebDAV 目录里；WebDAV 密码只存在本机，不进同步文件。",
        "网络请求" to "应用直接请求音乐平台上游接口、更新清单、同步服务和你配置的音乐服务器，没有 myMusic 自建中转服务器。音乐服务器的地址、用户名和凭据只发给对应服务器。汽水播放签名器默认使用 SodaM 的公共签名服务（可在设置里关闭或换成自建实例），会员整曲的取流请求会带着 Cookie 和完整请求头发给该服务。YouTube Music 直连 YouTube 取流；使用 music.op.wiki 音源时，搜索和音频由这个第三方服务提供，取流只发送歌曲 ID，不发送 Cookie。用 music.op.wiki 账号登录时，用户名和密码只发给它，本机只保存会话 Cookie。第三方仍会看到其服务所需的常规请求信息。扫码登录的二维码在本机生成。",
        "自定义音源" to "只有你主动导入时才会运行落雪自定义音源脚本。脚本保存在本机，不随音乐库同步；它可以通过自己的接口访问网络，并会收到待播放歌曲的歌名、歌手、平台歌曲 ID、时长和封面等取流所需信息，但不会收到 myMusic 保存的平台 Cookie。在线更新会重新下载原地址的脚本；删除音源会删除本机脚本。请只导入信任的脚本。",
        "播放上报" to "开启“播放上报”（设置 › 播放上报，默认开）后，正在播放的曲目 ID、实际播放时长（暂停不计）、是否播完，以及切歌 / 暂停 / 换队列的原因会回传给该曲目所属的平台，用来让推荐流跟上你的口味；汽水还会把最近听过的曲目连时长一起带在推荐请求里。接入的平台有汽水音乐、网易云音乐、QQ音乐、酷我音乐和千千音乐；咪咕与 JOOX 公开面上没有可实现的上报接口。上报不带用户名、Cookie、播放地址或文件内容。关掉开关后一个请求都不发，已经发出去的服务端记录不会撤回。",
        "诊断信息" to "复制诊断只包含版本、设备型号、Android 版本、启用平台和最近错误；不包含 Cookie、令牌或完整播放 URL。",
    )
    SettingsPage(SettingsSection.Privacy, embedded, onBack) {
        itemsIndexed(
            blocks,
            key = { _, item -> "privacy:${item.first}" },
            contentType = { _, _ -> "privacy" },
        ) { index, (title, body) ->
            TextCard(title, body, index, blocks.size, titleColor = MaterialTheme.colorScheme.primary)
        }
        item(key = "note", contentType = "note") {
            Box(Modifier.padding(top = 16.dp)) {
                InfoNote("退出平台账号或断开同步会清除对应的本机凭据；卸载应用会删除应用目录内的所有本地数据。")
            }
        }
    }
}
