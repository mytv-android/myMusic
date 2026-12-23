package com.github.mytv.music.ui.settings

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.aggregate.MatchStrictness
import com.github.mytv.music.aggregate.PlaybackMode
import com.github.mytv.music.data.AudioOutputMode
import com.github.mytv.music.data.AudioQualityNetwork
import com.github.mytv.music.data.CoverShapeChoice
import com.github.mytv.music.data.CrossfadeAnimation
import com.github.mytv.music.data.CrossfadeMode
import com.github.mytv.music.data.GithubMirror
import com.github.mytv.music.data.HapticStrength
import com.github.mytv.music.data.INTERFACE_SCALE_RANGE
import com.github.mytv.music.data.LyricAutoSwitch
import com.github.mytv.music.data.LyricSubline
import com.github.mytv.music.data.LyricsBackgroundMode
import com.github.mytv.music.data.MiniPlayerTarget
import com.github.mytv.music.data.NotificationLyricsMode
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.RHYTHM_OFFSET_MAX_MS
import com.github.mytv.music.data.RhythmIntensity
import com.github.mytv.music.data.StageBackdropStyle
import com.github.mytv.music.data.TvNowPlaying
import com.github.mytv.music.data.TvQrCorner
import com.github.mytv.music.data.TvProgressStyle
import com.github.mytv.music.data.TvTransportAlign
import com.github.mytv.music.data.local.LocalLibrary
import com.github.mytv.music.data.local.LocalMusicSettings
import com.github.mytv.music.data.local.LocalTitlePolicy
import com.github.mytv.music.data.lx.LxPlatform
import com.github.mytv.music.data.lx.LxSources
import com.github.mytv.music.data.native.AudioQuality
import com.github.mytv.music.data.sync.PanelOption
import com.github.mytv.music.data.sync.PanelSetting
import com.github.mytv.music.data.sync.PanelSettingKind
import com.github.mytv.music.data.sync.PanelSettingsAccess
import com.github.mytv.music.data.sync.PanelSettingsCatalog
import com.github.mytv.music.data.sync.PanelSettingsEndpoint
import com.github.mytv.music.data.sync.SyncUiState
import com.github.mytv.music.playback.AutomixPlanner
import com.github.mytv.music.playback.EqPresets
import com.github.mytv.music.playback.EqualizerAvailability
import com.github.mytv.music.playback.EqualizerUiState
import com.github.mytv.music.playback.PlaybackSpeed
import com.github.mytv.music.playback.PlayerVolumeState
import com.github.mytv.music.playback.karaoke.KaraokePrefs
import com.github.mytv.music.playback.karaoke.KaraokeSettings
import com.github.mytv.music.playback.karaoke.ScoreLevel
import com.github.mytv.music.ui.AppNav
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.TopTab
import com.github.mytv.music.ui.StartupPage
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.karaoke.Preset
import com.github.mytv.music.ui.player.label
import com.github.mytv.music.ui.player.stage.backdropLabel
import com.github.mytv.music.ui.player.stage.cards
import com.github.mytv.music.ui.player.stage.label
import com.github.mytv.music.ui.player.stage.modeOf
import com.github.mytv.music.ui.theme.BlurMode
import com.github.mytv.music.ui.theme.ColorSource
import com.github.mytv.music.ui.theme.CustomSeedSwatches
import com.github.mytv.music.ui.theme.FontScale
import com.github.mytv.music.ui.theme.LayoutMode
import com.github.mytv.music.ui.theme.SchemeStyle
import com.github.mytv.music.ui.theme.label
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 手机面板「全部设置」读到的电视状态：一次请求里所有项都按这同一刻的值读。
 * [tv] 是电视布局（和设置页的 LocalAppWindow.isTv 一样），[sdk] 单独传进来，测试不用碰 Build。
 */
internal data class PanelSettingsState(
    val ui: MusicUiState = MusicUiState(),
    val equalizer: EqualizerUiState = EqualizerUiState(),
    val karaoke: KaraokeSettings = KaraokeSettings(),
    val local: LocalMusicSettings = LocalMusicSettings(),
    val sync: SyncUiState = SyncUiState(),
    val tv: Boolean = true,
    val lxAvailable: Boolean = false,
    val sdk: Int = Build.VERSION.SDK_INT,
)

/** 写值的入口：设置页同一套 MusicActions、本地音乐库和 K 歌偏好。 */
internal class PanelSettingsWriter(
    val actions: MusicActions,
    val local: LocalLibrary?,
    val updateKaraoke: (transform: (KaraokeSettings) -> KaraokeSettings) -> Unit = KaraokePrefs::update,
)

