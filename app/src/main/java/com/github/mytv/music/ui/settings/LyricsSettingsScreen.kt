package com.github.mytv.music.ui.settings

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Switch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.stateDescription
import com.github.mytv.music.data.TvTransportAlign
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.github.mytv.music.data.CoverShapeChoice
import com.github.mytv.music.data.FloatingLyricsAlignment
import com.github.mytv.music.data.FloatingLyricsStyle
import com.github.mytv.music.data.LyricSubline
import com.github.mytv.music.data.LyricsBackgroundMode
import com.github.mytv.music.data.MiniPlayerTarget
import com.github.mytv.music.data.NotificationLyricsMode
import com.github.mytv.music.data.RHYTHM_OFFSET_MAX_MS
import com.github.mytv.music.data.RhythmIntensity
import com.github.mytv.music.data.StageBackdropStyle
import com.github.mytv.music.data.TabletopTop
import com.github.mytv.music.data.TvDockAction
import com.github.mytv.music.data.TvDockPrefs
import com.github.mytv.music.data.TvNowPlaying
import com.github.mytv.music.data.TvProgressStyle
import com.github.mytv.music.lyricon.LyriconSubscriptionState
import com.github.mytv.music.overlay.FLOATING_LYRICS_ALPHA_RANGE
import com.github.mytv.music.overlay.FLOATING_LYRICS_WIDTH_RANGE
import com.github.mytv.music.overlay.FloatingLyricsService
import com.github.mytv.music.overlay.clampFloatingLyricsFontScale
import com.github.mytv.music.overlay.floatingLyricsPrimaryTextSize
import com.github.mytv.music.overlay.floatingLyricsSecondaryTextSize
import com.github.mytv.music.overlay.floatingLyricsSublines
import com.github.mytv.music.overlay.floatingLyricsTextColor
import com.github.mytv.music.overlay.floatingLyricsCoverSeed
import com.github.mytv.music.overlay.floatingLyricsCoverTextColor
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.components.ConnectedToggleGroup
import com.github.mytv.music.ui.components.FilledTonalIconButton
import com.github.mytv.music.ui.components.ListRow
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.SegmentedGroup
import com.github.mytv.music.ui.components.SwitchRow
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.TvFocusFill
import com.github.mytv.music.ui.components.segmentShape
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.SystemScriptConverter
import com.github.mytv.music.ui.player.LYRIC_FONT_FALLBACK
import com.github.mytv.music.ui.player.LYRIC_FONT_PRIMARY
import com.github.mytv.music.ui.player.label
import com.github.mytv.music.ui.player.polygon
import com.github.mytv.music.ui.player.rhythmDebugAvailable
import com.github.mytv.music.ui.player.stage.AnimationSheet
import com.github.mytv.music.ui.player.stage.ColorPickerSheet
import com.github.mytv.music.ui.player.stage.NomandBackdropSettings
import com.github.mytv.music.ui.player.stage.backdropLabel
import com.github.mytv.music.ui.player.stage.label
import com.github.mytv.music.ui.player.stage.modeOf
import com.github.mytv.music.ui.player.stage.rememberAnimationDraft
import com.github.mytv.music.ui.theme.PlayerTheme
import com.github.mytv.music.ui.theme.isTelevision
import kotlin.math.roundToInt

internal val LyricsBackgroundMode.label: String
    get() = when (this) {
        LyricsBackgroundMode.Off -> "关闭"
        LyricsBackgroundMode.Ambient -> "动态"
        LyricsBackgroundMode.Reactive -> "律动"
    }

internal val RhythmIntensity.label: String
    get() = when (this) {
        RhythmIntensity.Soft -> "柔和"
        RhythmIntensity.Standard -> "标准"
        RhythmIntensity.Strong -> "强烈"
    }

internal val TvProgressStyle.label: String
    get() = when (this) {
        TvProgressStyle.Flush -> "贴底"
        TvProgressStyle.Float -> "悬浮"
        TvProgressStyle.Hidden -> "隐藏"
    }

internal val TvNowPlaying.label: String
    get() = when (this) {
        TvNowPlaying.Always -> "一直"
        TvNowPlaying.Auto -> "自动"
        TvNowPlaying.Never -> "不显示"
    }

internal val TabletopTop.label: String
    get() = when (this) {
        TabletopTop.Lyrics -> "歌词"
        TabletopTop.Cover -> "封面"
        TabletopTop.Clock -> "时钟"
    }

internal val LyricSubline.label: String
    get() = when (this) {
        LyricSubline.Translation -> "翻译"
        LyricSubline.Romanization -> "罗马音"
        LyricSubline.Both -> "都显示"
    }

internal val MiniPlayerTarget.label: String
    get() = when (this) {
        MiniPlayerTarget.Player -> "播放页"
        MiniPlayerTarget.PosterWall -> "海报墙"
    }

internal val NotificationLyricsMode.label: String
    get() = when (this) {
        NotificationLyricsMode.Off -> "关闭"
        NotificationLyricsMode.ReplaceTitle -> "替换歌名"
        NotificationLyricsMode.ReplaceArtist -> "替换歌手名"
        NotificationLyricsMode.Bluetooth -> "蓝牙歌词"
    }

/**
 * 设置 → 播放页（枚举仍叫 Lyrics）：封面形状、歌词背景、歌词动画和歌词文字、系统媒体条歌词、律动强度和跟拍校准、
 * 点按迷你播放器打开什么；折叠屏展开时加桌面姿态上半屏放什么，电视上再加环境模式时钟。都只存在本机，改了立即生效。
 */