private typealias Item = PanelSetting<PanelSettingsState, PanelSettingsWriter>

/**
 * 手机能改的设置目录。分区、小标题、行标题和选项的叫法都照设置页原样抄，可见条件也一样
 * （比如没开切歌过渡就没有「方式」）。平台、频段、自定义音源会变，所以每次按当前状态现建。
 *
 * 没放进来的：登录、Cookie、扫码这些账号相关的；要选文件的（歌词字体、本地文件夹）；
 * 一按就生效又没有确认的（清缓存、恢复默认、检查更新、删分离组件）；要弹系统授权的（系统媒体库、悬浮窗、播放岛）。
 */
internal fun panelSettingsCatalog(state: PanelSettingsState): PanelSettingsCatalog<PanelSettingsState, PanelSettingsWriter> {
    val b = CatalogBuilder()
    b.appearance(state)
    b.playerPage(state)
    b.playback(state)
    b.report()
    b.equalizerSection(state)
    b.karaokeSection()
    b.sources(state)
    b.searchBrowse(state)
    b.librarySync()
    b.localMusic()
    b.storage()
    b.about()
    return PanelSettingsCatalog(b.items)
}

private class CatalogBuilder {
    val items = mutableListOf<Item>()
    var section = ""
    var group = ""

    fun switch(
        id: String,
        title: String,
        visible: (PanelSettingsState) -> Boolean = { true },
        read: (PanelSettingsState) -> Boolean,
        write: PanelSettingsWriter.(Boolean) -> Unit,
    ) {
        items += Item(
            id = id,
            section = section,
            group = group,
            title = title,
            kind = PanelSettingKind.Switch,
            read = { JsonPrimitive(read(it)) },
            write = { target, value -> value.booleanOrNull?.let { target.write(it) } },
            visible = visible,
        )
    }

    fun <T> choice(
        id: String,
        title: String,
        options: List<T>,
        value: (T) -> String,
        label: (T) -> String,
        visible: (PanelSettingsState) -> Boolean = { true },
        color: (T) -> String? = { null },
        read: (PanelSettingsState) -> T?,
        write: PanelSettingsWriter.(T) -> Unit,
    ) {
        if (options.size < 2) return
        items += Item(
            id = id,
            section = section,
            group = group,
            title = title,
            kind = PanelSettingKind.Choice(options.map { PanelOption(value(it), label(it), color(it)) }),
            read = { state -> read(state)?.let { picked -> JsonPrimitive(value(picked)) } },
            write = { target, raw -> options.firstOrNull { value(it) == raw.content }?.let { target.write(it) } },
            visible = visible,
        )
    }

    fun slider(
        id: String,
        title: String,
        kind: PanelSettingKind.Slider,
        visible: (PanelSettingsState) -> Boolean = { true },
        format: ((Double) -> String)? = null,
        read: (PanelSettingsState) -> Double,
        write: PanelSettingsWriter.(Double) -> Unit,
    ) {
        items += Item(
            id = id,
            section = section,
            group = group,
            title = title,
            kind = kind,
            read = { state ->
                val raw = read(state).coerceIn(kind.min, kind.max)
                if (kind.decimals <= 0) JsonPrimitive(raw.roundToInt()) else JsonPrimitive(raw)
            },
            write = { target, value -> value.doubleOrNull?.let { target.write(it) } },
            visible = visible,
            format = format,
        )
    }
}

// ======================= 外观 =======================

private val CONTRAST_OPTIONS = listOf(0f to "标准", 0.5f to "中", 1f to "高")

private fun CatalogBuilder.appearance(state: PanelSettingsState) {
    section = "外观"
    group = "布局模式"
    choice(
        "appearance.layout", "布局模式", LayoutMode.entries, { it.name }, { it.label },
        read = { it.ui.appearance.layout },
    ) { actions.setLayoutMode(it) }
    group = "启动页"
    choice(
        "appearance.startup", "启动页", StartupPage.entries, { it.id }, { it.label },
        read = { s -> StartupPage.byId(s.ui.startupTab) ?: StartupPage.Charts },
    ) { actions.setStartupTab(it.id) }
    choice(
        "appearance.qrCorner", "启动页二维码", TvQrCorner.entries, { it.name }, { it.label },
        visible = { it.tv },
        read = { it.ui.tvQrCorner },
    ) { actions.setTvQrCorner(it) }
    group = "导航入口"
    TopTab.entries.filter { it != TopTab.Library }.forEach { tab ->
        switch("appearance.tab.${tab.route}", tab.label, read = { tab.route !in it.ui.hiddenTabs }) { visible ->
            actions.setTabHidden(tab.route, !visible)
        }
    }
    group = "显示比例"
    slider(
        "appearance.scale", "页面缩放",
        PanelSettingKind.Slider(
            INTERFACE_SCALE_RANGE.first.toDouble(), INTERFACE_SCALE_RANGE.last.toDouble(), 1.0, unit = "%",
        ),
        read = { it.ui.appearance.interfaceScale.toDouble() },
    ) { actions.setInterfaceScale(it.roundToInt()) }
    group = "文字大小"
    choice(
        "appearance.font", "文字大小", FontScale.entries, { it.name }, { it.label },
        read = { it.ui.appearance.fontScale },
    ) { actions.setFontScale(it) }
    group = "主题"
    choice(
        "appearance.theme", "主题", listOf("system", "light", "dark"), { it }, ::themeLabel,
        visible = { !it.tv },
        read = { it.ui.appearance.theme },
    ) { actions.setTheme(it) }
    group = "配色来源"
    // 系统壁纸取色要 Android 8.1（API 27）；设置页里那张卡是灰的，这里干脆不给
    choice(
        "appearance.colorSource", "配色来源",
        ColorSource.entries.filter { it != ColorSource.Wallpaper || state.sdk >= 27 },
        { it.name }, { it.label },
        read = { it.ui.appearance.colorSource },
    ) { actions.setColorSource(it) }
    val swatches = CustomSeedSwatches.map { it.toArgb() }
    choice(
        "appearance.seed", "色板", swatches.indices.toList(), { "${it + 1}" }, { "色板 ${it + 1}" },
        visible = { it.ui.appearance.colorSource == ColorSource.Custom },
        color = { String.format(Locale.ROOT, "#%06X", swatches[it] and 0xFFFFFF) },
        read = { s -> swatches.indexOf(s.ui.appearance.customSeed).takeIf { it >= 0 } },
    ) { actions.setCustomSeed(swatches[it]) }
    group = "配色风格"
    choice(
        "appearance.browseStyle", "浏览页", SchemeStyle.entries, { it.name }, { it.label },
        read = { it.ui.appearance.browseStyle },
    ) { actions.setBrowseStyle(it) }
    choice(
        "appearance.playerStyle", "播放页（固定深色）", SchemeStyle.entries, { it.name }, { it.label },
        read = { it.ui.appearance.playerStyle },
    ) { actions.setPlayerStyle(it) }
    group = "对比度"
    choice(
        "appearance.contrast", "对比度", CONTRAST_OPTIONS, { it.first.toString() }, { it.second },
        read = { s -> CONTRAST_OPTIONS.minBy { abs(it.first - s.ui.appearance.contrast) } },
    ) { actions.setContrast(it.first) }
    group = "显示"
    switch("appearance.amoled", "纯黑背景", visible = { !it.tv }, read = { it.ui.appearance.amoled }) { actions.setAmoled(it) }
    switch("appearance.reduceMotion", "减少动画", read = { it.ui.appearance.reduceMotion }) { actions.setReduceMotion(it) }
    group = "触控反馈"
    choice(
        "appearance.haptic", "触控反馈", HapticStrength.entries, { it.name }, { it.label },
        read = { it.ui.appearance.hapticStrength },
    ) { actions.setHapticStrength(it) }
    group = "模糊效果"
    choice(
        "appearance.blur", "模糊效果", BlurMode.entries, { it.name }, { it.label },
        read = { it.ui.appearance.blur },
    ) { actions.setBlurMode(it) }
}

// ======================= 播放页 =======================

private fun panelRhythmOffsetLabel(ms: Int): String = when {
    ms > 0 -> "画面晚 $ms 毫秒"
    ms < 0 -> "画面早 ${-ms} 毫秒"
    else -> "不调整"
}