@Composable
internal fun LyricsSettingsScreen(
    state: MusicUiState,
    actions: MusicActions,
    lyricon: LyriconSubscriptionState,
    onBack: () -> Unit,
    embedded: Boolean = false,
) {
    val window = LocalAppWindow.current
    val mode = state.lyricsBackground
    val debuggable = rhythmDebugAvailable()
    var animationOpen by rememberSaveable { mutableStateOf(false) }
    var addRemoteShortcutOpen by rememberSaveable { mutableStateOf(false) }
    val animationDraft = rememberAnimationDraft(animationOpen, state.lyricStage)
    val context = LocalContext.current
    val television = remember(context) { context.isTelevision() }
    var overlayGranted by remember { mutableStateOf(FloatingLyricsService.hasPermission(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        overlayGranted = FloatingLyricsService.hasPermission(context)
    }
    val overlayPermissionPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        overlayGranted = FloatingLyricsService.hasPermission(context)
        actions.setFloatingLyricsEnabled(true)
    }
    /** 桌面歌词取色面板在改哪一行：当前句 / 副行；null 表示面板没开。 */
    var floatingColorTarget by remember { mutableStateOf<FloatingLyricsColorTarget?>(null) }
    val primaryFontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) actions.importLyricFont(LYRIC_FONT_PRIMARY, uri)
    }
    val fallbackFontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) actions.importLyricFont(LYRIC_FONT_FALLBACK, uri)
    }
    if (animationDraft != null) {
        // 和全屏歌词页右上角 ✦ 打开的是同一个面板，套播放页的深色配色；这里没有“这首歌”和舞台，设置区顶上放大预览
        PlayerTheme {
            AnimationSheet(
                saved = state.lyricStage,
                draft = animationDraft,
                song = state.current,
                songRow = null,
                stageBeside = false,
                actions = actions,
                onApplied = {},
                onDismiss = { animationOpen = false },
            )
        }
    }
    val stage = state.lyricStage
    val text = state.lyricText
    val floatingCoverColor = floatingLyricsCoverSeed(
        state.floatingLyricsStyle.followCoverColor,
        state.coverSeed,
        state.coverSeedUrl,
        state.current?.cover.orEmpty(),
    )?.let(::floatingLyricsCoverTextColor)
    // 桌面歌词取色：复用全屏歌词动画面板那个取色器（HCT 三条轨道 + 十六进制），这里只改固定色
    floatingColorTarget?.let { target ->
        val primary = target == FloatingLyricsColorTarget.Text
        val current = if (primary) state.floatingLyricsStyle.textColor else state.floatingLyricsStyle.secondaryColor
        ColorPickerSheet(
            title = if (primary) "当前句颜色" else "副行颜色",
            subtitle = "桌面歌词 · 改完悬浮窗立刻跟着变",
            initial = Color(current),
            background = Color.Transparent,
            text = Color(current),
            editingText = true,
            pairs = false,
            coverSwatches = emptyList(),
            recent = emptyList(),
            stageBeside = false,
            chromeHint = false,
            onChange = { picked ->
                if (primary) actions.setFloatingLyricsColor(textColor = picked.toArgb())
                else actions.setFloatingLyricsColor(secondaryColor = picked.toArgb())
            },
            onAutoText = {},
            onDone = { floatingColorTarget = null },
            onCancel = { floatingColorTarget = null },
        )
    }
    SettingsPage(SettingsSection.Lyrics, embedded, onBack) {
        item(key = "shapeHead", contentType = "sectionHeader") { SectionLabel("封面形状") }
        item(key = "shapes", contentType = "coverShapes") {
            CoverShapePicker(
                selected = state.coverShape,
                cover = state.current?.cover.orEmpty(),
                tv = window.isTv,
                onSelect = actions::setCoverShape,
            )
        }
        item(key = "shapeNote", contentType = "note") {
            SettingsNote("随机：每次切歌换一种，不和上一首重复。选了具体形状后所有歌都用它。暂停时都会变成圆角方形。")
        }
        item(key = "backgroundHead", contentType = "sectionHeader") { SectionLabel("显示歌词背景") }
        item(key = "background", contentType = "lyricsOptions") {
            Column {
                ConnectedToggleGroup(
                    options = LyricsBackgroundMode.entries,
                    selected = mode,
                    onSelect = actions::setLyricsBackground,
                    label = { it.label },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
                SettingsNote(
                    when (mode) {
                        LyricsBackgroundMode.Off -> "播放页使用纯色背景，封面和歌词内容不受影响。"
                        LyricsBackgroundMode.Ambient -> "取自封面颜色的几团光在背景里缓慢漂移，不随音乐变化。"
                        LyricsBackgroundMode.Reactive -> "段落的强弱调节光团的流速和光量；听得出拍子时，光晕、封面和流光按拍子律动，和你听到的声音对齐。整屏不会跟着鼓点闪白。"
                    },
                )
            }
        }
        item(key = "stageHead", contentType = "sectionHeader") { SectionLabel("歌词动画") }
        item(key = "stage", contentType = "lyricStage") {
            SegmentedGroup {
                ListRow(
                    title = "全屏歌词动画",
                    index = 0,
                    count = 3,
                    onClick = { animationOpen = true },
                    summary = "只在全屏歌词页生效",
                    value = stage.modeOf(stage.visualizer).label,
                )
                ListRow(
                    title = "每首歌换动画",
                    index = 1,
                    count = 3,
                    onClick = { animationOpen = true },
                    value = stage.auto.label,
                )
                SwitchRow(
                    title = "频谱",
                    checked = stage.spectrum,
                    onCheckedChange = { on -> actions.setLyricStage { it.copy(spectrum = on) } },
                    index = 2,
                    count = 3,
                )
            }
        }
        item(key = "stageNote", contentType = "note") {
            SettingsNote("全屏歌词页右上角的 ✦ 打开的是同一个面板。")
        }
        item(key = "stageBackdropHead", contentType = "sectionHeader") { SectionLabel("动画背景") }
        item(key = "stageBackdrop", contentType = "toggleGroup") {
            ConnectedToggleGroup(
                options = StageBackdropStyle.entries,
                selected = stage.backdrop,
                onSelect = { style -> actions.setLyricStage { p -> p.copy(backdrop = style) } },
                label = { it.backdropLabel },
                modifier = Modifier.widthIn(max = 560.dp).fillMaxWidth(),
            )
        }
        if (stage.backdrop == StageBackdropStyle.Nomand) {
            item(key = "nomandSettings", contentType = "toggleGroup") {
                NomandBackdropSettings(
                    prefs = stage.nomand,
                    onChange = { prefs -> actions.setLyricStage { p -> p.copy(nomand = prefs) } },
                    modifier = Modifier.widthIn(max = 560.dp),
                )
            }
        }
        item(key = "textHead", contentType = "sectionHeader") { SectionLabel("歌词文字") }
        item(key = "text", contentType = "lyricText") {
            SegmentedGroup {
                SwitchRow(
                    title = "拆分单行双语",
                    checked = text.splitBilingual,
                    onCheckedChange = { on -> actions.setLyricText { it.copy(splitBilingual = on) } },
                    index = 0,
                    count = 3,
                    summary = "“原文 / 译文”写在同一行的歌词，拆成原文和翻译",
                )
                SwitchRow(
                    title = "简体转繁体",
                    checked = text.traditional && SystemScriptConverter.traditionalAvailable,
                    onCheckedChange = { on -> actions.setLyricText { it.copy(traditional = on) } },
                    index = 1,
                    count = 3,
                    summary = if (SystemScriptConverter.traditionalAvailable) "逐字转换，个别字转不准" else "需要 Android 10 及以上",
                    enabled = SystemScriptConverter.traditionalAvailable,
                )
                SwitchRow(
                    title = "没有罗马音时自动转写",
                    checked = text.autoRomanize && SystemScriptConverter.romanizeAvailable,
                    onCheckedChange = { on -> actions.setLyricText { it.copy(autoRomanize = on) } },
                    index = 2,
                    count = 3,
                    summary = if (SystemScriptConverter.romanizeAvailable) "只转韩文、假名和西里尔字母，汉字不转" else "需要 Android 10 及以上",
                    enabled = SystemScriptConverter.romanizeAvailable,
                )
            }
        }
        item(key = "fontHead", contentType = "sectionHeader") { SectionLabel("歌词字体") }
        item(key = "fonts", contentType = "lyricFonts") {
            SegmentedGroup {
                ListRow(
                    title = "首选字体",
                    index = 0,
                    count = 2,
                    onClick = { primaryFontPicker.launch(arrayOf("*/*")) },
                    summary = "中文、英文或主要使用的字体",
                    value = state.lyricFonts.primaryName.ifBlank { "系统默认" },
                    trailing = if (state.lyricFonts.primaryName.isBlank()) null else {
                        { TextButton(onClick = { actions.clearLyricFont(LYRIC_FONT_PRIMARY) }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("移除") } }
                    },
                )
                ListRow(
                    title = "缺字回退字体",
                    index = 1,
                    count = 2,
                    onClick = { fallbackFontPicker.launch(arrayOf("*/*")) },
                    summary = if (state.lyricFonts.primaryName.isBlank()) "先导入首选字体；缺字时再试这个字体，最后回退系统" else "首选字体缺字时先试这个字体，最后回退系统",
                    value = state.lyricFonts.fallbackName.ifBlank { "未设置" },
                    trailing = if (state.lyricFonts.fallbackName.isBlank()) null else {
                        { TextButton(onClick = { actions.clearLyricFont(LYRIC_FONT_FALLBACK) }, modifier = Modifier.tvFocusRing(CircleShape)) { Text("移除") } }
                    },
                )
            }
        }
        item(key = "fontNote", contentType = "note") {
            SettingsNote("支持 TTF、OTF、TTC、OTC，单个文件不超过 128 MB；字体只保存在本机并用于播放页歌词、桌面歌词与动画预览。Android 10 及以上完整支持逐字回退，旧版本个别动画仅使用首选字体。")
        }
        item(key = "sublineHead", contentType = "sectionHeader") { SectionLabel("歌词下面那一行") }
        item(key = "subline", contentType = "toggleGroup") {
            ConnectedToggleGroup(
                options = LyricSubline.entries,
                selected = stage.subline,
                onSelect = { value -> actions.setLyricStage { it.copy(subline = value) } },
                label = { it.label },
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            )
        }
        item(key = "textNote", contentType = "note") {
            SettingsNote("前三项对全屏歌词页、系统媒体播放条、桌面小组件、海报墙和词幕都生效；最后一项只影响播放页和词幕。歌词没有罗马音时，选“罗马音”显示翻译。")
        }
        item(key = "notificationHead", contentType = "sectionHeader") { SectionLabel("系统媒体播放条") }
        item(key = "notification", contentType = "toggleGroup") {
            ConnectedToggleGroup(
                options = NotificationLyricsMode.entries,
                selected = state.notificationLyricsMode,
                onSelect = actions::setNotificationLyricsMode,
                label = { it.label },
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            )
        }
        item(key = "notificationNote", contentType = "note") {
            SettingsNote("系统通知、锁屏和车载蓝牙媒体画面只显示歌名与歌手两行。选择把当前歌词替换到哪一行；歌词不同步时保留原始歌名和歌手。选「蓝牙歌词」时，只有媒体实际走蓝牙音频才把歌名换成当前歌词，歌手行保留“歌名 - 歌手”；蓝牙只是连着、声音仍从手机出来时不改标题，断开蓝牙或切回手机后恢复原样。连着蓝牙时手机的通知和锁屏也会显示这句歌词。")
        }
        if (!television) {
            item(key = "floatingHead", contentType = "sectionHeader") { SectionLabel("桌面歌词（悬浮窗）") }
            item(key = "floatingLyrics", contentType = "switch") {
                SwitchRow(
                    title = "显示桌面歌词",
                    checked = state.floatingLyricsEnabled && overlayGranted,
                    onCheckedChange = { enabled ->
                        if (enabled && !overlayGranted) {
                            runCatching { overlayPermissionPicker.launch(FloatingLyricsService.permissionIntent(context)) }
                                .onFailure { actions.setFloatingLyricsEnabled(true) }
                        } else {
                            actions.setFloatingLyricsEnabled(enabled)
                        }
                    },
                    index = 0,
                    count = 2,
                    summary = if (overlayGranted) {
                        "点一下显示播放 / 暂停、下一首、锁定和关闭。"
                    } else {
                        "需要“显示在其他应用上层”权限；打开时会先跳转到系统授权页面。"
                    },
                )
                SwitchRow(
                    title = "锁定桌面歌词",
                    checked = state.floatingLyricsLocked,
                    onCheckedChange = actions::setFloatingLyricsLocked,
                    index = 1,
                    count = 2,
                    summary = "锁定后不能拖动或点按，触摸会穿透到下方应用；可从播放页更多菜单或系统媒体卡片解锁。",
                    enabled = state.floatingLyricsEnabled && overlayGranted,
                )
            }
            item(key = "floatingNote", contentType = "note") {
                SettingsNote("点一下歌词显示按钮，再点歌词返回 myMusic；按钮几秒后自动隐藏。拖动调整位置并自动记住，撤掉系统权限后歌词会隐藏。")
            }
            // 颜色和字号只对手机、平板的悬浮窗有意义；电视上这一组整段不显示（上面 !television 里）
            item(key = "floatingFollowCover", contentType = "switch") {
                SwitchRow(
                    title = "当前句跟随封面取色",
                    checked = state.floatingLyricsStyle.followCoverColor,
                    onCheckedChange = actions::setFloatingLyricsFollowCoverColor,
                    index = 0,
                    count = 1,
                    summary = "根据当前封面调整当前句颜色；无封面或取色失败时使用固定色。",
                )
            }
            item(key = "floatingStyle", contentType = "settingRow") {
                SegmentedGroup {
                    ListRow(
                        title = "当前句颜色",
                        index = 0,
                        count = 2,
                        onClick = { floatingColorTarget = FloatingLyricsColorTarget.Text },
                        icon = Icons.Filled.Palette,
                        summary = if (state.floatingLyricsStyle.followCoverColor) "跟随封面时作为兜底色" else "大字那一行的文字颜色",
                        trailing = { FloatingColorSwatch(floatingCoverColor ?: state.floatingLyricsStyle.textColor) },
                    )
                    ListRow(
                        title = "副行颜色",
                        index = 1,
                        count = 2,
                        onClick = { floatingColorTarget = FloatingLyricsColorTarget.Secondary },
                        icon = Icons.Filled.Palette,
                        summary = "翻译、音译、下一句或歌手名的文字颜色",
                        trailing = { FloatingColorSwatch(state.floatingLyricsStyle.secondaryColor) },
                    )
                }
            }
            val floating = state.floatingLyricsStyle
            item(key = "floatingPreview", contentType = "floatingPreview") {
                FloatingLyricsPreview(floating)
            }
            item(key = "floatingWidth", contentType = "rhythmOffset") {
                val width = floating.widthPercent.coerceIn(FLOATING_LYRICS_WIDTH_RANGE)
                FloatingLyricsAdjustmentRow("宽度 $width%", "宽度") { step ->
                    actions.setFloatingLyricsStyle {
                        val value = it.widthPercent.coerceIn(FLOATING_LYRICS_WIDTH_RANGE)
                        it.copy(widthPercent = if (step == 0) 90 else (value + 5 * step).coerceIn(FLOATING_LYRICS_WIDTH_RANGE))
                    }
                }
            }
            item(key = "floatingAlignment", contentType = "toggleGroup") {
                ConnectedToggleGroup(
                    options = FloatingLyricsAlignment.entries,
                    selected = floating.alignment,
                    onSelect = { alignment -> actions.setFloatingLyricsStyle { it.copy(alignment = alignment) } },
                    label = { it.label },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
            }
            item(key = "floatingFont", contentType = "rhythmOffset") {
                FloatingLyricsAdjustmentRow("字号 ${floatingLyricsFontScaleLabel(floating.fontScale)}", "字号") { step ->
                    actions.setFloatingLyricsStyle {
                        it.copy(fontScale = if (step == 0) 1f else clampFloatingLyricsFontScale(it.fontScale + 0.1f * step))
                    }
                }
            }
            item(key = "floatingAlpha", contentType = "rhythmOffset") {
                val alpha = floating.textAlpha.coerceIn(FLOATING_LYRICS_ALPHA_RANGE)
                FloatingLyricsAdjustmentRow("文字不透明度 $alpha%", "文字不透明度") { step ->
                    actions.setFloatingLyricsStyle {
                        val value = it.textAlpha.coerceIn(FLOATING_LYRICS_ALPHA_RANGE)
                        it.copy(textAlpha = if (step == 0) 100 else (value + 10 * step).coerceIn(FLOATING_LYRICS_ALPHA_RANGE))
                    }
                }
            }
            item(key = "floatingBackground", contentType = "settingRow") {
                SwitchRow(
                    title = "显示背景",
                    checked = floating.background,
                    onCheckedChange = { value -> actions.setFloatingLyricsStyle { it.copy(background = value) } },
                    index = 0,
                    count = 1,
                    summary = "半透明壁纸或亮色画面上也能看清歌词。",
                )
            }
            item(key = "floatingPrimaryLines", contentType = "settingRow") {
                SwitchRow(
                    title = "长句双行显示",
                    checked = floating.primaryMaxLines >= 2,
                    onCheckedChange = { value ->
                        actions.setFloatingLyricsStyle { it.copy(primaryMaxLines = if (value) 2 else 1) }
                    },
                    index = 0,
                    count = 1,
                    summary = "只影响当前句；关闭时超长句末尾省略。",
                )
            }
            item(key = "floatingSubline", contentType = "settingRow") {
                SegmentedGroup {
                    SwitchRow(
                        title = "显示翻译",
                        checked = floating.showTranslation,
                        onCheckedChange = { value -> actions.setFloatingLyricsStyle { it.copy(showTranslation = value) } },
                        index = 0,
                        count = 3,
                        summary = "外语歌的译文跟在主行下面。",
                    )
                    SwitchRow(
                        title = "显示罗马音",
                        checked = floating.showRomanization,
                        onCheckedChange = { value -> actions.setFloatingLyricsStyle { it.copy(showRomanization = value) } },
                        index = 1,
                        count = 3,
                        summary = "没有罗马音时自动跳过。",
                    )
                    SwitchRow(
                        title = "显示下一句",
                        checked = floating.showNextLine,
                        onCheckedChange = { value -> actions.setFloatingLyricsStyle { it.copy(showNextLine = value) } },
                        index = 2,
                        count = 3,
                        summary = "和翻译、音译按顺序取，受下方条数限制。",
                    )
                }
            }
            item(key = "floatingEffects", contentType = "settingRow") {
                SegmentedGroup {
                    SwitchRow(
                        title = "显示两条副行",
                        checked = floating.twoSublines,
                        onCheckedChange = { value -> actions.setFloatingLyricsStyle { it.copy(twoSublines = value) } },
                        index = 0,
                        count = 3,
                        summary = "按翻译、音译、下一句的顺序显示，最多两条。",
                    )
                    SwitchRow(
                        title = "逐字高亮",
                        checked = floating.karaoke,
                        onCheckedChange = { value -> actions.setFloatingLyricsStyle { it.copy(karaoke = value) } },
                        index = 1,
                        count = 3,
                        summary = "只有整句时间时，按整句时长估算高亮进度。",
                    )
                    SwitchRow(
                        title = "切句动画",
                        checked = floating.animateLines,
                        onCheckedChange = { value -> actions.setFloatingLyricsStyle { it.copy(animateLines = value) } },
                        index = 2,
                        count = 3,
                        summary = "换句淡入并轻微上移。",
                    )
                }
            }
        }
        item(key = "lyriconHead", contentType = "sectionHeader") { SectionLabel("词幕（Lyricon）") }
        item(key = "lyriconSwitches", contentType = "lyriconSwitches") {
            SegmentedGroup {
                SwitchRow(
                    title = "发送歌词到词幕",
                    checked = state.lyriconProviderEnabled && lyricon.supported,
                    onCheckedChange = actions::setLyriconProviderEnabled,
                    index = 0,
                    count = 2,
                    summary = if (lyricon.supported) "发送当前歌曲、逐行 / 逐字歌词、翻译、罗马音和播放进度。" else "需要 Android 8.1 及以上",
                    enabled = lyricon.supported,
                )
                SwitchRow(
                    title = "接收其他播放器歌词",
                    checked = state.lyriconSubscriberEnabled && lyricon.supported,
                    onCheckedChange = actions::setLyriconSubscriberEnabled,
                    index = 1,
                    count = 2,
                    summary = if (lyricon.supported) "在下方预览词幕当前活跃播放器的歌曲与当前歌词。" else "需要 Android 8.1 及以上",
                    enabled = lyricon.supported,
                )
            }
        }
        if (state.lyriconSubscriberEnabled && lyricon.supported) {
            item(key = "lyriconPreview", contentType = "lyriconPreview") { LyriconPreviewCard(lyricon) }
        }
        item(key = "lyriconNote", contentType = "note") {
            SettingsNote("需要先安装并激活词幕核心服务。发送默认开启，接收默认关闭；连不上词幕不影响应用内歌词和播放。")
        }
        item(key = "superLyricHead", contentType = "sectionHeader") { SectionLabel("SuperLyric") }
        item(key = "superLyricSwitch", contentType = "switch") {
            val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
            SwitchRow(
                title = "发送歌词到 SuperLyric",
                checked = state.superLyricEnabled && supported,
                onCheckedChange = actions::setSuperLyricEnabled,
                index = 0,
                count = 1,
                summary = if (supported) {
                    "发送当前歌曲、逐行 / 逐字歌词、翻译和罗马音。需要安装并激活 SuperLyric 模块，状态栏歌词客户端选择 SuperLyric 来源；播放进度由模块读取系统媒体会话。"
                } else {
                    "需要 Android 8.0 及以上"
                },
                enabled = supported,
            )
        }
        item(key = "metadataHead", contentType = "sectionHeader") { SectionLabel("歌词与封面补全") }
        item(key = "metadataFallback", contentType = "switch") {
            SwitchRow(
                title = "公共元数据补全",
                checked = state.metadataFallback,
                onCheckedChange = actions::setMetadataFallback,
                index = 0,
                count = 1,
                summary = "原平台没有歌词或歌曲缺封面时，按歌名、歌手、专辑和时长匹配 LRCLIB 歌词与 Apple 公开封面。开启后会把这些歌曲信息发给相应服务；匹配不够像时不填。",
            )
        }
        item(key = "metadataNote", contentType = "note") {
            SettingsNote("只补缺失内容，不覆盖平台已有歌词和内嵌封面。公共曲库以英文歌曲较全，国内新歌可能没有结果。")
        }
        item(key = "appleLyricHead", contentType = "sectionHeader") { SectionLabel("Apple Music 歌词") }
        item(key = "appleLyricProxy", contentType = "switch") {
            SwitchRow(
                title = "使用第三方歌词中转",
                checked = state.thirdPartyLyrics,
                onCheckedChange = actions::setThirdPartyLyrics,
                index = 0,
                count = 1,
                summary = "Apple Music 已不再向未登录用户提供歌词。开启后由 zarz.moe、paxsenix、AMLL 等社区服务代为取回逐词歌词；请求会把 Apple Music 歌曲 ID 发给这些服务。关掉后只走 Apple 官方接口，未登录时将没有歌词。",
            )
        }
        item(key = "appleLyricNote", contentType = "note") {
            SettingsNote("三个来源按顺序尝试，全部失败时该首歌曲不显示歌词。这些是社区运营的公共服务，可能随时过载或下线。")
        }
        // 强度只对“律动”有意义；开启“减少动画”时背景回退成静止，但选项照常显示
        if (mode == LyricsBackgroundMode.Reactive) {
            item(key = "intensityHead", contentType = "sectionHeader") { SectionLabel("律动强度") }
            item(key = "intensity", contentType = "toggleGroup") {
                ConnectedToggleGroup(
                    options = RhythmIntensity.entries,
                    selected = state.rhythmIntensity,
                    onSelect = actions::setRhythmIntensity,
                    label = { it.label },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
            }
            item(key = "intensityNote", contentType = "note") {
                SettingsNote("柔和只有光晕和流光跟拍。标准再加上封面弹跳，小节首拍从封面轮廓散开一圈光。强烈弹得更明显，每一拍都有光环。")
            }
            item(key = "offsetHead", contentType = "sectionHeader") { SectionLabel("跟拍校准") }
            item(key = "offset", contentType = "rhythmOffset") { RhythmOffsetRow(state.rhythmOffsetMs, actions::setRhythmOffset) }
            item(key = "offsetNote", contentType = "note") {
                SettingsNote("律动总比鼓点早或晚一点时在这里调（蓝牙耳机、外接音箱常见）：正数让画面晚一点，负数提前。只影响本机。")
            }
            if (debuggable) {
                item(key = "rhythmDebug", contentType = "switch") {
                    SwitchRow(
                        title = "显示跟拍调试信息",
                        checked = state.rhythmDebug,
                        onCheckedChange = actions::setRhythmDebug,
                        index = 0,
                        count = 1,
                        summary = "播放页左上角显示速度、置信度、分析领先量，每拍闪一下",
                    )
                }
            }
            item(key = "reactiveNote", contentType = "note") {
                SettingsNote(
                    "律动直接分析本机正在播放的音频，不申请麦克风权限，也不保存或上传音频。" +
                        "暂停、离开播放页或开启“减少动画”时停止分析；重新播放后会重新适应当前歌曲的动态范围。",
                )
            }
        }
        item(key = "miniTargetHead", contentType = "sectionHeader") { SectionLabel("点按迷你播放器打开") }
        item(key = "miniTarget", contentType = "toggleGroup") {
            ConnectedToggleGroup(
                options = MiniPlayerTarget.entries,
                selected = state.miniPlayerTarget,
                onSelect = actions::setMiniPlayerTarget,
                label = { it.label },
                modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
            )
        }
        item(key = "miniTargetNote", contentType = "note") {
            SettingsNote(
                when {
                    window.isTv -> "导航栏顶上的“正在播放”打开哪一页。海报墙把播放队列铺成一面封面墙，正在放的歌放大显示歌词；墙上的“打开播放页”随时可以切过去。"
                    window.isPhone -> "海报墙把播放队列铺成一面封面墙，正在放的歌放大显示歌词。选了海报墙，上滑迷你播放器仍然打开播放页。"
                    else -> "点按底部播放条的封面和歌名、播放窗格的封面时打开哪一页。海报墙把播放队列铺成一面封面墙，正在放的歌放大显示歌词；“打开播放页”“全屏播放”按钮不受影响。"
                },
            )
        }
        // 只在窗口横跨折痕（折叠屏内屏展开、双屏横跨）时才有意义，外屏、分屏里不显示
        if (window.fold != null && !window.isTv) {
            item(key = "tabletopHead", contentType = "sectionHeader") { SectionLabel("折叠屏桌面姿态") }
            item(key = "tabletop", contentType = "toggleGroup") {
                ConnectedToggleGroup(
                    options = TabletopTop.entries,
                    selected = state.tabletopTop,
                    onSelect = actions::setTabletopTop,
                    label = { it.label },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
            }
            item(key = "tabletopNote", contentType = "note") {
                SettingsNote("屏幕半折、像小桌板一样立着时，播放页上半屏放什么；下半屏固定是进度和播放控制，不会自动隐藏。播放页开着时半折才会切过去，在别的页面半折不打断浏览。")
            }
        }
        // 强制电视布局也算电视：环境模式只在电视播放页出现
        if (window.isTv) {
            item(key = "tvHead", contentType = "sectionHeader") { SectionLabel("电视") }
            item(key = "tvClock", contentType = "switch") {
                SwitchRow(
                    title = "环境模式显示时钟",
                    checked = state.tvAmbientClock,
                    onCheckedChange = actions::setTvAmbientClock,
                    index = 0,
                    count = 1,
                    summary = "空闲 4 秒进入环境模式后，右上角显示时间（跟随系统 12/24 小时制）",
                )
            }
            item(key = "tvShortcutHead", contentType = "sectionHeader") { SectionLabel("遥控器快捷操作") }
            item(key = "tvShortcut", contentType = "switch") {
                SwitchRow(
                    title = "数字键快捷操作",
                    checked = state.tvPlayerDigitShortcuts,
                    onCheckedChange = actions::setTvPlayerDigitShortcuts,
                    index = 0,
                    count = 1,
                    summary = "按数字键触发控制条上已显示的按钮：从左到右依次是 1–9、0（第 10 个）、* 和 #（第 11、12 个），隐藏项不占号。方向键照旧切歌、快进快退和移动焦点",
                )
            }
            item(key = "tvShortcutActionsHead", contentType = "sectionHeader") { SectionLabel("遥控器快捷指令") }
            item(key = "tvShortcutActions", contentType = "remoteShortcuts") {
                RemoteShortcutRows(
                    shortcuts = state.remoteShortcuts,
                    onAdd = { addRemoteShortcutOpen = true },
                    onRemove = { shortcut -> actions.removeRemoteShortcut(shortcut.keyCode, shortcut.longPress) },
                )
            }
            item(key = "tvShortcutActionsNote", contentType = "note") {
                SettingsNote("按遥控器上自定义的按键执行指令，短按和长按各可绑定一条。方向键、确定、返回、音量、主页和电源键留给系统和导航，不能绑定；数字键绑定后会优先执行快捷指令，覆盖播放页的数字键快捷操作。")
            }
            item(key = "tvTransportHead", contentType = "sectionHeader") { SectionLabel("上一首 / 播放 / 下一首") }
            item(key = "tvTransport", contentType = "toggleGroup") {
                ConnectedToggleGroup(
                    options = TvTransportAlign.entries,
                    selected = state.tvDock.transport,
                    onSelect = { align -> actions.setTvDockPrefs { it.copy(transport = align) } },
                    label = { it.label },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
            }
            item(key = "tvDockHead", contentType = "sectionHeader") { SectionLabel("控制条按钮") }
            item(key = "tvDockActions", contentType = "dockOrder") {
                val arranged = state.tvDock.arranged
                SegmentedGroup {
                    arranged.forEachIndexed { index, action ->
                        // key 保证挪动后还是同一个节点，电视上焦点跟着这一行走
                        key(action) {
                            TvDockOrderRow(
                                action = action,
                                visible = state.tvDock.isVisible(action),
                                index = index,
                                count = arranged.size,
                                onToggle = {
                                    actions.setTvDockPrefs { prefs ->
                                        prefs.copy(hidden = if (action in prefs.hidden) prefs.hidden - action else prefs.hidden + action)
                                    }
                                },
                                onMove = { delta -> actions.setTvDockPrefs { it.move(action, delta) } },
                            )
                        }
                    }
                }
            }
            item(key = "tvDockReset", contentType = "reset") {
                TextButton(
                    onClick = { actions.setTvDockPrefs { TvDockPrefs() } },
                    enabled = state.tvDock.customized,
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                ) { Text("恢复默认") }
            }
            item(key = "tvProgressHead", contentType = "sectionHeader") { SectionLabel("环境模式进度条") }
            item(key = "tvProgress", contentType = "toggleGroup") {
                ConnectedToggleGroup(
                    options = TvProgressStyle.entries,
                    selected = state.tvProgressStyle,
                    onSelect = actions::setTvProgressStyle,
                    label = { it.label },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
            }
            item(key = "tvNowPlayingHead", contentType = "sectionHeader") { SectionLabel("环境模式「正在播放」") }
            item(key = "tvNowPlaying", contentType = "toggleGroup") {
                ConnectedToggleGroup(
                    options = TvNowPlaying.entries,
                    selected = state.tvNowPlaying,
                    onSelect = actions::setTvNowPlaying,
                    label = { it.label },
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth(),
                )
            }
            item(key = "keepScreenOn", contentType = "switch") {
                SwitchRow(
                    title = "播放时阻止屏保",
                    checked = state.keepScreenOn,
                    onCheckedChange = actions::setKeepScreenOn,
                    index = 0,
                    count = 1,
                    summary = "默认开启：播放期间屏幕保持常亮，系统屏保不再启动；OLED 屏幕有烧屏风险，息屏听歌、离开应用都不受影响",
                )
            }
            item(key = "keepScreenOnNote", contentType = "note") {
                SettingsNote("系统屏保是屏幕超时才启动的，所以只有“屏幕常亮”能拦住它。电视自己拉的第三方屏保界面拦不住，那种情况下音乐会继续放。")
            }
            item(key = "tvBackgroundPlay", contentType = "switch") {
                SwitchRow(
                    title = "后台播放",
                    checked = state.tvBackgroundPlay,
                    onCheckedChange = actions::setTvBackgroundPlay,
                    index = 0,
                    count = 1,
                    summary = "按 Home、切到别的应用或退出应用后，音乐都不中断，和手机一样",
                )
            }
            item(key = "tvBackgroundPlayNote", contentType = "note") {
                SettingsNote("打开后，首页按返回键退出时可选择后台播放或强制退出；关闭时退出弹窗只显示退出和取消，退出即暂停播放。少数电视系统会自己清理后台应用，那种情况下音乐还是会停。")
            }
        }
    }
    if (addRemoteShortcutOpen) {
        RemoteShortcutAddDialog(
            onBind = { keyCode, longPress, action ->
                actions.setRemoteShortcut(keyCode, longPress, action)
                addRemoteShortcutOpen = false
            },
            onDismiss = { addRemoteShortcutOpen = false },
        )
    }
}

/**
 * 控制条按钮的一行：名次、名称、显示开关（整行点）和行尾的上移 / 下移。和音乐源排序同一个做法，
 * 遥控器右键从整行走到箭头、左键回整行，不用「拿起 / 放下」。
 */
@Composable
private fun TvDockOrderRow(
    action: TvDockAction,
    visible: Boolean,
    index: Int,
    count: Int,
    onToggle: () -> Unit,
    onMove: (Int) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val tv = LocalAppWindow.current.isTv
    // 整组是外层列表的一个 item，换位后列表不会自己滚：每挪一次把这一行拉回可视区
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
            Modifier
                .fillMaxWidth()
                .bringIntoViewRequester(bringIntoView)
                .heightIn(min = 64.dp)
                .tvFocusRing(shape, scale = 1.02f)
                .clip(shape)
                .background(scheme.surfaceContainerLow)
                .then(fill.paint)
                .orderRowFocus(focus, index)
                .clickable(onClickLabel = if (visible) "隐藏${action.label}" else "显示${action.label}", onClick = onToggle)
                .semantics {
                    role = Role.Switch
                    stateDescription = "第 ${index + 1} 位，" + if (visible) "已显示" else "已隐藏"
                }
                .padding(start = 8.dp, end = if (tv) 12.dp else 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "${index + 1}",
                Modifier.width(28.dp).clearAndSetSemantics {},
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                color = scheme.onSurfaceVariant,
            )
            Text(
                action.label,
                Modifier.weight(1f).padding(start = 8.dp),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurface,
            )
            // Switch 只作显示：开关由整行点，和别的设置行一致
            Switch(checked = visible, onCheckedChange = null)
            OrderMoveButtons(action.label, index, count, tv, focus, ::move)
        }
    }
}

/**
 * 跟拍校准：−200..+200ms，一次 10ms。用两个按钮而不是滑块：电视遥控器上一下一格，手机上也能点到精确的值。
 * 到头了按钮也不禁用（只是不再变），电视上焦点不会因为按钮变灰而跳走。
 */
@Composable
private fun RhythmOffsetRow(value: Int, onChange: (Int) -> Unit) {
    Row(
        Modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .clip(segmentShape(0, 1))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalIconButton(
            onClick = { onChange((value - RHYTHM_OFFSET_STEP_MS).coerceAtLeast(-RHYTHM_OFFSET_MAX_MS)) },
            modifier = Modifier.tvFocusRing(CircleShape),
        ) { Icon(Icons.Filled.Remove, contentDescription = "画面提前 10 毫秒") }
        Text(
            rhythmOffsetLabel(value),
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        FilledTonalIconButton(
            onClick = { onChange((value + RHYTHM_OFFSET_STEP_MS).coerceAtMost(RHYTHM_OFFSET_MAX_MS)) },
            modifier = Modifier.tvFocusRing(CircleShape),
        ) { Icon(Icons.Filled.Add, contentDescription = "画面推迟 10 毫秒") }
        TextButton(onClick = { onChange(0) }, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) { Text("归零") }
    }
}

internal fun rhythmOffsetLabel(ms: Int): String = when {
    ms > 0 -> "画面晚 $ms 毫秒"
    ms < 0 -> "画面早 ${-ms} 毫秒"
    else -> "不调整"
}

/** 桌面歌词取色面板在改哪一行。 */
private enum class FloatingLyricsColorTarget { Text, Secondary }

/** 设置行右边的色块：描一圈边，白色这类浅色在浅色底上也看得见。 */
@Composable
private fun FloatingColorSwatch(argb: Int) {
    Box(
        Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(Color(argb))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape),
    )
}

private val FloatingLyricsAlignment.label: String
    get() = when (this) {
        FloatingLyricsAlignment.Left -> "靠左"
        FloatingLyricsAlignment.Center -> "居中"
        FloatingLyricsAlignment.Right -> "靠右"
    }

@Composable
private fun FloatingLyricsPreview(style: FloatingLyricsStyle) {
    val alignment = when (style.alignment) {
        FloatingLyricsAlignment.Left -> TextAlign.Left
        FloatingLyricsAlignment.Center -> TextAlign.Center
        FloatingLyricsAlignment.Right -> TextAlign.Right
    }
    val sublines = floatingLyricsSublines(
        "译文示例",
        "Romanization sample",
        "下一句歌词",
        showTranslation = style.showTranslation,
        showRomanization = style.showRomanization,
        showNextLine = style.showNextLine,
        twoLines = style.twoSublines,
    )
    Column(Modifier.widthIn(max = 480.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("桌面歌词预览", style = MaterialTheme.typography.labelLarge)
        Box(
            Modifier.fillMaxWidth().clip(segmentShape(0, 1)).background(Color(0xFF242424)).padding(vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(Modifier.fillMaxWidth(style.widthPercent.coerceIn(FLOATING_LYRICS_WIDTH_RANGE) / 100f)) {
                val primarySize = floatingLyricsPrimaryTextSize(style.fontScale).sp
                Text(
                    "当很长的一句歌词遇到较窄的窗口，会自动换到下一行",
                    Modifier.fillMaxWidth(),
                    color = Color(floatingLyricsTextColor(style.textColor, style.textAlpha)),
                    fontSize = primarySize,
                    lineHeight = primarySize * 1.15f,
                    fontWeight = FontWeight.Bold,
                    textAlign = alignment,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                for (line in sublines) {
                    Text(
                        line,
                        Modifier.fillMaxWidth(),
                        color = Color(floatingLyricsTextColor(style.secondaryColor, style.textAlpha)),
                        fontSize = floatingLyricsSecondaryTextSize(style.fontScale).sp,
                        textAlign = alignment,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** 宽度、字号和文字不透明度复用同一组步进按钮。 */
@Composable
private fun FloatingLyricsAdjustmentRow(label: String, field: String, onStep: (Int) -> Unit) {
    Row(
        Modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .clip(segmentShape(0, 1))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilledTonalIconButton(
            onClick = { onStep(-1) },
            modifier = Modifier.tvFocusRing(CircleShape),
        ) { Icon(Icons.Filled.Remove, contentDescription = "减小$field") }
        Text(
            label,
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        FilledTonalIconButton(
            onClick = { onStep(1) },
            modifier = Modifier.tvFocusRing(CircleShape),
        ) { Icon(Icons.Filled.Add, contentDescription = "增大$field") }
        TextButton(onClick = { onStep(0) }, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) { Text("默认") }
    }
}

/** 0.7–1.8 倍显示成 70%–180%；正好 1 倍写「默认大小」。夹紧范围和悬浮窗读数用同一个。 */
internal fun floatingLyricsFontScaleLabel(value: Float): String {
    val percent = (clampFloatingLyricsFontScale(value) * 100).roundToInt()
    return if (percent == 100) "默认大小" else "$percent%"
}

private const val RHYTHM_OFFSET_STEP_MS = 10

/**
 * 形状选择器：手机和平板是卡片里的 4 列网格，电视一行 8 个（窄窗口的强制电视布局会自动换行）。
 * 预览直接用当前播放的封面裁成对应形状，没在播放时用 primaryContainer 填色。
 * 电视右栏只有约 496dp，预览缩到 46dp、间距 2dp，8 个正好排进一行（494dp）。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CoverShapePicker(
    selected: CoverShapeChoice,
    cover: String,
    tv: Boolean,
    onSelect: (CoverShapeChoice) -> Unit,
) {
    val context = LocalContext.current
    val previewSize = if (tv) 46.dp else 56.dp
    val px = with(LocalDensity.current) { previewSize.roundToPx() }
    // 所有预览共用一个小尺寸请求，内存缓存里只有一份
    val request = remember(context, cover, px) {
        cover.takeIf { it.isNotBlank() }?.let { ImageRequest.Builder(context).data(it).size(px).build() }
    }
    val option: @Composable (CoverShapeChoice) -> Unit = { choice ->
        CoverShapeOption(choice, choice == selected, previewSize, request) { onSelect(choice) }
    }
    if (tv) {
        FlowRow(
            Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            CoverShapeChoice.entries.forEach { option(it) }
        }
        return
    }
    Column(
        Modifier
            .widthIn(max = 480.dp)
            .fillMaxWidth()
            .clip(segmentShape(0, 1))
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .padding(horizontal = 4.dp, vertical = 8.dp)
            .selectableGroup(),
    ) {
        CoverShapeChoice.entries.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { choice ->
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { option(choice) }
                }
                repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

/**
 * 单个选项：形状预览 + 名字。选中时外面 4dp 处画一圈 2.5dp 主色描边，右上角挂对勾。
 * 内边距（左右 7dp、上下 8dp）刚好容下描边和对勾；电视焦点落上来时整个选项反色，选中描边照常看得见。
 * 对勾往右上探出 4dp：再多就会被选项 20dp 的圆角裁掉一角（6dp 时约裁 2dp），加大内边距又会让电视一行排不下 7 个。
 */
@Composable
private fun CoverShapeOption(
    choice: CoverShapeChoice,
    selected: Boolean,
    previewSize: Dp,
    cover: ImageRequest?,
    onClick: () -> Unit,
) {
    val optionShape = RoundedCornerShape(20.dp)
    TvFocusFill { fill ->
        val scheme = MaterialTheme.colorScheme
        Column(
            Modifier
                .tvFocusRing(optionShape)
                .clip(optionShape)
                .then(fill.paint)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .padding(horizontal = 7.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                Modifier
                    .size(previewSize)
                    .drawBehind {
                        if (selected) {
                            val stroke = 2.5.dp.toPx()
                            drawCircle(
                                scheme.primary,
                                radius = size.minDimension / 2 + 4.dp.toPx() + stroke / 2,
                                style = Stroke(stroke),
                            )
                        }
                    },
            ) {
                ShapePreview(choice, cover)
                if (selected) {
                    Box(
                        Modifier
                            .align(Alignment.TopEnd)
                            .offset(x = BadgeOverhang, y = -BadgeOverhang)
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(scheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Check, null, Modifier.size(14.dp), tint = scheme.onPrimary)
                    }
                }
            }
            Text(
                choice.label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

/** “随机”画成九瓣饼干加随机图标；具体形状裁当前封面，图还没加载出来时露出底色。 */
@Composable
private fun ShapePreview(choice: CoverShapeChoice, cover: ImageRequest?) {
    val scheme = MaterialTheme.colorScheme
    val polygon = choice.polygon
    Box(
        Modifier
            .fillMaxSize()
            .clip((polygon ?: MaterialShapes.Cookie9Sided).toShape())
            .background(scheme.primaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        when {
            polygon == null -> Icon(Icons.Filled.Shuffle, null, Modifier.size(26.dp), tint = scheme.onPrimaryContainer)
            cover != null -> AsyncImage(
                model = cover,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

private val BadgeOverhang = 4.dp