private fun CatalogBuilder.playerPage(state: PanelSettingsState) {
    section = "播放页"
    val reactive: (PanelSettingsState) -> Boolean = { it.ui.lyricsBackground == LyricsBackgroundMode.Reactive }
    group = "封面形状"
    choice(
        "player.coverShape", "封面形状", CoverShapeChoice.entries, { it.name }, { it.label },
        read = { it.ui.coverShape },
    ) { actions.setCoverShape(it) }
    group = "显示歌词背景"
    choice(
        "player.background", "显示歌词背景", LyricsBackgroundMode.entries, { it.name }, { it.label },
        read = { it.ui.lyricsBackground },
    ) { actions.setLyricsBackground(it) }
    group = "歌词动画"
    val stage = state.ui.lyricStage
    choice(
        "player.stage", "全屏歌词动画", stage.cards(), { it.id }, { it.label },
        read = { s -> s.ui.lyricStage.modeOf(s.ui.lyricStage.visualizer) },
    ) { mode -> actions.setLyricStage { it.copy(visualizer = mode.id) } }
    choice(
        "player.stageAuto", "每首歌换动画", LyricAutoSwitch.entries, { it.name }, { it.label },
        read = { it.ui.lyricStage.auto },
    ) { value -> actions.setLyricStage { it.copy(auto = value) } }
    switch("player.spectrum", "频谱", read = { it.ui.lyricStage.spectrum }) { on ->
        actions.setLyricStage { it.copy(spectrum = on) }
    }
    group = "动画背景"
    choice(
        "player.stageBackdrop", "动画背景", StageBackdropStyle.entries, { it.name }, { it.backdropLabel },
        read = { it.ui.lyricStage.backdrop },
    ) { style -> actions.setLyricStage { it.copy(backdrop = style) } }
    group = "歌词文字"
    switch("player.splitBilingual", "拆分单行双语", read = { it.ui.lyricText.splitBilingual }) { on ->
        actions.setLyricText { it.copy(splitBilingual = on) }
    }
    // 转写用系统 ICU，Android 10 起才有（同 SystemScriptConverter）
    switch("player.traditional", "简体转繁体", visible = { it.sdk >= 29 }, read = { it.ui.lyricText.traditional }) { on ->
        actions.setLyricText { it.copy(traditional = on) }
    }
    switch("player.romanize", "没有罗马音时自动转写", visible = { it.sdk >= 29 }, read = { it.ui.lyricText.autoRomanize }) { on ->
        actions.setLyricText { it.copy(autoRomanize = on) }
    }
    group = "歌词下面那一行"
    choice(
        "player.subline", "歌词下面那一行", LyricSubline.entries, { it.name }, { it.label },
        read = { it.ui.lyricStage.subline },
    ) { value -> actions.setLyricStage { it.copy(subline = value) } }
    group = "系统媒体播放条"
    choice(
        "player.notificationLyrics", "系统媒体播放条", NotificationLyricsMode.entries, { it.name }, { it.label },
        read = { it.ui.notificationLyricsMode },
    ) { actions.setNotificationLyricsMode(it) }
    group = "词幕（Lyricon）"
    switch("player.lyriconProvider", "发送歌词到词幕", visible = { it.sdk >= 27 }, read = { it.ui.lyriconProviderEnabled }) {
        actions.setLyriconProviderEnabled(it)
    }
    switch("player.lyriconSubscriber", "接收其他播放器歌词", visible = { it.sdk >= 27 }, read = { it.ui.lyriconSubscriberEnabled }) {
        actions.setLyriconSubscriberEnabled(it)
    }
    group = "SuperLyric"
    switch("player.superLyric", "发送歌词到 SuperLyric", visible = { it.sdk >= 26 }, read = { it.ui.superLyricEnabled }) {
        actions.setSuperLyricEnabled(it)
    }
    group = "歌词与封面补全"
    switch("player.metadataFallback", "公共元数据补全", read = { it.ui.metadataFallback }) { actions.setMetadataFallback(it) }
    group = "Apple Music 歌词"
    switch("player.thirdPartyLyrics", "使用第三方歌词中转", read = { it.ui.thirdPartyLyrics }) { actions.setThirdPartyLyrics(it) }
    group = "律动强度"
    choice(
        "player.rhythmIntensity", "律动强度", RhythmIntensity.entries, { it.name }, { it.label },
        visible = reactive,
        read = { it.ui.rhythmIntensity },
    ) { actions.setRhythmIntensity(it) }
    group = "跟拍校准"
    slider(
        "player.rhythmOffset", "跟拍校准",
        PanelSettingKind.Slider(-RHYTHM_OFFSET_MAX_MS.toDouble(), RHYTHM_OFFSET_MAX_MS.toDouble(), 10.0, unit = " 毫秒"),
        visible = reactive,
        format = { panelRhythmOffsetLabel(it.roundToInt()) },
        read = { it.ui.rhythmOffsetMs.toDouble() },
    ) { actions.setRhythmOffset(it.roundToInt()) }
    group = "点按迷你播放器打开"
    choice(
        "player.miniTarget", "点按迷你播放器打开", MiniPlayerTarget.entries, { it.name }, { it.label },
        read = { it.ui.miniPlayerTarget },
    ) { actions.setMiniPlayerTarget(it) }

    // 电视那几组只在电视布局里有
    val tv: (PanelSettingsState) -> Boolean = { it.tv }
    group = "电视"
    switch("tv.ambientClock", "环境模式显示时钟", visible = tv, read = { it.ui.tvAmbientClock }) { actions.setTvAmbientClock(it) }
    switch("tv.keepScreenOn", "播放时阻止屏保", visible = tv, read = { it.ui.keepScreenOn }) { actions.setKeepScreenOn(it) }
    switch("tv.backgroundPlay", "后台播放", visible = tv, read = { it.ui.tvBackgroundPlay }) { actions.setTvBackgroundPlay(it) }
    group = "遥控器快捷操作"
    switch("tv.digitShortcuts", "数字键快捷操作", visible = tv, read = { it.ui.tvPlayerDigitShortcuts }) {
        actions.setTvPlayerDigitShortcuts(it)
    }
    group = "上一首 / 播放 / 下一首"
    choice(
        "tv.transport", "上一首 / 播放 / 下一首", TvTransportAlign.entries, { it.id }, { it.label },
        visible = tv,
        read = { it.ui.tvDock.transport },
    ) { align -> actions.setTvDockPrefs { it.copy(transport = align) } }
    group = "控制条按钮"
    // 和电视设置页一样按排好的顺序列（排序本身只在电视上调）
    state.ui.tvDock.arranged.forEach { action ->
        switch("tv.dock.${action.id}", action.label, visible = tv, read = { it.ui.tvDock.isVisible(action) }) { visible ->
            actions.setTvDockPrefs { prefs ->
                prefs.copy(hidden = if (visible) prefs.hidden - action else prefs.hidden + action)
            }
        }
    }
    group = "环境模式进度条"
    choice(
        "tv.progress", "环境模式进度条", TvProgressStyle.entries, { it.name }, { it.label },
        visible = tv,
        read = { it.ui.tvProgressStyle },
    ) { actions.setTvProgressStyle(it) }
    group = "环境模式「正在播放」"
    choice(
        "tv.nowPlaying", "环境模式「正在播放」", TvNowPlaying.entries, { it.name }, { it.label },
        visible = tv,
        read = { it.ui.tvNowPlaying },
    ) { actions.setTvNowPlaying(it) }
}

// ======================= 播放与换源 =======================

/** 同设置页的音质偏好：常用档 + 全景声 / 母带。 */
private val QUALITY_OPTIONS = listOf(
    AudioQuality.Auto,
    AudioQuality.Standard,
    AudioQuality.High,
    AudioQuality.Lossless,
    AudioQuality.HiRes,
    AudioQuality.Atmos,
    AudioQuality.Master,
)

private fun CatalogBuilder.playback(state: PanelSettingsState) {
    section = "播放与换源"
    group = "播放音量"
    slider(
        "playback.volume", "播放器音量",
        PanelSettingKind.Slider(0.0, PlayerVolumeState.FULL.toDouble(), 1.0, unit = "%", minLabel = "静音"),
        read = { it.ui.playerVolume.toDouble() },
    ) { actions.setPlayerVolume(it.roundToInt()) }
    group = "播放速度"
    choice(
        "playback.speed", "播放速度", PlaybackSpeed.OPTIONS, { PlaybackSpeed.label(it) }, { PlaybackSpeed.label(it) },
        read = { s -> PlaybackSpeed.OPTIONS.firstOrNull { abs(it - s.ui.playbackSpeed) < 0.001f } },
    ) { actions.setPlaybackSpeed(it) }
    group = "音频输出"
    choice(
        "playback.output", "音频输出", AudioOutputMode.entries, { it.name }, { it.label },
        read = { it.ui.audioOutputMode },
    ) { actions.setAudioOutputMode(it) }
    group = "播放控制"
    switch("playback.exclusive", "独占播放", read = { it.ui.exclusivePlayback }) { actions.setExclusivePlayback(it) }
    switch("playback.autoPlay", "启动时自动播放", read = { it.ui.autoPlayLast }) { actions.setAutoPlayLast(it) }
    group = "切歌过渡"
    switch("playback.crossfade", "切歌过渡", read = { it.ui.crossfadeEnabled }) { actions.setCrossfadeEnabled(it) }
    group = "方式"
    choice(
        "playback.crossfadeMode", "方式", CrossfadeMode.entries, { it.name }, { it.label },
        visible = { it.ui.crossfadeEnabled },
        read = { it.ui.crossfadeMode },
    ) { actions.setCrossfadeMode(it) }
    group = "过渡时长"
    slider(
        "playback.crossfadeSeconds", "交叉淡化时长",
        PanelSettingKind.Slider(
            AutomixPlanner.FADE_MIN_SECONDS.toDouble(), AutomixPlanner.FADE_MAX_SECONDS.toDouble(), 1.0, unit = " 秒",
        ),
        visible = { it.ui.crossfadeEnabled && it.ui.crossfadeMode == CrossfadeMode.Fade },
        read = { it.ui.crossfadeSeconds.toDouble() },
    ) { actions.setCrossfadeSeconds(it.roundToInt()) }
    group = "过渡动画"
    choice(
        "playback.crossfadeAnimation", "过渡动画", CrossfadeAnimation.entries, { it.name }, { it.label },
        visible = { it.ui.crossfadeEnabled && it.ui.crossfadeMode == CrossfadeMode.Automix },
        read = { it.ui.crossfadeAnimation },
    ) { actions.setCrossfadeAnimation(it) }
    group = "播放音质"
    choice(
        "playback.quality", "Wi-Fi / 有线", QUALITY_OPTIONS, { it.id }, { it.preferenceLabel },
        read = { s -> AudioQuality.normalize(s.ui.audioQuality)?.takeIf { it in QUALITY_OPTIONS } },
    ) { actions.setAudioQuality(AudioQualityNetwork.Wifi, it.id) }
    // 空串是「跟随 Wi-Fi」，和显式选「自动」不是一回事
    val mobile = listOf("" to "跟随 Wi-Fi") + QUALITY_OPTIONS.map { it.id to it.preferenceLabel }
    choice(
        "playback.qualityMobile", "移动网络", mobile, { it.first }, { it.second },
        read = { s ->
            val raw = s.ui.audioQualityMobile
            val id = if (raw.isBlank()) "" else AudioQuality.normalize(raw)?.takeIf { it in QUALITY_OPTIONS }?.id
            mobile.firstOrNull { it.first == id }
        },
    ) { actions.setAudioQuality(AudioQualityNetwork.Mobile, it.first) }
    group = "换源模式"
    choice(
        "playback.mode", "换源模式", PlaybackMode.entries, { it.name },
        {
            when (it) {
                PlaybackMode.Auto -> "按音质"
                PlaybackMode.Priority -> "按顺序"
                PlaybackMode.Pinned -> "首选平台"
            }
        },
        read = { it.ui.aggregation.playbackMode },
    ) { actions.setPlaybackMode(it) }
    group = "首选平台"
    val pinnable = state.ui.providers.filter { it.search } +
        listOfNotNull(ProviderInfo(id = LxPlatform.PROVIDER_ID, name = LxPlatform.PROVIDER_NAME).takeIf { state.lxAvailable })
    choice(
        "playback.pinned", "首选平台", pinnable, { it.id }, { it.name },
        visible = { it.ui.aggregation.playbackMode == PlaybackMode.Pinned },
        read = { s -> pinnable.firstOrNull { it.id == s.ui.aggregation.pinnedProvider } },
    ) { actions.setPinnedProvider(it.id) }
    group = "匹配"
    switch("playback.strictMatch", "严格匹配", read = { it.ui.aggregation.matchStrictness == MatchStrictness.Strict }) {
        actions.setStrictMatch(it)
    }
    switch("playback.allowPreview", "允许试听片段", read = { it.ui.aggregation.allowPreview }) { actions.setAllowPreview(it) }
}

// ======================= 播放上报 / 均衡器 / K 歌 =======================

private fun CatalogBuilder.report() {
    section = "播放上报"
    group = ""
    switch("report.enabled", "播放上报", read = { it.ui.playReportEnabled }) { actions.setPlayReportEnabled(it) }
}

private fun formatFreq(freq: Int): String =
    if (freq >= 1000) String.format(Locale.ROOT, "%.1f kHz", freq / 1000f).replace(".0 kHz", " kHz")
    else "$freq Hz"

private fun CatalogBuilder.equalizerSection(state: PanelSettingsState) {
    section = "均衡器"
    val supported: (PanelSettingsState) -> Boolean = { it.equalizer.availability != EqualizerAvailability.Unsupported }
    group = ""
    switch("eq.enabled", "均衡器", visible = supported, read = { it.equalizer.enabled }) { actions.setEqEnabled(it) }
    switch("eq.normalization", "音量均衡", read = { it.ui.volumeNormalization }) { actions.setVolumeNormalization(it) }
    group = "预设"
    val presets = EqPresets.all.map { it.id to it.label } + ("custom" to "自定义")
    choice(
        "eq.preset", "预设", presets, { it.first }, { it.second },
        visible = supported,
        read = { s -> presets.firstOrNull { it.first == s.equalizer.presetId } },
    ) { actions.selectEqPreset(it.first) }
    group = "频段"
    state.equalizer.bands.forEachIndexed { index, band ->
        if (band.maxDb <= band.minDb) return@forEachIndexed
        slider(
            "eq.band.$index", formatFreq(band.freqHz),
            PanelSettingKind.Slider(band.minDb.toDouble(), band.maxDb.toDouble(), 0.5, unit = " dB", decimals = 1),
            visible = supported,
            format = { db -> (if (db > 0) "+" else "") + formatNumberTrim(db) + " dB" },
            read = { s -> s.equalizer.bands.getOrNull(index)?.levelDb?.toDouble() ?: 0.0 },
        ) { actions.setEqBand(index, it.toFloat()) }
    }
}

private fun formatNumberTrim(value: Double): String =
    if (abs(value - value.roundToInt()) < 1e-6) value.roundToInt().toString()
    else String.format(Locale.ROOT, "%.1f", value)

private fun CatalogBuilder.karaokeSection() {
    section = "K 歌"
    group = "伴奏"
    switch("karaoke.preferInstrumental", "优先用平台伴奏版", read = { it.karaoke.preferInstrumental }) { on ->
        updateKaraoke { it.copy(preferInstrumental = on) }
    }
    group = "演唱"
    choice(
        "karaoke.enter", "进 K 歌时的人声", Preset.entries, { it.name }, { it.label },
        read = { s -> Preset.entries.firstOrNull { it.percent == s.karaoke.enterPercent } },
    ) { choice -> updateKaraoke { it.copy(enterPercent = choice.percent) } }
    switch("karaoke.speakerGuideOff", "外放时关掉导唱", read = { it.karaoke.speakerGuideOff }) { on ->
        updateKaraoke { it.copy(speakerGuideOff = on) }
    }
    choice(
        "karaoke.score", "打分难度", ScoreLevel.entries, { it.name }, { it.label },
        read = { it.karaoke.score },
    ) { level -> updateKaraoke { it.copy(score = level) } }
}

// ======================= 音乐源 / 搜索与浏览 =======================

private fun CatalogBuilder.sources(state: PanelSettingsState) {
    section = "音乐源"
    // 和设置页一样把自定义音源（洛雪）算作一个平台；行跟着开关在「已启用」「已关闭」之间挪
    val orderable = state.ui.providers.filter { it.search } +
        ProviderInfo(id = LxPlatform.PROVIDER_ID, name = LxPlatform.PROVIDER_NAME)
    val enabledIds = state.ui.aggregation.enabledOrDefault(orderable.map { it.id })
    val rows = orderedEnabledSources(orderable, enabledIds).map { it to "已启用" } +
        orderable.filterNot { it.id in enabledIds }.map { it to "已关闭" }
    rows.forEach { (provider, label) ->
        group = label
        switch(
            "source.${provider.id}", provider.name,
            read = { s -> provider.id in s.ui.aggregation.enabledOrDefault(orderable.map { it.id }) },
        ) { on ->
            val enabled = provider.id in state.ui.aggregation.enabledOrDefault(orderable.map { it.id })
            if (on != enabled) actions.toggleAggregateProvider(provider.id)
        }
    }
}

private fun CatalogBuilder.searchBrowse(state: PanelSettingsState) {
    section = "搜索与浏览"
    group = "默认浏览来源"
    choice(
        "search.browseSource", "默认浏览来源", state.ui.providers, { it.id }, { it.name },
        read = { s -> s.ui.providers.firstOrNull { it.id == s.ui.providerId } },
    ) { actions.selectProvider(it.id) }
}

// ======================= 音乐库同步 / 本地音乐 / 存储 / 关于 =======================

private fun CatalogBuilder.librarySync() {
    section = "音乐库同步"
    group = "自动同步"
    val connected: (PanelSettingsState) -> Boolean = { it.sync.account != null }
    switch("sync.autoSync", "修改后自动同步", visible = connected, read = { it.sync.account?.autoSync == true }) {
        actions.setSyncAutoSync(it)
    }
    switch("sync.wifiOnly", "仅在 Wi-Fi 下同步", visible = connected, read = { it.sync.account?.wifiOnly == true }) {
        actions.setSyncWifiOnly(it)
    }
}

private val LocalTitlePolicy.panelLabel: String
    get() = when (this) {
        LocalTitlePolicy.File -> "文件"
        LocalTitlePolicy.FillGaps -> "只补空缺"
        LocalTitlePolicy.Match -> "匹配结果"
    }

private fun CatalogBuilder.localMusic() {
    section = "本地音乐"
    fun PanelSettingsWriter.prefs(transform: (LocalMusicSettings) -> LocalMusicSettings) {
        local?.launch { updatePrefs(transform) }
    }
    group = "扫描"
    switch("local.skipShort", "跳过 30 秒以下的音频", read = { it.local.skipShort }) { on ->
        prefs { it.copy(skipShort = on) }
    }
    group = "封面和歌词"
    switch("local.autoMatch", "自动匹配", read = { it.local.autoMatch }) { on -> local?.launch { setAutoMatch(on) } }
    choice(
        "local.titlePolicy", "标题和歌手", LocalTitlePolicy.entries, { it.name }, { it.panelLabel },
        read = { it.local.titlePolicy },
    ) { policy -> prefs { it.copy(titlePolicy = policy) } }
    switch("local.preferLrc", "同名 .lrc 优先", read = { it.local.preferLrc }) { on -> prefs { it.copy(preferLrc = on) } }
    group = "上传"
    switch("local.uploadPrompt", "加进歌单时提醒上传", read = { it.local.uploadPrompt }) { on ->
        prefs { it.copy(uploadPrompt = on) }
    }
    switch("local.uploadWifiOnly", "只在 Wi-Fi 下上传", read = { it.local.uploadWifiOnly }) { on ->
        prefs { it.copy(uploadWifiOnly = on) }
    }
    group = "播放"
    switch("local.platformFallback", "没有文件时用平台版本", read = { it.local.platformFallback }) { on ->
        prefs { it.copy(platformFallback = on) }
    }
}

private val CACHE_LIMITS = listOf(0, 128, 256, 512, 1024)

private fun CatalogBuilder.storage() {
    section = "存储"
    group = "播放缓存上限"
    choice(
        "storage.cacheLimit", "播放缓存上限", CACHE_LIMITS, { it.toString() },
        {
            when {
                it == 0 -> "关闭"
                it >= 1024 -> "${it / 1024} GB"
                else -> "$it MB"
            }
        },
        read = { s -> s.ui.cacheLimitMb.takeIf { it in CACHE_LIMITS } },
    ) { actions.setCacheLimit(it) }
}

private fun CatalogBuilder.about() {
    section = "关于与更新"
    group = ""
    choice(
        "about.githubMirror", "GitHub 镜像源", GithubMirror.entries, { it.name }, { it.label },
        read = { it.ui.githubMirror },
    ) { actions.setGithubMirror(it) }
}

/**
 * 面板用的设置读写：每次请求都在电视主线程上读一份当前状态、按它建目录，再写。
 * 和设置页走同一套 MusicActions，改完电视上的设置页立刻跟着变。
 */
@Composable
internal fun rememberPanelSettingsAccess(app: AppNav): PanelSettingsAccess {
    val musicApp = LocalContext.current.applicationContext as? MyMusicApp
    val tv by rememberUpdatedState(LocalAppWindow.current.isTv)
    return remember(app, musicApp) {
        PanelSettingsEndpoint(
            catalog = ::panelSettingsCatalog,
            state = {
                PanelSettingsState(
                    ui = app.model.state.value,
                    equalizer = app.model.equalizerState.value,
                    karaoke = KaraokePrefs.state.value,
                    local = musicApp?.localLibrary?.prefs?.value ?: LocalMusicSettings(),
                    sync = app.model.syncState.value,
                    tv = tv,
                    lxAvailable = runCatching { LxSources.records.value.isNotEmpty() }.getOrDefault(false),
                )
            },
            target = { PanelSettingsWriter(app.actions, musicApp?.localLibrary) },
            onTv = { block -> withContext(Dispatchers.Main.immediate) { block() } },
        )
    }
}
